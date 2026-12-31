package com.jin.freeze.xposed.hook;

import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.JinModule;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.FileOutputStream;
import java.util.Map;

/**
 * 列表应用更新重新压制：LSPosed 原生通道。
 *
 * <p>在 system_server 里注册 ACTION_PACKAGE_REPLACED 接收器，收到应用覆盖更新后直接按
 * 凚 同步过来的快照（实例键 -> 上次压制时的 lastUpdateTime）判断，并调用 JinFreeze
 * 原生补压，不依赖凚 App 进程存活、不依赖 RootFlash 守护，也不需要 shell。
 *
 * <p>安装成功后写心跳 /data/system/jin_freeze_refreeze；App 侧读到心跳后会跳过自己的
 * 广播/Job/打开凚巡检链路，避免同一个更新被 shell 再补压一遍。旧模块没有这个 hook
 * 时没有心跳，App 侧仍照旧兜底。
 */
public final class RefreezeUpdateHook {

    private static final String HEARTBEAT_PATH = "/data/system/jin_freeze_refreeze";

    private static Context appContext;
    private static Handler handler;
    private static HookKit kitRef;
    private static boolean registered;
    private static int registerRetry;

    /** 同一次更新（实例键 + lastUpdateTime）只补压一次，防止系统重复投递广播时反复执行。 */
    private static final Map<String, Long> HANDLED = new java.util.concurrent.ConcurrentHashMap<>();

    private static final BroadcastReceiver RECEIVER = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (context == null || intent == null
                    || !Intent.ACTION_PACKAGE_REPLACED.equals(intent.getAction())) {
                return;
            }
            Uri data = intent.getData();
            final String pkg = data == null ? null : data.getSchemeSpecificPart();
            if (pkg == null || pkg.isEmpty()) {
                return;
            }
            final Context app = context.getApplicationContext() != null
                    ? context.getApplicationContext() : context;
            final PendingResult pending = goAsync();
            new Thread(() -> {
                try {
                    handleReplaced(app, pkg);
                } catch (Throwable t) {
                    if (kitRef != null) {
                        kitRef.log("更新重新压制异常: " + t);
                    }
                } finally {
                    try {
                        pending.finish();
                    } catch (Throwable ignored) {
                    }
                }
            }, "jin-refreeze-update-sys").start();
        }
    };

    private static final Runnable REGISTER_RETRY_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            if (registered) {
                return;
            }
            if (tryRegister()) {
                return;
            }
            if (registerRetry <= 120 && handler != null) {
                handler.postDelayed(this, 1000L);
            }
        }
    };

    private RefreezeUpdateHook() {
    }

    public static void install(ClassLoader classLoader, HookKit kit) {
        kitRef = kit;
        Context context = systemContext(kit);
        if (context == null) {
            kit.log("更新重新压制：取不到 system Context，放弃安装");
            return;
        }
        appContext = context;
        handler = new Handler(Looper.getMainLooper());
        if (tryRegister()) {
            // 已注册
        } else if (handler != null) {
            // 系统刚起步时 ActivityManager 尚未发布，registerReceiver 可能失败，稍后重试
            handler.postDelayed(REGISTER_RETRY_RUNNABLE, 1500L);
        }
    }

    public static boolean isRegistered() {
        return registered;
    }

    private static boolean tryRegister() {
        if (registered) {
            return true;
        }
        if (appContext == null) {
            return false;
        }
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_REPLACED);
            filter.addDataScheme("package");
            appContext.registerReceiver(RECEIVER, filter, null, handler, Context.RECEIVER_EXPORTED);
            registered = true;
            writeHeartbeat();
            com.jin.freeze.xposed.runtime.HookStatusReporter.markFeatureReady("refreeze", "接收器注册成功");
            if (kitRef != null) {
                kitRef.log("更新重新压制：system_server 接收器注册成功");
            }
            return true;
        } catch (Throwable t) {
            if (registerRetry == 0 && kitRef != null) {
                kitRef.log("更新重新压制：注册接收器失败（稍后重试） " + t);
            }
            registerRetry++;
            return false;
        }
    }

    private static void handleReplaced(Context context, String pkg) {
        JinHookConfig.Snapshot snap = JinHookConfig.snapshot();
        if (snap == null || !snap.refreezeOnUpdate || snap.refreezeSnapshot.isEmpty()) {
            return;
        }
        boolean didAny = false;
        for (Map.Entry<String, Long> e : snap.refreezeSnapshot.entrySet()) {
            String key = e.getKey();
            if (key == null || !pkg.equals(packagePart(key))) {
                continue;
            }
            // 快照里可能残留已从列表移除的键；必须仍在当前列表名单里才补压
            if (snap.packages != null && !snap.packages.contains(key)) {
                continue;
            }
            int userId = userIdPart(key);
            long now = lastUpdateTime(context, pkg, userId);
            Long saved = e.getValue();
            if (now <= 0 || saved == null || now == saved.longValue()) {
                continue;
            }
            Long handled = HANDLED.get(key);
            if (handled != null && handled.longValue() == now) {
                continue;
            }
            HANDLED.put(key, now);
            JinFreeze.freezeNoProtect(pkg, "refreeze-update", userId);
            didAny = true;
        }
        if (didAny && kitRef != null) {
            kitRef.log("更新重新压制(LSPosed): " + pkg);
        }
    }

    private static long lastUpdateTime(Context context, String pkg, int userId) {
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            if (userId != 0) {
                try {
                    Object userHandle = Class.forName("android.os.UserHandle")
                            .getMethod("of", int.class).invoke(null, userId);
                    Object userCtx = context.getClass()
                            .getMethod("createContextAsUser",
                                    Class.forName("android.os.UserHandle"), int.class)
                            .invoke(context, userHandle, 0);
                    if (userCtx instanceof Context) {
                        pm = ((Context) userCtx).getPackageManager();
                    }
                } catch (Throwable ignored) {
                }
            }
            PackageInfo pi = pm.getPackageInfo(pkg, 0);
            return pi == null ? 0L : pi.lastUpdateTime;
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static String packagePart(String key) {
        if (key == null) {
            return "";
        }
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    private static int userIdPart(String key) {
        if (key == null) {
            return 0;
        }
        int at = key.lastIndexOf('@');
        if (at > 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    private static void writeHeartbeat() {
        try {
            java.io.File file = new java.io.File(HEARTBEAT_PATH);
            byte[] data = ("1 " + System.currentTimeMillis()).getBytes("UTF-8");
            try (FileOutputStream out = new FileOutputStream(file)) {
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
            kit.log("更新重新压制：反射获取 system Context 失败: " + t);
            return null;
        }
    }
}