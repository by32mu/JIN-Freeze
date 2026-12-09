package com.jin.freeze.xposed;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 临时解冻后的自动回冻调度器（无感跳转唤醒 / 网页免解链启动共用）。
 *
 * 触发：DoLHook 因「跳转唤醒」或「网页免解链」解冻了某个冻结应用后，
 *       调用 schedule(pkg, user, 延时秒数) 登记一次回冻。
 * 逻辑：延时到点按系统真值查目标是否还在前台；
 *       - 仍在前台：顺延再查（避免打断正在使用）；
 *       - 不在前台：走 JinFreeze.freeze 按应用自身冻结方式（suspend/disable/即停）回冻。
 * 「立即」档（0 秒）：不抢在目标启动之前冻回去，改成「前台期间不处理、退回后台才回冻」
 *       ——复用回后台定时冻结的栈顶真值。目标还没真正进过前台时只轮询等待，
 *       避免把刚解冻、还在冷启动的目标当「已用完」立即冻回去（表现为拉不起/ANR）。
 * 去重：同一 pkg+user 重复触发只重置定时器；不回冻档位（-1）直接忽略。
 * 让位（用户指定口径）：仅当「回后台定时」与「本次唤醒回冻」都设为「立即」，
 *       且该实例仍被本调度器托管时，BackgroundFreezeHook 查 shouldYield() 后
 *       把这次回后台定时延后执行，等唤醒侧处理完再补执行（不是丢弃）。
 *       避免两个调度器对同一应用同时下冻结指令（拉不起 + 桌面置灰图标）。
 *       不都是立即、或未被唤醒的实例，回后台定时照常优先。
 *
 * 与 IceBox Helper 的区别：不另起 shell 进程查 dumpsys，前台态直接从 system_server
 * 的 ActivityTaskManagerService 反射取，更快且无 shell 依赖；回冻走凚自己的冻结链路，
 * 保持 apply 方式/保护规则/桌面入口收敛一致。
 */
final class RefreezeScheduler {

    static final String REASON_JUMP = "跳转唤醒自动回冻";
    static final String REASON_LINK = "免解链启动自动回冻";
    static final String REASON_SHORTCUT = "快捷方式启动自动回冻";
    private static final long FOREGROUND_RETRY_MS = 60 * 1000L;
    /** 「立即」档：前台期间每秒复核一次，目标一退后台就回冻。 */
    private static final long IMMEDIATE_POLL_MS = 1000L;
    /** 「立即」档：等目标真正进前台的最长启动宽限；超时且真值确认它确实不在前台才回冻。 */
    private static final long LAUNCH_GRACE_MS = 20 * 1000L;
    /** 前台真值完全取不到时的慢轮询，避免误冻正在使用的应用。 */
    private static final long UNKNOWN_RETRY_MS = 30 * 1000L;

    private static final HandlerThread THREAD = new HandlerThread("jin-refreeze");
    private static final Handler HANDLER;
    private static final Map<String, Runnable> PENDING = new ConcurrentHashMap<>();
    /** 解冻后的启动宽限窗口（key -> 到期 uptimeMillis）；不回冻档没有 PENDING，靠它覆盖冷启动期。 */
    private static final Map<String, Long> WAKE_UNTIL = new ConcurrentHashMap<>();
    /** 本次唤醒回冻是否为「立即」档（0 秒）；只有双方都立即时回后台定时才让位。 */
    private static final Map<String, Boolean> IMMEDIATE = new ConcurrentHashMap<>();

    static {
        THREAD.start();
        HANDLER = new Handler(THREAD.getLooper());
    }

    private RefreezeScheduler() {
    }

    /** 登记一次回冻。delaySec<0 = 不回冻；0 = 立即（前台不处理、退后台才回冻）；否则为秒数。 */
    static void schedule(String pkg, int userId, int delaySec, boolean jump) {
        schedule(pkg, userId, delaySec, jump, jump ? REASON_JUMP : REASON_LINK);
    }

    /** 同上，另外指定回冻原因（快捷方式 / 跳转唤醒 / 免解链），日志与统计里可区分。 */
    static void schedule(String pkg, int userId, int delaySec, boolean jump, String reason) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        // 无论回冻档位（含「不回冻」）都登记启动宽限窗口：刚被解冻、还在冷启动
        // 的实例不能被回后台定时「立即」档抢冻回去。
        markWake(pkg, userId);
        String key = key(pkg, userId);
        if (delaySec < 0) {
            // 不回冻：没有 PENDING 托管任务，也不算「双方立即」，回后台定时照常优先
            IMMEDIATE.remove(key);
            return;
        }
        IMMEDIATE.put(key, delaySec == 0);
        Runnable old = PENDING.get(key);
        if (old != null) {
            HANDLER.removeCallbacks(old);
        }
        boolean immediate = delaySec == 0;
        // state = {登记时刻, 是否曾检测到目标处于前台}；同一个数组在多次轮询间共享
        long[] state = new long[]{SystemClock.uptimeMillis(), 0L};
        Runnable task = task(pkg, userId, reason, immediate, state);
        PENDING.put(key, task);
        HANDLER.postDelayed(task, immediate ? IMMEDIATE_POLL_MS : delaySec * 1000L);
    }

    /** 取消某个包的待回冻（应用被用户手动解冻时调用，避免误冻）。 */
    static void cancel(String pkg, int userId) {
        clearWake(pkg, userId);
        String key = key(pkg, userId);
        IMMEDIATE.remove(key);
        Runnable old = PENDING.remove(key);
        if (old != null) {
            HANDLER.removeCallbacks(old);
        }
    }

    private static Runnable task(String pkg, int userId, String reason,
                                  boolean immediate, long[] state) {
        return () -> {
            String key = key(pkg, userId);
            if (PENDING.get(key) == null) {
                return;
            }
            // -1 = 真值取不到，0 = 不在前台，1 = 在前台
            int fg = foregroundState(pkg);
            if (fg == 1) {
                state[1] = 1L;
                retry(pkg, userId, reason, immediate, state,
                        immediate ? IMMEDIATE_POLL_MS : FOREGROUND_RETRY_MS);
                return;
            }
            if (fg == -1) {
                // 拿不到栈顶真值：宁可先不回冻，也别打断正在使用的应用
                retry(pkg, userId, reason, immediate, state, UNKNOWN_RETRY_MS);
                return;
            }
            if (immediate && state[1] == 0L) {
                // 目标还没真正进过前台：跳转还在解析/冷启动，不能当成「已用完」，
                // 否则会把刚解冻的目标立刻冻回去。只轮询等待，给启动宽限。
                if (SystemClock.uptimeMillis() - state[0] < LAUNCH_GRACE_MS) {
                    retry(pkg, userId, reason, true, state, IMMEDIATE_POLL_MS);
                    return;
                }
                // 超时且系统真值确认目标确实不在前台（跳转没成功）：按原逻辑保守回冻
            }
            PENDING.remove(key);
            IMMEDIATE.remove(key);
            JinFreeze.freeze(pkg, reason, userId);
            clearWake(pkg, userId);
        };
    }

    private static void retry(String pkg, int userId, String reason,
                              boolean immediate, long[] state, long delayMs) {
        String key = key(pkg, userId);
        Runnable next = task(pkg, userId, reason, immediate, state);
        PENDING.put(key, next);
        HANDLER.postDelayed(next, delayMs);
    }

    /**
     * 回后台定时冻结调用：该实例是否正被「无感跳转唤醒 / 网页免解链」托管。
     * 托管 = 有未完成的回冻任务，或仍处于解冻后的启动宽限窗口内。
     * 只按 pkg+user 判定，未被唤醒的实例一律 false，回后台定时照常按设定处理。
     */
    static boolean isGuarded(String pkg, int userId) {
        String k = key(pkg, userId);
        if (PENDING.containsKey(k)) {
            return true;
        }
        Long until = WAKE_UNTIL.get(k);
        if (until == null) {
            return false;
        }
        if (SystemClock.uptimeMillis() > until) {
            WAKE_UNTIL.remove(k);
            return false;
        }
        return true;
    }

    /**
     * 回后台定时是否该「让位」：仅当回后台定时与本次唤醒回冻都设为「立即」，
     * 且该实例仍被本调度器托管时成立。让位 = 延后执行，不是丢弃；调用方在
     * 托管结束后要补执行一次回后台定时。
     */
    static boolean shouldYield(String pkg, int userId) {
        if (!isGuarded(pkg, userId)) {
            return false;
        }
        if (!Boolean.TRUE.equals(IMMEDIATE.get(key(pkg, userId)))) {
            return false;
        }
        try {
            return JinHookConfig.bgDelaySeconds() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void markWake(String pkg, int userId) {
        WAKE_UNTIL.put(key(pkg, userId), SystemClock.uptimeMillis() + LAUNCH_GRACE_MS);
    }

    private static void clearWake(String pkg, int userId) {
        WAKE_UNTIL.remove(key(pkg, userId));
    }

    private static String key(String pkg, int userId) {
        return userId == 0 ? pkg : pkg + "@" + userId;
    }

    /**
     * 目标前台状态：-1=栈顶真值取不到，0=不在前台，1=在前台。
     * 优先复用「回后台定时冻结」的 currentTopKey 真值（按系统真值重算栈顶，最可靠），
     * 它没维护时退回本类从 ActivityTaskManagerService 直接反射栈顶。
     */
    private static int foregroundState(String pkg) {
        String top = null;
        try {
            top = BackgroundFreezeHook.foregroundPkg();
        } catch (Throwable ignored) {
        }
        if (top == null) {
            top = reflectedTopPkg();
        }
        if (top == null) {
            return -1;
        }
        return pkg.equals(top) ? 1 : 0;
    }

    /** 栈顶包名；从 system_server 的 ActivityTaskManagerService 直接反射，读不到返回 null。 */
    private static String reflectedTopPkg() {
        try {
            Class<?> atmsClass = Class.forName("com.android.server.wm.ActivityTaskManagerService");
            Object atms = getStaticObject(atmsClass, "sService");
            if (atms == null) {
                Class<?> sm = Class.forName("android.os.ServiceManager");
                atms = sm.getMethod("getService", String.class).invoke(null, "activity_task");
            }
            if (atms == null) {
                return null;
            }
            Object stack = call(atms, "getFocusedStack");
            if (stack == null) {
                stack = call(atms, "getTopStack");
            }
            if (stack == null) {
                return null;
            }
            Object top = call(stack, "topResumedActivity");
            if (top == null) {
                top = call(stack, "getTopResumedActivity");
            }
            if (top == null) {
                top = call(stack, "topActivity");
            }
            if (top == null) {
                return null;
            }
            Object info = getField(top, "info");
            Object name = info == null ? null : getField(info, "packageName");
            return name instanceof String ? (String) name : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object getStaticObject(Class<?> clazz, String name) {
        try {
            Field f = clazz.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object call(Object target, String name) {
        try {
            for (Method m : target.getClass().getMethods()) {
                if (name.equals(m.getName()) && m.getParameterCount() == 0) {
                    m.setAccessible(true);
                    return m.invoke(target);
                }
            }
        } catch (Throwable t) {
            return null;
        }
        return null;
    }

    private static Object getField(Object target, String name) {
        try {
            Class<?> c = target.getClass();
            while (c != null) {
                try {
                    Field f = c.getDeclaredField(name);
                    f.setAccessible(true);
                    return f.get(target);
                } catch (NoSuchFieldException e) {
                    c = c.getSuperclass();
                }
            }
        } catch (Throwable t) {
            return null;
        }
        return null;
    }
}
