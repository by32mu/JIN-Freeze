package com.jin.freeze.xposed;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 即停Lite：进程级冻结（保留进程、再次打开秒恢复）。
 *
 * 四种冻结方式：
 * - v2   ：写 /sys/fs/cgroup/uid_&lt;uid&gt;/pid_&lt;pid&gt;/cgroup.freeze = 1 / 0
 * - v1   ：cgroup v1 freezer，写 freezer.state + cgroup.procs
 * - kill ：SIGSTOP / SIGCONT
 * - api  ：反射 Process.setProcessFrozen（系统缓存冻结接口，实验性）
 *
 * 只在 system_server 内被 JinFreeze / BackgroundFreezeHook / DoLHook 调用。
 * 冻结前不做 binder 冻结（native 层的 binder 冻结无法在纯 Java 侧移植），
 * 因此这是「Lite」版：能力可用，但未覆盖 binder 冻结，稳定性有限。
 */
final class ProcessFreezer {

    static final String MODE_V1 = "v1";
    static final String MODE_V2 = "v2";
    static final String MODE_KILL = "kill";
    static final String MODE_API = "api";

    private static final int SIGSTOP = 19;
    private static final int SIGCONT = 18;
    private static final String SELF_PKG = "com.jin.freeze";
    /**
     * 当前被即停Lite 成功冻结的应用集合：每行 pkg|mode|pids，首行 boot=<启动 id>。
     * 快面板「即停应用」项回读它，并按 pid 核对真实状态后才展示。
     */
    private static final String STATUS_PATH = "/data/system/jin_tomb_status";
    /** 每种方式最近一次冻结尝试的真实结果：mode|ok|reason|pkg|time。 */
    private static final String RESULT_PATH = "/data/system/jin_tomb_result";
    /** 开机自检结果：v2/v1/kill/api 能力、cgroup 路径、SELinux、boot id。 */
    private static final String CAP_PATH = "/data/system/jin_tomb_cap";
    private static final int TOMB_MAX = 200;
    private static final Map<String, String[]> TOMB = new LinkedHashMap<>();
    private static final Map<String, String> LAST_RESULT = new LinkedHashMap<>();
    /** 看门狗专用后台线程：不再占用 system_server 主线程。 */
    private static final Handler GUARD;
    static {
        HandlerThread guardThread = new HandlerThread(
                "JinFreezeGuard", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        guardThread.start();
        GUARD = new Handler(guardThread.getLooper());
    }
    /** pkg@user → 该应用的进程 pid 集合，由 startProcessLocked hook 增量维护。 */
    private static final Map<String, Set<Integer>> PIDS = new HashMap<>();
    /** 看门狗轮次计数：用于每 N 轮做一次全量 pid 核对。 */
    private static int guardTicks;
    /** 上一次写盘的即停状态全文，内容不变就不再写闪存。 */
    private static String lastFlushed;
    private static volatile Boolean apiMethod;

    /** cgroup v1 的两组目录：FROZEN 组用于冻结，THAWED 组用于解冻。 */
    private static volatile String v1FrozenDir;
    private static volatile String v1ThawedDir;
    private static volatile boolean v1Scanned;

    private ProcessFreezer() {
    }

    static boolean freeze(String pkg, int userId, String mode) {
        if (!usable(pkg, mode)) {
            return false;
        }
        // 列表即停Lite 默认只作用于第三方应用；系统应用要在「执行即停的系统应用」里
        // 明确勾选后才放行。底部冻结/一键冻结走强冻结通道，不经过这里。
        if (isSystemApp(pkg, userId) && !JinHookConfig.tombSystemAllowed(pkg, userId)) {
            recordResult(mode, false, "system_app_skip", pkg);
            removeTomb(pkg);
            return false;
        }
        int uid = uidOf(pkg, userId);
        if (uid <= 0) {
            recordResult(mode, false, "no_uid", pkg);
            removeTomb(pkg);
            return false;
        }
        // 冻结是关键动作：必须全量扫一次，确保主进程和播放服务等子进程一起冻住
        List<Integer> pids = pidsOf(pkg, userId, uid, true);
        if (pids.isEmpty()) {
            recordResult(mode, false, "no_pid", pkg);
            removeTomb(pkg);
            return false;
        }
        boolean ok = false;
        List<Integer> touched = new ArrayList<>();
        for (int pid : pids) {
            try {
                if (freezePid(pkg, userId, pid, uid, mode)) {
                    ok = true;
                    touched.add(pid);
                }
            } catch (Throwable ignored) {
            }
        }
        // 失败回滚：写入成功不等于真冻住。逐个回读，一个都没冻住就撤销本轮冻结，
        // 避免出现「列表显示已即停、进程其实还在跑」的半冻状态。
        // 只对 v2 做严格复核：v1/api 的回读在部分内核上不可靠，避免误回滚。
        if (ok && MODE_V2.equals(mode)) {
            boolean anyFrozen = false;
            for (int pid : touched) {
                if (isPidFrozen(pid, mode)) {
                    anyFrozen = true;
                    break;
                }
            }
            if (!anyFrozen) {
                for (int pid : touched) {
                    try {
                        thawPid(pid, uid);
                    } catch (Throwable ignored) {
                    }
                }
                ok = false;
                recordResult(mode, false, "verify_failed", pkg);
                removeTomb(pkg);
                android.util.Log.w("JinSwipeFreeze",
                        "列表即停Lite 冻结复核失败，已回滚 " + pkg + " " + mode);
            }
        }
        if (ok) {
            recordResult(mode, true, "ok", pkg);
            // 与 FreezeProbe 的解冻统计配对：系统刚解冻过就一直算一次拉扯
            ThawStats.onOurFreeze(pkg, userId, uid);
            synchronized (TOMB) {
                TOMB.put(pkg, new String[]{mode, joinPids(pids)});
                flushTombState();
            }
            // 名单即停：连系统后台拉起一起拦住，避免解锁/推送/复活拉起新进程后再补冻
            setBackgroundStartBlocked(uid, pkg, true);
            ensureWatchdog();
        } else {
            String reason = failureCode(mode, pids);
            android.util.Log.w("JinSwipeFreeze",
                    "列表即停Lite 冻结失败 " + pkg + " " + mode + " reason=" + reason);
            recordResult(mode, false, reason, pkg);
            removeTomb(pkg);
        }
        return ok;
    }

    /**
     * 看门狗：系统/省电策略/广播唤醒会调用 setProcessFrozen(false) 把即停的进程解冻，
     * 这里每 5 秒回读一次，发现被解冻就重新冻住。用户主动打开时 DoL 会先解冻并移除记录，
     * 因此不会被看门狗误伤。
     */
    private static final long WATCHDOG_MS = 5000L;

    private static final Runnable WATCHDOG = new Runnable() {
        @Override
        public void run() {
            try {
                List<String[]> snap = new ArrayList<>();
                synchronized (TOMB) {
                    for (Map.Entry<String, String[]> e : TOMB.entrySet()) {
                        String[] v = e.getValue();
                        if (v == null || v.length < 2) {
                            continue;
                        }
                        snap.add(new String[]{e.getKey(), v[0], v[1]});
                    }
                }
                for (String[] t : snap) {
                    String key = t[0];
                    String mode = t[1];
                    if (!MODE_V2.equals(mode) && !MODE_KILL.equals(mode)) {
                        continue;
                    }
                    String pkg = key;
                    int userId = 0;
                    int at = key.indexOf('@');
                    if (at > 0) {
                        try {
                            userId = Integer.parseInt(key.substring(at + 1));
                        } catch (Throwable ignored) {
                        }
                        pkg = key.substring(0, at);
                    }
                    int uid = uidOf(pkg, userId);
                    if (uid <= 0) {
                        continue;
                    }
                    // 平时只查增量缓存的 pid；每 6 轮（约 30 秒）全量核对一次，
                    // 防止漏登记的子进程（如播放服务 :QQPlayerService）一直漏冻。
                    guardTicks++;
                    List<Integer> pids = pidsOf(pkg, userId, uid, guardTicks % 6 == 0);
                    if (pids.isEmpty()) {
                        removeTomb(key);
                        continue;
                    }
                    boolean any = false;
                    boolean refroze = false;
                    for (int pid : pids) {
                        if (isPidFrozen(pid, mode)) {
                            any = true;
                            continue;
                        }
                        try {
                            if (freezePid(pkg, userId, pid, uid, mode)) {
                                any = true;
                                refroze = true;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (refroze) {
                        // 被系统解冻后由看门狗补冻：与探针解冻事件配对计数
                        ThawStats.onOurFreeze(pkg, userId, uid);
                    }
                    if (any) {
                        synchronized (TOMB) {
                            TOMB.put(key, new String[]{mode, joinPids(pids)});
                            flushTombState();
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            boolean alive;
            synchronized (TOMB) {
                alive = !TOMB.isEmpty();
            }
            if (alive) {
                GUARD.postDelayed(this, WATCHDOG_MS);
            }
        }
    };

    private static void ensureWatchdog() {
        GUARD.removeCallbacks(WATCHDOG);
        GUARD.postDelayed(WATCHDOG, WATCHDOG_MS);
    }

    /** 解冻统计的延迟落盘复用看门狗线程，避免 system_server 再起线程。 */
    static void postDelayed(Runnable r, long delayMs) {
        GUARD.removeCallbacks(r);
        GUARD.postDelayed(r, delayMs);
    }

    /** 配置复核周期：每 30 秒直接重解析一次，不再只靠 mtime + 长度判断。 */
    private static final long CONFIG_CHECK_MS = 30_000L;
    /** 补冻盘点延时：等开机自启/被系统拉起的进程起来后再冻。 */
    private static final long SWEEP_DELAY_MS = 25_000L;
    /** 已盘点完成的目分组名（即停方式 + 目标实例集合）。 */
    private static String sweptSignature;
    /** 已排期待执行的目分组名。 */
    private static String sweepPendingSignature;
    /** 本次开机的首次盘点是否已完成。 */
    private static boolean bootSweepDone;
    /** 解锁补盘点是否已请求（每次开机最多补一次）。 */
    private static boolean unlockSweepRequested;
    /** 解锁补盘点的到点时间（elapsedRealtime）。 */
    private static long unlockSweepAt;
    /** 解锁补盘点是否已完成。 */
    private static boolean unlockSweepDone;

    private static final Runnable SWEEP = ProcessFreezer::checkTombSweep;

    private static final Runnable CONFIG_CHECK = new Runnable() {
        @Override
        public void run() {
            try {
                JinHookConfig.revalidate();
            } catch (Throwable ignored) {
            }
            try {
                checkTombSweep();
            } catch (Throwable ignored) {
            }
            // 桌面入口收敛：名单内已冻结的包停用非默认 LAUNCHER 变体（今日头条 5 图标）
            try {
                LauncherCollapse.check();
            } catch (Throwable ignored) {
            }
            GUARD.postDelayed(this, CONFIG_CHECK_MS);
        }
    };

    /** 开机时启动配置复核；首次解析已在模块安装时预热，这里从 30 秒后开始周期重解析。 */
    static void startConfigWatch() {
        GUARD.removeCallbacks(CONFIG_CHECK);
        GUARD.postDelayed(CONFIG_CHECK, CONFIG_CHECK_MS);
    }

    /**
     * 开机/首次开启即停后的补冻盘点。
     * 即停只在「前台→后台」切换时触发，开机自启或被系统拉起的应用会一直留在后台；
     * 目标集合（方式/名单/分组）变化后延迟 25 秒，等自启进程起来再主动冻一次。
     */
    private static void checkTombSweep() {
        String mode = JinHookConfig.tombMode();
        if (mode.isEmpty()) {
            sweptSignature = null;
            sweepPendingSignature = null;
            unlockSweepRequested = false;
            unlockSweepAt = 0L;
            unlockSweepDone = false;
            GUARD.removeCallbacks(SWEEP);
            return;
        }
        // 解锁补盘点：中途又锁屏就放弃这次，等下次解锁重新请求
        if (unlockSweepRequested && !LockFreezeHook.isUnlocked()) {
            unlockSweepRequested = false;
            unlockSweepAt = 0L;
            return;
        }
        List<JinHookConfig.Instance> targets = JinHookConfig.tombPackages();
        String signature = tombSignature(mode, targets);
        boolean unlockSweep = unlockSweepRequested;
        // 解锁补盘点要等满 25 秒，不能被中途的 30 秒复核提前执行
        if (unlockSweep && android.os.SystemClock.elapsedRealtime() < unlockSweepAt) {
            return;
        }
        if (!unlockSweep && signature.equals(sweptSignature)) {
            return;
        }
        if (!unlockSweep && !signature.equals(sweepPendingSignature)) {
            // 首次开启或名单/分组变化：重新计时，避免盘点时自启进程还没起来
            sweepPendingSignature = signature;
            GUARD.removeCallbacks(SWEEP);
            GUARD.postDelayed(SWEEP, SWEEP_DELAY_MS);
            return;
        }
        // 到点：栈顶读不到就保留签名，下一轮复核再试
        if (sweepTombTargets(targets, mode)) {
            sweptSignature = signature;
            sweepPendingSignature = null;
            bootSweepDone = true;
            if (unlockSweep) {
                unlockSweepRequested = false;
                unlockSweepAt = 0L;
                unlockSweepDone = true;
            }
        }
    }

    /**
     * 解锁事件：仅当本次开机的盘点已完成、且之后还没补过时，延迟 25 秒补盘点一次。
     * 复用看门狗线程和现有盘点代码路径，不新增线程或周期任务。
     */
    static void requestUnlockSweep() {
        if (!bootSweepDone || unlockSweepDone || unlockSweepRequested) {
            return;
        }
        if (!LockFreezeHook.isUnlocked()) {
            return;
        }
        unlockSweepRequested = true;
        unlockSweepAt = android.os.SystemClock.elapsedRealtime() + SWEEP_DELAY_MS;
        GUARD.removeCallbacks(SWEEP);
        GUARD.postDelayed(SWEEP, SWEEP_DELAY_MS);
    }

    /** 目分组名：方式 + 排序后的实例键，用于判断是否需要重新盘点。 */
    private static String tombSignature(String mode, List<JinHookConfig.Instance> targets) {
        List<String> keys = new ArrayList<>();
        for (JinHookConfig.Instance instance : targets) {
            keys.add(instance.key());
        }
        java.util.Collections.sort(keys);
        StringBuilder sb = new StringBuilder(mode);
        for (String key : keys) {
            sb.append('|').append(key);
        }
        return sb.toString();
    }

    /** 返回 true 表示栈顶可读、盘点已完成；false 表示栈顶未知，下轮再试。 */
    private static boolean sweepTombTargets(List<JinHookConfig.Instance> targets, String mode) {
        String foreground = BackgroundFreezeHook.foregroundPkg();
        if (foreground == null) {
            return false;
        }
        for (JinHookConfig.Instance instance : targets) {
            try {
                if (instance.pkg.equals(foreground) || isTombed(instance.pkg)) {
                    continue;
                }
                if (JinFreeze.stronglyFrozen(instance.pkg, instance.userId)) {
                    continue;
                }
                freeze(instance.pkg, instance.userId, mode);
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    /** v2 / v1 / kill 在内核栈里的冻结指纹。只认冻结器自身的栈帧，
     * 不用 get_signal / do_notify_resume（普通信号处理也会出现，会误判成已冻结）。 */
    private static final String[] STACK_V2 = {"do_freezer_trap", "freezable_schedule"};
    private static final String[] STACK_V1 = {"__refrigerator"};
    private static final String[] STACK_KILL = {"do_signal_stop"};

    /**
     * 是否真被冻住：v2 优先读 cgroup.freeze 权威真值（与内核符号名无关），
     * 读不到再读 /proc/&lt;pid&gt;/stack 匹配冻结指纹；其它方式读栈，栈读不到再降级。
     * 判定为「没冻住」时交给看门狗补冻。
     */
    private static boolean isPidFrozen(int pid, String mode) {
        // v2 以 cgroup.freeze 为权威真值：与内核符号名无关，避免部分内核
        // 栈指纹不一致时把已冻住的进程判成未冻，被看门狗反复补冻。
        if (MODE_V2.equals(mode)) {
            Boolean flag = readFreezeFlag(pid);
            if (flag != null) {
                return flag;
            }
        }
        String stack = readText(new File("/proc/" + pid + "/stack"));
        if (!stack.isEmpty()) {
            if (MODE_V2.equals(mode)) {
                return containsAny(stack, STACK_V2);
            }
            if (MODE_API.equals(mode)) {
                // setProcessFrozen 在 GKI 上最终走 cgroup v2，老内核可能走 v1
                return containsAny(stack, STACK_V2) || containsAny(stack, STACK_V1);
            }
            if (MODE_V1.equals(mode)) {
                return containsAny(stack, STACK_V1);
            }
            if (MODE_KILL.equals(mode)) {
                return containsAny(stack, STACK_KILL);
            }
            return false;
        }
        return isPidFrozenByState(pid, mode);
    }

    private static boolean containsAny(String text, String[] keys) {
        for (String key : keys) {
            if (text.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** v2 权威真值：cgroup.freeze=1 已冻结、0 未冻结，读不到返回 null。 */
    private static Boolean readFreezeFlag(int pid) {
        String relative = cgroupRelativePath(pid);
        if (relative == null || relative.isEmpty()) {
            return null;
        }
        String path = "/sys/fs/cgroup"
                + (relative.startsWith("/") ? relative : "/" + relative)
                + "/cgroup.freeze";
        String value = readText(new File(path)).trim();
        if ("1".equals(value)) {
            return true;
        }
        if ("0".equals(value)) {
            return false;
        }
        return null;
    }

    /** 栈读不到时的降级判定：v2 回读 cgroup.freeze，kill 看进程状态。 */
    private static boolean isPidFrozenByState(int pid, String mode) {
        if (MODE_V2.equals(mode)) {
            return Boolean.TRUE.equals(readFreezeFlag(pid));
        }
        if (MODE_KILL.equals(mode)) {
            String st = readText(new File("/proc/" + pid + "/status"));
            return st.contains("State:	T");
        }
        // v1 / api 没有可靠的回读手段：维持旧行为，交给补冻逻辑（幂等）
        return true;
    }

    /** 失败细分：路径不存在 / 写入被拒 / v1 无挂载或无组 / 信号失败 / 系统接口不可用。 */    private static String failureCode(String mode, List<Integer> pids) {
        switch (mode) {
            case MODE_V2:
                for (int pid : pids) {
                    String relative = cgroupRelativePath(pid);
                    if (relative == null || relative.isEmpty()) {
                        continue;
                    }
                    File file = new File("/sys/fs/cgroup"
                            + (relative.startsWith("/") ? relative : "/" + relative),
                            "cgroup.freeze");
                    if (file.exists()) {
                        return "write_denied";
                    }
                }
                return "no_path";
            case MODE_V1:
                if (freezerMount() == null) {
                    return "v1_no_mount";
                }
                scanV1();
                return v1FrozenDir == null ? "v1_no_group" : "write_denied";
            case MODE_KILL:
                return "signal_failed";
            case MODE_API:
                return apiMethodAvailable() ? "write_denied" : "api_unavailable";
            default:
                return "write_denied";
        }
    }

    private static boolean apiMethodAvailable() {
        Boolean cached = apiMethod;
        if (cached != null) {
            return cached;
        }
        boolean found = false;
        try {
            found = findFrozenMethod(Class.forName("android.os.Process")) != null;
        } catch (Throwable ignored) {
        }
        apiMethod = found;
        return found;
    }

    /** 记录每种方式最近一次的实测结果，供 App 提示与诊断包读取。 */
    private static void recordResult(String mode, boolean ok, String reason, String pkg) {
        synchronized (LAST_RESULT) {
            LAST_RESULT.put(mode, ok + "|" + reason + "|" + (pkg == null ? "" : pkg)
                    + "|" + System.currentTimeMillis());
            writeResultFile();
        }
    }

    private static void writeResultFile() {
        try {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> entry : LAST_RESULT.entrySet()) {
                sb.append(entry.getKey()).append('|').append(entry.getValue()).append('\n');
            }
            File file = new File(RESULT_PATH);
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    static boolean thaw(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty() || SELF_PKG.equals(pkg) || "android".equals(pkg)) {
            return false;
        }
        int uid = uidOf(pkg, userId);
        if (uid <= 0) {
            return false;
        }
        // 我们自己的解冻是用户主动打开，不算系统拉扯，清掉待配对的解冻记录
        ThawStats.onOurThaw(uid);
        // 解冻同样全量扫一次：漏掉子进程会出现「主进程解冻、播放进程还冻着」的假死
        List<Integer> pids = pidsOf(pkg, userId, uid, true);
        boolean ok = false;
        for (int pid : pids) {
            try {
                if (thawPid(pid, uid)) {
                    ok = true;
                }
            } catch (Throwable ignored) {
            }
        }
        if (ok) {
            removeTomb(pkg);
            // 用户主动打开：恢复后台启动，应用在前台该跑的服务不受影响
            setBackgroundStartBlocked(uid, pkg, false);
        }
        return ok;
    }

    /**
     * 用 AppOps 拦住系统后台拉起（广播 / Service / JobScheduler / Provider）。
     * 只针对即停名单，用户自己点图标仍能启动（前台启动不受 RUN_IN_BACKGROUND 限制）。
     * 必须在 system_server 里调；拿不到就只记日志，不影响冻结本身。
     */
    private static void setBackgroundStartBlocked(int uid, String pkg, boolean blocked) {
        if (uid <= 0 || pkg == null || pkg.isEmpty()) {
            return;
        }
        try {
            Object app = Class.forName("android.app.AppGlobals")
                    .getMethod("getInitialApplication").invoke(null);
            if (!(app instanceof android.content.Context)) {
                return;
            }
            Object aom = ((android.content.Context) app)
                    .getSystemService(android.content.Context.APP_OPS_SERVICE);
            if (aom == null) {
                return;
            }
            Method setMode = aom.getClass().getMethod("setMode",
                    String.class, int.class, String.class, int.class);
            int mode = blocked ? android.app.AppOpsManager.MODE_IGNORED
                    : android.app.AppOpsManager.MODE_DEFAULT;
            setMode.invoke(aom, "android:run_in_background", uid, pkg, mode);
            setMode.invoke(aom, "android:run_any_in_background", uid, pkg, mode);
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze",
                    "AppOps 后台限制" + (blocked ? "开启" : "恢复") + "失败 " + pkg + ": " + t);
        }
    }

    private static boolean usable(String pkg, String mode) {
        if (pkg == null || pkg.isEmpty() || mode == null || mode.isEmpty()) {
            return false;
        }
        if (SELF_PKG.equals(pkg) || "android".equals(pkg)) {
            return false;
        }
        return MODE_V1.equals(mode) || MODE_V2.equals(mode)
                || MODE_KILL.equals(mode) || MODE_API.equals(mode);
    }

    private static boolean freezePid(String pkg, int userId, int pid, int uid, String mode) {
        boolean ok;
        switch (mode) {
            case MODE_V2:
                ok = writeFreeze(uid, pid, true);
                break;
            case MODE_V1:
                ok = moveV1(pid, true);
                break;
            case MODE_KILL:
                ok = signal(pid, SIGSTOP);
                break;
            case MODE_API:
                return apiFreeze(pid, uid, true);
            default:
                return false;
        }
        if (ok) {
            // 同步冻结 binder，避免 system_server 调冻结进程时被卡住。
            // 拿不到系统接口也只记录，绝不能定时解冻：否则音乐这类后台服务会在
            // 两分钟后自行恢复播放（即停等于失效）。
            apiFreeze(pid, uid, true);
        }
        return ok;
    }

    /** 被即停的包又被系统拉起新进程时，稍后把新 pid 一并冻住（不唤醒旧进程）。 */
    static void refreezeLater(final String pkg, final int userId) {
        GUARD.postDelayed(() -> {
            try {
                // 用户主动打开应用时 DoL/前台会先解冻并移出 TOMB，此时不再回冻
                if (JinHookConfig.tombEnabled() && JinHookConfig.tombTarget(pkg, userId)
                        && isTombed(pkg)) {
                    freeze(pkg, userId, JinHookConfig.tombMode());
                }
            } catch (Throwable ignored) {
            }
        }, 300L);
    }

    /** 该应用当前是否被即停Lite 冻着（唤醒 hook 用来避免无谓的 /proc 扫描）。 */
    static boolean isTombed(String pkg) {
        synchronized (TOMB) {
            return pkg != null && TOMB.containsKey(pkg);
        }
    }

    private static boolean thawPid(int pid, int uid) {
        // 四种方式都试一遍：不知道这条进程当初用哪种方式冻的，解冻操作本身幂等
        boolean ok = false;
        try {
            ok |= writeFreeze(uid, pid, false);
        } catch (Throwable ignored) {
        }
        try {
            ok |= moveV1(pid, false);
        } catch (Throwable ignored) {
        }
        try {
            ok |= signal(pid, SIGCONT);
        } catch (Throwable ignored) {
        }
        try {
            ok |= apiFreeze(pid, uid, false);
        } catch (Throwable ignored) {
        }
        return ok;
    }

    // ---------------- v2 ----------------

    /**
     * 用 /proc/&lt;pid&gt;/cgroup 里的真实层级定位 cgroup.freeze：
     * HyperOS 是 /sys/fs/cgroup/apps/uid_x/pid_y，AOSP 老布局是 /sys/fs/cgroup/uid_x/pid_y，
     * 不能写死路径。
     */
    private static boolean writeFreeze(int uid, int pid, boolean freeze) {
        String relative = cgroupRelativePath(pid);
        if (relative == null || relative.isEmpty()) {
            return false;
        }
        File dir = new File("/sys/fs/cgroup" + (relative.startsWith("/") ? relative : "/" + relative));
        File file = new File(dir, "cgroup.freeze");
        return file.exists() && writeText(file, freeze ? "1" : "0");
    }

    /** /proc/pid/cgroup 里 v2 统一层级那一行（0::/apps/uid_x/pid_y）。 */
    private static String cgroupRelativePath(int pid) {
        String text = readText(new File("/proc/" + pid + "/cgroup"));
        for (String line : text.split("\n")) {
            if (line.startsWith("0::")) {
                return line.substring(3).trim();
            }
        }
        return null;
    }

    // ---------------- v1 ----------------

    private static boolean moveV1(int pid, boolean freeze) {
        scanV1();
        String dir = freeze ? v1FrozenDir : v1ThawedDir;
        if (dir == null) {
            return false;
        }
        return writeText(new File(dir, "cgroup.procs"), String.valueOf(pid) + "\n");
    }

    /** 找 cgroup v1 freezer 的挂载点，再递归找 FROZEN / THAWED 两组目录（结果缓存）。 */
    private static void scanV1() {
        if (v1Scanned) {
            return;
        }
        synchronized (ProcessFreezer.class) {
            if (v1Scanned) {
                return;
            }
            v1Scanned = true;
            String mount = freezerMount();
            if (mount == null) {
                return;
            }
            List<File> queue = new LinkedList<>();
            queue.add(new File(mount));
            int visited = 0;
            while (!queue.isEmpty() && visited < 2000) {
                File dir = queue.remove(0);
                visited++;
                File[] children = dir.listFiles();
                if (children == null) {
                    continue;
                }
                boolean hasState = false;
                for (File child : children) {
                    if ("freezer.state".equals(child.getName())) {
                        hasState = true;
                        String state = readText(child).trim();
                        if ("FROZEN".equals(state)) {
                            v1FrozenDir = dir.getAbsolutePath();
                        } else if ("THAWED".equals(state)) {
                            v1ThawedDir = dir.getAbsolutePath();
                        }
                        break;
                    }
                }
                if (hasState) {
                    // 冻结组下面不再继续展开，避免把子组当成候选
                    continue;
                }
                for (File child : children) {
                    if (child.isDirectory()) {
                        queue.add(child);
                    }
                }
            }
        }
    }

    /** 从 /proc/mounts 找挂载了 freezer 的 cgroup v1 路径。 */
    private static String freezerMount() {
        String mounts = readText(new File("/proc/mounts"));
        for (String line : mounts.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 4) {
                continue;
            }
            String mountPoint = parts[1];
            String options = parts[3];
            if (options.contains("freezer") || mountPoint.endsWith("/freezer")) {
                return mountPoint;
            }
        }
        return null;
    }

    // ---------------- kill ----------------

    private static boolean signal(int pid, int sig) {
        try {
            android.os.Process.sendSignal(pid, sig);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------- api ----------------

    private static boolean apiFreeze(int pid, int uid, boolean frozen) {
        Method method = null;
        try {
            Class<?> process = Class.forName("android.os.Process");
            method = findFrozenMethod(process);
            if (method != null) {
                method.setAccessible(true);
                method.invoke(null, pid, uid, frozen);
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am != null) {
                method = findFrozenMethod(am.getClass());
                if (method != null) {
                    method.setAccessible(true);
                    method.invoke(am, pid, uid, frozen);
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Method findFrozenMethod(Class<?> clazz) {
        for (Method m : clazz.getMethods()) {
            if (!"setProcessFrozen".equals(m.getName())) {
                continue;
            }
            Class<?>[] types = m.getParameterTypes();
            if (types.length == 3 && types[0] == int.class
                    && types[1] == int.class && types[2] == boolean.class) {
                return m;
            }
        }
        return null;
    }

    // ---------------- 进程查找 ----------------

    static boolean hasProcess(String pkg, int userId) {
        try {
            int uid = uidOf(pkg, userId);
            if (uid <= 0) {
                return false;
            }
            return !pidsOf(pkg, userId, uid, true).isEmpty();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 包名 + 用户号 → uid；查不到返回 -1。 */
    static int uidOf(String pkg, int userId) {
        try {
            ApplicationInfo info = appInfoOf(pkg, userId);
            return info != null ? info.uid : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static ApplicationInfo appInfoOf(String pkg, int userId) throws Exception {
        Object ipm = Class.forName("android.app.AppGlobals")
                .getMethod("getPackageManager").invoke(null);
        Method method = ipm.getClass().getMethod(
                "getApplicationInfo", String.class, long.class, int.class);
        return (ApplicationInfo) method.invoke(
                ipm, pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES, userId);
    }

    /** 系统应用（含系统更新过的预装应用）。查询失败时按非系统应用处理，保持原有行为。 */
    private static boolean isSystemApp(String pkg, int userId) {
        try {
            ApplicationInfo info = appInfoOf(pkg, userId);
            if (info == null) {
                return false;
            }
            return (info.flags & (ApplicationInfo.FLAG_SYSTEM
                    | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 找该应用的进程：优先用 startProcessLocked hook 维护的 pid 缓存。
     * forceScan=true（冻结/解冻）或缓存为空时全量扫一次 /proc 并对齐缓存，
     * 避免漏掉未登记的进程（QQ音乐这种主进程之外的播放服务进程）。
     */
    private static List<Integer> pidsOf(String pkg, int userId, int uid, boolean forceScan) {
        String key = pkgKey(pkg, userId);
        List<Integer> alive = new ArrayList<>();
        synchronized (PIDS) {
            Set<Integer> cached = PIDS.get(key);
            if (cached != null) {
                for (int pid : cached) {
                    if (pidAlive(pid, uid)) {
                        alive.add(pid);
                    }
                }
                cached.retainAll(alive);
            }
        }
        if (!forceScan && !alive.isEmpty()) {
            return alive;
        }
        List<Integer> merged = new ArrayList<>(scanPids(pkg, uid));
        for (int pid : alive) {
            if (!merged.contains(pid)) {
                merged.add(pid);
            }
        }
        if (!merged.isEmpty()) {
            synchronized (PIDS) {
                Set<Integer> set = PIDS.get(key);
                if (set == null) {
                    set = new HashSet<>();
                    PIDS.put(key, set);
                }
                set.addAll(merged);
            }
        }
        return merged;
    }

    /** startProcessLocked hook 拉起新进程后登记 pid，看门狗据此免去全量扫描。 */
    static void notePid(String pkg, int userId, int pid) {
        if (pkg == null || pkg.isEmpty() || pid <= 0) {
            return;
        }
        synchronized (PIDS) {
            String key = pkgKey(pkg, userId);
            Set<Integer> set = PIDS.get(key);
            if (set == null) {
                set = new HashSet<>();
                PIDS.put(key, set);
            }
            set.add(pid);
        }
    }

    private static String pkgKey(String pkg, int userId) {
        return userId == 0 ? pkg : pkg + "@" + userId;
    }

    /** pid 仍存活且 uid 对得上（防止 pid 复用后误冻别的进程）。 */
    private static boolean pidAlive(int pid, int uid) {
        String status = readText(new File("/proc/" + pid + "/status"));
        return !status.isEmpty() && parseUid(status) == uid;
    }

    /** 全量扫 /proc 找该应用的进程：按进程名优先，匹配不到再退回同 uid 全部进程。 */
    private static List<Integer> scanPids(String pkg, int uid) {
        List<Integer> byName = new ArrayList<>();
        List<Integer> byUid = new ArrayList<>();
        File[] entries = new File("/proc").listFiles();
        if (entries == null) {
            return byName;
        }
        int self = android.os.Process.myPid();
        for (File dir : entries) {
            String name = dir.getName();
            if (name.isEmpty() || !Character.isDigit(name.charAt(0))) {
                continue;
            }
            int pid;
            try {
                pid = Integer.parseInt(name);
            } catch (NumberFormatException e) {
                continue;
            }
            if (pid == self) {
                continue;
            }
            String status = readText(new File(dir, "status"));
            if (status.isEmpty() || parseUid(status) != uid) {
                continue;
            }
            byUid.add(pid);
            // cmdline 是 NUL 分隔的：取第一个参数作为进程名
            String cmdline = readText(new File(dir, "cmdline"));
            int nul = cmdline.indexOf('\0');
            if (nul >= 0) {
                cmdline = cmdline.substring(0, nul);
            }
            cmdline = cmdline.trim();
            if (cmdline.equals(pkg) || cmdline.startsWith(pkg + ":")) {
                byName.add(pid);
            }
        }
        // 兜底只在「进程名一个都没命中」且该 uid 只属于本应用时启用：
        // 共享 uid（双开/系统组件）时整 uid 冻结会误伤别的应用。
        return byName.isEmpty() && !uidShared(uid, pkg) ? byUid : byName;
    }

    /** 该 uid 是否还属于其它包：查不到时按共享处理，宁可不兜底。 */
    private static boolean uidShared(int uid, String pkg) {
        try {
            Object ipm = Class.forName("android.app.AppGlobals")
                    .getMethod("getPackageManager").invoke(null);
            Method m = ipm.getClass().getMethod("getPackagesForUid", int.class);
            String[] pkgs = (String[]) m.invoke(ipm, uid);
            if (pkgs == null || pkgs.length == 0) {
                return true;
            }
            for (String p : pkgs) {
                if (!pkg.equals(p)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return true;
        }
    }

    private static int parseUid(String status) {
        for (String line : status.split("\n")) {
            if (!line.startsWith("Uid:")) {
                continue;
            }
            String[] parts = line.trim().split("\\s+");
            if (parts.length >= 2) {
                try {
                    return Integer.parseInt(parts[1]);
                } catch (NumberFormatException ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    // ---------------- 开机能力自检 ----------------

    /**
     * 在 system_server 里实测四种方式：能否找到 cgroup、能否写、能否发信号、系统接口是否存在。
     * 结果给 App 用于「本机推荐方式」和弹窗禁选；拿真实 app 进程做写 0（解冻）测试，不会误冻。
     */
    static void writeCapabilityReport() {
        try {
            String boot = readText(new File("/proc/sys/kernel/random/boot_id")).trim();
            String enforce = readText(new File("/sys/fs/selinux/enforce")).trim();
            int[] sample = sampleApp();
            String v2 = "unknown";
            String v2path = "";
            if (sample != null) {
                String relative = cgroupRelativePath(sample[0]);
                if (relative == null || relative.isEmpty()) {
                    v2 = "no_path";
                } else {
                    File file = new File("/sys/fs/cgroup"
                            + (relative.startsWith("/") ? relative : "/" + relative),
                            "cgroup.freeze");
                    v2path = file.getAbsolutePath();
                    if (!file.exists()) {
                        v2 = "no_path";
                    } else {
                        // 读回当前值再写回原值验证可写性：不改变进程状态，且和真实冻结同一写入口
                        String current = readText(file).trim();
                        if (!"1".equals(current)) {
                            current = "0";
                        }
                        v2 = writeText(file, current) ? "ok" : "denied";
                    }
                }
            }
            String v1;
            String v1path = "";
            if (freezerMount() == null) {
                v1 = "no_mount";
            } else {
                scanV1();
                if (v1FrozenDir == null) {
                    v1 = "no_group";
                } else {
                    v1path = v1FrozenDir;
                    v1 = new File(v1FrozenDir, "cgroup.procs").canWrite() ? "ok" : "denied";
                }
            }
            String kill = sample == null ? "unknown"
                    : (signal(sample[0], 0) ? "ok" : "denied");
            String api = apiMethodAvailable() ? "ok" : "no_method";

            String text = "boot=" + boot + "\n"
                    + "selinux=" + ("1".equals(enforce) ? "enforcing" : "permissive") + "\n"
                    + "v2=" + v2 + "|" + v2path + "\n"
                    + "v1=" + v1 + "|" + v1path + "\n"
                    + "kill=" + kill + "\n"
                    + "api=" + api + "\n";
            File file = new File(CAP_PATH);
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "能力自检失败 " + t);
        }
    }

    /** 找一个可安全测试的普通应用进程（uid >= 10000，有 cgroup.freeze）。 */
    private static int[] sampleApp() {
        File[] entries = new File("/proc").listFiles();
        if (entries == null) {
            return null;
        }
        int self = android.os.Process.myPid();
        for (File dir : entries) {
            String name = dir.getName();
            if (name.isEmpty() || !Character.isDigit(name.charAt(0))) {
                continue;
            }
            int pid;
            try {
                pid = Integer.parseInt(name);
            } catch (NumberFormatException e) {
                continue;
            }
            if (pid == self) {
                continue;
            }
            int uid = parseUid(readText(new File(dir, "status")));
            if (uid < 10000) {
                continue;
            }
            String relative = cgroupRelativePath(pid);
            if (relative == null || relative.isEmpty()) {
                continue;
            }
            File freeze = new File("/sys/fs/cgroup"
                    + (relative.startsWith("/") ? relative : "/" + relative),
                    "cgroup.freeze");
            if (freeze.exists()) {
                return new int[]{pid, uid};
            }
        }
        return null;
    }

    // ---------------- 即停集合 ----------------

    private static void removeTomb(String pkg) {
        synchronized (TOMB) {
            if (TOMB.remove(pkg) != null) {
                flushTombState();
            }
        }
    }

    /** 把当前即停集合落盘：首行 boot id，后面每行 pkg|mode|pids。 */
    private static void flushTombState() {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("boot=")
                    .append(readText(new File("/proc/sys/kernel/random/boot_id")).trim())
                    .append('\n');
            int count = 0;
            for (Map.Entry<String, String[]> entry : TOMB.entrySet()) {
                if (count++ >= TOMB_MAX) {
                    break;
                }
                sb.append(entry.getKey()).append('|')
                        .append(entry.getValue()[0]).append('|')
                        .append(entry.getValue()[1]).append('\n');
            }
            File file = new File(STATUS_PATH);
            String content = sb.toString();
            // 内容没变就不写盘：看门狗每轮都会刷新一次，重复写纯属磨损闪存
            if (content.equals(lastFlushed) && file.exists()) {
                return;
            }
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
            lastFlushed = content;
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static String joinPids(List<Integer> pids) {
        StringBuilder sb = new StringBuilder();
        for (int pid : pids) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(pid);
        }
        return sb.toString();
    }

    // ---------------- 文件 ----------------

    private static boolean writeText(File file, String text) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String readText(File file) {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            int total = 0;
            // /proc/mounts 可能超过 8KB，留足空间避免找不到 freezer 挂载点
            while ((n = in.read(buffer)) > 0 && total < 131072) {
                out.write(buffer, 0, n);
                total += n;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }
}
