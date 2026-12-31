package com.jin.freeze.xposed.hook;

import com.jin.freeze.xposed.runtime.JinRecents;
import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.runtime.ProcessFreezer;
import com.jin.freeze.xposed.runtime.RefreezeScheduler;
import com.jin.freeze.xposed.JinModule;

import android.app.ActivityManager;
import android.app.TaskStackListener;
import android.content.ComponentName;
import android.os.Handler;
import android.os.HandlerThread;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 应用回后台定时冻结（测试版）。
 *
 * 机制：system_server 里注册 TaskStackListener，主要靠 onTaskStackChanged（每次任务栈变化都触发），
 * 直接读 RootWindowContainer 的「栈顶已恢复 Activity」拿到真值：
 * - 前台包变了：旧包记为退到后台，按配置延时排队暂停；新包取消自己的待执行冻结。
 * - 到点时再确认「还在后台 + 仍在名单 + 分组命中」才真正暂停。
 *
 * 冻结一律 suspend（暂停）+ force-stop；再次点开由 DoL 的活体解冻放行。
 * 全程跑在独立线程，正式版不落任何调试日志。
 */
public final class BackgroundFreezeHook {

    private static final int MAX_PENDING = 64;
    /** 等 ActivityManager 就绪的上限：240 × 500ms = 2 分钟。 */
    private static final int MAX_ATTEMPTS = 240;

    private static volatile boolean installed;
    private static Handler worker;
    private static TaskStackListener listener;
    /** ActivityTaskManagerService 实例：读 RootWindowContainer / 按 taskId 反查包名。 */
    private static Object atms;
    private static String topSource = "";

    private static final Map<Integer, String[]> TASK_PKGS = new HashMap<>();
    /** 系统因崩溃 / finish 移除任务时先打标，TaskStackListener 回调里据此跳过「划卡」冻结。 */
    private static final Map<Integer, Long> SYSTEM_REMOVED = new HashMap<>();
    private static final long SYSTEM_REMOVED_TTL_MS = 10000L;
    /** 当前处于前台的实例键（只保留栈顶那一个）。 */
    private static final Set<String> FOREGROUND = new HashSet<>();
    private static final Map<String, Runnable> PENDING = new HashMap<>();
    /** 最近一次真正执行暂停的时间：同一实例 2 秒内的重复触发直接忽略。 */
    private static final Map<String, Long> LAST_FROZEN = new HashMap<>();
    private static String lastForeground;

    /** 栈变化去抖间隔：一串栈事件只触发一次栈顶反射读取。 */
    private static final long TOP_DEBOUNCE_MS = 150L;
    /** 到点时栈顶真值读不到的重查间隔与上限：最多再等 20 秒，绝不把「读不到」当成「已退后台」。 */
    private static final long TOP_RETRY_MS = 1000L;
    private static final int MAX_TOP_RETRY = 20;
    /** 双方都「立即」且唤醒侧托管中：回后台定时延后重查，等唤醒侧处理完再补执行。 */
    private static final long YIELD_RETRY_MS = 1000L;
    private static final int MAX_YIELD_RETRY = 30;
    /** 去抖用的固定 Runnable，避免每次栈变化都新建。 */
    private static final Runnable EVALUATE_TOP = () -> {
        try {
            evaluateTop();
        } catch (Throwable t) {
        }
    };

    private BackgroundFreezeHook() {
    }

    /** 后台定时冻结与即停Lite 都没开：回调直接短路，不反射、不排队，避免空转发热。 */
    private static boolean inactive() {
        return !JinHookConfig.bgEnabled() && !JinHookConfig.tombEnabled();
    }

    public static synchronized void install(ClassLoader classLoader, HookKit kit) {
        if (installed) {
            return;
        }
        installed = true;
        try {
            HandlerThread thread = new HandlerThread("jin-bg-freeze");
            thread.start();
            worker = new Handler(thread.getLooper());
            atms = resolveAtms();
            // onSystemServerStarting 阶段 IActivityManager 还没 publish，注册要等它就绪
            registerWhenReady(kit, 0);
        } catch (Throwable t) {
        }
    }

    private static void registerWhenReady(HookKit kit, int attempt) {
        Handler handler = worker;
        if (handler == null) {
            return;
        }
        handler.postDelayed(() -> {
            try {
                if (tryRegister()) {
                    return;
                }
            } catch (Throwable t) {
            }
            if (attempt >= MAX_ATTEMPTS) {
                return;
            }
            registerWhenReady(kit, attempt + 1);
        }, attempt == 0 ? 0 : 500);
    }

    private static boolean tryRegister() throws Throwable {
        Object am = Class.forName("android.app.ActivityManager")
                .getMethod("getService").invoke(null);
        if (am == null) {
            return false;
        }
        if (atms == null) {
            atms = resolveAtms();
        }
        if (listener == null) {
            listener = buildListener();
        }
        Class<?> listenerCls = Class.forName("android.app.ITaskStackListener");
        am.getClass().getMethod("registerTaskStackListener", listenerCls)
                .invoke(am, listener);
        // 装好后先记一次当前前台，避免把「安装前的状态」误当成切换
        post(() -> {
            String key = currentTopKey();
            if (key != null) {
                lastForeground = key;
                FOREGROUND.clear();
                FOREGROUND.add(key);
            }
        });
        com.jin.freeze.xposed.runtime.HookStatusReporter.markFeatureReady("bg", "任务栈监听已注册");
        return true;
    }

    private static TaskStackListener buildListener() {
        return new TaskStackListener() {
            @Override
            public void onTaskStackChanged() {
                // 高频回调：去抖合并，一串栈事件只触发一次栈顶反射读取
                Handler handler = worker;
                if (handler == null) {
                    return;
                }
                handler.removeCallbacks(EVALUATE_TOP);
                handler.postDelayed(EVALUATE_TOP, TOP_DEBOUNCE_MS);
            }

            @Override
            public void onTaskCreated(int taskId, ComponentName componentName) {
                if (inactive() || componentName == null || componentName.getPackageName() == null) {
                    return;
                }
                final String pkg = componentName.getPackageName();
                post(() -> remember(taskId, pkg, currentUserId()));
            }

            @Override
            public void onTaskMovedToFront(ActivityManager.RunningTaskInfo info) {
                if (!inactive()) {
                    onTaskFront(info);
                }
            }

            @Override
            public void onTaskMovedToBack(ActivityManager.RunningTaskInfo info) {
                if (!inactive()) {
                    onTaskBack(info);
                }
            }

            // 运行时 TaskStackListener 里有这两个回调，编译期桩没声明，故不加 @Override
            public void onTaskFocusChanged(int taskId, boolean focused) {
                if (inactive()) {
                    return;
                }
                post(() -> {
                    String[] entry = TASK_PKGS.get(taskId);
                    if (entry == null) {
                        String pkg = resolvePkg(taskId);
                        if (pkg == null) {
                            return;
                        }
                        entry = new String[]{pkg, String.valueOf(currentUserId())};
                        TASK_PKGS.put(taskId, entry);
                    }
                    int user = parseUser(entry[1]);
                    if (focused) {
                        markForeground(keyOf(entry[0], user));
                    } else {
                        markBackground(keyOf(entry[0], user), entry[0], user);
                    }
                });
            }

            // 划掉任务：onTaskRemovalStarted 在移除前触发，能直接拿到包名；onTaskRemoved 兜底
            public void onTaskRemovalStarted(ActivityManager.RunningTaskInfo info) {
                if (inactive() || info == null) {
                    return;
                }
                final int taskId = info.taskId;
                ComponentName cn = info.baseActivity != null ? info.baseActivity : info.topActivity;
                final String fromInfo = cn != null ? cn.getPackageName() : null;
                final int user = userIdOf(info);
                post(() -> onTaskSwiped(taskId, fromInfo, user));
            }

            public void onTaskRemoved(int taskId) {
                if (!inactive()) {
                    post(() -> onTaskSwiped(taskId, null, 0));
                }
            }
        };
    }

    /**
     * 按系统真值重算栈顶 Activity，判断前台是否切换：
     * 旧包退后台 → 排队冻结；新包 → 取消自己的待执行。
     */
    private static void evaluateTop() {
        // 开关全关：不做任何栈顶反射，只清掉前台标记，避免开启后误判切换
        if (inactive()) {
            lastForeground = null;
            return;
        }
        String key = currentTopKey();
        if (key == null) {
            return;
        }
        String prev = lastForeground;
        lastForeground = key;
        FOREGROUND.clear();
        FOREGROUND.add(key);
        if (key.equals(prev)) {
            cancelPending(key);
            return;
        }
        cancelPending(key);
        if (prev != null) {
            markBackground(prev, pkgOf(prev), userOf(prev));
        }
    }

    private static void onTaskFront(ActivityManager.RunningTaskInfo info) {
        handleTaskEvent(info, true);
    }

    private static void onTaskBack(ActivityManager.RunningTaskInfo info) {
        handleTaskEvent(info, false);
    }

    private static void handleTaskEvent(ActivityManager.RunningTaskInfo info, final boolean foreground) {
        if (info == null) {
            return;
        }
        final int taskId = info.taskId;
        ComponentName cn = info.baseActivity != null ? info.baseActivity : info.topActivity;
        final String fromInfo = cn != null ? cn.getPackageName() : null;
        final int user = userIdOf(info);
        post(() -> {
            String pkg = fromInfo != null ? fromInfo : resolvePkg(taskId);
            if (pkg == null) {
                return;
            }
            remember(taskId, pkg, user);
            if (foreground) {
                markForeground(keyOf(pkg, user));
            } else {
                markBackground(keyOf(pkg, user), pkg, user);
            }
        });
    }

    /**
     * 任务被划掉（最近任务里清掉、或一键清理）：
     * 后台定时名单内的应用立即处理，不依赖划卡冻结开关。
     */
    /** 系统移除任务（崩溃、Activity finish、清栈等非用户划卡）：标记后跳过一次划卡冻结。 */
    public static void markSystemRemoved(int taskId) {
        if (taskId <= 0) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        synchronized (SYSTEM_REMOVED) {
            if (SYSTEM_REMOVED.size() > 32) {
                SYSTEM_REMOVED.entrySet().removeIf(e -> now - e.getValue() > SYSTEM_REMOVED_TTL_MS);
            }
            SYSTEM_REMOVED.put(taskId, now);
        }
    }

    private static boolean consumeSystemRemoved(int taskId) {
        Long at;
        synchronized (SYSTEM_REMOVED) {
            at = SYSTEM_REMOVED.remove(taskId);
        }
        return at != null && android.os.SystemClock.elapsedRealtime() - at <= SYSTEM_REMOVED_TTL_MS;
    }

    private static void onTaskSwiped(int taskId, String hintPkg, int hintUser) {
        if (inactive()) {
            return;
        }
        if (consumeSystemRemoved(taskId)) {
            TASK_PKGS.remove(taskId);
            return;
        }
        String[] entry = TASK_PKGS.remove(taskId);
        String pkg = entry != null ? entry[0] : hintPkg;
        int user = entry != null ? parseUser(entry[1]) : hintUser;
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String key = keyOf(pkg, user);
        // 解冻重建 task 会误触发 onTaskRemoved / onTaskRemovalStarted，被当成「用户划掉
        // 任务」。回后台定时开启时这条旁路绕过 bgDelay / 让位 / 托管，直接
        // setSuspended + forceStop，把刚被无感唤醒解冻、刚进前台的实例当场打回冻结态
        // （实机 21 次「划掉立即暂停 com.eg.android.AlipayGphone」= 拉不起支付宝根因）。
        // 两道闸：栈顶真值就是该实例，或仍处于唤醒托管窗口内 → 跳过这次误判，
        // 回冻仍由 RefreezeScheduler 单一负责；不改让位逻辑、不动其它冻结通道。
        // 放在冻结相关状态改动之前：跳过时 PENDING / FOREGROUND / LAST_FROZEN 全不动
        // （入口的 TASK_PKGS.remove 只清任务号记录，与冻结无关，保持原样）。
        if (key.equals(currentTopKey()) || RefreezeScheduler.isGuarded(pkg, user)) {
            return;
        }
        cancelPending(key);
        FOREGROUND.remove(key);
        boolean strong = JinHookConfig.bgFreezeTarget(pkg, user);
        boolean tomb = JinHookConfig.tombEnabled() && JinHookConfig.tombTarget(pkg, user);
        if (!strong && !tomb) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        Long last = LAST_FROZEN.get(key);
        if (last != null && now - last < 3000L) {
            // 刚刚就是这次后台冻结把它结束掉的，不再重复处理
            return;
        }
        LAST_FROZEN.put(key, now);
        if (strong) {
            // 原有后台强冻命中时始终按原强冻逻辑执行，不受即停/即止影响
            JinFreeze.freezeSuspended(pkg, "bg-swipe", user);
        } else {
            // 即停只作为划卡强冻未命中时的后台兜底，走进程级冻结
            JinFreeze.freezeTombFallback(pkg, "swipe-tomb", user);
        }
    }

    /**
     * 实例进入前台：清掉还没到点的冻结，并把即停Lite 冻住的进程解冻。
     *
     * 必须先用系统真值复核：任务栈回调在过渡动画、多窗口、桌面重排时会报「已经退到后台的
     * 应用又回到前台」，一旦采信就会同时做两件错事——取消刚排队的后台冻结（表现为
     * 「完全没冻」），以及把刚即停的进程解冻（表现为「即停时灵时不灵」）。
     * 实测日志：10:31:03 排队 com.quark.browser，10:31:04 被误取消。
     */
    private static void markForeground(String key) {
        if (key == null) {
            return;
        }
        FOREGROUND.add(key);
        String top = currentTopKey();
        if (top != null && !top.equals(key)) {
            // 事件与真值不符：不动 PENDING、不解冻，等下一次真事件
            return;
        }
        cancelPending(key);
        if (JinHookConfig.tombEnabled()) {
            final String pkg = pkgOf(key);
            final int user = userOf(key);
            post(() -> ProcessFreezer.thaw(pkg, user));
        }
    }

    private static void cancelPending(String key) {
        if (key == null) {
            return;
        }
        Runnable pending = PENDING.remove(key);
        if (pending != null && worker != null) {
            worker.removeCallbacks(pending);
        }
    }

    /** 等唤醒侧托管结束后补执行回后台定时；最多等 30 秒，超时也照常执行一次。 */
    private static void scheduleAfterWake(String key, String pkg, int userId, int attempt) {
        Handler handler = worker;
        if (handler == null) {
            return;
        }
        if (attempt >= MAX_YIELD_RETRY || !RefreezeScheduler.shouldYield(pkg, userId)) {
            markBackground(key, pkg, userId, true);
            return;
        }
        handler.postDelayed(() -> {
            try {
                scheduleAfterWake(key, pkg, userId, attempt + 1);
            } catch (Throwable t) {
            }
        }, YIELD_RETRY_MS);
    }

    /** 实例退到后台：按设定秒数排队定时冻结；同一实例只排一个。 */
    private static void markBackground(String key, String pkg, int userId) {
        markBackground(key, pkg, userId, false);
    }

    /**
     * 用户指定口径：回后台定时与无感唤醒 / 网页免解都设为「立即」时，先让唤醒侧
     * 处理完（解冻→使用→回冻），回后台定时只延后、不丢弃，等托管结束再补执行。
     * 不都是立即、或该实例未被唤醒，回后台定时照常优先。
     */
    private static void markBackground(String key, String pkg, int userId, boolean afterWake) {
        if (!afterWake && pkg != null && RefreezeScheduler.shouldYield(pkg, userId)) {
            scheduleAfterWake(key, pkg, userId, 0);
            return;
        }
        FOREGROUND.remove(key);
        Handler handler = worker;
        if (handler == null || pkg == null) {
            return;
        }
        if (PENDING.containsKey(key) || PENDING.size() >= MAX_PENDING) {
            return;
        }
        final boolean strong = JinHookConfig.bgFreezeTarget(pkg, userId);
        final boolean tomb = JinHookConfig.tombEnabled()
                && JinHookConfig.tombTarget(pkg, userId);
        if (!strong && !tomb) {
            return;
        }
        // 原有后台定时压制命中时按用户设定的延时走强冻（不受即停/即止影响）；
        // 只有未被后台定时覆盖的即停目标才立即走进程级即停兜底。
        final int delay = strong ? JinHookConfig.bgDelaySeconds() : 0;
        // 真值复核带重试：读不到栈顶真值时不再当成「已退后台」直接冻，
        // 而是延后重查（上限 20 次 × 1s），避免过渡动画 / 冷启动期间抢跑。
        final long[] retryState = new long[]{0L};
        final int[] yieldCount = new int[]{0};
        final Runnable[] holder = new Runnable[1];
        holder[0] = () -> {
            PENDING.remove(key);
            try {
                // 双方都「立即」且唤醒侧仍托管：到点也让位，延后重查，
                // 等唤醒侧处理完再补执行，不直接丢弃这次回后台定时。
                if (pkg != null && yieldCount[0] < MAX_YIELD_RETRY
                        && RefreezeScheduler.shouldYield(pkg, userId)) {
                    yieldCount[0]++;
                    PENDING.put(key, holder[0]);
                    handler.postDelayed(holder[0], YIELD_RETRY_MS);
                    return;
                }
                String top = currentTopKey();
                if (top == null) {
                    if (retryState[0] < MAX_TOP_RETRY) {
                        retryState[0]++;
                        PENDING.put(key, holder[0]);
                        handler.postDelayed(holder[0], TOP_RETRY_MS);
                    } else {
                    }
                    return;
                }
                if (top.equals(key)) {
                    return;
                }
                boolean nowStrong = JinHookConfig.bgFreezeTarget(pkg, userId);
                boolean nowTomb = JinHookConfig.tombEnabled()
                        && JinHookConfig.tombTarget(pkg, userId);
                if (!nowStrong && !nowTomb) {
                    return;
                }
                if (nowStrong) {
                    // 强冻优先：已强冻的保持原状态，未强冻的走 JinFreeze 原强冻通道
                    if (JinFreeze.stronglyFrozen(pkg, userId)) {
                        return;
                    }
                } else {
                    // 即停兜底只处理未强冻的即停目标
                    if (JinFreeze.stronglyFrozen(pkg, userId)) {
                        return;
                    }
                }
                // 同一个切换会同时收到栈变化 / 焦点 / 移后台三种事件，2 秒内只冻一次
                long now = android.os.SystemClock.elapsedRealtime();
                Long last = LAST_FROZEN.get(key);
                if (last != null && now - last < 2000L) {
                    return;
                }
                LAST_FROZEN.put(key, now);
                // 原有后台定时压制命中时始终走原强冻逻辑；否则只允许即停进程级兜底
                if (nowStrong) {
                    JinFreeze.freeze(pkg, "bg", userId);
                } else {
                    JinFreeze.freezeTombFallback(pkg, "bg-tomb", userId);
                }
            } catch (Throwable t) {
            }
        };
        final Runnable task = holder[0];
        PENDING.put(key, task);
        // 额外等 600ms 让窗口切换动画走完，避免把「正在退场」的界面误判成还可见
        long wait = delay * 1000L + 600L;
        handler.postDelayed(task, wait);
    }

    /** 读栈顶已恢复的 Activity：优先 RootWindowContainer.getTopResumedActivity()，再退到字段。 */
    private static String currentTopKey() {
        if (atms == null) {
            atms = resolveAtms();
        }
        Object root = JinRecents.field(atms, "mRootWindowContainer");
        if (root == null) {
            return null;
        }
        Object record = callNoArg(root, "getTopResumedActivity");
        String source = "getTopResumedActivity";
        if (record == null) {
            record = JinRecents.field(root, "mResumedActivity");
            source = "mResumedActivity";
        }
        if (record == null) {
            record = JinRecents.field(root, "mTopResumedActivity");
            source = "mTopResumedActivity";
        }
        if (record == null) {
            record = callNoArg(root, "getTopActivity");
            source = "getTopActivity";
        }
        if (record == null) {
            return null;
        }
        String pkg = pkgOfRecord(record);
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        topSource = source;
        return keyOf(pkg, userIdOfRecord(record));
    }

    private static String pkgOfRecord(Object record) {
        Object value = JinRecents.field(record, "packageName");
        if (value instanceof String && !((String) value).isEmpty()) {
            return (String) value;
        }
        Object cn = JinRecents.field(record, "mActivityComponent");
        if (cn == null) {
            cn = JinRecents.field(record, "info");
        }
        if (cn instanceof ComponentName) {
            return ((ComponentName) cn).getPackageName();
        }
        if (cn != null) {
            Object base = JinRecents.field(cn, "mActivityComponent");
            if (base instanceof ComponentName) {
                return ((ComponentName) base).getPackageName();
            }
        }
        return null;
    }

    private static int userIdOfRecord(Object record) {
        Object value = JinRecents.field(record, "mUserId");
        if (!(value instanceof Integer)) {
            value = JinRecents.field(record, "userId");
        }
        return value instanceof Integer ? (Integer) value : currentUserId();
    }

    private static void remember(int taskId, String pkg, int userId) {
        TASK_PKGS.put(taskId, new String[]{pkg, String.valueOf(userId)});
    }

    private static String keyOf(String pkg, int userId) {
        return userId == 0 ? pkg : pkg + "@" + userId;
    }

    private static String pkgOf(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 当前栈顶包名；读不到返回 null。开机补冻盘点用它跳过前台应用。 */
    public static String foregroundPkg() {
        String key = currentTopKey();
        return key == null ? null : pkgOf(key);
    }

    /** 当前栈顶实例键（pkg 或 pkg@user）；供计划冻结跳过前台应用。 */
    public static String foregroundKey() {
        return currentTopKey();
    }

    private static int userOf(String key) {
        int at = key.lastIndexOf('@');
        if (at <= 0) {
            return 0;
        }
        return parseUser(key.substring(at + 1));
    }

    private static int parseUser(String raw) {
        try {
            return Integer.parseInt(raw);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** RunningTaskInfo.userId 是隐藏字段，反射取；拿不到按当前用户。 */
    private static int userIdOf(ActivityManager.RunningTaskInfo info) {
        Object value = JinRecents.field(info, "userId");
        if (!(value instanceof Integer)) {
            value = JinRecents.field(info, "mUserId");
        }
        return value instanceof Integer ? (Integer) value : currentUserId();
    }

    private static int currentUserId() {
        try {
            return (Integer) Class.forName("android.app.ActivityManager")
                    .getMethod("getCurrentUser").invoke(null);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /** ServiceManager 里拿 ActivityTaskManagerService 实例（同进程，直接是对象本体）。 */
    private static Object resolveAtms() {
        try {
            Class<?> sm = Class.forName("android.os.ServiceManager");
            return sm.getMethod("getService", String.class).invoke(null, "activity_task");
        } catch (Throwable t) {
            return null;
        }
    }

    /** 按 taskId 反查包名：注册前的旧任务没有映射时用。 */
    private static String resolvePkg(int taskId) {
        try {
            JinRecents.TaskInfo info = JinRecents.packageOfTask(atms, taskId);
            return info != null ? info.pkg : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 调无参方法：连同非 public 的声明方法一起找（RootWindowContainer 里的取栈顶方法多为包内可见）。 */    private static Object callNoArg(Object target, String name) {
        if (target == null) {
            return null;
        }
        Class<?> clazz = target.getClass();
        while (clazz != null) {
            try {
                java.lang.reflect.Method method = clazz.getDeclaredMethod(name);
                method.setAccessible(true);
                return method.invoke(target);
            } catch (NoSuchMethodException ignored) {
                clazz = clazz.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static void post(Runnable runnable) {
        Handler handler = worker;
        if (handler == null) {
            return;
        }
        handler.post(() -> {
            try {
                runnable.run();
            } catch (Throwable t) {
            }
        });
    }

}