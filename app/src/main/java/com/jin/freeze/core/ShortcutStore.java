package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 已创建的快捷方式清单（桌面固定快捷方式的本地台账）。
 *
 * <p>系统只认「当前被桌面固定着」的那几个，一旦用户在桌面上删掉图标就查不到了；
 * 而设置页的「快捷方式列表」要能把创建过的都列出来，所以这里单独记一份。
 * 每条的 {@link Rec#id} 与 requestPinShortcut 用的 shortcutId 一致，
 * 用 {@link #pinnedIds(Context)} 就能判断它此刻还在不在桌面。
 */
public final class ShortcutStore {

    /** 与 LaunchTarget 共用一份偏好，快捷方式的 key/目标都在这里。 */
    private static final String PREFS = "quick_launch";
    private static final String KEY_RECORDS = "shortcut_records";

    /** 一条已创建的快捷方式。 */
    public static final class Rec {
        /** requestPinShortcut 的 shortcutId（只能含字母数字下划线）。 */
        public final String id;
        /** LaunchTarget 的启动 key，点开时靠它找回 pkg/cls。 */
        public final String key;
        public final String name;
        public final String pkg;
        public final String cls;
        public final long createdAt;
        /** 自定义图标在私有目录里的路径，空 = 用页面/应用自己的图标。 */
        public final String iconPath;
        /** 目标用户：0=主用户，999 等=双开/分身。 */
        public final int user;

        public Rec(String id, String key, String name, String pkg, String cls, long createdAt) {
            this(id, key, name, pkg, cls, createdAt, "", 0);
        }

        public Rec(String id, String key, String name, String pkg, String cls,
                   long createdAt, String iconPath) {
            this(id, key, name, pkg, cls, createdAt, iconPath, 0);
        }

        public Rec(String id, String key, String name, String pkg, String cls,
                   long createdAt, String iconPath, int user) {
            this.id = id == null ? "" : id;
            this.key = key == null ? "" : key;
            this.name = name == null ? "" : name;
            this.pkg = pkg == null ? "" : pkg;
            this.cls = cls == null ? "" : cls;
            this.createdAt = createdAt;
            this.iconPath = iconPath == null ? "" : iconPath;
            this.user = Math.max(0, user);
        }
    }

    private ShortcutStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 全部记录，最近创建的在前。 */
    public static List<Rec> list(Context c) {
        List<Rec> out = new ArrayList<>();
        String raw = prefs(c).getString(KEY_RECORDS, "");
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                Rec r = new Rec(o.optString("id", ""), o.optString("key", ""),
                        o.optString("name", ""), o.optString("pkg", ""),
                        o.optString("cls", ""), o.optLong("at", 0L),
                        o.optString("icon", ""), o.optInt("user", 0));
                if (!r.id.isEmpty() && !r.pkg.isEmpty()) {
                    out.add(r);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 这个页面是不是已经建过快捷方式（用于列表行显示「已创建」）。 */
    public static Rec find(Context c, String pkg, String cls) {
        return find(c, pkg, cls, 0);
    }

    /** 指定用户下的页面记录（主应用与双开的同一页面分开登记）。 */
    public static Rec find(Context c, String pkg, String cls, int userId) {
        for (Rec r : list(c)) {
            if (r.pkg.equals(pkg) && r.cls.equals(cls) && r.user == userId) {
                return r;
            }
        }
        return null;
    }

    /**
     * 记一条：同一个页面只保留最新那条（重复创建时更新名字与 key，不堆重复行）。
     * 新记录排到最前，设置页里刚建的一眼能看到。
     */
    public static void add(Context c, Rec rec) {
        if (rec == null || rec.id.isEmpty() || rec.pkg.isEmpty()) {
            return;
        }
        List<Rec> all = list(c);
        JSONArray arr = new JSONArray();
        try {
            JSONObject first = toJson(rec);
            arr.put(first);
            for (Rec r : all) {
                if (r.pkg.equals(rec.pkg) && r.cls.equals(rec.cls) && r.user == rec.user) {
                    continue;
                }
                if (r.id.equals(rec.id)) {
                    continue;
                }
                arr.put(toJson(r));
            }
        } catch (Throwable ignored) {
        }
        prefs(c).edit().putString(KEY_RECORDS, arr.toString()).apply();
    }

    private static JSONObject toJson(Rec r) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", r.id);
        o.put("key", r.key);
        o.put("name", r.name);
        o.put("pkg", r.pkg);
        o.put("cls", r.cls);
        o.put("at", r.createdAt);
        o.put("icon", r.iconPath);
        o.put("user", r.user);
        return o;
    }

    public static void remove(Context c, String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        JSONArray arr = new JSONArray();
        try {
            for (Rec r : list(c)) {
                if (r.id.equals(id)) {
                    continue;
                }
                arr.put(toJson(r));
            }
        } catch (Throwable ignored) {
        }
        prefs(c).edit().putString(KEY_RECORDS, arr.toString()).apply();
    }

    /**
     * 此刻真正被桌面固定着的 shortcutId 集合。
     * API 25 以下没有固定快捷方式这一套，返回空集（列表里全部按「已移除」显示）。
     */
    public static Set<String> pinnedIds(Context c) {
        Set<String> out = new HashSet<>();
        try {
            android.content.pm.ShortcutManager sm =
                    c.getSystemService(android.content.pm.ShortcutManager.class);
            if (sm == null) {
                return out;
            }
            for (android.content.pm.ShortcutInfo si : sm.getPinnedShortcuts()) {
                if (si != null && si.getId() != null && si.isEnabled()) {
                    out.add(si.getId());
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }
}
