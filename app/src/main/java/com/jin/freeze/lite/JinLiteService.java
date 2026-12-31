package com.jin.freeze.lite;

import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.RefreezeScheduler;

import android.app.ActivityManager;
import android.app.TaskStackListener;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import com.jin.freeze.core.StatsStore;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.ArrayList;
import java.util.List;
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

    /** 写入统计事件：uid 0 是 RootFlash 守护，其余（shell 2000）是 Shizuku 常驻服务。 */
    private String statChannel() {
        return android.os.Process.myUid() == 0 ? "rootflash" : "shizuku";
    }

    private String statPath() {
        return android.os.Process.myUid() == 0 ? StatsStore.PATH_ROOTFLASH : StatsStore.PATH_SHIZUKU;
    }

    private void statEvent(String key, String action, String trigger) {
        try {
            StatsStore.appendLine(statPath(), key, action, trigger, statChannel());
        } catch (Throwable ignored) {
        }
    }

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
    /** 快捷方式免解打开（RootFlash / Shizuku）：凚快捷方式 / 磁贴解冻后托管回冻。 */
    private static final String SHORTCUT_REQ_TMP = "/data/local/tmp/jin_lite/shortcut_req";
    private static final String SHORTCUT_REQ_ROOT = "/data/system/jin_fast/shortcut_req";
    private volatile boolean shortcutEnabled;
    private volatile int shortcutRefreezeSeconds = 0;
    private final Set<String> shortcutThawed = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> shortcutSeenForeground =
            Collections.synchronizedSet(new HashSet<>());
    private final Map<String, Runnable> pendingShortcutRefreeze =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, Long> shortcutWakeStart =
            Collections.synchronizedMap(new LinkedHashMap<>());
    private volatile String shortcutForegroundPkg = "";
    private final File relayReqTmpFile = new File(RELAY_REQ_TMP);
    private final File relayReqRootFile = new File(RELAY_REQ_ROOT);
    private final File shortcutReqTmpFile = new File(SHORTCUT_REQ_TMP);
    private final File shortcutReqRootFile = new File(SHORTCUT_REQ_ROOT);
    private final Runnable relayReqPoll = new Runnable() {
        @Override
        public void run() {
            try {
                drainRelayRequest(relayReqTmpFile);
                drainRelayRequest(relayReqRootFile);
                drainShortcutRequest(shortcutReqTmpFile);
                drainShortcutRequest(shortcutReqRootFile);
            } catch (Throwable ignored) {
            }
            handler.postDelayed(this, 500L);
        }
    };
    /** 隐藏应用实例键（保留配置字段；冻结与隐藏互不影响，不参与冻结过滤）。 */
    private volatile Set<String> hiddenPkgs = Collections.emptySet();
    // ---------------- 即停(Shizuku / RootFlash)：仅处理列表内尚未冻结、命中分组的应用 ----------------
    /** 状态与统计按身份分开：RootFlash 守护(uid=0)写 /data/system/jin_fast，Shizuku(shell)写 /data/local/tmp/jin_lite。 */
    private final String instantDir;
    private final String instantStatePath;
    private final String instantStatsPath;
    private static final long INSTANT_BG_DELAY_MS = 250L;
    private static final long INSTANT_SYSTEM_THAW_CONFIRM_MS = 1500L;
    private static final int INSTANT_STATS_MAX_KEEP = 40;
    private volatile boolean instantStopEnabled;
    private volatile Set<String> instantStopTargets = Collections.emptySet();
    /** RootFlash 守护（uid=0）才能直接写 cgroup.freeze；Shizuku(shell) 不具备该权限。 */
    private final boolean rootDaemon;
    /** Root 直冻（cgroup.freeze）当前实测可写；仅 rootDaemon 可能为 true。 */
    private volatile boolean instantCgroupAvailable;
    /** 当前设备是否只能走即止强停（系统冻结器与 Root cgroup 直冻都不可用）。 */
    private volatile boolean instantCompatDetected =
            android.os.Build.VERSION.SDK_INT < 34;
    /** 当前由即停冻住的主用户实例键（只包含 am freeze 成功且有进程的包）。 */
    private final Set<String> instantStopped = Collections.synchronizedSet(new LinkedHashSet<String>());
    /** 实例键 → 冻结当时的进程 pid 列表（逗号分隔）；每秒低频检测系统侧解冻。 */
    private final Map<String, String> instantPids =
            Collections.synchronizedMap(new HashMap<String, String>());
    /** 即停冻结方式：cgroup（Root 直冻）/ am（系统冻结）；进程重启后为空，按两种方式都尝试解冻。 */
    private final Map<String, String> instantFreezeModes =
            Collections.synchronizedMap(new HashMap<String, String>());
    private final Map<String, Runnable> pendingInstantBg =
            Collections.synchronizedMap(new LinkedHashMap<String, Runnable>());
    private final Map<String, Long> instantThawSeen =
            Collections.synchronizedMap(new HashMap<String, Long>());
    private final Object instantStatsLock = new Object();
    private final Map<String, List<Long>> instantThawStats =
            new LinkedHashMap<String, List<Long>>();
    private volatile boolean instantThawCheckRunning;
    /** 列表应用更新重新压制（RootFlash 守护通道）：快照 key -> 上次 lastUpdateTime。 */
    private volatile boolean refreezeUpdateEnabled;
    private volatile Map<String, Long> refreezeUpdateSnapshot = Collections.emptyMap();
    private final Set<String> refreezeUpdateHandled = Collections.synchronizedSet(new HashSet<>());
    private volatile int refreezeChangedSeq = -1;
    /** 冻结保护：充电中 / 有通知 / 正在前台时跳过本次冻结。 */
    private volatile boolean protectCharging;
    private volatile boolean protectNotify;
    private volatile boolean protectForeground;
    private volatile boolean protectVisible;
    private volatile boolean protectMusic;
    private volatile boolean protectRecording;
    private volatile boolean protectVpn;
    private volatile boolean protectAccessibility;
    private volatile long extraAt;
    private volatile int extraMask;
    private volatile Map<String, String> extraCache = Collections.emptyMap();
    private volatile long notifAt;
    private volatile Set<String> notifPkgs = Collections.emptySet();

    /** 统一前台状态：当前焦点任务键、最后一个真实应用键（凚在前台时保留）、可见应用键。 */
    private volatile String fgKey = "";
    private volatile String lastRealKey = "";
    private volatile String lastPairMainKey = "";
    private final java.util.concurrent.atomic.AtomicInteger fgResolveGen =
            new java.util.concurrent.atomic.AtomicInteger();
    private final ExecutorService fgIo = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-lite-fg");
        t.setDaemon(true);
        return t;
    });
    /** 主副应用关联：主实例键 → 副实例键列表。 */
    private volatile Map<String, java.util.List<String>> companionPairs = Collections.emptyMap();
    private volatile Set<String> shellPkgCache;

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
            // 复用现有每秒轮询，只在存在即停应用时检查其进程是否被系统提前解冻
            if (!instantStopped.isEmpty()) {
                checkInstantSystemThawAsync();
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
            boolean hasPlans = !plans.isEmpty();
            if (hasPlans) {
                try {
                    runDuePlans();
                } catch (Throwable ignored) {
                }
            }
            // 没有计划时降到 5 秒一次，syncPlans 收到计划会立刻唤醒回到每秒 tick
            handler.postDelayed(this, hasPlans ? 1000L : 5000L);
        }
    };

    public JinLiteService() {
        this(currentApplication());
    }

    public JinLiteService(Context context) {
        this.context = context != null ? context : currentApplication();
        rootDaemon = android.os.Process.myUid() == 0;
        instantDir = rootDaemon ? "/data/system/jin_fast" : "/data/local/tmp/jin_lite";
        instantStatePath = instantDir + "/instant_stop_state";
        instantStatsPath = instantDir + "/instant_stop_stats.json";
        killSiblingServices();
        initInstantStop();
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
        if (!list.isEmpty()) {
            // 空闲期轮询已降频，新同步到计划立即唤醒执行
            handler.removeCallbacks(planPoll);
            handler.post(planPoll);
        }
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
            String instantKey = keyOf(pkg, userId);
            if (instantStopped.contains(instantKey)) {
                String instantPidStr = instantPids.get(instantKey);
                boolean hadInstantPid = instantPidStr != null && !instantPidStr.trim().isEmpty();
                if (hadInstantPid) {
                    thawInstantStored(instantKey, instantPidStr, pkg);
                }
                forgetInstantStopped(instantKey);
            }
            boolean wasFrozen = alreadyFrozen(pkg, userId);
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
            if (wasFrozen) {
                statEvent(keyOf(pkg, userId), "unfreeze", "thaw");
            }
            return "ok";
        } catch (Throwable t) {
            return "err:" + t;
        }
    }

    // ---------------- 即停(Shizuku)：am freeze / am unfreeze + 进度统计 ----------------

    @Override
    public void syncInstantStop(boolean enabled, String[] targetPkgs) {
        Set<String> next = new HashSet<>();
        if (targetPkgs != null) {
            for (String s : targetPkgs) {
                if (s == null || s.trim().isEmpty()) {
                    continue;
                }
                String k = s.trim();
                if (userId(k) != 0 || SELF_PKG.equals(packagePart(k))) {
                    continue;
                }
                next.add(packagePart(k));
            }
        }
        Set<String> oldTargets = this.instantStopTargets;
        boolean wasEnabled = this.instantStopEnabled;
        boolean oldCompat = this.instantCompatDetected;
        boolean compat = refreshInstantCompat();
        this.instantStopTargets = Collections.unmodifiableSet(next);
        this.instantStopEnabled = enabled;
        if (!enabled) {
            cancelAllPendingInstantBg();
        }
        List<String> release = new ArrayList<>();
        synchronized (instantStopped) {
            for (String key : instantStopped) {
                String pkg = packagePart(key);
                if (!enabled || !next.contains(pkg) || whitelist.contains(pkg)
                        || !isStillListedForInstant(pkg)) {
                    release.add(key);
                }
            }
        }
        List<String[]> releaseFreeze = new ArrayList<>();
        for (String key : release) {
            String pidsStr = instantPids.get(key);
            String mode = instantFreezeModes.get(key);
            if (pidsStr != null && !pidsStr.trim().isEmpty()) {
                releaseFreeze.add(new String[]{key, pidsStr, mode == null ? "" : mode});
            }
            forgetInstantStopped(key);
        }
        if (!releaseFreeze.isEmpty()) {
            io.execute(() -> {
                for (String[] item : releaseFreeze) {
                    thawInstantWithMode(item[2], item[1], packagePart(item[0]));
                }
            });
        }
        lastEvent = "config:instant=" + (enabled ? next.size() : 0)
                + ",stopped=" + instantStopped.size();
        if (enabled != wasEnabled || !next.equals(oldTargets) || compat != oldCompat) {
            android.util.Log.i("JinLite", "instant_sync enabled=" + enabled
                    + " targets=" + next + " stopped=" + instantStopped.size()
                    + " mode=" + instantModeName());
        }
    }

    /** 守护进程即将停止（仅剩即停开关也被关掉）前，释放所有被即停冻住的应用。 */
    public void releaseAllInstantStopped() {
        cancelAllPendingInstantBg();
        List<String> keys = new ArrayList<>();
        List<String[]> freezeKeys = new ArrayList<>();
        synchronized (instantStopped) {
            keys.addAll(instantStopped);
            for (String key : keys) {
                String pidsStr = instantPids.get(key);
                if (pidsStr != null && !pidsStr.trim().isEmpty()) {
                    String mode = instantFreezeModes.get(key);
                    freezeKeys.add(new String[]{key, pidsStr, mode == null ? "" : mode});
                }
            }
            instantStopped.clear();
            instantPids.clear();
        }
        instantFreezeModes.clear();
        instantThawSeen.clear();
        persistInstantState();
        for (String[] item : freezeKeys) {
            thawInstantWithMode(item[2], item[1], packagePart(item[0]));
        }
        lastEvent = "instant_release_all=" + keys.size();
        if (!keys.isEmpty()) {
            android.util.Log.i("JinLite", "instant_release_all=" + keys);
        }
    }

    @Override
    public String thawInstant(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty() || userId != 0) {
            return "skip";
        }
        String key = keyOf(pkg, 0);
        if (!instantStopped.remove(key)) {
            return "skip";
        }
        String pidsStr = instantPids.remove(key);
        boolean hadPid = pidsStr != null && !pidsStr.trim().isEmpty();
        instantThawSeen.remove(key);
        persistInstantState();
        if (!hadPid) {
            instantFreezeModes.remove(key);
            lastEvent = "instant_thaw " + key + " compat";
            android.util.Log.i("JinLite", "instant_thaw " + key + " compat cleared");
            return "ok";
        }
        boolean ok = thawInstantStored(key, pidsStr, pkg);
        lastEvent = "instant_thaw " + key + (ok ? "" : " err");
        android.util.Log.i("JinLite", "instant_thaw " + key + " ok=" + ok);
        return ok ? "ok" : "err";
    }

    @Override
    public void clearInstantThawStats(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        synchronized (instantStatsLock) {
            instantThawStats.remove(key);
            persistInstantStatsLocked();
        }
        instantThawSeen.remove(key);
    }

    private void initInstantStop() {
        try {
            new File(instantDir).mkdirs();
        } catch (Throwable ignored) {
        }
        loadInstantState();
        loadInstantStats();
        if (rootDaemon) {
            instantCgroupAvailable = probeRootCgroupFreezeWritable();
        }
        refreshInstantCompat();
    }

    private static String readSmallFile(File file, int maxBytes) {
        try {
            if (file == null || !file.exists()) {
                return "";
            }
            // cgroup.freeze / proc 文件 stat size 为 0，不能按 length 分配缓冲，否则永远读到空串。
            byte[] data = new byte[Math.max(1, maxBytes)];
            java.io.FileInputStream in = new java.io.FileInputStream(file);
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            in.close();
            return new String(data, 0, off, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String currentBootId() {
        try {
            return readSmallFile(new File("/proc/sys/kernel/random/boot_id"), 128).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void writeTextFile(File file, String text) {
        try {
            File dir = file.getParentFile();
            if (dir != null) {
                dir.mkdirs();
            }
            File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
            java.io.FileOutputStream out = new java.io.FileOutputStream(tmp, false);
            out.write(text.getBytes("UTF-8"));
            out.flush();
            out.close();
            if (!tmp.renameTo(file)) {
                java.io.FileOutputStream direct = new java.io.FileOutputStream(file, false);
                direct.write(text.getBytes("UTF-8"));
                direct.flush();
                direct.close();
            }
        } catch (Throwable ignored) {
        }
    }

    private void loadInstantState() {
        synchronized (instantStopped) {
            instantStopped.clear();
            instantPids.clear();
            instantFreezeModes.clear();
            instantThawSeen.clear();
        }
        try {
            File f = new File(instantStatePath);
            if (!f.exists()) {
                return;
            }
            BufferedReader r = new BufferedReader(new FileReader(f));
            String bootLine = r.readLine();
            String boot = currentBootId();
            if (bootLine == null || !bootLine.startsWith("boot=")
                    || (!boot.isEmpty() && !bootLine.equals("boot=" + boot))) {
                r.close();
                writeTextFile(f, "boot=" + boot + "\n");
                return;
            }
            String line;
            while ((line = r.readLine()) != null) {
                String[] parts = line.trim().split("\\|", 2);
                if (parts.length < 2 || parts[0].isEmpty()) {
                    continue;
                }
                String key = parts[0].trim();
                if (userId(key) != 0 || SELF_PKG.equals(packagePart(key))) {
                    continue;
                }
                instantStopped.add(key);
                if (parts[1] != null && !parts[1].trim().isEmpty()) {
                    instantPids.put(key, parts[1].trim());
                }
            }
            r.close();
        } catch (Throwable ignored) {
        }
    }

    private void persistInstantState() {
        StringBuilder sb = new StringBuilder("boot=").append(currentBootId()).append('\n');
        synchronized (instantStopped) {
            for (String key : instantStopped) {
                String pids = instantPids.get(key);
                sb.append(key).append('|').append(pids == null ? "" : pids).append('\n');
            }
        }
        writeTextFile(new File(instantStatePath), sb.toString());
    }

    private void loadInstantStats() {
        synchronized (instantStatsLock) {
            instantThawStats.clear();
            try {
                File f = new File(instantStatsPath);
                if (!f.exists() || f.length() <= 0) {
                    return;
                }
                String text = readSmallFile(f, 256 * 1024);
                org.json.JSONObject root = new org.json.JSONObject(text);
                org.json.JSONObject stats = root.optJSONObject("stats");
                if (stats == null) {
                    return;
                }
                java.util.Iterator<String> it = stats.keys();
                while (it.hasNext()) {
                    String key = it.next();
                    org.json.JSONArray arr = stats.optJSONArray(key);
                    if (key == null || key.isEmpty() || arr == null) {
                        continue;
                    }
                    List<Long> times = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        long t = arr.optLong(i, 0L);
                        if (t > 0) {
                            times.add(t);
                        }
                    }
                    if (!times.isEmpty()) {
                        instantThawStats.put(key, times);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void persistInstantStatsLocked() {
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("boot", currentBootId());
            org.json.JSONObject stats = new org.json.JSONObject();
            for (Map.Entry<String, List<Long>> e : instantThawStats.entrySet()) {
                org.json.JSONArray arr = new org.json.JSONArray();
                for (Long t : e.getValue()) {
                    arr.put(t.longValue());
                }
                stats.put(e.getKey(), arr);
            }
            root.put("stats", stats);
            writeTextFile(new File(instantStatsPath), root.toString());
        } catch (Throwable ignored) {
        }
    }

    private void recordInstantSystemThaw(String key) {
        long now = System.currentTimeMillis();
        long cutoff = now - 60L * 60L * 1000L;
        synchronized (instantStatsLock) {
            List<Long> times = instantThawStats.get(key);
            if (times == null) {
                times = new ArrayList<>();
                instantThawStats.put(key, times);
            }
            times.add(now);
            while (!times.isEmpty() && times.get(0) < cutoff) {
                times.remove(0);
            }
            while (times.size() > INSTANT_STATS_MAX_KEEP) {
                times.remove(0);
            }
            persistInstantStatsLocked();
        }
        lastEvent = "instant_sys_thaw " + key;
        android.util.Log.i("JinLite", "instant_sys_thaw " + key);
    }

    private boolean isStillListedForInstant(String pkg) {
        return relayFrozen.contains(pkg) || relayFrozen.contains(pkg + "@0");
    }

    /** 返回可执行即停的包名（主用户纯包名）；不满足立即返回 null。 */
    private String instantKeyFor(String pkg, int userId) {
        if (!instantStopEnabled || pkg == null || pkg.isEmpty() || userId != 0
                || SELF_PKG.equals(pkg) || isOwnPackage(pkg) || isShellOnlyPackage(pkg)) {
            return null;
        }
        if (whitelist.contains(pkg)) {
            return null;
        }
        if (!isStillListedForInstant(pkg)) {
            return null;
        }
        return instantStopTargets.contains(pkg) ? pkg : null;
    }

    /** 应用进入前台：取消待执行的即停任务；若处于即停则立即解除进程冻结。 */
    private void onInstantForeground(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        cancelPendingInstantBg(key);
        if (!instantStopped.remove(key)) {
            return;
        }
        String pidsStr = instantPids.remove(key);
        boolean hadPid = pidsStr != null && !pidsStr.trim().isEmpty();
        instantThawSeen.remove(key);
        persistInstantState();
        if (!hadPid) {
            instantFreezeModes.remove(key);
            lastEvent = "instant_fg_thaw " + key + " compat";
            android.util.Log.i("JinLite", "instant_fg_thaw " + key + " compat cleared");
            return;
        }
        final String pkg = packagePart(key);
        final String pidsFinal = pidsStr;
        io.execute(() -> {
            boolean ok = thawInstantStored(key, pidsFinal, pkg);
            lastEvent = "instant_fg_thaw " + key + (ok ? "" : " err");
            android.util.Log.i("JinLite", "instant_fg_thaw " + key + " ok=" + ok);
        });
    }

    private void scheduleInstantBg(String pkg, int userId) {
        final String key = instantKeyFor(pkg, userId);
        if (key == null || instantStopped.contains(key) || pendingInstantBg.containsKey(key)) {
            return;
        }
        final Runnable task = () -> {
            pendingInstantBg.remove(key);
            try {
                if (instantKeyFor(pkg, userId) == null || key.equals(fgKey)) {
                    return;
                }
                if (alreadyFrozen(pkg, userId)) {
                    forgetInstantStopped(key);
                    return;
                }
                io.execute(() -> freezeInstant(key));
            } catch (Throwable t) {
                android.util.Log.w("JinLite", "snapshot 即停失败 " + key, t);
            }
        };
        pendingInstantBg.put(key, task);
        handler.postDelayed(task, INSTANT_BG_DELAY_MS);
    }

    private void cancelPendingInstantBg(String key) {
        if (key == null) {
            return;
        }
        Runnable r = pendingInstantBg.remove(key);
        if (r != null) {
            handler.removeCallbacks(r);
        }
    }

    private void cancelAllPendingInstantBg() {
        synchronized (pendingInstantBg) {
            for (Runnable r : pendingInstantBg.values()) {
                handler.removeCallbacks(r);
            }
            pendingInstantBg.clear();
        }
    }

    private void forgetInstantStopped(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        cancelPendingInstantBg(key);
        boolean changed = instantStopped.remove(key);
        instantPids.remove(key);
        instantFreezeModes.remove(key);
        instantThawSeen.remove(key);
        if (changed) {
            persistInstantState();
        }
    }

    private void freezeInstant(String key) {
        if (!instantStopEnabled || !instantStopTargets.contains(key)) {
            return;
        }
        String pkg = packagePart(key);
        if (pkg.isEmpty() || key.equals(fgKey) || alreadyFrozen(pkg, 0)) {
            return;
        }
        if (instantStopped.contains(key)) {
            return;
        }
        // Root 直冻优先：不依赖系统冻结器开关，直接写 cgroup.freeze；Shizuku(shell) 无法写，跳过。
        if (rootDaemon) {
            List<String> prePids = pidof(pkg);
            if (!prePids.isEmpty() && freezeInstantByCgroup(prePids)) {
                if (!instantCgroupAvailable) {
                    instantCgroupAvailable = true;
                    instantCompatDetected = false;
                }
                recordInstantFrozen(key, prePids, "cgroup");
                return;
            }
        }
        if (refreshInstantCompat()) {
            freezeInstantCompat(key, pkg);
            return;
        }
        AmResult r = execAm("freeze", pkg);
        if (!r.ok) {
            lastEvent = "instant_freeze_fail " + key + " " + r.out;
            android.util.Log.w("JinLite", "instant_freeze_fail " + key + " " + r.out);
            // 系统冻结器实际不可用（如 HyperOS 关闭 cached_apps_freezer）：自动回退即止强停
            instantCompatDetected = true;
            freezeInstantCompat(key, pkg);
            return;
        }
        List<String> pids = pidof(pkg);
        if (pids.isEmpty()) {
            // 没有运行中的进程，不留下冻结标记
            execAm("unfreeze", pkg);
            lastEvent = "instant_skip_noprocess " + key;
            return;
        }
        recordInstantFrozen(key, pids, "am");
    }

    private void recordInstantFrozen(String key, List<String> pids, String mode) {
        StringBuilder pidsStr = new StringBuilder();
        for (int i = 0; i < pids.size(); i++) {
            if (i > 0) {
                pidsStr.append(',');
            }
            pidsStr.append(pids.get(i));
        }
        instantStopped.add(key);
        instantPids.put(key, pidsStr.toString());
        instantFreezeModes.put(key, mode);
        instantThawSeen.remove(key);
        persistInstantState();
        lastEvent = "cgroup".equals(mode)
                ? "instant_freeze " + key + " cgroup"
                : "instant_freeze " + key;
        android.util.Log.i("JinLite", "instant_freeze " + key + " mode=" + mode
                + " pids=" + pidsStr);
    }

    /** Root 直冻：逐个进程写 cgroup.freeze=1，全部成功才算冻住；失败回滚，避免半冻状态。 */
    private static boolean freezeInstantByCgroup(List<String> pids) {
        List<String> frozen = new ArrayList<>();
        for (String pid : pids) {
            if (!writeCgroupFreeze(pid, true)) {
                for (String done : frozen) {
                    writeCgroupFreeze(done, false);
                }
                return false;
            }
            if (!waitCgroupFreezeState(pid, "1", 220L)) {
                writeCgroupFreeze(pid, false);
                for (String done : frozen) {
                    writeCgroupFreeze(done, false);
                }
                return false;
            }
            frozen.add(pid);
        }
        return !frozen.isEmpty();
    }

    private static boolean waitCgroupFreezeState(String pid, String expected, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        while (true) {
            String state = processFreezeState(pid);
            if (expected.equals(state)) {
                return true;
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                return false;
            }
            try {
                Thread.sleep(10L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return expected.equals(processFreezeState(pid));
            }
        }
    }

    private static boolean writeCgroupFreeze(String pid, boolean freeze) {
        File f = cgroupFreezeFile(pid);
        return f != null && f.exists() && writeCgroupFreezeFile(f, freeze ? "1" : "0");
    }

    private static File cgroupFreezeFile(String pid) {
        if (pid == null || pid.isEmpty()) {
            return null;
        }
        String cgPath = null;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/" + pid + "/cgroup"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("0::")) {
                    cgPath = line.substring(3).trim();
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        if (cgPath == null || cgPath.isEmpty()) {
            return null;
        }
        if (!cgPath.startsWith("/")) {
            cgPath = "/" + cgPath;
        }
        return new File("/sys/fs/cgroup" + cgPath, "cgroup.freeze");
    }

    private static boolean writeCgroupFreezeFile(File f, String value) {
        try (FileOutputStream out = new FileOutputStream(f, false)) {
            out.write(value.getBytes("UTF-8"));
            out.flush();
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean probeRootCgroupFreezeWritable() {
        for (String pid : pidof(SELF_PKG)) {
            if (probeCgroupWritablePid(pid)) {
                return true;
            }
        }
        File[] entries = new File("/proc").listFiles();
        if (entries != null) {
            int checked = 0;
            for (File entry : entries) {
                String name = entry.getName();
                if (!name.matches("\\d+") || name.equals(String.valueOf(android.os.Process.myPid()))) {
                    continue;
                }
                if (probeCgroupWritablePid(name)) {
                    return true;
                }
                if (++checked >= 160) {
                    break;
                }
            }
        }
        return false;
    }

    private static boolean probeCgroupWritablePid(String pid) {
        File f = cgroupFreezeFile(pid);
        if (f == null || !f.exists() || !"0".equals(readSmallFile(f, 16).trim())) {
            return false;
        }
        // 写 0 到本就未冻结的进程，无状态副作用，用来验证 Root 对该 cgroup.freeze 真有写权限。
        return writeCgroupFreezeFile(f, "0");
    }

    /** 解冻记录：Root 直冻先写 cgroup.freeze=0；按记录模式决定是否还需要 am unfreeze。 */
    private boolean thawInstantStored(String key, String pidsStr, String pkg) {
        String mode = instantFreezeModes.remove(key);
        return thawInstantWithMode(mode, pidsStr, pkg);
    }

    private boolean thawInstantWithMode(String mode, String pidsStr, String pkg) {
        boolean cgroupOk = false;
        boolean anyAlive = false;
        if (rootDaemon && pidsStr != null && !pidsStr.trim().isEmpty()) {
            for (String pid : pidsStr.split(",")) {
                pid = pid.trim();
                if (pid.isEmpty()) {
                    continue;
                }
                if (new File("/proc/" + pid).exists()) {
                    anyAlive = true;
                    if (writeCgroupFreeze(pid, false)) {
                        cgroupOk = true;
                    }
                }
            }
        }
        if ("cgroup".equals(mode)) {
            return cgroupOk || !anyAlive;
        }
        AmResult r = execAm("unfreeze", pkg);
        return cgroupOk || r.ok || !anyAlive;
    }

    private String instantModeName() {
        if (instantCompatDetected) {
            return "stop";
        }
        if (rootDaemon && instantCgroupAvailable) {
            return "cgroup";
        }
        return "freeze";
    }

    /** Android 14 以下没有 am freeze：退后台时用 shell 的 force-stop 强停，回前台只清记录。 */
    private void freezeInstantCompat(String key, String pkg) {
        List<String> pids = pidof(pkg);
        if (pids.isEmpty()) {
            lastEvent = "instant_skip_noprocess " + key;
            android.util.Log.i("JinLite", "instant_skip_noprocess " + key + " compat");
            return;
        }
        if (!forceStopInstant(pkg)) {
            lastEvent = "instant_stop_fail " + key;
            android.util.Log.w("JinLite", "instant_stop_fail " + key);
            return;
        }
        StringBuilder pidsStr = new StringBuilder();
        for (int i = 0; i < pids.size(); i++) {
            if (i > 0) {
                pidsStr.append(',');
            }
            pidsStr.append(pids.get(i));
        }
        instantStopped.add(key);
        // 兼容模式进程已被强停，不写 pid，避免系统解冻检测误判。
        instantPids.remove(key);
        instantThawSeen.remove(key);
        persistInstantState();
        lastEvent = "instant_stop_compat " + key;
        android.util.Log.i("JinLite", "instant_stop_compat " + key + " pids=" + pidsStr);
    }

    private boolean hasInstantPid(String key) {
        String pids = instantPids.get(key);
        return pids != null && !pids.trim().isEmpty();
    }

    private static boolean probeInstantFreezerEnabled() {
        if (android.os.Build.VERSION.SDK_INT < 34) {
            return false;
        }
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am != null) {
                Object enabled = am.getClass().getMethod("isAppFreezerEnabled").invoke(am);
                if (enabled instanceof Boolean) {
                    return (Boolean) enabled;
                }
            }
        } catch (Throwable t) {
            android.util.Log.w("JinLite", "instant freezer probe fail " + t);
        }
        return false;
    }

    /** 每次按系统冻结器实际状态决定即停/即止。 */
    private boolean refreshInstantCompat() {
        if (rootDaemon && instantCgroupAvailable) {
            instantCompatDetected = false;
            return false;
        }
        boolean compat = !probeInstantFreezerEnabled();
        instantCompatDetected = compat;
        return compat;
    }

    private boolean forceStopInstant(String pkg) {
        boolean invoked = false;
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am != null) {
                am.getClass().getMethod("forceStopPackage", String.class, int.class)
                        .invoke(am, pkg, 0);
                invoked = true;
            }
        } catch (Throwable t) {
            android.util.Log.w("JinLite", "instant forceStop binder 失败 " + pkg + " " + t);
        }
        if (invoked && waitInstantPidsGone(pkg, 500L)) {
            return true;
        }
        AmResult r = execAm("force-stop", pkg);
        if (!r.ok) {
            lastEvent = "instant force-stop fail " + pkg + " " + r.out;
            android.util.Log.w("JinLite", "instant force-stop fail " + pkg + " " + r.out);
        }
        return waitInstantPidsGone(pkg, 800L);
    }

    private static boolean waitInstantPidsGone(String pkg, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        while (true) {
            if (pidof(pkg).isEmpty()) {
                return true;
            }
            if (SystemClock.uptimeMillis() >= deadline) {
                return false;
            }
            try {
                Thread.sleep(40L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return pidof(pkg).isEmpty();
            }
        }
    }

    private void checkInstantSystemThawAsync() {
        if (instantThawCheckRunning) {
            return;
        }
        instantThawCheckRunning = true;
        io.execute(() -> {
            try {
                checkInstantSystemThaw();
            } catch (Throwable ignored) {
            } finally {
                instantThawCheckRunning = false;
            }
        });
    }

    /**
     * 系统侧提前解冻检测：复用 screenPoll 每秒 tick，只在有即停应用时跑；
     * 连续 1.5 秒观察到进程未冻结才记为一次「系统解冻」，不立刻追冻。
     */
    private void checkInstantSystemThaw() {
        if (!instantStopEnabled) {
            return;
        }
        List<String> keys;
        synchronized (instantStopped) {
            keys = new ArrayList<>(instantStopped);
        }
        if (keys.isEmpty()) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        for (String key : keys) {
            if (!instantStopped.contains(key)) {
                instantThawSeen.remove(key);
                continue;
            }
            String pidsStr = instantPids.get(key);
            if (pidsStr == null || pidsStr.trim().isEmpty()) {
                continue;
            }
            boolean anyAlive = false;
            boolean anyUnfrozen = false;
            for (String pid : pidsStr.split(",")) {
                pid = pid.trim();
                if (pid.isEmpty()) {
                    continue;
                }
                if (!new File("/proc/" + pid).exists()) {
                    continue;
                }
                anyAlive = true;
                String state = processFreezeState(pid);
                if ("0".equals(state)) {
                    anyUnfrozen = true;
                }
            }
            if (!anyAlive) {
                // 进程已退出，不算系统解冻，清掉旧状态
                forgetInstantStopped(key);
                continue;
            }
            if (!anyUnfrozen) {
                instantThawSeen.remove(key);
                continue;
            }
            Long since = instantThawSeen.get(key);
            if (since == null) {
                instantThawSeen.put(key, now);
            } else if (now - since >= INSTANT_SYSTEM_THAW_CONFIRM_MS) {
                if (instantStopped.remove(key)) {
                    instantPids.remove(key);
                    instantFreezeModes.remove(key);
                    instantThawSeen.remove(key);
                    persistInstantState();
                    recordInstantSystemThaw(key);
                }
            }
        }
    }

    /** 读取进程 cgroup.freeze 值："1" 冻结、"0" 未冻结、null 读不到。 */
    private static String processFreezeState(String pid) {
        try {
            BufferedReader r = new BufferedReader(new FileReader("/proc/" + pid + "/cgroup"));
            String line;
            String cgPath = null;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("0::")) {
                    cgPath = line.substring(3).trim();
                    break;
                }
            }
            r.close();
            if (cgPath == null || cgPath.isEmpty()) {
                return null;
            }
            File f = new File("/sys/fs/cgroup" + cgPath + "/cgroup.freeze");
            if (!f.exists()) {
                return null;
            }
            String v = readSmallFile(f, 16).trim();
            return v.isEmpty() ? null : v;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final class AmResult {
        final boolean ok;
        final String out;

        AmResult(boolean ok, String out) {
            this.ok = ok;
            this.out = out;
        }
    }

    private static AmResult execAm(String action, String pkg) {
        Process p = null;
        try {
            p = new ProcessBuilder("/system/bin/am", action, pkg)
                    .redirectErrorStream(true).start();
            long deadline = SystemClock.uptimeMillis() + 2500L;
            boolean exited = false;
            while (SystemClock.uptimeMillis() < deadline) {
                try {
                    p.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException e) {
                    Thread.sleep(25L);
                }
            }
            if (!exited) {
                p.destroy();
                return new AmResult(false, "timeout");
            }
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() < 400) {
                    sb.append(line).append(' ');
                }
            }
            r.close();
            int code = p.exitValue();
            String out = sb.toString().trim();
            String lower = out.toLowerCase(java.util.Locale.ROOT);
            boolean ok = code == 0 && !lower.contains("exception")
                    && !lower.startsWith("error") && !lower.contains("error:");
            return new AmResult(ok, "code=" + code + " " + out);
        } catch (Throwable t) {
            return new AmResult(false, String.valueOf(t));
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static List<String> pidof(String pkg) {
        List<String> out = new ArrayList<>();
        Process p = null;
        try {
            p = new ProcessBuilder("/system/bin/pidof", pkg).redirectErrorStream(true).start();
            long deadline = SystemClock.uptimeMillis() + 1200L;
            boolean exited = false;
            while (SystemClock.uptimeMillis() < deadline) {
                try {
                    p.exitValue();
                    exited = true;
                    break;
                } catch (IllegalThreadStateException e) {
                    Thread.sleep(20L);
                }
            }
            if (!exited) {
                p.destroy();
                return out;
            }
            BufferedReader r = new BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                for (String token : line.trim().split("\\s+")) {
                    if (!token.isEmpty() && token.matches("\\d+")) {
                        out.add(token);
                    }
                }
            }
            r.close();
        } catch (Throwable ignored) {
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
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

    private String commonProtectEvent(Set<String> fgSkip, Set<String> visSkip,
                                      Map<String, String> extraProtect, String key, String pkg) {
        if (isForegroundSkip(fgSkip, key, pkg)) {
            return "保护:前台跳过 " + key;
        }
        if (isForegroundSkip(visSkip, key, pkg)) {
            return "保护:窗口可见跳过 " + key;
        }
        String extraReason = extraProtect.get(pkg);
        if (extraReason != null) {
            return "保护:" + extraReason + "跳过 " + key;
        }
        return null;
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
            final Set<String> fgSkip = (p.freeze && protectForeground)
                    ? foregroundSkipKeysNow() : Collections.emptySet();
            final Set<String> visSkip = (p.freeze && protectVisible)
                    ? visibleWindowKeysNow() : Collections.emptySet();
            final Map<String, String> extraProtect = (p.freeze && anyExtraProtect())
                    ? extraReasonsNow() : Collections.emptyMap();
            for (String key : targets) {
                int userId = userId(key);
                String pkg = packagePart(key);
                if (pkg == null || pkg.isEmpty()) {
                    continue;
                }
                if (p.freeze) {
                    String skipEvent = commonProtectEvent(fgSkip, visSkip, extraProtect, key, pkg);
                    if (skipEvent != null) {
                        lastEvent = skipEvent;
                        continue;
                    }
                    if (alreadyFrozen(pkg, userId)) {
                        lastEvent = "计划:已冻结跳过 " + key;
                        continue;
                    }
                    boolean ok;
                    if (suspend && userId == 0) {
                        ok = setSuspended(pkg, userId, true);
                    } else {
                        ok = setEnabled(pkg, userId, false);
                    }
                    forceStop(pkg, userId);
                    if (ok) {
                        statEvent(key, "freeze", "plan");
                    }
                    lastEvent = "计划冻结 " + key;
                } else {
                    boolean wasFrozen = alreadyFrozen(pkg, userId);
                    setSuspended(pkg, userId, false);
                    setEnabled(pkg, userId, true);
                    if (wasFrozen) {
                        statEvent(key, "unfreeze", "plan");
                    }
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
        java.util.List<String> staleShortcut;
        synchronized (shortcutThawed) {
            staleShortcut = new java.util.ArrayList<>(shortcutThawed);
        }
        for (String p : staleShortcut) {
            if (!shortcutTargetListed(p)) {
                cleanupShortcutTarget(p);
            }
        }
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

    // ---------------- 快捷方式免解打开（RootFlash / Shizuku） ----------------

    @Override
    public void syncShortcut(boolean enabled, int refreezeSeconds) {
        int oldDelay = this.shortcutRefreezeSeconds;
        this.shortcutEnabled = enabled;
        this.shortcutRefreezeSeconds = refreezeSeconds < 0 ? -1
                : Math.min(300, refreezeSeconds);
        java.util.List<String> staleShortcut;
        synchronized (shortcutThawed) {
            staleShortcut = new java.util.ArrayList<>(shortcutThawed);
        }
        for (String p : staleShortcut) {
            if (!shortcutTargetAllowed(p)) {
                cleanupShortcutTarget(p);
            }
        }
        if (!enabled) {
            cancelAllShortcutRefreeze();
            synchronized (shortcutThawed) {
                shortcutThawed.clear();
                shortcutSeenForeground.clear();
                shortcutWakeStart.clear();
            }
            lastEvent = "shortcut:关闭托管";
            return;
        }
        handler.post(() -> {
            String top = currentTopPackage();
            if (top != null && !top.isEmpty()) {
                shortcutForegroundPkg = top;
            }
            java.util.List<String> snap;
            synchronized (shortcutThawed) {
                snap = new java.util.ArrayList<>(shortcutThawed);
            }
            for (String t : snap) {
                if (shortcutKeepForeground(t, shortcutForegroundPkg)) {
                    if (shortcutForegroundPkg.equals(t)) {
                        shortcutSeenForeground.add(t);
                    }
                    cancelShortcutRefreeze(t);
                } else if (oldDelay != shortcutRefreezeSeconds
                        || !pendingShortcutRefreeze.containsKey(t)) {
                    scheduleShortcutRefreeze(t);
                }
            }
        });
    }

    private boolean shortcutTargetListed(String pkg) {
        return relayFrozen.contains(pkg) || relayFrozen.contains(pkg + "@0");
    }

    private boolean shortcutTargetAllowed(String pkg) {
        return shortcutEnabled && shortcutTargetListed(pkg)
                && !whitelist.contains(pkg);
    }

    private boolean shortcutKeepForeground(String target, String front) {
        return target != null && target.equals(front);
    }

    private void cancelShortcutRefreeze(String pkg) {
        Runnable old = pendingShortcutRefreeze.remove(pkg);
        if (old != null) {
            handler.removeCallbacks(old);
        }
    }

    private void cancelAllShortcutRefreeze() {
        synchronized (pendingShortcutRefreeze) {
            for (Runnable r : pendingShortcutRefreeze.values()) {
                handler.removeCallbacks(r);
            }
            pendingShortcutRefreeze.clear();
        }
    }

    private void markShortcutWake(String pkg) {
        shortcutWakeStart.put(pkg, SystemClock.uptimeMillis());
    }

    private void onShortcutForeground(String pkg) {
        if (!shortcutEnabled || pkg == null || pkg.isEmpty()) {
            return;
        }
        shortcutForegroundPkg = pkg;
        java.util.List<String> snap;
        synchronized (shortcutThawed) {
            snap = new java.util.ArrayList<>(shortcutThawed);
        }
        for (String target : snap) {
            if (!shortcutThawed.contains(target)) {
                continue;
            }
            if (shortcutKeepForeground(target, pkg)) {
                shortcutSeenForeground.add(target);
                cancelShortcutRefreeze(target);
            } else if (!pendingShortcutRefreeze.containsKey(target)) {
                scheduleShortcutRefreeze(target);
            }
        }
    }

    private void drainShortcutRequest(File file) {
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
            noteShortcutThawed(p);
        }
    }

    private void noteShortcutThawed(final String pkg) {
        if (pkg == null || pkg.isEmpty() || !shortcutEnabled
                || !shortcutTargetAllowed(pkg)) {
            return;
        }
        shortcutThawed.add(pkg);
        markShortcutWake(pkg);
        lastEvent = "shortcut:登记 " + pkg;
        handler.post(() -> {
            String top = currentTopPackage();
            if (top != null && !top.isEmpty()) {
                shortcutForegroundPkg = top;
            }
            if (shortcutKeepForeground(pkg, shortcutForegroundPkg)) {
                shortcutSeenForeground.add(pkg);
                cancelShortcutRefreeze(pkg);
            } else if (!pendingShortcutRefreeze.containsKey(pkg)) {
                scheduleShortcutRefreeze(pkg);
            }
        });
    }

    private void scheduleShortcutRefreeze(final String pkg, long overrideDelayMs) {
        if (!shortcutThawed.contains(pkg)) {
            return;
        }
        int delaySec = shortcutRefreezeSeconds;
        if (delaySec < 0 && overrideDelayMs < 0) {
            cancelShortcutRefreeze(pkg);
            return;
        }
        cancelShortcutRefreeze(pkg);
        final boolean immediate = delaySec == 0;
        long waitMs = overrideDelayMs >= 0
                ? overrideDelayMs
                : (immediate ? RELAY_TIMER_POLL_MS : delaySec * 1000L);
        final Runnable task = new Runnable() {
            @Override
            public void run() {
                pendingShortcutRefreeze.remove(pkg);
                if (!shortcutThawed.contains(pkg)) {
                    return;
                }
                if (!shortcutEnabled) {
                    cleanupShortcutTarget(pkg);
                    return;
                }
                String front = shortcutForegroundPkg;
                if (front == null || front.isEmpty()) {
                    String top = currentTopPackage();
                    if (top != null) {
                        front = top;
                        shortcutForegroundPkg = top;
                    }
                }
                if (front == null || front.isEmpty()) {
                    scheduleShortcutRefreeze(pkg, RELAY_UNKNOWN_RETRY_MS);
                    return;
                }
                if (shortcutKeepForeground(pkg, front)) {
                    shortcutSeenForeground.add(pkg);
                    scheduleShortcutRefreeze(pkg,
                            immediate ? RELAY_TIMER_POLL_MS : RELAY_FOREGROUND_RETRY_MS);
                    return;
                }
                if (immediate && !shortcutSeenForeground.contains(pkg)) {
                    Long start = shortcutWakeStart.get(pkg);
                    long now = SystemClock.uptimeMillis();
                    if (start != null && now - start < RELAY_LAUNCH_GRACE_MS) {
                        scheduleShortcutRefreeze(pkg, RELAY_TIMER_POLL_MS);
                        return;
                    }
                }
                refreezeShortcutTarget(pkg);
            }
        };
        pendingShortcutRefreeze.put(pkg, task);
        handler.postDelayed(task, waitMs);
    }

    private void scheduleShortcutRefreeze(String pkg) {
        scheduleShortcutRefreeze(pkg, -1L);
    }

    private void refreezeShortcutTarget(final String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        io.execute(() -> {
            try {
                if (shortcutEnabled && shortcutKeepForeground(pkg, shortcutForegroundPkg)) {
                    return;
                }
                if (alreadyFrozen(pkg, 0)) {
                    cleanupShortcutTarget(pkg);
                    return;
                }
                if (!shortcutTargetListed(pkg)) {
                    cleanupShortcutTarget(pkg);
                    return;
                }
                boolean ok = useSuspend
                        ? setSuspended(pkg, 0, true)
                        : setEnabled(pkg, 0, false);
                forceStop(pkg, 0);
                if (ok) {
                    statEvent(pkg, "refreeze", "shortcut");
                }
                cleanupShortcutTarget(pkg);
                lastEvent = "shortcut:回冻 " + pkg;
            } catch (Throwable t) {
                lastEvent = "shortcut:回冻失败 " + t;
            }
        });
    }

    private void cleanupShortcutTarget(String pkg) {
        shortcutThawed.remove(pkg);
        shortcutSeenForeground.remove(pkg);
        shortcutWakeStart.remove(pkg);
        cancelShortcutRefreeze(pkg);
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
                statEvent(pkg, "unfreeze", "relay");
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
                boolean ok = useSuspend
                        ? setSuspended(pkg, 0, true)
                        : setEnabled(pkg, 0, false);
                forceStop(pkg, 0);
                if (ok) {
                    statEvent(pkg, "refreeze", "relay");
                }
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
                + ";fg=" + fgKey + ";lastReal=" + lastRealKey
                + ";fgProtect=" + protectForeground
                + ";pairs=" + companionPairs.size()
                + ";refreeze=" + (refreezeUpdateEnabled ? "1" : "0")
                + ";instant=" + (instantStopEnabled ? "1" : "0")
                + "/" + instantStopTargets.size() + "/" + instantStopped.size()
                + ";instantMode=" + instantModeName()
                + ";last=" + lastEvent;
    }

    @Override
    public void syncProtect(boolean blockCharging, boolean blockNotify, boolean blockForeground) {
        this.protectCharging = blockCharging;
        this.protectNotify = blockNotify;
        this.protectForeground = blockForeground;
    }

    @Override
    public void syncProtectExtra(String json) {
        try {
            org.json.JSONObject o = new org.json.JSONObject(json == null ? "{}" : json);
            this.protectVisible = o.optBoolean("protectVisible", false);
            this.protectMusic = o.optBoolean("protectMusic", false);
            this.protectRecording = o.optBoolean("protectRecording", false);
            this.protectVpn = o.optBoolean("protectVpn", false);
            this.protectAccessibility = o.optBoolean("protectAccessibility", false);
        } catch (Throwable ignored) {
        }
    }

    private boolean anyExtraProtect() {
        return protectVisible || protectMusic || protectRecording || protectVpn
                || protectAccessibility;
    }

    @Override
    public void syncPairs(String pairsJson) {
        Map<String, java.util.List<String>> map = new LinkedHashMap<>();
        try {
            if (pairsJson != null && !pairsJson.trim().isEmpty()) {
                org.json.JSONObject root = new org.json.JSONObject(pairsJson);
                java.util.Iterator<String> it = root.keys();
                while (it.hasNext()) {
                    String main = it.next();
                    org.json.JSONArray arr = root.optJSONArray(main);
                    if (main == null || main.isEmpty() || arr == null) {
                        continue;
                    }
                    java.util.List<String> subs = new java.util.ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        String sub = arr.optString(i, "").trim();
                        if (!sub.isEmpty() && !subs.contains(sub)) {
                            subs.add(sub);
                        }
                    }
                    if (!subs.isEmpty()) {
                        map.put(main, subs);
                    }
                }
            }
        } catch (Throwable t) {
            lastEvent = "syncPairs 解析失败:" + t;
        }
        companionPairs = map;
        if (lastPairMainKey != null && !lastPairMainKey.isEmpty()
                && !map.containsKey(lastPairMainKey)) {
            lastPairMainKey = "";
        }
    }

    /** 守护启动晚于凚前台时 lastRealKey 还是空：按任务栈顺序找凚后面紧随的真实应用。 */
    private String derivePreviousAppKey() {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                java.util.List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(30);
                if (tasks != null && !tasks.isEmpty()) {
                    boolean sawSelf = false;
                    boolean sawAnyPkg = false;
                    for (ActivityManager.RunningTaskInfo info : tasks) {
                        if (info == null) {
                            continue;
                        }
                        String pkg = pkgOfTask(info);
                        if (pkg == null) {
                            pkg = taskPkgs.get(info.taskId);
                        }
                        if (pkg == null || pkg.isEmpty()) {
                            continue;
                        }
                        sawAnyPkg = true;
                        String key = keyOf(pkg, userOfTask(info));
                        if (!sawSelf) {
                            if (isOwnPackage(pkg)) {
                                sawSelf = true;
                            }
                            continue;
                        }
                        if (isOwnPackage(pkg)) {
                            continue;
                        }
                        if (isShellOnlyPackage(pkg)) {
                            return "";
                        }
                        return key;
                    }
                    if (sawAnyPkg) {
                        return "";
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        // Shizuku shell 下任务组件被抹掉，解析 dumpsys 任务顺序
        try {
            Process p = new ProcessBuilder("sh", "-c", "dumpsys activity activities 2>/dev/null")
                    .redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            java.util.regex.Pattern pkgPat = java.util.regex.Pattern.compile(
                    "(?:A=\\d+:|I=)([A-Za-z0-9_.]+)(?:/|[\\s}])");
            java.util.regex.Pattern userPat = java.util.regex.Pattern.compile("\\bU=(\\d+)");
            java.util.Set<String> seenIds = new HashSet<>();
            boolean sawSelf = false;
            while ((line = r.readLine()) != null) {
                if (!line.contains("* Task{")) {
                    continue;
                }
                String id = line;
                java.util.regex.Matcher im = java.util.regex.Pattern.compile("#(\\d+)").matcher(line);
                if (im.find()) {
                    id = im.group(1);
                }
                if (!seenIds.add(id)) {
                    continue;
                }
                java.util.regex.Matcher pm = pkgPat.matcher(line);
                if (!pm.find()) {
                    continue;
                }
                String pkg = pm.group(1);
                int u = 0;
                java.util.regex.Matcher um = userPat.matcher(line);
                if (um.find()) {
                    try {
                        u = Integer.parseInt(um.group(1));
                    } catch (Throwable ignored) {
                    }
                }
                if (!sawSelf) {
                    if (isOwnPackage(pkg)) {
                        sawSelf = true;
                    }
                    continue;
                }
                if (isOwnPackage(pkg)) {
                    continue;
                }
                r.close();
                p.destroy();
                if (isShellOnlyPackage(pkg)) {
                    return "";
                }
                return keyOf(pkg, u);
            }
            r.close();
            p.waitFor();
        } catch (Throwable ignored) {
        }
        return "";
    }

    @Override
    public String foregroundInfo() {
        try {
            org.json.JSONObject out = new org.json.JSONObject();
            String cur = fgKey == null ? "" : fgKey;
            String last = lastRealKey == null ? "" : lastRealKey;
            if (last.isEmpty() && isOwnPackage(packagePart(cur))) {
                last = derivePreviousAppKey();
            }
            out.put("cur", cur);
            out.put("lastReal", last);
            org.json.JSONArray vis = new org.json.JSONArray();
            Set<String> seen = new HashSet<>();
            for (String k : visibleTaskKeys()) {
                if (k != null && !k.isEmpty() && seen.add(k)) {
                    vis.put(k);
                }
            }
            out.put("visible", vis);
            return out.toString();
        } catch (Throwable t) {
            return "";
        }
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

    // ---------------- 前台跟踪 / 关联应用 / 忽略前台保护 ----------------

    private Set<String> shellPkgs() {
        Set<String> c = shellPkgCache;
        if (c != null) {
            return c;
        }
        Set<String> out = new HashSet<>();
        out.add("com.android.systemui");
        out.add("com.android.launcher");
        out.add("com.android.launcher3");
        out.add("com.miui.home");
        out.add("com.android.settings");
        out.add("com.android.permissioncontroller");
        out.add("com.google.android.permissioncontroller");
        out.add("com.android.packageinstaller");
        out.add("com.google.android.packageinstaller");
        out.add("com.android.intentresolver");
        out.add("com.google.android.intentresolver");
        out.add("com.android.documentsui");
        out.add("com.android.phone");
        out.add("com.android.server.telecom");
        try {
            if (context != null) {
                out.addAll(com.jin.freeze.core.FreezeProtect.shellPackages(context));
            }
        } catch (Throwable ignored) {
        }
        out.remove(SELF_PKG);
        shellPkgCache = out;
        return out;
    }

    private boolean isOwnPackage(String pkg) {
        return SELF_PKG.equals(pkg) || (context != null && pkg != null
                && pkg.equals(context.getPackageName()));
    }

    private boolean isShellOnlyPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return true;
        }
        if (isOwnPackage(pkg)) {
            return false;
        }
        return shellPkgs().contains(pkg);
    }

    /** 统一更新前台状态；shell/桌面清空 lastRealKey，凚在前台时保留上一个真实应用。 */
    private void updateForeground(String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String key = keyOf(pkg, userId);
        String prevKey = fgKey;
        if (isOwnPackage(pkg)) {
            fgKey = key;
            scheduleInstantBgFromPrev(prevKey, key);
            // 进了凚再回到主应用（比如从列表/半屏面板冻了副应用后返回），算一次重新进入前台，
            // 清掉去重标记，返回主应用时才会重新联动解冻副应用
            lastPairMainKey = "";
            return;
        }
        if (isShellOnlyPackage(pkg)) {
            fgKey = key;
            // 锁屏时栈顶会先切到 SystemUI（keyguard）：保留上一个真实应用，
            // 这样锁屏计划触发「忽略前台应用」时仍能跳过锁屏前正在用的应用。
            // 回到桌面/其它壳页面才清空，避免把很早以前的应用当成前台。
            if (!"com.android.systemui".equals(pkg)) {
                // Shizuku（shell）下 RunningTaskInfo 组件可能被抹掉，onTaskMovedToBack 不一定带包名；
                // 统一在真正的前台切换点补一次即停兜底，不新增监听。
                scheduleInstantBgFromPrev(prevKey, key);
                lastRealKey = "";
                lastPairMainKey = "";
            }
            return;
        }
        fgKey = key;
        lastRealKey = key;
        scheduleInstantBgFromPrev(prevKey, key);
        onInstantForeground(key);
        onCompanionMainForeground(key);
    }

    /** 前台从 prevKey 切到 newKey 时，尝试把上一个真实应用交给即停（只命中列表内未冻结目标）。 */
    private void scheduleInstantBgFromPrev(String prevKey, String newKey) {
        if (prevKey == null || prevKey.isEmpty() || prevKey.equals(newKey)) {
            return;
        }
        String pkg = packagePart(prevKey);
        int u = userId(prevKey);
        if (pkg.isEmpty() || u != 0) {
            return;
        }
        scheduleInstantBg(pkg, u);
    }

    /** 主应用进入前台：把关联副应用里仍然冻结的实例顺手解冻。 */
    private void onCompanionMainForeground(final String mainKey) {
        Map<String, java.util.List<String>> pairs = companionPairs;
        if (pairs == null || pairs.isEmpty()) {
            lastPairMainKey = "";
            return;
        }
        java.util.List<String> subs = pairs.get(mainKey);
        if (subs == null || subs.isEmpty()) {
            lastPairMainKey = "";
            return;
        }
        if (mainKey.equals(lastPairMainKey)) {
            return;
        }
        lastPairMainKey = mainKey;
        final java.util.List<String> snap = new java.util.ArrayList<>(subs);
        fgIo.execute(() -> {
            for (String sub : snap) {
                try {
                    String pkg = packagePart(sub);
                    int userId = userId(sub);
                    if (pkg == null || pkg.isEmpty()) {
                        continue;
                    }
                    if (!alreadyFrozen(pkg, userId)) {
                        continue;
                    }
                    String r = fastUnfreeze(pkg, userId);
                    lastEvent = "pair:解冻 " + sub + " " + r;
                } catch (Throwable t) {
                    lastEvent = "pair:解冻失败 " + sub + " " + t;
                }
            }
        });
    }

    /** 异步兜底解析栈顶，避免在 TaskStackListener 回调里同步 fork dumpsys。 */
    private void scheduleForegroundResolve() {
        final int gen = fgResolveGen.incrementAndGet();
        fgIo.execute(() -> {
            try {
                if (fgResolveGen.get() != gen) {
                    return;
                }
                String top = currentTopPackage();
                if (top != null && !top.isEmpty()) {
                    String key = keyOf(top, 0);
                    if (!isOwnPackage(top)) {
                        lastRealKey = key;
                    }
                    fgKey = key;
                    if (!isOwnPackage(top) && !isShellOnlyPackage(top)) {
                        onInstantForeground(key);
                    }
                    onShortcutForeground(top);
                    if (!isOwnPackage(top) && !isShellOnlyPackage(top)) {
                        onCompanionMainForeground(key);
                    } else if (isShellOnlyPackage(top) && !isOwnPackage(top)
                            && !"com.android.systemui".equals(top)) {
                        lastRealKey = "";
                        lastPairMainKey = "";
                    }
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private static boolean isForegroundSkip(Set<String> fgSkip, String key, String pkg) {
        if (fgSkip == null || fgSkip.isEmpty()) {
            return false;
        }
        return fgSkip.contains(key) || (pkg != null && fgSkip.contains(pkg));
    }

    /** 当前前台保护要跳过的实例键（仅栈顶 / 最后一个真实应用）。 */
    private Set<String> foregroundSkipKeysNow() {
        Set<String> out = new HashSet<>();
        String cur = fgKey == null ? "" : fgKey;
        String curPkg = packagePart(cur);
        if (!cur.isEmpty() && !isShellOnlyPackage(curPkg) && !isOwnPackage(curPkg)) {
            out.add(cur);
        } else {
            // 凚在前台（从列表一键冻结）、或锁屏后 SystemUI/keyguard 顶到最前时，
            // 都沿用最后一个真实应用作为「前台应用」。
            String last = lastRealKey == null ? "" : lastRealKey;
            if (!last.isEmpty() && !isShellOnlyPackage(packagePart(last))) {
                out.add(last);
            }
        }
        return out;
    }

    /** 当前有可见窗口的非前台任务（分屏/小窗/画中画），不含正在打开的前台应用。 */
    private Set<String> visibleWindowKeysNow() {
        Set<String> out = new HashSet<>();
        Set<String> fg = foregroundSkipKeysNow();
        for (String k : visibleTaskKeys()) {
            if (k == null || k.isEmpty()) {
                continue;
            }
            String p = packagePart(k);
            if (isOwnPackage(p) || isShellOnlyPackage(p)) {
                continue;
            }
            if (isForegroundSkip(fg, k, p)) {
                continue;
            }
            out.add(k);
        }
        String cur = fgKey == null ? "" : fgKey;
        String curPkg = packagePart(cur);
        if (!cur.isEmpty() && !isShellOnlyPackage(curPkg) && !isOwnPackage(curPkg)
                && !isForegroundSkip(fg, cur, curPkg)) {
            out.add(cur);
        }
        return out;
    }

    private int extraMaskNow() {
        int m = 0;
        if (protectMusic) m |= 1;
        if (protectRecording) m |= 8;
        if (protectVpn) m |= 32;
        if (protectAccessibility) m |= 64;
        return m;
    }

    /** 播放音乐/录音/VPN/无障碍 → 跳过原因（一次 shell，缓存 800ms）。 */
    private Map<String, String> extraReasonsNow() {
        int mask = extraMaskNow();
        if (mask == 0) {
            return Collections.emptyMap();
        }
        long now = android.os.SystemClock.elapsedRealtime();
        Map<String, String> cached = extraCache;
        if (cached != null && extraMask == mask && now - extraAt < 800L) {
            return cached;
        }
        Map<String, String> out = queryExtraNow(mask);
        extraCache = out;
        extraMask = mask;
        extraAt = now;
        return out;
    }

    private Map<String, String> queryExtraNow(int mask) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean needAudio = (mask & (1 | 8)) != 0;
        boolean needVpn = (mask & 32) != 0;
        boolean needAcc = (mask & 64) != 0;
        boolean needPs = needVpn || needAudio;
        StringBuilder s = new StringBuilder();
        if (needPs) {
            s.append("echo @@PS@@; ps -A -o UID,PID,NAME 2>/dev/null; ");
        }
        if (needAudio) {
            s.append("echo @@AUDIO@@; _a=$(dumpsys audio 2>/dev/null); ")
                    .append("printf '%s\\n' \"$_a\" | sed -n '/^  players:/,/ducked players/p'; ")
                    .append("printf '%s\\n' \"$_a\" | grep -E 'rec (start|update|stop)'; ");
        }
        if (needVpn) {
            s.append("echo @@VPN_ON@@; settings get secure always_on_vpn_app 2>/dev/null; ")
                    .append("echo @@CONN@@; dumpsys connectivity 2>/dev/null | ")
                    .append("sed -n '/Current Networks:/,/Current per-app/p'; ");
        }
        if (needAcc) {
            s.append("echo @@ACC@@; dumpsys accessibility 2>/dev/null | ")
                    .append("sed -n '/Bound services:/,/Client list info:/p'; ");
        }
        try {
            Process p = new ProcessBuilder("sh", "-c", s.toString())
                    .redirectErrorStream(true).start();
            java.io.BufferedReader br = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            Map<String, StringBuilder> sec = new HashMap<>();
            String cur = "";
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("@@") && line.endsWith("@@")) {
                    cur = line;
                    sec.computeIfAbsent(cur, k -> new StringBuilder());
                    continue;
                }
                StringBuilder b = sec.get(cur);
                if (b != null) {
                    b.append(line).append('\n');
                }
            }
            br.close();
            p.waitFor();
            com.jin.freeze.core.ProtectParse.UidLookup lookup = null;
            if (needPs) {
                lookup = com.jin.freeze.core.ProtectParse.mapLookup(
                        com.jin.freeze.core.ProtectParse.parsePsUidMap(txt(sec, "@@PS@@")));
            }
            String audio = txt(sec, "@@AUDIO@@");
            if ((mask & 1) != 0) {
                for (String pk : com.jin.freeze.core.ProtectParse.musicPkgs(audio, lookup)) {
                    out.putIfAbsent(pk, "music");
                }
            }
            if ((mask & 8) != 0) {
                for (String pk : com.jin.freeze.core.ProtectParse.recordingPkgs(audio)) {
                    out.putIfAbsent(pk, "recording");
                }
            }
            if ((mask & 32) != 0) {
                for (String pk : com.jin.freeze.core.ProtectParse.vpnPkgs(
                        txt(sec, "@@CONN@@"), txt(sec, "@@VPN_ON@@"), lookup)) {
                    out.putIfAbsent(pk, "vpn");
                }
            }
            if ((mask & 64) != 0) {
                for (String pk : com.jin.freeze.core.ProtectParse.accessibilityPkgs(txt(sec, "@@ACC@@"))) {
                    out.putIfAbsent(pk, "accessibility");
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String txt(Map<String, StringBuilder> sec, String tag) {
        StringBuilder b = sec.get(tag);
        return b == null ? "" : b.toString();
    }

    private static Boolean readBool(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        try {
            java.lang.reflect.Field f = obj.getClass().getField(name);
            return f.getBoolean(obj);
        } catch (Throwable ignored) {
        }
        try {
            java.lang.reflect.Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getBoolean(obj);
        } catch (Throwable ignored) {
        }
        try {
            String getter = "is" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            Object v = obj.getClass().getMethod(getter).invoke(obj);
            if (v instanceof Boolean) {
                return (Boolean) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 当前可见任务（分屏/小窗/画中画都算）；root 可用 RunningTaskInfo，shell 下退回 dumpsys 解析。 */
    private Set<String> visibleTaskKeys() {
        Set<String> out = new HashSet<>();
        boolean fieldKnown = false;
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                java.util.List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(30);
                if (tasks != null) {
                    boolean first = true;
                    for (ActivityManager.RunningTaskInfo info : tasks) {
                        if (info == null) {
                            continue;
                        }
                        String pkg = pkgOfTask(info);
                        if (pkg == null) {
                            pkg = taskPkgs.get(info.taskId);
                        }
                        if (pkg == null || pkg.isEmpty()) {
                            first = false;
                            continue;
                        }
                        Boolean vis = readBool(info, "isVisible");
                        if (vis == null) {
                            vis = first;
                        } else {
                            fieldKnown = true;
                        }
                        if (vis) {
                            String k = keyOf(pkg, userOfTask(info));
                            if (!isOwnPackage(pkg) && !isShellOnlyPackage(pkg)) {
                                out.add(k);
                            }
                        }
                        first = false;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (fieldKnown) {
            return out;
        }
        // shell 身份下 RunningTaskInfo 的组件/isVisible 可能被抹掉，用 dumpsys 解析可见任务
        try {
            Process p = new ProcessBuilder("sh", "-c", "dumpsys activity activities 2>/dev/null")
                    .redirectErrorStream(true).start();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            java.util.regex.Pattern pkgPat = java.util.regex.Pattern.compile(
                    "(?:A=\\d+:|I=)([A-Za-z0-9_.]+)(?:/|[\\s}])");
            java.util.regex.Pattern userPat = java.util.regex.Pattern.compile("\\bU=(\\d+)");
            while ((line = r.readLine()) != null) {
                if (!line.contains("* Task{") || !line.contains("visible=true")) {
                    continue;
                }
                java.util.regex.Matcher m = pkgPat.matcher(line);
                if (!m.find()) {
                    continue;
                }
                String pkg = m.group(1);
                int u = 0;
                java.util.regex.Matcher um = userPat.matcher(line);
                if (um.find()) {
                    try {
                        u = Integer.parseInt(um.group(1));
                    } catch (Throwable ignored) {
                    }
                }
                if (pkg != null && !pkg.isEmpty()
                        && !isOwnPackage(pkg) && !isShellOnlyPackage(pkg)) {
                    out.add(keyOf(pkg, u));
                }
            }
            r.close();
            p.waitFor();
        } catch (Throwable ignored) {
        }
        return out;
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
                    if (frontPkg != null) {
                        int u = taskInfo != null ? userOfTask(taskInfo) : 0;
                        updateForeground(frontPkg, u);
                        onRelayForeground(frontPkg);
                        onShortcutForeground(frontPkg);
                    } else {
                        // Shizuku（shell）下组件可能被抹掉：异步查栈顶，避免阻塞任务回调
                        scheduleForegroundResolve();
                    }
                }

                @Override
                public void onTaskMovedToBack(ActivityManager.RunningTaskInfo taskInfo) {
                    rememberTask(taskInfo);
                    if (taskInfo != null) {
                        String backPkg = pkgOfTask(taskInfo);
                        if (backPkg == null) {
                            backPkg = taskPkgs.get(taskInfo.taskId);
                        }
                        if (backPkg != null) {
                            scheduleInstantBg(backPkg, userOfTask(taskInfo));
                        } else {
                            String fk = fgKey;
                            if (!fk.isEmpty()) {
                                scheduleInstantBg(packagePart(fk), userId(fk));
                            }
                        }
                    }
                    scheduleBg(taskInfo);
                }

                // 运行时 TaskStackListener 里有这个回调，编译期桩没声明，故不加 @Override
                public void onTaskFocusChanged(int taskId, boolean focused) {
                    String pkg = taskPkgs.get(taskId);
                    int userId = taskUsers.containsKey(taskId) ? taskUsers.get(taskId) : 0;
                    if (focused) {
                        if (pkg != null) {
                            updateForeground(pkg, userId);
                            onRelayForeground(pkg);
                            onShortcutForeground(pkg);
                        } else {
                            scheduleForegroundResolve();
                        }
                    }
                    if (!bgEnabled || pkg == null) {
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
            if (!tasks.isEmpty()) {
                android.app.ActivityManager.RunningTaskInfo top = tasks.get(0);
                String pkg = top == null ? null : pkgOfTask(top);
                if (pkg != null) {
                    updateForeground(pkg, userOfTask(top));
                } else {
                    scheduleForegroundResolve();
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
        Integer uBox = taskUsers.remove(taskId);
        int u = uBox == null ? 0 : uBox;
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String removedKey = keyOf(pkg, u);
        if (removedKey.equals(lastRealKey)) {
            lastRealKey = "";
        }
        if (removedKey.equals(fgKey)) {
            fgKey = "";
        }
        if (removedKey.equals(lastPairMainKey)) {
            lastPairMainKey = "";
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
                // 划卡强冻未命中时，即停(Shizuku)按后台兜底冻住仍在运行的进程
                if (instantKeyFor(target, u) != null) {
                    scheduleInstantBg(target, u);
                }
                return;
            }
            lastEvent = "task_removed:" + target;
            // 划卡允许强制压制，不套用前台保护
            freezePkgs(Collections.singleton(target), false, true);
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
        return com.jin.freeze.core.AppKey.keyOf(pkg, userId);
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

    // ---------------- 列表应用更新重新压制（RootFlash 守护通道） ----------------

    /** 同步更新重新压制快照（来自凚写入的 config.json）。 */
    public void syncRefreezeUpdate(boolean enabled, org.json.JSONObject snapshotObj) {
        Map<String, Long> map = new HashMap<>();
        if (snapshotObj != null) {
            try {
                java.util.Iterator<String> it = snapshotObj.keys();
                while (it.hasNext()) {
                    String key = it.next();
                    long time = snapshotObj.optLong(key, 0L);
                    if (time > 0L) {
                        map.put(key, time);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        this.refreezeUpdateSnapshot = map;
        boolean was = this.refreezeUpdateEnabled;
        this.refreezeUpdateEnabled = enabled;
        if (!enabled) {
            this.refreezeChangedSeq = -1;
            this.refreezeUpdateHandled.clear();
        } else if (!was) {
            this.refreezeChangedSeq = -1;
        }
        if (enabled) {
            lastEvent = "config:refreeze=" + map.size();
        }
    }

    /**
     * 每 2 秒轻量轮询系统变更序号（PackageManager.getChangedPackages，单次 binder 调用），
     * 比动态广播更可靠：应用更新/重装后能立刻命中快照并补压。
     */
    public void pollChangedPackages(final Context context) {
        if (!refreezeUpdateEnabled || context == null) {
            return;
        }
        final int seq = refreezeChangedSeq;
        io.execute(() -> {
            try {
                if (android.os.Build.VERSION.SDK_INT < 26) {
                    return;
                }
                android.content.pm.ChangedPackages cp =
                        context.getPackageManager().getChangedPackages(seq < 0 ? 0 : seq);
                if (cp == null) {
                    return;
                }
                int newSeq = cp.getSequenceNumber();
                if (seq < 0) {
                    refreezeChangedSeq = newSeq;
                    return;
                }
                if (newSeq <= seq) {
                    return;
                }
                refreezeChangedSeq = newSeq;
                java.util.List<String> names = cp.getPackageNames();
                if (names == null || names.isEmpty()) {
                    return;
                }
                Set<String> nameSet = new HashSet<>(names);
                for (String key : new HashSet<>(refreezeUpdateSnapshot.keySet())) {
                    if (nameSet.contains(packagePart(key))) {
                        handleRefreezeUpdateKey(context, key);
                    }
                }
            } catch (Throwable ignored) {
            }
        });
    }

    /** 收到系统 ACTION_PACKAGE_REPLACED 后，只处理快照里确实被压制且更新时间变化的实例。 */
    public void onPackageReplaced(final Context context, final String pkg) {
        if (!refreezeUpdateEnabled || context == null || pkg == null || pkg.isEmpty()) {
            return;
        }
        final Map<String, Long> snap = refreezeUpdateSnapshot;
        if (snap.isEmpty()) {
            return;
        }
        io.execute(() -> {
            for (String key : new HashSet<>(snap.keySet())) {
                if (pkg.equals(packagePart(key))) {
                    handleRefreezeUpdateKey(context, key);
                }
            }
        });
    }

    /** 兜底扫描：动态广播在个别机型收不到时，每 30 秒比对一次快照更新时间。 */
    public void scanRefreezeUpdates(final Context context) {
        if (!refreezeUpdateEnabled || context == null) {
            return;
        }
        final Map<String, Long> snap = refreezeUpdateSnapshot;
        if (snap.isEmpty()) {
            return;
        }
        io.execute(() -> {
            for (String key : new HashSet<>(snap.keySet())) {
                handleRefreezeUpdateKey(context, key);
            }
        });
    }

    private void handleRefreezeUpdateKey(Context context, String key) {
        if (!refreezeUpdateEnabled) {
            return;
        }
        Long saved = refreezeUpdateSnapshot.get(key);
        if (saved == null) {
            return;
        }
        String pkg = packagePart(key);
        if (pkg.isEmpty() || SELF_PKG.equals(pkg)) {
            return;
        }
        int userId = userId(key);
        if (whitelist.contains(pkg) || whitelist.contains(key)) {
            return;
        }
        long now = packageUpdateTime(context, pkg, userId);
        if (now <= 0L || now == saved) {
            return;
        }
        String mark = key + "#" + now;
        if (!refreezeUpdateHandled.add(mark)) {
            return;
        }
        try {
            if (alreadyFrozen(pkg, userId)) {
                return;
            }
            boolean suspend = useSuspend && userId == 0;
            boolean ok = suspend ? setSuspended(pkg, userId, true)
                    : setEnabled(pkg, userId, false);
            forceStop(pkg, userId);
            if (ok) {
                statEvent(key, "refreeze", "refreeze-update");
            }
            lastEvent = "refreeze_update:" + key + (ok ? " ok" : " fail");
        } catch (Throwable t) {
            lastEvent = "refreeze_update_err:" + key + ":" + t;
        }
    }

    private long packageUpdateTime(Context base, String pkg, int userId) {
        try {
            Context ctx = base;
            if (userId > 0) {
                try {
                    Class<?> uhCls = Class.forName("android.os.UserHandle");
                    Object uh = uhCls.getMethod("of", int.class).invoke(null, userId);
                    Method m = Context.class.getMethod("createContextAsUser", uhCls, int.class);
                    ctx = (Context) m.invoke(base, uh, 0);
                } catch (Throwable ignored) {
                }
            }
            return ctx.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
        } catch (Throwable t) {
            return -1L;
        }
    }

    // ---------------- 冻结执行（直接 Binder，不 fork pm） ----------------

    private void freezePkgs(Set<String> keys, boolean recordLock) {
        freezePkgs(keys, recordLock, false);
    }

    /**
     * @param allowForeground true 时跳过前台保护（仅划卡等用户明确清任务时使用）
     */
    private void freezePkgs(Set<String> keys, boolean recordLock, boolean allowForeground) {
        final boolean suspend = useSuspend;
        Set<String> targetSet = new HashSet<>(keys);
        targetSet.remove(SELF_PKG);
        targetSet.removeAll(whitelist);
        // 主副应用关联：主应用被划卡/锁屏/后台定时冻结时，名单内的关联副应用一起冻结（一层）
        Set<String> expanded = new HashSet<>(targetSet);
        for (String key : targetSet) {
            java.util.List<String> subs = companionPairs.get(key);
            if (subs == null || subs.isEmpty()) {
                continue;
            }
            for (String sub : subs) {
                if (sub == null || sub.isEmpty() || SELF_PKG.equals(sub)) {
                    continue;
                }
                if (whitelist.contains(sub) || whitelist.contains(packagePart(sub))) {
                    continue;
                }
                expanded.add(sub);
            }
        }
        final Set<String> targets = expanded;
        if (targets.isEmpty()) {
            return;
        }
        io.execute(() -> {
            // 压制保护：充电中整批跳过；其余条件逐个跳过（只判断本次，不补冻）
            final boolean chargingSkip = protectCharging && isChargingNow();
            // 前台保护按开关；划卡路径也要避开当前实际前台：
            // 冻结应用被点击打开时，旧任务移除回调可能晚到 200ms，若不复查前台，
            // 会把刚从凚里打开的应用再次冻回去（表现为打开 1~2 秒后又冻结）。
            final boolean checkForeground = protectForeground || allowForeground;
            final Set<String> fgSkip = checkForeground
                    ? foregroundSkipKeysNow() : Collections.emptySet();
            if (allowForeground) {
                String top = currentTopPackage();
                if (top != null && !top.isEmpty()) {
                    fgSkip.add(keyOf(top, 0));
                }
            }
            final Set<String> visSkip = (protectVisible && !allowForeground)
                    ? visibleWindowKeysNow() : Collections.emptySet();
            final Map<String, String> extraProtect = anyExtraProtect()
                    ? extraReasonsNow() : Collections.emptyMap();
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
                String skipEvent = commonProtectEvent(fgSkip, visSkip, extraProtect, key, pkg);
                if (skipEvent != null) {
                    lastEvent = skipEvent;
                    continue;
                }
                // 隐藏与冻结相互独立：隐藏状态不阻止冻结，也不在冻结时改动隐藏状态
                // 状态保持：已暂停/停用的应用各按原状态，冻结入口不改变它们
                if (alreadyFrozen(pkg, userId)) {
                    continue;
                }
                // 划卡/锁屏/后台定时压制等强冻通道不受即停/即止影响：
                // 当前是即停状态先解冻并清记录，再走原强冻逻辑
                if (instantStopped.contains(key)) {
                    String ipids = instantPids.get(key);
                    thawInstantWithMode(instantFreezeModes.get(key), ipids, pkg);
                    forgetInstantStopped(key);
                }
                boolean ok;
                if (suspend && userId == 0) {
                    ok = setSuspended(pkg, userId, true);
                } else {
                    ok = setEnabled(pkg, userId, false);
                }
                forceStop(pkg, userId);
                if (ok) {
                    statEvent(key, "freeze", recordLock ? "lock" : (allowForeground ? "swipe" : "bg"));
                }
                if (ok) {
                    forgetInstantStopped(key);
                }
                if (ok && recordLock) {
                    recordLockFrozen(key);
                }
            }
        });
    }

    /** 已暂停 / 已停用：都属于「已经冻住」，划卡/锁屏不再重复处理；隐藏不算冻结。 */
    private boolean alreadyFrozen(String pkg, int userId) {
        try {
            Object pm = packageManager();
            Method state = findMethod(pm, "getApplicationEnabledSetting", 1, 3);
            if (state != null) {
                int enabled = (Integer) state.invoke(pm, adapt(new Object[]{pkg, userId},
                        state.getParameterTypes()));
                if (enabled != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        && enabled != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                    return true;
                }
            }
            // 隐藏应用的 ApplicationInfo 可能查不到；它并不是已冻结，不能因此跳过。
            // 先按 enabled 状态判断是否已经停用，再用 flags 判断是否暂停。
            Method info = findMethod(pm, "getApplicationInfo", 2, 4);
            if (info != null) {
                Object app = info.invoke(pm, adapt(new Object[]{pkg, MATCH_UNINSTALLED, userId},
                        info.getParameterTypes()));
                if (app != null) {
                    int flags = readInt(app, "flags");
                    if ((flags & FLAG_SUSPENDED) != 0) {
                        return true;
                    }
                }
            }
            return false;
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
        return com.jin.freeze.core.AppKey.userIdPart(key);
    }

    private static String packagePart(String key) {
        return com.jin.freeze.core.AppKey.packagePart(key);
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