package com.jin.freeze.core.shizuku;

import android.content.Context;
import android.os.IBinder;

import com.jin.freeze.core.HideSupport;

import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/** Shizuku 通道隐藏/取消隐藏应用（需要 Shizuku 以 root 身份运行）。 */
public final class ShizukuHide {

    private static final String STUB = "android.content.pm.IPackageManager$Stub";
    private static final String DESC = "android.content.pm.IPackageManager";
    private static volatile Boolean exempted;

    private ShizukuHide() {
    }

    /** Shizuku 是否已授权且以 root 身份运行（普通 adb/shell 模式返回 false）。 */
    public static boolean root() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission()
                    == android.content.pm.PackageManager.PERMISSION_GRANTED
                    && Shizuku.getUid() == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static HideSupport.Result apply(Context c, String pkg, int userId, boolean hidden) {
        String cmd = "IPackageManager.setApplicationHiddenSettingAsUser(" + pkg + ", "
                + hidden + ", " + userId + ")";
        try {
            exemptHiddenApi();
            IBinder service = SystemServiceHelper.getSystemService("package");
            if (service == null) {
                return new HideSupport.Result(false, "取不到 package 服务", "shizuku", cmd);
            }
            Object pm = Class.forName(STUB)
                    .getMethod("asInterface", IBinder.class)
                    .invoke(null, new ShizukuBinderWrapper(service));
            Method target = null;
            for (Method m : Class.forName(DESC).getMethods()) {
                if ("setApplicationHiddenSettingAsUser".equals(m.getName())) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                return new HideSupport.Result(false, "当前系统没有 setApplicationHiddenSettingAsUser",
                        "shizuku", cmd);
            }
            target.invoke(pm, pkg, hidden, userId);
            return new HideSupport.Result(true, "", "shizuku", cmd);
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            String msg = String.valueOf(cause.getMessage());
            if (cause instanceof SecurityException || msg.contains("MANAGE_USERS")) {
                return new HideSupport.Result(false, "Shizuku(shell) 缺少 MANAGE_USERS，隐藏需 root 通道或 Dhizuku",
                        "shizuku", cmd);
            }
            return new HideSupport.Result(false, firstLine(msg), "shizuku", cmd);
        }
    }

    private static synchronized void exemptHiddenApi() {
        if (exempted != null) {
            return;
        }
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions("L");
            exempted = Boolean.TRUE;
        } catch (Throwable t) {
            exempted = Boolean.FALSE;
        }
    }

    private static String firstLine(String s) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        int nl = t.indexOf('\n');
        if (nl > 0) {
            t = t.substring(0, nl);
        }
        return t.length() > 160 ? t.substring(0, 160) : t;
    }
}
