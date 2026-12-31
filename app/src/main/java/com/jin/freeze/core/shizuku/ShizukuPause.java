package com.jin.freeze.core.shizuku;

import android.content.Context;

/** Shizuku 暂停通道：SuspendDialogInfo 自定义弹窗、binder 撤销暂停、binder 启停应用。 */
public final class ShizukuPause {

    private ShizukuPause() {
    }

    public static String message(String label) {
        return ShizukuSuspendDialog.message(label);
    }

    public static boolean suspend(Context c, String pkg, String label) {
        return ShizukuSuspendDialog.suspend(c, pkg, label);
    }

    public static boolean unsuspend(Context c, String pkg, int userId) {
        return ShizukuSuspendDialog.unsuspend(c, pkg, userId);
    }

    public static boolean setEnabled(Context c, String pkg, boolean enabled, int userId) {
        return ShizukuSuspendDialog.setEnabled(c, pkg, enabled, userId);
    }
}
