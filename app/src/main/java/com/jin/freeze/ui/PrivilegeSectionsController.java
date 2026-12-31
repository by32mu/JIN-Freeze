package com.jin.freeze.ui;

import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.UninstallManager;

import com.jin.freeze.core.AuthMode;

import android.view.ViewGroup;

import com.jin.freeze.core.shizuku.ShizukuGate;

import com.jin.freeze.R;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** RootFlash 与 LSPosed 特权设置区的组装入口。 */
final class PrivilegeSectionsController {
    private final FreezeListActivity __jinHost;

    PrivilegeSectionsController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    LinearLayout buildRootLspSettingsSections(final LinearLayout box) {
        RootFastSection rootFast = __jinHost.rootFastUiController.buildRootFastSection();
        __jinHost.rootFastUiController.rootFastSectionHead = rootFast.head;
        __jinHost.rootFastUiController.rootFastSectionBody = rootFast.body;
        LspSectionBase lsp = __jinHost.lspUiController.buildLspSectionBase();
        LinearLayout lspBody = lsp.body;
        final View lspStatusDot = lsp.statusDot;
        final TextView lspStatus = lsp.status;
        __jinHost.lspUiController.addLauncherShowRow(lspBody);
        __jinHost.lspUiController.addSilentOpenRow(lspBody);
        __jinHost.lspUiController.addBlockFrozenNotifyRow(lspBody);
        final LinearLayout autoJumpBox = __jinHost.lspUiController.addAutoJumpRows(lspBody);
        __jinHost.lspUiController.refreshLspStatusAsync(lspStatusDot, lspStatus);
        return autoJumpBox;
    }

    void addShizukuPrivilegeSectionIfAvailable(boolean dhizukuCh) {
        ShizukuSections.addIfAvailable(__jinHost, dhizukuCh);
    }

    void mountPrivilegeSettings(LinearLayout box, boolean dhizukuCh, LinearLayout autoJumpBox,
            LinearLayout layoutPlanRowLsp, LinearLayout relayToggleRowLsp,
            LinearLayout relayToggleDelayRowLsp, LinearLayout refreezeUpdateRowRf,
            LinearLayout refreezeUpdateRowLsp, LinearLayout refreezeUpdateRowSz) {
        // 隐藏应用列表：极客与普通模式都保留（普通模式也要能隐藏 / 取消隐藏）
            // 没有隐藏应用时整组隐藏
            if (!__jinHost.hiddenListKeys().isEmpty()) {
            // 隐藏应用列表：与列表白名单同一个样式，只留一行入口（点进去管理已隐藏的应用）
            TextView hlTitle = new TextView(__jinHost);
            hlTitle.setText("隐藏应用列表");
            hlTitle.setTextSize(12);
            hlTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
            hlTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));
            LinearLayout hlBody = __jinHost.createVerticalBox();
            // 隐藏标识位置：与白名单「盾牌标识位置」同一行样式，放左下角或右下角
            __jinHost.layoutHiddenPosEntry = __jinHost.okRow(R.drawable.ic_hidden_badge, "隐藏标识位置",
                    "隐藏角标放左下角或右下角", __jinHost.okValue(__jinHost.hiddenBadgePosText()), null,
                    v -> __jinHost.showHiddenBadgePosDialog());
            __jinHost.okRowSmallTitle(__jinHost.layoutHiddenPosEntry);
            __jinHost.okKeepArrow(__jinHost.layoutHiddenPosEntry);
            hlBody.addView(__jinHost.layoutHiddenPosEntry);
            __jinHost.layoutHiddenListEntry = __jinHost.okRow(R.drawable.ic_qp_eye_hidden, "隐藏应用",
                    "已隐藏的应用可以在这里取消隐藏", __jinHost.hiddenListKeys().size() + " 个", null,
                    v -> __jinHost.openHiddenListWithHint());
            __jinHost.okRowSmallTitle(__jinHost.layoutHiddenListEntry);
            __jinHost.okKeepArrow(__jinHost.layoutHiddenListEntry);
            hlBody.addView(__jinHost.layoutHiddenListEntry);
            LinearLayout hlHead = __jinHost.collapsibleHead(hlTitle, hlBody, __jinHost.KEY_SETTINGS_HL_COLLAPSED,
                    null, null,
                    R.drawable.ic_qp_eye_hidden, null);
            box.addView(hlHead);
            box.addView(hlBody);
            __jinHost.okPermViews.add(hlHead);
            __jinHost.okPermViews.add(hlBody);
            }
            // 正在运行列表：整行点开半屏面板，不折叠。
            // Root / Shizuku 都能读数，Dhizuku 无 shell 才不显示入口；
            // 2026-12-09 用户口径：属于极客模式，普通模式整条不出现
            if (__jinHost.geekMode && __jinHost.procStatsAvailable()) {
                LinearLayout runningEntry = __jinHost.okRow(R.drawable.ic_running, "正在运行列表",
                        null, null, null,
                        v -> __jinHost.openPanelPage(RunningAppsActivity.class));
                __jinHost.okKeepArrow(runningEntry);
                box.addView(runningEntry);
                __jinHost.okPermViews.add(runningEntry);
            }
            // 临时卸载恢复：排在「正在运行列表」下面；标题行，无副标题、无数量
            // 普通模式不显示；没有可恢复应用时也不显示入口
            if (__jinHost.geekMode
                    && !UninstallManager.listRestorable(__jinHost).isEmpty()) {
                LinearLayout restoreEntry = __jinHost.okRow(R.drawable.ic_action_delete, "临时卸载恢复",
                        null, null, null,
                        v -> __jinHost.openPanelPage(UninstallRestoreActivity.class));
                __jinHost.okKeepArrow(restoreEntry);
                box.addView(restoreEntry);
                __jinHost.okPermViews.add(restoreEntry);
            }
            // 快捷方式管理：点这一行就地展开「创建快捷方式列表」与「添加凚自身快捷方式」两个子项，
            // 不再跳到单独一页（2026-12-09 用户口径：跟「备份与恢复」那样展开子项）。
            // 普通模式只保留压制/解禁/隐藏，整栏收起
            if (__jinHost.geekMode) {
                TextView scTitle = new TextView(__jinHost);
                scTitle.setText("快捷方式管理");
                scTitle.setTextSize(12);
                scTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
                scTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 4));

                LinearLayout scListEntry = __jinHost.okRow(R.drawable.ic_sc_open_list, "创建快捷方式列表",
                        null, null, null,
                        v -> __jinHost.openPanelPage(ShortcutListActivity.class));
                // 不要行尾 ›（2026-12-13 21:59）：走普通 ok_row，箭头由 okDotRowsIn 删掉
                LinearLayout scSelfEntry = __jinHost.okRow(R.drawable.ic_sc_freeze, "添加凚自身快捷方式",
                        null, null, null,
                        v -> __jinHost.openPanelPage(SelfShortcutActivity.class));


                LinearLayout scBody = __jinHost.createVerticalBox();
                scBody.addView(scListEntry);
                scBody.addView(scSelfEntry);
                LinearLayout scHead = __jinHost.collapsibleHead(scTitle, scBody,
                        __jinHost.KEY_SETTINGS_SHORTCUT_COLLAPSED, null, null,
                        R.drawable.ic_sc_shortcut, "创建列表与自身快捷方式");
                box.addView(scHead);
                box.addView(scBody);
                __jinHost.okPermViews.add(scHead);
                __jinHost.okPermViews.add(scBody);
            }
            boolean rootFastMounted = false;
            boolean lspMounted = false;
            boolean szMounted = false;
            boolean lspActiveForMount = __jinHost.lspUiController.lspModuleActivatedForUi();
            if (lspActiveForMount) {
                __jinHost.rootFastUiController.disableRootFastFeaturesForLsp();
            }
            // 设置面板打开时不能在主线程跑 PlanStore.channel / PrivShell.mode()：
            // 它们可能同步探测 su / Shizuku binder，表现为点右下角设置后弹窗变慢。
            // 这里只取已缓存的权限状态；偏好手动指定 Shizuku 时也按 Shizuku 处理。
            boolean shizukuChannel = PrivShell.peek() == PrivShell.Mode.SHIZUKU
                    || AuthMode.SHIZUKU.equals(AuthMode.get(__jinHost));
            // RootFlash特权：当前走 Shizuku 授权时隐藏；LSPosed 成功激活时也隐藏并关闭其功能；定时任务随之进入 Shizuku特权区块
            String authForRf = AuthMode.get(__jinHost);
            if (__jinHost.geekMode && !dhizukuCh && !lspActiveForMount && !shizukuChannel
                    && PrivShell.peek() == PrivShell.Mode.ROOT
                    && (AuthMode.ROOT_FAST.equals(authForRf)
                    || AuthMode.AUTO.equals(authForRf))
                    && __jinHost.rootFastUiController.rootFastSectionHead != null && __jinHost.rootFastUiController.rootFastSectionBody != null) {
                rootFastMounted = true;
                __jinHost.mountCached(box, __jinHost.rootFastUiController.rootFastSectionHead);
                __jinHost.mountCached(box, __jinHost.rootFastUiController.rootFastSectionBody);
                __jinHost.okPermViews.add(__jinHost.rootFastUiController.rootFastSectionHead);
                __jinHost.okPermViews.add(__jinHost.rootFastUiController.rootFastSectionBody);
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayToggleRow, __jinHost.rootFastUiController.rootFastSectionBody, 0);
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayToggleDelayRow, __jinHost.rootFastUiController.rootFastSectionBody, 1);
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayExceptionRow, __jinHost.rootFastUiController.rootFastSectionBody, 2);
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayExceptionDelayRow, __jinHost.rootFastUiController.rootFastSectionBody, 3);
                if (refreezeUpdateRowRf != null) {
                    __jinHost.relaySettingsController.attachRelayRow(refreezeUpdateRowRf, __jinHost.rootFastUiController.rootFastSectionBody,
                            __jinHost.rootFastUiController.rootFastSectionBody.getChildCount());
                }
                __jinHost.relaySettingsController.updateRelayRefreezeRowsVisibility();
            }
            // LSPosed特权：只有模块真正激活（system_server 心跳/回包在线）才显示；
            // 装了 LSPosed 但凚没启用、或没重启未生效时，整组隐藏。
            if (__jinHost.geekMode && !dhizukuCh && lspActiveForMount
                    && __jinHost.lspUiController.lspSectionHead != null && __jinHost.lspUiController.lspSectionBody != null) {
                lspMounted = true;
                // 这两个区块是字段缓存的：切功能模式重建设置面板时，它们可能还挂在
                // 上一版面板里，直接 addView 会抛「The specified child already has a parent」
                // 而闪退（2026-12-09 用户反馈：极客转普通、选冻结/暂停时必崩）。先摘再挂。
                __jinHost.mountCached(box, __jinHost.lspUiController.lspSectionHead);
                __jinHost.mountCached(box, __jinHost.lspUiController.lspSectionBody);
                __jinHost.okPermViews.add(__jinHost.lspUiController.lspSectionHead);
                __jinHost.okPermViews.add(__jinHost.lspUiController.lspSectionBody);
                // 划卡 / 锁屏 / 后台定时 / 定时任务始终显示
                if (__jinHost.lspUiController.lspHiddenBody != null) {
                    __jinHost.lspUiController.lspHiddenBody.setVisibility(View.VISIBLE);
                    __jinHost.relaySettingsController.attachRelayRow(layoutPlanRowLsp, __jinHost.lspUiController.lspHiddenBody, 0);
                }
                // LSPosed特权也放一份免解中转（放在网页免解与无感跳转上面），与 Shizuku/RootFlash 共用状态
                if (autoJumpBox != null) {
                    int relayIdx = __jinHost.lspUiController.lspSectionBody.indexOfChild(autoJumpBox);
                    if (relayIdx < 0) relayIdx = __jinHost.lspUiController.lspSectionBody.getChildCount();
                    __jinHost.relaySettingsController.attachRelayRow(relayToggleRowLsp, __jinHost.lspUiController.lspSectionBody, relayIdx);
                    __jinHost.relaySettingsController.attachRelayRow(relayToggleDelayRowLsp, __jinHost.lspUiController.lspSectionBody, relayIdx + 1);
                } else {
                    __jinHost.relaySettingsController.attachRelayRow(relayToggleRowLsp, __jinHost.lspUiController.lspSectionBody, __jinHost.lspUiController.lspSectionBody.getChildCount());
                    __jinHost.relaySettingsController.attachRelayRow(relayToggleDelayRowLsp, __jinHost.lspUiController.lspSectionBody, __jinHost.lspUiController.lspSectionBody.getChildCount());
                }
                __jinHost.relaySettingsController.updateRelayRefreezeRowsVisibility();
                if (refreezeUpdateRowLsp != null) {
                    __jinHost.relaySettingsController.attachRelayRow(refreezeUpdateRowLsp, __jinHost.lspUiController.lspSectionBody,
                            __jinHost.lspUiController.lspSectionBody.getChildCount());
                }
            }
            // Shizuku 特权排在 LSPosed 特权之后（登记顺序决定 okArrangeAccordion 的重排结果）
            if (__jinHost.geekMode && __jinHost.szSectionHead != null && __jinHost.szSectionBody != null) {
                szMounted = true;
                __jinHost.mountCached(box, __jinHost.szSectionHead);
                __jinHost.mountCached(box, __jinHost.szSectionBody);
                __jinHost.okPermViews.add(__jinHost.szSectionHead);
                __jinHost.okPermViews.add(__jinHost.szSectionBody);
            }
            // 定时计划放入对应特权区块：RootFlash / Shizuku 放正文；仅 LSPosed 时放 LSPosed 显式显示区
            if (__jinHost.layoutPlanRow != null) {
                android.view.ViewGroup planParent = (android.view.ViewGroup) __jinHost.layoutPlanRow.getParent();
                if (planParent != null) {
                    planParent.removeView(__jinHost.layoutPlanRow);
                }
                if (dhizukuCh) {
                    __jinHost.layoutPlanRow.setVisibility(View.GONE);
                } else {
                android.view.ViewGroup planTarget = null;
                int planIndex = -1;
                if (rootFastMounted) {
                    planTarget = __jinHost.rootFastUiController.rootFastSectionBody;
                    // 第 0 行固定是「服务运行中」状态行，定时任务放到它后面
                    planIndex = __jinHost.rootFastUiController.rootFastSectionBody.getChildCount() > 0 ? 1 : 0;
                } else if (szMounted && shizukuChannel) {
                    planTarget = __jinHost.szSectionBody;
                    planIndex = 1;
                } else if (szMounted) {
                    planTarget = __jinHost.szSectionBody;
                    planIndex = 1;
                }
                if (planTarget != null) {
                    if (planIndex >= 0) {
                        planTarget.addView(__jinHost.layoutPlanRow, planIndex);
                    } else {
                        planTarget.addView(__jinHost.layoutPlanRow);
                    }
                }
                }
            }
            // RootFlash 特权排序：服务状态必须固定第一行（免解中转/定时任务等在挂载时都曾按 index 0 插入把它顶下去）
            if (rootFastMounted && __jinHost.rootFastUiController.rfStatusRow != null && __jinHost.rootFastUiController.rootFastSectionBody != null) {
                android.view.ViewGroup sp = (android.view.ViewGroup) __jinHost.rootFastUiController.rfStatusRow.getParent();
                if (sp != null) {
                    sp.removeView(__jinHost.rootFastUiController.rfStatusRow);
                }
                __jinHost.rootFastUiController.rootFastSectionBody.addView(__jinHost.rootFastUiController.rfStatusRow, 0);
                // 定时任务紧跟「服务运行中」之后，排第 2 行
                if (__jinHost.layoutPlanRow != null) {
                    android.view.ViewGroup lp = (android.view.ViewGroup) __jinHost.layoutPlanRow.getParent();
                    if (lp == __jinHost.rootFastUiController.rootFastSectionBody) {
                        __jinHost.rootFastUiController.rootFastSectionBody.removeView(__jinHost.layoutPlanRow);
                        __jinHost.rootFastUiController.rootFastSectionBody.addView(__jinHost.layoutPlanRow, 1);
                    }
                }
            }
            // Shizuku 特权排序：服务状态 → 定时任务 → 划卡 → 锁屏 → 后台定时 → 免解中转 → 无感跳转
            if (szMounted && __jinHost.szSectionBody != null) {
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayToggleRow, __jinHost.szSectionBody, __jinHost.szSectionBody.getChildCount());
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayToggleDelayRow, __jinHost.szSectionBody, __jinHost.szSectionBody.getChildCount());
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayExceptionRow, __jinHost.szSectionBody, __jinHost.szSectionBody.getChildCount());
                __jinHost.relaySettingsController.attachRelayRow(__jinHost.relaySettingsController.relayExceptionDelayRow, __jinHost.szSectionBody, __jinHost.szSectionBody.getChildCount());
                if (refreezeUpdateRowSz != null) {
                    __jinHost.relaySettingsController.attachRelayRow(refreezeUpdateRowSz, __jinHost.szSectionBody, __jinHost.szSectionBody.getChildCount());
                }
                __jinHost.relaySettingsController.updateRelayRefreezeRowsVisibility();
            }
    }

    void assembleSettingsSectionsWithPrivilege(boolean dhizukuCh, LinearLayout box, LinearLayout autoJumpBox, LinearLayout tabHead, LinearLayout tabBody, LinearLayout ias, LinearLayout layoutPlanRowLsp, LinearLayout[] relayRows, LinearLayout relayToggleRowLsp) {
final LinearLayout relayToggleDelayRowLsp = relayRows[1];

// RootFlash / Shizuku 快捷方式免解已并入「无感跳转」：共用 relay_jump_enabled 与回冻延时，不再单独设开关。

// 列表应用更新重新压制：挂 LSPosed特权 / RootFlash特权 / Shizuku特权；
// Dhizuku 模式下三块特权都不挂，整行不显示也不生效。
final LinearLayout refreezeUpdateRowRf = dhizukuCh ? null : __jinHost.privilegeSettingsController.makeRefreezeUpdateRow(false);
final LinearLayout refreezeUpdateRowLsp = dhizukuCh ? null : __jinHost.privilegeSettingsController.makeRefreezeUpdateRow(true);
final LinearLayout refreezeUpdateRowSz = dhizukuCh ? null : __jinHost.privilegeSettingsController.makeRefreezeUpdateRow(false);

__jinHost.addPairSettingsSection();

mountPrivilegeSettingsAndSections(dhizukuCh, box, autoJumpBox, tabHead, tabBody, ias, layoutPlanRowLsp, relayToggleRowLsp, relayToggleDelayRowLsp, refreezeUpdateRowRf, refreezeUpdateRowLsp, refreezeUpdateRowSz);
    }

    void mountPrivilegeSettingsAndSections(boolean dhizukuCh, LinearLayout box, LinearLayout autoJumpBox, LinearLayout tabHead, LinearLayout tabBody, LinearLayout ias, LinearLayout layoutPlanRowLsp, LinearLayout relayToggleRowLsp, LinearLayout relayToggleDelayRowLsp, LinearLayout refreezeUpdateRowRf, LinearLayout refreezeUpdateRowLsp, LinearLayout refreezeUpdateRowSz) {
// 手势触发距离整栏放在「分组（查看说明）」上面（tabTitle 已包进 tabHead，按整块定位）
// 设备上没检测到 LSPosed 框架就整组不显示（只留手势等功能）；
// 挂载统一放到「隐藏应用列表」之后（构建顺序即显示顺序）
// 专属shizuku：凚已拿到 Shizuku 授权且 Shizuku 服务在运行时才显示
// （只检测到 root、或 Shizuku 没在跑，都不显示这一组）
// 手动选 Dhizuku 时整组隐藏：当前通道不是 Shizuku，继续显示会让人误以为走的是 Shizuku。
addShizukuPrivilegeSectionIfAvailable(dhizukuCh);

LinearLayout wps = __jinHost.buildWallpaperSettingsSection();


if (__jinHost.geekMode) {
    __jinHost.addFreezeProtectSection(box, dhizukuCh);
}
__jinHost.addWhitelistSection(box);
mountPrivilegeSettings(box, dhizukuCh, autoJumpBox, layoutPlanRowLsp, relayToggleRowLsp,
        relayToggleDelayRowLsp, refreezeUpdateRowRf, refreezeUpdateRowLsp, refreezeUpdateRowSz);

__jinHost.placeWallpaperAndTabSections(box, wps, tabHead, tabBody, ias);
    }
}
