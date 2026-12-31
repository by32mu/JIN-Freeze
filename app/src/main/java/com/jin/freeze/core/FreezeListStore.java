package com.jin.freeze.core;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.SwipeFreeze;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * 冻结名单的读写入口（应用内 SharedPreferences，主用户实例键就是纯包名）。
 *
 * <p>名单在 freeze_list 偏好里由三份数据共同决定：
 * <ul>
 *   <li>{@code pkgs}：StringSet，判断「在不在名单里」；</li>
 *   <li>{@code order}：换行分隔的自定义顺序，决定列表里的排列；</li>
 *   <li>{@code app_tabs}：JSON，记录每个应用落在哪个分组页。</li>
 * </ul>
 * 只写其中一份会出现「加进去了但列表里看不见」或「顺序里残留已移除的包」，
 * 所以这里统一三份一起改，改完通知模块同步名单。
 *
 * <p>偷电审计 / 正在运行这类独立页面要「直接加入列表」时走这里，
 * 不依赖冻结列表页面是否在前台。
 */
public final class FreezeListStore {

    private static final String PREFS = "freeze_list";
    private static final String KEY_PKGS = "pkgs";
    private static final String KEY_ORDER = "order";
    private static final String KEY_APP_TABS = "app_tabs";
    private static final String KEY_CUSTOM = "custom_order";
    /** ROM 拒绝 shell 停用的系统应用：列表里挂「禁停」角标，说明不是没生效、是系统不让。 */
    private static final String KEY_ROM_LOCKED = "rom_locked";
    /** ROM 拒绝暂停的系统应用：只能保持冻结，进入列表自动迁移时直接跳过。 */
    private static final String KEY_FREEZE_ONLY = "freeze_only_pkgs";
    /** 本轮模式转换已经失败/提示过：进列表自动迁移不再重复尝试；下次主动模式转换时清掉。 */
    private static final String KEY_MIGRATE_MUTED = "migrate_cycle_muted";

    private FreezeListStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static Set<String> keys(Context c) {
        return new HashSet<>(prefs(c).getStringSet(KEY_PKGS, new HashSet<>()));
    }

    public static boolean contains(Context c, String pkg) {
        return pkg != null && !pkg.isEmpty() && keys(c).contains(pkg);
    }

    /** ROM 拒绝 shell 停用的系统应用（只能保持暂停）：列表里用「禁停」图标代替雪花/暂停标识。 */
    public static Set<String> romLockedKeys(Context c) {
        return new HashSet<>(prefs(c).getStringSet(KEY_ROM_LOCKED, new HashSet<>()));
    }

    /** 记下「系统不让停用」的应用；这些包下次冻结失败不再当成凚的问题。 */
    public static void markRomLocked(Context c, java.util.Collection<String> pkgs) {
        if (c == null || pkgs == null || pkgs.isEmpty()) {
            return;
        }
        SharedPreferences sp = prefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(KEY_ROM_LOCKED, new HashSet<>()));
        if (cur.addAll(pkgs)) {
            sp.edit().putStringSet(KEY_ROM_LOCKED, cur).apply();
        }
    }

    /** 该应用这次真的停用了（换了通道 / ROM 放行）：把「禁停」标记撤掉。 */
    public static void clearRomLocked(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return;
        }
        SharedPreferences sp = prefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(KEY_ROM_LOCKED, new HashSet<>()));
        if (cur.remove(pkg)) {
            sp.edit().putStringSet(KEY_ROM_LOCKED, cur).apply();
        }
    }

    /** 系统拒绝暂停、只能保持冻结的应用。 */
    public static Set<String> freezeOnlyKeys(Context c) {
        return new HashSet<>(prefs(c).getStringSet(KEY_FREEZE_ONLY, new HashSet<>()));
    }

    public static void markFreezeOnly(Context c, java.util.Collection<String> pkgs) {
        if (c == null || pkgs == null || pkgs.isEmpty()) {
            return;
        }
        SharedPreferences sp = prefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(KEY_FREEZE_ONLY, new HashSet<>()));
        if (cur.addAll(pkgs)) {
            sp.edit().putStringSet(KEY_FREEZE_ONLY, cur).apply();
        }
    }

    /** 暂停真的成功了 / ROM 放开了暂停：撤掉「只能冻结」标记。 */
    public static void clearFreezeOnly(Context c, String pkg) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return;
        }
        SharedPreferences sp = prefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(KEY_FREEZE_ONLY, new HashSet<>()));
        if (cur.remove(pkg)) {
            sp.edit().putStringSet(KEY_FREEZE_ONLY, cur).apply();
        }
    }

    /** 本轮模式转换已结束（失败或用户选了本次不再提醒）：进列表自动检查不再重复处理。 */
    public static boolean isMigrateMuted(Context c) {
        return c != null && prefs(c).getBoolean(KEY_MIGRATE_MUTED, false);
    }

    public static void setMigrateMuted(Context c, boolean muted) {
        if (c == null) {
            return;
        }
        prefs(c).edit().putBoolean(KEY_MIGRATE_MUTED, muted).apply();
    }


    /**
     * 指定分组加入名单：app_tabs 存的是「包名 → 分组 id 数组」，与列表页口径一致。
     *
     * @param tabId 为空时按系统/用户应用自动落内置分组
     */
    public static boolean add(Context c, String pkg, String tabId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        SharedPreferences sp = prefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(KEY_PKGS, new HashSet<>()));
        if (!cur.add(pkg)) {
            // 已经在名单里：把顺序里缺的这一项补回去，避免「在名单但看不见」
            ensureOrdered(sp, pkg);
            return false;
        }
        SharedPreferences.Editor ed = sp.edit().putStringSet(KEY_PKGS, cur);
        ed.putString(KEY_ORDER, appendOrder(sp.getString(KEY_ORDER, ""), pkg));
        ed.putBoolean(KEY_CUSTOM, true);
        try {
            JSONObject tabs = new JSONObject(sp.getString(KEY_APP_TABS, "{}"));
            JSONArray arr = new JSONArray();
            arr.put(tabId == null || tabId.isEmpty() ? tabOf(c, pkg) : tabId);
            tabs.put(pkg, arr);
            ed.putString(KEY_APP_TABS, tabs.toString());
        } catch (Exception ignored) {
        }
        ed.apply();
        FreezeSync.syncAsync(c);
        return true;
    }

    /** 移出冻结名单（只摘名单，不解冻、不卸载）。 */
    public static void remove(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        SharedPreferences sp = prefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(KEY_PKGS, new HashSet<>()));
        if (!cur.remove(pkg)) {
            return;
        }
        SharedPreferences.Editor ed = sp.edit().putStringSet(KEY_PKGS, cur);
        ed.putString(KEY_ORDER, removeOrder(sp.getString(KEY_ORDER, ""), pkg));
        try {
            JSONObject tabs = new JSONObject(sp.getString(KEY_APP_TABS, "{}"));
            if (tabs.has(pkg)) {
                tabs.remove(pkg);
                ed.putString(KEY_APP_TABS, tabs.toString());
            }
        } catch (Exception ignored) {
        }
        ed.apply();
        FreezeSync.syncAsync(c);
    }

    /** 系统应用落「系统应用」分组，其余落「用户应用」。 */
    private static String tabOf(Context c, String pkg) {
        try {
            ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 ? "system" : "user";
        } catch (Exception e) {
            return "user";
        }
    }

    private static String appendOrder(String raw, String pkg) {
        for (String line : raw.split("\n")) {
            if (pkg.equals(line.trim())) {
                return raw;
            }
        }
        return raw.isEmpty() ? pkg : raw + "\n" + pkg;
    }

    private static void ensureOrdered(SharedPreferences sp, String pkg) {
        String raw = sp.getString(KEY_ORDER, "");
        String next = appendOrder(raw, pkg);
        if (!next.equals(raw)) {
            sp.edit().putString(KEY_ORDER, next).putBoolean(KEY_CUSTOM, true).apply();
        }
    }

    private static String removeOrder(String raw, String pkg) {
        if (raw.isEmpty()) {
            return raw;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : raw.split("\n")) {
            String p = line.trim();
            if (p.isEmpty() || p.equals(pkg)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(p);
        }
        return sb.toString();
    }
}