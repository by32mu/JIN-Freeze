package com.jin.freeze.ui;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;

/** 执行模式设置区：功能模式、当前方式、当前授权、当前界面、隐私模式，以及 LSPosed / RootFlash 定时任务入口。 */
final class ExecutionModeSectionController {
    private final FreezeListActivity __jinHost;

    ExecutionModeSectionController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    LinearLayout[] buildExecutionModeSection(boolean dhizukuCh) {
        // 执行模式：功能模式（原独立栏目，2026-12-09 并入）、当前方式、当前权限合成一栏。
        // 按当前权限显示：Root/Shizuku 冻结/暂停都能选；Dhizuku 只有暂停，
        // 值锁「暂停模式」、点击只提示，提示词不带冻结。
        final boolean execDhizuku = dhizukuCh;
        TextView spTitle = buildExecModeTitle();
        LinearLayout spBody = __jinHost.createVerticalBox();
        __jinHost.layoutFeatureModeEntry = buildFeatureModeEntry();
        spBody.addView(__jinHost.layoutFeatureModeEntry);
        // 当前方式 / 当前授权始终显示：即使暂时没有可用权限（例如重启后 Shizuku 未运行），
        // 也要能从「执行模式」里看到当前选择并切回 Root / 自动授权，不能把入口一起藏掉。
        __jinHost.layoutKeepIconEntry = buildKeepIconEntry(execDhizuku);
        spBody.addView(__jinHost.layoutKeepIconEntry);
        spBody.addView(buildExecAuthEntry());
        // 当前界面（2026-12-21 从个性设置「默认全屏/半屏列表」移来，改名「当前界面：半屏/全屏」）
        spBody.addView(buildCurrentUiEntry());
        __jinHost.buildPrivacyModeRow(spBody);
        // 按分组定时：与「功能模式 / 当前方式 / 当前权限」同一套 okRow 样式（图标+标题+副标题+
        // 右侧状态字+箭头）。Dhizuku / 无权限时整行不显示；通道判定在后台线程做。
        __jinHost.layoutPlanRow = __jinHost.privilegeSettingsController.makePlanTaskRow(false);
        __jinHost.planStateView = (TextView) FreezeListActivity.okFindByTag(__jinHost.layoutPlanRow, "ok_val");
        final LinearLayout layoutPlanRowLsp = __jinHost.privilegeSettingsController.makePlanTaskRow(true);
        LinearLayout spHead = __jinHost.collapsibleHead(spTitle, spBody, __jinHost.KEY_SETTINGS_SP_COLLAPSED,
                null, null,
                R.drawable.ic_exec_mode, null);
        __jinHost.okPermViews.add(spHead);
        __jinHost.okPermViews.add(spBody);
        return new LinearLayout[]{spBody, spHead, layoutPlanRowLsp};
    }

    private TextView buildExecModeTitle() {
        TextView spTitle = new TextView(__jinHost);
        spTitle.setText("执行模式");
        spTitle.setTextSize(12);
        spTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        spTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));
        return spTitle;
    }

    private LinearLayout buildFeatureModeEntry() {
        // 功能模式：极客 / 普通，点行弹圆圈单选
        LinearLayout row = __jinHost.okRow(R.drawable.ic_feature_mode, "功能模式", null,
                __jinHost.okValue(__jinHost.geekMode ? "极客模式" : "普通模式"), null,
                v -> __jinHost.showFeatureModeDialog());
        __jinHost.okRowSmallTitle(row);
        __jinHost.okKeepArrow(row);
        __jinHost.okRowSpacing98Arrow(row);
        return row;
    }

    private LinearLayout buildKeepIconEntry(boolean execDhizuku) {
        return __jinHost.appearanceController.buildKeepIconEntry(execDhizuku);
    }

    private LinearLayout buildExecAuthEntry() {
        final LinearLayout[] execAuthRow = new LinearLayout[1];
        execAuthRow[0] = __jinHost.okRow(R.drawable.ic_shell, "当前授权", null,
                __jinHost.okValue(__jinHost.execAuthValue()), null, v -> __jinHost.privilegeSettingsController.showAuthModePicker(() -> {
                    __jinHost.okSetValue(execAuthRow[0], __jinHost.execAuthValue());
                    if (__jinHost.privTitleRefresh != null) {
                        __jinHost.privTitleRefresh.run();
                    }
                }));
        __jinHost.okRowSmallTitle(execAuthRow[0]);
        __jinHost.okKeepArrow(execAuthRow[0]);
        __jinHost.okRowSpacing98Arrow(execAuthRow[0]);
        return execAuthRow[0];
    }

    private LinearLayout buildCurrentUiEntry() {
        // 点进去单选（半屏 / 全屏），选另一形态才切换；switchForm 内部照旧把 fullscreen_open
        // 写成目标形态并原位重建。
        final LinearLayout curUiEntry = __jinHost.okRow(R.drawable.ic_qp_full, "当前界面", null,
                __jinHost.okValue(__jinHost.panelMode ? "半屏" : "全屏"), null, null);
        curUiEntry.setOnClickListener(v -> __jinHost.showRadioChoiceDialog("当前界面",
                new String[]{"半屏", "全屏"},
                new String[]{"悬浮半屏窗口，随用随收", "全屏展开列表界面"},
                __jinHost.panelMode ? 0 : 1, (d, which) -> {
                    d.dismiss();
                    boolean toFull = which == 1;
                    if (toFull == !__jinHost.panelMode) {
                        return; // 选的就是当前形态
                    }
                    __jinHost.okSetValue(curUiEntry, toFull ? "全屏" : "半屏", null);
                    __jinHost.switchForm(toFull);
                }));
        __jinHost.okRowSmallTitle(curUiEntry);
        __jinHost.okKeepArrow(curUiEntry);
        __jinHost.okRowSpacing98Arrow(curUiEntry);
        return curUiEntry;
    }
}
