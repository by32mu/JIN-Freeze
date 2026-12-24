package com.jin.freeze.widget;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.jin.freeze.R;
import com.jin.freeze.core.FreezeListStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 桌面「大文件夹」小组件的配置存储。
 *
 * <p>结构照 Hail 的 hail_folder_widgets：每个 widgetId 一份配置，存在
 * {@code jin_folder_widgets} 这个 SharedPreferences 里。应用项存实例键
 * （主用户是纯包名，双开/分身是 {@code pkg@999} 这种形式），用 {@code |} 分隔。
 */
public final class JinFolderWidgetStore {

    private static final String PREFS = "jin_folder_widgets";
    private static final String KEY_TITLE = "title_";
    private static final String KEY_ICON_SIZE = "icon_size_";
    private static final String KEY_BACKGROUND_ALPHA = "background_alpha_";
    private static final String KEY_BUTTON_ALPHA = "button_alpha_";
    private static final String KEY_SHOW_NAMES = "show_names_";
    private static final String KEY_APPS = "apps_";
    private static final String KEY_COLUMNS = "columns_";

    public static final int DEFAULT_ICON_SIZE = 96;
    public static final int MIN_ICON_SIZE = 48;
    public static final int MAX_ICON_SIZE = 96;
    // 透明度语义 0% 不透明 / 100% 全透明：默认 50% → alpha = 255 - round(50*255/100) = 127
    public static final int DEFAULT_BACKGROUND_ALPHA = 127;
    public static final int DEFAULT_BUTTON_ALPHA = 127;
    public static final int DEFAULT_COLUMNS = 5;
    public static final int MIN_COLUMNS = 2;
    public static final int MAX_COLUMNS = 6;
    /** 没有配置应用时默认选冻结名单前 N 个可用应用（与 Hail 一致）。 */
    public static final int DEFAULT_APP_COUNT = 16;

    private JinFolderWidgetStore() {
    }

    public static final class Config {
        public String title;
        public int iconSize;
        public int backgroundAlpha;
        /** 底部按钮透明度，0~255，默认 255 完全不透明。 */
        public int buttonAlpha;
        public boolean showNames;
        /** 小组件每行列数，2~6，默认 4。 */
        public int columns;
        /** 选中的应用实例键，按显示顺序保存。 */
        public List<String> apps;
        /** true = 用户保存过应用列表（哪怕是空列表）；false = 走默认前 16 个。 */
        public boolean hasSavedApps;

        public Config() {
            this.title = "";
            this.iconSize = DEFAULT_ICON_SIZE;
            this.backgroundAlpha = DEFAULT_BACKGROUND_ALPHA;
            this.buttonAlpha = DEFAULT_BUTTON_ALPHA;
            this.showNames = true;
            this.columns = DEFAULT_COLUMNS;
            this.apps = new ArrayList<>();
            this.hasSavedApps = false;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Config load(Context c, int widgetId) {
        Config cfg = new Config();
        if (c == null) {
            return cfg;
        }
        SharedPreferences sp = prefs(c);
        String defTitle = c.getString(R.string.widget_folder_title);
        if (defTitle == null) {
            defTitle = "";
        }
        String title = sp.getString(KEY_TITLE + widgetId, defTitle);
        cfg.title = title == null ? "" : title;
        cfg.iconSize = clamp(sp.getInt(KEY_ICON_SIZE + widgetId, DEFAULT_ICON_SIZE),
                MIN_ICON_SIZE, MAX_ICON_SIZE);
        cfg.backgroundAlpha = clamp(
                sp.getInt(KEY_BACKGROUND_ALPHA + widgetId, DEFAULT_BACKGROUND_ALPHA), 0, 255);
        cfg.buttonAlpha = clamp(
                sp.getInt(KEY_BUTTON_ALPHA + widgetId, DEFAULT_BUTTON_ALPHA), 0, 255);
        cfg.showNames = sp.getBoolean(KEY_SHOW_NAMES + widgetId, true);
        cfg.columns = clamp(sp.getInt(KEY_COLUMNS + widgetId, DEFAULT_COLUMNS),
                MIN_COLUMNS, MAX_COLUMNS);

        String raw = sp.getString(KEY_APPS + widgetId, null);
        if (raw == null) {
            cfg.hasSavedApps = false;
            // 新添加小组件时默认不勾选，由用户在配置页自己点选
            cfg.apps = new ArrayList<>();
        } else {
            cfg.hasSavedApps = true;
            cfg.apps = parseApps(raw);
        }
        return cfg;
    }

    public static void save(Context c, int widgetId, Config cfg) {
        if (c == null || cfg == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        if (cfg.apps != null) {
            for (int i = 0; i < cfg.apps.size(); i++) {
                String key = cfg.apps.get(i);
                if (key == null || key.trim().isEmpty()) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append('|');
                }
                sb.append(key.trim());
            }
        }
        prefs(c).edit()
                .putString(KEY_TITLE + widgetId, cfg.title == null ? "" : cfg.title)
                .putInt(KEY_ICON_SIZE + widgetId,
                        clamp(cfg.iconSize, MIN_ICON_SIZE, MAX_ICON_SIZE))
                .putInt(KEY_BACKGROUND_ALPHA + widgetId,
                        clamp(cfg.backgroundAlpha, 0, 255))
                .putInt(KEY_BUTTON_ALPHA + widgetId,
                        clamp(cfg.buttonAlpha, 0, 255))
                .putBoolean(KEY_SHOW_NAMES + widgetId, cfg.showNames)
                .putInt(KEY_COLUMNS + widgetId, clamp(cfg.columns, MIN_COLUMNS, MAX_COLUMNS))
                .putString(KEY_APPS + widgetId, sb.toString())
                .apply();
    }

    public static void delete(Context c, int[] widgetIds) {
        if (c == null || widgetIds == null || widgetIds.length == 0) {
            return;
        }
        SharedPreferences.Editor ed = prefs(c).edit();
        for (int id : widgetIds) {
            ed.remove(KEY_TITLE + id);
            ed.remove(KEY_ICON_SIZE + id);
            ed.remove(KEY_BACKGROUND_ALPHA + id);
            ed.remove(KEY_BUTTON_ALPHA + id);
            ed.remove(KEY_SHOW_NAMES + id);
            ed.remove(KEY_COLUMNS + id);
            ed.remove(KEY_APPS + id);
        }
        ed.apply();
    }

    private static List<String> parseApps(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String s : raw.split("\\|")) {
            String k = s == null ? "" : s.trim();
            if (!k.isEmpty() && !out.contains(k)) {
                out.add(k);
            }
        }
        return out;
    }

    /** 默认应用：冻结名单顺序里前 16 个当前可启动的应用。 */
    public static List<String> defaultApps(Context c) {
        List<String> available = availableApps(c);
        if (available.size() > DEFAULT_APP_COUNT) {
            return new ArrayList<>(available.subList(0, DEFAULT_APP_COUNT));
        }
        return available;
    }

    /**
     * 配置页可选的冻结名单应用：按名单顺序，只过滤已卸载/取不到应用信息的项。
     *
     * <p>不要用 queryIntentActivities 判断可启动：被冻结（disable-user / 暂停）的应用
     * 查不到 Launcher Activity，会把用户冻结名单里绝大多数应用都筛掉——配置页就只剩
     * 几个未冻结应用可选。冻结名单本身已经是用户挑选过的应用，直接列出来即可。
     */
    public static List<String> availableApps(Context c) {
        List<String> out = new ArrayList<>();
        if (c == null) {
            return out;
        }
        for (String key : orderedFreezeKeys(c)) {
            if (appInfo(c, packagePart(key)) == null) {
                continue;
            }
            out.add(key);
        }
        return out;
    }

    /** 冻结名单顺序：先按 order 里的自定义顺序，剩余项按字母序补齐。 */
    public static List<String> orderedFreezeKeys(Context c) {
        Set<String> keys = FreezeListStore.keys(c);
        if (keys.isEmpty()) {
            return new ArrayList<>();
        }
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        String raw = c.getSharedPreferences("freeze_list", Context.MODE_PRIVATE)
                .getString("order", "");
        if (raw != null && !raw.isEmpty()) {
            for (String line : raw.split("\n")) {
                String k = line == null ? "" : line.trim();
                if (!k.isEmpty() && keys.contains(k)) {
                    ordered.add(k);
                }
            }
        }
        List<String> rest = new ArrayList<>();
        for (String k : keys) {
            if (!ordered.contains(k)) {
                rest.add(k);
            }
        }
        Collections.sort(rest);
        ordered.addAll(rest);
        return new ArrayList<>(ordered);
    }

    /** 包是否还有可启动的 Launcher Activity（冻结停用中的应用也要算在内）。 */
    public static boolean isLaunchable(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return false;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(pkg);
            List<ResolveInfo> list = c.getPackageManager().queryIntentActivities(
                    intent, PackageManager.MATCH_DEFAULT_ONLY
                            | PackageManager.MATCH_DISABLED_COMPONENTS);
            return list != null && !list.isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 取应用信息；冻结停用的应用也要能取到。 */
    public static ApplicationInfo appInfo(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return null;
        }
        try {
            return c.getPackageManager().getApplicationInfo(
                    pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
        } catch (Throwable t) {
            return null;
        }
    }

    public static String packagePart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    public static int userIdPart(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        if (at >= 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    /** 与凚列表一致：999 叫双开，其它非主用户叫分身。 */
    public static String userSuffix(int userId) {
        if (userId == 0) {
            return "";
        }
        return userId == 999 ? "(双开)" : "(分身)";
    }

    public static String appLabel(Context c, String key, ApplicationInfo ai) {
        String pkg = packagePart(key);
        int userId = userIdPart(key);
        CharSequence label = null;
        if (ai != null) {
            try {
                label = ai.loadLabel(c.getPackageManager());
            } catch (Throwable ignored) {
            }
        }
        String name = label == null ? pkg : label.toString().trim();
        if (name.isEmpty()) {
            name = pkg;
        }
        return name + userSuffix(userId);
    }

    public static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}