package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 白名单总开关：关掉后所有冻结通道都不再剔除白名单条目，
 * 白名单数据本身保留，重新打开立即恢复生效。
 */
public final class Whitelist {

    private static final String PREFS = "freeze_list";
    private static final String KEY_ENABLED = "whitelist_enabled";
    /** 白名单条目：实例键，与冻结列表页写的是同一个 key。 */
    private static final String KEY_KEYS = "freeze_whitelist";

    private Whitelist() {
    }

    public static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, true);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    /** 白名单里的实例键（改之前先拷一份，别直接改 SharedPreferences 返回的集合）。 */
    public static java.util.Set<String> keys(Context c) {
        java.util.Set<String> raw = prefs(c).getStringSet(KEY_KEYS, null);
        return raw == null ? new java.util.LinkedHashSet<>()
                : new java.util.LinkedHashSet<>(raw);
    }

    /** 整体写回白名单条目（自身快捷方式按分组加入 / 移出时用）。 */
    public static void setKeys(Context c, java.util.Set<String> keys) {
        prefs(c).edit().putStringSet(KEY_KEYS, keys).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}