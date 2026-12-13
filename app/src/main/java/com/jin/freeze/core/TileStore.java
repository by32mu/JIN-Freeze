package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

/**
 * 「创建快捷方式」里的磁贴槽位台账。
 *
 * <p>系统的快捷设置磁贴按 {@code ComponentName} 区分，一个 Service 就是一个磁贴，
 * 没法给任意页面动态生成组件。所以这里预置若干个固定槽位（PageTile1Service …），
 * 每个槽位在偏好里绑定一个 LaunchTarget 的 key：绑了就用这个页面的名字和图标，
 * 没绑就停在「不可用」状态等下一个页面来占。
 *
 * <p>和快捷方式一样，key 描述目标是哪个页面，点磁贴时由 QuickLaunchActivity 解冻再启动。
 */
public final class TileStore {

    /** 与 LaunchTarget / ShortcutStore 共用一份偏好。 */
    private static final String PREFS = "quick_launch";
    private static final String KEY_SLOTS = "tile_slots";
    /** 预置的槽位数，必须与 PageTileService 的子类数量一致。 */
    public static final int SLOTS = 10;

    /**
     * 「凚自身快捷方式」占槽位时的假包名：那时 cls 存动作名（freeze / hide_on …），
     * key 存标签表（逗号分隔，空串 = 全部应用），点磁贴由 PageTileService 还原成同一套动作。
     */
    public static final String SELF_PKG = "@self";

    /** 一个槽位上的绑定。 */
    public static final class Slot {
        /** 槽位号，1 起。 */
        public final int slot;
        public final String key;
        public final String name;
        public final String pkg;
        public final String cls;
        /** 自定义图标的本地路径，空 = 用页面自己的图标。 */
        public final String iconPath;

        Slot(int slot, String key, String name, String pkg, String cls, String iconPath) {
            this.slot = slot;
            this.key = key == null ? "" : key;
            this.name = name == null ? "" : name;
            this.pkg = pkg == null ? "" : pkg;
            this.cls = cls == null ? "" : cls;
            this.iconPath = iconPath == null ? "" : iconPath;
        }
    }

    private TileStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static JSONObject all(Context c) {
        try {
            String raw = prefs(c).getString(KEY_SLOTS, "");
            if (raw == null || raw.isEmpty()) {
                return new JSONObject();
            }
            return new JSONObject(raw);
        } catch (Throwable ignored) {
            return new JSONObject();
        }
    }

    /** 槽位上绑定的页面，没绑返回 null。 */
    public static Slot slot(Context c, int slot) {
        JSONObject o = all(c).optJSONObject(String.valueOf(slot));
        if (o == null) {
            return null;
        }
        String pkg = o.optString("pkg", "");
        if (pkg.isEmpty()) {
            return null;
        }
        return new Slot(slot, o.optString("key", ""), o.optString("name", ""),
                pkg, o.optString("cls", ""), o.optString("icon", ""));
    }

    /** 这个页面当前占着哪个槽位，没占返回 0。 */
    public static int slotOf(Context c, String pkg, String cls) {
        JSONObject o = all(c);
        for (int i = 1; i <= SLOTS; i++) {
            JSONObject s = o.optJSONObject(String.valueOf(i));
            if (s != null && pkg != null && pkg.equals(s.optString("pkg", ""))
                    && cls != null && cls.equals(s.optString("cls", ""))) {
                return i;
            }
        }
        return 0;
    }

    /**
     * 给页面占一个空槽位。
     *
     * @return 占到的槽位号；槽位满了返回 0
     */
    public static int alloc(Context c, String key, String name, String pkg, String cls) {
        return alloc(c, key, name, pkg, cls, "");
    }

    /** 同上，另外记下自定义图标路径（空 = 用页面自己的图标）。 */
    public static int alloc(Context c, String key, String name, String pkg, String cls,
                            String iconPath) {
        JSONObject o = all(c);
        for (int i = 1; i <= SLOTS; i++) {
            if (o.optJSONObject(String.valueOf(i)) == null) {
                try {
                    JSONObject s = new JSONObject();
                    s.put("key", key);
                    s.put("name", name);
                    s.put("pkg", pkg);
                    s.put("cls", cls);
                    s.put("icon", iconPath == null ? "" : iconPath);
                    s.put("at", System.currentTimeMillis());
                    o.put(String.valueOf(i), s);
                } catch (Throwable ignored) {
                    return 0;
                }
                prefs(c).edit().putString(KEY_SLOTS, o.toString()).apply();
                return i;
            }
        }
        return 0;
    }

    /** 槽位是否被别人（不是这个页面）占着。 */
    public static boolean takenByOther(Context c, int slot, String pkg, String cls) {
        Slot s = slot(c, slot);
        if (s == null) {
            return false;
        }
        return !(pkg != null && pkg.equals(s.pkg) && cls != null && cls.equals(s.cls));
    }

    /**
     * 把页面绑到指定槽位（用户自己挑第几个磁贴）。
     *
     * <p>同一个页面换槽位时会顺手解掉旧槽位，避免一个页面占两格。
     *
     * @return 绑定成功返回槽位号；该槽位已被别的页面占用返回 0
     */
    public static int bind(Context c, int slot, String key, String name,
                           String pkg, String cls, String iconPath) {
        if (slot < 1 || slot > SLOTS || takenByOther(c, slot, pkg, cls)) {
            return 0;
        }
        int old = slotOf(c, pkg, cls);
        JSONObject o = all(c);
        if (old > 0 && old != slot) {
            o.remove(String.valueOf(old));
        }
        try {
            JSONObject s = new JSONObject();
            s.put("key", key == null ? "" : key);
            s.put("name", name == null ? "" : name);
            s.put("pkg", pkg == null ? "" : pkg);
            s.put("cls", cls == null ? "" : cls);
            s.put("icon", iconPath == null ? "" : iconPath);
            s.put("at", System.currentTimeMillis());
            o.put(String.valueOf(slot), s);
        } catch (Throwable t) {
            return 0;
        }
        prefs(c).edit().putString(KEY_SLOTS, o.toString()).apply();
        return slot;
    }

    /**
     * 强行把页面绑到指定槽位：槽位上原来那个页面直接被顶掉。
     *
     * <p>给「点已占用的格子换绑」用 —— 和 {@link #bind} 的差别就是不再因为占用而失败。
     *
     * @return 绑定成功返回槽位号；参数越界返回 0
     */
    public static int bindForce(Context c, int slot, String key, String name,
                                String pkg, String cls, String iconPath) {
        if (slot < 1 || slot > SLOTS) {
            return 0;
        }
        int old = slotOf(c, pkg, cls);
        JSONObject o = all(c);
        if (old > 0 && old != slot) {
            o.remove(String.valueOf(old));
        }
        try {
            JSONObject s = new JSONObject();
            s.put("key", key == null ? "" : key);
            s.put("name", name == null ? "" : name);
            s.put("pkg", pkg == null ? "" : pkg);
            s.put("cls", cls == null ? "" : cls);
            s.put("icon", iconPath == null ? "" : iconPath);
            s.put("at", System.currentTimeMillis());
            o.put(String.valueOf(slot), s);
        } catch (Throwable t) {
            return 0;
        }
        prefs(c).edit().putString(KEY_SLOTS, o.toString()).apply();
        return slot;
    }

    /** 第一个空槽位，1 起；满返回 0。 */    public static int firstFree(Context c) {
        JSONObject o = all(c);
        for (int i = 1; i <= SLOTS; i++) {
            if (o.optJSONObject(String.valueOf(i)) == null) {
                return i;
            }
        }
        return 0;
    }

    /** 解绑一个槽位：磁贴本身留给用户在快捷设置里删，这里只让它变「不可用」。 */
    public static void free(Context c, int slot) {
        JSONObject o = all(c);
        if (o.optJSONObject(String.valueOf(slot)) == null) {
            return;
        }
        o.remove(String.valueOf(slot));
        prefs(c).edit().putString(KEY_SLOTS, o.toString()).apply();
    }

    /** 用在列表里显示「已在磁贴 N」。 */
    public static String describe(Context c, String pkg, String cls) {
        int s = slotOf(c, pkg, cls);
        return s == 0 ? "" : "磁贴 " + s;
    }
}
