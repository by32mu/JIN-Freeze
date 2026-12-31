package com.jin.freeze.core.dhizuku;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;

import com.jin.freeze.core.HideSupport;

import java.lang.reflect.Method;

/** Dhizuku 隐藏应用实现组件（DevicePolicyManager.setApplicationHidden，仅主用户）。 */
public final class DhizukuHide {

    private DhizukuHide() {
    }

    public static HideSupport.Result apply(Context c, String pkg, int userId, boolean hidden) {
        String cmd = "DPM.setApplicationHidden(" + pkg + ", " + hidden + ")";
        if (userId != 0) {
            return new HideSupport.Result(false, "Dhizuku 通道只支持主用户，分身请用 root/Shizuku",
                    "dhizuku", cmd);
        }
        try {
            Object dpm = c.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null) {
                return new HideSupport.Result(false, "Dhizuku 未授权", "dhizuku", cmd);
            }
            Method m = Class.forName("android.app.admin.DevicePolicyManager")
                    .getMethod("setApplicationHidden", ComponentName.class, String.class, boolean.class);
            Object changed = m.invoke(dpm, null, pkg, hidden);
            if (!hidden) {
                // 冻结（Dhizuku 暂停）后再隐藏时，取消隐藏只清隐藏位，
                // FLAG_SUSPENDED 仍留在包上，打开会提示「已被工作政策禁用」，
                // 所以取消隐藏必须顺带清一次暂停位；false 只表示状态没变化，不算失败。
                DhizukuGate.unsuspend(c, pkg);
                return new HideSupport.Result(true, "", "dhizuku", cmd);
            }
            if (Boolean.FALSE.equals(changed)) {
                return new HideSupport.Result(false, "Dhizuku 拒绝执行（检查包访问权限）", "dhizuku", cmd);
            }
            return new HideSupport.Result(true, "", "dhizuku", cmd);
        } catch (Throwable t) {
            Throwable cause = t.getCause() != null ? t.getCause() : t;
            return new HideSupport.Result(false, firstLine(String.valueOf(cause.getMessage())), "dhizuku", cmd);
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
