package com.jin.freeze.lite;

import android.app.ActivityManager;
import android.app.TaskStackListener;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shizuku UserService：以 shell(uid 2000) 身份常驻，负责「划卡冻结」与「锁屏冻结」。
 *
 * 实现与 Thanox lite 对齐：
 * 1. 划卡冻结：直接继承 android.app.TaskStackListener，用
 *    ActivityManager.getService().registerTaskStackListener(...) 注册；
 *    onTaskCreated / onTaskMovedToFront 维护 taskId → 包名映射，
 *    onTaskRemoved(taskId) 延时 200ms 后查表冻结（不解析 Parcel、不轮询、不查任务列表）。
 * 2. 锁屏冻结：服务进程内注册 SCREEN_OFF，按设定延时冻结。
 * 3. 冻结：进程 uid 已是 shell，直接调 IPackageManager 的
 *    setApplicationEnabledSetting / setPackagesSuspended，再 forceStopPackage，
 *    不再 fork pm 命令。
 * 4. 配置由凚主进程通过 AIDL 推过来；凚被冻结/杀进程不影响本服务。
 */
public class JinLiteService extends IJinLite.Stub {

    private static final String SELF_PKG = "com.jin.freeze";
    private static final long TASK_REMOVE_DELAY_MS = 200L;
    /** 与 SuspendDialog 一致：暂停弹窗的标题 / 正文 / 左下按钮。 */
    private static final String SUSPEND_TITLE = "应用已被凚冻结";
    private static final String SUSPEND_MESSAGE = "该应用已被凚暂停，左下角打开应用。";
    private static final String SUSPEND_BUTTON = "打开应用";
    private static final String SUSPEND_DIALOG_INFO = "android.content.pm.SuspendDialogInfo";

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-lite-freeze");
        t.setDaemon(true);
        return t;
    });
    /** taskId → 包名：onTaskCreated/onTaskMovedToFront 时补全，onTaskRemoved 时查表。 */
    private final Map<Integer, String> taskPkgs =
            Collections.synchronizedMap(new LinkedHashMap<>());
    /** taskId → 用户号：双开/分身靠它还原实例键，焦点回调没有包名信息时用。 */
    private final Map<Integer, Integer> taskUsers =
            Collections.synchronizedMap(new LinkedHashMap<>());

    private volatile Set<String> swipePkgs = Collections.emptySet();
    private volatile Set<String> lockPkgs = Collections.emptySet();
    private volatile Set<String> lockUnfreezePkgs = Collections.emptySet();
    private volatile Set<String> bgPkgs = Collections.emptySet();
    private volatile Set<String> whitelist = Collections.emptySet();
    private volatile boolean swipeEnabled;
    private volatile boolean lockEnabled;
    private volatile boolean lockUnfreezeEnabled;
    private volatile boolean bgEnabled;
    private volatile int lockDelaySeconds;
    private volatile int lockUnfreezeDelaySeconds;
    private volatile int bgDelaySeconds;
    private volatile boolean useSuspend;
    /** 免解中转：常驻进程监听任务栈，在应用间跳转前预先解冻显式目标。 */
    private static final String PDD_PKG = "com.xunmeng.pinduoduo";
    private static final String ALIPAY_PKG = "com.eg.android.AlipayGphone";
    /** 回冻调度参数与 LSPosed RefreezeScheduler 保持同一口径。 */
    private static final long RELAY_TIMER_POLL_MS = 1000L;
    private static final long RELAY_LAUNCH_GRACE_MS = 20_000L;
    private static final long RELAY_FOREGROUND_RETRY_MS = 60_000L;
    private static final long RELAY_UNKNOWN_RETRY_MS = 30_000L;
    private static final String RELAY_REQ_TMP = "/data/local/tmp/jin_lite/relay_req";
    private static final String RELAY_REQ_ROOT = "/data/system/jin_fast/relay_req";
    private volatile boolean relayEnabled;
    private volatile boolean jumpEnabled = true;
    private volatile int relayRefreezeSeconds = 2;
    private volatile Set<String> relayExceptions = Collections.emptySet();
    private volatile Set<String> relayFrozen = Collections.emptySet();
    /** 本次由中转解冻、正在托管回冻的目标包（仅主用户 0）。 */
    private final Set<String> relayThawed = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> relaySeenForeground = Collections.synchronizedSet(new HashSet<>());
    private final Map<String, Runnable> pendingRelayRefreeze =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Long> relayWakeStart =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile String relayForegroundPkg = "";
    private final Runnable relayReqPoll = new Runnable() {
        @Override
        public void run() {
            try {
                drainRelayRequest(new File(RELAY_REQ_TMP));
                drainRelayRequest(new File(RELAY_REQ_ROOT));
            } catch (Throwable ignored) {
            }
            handler.postDelayed(this, 500L);
        }
    };
    /** 用户标记为隐藏的实例键：划卡/锁屏不冻结它们（隐藏与冻结相互独立）。 */
    private volatile Set<String> hiddenPkgs = Collections.emptySet();
    /** 冻结保护：充电中 / 有通知时跳过本次冻结。 */
    private volatile boolean protectCharging;
    private volatile boolean protectNotify;
    private volatile long notifAt;
    private volatile Set<String> notifPkgs = Collections.emptySet();

    /** 退到后台的实例键 → 待执行的定时冻结（同一实例只排一个）。 */
    private final Map<String, Runnable> pendingBg =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private static final int MAX_PENDING_BG = 64;
    /** 当前前台实例键：到点前若又回到前台就跳过。 */
    private volatile String bgForegroundKey = "";

    private volatile String screenStatus = "未注册";
    private volatile String listenerStatus = "未注册";
    private volatile String lastEvent = "";

    private Runnable pendingLockFreeze;
    private Runnable pendingLockUnfreeze;
    /** 本次锁屏压制新冻住的实例键：解锁后只恢复这些，不动用户原本已冻结的应用。 */
    private final Set<String> lockFrozenKeys = new java.util.LinkedHashSet<>();
    private final Object lockSessionLock = new Object();
    /** 上一次屏幕点亮状态：照 Thanox DeviceStateLooper，每秒轮询 isInteractive 判灭屏。 */
    private volatile boolean lastInteractive = true;
    /** 上一次是否已真正解锁（亮屏但停在锁屏界面不算解锁）。 */
    private volatile boolean lastUnlocked = true;
    private final Runnable screenPoll = new Runnable() {
        @Override
        public void run() {
            boolean interactive = isInteractive();
            if (interactive != lastInteractive) {
                lastInteractive = interactive;
                if (interactive) {
                    cancelPendingLockFreeze();
                } else {
                    lastUnlocked = false;
                    cancelPendingLockUnfreeze();
                    onScreenOff();
                }
            }
            if (interactive) {
                boolean unlocked = !isKeyguardLocked();
                if (unlocked && !lastUnlocked) {
                    lastUnlocked = true;
                    cancelPendingLockFreeze();
                    onScreenUnlocked();
                } else if (!unlocked) {
                    lastUnlocked = false;
                    cancelPendingLockUnfreeze();
                }
            }
            handler.postDelayed(this, 1000L);
        }
    };

    /** 计划任务（定时冻结/定时解冻）：由凚写入，本服务每秒 tick 比对到点直接执行。 */
    private volatile java.util.List<LitePlan> plans = Collections.emptyList();
    /** 已执行过的计划：id → 本次触发时刻（防止同一分钟内重复触发）。 */
    private final Map<String, Long> planFired =
            Collections.synchronizedMap(new LinkedHashMap<String, Long>());

    private static final class LitePlan {
        String id = "";
        boolean freeze = true;
        java.util.List<String> keys = new java.util.ArrayList<>();
        String repeat = "daily";
        int hour = 8;
        int minute = 0;
        int year = 0;
        int month = 1;
        int day = 1;
        int weekdays = 31;
        boolean enabled = true;

        static LitePlan from(org.json.JSONObject o) {
            LitePlan p = new LitePlan();
            p.id = o.optString("id", "");
            p.freeze = !"unfreeze".equals(o.optString("action", ""));
            org.json.JSONArray a = o.optJSONArray("keys");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    String k = a.optString(i, "").trim();
                    if (!k.isEmpty() && !p.keys.contains(k)) {
                        p.keys.add(k);
                    }
                }
            }
            p.repeat = o.optString("repeat", "daily");
            if (!"once".equals(p.repeat) && !"weekly".equals(p.repeat)) {
                p.repeat = "daily";
            }
            p.hour = Math.max(0, Math.min(23, o.optInt("h", 8)));
            p.minute = Math.max(0, Math.min(59, o.optInt("m", 0)));
            p.year = o.optInt("y", 0);
            p.month = Math.max(1, Math.min(12, o.optInt("mo", 1)));
            p.day = Math.max(1, Math.min(31, o.optInt("d", 1)));
            p.weekdays = o.optInt("wd", 31) & 0x7F;
            if (p.weekdays == 0) {
                p.weekdays = 31;
            }
            p.enabled = o.optBoolean("enabled", true);
            return p;
        }

        long nextFire(long now) {
            java.util.Calendar at = java.util.Calendar.getInstance();
            at.setTimeInMillis(now);
            if ("once".equals(repeat)) {
                java.util.Calendar t = java.util.Calendar.getInstance();
                t.clear();
                t.set(Math.max(1970, year), Math.max(1, month) - 1, Math.max(1, day),
                        hour, minute, 0);
                long ts = t.getTimeInMillis();
                return ts > now ? ts : -1L;
            }
            at.set(java.util.Calendar.HOUR_OF_DAY, hour);
            at.set(java.util.Calendar.MINUTE, minute);
            at.set(java.util.Calendar.SECOND, 0);
            at.set(java.util.Calendar.MILLISECOND, 0);
            if ("daily".equals(repeat)) {
                if (at.getTimeInMillis() <= now) {
                    at.add(java.util.Calendar.DAY_OF_MONTH, 1);
                }
                return at.getTimeInMillis();
            }
            int mask = weekdays & 0x7F;
            if (mask == 0) {
                mask = 31;
            }
            for (int i = 0; i <= 7; i++) {
                java.util.Calendar cand = (java.util.Calendar) at.clone();
                cand.add(java.util.Calendar.DAY_OF_MONTH, i);
                if (cand.getTimeInMillis() <= now) {
                    continue;
                }
                int dow = cand.get(java.util.Calendar.DAY_OF_WEEK);
                int bit = dow == java.util.Calendar.SUNDAY ? 64 : (1 << (dow - java.util.Calendar.MONDAY));
                if ((mask & bit) != 0) {
                    return cand.getTimeInMillis();
                }
            }
            return -1L;
        }
    }

    private final Runnable planPoll = new Runnable() {
        @Override
        public void run() {
            try {
                runDuePlans();
            } catch (Throwable ignored) {
            }
            handler.postDelayed(this, 1000L);
        }
    };

    public JinLiteService() {
        this(currentApplication());
    }

    public JinLiteService(Context context) {
        this.context = context != null ? context : currentApplication();
        killSiblingServices();
        initScreenPoll();
        initTaskListener();
        handler.postDelayed(planPoll, 1000L);
        handler.postDelayed(relayReqPoll, 500L);
    }

    /** 计划任务分发：由凚同步过来（AIDL 或守护 config.json → syncPlans）。 */
    @Override
    public void syncPlans(String plansJson) {
        java.util.List<LitePlan> list = new java.util.ArrayList<>();
        try {
            org.json.JSONArray arr = new org.json.JSONArray(
                    plansJson == null || plansJson.trim().isEmpty() ? "[]" : plansJson);
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                LitePlan p = LitePlan.from(o);
                if (p.enabled && !p.keys.isEmpty()) {
                    list.add(p);
                }
            }
        } catch (Throwable t) {
            lastEvent = "syncPlans 解析失败:" + t;
        }
        plans = list;
    }

    /**
     * 当前已启用计划里下一次最近触发时刻（毫秒）；没有则返回 0。
     * afterMs 用未来时间可跳过已经到点/正在执行的那一次。
     */
    public long nextPlanFireAt(long afterMs) {
        java.util.List<LitePlan> snap = plans;
        if (snap.isEmpty()) {
            return 0L;
        }
        long earliest = Long.MAX_VALUE;
        for (LitePlan p : snap) {
            long fire = p.nextFire(afterMs);
            if (fire > 0 && fire < earliest) {
                earliest = fire;
            }
        }
        return earliest == Long.MAX_VALUE ? 0L : earliest;
    }

    /** 闹钟唤醒后立刻检查一次到期计划。 */
    public void runDuePlansNow() {
        runDuePlans();
    }

    private void runDuePlans() {
        java.util.List<LitePlan> snap = plans;
        if (snap.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        for (LitePlan p : snap) {
            long fire = p.nextFire(now - 90000L);
            if (fire <= 0 || fire > now + 2000L) {
                continue;
            }
            synchronized (planFired) {
                Long last = planFired.get(p.id);
                if (last != null && last == fire) {
                    continue;
                }
                planFired.put(p.id, fire);
            }
            executePlan(p);
        }
    }

    /**
     * 极速解冻：供 Root 常驻守护收到凚的请求文件后直接调用，不走 su / app_process。
     * 直接以进程内 binder 调 IPackageManager：撤暂停 + 启用（带 DONT_KILL_APP），几毫秒完成。
     */
    @Override
    public String fastUnfreeze(String pkg, int userId) {
        try {
            if (pkg == null || pkg.isEmpty()) {
                return "err:empty";
            }
            setSuspended(pkg, userId, false);
            // 暂停可能是旧版用 shell / root / 凚 等不同 suspender 发起的：撤不掉时按候选身份逐个试，
            // 直到系统真值里 FLAG_SUSPENDED 消失，避免拉起时仍弹「应用已被暂停」确认框。
            if (stillSuspended(pkg, userId)) {
                for (String candidate : new String[]{"com.android.shell", "root", SELF_PKG}) {
                    setSuspendedAs(pkg, userId, false, candidate);
                    if (!stillSuspended(pkg, userId)) {
                        break;
                    }
                }
            }
            if (stillSuspended(pkg, userId)) {
                return "err:still";
            }
            setEnabled(pkg, userId, true);
            lastEvent = "极速解冻 " + pkg;
            return "ok";
        } catch (Throwable t) {
            return "err:" + t;
        }
    }

    /** 应用当前是否仍带 FLAG_SUSPENDED（系统真值）。 */
    private boolean stillSuspended(String pkg, int userId) {
        try {
            android.content.pm.ApplicationInfo ai = context.getPackageManager()
                    .getApplicationInfo(pkg, 0);
            return ai != null && (ai.flags & 0x40000000) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 到点执行一条计划：直接走本进程已有的 IPackageManager 冻结/解冻方法。 */
    private void executePlan(final LitePlan p) {
        final boolean suspend = useSuspend;
        final Set<String> targets = new HashSet<>(p.keys);
        targets.remove(SELF_PKG);
        targets.removeAll(whitelist);
        if (targets.isEmpty()) {
            return;
        }
        io.execute(() -> {
            for (String key : targets) {
                int userId = userId(key);
                String pkg = packagePart(key);
                if (pkg == null || pkg.isEmpty()) {
                    continue;
                }
                // 隐藏应用与冻结相互独立：计划冻结不改隐藏项
                if (p.freeze && (hiddenPkgs.contains(key) || hiddenPkgs.contains(pkg))) {
                    continue;
                }
                if (p.freeze) {
                    if (alreadyFrozen(pkg, userId)) {
                        lastEvent = "计划:已冻结跳过 " + key;
                        continue;
                    }
                    if (suspend && userId == 0) {
                        setSuspended(pkg, userId, true);
                    } else {
                        setEnabled(pkg, userId, false);
                    }
                    forceStop(pkg, userId);
                    lastEvent = "计划冻结 " + key;
                } else {
                    setSuspended(pkg, userId, false);
                    setEnabled(pkg, userId, true);
                    lastEvent = "计划解冻 " + key;
                }
            }
        });
    }

    /**
     * 同一个 APK 每次重新 bind 都可能新起一个 :lite 进程，旧进程会带着旧配置继续跑：
     * 新实例起来时把同 uid、同进程名（:lite）的旧实例清掉，只保留自己。
     * app_process 守护（jin_lite / jin_bgtest）不在清理范围内。
     */
    private static void killSiblingServices() {
        try {
            // 只有 UserService 进程（:lite）负责清理；app_process 守护不参与，避免把 App 正在用的服务杀掉
            if (!isLiteServiceProcess()) {
                return;
            }
            int self = android.os.Process.myPid();
            File[] procs = new File("/proc").listFiles();
            if (procs == null) {
                return;
            }
            for (File dir : procs) {
                String name = dir.getName();
                if (name.isEmpty() || !Character.isDigit(name.charAt(0))) {
                    continue;
                }
                int pid;
                try {
                    pid = Integer.parseInt(name);
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (pid == self) {
                    continue;
                }
                String cmdline = readCmdline(dir);
                if (cmdline != null && cmdline.contains("com.jin.freeze:lite")) {
                    android.os.Process.sendSignal(pid, android.os.Process.SIGNAL_KILL);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 当前进程是不是 Shizuku UserService（进程名带 :lite）；app_process 守护不算。 */
    private static boolean isLiteServiceProcess() {
        String own = readCmdline(new File("/proc/self"));
        return own != null && own.contains(":lite");
    }

    private static String readCmdline(File procDir) {        try {
            File file = new File(procDir, "cmdline");
            if (!file.exists()) {
                return null;
            }
            byte[] data = new byte[256];
            java.io.FileInputStream in = new java.io.FileInputStream(file);
            int n = in.read(data);
            in.close();
            if (n <= 0) {
                return null;
            }
            return new String(data, 0, n, "UTF-8").trim();
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------- AIDL ----------------

    @Override
    public void syncConfig(String[] swipePkgs, String[] lockPkgs, String[] bgPkgs,
                           String[] whitelist, String[] hiddenPkgs,
                           boolean swipeEnabled, boolean lockEnabled, boolean bgEnabled,
                           int lockDelaySeconds, int bgDelaySeconds, boolean useSuspend,
                           boolean lockUnfreezeEnabled, int lockUnfreezeDelaySeconds,
                           String[] unfreezePkgs) {
        this.swipePkgs = toSet(swipePkgs);
        this.lockPkgs = toSet(lockPkgs);
        this.lockUnfreezePkgs = toSet(unfreezePkgs);
        this.bgPkgs = toSet(bgPkgs);
        this.whitelist = toSet(whitelist);
        this.hiddenPkgs = toSet(hiddenPkgs);
        this.swipeEnabled = swipeEnabled;
        this.lockEnabled = lockEnabled;
        this.lockUnfreezeEnabled = lockUnfreezeEnabled;
        this.bgEnabled = bgEnabled;
        this.lockDelaySeconds = Math.max(0, Math.min(300, lockDelaySeconds));
        this.lockUnfreezeDelaySeconds = Math.max(0, Math.min(300, lockUnfreezeDelaySeconds));
        this.bgDelaySeconds = Math.max(0, Math.min(300, bgDelaySeconds));
        this.useSuspend = useSuspend;
        if (!lockEnabled && pendingLockFreeze != null) {
            handler.removeCallbacks(pendingLockFreeze);
            pendingLockFreeze = null;
        }
        if (!lockUnfreezeEnabled) {
            cancelPendingLockUnfreeze();
            if (lastInteractive && lastUnlocked) {
                clearLockFrozen();
            }
        }
        if (!bgEnabled) {
            cancelAllPendingBg();
        }
        lastEvent = "config:swipe=" + this.swipePkgs.size() + ",lock=" + this.lockPkgs.size()
                + ",bg=" + this.bgPkgs.size()
                + ",delay=" + this.lockDelaySeconds + ",uDelay=" + this.lockUnfreezeDelaySeconds
                + ",uOn=" + this.lockUnfreezeEnabled
                + ",bgDelay=" + this.bgDelaySeconds
                + ",suspend=" + this.useSuspend;
    }

    @Override
    public void syncRelay(boolean relayEnabled, String[] relayExceptions,
                          String[] frozenPkgs, int refreezeSeconds) {
        int oldDelay = this.relayRefreezeSeconds;
        this.relayEnabled = relayEnabled;
        this.relayRefreezeSeconds = refreezeSeconds < 0 ? -1
                : Math.min(300, refreezeSeconds);
        this.relayExceptions = toSet(relayExceptions);
        this.relayFrozen = toSet(frozenPkgs);
        // 被移出冻结名单的目标不再托管
        synchronized (relayThawed) {
            java.util.Iterator<String> it = relayThawed.iterator();
            while (it.hasNext()) {
                String p = it.next();
                if (!relayTargetListed(p)) {
                    cancelRelayRefreeze(p);
                    relaySeenForeground.remove(p);
                    relayWakeStart.remove(p);
                    it.remove();
                }
            }
        }
        if (!relayEnabled && !jumpEnabled) {
            cancelAllRelayRefreeze();
            java.util.List<String> snap;
            synchronized (relayThawed) {
                snap = new java.util.ArrayList<>(relayThawed);
            }
            for (String p : snap) {
                refreezeRelayTarget(p);
            }
            return;
        }
        handler.post(() -> {
            String top = currentTopPackage();
            if (top != null && !top.isEmpty()) {
                relayForegroundPkg = top;
            }
            if (PDD_PKG.equals(top)
                    && jumpTargetAllowed(ALIPAY_PKG)) {
                thawRelayTarget(ALIPAY_PKG);
            }
            java.util.List<String> snap;
            synchronized (relayThawed) {
                snap = new java.util.ArrayList<>(relayThawed);
            }
            for (String t : snap) {
                if (relayKeepForeground(t, relayForegroundPkg)) {
                    if (relayForegroundPkg.equals(t)) {
                        relaySeenForeground.add(t);
                    }
                    cancelRelayRefreeze(t);
                } else if (oldDelay != relayRefreezeSeconds
                        || !pendingRelayRefreeze.containsKey(t)) {
                    scheduleRelayRefreeze(t);
                }
            }
        });
    }

    private void cancelRelayRefreeze(String pkg) {
        Runnable old = pendingRelayRefreeze.remove(pkg);
        if (old != null) {
            handler.removeCallbacks(old);
        }
    }

    private void cancelAllRelayRefreeze() {
        synchronized (pendingRelayRefreeze) {
            for (Runnable r : pendingRelayRefreeze.values()) {
                handler.removeCallbacks(r);
            }
            pendingRelayRefreeze.clear();
        }
    }

    private boolean relayTargetListed(String pkg) {
        return relayFrozen.contains(pkg) || relayFrozen.contains(pkg + "@0");
    }

    private boolean relayTargetAllowed(String pkg) {
        return relayEnabled && relayTargetListed(pkg)
                && !whitelist.contains(pkg);
    }

    /** 无感跳转：总开关开启时，所有冻结应用均可预解冻。 */
    private boolean jumpTargetAllowed(String pkg) {
        return jumpEnabled && relayTargetListed(pkg) && !whitelist.contains(pkg);
    }

    @Override
    public void syncJump(boolean enabled) {
        this.jumpEnabled = enabled;
        if (!enabled) {
            if (!relayEnabled) {
                cancelAllRelayRefreeze();
                java.util.List<String> snap;
                synchronized (relayThawed) {
                    snap = new java.util.ArrayList<>(relayThawed);
                }
                for (String p : snap) {
                    refreezeRelayTarget(p);
                }
            }
            return;
        }
        handler.post(() -> {
            String top = currentTopPackage();
            if (top != null && !top.isEmpty()) {
                onRelayForeground(top);
            }
        });
    }

    /** 当前这种情况下目标应保持解冻：目标自己在前台；支付宝由拼多多支付页拉起时也算。 */
    private boolean relayKeepForeground(String target, String front) {
        return target != null && (target.equals(front)
                || (ALIPAY_PKG.equals(target) && PDD_PKG.equals(front)));
    }

    private void markRelayWake(String pkg) {
        relayWakeStart.put(pkg, SystemClock.uptimeMillis());
    }

    /** 前台包变化：拼多多前台时预先解冻支付宝；托管目标退到后台后按回冻延时调度。 */

    private void onRelayForeground(String pkg) {
        if ((!relayEnabled && !jumpEnabled) || pkg == null || pkg.isEmpty()) {
            return;
        }
        relayForegroundPkg = pkg;
        if (PDD_PKG.equals(pkg)
                && jumpTargetAllowed(ALIPAY_PKG)) {
            thawRelayTarget(ALIPAY_PKG);
        }
        java.util.List<String> snap;
        synchronized (relayThawed) {
            snap = new java.util.ArrayList<>(relayThawed);
        }
        for (String target : snap) {
            if (!relayThawed.contains(target)) {
                continue;
            }
            if (relayKeepForeground(target, pkg)) {
                if (target.equals(pkg)) {
                    relaySeenForeground.add(target);
                }
                cancelRelayRefreeze(target);
            } else if (!pendingRelayRefreeze.containsKey(target)) {
                scheduleRelayRefreeze(target);
            }
        }
    }

    /** 隐式中继（RelayActivity）解冻并转发后，经请求文件通知常驻进程登记回冻托管。 */
    private void drainRelayRequest(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        java.util.List<String> pkgs = new java.util.ArrayList<>();
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) {
                    pkgs.add(line);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        } catch (Throwable ignored) {
        }
        for (String p : pkgs) {
            noteRelayThawed(p);
        }
    }

    private void noteRelayThawed(final String pkg) {
        if (pkg == null || pkg.isEmpty() || !relayEnabled || !relayTargetAllowed(pkg)) {
            return;
        }
        relayThawed.add(pkg);
        markRelayWake(pkg);
        lastEvent = "relay:登记 " + pkg;
        handler.post(() -> {
            String top = currentTopPackage();
            if (top != null && !top.isEmpty()) {
                relayForegroundPkg = top;
            }
            if (relayKeepForeground(pkg, relayForegroundPkg)) {
                if (pkg.equals(relayForegroundPkg)) {
                    relaySeenForeground.add(pkg);
                }
                cancelRelayRefreeze(pkg);
            } else if (!pendingRelayRefreeze.containsKey(pkg)) {
                scheduleRelayRefreeze(pkg);
            }
        });
    }

    private void thawRelayTarget(final String pkg) {
        io.execute(() -> {
            try {
                if (!jumpEnabled || !PDD_PKG.equals(relayForegroundPkg)
                        || !jumpTargetAllowed(pkg)) {
                    return;
                }
                if (!alreadyFrozen(pkg, 0)) {
                    return;
                }
                setSuspended(pkg, 0, false);
                setEnabled(pkg, 0, true);
                relayThawed.add(pkg);
                markRelayWake(pkg);
                lastEvent = "relay:解冻 " + pkg;
                handler.postDelayed(() -> {
                    if (!relayThawed.contains(pkg)) {
                        return;
                    }
                    if (relayKeepForeground(pkg, relayForegroundPkg)) {
                        return;
                    }
                    if (!pendingRelayRefreeze.containsKey(pkg)) {
                        scheduleRelayRefreeze(pkg);
                    }
                }, 800L);
            } catch (Throwable t) {
                lastEvent = "relay:解冻失败 " + t;
            }
        });
    }

    /**
     * 登记某托管目标的回冻检查。与 LSPosed RefreezeScheduler 同口径：
     * - -1 不回冻；
     * - 0 立即：前台期间不动，目标进过前台后一退后台就冻；没进过前台先给 20 秒启动宽限；
     * - 1-300 秒：退到后台后到点检查，仍在前台就继续等，确认不在前台才回冻。
     */
    private void scheduleRelayRefreeze(final String pkg, long overrideDelayMs) {
        if (!relayThawed.contains(pkg)) {
            return;
        }
        int delaySec = relayRefreezeSeconds;
        if (delaySec < 0 && overrideDelayMs < 0) {
            cancelRelayRefreeze(pkg);
            return;
        }
        cancelRelayRefreeze(pkg);
        final boolean immediate = delaySec == 0;
        if (delaySec < 0 && overrideDelayMs >= 0) {
            // 仅用于显式强制检查（例如禁用时），不参与普通回冻
        }
        long waitMs = overrideDelayMs >= 0
                ? overrideDelayMs
                : (immediate ? RELAY_TIMER_POLL_MS : delaySec * 1000L);
        final Runnable task = new Runnable() {
            @Override
            public void run() {
                pendingRelayRefreeze.remove(pkg);
                if (!relayThawed.contains(pkg)) {
                    return;
                }
                if (!relayEnabled && !jumpEnabled) {
                    refreezeRelayTarget(pkg);
                    return;
                }
                // relayForegroundPkg 由 TaskStackListener / 栈顶查询维护；取不到时保守等待
                String front = relayForegroundPkg;
                if (front == null || front.isEmpty()) {
                    String top = currentTopPackage();
                    if (top != null) {
                        front = top;
                        relayForegroundPkg = top;
                    }
                }
                if (front == null || front.isEmpty()) {
                    scheduleRelayRefreeze(pkg, RELAY_UNKNOWN_RETRY_MS);
                    return;
                }
                if (relayKeepForeground(pkg, front)) {
                    if (pkg.equals(front)) {
                        relaySeenForeground.add(pkg);
                    }
                    scheduleRelayRefreeze(pkg,
                            immediate ? RELAY_TIMER_POLL_MS : RELAY_FOREGROUND_RETRY_MS);
                    return;
                }
                if (immediate && !relaySeenForeground.contains(pkg)) {
                    Long start = relayWakeStart.get(pkg);
                    long now = SystemClock.uptimeMillis();
                    if (start != null && now - start < RELAY_LAUNCH_GRACE_MS) {
                        scheduleRelayRefreeze(pkg, RELAY_TIMER_POLL_MS);
                        return;
                    }
                }
                refreezeRelayTarget(pkg);
            }
        };
        pendingRelayRefreeze.put(pkg, task);
        handler.postDelayed(task, waitMs);
    }

    private void scheduleRelayRefreeze(String pkg) {
        scheduleRelayRefreeze(pkg, -1L);
    }

    private void refreezeRelayTarget(final String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        io.execute(() -> {
            try {
                if ((relayEnabled || jumpEnabled) && relayKeepForeground(pkg, relayForegroundPkg)) {
                    return;
                }
                if (alreadyFrozen(pkg, 0)) {
                    cleanupRelayTarget(pkg);
                    return;
                }
                if (!relayTargetListed(pkg)) {
                    cleanupRelayTarget(pkg);
                    return;
                }
                if (useSuspend) {
                    setSuspended(pkg, 0, true);
                } else {
                    setEnabled(pkg, 0, false);
                }
                forceStop(pkg, 0);
                cleanupRelayTarget(pkg);
                lastEvent = "relay:回冻 " + pkg;
            } catch (Throwable t) {
                lastEvent = "relay:回冻失败 " + t;
            }
        });
    }

    private void cleanupRelayTarget(String pkg) {
        relayThawed.remove(pkg);
        relaySeenForeground.remove(pkg);
        relayWakeStart.remove(pkg);
        cancelRelayRefreeze(pkg);
    }

    private String currentTopPackage() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager)
                    context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                java.util.List<android.app.ActivityManager.RunningTaskInfo> tasks =
                        am.getRunningTasks(1);
                if (tasks != null && !tasks.isEmpty()) {
                    android.app.ActivityManager.RunningTaskInfo info = tasks.get(0);
                    ComponentName cn = info.topActivity != null
                            ? info.topActivity : info.baseActivity;
                    if (cn != null && cn.getPackageName() != null) {
                        return cn.getPackageName();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return shellTopPackage();
    }

    /**
     * Shizuku 下服务以 shell 身份运行，RunningTaskInfo 的 topActivity/baseActivity
     * 取不到；dumpsys activity activities 在 shell 身份下仍能看到栈顶 Activity。
     */
    private String shellTopPackage() {
        try {
            Process p = new ProcessBuilder("sh", "-c",
                    "dumpsys activity activities 2>/dev/null | grep -m1 -E 'mResumedActivity|topResumedActivity|ResumedActivity'")
                    .redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            String pkg = null;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty()) continue;
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("\\su\\d+\\s+([A-Za-z0-9_.]+)/").matcher(line);
                if (m.find()) {
                    pkg = m.group(1);
                }
                break;
            }
            r.close();
            p.waitFor();
            return pkg;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public String status() {
        return "listener=" + listenerStatus + ";screen=" + screenStatus
                + ";swipe=" + swipePkgs.size() + ";lock=" + lockPkgs.size()
                + ";bg=" + bgPkgs.size()
                + ";relay=" + relayEnabled + "/" + relayThawed.size()
                + "/" + relayRefreezeSeconds
                + ";delay=" + lockDelaySeconds + ";bgDelay=" + bgDelaySeconds
                + ";last=" + lastEvent;
    }

    @Override
    public void syncProtect(boolean blockCharging, boolean blockNotify) {
        this.protectCharging = blockCharging;
        this.protectNotify = blockNotify;
    }

    /** 当前是否充电：电池服务优先，读不到再退回 sysfs。 */
    private boolean isChargingNow() {
        try {
            if (context != null) {
                android.os.BatteryManager bm = (android.os.BatteryManager)
                        context.getSystemService(Context.BATTERY_SERVICE);
                if (bm != null) {
                    return bm.isCharging();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            java.io.File status = new java.io.File("/sys/class/power_supply/battery/status");
            if (status.exists()) {
                byte[] data = new byte[64];
                java.io.FileInputStream in = new java.io.FileInputStream(status);
                int n = in.read(data);
                in.close();
                String text = new String(data, 0, Math.max(0, n), "UTF-8").trim();
                return text.contains("Charging") || text.contains("Full");
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** 该包是否有活跃通知：一次 dumpsys 取全部包名缓存 2 秒，失败按「没有」放行。 */
    private boolean hasNotificationNow(String pkg) {
        long now = android.os.SystemClock.elapsedRealtime();
        Set<String> cache = notifPkgs;
        if (now - notifAt < 2000L) {
            return cache.contains(pkg);
        }
        Set<String> out = new HashSet<>();
        try {
            Process p = new ProcessBuilder("sh", "-c",
                    "dumpsys notification --noredact 2>/dev/null | grep -o 'pkg=[^ ]*'")
                    .redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                String t = line.trim();
                if (t.startsWith("pkg=") && t.length() > 4) {
                    out.add(t.substring(4));
                }
            }
            r.close();
            p.waitFor();
        } catch (Throwable ignored) {
        }
        notifPkgs = out;
        notifAt = now;
        return out.contains(pkg);
    }

    // ---------------- 划卡冻结（照 Thanox） ----------------

    private void initTaskListener() {
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am == null) {
                listenerStatus = "失败:无 ActivityManager";
                return;
            }
            Class<?> listenerCls = Class.forName("android.app.ITaskStackListener");
            TaskStackListener listener = new TaskStackListener() {
                @Override
                public void onTaskCreated(int taskId, ComponentName componentName) {
                    if (componentName != null && componentName.getPackageName() != null) {
                        taskPkgs.put(taskId, componentName.getPackageName());
                    }
                }

                @Override
                public void onTaskMovedToFront(ActivityManager.RunningTaskInfo taskInfo) {
                    rememberTask(taskInfo);
                    onBgForeground(taskInfo);
                    String frontPkg = pkgOfTask(taskInfo);
                    if (frontPkg == null && taskInfo != null) {
                        frontPkg = taskPkgs.get(taskInfo.taskId);
                    }
                    // Shizuku（shell 身份）下 RunningTaskInfo 的组件字段可能被抹掉、
                    // 任务映射也可能是空的；退回 shell 可读的 dumpsys 栈顶包名。
                    if (frontPkg == null) {
                        frontPkg = currentTopPackage();
                    }
                    onRelayForeground(frontPkg);
                }

                @Override
                public void onTaskMovedToBack(ActivityManager.RunningTaskInfo taskInfo) {
                    rememberTask(taskInfo);
                    scheduleBg(taskInfo);
                }

                // 运行时 TaskStackListener 里有这个回调，编译期桩没声明，故不加 @Override
                public void onTaskFocusChanged(int taskId, boolean focused) {
                    String pkg = taskPkgs.get(taskId);
                    int userId = taskUsers.containsKey(taskId) ? taskUsers.get(taskId) : 0;
                    if (focused && pkg == null) {
                        pkg = currentTopPackage();
                        if (pkg != null) {
                            taskPkgs.put(taskId, pkg);
                        }
                    }
                    if (focused) {
                        String pkg2 = pkg != null ? pkg : currentTopPackage();
                        if (pkg2 != null) onRelayForeground(pkg2);
                    }
                    if (!bgEnabled) {
                        return;
                    }
                    if (pkg == null) {
                        return;
                    }
                    if (focused) {
                        String key = keyOf(pkg, userId);
                        bgForegroundKey = key;
                        cancelBg(key);
                    } else {
                        scheduleBgPkg(pkg, userId);
                    }
                }

                @Override
                public void onTaskRemoved(int taskId) {
                    handleTaskRemoved(taskId);
                }
            };
            am.getClass().getMethod("registerTaskStackListener", listenerCls)
                    .invoke(am, listener);
            listenerStatus = "已注册";
            // 服务启动前就已经在运行的任务不会再有 onTaskCreated：先补一份映射，
            // 否则它第一次退后台时会被当成「未知任务」而不触发
            seedRunningTasks();
        } catch (Throwable t) {
            listenerStatus = "失败:" + t;
            android.util.Log.w("JinLite", "registerTaskStackListener 失败", t);
        }
    }

    /** 把当前已有的任务补进 taskId → 包名/用户号映射。 */
    private void seedRunningTasks() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager)
                    context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return;
            }
            java.util.List<android.app.ActivityManager.RunningTaskInfo> tasks =
                    am.getRunningTasks(30);
            if (tasks == null) {
                return;
            }
            int count = 0;
            for (android.app.ActivityManager.RunningTaskInfo info : tasks) {
                if (info == null) {
                    continue;
                }
                ComponentName cn = info.topActivity != null
                        ? info.topActivity : info.baseActivity;
                if (cn != null && cn.getPackageName() != null) {
                    taskPkgs.put(info.taskId, cn.getPackageName());
                    taskUsers.put(info.taskId, userOfTask(info));
                    count++;
                }
            }
        } catch (Throwable t) {
        }
    }

    private void rememberTask(ActivityManager.RunningTaskInfo info) {
        if (info == null) {
            return;
        }
        ComponentName cn = info.baseActivity != null ? info.baseActivity : info.topActivity;
        if (cn != null && cn.getPackageName() != null) {
            taskPkgs.put(info.taskId, cn.getPackageName());
        }
        taskUsers.put(info.taskId, userOfTask(info));
    }

    /** 划卡：taskId 已被系统移除，200ms 后按名单决定是否冻结（与 Thanox 一致）。 */
    private void handleTaskRemoved(int taskId) {
        String pkg = taskPkgs.remove(taskId);
        taskUsers.remove(taskId);
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        cancelBgForPackage(pkg);
        final String target = pkg;
        handler.postDelayed(() -> {
            if (SELF_PKG.equals(target) || whitelist.contains(target)) {
                return;
            }
            boolean swipeTarget = swipeEnabled && swipePkgs.contains(target);
            // 后台定时名单内的应用划掉也立即处理，不需要额外开启划卡冻结（与 LSPosed 版一致）
            boolean bgTarget = bgEnabled && bgKeyFor(target, 0) != null;
            if (!swipeTarget && !bgTarget) {
                return;
            }
            lastEvent = "task_removed:" + target;
            freezePkgs(Collections.singleton(target), false);
        }, TASK_REMOVE_DELAY_MS);
    }

    // ---------------- 应用回后台定时冻结（走常驻服务，凚退出也生效） ----------------

    private static String pkgOfTask(ActivityManager.RunningTaskInfo info) {
        if (info == null) {
            return null;
        }
        ComponentName cn = info.baseActivity != null ? info.baseActivity : info.topActivity;
        return cn != null ? cn.getPackageName() : null;
    }

    /** RunningTaskInfo.userId（API 29+ 公开字段，取不到按主用户 0 处理）。 */
    private static int userOfTask(ActivityManager.RunningTaskInfo info) {
        try {
            return info.getClass().getField("userId").getInt(info);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String keyOf(String pkg, int userId) {
        return userId == 0 ? pkg : pkg + "@" + userId;
    }

    /** 回前台：取消该实例尚未到点的定时冻结。 */
    private void onBgForeground(ActivityManager.RunningTaskInfo info) {
        String pkg = pkgOfTask(info);
        if (pkg == null) {
            return;
        }
        String key = keyOf(pkg, userOfTask(info));
        bgForegroundKey = key;
        cancelBg(key);
    }

    /** 退到后台：按设定秒数排队；到点仍在后台就执行。 */
    private void scheduleBg(ActivityManager.RunningTaskInfo info) {
        if (!bgEnabled || info == null) {
            return;
        }
        String pkg = pkgOfTask(info);
        if (pkg == null) {
            // shell 身份下 RunningTaskInfo 的组件可能被抹掉，退回到 onTaskCreated 记录的映射
            pkg = taskPkgs.get(info.taskId);
        }
        if (pkg == null) {
            return;
        }
        scheduleBgPkg(pkg, userOfTask(info));
    }

    /** 后台定时冻结的核心排队逻辑：同一实例只排一个，到点再确认。 */
    private void scheduleBgPkg(String pkg, int userId) {
        final String key = bgKeyFor(pkg, userId);
        if (key == null) {
            return;
        }
        if (pendingBg.containsKey(key) || pendingBg.size() >= MAX_PENDING_BG) {
            return;
        }
        final String targetPkg = pkg;
        final int delay = bgDelaySeconds;
        final Runnable task = () -> {
            pendingBg.remove(key);
            try {
                if (!bgEnabled || key.equals(bgForegroundKey)) {
                    return;
                }
                if (bgKeyFor(targetPkg, userId) == null) {
                    return;
                }
                lastEvent = "bg:" + key;
                freezePkgs(Collections.singleton(key), false);
            } catch (Throwable t) {
                android.util.Log.w("JinLite", "后台定时执行失败: " + key, t);
            }
        };
        pendingBg.put(key, task);
        // 多等 600ms 让窗口切换动画走完，避免把正在退场的界面误判成已退后台
        handler.postDelayed(task, delay * 1000L + 600L);
    }

    private String bgKeyFor(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty() || SELF_PKG.equals(pkg)) {
            return null;
        }
        if (whitelist.contains(pkg)) {
            return null;
        }
        String key = keyOf(pkg, userId);
        if (bgPkgs.contains(key)) {
            return key;
        }
        return bgPkgs.contains(pkg) ? pkg : null;
    }

    private void cancelBg(String key) {
        if (key == null) {
            return;
        }
        Runnable pending = pendingBg.remove(key);
        if (pending != null) {
            handler.removeCallbacks(pending);
        }
    }

    private void cancelBgForPackage(String pkg) {
        java.util.List<String> keys = new java.util.ArrayList<>();
        synchronized (pendingBg) {
            keys.addAll(pendingBg.keySet());
        }
        for (String key : keys) {
            if (key.equals(pkg) || key.startsWith(pkg + "@")) {
                cancelBg(key);
            }
        }
    }

    private void cancelAllPendingBg() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        synchronized (pendingBg) {
            keys.addAll(pendingBg.keySet());
        }
        for (String key : keys) {
            cancelBg(key);
        }
    }

    // ---------------- 锁屏冻结（照 Thanox：每秒轮询 isInteractive） ----------------

    private void initScreenPoll() {
        lastInteractive = isInteractive();
        lastUnlocked = lastInteractive && !isKeyguardLocked();
        screenStatus = "轮询中";
        handler.postDelayed(screenPoll, 1000L);
    }

    private boolean isKeyguardLocked() {
        try {
            if (context != null) {
                android.app.KeyguardManager km = (android.app.KeyguardManager)
                        context.getSystemService(Context.KEYGUARD_SERVICE);
                if (km != null) {
                    return km.isKeyguardLocked();
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isInteractive() {
        try {
            if (context != null) {
                android.os.PowerManager pm = (android.os.PowerManager)
                        context.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    return pm.isInteractive();
                }
            }
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "power");
            Object power = Class.forName("android.os.IPowerManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            return (Boolean) power.getClass().getMethod("isInteractive").invoke(power);
        } catch (Throwable t) {
            return true;
        }
    }

    private void onScreenOff() {
        if (!lockEnabled) {
            return;
        }
        final Set<String> targets = new HashSet<>(lockPkgs);
        if (targets.isEmpty()) {
            return;
        }
        cancelPendingLockFreeze();
        pendingLockFreeze = () -> {
            pendingLockFreeze = null;
            if (!lockEnabled) {
                return;
            }
            lastEvent = "screen_off:freeze=" + targets.size();
            freezePkgs(targets, true);
        };
        if (lockDelaySeconds <= 0) {
            handler.post(pendingLockFreeze);
        } else {
            handler.postDelayed(pendingLockFreeze, lockDelaySeconds * 1000L);
        }
    }

    private void cancelPendingLockFreeze() {
        if (pendingLockFreeze != null) {
            handler.removeCallbacks(pendingLockFreeze);
            pendingLockFreeze = null;
        }
    }

    /** 真正解锁后：按「解锁后解冻」开关和延时，只恢复本次锁屏压制新冻住的应用。 */
    private void onScreenUnlocked() {
        cancelPendingLockUnfreeze();
        if (!lockUnfreezeEnabled) {
            clearLockFrozen();
            return;
        }
        synchronized (lockSessionLock) {
            if (lockFrozenKeys.isEmpty()) {
                return;
            }
        }
        final int delay = Math.max(0, Math.min(300, lockUnfreezeDelaySeconds));
        pendingLockUnfreeze = () -> {
            pendingLockUnfreeze = null;
            if (!lockUnfreezeEnabled || !lastInteractive || !lastUnlocked) {
                return;
            }
            runLockUnfreezeNow();
        };
        if (delay <= 0) {
            handler.post(pendingLockUnfreeze);
        } else {
            handler.postDelayed(pendingLockUnfreeze, delay * 1000L);
        }
    }

    private void cancelPendingLockUnfreeze() {
        if (pendingLockUnfreeze != null) {
            handler.removeCallbacks(pendingLockUnfreeze);
            pendingLockUnfreeze = null;
        }
    }

    private void clearLockFrozen() {
        synchronized (lockSessionLock) {
            lockFrozenKeys.clear();
        }
    }

    /** 锁屏压制实际新冻住一个应用时记入本次解锁恢复名单。 */
    private void recordLockFrozen(String key) {
        boolean unlockedNow;
        synchronized (lockSessionLock) {
            lockFrozenKeys.add(key);
            unlockedNow = lastInteractive && lastUnlocked;
        }
        if (unlockedNow) {
            // 冻结任务晚于解锁完成：补排一次解锁恢复，避免解锁后仍停留在冻结态
            handler.post(() -> {
                if (lastInteractive && lastUnlocked) {
                    onScreenUnlocked();
                }
            });
        }
    }

    private void runLockUnfreezeNow() {
        final java.util.List<String> keys;
        synchronized (lockSessionLock) {
            if (lockFrozenKeys.isEmpty()) {
                return;
            }
            keys = new java.util.ArrayList<>(lockFrozenKeys);
            lockFrozenKeys.clear();
        }
        io.execute(() -> {
            int okN = 0;
            for (String key : keys) {
                String pkg = packagePart(key);
                if (!lockUnfreezePkgs.contains(key) && !lockUnfreezePkgs.contains(pkg)) {
                    continue;
                }
                String result = fastUnfreeze(pkg, userId(key));
                if ("ok".equals(result)) {
                    okN++;
                }
            }
            lastEvent = "screen_on:unfreeze=" + okN + "/" + keys.size();
        });
    }

    // ---------------- 冻结执行（直接 Binder，不 fork pm） ----------------

    private void freezePkgs(Set<String> keys, boolean recordLock) {
        final boolean suspend = useSuspend;
        final Set<String> targets = new HashSet<>(keys);
        targets.remove(SELF_PKG);
        targets.removeAll(whitelist);
        if (targets.isEmpty()) {
            return;
        }
        io.execute(() -> {
            // 冻结保护：充电中整批跳过；有通知的逐个跳过（只判断本次，不补冻）
            final boolean chargingSkip = protectCharging && isChargingNow();
            for (String key : targets) {
                int userId = userId(key);
                String pkg = packagePart(key);
                if (chargingSkip) {
                    lastEvent = "保护:充电中跳过 " + key;
                    continue;
                }
                if (protectNotify && hasNotificationNow(pkg)) {
                    lastEvent = "保护:有通知跳过 " + key;
                    continue;
                }
                // 隐藏与冻结相互独立：用户标记隐藏的应用，划卡/锁屏不改它
                if (hiddenPkgs.contains(key) || hiddenPkgs.contains(pkg)) {
                    continue;
                }
                // 状态保持：已隐藏/暂停/停用的应用各按原状态，冻结入口不改变它们
                if (alreadyFrozen(pkg, userId)) {
                    continue;
                }
                boolean ok;
                if (suspend && userId == 0) {
                    ok = setSuspended(pkg, userId, true);
                } else {
                    ok = setEnabled(pkg, userId, false);
                }
                forceStop(pkg, userId);
                if (ok && recordLock) {
                    recordLockFrozen(key);
                }
            }
        });
    }

    /** 已隐藏 / 已暂停 / 已停用：都属于「已经冻住」，划卡/锁屏不再重复处理。 */
    private boolean alreadyFrozen(String pkg, int userId) {
        try {
            Object pm = packageManager();
            Method info = findMethod(pm, "getApplicationInfo", 2, 4);
            Method state = findMethod(pm, "getApplicationEnabledSetting", 1, 3);
            if (info == null || state == null) {
                return false;
            }
            Object app = info.invoke(pm, adapt(new Object[]{pkg, MATCH_UNINSTALLED, userId},
                    info.getParameterTypes()));
            if (app == null) {
                return true; // 查不到说明已经不在可用状态，跳过
            }
            int enabled = (Integer) state.invoke(pm, adapt(new Object[]{pkg, userId},
                    state.getParameterTypes()));
            if (enabled != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    && enabled != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                return true;
            }
            int flags = readInt(app, "flags");
            if ((flags & FLAG_SUSPENDED) != 0) {
                return true;
            }
            return (readInt(app, "privateFlags") & FLAG_HIDDEN) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** ApplicationInfo 的 int 字段（privateFlags 是隐藏字段，先找 public 字段再退到 getter）。 */
    private static int readInt(Object app, String name) {
        try {
            return app.getClass().getField(name).getInt(app);
        } catch (Throwable ignored) {
        }
        try {
            java.lang.reflect.Field field = app.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.getInt(app);
        } catch (Throwable ignored) {
        }
        try {
            String getter = "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            return (Integer) app.getClass().getMethod(getter).invoke(app);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** 隐藏应用模式的系统隐藏位（ApplicationInfo.privateFlags & 1）。 */
    private static final int FLAG_HIDDEN = 1;
    /** ApplicationInfo.FLAG_SUSPENDED：暂停冻结。 */
    private static final int FLAG_SUSPENDED = 1 << 30;
    /** 查隐藏应用必须带 MATCH_UNINSTALLED_PACKAGES，否则系统查不到被隐藏的包。 */
    private static final long MATCH_UNINSTALLED = 0x00002000L;

    /** IPackageManager.setApplicationEnabledSetting(pkg, state, flags, userId, callingPackage, 0)。 */
    private boolean setEnabled(String pkg, int userId, boolean enabled) {
        try {
            Object pm = packageManager();
            int state = enabled
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
            // 与 Xposed 侧 JinFreeze.setState 同一口径：启用时带 DONT_KILL_APP，
            // 否则 disable → enable 触发的 PMS 包变更 kill 会晚到，把刚拉起的进程一起杀，
            // 表现就是「桌面点冻结图标第一次没反应、第二次才起来」。冻结仍照常杀进程。
            int flags = enabled ? PackageManager.DONT_KILL_APP : 0;
            Method method = findMethod(pm, "setApplicationEnabledSetting", 5, 6);
            if (method == null) {
                lastEvent = "无 setApplicationEnabledSetting";
                return false;
            }
            method.invoke(pm, adapt(new Object[]{pkg, state, flags, userId, SELF_PKG, 0},
                    method.getParameterTypes()));
            return true;
        } catch (Throwable t) {
            lastEvent = "setEnabled 失败:" + t;
            android.util.Log.w("JinLite", "setEnabled(" + pkg + ") 失败", t);
            return false;
        }
    }

    /**
     * IPackageManager.setPackagesSuspendedAsUser(..., SuspendDialogInfo, ...)。
     *
     * 必须带 SuspendDialogInfo：不带时系统用默认弹窗，只有「确定」，
     * 左下角没有「打开应用」（中性按钮 + BUTTON_ACTION_UNSUSPEND）。
     * 参数按运行期真实签名摆放（7 参：…, info, callingPackage, userId；
     * 9 参：…, info, flags, suspendingPackage, suspendingUserId, targetUserId）。
     */
    private boolean setSuspended(String pkg, int userId, boolean suspended) {
        // 统一记在 com.android.shell 名下：即使服务以 root(0) 运行，之后切回 Shizuku(shell)
        // 或 pm unsuspend 也能直接撤销；写成凚包名会让 shell 通道无法解除暂停。
        return setSuspendedAs(pkg, userId, suspended, "com.android.shell");
    }

    private boolean setSuspendedAs(String pkg, int userId, boolean suspended, String caller) {
        try {
            Object pm = packageManager();
            Method method = findSuspendedMethod(pm);
            if (method == null) {
                return setEnabled(pkg, userId, false);
            }
            String name = method.getName();
            boolean asUser = "setPackagesSuspendedAsUser".equals(name);
            Object info = suspended ? buildSuspendDialogInfo() : null;
            Class<?>[] types = method.getParameterTypes();
            Object[] args = new Object[types.length];
            for (int i = 0; i < types.length; i++) {
                Class<?> type = types[i];
                if (type == String[].class) {
                    args[i] = new String[]{pkg};
                } else if (type == boolean.class) {
                    args[i] = suspended;
                } else if (type == int.class) {
                    // 9 参版本：i==5 是 flags，其余 userId 位置都填目标用户
                    args[i] = types.length >= 9 && i == 5 ? 0 : userId;
                } else if (SUSPEND_DIALOG_INFO.equals(type.getName())) {
                    args[i] = info;
                } else if (type == String.class) {
                    // 旧签名 setPackagesSuspended 的第 5 位是 dialogMessage，不是 caller
                    args[i] = !asUser && i == 4 ? SUSPEND_MESSAGE : caller;
                } else {
                    args[i] = null;
                }
            }
            method.invoke(pm, args);
            return true;
        } catch (Throwable t) {
            lastEvent = "setSuspended 失败:" + t;
            return false;
        }
    }

    /** 优先带 SuspendDialogInfo 的 AsUser 版本，没有才退回旧的 setPackagesSuspended。 */
    private static Method findSuspendedMethod(Object pm) {
        Method fallback = null;
        for (Method m : pm.getClass().getMethods()) {
            if ("setPackagesSuspendedAsUser".equals(m.getName())) {
                return m;
            }
            if ("setPackagesSuspended".equals(m.getName()) && fallback == null) {
                fallback = m;
            }
        }
        return fallback;
    }

    /** 反射构造系统暂停弹窗：标题 / 正文 / 左下「打开应用」+ 撤销暂停并启动。 */
    private static Object buildSuspendDialogInfo() {
        try {
            Class<?> infoCls = Class.forName(SUSPEND_DIALOG_INFO);
            Class<?> builderCls = Class.forName(SUSPEND_DIALOG_INFO + "$Builder");
            Object builder = builderCls.getConstructor().newInstance();
            builderCls.getMethod("setTitle", String.class).invoke(builder, SUSPEND_TITLE);
            builderCls.getMethod("setMessage", String.class).invoke(builder, SUSPEND_MESSAGE);
            builderCls.getMethod("setNeutralButtonText", String.class).invoke(builder, SUSPEND_BUTTON);
            int action = infoCls.getField("BUTTON_ACTION_UNSUSPEND").getInt(null);
            builderCls.getMethod("setNeutralButtonAction", int.class).invoke(builder, action);
            return builderCls.getMethod("build").invoke(builder);
        } catch (Throwable t) {
            // 拿不到 SuspendDialogInfo 就退回系统默认弹窗，至少暂停仍然生效
            android.util.Log.w("JinLite", "SuspendDialogInfo 构造失败", t);
            return null;
        }
    }

    /** 停用/暂停不会立刻结束已有进程，补一次 force-stop（IActivityManager.forceStopPackage）。 */
    private void forceStop(String pkg, int userId) {
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am == null) {
                return;
            }
            am.getClass().getMethod("forceStopPackage", String.class, int.class)
                    .invoke(am, pkg, userId);
        } catch (Throwable t) {
            lastEvent = "forceStop 失败:" + t;
            android.util.Log.w("JinLite", "forceStop(" + pkg + ") 失败", t);
        }
    }

    private static Object packageManager() throws Exception {
        IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "package");
        return Class.forName("android.content.pm.IPackageManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, binder);
    }

    private static Method findMethod(Object target, String name, int min, int max) {
        for (Method method : target.getClass().getMethods()) {
            if (name.equals(method.getName())
                    && method.getParameterCount() >= min
                    && method.getParameterCount() <= max) {
                return method;
            }
        }
        return null;
    }

    private static Object[] adapt(Object[] raw, Class<?>[] types) {
        Object[] args = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            Object value = i < raw.length ? raw[i] : 0;
            if (types[i] == int.class && value instanceof Number) {
                args[i] = ((Number) value).intValue();
            } else if (types[i] == long.class && value instanceof Number) {
                args[i] = ((Number) value).longValue();
            } else if (types[i] == boolean.class && value instanceof Boolean) {
                args[i] = value;
            } else if (value instanceof Integer && types[i] != int.class) {
                args[i] = value;
            } else {
                args[i] = value;
            }
        }
        return args;
    }

    private static int userId(String key) {
        int at = key.lastIndexOf('@');
        if (at > 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static String packagePart(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    private static Set<String> toSet(String[] arr) {
        Set<String> set = new HashSet<>();
        if (arr != null) {
            for (String s : arr) {
                if (s != null && !s.isEmpty()) {
                    set.add(s);
                }
            }
        }
        set.remove(SELF_PKG);
        return set;
    }

    /** 构造参数缺失时兜底：Shizuku 会优先调用 (Context) 构造，这里只防 null。 */
    private static Context currentApplication() {
        try {
            return (Context) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
        } catch (Throwable t) {
            return null;
        }
    }
}
