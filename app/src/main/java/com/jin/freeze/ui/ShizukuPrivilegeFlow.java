package com.jin.freeze.ui;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.shizuku.ShizukuGate;

/** 权限设置页的 Shizuku 授权处理与启动自动申请流程。 */
public final class ShizukuPrivilegeFlow {

    private ShizukuPrivilegeFlow() {
    }

    /** 手动选择 Shizuku 时的授权检查与弹窗；非 Shizuku 偏好返回 false。 */
    static boolean handleManual(FreezeListActivity host, String pref) {
        if (!AuthMode.SHIZUKU.equals(pref)) {
            return false;
        }
        if (!ShizukuGate.installed(host)) {
            host.main.post(() -> host.privilegeSettingsController.showPrivilegeMissingDialog(
                    "当前选择 Shizuku 授权，但未安装 Shizuku。"));
            return true;
        }
        if (!host.shizukuAutoAsked && ShizukuGate.available(host)) {
            host.shizukuAutoAsked = true;
            host.main.post(() -> ShizukuGate.requestAnyway(() -> {
                if (ShizukuGate.authorized()) {
                    host.recheckPrivilegeAsync(true, false, () -> host.privilegeSettingsController.showPrivilegeMissingDialog(
                            "当前选择 Shizuku 授权，请在 Shizuku 中允许凚。"));
                } else {
                    host.main.post(() -> host.privilegeSettingsController.showPrivilegeMissingDialog(
                            "当前选择 Shizuku 授权，请在 Shizuku 中允许凚。"));
                }
            }));
            return true;
        }
        host.main.post(() -> host.privilegeSettingsController.showPrivilegeMissingDialog(
                "当前选择 Shizuku 授权，请先打开 Shizuku 并授权凚。"));
        return true;
    }

    static boolean tryRequestOnStart(FreezeListActivity host, int attempt, boolean dhizukuAuthorized) {
        // 拒绝过 Shizuku 且 Dhizuku 已经授权：不再弹 Shizuku 授权
        boolean shizukuBlocked = dhizukuAuthorized && ShizukuGate.declined();
        if (!shizukuBlocked && !host.shizukuAutoAsked) {
            // Shizuku 被冻结（暂停）时先解冻，否则请求授权会把 Shizuku 拉起来，
            // 被系统的暂停策略拦成「已被工作政策禁用」
            if (SuspendSupport.cached(host).contains(ShizukuGate.PKG)
                    || Boolean.TRUE.equals(SuspendSupport.suspendedOne(ShizukuGate.PKG))) {
                SuspendSupport.unsuspend(ShizukuGate.PKG);
            }
            if (ShizukuGate.available(host)) {
                host.shizukuAutoAsked = true;
                host.main.post(() -> ShizukuGate.requestAnyway(() -> {
                    if (ShizukuGate.authorized()) {
                        host.recheckPrivilegeAsync(true, false, host::verifyThenShowPrivMissing);
                    } else {
                        // 拒绝了 Shizuku：按顺序转 Dhizuku
                        host.privilegeSettingsController.checkPrivilegeOnStart(attempt);
                    }
                }));
                return true;
            }
        }
        return false;
    }

    /** 首页/设置页当前授权点击时：已安装 Shizuku 则补一次授权请求并在之后重检；未安装返回 false。 */
    static boolean requestIfInstalledOnMainClick(final FreezeListActivity host, final Runnable afterFail) {
        if (!com.jin.freeze.core.shizuku.ShizukuGate.installed(host)) {
            return false;
        }
        com.jin.freeze.core.shizuku.ShizukuGate.requestAnyway(() -> {
            com.jin.freeze.core.PrivShell.reset();
            host.recheckPrivilegeAsync(true, false, afterFail);
        });
        return true;
    }

    /** 弹未授权框前 Shizuku 此时才连通：补发一次授权请求再定论。 */
    static void requestLateOnStart(final FreezeListActivity host) {
        host.shizukuAutoAsked = true;
        com.jin.freeze.core.shizuku.ShizukuGate.requestAnyway(() -> {
            if (com.jin.freeze.core.shizuku.ShizukuGate.authorized()) {
                host.recheckPrivilegeAsync(true, false, host::verifyThenShowPrivMissing);
            } else {
                host.verifyThenShowPrivMissing();
            }
        });
    }

    static boolean shouldAutoAskOnMissing(final FreezeListActivity host) {
        return !host.shizukuAutoAsked
                && com.jin.freeze.core.shizuku.ShizukuGate.available(host);
    }
}
