package com.jin.freeze.core;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 每个应用独立的冻结方式偏好：pause = 暂停（保留桌面图标），freeze = 停用冻结。
 * 没记录过的应用跟随全局「保留桌面图标」开关；解冻后偏好保留，下次冻结恢复原方式。
 * 与 Xposed 层通过 /data/system/jin_freeze_list.json 的 freeze_style 字段共享。
 */
public final class FreezeStyle {
    private FreezeStyle() {
    }

    public static final String PAUSE = "pause";
    public static final String FREEZE = "freeze";
    private static final String PREFS = "freeze_list";
    private static final String KEY = "freeze_style";

    /** key 用实例键：主用户纯包名、分身 pkg@user。 */
    public static Map<String, String> all(Context c) {
        Map<String, String> out = new HashMap<>();
        if (c == null) {
            return out;
        }
        String raw = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "");
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        try {
            JSONObject o = new JSONObject(raw);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = o.optString(k, "");
                if (PAUSE.equals(v) || FREEZE.equals(v)) {
                    out.put(k, v);
                }
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    /** 纯包名兜底：hook 侧常只有包名，实例键没命中时再查一次裸包名。 */
    public static String ofAny(Context c, String key, String pkg) {
        Map<String, String> m = all(c);
        String v = m.get(key);
        if (v == null && pkg != null && !pkg.equals(key)) {
            v = m.get(pkg);
        }
        return v;
    }

    public static void set(Context c, String key, String style) {
        if (c == null || key == null || key.isEmpty()
                || !(PAUSE.equals(style) || FREEZE.equals(style))) {
            return;
        }
        Map<String, String> m = all(c);
        m.put(key, style);
        JSONObject o = new JSONObject();
        for (Map.Entry<String, String> e : m.entrySet()) {
            try {
                o.put(e.getKey(), e.getValue());
            } catch (JSONException ignored) {
            }
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY, o.toString()).apply();
    }

    /** 该应用应该用暂停(true)还是停用冻结(false)；没记录时跟随全局。 */
    public static boolean usePause(Context c, String key, String pkg, boolean globalPause) {
        String s = ofAny(c, key, pkg);
        if (PAUSE.equals(s)) {
            return true;
        }
        if (FREEZE.equals(s)) {
            return false;
        }
        return globalPause;
    }
}