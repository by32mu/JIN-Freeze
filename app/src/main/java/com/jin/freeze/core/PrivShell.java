package com.jin.freeze.core;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import rikka.shizuku.Shizuku;

/**
 * 需要特权执行的命令统一入口：root 优先，没有 root 时走 Shizuku。
 * 两个通道都不可用时返回明确提示，不再静默失败。
 *
 * 判定口径：
 * - 只缓存「已通过」的结果；失败结果带 2.5s TTL，过期后下次调用会重新探测，
 *   避免授权管理器的弹窗还没点/刚拒绝一次就把整个进程永久钉死在「未授权」。
 * - 每次探测都记下最后的 Result，UI 可区分「超时」「被拒绝」「su 不存在」。
 */
public final class PrivShell {

    public enum Mode {
        ROOT, SHIZUKU, NONE
    }

    /** root 命令输出的逐行回调（在读取线程触发）：批量命令每处理完一个包就打一行，用来驱动真实进度。 */
    public interface LineListener {
        void onLine(String line);
    }

    public static final class Result {
        public final int code;
        public final String out;
        public final boolean timeout;

        Result(int code, String out, boolean timeout) {
            this.code = code;
            this.out = out;
            this.timeout = timeout;
        }
    }

    private static final Object LOCK = new Object();
    private static final long NONE_TTL_MS = 2500;
    private static volatile Mode cached;
    private static volatile long failedAt;
    private static volatile Result last;
    private static volatile boolean detecting;
    private static volatile Context appCtx;

    private PrivShell() {
    }

    /** 记下应用上下文：手动 Shizuku 判断安装状态时要用。 */
    public static void init(Context c) {
        if (c != null) {
            appCtx = c.getApplicationContext();
        }
    }

    /** 已探测到的通道；未探测过返回 null（UI 用，不触发阻塞探测）。 */
    public static Mode peek() {
        return cached;
    }

    /** 清掉缓存，下一次 mode() 会真正重新探测（授权完成后调用）。 */
    public static void reset() {
        synchronized (LOCK) {
            cached = null;
            failedAt = 0;
        }
    }

    public static boolean detecting() {
        return detecting;
    }

    /** 最近一次探测的原始结果，用于区分超时 / 拒绝。 */
    public static Result last() {
        return last;
    }

    /** 失败原因的人话说明。 */
    public static String failureHint() {
        Result r = last;
        if (r == null) {
            return "尚未检测";
        }
        if (r.timeout) {
            return "su 响应超时（授权弹窗可能还没确认）";
        }
        if (r.out == null || r.out.isEmpty()) {
            return "su 被拒绝或不可用";
        }
        return r.out;
    }

    /** 在 IO 线程调用：首次会尝试 su，失败再看 Shizuku。 */
    public static Mode mode() {
        return mode(false);
    }

    /** force=true：忽略已有结果立即重测（用户撤销 root / 改授权后用）。 */
    public static Mode mode(boolean force) {
        String pref = AuthMode.get();
        if (AuthMode.DHIZUKU.equals(pref)) {
            // Dhizuku 不提供 shell：统一返回 NONE，由 DhizukuGate.only() 接管暂停式冻结
            cached = Mode.NONE;
            return Mode.NONE;
        }
        Mode m = cached;
        // force 必须重新探测：否则用户撤掉 root 改授权 Shizuku 后，界面会一直停在 Root
        if (!force && (m == Mode.ROOT || m == Mode.SHIZUKU)) {
            return m;
        }
        synchronized (LOCK) {
            m = cached;
            if (!force && (m == Mode.ROOT || m == Mode.SHIZUKU)) {
                return m;
            }
            if (!force && m == Mode.NONE
                    && SystemClock.elapsedRealtime() - failedAt < NONE_TTL_MS) {
                return m;
            }
            detecting = true;
            try {
                if (AuthMode.ROOT.equals(pref) || AuthMode.ROOT_FAST.equals(pref)) {
                    cached = detectRootOnly();
                } else if (AuthMode.SHIZUKU.equals(pref)) {
                    cached = detectShizukuOnly();
                } else {
                    cached = detectAuto();
                }
                if (cached == Mode.NONE) {
                    failedAt = SystemClock.elapsedRealtime();
                }
            } finally {
                detecting = false;
            }
            return cached;
        }
    }

    /** 自动：Root → Shizuku。 */
    private static Mode detectAuto() {
        Result r = runLocal(new String[]{"su", "-c", "id"}, 8);
        last = r;
        if (rootOk(r)) {
            // 自动授权里的 Root 后端就是 Root极速；这里不改用户的授权偏好，仍保持「自动」
            return Mode.ROOT;
        }
        if (shizukuGranted()) {
            return Mode.SHIZUKU;
        }
        return Mode.NONE;
    }

    /** 手动 Root：只探测 su；明确未授权时回退自动授权。 */
    private static Mode detectRootOnly() {
        Result r = runLocal(new String[]{"su", "-c", "id"}, 8);
        last = r;
        if (rootOk(r)) {
            return Mode.ROOT;
        }
        // 超时可能只是授权弹窗还没点，保留手动选择；明确失败才回退
        if (r != null && r.timeout) {
            return Mode.NONE;
        }
        AuthMode.set(null, AuthMode.AUTO);
        AuthMode.noteFallback();
        return shizukuGranted() ? Mode.SHIZUKU : Mode.NONE;
    }

    /** 手动 Shizuku：只探测 Shizuku；明确不可用时回退自动授权。 */
    private static Mode detectShizukuOnly() {
        if (shizukuGranted()) {
            return Mode.SHIZUKU;
        }
        boolean installed = false;
        boolean running = false;
        try {
            installed = appCtx != null && ShizukuGate.installed(appCtx);
            running = Shizuku.pingBinder();
        } catch (Throwable ignored) {
        }
        // 未安装，或服务在跑但权限被撤销：回退自动；服务暂未启动则保留手动选择
        if (!installed || running) {
            AuthMode.set(null, AuthMode.AUTO);
            AuthMode.noteFallback();
            return detectAuto();
        }
        return Mode.NONE;
    }

    private static boolean rootOk(Result r) {
        return r != null && r.out != null && r.out.contains("uid=0");
    }

    public static boolean available() {
        Mode m = mode();
        return m != Mode.NONE;
    }

    /**
     * 当前特权通道是否以 uid 0 执行：root，或「以 root 身份运行的 Shizuku」。
     * 这两种情况下 pm suspend 会把 suspendingPackage 记成 root（或本应用包名），
     * 必须改走 app_process CLI 才能保证暂停身份可撤销。
     */
    public static boolean rootLike() {
        Mode m = mode();
        if (m == Mode.ROOT) {
            return true;
        }
        if (m != Mode.SHIZUKU) {
            return false;
        }
        try {
            return Shizuku.getUid() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 组件级「可操作」的通道名：Root / root 身份的 Shizuku —— 只有这两种能改组件状态，
     * 返回名字给组件页写「X可操作，请谨慎操作」；其余通道返回空串（另走只读提示）。
     * 2026-12-09 用户要求：能操作时也要写一行，按当前权限显示对应通道名。
     */
    public static String componentOperableLabel() {
        Mode m = mode();
        if (m == Mode.ROOT) {
            return "Root";
        }
        if (m == Mode.SHIZUKU && rootLike()) {
            return "Shizuku(Root)";
        }
        return "";
    }

    /**
     * 组件级操作受限的通道名：Shizuku（shell 身份）和 Dhizuku 都改不了组件状态，
     * 返回名字给页面写「只可预览，无法操作」；Root、root 身份的 Shizuku 返回空串（不提示）。
     */
    public static String componentLimitedLabel() {
        Mode m = mode();
        if (m == Mode.ROOT) {
            return "";
        }
        if (m == Mode.SHIZUKU) {
            return rootLike() ? "" : "Shizuku";
        }
        if (AuthMode.isDhizuku(appCtx)) {
            return "Dhizuku";
        }
        return "";
    }

    public static String label() {
        String pref = AuthMode.get();
        if (AuthMode.ROOT.equals(pref)) {
            return "Root";
        }
        if (AuthMode.ROOT_FAST.equals(pref)) {
            return "Root极速";
        }
        if (AuthMode.SHIZUKU.equals(pref)) {
            return "Shizuku";
        }
        if (AuthMode.DHIZUKU.equals(pref)) {
            return "Dhizuku";
        }
        Mode m = cached;
        if (m == null) {
            return "检测中";
        }
        switch (m) {
            case ROOT:
                return "root";
            case SHIZUKU:
                return "Shizuku";
            default:
                return "未激活";
        }
    }

    /** 选择器用：无视当前偏好探测 Root，成功会同步更新最近一次探测结果。 */
    public static boolean probeRoot() {
        Result r = runLocal(new String[]{"su", "-c", "id"}, 8);
        last = r;
        return rootOk(r);
    }

    /** 选择器用：无视当前偏好探测 Shizuku 是否真的可执行。 */
    public static boolean probeShizuku() {
        return shizukuGranted();
    }

    public static Result exec(String cmd, int timeoutSeconds) {
        return exec(cmd, timeoutSeconds, null);
    }

    /** 书签/快捷方式热路径用：按已保存授权偏好直接走通道，不做 su -c id 预探测。 */
    public static boolean prefersShizuku() {
        if (cached == Mode.SHIZUKU) {
            return true;
        }
        if (cached == Mode.ROOT) {
            return false;
        }
        return AuthMode.SHIZUKU.equals(AuthMode.get());
    }

    /**
     * 快捷方式冷启动快路径：非 Shizuku 偏好直接执行 su -c 命令，省掉每次冷启动
     * 「su -c id」探测（90da6fe 实测 102ms）；执行失败再回退完整 mode() 探测，
     * 不影响未 root 设备自动落到 Shizuku / 授权变更后的回退。
     */
    public static Result execFast(String cmd, int timeoutSeconds) {
        String pref = AuthMode.get();
        if (AuthMode.DHIZUKU.equals(pref)) {
            return new Result(-1, "当前授权方式为 Dhizuku，不支持 shell 命令", false);
        }
        if (AuthMode.SHIZUKU.equals(pref) || cached == Mode.SHIZUKU) {
            if (cached == Mode.SHIZUKU) {
                return runShizuku(cmd, timeoutSeconds);
            }
            return exec(cmd, timeoutSeconds, null);
        }
        Result r = runLocal(new String[]{"su", "-c", cmd}, timeoutSeconds);
        if (r != null && r.code == 0) {
            cached = Mode.ROOT;
            last = r;
            return r;
        }
        // 没 root / 用户在 Shizuku 弹窗拒绝：回退完整探测（自动模式会接着走 Shizuku）
        return exec(cmd, timeoutSeconds, null);
    }

    /**
     * root 优先执行，失败再回退到当前授权方式（兼容自选 Shizuku / 自动授权）：
     * 清理系统预览缓存这类必须 root 才能访问 /data/system_ce 的操作走这里；
     * 未 root 的机器会快速失败后按原通道执行，不会改变现有功能。
     */
    public static Result execRootFirst(String cmd, int timeoutSeconds) {
        Result r = runLocal(new String[]{"su", "-c", cmd}, timeoutSeconds);
        if (r != null && r.code == 0) {
            last = r;
            return r;
        }
        return exec(cmd, timeoutSeconds);
    }

    /** 同 exec；root 通道下每读到一行输出就回调 ll（Shizuku/Dhizuku 无法流式读，ll 不生效）。 */
    public static Result exec(String cmd, int timeoutSeconds, LineListener ll) {
        Mode m = mode();
        if (m == Mode.ROOT) {
            return runLocal(new String[]{"su", "-c", cmd}, timeoutSeconds, ll);
        }
        if (m == Mode.SHIZUKU) {
            return runShizuku(cmd, timeoutSeconds);
        }
        if (AuthMode.isDhizuku(null)) {
            return new Result(-1, "当前授权方式为 Dhizuku，不支持 shell 命令", false);
        }
        return new Result(-1, "未获得 root 或 Shizuku 权限", false);
    }

    private static boolean shizukuGranted() {
        try {
            // 必须以「用户在 Shizuku 弹窗里点过允许」为准：
            // 部分 ROM 把 API_V23 定为安装即授予，checkSelfPermission() 甚至服务端执行都会放行，
            // 但 Shizuku 的「应用管理」并没登记本应用，会出现「显示已授权却还要授权」的矛盾。
            if (!ShizukuGate.authorized()) {
                return false;
            }
            if (!Shizuku.pingBinder()) {
                return false;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            // 再真跑一条 id，确认服务端确实放行
            Result r = runShizuku("id", 4);
            return r.code == 0 && r.out != null && r.out.contains("uid=");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 读流放到独立线程，主线程只等 waitFor 的超时：
     * su 在等授权弹窗时 stdin/stdout 都不会 EOF，先读后等会导致永久卡死。
     */
    private static Result runLocal(String[] argv, int timeoutSeconds) {
        return runLocal(argv, timeoutSeconds, null);
    }

    private static Result runLocal(String[] argv, int timeoutSeconds, final LineListener ll) {
        Process p = null;
        try {
            p = new ProcessBuilder(argv).redirectErrorStream(true).start();
            final Process proc = p;
            final StringBuilder sb = new StringBuilder();
            final AtomicReference<Throwable> readError = new AtomicReference<>();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        synchronized (sb) {
                            sb.append(line).append('\n');
                        }
                        if (ll != null) {
                            try {
                                ll.onLine(line);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                } catch (Throwable e) {
                    readError.set(e);
                }
            });
            reader.setDaemon(true);
            reader.start();
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroy();
                String out;
                synchronized (sb) {
                    out = sb.toString();
                }
                return new Result(-1, out, true);
            }
            reader.join(500);
            if (readError.get() != null && sb.length() == 0) {
                return new Result(-1, readError.get().getClass().getSimpleName(), false);
            }
            String out;
            synchronized (sb) {
                out = sb.toString();
            }
            return new Result(p.exitValue(), out.trim(), false);
        } catch (Exception e) {
            if (p != null) {
                p.destroy();
            }
            return new Result(-1, e.getClass().getSimpleName() + ": " + e.getMessage(), false);
        }
    }

    /**
     * 等进程退出。不能用 Process#waitFor(long, TimeUnit)：Shizuku 的远程进程把该方法
     * 的服务端异常映射成了 IllegalArgumentException（进程还活着时 exitValue 抛的
     * IllegalThreadStateException 经 Binder 变成 IAE），父类默认实现的 catch 抓不到，
     * 会直接冒泡成「执行失败」，但命令其实已经成功。
     * 这里自己轮询 exitValue()，IAE 与 ITSE 都当成「还没退出」。
     */
    private static boolean awaitExit(Process p, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (true) {
            try {
                p.exitValue();
                return true;
            } catch (IllegalArgumentException stillRunning) {
                // IllegalThreadStateException 是它的子类，统一按「进程还活着」处理
            } catch (Throwable t) {
                return false;
            }
            if (SystemClock.elapsedRealtime() >= deadline) {
                return false;
            }
            SystemClock.sleep(50);
        }
    }

    private static Result runShizuku(String cmd, int timeoutSeconds) {
        Process p = null;
        try {
            p = Shizuku.newProcess(new String[]{"sh", "-c", cmd}, null, null);
            final Process proc = p;
            final StringBuilder err = new StringBuilder();
            Thread errReader = new Thread(() -> {
                try (InputStream es = proc.getErrorStream()) {
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(es, StandardCharsets.UTF_8));
                    String line;
                    while ((line = r.readLine()) != null) {
                        err.append(line).append('\n');
                    }
                } catch (Exception ignored) {
                }
            });
            errReader.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            if (!awaitExit(p, timeoutSeconds * 1000L)) {
                p.destroy();
                return new Result(-1, sb.toString(), true);
            }
            errReader.join(500);
            if (err.length() > 0) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(err);
            }
            return new Result(p.exitValue(), sb.toString().trim(), false);
        } catch (Throwable e) {
            if (p != null) {
                p.destroy();
            }
            return new Result(-1, "Shizuku 执行失败：" + e.getClass().getSimpleName(), false);
        }
    }
}


