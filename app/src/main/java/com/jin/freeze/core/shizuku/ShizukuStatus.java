package com.jin.freeze.core.shizuku;

import android.content.Context;

import rikka.shizuku.Shizuku;

/** Shizuku 安装、服务存活状态检测。 */
public final class ShizukuStatus {

    public static final String PKG = "moe.shizuku.privileged.api";
    /** 第三方 Shizuku 兼容管理器 Stellar（内置 Shizuku 兼容层，走同一套 Shizuku API/Binder）。 */
    public static final String STELLAR_PKG = "roro.stellar.manager";

    private ShizukuStatus() {
    }

    private static boolean officialInstalled(Context c) {
        if (c == null) {
            return false;
        }
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean stellarInstalled(Context c) {
        if (c == null) {
            return false;
        }
        try {
            c.getPackageManager().getPackageInfo(STELLAR_PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean installed(Context c) {
        ShizukuAuth.remember(c);
        if (officialInstalled(c) || stellarInstalled(c)) {
            return true;
        }
        // Sui / 其他第三方 fork 可能没有对应包名，仅通过 Shizuku 兼容 Binder 提供服务
        try {
            return Shizuku.pingBinder();
        } catch (Throwable e) {
            return false;
        }
    }

    /** Shizuku 已安装且服务正在运行（不代表已授权）。 */
    public static boolean available(Context c) {
        ShizukuAuth.remember(c);
        if (!installed(c)) {
            return false;
        }
        try {
            return Shizuku.pingBinder();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean officialInstalledForAuth(Context c) {
        return officialInstalled(c);
    }

    static boolean stellarInstalledForAuth(Context c) {
        return stellarInstalled(c);
    }
}
