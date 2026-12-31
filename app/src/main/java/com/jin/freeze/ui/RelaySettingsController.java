package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.PrivShell;

import com.jin.freeze.core.AuthMode;

import android.view.ViewGroup;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;

import com.jin.freeze.R;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.relay.RelayConfig;

/** 免解中继与无感跳转相关设置行、提示文案与显隐联动。 */
final class RelaySettingsController {
    private final FreezeListActivity __jinHost;

    LinearLayout relayToggleRow, relayToggleDelayRow, relayExceptionRow, relayExceptionDelayRow;
    final java.util.List<LinearLayout> relayToggleRows = new java.util.ArrayList<>();
    final java.util.List<LinearLayout> relayToggleDelayRows = new java.util.ArrayList<>();

    RelaySettingsController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    LinearLayout[] buildRelaySettingsRows() {
        relayToggleRow = makeRelayToggleRow();
        final LinearLayout relayToggleRowLsp = makeRelayToggleRow(true);

        final LinearLayout[] relayExRow = new LinearLayout[1];
        relayExRow[0] = __jinHost.okRow(R.drawable.ic_qp_link, "无感跳转",
                "开启后所有冻结应用均可自动解冻跳转，凚创建的快捷方式 / 磁贴同样免解打开",
                RelayConfig.relayJumpEnabled(__jinHost) ? "已开启" : "已关闭", null,
                v -> {
                    boolean on = !RelayConfig.relayJumpEnabled(__jinHost);
                    Runnable apply = () -> {
                        RelayConfig.setRelayJumpEnabled(__jinHost, on);
                        FreezeSync.syncAsync(__jinHost);
                        __jinHost.okSetValue(relayExRow[0], on ? "已开启" : "已关闭", null);
                        updateRelayRefreezeRowsVisibility();
                        __jinHost.toast(on ? "已开启无感跳转（应用间跳转及快捷方式）" : "已关闭无感跳转");
                    };
                    if (on) {
                        __jinHost.showEnableHint("jump_toggle_" + (__jinHost.relaySettingsController.relayHintShizuku() ? "sz" : "rf"),
                                relayJumpHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        Object[] __autoOut_autoOpt691_4 = new Object[1];
        buildRelayDelayRows(relayExRow, __autoOut_autoOpt691_4);
        final LinearLayout relayToggleDelayRowLsp = (LinearLayout) __autoOut_autoOpt691_4[0];
        updateRelayRefreezeRowsVisibility();
        return new LinearLayout[]{relayToggleRowLsp, relayToggleDelayRowLsp};
    }



    String relayJumpHint() {
        return relayFeatureHint("无感跳转",
                "应用之间跳转时自动临时唤醒被冻结的应用（如购物软件拉起支付宝支付），"
                        + "凚创建的快捷方式 / 磁贴也能直接打开冻结应用；"
                        + "用毕退回后台按下方「回冻延时」自动回冻。");
    }



    static String relayDelayText(String s) {
        try {
            int v = Integer.parseInt(s.trim());
            return v < 0 ? "不回冻" : v == 0 ? "立即回冻" : v + " 秒";
        } catch (Throwable t) {
            return s;
        }
    }



    String relayToggleHint() {
        if (__jinHost.relaySettingsController.relayHintShizuku()) {
            return relayFeatureHint("分享免解冻结应用",
                    "在系统「打开方式 / 分享」里选择凚，自动解冻匹配的冻结应用并转发；"
                            + "用毕退回后台按下方「回冻延时」自动回冻。");
        }
        return __jinHost.rootFastSettingsController.relayToggleHintRootFlash();
    }



    String relayFeatureHint(String title, String action) {
        if (__jinHost.relaySettingsController.relayHintShizuku()) {
            return "「" + title + "」\n"
                    + "·作用：" + action + "\n"
                    + "·提示：该功能走Shizuku通道，靠Shizuku常驻服务执行；";
        }
        return "「" + title + "」\n"
                + "·作用：" + action + "\n"
                + "·提示：该功能走RootFlash通道，靠Root守护进程执行；";
    }



    void updateRelayRefreezeRowsVisibility() {
        if (relayExceptionDelayRow != null) {
            relayExceptionDelayRow.setVisibility(
                    RelayConfig.relayJumpEnabled(__jinHost) ? View.VISIBLE : View.GONE);
        }
        boolean relayOn = RelayConfig.isEnabled(__jinHost);
        for (LinearLayout row : relayToggleDelayRows) {
            if (row != null) {
                row.setVisibility(relayOn ? View.VISIBLE : View.GONE);
            }
        }
    }



    LinearLayout makeRelayToggleRow(boolean lspCopy) {
        boolean enabled = RelayConfig.isEnabled(__jinHost);
        LinearLayout row = __jinHost.okRow(R.drawable.ic_qp_link, "分享免解冻结应用",
                "开启后可在系统「打开方式 / 分享」里选择凚，自动解冻匹配的冻结应用并转发",
                enabled ? "已开启" : "已关闭", null,
                v -> {
                    boolean on = !RelayConfig.isEnabled(__jinHost);
                    Runnable apply = () -> {
                        RelayConfig.setEnabled(__jinHost, on);
                        FreezeSync.syncAsync(__jinHost);
                        for (LinearLayout r : relayToggleRows) {
                            __jinHost.okSetValue(r, on ? "已开启" : "已关闭", null);
                        }
                        updateRelayRefreezeRowsVisibility();
                        __jinHost.toast(on ? "已开启分享免解冻结应用" : "已关闭分享免解冻结应用");
                    };
                    if (on) {
                        __jinHost.showEnableHint("relay_toggle_" + (__jinHost.relaySettingsController.relayHintShizuku() ? "sz" : "rf"),
                                lspCopy ? __jinHost.lspSettingsController.relayToggleHintLsp() : relayToggleHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        __jinHost.okRowSmallTitle(row);
        relayToggleRows.add(row);
        return row;
    }



    LinearLayout makeRelayToggleRow() {
        return makeRelayToggleRow(false);
    }



    boolean relayHintShizuku() {
        return PrivShell.peek() == PrivShell.Mode.SHIZUKU
                || AuthMode.SHIZUKU.equals(AuthMode.get(__jinHost));
    }

    void mirrorRelayRefreezeSlider(View row, int seconds) {
        SeekBar bar = __jinHost.findSeekBar(row);
        if (bar == null) {
            return;
        }
        int p = seconds < 0 ? bar.getMax() : Math.min(bar.getMax() - 1, seconds);
        if (bar.getProgress() != p) {
            bar.setProgress(p);
        }
    }

    void attachRelayRow(View row, ViewGroup target, int index) {
        if (row == null || target == null) return;
        ViewGroup old = (ViewGroup) row.getParent();
        if (old != null && old != target) {
            old.removeView(row);
        }
        if (row.getParent() != target) {
            if (index < 0 || index >= target.getChildCount()) {
                target.addView(row);
            } else {
                target.addView(row, index);
            }
        }
    }

    LinearLayout buildRelayDelayRows(final LinearLayout[] relayExRow, final Object[] __autoOut_autoOpt691_4) {
        __jinHost.okRowSmallTitle(relayExRow[0]);
        __jinHost.relaySettingsController.relayExceptionRow = relayExRow[0];

        // 无感跳转 / 免解中转共用同一条「回冻延时」：-1 不回冻 / 0 立即 / 1-300 秒，
        // 逻辑对齐 LSPosed 无感跳转唤醒（前台不动，退后台按延时回冻）。
        final int relayDelayInit = RelayConfig.relayRefreezeSeconds(__jinHost);
        final java.util.function.IntConsumer relayDelaySetter = seconds -> {
            RelayConfig.setRelayRefreezeSeconds(__jinHost, seconds);
            __jinHost.relaySettingsController.mirrorRelayRefreezeSlider(__jinHost.relaySettingsController.relayExceptionDelayRow, seconds);
            for (LinearLayout r : __jinHost.relaySettingsController.relayToggleDelayRows) {
                __jinHost.relaySettingsController.mirrorRelayRefreezeSlider(r, seconds);
            }
        };
        __jinHost.relaySettingsController.relayExceptionDelayRow = PrivilegeSliderRow.refreezeSliderRow(__jinHost, "回冻延时", relayDelayInit, relayDelaySetter);
        __jinHost.relaySettingsController.relayToggleDelayRow = PrivilegeSliderRow.refreezeSliderRow(__jinHost, "回冻延时", relayDelayInit, relayDelaySetter);
        __jinHost.relaySettingsController.relayToggleDelayRows.add(__jinHost.relaySettingsController.relayToggleDelayRow);
        final LinearLayout relayToggleDelayRowLsp = PrivilegeSliderRow.refreezeSliderRow(__jinHost, "回冻延时", relayDelayInit, relayDelaySetter);
        __jinHost.relaySettingsController.relayToggleDelayRows.add(relayToggleDelayRowLsp);
        __autoOut_autoOpt691_4[0] = relayToggleDelayRowLsp;        return relayToggleDelayRowLsp;
    }
}
