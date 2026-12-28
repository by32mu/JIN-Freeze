package com.jin.freeze.core;

import android.os.Build;

import java.util.Locale;

/**
 * Oplus/ColorOS（OPPO、一加、realme 等）兼容判断。
 *
 * <p>只在确认属于 Oplus 系设备时启用针对 ColorOS 的兼容分支，其他机型保持原逻辑。
 */
public final class OplusCompat {

    private static volatile Boolean cached;

    private OplusCompat() {
    }

    public static boolean isOplus() {
        Boolean hit = cached;
        if (hit != null) {
            return hit;
        }
        boolean value = detect();
        cached = value;
        return value;
    }

    private static boolean detect() {
        try {
            if (containsBrand(Build.MANUFACTURER) || containsBrand(Build.BRAND)) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (!getProp("ro.build.version.oplusrom").isEmpty()
                    || !getProp("ro.build.version.opporom").isEmpty()
                    || "true".equalsIgnoreCase(getProp("persist.sys.brand.oplus"))) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean containsBrand(String value) {
        if (value == null) {
            return false;
        }
        String v = value.toLowerCase(Locale.ROOT);
        return v.contains("oppo") || v.contains("realme")
                || v.contains("oneplus") || v.contains("oplus");
    }

    private static String getProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object value = sp.getMethod("get", String.class, String.class).invoke(null, key, "");
            return value instanceof String ? (String) value : "";
        } catch (Throwable ignored) {
            return "";
        }
    }
}