package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.hook.QueryShield;

import com.jin.freeze.xposed.hook.LauncherHideHook;

import java.util.List;

/**
 * QueryShield 查询结果条目的反射辅助：解包 ResolveInfo、读写字段、伪造启用态与回包。
 * 方法从 QueryShield 原样迁出，反射字段名与失败降级行为不变。
 */
public final class QueryShieldInfo {

    private QueryShieldInfo() {
    }

    /**
     * 伪造启用态：让 PMS 查询的调用方把这个入口当成「可用」。
     * 冻结管家 fakeEnabled 同口径——enabled=true、ApplicationInfo.enabled=true、
     * enabledSetting 归 0（隐藏字段，必须反射），并清掉 label/icon 缓存，
     * 逼桌面重新从包里读真实图标，而不是用缓存里的空图标。
     */
    public static void fakeEnabled(Object resolveInfo) {
        if (resolveInfo == null) {
            return;
        }
        Object target = unwrapItem(resolveInfo);
        setField(target, "labelRes", 0);
        setField(target, "nonLocalizedLabel", null);
        setField(target, "icon", 0);
        Object ai = activityInfoOf(target);
        if (ai == null) {
            return;
        }
        fakeEnabledActivity(ai);
        setField(ai, "labelRes", 0);
        setField(ai, "nonLocalizedLabel", null);
        setField(ai, "icon", 0);
    }

    private static void fakeEnabledActivity(Object activity) {
        setField(activity, "enabled", Boolean.TRUE);
        Object app = field(activity, "applicationInfo");
        if (app == null) {
            return;
        }
        setField(app, "enabled", Boolean.TRUE);
        setField(app, "enabledSetting", 0);
    }

    /**
     * 桌面多入口挑一个：① 类名以 .default 结尾（冻结管家第一口径）→
     * ② 问 PM 这个包的默认启动 Activity → ③ 第一个。
     */
    public static Object pickLauncherEntry(String pkg, int userId, List<Object> group) {
        for (Object item : group) {
            String name = itemActivityName(item);
            if (name != null && name.endsWith(".default")
                    && LauncherHideHook.isEntryUsable(item)) {
                return item;
            }
        }
        String def = LauncherHideHook.defaultLauncherActivity(pkg, userId);
        if (def != null && !def.isEmpty()) {
            for (Object item : group) {
                if (def.equals(itemActivityName(item))) {
                    return item;
                }
            }
        }
        for (Object item : group) {
            if (LauncherHideHook.isEntryUsable(item)) {
                return item;
            }
        }
        return group.get(0);
    }

    /** 按原返回类型回包：原本是 ParceledListSlice 就新造一个；造不出来返回 null 表示放弃。 */
    public static Object wrapLike(Object origin, List<?> rebuilt) {
        if (origin instanceof List) {
            return rebuilt;
        }
        try {
            Class<?> slice = Class.forName("android.content.pm.ParceledListSlice",
                    false, origin.getClass().getClassLoader());
            return slice.getConstructor(List.class).newInstance(rebuilt);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 条目对应的 ActivityInfo：ResolveInfo 的 public 字段，反射取以免依赖具体实现类。 */
    private static Object activityInfoOf(Object item) {
        Object target = unwrapItem(item);
        return target == null ? null : field(target, "activityInfo");
    }

    private static Object unwrapItem(Object item) {
        if (item == null) {
            return null;
        }
        if (field(item, "activityInfo") != null) {
            return item;
        }
        Object ri = field(item, "resolveInfo");
        if (ri != null && field(ri, "activityInfo") != null) {
            return ri;
        }
        try {
            Object v = item.getClass().getMethod("getResolveInfo").invoke(item);
            if (v != null && field(v, "activityInfo") != null) {
                return v;
            }
        } catch (Throwable ignored) {
        }
        return item;
    }

    public static String itemPackage(Object item) {
        Object ai = activityInfoOf(item);
        return ai == null ? null : stringField(ai, "packageName");
    }

    public static String itemActivityName(Object item) {
        Object ai = activityInfoOf(item);
        return ai == null ? null : stringField(ai, "name");
    }

    private static Object field(Object target, String name) {
        try {
            return target.getClass().getField(name).get(target);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String stringField(Object target, String name) {
        Object v = field(target, name);
        return v instanceof String ? (String) v : null;
    }

    private static void setField(Object target, String name, Object value) {
        try {
            java.lang.reflect.Field f = target.getClass().getField(name);
            f.set(target, value);
        } catch (Throwable ignored) {
            // 字段被裁剪 / 改了类型都不该影响查询结果
        }
    }

    /** unwrapSlice 声明抛 Throwable，这里收成 null（取不到内部 List 就放弃处理）。 */
    public static List<?> sliceOf(Object r) {
        try {
            return LauncherHideHook.unwrapSlice(r);
        } catch (Throwable t) {
            return null;
        }
    }
}