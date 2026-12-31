package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 授权方式偏好：自动 / Root / Shizuku / Dhizuku。
 *
 * 自动：按 Root → Shizuku → Dhizuku 的顺序选第一个已授权的通道；
 * 手动：只走用户选中的通道，不再按顺序抢通道。
 *
 * 存在与 ChannelGuard 同一个 freeze_list 偏好里，升级后默认自动，行为与旧版一致。
 */
public final class AuthMode {

    public static final String AUTO = "auto";
    public static final String ROOT = "root";
    /** Root（极速）：后台常驻一个 uid=0 的 root 守护进程执行计划与冻结，App 不在后台也能按时跑。 */
    public static final String ROOT_FAST = "root_fast";
    public static final String SHIZUKU = "shizuku";
    public static final String DHIZUKU = "dhizuku";

    private static final String PREFS = "freeze_list";
    private static final String KEY = "auth_mode";

    private static volatile Context appCtx;
    /** 手动通道失效自动回退时置位，UI 取一次后提示用户。 */
    private static volatile boolean fallbackPending;

    private AuthMode() {
    }

    public static void init(Context c) {
        if (c != null) {
            appCtx = c.getApplicationContext();
        }
    }

    public static String get(Context c) {
        Context ctx = appCtx;
        if (ctx == null && c != null) {
            ctx = c.getApplicationContext();
        }
        if (ctx == null) {
            return AUTO;
        }
        String v = prefs(ctx).getString(KEY, AUTO);
        if (ROOT.equals(v) || ROOT_FAST.equals(v) || SHIZUKU.equals(v) || DHIZUKU.equals(v)) {
            return v;
        }
        return AUTO;
    }

    public static String get() {
        return get(null);
    }

    public static void set(Context c, String mode) {
        Context ctx = appCtx;
        if (ctx == null && c != null) {
            ctx = c.getApplicationContext();
        }
        if (ctx == null) {
            return;
        }
        String v = ROOT.equals(mode) || ROOT_FAST.equals(mode) || SHIZUKU.equals(mode) || DHIZUKU.equals(mode)
                ? mode : AUTO;
        prefs(ctx).edit().putString(KEY, v).apply();
        // 通道偏好变了：清掉 PrivShell 的探测缓存，下次按新偏好重新判定
        PrivShell.reset();
    }

    public static boolean isDhizuku(Context c) {
        return DHIZUKU.equals(get(c));
    }

    public static String label(String mode) {
        if (ROOT.equals(mode)) {
            return "RootLite";
        }
        if (ROOT_FAST.equals(mode)) {
            return "RootFlash";
        }
        if (SHIZUKU.equals(mode)) {
            return "Shizuku";
        }
        if (DHIZUKU.equals(mode)) {
            return "Dhizuku";
        }
        return "自动";
    }

    /** 手动通道失效、已回退自动时调用，供 UI 提示一次。 */
    public static void noteFallback() {
        fallbackPending = true;
    }

    public static boolean consumeFallback() {
        boolean b = fallbackPending;
        fallbackPending = false;
        return b;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}

