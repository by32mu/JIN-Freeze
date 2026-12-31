package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.runtime.JinFreeze;

import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * JinFreeze 的组件/Intent 解析辅助：冻结包被禁用时仍能拿到目标 ActivityInfo。
 * 方法从 JinFreeze 原样迁出，保持反射参数顺序与回退顺序不变。
 */
public final class JinFreezeResolve {

    private JinFreezeResolve() {
    }

    /**
     * DoL 启用后 Request.resolveActivity 偶尔仍按旧缓存返回 null（真机实测支付宝
     * TransProcessPayActivity），直接向 IPackageManager 取一次 ActivityInfo 补到请求里。
     */
    public static ActivityInfo resolveComponent(ComponentName cn, int userId) {
        Object manager = JinFreeze.packageManager();
        if (manager == null || cn == null) {
            return null;
        }
        // 分身用户 enabled 状态刚切回 ENABLED 时，ActivityStarter 的解析缓存可能还没刷；
        // 带 MATCH_DISABLED_COMPONENTS 先拿到 ActivityInfo，再由 makeLaunchable 清掉禁用标记，
        // 避免第一次点击因 aInfo=null 直接失败、要点第二次。
        long longFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        int intFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        for (Method method : manager.getClass().getMethods()) {
            if (!"getActivityInfo".equals(method.getName())) {
                continue;
            }
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 3 || types[0] != ComponentName.class) {
                continue;
            }
            Object flags;
            if (types[1] == long.class) {
                flags = Long.valueOf(longFlags);
            } else if (types[1] == int.class) {
                flags = Integer.valueOf(intFlags);
            } else {
                continue;
            }
            try {
                Object result = method.invoke(manager, cn, flags, userId);
                if (result instanceof ActivityInfo) {
                    return (ActivityInfo) result;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 解析隐式 / 只带 package 的 Intent（例如淘宝 scheme 拉起、流体云跳转）。
     * 冻结包处于 disabled 状态，普通解析会被过滤掉，这里带 MATCH_DISABLED_COMPONENTS 去找目标 Activity。
     */
    public static ActivityInfo resolveIntent(Intent intent, int userId) {
        if (intent == null) {
            return null;
        }
        final long longFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        final int intFlags = PackageManager.MATCH_DISABLED_COMPONENTS;
        ActivityInfo ai = resolveIntentOn(JinFreeze.packageManagerInternal(), intent, userId, longFlags, intFlags);
        if (ai != null) {
            return ai;
        }
        return resolveIntentOn(JinFreeze.packageManager(), intent, userId, longFlags, intFlags);
    }

    private static ActivityInfo resolveIntentOn(Object target, Intent intent, int userId,
                                                long longFlags, int intFlags) {
        if (target == null) {
            return null;
        }
        for (Method m : target.getClass().getMethods()) {
            if (!"resolveIntent".equals(m.getName())) {
                continue;
            }
            Class<?>[] types = m.getParameterTypes();
            if (types.length != 4 || types[0] != Intent.class || types[1] != String.class
                    || types[3] != int.class) {
                continue;
            }
            Object flags;
            if (types[2] == long.class) {
                flags = Long.valueOf(longFlags);
            } else if (types[2] == int.class) {
                flags = Integer.valueOf(intFlags);
            } else {
                continue;
            }
            try {
                ActivityInfo ai = activityInfoOf(m.invoke(target, intent, intent.getType(), flags, userId));
                if (ai != null) {
                    return ai;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static ActivityInfo activityInfoOf(Object resolved) {
        if (resolved == null) {
            return null;
        }
        if (resolved instanceof ActivityInfo) {
            return (ActivityInfo) resolved;
        }
        try {
            Method get = resolved.getClass().getMethod("getActivityInfo");
            Object v = get.invoke(resolved);
            if (v instanceof ActivityInfo) {
                return (ActivityInfo) v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = resolved.getClass().getField("activityInfo");
            Object v = f.get(resolved);
            if (v instanceof ActivityInfo) {
                return (ActivityInfo) v;
            }
        } catch (Throwable ignored) {
        }
        try {
            Field f = resolved.getClass().getDeclaredField("activityInfo");
            f.setAccessible(true);
            Object v = f.get(resolved);
            if (v instanceof ActivityInfo) {
                return (ActivityInfo) v;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}