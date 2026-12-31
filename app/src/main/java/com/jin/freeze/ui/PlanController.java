package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.SwipeFreezeTags;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.jin.freeze.R;
import com.jin.freeze.JinApp;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.lsp.SwipeFreeze;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class PlanController {
    private final FreezeListActivity __jinHost;
    PlanController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }
    void pickPlanCfgFreezeTime(final Runnable refresh, final Runnable onClosed) {
        // 仅一次也不需要选日期：按所选时间自动取最近一次，直接进滚轮选时间
        __jinHost.pickPlanCfgFreezeClock(refresh, onClosed);
    }

    void pickPlanCfgUnfreezeTime(final Runnable refresh, final Runnable onClosed) {
        // 仅一次也不需要选日期：直接进滚轮选解冻时间
        __jinHost.pickPlanCfgUnfreezeClock(refresh, onClosed);
    }

    void scheduleFabCollapse() {
        __jinHost.fabHandler.removeCallbacks(__jinHost.fabCollapseRunnable);
        __jinHost.fabHandler.postDelayed(__jinHost.fabCollapseRunnable, 3000);
    }

    String planRecordKey(com.jin.freeze.core.PlanStore.Plan p) {
        String id = p == null || p.id == null ? "" : p.id;
        if (id.length() > 1 && (id.endsWith("f") || id.endsWith("u"))) {
            return id.substring(0, id.length() - 1);
        }
        return id;
    }

    void askPlanTime() {
        android.app.TimePickerDialog tp = new android.app.TimePickerDialog(__jinHost,
                (view, hourOfDay, minute) -> {
                    __jinHost.planDraft.hour = hourOfDay;
                    __jinHost.planDraft.minute = minute;
                    __jinHost.savePlanDraft();
                }, __jinHost.planDraft.hour, __jinHost.planDraft.minute, true);
        tp.show();
    }

    String planCfgTimeText() {
        if (!__jinHost.planCfgFreezeSet && !__jinHost.planCfgUnfreezeSet) {
            return "未设置";
        }
        String f = __jinHost.planCfgFreezeSet
                ? String.format(Locale.ROOT, "%02d:%02d", __jinHost.planCfgFH, __jinHost.planCfgFM) : "未设置";
        String u = __jinHost.planCfgUnfreezeSet
                ? String.format(Locale.ROOT, "%02d:%02d", __jinHost.planCfgUH, __jinHost.planCfgUM) : "未设置";
        return "冻结 " + f + " · 解冻 " + u;
    }

    void hidePlanKeyboard(View v) {
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            __jinHost.getSystemService(__jinHost.INPUT_METHOD_SERVICE);
            if (imm != null && v != null && v.getWindowToken() != null) {
                imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    String planRecordSummary(com.jin.freeze.core.PlanStore.Plan[] pair) {
        com.jin.freeze.core.PlanStore.Plan fp = pair[0];
        com.jin.freeze.core.PlanStore.Plan up = pair[1];
        com.jin.freeze.core.PlanStore.Plan seed = fp != null ? fp : up;
        String mode = seed == null ? "未设定" : com.jin.freeze.core.PlanStore.planLabel(seed);
        String ft = fp == null ? "--:--" : String.format(java.util.Locale.getDefault(),
                "%02d:%02d", fp.hour, fp.minute);
        String ut = up == null ? "--:--" : String.format(java.util.Locale.getDefault(),
                "%02d:%02d", up.hour, up.minute);
        return mode + "  冻结 " + ft + " → 解冻 " + ut;
    }

    void scheduleUnfrozenDockRefresh() {
        if (__jinHost.dockRefreshPosted) {
            return;
        }
        __jinHost.dockRefreshPosted = true;
        __jinHost.main.post(() -> {
            __jinHost.dockRefreshPosted = false;
            if (!__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                __jinHost.refreshUnfrozenDock();
            }
        });
    }

    void askPlanDate() {
        java.util.Calendar now = java.util.Calendar.getInstance();
        int y = __jinHost.planDraft.year > 0 ? __jinHost.planDraft.year : now.get(java.util.Calendar.YEAR);
        int mo = __jinHost.planDraft.year > 0 ? __jinHost.planDraft.month : now.get(java.util.Calendar.MONTH) + 1;
        int da = __jinHost.planDraft.year > 0 ? __jinHost.planDraft.day : now.get(java.util.Calendar.DAY_OF_MONTH);
        android.app.DatePickerDialog dp = new android.app.DatePickerDialog(__jinHost,
                (view, year, month, dayOfMonth) -> {
                    __jinHost.planDraft.year = year;
                    __jinHost.planDraft.month = month + 1;
                    __jinHost.planDraft.day = dayOfMonth;
                    __jinHost.askPlanTime();
                }, y, Math.max(0, mo - 1), da);
        dp.show();
    }

    void schedulePanelBackdrop() {
        if (!__jinHost.panelMode) {
            return;
        }
        View decor = __jinHost.getWindow().getDecorView();
        long[] delays = {0, 120, 350, 700, 1200};
        for (long delay : delays) {
            decor.postDelayed(() -> {
                if (__jinHost.panelMode && !__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                    __jinHost.applyBackdropStrength();
                }
            }, delay);
        }
    }

    void scheduleTaskSnapshotPurge() {
        if (!__jinHost.prefs().getBoolean(__jinHost.KEY_PURGE_TASK_SNAPSHOT, false)) {
            return;
        }
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PURGE_TASK_SNAPSHOT, false).apply();
        __jinHost.switchPreviewPurgeUntil = android.os.SystemClock.uptimeMillis() + 6000L;
        final int taskId = __jinHost.getTaskId();
        // 面板起来的首帧就清一次，不等 1.2s：切完立刻退桌面/划掉任务时也能清掉旧全屏预览。
        com.jin.freeze.JinApp.PREVIEW.execute(() -> __jinHost.purgeLaunchPreviewCachesSync(taskId, true));
        // 切换那一下系统可能正在给退场的全屏页补拍快照，等它拍完再删
        __jinHost.scheduleOwnSnapshotPurge(1200);
        // 同时把系统预启动预览图清掉，防止全屏列表画面在下次半屏冷启动时被铺满整屏
        __jinHost.schedulePreStartingPurge(1200);
    }

    void loadTagScheduleDraft(boolean keepDraft) {
    // 读取已有配置（两条：冻结 + 解冻，按分组）
    if (!keepDraft) {
        __jinHost.planCfgEnabled = false;
        __jinHost.planCfgNote = "";
        __jinHost.planCfgTags.clear();
        __jinHost.planCfgRepeat = "";
        __jinHost.planCfgWeekdays = com.jin.freeze.core.PlanStore.WD_WORKDAY;
        __jinHost.planCfgFreezeSet = false;
        __jinHost.planCfgUnfreezeSet = false;
        java.util.List<com.jin.freeze.core.PlanStore.Plan> all =
                com.jin.freeze.core.PlanStore.load(__jinHost);
        __jinHost.autoOpt678_3(all);
    }
    }

    com.jin.freeze.core.PlanStore.Plan clonePlan(com.jin.freeze.core.PlanStore.Plan src) {
        com.jin.freeze.core.PlanStore.Plan p = new com.jin.freeze.core.PlanStore.Plan();
        p.id = src.id;
        p.action = src.action;
        p.target = src.target;
        p.apps = new ArrayList<>(src.apps);
        p.tags = new ArrayList<>(src.tags);
        p.repeat = src.repeat;
        p.hour = src.hour;
        p.minute = src.minute;
        p.year = src.year;
        p.month = src.month;
        p.day = src.day;
        p.weekdays = src.weekdays;
        p.enabled = src.enabled;
        return p;
    }

    String planCfgRepeatText() {
        if (com.jin.freeze.core.PlanStore.REPEAT_DAILY.equals(__jinHost.planCfgRepeat)) {
            return "每天";
        }
        if (com.jin.freeze.core.PlanStore.REPEAT_ONCE.equals(__jinHost.planCfgRepeat)) {
            return "仅一次";
        }
        if (com.jin.freeze.core.PlanStore.REPEAT_WEEKLY.equals(__jinHost.planCfgRepeat)) {
            int m = __jinHost.planCfgWeekdays & 0x7F;
            if (m == com.jin.freeze.core.PlanStore.WD_WORKDAY) {
                return "工作日";
            }
            if (m == com.jin.freeze.core.PlanStore.WD_WEEKEND) {
                return "周末";
            }
            return "每周";
        }
        return "未设置";
    }

    void refreshPlanActivationAsync(long nowAt) {
        __jinHost.planActBusy = true;
        __jinHost.planActAt = nowAt;
        final Context app = __jinHost.getApplicationContext();
        __jinHost.IO.execute(() -> {
            boolean act = false;
            try {
                act = com.jin.freeze.core.PlanStore.channel(app)
                        != com.jin.freeze.core.PlanStore.CH_NONE;
            } catch (Throwable ignored) {
            }
            __jinHost.planActSnapshot = act;
            __jinHost.planActComputed = true;
            __jinHost.planActBusy = false;
            __jinHost.main.post(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                    __jinHost.updateDianzangSubtitle();
                }
            });
        });
    }

    void askPlanAction() {
        if (__jinHost.planDraft == null) {
            __jinHost.planDraft = new com.jin.freeze.core.PlanStore.Plan();
            __jinHost.planDraft.id = __jinHost.newPlanId();
        }
        String[] items = {"冻结（停用 / 暂停）", "解冻（恢复）"};
        int cur = __jinHost.planDraft.isFreeze() ? 0 : 1;
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle("计划动作")
                .setSingleChoiceItems(items, cur, (dlg, which) -> {
                    dlg.dismiss();
                    __jinHost.planDraft.action = which == 0
                            ? com.jin.freeze.core.PlanStore.ACTION_FREEZE
                            : com.jin.freeze.core.PlanStore.ACTION_UNFREEZE;
                    // 按分组定时：跳过目标类型选择，直接选分组
                    __jinHost.planDraft.target = com.jin.freeze.core.PlanStore.TARGET_TAGS;
                    __jinHost.planDraft.apps = new ArrayList<>();
                    __jinHost.askPlanTags();
                })
                .setNegativeButton("取消", null)
                .create();
        d.show();
        Ui.roundAlertDialog(d);
    }

    void onPlanActivityResume() {
        final Context app = __jinHost.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                com.jin.freeze.core.ScheduleEngine.arm(app);
            } catch (Throwable ignored) {
            }
            int chv = com.jin.freeze.core.PlanStore.CH_NONE;
            String sum = "未设置";
            boolean active = false;
            try {
                chv = com.jin.freeze.core.PlanStore.channel(app);
                sum = com.jin.freeze.core.PlanStore.summary(app);
                active = com.jin.freeze.core.PlanStore.hasEnabled(app);
            } catch (Throwable ignored) {
            }
            final int ch = chv;
            final String s = sum;
            final boolean act = active;
            __jinHost.runOnUiThread(() -> __jinHost.applyPlanUi(ch, s, act));
        }, "jin-plan-ui");
        t.setDaemon(true);
        t.start();
    }

    void savePlanDraft() {
        if (__jinHost.planDraft == null) {
            return;
        }
        if (__jinHost.planDraft.byTags()) {
            if (__jinHost.planDraft.tags == null || __jinHost.planDraft.tags.isEmpty()) {
                __jinHost.toast("至少选一个分组");
                return;
            }
        } else if (__jinHost.planDraft.apps == null || __jinHost.planDraft.apps.isEmpty()) {
            __jinHost.toast("至少选一个应用");
            return;
        }
        Object[] __autoOut_autoOpt713_3 = new Object[2];
        __jinHost.autoOpt713_3(__autoOut_autoOpt713_3);
        java.util.List<com.jin.freeze.core.PlanStore.Plan> all = (java.util.List<com.jin.freeze.core.PlanStore.Plan>) __autoOut_autoOpt713_3[0];
        boolean replaced = ((Boolean) __autoOut_autoOpt713_3[1]).booleanValue();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id != null && all.get(i).id.equals(__jinHost.planDraft.id)) {
                all.set(i, __jinHost.planDraft);
                replaced = true;
                break;
            }
        }
        __jinHost.autoOpt736_4(all, replaced);
    }

    void showPlanTaskHint(String backendTip, Runnable onConfirm) {
        final String key = "plan_task";
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_HINT_SUFFIX_HIDDEN + key, false)) {
            if (onConfirm != null) {
                onConfirm.run();
            }
            return;
        }

        Object[] __autoOut_autoOpt735_4 = new Object[2];
        __jinHost.autoOpt735_4(backendTip, __autoOut_autoOpt735_4);
        LinearLayout card = (LinearLayout) __autoOut_autoOpt735_4[0];
        TextView body = (TextView) __autoOut_autoOpt735_4[1];
        Object[] __autoOut_autoOpt688_3 = new Object[3];
        __jinHost.autoOpt688_3(body, card, __autoOut_autoOpt688_3);
        TextView never = (TextView) __autoOut_autoOpt688_3[0];
        TextView confirm = (TextView) __autoOut_autoOpt688_3[1];
        TextView cancel = (TextView) __autoOut_autoOpt688_3[2];

        final AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle(null)
                .setView(card)
                .create();
        __jinHost.autoOpt655_4(confirm, d, key, never, onConfirm);
        cancel.setOnClickListener(v -> d.dismiss());
    }

    TextView[] addTagScheduleButtonRow(LinearLayout card) {
    LinearLayout btnRow = __jinHost.createHorizontalBox();
    btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    TextView cancel = new TextView(__jinHost);
    cancel.setText("返回");
    cancel.setTextSize(13);
    cancel.setGravity(Gravity.CENTER);
    cancel.setMinHeight(Ui.dp(__jinHost, 44));
    cancel.setPadding(Ui.dp(__jinHost, 16), 0, Ui.dp(__jinHost, 4), 0);
    cancel.setTextColor(Ui.color(__jinHost, R.color.blue));
    TextView ok = new TextView(__jinHost);
    ok.setText("确定");
    ok.setTextSize(13);
    ok.setTypeface(null, android.graphics.Typeface.BOLD);
    ok.setGravity(Gravity.CENTER);
    ok.setMinHeight(Ui.dp(__jinHost, 44));
    ok.setPadding(Ui.dp(__jinHost, 12), 0, 0, 0);
    ok.setTextColor(Ui.color(__jinHost, R.color.blue));
    btnRow.addView(cancel, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    btnRow.addView(ok, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    card.addView(btnRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        return new TextView[]{cancel, ok};
    }

    void applyPlanUi(int channel, String summary, boolean hasEnabled) {
        if (!__jinHost.planRows.isEmpty()) {
            for (LinearLayout row : __jinHost.planRows) {
                if (row == null) {
                    continue;
                }
                if (channel == com.jin.freeze.core.PlanStore.CH_NONE) {
                    row.setVisibility(View.GONE);
                } else {
                    row.setVisibility(View.VISIBLE);
                    TextView state = (TextView) __jinHost.okFindByTag(row, "ok_val");
                    if (state != null) {
                        state.setText(summary);
                    }
                }
            }
        } else if (__jinHost.layoutPlanRow != null) {
            if (channel == com.jin.freeze.core.PlanStore.CH_NONE) {
                __jinHost.layoutPlanRow.setVisibility(View.GONE);
            } else {
                __jinHost.layoutPlanRow.setVisibility(View.VISIBLE);
                if (__jinHost.planStateView != null) {
                    __jinHost.planStateView.setText(summary);
                }
            }
        }
        __jinHost.autoOpt705_4(channel);
    }

    void resolveOnceTagScheduleDates() {
        if (com.jin.freeze.core.PlanStore.REPEAT_ONCE.equals(__jinHost.planCfgRepeat)) {
            // 仅一次不选日期：自动取最近一次冻结时间，解冻时间排在冻结之后
            java.util.Calendar now = java.util.Calendar.getInstance();
            java.util.Calendar cf = (java.util.Calendar) now.clone();
            cf.set(java.util.Calendar.HOUR_OF_DAY, __jinHost.planCfgFH);
            cf.set(java.util.Calendar.MINUTE, __jinHost.planCfgFM);
            cf.set(java.util.Calendar.SECOND, 0);
            cf.set(java.util.Calendar.MILLISECOND, 0);
            if (cf.getTimeInMillis() <= now.getTimeInMillis()) {
                cf.add(java.util.Calendar.DAY_OF_MONTH, 1);
            }
            __jinHost.planCfgFY = cf.get(java.util.Calendar.YEAR);
            __jinHost.planCfgFMo = cf.get(java.util.Calendar.MONTH) + 1;
            __jinHost.planCfgFD = cf.get(java.util.Calendar.DAY_OF_MONTH);
            java.util.Calendar cu = (java.util.Calendar) now.clone();
            cu.set(java.util.Calendar.HOUR_OF_DAY, __jinHost.planCfgUH);
            cu.set(java.util.Calendar.MINUTE, __jinHost.planCfgUM);
            cu.set(java.util.Calendar.SECOND, 0);
            cu.set(java.util.Calendar.MILLISECOND, 0);
            while (cu.getTimeInMillis() <= cf.getTimeInMillis()) {
                cu.add(java.util.Calendar.DAY_OF_MONTH, 1);
            }
            __jinHost.planCfgUY = cu.get(java.util.Calendar.YEAR);
            __jinHost.planCfgUMo = cu.get(java.util.Calendar.MONTH) + 1;
            __jinHost.planCfgUD = cu.get(java.util.Calendar.DAY_OF_MONTH);
        }
    }

    void saveTagScheduleFromDialog(android.app.Dialog d) {
        if (!__jinHost.planCfgFromList && !__jinHost.planCfgEnabled) {
            __jinHost.autoOpt709_1(d);
            return;
        }
        if (__jinHost.planCfgTags.isEmpty()) {
            __jinHost.toast("请先选择分组");
            return;
        }
        if (__jinHost.planCfgRepeat == null || __jinHost.planCfgRepeat.isEmpty()) {
            __jinHost.toast("请选择定时模式");
            return;
        }
        if (!__jinHost.planCfgFreezeSet || !__jinHost.planCfgUnfreezeSet) {
            __jinHost.toast("请设置冻结时间和解冻时间");
            return;
        }
        __jinHost.resolveOnceTagScheduleDates();
        java.util.List<com.jin.freeze.core.PlanStore.Plan> next2 = __jinHost.buildTagSchedulePlans();
        com.jin.freeze.core.PlanStore.save(__jinHost, next2);
        __jinHost.toast("计划已保存");
        __jinHost.afterPlanChanged();
        if (__jinHost.planCfgFromList) {
            __jinHost.showTagPlanRecordListDialog(d);
        } else {
            d.dismiss();
        }
    }

    void addTagScheduleHeader(LinearLayout card) {
    LinearLayout titleRow = __jinHost.createHorizontalBox();
    titleRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView title = new TextView(__jinHost);
    Object[] __autoOut_autoOpt694_0 = new Object[3];
    __jinHost.autoOpt694_0(title, titleRow, __autoOut_autoOpt694_0);
    FrameLayout swWrap = (FrameLayout) __autoOut_autoOpt694_0[0];
    final FrameLayout swBox = (FrameLayout) __autoOut_autoOpt694_0[1];
    final Runnable[] syncSwitch = (Runnable[]) __autoOut_autoOpt694_0[2];
    syncSwitch[0].run();
    swWrap.addView(swBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    swWrap.setClickable(true);
    swWrap.setOnClickListener(v -> {
        __jinHost.planCfgEnabled = !__jinHost.planCfgEnabled;
        syncSwitch[0].run();
    });
    if (!__jinHost.planCfgFromList) {
        titleRow.addView(swWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
    // 右上角关闭：直接关闭当前页面（整个计划弹窗），不保存/不返回上一级
    android.widget.ImageView closeBtn = __jinHost.planHeaderCloseBtn();
    LinearLayout.LayoutParams clp1 = new LinearLayout.LayoutParams(
            Ui.dp(__jinHost, 26), Ui.dp(__jinHost, 26));
    clp1.leftMargin = Ui.dp(__jinHost, 6);
    titleRow.addView(closeBtn, clp1);
    card.addView(titleRow, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    java.util.List<com.jin.freeze.core.PlanStore.Plan> buildTagSchedulePlans() {
        java.util.List<com.jin.freeze.core.PlanStore.Plan> next = new ArrayList<>();
        __jinHost.autoOpt670_3(next);
        Object[] __autoOut_autoOpt712_3 = new Object[3];
        __jinHost.autoOpt712_3(next, __autoOut_autoOpt712_3);
        String pid = (String) __autoOut_autoOpt712_3[0];
        java.util.List<com.jin.freeze.core.PlanStore.Plan> next2 = (java.util.List<com.jin.freeze.core.PlanStore.Plan>) __autoOut_autoOpt712_3[1];
        com.jin.freeze.core.PlanStore.Plan f = (com.jin.freeze.core.PlanStore.Plan) __autoOut_autoOpt712_3[2];
        f.month = __jinHost.planCfgFMo;
        f.day = __jinHost.planCfgFD;
        boolean recEnabled = !__jinHost.planCfgFromList || (!__jinHost.planCfgNewRecord && __jinHost.planCfgEnabled);
        f.enabled = recEnabled;
        f.note = __jinHost.planCfgNote;
        next2.add(f);
        com.jin.freeze.core.PlanStore.Plan u = new com.jin.freeze.core.PlanStore.Plan();
        u.id = pid + "u";
        u.action = com.jin.freeze.core.PlanStore.ACTION_UNFREEZE;
        u.target = com.jin.freeze.core.PlanStore.TARGET_TAGS;
        u.tags = new ArrayList<>(__jinHost.planCfgTags);
        u.repeat = __jinHost.planCfgRepeat;
        u.weekdays = __jinHost.planCfgWeekdays;
        u.hour = __jinHost.planCfgUH;
        u.minute = __jinHost.planCfgUM;
        u.year = __jinHost.planCfgUY;
        u.month = __jinHost.planCfgUMo;
        u.day = __jinHost.planCfgUD;
        u.enabled = recEnabled;
        u.note = __jinHost.planCfgNote;
        next2.add(u);
        return next2;
    }

    android.widget.ImageView planHeaderCloseBtn() {
        android.widget.ImageView close = new android.widget.ImageView(__jinHost);
        close.setImageResource(R.drawable.ic_close);
        close.setImageTintList(android.content.res.ColorStateList.valueOf(
                Ui.color(__jinHost, R.color.text_primary)));
        close.setBackground(null);
        close.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        close.setContentDescription("关闭");
        close.setPadding(Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4));
        close.setOnClickListener(v -> {
            // 直接关闭全部弹窗，回到首页：先关计划流程弹窗，再收起设置页（含宿主浮层）
            try {
                if (__jinHost.planFlowDialog != null && __jinHost.planFlowDialog.isShowing()) {
                    __jinHost.planFlowDialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
            try {
                Ui.dismissSettingsHost();
            } catch (Throwable ignored) {
            }
            android.app.Dialog sd = __jinHost.settingsDialog;
            __jinHost.settingsDialog = null;
            if (sd != null && sd.isShowing()) {
                try {
                    sd.dismiss();
                } catch (Throwable ignored) {
                }
            }
        });
        return close;
    }

    String planRecordTagsText(com.jin.freeze.core.PlanStore.Plan p) {
        if (p == null || p.tags == null || p.tags.isEmpty()) {
            return "未设定分组";
        }
        StringBuilder sb = new StringBuilder();
        for (com.jin.freeze.core.lsp.SwipeFreeze.Tag t :
                com.jin.freeze.core.lsp.SwipeFreezeTags.allTags(__jinHost)) {
            if (p.tags.contains(t.id)) {
                if (sb.length() > 0) {
                    sb.append("、");
                }
                sb.append(t.name);
            }
        }
        return sb.length() == 0 ? "未设定分组" : sb.toString();
    }

    String planCfgTagText() {
        if (__jinHost.planCfgTags == null || __jinHost.planCfgTags.isEmpty()) {
            return "未选择";
        }
        java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags =
                com.jin.freeze.core.lsp.SwipeFreezeTags.allTags(__jinHost);
        StringBuilder sb = new StringBuilder();
        for (com.jin.freeze.core.lsp.SwipeFreeze.Tag t : tags) {
            if (__jinHost.planCfgTags.contains(t.id)) {
                if (sb.length() > 0) {
                    sb.append("、");
                }
                sb.append(t.name);
            }
        }
        return sb.length() == 0 ? "未选择" : sb.toString();
    }

    void askPlanTags() {
        final java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags =
                com.jin.freeze.core.lsp.SwipeFreezeTags.allTags(__jinHost);
        if (tags.isEmpty()) {
            __jinHost.toast("还没有分组，先在设置里给应用打分组");
            return;
        }
        final String[] names = new String[tags.size()];
        final boolean[] checked = new boolean[tags.size()];
        for (int i = 0; i < tags.size(); i++) {
            names[i] = tags.get(i).name;
            checked[i] = __jinHost.planDraft.tags != null && __jinHost.planDraft.tags.contains(tags.get(i).id);
        }
        Object[] __autoOut_autoOpt722_0 = new Object[1];
        __jinHost.autoOpt722_0(checked, names, tags, __autoOut_autoOpt722_0);
        AlertDialog d = (AlertDialog) __autoOut_autoOpt722_0[0];
        d.show();
        Ui.roundAlertDialog(d);
    }

    void showPlanInactiveDialog() {
        LinearLayout col = __jinHost.createVerticalBox();
        int side = Ui.dp(__jinHost, 16);
        col.setPadding(side, Ui.dp(__jinHost, 2), side, Ui.dp(__jinHost, 2));
        TextView message = new TextView(__jinHost);
        message.setText("未激活成功。\n\n请在Shizuku、Dhizuku或root授权凚后，强制停止凚，再打开凚，即可激活，如未激活成功，请再次检查授权状态。");
        message.setTextSize(13);
        message.setLineSpacing(Ui.dp(__jinHost, 2), 1f);
        message.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        message.setPadding(0, Ui.dp(__jinHost, 6), 0, Ui.dp(__jinHost, 6));
        col.addView(message);
        AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setTitle("计划任务未激活")
                .setView(col)
                .setNegativeButton("知道了", null)
                .create();
        dialog.show();
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
    }

    void addPlanDialogFooter(LinearLayout root, final Runnable onBack, final Runnable onOk) {
        LinearLayout footer = __jinHost.createHorizontalBox();
        footer.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView back = new TextView(__jinHost);
        back.setText("返回");
        back.setTextSize(13);
        back.setGravity(Gravity.CENTER);
        back.setMinHeight(Ui.dp(__jinHost, 44));
        back.setPadding(Ui.dp(__jinHost, 16), 0, Ui.dp(__jinHost, 16), 0);
        back.setTextColor(Ui.color(__jinHost, R.color.blue));
        Object[] __autoOut_autoOpt716_0 = new Object[1];
        __jinHost.autoOpt716_0(back, onBack, onOk, __autoOut_autoOpt716_0);
        TextView ok = (TextView) __autoOut_autoOpt716_0[0];
        footer.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        footer.addView(ok, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(__jinHost, 4);
        root.addView(footer, flp);
    }

    String planTitle(com.jin.freeze.core.PlanStore.Plan p) {
        String act = p.isFreeze() ? "冻结" : "解冻";
        String tgt;
        if (p.byTags()) {
            StringBuilder sb = new StringBuilder();
            java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags =
                    com.jin.freeze.core.lsp.SwipeFreezeTags.allTags(__jinHost);
            for (com.jin.freeze.core.lsp.SwipeFreeze.Tag tag : tags) {
                if (p.tags != null && p.tags.contains(tag.id)) {
                    if (sb.length() > 0) {
                        sb.append("、");
                    }
                    sb.append(tag.name);
                }
            }
            tgt = "按分组(" + (sb.length() == 0 ? "无" : sb.toString()) + ")";
        } else {
            tgt = "按应用(" + (p.apps == null ? 0 : p.apps.size()) + "个)";
        }
        String rep = com.jin.freeze.core.PlanStore.planLabel(p);
        String time = String.format(Locale.ROOT, "%02d:%02d", p.hour, p.minute);
        String date = "";
        if (com.jin.freeze.core.PlanStore.REPEAT_ONCE.equals(p.repeat)) {
            date = String.format(Locale.ROOT, "%04d-%02d-%02d ", p.year, p.month, p.day);
        }
        return act + " · " + tgt + " · " + rep + " " + date + time
                + (p.enabled ? "" : "（已停用）");
    }

    void pickPlanCfgTags(final Runnable refresh, final Runnable onClosed) {
        final java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags =
                com.jin.freeze.core.lsp.SwipeFreezeTags.allTags(__jinHost);
        if (tags.isEmpty()) {
            __jinHost.toast("还没有分组，先在设置里给应用打分组");
            return;
        }
        LinearLayout root = __jinHost.createVerticalBox();
        Object[] __autoOut_autoOpt694_4 = new Object[1];
        __jinHost.autoOpt694_4(root, tags, __autoOut_autoOpt694_4);
        final boolean[] checked = (boolean[]) __autoOut_autoOpt694_4[0];
        LinearLayout tagList = __jinHost.createVerticalBox();
        __jinHost.autoOpt662_1(checked, tagList, tags);

        android.widget.ScrollView scroller = new android.widget.ScrollView(__jinHost);
        scroller.addView(tagList);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                tags.size() > 8 ? Ui.dp(__jinHost, 300) : ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(__jinHost, 5);
        root.addView(scroller, slp);

        __jinHost.autoOpt650_3(checked, onClosed, refresh, root, tags);
        __jinHost.planFlowShow(root);
        __jinHost.planFlowBack = () -> {
            if (onClosed != null) {
                onClosed.run();
            }
        };
    }

    void pickPlanCfgMode(final Runnable refresh, final Runnable onClosed) {
        Object[] __autoOut_autoOpt685_2 = new Object[3];
        __jinHost.autoOpt685_2(__autoOut_autoOpt685_2);
        final String[] items = (String[]) __autoOut_autoOpt685_2[0];
        int cur = ((Integer) __autoOut_autoOpt685_2[1]).intValue();
        LinearLayout root = (LinearLayout) __autoOut_autoOpt685_2[2];
        __jinHost.autoOpt676_0(root);

        final int[] picked = {cur};
        android.widget.RadioGroup group = new android.widget.RadioGroup(__jinHost);
        __jinHost.refactorStep578(items, cur, root, picked, group);

        __jinHost.addPlanDialogFooter(root,
                () -> {
                    if (onClosed != null) {
                        onClosed.run();
                    }
                },
                () -> {
                    int which = picked[0];
            if (which == 0) {
                __jinHost.planCfgRepeat = com.jin.freeze.core.PlanStore.REPEAT_DAILY;
            } else if (which == 1) {
                __jinHost.planCfgRepeat = com.jin.freeze.core.PlanStore.REPEAT_WEEKLY;
                __jinHost.planCfgWeekdays = com.jin.freeze.core.PlanStore.WD_WORKDAY;
            } else if (which == 2) {
                __jinHost.planCfgRepeat = com.jin.freeze.core.PlanStore.REPEAT_WEEKLY;
                __jinHost.planCfgWeekdays = com.jin.freeze.core.PlanStore.WD_WEEKEND;
            } else {
                __jinHost.autoOpt673_0();
            }
            if (refresh != null) {
                        refresh.run();
                    }
                    if (onClosed != null) {
                        onClosed.run();
                    }
                });
        __jinHost.planFlowShow(root);
        __jinHost.planFlowBack = () -> {
            if (onClosed != null) {
                onClosed.run();
            }
        };
    }

    void afterPlanChanged() {
        __jinHost.onPlanActivityResume();
    }

    String newPlanId() {
        return "p" + System.currentTimeMillis();
    }

    void autoOpt736_4(final java.util.List<com.jin.freeze.core.PlanStore.Plan> all, final boolean replaced) {
        if (!replaced) {
            all.add(__jinHost.planDraft);
        }
        com.jin.freeze.core.PlanStore.save(__jinHost, all);
        __jinHost.toast("计划已保存");
        __jinHost.planDraft = null;
        __jinHost.afterPlanChanged();
        __jinHost.showTagPlanRecordListDialog();
    }

    void autoOpt662_1(final boolean[] checked, final LinearLayout tagList, final java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags) {
        for (int i = 0; i < tags.size(); i++) {
            checked[i] = __jinHost.planCfgTags.contains(tags.get(i).id);
            CheckBox box = new CheckBox(__jinHost);
            box.setText(tags.get(i).name);
            box.setTextSize(11);
            box.setMinimumHeight(Ui.dp(__jinHost, 34));
            box.setChecked(checked[i]);
            final int idx = i;
            box.setOnCheckedChangeListener((btn, isChecked) -> checked[idx] = isChecked);
            tagList.addView(box);
        }
    }

    void autoOpt713_3(final Object[] __autoOut_autoOpt713_3) {
        if (__jinHost.planDraft.id == null || __jinHost.planDraft.id.isEmpty()) {
            __jinHost.planDraft.id = __jinHost.newPlanId();
        }
        if (__jinHost.planDraft.repeat == null) {
            __jinHost.planDraft.repeat = com.jin.freeze.core.PlanStore.REPEAT_DAILY;
        }
        java.util.List<com.jin.freeze.core.PlanStore.Plan> all =
                com.jin.freeze.core.PlanStore.load(__jinHost);
        boolean replaced = false;
        __autoOut_autoOpt713_3[0] = all;
        __autoOut_autoOpt713_3[1] = replaced;
    }

    void autoOpt685_2(final Object[] __autoOut_autoOpt685_2) {
        final String[] items = {"每天", "工作日（周一至周五）", "周末（周六、周日）", "仅一次"};
        int cur = 0;
        if (com.jin.freeze.core.PlanStore.REPEAT_ONCE.equals(__jinHost.planCfgRepeat)) {
            cur = 3;
        } else if (com.jin.freeze.core.PlanStore.REPEAT_WEEKLY.equals(__jinHost.planCfgRepeat)) {
            int m = __jinHost.planCfgWeekdays & 0x7F;
            cur = m == com.jin.freeze.core.PlanStore.WD_WEEKEND ? 2 : 1;
        }
        LinearLayout root = __jinHost.createVerticalBox();
        __autoOut_autoOpt685_2[0] = items;
        __autoOut_autoOpt685_2[1] = cur;
        __autoOut_autoOpt685_2[2] = root;
    }

    void autoOpt709_1(final android.app.Dialog d) {
        // 关闭任务：已有计划保留配置但全部停用
        java.util.List<com.jin.freeze.core.PlanStore.Plan> old =
                com.jin.freeze.core.PlanStore.load(__jinHost);
        if (!old.isEmpty()) {
            for (com.jin.freeze.core.PlanStore.Plan p : old) {
                p.enabled = false;
            }
            com.jin.freeze.core.PlanStore.save(__jinHost, old);
        }
        __jinHost.toast("计划任务已关闭");
        d.dismiss();
        __jinHost.afterPlanChanged();
    }

    void autoOpt705_4(final int channel) {
        if (__jinHost.planBadge == null) {
            __jinHost.planBadge = __jinHost.findViewById(R.id.plan_badge);
        }
        if (__jinHost.planBadge != null) {
            // 首页不再显示「计划已开启」提示
            __jinHost.planBadge.setVisibility(View.GONE);
        }
        // 后台线程刚算过 channel，直接写进副标题用的快照，免得主线程再探一次
        __jinHost.planActSnapshot = channel != com.jin.freeze.core.PlanStore.CH_NONE;
        __jinHost.planActComputed = true;
        __jinHost.planActAt = android.os.SystemClock.uptimeMillis();
        // 全屏副标题 Root 右侧的计划任务小标识跟着计划开关刷新
        __jinHost.updateDianzangSubtitle();
    }

    void autoOpt735_4(final String backendTip, final Object[] __autoOut_autoOpt735_4) {
        int padH = Ui.dp(__jinHost, 18);
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(padH, Ui.dp(__jinHost, 16), padH, Ui.dp(__jinHost, 6));

        TextView body = new TextView(__jinHost);
        String planBody = "「定时任务」\n"
                + "·说明：冻结/解冻到点执行可按分组；\n"
                + "·提示：" + backendTip + "；";
        body.setText(__jinHost.styledHintBody(planBody));
        body.setTextSize(12);
        body.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        __autoOut_autoOpt735_4[0] = card;
        __autoOut_autoOpt735_4[1] = body;
    }

    void autoOpt676_0(final LinearLayout root) {
        int padH = Ui.dp(__jinHost, 16);
        root.setPadding(padH, Ui.dp(__jinHost, 6), padH, Ui.dp(__jinHost, 2));

        TextView heading = Ui.text(__jinHost, "定时模式", 15, Ui.TEXT_PRIMARY, true);
        root.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(__jinHost);
        hint.setText("选择重复周期");
        hint.setTextSize(10);
        hint.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(__jinHost, 5);
        root.addView(hint, hlp);
    }

    void autoOpt712_3(final java.util.List<com.jin.freeze.core.PlanStore.Plan> next, final Object[] __autoOut_autoOpt712_3) {
        String pid = __jinHost.newPlanId();
        java.util.List<com.jin.freeze.core.PlanStore.Plan> next2 = new ArrayList<>(next);
        com.jin.freeze.core.PlanStore.Plan f = new com.jin.freeze.core.PlanStore.Plan();
        f.id = pid + "f";
        f.action = com.jin.freeze.core.PlanStore.ACTION_FREEZE;
        f.target = com.jin.freeze.core.PlanStore.TARGET_TAGS;
        f.tags = new ArrayList<>(__jinHost.planCfgTags);
        f.repeat = __jinHost.planCfgRepeat;
        f.weekdays = __jinHost.planCfgWeekdays;
        f.hour = __jinHost.planCfgFH;
        f.minute = __jinHost.planCfgFM;
        f.year = __jinHost.planCfgFY;
        __autoOut_autoOpt712_3[0] = pid;
        __autoOut_autoOpt712_3[1] = next2;
        __autoOut_autoOpt712_3[2] = f;
    }

    void refactorStep578(final String[] items, int cur, LinearLayout root, int[] picked, final android.widget.RadioGroup group) {
group.setOrientation(android.widget.RadioGroup.VERTICAL);
for (int i = 0; i < items.length; i++) {
    android.widget.RadioButton rb = new android.widget.RadioButton(__jinHost);
    rb.setId(i + 1);
    rb.setText(items[i]);
    rb.setTextSize(11);
    rb.setMinimumHeight(Ui.dp(__jinHost, 34));
    rb.setChecked(i == cur);
    group.addView(rb);
}
group.setOnCheckedChangeListener((g, id) -> picked[0] = id - 1);
LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
glp.topMargin = Ui.dp(__jinHost, 5);
root.addView(group, glp);
    }

    void autoOpt670_3(final java.util.List<com.jin.freeze.core.PlanStore.Plan> next) {
        java.util.List<com.jin.freeze.core.PlanStore.Plan> oldAll =
                com.jin.freeze.core.PlanStore.load(__jinHost);
        if (__jinHost.planCfgEditPrefix != null) {
            for (com.jin.freeze.core.PlanStore.Plan p : oldAll) {
                if (!p.byTags() || __jinHost.planCfgEditPrefix.equals(__jinHost.planRecordKey(p))) {
                    if (!p.byTags()) {
                        next.add(p);
                    }
                    continue;
                }
                next.add(p);
            }
        } else {
            // 新增记录：保留全部已有记录（含分组计划），只把新记录追加进列表
            next.addAll(oldAll);
        }
    }

    void autoOpt655_4(final TextView confirm, final AlertDialog d, final String key, final TextView never, final Runnable onConfirm) {
        d.show();
        Ui.roundAlertDialog(d);
        __jinHost.applySettingsAlignment(d);

        never.setOnClickListener(v -> {
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_HINT_SUFFIX_HIDDEN + key, true).apply();
            if (onConfirm != null) {
                onConfirm.run();
            }
            d.dismiss();
        });
        confirm.setOnClickListener(v -> {
            if (onConfirm != null) {
                onConfirm.run();
            }
            d.dismiss();
        });
    }

    void autoOpt673_0() {
        __jinHost.planCfgRepeat = com.jin.freeze.core.PlanStore.REPEAT_ONCE;
        if (__jinHost.planCfgFY <= 0 || __jinHost.planCfgUY <= 0) {
            java.util.Calendar c = java.util.Calendar.getInstance();
            int y = c.get(java.util.Calendar.YEAR);
            int mo = c.get(java.util.Calendar.MONTH) + 1;
            int da = c.get(java.util.Calendar.DAY_OF_MONTH);
            if (__jinHost.planCfgFY <= 0) {
                __jinHost.planCfgFY = y;
                __jinHost.planCfgFMo = mo;
                __jinHost.planCfgFD = da;
            }
            if (__jinHost.planCfgUY <= 0) {
                __jinHost.planCfgUY = y;
                __jinHost.planCfgUMo = mo;
                __jinHost.planCfgUD = da;
            }
        }
    }

    void autoOpt694_4(final LinearLayout root, final java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags, final Object[] __autoOut_autoOpt694_4) {
        int padH = Ui.dp(__jinHost, 16);
        root.setPadding(padH, Ui.dp(__jinHost, 6), padH, Ui.dp(__jinHost, 2));

        TextView heading = Ui.text(__jinHost, "选择分组", 15, Ui.TEXT_PRIMARY, true);
        root.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(__jinHost);
        hint.setText("所选分组的应用到点冻结 / 解冻");
        hint.setTextSize(10);
        hint.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(__jinHost, 5);
        root.addView(hint, hlp);

        final boolean[] checked = new boolean[tags.size()];
        __autoOut_autoOpt694_4[0] = checked;
    }

    void autoOpt716_0(final TextView back, final Runnable onBack, final Runnable onOk, final Object[] __autoOut_autoOpt716_0) {
        TextView ok = new TextView(__jinHost);
        ok.setText("确认");
        ok.setTextSize(13);
        ok.setTypeface(null, android.graphics.Typeface.BOLD);
        ok.setGravity(Gravity.CENTER);
        ok.setMinHeight(Ui.dp(__jinHost, 44));
        ok.setPadding(Ui.dp(__jinHost, 16), 0, Ui.dp(__jinHost, 16), 0);
        ok.setTextColor(Ui.color(__jinHost, R.color.blue));
        back.setOnClickListener(v -> {
            if (onBack != null) {
                onBack.run();
            }
        });
        ok.setOnClickListener(v -> {
            if (onOk != null) {
                onOk.run();
            }
        });
        __autoOut_autoOpt716_0[0] = ok;
    }

    void autoOpt650_3(final boolean[] checked, final Runnable onClosed, final Runnable refresh, final LinearLayout root, final java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags) {
        __jinHost.addPlanDialogFooter(root,
                () -> {
                    if (onClosed != null) {
                        onClosed.run();
                    }
                },
                () -> {
                    __jinHost.planCfgTags.clear();
                    for (int i = 0; i < tags.size(); i++) {
                        if (checked[i]) {
                            __jinHost.planCfgTags.add(tags.get(i).id);
                        }
                    }
                    if (refresh != null) {
                        refresh.run();
                    }
                    if (onClosed != null) {
                        onClosed.run();
                    }
                });
    }

    void autoOpt688_3(final TextView body, final LinearLayout card, final Object[] __autoOut_autoOpt688_3) {
        body.setLineSpacing(Ui.dp(__jinHost, 2), 1f);
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = __jinHost.createHorizontalBox();
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView never = __jinHost.hintButton("不再提醒", false);
        TextView confirm = __jinHost.hintButton("确认", true);
        TextView cancel = __jinHost.hintButton("返回", false);
        btnRow.addView(never, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnRow.addView(new View(__jinHost), new LinearLayout.LayoutParams(0, 1, 1f));
        btnRow.addView(confirm, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        btnRow.addView(cancel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        __autoOut_autoOpt688_3[0] = never;
        __autoOut_autoOpt688_3[1] = confirm;
        __autoOut_autoOpt688_3[2] = cancel;
    }

    void autoOpt694_0(final TextView title, final LinearLayout titleRow, final Object[] __autoOut_autoOpt694_0) {
        title.setText("计划任务");
        title.setTextSize(15);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 标题右侧开关：控制计划任务开启 / 关闭
        FrameLayout swWrap = new FrameLayout(__jinHost);
        int swPad = Ui.dp(__jinHost, 8);
        swWrap.setPadding(swPad, swPad, swPad, swPad);
        final FrameLayout swBox = new FrameLayout(__jinHost);
        final Runnable[] syncSwitch = new Runnable[1];
        syncSwitch[0] = () -> {
            swBox.removeAllViews();
            swBox.addView(__jinHost.okSwitchView(__jinHost.planCfgEnabled),
                    new FrameLayout.LayoutParams(Ui.dp(__jinHost, 30), Ui.dp(__jinHost, 14)));
        };
        __autoOut_autoOpt694_0[0] = swWrap;
        __autoOut_autoOpt694_0[1] = swBox;
        __autoOut_autoOpt694_0[2] = syncSwitch;
    }

    void autoOpt722_0(final boolean[] checked, final String[] names, final java.util.List<com.jin.freeze.core.lsp.SwipeFreeze.Tag> tags, final Object[] __autoOut_autoOpt722_0) {
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle("选择分组（至少一个）")
                .setMultiChoiceItems(names, checked, (dlg, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("确定", (dlg, w) -> {
                    ArrayList<String> picked = new ArrayList<>();
                    for (int i = 0; i < tags.size(); i++) {
                        if (checked[i]) {
                            picked.add(tags.get(i).id);
                        }
                    }
                    if (picked.isEmpty()) {
                        __jinHost.toast("至少选一个分组");
                        __jinHost.askPlanTags();
                        return;
                    }
                    __jinHost.planDraft.tags = picked;
                    __jinHost.askPlanRepeat();
                })
                .setNegativeButton("取消", null)
                .create();
        __autoOut_autoOpt722_0[0] = d;
    }

    void autoOpt678_3(final java.util.List<com.jin.freeze.core.PlanStore.Plan> all) {
        com.jin.freeze.core.PlanStore.Plan fp = null, up = null;
        if (__jinHost.planCfgNewRecord) {
            __jinHost.planCfgEditPrefix = null;
            __jinHost.planCfgNote = "";
        } else {
            java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> groups =
                    new java.util.LinkedHashMap<>();
            for (com.jin.freeze.core.PlanStore.Plan p : all) {
                if (!p.byTags()) {
                    continue;
                }
                __jinHost.autoOpt673_3(groups, p);
            }
            String want = __jinHost.planCfgEditPrefix;
            if (want != null && groups.containsKey(want)) {
                com.jin.freeze.core.PlanStore.Plan[] pair = groups.get(want);
                fp = pair[0];
                up = pair[1];
            } else if (!groups.isEmpty()) {
                String pickKey = groups.keySet().iterator().next();
                // 主弹窗优先编辑当前正在执行的那条记录
                for (String k : groups.keySet()) {
                    com.jin.freeze.core.PlanStore.Plan[] g = groups.get(k);
                    if ((g[0] != null && g[0].enabled)
                            || (g[1] != null && g[1].enabled)) {
                        pickKey = k;
                        break;
                    }
                }
                __jinHost.planCfgEditPrefix = pickKey;
                com.jin.freeze.core.PlanStore.Plan[] pair = groups.get(pickKey);
                fp = pair[0];
                up = pair[1];
            } else {
                __jinHost.planCfgEditPrefix = null;
            }
        }
        __jinHost.autoOpt676_1(fp, up);
    }

    void autoOpt673_3(final java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> groups, final com.jin.freeze.core.PlanStore.Plan p) {
        String key = __jinHost.planRecordKey(p);
        com.jin.freeze.core.PlanStore.Plan[] pair = groups.get(key);
        if (pair == null) {
            pair = new com.jin.freeze.core.PlanStore.Plan[2];
            groups.put(key, pair);
        }
        if (p.isFreeze() && pair[0] == null) {
            pair[0] = p;
        } else if (!p.isFreeze() && pair[1] == null) {
            pair[1] = p;
        }
    }

    void autoOpt676_1(final com.jin.freeze.core.PlanStore.Plan fp, final com.jin.freeze.core.PlanStore.Plan up) {
        com.jin.freeze.core.PlanStore.Plan seed = fp != null ? fp : up;
        __jinHost.planCfgEnabled = (fp != null && fp.enabled) || (up != null && up.enabled);
        __jinHost.autoOpt672_2(fp, seed);
        if (up != null) {
            __jinHost.planCfgUH = up.hour;
            __jinHost.planCfgUM = up.minute;
            __jinHost.planCfgUY = up.year;
            __jinHost.planCfgUMo = up.month;
            __jinHost.planCfgUD = up.day;
            __jinHost.planCfgUnfreezeSet = true;
        }
    }

    void autoOpt672_2(final com.jin.freeze.core.PlanStore.Plan fp, final com.jin.freeze.core.PlanStore.Plan seed) {
        if (seed != null) {
            __jinHost.planCfgNote = seed.note == null ? "" : seed.note;
            if (seed.tags != null) {
                __jinHost.planCfgTags.addAll(seed.tags);
            }
            if (seed.repeat != null) {
                __jinHost.planCfgRepeat = seed.repeat;
                __jinHost.planCfgWeekdays = seed.weekdays;
            }
        }
        if (fp != null) {
            __jinHost.planCfgFH = fp.hour;
            __jinHost.planCfgFM = fp.minute;
            __jinHost.planCfgFY = fp.year;
            __jinHost.planCfgFMo = fp.month;
            __jinHost.planCfgFD = fp.day;
            __jinHost.planCfgFreezeSet = true;
        }
    }


    void showTagPlanRecordListDialog() {
        __jinHost.showTagPlanRecordListDialog(null);
    }

    void showTagScheduleDialog(boolean keepDraft) {
        __jinHost.showTagScheduleDialog(keepDraft, null);
    }


    void pickPlanCfgFreezeClock(final Runnable refresh, final Runnable onClosed) {
        // 未设置过时，滚轮默认停在当前时间
        java.util.Calendar now = java.util.Calendar.getInstance();
        int h0 = __jinHost.planCfgFreezeSet ? __jinHost.planCfgFH : now.get(java.util.Calendar.HOUR_OF_DAY);
        int m0 = __jinHost.planCfgFreezeSet ? __jinHost.planCfgFM : now.get(java.util.Calendar.MINUTE);
        __jinHost.showWheelTimeDialog("先选冻结时间", h0, m0, (h, m) -> {
            __jinHost.planCfgFH = h;
            __jinHost.planCfgFM = m;
            __jinHost.planCfgFreezeSet = true;
            if (refresh != null) {
                refresh.run();
            }
            __jinHost.pickPlanCfgUnfreezeTime(refresh, onClosed);
        }, onClosed);
    }

    boolean planActiveEffective() {
        try {
            int ch = com.jin.freeze.core.PlanStore.channel(__jinHost);
            if (ch == com.jin.freeze.core.PlanStore.CH_NONE) {
                return false;
            }
            if (ch == com.jin.freeze.core.PlanStore.CH_LSPOSED) {
                return Boolean.TRUE.equals(__jinHost.lspUiController.lsposedAlive);
            }
            if (ch == com.jin.freeze.core.PlanStore.CH_SHIZUKU) {
                return ShizukuGate.available(__jinHost);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    void pickPlanCfgUnfreezeClock(final Runnable refresh, final Runnable onClosed) {
        // 未设置过时，滚轮默认停在当前时间
        java.util.Calendar now = java.util.Calendar.getInstance();
        int h0 = __jinHost.planCfgUnfreezeSet ? __jinHost.planCfgUH : now.get(java.util.Calendar.HOUR_OF_DAY);
        int m0 = __jinHost.planCfgUnfreezeSet ? __jinHost.planCfgUM : now.get(java.util.Calendar.MINUTE);
        __jinHost.showWheelTimeDialog("解冻时间", h0, m0, (h, m) -> {
            __jinHost.planCfgUH = h;
            __jinHost.planCfgUM = m;
            __jinHost.planCfgUnfreezeSet = true;
            if (refresh != null) {
                refresh.run();
            }
            if (onClosed != null) {
                onClosed.run();
            }
        }, () -> {
            // 解冻时间的「返回」回到冻结时间选择页
            __jinHost.pickPlanCfgFreezeClock(refresh, onClosed);
        });
    }

    void showTagScheduleDialog(boolean keepDraft, final android.app.Dialog replace) {
        __jinHost.loadTagScheduleDraft(keepDraft);
        int padH = Ui.dp(__jinHost, 18);
        Object[] __autoOut_autoOpt702_0 = new Object[4];
        __jinHost.autoOpt702_0(padH, __autoOut_autoOpt702_0);
        LinearLayout card = (LinearLayout) __autoOut_autoOpt702_0[0];
        final Runnable[] refreshHolder = (Runnable[]) __autoOut_autoOpt702_0[1];
        final android.app.Dialog[] dlgHolder = (android.app.Dialog[]) __autoOut_autoOpt702_0[2];
        final Runnable refresh = (Runnable) __autoOut_autoOpt702_0[3];
        refreshHolder[0] = refresh;
        refresh.run();

        TextView[] buttons = __jinHost.addTagScheduleButtonRow(card);
        TextView cancel = buttons[0];
        TextView ok = buttons[1];
        android.app.Dialog d = __jinHost.planFlowShow(card);
        dlgHolder[0] = d;
        Runnable backAction = () -> {
            // 返回上一页：从计划列表进来的无缝回列表，其余回到设置页
            if (__jinHost.planCfgFromList) {
                __jinHost.showTagPlanRecordListDialog(d);
            } else {
                d.dismiss();
            }
        };
        __jinHost.planFlowBack = backAction;
        cancel.setOnClickListener(v -> backAction.run());
        ok.setOnClickListener(v -> __jinHost.saveTagScheduleFromDialog(d));
    }

    void showTagPlanRecordListDialog(final android.app.Dialog replace) {
        int padH = Ui.dp(__jinHost, 18);
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(padH, Ui.dp(__jinHost, 16), padH, Ui.dp(__jinHost, 10));

        LinearLayout titleRow = __jinHost.createHorizontalBox();
        __jinHost.autoOpt671_3(titleRow);
        final android.widget.ImageView add = new android.widget.ImageView(__jinHost);
        __jinHost.autoOpt671_0(add, titleRow);
        final android.widget.ImageView back = new android.widget.ImageView(__jinHost);
        __jinHost.autoOpt671_1(back, card, titleRow);

        android.widget.ScrollView sv = new android.widget.ScrollView(__jinHost);
        LinearLayout list = __jinHost.createVerticalBox();
        sv.addView(list);

        java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> groups = __jinHost.autoOpt751_0();

        final android.app.Dialog[] listDlg = new android.app.Dialog[1];
        __jinHost.refactorStep540(list, groups);
        java.util.List<String> keys = new ArrayList<>(groups.keySet());
        // 每条记录当前的开关状态；点滑块只原地刷新开关图，不重建弹窗、不动文字
        final java.util.Map<String, Boolean> enabledState = new java.util.HashMap<>();
        final java.util.List<Runnable> switchSyncs = new java.util.ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            final String key = keys.get(i);
            final com.jin.freeze.core.PlanStore.Plan[] pair = groups.get(key);
            com.jin.freeze.core.PlanStore.Plan seed = pair[0] != null ? pair[0] : pair[1];
            final boolean isCurrent = seed != null && seed.enabled;
            enabledState.put(key, isCurrent);
            String note = seed == null || seed.note == null ? "" : seed.note.trim();
            LinearLayout row = __jinHost.autoOpt750_0(pair, note, isCurrent);
            FrameLayout swWrap = __jinHost.autoOpt750_1(key, enabledState, switchSyncs);
            row.addView(swWrap);
            __jinHost.autoOpt750_2(row, key, note, swWrap, listDlg);
            list.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        android.widget.LinearLayout.LayoutParams svLp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        svLp.topMargin = Ui.dp(__jinHost, 6);
        card.addView(sv, svLp);

        __jinHost.autoOpt667_0(add, back, card, keys, listDlg);
    }

    void autoOpt671_3(final LinearLayout titleRow) {
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(__jinHost);
        title.setText("计划列表");
        title.setTextSize(15);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        titleRow.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    void refactorStep540(LinearLayout list, final java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> groups) {
if (groups.isEmpty()) {
    TextView empty = new TextView(__jinHost);
    empty.setText("暂无记录，点「添加记录」新增");
    empty.setTextSize(12);
    empty.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
    empty.setPadding(0, Ui.dp(__jinHost, 14), 0, Ui.dp(__jinHost, 14));
    list.addView(empty);
}
    }

    java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> autoOpt751_0() {
        java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> groups =
                new java.util.LinkedHashMap<>();
        for (com.jin.freeze.core.PlanStore.Plan p : com.jin.freeze.core.PlanStore.load(__jinHost)) {
            if (!p.byTags()) {
                continue;
            }
            __jinHost.autoOpt671_2(groups, p);
        }
        return groups;
    }

    void autoOpt671_0(final android.widget.ImageView add, final LinearLayout titleRow) {
        add.setImageResource(R.drawable.ic_add);
        add.setImageTintList(android.content.res.ColorStateList.valueOf(
                Ui.color(__jinHost, R.color.text_primary)));
        add.setBackground(null);
        add.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        add.setContentDescription("添加计划");
        add.setPadding(Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 26), Ui.dp(__jinHost, 26));
        alp.leftMargin = Ui.dp(__jinHost, 6);
        titleRow.addView(add, alp);
    }

    void autoOpt671_1(final android.widget.ImageView back, final LinearLayout card, final LinearLayout titleRow) {
        back.setImageResource(R.drawable.ic_back);
        back.setImageTintList(android.content.res.ColorStateList.valueOf(
                Ui.color(__jinHost, R.color.text_primary)));
        back.setBackground(null);
        back.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        back.setContentDescription("返回");
        back.setPadding(Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 26), Ui.dp(__jinHost, 26));
        blp.leftMargin = Ui.dp(__jinHost, 6);
        __jinHost.refactorStep539(card, titleRow, back, blp);
    }

    void refactorStep539(LinearLayout card, LinearLayout titleRow, final android.widget.ImageView back, LinearLayout.LayoutParams blp) {
titleRow.addView(back, blp);
// 右上角关闭：直接关闭当前页面（整个计划弹窗），不返回设置页
android.widget.ImageView closeBtn = __jinHost.planHeaderCloseBtn();
LinearLayout.LayoutParams clp2 = new LinearLayout.LayoutParams(
        Ui.dp(__jinHost, 26), Ui.dp(__jinHost, 26));
clp2.leftMargin = Ui.dp(__jinHost, 6);
titleRow.addView(closeBtn, clp2);
card.addView(titleRow, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    void autoOpt671_2(final java.util.LinkedHashMap<String, com.jin.freeze.core.PlanStore.Plan[]> groups, final com.jin.freeze.core.PlanStore.Plan p) {
        String key = __jinHost.planRecordKey(p);
        com.jin.freeze.core.PlanStore.Plan[] pair = groups.get(key);
        if (pair == null) {
            pair = new com.jin.freeze.core.PlanStore.Plan[2];
            groups.put(key, pair);
        }
        if (p.isFreeze() && pair[0] == null) {
            pair[0] = p;
        } else if (!p.isFreeze() && pair[1] == null) {
            pair[1] = p;
        }
    }

    void autoOpt667_0(final android.widget.ImageView add, final android.widget.ImageView back, final LinearLayout card, final java.util.List<String> keys, final android.app.Dialog[] listDlg) {
        android.app.Dialog d = __jinHost.planFlowShow(card);
        listDlg[0] = d;
        __jinHost.planFlowBack = () -> d.dismiss();
        back.setOnClickListener(v -> d.dismiss());
        add.setOnClickListener(v -> {
            if (keys.size() >= 8) {
                __jinHost.toast("最多添加 8 条计划");
                return;
            }
            __jinHost.planCfgFromList = true;
            __jinHost.planCfgNewRecord = true;
            __jinHost.planCfgEditPrefix = null;
            __jinHost.showTagScheduleDialog(false, d);
        });
    }

    LinearLayout autoOpt750_0(com.jin.freeze.core.PlanStore.Plan[] pair, String note, boolean isCurrent) {
        LinearLayout row = __jinHost.createHorizontalBox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(__jinHost, 10), 0, Ui.dp(__jinHost, 10));
        LinearLayout info = __jinHost.createVerticalBox();
        com.jin.freeze.core.PlanStore.Plan seed = pair[0] != null ? pair[0] : pair[1];
        TextView t1 = new TextView(__jinHost);
        String base = note.isEmpty() ? "未备注" : note;
        t1.setText(base);
        t1.setTextSize(13);
        t1.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        TextView t2 = new TextView(__jinHost);
        t2.setText(__jinHost.planRecordTagsText(seed) + "\n" + __jinHost.planRecordSummary(pair));
        t2.setTextSize(11);
        t2.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        info.addView(t1);
        info.addView(t2);
        row.addView(info, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    void autoOpt702_0(final int padH, final Object[] __autoOut_autoOpt702_0) {
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(padH, Ui.dp(__jinHost, 16), padH, Ui.dp(__jinHost, 10));

        __jinHost.addTagScheduleHeader(card);
        final Runnable[] refreshHolder = new Runnable[1];
        final android.app.Dialog[] dlgHolder = new android.app.Dialog[1];
        LinearLayout[] rows = __jinHost.addTagScheduleRows(card, refreshHolder, dlgHolder);
        final Runnable refresh = () -> {
            if (rows[0] != null) {
                __jinHost.okSetValue(rows[0], __jinHost.planCfgTagText());
            }
            if (rows[1] != null) {
                __jinHost.okSetValue(rows[1], __jinHost.planCfgRepeatText());
            }
            if (rows[2] != null) {
                __jinHost.okSetValue(rows[2], __jinHost.planCfgTimeText());
            }
        };
        __autoOut_autoOpt702_0[0] = card;
        __autoOut_autoOpt702_0[1] = refreshHolder;
        __autoOut_autoOpt702_0[2] = dlgHolder;
        __autoOut_autoOpt702_0[3] = refresh;
    }

    FrameLayout autoOpt750_1(final String key, final java.util.Map<String, Boolean> enabledState, final java.util.List<Runnable> switchSyncs) {
        // 右侧开关滑块：开启=这条计划为当前执行，关闭=停用这条记录
        FrameLayout swWrap = new FrameLayout(__jinHost);
        int swPad = Ui.dp(__jinHost, 10);
        // 滑块右缘和标题栏的返回箭头对齐
        swWrap.setPadding(swPad, swPad, Ui.dp(__jinHost, 5), swPad);
        final FrameLayout swBox = new FrameLayout(__jinHost);
        final Runnable syncSwitch = () -> {
            swBox.removeAllViews();
            boolean on = Boolean.TRUE.equals(enabledState.get(key));
            swBox.addView(__jinHost.okSwitchView(on),
                    new FrameLayout.LayoutParams(Ui.dp(__jinHost, 30), Ui.dp(__jinHost, 14)));
        };
        switchSyncs.add(syncSwitch);
        syncSwitch.run();
        swWrap.addView(swBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        swWrap.setClickable(true);
        swWrap.setOnClickListener(v -> {
            boolean currently = Boolean.TRUE.equals(enabledState.get(key));
            boolean targetOn = !currently;
            java.util.List<com.jin.freeze.core.PlanStore.Plan> all =
                    com.jin.freeze.core.PlanStore.load(__jinHost);
            for (com.jin.freeze.core.PlanStore.Plan p : all) {
                if (p.byTags()) {
                    // 打开某条时只启用它；关闭当前条时全部停用
                    p.enabled = targetOn && key.equals(__jinHost.planRecordKey(p));
                }
            }
            com.jin.freeze.core.PlanStore.save(__jinHost, all);
            for (String k : enabledState.keySet()) {
                enabledState.put(k, targetOn && key.equals(k));
            }
            // 只原地换开关图，不重建弹窗、不闪屏、不移位
            for (Runnable r : switchSyncs) {
                r.run();
            }
            __jinHost.afterPlanChanged();
        });
        return swWrap;
    }

    void autoOpt750_2(final LinearLayout row, final String key, final String note, final FrameLayout swWrap, final android.app.Dialog[] listDlg) {
        // 长按后原滑块位置换成两个标识：备注（笔）/ 删除
        LinearLayout actionRow = __jinHost.createHorizontalBox();
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        actionRow.setVisibility(View.GONE);
        ImageButton remarkBtn = __jinHost.settingsRowIconBtn(R.drawable.ic_action_edit, "备注");
        remarkBtn.setOnClickListener(v -> {
            __jinHost.showPlanRemarkDialog(key, note, listDlg[0]);
        });
        actionRow.addView(remarkBtn);
        ImageButton delBtn = __jinHost.settingsRowIconBtn(R.drawable.ic_action_delete, "删除");
        delBtn.setImageTintList(ColorStateList.valueOf(__jinHost.getColor(R.color.danger)));
        delBtn.setOnClickListener(v -> {
            java.util.List<com.jin.freeze.core.PlanStore.Plan> all =
                    com.jin.freeze.core.PlanStore.load(__jinHost);
            java.util.List<com.jin.freeze.core.PlanStore.Plan> remain = new ArrayList<>();
            for (com.jin.freeze.core.PlanStore.Plan p : all) {
                if (!p.byTags() || !key.equals(__jinHost.planRecordKey(p))) {
                    remain.add(p);
                }
            }
            com.jin.freeze.core.PlanStore.save(__jinHost, remain);
            __jinHost.afterPlanChanged();
            __jinHost.showTagPlanRecordListDialog(listDlg[0]);
        });
        actionRow.addView(delBtn);
        row.addView(actionRow);

        // 点击记录行：进入编辑当前计划
        row.setClickable(true);
        row.setOnClickListener(v -> {
            __jinHost.planCfgFromList = true;
            __jinHost.planCfgNewRecord = false;
            __jinHost.planCfgEditPrefix = key;
            __jinHost.showTagScheduleDialog(false, listDlg[0]);
        });
        // 长按记录行：隐藏滑块，在原位置显示备注 / 删除标识
        row.setLongClickable(true);
        row.setOnLongClickListener(v -> {
            swWrap.setVisibility(View.GONE);
            actionRow.setVisibility(View.VISIBLE);
            return true;
        });
    }

    void showPlanListDialog() {
        final java.util.List<com.jin.freeze.core.PlanStore.Plan> plans =
                com.jin.freeze.core.PlanStore.load(__jinHost);
        String[] items = new String[plans.size()];
        for (int i = 0; i < plans.size(); i++) {
            items[i] = __jinHost.planTitle(plans.get(i));
        }
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle("按分组定时")
                .setItems(items, (dlg, which) -> {
                    if (which >= 0 && which < plans.size()) {
                        __jinHost.showPlanItemMenu(plans.get(which));
                    }
                })
                .setPositiveButton("新增计划", (dlg, w) -> {
                    __jinHost.planDraft = new com.jin.freeze.core.PlanStore.Plan();
                    __jinHost.planDraft.id = __jinHost.newPlanId();
                    __jinHost.planDraft.target = com.jin.freeze.core.PlanStore.TARGET_TAGS;
                    __jinHost.askPlanAction();
                })
                .setNegativeButton("关闭", null)
                .create();
        d.show();
        Ui.roundAlertDialog(d);
    }

    void askPlanRepeat() {
        String[] items = {"单次（指定日期与时间）", "每天", "工作日（周一至周五）",
                "周末（周六、周日）", "每周自定义（勾选星期几）"};
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle("重复周期")
                .setItems(items, (dlg, which) -> {
                    if (which == 0) {
                        __jinHost.planDraft.repeat = com.jin.freeze.core.PlanStore.REPEAT_ONCE;
                        __jinHost.askPlanDate();
                    } else if (which == 1) {
                        __jinHost.planDraft.repeat = com.jin.freeze.core.PlanStore.REPEAT_DAILY;
                        __jinHost.askPlanTime();
                    } else if (which == 2) {
                        __jinHost.planDraft.repeat = com.jin.freeze.core.PlanStore.REPEAT_WEEKLY;
                        __jinHost.planDraft.weekdays = com.jin.freeze.core.PlanStore.WD_WORKDAY;
                        __jinHost.askPlanTime();
                    } else if (which == 3) {
                        __jinHost.planDraft.repeat = com.jin.freeze.core.PlanStore.REPEAT_WEEKLY;
                        __jinHost.planDraft.weekdays = com.jin.freeze.core.PlanStore.WD_WEEKEND;
                        __jinHost.askPlanTime();
                    } else {
                        __jinHost.planDraft.repeat = com.jin.freeze.core.PlanStore.REPEAT_WEEKLY;
                        __jinHost.askCustomWeekdays();
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        d.show();
        Ui.roundAlertDialog(d);
    }

    android.app.Dialog planFlowShow(View content) {
        // 每个页面先重置返回动作；各页面在 show 之后设置自己的返回目标
        __jinHost.planFlowBack = null;
        if (__jinHost.planFlowDialog == null || !__jinHost.planFlowDialog.isShowing()) {
            __jinHost.planFlowDialog = new android.app.Dialog(__jinHost) {
                @Override
                public void onBackPressed() {
                    Runnable back = __jinHost.planFlowBack;
                    if (back != null) {
                        back.run();
                    } else {
                        dismiss();
                    }
                }
            };
            __jinHost.autoOpt685_4(content);
            __jinHost.applySettingsAlignment(__jinHost.planFlowDialog);
        } else {
            // 同一个窗口原地换内容：不关窗、不重建、不隐藏淡入、不重算窗口几何
            try {
                __jinHost.planFlowDialog.getWindow().setSoftInputMode(
                        android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED
                                | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
            } catch (Throwable ignored) {
            }
            __jinHost.planFlowContainer.removeAllViews();
            __jinHost.planFlowContainer.addView(content, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return __jinHost.planFlowDialog;
    }

    void showPlanItemMenu(final com.jin.freeze.core.PlanStore.Plan p) {
        String[] ops = {"编辑", p.enabled ? "停用" : "启用", "删除"};
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle(__jinHost.planTitle(p))
                .setItems(ops, (dlg, which) -> {
                    if (which == 0) {
                        __jinHost.planDraft = __jinHost.clonePlan(p);
                        __jinHost.askPlanAction();
                    } else if (which == 1) {
                        java.util.List<com.jin.freeze.core.PlanStore.Plan> all =
                                com.jin.freeze.core.PlanStore.load(__jinHost);
                        for (com.jin.freeze.core.PlanStore.Plan q : all) {
                            if (q.id != null && q.id.equals(p.id)) {
                                q.enabled = !p.enabled;
                            }
                        }
                        com.jin.freeze.core.PlanStore.save(__jinHost, all);
                        __jinHost.afterPlanChanged();
                        __jinHost.showPlanListDialog();
                    } else if (which == 2) {
                        Object[] __autoOut_autoOpt687_3 = new Object[1];
                        __jinHost.autoOpt687_3(p, __autoOut_autoOpt687_3);
                        AlertDialog sure = (AlertDialog) __autoOut_autoOpt687_3[0];
                        sure.show();
                        Ui.roundAlertDialog(sure);
                    }
                })
                .setNegativeButton("返回", (dlg, w) -> __jinHost.showPlanListDialog())
                .create();
        d.show();
        Ui.roundAlertDialog(d);
    }

    void autoOpt685_4(final View content) {
        __jinHost.planFlowDialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        __jinHost.planFlowContainer = new android.widget.FrameLayout(__jinHost);
        __jinHost.planFlowDialog.setContentView(__jinHost.planFlowContainer,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        try {
            android.view.Window w = __jinHost.planFlowDialog.getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            // 默认对话框主题带 ALT_FOCUSABLE_IM，备注输入框会拉不起输入法
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        } catch (Throwable ignored) {
        }
        __jinHost.planFlowContainer.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        __jinHost.planFlowDialog.setCanceledOnTouchOutside(false);
        __jinHost.planFlowDialog.show();
        Ui.roundAlertDialog(__jinHost.planFlowDialog);
    }

    void autoOpt687_3(final com.jin.freeze.core.PlanStore.Plan p, final Object[] __autoOut_autoOpt687_3) {
        AlertDialog sure = new AlertDialog.Builder(__jinHost)
                .setMessage("删除这条计划？")
                .setPositiveButton("删除", (d2, w2) -> {
                    java.util.List<com.jin.freeze.core.PlanStore.Plan> all =
                            com.jin.freeze.core.PlanStore.load(__jinHost);
                    java.util.List<com.jin.freeze.core.PlanStore.Plan> next =
                            new ArrayList<>();
                    for (com.jin.freeze.core.PlanStore.Plan q : all) {
                        if (q.id == null || !q.id.equals(p.id)) {
                            next.add(q);
                        }
                    }
                    com.jin.freeze.core.PlanStore.save(__jinHost, next);
                    __jinHost.afterPlanChanged();
                    __jinHost.showPlanListDialog();
                })
                .setNegativeButton("取消", null)
                .create();
        __autoOut_autoOpt687_3[0] = sure;
    }

}