package com.jin.freeze.core.shizuku;

import android.content.Context;
import android.content.SharedPreferences;

import com.jin.freeze.core.relay.RelayConfig;
import com.jin.freeze.core.lsp.LspFreezePrefs;

/** Shizuku 专属功能开关与延时偏好组件。 */
final class ShizukuLitePrefs {

    private static final String PREFS = "freeze_list";

    private ShizukuLitePrefs() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(ShizukuLite.KEY_SWIPE, false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(ShizukuLite.KEY_SWIPE, on).apply();
    }

    static boolean lockEnabled(Context c) {
        return prefs(c).getBoolean(ShizukuLite.KEY_LOCK, false);
    }

    static void setLockEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(ShizukuLite.KEY_LOCK, on).apply();
    }

    static int lockDelaySeconds(Context c) {
        return LspFreezePrefs.lockDelaySeconds(c);
    }

    static void setLockDelaySeconds(Context c, int seconds) {
        LspFreezePrefs.setLockDelaySeconds(c, seconds);
    }

    /** 应用回后台定时冻结：默认关。 */
    static boolean bgEnabled(Context c) {
        return prefs(c).getBoolean(ShizukuLite.KEY_BG, false);
    }

    static void setBgEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(ShizukuLite.KEY_BG, on).apply();
    }

    /** 即停(Shizuku)：后台进程级冻结，默认关。 */
    static boolean instantStopEnabled(Context c) {
        return prefs(c).getBoolean(ShizukuLite.KEY_INSTANT_STOP, false);
    }

    static void setInstantStopEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(ShizukuLite.KEY_INSTANT_STOP, on).apply();
    }

    /** 退到后台后的延时秒数：0 表示立即，范围 0-300。 */
    static int bgDelaySeconds(Context c) {
        return LspFreezePrefs.bgDelaySeconds(c);
    }

    static void setBgDelaySeconds(Context c, int seconds) {
        LspFreezePrefs.setBgDelaySeconds(c, seconds);
    }

    /** 三个 Shizuku 开关及免解中转是否至少开了一个。 */
    static boolean anySwitchOn(Context c) {
        return c != null && (enabled(c) || lockEnabled(c) || bgEnabled(c)
                || (instantStopEnabled(c) && ShizukuInstantStop.supported())
                || RelayConfig.isEnabled(c));
    }
}
