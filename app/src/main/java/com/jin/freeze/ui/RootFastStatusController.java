package com.jin.freeze.ui;

import android.content.pm.PackageManager;
import android.util.Base64;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** RootFlash 守护状态弹窗与刷新。 */
final class RootFastStatusController {
    private final FreezeListActivity __jinHost;

    RootFastStatusController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void showRootFastStatusDialog() {
        JinApp.IO.execute(() -> {
            String snap = com.jin.freeze.core.auth.root.RootFastLite.statusSnapshotBlocking(
                    __jinHost.getApplicationContext());
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                showRootFastStatusDialogUi(snap);
            });
        });
    }



    void refreshRootFastStatus(final TextView status, final View dot, final int attempt) {
        JinApp.IO.execute(() -> {
            String snap = com.jin.freeze.core.auth.root.RootFastLite.statusSnapshotBlocking(
                    __jinHost.getApplicationContext());
            int state = 0;
            try {
                int bar = snap == null ? -1 : snap.indexOf('|');
                state = bar > 0 ? Integer.parseInt(snap.substring(0, bar).trim()) : 0;
            } catch (Throwable ignored) {
            }
            final int fState = state;
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed() || !status.isAttachedToWindow()) {
                    return;
                }
                if (fState == 1) {
                    __jinHost.setStatusDotColor(dot, __jinHost.DOT_GREEN);
                    status.setText("服务运行中");
                } else if (fState == 2) {
                    __jinHost.setStatusDotColor(dot, __jinHost.DOT_YELLOW);
                    status.setText("服务版本/心跳异常，点击查看");
                } else {
                    __jinHost.setStatusDotColor(dot, __jinHost.DOT_RED);
                    status.setText("服务未运行：打开任一开关后自动拉起");
                    if (attempt < 2 && status.isAttachedToWindow()) {
                        status.postDelayed(() -> refreshRootFastStatus(status, dot, attempt + 1), 1500L);
                    }
                }
            });
        });
    }



    void showRootFastStatusDialogUi(String snap) {
        Object[] __autoOut_autoOpt702_4 = new Object[3];
        __jinHost.rootFastStatusController.autoOpt702_4(snap, __autoOut_autoOpt702_4);
        LinearLayout col = (LinearLayout) __autoOut_autoOpt702_4[0];
        int state = ((Integer) __autoOut_autoOpt702_4[1]).intValue();
        String raw = (String) __autoOut_autoOpt702_4[2];
        if (state == 1) {
            __jinHost.addDialogSectionText(col, "RootFlash 守护运行中（后台 root 进程健康）",
                    Ui.color(__jinHost, R.color.text_primary), 12);
        } else if (state == 2) {
            __jinHost.addDialogSectionText(col, "守护进程活着，但版本或心跳不对（可能在收尾重启）\n点任意开关或重试后会重新拉起",
                    __jinHost.DOT_YELLOW, 12);
        } else {
            __jinHost.addDialogSectionText(col, "RootFlash 守护未运行\n打开任一开关后会自动拉起；也可以直接重试点开关",
                    0xFFFF453A, 12);
        }
        if (raw != null && raw.startsWith("listener=")) {
            java.util.Map<String, String> kv = new java.util.HashMap<>();
            for (String seg : raw.split(";")) {
                int eq = seg.indexOf('=');
                if (eq > 0) {
                    kv.put(seg.substring(0, eq), seg.substring(eq + 1));
                }
            }
            __jinHost.addSelfCheckRows(col, kv);
        } else {
            __jinHost.addDialogSectionText(col, "暂无守护自检数据（守护还没写出 status.txt）",
                    Ui.color(__jinHost, R.color.text_secondary), 12);
        }
        __jinHost.showStatusCheckDialog("RootFlash特权 · 功能状态", col);
    }



    void autoOpt702_4(final String snap, final Object[] __autoOut_autoOpt702_4) {
        LinearLayout col = __jinHost.newCheckColumn();
        int state = 0;
        String raw = "";
        if (snap != null) {
            int bar = snap.indexOf('|');
            if (bar >= 0) {
                try {
                    state = Integer.parseInt(snap.substring(0, bar).trim());
                } catch (Throwable ignored) {
                }
                raw = snap.substring(bar + 1).trim();
            } else {
                raw = snap.trim();
            }
        }
        __autoOut_autoOpt702_4[0] = col;
        __autoOut_autoOpt702_4[1] = state;
        __autoOut_autoOpt702_4[2] = raw;
    }


}
