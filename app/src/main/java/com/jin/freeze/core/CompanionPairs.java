package com.jin.freeze.core;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 主副应用关联（只读视图）。
 *
 * <p>权威数据是列表页 prefs 里按行存的 {@code main=sub} / {@code main=sub|off}；
 * 这里只读一份出来给「桌面 / 快捷方式 / 磁贴」这些启动路径用：
 * 从桌面点主应用时，副应用也要一起解冻，否则只有从凚列表点开才会连带解冻。
 *
 * <p>暂停（|off）的关联不参与联动，和列表页的判断保持一致。
 */
public final class CompanionPairs {

    private static final String PREFS = "freeze_list";
    private static final String KEY = "sub_app_pairs";

    private CompanionPairs() {
    }

    /** 生效中的关联：主键 → 副键列表（按登记顺序，主键自身不会出现）。 */
    public static Map<String, List<String>> active(Context c) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (c == null) {
            return out;
        }
        String raw;
        try {
            raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        } catch (Throwable t) {
            return out;
        }
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        for (String line : raw.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0 || eq >= line.length() - 1) {
                continue;
            }
            String main = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if (value.endsWith("|off")) {
                // 暂停的关联：只冻不联动
                continue;
            }
            if (main.isEmpty() || value.isEmpty() || value.equals(main)) {
                continue;
            }
            List<String> subs = out.get(main);
            if (subs == null) {
                subs = new ArrayList<>();
                out.put(main, subs);
            }
            if (!subs.contains(value)) {
                subs.add(value);
            }
        }
        return out;
    }

    /** 某个实例键（pkg 或 pkg@999）的副应用；没有就返回空表。 */
    public static List<String> subsOf(Context c, String mainKey) {
        if (mainKey == null || mainKey.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> subs = active(c).get(mainKey);
        return subs == null ? new ArrayList<>() : new ArrayList<>(subs);
    }

    /** 给 Shizuku / RootFlash 守护同步的 JSON：{"主键":["副键"...]}。 */
    public static String json(Context c) {
        try {
            org.json.JSONObject out = new org.json.JSONObject();
            for (Map.Entry<String, List<String>> e : active(c).entrySet()) {
                out.put(e.getKey(), new org.json.JSONArray(e.getValue()));
            }
            return out.toString();
        } catch (Throwable t) {
            return "{}";
        }
    }
}