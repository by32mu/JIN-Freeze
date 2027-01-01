package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.sync.FreezeSync;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.jin.freeze.R;
import com.jin.freeze.JinApp;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.shizuku.ShizukuLite;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.lsp.tomb.TombApps;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class QuickPanelController {
    private final FreezeListActivity __jinHost;
    QuickPanelController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }
    void cancelQuickPanelArm() {
        __jinHost.quickPanelArmed = false;
        __jinHost.getWindow().getDecorView().removeCallbacks(__jinHost.quickPanelArmRunnable);
    }

    static boolean quickPanelIsGroup(String id) {
        return "icon_group".equals(id) || "fab_group".equals(id) || "gesture_group".equals(id)
                || "wallpaper_group".equals(id) || "ui_opacity".equals(id);
    }

    void dismissQuickPanel() {
        if (__jinHost.quickPanelDialog != null) {
            __jinHost.quickPanelDialog.dismiss();
        }
    }


    void rebuildQuickPanelContent() {
        __jinHost.rebuildQuickPanelContentInner();
        // 重建出来的新行同样把数值搬到滑块右端（见 restyleSliderValueRows）
        __jinHost.restyleSliderValueRows(__jinHost.quickPanelContent);
    }

    void addQuickPanelSelectAction(LinearLayout row) {
        row.setOnClickListener(v -> {
            __jinHost.dismissQuickPanel();
            __jinHost.enterSelectMode();
        });
    }

    void applyQuickPanelToggle(String id, boolean on) {
        if (__jinHost.applyQuickPanelChannelToggle(id, on)) {
            return;
        }
        __jinHost.applyQuickPanelDisplayToggle(id, on);
    }

    void setQuickRemove(boolean on) {
        __jinHost.quickRemove = __jinHost.panelMode && on;
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PANEL_QUICK_REMOVE, __jinHost.quickRemove).apply();
        __jinHost.rebindCells();
        __jinHost.updateFabDone();
    }

    boolean inQuickPanelBar(float rawX, float rawY) {
        return __jinHost.geekMode
                && __jinHost.inFullBottomBar(rawX, rawY) && __jinHost.quickPanelEnabled
                && !__jinHost.moveMode && !__jinHost.editMode && !__jinHost.selectMode && !__jinHost.working
                && !__jinHost.inView(__jinHost.fabGroup, rawX, rawY)
                && !__jinHost.inView(__jinHost.unfreezeFab, rawX, rawY)
                && !__jinHost.edgeReserved(rawX);
    }

    View quickPanelRowIcon(String id) {
        ImageView iv = new ImageView(__jinHost);
        iv.setImageResource(__jinHost.quickPanelItemIcon(id));
        iv.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    void addQuickPanelGroupAction(LinearLayout row, LinearLayout wrap, final String id) {
        row.setOnClickListener(v -> {
            if (!__jinHost.quickPanelExpanded.remove(id)) {
                __jinHost.quickPanelExpanded.add(id);
            }
            __jinHost.rebuildQuickPanelContent();
        });
    }

    void addQuickPanelSummaryEntry(LinearLayout row, TextView name, final String id) {
        // 参考搞机助手：标题在左，即停 / 白名单 / 隐藏 / 关联列表同排显示在右侧；
        // 标题列宽固定，保证第一个图标左对齐
        LinearLayout.LayoutParams nlp = (LinearLayout.LayoutParams) name.getLayoutParams();
        nlp.width = Ui.dp(__jinHost, 84);
        __jinHost.autoOpt663_3(id, name, nlp, row);
        __jinHost.autoOpt719_2(id, row);
    }

    void quickPanelToggle(String id) {
        if ("default_form".equals(id)) {
            __jinHost.toggleDefaultFormPreference();
            return;
        }
        boolean on = !__jinHost.quickPanelToggleOn(id);
        __jinHost.applyQuickPanelToggle(id, on);
    }

    void addQuickPanelBatteryCard(LinearLayout row, TextView name) {
        // 只有五行读数，没有可点的下一级：点它不跳转（用户口径 2026-12-11）
        LinearLayout.LayoutParams nlp = (LinearLayout.LayoutParams) name.getLayoutParams();
        nlp.width = Ui.dp(__jinHost, 84);
        nlp.weight = 0f;
        name.setLayoutParams(nlp);
        row.addView(QuickPanelCards.battery(__jinHost), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    void saveQuickPanelItems(List<String> items) {
        JSONArray arr = new JSONArray();
        for (String id : items) {
            if (__jinHost.quickPanelGroupOf(id) >= 0) {
                arr.put(id);
            }
        }
        __jinHost.prefs().edit().putString(__jinHost.KEY_QUICK_PANEL_ITEMS, arr.toString()).apply();
    }

    static int quickPanelGroupOf(String id) {
        String[][] catalog = FreezeListActivity.quickPanelCatalog();
        for (int g = 0; g < catalog.length; g++) {
            for (int i = 1; i < catalog[g].length; i++) {
                if (catalog[g][i].equals(id)) {
                    return g;
                }
            }
        }
        return -1;
    }

    Drawable quickPanelIconFor(String key) {
        try {
            // 隐藏中的应用对其他应用看起来像已卸载：必须带 MATCH_UNINSTALLED_PACKAGES，
            // 否则隐藏列表 / 快面板摘要取不到图标，只剩系统默认占位图
            ApplicationInfo ai = __jinHost.getPackageManager().getApplicationInfo(
                    __jinHost.packagePart(key), PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return AppIconCache.load(__jinHost, __jinHost.packagePart(key), ai);
        } catch (Exception ignored) {
            return null;
        }
    }


    boolean quickPanelToggleOn(String id) {
        Boolean handled = __jinHost.autoOpt741_0(id);
        if (handled != null) {
            return handled;
        }
        handled = __jinHost.autoOpt741_1(id);
        if (handled != null) {
            return handled;
        }
        return false;
    }





    void reopenQuickPanelAfterRecreate() {
        // 快面板也是重建后被系统丢掉的浮层：原来开着就重新打开
        if (__jinHost.quickPanelReopenPending) {
            __jinHost.quickPanelReopenPending = false;
            __jinHost.getWindow().getDecorView().post(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed() || __jinHost.quickPanelDialog != null) {
                    return;
                }
                __jinHost.showQuickPanel();
            });
        }
    }

    void addQuickPanelSortHandle(LinearLayout row, LinearLayout wrap) {
        // 排序模式：条目右侧加排序手柄，按住手柄上下拖动、其余行实时让位，松手按最终顺序保存
        final ImageView handle = new ImageView(__jinHost);
        handle.setImageResource(R.drawable.ic_drag_handle);
        handle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        handle.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary)));
        handle.setPadding(Ui.dp(__jinHost, 10), Ui.dp(__jinHost, 6), Ui.dp(__jinHost, 10), Ui.dp(__jinHost, 6));
        handle.setContentDescription("排序手柄");
        // 高度跟着普通行收着点，进入排序模式时条目间距不会明显变大，同时保留 40dp 宽的好按区域
        row.addView(handle, new LinearLayout.LayoutParams(Ui.dp(__jinHost, 40), Ui.dp(__jinHost, 32)));

        __jinHost.installQuickPanelSortTouch(handle, wrap);
    }


    View quickPanelRow(final String id) {
        Object[] __autoOptOut = new Object[3];
        __jinHost.autoOpt681_2(id, __autoOptOut);
        LinearLayout wrap = (LinearLayout) __autoOptOut[0];
        LinearLayout row = (LinearLayout) __autoOptOut[1];
        TextView name = (TextView) __autoOptOut[2];

        View handled = __jinHost.autoOpt741_2(id, wrap, row, name);
        if (handled != null) {
            return handled;
        }
        return __jinHost.autoOpt741_3(id, wrap, row, name);
    }


    void addQuickPanelRemoveButton(LinearLayout row, final String id) {
        ImageView del = new ImageView(__jinHost);
        del.setImageResource(R.drawable.ic_cross_badge);
        del.setScaleType(ImageView.ScaleType.FIT_CENTER);
        del.setPadding(Ui.dp(__jinHost, 10), Ui.dp(__jinHost, 10), Ui.dp(__jinHost, 10), Ui.dp(__jinHost, 10));
        del.setOnClickListener(v -> {
            List<String> items = __jinHost.quickPanelItems();
            if (items.remove(id)) {
                __jinHost.saveQuickPanelItems(items);
            }
            __jinHost.rebuildQuickPanelContent();
        });
        row.addView(del, new LinearLayout.LayoutParams(Ui.dp(__jinHost, 40), Ui.dp(__jinHost, 40)));
    }

    android.widget.ImageButton quickPanelIconBtn(int drawable, String desc) {
        android.widget.ImageButton btn = new android.widget.ImageButton(__jinHost);
        btn.setImageResource(drawable);
        btn.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary)));
        btn.setBackground(null);
        btn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // 右上角这一排再收小一档、间距几乎贴紧，跟左侧标题更协调
        btn.setPadding(Ui.dp(__jinHost, 2), Ui.dp(__jinHost, 2), Ui.dp(__jinHost, 2), Ui.dp(__jinHost, 2));
        btn.setContentDescription(desc);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(Ui.dp(__jinHost, 22), Ui.dp(__jinHost, 22));
        btn.setLayoutParams(lp);
        return btn;
    }

    static boolean quickPanelIsToggle(String id) {
        if ("swipe_freeze".equals(id) || "lock_freeze".equals(id)
                || "bg_freeze".equals(id) || "silent_open".equals(id)
                || "sz_swipe".equals(id) || "sz_lock".equals(id) || "sz_bg".equals(id)
                || "sz_instant".equals(id)
                || "rf_swipe".equals(id) || "rf_lock".equals(id)
                || "rf_bg".equals(id) || "rf_instant".equals(id)
                || "block_notify".equals(id) || "launcher_show".equals(id)
                || "auto_jump".equals(id)) {
            return true;
        }
        String[][] catalog = FreezeListActivity.quickPanelCatalog();
        for (int i = 1; i < catalog[0].length; i++) {
            if (catalog[0][i].equals(id)) {
                return true;
            }
        }
        return false;
    }

    CharSequence quickPanelItemText(String id) {
        String t;
        t = __jinHost.quickPanelItemTextUi(id);
        if (t != null) return t;
        t = __jinHost.quickPanelItemTextChannel(id);
        if (t != null) return t;
        t = __jinHost.quickPanelItemTextTuning(id);
        if (t != null) return t;
        t = __jinHost.quickPanelItemTextGroups(id);
        if (t != null) return t;
        t = __jinHost.quickPanelItemTextMore(id);
        if (t != null) return t;
        return id;
    }

    List<String> quickPanelItems() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(__jinHost.prefs().getString(__jinHost.KEY_QUICK_PANEL_ITEMS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "");
                if (!out.contains(id) && __jinHost.quickPanelGroupOf(id) >= 0 && __jinHost.quickPanelAllowed(id)) {
                    out.add(id);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }







    List<String> rawQuickPanelItems() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(__jinHost.prefs().getString(__jinHost.KEY_QUICK_PANEL_ITEMS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "");
                if (!out.contains(id) && __jinHost.quickPanelGroupOf(id) >= 0) {
                    out.add(id);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    void addQuickPanelAuditCard(LinearLayout row, TextView name) {
        LinearLayout.LayoutParams nlp = (LinearLayout.LayoutParams) name.getLayoutParams();
        nlp.width = Ui.dp(__jinHost, 84);
        nlp.weight = 0f;
        name.setLayoutParams(nlp);
        row.addView(QuickPanelCards.audit(__jinHost, () -> {
            __jinHost.dismissQuickPanel();
            __jinHost.startActivity(new android.content.Intent(__jinHost, PowerAuditActivity.class));
        }), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> {
            __jinHost.dismissQuickPanel();
            __jinHost.startActivity(new android.content.Intent(__jinHost, PowerAuditActivity.class));
        });
    }

    void addQuickPanelStatsCard(LinearLayout row, TextView name) {
        LinearLayout.LayoutParams nlp = (LinearLayout.LayoutParams) name.getLayoutParams();
        nlp.width = Ui.dp(__jinHost, 84);
        nlp.weight = 0f;
        name.setLayoutParams(nlp);
        row.addView(QuickPanelCards.stats(__jinHost, () -> {
            __jinHost.dismissQuickPanel();
            __jinHost.startActivity(new android.content.Intent(__jinHost, StatsActivity.class));
        }), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> {
            __jinHost.dismissQuickPanel();
            __jinHost.startActivity(new android.content.Intent(__jinHost, StatsActivity.class));
        });
    }

    View quickPanelTombExemptSummary() {
        Set<String> set = TombConfig.tombExemptKeys(__jinHost);
        List<String> keys = new ArrayList<>(set);
        Collections.sort(keys, (a, b) -> __jinHost.labelFor(a).compareToIgnoreCase(__jinHost.labelFor(b)));
        return __jinHost.buildIconGridSummary(keys, "未添加");
    }

    static boolean ownQuickLaunchKey(String key) {
        if (key == null) {
            return false;
        }
        return key.startsWith("launch_") || "shortcut_records".equals(key)
                || "self_shortcut_records".equals(key) || "tile_slots".equals(key)
                || "root_force".equals(key);
    }

    static String[][] quickPanelCatalog() {
        return new String[][]{
                {"特色功能", "default_form", "show_name", "hide_toasts",
                        "panel_handle", "hide_status_bar", "recent_icons", "unfrozen_recents",
                        "dismiss", "batch_tab_only", "hide_tab_row", "hide_recents",
                        "gesture_enabled", "quick_panel_enabled"},
                {"RootFlash特权", "rf_swipe", "rf_lock", "rf_bg", "rf_instant"},
                {"LSPosed特权", "swipe_freeze", "lock_freeze", "bg_freeze", "tomb_lite",
                        "silent_open", "block_notify", "launcher_show", "auto_jump"},
                {"Shizuku特权", "sz_swipe", "sz_lock", "sz_bg", "sz_instant"},
                {"特殊模式", "tomb", "tomb_exempt", "whitelist", "hidden", "pair",
                        "running_cpu", "running_mem", "audit", "stats", "battery"},
        };
    }

    boolean applyQuickPanelDisplayToggle(String id, boolean on) {
        Boolean handled = __jinHost.autoOpt739_0(id, on);
        if (handled != null) {
            return handled;
        }
        handled = __jinHost.autoOpt739_1(id, on);
        if (handled != null) {
            return handled;
        }
        handled = __jinHost.autoOpt739_2(id, on);
        if (handled != null) {
            return handled;
        }
        return false;
    }

    LinearLayout buildQuickPanelToggleRow() {
        final TextView[] stateRef = new TextView[1];
        LinearLayout row = __jinHost.subLinkRow("底栏空白处长按",
                __jinHost.quickPanelEnabled ? "快面板" : "未设置", stateRef);
        final TextView state = stateRef[0];
        row.setOnClickListener(v -> __jinHost.showRadioChoiceDialog("底栏空白处长按",
                null,
                new String[]{"未设置", "快面板"},
                null,
                __jinHost.quickPanelEnabled ? 1 : 0,
                (dialog, which) -> {
                    dialog.dismiss();
                    boolean on = which == 1;
                    __jinHost.quickPanelEnabled = on;
                    __jinHost.prefs().edit().putBoolean(__jinHost.KEY_QUICK_PANEL_ENABLED,
                            on).apply();
                    if (state != null) {
                        state.setText(on ? "快面板" : "未设置");
                    }
                    if (!on) {
                        __jinHost.cancelQuickPanelArm();
                    }
                }));
        __jinHost.addSubRowArrow(row);
        __jinHost.okRowSpacing98Arrow(row);
        if (!__jinHost.geekMode) {
            // 普通模式快面板入口收起，「底栏空白处长按」同步隐藏
            __jinHost.hideNormalModeSettingsView(row);
        }
        return row;
    }

    android.app.Dialog createQuickPanelDialog(FrameLayout root, FrameLayout shell, final android.app.Dialog[] qpHolder) {
        android.app.Dialog dialog = new android.app.Dialog(__jinHost);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setContentView(shell);
        __jinHost.coverStatusBarArea(dialog, shell);
        __jinHost.prepareLiquidDialogWindow(dialog, root, 2);
        // 登记成「需要连带压暗的浮层」：快面板开着时弹二级弹窗，二级弹窗要能压暗面板本身
        Ui.registerSheetCard(dialog, root);
        // 快面板不是设置页的二级弹窗：开关都不碰设置页
        Ui.skipAutoHide(dialog);
        __jinHost.quickPanelDialog = dialog;
        __jinHost.autoOpt738_0(dialog, qpHolder, root);
        return dialog;
    }



    String quickPanelItemTextGroups(String id) {
        switch (id) {
            case "icon_group":
                return "列表应用";
            case "fab_group":
                return "底栏调节";
            case "gesture_group":
                return "手势调节";
            case "wallpaper_group":
                return "主题界面";
            case "ui_opacity":
                return "界面调节";
            default:
                return null;
        }
    }

    void addQuickPanelRunningCard(LinearLayout row, TextView name, final String id) {
        // 与关联应用同款：标题在左、内容在右；标题列宽固定，保证图标左对齐
        LinearLayout.LayoutParams nlp = (LinearLayout.LayoutParams) name.getLayoutParams();
        nlp.width = Ui.dp(__jinHost, 84);
        nlp.weight = 0f;
        name.setLayoutParams(nlp);
        final boolean cpu = "running_cpu".equals(id);
        row.addView(QuickPanelCards.running(__jinHost, () -> {
            __jinHost.dismissQuickPanel();
            __jinHost.startActivity(new android.content.Intent(__jinHost, RunningAppsActivity.class));
        }, cpu), new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(v -> {
            __jinHost.dismissQuickPanel();
            __jinHost.startActivity(new android.content.Intent(__jinHost, RunningAppsActivity.class));
        });
    }



    boolean quickPanelAllowedInNormal(String id) {
        return !(corePanelHidden(id) || "pair".equals(id));
    }

    private static boolean corePanelHidden(String id) {
        switch (id) {
            case "swipe_freeze":
            case "lock_freeze":
            case "bg_freeze":
            case "tomb_lite":
            case "tomb":
            case "tomb_exempt":
            case "silent_open":
            case "block_notify":
            case "launcher_show":
            case "auto_jump":
            case "rf_swipe":
            case "rf_lock":
            case "rf_bg":
            case "rf_instant":
            case "sz_swipe":
            case "sz_lock":
            case "sz_bg":
            case "sz_instant":
                return true;
            default:
                return false;
        }
    }

    private static boolean monitorPanelHidden(String id) {
        switch (id) {
            case "running_cpu":
            case "running_mem":
            case "audit":
            case "stats":
                return true;
            default:
                return false;
        }
    }

    int quickPanelItemIcon(String id) {
        int partA = __jinHost.autoOpt739_3(id);
        if (partA != 0) {
            return partA;
        }
        int partB = __jinHost.autoOpt740_0(id);
        if (partB != 0) {
            return partB;
        }
        int partC = __jinHost.autoOpt740_1(id);
        if (partC != 0) {
            return partC;
        }
        switch (id) {
            default:
                return R.drawable.ic_settings;
        }
    }

    /** 羊年皮肤用羊头标识，其它皮肤沿用默认漩涡图标。 */
    void applyQuickPanelIconSkin() {
        View qp = __jinHost.findViewById(R.id.btn_quick_panel_full);
        if (qp instanceof ImageView) {
            ((ImageView) qp).setImageResource(Skin.get(__jinHost) == Skin.GOAT
                    ? R.drawable.goat_qp_emblem : R.drawable.ic_qp_swirl);
        }
        applyQuickPanelIconSize();
    }

    void styleDianzangQuickPanelButton(View qp) {
        if (qp != null) {
            // 用户 18:19「用回默认皮肤的右上角标识看看」：图标、颜色、尺寸、padding
            // 全部按默认（半屏式）风格走 —— ic_qp_layers + headerFgColor() +
            // 44dp 触摸区 / 20dp 绘制区（applyQuickPanelIconSize）。
            // 背景仍保持 18:15 的「去掉背景色」：常态全透明，只留圆形点击水波纹。
            qp.setBackgroundResource(R.drawable.bg_header_ripple);
            if (qp instanceof ImageView) {
                applyQuickPanelIconSkin();
                ((ImageView) qp).setImageTintList(ColorStateList.valueOf(__jinHost.headerFgColor()));
            }
            ViewGroup.LayoutParams qlp = qp.getLayoutParams();
            qlp.width = Ui.dp(__jinHost, 44);
            qlp.height = Ui.dp(__jinHost, 44);
            qp.setLayoutParams(qlp);
            __jinHost.applyQuickPanelIconSize();
        }
    }

    void clampQuickPanelBottom(android.app.Dialog dialog, FrameLayout root,
            LinearLayout top, android.widget.ScrollView sv, LinearLayout qpToggleRow) {
        if (dialog == null || !dialog.isShowing() || root == null
                || root.getParent() == null || root.getHeight() <= 0) {
            return;
        }
        int limit = __jinHost.bottomBarTopPx();
        if (limit <= 0) {
            return;
        }
        int maxBottom = limit - Ui.dp(__jinHost, 8);
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        int overflow = loc[1] + root.getHeight() - maxBottom;
        if (overflow <= 0) {
            return;
        }
        int newH = Math.max(Ui.dp(__jinHost, 170), root.getHeight() - overflow);
        ViewGroup.LayoutParams raw = root.getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        if (lp.height == newH) {
            return;
        }
        lp.height = newH;
        root.setLayoutParams(lp);
        __jinHost.applyQuickPanelSurfaceAlpha(root);
        __jinHost.applyQuickPanelCompactUi(root, top, sv, qpToggleRow, newH);
    }

    void applyQuickPanelFrame(android.app.Dialog dialog, int heightPx, int y, int shadowPad) {
        View root = dialog == null ? null : __jinHost.quickPanelRootView;
        if (root == null) {
            return;
        }
        ViewGroup.LayoutParams raw = root.getLayoutParams();
        if (!(raw instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
        int topMargin = Math.max(0, y - __jinHost.quickPanelFixedTopY);
        if (lp.height == heightPx && lp.topMargin == topMargin) {
            return;
        }
        lp.height = heightPx;
        lp.topMargin = topMargin;
        lp.gravity = Gravity.TOP;
        root.setLayoutParams(lp);
    }

    void fadeQuickElevationDeep(View v) {
        boolean transparent = __jinHost.quickPanelSurfacePct() > 0;
        Object tag = v.getTag(__jinHost.TAG_BASE_ELEVATION);
        if (tag instanceof Float) {
            v.setElevation(transparent ? 0f : (Float) tag);
        } else {
            float base = v.getElevation();
            if (base > 0f) {
                v.setTag(__jinHost.TAG_BASE_ELEVATION, base);
                v.setElevation(transparent ? 0f : base);
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                __jinHost.fadeQuickElevationDeep(g.getChildAt(i));
            }
        }
    }


    View quickPanelPairSummary() {
        List<FreezeListActivity.PairGroup> groups = __jinHost.groupedPairs();
        if (groups.isEmpty()) {
            return Ui.text(__jinHost, "未添加", 12, Ui.TEXT_SECONDARY, false);
        }
        LinearLayout col = __jinHost.createVerticalBox();
        int size = Ui.dp(__jinHost, 16);
        for (FreezeListActivity.PairGroup g : groups) {
            LinearLayout line = __jinHost.createHorizontalBox();
            line.setGravity(Gravity.CENTER_VERTICAL);

            ImageView mainIcon = new ImageView(__jinHost);
            Object[] __autoOut_autoOpt684_3 = new Object[1];
            __jinHost.autoOpt684_3(g, line, mainIcon, size, __autoOut_autoOpt684_3);
            ImageView linkIcon = (ImageView) __autoOut_autoOpt684_3[0];
            __jinHost.autoOpt730_0(col, g, line, linkIcon, size);
        }
        return col;
    }

    void applyQuickPanelIconSize() {
        View qp = __jinHost.findViewById(R.id.btn_quick_panel_full);
        if (qp == null) {
            return;
        }
        // ImageButton 默认 scaleType 是 center：不改这一行，padding 怎么调图标都纹丝不动
        if (qp instanceof android.widget.ImageButton) {
            ((android.widget.ImageButton) qp)
                    .setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        }
        // 触摸区固定 44dp，靠 padding 把绘制区收到 QP_ICON_DP：用 px 取整可落到奇数尺寸
        int iconDp = Skin.get(__jinHost) == Skin.GOAT ? 30 : __jinHost.QP_ICON_DP;
        int padPx = Math.max(0, Math.round((Ui.dp(__jinHost, 44) - Ui.dp(__jinHost, iconDp)) / 2f));
        qp.setPadding(padPx, padPx, padPx, padPx);
        // 2026-12-11 用户要求「去掉点击右上角快面板的阴影」：
        // 该按钮 style(PageHeaderActionIcon) 带 bg_header_ripple 点击灰影 + 默认按压抬升 animator，
        // 与半屏底栏按钮同口径一并去掉。本方法是 simple/典藏/切回三条路径的公共收口，
        // 放在这里可覆盖 3877 处 setBackgroundResource 与 restore 处 setBackground 的回填。
        qp.setBackground(null);
        qp.setStateListAnimator(null);
    }

    boolean quickPanelAllowed(String id) {
        // 普通模式收起整个快面板：入口与内容都不展示
        if (!__jinHost.geekMode) {
            return false;
        }
        // 普通模式：关联应用、专属LSPosed/shizuku、正在运行（CPU/运存）、耗电审计都不在快面板出现；
        // 隐藏应用两种模式都保留；已添加的记录仍留在落盘里，切回极客模式后自动恢复
        if (!__jinHost.geekMode && !__jinHost.autoOpt740_2(id)) {
            return false;
        }
        if ("panel_handle".equals(id) || "hide_status_bar".equals(id)) {
            return __jinHost.panelMode;
        }
        // Dhizuku 只有 DPM 暂停/隐藏（主用户），没有 shell、定时计划与 LSPosed/Shizuku 常驻能力：
        // 这些条目在 Dhizuku 权限下全部隐藏，切回其他授权后自动恢复（落盘记录保留）。
        if (__jinHost.dhizukuActive() && !__jinHost.autoOpt740_3(id)) {
            return false;
        }
        // 「面板未展开高度调节」只服务全屏（半屏有小白条），设置页也只在全屏列这一行
        if ("height_adjust".equals(id)) {
            return !__jinHost.panelMode;
        }
        return __jinHost.autoOpt742_2(id);
    }

    View quickPanelTombSummary() {
        if (!TombApps.fresh() && !__jinHost.tombLiteController.summaryRefreshing) {
            __jinHost.tombLiteController.summaryRefreshing = true;
            JinApp.IO.execute(() -> {
                TombApps.probe(__jinHost, true);
                __jinHost.runOnUiThread(() -> {
                    __jinHost.tombLiteController.summaryRefreshing = false;
                    if (__jinHost.quickPanelContent != null && __jinHost.quickPanelDialog != null
                            && __jinHost.quickPanelDialog.isShowing()) {
                        __jinHost.rebuildQuickPanelContent();
                    }
                });
            });
        }
        List<String> keys = new ArrayList<>();
        for (TombApps.Entry entry : TombApps.last()) {
            keys.add(entry.pkg);
        }
        return __jinHost.buildIconGridSummary(keys, "暂无");
    }


    String quickPanelHiddenInNormalText() {
        StringBuilder sb = new StringBuilder();
        try {
            JSONArray arr = new JSONArray(__jinHost.prefs().getString(__jinHost.KEY_QUICK_PANEL_ITEMS, "[]"));
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "");
                if (id.isEmpty() || !seen.add(id)) {
                    continue;
                }
                if (!__jinHost.quickPanelAllowedInNormal(id)) {
                    if (sb.length() > 0) {
                        sb.append("、");
                    }
                    sb.append(__jinHost.quickPanelItemText(id).toString());
                }
            }
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    void fillQuickPanelAddList(LinearLayout col, final Set<String> checked) {
    for (String[] group : __jinHost.quickPanelCatalog()) {
        // 当前授权没有的能力直接不列（切回对应授权后会自动恢复）
        List<String> avail = new ArrayList<>();
        for (int i = 1; i < group.length; i++) {
            if (__jinHost.quickPanelAllowed(group[i])) {
                avail.add(group[i]);
            }
        }
        if (avail.isEmpty()) {
            continue;
        }
        // 只有一个条目的组（大分组 / 单入口）：不再单列组标题，勾选这一行就是添加整个栏目
        boolean single = avail.size() == 1;
        if (!single) {
            TextView head = Ui.text(__jinHost, group[0], 12, Ui.TEXT_PRIMARY, true);
            head.setPadding(0, Ui.dp(__jinHost, 8), 0, Ui.dp(__jinHost, 2));
            col.addView(head);
        }
        __jinHost.autoOpt680_4(avail, checked, col);
    }
    }

    void addQuickPanelToggleAction(LinearLayout row, final String id) {
        boolean on = __jinHost.quickPanelToggleOn(id);
        String state = on ? "已开启" : "未开启";
        row.addView(Ui.text(__jinHost, state, 12, __jinHost.okValueColor(state, null), false));
        row.setOnClickListener(v -> {
            // 与设置页同一套：开启「长按列表空白处手势」前先弹说明，确认才真正开启
            if ("gesture_enabled".equals(id) && !__jinHost.quickPanelToggleOn(id)) {
                __jinHost.showEnableHint("gesture_enable", __jinHost.gestureEnableHintText(), () -> {
                    __jinHost.quickPanelToggle(id);
                    __jinHost.rebuildQuickPanelContent();
                }, null);
                return;
            }
            if (__jinHost.quickPanelHintFirst(id, () -> {
                __jinHost.quickPanelToggle(id);
                __jinHost.rebuildQuickPanelContent();
            })) {
                return;
          }
            __jinHost.quickPanelToggle(id);
            __jinHost.rebuildQuickPanelContent();
        });
    }

    android.widget.ScrollView buildQuickPanelScrollArea(LinearLayout content, FrameLayout root) {
        __jinHost.quickPanelContent = new LinearLayout(__jinHost);
        __jinHost.quickPanelContent.setOrientation(LinearLayout.VERTICAL);
        // 排序拖动时行会临时移出内容高度：不裁切，后面还有空位就完整显示
        __jinHost.quickPanelContent.setClipChildren(false);
        __jinHost.quickPanelContent.setClipToPadding(false);

        android.widget.ScrollView sv = new android.widget.ScrollView(__jinHost);
        sv.setVerticalScrollBarEnabled(false);
        // 小白条沉浸覆盖在滚动区底部：透明热区不挡内容，内容可画到小白条周围，末尾再留出同高热区可滚到底
        sv.setClipToPadding(false);
        sv.setPadding(0, 0, 0, Ui.dp(__jinHost, 22));
        __jinHost.quickPanelScroll = sv;
        sv.addView(__jinHost.quickPanelContent, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 与设置页一样固定高度、内容超高时在弹窗内滚动
        content.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return sv;
    }

    void applyQuickPanelGeometry(android.app.Dialog dialog, View root) {
        android.view.Window w = dialog == null ? null : dialog.getWindow();
        if (w == null) {
            return;
        }
        int screenW = __jinHost.getResources().getDisplayMetrics().widthPixels;
        int screenH = __jinHost.getResources().getDisplayMetrics().heightPixels;
        float density = __jinHost.getResources().getDisplayMetrics().density;
        // 全屏与首页搜索框齐平（设置页主面板同款）；半屏跟设置页、长按图标弹窗同宽
        // （屏宽 - 52dp，2026-12-10 用户要求半屏这三个浮层左右边距一致）
        int width = __jinHost.panelMode ? __jinHost.panelSheetWidth() : __jinHost.homeSearchCardWidth();
        int shadowPad = Ui.dp(__jinHost, 12);
        Object[] __autoOut_autoOpt686_1 = new Object[3];
        __jinHost.autoOpt686_1(density, dialog, root, screenH, screenW, shadowPad, width, __autoOut_autoOpt686_1);
        int height = ((Integer) __autoOut_autoOpt686_1[0]).intValue();
        int lpX = ((Integer) __autoOut_autoOpt686_1[1]).intValue();
        int lpY = ((Integer) __autoOut_autoOpt686_1[2]).intValue();
        Object[] __autoOut_autoOpt726_3 = new Object[2];
        __jinHost.autoOpt726_3(lpY, root, screenH, shadowPad, __autoOut_autoOpt726_3);
        int maxBottom = ((Integer) __autoOut_autoOpt726_3[0]).intValue();
        int maxH = ((Integer) __autoOut_autoOpt726_3[1]).intValue();
        height = Math.min(height, maxH);
        __jinHost.autoOpt675_4(dialog, height, lpX, lpY, maxBottom, maxH, shadowPad, w, width);
    }

    View quickPanelEmptyView() {
        LinearLayout box = __jinHost.createVerticalBox();
        box.setGravity(Gravity.CENTER);
        box.setPadding(Ui.dp(__jinHost, 24), Ui.dp(__jinHost, 8), Ui.dp(__jinHost, 24), Ui.dp(__jinHost, 8));

        ImageView icon = new ImageView(__jinHost);
        icon.setImageResource(R.drawable.ic_qp_empty);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setAlpha(0.35f);
        icon.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.primary(__jinHost)));
        icon.setContentDescription("空面板");
        Object[] __autoOut_autoOpt711_2 = new Object[1];
        __jinHost.autoOpt711_2(box, icon, __autoOut_autoOpt711_2);
        TextView add = (TextView) __autoOut_autoOpt711_2[0];
        add.setGravity(Gravity.CENTER);
        add.setPadding(Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 9), Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 9));
        add.setOnClickListener(v -> __jinHost.showQuickPanelAddPicker());
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addLp.topMargin = Ui.dp(__jinHost, 6);
        box.addView(add, addLp);

        return box;
    }

    void restoreQuickPanelSavedHeight(android.app.Dialog dialog, FrameLayout root, LinearLayout top, android.widget.ScrollView sv, LinearLayout qpToggleRow) {
        // 恢复上次拖动小白条记住的高度（最低 10dp）
        int savedDp = __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_QUICK_PANEL_HEIGHT), -1);
        if (savedDp > 0) {
            int shadow = Ui.dp(__jinHost, 12);
            int screenH = __jinHost.getResources().getDisplayMetrics().heightPixels;
            int limit = __jinHost.bottomBarTopPx();
            int maxBottom = limit > 0 ? limit - Ui.dp(__jinHost, 8) : screenH;
            int baseY = __jinHost.quickPanelBaseY;
            int maxH;
            if (__jinHost.panelMode && limit > 0) {
                int topPx = baseY + shadow + (__jinHost.statusBarHidden ? 0 : __jinHost.statusBarHeightPx());
                maxH = Math.max(Ui.dp(__jinHost, 170), maxBottom - topPx);
            } else {
                maxH = __jinHost.quickPanelExpandHeightPx();
            }
            int minSavedH = Math.min(Ui.dp(__jinHost, 250),
                    Math.max(Ui.dp(__jinHost, 170), maxH));
            int savedH = __jinHost.clampInt(Ui.dp(__jinHost, savedDp), minSavedH,
                    Math.max(minSavedH, maxH));
            int maxY = maxBottom - savedH - shadow - __jinHost.statusBarHeightPx();
            int targetY = __jinHost.panelMode
                    ? Math.max(-shadow, Math.min(baseY, maxY))
                    : Math.max(__jinHost.quickPanelExpandedTopLimitY(shadow), Math.min(baseY, maxY));
            __jinHost.applyQuickPanelFrame(dialog, savedH, targetY, shadow);
            __jinHost.applyQuickPanelSurfaceAlpha(root);
            __jinHost.applyQuickPanelCompactUi(root, top, sv, qpToggleRow, savedH);
        }
    }

    void showQuickPanel() {
        if (!__jinHost.geekMode || __jinHost.isFinishing() || __jinHost.quickPanelDialog != null) {
            return;
        }
        __jinHost.autoOpt649_3();
        Object[] __autoOut_autoOpt715_2 = new Object[7];
        __jinHost.autoOpt715_2(__autoOut_autoOpt715_2);
        FrameLayout root = (FrameLayout) __autoOut_autoOpt715_2[0];
        LinearLayout top = (LinearLayout) __autoOut_autoOpt715_2[1];
        final android.widget.ImageButton addBtn = (android.widget.ImageButton) __autoOut_autoOpt715_2[2];
        final android.widget.ImageButton removeBtn = (android.widget.ImageButton) __autoOut_autoOpt715_2[3];
        final android.widget.ImageButton sortBtn = (android.widget.ImageButton) __autoOut_autoOpt715_2[4];
        final android.widget.ImageButton moreBtn = (android.widget.ImageButton) __autoOut_autoOpt715_2[5];
        final android.widget.ImageButton doneBtn = (android.widget.ImageButton) __autoOut_autoOpt715_2[6];
        final android.widget.ImageButton cancelBtn = __jinHost.quickPanelIconBtn(R.drawable.ic_cross_badge, "取消");
        doneBtn.setVisibility(View.GONE);
        cancelBtn.setVisibility(View.GONE);
        // 右上角默认只有「⋮」：点它后在左边展开 / 收起 排序、减号、加号三个标识（无文字）
        addBtn.setVisibility(View.GONE);
        removeBtn.setVisibility(View.GONE);
        sortBtn.setVisibility(View.GONE);
        top.addView(sortBtn);
        top.addView(removeBtn);
        top.addView(addBtn);
        top.addView(moreBtn);
        top.addView(doneBtn);
        __jinHost.autoOpt677_4(addBtn, cancelBtn, doneBtn, moreBtn, removeBtn, root, sortBtn, top);
    }

    void installQuickPanelSortTouch(final ImageView handle, final LinearLayout wrap) {
        Object[] __autoOptOut = new Object[7];
        __jinHost.autoOpt681_0(__autoOptOut);
        final boolean[] dragging = (boolean[]) __autoOptOut[0];
        final float[] downRawY = (float[]) __autoOptOut[1];
        final int[] fromIndex = (int[]) __autoOptOut[2];
        final int[] curIndex = (int[]) __autoOptOut[3];
        final ColorStateList handleTintNormal = (ColorStateList) __autoOptOut[4];
        final ColorStateList handleTintActive = (ColorStateList) __autoOptOut[5];
        final Runnable[] armDrag = (Runnable[]) __autoOptOut[6];
        __jinHost.autoOpt667_1(armDrag, curIndex, dragging, fromIndex, handle, handleTintActive, wrap);
        handle.setOnTouchListener((v, e) -> {
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downRawY[0] = e.getRawY();
                    __jinHost.autoOpt672_0(armDrag, dragging, handle);
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    return __jinHost.autoOpt742_0(e, handle, wrap, dragging, downRawY, curIndex, armDrag);
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    return __jinHost.autoOpt742_1(handle, wrap, dragging, fromIndex, curIndex, handleTintNormal, armDrag);
                }
                default:
                    return false;
            }
        });
    }

    String quickPanelRowText(String id) {
        if ("tomb".equals(id)) {
            // 标记形式：即停 + 当前方式，例如 v2 → 即停V2
            String mode = TombConfig.tombMode(__jinHost);
            return mode.isEmpty() ? "即停" : "即停" + mode.toUpperCase(java.util.Locale.ROOT);
        }
        if ("whitelist".equals(id)) {
            return "白名单";
        }
        if ("tomb_exempt".equals(id)) {
            return "不执行即停";
        }
        if ("hidden".equals(id)) {
            return "隐藏应用";
        }
        switch (id) {
            case "swipe_freeze":
                return __jinHost.channelActionName("划卡");
            case "lock_freeze":
                return __jinHost.channelActionName("锁屏");
            case "bg_freeze":
                return "后台定时";
            case "tomb_lite":
                // 面板里只留「列表即停」，Lite 与来源都放到「＋」选择器里显示
                return "列表即停";
            default:
                return __jinHost.quickPanelItemText(id).toString();
        }
    }


    String quickPanelItemTextTuning(String id) {
        switch (id) {
            case "icon_size":
                return "应用图标大小";
            case "columns":
                return "列数";
            case "fab_size":
                return "压制按钮大小";
            case "fab_dx":
                return "压制按钮左右偏移";
            case "fab_dy":
                return "压制按钮距底部";
            case "fab_alpha":
                return "透明度";
            case "gesture_up":
                return "上滑全屏手势触发距离";
            case "gesture_down":
                return "下滑半屏手势触发距离";
            case "edge_left":
                return "屏幕左边缘靠内触发手势距离";
            case "edge_right":
                return "屏幕右边缘靠内触发手势距离";
            case "wp_dim":
                return "主题界面弹窗明暗度";
            case "wp_blur":
                return "壁纸模糊度";
            default:
                return null;
        }
    }

    void rebuildQuickPanelContentInner() {
        if (__jinHost.quickPanelContent == null) {
            return;
        }
        List<String> items = __jinHost.quickPanelItems();
        if (items.isEmpty()) {
            // 已经是空态就不再重建：切「移除 / 排序」并不改变空态内容，
            // 反复重建会让「面板为空」先按顶对齐画一帧、再落回居中（用户看到闪一下）
            if (__jinHost.quickPanelContent.getChildCount() == 1
                    && "qp_empty".equals(__jinHost.quickPanelContent.getChildAt(0).getTag())) {
                __jinHost.applySettingsFontScale(__jinHost.quickPanelRootView, __jinHost.settingsFontPct());
                return;
            }
            __jinHost.quickPanelContent.removeAllViews();
            // 空态与「冻结名单为空」同一套：图标 + 标题 + 提示语 + 添加入口
            final View empty = __jinHost.quickPanelEmptyView();
            empty.setTag("qp_empty");
            __jinHost.quickPanelContent.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            __jinHost.autoOpt686_3(empty);
            __jinHost.applySettingsFontScale(__jinHost.quickPanelRootView, __jinHost.settingsFontPct());
            return;
        }
        __jinHost.quickPanelContent.removeAllViews();
        for (String id : items) {
            __jinHost.quickPanelContent.addView(__jinHost.quickPanelRow(id));
        }
        // 快面板字体与设置页共用同一档缩放（新建的行也要跟着缩放）
        __jinHost.applySettingsFontScale(__jinHost.quickPanelRootView, __jinHost.settingsFontPct());
    }

    void showQuickPanelAddPicker() {
        // 添加选择器与快面板占同一片区域（顶边同沿），叠着会完全盖住面板（用户反馈
        // 「快面板和添加的项目太靠近」）：打开选择器前先收起快面板，关闭后按未展开态重开
        final boolean qpWasShowing = __jinHost.quickPanelDialog != null;
        // 宽度按快面板卡片量下来（用户口径 2026-12-10：添加框要和快面板一样宽）：
        // 不能走 settingsDialogWidth()，设置页这一趟没开过时它会掉回 defaultDialogWidth，窄一截
        int qpCardWidth = 0;
        if (qpWasShowing) {
            android.view.Window qw = __jinHost.quickPanelDialog.getWindow();
            if (qw != null && qw.getAttributes().width > 0) {
                qpCardWidth = qw.getAttributes().width - Ui.dp(__jinHost, 12) * 2;
            }
            __jinHost.quickPanelDialog.dismiss();
        }
        if (qpCardWidth <= 0) {
            qpCardWidth = __jinHost.homeSearchCardWidth();
        }
        final int pickerCardWidth = qpCardWidth;
        // 以落盘顺序为基准（含当前形态不显示的条目，避免确定时被裁掉）
        final List<String> current = __jinHost.rawQuickPanelItems();
        final Set<String> checked = new LinkedHashSet<>(current);
        LinearLayout col = __jinHost.createVerticalBox();
        int side = Ui.dp(__jinHost, 16);
        col.setPadding(side, Ui.dp(__jinHost, 2), side, Ui.dp(__jinHost, 2));

        __jinHost.fillQuickPanelAddList(col, checked);

        android.widget.ScrollView sv = new android.widget.ScrollView(__jinHost);
        sv.addView(col);
        __jinHost.autoOpt662_0(checked, current, pickerCardWidth, qpWasShowing, sv);
    }

    String quickPanelItemTextUi(String id) {
        switch (id) {
            case "default_form":
                return __jinHost.panelMode ? "默认半屏列表" : "默认全屏列表";
            case "height_adjust":
                return "面板未展开高度调节";
            case "show_name":
                return "显示应用名称";
            case "recent_icons":
                return "列表显示最近打开应用";
            case "unfrozen_recents":
                return "悬浮显示已解冻应用";
            case "hide_toasts":
                return "去掉 toast 提示";
            case "dismiss":
                return __jinHost.dismissRowLabel();
            case "hide_tab_row":
                return __jinHost.hideTabRowLabel();
            case "batch_tab_only":
                return __jinHost.batchTabOnlyLabel();
            case "panel_handle":
                return "半屏高度小白条调节";
            case "hide_status_bar":
                return "隐藏半屏的状态栏";
            case "hide_recents":
                return "隐藏最近任务卡片";
            case "quick_remove":
                return "批量移除应用";
            case "gesture_enabled":
                return "长按列表空白处手势";
            case "quick_panel_enabled":
                return "底栏空白处长按";
            case "edge_only":
                return "仅在屏幕边缘触发上下滑";
            default:
                return null;
        }
    }

    boolean applyQuickPanelChannelToggle(String id, boolean on) {
        if (ShizukuQuickPanel.apply(__jinHost, id, on)) {
            return true;
        }
        switch (id) {
        case "swipe_freeze": {
            LspFreezePrefs.setEnabled(__jinHost, on);
            if (on) {
                com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(
                        __jinHost.rootFastUiController.rfSwipeRow,
                        __jinHost.rootFastUiController.rfSwipeChild);
            }
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "lock_freeze": {
            LspFreezePrefs.setLockEnabled(__jinHost, on);
            if (on) {
                com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(
                        __jinHost.rootFastUiController.rfLockRow,
                        __jinHost.rootFastUiController.rfLockChild);
            }
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "bg_freeze": {
            LspFreezePrefs.setBgFreezeEnabled(__jinHost, on);
            if (on) {
                com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, false);
                __jinHost.rootFastSettingsController.closeRootFastControlRow(
                        __jinHost.rootFastUiController.rfBgRow,
                        __jinHost.rootFastUiController.rfBgChild);
            }
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "silent_open": {
            LspFreezePrefs.setSilentOpenEnabled(__jinHost, on);
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "block_notify": {
            LspFreezePrefs.setBlockFrozenNotifyEnabled(__jinHost, on);
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "launcher_show": {
            LspFreezePrefs.setLauncherShowEnabled(__jinHost, on);
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "auto_jump": {
            LspFreezePrefs.setLinkThawEnabled(__jinHost, on);
            LspFreezePrefs.setJumpThawEnabled(__jinHost, on);
            LspFreezePrefs.setShortcutThawEnabled(__jinHost, on);
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "rf_swipe": {
            com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost, on);
            if (on) {
                LspFreezePrefs.setEnabled(__jinHost, false);
                __jinHost.lspSettingsController.closeLspControlRow(
                        __jinHost.lspUiController.lspSwipeNameBox,
                        __jinHost.lspUiController.lspSwipeChildBox);
            }
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "rf_lock": {
            com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost, on);
            if (on) {
                LspFreezePrefs.setLockEnabled(__jinHost, false);
                __jinHost.lspSettingsController.closeLspControlRow(
                        __jinHost.lspUiController.lspLockNameBox,
                        __jinHost.lspUiController.lspLockChildBox);
            }
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "rf_bg": {
            com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost, on);
            if (on) {
                LspFreezePrefs.setBgFreezeEnabled(__jinHost, false);
                __jinHost.lspSettingsController.closeLspControlRow(
                        __jinHost.lspUiController.lspBgNameBox,
                        __jinHost.lspUiController.lspBgChildBox);
            }
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "rf_instant": {
            com.jin.freeze.core.auth.root.RootFastLite.setInstantStopEnabled(__jinHost, on);
            if (on) {
                __jinHost.tombLiteController.clearTombModeForRootFlash();
            }
            __jinHost.rebindCells();
            FreezeSync.syncAsync(__jinHost);
            break;
        }
        case "sz_instant": {
            com.jin.freeze.core.shizuku.ShizukuLite.setInstantStopEnabled(__jinHost, on);
            __jinHost.rebindCells();
            com.jin.freeze.core.shizuku.ShizukuLite.syncAsync(__jinHost);
            break;
        }
            default:
                return false;
        }
        return true;
    }


    String quickPanelItemTextMore(String id) {
        switch (id) {
            case "tomb":
                return "即停运行列表";
            case "tomb_exempt":
                return "不执行即停机制";
            case "whitelist":
                return "白名单列表";
            case "hidden":
                return "隐藏应用列表";
            case "pair":
                return "关联应用";
            case "running_cpu":
                return "CPU";
            case "running_mem":
                return "运存";
            case "audit":
                return "耗电审计";
            case "stats":
                return "压解记录";
            case "battery":
                return "设备电量";
            case "select":
                return "多选";
            case "tab_settings":
                return "分组设定";
            case "theme_icon":
                return "列表应用图标";
            case "icon_style":
                return __jinHost.iconStyleEntryText();
            case "keep_icon":
                return __jinHost.keepIconEntryText();
            case "white_pos":
                return __jinHost.whiteBadgePosText();
            case "backup":
                return "备份";
            case "restore":
                return "恢复";
            case "about":
                return "关于凚";
            case "credits":
                return "致谢名单";
            case "donate":
                return "捐赠开发者";
            default:
                return null;
        }
    }


    void quickPanelRunEntry(String id) {
        switch (id) {
            case "tomb_lite":
                // 快面板里没有那一行可原地刷新，传 null（okSetValue 对 null 行是空操作）
                __jinHost.tombLiteController.showTombLiteDialog(null);
                break;
            case "tab_settings":
                __jinHost.prefs().edit().putBoolean(__jinHost.KEY_SETTINGS_TAB_COLLAPSED, false).apply();
                __jinHost.showLayoutDialog();
                break;
            case "theme_icon":
                __jinHost.showIconThemeDialog();
                break;
            case "icon_style":
                __jinHost.showIconStyleDialog();
                break;
            case "keep_icon":
                __jinHost.openKeepIconWithHint();
                break;
            case "white_pos":
                __jinHost.showWhiteBadgePosDialog();
                break;
            case "backup":
                __jinHost.showBackup();
                break;
            case "restore":
                __jinHost.showRestore();
                break;
            case "about":
                __jinHost.showAboutDialog();
                break;
            case "credits":
                __jinHost.showThanksDialog();
                break;
            case "donate":
                __jinHost.showDonateDialog();
                break;
            case "running_cpu":
            case "running_mem":
                // 小卡本身就在快面板里展示，点卡片进半屏看全部
                __jinHost.startActivity(new android.content.Intent(__jinHost, RunningAppsActivity.class));
                break;
            case "audit":
                __jinHost.startActivity(new android.content.Intent(__jinHost, PowerAuditActivity.class));
                break;
            default:
                break;
        }
    }

    View quickPanelHiddenSummary() {
        return __jinHost.buildIconGridSummary(__jinHost.hiddenListKeys(), "未添加");
    }

    int quickPanelSurfaceAlphaValue() {
        return Math.round(255f * (100 - __jinHost.quickPanelSurfacePct()) / 100f);
    }


    void autoOpt649_3() {
        // 新开的面板一律按记忆高度/默认高度显示，没有单独的展开态
        // 全屏快面板是从列表调起的浮层：设置页还开着就先关掉，
        // 否则快面板和「白名单/关联应用」来回切时，自动隐藏逻辑会把设置页重新弹出来
        if (!__jinHost.panelMode) {
            Ui.dismissSettingsHost();
            if (__jinHost.settingsDialog != null) {
                __jinHost.settingsDialog.dismiss();
                __jinHost.settingsDialog = null;
            }
        }
    }

    void autoOpt672_0(final Runnable[] armDrag, final boolean[] dragging, final ImageView handle) {
        dragging[0] = false;
        // 按住手柄时别让外层 ScrollView 抢走滑动，否则拖动会变成滚面板
        ViewParent vpHold = handle.getParent();
        while (vpHold != null) {
            vpHold.requestDisallowInterceptTouchEvent(true);
            if (vpHold == __jinHost.quickPanelScroll) {
                break;
            }
            vpHold = vpHold.getParent();
        }
        // 按住不动 180ms 也立刻进入拖动，不等第一个 MOVE
        handle.postDelayed(armDrag[0], 180);
    }


    void autoOpt667_1(final Runnable[] armDrag, final int[] curIndex, final boolean[] dragging, final int[] fromIndex, final ImageView handle, final ColorStateList handleTintActive, final LinearLayout wrap) {
        armDrag[0] = () -> {
            if (dragging[0]) {
                return;
            }
            dragging[0] = true;
            fromIndex[0] = Math.max(0, __jinHost.quickPanelContent.indexOfChild(wrap));
            curIndex[0] = fromIndex[0];
            wrap.setTranslationZ(Ui.dp(__jinHost, 6));
            handle.setImageTintList(handleTintActive);
            handle.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS,
                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        };
    }


    void autoOpt663_3(final String id, final TextView name, final LinearLayout.LayoutParams nlp, final LinearLayout row) {
        nlp.weight = 0f;
        name.setLayoutParams(nlp);
        View summary;
        if ("tomb".equals(id)) {
            summary = __jinHost.quickPanelTombSummary();
        } else if ("tomb_exempt".equals(id)) {
            summary = __jinHost.quickPanelTombExemptSummary();
        } else if ("whitelist".equals(id)) {
            summary = __jinHost.quickPanelWhitelistSummary();
        } else if ("hidden".equals(id)) {
            summary = __jinHost.quickPanelHiddenSummary();
        } else {
            summary = __jinHost.quickPanelPairSummary();
        }
        row.addView(summary, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    void autoOpt675_4(final android.app.Dialog dialog, final int height, final int lpX, final int lpY, final int maxBottom, final int maxH, final int shadowPad, final android.view.Window w, final int width) {
        int maxY = maxBottom - maxH - shadowPad - __jinHost.statusBarHeightPx();
        int fixedTopY = __jinHost.panelMode
                ? Math.max(-shadowPad, Math.min(lpY, maxY))
                : Math.max(__jinHost.quickPanelExpandedTopLimitY(shadowPad), Math.min(lpY, maxY));
        __jinHost.quickPanelFixedTopY = fixedTopY;
        __jinHost.quickPanelBaseY = lpY;
        int curMaxY = maxBottom - height - shadowPad - __jinHost.statusBarHeightPx();
        int curY = __jinHost.panelMode
                ? Math.max(-shadowPad, Math.min(lpY, curMaxY))
                : Math.max(__jinHost.quickPanelExpandedTopLimitY(shadowPad), Math.min(lpY, curMaxY));
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        lp.width = width + shadowPad * 2;
        __jinHost.autoOpt653_1(fixedTopY, lp, lpX, maxH, shadowPad);
        lp.dimAmount = 0f;
        w.setAttributes(lp);
        __jinHost.applyQuickPanelFrame(dialog, height, curY, shadowPad);
    }

    void autoOpt653_1(final int fixedTopY, final android.view.WindowManager.LayoutParams lp, final int lpX, final int maxH, final int shadowPad) {
        // 窗口一次性铺到最大高度，向上多吃状态栏时同步补 inset（内容由壳 padding 顶回）
        lp.height = maxH + shadowPad * 2 + __jinHost.barCoverInset;
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = lpX;
        lp.y = fixedTopY;
        // Ui.roundDialog 内部 dimLikeSheet 又补了窗口 dim：设置页/快面板改由宿主 scrim 压暗，
        // 这里必须清掉，否则 dim 盖住状态栏、图标又被刷白（scrim 与 dim 也会叠成双倍深）
        lp.flags &= ~android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND;
    }

    void autoOpt730_0(final LinearLayout col, final FreezeListActivity.PairGroup g, final LinearLayout line, final ImageView linkIcon, final int size) {
        LinearLayout.LayoutParams linkLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 12));
        linkLp.leftMargin = Ui.dp(__jinHost, 2);
        linkLp.rightMargin = Ui.dp(__jinHost, 4);
        line.addView(linkIcon, linkLp);

        // 副应用侧只显示关联的图标，不再写「xx（主） → xx（副）」描述
        for (String sub : g.subs()) {
            ImageView subIcon = new ImageView(__jinHost);
            Drawable subD = __jinHost.quickPanelIconFor(sub);
            subIcon.setImageDrawable(Ui.iconOrFallback(__jinHost, subD));
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(size, size);
            subLp.rightMargin = Ui.dp(__jinHost, 2);
            line.addView(subIcon, subLp);
        }
        col.addView(line);
    }

    void autoOpt681_0(final Object[] __autoOptOut) {
        final boolean[] dragging = {false};
        final float[] downRawY = {0f};
        final int[] fromIndex = {0};
        final int[] curIndex = {0};
        final ColorStateList handleTintNormal =
                ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary));
        final ColorStateList handleTintActive =
                ColorStateList.valueOf(Ui.color(__jinHost, R.color.blue));
        // 拖起反馈：整行浮起 + 手柄变蓝 + 震动（与设置页分组排序同一套手感）
        final Runnable[] armDrag = new Runnable[1];
        __autoOptOut[0] = dragging;
        __autoOptOut[1] = downRawY;
        __autoOptOut[2] = fromIndex;
        __autoOptOut[3] = curIndex;
        __autoOptOut[4] = handleTintNormal;
        __autoOptOut[5] = handleTintActive;
        __autoOptOut[6] = armDrag;
    }

    void autoOpt681_2(final String id, final Object[] __autoOptOut) {
        LinearLayout wrap = __jinHost.createVerticalBox();

        LinearLayout row = __jinHost.createHorizontalBox();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(__jinHost, 6), 0, Ui.dp(__jinHost, 6));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 18));
        iconLp.rightMargin = Ui.dp(__jinHost, 8);
        row.addView(__jinHost.quickPanelRowIcon(id), iconLp);
        TextView name = Ui.text(__jinHost, __jinHost.quickPanelRowText(id), 13, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        __autoOptOut[0] = wrap;
        __autoOptOut[1] = row;
        __autoOptOut[2] = name;
    }

    void autoOpt726_3(final int lpY, final View root, final int screenH, final int shadowPad, final Object[] __autoOut_autoOpt726_3) {
        __jinHost.applyQuickPanelSurfaceAlpha(root);
        root.post(() -> __jinHost.applyQuickPanelSurfaceAlpha(root));
        // 快面板拖动时窗口尺寸保持固定（对齐半屏列表：只改内部卡片高度），
        // 否则每帧 setAttributes 都会触发系统窗口 relayout / surface 重建，来回拖动 CPU 暴涨。
        int limit = __jinHost.bottomBarTopPx();
        int maxBottom = limit > 0 ? limit - Ui.dp(__jinHost, 8) : screenH;
        int maxH;
        if (__jinHost.panelMode && limit > 0) {
            int topPx = lpY + shadowPad + (__jinHost.statusBarHidden ? 0 : __jinHost.statusBarHeightPx());
            maxH = Math.max(Ui.dp(__jinHost, 170), maxBottom - topPx);
        } else {
            maxH = __jinHost.quickPanelExpandHeightPx();
        }
        int minH = Math.min(Ui.dp(__jinHost, 250),
                Math.max(Ui.dp(__jinHost, 170), maxH));
        maxH = Math.max(minH, maxH);
        __autoOut_autoOpt726_3[0] = maxBottom;
        __autoOut_autoOpt726_3[1] = maxH;
    }

    void autoOpt677_4(final android.widget.ImageButton addBtn, final android.widget.ImageButton cancelBtn, final android.widget.ImageButton doneBtn, final android.widget.ImageButton moreBtn, final android.widget.ImageButton removeBtn, final FrameLayout root, final android.widget.ImageButton sortBtn, final LinearLayout top) {
        top.addView(cancelBtn);
        // 标题行固定高度 + 下边距：
        // 1) 右上角图标显隐（⋮ / 排序移除加号 / 打勾 X）不再改变行高，点 ⋮ 时面板不会整体抖一下；
        // 2) 标题与第一条目之间留出呼吸空间（用户反馈贴得太近）
        LinearLayout.LayoutParams topLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(__jinHost, 28));
        LinearLayout content = __jinHost.createVerticalBox();
        topLp.bottomMargin = Ui.dp(__jinHost, 6);
        content.addView(top, topLp);

        android.widget.ScrollView sv = __jinHost.buildQuickPanelScrollArea(content, root);
        final android.app.Dialog[] qpHolder = new android.app.Dialog[1];
        final int qpShadowPad = Ui.dp(__jinHost, 12);

        // 快面板不再提供展开/折叠切换与「面板未展开高度」滑块，也不做单独的底栏：
        // 小白条放在页内底部，沿用半屏面板同款 22dp 热区 + 36x4dp 白色横条。
        LinearLayout qpToggleRow = __jinHost.createHorizontalBox();
        __jinHost.autoOpt674_4(addBtn, cancelBtn, doneBtn, moreBtn, qpHolder, qpShadowPad, qpToggleRow, removeBtn, root, sortBtn, sv, top);
    }

    void autoOpt674_4(final android.widget.ImageButton addBtn, final android.widget.ImageButton cancelBtn, final android.widget.ImageButton doneBtn, final android.widget.ImageButton moreBtn, final android.app.Dialog[] qpHolder, final int qpShadowPad, final LinearLayout qpToggleRow, final android.widget.ImageButton removeBtn, final FrameLayout root, final android.widget.ImageButton sortBtn, final android.widget.ScrollView sv, final LinearLayout top) {
        // 小白条贴 22dp 热区底部：相比原先垂直居中下移 9dp，视觉横条更靠卡片下沿
        qpToggleRow.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        qpToggleRow.setContentDescription("拖动调节快面板高度");
        View qpDragHandle = new View(__jinHost);
        qpDragHandle.setBackgroundResource(R.drawable.bg_sheet_handle);
        // 比小灰字体更淡一档的中性灰，视觉更轻不抢眼；未拖动时再降到 28% 透明，按住拖动恢复 100%
        qpDragHandle.setBackgroundTintList(ColorStateList.valueOf(0xFFB4BAC2));
        final float qpHandleIdleAlpha = 0.28f;
        __jinHost.refactorStep575(root, top, addBtn, removeBtn, sortBtn, moreBtn, doneBtn, cancelBtn, sv, qpHolder, qpToggleRow, qpDragHandle, qpHandleIdleAlpha);

        // 与设置页相同的容器结构：外层留阴影空间，内容按圆角裁切
        FrameLayout shell = new FrameLayout(__jinHost);
        shell.setClipChildren(false);
        shell.setClipToPadding(false);
        shell.setPadding(qpShadowPad, qpShadowPad, qpShadowPad, qpShadowPad);
        __jinHost.refactorStep584(root, top, sv, qpHolder, qpToggleRow, shell);
    }

    void refactorStep575(FrameLayout root, LinearLayout top, final android.widget.ImageButton addBtn, final android.widget.ImageButton removeBtn, final android.widget.ImageButton sortBtn, final android.widget.ImageButton moreBtn, final android.widget.ImageButton doneBtn, final android.widget.ImageButton cancelBtn, final android.widget.ScrollView sv, final android.app.Dialog[] qpHolder, LinearLayout qpToggleRow, final View qpDragHandle, float qpHandleIdleAlpha) {
qpDragHandle.setAlpha(qpHandleIdleAlpha);
qpToggleRow.addView(qpDragHandle, new LinearLayout.LayoutParams(
        Ui.dp(__jinHost, 36), Ui.dp(__jinHost, 4)));
FrameLayout.LayoutParams qpToggleLp = new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(__jinHost, 22),
        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
root.addView(qpToggleRow, qpToggleLp);
qpToggleRow.setOnTouchListener(__jinHost.createQuickPanelDragListener(
        root, top, sv, qpToggleRow, qpHolder, qpDragHandle, qpHandleIdleAlpha));

__jinHost.configureQuickPanelModeActions(addBtn, removeBtn, sortBtn, moreBtn, doneBtn, cancelBtn, sv);
    }

    void refactorStep584(FrameLayout root, LinearLayout top, final android.widget.ScrollView sv, final android.app.Dialog[] qpHolder, LinearLayout qpToggleRow, FrameLayout shell) {
// 窗口固定为最大高度后，卡片上方是透明留白：吞掉那里的触摸，避免串到下层页面
shell.setClickable(true);
shell.addView(root, new FrameLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

android.app.Dialog dialog = __jinHost.createQuickPanelDialog(root, shell, qpHolder);
// 内容先构建好，按默认高度显示；高度由底部小白条自由拖动调整。
__jinHost.rebuildQuickPanelContent();
// 压暗在 show 前一瞬挂上：Activity 层 scrim 管背景压暗 + 状态栏图标，替代窗口 dim
__jinHost.showPanelScrim();
__jinHost.refactorStep552(root, top, sv, qpToggleRow, dialog);
    }

    void autoOpt711_2(final LinearLayout box, final ImageView icon, final Object[] __autoOut_autoOpt711_2) {
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(__jinHost, 56), Ui.dp(__jinHost, 56)));

        TextView title = Ui.text(__jinHost, "面板为空", 15, Ui.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Ui.dp(__jinHost, 10);
        box.addView(title, titleLp);

        TextView hint = Ui.text(__jinHost, "点击右上角的 ⋮ 添加面板", 12, Ui.TEXT_SECONDARY, false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = Ui.dp(__jinHost, 11);
        box.addView(hint, hintLp);

        TextView add = Ui.text(__jinHost, "＋ 添加面板", 13, Ui.BLUE, true);
        __autoOut_autoOpt711_2[0] = add;
    }

    void autoOpt738_0(final android.app.Dialog dialog, final android.app.Dialog[] qpHolder, final FrameLayout root) {
        __jinHost.quickPanelRootView = root;
        qpHolder[0] = dialog;
        dialog.setOnDismissListener(d -> {
            Ui.unregisterSheetCard(dialog);
            if (__jinHost.quickPanelDialog == dialog) {
                __jinHost.quickPanelDialog = null;
                __jinHost.quickPanelRootView = null;
                __jinHost.quickPanelContent = null;
                __jinHost.quickPanelScroll = null;
                __jinHost.quickPanelRemoveMode = false;
                __jinHost.quickPanelSortMode = false;
                __jinHost.quickPanelSortSnapshot = null;
            }
            // 快面板关闭：撤掉宿主 Activity 上的压暗层，状态栏图标恢复常态
            __jinHost.hidePanelScrim();
        });
        // 液态皮肤：窗口底透明，面板卡片自己带流动色光（玻璃只留薄雾）
        Ui.attachLiquidBg(dialog);
    }

    void refactorStep552(FrameLayout root, LinearLayout top, final android.widget.ScrollView sv, LinearLayout qpToggleRow, final android.app.Dialog dialog) {
// 快面板里的同款滑块也照这个排布（数字在滑块右端）
__jinHost.restyleSliderValueRows(root);
dialog.show();
// 显示位置完全按设置页那套规则：半屏贴半屏上沿、全屏用设置页的记忆偏移
__jinHost.applyQuickPanelGeometry(dialog, root);
__jinHost.restoreQuickPanelSavedHeight(dialog, root, top, sv, qpToggleRow);
final android.view.Window qw = dialog.getWindow();
// 小屏 / 状态栏 inset 与窗口内容区有差值时，按卡片真实位置再夹一次底边，
// 避免记住的高度超出底栏上沿被窗口裁掉（底栏与小白条消失）。
root.post(() -> clampQuickPanelBottom(dialog, root, top, sv, qpToggleRow));
root.postDelayed(() -> clampQuickPanelBottom(dialog, root, top, sv, qpToggleRow), 120);
// 快面板不支持拖动布局：位置由「默认位置 + 记忆偏移」固定决定
// 部分 ROM 会在首帧后把系统对话框的窗口底板重铺回不透明：这里再压一次窗口背景并重刷，
// 快面板与设置页共用同一档透明度（「设置页与快面板透明度」）
root.post(() -> {
    if (qw != null) {
        qw.setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
    }
    __jinHost.applyQuickPanelSurfaceAlpha(root);
    __jinHost.applyQuickPanelSurfaceAlpha(dialog);
});
    }

    void autoOpt684_3(final FreezeListActivity.PairGroup g, final LinearLayout line, final ImageView mainIcon, final int size, final Object[] __autoOut_autoOpt684_3) {
        Drawable mainD = __jinHost.quickPanelIconFor(g.main);
        mainIcon.setImageDrawable(Ui.iconOrFallback(__jinHost, mainD));
        line.addView(mainIcon, new LinearLayout.LayoutParams(size, size));

        // 组状态：任一方被隐藏 → 红叉；手动暂停 → 双竖杠；正常 → 链环
        boolean hiddenPaused = __jinHost.groupHiddenPaused(g);
        boolean enabled = g.enabled();
        ImageView linkIcon = new ImageView(__jinHost);
        if (hiddenPaused) {
            // 不打 tint，保留图标本身的红色，明确「是隐藏导致的暂停」
            linkIcon.setImageResource(R.drawable.ic_qp_link_off);
        } else if (!enabled) {
            linkIcon.setImageResource(R.drawable.ic_qp_pause);
            linkIcon.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary)));
        } else {
            linkIcon.setImageResource(R.drawable.ic_qp_link);
            linkIcon.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary)));
        }
        __autoOut_autoOpt684_3[0] = linkIcon;
    }

    void autoOpt686_3(final View empty) {
        // 内容撑满滚动视口，让这一屏提示垂直居中（撑满后不会被裁：内容本身不超出视口）
        // 视口高度已知就当场设好，不等下一帧，避免空态先贴顶再居中
        if (__jinHost.quickPanelScroll != null && __jinHost.quickPanelScroll.getHeight() > 0) {
            ViewGroup.LayoutParams lp = empty.getLayoutParams();
            lp.height = __jinHost.quickPanelScroll.getHeight();
            empty.setLayoutParams(lp);
        } else {
            __jinHost.quickPanelContent.post(() -> {
                if (__jinHost.quickPanelScroll == null || empty.getParent() == null) {
                    return;
                }
                int h = __jinHost.quickPanelScroll.getHeight();
                ViewGroup.LayoutParams lp = empty.getLayoutParams();
                if (h > 0 && lp.height != h) {
                    lp.height = h;
                    empty.setLayoutParams(lp);
                }
            });
        }
    }

    boolean autoOpt740_3(String id) {
        if ("battery".equals(id)) {
            return false;
        }
        if ("stats".equals(id)) {
            return true;
        }
        return !(corePanelHidden(id) || monitorPanelHidden(id));
    }

    boolean autoOpt740_2(String id) {
        return !(corePanelHidden(id) || "pair".equals(id) || monitorPanelHidden(id));
    }

    Boolean autoOpt741_1(String id) {
        Boolean szState = ShizukuQuickPanel.state(__jinHost, id);
        if (szState != null) {
            return szState;
        }
        switch (id) {
            case "swipe_freeze":
                return LspFreezePrefs.enabled(__jinHost);
            case "lock_freeze":
                return LspFreezePrefs.lockEnabled(__jinHost);
            case "bg_freeze":
                return LspFreezePrefs.bgFreezeEnabled(__jinHost);
            case "silent_open":
                return LspFreezePrefs.silentOpenEnabled(__jinHost);
            case "block_notify":
                return LspFreezePrefs.blockFrozenNotifyEnabled(__jinHost);
            case "launcher_show":
                return LspFreezePrefs.launcherShowEnabled(__jinHost);
            case "auto_jump":
                return LspFreezePrefs.linkThawEnabled(__jinHost)
                        && LspFreezePrefs.jumpThawEnabled(__jinHost)
                        && LspFreezePrefs.shortcutThawEnabled(__jinHost);
            case "rf_swipe":
                return com.jin.freeze.core.auth.root.RootFastLite.swipeEnabled(__jinHost);
            case "rf_lock":
                return com.jin.freeze.core.auth.root.RootFastLite.lockEnabled(__jinHost);
            case "rf_bg":
                return com.jin.freeze.core.auth.root.RootFastLite.bgEnabled(__jinHost);
            case "rf_instant":
                return com.jin.freeze.core.auth.root.RootFastLite.instantStopEnabled(__jinHost);
            case "quick_panel_enabled":
                return __jinHost.quickPanelEnabled;
            default:
                return null;
        }
    }

    void autoOpt686_1(final float density, final android.app.Dialog dialog, final View root, final int screenH, final int screenW, final int shadowPad, final int width, final Object[] __autoOut_autoOpt686_1) {
        int insetDp = Math.round((screenW - width) / density);
        int defaultX = (screenW - width) / 2 - shadowPad;
        int defaultY = __jinHost.quickPanelCollapsedDefaultY(shadowPad);
        int height = __jinHost.openDialogHeightPx();

        int lpX;
        int lpY;
        if (__jinHost.panelMode) {
            lpX = defaultX;
            lpY = __jinHost.panelDialogY(shadowPad);
        } else {
            lpX = __jinHost.clampInt(defaultX + __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_LAYOUT_DX), 0),
                    -shadowPad, Math.max(-shadowPad, screenW - width - shadowPad));
            lpY = __jinHost.clampInt(defaultY + __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_LAYOUT_DY), 0),
                    defaultY, Math.max(defaultY, screenH - height - shadowPad));
        }

        Ui.roundDialog(dialog, root, insetDp, height);
        __autoOut_autoOpt686_1[0] = height;
        __autoOut_autoOpt686_1[1] = lpX;
        __autoOut_autoOpt686_1[2] = lpY;
    }

    int autoOpt740_1(String id) {
        switch (id) {
            case "pair":
                return R.drawable.ic_pair_link;
            case "rf_swipe":
            case "rf_lock":
            case "rf_bg":
            case "rf_instant":
                return R.drawable.ic_plan_time;
            case "sz_instant":
                return R.drawable.ic_qp_shizuku;
            case "block_notify":
                return R.drawable.ic_notify_off;
            case "launcher_show":
                return R.drawable.ic_action_home;
            case "auto_jump":
                return R.drawable.ic_qp_link;
            case "select":
                return R.drawable.ic_check_badge;
            case "theme_icon":
                return R.drawable.ic_launcher;
            case "icon_style":
                return R.drawable.ic_action_edit;
            case "keep_icon":
                return R.drawable.ic_action_home;
            case "white_pos":
                return R.drawable.ic_action_tag;
            case "backup":
                return R.drawable.ic_download;
            case "about":
                return R.drawable.ic_action_app_info;
            case "credits":
                return R.drawable.ic_action_tag;
            case "donate":
                return R.drawable.ic_action_run;
        }
        return 0;
    }

    boolean autoOpt742_0(android.view.MotionEvent e, ImageView handle, LinearLayout wrap, boolean[] dragging, float[] downRawY, int[] curIndex, Runnable[] armDrag) {
        if (!dragging[0]
                && Math.abs(e.getRawY() - downRawY[0]) > Ui.dp(__jinHost, 6)) {
            // 按住直接拖：不等计时器，立刻进入拖动
            handle.removeCallbacks(armDrag[0]);
            armDrag[0].run();
        }
        if (!dragging[0]) {
            return true;
        }
        float dy = e.getRawY() - downRawY[0];
        int rowH = Math.max(1, wrap.getHeight());
        int count = __jinHost.quickPanelContent.getChildCount();
        int from = __jinHost.quickPanelContent.indexOfChild(wrap);
        if (from < 0) {
            return true;
        }
        // 实时换位：被拖行越过相邻行中线，夹在中间的行立刻各让一格
        int to = __jinHost.clampInt(from + Math.round(dy / rowH), 0, count - 1);
        if (to != curIndex[0]) {
            __jinHost.autoOpt671_4(count, curIndex, from, rowH, to);
        }
        wrap.setTranslationY(dy);
        return true;
    }

    void autoOpt671_4(final int count, final int[] curIndex, final int from, final int rowH, final int to) {
        curIndex[0] = to;
        for (int i = 0; i < count; i++) {
            View child = __jinHost.quickPanelContent.getChildAt(i);
            float off = 0f;
            if (i != from) {
                if (to > from && i > from && i <= to) {
                    off = -rowH;
                } else if (to < from && i >= to && i < from) {
                    off = rowH;
                }
            }
            if (child.getTranslationY() != off) {
                child.setTranslationY(off);
            }
        }
    }

    void autoOpt662_0(final Set<String> checked, final List<String> current, final int pickerCardWidth, final boolean qpWasShowing, final android.widget.ScrollView sv) {
        AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setView(sv)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (d, w) -> {
                    // 原有顺序保留，新勾选的按选择器顺序追加
                    List<String> result = new ArrayList<>();
                    for (String id : current) {
                        if (checked.contains(id)) {
                            result.add(id);
                        }
                    }
                    for (String[] group : __jinHost.quickPanelCatalog()) {
                        for (int i = 1; i < group.length; i++) {
                            String id = group[i];
                            if (checked.contains(id) && !result.contains(id)
                                    && __jinHost.quickPanelAllowed(id)) {
                                result.add(id);
                            }
                        }
                    }
                    __jinHost.saveQuickPanelItems(result);
                })
                .create();
        __jinHost.autoOpt657_2(dialog, pickerCardWidth, qpWasShowing);
    }

    void autoOpt657_2(final AlertDialog dialog, final int pickerCardWidth, final boolean qpWasShowing) {
        __jinHost.autoOpt651_0(dialog, qpWasShowing);
        // 宽度对齐快面板卡片（applySettingsAlignment 给的是「设置页/默认」宽度，会窄一截）
        android.view.Window pw = dialog.getWindow();
        if (pw != null) {
            int pad = Ui.dp(__jinHost, 12);
            android.view.WindowManager.LayoutParams plp = pw.getAttributes();
            pw.setLayout(pickerCardWidth + pad * 2, plp.height);
        }
    }

    void autoOpt651_0(final AlertDialog dialog, final boolean qpWasShowing) {
        // 快面板收起过（打开选择器前）就按未展开态重开：无论确定还是取消
        if (qpWasShowing) {
            dialog.setOnDismissListener(d -> {
                if (__jinHost.quickPanelDialog == null && !__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                    __jinHost.showQuickPanel();
                }
            });
        }
        dialog.show();
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
        // 与设置页展开态同框：顶边钉在设置页顶沿、底边停在底栏上沿，内容超高在弹窗内滚动
        __jinHost.applyDialogExpandedBounds(dialog);
    }

    void autoOpt715_2(final Object[] __autoOut_autoOpt715_2) {
        // 卡片根用 FrameLayout：内容铺满整张卡片，小白条热区浮在底部，透明不挡内容显示
        FrameLayout root = new FrameLayout(__jinHost);
        __jinHost.refactorStep563(root);

        LinearLayout top = __jinHost.createHorizontalBox();
        top.setGravity(Gravity.CENTER_VERTICAL);
        // 与列表应用名同一个口径（#1F2329 / 常规字重），只保留字号差异
        final TextView qpTitle = Ui.text(__jinHost, "快面板", 15, Ui.TEXT_PRIMARY, false);
        top.addView(qpTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final android.widget.ImageButton addBtn = __jinHost.quickPanelIconBtn(R.drawable.ic_add, "添加");
        final android.widget.ImageButton removeBtn = __jinHost.quickPanelIconBtn(R.drawable.ic_minus, "移除");
        final android.widget.ImageButton sortBtn = __jinHost.quickPanelIconBtn(R.drawable.ic_drag_handle, "排序");
        final android.widget.ImageButton moreBtn = __jinHost.quickPanelIconBtn(R.drawable.ic_more_vert, "展开操作");
        // 「⋮」比旁边图标小一档
        moreBtn.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 18)));
        final android.widget.ImageButton doneBtn = __jinHost.quickPanelIconBtn(R.drawable.ic_check_badge, "完成");
        __autoOut_autoOpt715_2[0] = root;
        __autoOut_autoOpt715_2[1] = top;
        __autoOut_autoOpt715_2[2] = addBtn;
        __autoOut_autoOpt715_2[3] = removeBtn;
        __autoOut_autoOpt715_2[4] = sortBtn;
        __autoOut_autoOpt715_2[5] = moreBtn;
        __autoOut_autoOpt715_2[6] = doneBtn;
    }

    void refactorStep563(FrameLayout root) {
int side = Ui.dp(__jinHost, 16);
root.setPadding(side, Ui.dp(__jinHost, 4), side, Ui.dp(__jinHost, 4));
// 与设置面板同一套阴影：圆角 outline + elevation，外层 shell 留出绘制空间
boolean qpNight = (__jinHost.getResources().getConfiguration().uiMode
        & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
root.setElevation(Ui.dp(__jinHost, qpNight ? 18 : 10));
// 只保留四周淡淡的环境阴影，去掉主要落在下方的点光源阴影
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
    root.setOutlineSpotShadowColor(android.graphics.Color.TRANSPARENT);
}
    }

    void autoOpt680_4(final List<String> avail, final Set<String> checked, final LinearLayout col) {
        for (int i = 0; i < avail.size(); i++) {
            final String id = avail.get(i);
            LinearLayout row = __jinHost.createHorizontalBox();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(__jinHost, 3), 0, Ui.dp(__jinHost, 3));
            LinearLayout.LayoutParams pickIconLp = new LinearLayout.LayoutParams(
                    Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 18));
            pickIconLp.rightMargin = Ui.dp(__jinHost, 8);
            row.addView(__jinHost.quickPanelRowIcon(id), pickIconLp);
            TextView name = Ui.text(__jinHost, __jinHost.quickPanelItemText(id), 12, Ui.TEXT_SECONDARY, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(name, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final CheckBox cb = new CheckBox(__jinHost);
            cb.setClickable(false);
            cb.setFocusable(false);
            cb.setChecked(checked.contains(id));
            row.addView(cb, new LinearLayout.LayoutParams(Ui.dp(__jinHost, 36), Ui.dp(__jinHost, 36)));

            row.setOnClickListener(v -> {
                if (!checked.remove(id)) {
                    checked.add(id);
                }
                cb.setChecked(checked.contains(id));
            });
            col.addView(row);
        }
    }

    View autoOpt741_3(String id, LinearLayout wrap, LinearLayout row, TextView name) {
if ("running_cpu".equals(id) || "running_mem".equals(id)) {
            __jinHost.addQuickPanelRunningCard(row, name, id);
            wrap.setTag("qp_async_card");
            wrap.addView(row);
            return wrap;
        }
        if ("battery".equals(id)) {
            __jinHost.addQuickPanelBatteryCard(row, name);
            wrap.setTag("qp_async_card");
            wrap.addView(row);
            return wrap;
        }
        if ("audit".equals(id)) {
            __jinHost.addQuickPanelAuditCard(row, name);
            wrap.setTag("qp_async_card");
            wrap.addView(row);
            return wrap;
        }
        if ("stats".equals(id)) {
            __jinHost.addQuickPanelStatsCard(row, name);
            wrap.setTag("qp_async_card");
            wrap.addView(row);
            return wrap;
        }
        row.addView(Ui.text(__jinHost, "›", 15, Ui.TEXT_SECONDARY, false));
        row.setOnClickListener(v -> {
            __jinHost.dismissQuickPanel();
            __jinHost.quickPanelRunEntry(id);
        });
        wrap.addView(row);
        return wrap;
    }

    int autoOpt739_3(String id) {
        switch (id) {
            case "default_form":
                return __jinHost.panelMode ? R.drawable.ic_qp_half : R.drawable.ic_qp_full;
            case "show_name":
                return R.drawable.ic_qp_letter_a;
            case "hide_toasts":
                return R.drawable.ic_close;
            case "dismiss":
                return R.drawable.ic_qp_collapse;
            case "hide_tab_row":
                return R.drawable.ic_qp_letter_a_off;
            case "batch_tab_only":
            case "tab_settings":
                return R.drawable.ic_qp_crosshair;
            case "panel_handle":
                return R.drawable.ic_drag_handle;
            case "hide_status_bar":
                return R.drawable.ic_chevron_up;
            case "hide_recents":
                return R.drawable.ic_qp_recents_off;
            case "height_adjust":
                return R.drawable.ic_qp_half;
            case "recent_icons":
                return R.drawable.ic_qp_recents;
            case "unfrozen_recents":
                return R.drawable.ic_qp_recents;
            case "gesture_enabled":
                return R.drawable.ic_qp_hold;
            case "quick_panel_enabled":
                return R.drawable.ic_qp_hold_bar;
        }
        return 0;
    }

    Boolean autoOpt741_0(String id) {
        switch (id) {
            case "default_form":
                return __jinHost.prefs().getBoolean(__jinHost.KEY_FULLSCREEN_OPEN, true) != __jinHost.panelMode;
            case "show_name":
                return __jinHost.showName;
            case "hide_toasts":
                return __jinHost.hideToasts;
            case "dismiss":
                return __jinHost.panelDismissAfterFreeze;
            case "hide_tab_row":
                return __jinHost.hideTabRow;
            case "batch_tab_only":
                return __jinHost.batchCurrentTabOnly;
            case "panel_handle":
                return __jinHost.panelHandleEnabled;
            case "hide_status_bar":
                return __jinHost.panelHideStatusBar;
            case "hide_recents":
                return __jinHost.panelHideRecents;
            case "height_adjust":
                return __jinHost.prefs().getBoolean(__jinHost.KEY_LAYOUT_HEIGHT_ADJUST, false);
            case "recent_icons":
                return __jinHost.showRecentIcons;
            case "unfrozen_recents":
                return __jinHost.showUnfrozenRecents;
            case "quick_remove":
                return __jinHost.quickRemove;
            case "gesture_enabled":
                return __jinHost.gestureEnabled;
            case "edge_only":
                return __jinHost.gestureEdgeOnly;
            default:
                return null;
        }
    }

    View autoOpt741_2(String id, LinearLayout wrap, LinearLayout row, TextView name) {
        if (__jinHost.quickPanelRemoveMode) {
            __jinHost.addQuickPanelRemoveButton(row, id);
            wrap.addView(row);
            return wrap;
        }
        if (__jinHost.quickPanelSortMode) {
            __jinHost.addQuickPanelSortHandle(row, wrap);
            wrap.addView(row);
            return wrap;
        }

        // 分类按条目 id 判断，不依赖分组序号，选择器分组顺序调整不会影响行的行为
        if (__jinHost.quickPanelIsToggle(id)) {
            __jinHost.addQuickPanelToggleAction(row, id);
            wrap.addView(row);
            return wrap;
        }
        if (__jinHost.quickPanelIsGroup(id)) {
            wrap.addView(row);
            __jinHost.addQuickPanelGroupAction(row, wrap, id);
            return wrap;
        }
        if ("tomb".equals(id) || "tomb_exempt".equals(id) || "whitelist".equals(id)
                || "pair".equals(id) || "hidden".equals(id)) {
            __jinHost.addQuickPanelSummaryEntry(row, name, id);
            wrap.addView(row);
            return wrap;
        }
        if ("select".equals(id)) {
            __jinHost.addQuickPanelSelectAction(row);
            wrap.addView(row);
            return wrap;
        }
        return null;
    }

    boolean autoOpt742_1(ImageView handle, LinearLayout wrap, boolean[] dragging, int[] fromIndex, int[] curIndex, ColorStateList handleTintNormal, Runnable[] armDrag) {
        handle.removeCallbacks(armDrag[0]);
        ViewParent vpUp = handle.getParent();
        while (vpUp != null) {
            vpUp.requestDisallowInterceptTouchEvent(false);
            if (vpUp == __jinHost.quickPanelScroll) {
                break;
            }
            vpUp = vpUp.getParent();
        }
        if (!dragging[0]) {
            return false;
        }
        dragging[0] = false;
        // 清掉所有行的让位位移与被拖行的跟手位移
        for (int i = 0; i < __jinHost.quickPanelContent.getChildCount(); i++) {
            __jinHost.quickPanelContent.getChildAt(i).setTranslationY(0f);
        }
        wrap.setTranslationY(0f);
        wrap.setTranslationZ(0f);
        handle.setImageTintList(handleTintNormal);
        // 手势结束后再改数据：不能在触摸回调里直接重建当前按住的视图
        final int from = fromIndex[0];
        final int to = curIndex[0];
        handle.post(() -> {
            if (from != to) {
                List<String> list = __jinHost.quickPanelItems();
                if (from < list.size()) {
                    // 拖过首/尾就吸到第一/最后一项，不因越界被丢掉
                    int dest = __jinHost.clampInt(to, 0, Math.max(0, list.size() - 1));
                    list.add(dest, list.remove(from));
                    __jinHost.saveQuickPanelItems(list);
                }
            }
            __jinHost.rebuildQuickPanelContent();
        });
        return true;
    }

    Boolean autoOpt739_2(String id, boolean on) {
        switch (id) {
        case "recent_icons": {
            __jinHost.showRecentIcons = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_RECENT_ICONS, on).apply();
            __jinHost.render();
            if (on) {
                __jinHost.scrollToTop();
            }
            return true;
        }
        case "unfrozen_recents": {
            __jinHost.showUnfrozenRecents = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_UNFROZEN_RECENTS_ON, on).apply();
            __jinHost.refreshUnfrozenDock();
            return true;
        }
                    case "quick_remove": {
            __jinHost.setQuickRemove(on);
            return true;
        }
        case "gesture_enabled": {
            __jinHost.gestureEnabled = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_GESTURE_ENABLED, on).apply();
            if (!on) {
                __jinHost.cancelBlankScrub();
            }
            __jinHost.applyEdgeGestureExclusion();
            return true;
        }
        case "edge_only": {
            __jinHost.gestureEdgeOnly = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_GESTURE_EDGE_ONLY, on).apply();
            __jinHost.applyEdgeGestureExclusion();
            return true;
        }
        }
        return null;
    }


    int quickPanelSurfacePct() {
        return __jinHost.settingsSurfacePct();
    }

    View quickPanelWhitelistSummary() {
        return __jinHost.buildIconGridSummary(__jinHost.whitelistSet(), "未添加");
    }

    void applyQuickPanelSurfaceAlpha(View v) {
        if (v == null) {
            return;
        }
        __jinHost.resetSurfaceAlphaDeep(v);
        __jinHost.fadeQuickElevationDeep(v);
        Drawable bg = v.getBackground();
        if (bg != null) {
            bg.mutate().setAlpha(__jinHost.quickPanelSurfaceAlphaValue());
        }
        v.invalidate();
    }

    boolean quickPanelHintFirst(String id, Runnable after) {
        String key;
        String body;
        switch (id) {
            case "bg_freeze":
                key = "lsp_bg";
                body = __jinHost.lspSettingsController.lspBgHint();
                break;
            case "silent_open":
                key = "lsp_silent";
                body = __jinHost.lspSettingsController.lspSilentHint();
                break;
            case "rf_swipe":
                key = "lsp_swipe";
                body = __jinHost.rootFastSettingsController.rootFastSwipeHint();
                break;
            case "rf_lock":
                key = "lsp_lock";
                body = __jinHost.rootFastSettingsController.rootFastLockHint();
                break;
            case "rf_bg":
                key = "lsp_bg";
                body = __jinHost.rootFastSettingsController.rootFastBgHint();
                break;
            case "rf_instant":
                key = "rf_instant";
                body = __jinHost.rootFastSettingsController.rootFastInstantHint(
                        com.jin.freeze.core.auth.root.RootFlashInstantStop.compatMode(__jinHost));
                break;
            case "sz_instant":
                key = "sz_instant";
                body = __jinHost.szInstantHint();
                break;
            case "block_notify":
                key = "lsp_block_notify";
                body = __jinHost.lspSettingsController.lspBlockFrozenNotifyHint();
                break;
            case "launcher_show":
                key = "lsp_launcher_show";
                body = __jinHost.lspSettingsController.lspLauncherShowHint();
                break;
            case "auto_jump":
                key = "lsp_auto_jump";
                body = __jinHost.lspSettingsController.lspAutoJumpHint();
                break;
                        default:
                return false;
        }
        if (__jinHost.quickPanelToggleOn(id)) {
            return false;
        }
        __jinHost.showEnableHint(key, body, after, null);
        return true;
    }

    String quickPanelItemTextChannel(String id) {
        String szText = ShizukuQuickPanel.text(__jinHost, id);
        if (szText != null) {
            return szText;
        }
        switch (id) {
            case "rf_swipe":
                return __jinHost.lspSettingsController.lspChannelName("划卡");
            case "rf_lock":
                return __jinHost.lspSettingsController.lspChannelName("锁屏");
            case "rf_bg":
                return __jinHost.lspSettingsController.lspChannelName("后台定时");
            case "rf_instant":
                return com.jin.freeze.core.auth.root.RootFlashInstantStop.compatMode(__jinHost)
                        ? "即止" : "即停";
            case "swipe_freeze":
                return __jinHost.lspSettingsController.lspChannelName("划卡");
            case "lock_freeze":
                return __jinHost.lspSettingsController.lspChannelName("锁屏");
            case "bg_freeze":
                return __jinHost.lspSettingsController.lspChannelName("后台定时");
            case "tomb_lite":
                return "即停";
            case "silent_open":
                return "静默打开置灰图标";
            case "block_notify":
                return "禁止系统唤起冻结通知";
            case "launcher_show":
                return "桌面始终显示冻结应用";
            case "auto_jump":
                return "网页免解与无感跳转";
            default:
                return null;
        }
    }

    void applyQuickPanelSurfaceAlpha(android.app.Dialog d) {
        if (d == null) {
            return;
        }
        android.view.Window w = d.getWindow();
        if (w == null) {
            return;
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        View card = __jinHost.findPanelCard(decor);
        if (card == null) {
            return;
        }
        __jinHost.applyQuickPanelSurfaceAlpha(card);
        card.post(() -> {
            View again = __jinHost.findPanelCard(w.getDecorView());
            if (again != null) {
                __jinHost.applyQuickPanelSurfaceAlpha(again);
            }
        });
    }

    List<FreezeListActivity.Item> quickItems(Set<String> wanted, List<String> order, boolean custom) {
        PackageManager pm = __jinHost.getPackageManager();
        Set<String> suspended = SuspendSupport.cached(__jinHost);
        // 每个包只查一次 ApplicationInfo：隐藏位与后续状态判断都复用这一份
        Map<String, ApplicationInfo> infos = new HashMap<>();
        for (String key : wanted) {
            String pkg = __jinHost.packagePart(key);
            if (!infos.containsKey(pkg)) {
                ApplicationInfo info = null;
                try {
                    info = pm.getApplicationInfo(pkg,
                            PackageManager.MATCH_UNINSTALLED_PACKAGES);
                } catch (Exception ignored) {
                }
                infos.put(pkg, info);
            }
        }
        Set<String> hidden = HideSupport.hiddenAmong(__jinHost, wanted, infos);
        Map<String, FreezeListActivity.Item> map = new HashMap<>();
        for (String key : wanted) {
            String pkg = __jinHost.packagePart(key);
            int userId = __jinHost.userIdPart(key);
            FreezeListActivity.Item it = new FreezeListActivity.Item();
            __jinHost.autoOpt679_0(hidden, infos, it, key, pkg, pm, suspended, userId);
            if (userId != 0) {
                it.label += __jinHost.cloneTag(userId);
            }
            __jinHost.applyCustomLabel(it);
            map.put(key, it);
        }
        List<FreezeListActivity.Item> list = new ArrayList<>();
        __jinHost.autoOpt650_0(list, map, order);
        return list;
    }

    void autoOpt679_0(final Set<String> hidden, final Map<String, ApplicationInfo> infos, final FreezeListActivity.Item it, final String key, final String pkg, final PackageManager pm, final Set<String> suspended, final int userId) {
        it.pkg = key;
        it.userId = userId;
        ApplicationInfo ai = infos.get(pkg);
        if (ai != null) {
            try {
                __jinHost.autoOpt675_1(ai, hidden, it, key, pkg, pm, suspended, userId);
            } catch (Exception e) {
                it.label = pkg;
                it.system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                        | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                it.hidden = hidden.contains(key);
                it.hiddenOn = HideSupport.systemHiddenOne(__jinHost, pkg, userId, ai);
                it.frozen = it.hidden && it.hiddenOn;
            }
        } else {
            it.label = pkg;
            it.hidden = hidden.contains(key);
            it.hiddenOn = HideSupport.systemHiddenOne(__jinHost, pkg, userId, null);
            it.frozen = it.hidden && it.hiddenOn;
        }
    }

    void autoOpt675_1(final ApplicationInfo ai, final Set<String> hidden, final FreezeListActivity.Item it, final String key, final String pkg, final PackageManager pm, final Set<String> suspended, final int userId) {
        it.label = pm.getApplicationLabel(ai).toString();
        // 首帧内存没命中就读磁盘 PNG（peekAny 只 decodeFile、不解析 APK，
        // 命中后回填内存缓存），冷启动也能首帧出真图标，不再先闪占位机器人；
        // 磁盘也没有的才留给后台并行解码补
        it.icon = AppIconCache.peekAny(__jinHost, pkg);
        it.system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        // 与完整刷新同口径：合并 App 暂停缓存和系统 FLAG_SUSPENDED 真值，
        // 锁屏/划卡在 system_server 暂停的包不会写缓存，只认缓存会漏掉暂停标识。
        boolean pmSuspended = (ai.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
        it.suspended = userId == 0 && (suspended.contains(pkg) || pmSuspended);
        it.disabled = userId == 0 && !ai.enabled;
        it.sysOff = it.disabled && __jinHost.isSystemDisabled(pkg, it.system);
        it.hidden = hidden.contains(key);
        // 首帧就按系统真值判断，避免「打开过的隐藏应用先闪一下雪花再消失」
        it.hiddenOn = HideSupport.systemHiddenOne(__jinHost, pkg, userId, ai);
        // 分身没有主用户的 PackageInfo，首帧不按主用户 ai.enabled 猜冻结态；在后台真值回来前
        // 先按冻结态占位，避免冷启动首帧把已冻结分身误判为「已解冻」闪到底部浮条和计数里。
        it.frozen = (it.hidden && it.hiddenOn) || it.suspended
                || (userId == 0 ? !ai.enabled : true);
    }

    private boolean rootFlashPanelAvailable() {
        if (!__jinHost.geekMode || com.jin.freeze.core.AuthMode.isDhizuku(__jinHost)) {
            return false;
        }
        if (__jinHost.lspUiController.lspModuleActivatedForUi()) {
            return false;
        }
        boolean shizukuChannel = com.jin.freeze.core.PrivShell.peek()
                        == com.jin.freeze.core.PrivShell.Mode.SHIZUKU
                || com.jin.freeze.core.AuthMode.SHIZUKU.equals(
                        com.jin.freeze.core.AuthMode.get(__jinHost));
        if (shizukuChannel) {
            return false;
        }
        String auth = com.jin.freeze.core.AuthMode.get(__jinHost);
        return com.jin.freeze.core.PrivShell.peek() == com.jin.freeze.core.PrivShell.Mode.ROOT
                && (com.jin.freeze.core.AuthMode.ROOT_FAST.equals(auth)
                || com.jin.freeze.core.AuthMode.AUTO.equals(auth));
    }

    boolean autoOpt742_2(String id) {
        if (ShizukuQuickPanel.isId(id)) {
            return ShizukuQuickPanel.available(__jinHost);
        }
        switch (id) {
            case "rf_swipe":
            case "rf_lock":
            case "rf_bg":
            case "rf_instant":
                return rootFlashPanelAvailable();
            case "swipe_freeze":
            case "lock_freeze":
            case "bg_freeze":
            case "tomb_lite":
            case "silent_open":
            case "block_notify":
            case "launcher_show":
            case "auto_jump":
            case "tomb":
            case "tomb_exempt":
                // 专属 LSPosed（划卡/锁屏/后台定时/即停/静默打开/通知/桌面图标/免解/消白底）要 root 写系统配置，
                // Shizuku/Dhizuku 下没有这些功能
                return SwipeFreeze.hasRoot();
            case "hidden":
                // 隐藏应用列表需要 root、以 root 运行的 Shizuku 或 Dhizuku
                return HideSupport.available(__jinHost);
            case "running_cpu":
            case "running_mem":
            case "audit":
            case "battery":
                // 进程/唤醒明细要读 /proc、电池节点要读 /sys，Root / Shizuku 都能读，
                // Dhizuku 不给入口
                return __jinHost.procStatsAvailable();
            case "stats":
                return __jinHost.statsEntryAvailable();
            default:
                return true;
        }
    }

    Boolean autoOpt739_0(String id, boolean on) {
        switch (id) {
        case "quick_panel_enabled": {
            __jinHost.quickPanelEnabled = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_QUICK_PANEL_ENABLED, on).apply();
            return true;
        }
        case "show_name": {
            __jinHost.showName = on;
            __jinHost.setShowNamePref(on);
            __jinHost.render();
            return true;
        }
        case "hide_toasts": {
            __jinHost.hideToasts = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_HIDE_TOASTS, on).apply();
            return true;
        }
        case "dismiss": {
            __jinHost.panelDismissAfterFreeze = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PANEL_DISMISS, on).apply();
            return true;
        }
        case "hide_tab_row": {
            if (on == __jinHost.hideTabRow) {
                return true;
            }
            __jinHost.hideTabRow = on;
            __jinHost.setHideTabRowPref(on);
            __jinHost.renderTabBar();
            if (__jinHost.grid != null) {
                __jinHost.grid.requestLayout();
            }
            return true;
        }
        case "batch_tab_only": {
            __jinHost.batchCurrentTabOnly = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_BATCH_CURRENT_TAB_ONLY, on).apply();
            return true;
        }
        }
        return null;
    }




    void autoOpt650_0(final List<FreezeListActivity.Item> list, final Map<String, FreezeListActivity.Item> map, final List<String> order) {
        if (!order.isEmpty()) {
            // 已保存顺序优先：首帧也按它排，避免正式刷新时位置跳动
            for (String pkg : order) {
                FreezeListActivity.Item it = map.remove(pkg);
                if (it != null) {
                    list.add(it);
                }
            }
        }
        List<FreezeListActivity.Item> rest = new ArrayList<>(map.values());
        Collections.sort(rest, FreezeListActivity::byDefault);
        list.addAll(rest);
    }














    void autoOpt719_2(final String id, final LinearLayout row) {
        if ("tomb".equals(id)) {
            row.setOnClickListener(v -> {
                __jinHost.dismissQuickPanel();
                __jinHost.tombAppsListController.showTombAppsDialog();
            });
        } else if ("tomb_exempt".equals(id)) {
            row.setOnClickListener(v -> {
                __jinHost.tombLiteController.exemptFromQuickPanel = true;
                __jinHost.dismissQuickPanel();
                __jinHost.main.post(() -> __jinHost.tombManagerController.showTombExemptManager());
            });
        } else if ("whitelist".equals(id)) {
            row.setOnClickListener(v -> {
                __jinHost.whitelistManagerFromQuickPanel = true;
                __jinHost.dismissQuickPanel();
                __jinHost.openWhitelistWithHint();
            });
        } else if ("hidden".equals(id)) {
            row.setOnClickListener(v -> {
                __jinHost.hiddenManagerFromQuickPanel = true;
                __jinHost.dismissQuickPanel();
                __jinHost.openHiddenListWithHint();
            });
        } else {
            row.setOnClickListener(v -> {
                __jinHost.pairManagerFromQuickPanel = true;
                __jinHost.dismissQuickPanel();
                __jinHost.openPairWithHint();
            });
        }
    }

    Boolean autoOpt739_1(String id, boolean on) {
        switch (id) {
        case "panel_handle": {
            boolean turningOn = on && !__jinHost.panelHandleEnabled;
            __jinHost.panelHandleEnabled = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PANEL_HANDLE, on).apply();
            __jinHost.applyPanelHandleState();
            if (turningOn) {
                __jinHost.dismissQuickPanel();
                __jinHost.main.postDelayed(__jinHost::flashPanelHandle, 160);
            }
            return true;
        }
        case "hide_status_bar": {
            __jinHost.panelHideStatusBar = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PANEL_HIDE_STATUS_BAR, on).apply();
            __jinHost.applyPanelBarState();
            return true;
        }
        case "hide_recents": {
            __jinHost.panelHideRecents = on;
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PANEL_HIDE_RECENTS, on).apply();
            // 与冰箱拨开关时一样立刻同步任务属性：开着时当前任务马上退出最近任务，
            // 关掉时恢复；下次从桌面进入会由 LaunchActivity 改走对应的隐藏/普通入口
            __jinHost.syncRecentsExclusion();
            return true;
        }
        case "height_adjust": {
            __jinHost.prefs().edit().putBoolean(__jinHost.KEY_LAYOUT_HEIGHT_ADJUST, on).apply();
            if (__jinHost.layoutHeightRow != null) {
                __jinHost.layoutHeightRow.setVisibility(on ? View.VISIBLE : View.GONE);
            }
            // 快面板自己顶部那条高度滑块是建窗时按开关插进去的，改完要重开面板才同步
            __jinHost.dismissQuickPanel();
            __jinHost.main.postDelayed(__jinHost::showQuickPanel, 140);
            return true;
        }
        }
        return null;
    }



}