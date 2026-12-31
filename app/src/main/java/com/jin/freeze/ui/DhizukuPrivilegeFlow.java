package com.jin.freeze.ui;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.dhizuku.DhizukuGate;

/** 权限设置页 Dhizuku 回退、手动授权与自动授权步骤组件。 */
final class DhizukuPrivilegeFlow {

    private DhizukuPrivilegeFlow() {
    }

    static void fallbackToDhizuku(final FreezeListActivity host) {
        if (DhizukuGate.installed(host)) {
            DhizukuGate.requestAnyway(() -> {
                PrivShell.reset();
                host.recheckPrivilegeAsync(true, false, host.privilegeSettingsController::showPrivilegeMissingDialog);
            });
            return;
        }
        host.privilegeSettingsController.showPrivilegeMissingDialog();
    }

    /** Shizuku 申请步骤未处理后，自动模式下的 Dhizuku 步骤；已接管返回 true。 */
    static boolean handleAutoAfterShizuku(final FreezeListActivity host, boolean dhizukuAuthorized) {
        if (dhizukuAuthorized) {
            host.main.postDelayed(host::maybeShowModeOnboarding, 800);
            return true;
        }
        if (DhizukuGate.available(host) && !host.dhizukuAutoAsked) {
            host.dhizukuAutoAsked = true;
            host.main.post(() -> DhizukuGate.requestAnyway(() ->
                    host.recheckPrivilegeAsync(true, false, host::verifyThenShowPrivMissing)));
            return true;
        }
        return false;
    }

    /** 手动选择 Dhizuku 时的启动授权流程；非 Dhizuku 手动模式返回 false。 */
    static boolean handleManualStart(final FreezeListActivity host, String pref) {
        if (!AuthMode.DHIZUKU.equals(pref)) {
            return false;
        }
        if (DhizukuGate.authorized(host)) {
            host.main.postDelayed(host::maybeShowModeOnboarding, 800);
            return true;
        }
        if (!DhizukuGate.available(host)) {
            final boolean dhizukuInstalled = DhizukuGate.installed(host);
            host.main.post(() -> host.privilegeSettingsController.showPrivilegeMissingDialog(dhizukuInstalled
                    ? "当前选择 Dhizuku 授权，请先打开 Dhizuku 并授权凚。"
                    : "当前选择 Dhizuku 授权，但未安装 Dhizuku。"));
            return true;
        }
        if (!host.dhizukuAutoAsked) {
            host.dhizukuAutoAsked = true;
            host.main.post(() -> DhizukuGate.requestAnyway(() ->
                    host.recheckPrivilegeAsync(true, false, () -> host.privilegeSettingsController.showPrivilegeMissingDialog(
                            "当前选择 Dhizuku 授权，请在 Dhizuku 中允许凚。"))));
            return true;
        }
        host.main.post(() -> host.privilegeSettingsController.showPrivilegeMissingDialog(
                "当前选择 Dhizuku 授权，请先打开 Dhizuku 并授权凚。"));
        return true;
    }
}
