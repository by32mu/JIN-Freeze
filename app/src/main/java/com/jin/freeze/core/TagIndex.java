package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 分组索引：把「分组」还原成「名单里的哪些实例键」。
 *
 * <p>分组、应用归属、名单三份数据都躺在 {@code freeze_list} 偏好里（与列表页同源）：
 * <ul>
 *   <li>{@code tabs}：分组定义（id / name / visible / custom）</li>
 *   <li>{@code app_tabs}：应用 → 分组 id 数组（没有归属时按 FLAG_SYSTEM 落回内置分组）</li>
 *   <li>{@code pkgs}：名单实例键（主用户 {@code com.xxx}、分身 {@code com.xxx@999}）</li>
 * </ul>
 *
 * <p>这套映射与 {@link SwipeFreeze#buildConfig(Context)} 给 hook 的那份完全同构，
 * 免得「划卡冻结按分组」与「快捷方式按分组」挑出两批不同的应用。
 */
public final class TagIndex {

    private static final String PREFS = SwipeFreeze.PREFS;
    private static final String KEY_TABS = "tabs";
    private static final String KEY_APP_TABS = "app_tabs";
    private static final String KEY_PKGS = "pkgs";
    private static final String TAB_USER = "user";
    private static final String TAB_SYSTEM = "system";

    /** 一个分组（id + 显示名）。 */
    public static final class Tag {
        public final String id;
        public final String name;

        Tag(String id, String name) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
        }
    }

    private TagIndex() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 全部分组，内置「用户应用 / 系统应用」一定在且排最前。 */
    public static List<Tag> tabs(Context c) {
        List<Tag> out = new ArrayList<>();
        String raw = prefs(c).getString(KEY_TABS, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    String id = o.optString("id", "");
                    String name = o.optString("name", "");
                    if (id.isEmpty() || name.isEmpty() || contains(out, id)) {
                        continue;
                    }
                    out.add(new Tag(id, name));
                }
            } catch (Throwable ignored) {
            }
        }
        if (!contains(out, TAB_USER)) {
            out.add(0, new Tag(TAB_USER, "用户应用"));
        }
        if (!contains(out, TAB_SYSTEM)) {
            out.add(Math.min(1, out.size()), new Tag(TAB_SYSTEM, "系统应用"));
        }
        return out;
    }

    private static boolean contains(List<Tag> tabs, String id) {
        for (Tag t : tabs) {
            if (t.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    /** 应用 → 分组数组（兼容旧版本存的单个字符串）。 */
    private static Map<String, Set<String>> appTabMap(Context c) {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        String raw = prefs(c).getString(KEY_APP_TABS, "");
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray names = o.names();
            if (names == null) {
                return map;
            }
            for (int i = 0; i < names.length(); i++) {
                String key = names.optString(i, "");
                if (key.isEmpty()) {
                    continue;
                }
                Set<String> set = new LinkedHashSet<>();
                Object v = o.opt(key);
                if (v instanceof JSONArray) {
                    JSONArray arr = (JSONArray) v;
                    for (int k = 0; k < arr.length(); k++) {
                        String tab = arr.optString(k, "");
                        if (!tab.isEmpty()) {
                            set.add(tab);
                        }
                    }
                } else if (v instanceof String) {
                    String tab = (String) v;
                    if (!tab.isEmpty()) {
                        set.add(tab);
                    }
                }
                if (!set.isEmpty()) {
                    map.put(key, set);
                }
            }
        } catch (Throwable ignored) {
        }
        return map;
    }

    /**
     * 勾选的分组 → 名单里的实例键集合。
     *
     * <p>{@code tagIds} 为空表示「不挑分组」，调用方自己决定是全部还是拒绝；
     * 这里按「空 = 全部名单」处理，与桌面自带的「一键冻结」同一口径。
     *
     * <p>白名单照旧剔除：白名单是「任何冻结通道都不冻」的红线，快捷方式也不例外。
     */
    public static Set<String> keysInTags(Context c, Set<String> tagIds) {
        Set<String> out = new LinkedHashSet<>();
        SharedPreferences sp = prefs(c);
        Set<String> pkgs = sp.getStringSet(KEY_PKGS, new HashSet<>());
        Map<String, Set<String>> mapping = appTabMap(c);
        List<Tag> tabs = tabs(c);
        boolean all = tagIds == null || tagIds.isEmpty();

        for (String key : pkgs) {
            if (key == null || key.isEmpty()) {
                continue;
            }
            if (all) {
                out.add(key);
                continue;
            }
            String pkg = packagePart(key);
            Set<String> mapped = mapping.get(key);
            if (mapped == null) {
                mapped = mapping.get(pkg);
            }
            Set<String> mine = new HashSet<>();
            if (mapped != null) {
                for (String tab : mapped) {
                    if (contains(tabs, tab)) {
                        mine.add(tab);
                    }
                }
            }
            if (mine.isEmpty()) {
                mine.add(isSystemApp(c, pkg) ? TAB_SYSTEM : TAB_USER);
            }
            for (String want : tagIds) {
                if (mine.contains(want)) {
                    out.add(key);
                    break;
                }
            }
        }
        // 白名单：与 buildConfig 一致，按实例键精确剔除
        if (Whitelist.enabled(c)) {
            Set<String> white = sp.getStringSet("freeze_whitelist", null);
            if (white != null && !white.isEmpty()) {
                out.removeAll(white);
                // 白名单可能按纯包名记主用户，分身键要单独比一次
                Set<String> drop = new HashSet<>();
                for (String key : out) {
                    if (key.indexOf('@') > 0 && white.contains(packagePart(key))) {
                        drop.add(key);
                    }
                }
                out.removeAll(drop);
            }
        }
        return out;
    }

    /** 某个实例键实际命中的分组 id；没有归属时落回内置「用户应用/系统应用」。 */
    public static List<String> tagsOfKey(Context c, String key) {
        Map<String, List<String>> one = tagsOfKeys(c, java.util.Collections.singletonList(key));
        List<String> hit = one.get(key);
        return hit == null ? new ArrayList<String>() : hit;
    }

    /**
     * 批量取多个实例键的分组归属：tabs / app_tabs 只解析一次，避免配置页逐应用重复解析 JSON。
     */
    public static Map<String, List<String>> tagsOfKeys(Context c, java.util.Collection<String> keys) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (c == null || keys == null || keys.isEmpty()) {
            return out;
        }
        List<Tag> tabs = tabs(c);
        Map<String, Set<String>> mapping = appTabMap(c);
        for (String key : keys) {
            List<String> tags = new ArrayList<>();
            if (key == null || key.isEmpty()) {
                out.put(key, tags);
                continue;
            }
            String pkg = packagePart(key);
            Set<String> mapped = mapping.get(key);
            if (mapped == null) {
                mapped = mapping.get(pkg);
            }
            if (mapped != null) {
                for (String tab : mapped) {
                    if (contains(tabs, tab) && !tags.contains(tab)) {
                        tags.add(tab);
                    }
                }
            }
            if (tags.isEmpty()) {
                tags.add(isSystemApp(c, pkg) ? TAB_SYSTEM : TAB_USER);
            }
            out.put(key, tags);
        }
        return out;
    }

    /** 纯包名：兼容「pkg@999」的分身实例键。 */
    private static String packagePart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 包是否系统应用（列表里「落回内置分组」用的同一个判据）。 */
    static boolean isSystemApp(Context c, String pkg) {
        try {
            ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
        } catch (Throwable t) {
            return false;
        }
    }
}
