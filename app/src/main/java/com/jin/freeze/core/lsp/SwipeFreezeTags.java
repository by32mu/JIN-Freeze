package com.jin.freeze.core.lsp;

import static com.jin.freeze.core.lsp.LspFreezePrefs.*;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.jin.freeze.core.Whitelist;
import com.jin.freeze.core.lsp.SwipeFreeze.Tag;

/** LSPosed 划卡/锁屏/后台冻结的标签解析与按分组筛选名单。 */
public final class SwipeFreezeTags {
    private SwipeFreezeTags() {
    }

    public static List<Tag> allTabs(Context context) {
        List<Tag> tabs = new ArrayList<>();
        String raw = prefs(context).getString(KEY_TABS, "");
        if (!raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    String id = o.optString("id", "");
                    String name = o.optString("name", "");
                    if (!id.isEmpty() && !name.isEmpty() && !containsTab(tabs, id)) {
                        tabs.add(new Tag(id, name));
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (!containsTab(tabs, TAB_USER)) {
            tabs.add(0, new Tag(TAB_USER, "用户应用"));
        }
        if (!containsTab(tabs, TAB_SYSTEM)) {
            tabs.add(Math.min(1, tabs.size()), new Tag(TAB_SYSTEM, "系统应用"));
        }
        return tabs;
    }

    public static boolean containsTab(List<Tag> tabs, String id) {
        for (Tag t : tabs) {
            if (t.id.equals(id)) {
                return true;
            }
        }
        return false;
    }

    public static Map<String, Set<String>> appTabMap(Context context) {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        String raw = prefs(context).getString(KEY_APP_TABS, "");
        if (raw.isEmpty()) {
            return map;
        }
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray names = o.names();
            if (names == null) {
                return map;
            }
            for (int i = 0; i < names.length(); i++) {
                String pkg = names.optString(i, "");
                if (pkg.isEmpty()) {
                    continue;
                }
                Set<String> tabs = new LinkedHashSet<>();
                // 新版本存数组（一个应用可属于多个分组），旧版本存单个字符串
                Object v = o.opt(pkg);
                if (v instanceof JSONArray) {
                    JSONArray arr = (JSONArray) v;
                    for (int k = 0; k < arr.length(); k++) {
                        String tab = arr.optString(k, "");
                        if (!tab.isEmpty()) {
                            tabs.add(tab);
                        }
                    }
                } else if (v instanceof String && !((String) v).isEmpty()) {
                    tabs.add((String) v);
                }
                if (!tabs.isEmpty()) {
                    map.put(pkg, tabs);
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    /** 凚 的全部分组（「按分组冻结」勾选界面用），默认全选。 */
    public static List<Tag> allTags(Context context) {
        return allTabs(context);
    }

    /** 名单键可能带「@用户」后缀；只在取包名信息（图标/系统应用判断）时使用，写配置时保留原键。 */
    public static String packagePart(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    public static boolean isSystemApp(Context context, String pkg) {
        try {
            return (context.getPackageManager().getApplicationInfo(pkg,
                    android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES).flags
                    & (android.content.pm.ApplicationInfo.FLAG_SYSTEM
                    | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 按勾选的分组解析出名单里的实例键（含下拉回退、白名单剔除、剔除凚自身）。
     * selected 为 null 时按「全选」处理，与设置页的默认勾选一致。
     */
    public static Set<String> packagesForTags(Context context, Set<String> selected) {
        Set<String> raw = prefs(context).getStringSet(KEY_PKGS, new HashSet<>());
        Map<String, Set<String>> mapping = appTabMap(context);
        List<Tag> tabs = allTabs(context);
        Set<String> picked = selected;
        if (picked == null) {
            picked = new HashSet<>();
            for (Tag t : tabs) {
                picked.add(t.id);
            }
        }
        Set<String> white = Whitelist.enabled(context)
                ? prefs(context).getStringSet("freeze_whitelist", null)
                : null;
        String self = context.getPackageName();
        Set<String> result = new HashSet<>();
        for (String key : raw) {
            if (key.isEmpty() || key.equals(self)) {
                continue;
            }
            if (white != null && white.contains(key)) {
                continue;
            }
            String pkg = packagePart(key);
            Set<String> mapped = mapping.get(key);
            if (mapped == null) {
                mapped = mapping.get(pkg);
            }
            Set<String> set = new HashSet<>();
            if (mapped != null) {
                for (String tab : mapped) {
                    if (containsTab(tabs, tab)) {
                        set.add(tab);
                    }
                }
            }
            if (set.isEmpty()) {
                set.add(isSystemApp(context, pkg) ? TAB_SYSTEM : TAB_USER);
            }
            for (String tab : set) {
                if (picked.contains(tab)) {
                    result.add(key);
                    break;
                }
            }
        }
        return result;
    }
}
