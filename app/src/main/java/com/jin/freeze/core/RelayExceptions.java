package com.jin.freeze.core;

import android.content.Context;

import java.util.HashSet;
import java.util.Set;

/**
 * 免解中继例外名单：被忽略的应用不会进入候选、不会被解冻，也不会被转发。
 *
 * <p>它与冻结白名单语义不同：白名单是“不参与冻结”，桥接例外是“不参与桥接”，
 * 两个偏好分开保存，避免互相影响。
 */
public final class RelayExceptions {

    private static final String PREFS = "freeze_list";
    private static final String KEY = "relay_exceptions";

    private RelayExceptions() {
    }

    public static Set<String> keys(Context c) {
        return new HashSet<>(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY, new HashSet<>()));
    }

    public static boolean isIgnored(Context c, String pkg) {
        return pkg != null && keys(c).contains(pkg);
    }

    public static void setIgnored(Context c, String pkg, boolean ignored) {
        if (pkg == null || pkg.isEmpty()) return;
        Set<String> cur = keys(c);
        if (ignored) {
            cur.add(pkg);
        } else {
            cur.remove(pkg);
        }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(KEY, cur).apply();
    }
}
