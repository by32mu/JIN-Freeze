package com.jin.freeze.xposed;

import com.jin.freeze.xposed.runtime.HookKit;
import com.jin.freeze.xposed.runtime.ThawStats;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * 冻结/解冻监听（只做解冻统计，不落任何调试日志）。
 *
 * 挂三处：
 *  - com.android.server.am.Freezer 的 freeze/thaw 相关方法
 *  - com.miui.server.greeze.GreezeManagerStub 的方法
 *  - android.os.Process.setProcessFrozen(int,int,boolean)
 *
 * GreezeManagerService#thaw 的回调喂给 ThawStats，作为「系统解冻次数」的唯一数据源。
 */
public final class FreezeProbe {

    private static boolean installed;

    private FreezeProbe() {
    }

    static void install(ClassLoader cl, HookKit kit) {
        if (installed) {
            return;
        }
        installed = true;
        // AOSP 末端入口（ColorOS 等非小米 ROM 上真正可挂的入口，挂 thaw 供解冻统计）
        hookClass(cl, kit, "com.android.server.am.Freezer",
                new String[]{"freeze", "thaw", "unfreeze"}, true, true);
        // HyperOS 真正的冻结服务（运行时确认存在，thawUid 就是解冻入口）。
        // 这里的解冻回调同时喂给 ThawStats，作为「系统解冻次数」的唯一数据源。
        hookClass(cl, kit, "com.miui.server.greeze.GreezeManagerService",
                new String[]{"freeze", "thaw", "greeze"}, false, true);
        // MIUI/HyperOS 桥
        hookClass(cl, kit, "com.miui.server.greeze.GreezeManagerStub",
                new String[]{"freeze", "thaw", "greeze", "report", "concerned"}, false);
        // 其它可能经手的入口：存在就挂，不存在跳过
        hookClass(cl, kit, "miui.greeze.IGreezeManager$Stub$Proxy",
                new String[]{"freeze", "thaw", "greeze", "quick"}, false);
        hookClass(cl, kit, "com.android.server.am.CachedAppOptimizer",
                new String[]{"freeze", "thaw"}, false, true);
        hookClass(cl, kit, "com.android.server.am.OomAdjusterModernImpl",
                new String[]{"freeze", "thaw"}, false);
        hookClass(cl, kit, "com.android.server.am.ActivityManagerService",
                new String[]{"setProcessFrozen", "freezeProcess", "unfreezeProcess"}, false);
    }

    private static void hookClass(ClassLoader cl, HookKit kit, String className,
                                  String[] keywords, boolean required) {
        hookClass(cl, kit, className, keywords, required, false);
    }

    private static void hookClass(ClassLoader cl, HookKit kit, String className,
                                  String[] keywords, boolean required, boolean stats) {
        try {
            Class<?> target = Class.forName(className, false, cl);
            for (Method method : target.getDeclaredMethods()) {
                String name = method.getName().toLowerCase(Locale.ROOT);
                if (!match(name, keywords) || isGetter(name)) {
                    continue;
                }
                final String methodName = method.getName();
                final boolean trackThaw = stats && name.contains("thaw");
                if (!trackThaw) {
                    continue;
                }
                kit.hook(method, (thisObj, args, proceed) -> {
                    try {
                        ThawStats.onProbeThaw(methodName, args);
                    } catch (Throwable ignored) {
                    }
                    return proceed.run();
                });
            }
        } catch (Throwable t) {
            if (required) {
                kit.log("FreezeProbe 无法挂 " + className + ": " + t);
            }
        }
    }

    private static boolean match(String name, String[] keywords) {
        for (String key : keywords) {
            if (name.contains(key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isGetter(String name) {
        return name.startsWith("is") || name.startsWith("get") || name.startsWith("has")
                || name.startsWith("to") || name.startsWith("toString");
    }
}