package com.jin.freeze.ui;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

/**
 * 「主题模式」：跟随系统 / 浅色模式 / 深色模式。
 *
 * <p>应用主题是 {@code Theme.MaterialComponents.DayNight}，所以档位直接下发给
 * {@link AppCompatDelegate#setDefaultNightMode(int)}：切档后 values / values-night
 * 资源、系统栏图标明暗、所有按 {@code Configuration.UI_MODE_NIGHT_MASK} 判断的
 * 皮肤分支都会一起跟着变，不需要自己伪造一套深浅色。
 *
 * <p>存档写在 {@code freeze_list} 的 {@code theme_mode}，缺省「跟随系统」——
 * 老用户升级上来外观不变。冷启动由 {@link com.jin.freeze.JinApp#onCreate()} 应用一次，
 * 设置页里切换时立即应用。
 */
public final class ThemeMode {

    public static final int FOLLOW_SYSTEM = 0;
    public static final int LIGHT = 1;
    public static final int DARK = 2;

    public static final String[] NAMES = {"跟随系统", "浅色模式", "深色模式"};

    private static final String PREFS = "freeze_list";
    private static final String KEY = "theme_mode";

    private ThemeMode() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static int valid(int v) {
        return v == LIGHT || v == DARK ? v : FOLLOW_SYSTEM;
    }

    public static int get(Context c) {
        return valid(prefs(c).getInt(KEY, FOLLOW_SYSTEM));
    }

    public static String name(Context c) {
        return NAMES[get(c)];
    }

    /** 写档并立即生效。 */
    public static void set(Context c, int mode) {
        int v = valid(mode);
        prefs(c).edit().putInt(KEY, v).apply();
        apply(c);
    }

    /**
     * 把存档档位下发给 AppCompatDelegate。冷启动与设置页切换共用这一处。
     * 只在目标值与当前值不同时才下发，避免重复触发已启动 Activity 的配置刷新。
     */
    public static void apply(Context c) {
        final int mode;
        switch (get(c)) {
            case LIGHT:
                mode = AppCompatDelegate.MODE_NIGHT_NO;
                break;
            case DARK:
                mode = AppCompatDelegate.MODE_NIGHT_YES;
                break;
            default:
                mode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                break;
        }
        if (AppCompatDelegate.getDefaultNightMode() != mode) {
            AppCompatDelegate.setDefaultNightMode(mode);
        }
    }
}