package com.jin.freeze.ui;

import android.content.pm.PackageManager;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.shizuku.ShizukuLite;

/** Shizuku 状态刷新与自检诊断组件。 */
final class ShizukuDiagnostics {

    private ShizukuDiagnostics() {
    }

    static void refreshStatus(final FreezeListActivity host, final TextView status, final View dot) {
        refreshStatus(host, status, dot, 0);
    }

    static void refreshStatus(final FreezeListActivity host, final TextView status,
            final View dot, final int attempt) {
        JinApp.IO.execute(() -> {
            String raw = ShizukuLite.statusBlocking();
            host.runOnUiThread(() -> {
                if (host.isFinishing() || host.isDestroyed()) {
                    return;
                }
                if (raw.startsWith("listener=已注册")) {
                    host.setStatusDotColor(dot, host.DOT_GREEN);
                    status.setText("服务运行中");
                } else if ("未启用".equals(raw)) {
                    // 三个开关全关：服务按设计不常驻，这里不是故障，别用红点吓人
                    host.setStatusDotColor(dot, host.DOT_YELLOW);
                    status.setText("服务未启用（打开任一开关后自动连接）");
                } else if ("服务启动中".equals(raw)) {
                    host.setStatusDotColor(dot, host.DOT_YELLOW);
                    status.setText("服务启动中");
                    if (attempt < 5 && status.isAttachedToWindow()) {
                        status.postDelayed(() -> refreshStatus(host, status, dot, attempt + 1), 2000L);
                    }
                } else if (raw.startsWith("未连接") || raw.startsWith("服务未连接")) {
                    retryOrFail(host, attempt, dot, raw, status);
                } else {
                    host.setStatusDotColor(dot, host.DOT_YELLOW);
                    status.setText("服务：" + raw);
                }
            });
        });
    }

    static void retryOrFail(final FreezeListActivity host, final int attempt,
            final View dot, final String raw, final TextView status) {
        host.setStatusDotColor(dot, host.DOT_RED);
        status.setText(raw);
        // 连接可能刚被切换授权打断：再触发一次绑定/守护兜底
        if (attempt == 0 && ShizukuGate.available(host)) {
            ShizukuLite.syncAsync(host);
        }
        if (attempt < 5 && status.isAttachedToWindow()) {
            status.postDelayed(() -> refreshStatus(host, status, dot, attempt + 1), 2000L);
        }
    }

    static void showStatusDialog(final FreezeListActivity host) {
        JinApp.IO.execute(() -> {
            String raw = ShizukuLite.statusBlocking();
            host.runOnUiThread(() -> {
                if (host.isFinishing() || host.isDestroyed()) {
                    return;
                }
                showStatusDialogUi(host, raw);
            });
        });
    }

    static void showStatusDialogUi(FreezeListActivity host, String raw) {
        LinearLayout col = host.newCheckColumn();
        if (raw == null || !raw.startsWith("listener=")) {
            host.addDialogSectionText(col, "服务未运行或未启用，读不到自检项。\n当前状态：" + (raw == null ? "未知" : raw),
                    0xFFFF453A, 12);
            host.showStatusCheckDialog("Shizuku特权 · 功能状态", col);
            return;
        }
        java.util.Map<String, String> kv = new java.util.HashMap<>();
        for (String seg : raw.split(";")) {
            int eq = seg.indexOf('=');
            if (eq > 0) {
                kv.put(seg.substring(0, eq), seg.substring(eq + 1));
            }
        }
        host.addDialogSectionText(col, "Shizuku 常驻服务已连接，以下为各项功能注入/监听自检结果",
                Ui.color(host, R.color.text_primary), 12);
        host.addDialogSectionText(col, "分享免解冻结应用、更新重新压制：打开开关后能用显示已支持，打开仍不能用才显示未注入",
                Ui.color(host, R.color.text_secondary), 11);
        // 更新重新压制在 Shizuku 通道由 App 进程 PackageUpdateReceiver 负责，服务 status 里的 refreeze 不参与判断
        kv.put("refreeze", com.jin.freeze.core.PackageUpdateReceiver.isRuntimeReady(host) ? "1" : "0");
        host.addSelfCheckRows(col, kv);
        host.showStatusCheckDialog("Shizuku特权 · 功能状态", col);
    }

    static String line(FreezeListActivity host) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("已安装=").append(ShizukuGate.installed(host));
        } catch (Throwable t) {
            sb.append("已安装=读取失败");
        }
        try {
            boolean ping = rikka.shizuku.Shizuku.pingBinder();
            sb.append("，运行=").append(ping);
            if (ping) {
                int uid = rikka.shizuku.Shizuku.getUid();
                sb.append("，已授权=")
                        .append(rikka.shizuku.Shizuku.checkSelfPermission()
                                == PackageManager.PERMISSION_GRANTED)
                        .append("，uid=").append(uid)
                        .append(uid == 0 ? "(root)" : "(shell/adb)");
                try {
                    sb.append("，版本=").append(rikka.shizuku.Shizuku.getVersion());
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            sb.append("，探测失败=").append(t.getClass().getSimpleName());
        }
        return sb.toString();
    }
}
