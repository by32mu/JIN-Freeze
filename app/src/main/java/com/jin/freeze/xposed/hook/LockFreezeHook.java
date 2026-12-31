package com.jin.freeze.xposed.hook;

import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.runtime.ProcessFreezer;
import com.jin.freeze.xposed.runtime.ThawStats;
import com.jin.freeze.xposed.JinModule;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 锁屏冻结：灭屏后按设置延时冻结名单内应用。
 *
 * - 开关与延时秒数都写在 /data/system/jin_freeze_list.json，名单与分组口径和划卡冻结一致；
 * - 延时 0 秒 = 锁屏立即冻结；1-300 秒用精确闹钟（深度睡眠也能到点）；
 * - 中途解锁（ACTION_USER_PRESENT）取消尚未触发的闹钟；
 * - 接收器常驻注册，改设置只需重写配置，不用重启 system_server。
 */
public final class LockFreezeHook {

    private static final String TAG = "JinLockFreeze";
    private static final String ACTION_ALARM = "com.jin.freeze.action.LOCK_FREEZE_ALARM";
    private static final String ACTION_STATUS_PING = "com.jin.freeze.action.STATUS_PING";
    private static final String ACTION_STATUS_PONG = "com.jin.freeze.action.STATUS_PONG";
    /** 与 App 侧 LspStatus.EXTRA_THAW_CLEAR_KEY 一致：ping 里带这个键就清对应应用的解冻统计。 */
    private static final String EXTRA_THAW_CLEAR_KEY = "thaw_clear_key";
    private static final int REQUEST_CODE = 0x51F;
    private static final int MAX_ATTEMPTS = 240;

    private static Context appContext;
    private static Handler handler;
    private static boolean screenRegistered;
    private static boolean alarmRegistered;
    private static boolean statusRegistered;

    /** 当前是否处于锁屏状态（灭屏后、解锁前） */
    private static volatile boolean locked;
    /** 尚未触发的冻结闹钟时间点（elapsedRealtime），0 表示没有 */
    private static volatile long pendingAt;
    /** 本次锁屏压制实际新冻住的实例：解锁后只恢复这些，不动用户原本已冻结的应用。 */
    private static final Object SESSION_LOCK = new Object();
    private static final Map<String, JinHookConfig.Instance> LOCK_FROZEN =
            new LinkedHashMap<>();
    private static Runnable pendingUnfreeze;

    private static final BroadcastReceiver SCREEN_RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                onScreenOff();
            } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                onUnlocked();
            }
        }
    };

    private static final BroadcastReceiver ALARM_RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_ALARM.equals(intent.getAction())) {
                return;
            }
            if (!trustedSender(this)) {
                android.util.Log.w(TAG, "忽略非系统发送的冻结闹钟广播");
                return;
            }
            onAlarmFired();
        }
    };

    private LockFreezeHook() {
    }

    /** 设置页探测模块是否在线：收到 ping 回 pong，只用于权限行展示。 */
    private static final BroadcastReceiver STATUS_RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!ACTION_STATUS_PING.equals(intent.getAction())) {
                return;
            }
            // 「忽略且重新测算」：清内存计数并立即重写统计文件，交给看门狗线程做，避免占用主线程
            String clearKey = intent.getStringExtra(EXTRA_THAW_CLEAR_KEY);
            if (clearKey != null && !clearKey.isEmpty()) {
                ProcessFreezer.postDelayed(() -> ThawStats.clear(clearKey), 0);
            }
            Intent reply = new Intent(ACTION_STATUS_PONG)
                    .setPackage("com.jin.freeze")
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            context.sendBroadcast(reply);
        }
    };

    public static void install(ClassLoader classLoader, HookKit kit) {
        Context context = systemContext(kit);
        if (context == null) {
            kit.log("锁屏冻结：取不到 system Context，放弃安装");
            return;
        }
        appContext = context;
        handler = new Handler(Looper.getMainLooper());
        // onSystemServerStarting 阶段 IActivityManager 还没 publish，直接注册会 NPE，
        // 轮询到 AMS 就绪后再注册（与划卡冻结同一时机）。
        registerWhenReady(kit, 0);
    }

    private static void registerWhenReady(HookKit kit, int attempt) {
        if (amsPublished() && tryRegister(kit)) {
            kit.log("锁屏冻结已注册");
            com.jin.freeze.xposed.runtime.HookStatusReporter.markFeatureReady("lock", "广播接收器已注册");
            return;
        }
        if (attempt >= MAX_ATTEMPTS) {
            kit.log("锁屏冻结：等待 AMS 就绪超时，未注册");
            return;
        }
        handler.postDelayed(() -> registerWhenReady(kit, attempt + 1), 500);
    }

    private static boolean tryRegister(HookKit kit) {
        if (!screenRegistered) {
            try {
                IntentFilter filter = new IntentFilter();
                filter.addAction(Intent.ACTION_SCREEN_OFF);
                filter.addAction(Intent.ACTION_USER_PRESENT);
                // 灭屏/解锁是系统受保护广播；显式给 EXPORTED 兼容 targetSdk 34+ 的注册要求
                appContext.registerReceiver(SCREEN_RECEIVER, filter, null, handler,
                        Context.RECEIVER_EXPORTED);
                screenRegistered = true;
            } catch (Throwable t) {
                kit.log("注册屏幕广播失败: " + t);
            }
        }
        if (!alarmRegistered) {
            try {
                // 闹钟广播由系统（uid 1000）发出，跨 uid 投递要求显式 EXPORTED
                appContext.registerReceiver(ALARM_RECEIVER,
                        new IntentFilter(ACTION_ALARM), null, handler,
                        Context.RECEIVER_EXPORTED);
                alarmRegistered = true;
            } catch (Throwable t) {
                kit.log("注册闹钟广播失败: " + t);
            }
        }
        if (!statusRegistered) {
            try {
                appContext.registerReceiver(STATUS_RECEIVER,
                        new IntentFilter(ACTION_STATUS_PING), null, handler,
                        Context.RECEIVER_EXPORTED);
                statusRegistered = true;
            } catch (Throwable t) {
                kit.log("注册状态广播失败: " + t);
            }
        }
        return screenRegistered && alarmRegistered && statusRegistered;
    }

    /** ActivityManager.getService() 是 @hide，反射取；非空说明 IActivityManager 已 publish。 */
    private static boolean amsPublished() {
        try {
            Object service = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            return service != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void onScreenOff() {
        locked = true;
        cancelPendingUnfreeze();
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        boolean on = snap != null && snap.lockEnabled;
        int delay = snap == null ? 0 : snap.lockDelaySeconds;
        if (!on) {
            cancelAlarm("锁屏冻结开关关闭");
            clearLockFrozen();
            return;
        }
        if (delay <= 0) {
            // 「立即冻结」档：锁屏即冻结，不设闹钟
            cancelAlarm("立即档，无需闹钟");
            freezeAll("lock-immediate");
            return;
        }
        scheduleAlarm(delay);
    }

    private static void onUnlocked() {
        locked = false;
        cancelAlarm("解锁取消未到点的定时冻结");
        // 开机盘点可能在应用自启前就跑完了：解锁后再补一次（每次开机最多一次）
        try {
            ProcessFreezer.requestUnlockSweep();
        } catch (Throwable ignored) {
        }
        cancelPendingUnfreeze();
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || !snap.lockUnfreeze) {
            clearLockFrozen();
            return;
        }
        scheduleUnfreeze(snap.lockUnfreezeDelaySeconds);
    }

    /** 记录本次锁屏新冻住的实例；若解锁已完成，补排一次解锁恢复，避免漏解。 */
    private static void recordFrozen(JinHookConfig.Instance instance) {
        if (instance == null) {
            return;
        }
        if (!JinHookConfig.lockUnfreezeTarget(instance)) {
            return;
        }
        synchronized (SESSION_LOCK) {
            LOCK_FROZEN.put(instance.key(), instance);
        }
        if (!locked) {
            handler.post(() -> {
                if (!locked) {
                    JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
                    if (snap != null && snap.lockUnfreeze) {
                        cancelPendingUnfreeze();
                        scheduleUnfreeze(snap.lockUnfreezeDelaySeconds);
                    } else {
                        clearLockFrozen();
                    }
                }
            });
        }
    }

    private static void scheduleUnfreeze(int delaySeconds) {
        synchronized (SESSION_LOCK) {
            if (LOCK_FROZEN.isEmpty()) {
                return;
            }
        }
        final int delay = Math.max(0, Math.min(300, delaySeconds));
        pendingUnfreeze = () -> {
            pendingUnfreeze = null;
            if (locked) {
                return;
            }
            JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
            if (snap == null || !snap.lockUnfreeze) {
                clearLockFrozen();
                return;
            }
            List<JinHookConfig.Instance> out;
            synchronized (SESSION_LOCK) {
                if (LOCK_FROZEN.isEmpty()) {
                    return;
                }
                out = new ArrayList<>(LOCK_FROZEN.values());
                LOCK_FROZEN.clear();
            }
            JinFreeze.unfreezeAll(out, "lock-unfreeze");
        };
        if (delay <= 0) {
            handler.post(pendingUnfreeze);
        } else {
            handler.postDelayed(pendingUnfreeze, delay * 1000L);
        }
    }

    private static void cancelPendingUnfreeze() {
        if (pendingUnfreeze != null) {
            handler.removeCallbacks(pendingUnfreeze);
            pendingUnfreeze = null;
        }
    }

    private static void clearLockFrozen() {
        synchronized (SESSION_LOCK) {
            LOCK_FROZEN.clear();
        }
    }

    /** 当前是否已解锁（灭屏后、解锁前为 false）。 */
    public static boolean isUnlocked() {
        return !locked;
    }

    private static void onAlarmFired() {
        pendingAt = 0L;
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || !snap.lockEnabled) {
            return;
        }
        if (!locked) {
            return;
        }
        freezeAll("lock-timeout");
    }

    private static void freezeAll(String reason) {
        // 名单里是实例键：按每条自己的 userId 冻结，锁屏（当前用户 0）不会误冻主应用
        List<JinHookConfig.Instance> packages = JinHookConfig.freezablePackages();
        if (packages.isEmpty()) {
            return;
        }
        JinFreeze.freezeAll(packages, reason, LockFreezeHook::recordFrozen);
    }

    private static void scheduleAlarm(int seconds) {
        AlarmManager alarmManager =
                (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        long triggerAt = SystemClock.elapsedRealtime() + seconds * 1000L;
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt, alarmPendingIntent());
            pendingAt = triggerAt;
        } catch (Throwable t) {
            android.util.Log.w(TAG, "设置精确闹钟失败", t);
        }
    }

    private static void cancelAlarm(String reason) {
        if (pendingAt == 0L) {
            return;
        }
        pendingAt = 0L;
        AlarmManager alarmManager =
                (AlarmManager) appContext.getSystemService(Context.ALARM_SERVICE);
        if (alarmManager == null) {
            return;
        }
        try {
            alarmManager.cancel(alarmPendingIntent());
        } catch (Throwable t) {
            android.util.Log.w(TAG, "取消闹钟失败", t);
        }
    }

    private static PendingIntent alarmPendingIntent() {
        Intent intent = new Intent(ACTION_ALARM).setPackage(appContext.getPackageName());
        return PendingIntent.getBroadcast(appContext, REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 只接受系统（ui 1000）或本进程发出的广播。 */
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

    /** 反射取 ActivityThread.getSystemContext()：system_server 里常驻的 Context。 */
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