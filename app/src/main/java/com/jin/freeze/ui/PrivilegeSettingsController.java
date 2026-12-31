package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.LspStatus;

import android.content.Intent;

import java.util.Set;

import java.util.HashSet;


import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import android.widget.TextView;
import android.view.Gravity;
import android.app.AlertDialog;
import android.view.View;
import com.jin.freeze.R;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.jin.freeze.core.lsp.SwipeFreeze;

/** RootFlash / LSPosed / Shizuku 共用权限策略与互斥处理。 */
final class PrivilegeSettingsController {
    private final FreezeListActivity __jinHost;

    PrivilegeSettingsController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void normalizePrivilegeMutex() {
        boolean rootFastPrimary = com.jin.freeze.core.PlanStore.channel(__jinHost)
                == com.jin.freeze.core.PlanStore.CH_ROOT_FAST;
        boolean changed = normalizePrivilegeMutexConflicts(rootFastPrimary);
        if (changed) {
            FreezeSync.syncAsync(__jinHost);
        }
    }



    boolean normalizePrivilegeMutexConflicts(boolean rootFastPrimary) {
        boolean changed = false;
        boolean rfSwipe = com.jin.freeze.core.auth.root.RootFastLite.swipeEnabled(__jinHost);
        boolean lspSwipe = LspFreezePrefs.enabled(__jinHost);
        if (rfSwipe && lspSwipe) {
            changed = true;
            if (rootFastPrimary) {
                LspFreezePrefs.setEnabled(__jinHost, false);
                __jinHost.lspSettingsController.closeLspControlRow(__jinHost.lspUiController.lspSwipeNameBox, __jinHost.lspUiController.lspSwipeChildBox);
            } else {
                com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(__jinHost.rootFastUiController.rfSwipeRow, __jinHost.rootFastUiController.rfSwipeChild);
            }
        }

        boolean rfLock = com.jin.freeze.core.auth.root.RootFastLite.lockEnabled(__jinHost);
        boolean lspLock = LspFreezePrefs.lockEnabled(__jinHost);
        if (rfLock && lspLock) {
            changed = true;
            if (rootFastPrimary) {
                LspFreezePrefs.setLockEnabled(__jinHost, false);
                __jinHost.lspSettingsController.closeLspControlRow(__jinHost.lspUiController.lspLockNameBox, __jinHost.lspUiController.lspLockChildBox);
            } else {
                com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(__jinHost.rootFastUiController.rfLockRow, __jinHost.rootFastUiController.rfLockChild);
            }
        }

        boolean rfBg = com.jin.freeze.core.auth.root.RootFastLite.bgEnabled(__jinHost);
        boolean lspBg = LspFreezePrefs.bgFreezeEnabled(__jinHost);
        if (rfBg && lspBg) {
            changed = true;
            if (rootFastPrimary) {
                LspFreezePrefs.setBgFreezeEnabled(__jinHost, false);
                __jinHost.lspSettingsController.closeLspControlRow(__jinHost.lspUiController.lspBgNameBox, __jinHost.lspUiController.lspBgChildBox);
            } else {
                com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(__jinHost.rootFastUiController.rfBgRow, __jinHost.rootFastUiController.rfBgChild);
            }
        }

        boolean rfInstant = com.jin.freeze.core.auth.root.RootFastLite.instantStopEnabled(__jinHost);
        boolean lspTomb = !com.jin.freeze.core.lsp.tomb.TombConfig.tombMode(__jinHost).isEmpty();
        if (rfInstant && lspTomb) {
            changed = true;
            boolean lspActive = __jinHost.lspUiController.lspModuleActivatedForUi();
            if (rootFastPrimary && !lspActive) {
                __jinHost.tombLiteController.clearTombModeForRootFlash();
            } else {
                com.jin.freeze.core.auth.root.RootFastLite.setInstantStopEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(
                        __jinHost.rootFastUiController.rfInstantRow,
                        __jinHost.rootFastUiController.rfInstantChild);
            }
        }
        return changed;
    }



    String privilegeBackendTip(boolean lspCopy) {
        if (lspCopy) {
            return "该功能走LSPosed通道，在系统内执行";
        }
        return __jinHost.relaySettingsController.relayHintShizuku()
                ? "该功能走Shizuku通道"
                : "该功能走RootFlash通道，靠Root守护进程执行";
    }



    void applyPrivilegePolicy(String oldPref, String newMode) {
        boolean rootFastNew = AuthMode.ROOT_FAST.equals(newMode)
                || (AuthMode.AUTO.equals(newMode)
                && com.jin.freeze.core.PlanStore.channel(__jinHost)
                == com.jin.freeze.core.PlanStore.CH_ROOT_FAST);
        boolean ordinaryRoot = AuthMode.ROOT.equals(newMode);

        if (ordinaryRoot) {
            if (AuthMode.ROOT_FAST.equals(oldPref) || AuthMode.AUTO.equals(oldPref)) {
                __jinHost.rootFastSettingsController.saveRootFastPolicyState();
            }
            com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, false);
            com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, false);
            com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, false);
            com.jin.freeze.core.auth.root.RootFastLite.setInstantStopEnabled(__jinHost, false);
            com.jin.freeze.core.auth.root.RootFastLite.stopAsync();
            FreezeSync.syncAsync(__jinHost);
            if (__jinHost.lspUiController.lspHiddenBody != null) {
                __jinHost.lspUiController.lspHiddenBody.setVisibility(View.VISIBLE);
            }
        } else if (rootFastNew) {
            autoOpt722_2();
        }
    }


    void showAuthModePicker(Runnable refresh) {
        showAuthModePicker(refresh, false);
    }

    void checkPrivilegeOnStart() {
        __jinHost.privilegeSettingsController.checkPrivilegeOnStart(0);
    }

    void checkPrivilegeOnStart(int attempt) {
        __jinHost.IO.execute(() -> checkPrivilegeOnStartIo(attempt));
    }

    void showPrivilegeMissingDialog() {
        __jinHost.privilegeSettingsController.showPrivilegeMissingDialog(null);
    }

    void addPrivilegeDialogTitle(LinearLayout root) {
        TextView title = new TextView(__jinHost);
        title.setText("您未授权于凚");
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    void addPrivilegeDialogMessage(LinearLayout root, String extra) {
        TextView message = new TextView(__jinHost);
        message.setText("请在Shizuku、Dhizuku或root授权凚后，强制停止凚，再打开凚，即可激活，如未激活成功，请再次检查授权状态。"
                + (extra == null ? "" : "\n" + extra));
        message.setTextSize(11);
        message.setLineSpacing(Ui.dp(__jinHost, 2), 1f);
        message.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(__jinHost, 7);
        root.addView(message, mlp);
    }

    void handlePrivilegeClick(Runnable refresh) {
        // 点击权限标题 = 刷新当前授权：强制重新探测（用户可能刚在 root / Shizuku 之间切换），
        // 再按最新结果更新标题；仍未授权才走申请流程
        __jinHost.IO.execute(() -> {
            DhizukuGate.refresh(__jinHost);
            PrivShell.reset();
            PrivShell.mode(true);
            __jinHost.main.post(() -> {
                if (refresh != null) {
                    refresh.run();
                }
                __jinHost.privilegeSettingsController.handlePrivilegeClickOnMain(refresh);
            });
        });
    }

    String privilegeValueEn() {
        String raw = __jinHost.privilegeSettingsController.privilegeValue();
        if ("检测中".equals(raw)) {
            return "Checking";
        }
        if ("未激活".equals(raw)) {
            return "Inactive";
        }
        if ("LSPosed，仍需Root权限".equals(raw)) {
            return "LSPosed (Root required)";
        }
        raw = raw.replace("（未授权）", " (not authorized)");
        raw = raw.replace("自选·", "").replace("、", " + ");
        return raw;
    }

    void bindPrivilegeTitle(TextView view) {
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            if (com.jin.freeze.core.LangManager.isEnglish(__jinHost)) {
                view.setText(" (Permission: " + __jinHost.privilegeSettingsController.privilegeValueEn() + ")");
            } else {
                view.setText("（当前权限：" + __jinHost.privilegeSettingsController.privilegeValue() + "）");
            }
            // 权限刷新时同步刷新「默认」风格副标题后缀（Root / Shizuku / Dhizuku）
            __jinHost.updateDianzangSubtitle();
        };
        refresh[0].run();
        __jinHost.privTitleRefresh = refresh[0];
        autoOpt734_1(refresh);
        view.setOnClickListener(v -> __jinHost.privilegeSettingsController.handlePrivilegeClick(refresh[0]));
    }

    android.app.Dialog buildPrivilegeMissingWindow(String extra) {
        final android.app.Dialog dialog = new android.app.Dialog(__jinHost);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        // 规矩：点空白处不关弹窗，只认按钮 / 返回手势（用户 15:54）
        dialog.setCanceledOnTouchOutside(false);

        LinearLayout root = buildPrivilegeMissingContent(dialog, extra);

        // 显式 WRAP_CONTENT：不指定时 setContentView 会按 FrameLayout 默认的 MATCH_PARENT
        // 塞进去，浮动窗口按 AT_MOST 测量就会被撑成整屏高（2026-12-15 用户：弹窗拉得很高）
        dialog.setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 首帧就按圆角收窄落位，onShow 再兜一次，避免先出大块默认底再跳
        int insetDp = 98;
        Ui.roundDialog(dialog, root, insetDp);
        dialog.setOnShowListener(d -> Ui.roundDialog(dialog, root, insetDp));
        android.view.Window w = dialog.getWindow();
        if (w != null) {
            // 与其它弹窗同口径（0.42 / 液态 0.12），并补状态栏反色
            __jinHost.dimDialogLikeSheet(dialog);
            w.setGravity(Gravity.CENTER);
        }
        return dialog;
    }

    void showPrivilegeMissingDialog(String extra) {
        if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
            return;
        }
        if (__jinHost.privDialog != null && __jinHost.privDialog.isShowing()) {
            return;
        }
        // 首次引导卡片在屏幕上时说明授权刚刚已通过：不能再叠一张「未授权」框
        // （2026-12-15 用户：首次安装欢迎弹窗出现时，未授权弹窗也一起弹出）
        if (__jinHost.modeOnboardingDialog != null && __jinHost.modeOnboardingDialog.isShowing()) {
            return;
        }
        final android.app.Dialog dialog = buildPrivilegeMissingWindow(extra);
        __jinHost.privDialog = dialog;
        __jinHost.privDialogOpen = true;
        __jinHost.privDialogExtra = extra;
        dialog.setOnDismissListener(d -> {
            if (__jinHost.privDialog == dialog) {
                __jinHost.privDialog = null;
                // 切深浅重建时系统会关掉旧窗口：这一下不算用户关掉，保留标记给新实例重开
                if (!__jinHost.isChangingConfigurations()) {
                    __jinHost.privDialogOpen = false;
                    __jinHost.privDialogExtra = null;
                }
            }
        });
        dialog.show();
        __jinHost.applySettingsSurfaceAlpha(dialog);
    }

    void showAuthModePicker(Runnable refresh, boolean confirmCloseLabel) {
        // 连点两次：探测期间直接忽略，避免探测完各弹一层「授权方式」。
        if (__jinHost.authModeOpening || (__jinHost.authModeDialog != null && __jinHost.authModeDialog.isShowing())) {
            return;
        }
        __jinHost.authModeOpening = true;
        __jinHost.toast("正在检测授权…");
        __jinHost.IO.execute(() -> {
            DhizukuGate.refresh(__jinHost);
            boolean root = PrivShell.probeRoot();
            boolean shizuku = PrivShell.probeShizuku();
            boolean dhizuku = DhizukuGate.authorized(__jinHost);
            if (confirmCloseLabel) {
                // 首次授权失败点「重新检测」进入：默认自动通道已生效，这里的探测结果
                // 也同步回 PrivShell，标题/列表立即按自动通道显示；弹窗本身保持打开等用户确认或改选。
                PrivShell.reset();
                PrivShell.mode(true);
            }
            __jinHost.main.post(() -> {
                __jinHost.authModeOpening = false;
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                __jinHost.showAuthModeDialog(root, shizuku, dhizuku, refresh, confirmCloseLabel);
                if (refresh != null) {
                    refresh.run();
                }
            });
        });
    }

    LinearLayout buildPrivilegeMissingContent(final android.app.Dialog dialog, String extra) {
        LinearLayout root = __jinHost.createVerticalBox();
        int padH = Ui.dp(__jinHost, 15);
        root.setPadding(padH, Ui.dp(__jinHost, 13), padH, Ui.dp(__jinHost, 4));

        __jinHost.privilegeSettingsController.addPrivilegeDialogTitle(root);
        __jinHost.privilegeSettingsController.addPrivilegeDialogMessage(root, extra);

        TextView ok = new TextView(__jinHost);
        ok.setText("知道了");
        ok.setTextSize(12);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        ok.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        ok.setPadding(Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 9), 0, Ui.dp(__jinHost, 7));
        ok.setOnClickListener(v -> dialog.dismiss());

        final TextView retry = new TextView(__jinHost);
        retry.setText("重新检测");
        __jinHost.refactorStep605(dialog, retry);

        LinearLayout actions = __jinHost.createHorizontalBox();
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.addView(retry);
        actions.addView(ok);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = Ui.dp(__jinHost, 2);
        root.addView(actions, olp);
        return root;
    }

    boolean handleManualShizukuOrRootAuth(String pref) {
        if (AuthMode.ROOT.equals(pref) || AuthMode.ROOT_FAST.equals(pref)) {
        __jinHost.main.post(() -> __jinHost.privilegeSettingsController.showPrivilegeMissingDialog(
                "当前选择 " + AuthMode.label(pref) + " 授权，请在 Root 管理器授予凚 root 权限后重试。"));
        return true;
    }
        if (ShizukuPrivilegeFlow.handleManual(__jinHost, pref)) {
            return true;
        }
        return false;
    }

    String privilegeValue() {
        String pref = AuthMode.get(__jinHost);
        if (AuthMode.ROOT.equals(pref)) {
            return PrivShell.peek() == PrivShell.Mode.ROOT ? "自选·RootLite" : "自选·RootLite（未授权）";
        }
        if (AuthMode.ROOT_FAST.equals(pref)) {
            return PrivShell.peek() == PrivShell.Mode.ROOT
                    ? "自选·RootFlash" : "自选·RootFlash（未授权）";
        }
        if (AuthMode.SHIZUKU.equals(pref)) {
            return PrivShell.peek() == PrivShell.Mode.SHIZUKU
                    ? "自选·Shizuku" : "自选·Shizuku（未授权）";
        }
        if (AuthMode.DHIZUKU.equals(pref)) {
            return DhizukuGate.authorized(__jinHost) ? "自选·Dhizuku" : "自选·Dhizuku（未授权）";
        }
        PrivShell.Mode mode = PrivShell.peek();
        boolean lsposed = Boolean.TRUE.equals(__jinHost.lspUiController.lsposedAlive);
        if (mode == null) {
            return "检测中";
        }
        if (mode == PrivShell.Mode.ROOT) {
            return lsposed ? "RootFlash、LSPosed" : "RootFlash";
        }
        // 以当前真正拿到并能执行的权限为准：Shizuku 优先于「仅 LSPosed」的提示，
        // 否则撤掉 root 改授权 Shizuku 后会一直显示「LSPosed，仍需Root权限」
        if (mode == PrivShell.Mode.SHIZUKU) {
            return lsposed ? "Shizuku、LSPosed" : "Shizuku";
        }
        if (lsposed) {
            // LSPosed 只能挂 Hook，冻结仍要 Root 才能写 /data/system
            return "LSPosed，仍需Root权限";
        }
        if (DhizukuGate.installed(__jinHost) && DhizukuGate.authorized(__jinHost)) {
            return "Dhizuku";
        }
        return "未激活";
    }

    void fallbackToDhizuku() {
        DhizukuPrivilegeFlow.fallbackToDhizuku(__jinHost);
    }

    boolean tryRequestShizukuOnStart(int attempt, boolean dhizukuAuthorized) {
        return ShizukuPrivilegeFlow.tryRequestOnStart(__jinHost, attempt, dhizukuAuthorized);
    }

    void checkAutoPrivilegeOnStart(int attempt, PrivShell.Mode mode) {
        boolean dhizukuAuthorized = DhizukuGate.authorized(__jinHost);
        if (tryRequestShizukuOnStart(attempt, dhizukuAuthorized)) {
            return;
        }
        // Shizuku 没拿到：到 Dhizuku
        if (DhizukuPrivilegeFlow.handleAutoAfterShizuku(__jinHost, dhizukuAuthorized)) {
            return;
        }
        if (mode == PrivShell.Mode.NONE) {
            if (ShizukuGate.installed(__jinHost) && attempt < 2) {
                // Shizuku 刚冷启动/刚授权时 binder 可能还没就绪：多等两轮，别急着判未授权
                int delay = attempt == 0 ? 1200 : 1800;
                __jinHost.main.postDelayed(() -> __jinHost.privilegeSettingsController.checkPrivilegeOnStart(attempt + 1), delay);
                return;
            }
            __jinHost.verifyThenShowPrivMissing();
        }
    }

    void handlePrivilegeClickOnMain(Runnable refresh) {
        String pref = AuthMode.get(__jinHost);
        if (!AuthMode.AUTO.equals(pref)) {
            Object[] __autoOut_autoOpt710_0 = new Object[1];
            autoOpt710_0(pref, __autoOut_autoOpt710_0);
            boolean ok = ((Boolean) __autoOut_autoOpt710_0[0]).booleanValue();
            if (!ok) {
                // 当前手动选中的通道不可用（如重启后 Shizuku 未运行）时，直接打开授权方式选择器，
                // 让人能切回 Root / 自动授权，而不是只弹一个“尚未授权”的死提示。
                showAuthModePicker(refresh);
                return;
            }
            __jinHost.toast("当前授权：自选·" + AuthMode.label(pref) + "（已刷新）");
            return;
        }
        PrivShell.Mode mode = PrivShell.peek();
        if (mode == PrivShell.Mode.ROOT) {
            __jinHost.toast("当前权限：Root（已刷新）");
            return;
        }
        if (mode == PrivShell.Mode.SHIZUKU) {
            __jinHost.toast("当前权限：Shizuku（已刷新）");
            return;
        }
        // 没有 root / Shizuku：优先请求 Shizuku（即使 Dhizuku 已授权，也允许切换过来）
        if (ShizukuPrivilegeFlow.requestIfInstalledOnMainClick(__jinHost, this::fallbackToDhizuku)) {
            return;
        }
        __jinHost.privilegeSettingsController.fallbackToDhizuku();
    }

    void checkPrivilegeOnStartIo(int attempt) {
        // 重试轮次必须强制重测：失败结果有 2.5s 缓存，上一轮刚记的 NONE 会让重试直接读到旧值
        PrivShell.Mode mode = PrivShell.mode(attempt > 0);
        // Dhizuku 授权可能已在它自己的应用里被撤销：按服务端真值校正后再判断
        DhizukuGate.refresh(__jinHost);
        if (mode == PrivShell.Mode.ROOT || mode == PrivShell.Mode.SHIZUKU) {
            // 重新打开凚且已拿到特权通道：补写上次在权限管理里改过的目标值（如系统重启后还原）
            com.jin.freeze.core.PermissionBackup.restoreIfNeeded(__jinHost);
            // 首次使用且已授权：稍等界面就绪后弹功能模式选择
            __jinHost.main.postDelayed(__jinHost::maybeShowModeOnboarding, 800);
            return;
        }
        // 手动授权方式：只申请/提示用户选中的那一种，不再按自动顺序乱弹
        String pref = AuthMode.get(__jinHost);
        if (handleManualShizukuOrRootAuth(pref)) {
            return;
        }
        if (DhizukuPrivilegeFlow.handleManualStart(__jinHost, pref)) {
            return;
        }
        checkAutoPrivilegeOnStart(attempt, mode);
    }

    void autoOpt710_0(final String pref, final Object[] __autoOut_autoOpt710_0) {
        boolean ok;
        if (AuthMode.ROOT.equals(pref) || AuthMode.ROOT_FAST.equals(pref)) {
            ok = PrivShell.peek() == PrivShell.Mode.ROOT;
        } else if (AuthMode.SHIZUKU.equals(pref)) {
            ok = PrivShell.peek() == PrivShell.Mode.SHIZUKU;
        } else {
            ok = DhizukuGate.authorized(__jinHost);
        }
        __autoOut_autoOpt710_0[0] = ok;
    }


    void autoOpt722_2() {
        if (__jinHost.lspUiController.lspModuleActivatedForUi()) {
            // LSPosed 已激活时 RootFlash特权 隐藏并关闭，不再恢复其开关
            __jinHost.rootFastUiController.disableRootFastFeaturesForLsp();
        } else {
            __jinHost.rootFastSettingsController.restoreRootFastPolicyState();
            LspFreezePrefs.setEnabled(__jinHost, false);
            LspFreezePrefs.setLockEnabled(__jinHost, false);
            LspFreezePrefs.setBgFreezeEnabled(__jinHost, false);
            FreezeSync.syncAsync(__jinHost);
        }
        if (__jinHost.lspUiController.lspHiddenBody != null) {
            // LSPosed 特权区块始终显示，不再随通道隐藏
            __jinHost.lspUiController.lspHiddenBody.setVisibility(View.VISIBLE);
        }
    }

    LinearLayout makeRefreezeUpdateRow(boolean lspCopy) {
        boolean on = com.jin.freeze.core.PackageUpdateReceiver.isEnabled(__jinHost);
        Object[] __autoOut_autoOpt719_3 = new Object[1];
        autoOpt719_3(lspCopy, on, __autoOut_autoOpt719_3);
        LinearLayout row = (LinearLayout) __autoOut_autoOpt719_3[0];
        __jinHost.okRowSmallTitle(row);
        __jinHost.refreezeUpdateRows.add(row);
        return row;
    }

    void autoOpt719_3(final boolean lspCopy, final boolean on, final Object[] __autoOut_autoOpt719_3) {
        LinearLayout row = __jinHost.okRow(R.drawable.ic_update,
                "列表应用更新重新压制", "列表里已冻结或暂停的应用更新后自动恢复",
                on ? "已开启" : "已关闭", on ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    boolean to = !com.jin.freeze.core.PackageUpdateReceiver.isEnabled(__jinHost);
                    if (!to) {
                        com.jin.freeze.core.PackageUpdateReceiver.setEnabled(__jinHost, false);
                        for (LinearLayout r : __jinHost.refreezeUpdateRows) {
                            __jinHost.okSetValue(r, false, null);
                        }
                        return;
                    }
                    Runnable apply = () -> {
                        com.jin.freeze.core.PackageUpdateReceiver.setEnabled(__jinHost, true);
                        for (LinearLayout r : __jinHost.refreezeUpdateRows) {
                            __jinHost.okSetValue(r, true, null);
                        }
                        // 开启时立刻按当前列表状态记一份已压制快照（只记冻结/暂停，不含隐藏）
                        Set<String> frozenKeys = new HashSet<>();
                        for (FreezeListActivity.Item it : __jinHost.items) {
                            if (it.frozen && !it.hidden) {
                                frozenKeys.add(it.pkg);
                            }
                        }
                        com.jin.freeze.core.PackageUpdateReceiver.syncSnapshotAsync(__jinHost, frozenKeys);
                    };
                    __jinHost.showEnableHint("refreeze_on_update",
                            "「列表应用更新重新压制」\n"
                                    + "·说明：列表未解冻应用更新时，会被重新压制；\n"
                                    + "·提示：" + __jinHost.privilegeSettingsController.privilegeBackendTip(lspCopy) + "；",
                            apply, null);
                });
        __autoOut_autoOpt719_3[0] = row;
    }


    void autoOpt734_1(final Runnable[] refresh) {
        // 探测 LSPosed：设置页发 ping，system_server 里的模块回 pong；
        // 800ms 没回就当没激活，标题只按 root/Shizuku 显示
        __jinHost.lspUiController.lsposedAlive = null;
        __jinHost.sendBroadcast(new Intent(LspStatus.ACTION_STATUS_PING).setPackage("android"));
        __jinHost.main.postDelayed(() -> {
            if (__jinHost.lspUiController.lsposedAlive == null) {
                __jinHost.lspUiController.lsposedAlive = false;
                if (__jinHost.privTitleRefresh != null) {
                    __jinHost.privTitleRefresh.run();
                }
            }
        }, 800);
        __jinHost.IO.execute(() -> {
            // Dhizuku 可能在它的应用里被撤销授权：先按服务端真值校正，再探测 root/Shizuku
            DhizukuGate.refresh(__jinHost);
            PrivShell.mode();
            __jinHost.main.post(refresh[0]);
        });
    }
    /** 定时任务行：RootFlash / LSPosed / Shizuku 特权各建一份，状态与点击逻辑共用。 */
    LinearLayout makePlanTaskRow(boolean lspCopy) {
        LinearLayout row = __jinHost.okRow(R.drawable.ic_action_tag, "定时任务",
                "按分组定时冻结 / 解冻所选分组的应用", "未设置", null,
                v -> __jinHost.planController.showPlanTaskHint(privilegeBackendTip(lspCopy),
                        __jinHost::showTagPlanRecordListDialog));
        __jinHost.okRowSmallTitle(row);
        __jinHost.okKeepArrow(row);
        __jinHost.okRowSpacing98Arrow(row);
        row.setVisibility(View.GONE);
        __jinHost.planRows.add(row);
        return row;
    }

    void buildPrivilegeTitleRow(final LinearLayout header, final LinearLayout titleRow, final Object[] __autoOut_autoOpt714_2) {
        TextView privTitle = new TextView(__jinHost);
        // 与分组标题的「（查看说明）」同字号：12sp × 0.8 = 9.6sp
        privTitle.setTextSize(9.6f);
        privTitle.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        privTitle.setSingleLine(true);
        privTitle.setIncludeFontPadding(false);
        privTitle.setPadding(Ui.dp(__jinHost, 1), 0, 0, 0);
        titleRow.addView(privTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        header.addView(titleRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 全屏 / 半屏通用：长按左上角「设置」折叠全部栏目
        titleRow.setOnLongClickListener(v -> {
            for (Runnable collapse : __jinHost.settingsCollapsers) {
                collapse.run();
            }
            return true;
        });
        __autoOut_autoOpt714_2[0] = privTitle;
    }
}
