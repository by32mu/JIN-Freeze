package com.jin.freeze.core.lsp.tomb;

import com.jin.freeze.core.lsp.LspStatus;

import com.jin.freeze.core.lsp.SwipeFreeze;


import android.content.Intent;
import android.content.Context;
import android.content.SharedPreferences;


import java.util.HashSet;
import java.util.Set;

/** 即停 Lite 配置存取：模式、参与分组、不执行即停与执行即停的系统应用名单。 */
public final class TombConfig {
    private static final String PREFS = "freeze_list";
    public static final String KEY_TOMB_MODE = "tomb_mode";
    public static final String KEY_TOMB_TAGS = "tomb_tags";
    public static final String KEY_TOMB_EXEMPT = "tomb_exempt";
    public static final String KEY_TOMB_SYSTEM = "tomb_sys";

    private TombConfig() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

/** 即停Lite：进程级冻结方式，空字符串 = 未开启。 */
    public static String tombMode(Context context) {
        String mode = prefs(context).getString(KEY_TOMB_MODE, "");
        if (mode == null) {
            return "";
        }
        mode = mode.trim();
        if ("v1".equals(mode) || "v2".equals(mode) || "kill".equals(mode) || "api".equals(mode)) {
            return mode;
        }
        return "";
    }



    public static void setTombMode(Context context, String mode) {
        String value = mode == null ? "" : mode.trim();
        if (!"v1".equals(value) && !"v2".equals(value)
                && !"kill".equals(value) && !"api".equals(value)) {
            value = "";
        }
        prefs(context).edit().putString(KEY_TOMB_MODE, value).apply();
    }



/** 即停Lite 的分组过滤；null = 从未改过，按「全选」处理。 */
    public static Set<String> tombSelectedTags(Context context) {
        if (!prefs(context).contains(KEY_TOMB_TAGS)) {
            return null;
        }
        Set<String> raw = prefs(context).getStringSet(KEY_TOMB_TAGS, null);
        return raw == null ? null : new HashSet<>(raw);
    }



    public static void setTombSelectedTags(Context context, Set<String> ids) {
        prefs(context).edit().putStringSet(KEY_TOMB_TAGS, new HashSet<>(ids)).apply();
    }



/** 不执行即停的应用（实例键）；默认空集合。 */
    public static Set<String> tombExemptKeys(Context context) {
        Set<String> raw = prefs(context).getStringSet(KEY_TOMB_EXEMPT, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }



    public static void setTombExemptKeys(Context context, Set<String> keys) {
        Set<String> value = keys == null ? new HashSet<>() : new HashSet<>(keys);
        prefs(context).edit().putStringSet(KEY_TOMB_EXEMPT, value).apply();
    }



/** 执行即停的系统应用（实例键）；默认空集合，即系统应用不参与即停。 */
    public static Set<String> tombSystemKeys(Context context) {
        Set<String> raw = prefs(context).getStringSet(KEY_TOMB_SYSTEM, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }



    public static void setTombSystemKeys(Context context, Set<String> keys) {
        Set<String> value = keys == null ? new HashSet<>() : new HashSet<>(keys);
        prefs(context).edit().putStringSet(KEY_TOMB_SYSTEM, value).apply();
    }



    public static void clearThawStats(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        Intent intent = new Intent(LspStatus.ACTION_STATUS_PING).setPackage("android");
        intent.putExtra(LspStatus.EXTRA_THAW_CLEAR_KEY, key);
        context.sendBroadcast(intent);
    }

}
