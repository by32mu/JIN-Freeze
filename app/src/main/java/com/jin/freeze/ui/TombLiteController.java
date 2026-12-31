package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.SwipeFreezeTags;

import com.jin.freeze.xposed.runtime.JinHookConfig;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.lsp.tomb.TombCapability;

import java.util.Set;

/** LSPosed 专属「即停Lite（Beta）」的设置入口、模式选择与状态。 */
final class TombLiteController {
    private final FreezeListActivity __jinHost;

    /** 当前即停方式（空=关闭），由 loadRuntimeFlags 写入。 */
    String modeLabel = "";
    LinearLayout entryRow;
    LinearLayout tagChild;
    LinearLayout exemptRow;
    LinearLayout systemRow;
    TextView systemSummaryView;
    TextView exemptSummaryView;
    TextView shizukuExemptSummaryView;
    TextView shizukuSystemSummaryView;
    TextView rootFastExemptSummaryView;
    TextView rootFastSystemSummaryView;
    /** 即停(Shizuku) 列表标识候选快照，随设置页重绘刷新。 */
    Set<String> shizukuInstantTargets;
    /** 即停(RootFlash) 列表标识候选快照，随设置页重绘刷新。 */
    Set<String> rootFlashInstantTargets;
    boolean warnShown;
    boolean thawAlertShown;
    android.app.AlertDialog exemptManagerDialog;
    boolean exemptFromQuickPanel;
    Runnable exemptManagerRefresh;
    boolean summaryRefreshing;
    android.widget.ScrollView managerScroll;
    Set<String> exemptSnap;
    Set<String> tagSnap;

    TombLiteController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void loadMode() {
        modeLabel = TombConfig.tombMode(__jinHost);
    }

    /**
     * 专属LSPosed 里的「即停Lite」：给列表里尚未冻结的应用选择进程级冻结方式。
     * 只影响后台/划卡这类自动冻结，底部冻结与一键冻结仍走原来的强冻结。
     */
    void addTombLiteSection(LinearLayout box) {
        Object[] out = new Object[2];
        buildEntryRow(out);
        final LinearLayout row = (LinearLayout) out[0];
        final LinearLayout tagChild = (LinearLayout) out[1];

        // 「不执行即停的应用」：即使命中名单与分组，也不做即停冻结；样式与上面的分组子行一致
        TextView exemptSummary = __jinHost.createSecondaryTextLabel();
        exemptSummary.setSingleLine(true);
        exemptSummary.setEllipsize(TextUtils.TruncateAt.END);
        exemptSummary.setText(tombExemptSummary());
        final LinearLayout exemptRow = tombSubRowView("不执行即停的应用",
                exemptSummary, () -> __jinHost.tombManagerController.showTombExemptManager());
        exemptRow.setTag("ok_raw");
        exemptRow.setPadding(Ui.dp(__jinHost, 42), 0, 0, 0);
        exemptSummaryView = exemptSummary;
        this.exemptRow = exemptRow;

        // 「执行即停的系统应用」：系统应用默认不即停，这里勾选后才走即停
        TextView systemSummary = __jinHost.createSecondaryTextLabel();
        systemSummary.setSingleLine(true);
        systemSummary.setEllipsize(TextUtils.TruncateAt.END);
        finishSection(box, exemptRow, row, systemSummary, tagChild);
    }

    private void finishSection(LinearLayout box, LinearLayout exemptRow, LinearLayout row,
                               TextView systemSummary, LinearLayout tagChild) {
        systemSummary.setText(tombSystemSummary());
        final LinearLayout systemRow = tombSubRowView("执行即停的系统应用",
                systemSummary, () -> __jinHost.tombManagerController.showTombSystemDialog());
        systemRow.setTag("ok_raw");
        systemRow.setPadding(Ui.dp(__jinHost, 42), 0, 0, 0);
        systemSummaryView = systemSummary;
        this.systemRow = systemRow;

        box.addView(row);
        box.addView(tagChild);
        box.addView(exemptRow);
        box.addView(systemRow);
        updateChildrenVisibility();

        probeRoot(row);
    }

    /** 即停关闭时，与「按分组执行」一起隐藏「不执行即停」子行，两者显隐保持一致。 */
    void updateChildrenVisibility() {
        boolean show = modeLabel != null && !modeLabel.isEmpty();
        if (tagChild != null) {
            tagChild.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (exemptRow != null) {
            exemptRow.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (systemRow != null) {
            systemRow.setVisibility(show ? View.VISIBLE : View.GONE);
        }
    }

    /** 即停Lite 右侧状态文案：已开启 / 已关闭；具体方式在弹窗和列表标识里显示。 */
    String tombLiteValue() {
        return modeLabel == null || modeLabel.isEmpty() ? "已关闭" : "已开启";
    }

    /** 即停Lite 的分组勾选摘要：不计「系统应用」（即停对它不生效，选择里已隐藏）。 */
    String tombTagSummaryText() {
        Set<String> selected = TombConfig.tombSelectedTags(__jinHost);
        int total = 0;
        int on = 0;
        for (SwipeFreeze.Tag tag : SwipeFreezeTags.allTags(__jinHost)) {
            if (FreezeListActivity.TAB_SYSTEM.equals(tag.id)) {
                continue;
            }
            total++;
            if (selected == null || selected.contains(tag.id)) {
                on++;
            }
        }
        return total == 0 ? "0/0" : on + "/" + total;
    }

    /** 「不执行即停的应用」摘要。 */
    String tombExemptSummary() {
        int count = TombConfig.tombExemptKeys(__jinHost).size();
        return count == 0 ? "未设置" : count + " 个";
    }

    String tombSystemSummary() {
        int count = TombConfig.tombSystemKeys(__jinHost).size();
        return count == 0 ? "未选择" : count + " 个";
    }

    /** 当前模式对应的即停名单：false=不执行即停，true=执行即停的系统应用。 */
    Set<String> tombSetKeys(boolean systemMode) {
        return systemMode ? TombConfig.tombSystemKeys(__jinHost)
                : TombConfig.tombExemptKeys(__jinHost);
    }

    void setTombSetKeys(boolean systemMode, Set<String> keys) {
        if (systemMode) {
            TombConfig.setTombSystemKeys(__jinHost, keys);
        } else {
            TombConfig.setTombExemptKeys(__jinHost, keys);
        }
    }

    void refreshTombSetSummary(boolean systemMode) {
        TextView view = systemMode ? systemSummaryView : exemptSummaryView;
        String text = systemMode ? tombSystemSummary() : tombExemptSummary();
        if (view != null) {
            view.setText(text);
        }
        TextView sv = systemMode ? shizukuSystemSummaryView : shizukuExemptSummaryView;
        if (sv != null) {
            sv.setText(systemMode ? tombSystemSummary() : tombExemptSummary());
        }
        TextView rv = systemMode ? rootFastSystemSummaryView : rootFastExemptSummaryView;
        if (rv != null) {
            rv.setText(systemMode ? tombSystemSummary() : tombExemptSummary());
        }
    }

    void setShizukuSummaryViews(TextView exempt, TextView system) {
        shizukuExemptSummaryView = exempt;
        shizukuSystemSummaryView = system;
    }

    void setRootFastSummaryViews(TextView exempt, TextView system) {
        rootFastExemptSummaryView = exempt;
        rootFastSystemSummaryView = system;
    }

    /** RootFlash 开启即停时清掉 LSPosed 即停Lite，保证 LSPosed → RootFlash → Shizuku 的优先级不打架。 */
    void clearTombModeForRootFlash() {
        if (TombConfig.tombMode(__jinHost).isEmpty()) {
            return;
        }
        TombConfig.setTombMode(__jinHost, "");
        modeLabel = "";
        if (entryRow != null) {
            __jinHost.okSetValue(entryRow, tombLiteValue(), null);
        }
        updateChildrenVisibility();
    }

    /** 即停子行（不执行即停 / 执行即停的系统应用）：同款圆点、字号、箭头。 */
    LinearLayout tombSubRowView(String title, final TextView summary,
                                        final Runnable onClick) {
        LinearLayout row = __jinHost.createHorizontalBox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(__jinHost, 40));

        View dot = new View(__jinHost);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(__jinHost.getColor(R.color.accent_surface_stroke));
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 6), Ui.dp(__jinHost, 6));
        dotLp.rightMargin = Ui.dp(__jinHost, 10);
        row.addView(dot, dotLp);

        LinearLayout content = __jinHost.createHorizontalBox();
        content.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = new TextView(__jinHost);
        label.setText(title);
        label.setTextSize(11);
        label.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        content.addView(label);
        LinearLayout.LayoutParams summaryLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        summaryLp.leftMargin = Ui.dp(__jinHost, 10);
        content.addView(summary, summaryLp);
        TextView chevron = new TextView(__jinHost);
        chevron.setText("›");
        chevron.setTextSize(14);
        chevron.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        chevron.setPadding(Ui.dp(__jinHost, 8), 0, 0, 0);
        content.addView(chevron);
        row.addView(content, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> onClick.run());
        return row;
    }

    private void buildEntryRow(Object[] out) {
        final LinearLayout row = __jinHost.okRow(R.drawable.ic_qp_lsposed_official,
                "即停(LSPosed)", "未冻结的应用按所选方式冻结，保留进程与桌面图标",
                tombLiteValue(), modeLabel.isEmpty() ? null : Ui.color(__jinHost, R.color.blue),
                v -> {
                    LinearLayout r = (LinearLayout) v;
                    if (modeLabel.isEmpty()) {
                        __jinHost.showEnableHint("lsp_instant", lspInstantHint(),
                                () -> showTombLiteDialog(r), null);
                    } else {
                        showTombLiteDialog(r);
                    }
                });
        this.entryRow = row;
        // 和这组其它开关一致：只有 root 通道能写系统配置
        row.setEnabled(false);
        row.setAlpha(0.45f);

        // 「按分组执行」子行：与划卡/锁屏/后台同一套分组勾选，启用即停后才出现
        TextView tagSummary = __jinHost.createSecondaryTextLabel();
        tagSummary.setSingleLine(true);
        tagSummary.setEllipsize(TextUtils.TruncateAt.END);
        tagSummary.setText(tombTagSummaryText());
        final LinearLayout tagChild = __jinHost.tagRowView(tagSummary, FreezeListActivity.TAG_MODE_TOMB);
        tagChild.setTag("ok_raw");
        tagChild.setPadding(Ui.dp(__jinHost, 42), 0, 0, 0);
        this.tagChild = tagChild;
        out[0] = row;
        out[1] = tagChild;
    }

    private void probeRoot(final LinearLayout row) {
        JinApp.IO.execute(() -> {
            boolean root = com.jin.freeze.core.PrivShell.mode(true)
                    == com.jin.freeze.core.PrivShell.Mode.ROOT;
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                if (root) {
                    row.setEnabled(true);
                    row.setAlpha(1f);
                    updateChildrenVisibility();
                    return;
                }
                // root 探测超时（例如重启后 root 授权弹窗还没点）只临时置灰入口，
                // 不能把用户已经选好的即停方式清空；否则重启后一打开凚就会把即停悄悄关掉。
                row.setEnabled(false);
                row.setAlpha(0.45f);
            });
        });
    }

    /** 即停(LSPosed) 未开启时，点击入口先弹出的说明确认正文。 */
    String lspInstantHint() {
        return "「即停(LSPosed)」\n"
                + "·作用：列表内解冻且处于后台的应用冻结；且被即停的应用再次进入不会被重载；\n"
                + "·只对列表应用生效，名单外的应用和已冻结应用不处理；\n"
                + "·提示：列表会显示当前即停方式标识（V1/V2/Kill/API），标识该应用处于即停状态；";
    }

    /** 即停Lite 选择弹窗：先异步探测本机能力，再弹单选；不可用的方式禁选并显示原因。 */
    void showTombLiteDialog(LinearLayout row) {
        final String[] modes = {"", "v1", "v2", "kill", "api"};
        __jinHost.toast("正在检测本机即停能力…");
        JinApp.IO.execute(() -> {
            TombCapability.Report rep = TombCapability.probe(__jinHost, true);
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                showTombLiteDialogWith(row, modes, rep);
            });
        });
    }

    private void showTombLiteDialogWith(LinearLayout row, String[] modes, TombCapability.Report rep) {
        String[] labels = {"不启用", "v1（cgroup v1）", "V2",
                "Kill", "API"};
        String[] subs = {
                "不对列表里未冻结的应用做即停处理",
                rep.v1Ok ? "只冻结主进程，不处理子进程" : tombModeUnavailableText(rep, "v1"),
                rep.v2Ok ? "兼容性和效果好，首选" : tombModeUnavailableText(rep, "v2"),
                rep.killOk ? "运存临近阈值会全解冻" : tombModeUnavailableText(rep, "kill"),
                rep.apiOk ? "开发者选项里暂停执行已缓存" : tombModeUnavailableText(rep, "api")};
        // 2026-12-08 用户要求去掉「本机推荐：V2(cgroup v2 进程冻结)」提示，
        // 各方式分组也不再带「· 推荐」后缀。
        int current = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(modeLabel)) {
                current = i;
                break;
            }
        }
        StringBuilder message = new StringBuilder(
                "对列表内解冻且处于后台的应用冻结；\n"
                        + "且被即停的应用再次进入不会被重载；\n"
                        + "手动冻结、一键冻结仍按原方式执行。");
        if (!rep.hookLoaded) {
            message.append("\nLSPosed 模块未加载到系统框架，四种方式暂不可用；")
                    .append("请在 LSPosed 勾选「系统框架」并重启手机。");
        } else if (rep.suggestionMode == null && firstAvailableTombMode(rep) == null) {
            message.append("\n本机暂不支持任何即停方式。");
        }
        showModeChoiceDialog(current, labels, message, modes, rep, row, subs);
    }

    /** 不可用方式的副标题：优先用最近一次真实失败原因，其次按能力探测给通用说明。 */
    private String tombModeUnavailableText(TombCapability.Report rep, String mode) {
        String[] last = rep.results.get(mode);
        if (last != null && !"true".equals(last[0])) {
            return "本机不可用：" + TombCapability.reasonText(last[1]);
        }
        switch (mode) {
            case "v2":
                return "本机不可用：cgroup.freeze 不存在或不可写";
            case "v1":
                return "本机不可用：没有可用的 cgroup v1 freezer";
            case "api":
                return "本机不可用：系统冻结接口不存在";
            default:
                return "本机不可用";
        }
    }

    /** 本机首选方式：按 v2 → v1 → kill → api 的顺序取第一个可用的。 */
    private String firstAvailableTombMode(TombCapability.Report rep) {
        if (rep.v2Ok) {
            return "v2";
        }
        if (rep.v1Ok) {
            return "v1";
        }
        if (rep.killOk) {
            return "kill";
        }
        return rep.apiOk ? "api" : null;
    }

    /** 进入凚时检查即停Lite：选中的方式在本机不可用就提示原因，并给出可一键切换的推荐方式。 */
    void maybeWarnTombLite() {
        if (__jinHost.panelMode || warnShown || TombConfig.tombMode(__jinHost).isEmpty()) {
            return;
        }
        warnShown = true;
        JinApp.IO.execute(() -> {
            TombCapability.Report rep = TombCapability.probe(__jinHost, true);
            if (rep.available) {
                return;
            }
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                showTombUnavailableCard(rep);
            });
        });
    }

    private void showModeChoiceDialog(final int current, final String[] labels,
                                      final StringBuilder message, final String[] modes,
                                      final TombCapability.Report rep, final LinearLayout row,
                                      final String[] subs) {
        if (rep.available && !rep.lastFailure.isEmpty()) {
            message.append("\n最近一次冻结失败：")
                    .append(TombCapability.reasonText(rep.lastFailure)).append("（可重试）");
        }
        boolean[] enabled = {true, rep.v1Ok, rep.v2Ok, rep.killOk, rep.apiOk};
        __jinHost.showRadioChoiceDialog("即停(LSPosed)", message.toString(), labels, subs,
                current, enabled, true, (dialog, which) -> {
                    String mode = modes[which];
                    TombConfig.setTombMode(__jinHost, mode);
                    FreezeSync.syncAsync(__jinHost);
                    modeLabel = mode;
                    __jinHost.okSetValue(row, tombLiteValue(),
                            mode.isEmpty() ? null : Ui.color(__jinHost, R.color.blue));
                    updateChildrenVisibility();
                    __jinHost.rebindCells();
                });
    }

    private void showTombUnavailableCard(final TombCapability.Report rep) {
        StringBuilder desc = new StringBuilder();
        desc.append("当前方式：").append(rep.mode.toUpperCase(java.util.Locale.ROOT)).append('\n');
        desc.append("原因：").append(rep.reasonText);
        if ("hook_missing".equals(rep.reason)) {
            desc.append("\n\n在 LSPosed 里勾选凚的作用域「系统框架」并重启手机，模块才会接管冻结。");
        } else if (rep.suggestionMode != null) {
            desc.append("\n\n建议：改用 ")
                    .append(rep.suggestionMode.toUpperCase(java.util.Locale.ROOT))
                    .append("（").append(rep.suggestionText).append("）。");
        } else {
            desc.append("\n\n本机可能不支持即停(LSPosed)，可先关闭该功能。");
        }
        String[] labels;
        Runnable[] actions;
        if (rep.suggestionMode != null) {
            labels = new String[]{"换成 " + rep.suggestionMode.toUpperCase(java.util.Locale.ROOT), "暂不"};
            actions = new Runnable[]{() -> {
                String mode = rep.suggestionMode;
                TombConfig.setTombMode(__jinHost, mode);
                FreezeSync.syncAsync(__jinHost);
                modeLabel = mode;
                updateChildrenVisibility();
                __jinHost.toast("已改用 " + mode.toUpperCase(java.util.Locale.ROOT));
            }, null};
        } else {
            labels = new String[]{"知道了"};
            actions = new Runnable[]{null};
        }
        __jinHost.compactCard("即停(LSPosed) 当前方式不可用", desc.toString(), null, labels, actions);
    }

    /** 名单命中判断：兼容实例键（pkg@用户）、纯包名与 Item 自带键三种历史写法。 */
    private static boolean keyInSet(Set<String> set, FreezeListActivity.Item it) {
        String pkg = com.jin.freeze.core.AppKey.packagePart(it.pkg);
        return set.contains(com.jin.freeze.core.AppKey.instanceKey(pkg, it.userId))
                || set.contains(pkg) || set.contains(it.pkg);
    }

    /** 当前应用是否已在「不执行即停」名单里（兼容实例键与纯包名两种历史写法）。 */
    boolean isTombExempt(FreezeListActivity.Item it) {
        Set<String> set = TombConfig.tombExemptKeys(__jinHost);
        return keyInSet(set, it);
    }

    /** 绑定格子时的快速判断：复用 render 时的快照，滚动时不再反复读偏好。 */
    boolean isTombExemptCached(FreezeListActivity.Item it) {
        Set<String> set = exemptSnap;
        if (set == null) {
            return isTombExempt(it);
        }
        return keyInSet(set, it);
    }

    /**
     * 当前应用是否命中「即停按分组执行」的勾选分组。
     * 与模块 JinHookConfig.tombTarget → passesTags 同口径：集合来自 SwipeFreeze.packagesForTags，
     * null（从未改过）内部按全选展开；一个都不勾时集合为空，全部不命中，与执行层「一个都不勾不即停」一致。
     * 绑定格子时复用 render 快照；快照尚未生成时即时算一次。
     */
    boolean isTombTagHitCached(FreezeListActivity.Item it) {
        Set<String> set = tagSnap;
        if (set == null) {
            set = SwipeFreezeTags.packagesForTags(__jinHost,
                    TombConfig.tombSelectedTags(__jinHost));
        }
        return keyInSet(set, it);
    }

    void bindCellTombBadge(FreezeListActivity.Cell cell, FreezeListActivity.Item it, boolean white) {
        if (cell.tombBadge != null) {
            // 即停Lite 标识只给「名单里、命中即停分组、还没被强冻结且不在豁免名单」的应用看。
            // 分组口径与模块 tombTarget 一致：没勾分组的应用实际不会即停，也不该挂 v2 标识。
            boolean eligible = !it.frozen && !it.hidden && !white
                    && !__jinHost.getPackageName().equals(it.pkg);
            boolean showTomb = modeLabel != null && !modeLabel.isEmpty()
                    && eligible && !isTombExemptCached(it) && isTombTagHitCached(it);
            if (showTomb) {
                cell.tombBadge.setText(modeLabel);
                cell.tombBadge.setVisibility(View.VISIBLE);
                return;
            }
            // 即停(RootFlash) / 即停(Shizuku)：与即停Lite同槽位、同字号；LSPosed 已接管时不重复显示。
            Set<String> rootInstant = rootFlashInstantTargets;
            boolean showRootInstant = it.userId == 0 && eligible && rootInstant != null
                    && keyInSet(rootInstant, it);
            if (showRootInstant) {
                cell.tombBadge.setText("R");
                cell.tombBadge.setVisibility(View.VISIBLE);
                return;
            }
            Set<String> instant = shizukuInstantTargets;
            boolean showInstant = it.userId == 0 && eligible && instant != null
                    && keyInSet(instant, it);
            if (showInstant) {
                cell.tombBadge.setText("S");
                cell.tombBadge.setVisibility(View.VISIBLE);
            } else {
                cell.tombBadge.setVisibility(View.GONE);
            }
        }
    }
}