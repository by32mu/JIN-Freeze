package com.jin.freeze.core;

import android.app.LocaleManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.LocaleList;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

/**
 * 应用语言：跟随系统 / 简体中文 / English。
 * API 33+ 交给系统 LocaleManager；旧系统交给 AppCompat 下发资源配置。
 * 应用只同步保存一份模式偏好，切语言时由框架重建页面，不注册广播、服务、定时器或轮询。
 */
public final class AppLanguage {

    public static final String MODE_SYSTEM = "system";
    public static final String MODE_ZH = "zh";
    public static final String MODE_EN = "en";

    /** 与 showLanguagePicker 的选项顺序保持一致。 */
    public static final String[] MODES = {MODE_SYSTEM, MODE_ZH, MODE_EN};
    public static final String[] LABELS = {"跟随系统", "简体中文", "English"};

    private static final String PREFS = "freeze_list";
    private static final String KEY_MODE = "language_mode";
    private static final String LEGACY_KEY = "manual_language";

    private AppLanguage() {
    }

    /** 当前应用语言模式：新系统以系统 LocaleManager 为准，旧系统以本地偏好为准。 */
    public static String currentMode(Context context) {
        if (context == null) {
            return MODE_SYSTEM;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                String mode = modeFromLocales(Api33.getLocales(context));
                if (mode != null) {
                    return mode;
                }
            } catch (Throwable ignored) {
            }
            return MODE_SYSTEM;
        }
        return readPref(context);
    }

    public static int indexOf(String mode) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(mode)) {
                return i;
            }
        }
        return 0;
    }

    public static String modeAt(int index) {
        if (index < 0 || index >= MODES.length) {
            return MODE_SYSTEM;
        }
        return MODES[index];
    }


    /** 跟随系统时只有系统语言为英文才切英文；其它语言沿用默认中文资源。 */
    public static boolean isEnglish(String mode, Configuration config) {
        if (MODE_EN.equals(mode)) {
            return true;
        }
        if (MODE_ZH.equals(mode)) {
            return false;
        }
        if (config != null) {
            LocaleList locales = config.getLocales();
            if (locales != null && !locales.isEmpty()) {
                return "en".equals(locales.get(0).getLanguage());
            }
        }
        try {
            LocaleList locales = Resources.getSystem().getConfiguration().getLocales();
            return locales != null && !locales.isEmpty()
                    && "en".equals(locales.get(0).getLanguage());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean resolveEnglish(String mode) {
        return isEnglish(mode, null);
    }

    /**
     * 保存模式并交给 Android 原生语言机制：
     * API 33+ 直接用系统 LocaleManager；旧系统用 AppCompat 下发配置并重启页面。
     */
    public static void applyMode(Context context, String mode) {
        if (context == null) {
            return;
        }
        String target = normalize(mode);
        writePref(context, target);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Api33.setLocales(context, target);
            } else {
                LocaleListCompat locales;
                if (MODE_EN.equals(target)) {
                    locales = LocaleListCompat.forLanguageTags("en");
                } else if (MODE_ZH.equals(target)) {
                    locales = LocaleListCompat.forLanguageTags("zh-CN");
                } else {
                    locales = LocaleListCompat.getEmptyLocaleList();
                }
                AppCompatDelegate.setApplicationLocales(locales);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 旧版本把 zh/en 存在 freeze_list/manual_language；升级后一次性迁移并删除旧键。 */
    public static String migrateLegacyPrefs(Context context) {
        if (context == null) {
            return null;
        }
        try {
            SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (!sp.contains(LEGACY_KEY)) {
                return null;
            }
            String old = sp.getString(LEGACY_KEY, "");
            sp.edit().remove(LEGACY_KEY).apply();
            if (MODE_EN.equals(old) || MODE_ZH.equals(old)) {
                return old;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String normalize(String mode) {
        if (MODE_EN.equals(mode) || MODE_ZH.equals(mode)) {
            return mode;
        }
        return MODE_SYSTEM;
    }

    private static String modeFromLocales(LocaleList locales) {
        if (locales == null || locales.isEmpty()) {
            return MODE_SYSTEM;
        }
        String lang = locales.get(0).getLanguage();
        if (MODE_EN.equals(lang)) {
            return MODE_EN;
        }
        if (MODE_ZH.equals(lang)) {
            return MODE_ZH;
        }
        return MODE_SYSTEM;
    }

    private static String readPref(Context context) {
        try {
            SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            return normalize(sp.getString(KEY_MODE, MODE_SYSTEM));
        } catch (Throwable ignored) {
            return MODE_SYSTEM;
        }
    }

    private static void writePref(Context context, String mode) {
        try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_MODE, mode).apply();
        } catch (Throwable ignored) {
        }
    }

    /** API 33+ 系统 LocaleManager；单独放静态内部类，避免旧系统验证类时提前加载。 */
    private static final class Api33 {
        static LocaleList getLocales(Context context) {
            LocaleManager manager = context.getSystemService(LocaleManager.class);
            return manager == null ? null : manager.getApplicationLocales();
        }

        static void setLocales(Context context, String mode) {
            LocaleManager manager = context.getSystemService(LocaleManager.class);
            if (manager == null) {
                return;
            }
            LocaleList locales;
            if (MODE_EN.equals(mode)) {
                locales = new LocaleList(java.util.Locale.ENGLISH);
            } else if (MODE_ZH.equals(mode)) {
                locales = new LocaleList(java.util.Locale.SIMPLIFIED_CHINESE);
            } else {
                locales = LocaleList.getEmptyLocaleList();
            }
            manager.setApplicationLocales(locales);
        }
    }
}