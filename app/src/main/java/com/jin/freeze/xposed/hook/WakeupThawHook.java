package com.jin.freeze.xposed.hook;

import com.jin.freeze.xposed.runtime.JinHookConfig;
import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.runtime.ProcessFreezer;

import android.content.pm.ApplicationInfo;

import java.lang.reflect.Method;

/**
 * 即停Lite 拉起管理：系统为广播 / Service / ContentProvider / JobScheduler 拉起新进程时，
 * 不唤醒被即停的旧进程，而是把新起的 pid 稍后重新冻住。
 * 这样媒体会话、通知栏控制、播放服务都无法把已即停的应用拉起来恢复播放。
 */
public final class WakeupThawHook {

    private static final String[] CLASS_NAMES = {
            "com.android.server.am.ActivityManagerService",
            "com.android.server.am.ProcessList",
    };

    private WakeupThawHook() {
    }

    public static void install(ClassLoader classLoader, HookKit kit) {
        int count = 0;
        for (String name : CLASS_NAMES) {
            Class<?> clazz = findClass(name, classLoader);
            if (clazz == null) {
                continue;
            }
            for (Method method : clazz.getDeclaredMethods()) {
                if (!"startProcessLocked".equals(method.getName())) {
                    continue;
                }
                Class<?>[] types = method.getParameterTypes();
                if (types.length < 2 || types[0] != String.class) {
                    continue;
                }
                if (kit.hook(method, WakeupThawHook::handle)) {
                    count++;
                }
            }
        }
        kit.log("WakeupThaw Hook: 已挂 " + count + " 个 startProcessLocked");
    }

    private static Object handle(Object thisObj, Object[] args, HookKit.Proceed proceed)
            throws Throwable {
        String pkg = null;
        int userId = 0;
        try {
            String[] target = tombTarget(args);
            if (target != null) {
                pkg = target[0];
                userId = Integer.parseInt(target[1]);
                ProcessFreezer.refreezeLater(pkg, userId);
            }
        } catch (Throwable ignored) {
        }
        Object ret = proceed.run();
        // 新进程拉起后把 pid 登记给看门狗，之后巡检不再全量扫 /proc
        if (pkg != null) {
            try {
                ProcessFreezer.notePid(pkg, userId, pidOf(ret, args));
            } catch (Throwable ignored) {
            }
        }
        return ret;
    }

    /** 命中即停目标时返回 {pkg, userId}，否则 null。 */
    private static String[] tombTarget(Object[] args) {
        if (args == null || args.length == 0 || !JinHookConfig.tombEnabled()) {
            return null;
        }
        String processName = args[0] instanceof String ? (String) args[0] : null;
        String pkg = null;
        int userId = 0;
        for (Object arg : args) {
            if (arg instanceof ApplicationInfo) {
                ApplicationInfo info = (ApplicationInfo) arg;
                pkg = info.packageName;
                userId = info.uid / 100000;
                break;
            }
        }
        if (pkg == null && processName != null && !processName.isEmpty()) {
            int colon = processName.indexOf(':');
            pkg = colon > 0 ? processName.substring(0, colon) : processName;
        }
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        if (!ProcessFreezer.isTombed(pkg)) {
            return null;
        }
        return new String[]{pkg, String.valueOf(userId)};
    }

    /** 从 startProcessLocked 的返回值（ProcessRecord）或入参里取新进程 pid，取不到返回 -1。 */
    private static int pidOf(Object record, Object[] args) {
        int pid = intField(record, "pid");
        if (pid <= 0) {
            pid = intField(record, "mPid");
        }
        if (pid <= 0 && args != null) {
            for (Object arg : args) {
                if (arg == null || !arg.getClass().getName().contains("ProcessRecord")) {
                    continue;
                }
                pid = intField(arg, "pid");
                if (pid <= 0) {
                    pid = intField(arg, "mPid");
                }
                if (pid > 0) {
                    break;
                }
            }
        }
        return pid;
    }

    private static int intField(Object obj, String name) {
        if (obj == null) {
            return -1;
        }
        try {
            java.lang.reflect.Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getInt(obj);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static Class<?> findClass(String name, ClassLoader classLoader) {
        try {
            return Class.forName(name, false, classLoader);
        } catch (Throwable t) {
            return null;
        }
    }
}