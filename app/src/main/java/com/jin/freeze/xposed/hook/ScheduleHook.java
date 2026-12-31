package com.jin.freeze.xposed.hook;

import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.JinModule;

import com.jin.freeze.core.lsp.SwipeFreeze;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * 计划任务（定时冻结 / 定时解冻）的 system_server 侧调度。
 *
 * - 规则来自 /data/system/jin_freeze_list.json 的 plans 数组（App 通过 SwipeFreeze 写入）；
 * - 用系统 Context 的 AlarmManager 排 RTC_WAKEUP 精确闹钟：到点直接在 system_server 里
 *   调 JinFreeze 执行，再自动重排下一次；不依赖凚 App 进程存活；
 * - 重启后 system_server 启动时重新安装本 hook，读配置自动重排；
 * - App 修改计划 / 打开凚时会发 PLAN_REFRESH 广播，触发这里重读配置并重排。
 */
public final class ScheduleHook {

    private static final String ACTION_ALARM = "com.jin.freeze.action.SYSTEM_PLAN_ALARM";
    private static final String ACTION_REFRESH = "com.jin.freeze.action.PLAN_REFRESH";
    private static final int REQ_ALARM = 0x9A22;
    private static final long DUE_WINDOW_MS = 90_000L;
    /** 计划调度能力心跳：App 据此判断当前 system_server 模块是否带 ScheduleHook。 */
    private static final String SCHED_HEARTBEAT_PATH = "/data/system/jin_freeze_sched";

    private static Context appContext;
    private static Handler handler;
    private static boolean registered;
    private static volatile long pendingAt;

    private static final BroadcastReceiver ALARM_RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_ALARM.equals(intent.getAction())) {
                return;
            }
            if (!trustedSender(this)) {
                android.util.Log.w("JinPlan", "忽略非系统发送的计划闹钟广播");
                return;
            }
            onAlarmFired();
        }
    };

    private static final BroadcastReceiver REFRESH_RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    private ScheduleHook() {
    }

    private static HookKit kitRef;
    private static int registerRetry;

    private static final Runnable REGISTER_RETRY = new Runnable() {
        @Override
        public void run() {
            if (registered) {
                return;
            }
            if (tryRegister()) {
                refresh();
                return;
            }
            if (registerRetry <= 120 && handler != null) {
                handler.postDelayed(this, 1000L);
            }
        }
    };

    public static void install(ClassLoader classLoader, HookKit kit) {
        Context context = systemContext(kit);
        if (context == null) {
            kit.log("计划任务：取不到 system Context，放弃安装");
            return;
        }
        appContext = context;
        kitRef = kit;
        handler = new Handler(Looper.getMainLooper());
        if (tryRegister()) {
            refresh();
        } else if (handler != null) {
            // system_server 刚起步时 ActivityManager 还没发布，registerReceiver 会 NPE：
            // 首帧后再延迟重试，注册成功后立刻排一次计划闹钟
            handler.postDelayed(REGISTER_RETRY, 1500L);
        }
    }

    private static boolean tryRegister() {
        if (registered) {
            return true;
        }
        try {
            appContext.registerReceiver(ALARM_RECEIVER, new IntentFilter(ACTION_ALARM),
                    null, handler, Context.RECEIVER_EXPORTED);
            appContext.registerReceiver(REFRESH_RECEIVER, new IntentFilter(ACTION_REFRESH),
                    null, handler, Context.RECEIVER_EXPORTED);
            registered = true;
            if (registerRetry > 0 && kitRef != null) {
                kitRef.log("计划任务：注册广播成功（重试 " + registerRetry + " 次后）");
            }
            com.jin.freeze.xposed.runtime.HookStatusReporter.markFeatureReady("schedule", "广播接收器已注册");
            return true;
        } catch (Throwable t) {
            if (registerRetry == 0 && kitRef != null) {
                kitRef.log("计划任务：注册广播失败（稍后重试） " + t);
            }
            registerRetry++;
            return false;
        }
    }

    /** 读配置，算最早的下一次触发并排系统闹钟。 */
    private static void refresh() {
        try {
            if (appContext == null) {
                return;
            }
            if (!registered) {
                return;
            }
            writeSchedHeartbeat();
            JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
            long now = System.currentTimeMillis();
            long earliest = -1L;
            if (snap != null) {
                for (JinHookConfig.Snapshot.PlanSched p : snap.plans) {
                    if (p == null || !p.enabled) {
                        continue;
                    }
                    long fire = p.nextFire(now);
                    if (fire > 0 && (earliest < 0 || fire < earliest)) {
                        earliest = fire;
                    }
                }
            }
            AlarmManager am = (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            PendingIntent pi = alarmPendingIntent();
            am.cancel(pi);
            pendingAt = 0L;
            if (earliest < 0) {
                return;
            }
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi);
            } catch (Throwable t) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, pi);
            }
            pendingAt = earliest;
        } catch (Throwable ignored) {
        }
    }

    private static void onAlarmFired() {
        pendingAt = 0L;
        try {
            JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
            if (snap == null) {
                return;
            }
            long now = System.currentTimeMillis();
            for (JinHookConfig.Snapshot.PlanSched p : snap.plans) {
                if (p == null || !p.enabled) {
                    continue;
                }
                long fire = p.nextFire(now - DUE_WINDOW_MS);
                if (fire <= 0 || fire > now + 2000L) {
                    continue;
                }
                try {
                    execute(snap, p);
                } catch (Throwable ignored) {
                }
            }
        } finally {
            refresh();
        }
    }

    private static void execute(JinHookConfig.Snapshot snap, JinHookConfig.Snapshot.PlanSched p) {
        List<JinHookConfig.Instance> targets = JinHookConfig.planTargets(snap, p);
        if (targets.isEmpty()) {
            return;
        }
        boolean freeze = p.isFreeze();
        String fgKey = (freeze && JinHookConfig.protectForeground())
                ? BackgroundFreezeHook.foregroundKey() : null;
        for (JinHookConfig.Instance inst : targets) {
            try {
                if (freeze) {
                    if (fgKey != null && !fgKey.isEmpty() && fgKey.equals(inst.key())) {
                        continue;
                    }
                    JinFreeze.freeze(inst.pkg, "plan", inst.userId);
                } else {
                    JinFreeze.unfreezeNow(inst.pkg, inst.userId, "plan");
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static PendingIntent alarmPendingIntent() {
        Intent intent = new Intent(ACTION_ALARM).setPackage(appContext.getPackageName());
        return PendingIntent.getBroadcast(appContext, REQ_ALARM, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static boolean trustedSender(BroadcastReceiver receiver) {
        try {
            Object uid = BroadcastReceiver.class.getMethod("getSendingUid").invoke(receiver);
            if (!(uid instanceof Integer)) {
                return true;
            }
            int value = (Integer) uid;
            if (value < 0) {
                return true;
            }
            return value == 1000 || value == android.os.Process.myUid();
        } catch (Throwable t) {
            return true;
        }
    }

    private static void writeSchedHeartbeat() {
        try {
            java.io.File file = new java.io.File(SCHED_HEARTBEAT_PATH);
            byte[] data = ("1 " + System.currentTimeMillis()).getBytes("UTF-8");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file)) {
                out.write(data);
            }
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static Context systemContext(HookKit kit) {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object current = activityThread.getMethod("currentActivityThread").invoke(null);
            java.lang.reflect.Method method =
                    activityThread.getDeclaredMethod("getSystemContext");
            method.setAccessible(true);
            return (Context) method.invoke(current);
        } catch (Throwable t) {
            kit.log("反射获取 system Context 失败: " + t);
            return null;
        }
    }
}