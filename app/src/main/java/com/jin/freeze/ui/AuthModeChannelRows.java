package com.jin.freeze.ui;

import android.widget.LinearLayout;

import android.app.AlertDialog;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.shizuku.ShizukuGate;

/** 授权方式选择器中 Shizuku / Dhizuku 两行的构建与授权流程组件。 */
final class AuthModeChannelRows {

    private AuthModeChannelRows() {
    }

    static void addShizukuRow(final FreezeListActivity host, LinearLayout card,
            final String current, final boolean shizukuGranted,
            final Runnable refresh, final AlertDialog d) {
        String shizukuStatus = !ShizukuGate.installed(host) ? "未安装"
                : shizukuGranted ? "已授权"
                : ShizukuGate.available(host) ? "未授权" : "未运行";
        host.addAuthModeRow(card, "Shizuku", shizukuStatus, shizukuGranted,
                AuthMode.SHIZUKU.equals(current),
                () -> {
                    if (shizukuGranted) {
                        host.applyAuthMode(AuthMode.SHIZUKU, refresh, d);
                    } else if (!ShizukuGate.installed(host)) {
                        host.toast("未安装 Shizuku");
                    } else if (!ShizukuGate.available(host)) {
                        host.toast("Shizuku 服务未运行，请先打开 Shizuku");
                    } else {
                        d.dismiss();
                        ShizukuGate.requestAnyway(() -> {
                            if (PrivShell.probeShizuku()) {
                                host.applyAuthMode(AuthMode.SHIZUKU, refresh, null);
                            } else {
                                host.toast("Shizuku 授权未完成");
                            }
                        });
                    }
                });
    }

    static void addDhizukuRow(final FreezeListActivity host, LinearLayout card,
            final String current, final boolean dhizukuGranted,
            final Runnable refresh, final AlertDialog d) {
        final boolean dhizukuAvailable = DhizukuGate.available(host);
        String dhizukuStatus = dhizukuGranted ? "已授权"
                : dhizukuAvailable ? "未授权"
                : DhizukuGate.installed(host) ? "未运行" : "未安装";
        host.addAuthModeRow(card, "Dhizuku", dhizukuStatus, dhizukuGranted,
                AuthMode.DHIZUKU.equals(current),
                () -> {
                    if (dhizukuGranted) {
                        host.applyAuthMode(AuthMode.DHIZUKU, refresh, d);
                    } else if (!dhizukuAvailable && !DhizukuGate.installed(host)) {
                        host.toast("未安装 Dhizuku");
                    } else if (!dhizukuAvailable) {
                        host.toast("Dhizuku 服务未运行，请先打开 Dhizuku");
                    } else {
                        d.dismiss();
                        DhizukuGate.requestAnyway(() -> {
                            DhizukuGate.refresh(host);
                            if (DhizukuGate.authorized(host)) {
                                host.applyAuthMode(AuthMode.DHIZUKU, refresh, null);
                            } else {
                                host.toast("Dhizuku 授权未完成");
                            }
                        });
                    }
                });
    }
}
