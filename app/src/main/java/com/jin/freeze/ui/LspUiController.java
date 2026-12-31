package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.LspStatus;

import android.app.AlertDialog;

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

/** LSPosed 专属特权区块的 UI 构建、状态检测与刷新。 */
final class LspUiController {
    private final FreezeListActivity __jinHost;

    LinearLayout lspSwipeNameBox, lspSwipeChildBox, lspLockNameBox, lspLockChildBox, lspBgNameBox, lspBgChildBox;

    LinearLayout lspSectionHead, lspSectionBody, lspHiddenBody, lspStatusRow;

    volatile Boolean lspDetected;
    volatile Boolean lspModuleActive;
    Boolean lsposedAlive;

    LspUiController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void autoOpt737_4(final Object[] __autoOut_autoOpt737_4) {
        // 专属LSPosed：划卡冻结与锁屏冻结整体成块，稍后排到手势功能栏之后；
        // 标题右侧箭头负责折叠，默认展开，标题点击仍是看说明
        LinearLayout lspBody = __jinHost.createVerticalBox();
        TextView lspTitle = __jinHost.createSettingsSectionTitle("LSPosed特权", 12, 2);
        final LinearLayout lspHead = __jinHost.collapsibleHead(lspTitle, lspBody,
                __jinHost.KEY_SETTINGS_LSP_COLLAPSED, null, null,
                R.drawable.ic_qp_lsposed_official, "划卡压制 / 锁屏定时压制，需要 LSPosed");
        lspSectionHead = lspHead;
        lspSectionBody = lspBody;
        // 状态行：绿点=运行中，红点=未运行，黄点=读取中/异常
        LinearLayout lspStatusRow = __jinHost.statusRow(__jinHost.DOT_YELLOW);
        final View lspStatusDot = lspStatusRow.getChildAt(0);
        final TextView lspStatus = (TextView) lspStatusRow.getChildAt(1);
        lspStatus.setText("服务：读取中…");
        lspStatusRow.setOnClickListener(v -> __jinHost.lspStatusController.showLspHookStatusDialog());
        lspBody.addView(lspStatusRow);
        // 划卡 / 锁屏 / 后台定时 / 定时任务始终显示（已去掉长按「LSPosed特权」标题显示/隐藏的逻辑）
        lspHiddenBody = new LinearLayout(__jinHost);
        __autoOut_autoOpt737_4[0] = lspBody;
        __autoOut_autoOpt737_4[1] = lspStatusDot;
        __autoOut_autoOpt737_4[2] = lspStatus;
    }



    void refreshLspStatusAsync(View statusDot, TextView status) {
        JinApp.IO.execute(() -> {
            boolean active = LspStatus.moduleActive();
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                __jinHost.setStatusDotColor(statusDot, active ? __jinHost.DOT_GREEN : __jinHost.DOT_RED);
                status.setText(active ? "服务运行中"
                        : "服务未运行：需在 LSPosed 里启用凚并重启");
                if (lspHiddenBody != null) {
                    // 划卡 / 锁屏 / 后台定时 / 定时任务始终显示
                    lspHiddenBody.setVisibility(View.VISIBLE);
                }
            });
        });
    }



    boolean lspModuleActivatedForUi() {
        if (!lspFrameworkPresent()) {
            return false;
        }
        if (Boolean.TRUE.equals(__jinHost.lspUiController.lsposedAlive)) {
            return true;
        }
        if (Boolean.FALSE.equals(__jinHost.lspUiController.lsposedAlive)) {
            return false;
        }
        Boolean cached = __jinHost.lspUiController.lspModuleActive;
        if (cached != null) {
            return cached;
        }
        boolean active = LspStatus.moduleActive();
        __jinHost.lspUiController.lspModuleActive = active;
        return active;
    }



    boolean lspFrameworkPresent() {
        Boolean cached = __jinHost.lspUiController.lspDetected;
        if (cached != null) {
            return cached;
        }
        return __jinHost.prefs().getBoolean(__jinHost.KEY_LSP_FRAMEWORK, false);
    }



    void detectLsposed(Runnable onDone) {
        __jinHost.lspUiController.lsposedAlive = null;
        __jinHost.sendBroadcast(new Intent(LspStatus.ACTION_STATUS_PING).setPackage("android"));
        __jinHost.main.postDelayed(onDone, 800);
    }



    boolean detectLspFramework() {
        if (PrivShell.mode() == PrivShell.Mode.ROOT) {
            PrivShell.Result r = PrivShell.exec(
                    "if [ -d /data/adb/lspd ] || [ -d /data/adb/modules/zygisk_lsposed ]; then echo yes; fi", 6);
            if (r.out != null && r.out.contains("yes")) {
                return true;
            }
        }
        return LspStatus.moduleActive();
    }



    void addSwipeFreezeSection(LinearLayout box) {
        final boolean initial = LspFreezePrefs.enabled(__jinHost);
        final LinearLayout[] childRef = new LinearLayout[1];
        final LinearLayout row = buildSwipeFreezeToggleRow(initial, childRef);
        LinearLayout child = buildSwipeFreezeChildRow(initial, childRef);
        box.addView(row);
        box.addView(child);
        probeSwipeFreezeRoot(row, child);
    }



    LinearLayout buildSwipeFreezeToggleRow(final boolean initial, final LinearLayout[] childRef) {
        Object[] __autoOut_autoOpt714_0 = new Object[1];
        autoOpt714_0(childRef, initial, __autoOut_autoOpt714_0);
        final LinearLayout row = (LinearLayout) __autoOut_autoOpt714_0[0];
        lspSwipeNameBox = row;
        // 先置灰，root 检测完成后再决定是否可用
        row.setEnabled(false);
        row.setAlpha(0.45f);
        return row;
    }



    LinearLayout buildSwipeFreezeChildRow(boolean initial, LinearLayout[] childRef) {
        // 子项：只有开关开启后才出现；与栏目名第一个字对齐
        LinearLayout child = __jinHost.createHorizontalBox();
        child.setGravity(Gravity.CENTER_VERTICAL);
        child.setTag("ok_raw");
        child.setPadding(Ui.dp(__jinHost, 42), 0, 0, 0);

        View dot = new View(__jinHost);
        android.graphics.drawable.GradientDrawable dotBg = new android.graphics.drawable.GradientDrawable();
        dotBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dotBg.setColor(__jinHost.getColor(R.color.accent_surface_stroke));
        dot.setBackground(dotBg);
        Object[] __autoOut_autoOpt721_4 = new Object[2];
        autoOpt721_4(child, dot, __autoOut_autoOpt721_4);
        LinearLayout content = (LinearLayout) __autoOut_autoOpt721_4[0];
        TextView summary = (TextView) __autoOut_autoOpt721_4[1];
        autoOpt679_3(child, content, summary);
        summary.setText(TagSelectionSummary.swipe(__jinHost));
        child.setVisibility(initial ? View.VISIBLE : View.GONE);
        child.setOnClickListener(v -> __jinHost.showTagPickerDialog(summary));
        childRef[0] = child;
            lspSwipeChildBox = child;
        return child;
    }



    void probeSwipeFreezeRoot(LinearLayout row, LinearLayout child) {
        // root 探测会碰 su，放后台线程；没有 root 时这一行置灰（Shizuku 写不进 /data/system）
        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (root) {
                    row.setEnabled(true);
                    row.setAlpha(1f);
                    return;
                }
                LspFreezePrefs.setEnabled(__jinHost, false);
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(row, "已关闭", null);
                child.setVisibility(View.GONE);
                row.setEnabled(false);
                row.setAlpha(0.45f);
            });
        });
    }



    void autoOpt714_0(final LinearLayout[] childRef, final boolean initial, final Object[] __autoOut_autoOpt714_0) {
        final LinearLayout row = __jinHost.okRow(R.drawable.ic_qp_lsposed_official,
                __jinHost.lspSettingsController.lspChannelName("划卡"), null,
                initial ? "已开启" : "已关闭",
                initial ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    boolean next = !LspFreezePrefs.enabled(__jinHost);
                    Runnable apply = () -> {
                        LspFreezePrefs.setEnabled(__jinHost, next);
                        if (next) {
                            // 与 RootFlash特权互斥：LSPosed 开了划卡，关掉 RootFlash 的划卡
                            com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, false);
                            __jinHost.rootFastSettingsController.closeRootFastControlRow(__jinHost.rootFastUiController.rfSwipeRow, __jinHost.rootFastUiController.rfSwipeChild);
                        }
                        FreezeSync.syncAsync(__jinHost);
                        __jinHost.okSetValue(v, next ? "已开启" : "已关闭", null);
                        if (childRef[0] != null) {
                            childRef[0].setVisibility(next ? View.VISIBLE : View.GONE);
                        }
                        if (next) {
                            JinApp.IO.execute(() -> {
                                if (!LspStatus.moduleActive()) {
                                    __jinHost.runOnUiThread(this::showSwipeFreezePrompt);
                                }
                            });
                        }
                    };
                    if (next) {
                        __jinHost.showEnableHint("lsp_swipe", __jinHost.lspSettingsController.lspSwipeHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        __autoOut_autoOpt714_0[0] = row;
    }



    private LinearLayout buildLockFreezeToggleRow(boolean initial) {
        final LinearLayout row = __jinHost.okRow(R.drawable.ic_qp_lsposed_official,
                __jinHost.lspSettingsController.lspChannelName("锁屏"), null,
                initial ? "已开启" : "已关闭",
                initial ? Ui.color(__jinHost, R.color.blue) : null, null);
        lspLockNameBox = row;
        row.setEnabled(false);
        row.setAlpha(0.45f);
        return row;
    }



    private LinearLayout buildLockFreezeTagRow() {
        Object[] __autoOut_autoOpt687_4 = new Object[2];
        autoOpt687_4(__autoOut_autoOpt687_4);
        LinearLayout tagRow = (LinearLayout) __autoOut_autoOpt687_4[0];
        LinearLayout tagContent = (LinearLayout) __autoOut_autoOpt687_4[1];
        tagContent.setMinimumHeight(Ui.dp(__jinHost, 40));

        TextView tagLabel = new TextView(__jinHost);
        tagLabel.setText("锁屏按分组执行");
        tagLabel.setTextSize(11);
        tagLabel.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        tagContent.addView(tagLabel);

        TextView tagSummary = __jinHost.createSecondaryTextLabel();
        autoOpt729_4(tagContent, tagRow, tagSummary);
        tagSummary.setText(TagSelectionSummary.lock(__jinHost));
        tagRow.setOnClickListener(v -> __jinHost.showTagPickerDialog(tagSummary, true));
        return tagRow;
    }



    private LinearLayout buildLockFreezeChildRow(boolean initial) {
        LinearLayout child = __jinHost.createVerticalBox();
        child.setTag("ok_raw");
        child.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 4));
        LinearLayout tagRow = buildLockFreezeTagRow();
        child.addView(tagRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        child.addView(PrivilegeSliderRow.delaySliderRow(__jinHost, "锁屏后延时", LspFreezePrefs.lockDelaySeconds(__jinHost),
                false, 0, s -> {
                    // 松手再落盘，拖动过程只更新文案
                    LspFreezePrefs.setLockDelaySeconds(__jinHost, s);
                    FreezeSync.syncAsync(__jinHost);
                }));
        child.addView(__jinHost.lockUnfreezeRows());
        child.setVisibility(initial ? View.VISIBLE : View.GONE);
        lspLockChildBox = child;
        return child;
    }



    private void bindLockFreezeToggle(final LinearLayout row, final LinearLayout child) {
        row.setOnClickListener(v -> {
            boolean next = !LspFreezePrefs.lockEnabled(__jinHost);
            Runnable apply = () -> {
                LspFreezePrefs.setLockEnabled(__jinHost, next);
                if (next) {
                    // 与 RootFlash特权互斥：LSPosed 开了锁屏，关掉 RootFlash 的锁屏
                    com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, false);
                    __jinHost.rootFastSettingsController.closeRootFastControlRow(__jinHost.rootFastUiController.rfLockRow, __jinHost.rootFastUiController.rfLockChild);
                }
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(v, next ? "已开启" : "已关闭", null);
                child.setVisibility(next ? View.VISIBLE : View.GONE);
            };
            if (next) {
                __jinHost.showEnableHint("lsp_lock", __jinHost.lspSettingsController.lspLockHint(), apply, null);
            } else {
                apply.run();
            }
        });
    }



    private void probeLockFreezeRoot(LinearLayout row, LinearLayout child) {
        // root 探测会碰 su，放后台线程；没有 root 时这一行置灰（Shizuku 写不进 /data/system）
        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (root) {
                    row.setEnabled(true);
                    row.setAlpha(1f);
                    return;
                }
                LspFreezePrefs.setLockEnabled(__jinHost, false);
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(row, "已关闭", null);
                child.setVisibility(View.GONE);
                row.setEnabled(false);
                row.setAlpha(0.45f);
            });
        });
    }



    void addLockFreezeSection(LinearLayout box) {
        final boolean initial = LspFreezePrefs.lockEnabled(__jinHost);
        final LinearLayout row = buildLockFreezeToggleRow(initial);
        LinearLayout child = buildLockFreezeChildRow(initial);
        bindLockFreezeToggle(row, child);
        box.addView(row);
        box.addView(child);
        probeLockFreezeRoot(row, child);
    }



    void addBgFreezeSection(LinearLayout box) {
        final boolean initial = LspFreezePrefs.bgFreezeEnabled(__jinHost);
        final LinearLayout row = __jinHost.okRow(R.drawable.ic_qp_lsposed_official,
                __jinHost.lspSettingsController.lspChannelName("后台定时"), null,
                initial ? "已开启" : "已关闭",
                initial ? Ui.color(__jinHost, R.color.blue) : null, null);
        lspBgNameBox = row;
        row.setEnabled(false);
        Object[] __autoOut_autoOpt688_4 = new Object[1];
        autoOpt688_4(row, __autoOut_autoOpt688_4);
        LinearLayout child = (LinearLayout) __autoOut_autoOpt688_4[0];
        autoOpt655_1(box, child, initial, row);
        box.addView(child);

        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (root) {
                    row.setEnabled(true);
                    row.setAlpha(1f);
                    return;
                }
                LspFreezePrefs.setBgFreezeEnabled(__jinHost, false);
                FreezeSync.syncAsync(__jinHost);
                __jinHost.okSetValue(row, "已关闭", null);
                child.setVisibility(View.GONE);
                row.setEnabled(false);
                row.setAlpha(0.45f);
            });
        });
    }



    private void autoOpt688_4(final LinearLayout row, final Object[] __autoOut_autoOpt688_4) {
        row.setAlpha(0.45f);

        LinearLayout child = __jinHost.createVerticalBox();
        child.setTag("ok_raw");
        child.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 4));

        TextView tagSummary = __jinHost.createSecondaryTextLabel();
        tagSummary.setSingleLine(true);
        tagSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tagSummary.setText(TagSelectionSummary.bg(__jinHost));
        LinearLayout tagRow = __jinHost.tagRowView(tagSummary, __jinHost.TAG_MODE_BG);
        child.addView(tagRow);

        child.addView(PrivilegeSliderRow.delaySliderRow(__jinHost, "回后台延时", LspFreezePrefs.bgDelaySeconds(__jinHost),
                false, 0, s -> {
                    LspFreezePrefs.setBgDelaySeconds(__jinHost, s);
                    FreezeSync.syncAsync(__jinHost);
                }));
        __autoOut_autoOpt688_4[0] = child;
    }



    private void autoOpt655_1(final LinearLayout box, final LinearLayout child, final boolean initial, final LinearLayout row) {
        child.setVisibility(initial ? View.VISIBLE : View.GONE);
        lspBgChildBox = child;

        // 后台定时冻结：开启时先弹说明确认，关闭时直接生效
        row.setOnClickListener(v -> {
            boolean next = !LspFreezePrefs.bgFreezeEnabled(__jinHost);
            Runnable apply = () -> {
                applyBgFreeze(next, child);
                __jinHost.okSetValue(v, next ? "已开启" : "已关闭", null);
            };
            if (next) {
                __jinHost.showEnableHint("lsp_bg", __jinHost.lspSettingsController.lspBgHint(), apply, null);
            } else {
                apply.run();
            }
        });

        box.addView(row);
    }



    private void applyBgFreeze(boolean on, View child) {
        LspFreezePrefs.setBgFreezeEnabled(__jinHost, on);
        if (on) {
            // 与 RootFlash特权互斥：LSPosed 开了后台定时，关掉 RootFlash 的回后台冻结
            com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, false);
            __jinHost.rootFastSettingsController.closeRootFastControlRow(__jinHost.rootFastUiController.rfBgRow, __jinHost.rootFastUiController.rfBgChild);
        }
        FreezeSync.syncAsync(__jinHost);
        child.setVisibility(on ? View.VISIBLE : View.GONE);
    }



    void addBlockFrozenNotifyRow(LinearLayout lspBody) {
        final boolean init = LspFreezePrefs.blockFrozenNotifyEnabled(__jinHost);
        final LinearLayout box = __jinHost.okRow(R.drawable.ic_notify_off,
                "禁止系统唤起冻结通知", "冻结应用期间拦截系统推送/应用通知",
                init ? "已开启" : "已关闭",
                init ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    boolean to = !LspFreezePrefs.blockFrozenNotifyEnabled(__jinHost);
                    Runnable apply = () -> {
                        LspFreezePrefs.setBlockFrozenNotifyEnabled(__jinHost, to);
                        FreezeSync.syncAsync(__jinHost);
                        __jinHost.okSetValue(v, to, null);
                    };
                    if (to) {
                        __jinHost.showEnableHint("lsp_block_notify",
                                __jinHost.lspSettingsController.lspBlockFrozenNotifyHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        box.setEnabled(false);
        box.setAlpha(0.45f);
        lspBody.addView(box);
        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                box.setEnabled(root);
                box.setAlpha(root ? 1f : 0.45f);
                if (!root) {
                    __jinHost.okSetValue(box, false, null);
                }
            });
        });
    }

    void addSilentOpenRow(LinearLayout lspBody) {
        Object[] __autoOut_autoOpt707_1 = new Object[1];
        autoOpt707_1(__autoOut_autoOpt707_1);
        final LinearLayout silentBox = (LinearLayout) __autoOut_autoOpt707_1[0];
        // 与另外两个开关一致：只有 root 通道能写系统配置，没授权前整行禁用
        silentBox.setEnabled(false);
        silentBox.setAlpha(0.45f);
        __jinHost.silentOpenChildBox = silentBox;
        lspBody.addView(silentBox);
        // 与另外两个开关一致：只有 root 通道能写系统配置
        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                silentBox.setEnabled(root);
                silentBox.setAlpha(root ? 1f : 0.45f);
                if (!root) {
                    __jinHost.okSetValue(silentBox, false, null);
                }
            });
        });
    }



    private void autoOpt707_1(final Object[] __autoOut_autoOpt707_1) {
        // 静默打开置灰图标：真正取消暂停，静默打开；回后台也不再自动暂停
        final boolean silentInit = LspFreezePrefs.silentOpenEnabled(__jinHost);
        final LinearLayout silentBox = __jinHost.okRow(R.drawable.ic_action_run,
                "静默打开置灰图标", "点置灰图标直接取消暂停并打开，回后台不再自动暂停",
                silentInit ? "已开启" : "已关闭",
                silentInit ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    boolean to = !LspFreezePrefs.silentOpenEnabled(__jinHost);
                    Runnable apply = () -> {
                        LspFreezePrefs.setSilentOpenEnabled(__jinHost, to);
                        FreezeSync.syncAsync(__jinHost);
                        __jinHost.okSetValue(v, to, null);
                    };
                    if (to) {
                        __jinHost.showEnableHint("lsp_silent", __jinHost.lspSettingsController.lspSilentHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        __autoOut_autoOpt707_1[0] = silentBox;
    }



    private void autoOpt687_4(final Object[] __autoOut_autoOpt687_4) {
        // 分组过滤：样式与划卡冻结的「按分组执行」行一致，放在延时滑块上面
        LinearLayout tagRow = __jinHost.createHorizontalBox();
        tagRow.setGravity(Gravity.CENTER_VERTICAL);

        View tagDot = new View(__jinHost);
        android.graphics.drawable.GradientDrawable tagDotBg =
                new android.graphics.drawable.GradientDrawable();
        tagDotBg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        tagDotBg.setColor(__jinHost.getColor(R.color.accent_surface_stroke));
        tagDot.setBackground(tagDotBg);
        LinearLayout.LayoutParams tagDotLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 6), Ui.dp(__jinHost, 6));
        tagDotLp.rightMargin = Ui.dp(__jinHost, 10);
        tagRow.addView(tagDot, tagDotLp);

        LinearLayout tagContent = __jinHost.createHorizontalBox();
        tagContent.setGravity(Gravity.CENTER_VERTICAL);
        __autoOut_autoOpt687_4[0] = tagRow;
        __autoOut_autoOpt687_4[1] = tagContent;
    }



    private void autoOpt729_4(final LinearLayout tagContent, final LinearLayout tagRow, final TextView tagSummary) {
        tagSummary.setSingleLine(true);
        tagSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tagSummaryLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tagSummaryLp.leftMargin = Ui.dp(__jinHost, 10);
        tagContent.addView(tagSummary, tagSummaryLp);

        TextView tagChevron = new TextView(__jinHost);
        tagChevron.setText("›");
        tagChevron.setTextSize(14);
        tagChevron.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        tagChevron.setPadding(Ui.dp(__jinHost, 8), 0, 0, 0);
        tagContent.addView(tagChevron);

        tagRow.addView(tagContent, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }



    private void autoOpt721_4(final LinearLayout child, final View dot, final Object[] __autoOut_autoOpt721_4) {
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 6), Ui.dp(__jinHost, 6));
        dotLp.rightMargin = Ui.dp(__jinHost, 10);
        child.addView(dot, dotLp);

        LinearLayout content = __jinHost.createHorizontalBox();
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setMinimumHeight(Ui.dp(__jinHost, 40));

        TextView label = new TextView(__jinHost);
        label.setText("划卡按分组执行");
        label.setTextSize(11);
        label.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        content.addView(label);

        TextView summary = __jinHost.createSecondaryTextLabel();
        __autoOut_autoOpt721_4[0] = content;
        __autoOut_autoOpt721_4[1] = summary;
    }



    private void autoOpt679_3(final LinearLayout child, final LinearLayout content, final TextView summary) {
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams summaryLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        summaryLp.leftMargin = Ui.dp(__jinHost, 10);
        content.addView(summary, summaryLp);

        TextView chevron = new TextView(__jinHost);
        chevron.setText("›");
        chevron.setTextSize(14);
        chevron.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        chevron.setPadding(Ui.dp(__jinHost, 8), 0, 0, 0);
        content.addView(chevron);

        child.addView(content, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }



    /** 创建设置页「桌面始终显示冻结应用」开关行并按 root 授权刷新可用态。 */
    void addLauncherShowRow(LinearLayout lspBody) {
        // 桌面始终显示冻结应用：关闭后，冻结中的列表应用从桌面查询里滤掉（LSPosed hook 桌面，不动应用状态）
        final boolean launcherShowInit = LspFreezePrefs.launcherShowEnabled(__jinHost);
        LinearLayout launcherShowChild = __jinHost.createVerticalBox();
        launcherShowChild.setTag("ok_raw");
        launcherShowChild.setPadding(Ui.dp(__jinHost, 42), 0, 0, Ui.dp(__jinHost, 4));
        TextView tagSummary = __jinHost.createSecondaryTextLabel();
        tagSummary.setText(TagSelectionSummary.launcherShow(__jinHost));
        launcherShowChild.addView(__jinHost.tagRowView(tagSummary, __jinHost.TAG_MODE_LAUNCHER),
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        launcherShowChild.setVisibility(launcherShowInit ? View.VISIBLE : View.GONE);
        final LinearLayout launcherShowBox = __jinHost.okRow(R.drawable.ic_action_home,
                "桌面始终显示冻结应用",
                "冻结后图标不会消失，可直接在桌面打开（重启后消失，再打开应用即可）",
                launcherShowInit ? "已开启" : "已关闭",
                launcherShowInit ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    boolean to = !LspFreezePrefs.launcherShowEnabled(__jinHost);
                    Runnable apply = () -> {
                        LspFreezePrefs.setLauncherShowEnabled(__jinHost, to);
                        FreezeSync.syncAsync(__jinHost);
                        __jinHost.okSetValue(v, to ? "已开启" : "已关闭", null);
                        launcherShowChild.setVisibility(to ? View.VISIBLE : View.GONE);
                    };
                    if (to) {
                        __jinHost.showEnableHint("lsp_launcher_show", __jinHost.lspSettingsController.lspLauncherShowHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        // 与另外几个开关一致：只有 root 通道能写系统配置，没授权前整行禁用
        launcherShowBox.setEnabled(false);
        launcherShowBox.setAlpha(0.45f);
        FreezeListActivity.setEnabledDeep(launcherShowChild, false);
        lspBody.addView(launcherShowBox);
        lspBody.addView(launcherShowChild);
        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                launcherShowBox.setEnabled(root);
                launcherShowBox.setAlpha(root ? 1f : 0.45f);
                FreezeListActivity.setEnabledDeep(launcherShowChild, root);
                if (!root) {
                    __jinHost.okSetValue(launcherShowBox, false, null);
                }
            });
        });
    }



/** 创建设置页「网页免解与无感跳转」开关行与自动回冻滑块并刷新授权可用态。 */
    LinearLayout addAutoJumpRows(LinearLayout lspBody) {
        // 网页免解与无感跳转：合并原「网页免解链启动」「无感跳转」「快捷方式免解打开」。
        // 底层仍同时写入 link_thaw / jump_thaw / shortcut_thaw，兼容旧配置与 Xposed 读取。
        final boolean autoJumpInit = LspFreezePrefs.linkThawEnabled(__jinHost)
                || LspFreezePrefs.jumpThawEnabled(__jinHost)
                || LspFreezePrefs.shortcutThawEnabled(__jinHost);
        final int autoJumpRefreezeInit = LspFreezePrefs.linkThawEnabled(__jinHost)
                ? LspFreezePrefs.linkRefreezeSeconds(__jinHost)
                : (LspFreezePrefs.jumpThawEnabled(__jinHost)
                        ? LspFreezePrefs.jumpRefreezeSeconds(__jinHost)
                        : LspFreezePrefs.shortcutRefreezeSeconds(__jinHost));
        final LinearLayout autoJumpRefreezeRow = PrivilegeSliderRow.refreezeSliderRow(__jinHost, 
                autoJumpRefreezeInit,
                s -> {
                    LspFreezePrefs.setLinkRefreezeSeconds(__jinHost, s);
                    LspFreezePrefs.setJumpRefreezeSeconds(__jinHost, s);
                    LspFreezePrefs.setShortcutRefreezeSeconds(__jinHost, s);
                });
        autoJumpRefreezeRow.setVisibility(autoJumpInit ? View.VISIBLE : View.GONE);
        final LinearLayout autoJumpBox = __jinHost.okRow(R.drawable.ic_qp_link,
                "网页免解与无感跳转",
                "网页、口令、消息卡片、应用间跳转及凚创建的快捷方式/磁贴都能直接唤醒冻结应用，用毕退回后台自动回冻",
                autoJumpInit ? "已开启" : "已关闭",
                autoJumpInit ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    boolean to = !(LspFreezePrefs.linkThawEnabled(__jinHost)
                            || LspFreezePrefs.jumpThawEnabled(__jinHost)
                            || LspFreezePrefs.shortcutThawEnabled(__jinHost));
                    Runnable apply = () -> {
                        LspFreezePrefs.setLinkThawEnabled(__jinHost, to);
                        LspFreezePrefs.setJumpThawEnabled(__jinHost, to);
                        LspFreezePrefs.setShortcutThawEnabled(__jinHost, to);
                        FreezeSync.syncAsync(__jinHost);
                        __jinHost.okSetValue(v, to, null);
                        autoJumpRefreezeRow.setVisibility(to ? View.VISIBLE : View.GONE);
                    };
                    if (to) {
                        __jinHost.showEnableHint("lsp_auto_jump", __jinHost.lspSettingsController.lspAutoJumpHint(), apply, null);
                    } else {
                        apply.run();
                    }
                });
        autoJumpBox.setEnabled(false);
        autoJumpBox.setAlpha(0.45f);
        lspBody.addView(autoJumpBox);
        lspBody.addView(autoJumpRefreezeRow);
        JinApp.IO.execute(() -> {
            boolean root = SwipeFreeze.hasRoot();
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                autoJumpBox.setEnabled(root);
                autoJumpBox.setAlpha(root ? 1f : 0.45f);
                if (!root) {
                    __jinHost.okSetValue(autoJumpBox, false, null);
                    autoJumpRefreezeRow.setVisibility(View.GONE);
                }
            });
        });
        return autoJumpBox;
    }


    LspSectionBase buildLspSectionBase() {
        Object[] __autoOut_autoOpt737_4 = new Object[3];
        autoOpt737_4(__autoOut_autoOpt737_4);
        LinearLayout lspBody = (LinearLayout) __autoOut_autoOpt737_4[0];
        
        final View lspStatusDot = (View) __autoOut_autoOpt737_4[1];
        final TextView lspStatus = (TextView) __autoOut_autoOpt737_4[2];
        lspHiddenBody.setOrientation(LinearLayout.VERTICAL);
        lspHiddenBody.setVisibility(View.VISIBLE);
        lspBody.addView(lspHiddenBody);
        addSwipeFreezeSection(lspHiddenBody);
        addBgFreezeSection(lspHiddenBody);
        addLockFreezeSection(lspHiddenBody);
        if (lspModuleActivatedForUi()) {
            __jinHost.rootFastUiController.disableRootFastFeaturesForLsp();
        }
        __jinHost.privilegeSettingsController.normalizePrivilegeMutex();
        __jinHost.addTombLiteSection(lspBody);
        return new LspSectionBase(lspBody, lspStatusDot, lspStatus);
    }

    void showSwipeFreezePrompt() {
        // 与「白名单列表」完全同一套 AlertDialog：同样的宽度、动画、圆角卡片和底部按钮
        LinearLayout col = __jinHost.createVerticalBox();
        int side = Ui.dp(__jinHost, 16);
        col.setPadding(side, Ui.dp(__jinHost, 2), side, Ui.dp(__jinHost, 2));

        TextView message = new TextView(__jinHost);
        message.setText("开关已记录，但还没在 system_server 里跑起来。\n\n"
                + "1. 在 LSPosed 里启用凚（作用域已预置，不用手动勾选）；\n"
                + "2. 重启手机；\n"
                + "3. 重启后划卡压制才会生效。");
        message.setTextSize(13);
        message.setLineSpacing(Ui.dp(__jinHost, 2), 1f);
        message.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        message.setPadding(0, Ui.dp(__jinHost, 6), 0, Ui.dp(__jinHost, 6));
        col.addView(message);

        AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setTitle("划卡压制需激活 LSPosed 并重启")
                .setView(col)
                .setNegativeButton("知道了", null)
                .create();
        dialog.show();
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
    }


    void resetSectionRefs() {
        lspHiddenBody = null;
        lspSectionHead = null;
        lspSectionBody = null;
    }

    /** 「桌面图标模式」切换后刷新专属 LSPosed 各开关名称。 */
    void refreshChannelNames() {
        if (lspSwipeNameBox != null) {
            __jinHost.okSetTitle(lspSwipeNameBox, __jinHost.lspSettingsController.lspChannelName("划卡"));
        }
        if (lspLockNameBox != null) {
            __jinHost.okSetTitle(lspLockNameBox, __jinHost.lspSettingsController.lspChannelName("锁屏"));
        }
        if (lspBgNameBox != null) {
            __jinHost.okSetTitle(lspBgNameBox, __jinHost.lspSettingsController.lspChannelName("后台定时"));
        }
    }
}
