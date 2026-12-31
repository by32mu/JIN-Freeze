package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.sync.FreezeSync;

import android.content.Intent;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;

/** RootFlash 特权区块的 UI 构建、状态检测与刷新。 */
final class RootFastUiController {
    private final FreezeListActivity __jinHost;

    LinearLayout rfSwipeRow, rfSwipeChild, rfLockRow, rfLockChild, rfBgRow, rfBgChild;
    LinearLayout rfInstantRow, rfInstantChild;

    LinearLayout rootFastSectionHead, rootFastSectionBody;
    LinearLayout rfStatusRow;

    RootFastUiController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void addRootFastZoneSection(LinearLayout box) {
        // 服务状态行：绿点=守护健康运行中，黄点=版本/心跳异常，红点=未运行；点击看逐项自检
        rfStatusRow = __jinHost.statusRow(__jinHost.DOT_YELLOW);
        final View rfStatusDot = rfStatusRow.getChildAt(0);
        final TextView rfStatus = (TextView) rfStatusRow.getChildAt(1);
        rfStatus.setText("服务：读取中…");
        rfStatusRow.setOnClickListener(v -> __jinHost.rootFastStatusController.showRootFastStatusDialog());
        box.addView(rfStatusRow);
        rfStatus.postDelayed(() -> __jinHost.rootFastStatusController.refreshRootFastStatus(rfStatus, rfStatusDot, 0), 200);

        LinearLayout[] instantRows = buildRootFastInstantRows(rfStatus, rfStatusDot);
        box.addView(instantRows[0]);
        box.addView(instantRows[1]);
        LinearLayout[] swipeRows = buildRootFastSwipeRows(rfStatus, rfStatusDot);
        box.addView(swipeRows[0]);
        box.addView(swipeRows[1]);
        LinearLayout[] bgRows = buildRootFastBgRows(rfStatus, rfStatusDot);
        box.addView(bgRows[0]);
        box.addView(bgRows[1]);
        LinearLayout[] lockRows = buildRootFastLockRows(rfStatus, rfStatusDot);
        box.addView(lockRows[0]);
        box.addView(lockRows[1]);
    }



    LinearLayout[] buildRootFastInstantRows(final TextView rfStatus, final View rfStatusDot) {
        final boolean compat = com.jin.freeze.core.auth.root.RootFlashInstantStop.compatMode(__jinHost);
        final boolean on = com.jin.freeze.core.auth.root.RootFastLite.instantStopEnabled(__jinHost);
        final String title = compat ? "即止(RootFlash)" : "即停(RootFlash)";
        final LinearLayout row = __jinHost.okRow(R.drawable.ic_plan_time,
                title, null,
                on ? "已开启" : "已关闭",
                on ? Ui.color(__jinHost, R.color.blue) : null, null);

        LinearLayout child = __jinHost.createVerticalBox();
        child.setTag("ok_raw");
        child.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 2));

        TextView tagSummary = __jinHost.createSecondaryTextLabel();
        tagSummary.setSingleLine(true);
        tagSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tagSummary.setText(__jinHost.tombLiteController.tombTagSummaryText());
        child.addView(__jinHost.tagRowView(tagSummary, __jinHost.TAG_MODE_TOMB));

        TextView exemptSummary = __jinHost.createSecondaryTextLabel();
        exemptSummary.setSingleLine(true);
        exemptSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        exemptSummary.setText(__jinHost.tombLiteController.tombExemptSummary());
        LinearLayout exemptRow = __jinHost.tombLiteController.tombSubRowView(
                "不执行即停的应用", exemptSummary,
                () -> __jinHost.tombManagerController.showTombExemptManager());
        exemptRow.setTag("ok_raw");
        child.addView(exemptRow);

        TextView systemSummary = __jinHost.createSecondaryTextLabel();
        systemSummary.setSingleLine(true);
        systemSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        systemSummary.setText(__jinHost.tombLiteController.tombSystemSummary());
        LinearLayout systemRow = __jinHost.tombLiteController.tombSubRowView(
                "执行即停的系统应用", systemSummary,
                () -> __jinHost.tombManagerController.showTombSystemDialog());
        systemRow.setTag("ok_raw");
        child.addView(systemRow);
        __jinHost.tombLiteController.setRootFastSummaryViews(exemptSummary, systemSummary);
        child.setVisibility(on ? View.VISIBLE : View.GONE);
        rfInstantRow = row;
        rfInstantChild = child;

        row.setOnClickListener(v -> {
            boolean next = !com.jin.freeze.core.auth.root.RootFastLite.instantStopEnabled(__jinHost);
            Runnable apply = () -> {
                com.jin.freeze.core.auth.root.RootFastLite.setInstantStopEnabled(__jinHost, next);
                // 两套即停互斥：RootFlash 开启或关闭时都清掉 LSPosed 即停Lite，
                // 避免关闭 RootFlash 即停后残留的即停Lite继续在后台冻结应用。
                __jinHost.tombLiteController.clearTombModeForRootFlash();
                __jinHost.okSetValue(v, next ? "已开启" : "已关闭",
                        next ? Ui.color(__jinHost, R.color.blue) : null);
                child.setVisibility(next ? View.VISIBLE : View.GONE);
                __jinHost.rebindCells();
                FreezeSync.syncAsync(__jinHost);
                rfStatus.postDelayed(() -> __jinHost.rootFastStatusController
                        .refreshRootFastStatus(rfStatus, rfStatusDot, 0), 1200);
            };
            if (next) {
                __jinHost.showEnableHint("rf_instant",
                        __jinHost.rootFastSettingsController.rootFastInstantHint(compat), apply, null);
            } else {
                apply.run();
            }
        });
        return new LinearLayout[]{row, child};
    }



    LinearLayout[] buildRootFastBgRows(final TextView rfStatus, final View rfStatusDot) {
        // 回后台冻结（后台定时，含回后台延时）
        final boolean bgOn = com.jin.freeze.core.auth.root.RootFastLite.bgEnabled(__jinHost);
        final LinearLayout bgRow = __jinHost.okRow(R.drawable.ic_plan_time,
                __jinHost.lspSettingsController.lspChannelName("后台定时"), null,
                bgOn ? "已开启" : "已关闭",
                bgOn ? Ui.color(__jinHost, R.color.blue) : null, null);
        LinearLayout bgChild = __jinHost.createVerticalBox();
        bgChild.setTag("ok_raw");
        bgChild.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 4));
        TextView bgSummary = __jinHost.createSecondaryTextLabel();
        bgSummary.setSingleLine(true);
        bgSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bgSummary.setText(TagSelectionSummary.bg(__jinHost));
        bgChild.addView(__jinHost.tagRowView(bgSummary, __jinHost.TAG_MODE_BG));
        bgChild.addView(PrivilegeSliderRow.delaySliderRow(__jinHost, "回后台延时", LspFreezePrefs.bgDelaySeconds(__jinHost),
                false, 0, s -> {
                    LspFreezePrefs.setBgDelaySeconds(__jinHost, s);
                    FreezeSync.syncAsync(__jinHost);
                }));
        bgChild.setVisibility(bgOn ? View.VISIBLE : View.GONE);
        rfBgRow = bgRow;
        rfBgChild = bgChild;
        bindRootFastBgToggle(bgRow, bgChild, rfStatus, rfStatusDot);
        return new LinearLayout[]{bgRow, bgChild};
    }



    private void bindRootFastBgToggle(final LinearLayout bgRow, final LinearLayout bgChild,
            final TextView rfStatus, final View rfStatusDot) {
        bgRow.setOnClickListener(v -> {
            boolean next = !com.jin.freeze.core.auth.root.RootFastLite.bgEnabled(__jinHost);
            Runnable apply = () -> {
                com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, next);
                if (next) {
                    // 与 LSPosed特权互斥：RootFlash 开了回后台冻结，关掉 LSPosed 的后台定时
                    LspFreezePrefs.setBgFreezeEnabled(__jinHost, false);
                    __jinHost.lspSettingsController.closeLspControlRow(__jinHost.lspUiController.lspBgNameBox, __jinHost.lspUiController.lspBgChildBox);
                }
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(v, next ? "已开启" : "已关闭", null);
                bgChild.setVisibility(next ? View.VISIBLE : View.GONE);
                rfStatus.postDelayed(() -> __jinHost.rootFastStatusController.refreshRootFastStatus(rfStatus, rfStatusDot, 0), 1200);
            };
            if (next) {
                __jinHost.showEnableHint("lsp_bg", __jinHost.rootFastSettingsController.rootFastBgHint(), apply, null);
            } else {
                apply.run();
            }
        });
    }



    LinearLayout[] buildRootFastLockRows(final TextView rfStatus, final View rfStatusDot) {
        // 锁屏定时压制（含锁屏延时）
        final boolean lockOn = com.jin.freeze.core.auth.root.RootFastLite.lockEnabled(__jinHost);
        final LinearLayout lockRow = __jinHost.okRow(R.drawable.ic_plan_time,
                __jinHost.lspSettingsController.lspChannelName("锁屏"), null,
                lockOn ? "已开启" : "已关闭",
                lockOn ? Ui.color(__jinHost, R.color.blue) : null, null);
        LinearLayout lockChild = __jinHost.createVerticalBox();
        lockChild.setTag("ok_raw");
        lockChild.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 4));
        TextView lockSummary = __jinHost.createSecondaryTextLabel();
        lockSummary.setSingleLine(true);
        lockSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lockSummary.setText(TagSelectionSummary.lock(__jinHost));
        lockChild.addView(__jinHost.tagRowView(lockSummary, true));
        lockChild.addView(PrivilegeSliderRow.delaySliderRow(__jinHost, "锁屏后延时", LspFreezePrefs.lockDelaySeconds(__jinHost),
                false, 0, s -> {
                    LspFreezePrefs.setLockDelaySeconds(__jinHost, s);
                    FreezeSync.syncAsync(__jinHost);
                }));
        lockChild.addView(__jinHost.lockUnfreezeRows());
        lockChild.setVisibility(lockOn ? View.VISIBLE : View.GONE);
        rfLockRow = lockRow;
        rfLockChild = lockChild;
        bindRootFastLockToggle(lockRow, lockChild, rfStatus, rfStatusDot);
        return new LinearLayout[]{lockRow, lockChild};
    }



    private void bindRootFastLockToggle(final LinearLayout lockRow, final LinearLayout lockChild,
            final TextView rfStatus, final View rfStatusDot) {
        lockRow.setOnClickListener(v -> {
            boolean next = !com.jin.freeze.core.auth.root.RootFastLite.lockEnabled(__jinHost);
            Runnable apply = () -> {
                com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, next);
                if (next) {
                    // 与 LSPosed特权互斥：RootFlash 开了锁屏，关掉 LSPosed 的锁屏
                    LspFreezePrefs.setLockEnabled(__jinHost, false);
                    __jinHost.lspSettingsController.closeLspControlRow(__jinHost.lspUiController.lspLockNameBox, __jinHost.lspUiController.lspLockChildBox);
                }
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(v, next ? "已开启" : "已关闭", null);
                lockChild.setVisibility(next ? View.VISIBLE : View.GONE);
                rfStatus.postDelayed(() -> __jinHost.rootFastStatusController.refreshRootFastStatus(rfStatus, rfStatusDot, 0), 1200);
            };
            if (next) {
                __jinHost.showEnableHint("lsp_lock", __jinHost.rootFastSettingsController.rootFastLockHint(), apply, null);
            } else {
                apply.run();
            }
        });
    }



    LinearLayout[] buildRootFastSwipeRows(final TextView rfStatus, final View rfStatusDot) {
        Object[] __autoOut_autoOpt708_1 = new Object[2];
        autoOpt708_1(__autoOut_autoOpt708_1);
        final LinearLayout swipeRow = (LinearLayout) __autoOut_autoOpt708_1[0];
        final LinearLayout swipeChild = (LinearLayout) __autoOut_autoOpt708_1[1];
        swipeRow.setOnClickListener(v -> {
            boolean next = !com.jin.freeze.core.auth.root.RootFastLite.swipeEnabled(__jinHost);
            Runnable apply = () -> {
                com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, next);
                if (next) {
                    // 与 LSPosed特权互斥：RootFlash 开了划卡，关掉 LSPosed 的划卡
                    LspFreezePrefs.setEnabled(__jinHost, false);
                    __jinHost.lspSettingsController.closeLspControlRow(__jinHost.lspUiController.lspSwipeNameBox, __jinHost.lspUiController.lspSwipeChildBox);
                }
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(v, next ? "已开启" : "已关闭", null);
                swipeChild.setVisibility(next ? View.VISIBLE : View.GONE);
                rfStatus.postDelayed(() -> __jinHost.rootFastStatusController.refreshRootFastStatus(rfStatus, rfStatusDot, 0), 1200);
            };
            if (next) {
                __jinHost.showEnableHint("lsp_swipe", __jinHost.rootFastSettingsController.rootFastSwipeHint(), apply, null);
            } else {
                apply.run();
            }
        });
        return new LinearLayout[]{swipeRow, swipeChild};
    }



    void autoOpt708_1(final Object[] __autoOut_autoOpt708_1) {
        // 划卡冻结
        final boolean swipeOn = com.jin.freeze.core.auth.root.RootFastLite.swipeEnabled(__jinHost);
        final LinearLayout swipeRow = __jinHost.okRow(R.drawable.ic_plan_time,
                __jinHost.lspSettingsController.lspChannelName("划卡"), null,
                swipeOn ? "已开启" : "已关闭",
                swipeOn ? Ui.color(__jinHost, R.color.blue) : null, null);
        TextView swipeSummary = __jinHost.createSecondaryTextLabel();
        swipeSummary.setSingleLine(true);
        swipeSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        swipeSummary.setText(TagSelectionSummary.swipe(__jinHost));
        final LinearLayout swipeChild = __jinHost.tagRowView(swipeSummary, false);
        swipeChild.setTag("ok_raw");
        swipeChild.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 2));
        swipeChild.setVisibility(swipeOn ? View.VISIBLE : View.GONE);
        rfSwipeRow = swipeRow;
        rfSwipeChild = swipeChild;
        __autoOut_autoOpt708_1[0] = swipeRow;
        __autoOut_autoOpt708_1[1] = swipeChild;
    }



    FrameLayout createRootFastBadge() {
        FrameLayout badge = new FrameLayout(__jinHost);
        badge.setTag("ok_badge");
        badge.setBackground(Ui.okBadgeBg(__jinHost));
        TextView r = new TextView(__jinHost);
        r.setText("R");
        r.setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD);
        r.setTextSize(14);
        r.setGravity(Gravity.CENTER);
        r.setTextColor(Ui.okBadgeIconColor(__jinHost));
        badge.addView(r, new FrameLayout.LayoutParams(
                Ui.dp(__jinHost, 22), Ui.dp(__jinHost, 22), Gravity.CENTER));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 30), Ui.dp(__jinHost, 30));
        lp.rightMargin = Ui.dp(__jinHost, 12);
        badge.setLayoutParams(lp);
        return badge;
    }



    void disableRootFastFeaturesForLsp() {
        boolean any = com.jin.freeze.core.auth.root.RootFastLite.swipeEnabled(__jinHost)
                || com.jin.freeze.core.auth.root.RootFastLite.lockEnabled(__jinHost)
                || com.jin.freeze.core.auth.root.RootFastLite.bgEnabled(__jinHost)
                || com.jin.freeze.core.auth.root.RootFastLite.instantStopEnabled(__jinHost);
        if (!any) {
            return;
        }
        com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, false);
        com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, false);
        com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, false);
        com.jin.freeze.core.auth.root.RootFastLite.setInstantStopEnabled(__jinHost, false);
        // 只关功能开关，不关闭 root 守护
        FreezeSync.syncAsync(__jinHost);
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            __jinHost.rootFastSettingsController.closeRootFastControlRow(rfSwipeRow, rfSwipeChild);
            __jinHost.rootFastSettingsController.closeRootFastControlRow(rfLockRow, rfLockChild);
            __jinHost.rootFastSettingsController.closeRootFastControlRow(rfBgRow, rfBgChild);
            __jinHost.rootFastSettingsController.closeRootFastControlRow(rfInstantRow, rfInstantChild);
        }
    }



    RootFastSection buildRootFastSection() {
        // Root极速特权：只在授权方式选了 Root（极速）时显示，位置在 LSPosed特权 上面。
        // 内容与 LSPosed特权里的划卡/锁屏/回后台冻结共用同一份 SwipeFreeze 开关与分组配置，
        // 由后台 root 守护进程执行，凚不在后台也能生效。
        LinearLayout rfBody = __jinHost.createVerticalBox();
        TextView rfTitle = __jinHost.createSettingsSectionTitle("RootFlash特权", 12, 2);
        final LinearLayout rfHead = __jinHost.collapsibleHead(rfTitle, rfBody,
                __jinHost.KEY_SETTINGS_ROOTFAST_COLLAPSED, null, null,
                0, "划卡压制 / 锁屏定时压制 / 后台定时压制 / 即停即止，后台 root 进程执行");
        rootFastSectionHead = rfHead;
        rootFastSectionBody = rfBody;
        rfHead.addView(createRootFastBadge(), 0);
        addRootFastZoneSection(rfBody);

        return new RootFastSection(rfHead, rfBody);
    }



    void resetSectionRefs() {
        rootFastSectionHead = null;
        rootFastSectionBody = null;
    }

}
