package com.jin.freeze.core.shizuku;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import com.jin.freeze.core.PrivShell;

import rikka.shizuku.Shizuku;

/** Shizuku 授权状态记录与授权申请；授权完成后回调一次。 */
public final class ShizukuAuth {

    private static final int REQUEST_CODE = 0x5A17;
    private static final String PREFS = "shizuku_gate";
    private static final String KEY_GRANTED = "authorized";
    /** 用户点过一次「拒绝」后不再自动弹 Shizuku 授权，等用户自己去 Shizuku 应用里授权。 */
    private static final String KEY_DECLINED = "declined";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Shizuku.OnRequestPermissionResultListener listener;
    private static Runnable pending;
    private static Context appCtx;

    private ShizukuAuth() {
    }

    static void remember(Context c) {
        if (c != null && appCtx == null) {
            appCtx = c.getApplicationContext();
        }
    }

    /**
     * 用户是否真的在 Shizuku 弹窗里点过「允许」。
     * 部分 ROM 把 API_V23 定为安装即授予，checkSelfPermission() 与服务端执行都会放行，
     * 但 Shizuku 的「应用管理」没登记本应用。这里以授权回调为准，保证「显示 Shizuku」
     * 与「Shizuku 列表里有凚」一致。
     */
    public static boolean authorized() {
        if (appCtx == null) {
            return false;
        }
        if (appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_GRANTED, false)) {
            return true;
        }
        // 官方 Shizuku 上不能完全信 checkSelfPermission()（部分 ROM API_V23 安装即授予），
        // 但 Stellar / Sui 等第三方兼容层把授权名单放在自己的服务端，凚本地没有回调记录时
        // 应以服务端返回的 GRANTED 为准并同步到本地，否则对方已授权凚仍显示未授权。
        if (!ShizukuStatus.officialInstalledForAuth(appCtx)
                || ShizukuStatus.stellarInstalledForAuth(appCtx)) {
            try {
                if (Shizuku.pingBinder()
                        && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().putBoolean(KEY_GRANTED, true)
                            .putBoolean(KEY_DECLINED, false).apply();
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static void setAuthorized(boolean granted) {
        if (appCtx != null) {
            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_GRANTED, granted)
                    .putBoolean(KEY_DECLINED, granted ? false : declined())
                    .apply();
        }
    }

    /** 是否被用户拒绝过（拒绝后不再自动弹 Shizuku 授权）。 */
    public static boolean declined() {
        return appCtx != null
                && appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_DECLINED, false);
    }

    private static void markDeclined() {
        if (appCtx != null) {
            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_DECLINED, true).apply();
        }
    }

    /**
     * 向 Shizuku 发一次授权请求（不看本地判定）。
     * 部分系统把 API_V23 定为安装即授予，checkSelfPermission() 会误报已授权，
     * 只有真正 requestPermission 过，应用才会出现在 Shizuku 的「应用管理」列表里。
     * 已授权时服务端直接回调，不弹窗；未授权才会弹「要允许凚使用 Shizuku 吗？」。
     */
    public static void requestAnyway(Runnable onDone) {
        try {
            if (listener != null) {
                Shizuku.removeRequestPermissionResultListener(listener);
            }
            pending = onDone;
            listener = (requestCode, grantResult) -> MAIN.post(() -> {
                boolean granted = grantResult == PackageManager.PERMISSION_GRANTED;
                setAuthorized(granted);
                if (!granted) {
                    // 用户明确点过拒绝：记下来，之后不再自动弹 Shizuku 授权
                    markDeclined();
                }
                Runnable cb = pending;
                pending = null;
                PrivShell.reset();
                if (cb != null) {
                    cb.run();
                }
            });
            Shizuku.addRequestPermissionResultListener(listener);
            Shizuku.requestPermission(REQUEST_CODE);
        } catch (Throwable e) {
            if (onDone != null) {
                onDone.run();
            }
        }
    }
}
