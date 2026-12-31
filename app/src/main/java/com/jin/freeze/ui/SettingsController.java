package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.SwipeFreezeTags;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.WindowInsetsControllerCompat;
import com.jin.freeze.R;
import com.jin.freeze.JinApp;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.PrivacyGate;
import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.relay.RelayConfig;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.shizuku.ShizukuLite;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.lsp.SwipeFreeze;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.jin.freeze.core.auth.root.RootFastLite;

final class SettingsController {
    private final FreezeListActivity __jinHost;
    SettingsController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }
    int settingsFontPct() {
        return __jinHost.clampInt(__jinHost.prefs().getInt(__jinHost.KEY_SETTINGS_FONT, 100),
                __jinHost.SETTINGS_FONT_MIN, __jinHost.SETTINGS_FONT_MAX);
    }

    void showLayoutDialogExpanded() {
        __jinHost.expandLayoutOnShow = !__jinHost.panelMode;
        __jinHost.showLayoutDialog();
    }

    LinearLayout createGestureSettingsBody() {
        LinearLayout body = __jinHost.createVerticalBox();
        __jinHost.gestureSectionBody = body;
        return body;
    }

    LinearLayout createSettingsContentBox(int pad) {
        LinearLayout box = __jinHost.createVerticalBox();
        box.setPadding(pad, 0, pad, Ui.dp(__jinHost, 4));
        return box;
    }

    int applySettingsDialogShadow(android.app.Dialog d) {
        if (d == null || d == __jinHost.settingsDialog) {
            return Ui.dp(__jinHost, 12);
        }
        return Ui.wrapShadow(d);
    }

    void seedPanelRadius() {
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_PANEL_RADIUS_SEEDED, false)) {
            return;
        }
        __jinHost.prefs().edit().remove(__jinHost.KEY_PANEL_RADIUS)
                .putBoolean(__jinHost.KEY_PANEL_RADIUS_SEEDED, true).apply();
    }

    TextView createSettingsSectionTitle(String text, int topDp, int bottomDp) {
        TextView title = new TextView(__jinHost);
        title.setText(text);
        title.setTextSize(12);
        title.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        title.setPadding(0, Ui.dp(__jinHost, topDp), 0, Ui.dp(__jinHost, bottomDp));
        return title;
    }

    void onSettingsSubClosed(String key) {
        if (__jinHost.isChangingConfigurations()) {
            return;
        }
        if (key != null && key.equals(__jinHost.settingsSubKey)) {
            __jinHost.settingsSubKey = null;
        }
    }

    void applyFontPctToSettingsPage(int pct) {
        __jinHost.applySettingsFontScale(__jinHost.settingsSurfaceRoot, pct);
        // 勾选框方块是按字号算出来的固定尺寸，字号变了必须跟着重算，否则文字变大框不变
        __jinHost.refreshCheckBoxMetrics(__jinHost.settingsSurfaceRoot, pct);
        // 快面板共用同一档：开着就立刻一起缩放
        if (__jinHost.quickPanelRootView != null) {
            __jinHost.applySettingsFontScale(__jinHost.quickPanelRootView, pct);
        }
        // 列表页的搜索框、分组栏、空列表/状态提示一起跟随
        __jinHost.applyListFontScale(pct);
        // 已经打开的二级弹窗也同步刷新
        if (Ui.settingsHost != null) {
            android.view.Window sw = Ui.settingsHost.getWindow();
            if (sw != null && sw.getDecorView() != null) {
                Ui.applyFontScale(sw.getDecorView(), pct / 100f);
            }
        }
    }

    boolean containsSettingsRowUnit(View v) {
        if (!(v instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (__jinHost.isSettingsRowUnit(c) || __jinHost.containsSettingsRowUnit(c)) return true;
        }
        return false;
    }

    void seedFullscreenFabSurface40() {
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_FULL_FAB_SEED_40, false)) {
            return;
        }
        if (__jinHost.prefs().getInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT) == 85) {
            __jinHost.prefs().edit().putInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT).apply();
        }
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_FULL_FAB_SEED_40, true).apply();
    }

    void rememberSettingsVisibility(View v) {
        if (v == null) return;
        __jinHost.settingsVisibilityBackup.putIfAbsent(v, v.getVisibility());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                __jinHost.rememberSettingsVisibility(g.getChildAt(i));
            }
        }
    }

    void seedFoldedSettingsDefaults() {
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_SETTINGS_FOLD_SEEDED, false)) {
            return;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        for (String key : __jinHost.SETTINGS_COLLAPSE_KEYS) {
            e.putBoolean(key, true);
        }
        e.putBoolean(__jinHost.KEY_SETTINGS_FOLD_SEEDED, true).apply();
    }

    View[] buildSettingsOpacityRow() {
        // 设置页与快面板透明度：两边共用一档，拖动时两个区域同步变化；半屏/全屏各记一份
        TextView settingsLabel = __jinHost.createSecondaryTextLabel();
        SeekBar settingsBar = __jinHost.createSeekBarWithMax(100);
        int settingsStart = __jinHost.settingsSurfacePct();
        settingsBar.setProgress(settingsStart);
        settingsLabel.setText(__jinHost.settingsSurfaceText(settingsStart));
        __jinHost.autoOpt724_0(settingsBar, settingsLabel);
        // 这一组滑块的展示顺序在最后统一排（全屏/半屏各自一套），这里只登记内容
        return new View[]{settingsLabel, settingsBar};
    }

    LinearLayout[] buildStoreSettingsSections(LinearLayout box) {
        LinearLayout[] backupRows = __jinHost.buildBackupSection(box);
        final LinearLayout backupEntry = backupRows[0];
        final LinearLayout restoreEntry = backupRows[1];

        LinearLayout[] aboutRows = __jinHost.buildAboutAndOtherSection(box);
        final LinearLayout donateEntry = aboutRows[0];
        final LinearLayout aboutEntry = aboutRows[1];
        final LinearLayout thanksEntry = aboutRows[2];
        return new LinearLayout[]{backupEntry, restoreEntry, donateEntry, aboutEntry, thanksEntry};
    }

    boolean isSettingsRowUnit(View v) {
        if (!(v instanceof ViewGroup)) return false;
        Object tag = v.getTag();
        if ("ok_group_head".equals(tag) || "ok_group_body".equals(tag)) return false;
        if ("ok_row".equals(tag) || "ok_row_arrow".equals(tag)
                || "ok_row_arrow_ghost".equals(tag) || "ok_raw".equals(tag)) {
            return true;
        }
        return v.isClickable() && __jinHost.okFindByTag(v, "ok_title") != null
                && !__jinHost.containsGroupBody(v);
    }

    void filterSettingsBox(LinearLayout box, String queryRaw) {
        if (box == null) return;
        __jinHost.rememberSettingsVisibility(box);
        String q = queryRaw == null ? "" : queryRaw.trim().toLowerCase(Locale.US);
        if (q.isEmpty()) {
            __jinHost.restoreSettingsVisibility(box);
            return;
        }
        for (int i = 0; i < box.getChildCount(); i++) {
            __jinHost.filterSettingsRecursive(box.getChildAt(i), q);
        }
    }

    void seedPanelFabDefaults() {
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_PANEL_FAB_SEED_39, false)) {
            return;
        }
        if (__jinHost.prefs().getInt("panel_" + __jinHost.KEY_FAB_SIZE, __jinHost.PANEL_FAB_SIZE_DEFAULT) == 38) {
            __jinHost.prefs().edit().putInt("panel_" + __jinHost.KEY_FAB_SIZE, __jinHost.PANEL_FAB_SIZE_DEFAULT).apply();
        }
        if (__jinHost.prefs().getInt("panel_" + __jinHost.KEY_FAB_DY, __jinHost.PANEL_FAB_DY_DEFAULT) == 5) {
            __jinHost.prefs().edit().putInt("panel_" + __jinHost.KEY_FAB_DY, __jinHost.PANEL_FAB_DY_DEFAULT).apply();
        }
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_PANEL_FAB_SEED_39, true).apply();
    }

    void showLayoutDialogAtDefault() {
        SharedPreferences sp = __jinHost.prefs();
        SharedPreferences.Editor e = null;
        // 只写真正需要清的值，避免每次长按都把全部折叠键重写一遍
        String dxKey = __jinHost.lk(__jinHost.KEY_LAYOUT_DX);
        String dyKey = __jinHost.lk(__jinHost.KEY_LAYOUT_DY);
        if (sp.getInt(dxKey, 0) != 0) {
            e = sp.edit();
            e.putInt(dxKey, 0);
        }
        if (sp.getInt(dyKey, 0) != 0) {
            if (e == null) {
                e = sp.edit();
            }
            e.putInt(dyKey, 0);
        }
        for (String key : __jinHost.SETTINGS_COLLAPSE_KEYS) {
            if (sp.getBoolean(key, false)) {
                if (e == null) {
                    e = sp.edit();
                }
                e.putBoolean(key, false);
            }
        }
        if (e != null) {
            e.apply();
        }
        // 长按入口：打开后连设置页一起进入「展开最大范围」态
        __jinHost.expandLayoutOnShow = true;
        __jinHost.showLayoutDialog();
    }


    void seedFabDy3() {
        if (__jinHost.prefs().getBoolean("fab_dy_seed_3", false)) {
            return;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        if (__jinHost.prefs().getInt(__jinHost.KEY_FAB_DY, __jinHost.FAB_DY_DEFAULT) == 4) {
            e.putInt(__jinHost.KEY_FAB_DY, __jinHost.FAB_DY_DEFAULT);
        }
        if (__jinHost.prefs().getInt("panel_" + __jinHost.KEY_FAB_DY, __jinHost.PANEL_FAB_DY_DEFAULT) == 4) {
            e.putInt("panel_" + __jinHost.KEY_FAB_DY, __jinHost.PANEL_FAB_DY_DEFAULT);
        }
        e.putBoolean("fab_dy_seed_3", true).apply();
    }

    void seedHeaderSurface() {
        if (!__jinHost.prefs().contains(__jinHost.KEY_HEADER_SURFACE)) {
            __jinHost.prefs().edit().putInt(__jinHost.KEY_HEADER_SURFACE, __jinHost.HEADER_SURFACE_DEFAULT).apply();
            return;
        }
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_HEADER_CLEAR_SEED, false)) {
            return;
        }
        if (__jinHost.prefs().getInt(__jinHost.KEY_HEADER_SURFACE, __jinHost.HEADER_SURFACE_DEFAULT) == __jinHost.SURFACE_SOLID) {
            __jinHost.prefs().edit().putInt(__jinHost.KEY_HEADER_SURFACE, __jinHost.HEADER_SURFACE_DEFAULT).apply();
        }
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_HEADER_CLEAR_SEED, true).apply();
    }

    void dismissSettingsForMigrate() {
        try {
            Ui.dismissSettingsHost();
        } catch (Throwable ignored) {
        }
        android.app.Dialog d = __jinHost.settingsDialog;
        __jinHost.settingsDialog = null;
        if (d != null && d.isShowing()) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    void seedFullscreenFabDefaults() {
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_FULL_FAB_SEED, false)) {
            return;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        if (__jinHost.prefs().getInt(__jinHost.KEY_FAB_DY, __jinHost.FAB_DY_DEFAULT) == 9) {
            e.putInt(__jinHost.KEY_FAB_DY, __jinHost.FAB_DY_DEFAULT);
        }
        if (!__jinHost.prefs().contains(__jinHost.KEY_FULL_FAB_SURFACE)
                || __jinHost.prefs().getInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT) == __jinHost.SURFACE_SOLID) {
            e.putInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT);
        }
        e.putBoolean(__jinHost.KEY_FULL_FAB_SEED, true).apply();
    }

    boolean settingsViewMatches(View v, String q) {
        if (q == null || q.isEmpty()) return true;
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            return t != null && com.jin.freeze.core.SearchMatch.matchesText(t.toString(), q);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (__jinHost.settingsViewMatches(g.getChildAt(i), q)) return true;
            }
        }
        return false;
    }

    android.widget.ImageButton whitelistHeaderBtn(int drawable, String desc) {
        android.widget.ImageButton btn = new android.widget.ImageButton(__jinHost);
        btn.setImageResource(drawable);
        btn.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_primary)));
        btn.setBackground(null);
        btn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // 列表页头部的 ＋/− 符号收小一档（按钮触点仍保持 32dp）
        int iconPad = (drawable == R.drawable.ic_add || drawable == R.drawable.ic_minus) ? 8 : 6;
        btn.setPadding(Ui.dp(__jinHost, iconPad), Ui.dp(__jinHost, iconPad),
                Ui.dp(__jinHost, iconPad), Ui.dp(__jinHost, iconPad));
        btn.setContentDescription(desc);
        btn.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(__jinHost, 32), Ui.dp(__jinHost, 32)));
        return btn;
    }

    void bindSettingsBackKey(android.app.Dialog dialog) {
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_BACK
                    && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                    && __jinHost.settingsSearchOpen) {
                if (__jinHost.isImeVisible()) {
                    __jinHost.hideIme(__jinHost.settingsSearchInput);
                } else {
                    __jinHost.collapseSettingsSearch();
                }
                return true;
            }
            return false;
        });
    }

    void seedFabSurfaceSolid() {
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_FAB_SURFACE_SEED_SOLID, false)) {
            return;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        if (__jinHost.prefs().getInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT)
                == __jinHost.FAB_SURFACE_LEGACY_40) {
            e.putInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT);
        }
        if (__jinHost.prefs().getInt("panel_" + __jinHost.KEY_FAB_SURFACE, __jinHost.PANEL_FAB_SURFACE_DEFAULT)
                == __jinHost.FAB_SURFACE_LEGACY_40) {
            e.putInt("panel_" + __jinHost.KEY_FAB_SURFACE, __jinHost.PANEL_FAB_SURFACE_DEFAULT);
        }
        e.putBoolean(__jinHost.KEY_FAB_SURFACE_SEED_SOLID, true).apply();
    }

    static String enabledSettingName(int v) {
        switch (v) {
            case PackageManager.COMPONENT_ENABLED_STATE_DEFAULT:
                return "DEFAULT";
            case PackageManager.COMPONENT_ENABLED_STATE_ENABLED:
                return "ENABLED";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED:
                return "DISABLED";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER:
                return "DISABLED_USER";
            case PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED:
                return "DISABLED_UNTIL_USED";
            default:
                return String.valueOf(v);
        }
    }

    void openAppSettings(FreezeListActivity.Item it) {
        Intent detail = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + __jinHost.packagePart(it.pkg)));
        detail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            __jinHost.startActivity(detail);
            return;
        } catch (Exception ignored) {
        }
        try {
            __jinHost.startActivity(new Intent(Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            __jinHost.toast("没有找到该应用的详情入口，已打开系统设置");
        } catch (Exception e) {
            __jinHost.toast("无法打开系统设置");
        }
    }

    static boolean ownSettingKey(String key) {
        if (key == null) {
            return false;
        }
        for (String k : FreezeListActivity.BACKUP_LIST_KEYS) {
            if (k.equals(key)) {
                return false;
            }
        }
        if (FreezeListActivity.isAutomationKey(key) || "suspended_pkgs".equals(key)) {
            return false;
        }
        if (FreezeListActivity.isRuntimeSettingKey(key)) {
            return false;
        }
        return !key.contains("wallpaper");
    }

    void applyEdgeToEdgeCutout() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
            return;
        }
        try {
            android.view.Window w = __jinHost.getWindow();
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams
                        .LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            } else {
                lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams
                        .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            w.setAttributes(lp);
        } catch (Throwable ignored) {
        }
    }

    void collapseSettingsSearch() {
        __jinHost.settingsSearchOpen = false;
        if (__jinHost.settingsSearchInput != null) {
            __jinHost.settingsSearchInput.clearFocus();
            __jinHost.settingsSearchInput.setText("");
            __jinHost.settingsSearchInput.setVisibility(View.GONE);
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) __jinHost.getSystemService(__jinHost.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(__jinHost.settingsSearchInput.getWindowToken(), 0);
            }
        }
        if (__jinHost.settingsSearchBtn != null) {
            __jinHost.settingsSearchBtn.setVisibility(View.VISIBLE);
        }
        if (__jinHost.settingsBox != null) {
            __jinHost.filterSettingsBox(__jinHost.settingsBox, "");
        }
    }

    ImageButton settingsRowIconBtn(int drawable, String desc) {
        ImageButton btn = new ImageButton(__jinHost);
        btn.setImageResource(drawable);
        btn.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary)));
        btn.setBackground(null);
        btn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // 分组设定这一排图标与左侧「用户应用」的 12sp 文字同高（16dp）、间距贴紧
        btn.setPadding(0, 0, 0, 0);
        btn.setContentDescription(desc);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(Ui.dp(__jinHost, 16), Ui.dp(__jinHost, 16));
        // 四个图标之间留一点间距，离左边的分组文字也留 10dp
        // 间距别太大，但要保证长按排序手柄时不容易误触到重命名
        lp.setMarginStart(Ui.dp(__jinHost, 10));
        // 与左边的分组文字同一水平中线对齐
        lp.gravity = Gravity.CENTER_VERTICAL;
        btn.setLayoutParams(lp);
        return btn;
    }

    void applySettingsWidthCentered(android.app.Dialog d) {
        android.view.Window w = d == null ? null : d.getWindow();
        if (w == null) {
            return;
        }
        int pad = __jinHost.applySettingsDialogShadow(d);
        w.setLayout(__jinHost.settingsDialogWidth() + pad * 2, ViewGroup.LayoutParams.WRAP_CONTENT);
        finalizeSettingsDialogWindow(d, w);
    }

    private void finalizeSettingsDialogWindow(android.app.Dialog d, android.view.Window w) {
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        lp.x = 0;
        lp.gravity = Gravity.CENTER;
        w.setAttributes(lp);
        __jinHost.applySettingsSurfaceAlpha(d);
        __jinHost.applyPanelBottomLimit(d);
        Ui.autoHideSettings(d);
        __jinHost.hideUntilPositioned(d);
        // applySettingsAlignment / applySettingsWidthCentered 里的 setAttributes 会用旧 lp
        // 冲掉 roundAlertDialog 刚加的 FLAG_DIM_BEHIND（实测功能模式框窗口没有 DIM_BEHIND，
        // 页面底色 235 完全没压暗）。几何全部定稿后补回压暗 + 状态栏图标。
        __jinHost.dimDialogLikeSheet(d);
    }

    LinearLayout buildTabSettingsRow(final FreezeListActivity.Tab t, LinearLayout tabList, final Runnable refreshTab) {
        LinearLayout row = __jinHost.createHorizontalBox();
                Object[] __autoOut_autoOpt725_1 = new Object[2];
                __jinHost.autoOpt725_1(row, t, __autoOut_autoOpt725_1);
                final TextView tabName = (TextView) __autoOut_autoOpt725_1[0];
                final ImageButton visBtn = (ImageButton) __autoOut_autoOpt725_1[1];
                // 状态色口径：可见蓝（固定强调色）、隐藏灰（壁纸下随其它图标一起适配）
                visBtn.setImageTintList(ColorStateList.valueOf(
                        __jinHost.getColor(t.visible ? R.color.blue : R.color.text_secondary)));
                __jinHost.configureTabVisibilityToggle(visBtn, t, tabName);
                // 眼睛图标紧贴星标左边
                row.addView(visBtn);
                __jinHost.addTabDeleteAndDefaultButtons(row, t, refreshTab);
                // 顺序按「默认星标、重命名、排序」：重命名放在星标右侧、排序左侧；
                // 内置分组也能改名（只改显示名，不影响它承载用户/系统应用的性质）；删除仍只限自定义分组
                ImageButton rename = __jinHost.settingsRowIconBtn(R.drawable.ic_action_edit, "重命名分组");
                rename.setOnClickListener(v -> __jinHost.showTabNameDialog(t, refreshTab));
                row.addView(rename);
                __jinHost.addTabSortHandle(row, t, tabList, refreshTab);
        return row;
    }

    void applySettingsAlignment(android.app.Dialog d) {
        android.view.Window w = d == null ? null : d.getWindow();
        if (w == null) {
            return;
        }
        int width = __jinHost.settingsDialogWidth();
        int pad = __jinHost.applySettingsDialogShadow(d);
        w.setLayout(width + pad * 2, ViewGroup.LayoutParams.WRAP_CONTENT);
        // 保持自身宽度，只做屏幕居中（不再跟随设置页左边缘偏移）
        finalizeSettingsDialogWindow(d, w);
    }

    void putLegacySetting(JSONObject settings, String key, String value) {
        if (key.isEmpty() || !__jinHost.ownSettingKey(key)) {
            return;
        }
        try {
            JSONObject one = new JSONObject();
            if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
                one.put("type", "boolean");
                one.put("value", Boolean.parseBoolean(value));
            } else {
                try {
                    one.put("type", "int");
                    one.put("value", Integer.parseInt(value));
                } catch (NumberFormatException e) {
                    one.put("type", "string");
                    one.put("value", value);
                }
            }
            settings.put(key, one);
        } catch (Exception ignored) {
        }
    }

    FreezeListActivity.TabSettingsSection buildTabSettingsSection() {
        // 分组：隐藏任一分组（数据保留）、新建/改名/删除自定义分组
        TextView tabTitle = __jinHost.buildTabSectionTitle();

        // 「隐藏分组页文字」已移到「界面调节」，改名「列表分组栏：显示/隐藏」（2026-12-21）；
        // 行本身在下面「界面调节」组里创建（settingsHideTabRowBox 指向那里）

        LinearLayout tabList = __jinHost.createVerticalBox();

        TextView newTab = __jinHost.buildNewTabButton();

        final Runnable[] refreshTabSettings = new Runnable[1];
        refreshTabSettings[0] = () -> {
            tabList.removeAllViews();
            for (FreezeListActivity.Tab t : __jinHost.tabs) {
                tabList.addView(__jinHost.buildTabSettingsRow(t, tabList, refreshTabSettings[0]));
            }
        };
        refreshTabSettings[0].run();
        newTab.setOnClickListener(v -> __jinHost.showTabNameDialog(null, refreshTabSettings[0]));

        return new FreezeListActivity.TabSettingsSection(tabTitle, tabList, newTab, refreshTabSettings[0]);
    }

    void reopenSettingsDialogAfterRecreate() {
        if (__jinHost.settingsReopenPending) {
            __jinHost.settingsReopenPending = false;
            final boolean wantExpanded = __jinHost.settingsReopenExpanded;
            __jinHost.settingsReopenExpanded = false;
            __jinHost.settingsScrollRestoreY = __jinHost.settingsReopenScrollY;
            __jinHost.settingsReopenScrollY = 0;
            final String wantSub = __jinHost.uiRestoreSettingsSub;
            __jinHost.uiRestoreSettingsSub = null;
            __jinHost.getWindow().getDecorView().post(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed() && __jinHost.settingsDialog == null) {
                    __jinHost.expandLayoutOnShow = wantExpanded;
                    __jinHost.showLayoutDialog();
                    // 设置面板里原来还开着二级弹窗（主题皮肤 / 壁纸 / 图标来源…）：等面板落定再叠回去
                    if (wantSub != null) {
                        __jinHost.getWindow().getDecorView().postDelayed(() -> {
                            if (!__jinHost.isFinishing() && !__jinHost.isDestroyed() && __jinHost.settingsDialog != null) {
                                __jinHost.reopenSettingsSub(wantSub);
                            }
                        }, wantExpanded ? 420 : 200);
                    }
                }
            });
        }
    }

    void applyPanelSurface() {
        __jinHost.applySurface(__jinHost.findViewById(R.id.panel),
                __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_SURFACE), __jinHost.SURFACE_SOLID));
    }

    int fullBlurPct() {
        int v = __jinHost.prefs().getInt(__jinHost.KEY_FULL_BLUR, -1);
        return v < 0 ? __jinHost.fullSurfacePct() : Math.max(0, Math.min(100, v));
    }

    int fullStyle() {
        int v = __jinHost.prefs().getInt(__jinHost.KEY_FULL_STYLE, 2);
        return (v == 0 || v == 1 || v == 2 || v == 3) ? v : 2;
    }

    int headerSurfacePct() {
        return Math.max(0, Math.min(100,
                __jinHost.prefs().getInt(__jinHost.KEY_HEADER_SURFACE, __jinHost.HEADER_SURFACE_DEFAULT)));
    }

    int iconSizeMaxDp() {
        int cellDp = Math.round(__jinHost.computedCellPx() / __jinHost.getResources().getDisplayMetrics().density);
        return Math.max(__jinHost.iconSizeMinDp() + 4, Math.min(88, cellDp - 10));
    }

    void setGlobalTheme(boolean on) {
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_GLOBAL_THEME, on).apply();
        __jinHost.applyGlobalBeauty(on);
    }

    void styleSeekBars(View v) {
        __jinHost.styleSeekBarsInternal(v);
        __jinHost.bindSliderNumberInputs(v);
    }

    void swapWallpaperBitmap(Bitmap bmp) {
        __jinHost.wallpaperBitmap = bmp;
        __jinHost.wallpaperDrawable = new WallpaperDrawable(bmp, __jinHost.panelMode ? __jinHost.panelRadiusPx() : 0);
    }

    void addWallpaperCollapsibleHead(LinearLayout wps, TextView wpTitle, LinearLayout wpBody) {
        wps.addView(__jinHost.collapsibleHead(wpTitle, wpBody, __jinHost.KEY_SETTINGS_WALLPAPER_COLLAPSED,
                null, null, R.drawable.ic_qp_wallpaper, "自定义背景与模糊强度"));
        wps.addView(wpBody);
    }

    void applySkinRowForWallpaper() {
        if (__jinHost.skinRow != null) {
            __jinHost.skinRow.setVisibility(__jinHost.wallpaperBitmap != null ? View.GONE : View.VISIBLE);
        }
    }

    SeekBar createSeekBarWithMax(int max) {
        SeekBar bar = new SeekBar(__jinHost);
        bar.setMax(max);
        return bar;
    }

    float[] dockCornerRadii(boolean leftSide, float radius) {
        return leftSide
                ? new float[]{0f, 0f, radius, radius, radius, radius, 0f, 0f}
                : new float[]{radius, radius, 0f, 0f, 0f, 0f, radius, radius};
    }

    int fabSurfaceStored() {
        int def = __jinHost.fabUsesWallpaperSurface() ? __jinHost.FAB_WP_SURFACE_DEFAULT
                : (__jinHost.panelMode ? __jinHost.PANEL_FAB_SURFACE_DEFAULT : __jinHost.FULL_FAB_SURFACE_DEFAULT);
        return Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.fabSurfaceKey(), def)));
    }

    boolean pageOnWallpaper() {
        // 流光皮肤页面底是色光层，自定义壁纸并不显示，页面文字必须跟主题色；
        // 否则深壁纸会把列表页文字反成白字，浅色流光上看不见
        return __jinHost.wallpaperBitmap != null && !Skin.flowing(__jinHost);
    }

    void refreshGlobalBeautyEntries() {
        if (__jinHost.globalSyncStateView != null) {
            __jinHost.globalSyncStateView.setText(__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true) ? "全局" : "独立");
        }
    }

    void releaseWallpaper() {
        __jinHost.wallpaperSourceBitmap = null;
        __jinHost.wallpaperBitmap = null;
        __jinHost.wallpaperDrawable = null;
    }

    void applyGlobalBeauty(boolean on) {
        if (on) {
            __jinHost.pushBeautyToOther();
        }
        __jinHost.refreshGlobalBeautyEntries();
    }

    void applyLiquidOpacityRows(boolean liquid) {
        for (View v : __jinHost.liquidOpacityRows) {
            __jinHost.setSliderRowVisibility(v, liquid ? View.GONE : View.VISIBLE);
        }
        __jinHost.refreshFullBlurRow();
    }

    void bindSliderNumberInputs(View root) {
        if (root == null) {
            return;
        }
        __jinHost.bindSliderNumberWalk(root, new TextView[]{null});
    }

    String fabOtherSurfaceKey() {
        if (__jinHost.fabUsesWallpaperSurface()) {
            return __jinHost.panelMode ? __jinHost.KEY_FAB_WP_SURFACE : "panel_" + __jinHost.KEY_FAB_WP_SURFACE;
        }
        return __jinHost.panelMode ? __jinHost.KEY_FULL_FAB_SURFACE : "panel_" + __jinHost.KEY_FAB_SURFACE;
    }

    String fabSurfaceKey() {
        if (__jinHost.fabUsesWallpaperSurface()) {
            return __jinHost.panelMode ? __jinHost.lk(__jinHost.KEY_FAB_WP_SURFACE) : __jinHost.KEY_FAB_WP_SURFACE;
        }
        return __jinHost.panelMode ? __jinHost.lk(__jinHost.KEY_FAB_SURFACE) : __jinHost.KEY_FULL_FAB_SURFACE;
    }

    void refreshAfterThemeChange() {
        if (__jinHost.layoutThemeIconEntry != null) {
            __jinHost.okSetValue(__jinHost.layoutThemeIconEntry, __jinHost.okStrip(__jinHost.themeIconEntryText()));
        }
        __jinHost.reloadIconsAfterThemeChange();
    }

    boolean resolvePanelMode(Intent intent) {
        if (intent != null && intent.hasExtra(__jinHost.EXTRA_FORCE_PANEL)) {
            return intent.getBooleanExtra(__jinHost.EXTRA_FORCE_PANEL, false);
        }
        return !__jinHost.prefs().getBoolean(__jinHost.KEY_FULLSCREEN_OPEN, true);
    }

    void tintHeaderIcon(int id, int color) {
        View v = __jinHost.findViewById(id);
        if (v instanceof android.widget.ImageButton) {
            ((android.widget.ImageButton) v).setImageTintList(ColorStateList.valueOf(color));
        }
    }

    void applyDockArrowTint() {
        if (__jinHost.dockToggle == null) {
            return;
        }
        // 悬浮最近按钮的箭头（收起 / 展开）都使用原本蓝色，不按壁纸明暗反色
        __jinHost.dockToggle.setImageTintList(ColorStateList.valueOf(Ui.color(__jinHost, R.color.blue)));
    }

    void reapplyFullscreenSurfaces() {
        if (__jinHost.panelMode) {
            return;
        }
        __jinHost.applyFullscreenSurfaces(Math.max(0, Math.min(100,
                __jinHost.prefs().getInt(__jinHost.KEY_FULL_SURFACE, __jinHost.SURFACE_SOLID))));
    }

    boolean sliderTitleHasValue(String text) {
        if (text == null) {
            return false;
        }
        int cut = Math.max(text.lastIndexOf('：'), text.lastIndexOf(':'));
        return cut > 0 && cut < text.length() - 1 && !text.substring(cut + 1).trim().isEmpty();
    }

    void addFabAlphaSlider(LinearLayout fabBody) {
        Object[] __autoOut_autoOpt703_1 = new Object[2];
        __jinHost.autoOpt703_1(__autoOut_autoOpt703_1);
        TextView fabAlphaLabel = (TextView) __autoOut_autoOpt703_1[0];
        final SeekBar fabAlphaBar = (SeekBar) __autoOut_autoOpt703_1[1];
        __jinHost.autoOpt732_1(fabAlphaBar, fabAlphaLabel);
        __jinHost.autoOpt680_1(fabAlphaBar, fabAlphaLabel, fabBody);
    }

    void applyDockGradient(android.graphics.drawable.GradientDrawable g, int top, int bottom) {
        if (top == bottom) {
            g.setColor(top);
        } else {
            g.setColors(new int[]{top, bottom});
            g.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM);
        }
    }

    void applyFullscreenFabSurface() {
        if (__jinHost.panelMode) {
            return;
        }
        int pct = __jinHost.fabSurfaceStored();
        boolean goat = Skin.get(__jinHost) == Skin.GOAT;
        __jinHost.applySurface(__jinHost.fabGroup, goat ? 50 : pct);
        __jinHost.applySurface(__jinHost.unfreezeFab, goat ? 55 : pct);
    }

    TextView buildWallpaperSectionTitle() {
        TextView wpTitle = new TextView(__jinHost);
        wpTitle.setText("主题界面");
        wpTitle.setTextSize(12);
        wpTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        wpTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));
        return wpTitle;
    }

    SeekBar createFabSizeSlider(TextView sizeValue) {
        SeekBar fabSizeBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(fabSizeBar);
        fabSizeBar.setMax(__jinHost.FAB_SIZE_MAX - __jinHost.FAB_SIZE_MIN);
        fabSizeBar.setProgress(__jinHost.fabSizeDp - __jinHost.FAB_SIZE_MIN);
        __jinHost.autoOpt732_2(fabSizeBar, sizeValue);
        return fabSizeBar;
    }

    SeekBar createFabYSlider(TextView yValue, int maxLiftDp, final Runnable refreshFabLabels) {
        SeekBar yBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(yBar);
        yBar.setMax(Math.max(0, maxLiftDp));
        yBar.setProgress(Math.max(0, Math.min(maxLiftDp, __jinHost.fabDy)));
        __jinHost.autoOpt736_2(refreshFabLabels, yBar);
        return yBar;
    }

    boolean sliderValueOnRight(SeekBar bar, TextView src) {
        android.view.ViewParent p = bar.getParent();
        if (!(p instanceof ViewGroup) || src == null) {
            return false;
        }
        ViewGroup group = (ViewGroup) p;
        return group.indexOfChild(src) > group.indexOfChild(bar);
    }

    void applyLiquidWallpaperRows(boolean liquid) {
        for (View v : __jinHost.liquidWallpaperRows) {
            if (v != null) {
                v.setVisibility(liquid ? View.GONE : View.VISIBLE);
            }
        }
        __jinHost.applyLiquidFrameRate();
        __jinHost.applyWindowBlur(__jinHost.getWindow(), __jinHost.fullBlurPct());
    }

    void applySurface(View v, int pct) {
        if (v == null) {
            return;
        }
        int p = Math.max(0, Math.min(100, pct));
        android.graphics.drawable.Drawable bg = v.getBackground();
        if (bg != null) {
            bg.mutate().setAlpha(Math.round(255f * p / 100f));
        }
    }

    View[] buildFontOpacityRow() {
        // 设置页与快面板字体：两处共用同一档缩放，80%–200%，拖动实时预览
        TextView fontLabel = __jinHost.createSecondaryTextLabel();
        SeekBar fontBar = __jinHost.createSeekBarWithMax(__jinHost.SETTINGS_FONT_MAX - __jinHost.SETTINGS_FONT_MIN);
        int fontStart = __jinHost.settingsFontPct();
        fontBar.setProgress(fontStart - __jinHost.SETTINGS_FONT_MIN);
        fontLabel.setText("界面字体大小：" + fontStart + "%");
        __jinHost.autoOpt719_0(fontBar, fontLabel);
        return new View[]{fontLabel, fontBar};
    }


    void refreshSliderPreviewValue() {
        if (__jinHost.sliderPreviewValueChip == null || __jinHost.sliderPreviewValueSource == null) {
            return;
        }
        __jinHost.sliderPreviewValueChip.post(() -> {
            if (__jinHost.sliderPreviewValueChip != null && __jinHost.sliderPreviewValueSource != null) {
                __jinHost.sliderPreviewValueChip.setText(__jinHost.sliderPreviewLabelText());
            }
        });
    }

    void applyColumns(int cols) {
        __jinHost.gridColumns = cols;
        __jinHost.iconManual = false;
        __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_COLUMNS), __jinHost.gridColumns)
                .putBoolean(__jinHost.lk(__jinHost.KEY_ICON_MANUAL), false).apply();
        if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
            __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_COLUMNS), __jinHost.gridColumns)
                    .putBoolean(__jinHost.otherKey(__jinHost.KEY_ICON_MANUAL), false).apply();
        }
        __jinHost.render();
    }

    LinearLayout buildPrivacyModeRow(LinearLayout spBody) {
        Object[] __autoOptOut = new Object[2];
        __jinHost.autoOpt681_1(spBody, __autoOptOut);
        final LinearLayout[] privacyBarRef = (LinearLayout[]) __autoOptOut[0];
        final LinearLayout privacyRow = (LinearLayout) __autoOptOut[1];

        // 隐私模式：点进去单选（开启 / 关闭），和主题模式同一套单选弹窗。
        // 关掉不需要确认；开启前先讲清楚代价（说明卡片：不再提醒 / 确认 / 返回），确认才真正打开。
        __jinHost.autoOpt745_3(privacyRow, privacyBarRef);
        return privacyRow;
    }

    void hideSliderPreviewValue() {
        if (__jinHost.sliderPreviewValueChip != null) {
            android.view.ViewParent p = __jinHost.sliderPreviewValueChip.getParent();
            if (p instanceof ViewGroup) {
                ((ViewGroup) p).removeView(__jinHost.sliderPreviewValueChip);
            }
            __jinHost.sliderPreviewValueChip = null;
        }
        __jinHost.sliderPreviewValueSource = null;
        __jinHost.sliderPreviewTitleSource = null;
    }

    int openSliderDp() {
        int maxDp = __jinHost.openSliderMaxDp();
        int saved = __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_LAYOUT_OPEN_H), -1);
        int dp;
        if (__jinHost.panelMode && __jinHost.panelOpenHeightDp >= 0) {
            dp = __jinHost.panelOpenHeightDp;
        } else {
            dp = saved >= 0 ? saved : maxDp;
        }
        return __jinHost.clampInt(dp, 0, maxDp);
    }

    String themeIconEntryText() {
        int mode = AppIconCache.getMode(__jinHost);
        if (mode != AppIconCache.MODE_THEME) {
            return "原生";
        }
        String manual = AppIconCache.getIconPackOverride(__jinHost);
        if (manual != null) {
            return __jinHost.shortPack(manual);
        }
        return "默认";
    }

    int openDialogHeightPx() {
        int maxDp = __jinHost.openSliderMaxDp();
        int saved = __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_LAYOUT_OPEN_H), -1);
        int dp;
        if (__jinHost.panelMode) {
            dp = __jinHost.panelOpenHeightDp >= 0 ? __jinHost.panelOpenHeightDp : (saved >= 0 ? saved : maxDp);
        } else {
            dp = saved >= 0 ? saved : __jinHost.LAYOUT_OPEN_MAX_DP;
        }
        dp = __jinHost.clampInt(dp, 0, maxDp);
        return __jinHost.clampInt(Ui.dp(__jinHost, dp), Ui.dp(__jinHost, 170), Ui.dp(__jinHost, maxDp));
    }

    void refreshFullBlurRow() {
        // 「全屏外模糊」只在页面背景没铺满时才有意义：流光整页色光（看不出外部），直接收起；
        // 默认（浅灰白底）与经典跟着背景透明度走——背景 100% 不透明时隐藏，调低就出现
        boolean show = __jinHost.fullBlurLabelView != null && !__jinHost.panelMode && !__jinHost.hidesTuningRows()
                && (100 - __jinHost.prefs().getInt(__jinHost.KEY_FULL_SURFACE, __jinHost.SURFACE_SOLID)) > 0;
        if (__jinHost.fullBlurLabelView != null) {
            __jinHost.setSliderRowVisibility(__jinHost.fullBlurLabelView, show ? View.VISIBLE : View.GONE);
        }
        if (__jinHost.fullBlurBarView != null) {
            __jinHost.setSliderRowVisibility(__jinHost.fullBlurBarView, show ? View.VISIBLE : View.GONE);
        }
    }

    static String sliderNumberUnit(String text) {
        if (text.contains("%")) {
            return "%";
        }
        if (text.contains("秒") || text.contains("分")) {
            return "秒";
        }
        if (text.contains("dp")) {
            return "dp";
        }
        return "";
    }

    void styleSeekBarsInternal(View v) {
        if (v instanceof SeekBar) {
            __jinHost.applyPrettySeekBar((SeekBar) v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                __jinHost.styleSeekBarsInternal(g.getChildAt(i));
            }
        }
    }

    void applyDialogHeight(android.app.Dialog dialog, int heightPx, int shadowPad) {
        android.view.Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        lp.height = heightPx + shadowPad * 2 + __jinHost.barCoverInset;
        int screenH = __jinHost.getResources().getDisplayMetrics().heightPixels;
        if (lp.y + lp.height > screenH) {
            lp.y = Math.max(-shadowPad, screenH - lp.height);
        }
        w.setAttributes(lp);
    }

    void applyFabSurface() {
        // 流光 / 光影：按钮底板固定玻璃底，不能再按「透明度」档位压 alpha，
        // 否则会被压成几乎全透明，看着像没渲染。
        // 经典 / 黑白走主题圆底 + 用户透明度档位，所以这里只认铺底玻璃的那几款。
        // （深空灰走玻璃底移植版，透明度档位在 applyFlowingFabBackdrop 里照默认压。）
        if (__jinHost.fabUsesGlass()) {
            __jinHost.applyFlowingFabBackdrop();
            return;
        }
        int pct = __jinHost.fabSurfaceStored();
        __jinHost.applySurface(__jinHost.fabGroup, pct);
        __jinHost.applySurface(__jinHost.unfreezeFab, pct);
    }

    LinearLayout buildEdgeLeftSlider() {
        LinearLayout edgeLeftBox = __jinHost.createVerticalBox();
        TextView edgeLeftLabel = __jinHost.createSecondaryLabel();
        edgeLeftLabel.setText("左边缘触发距离：" + __jinHost.edgeDpLabel(__jinHost.gestureEdgeLeftDp));
        SeekBar edgeLeftBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(edgeLeftBar);   // 与「搜索框透明度」同一套：按下透出、只剩这条滑块
        edgeLeftBar.setMax(__jinHost.GESTURE_EDGE_DP_MAX - __jinHost.GESTURE_EDGE_DP_MIN);
        edgeLeftBar.setProgress(Math.max(0, __jinHost.gestureEdgeLeftDp - __jinHost.GESTURE_EDGE_DP_MIN));
        __jinHost.autoOpt723_2(edgeLeftBar, edgeLeftLabel);
        edgeLeftBox.addView(edgeLeftLabel);
        edgeLeftBox.addView(edgeLeftBar);
        return edgeLeftBox;
    }

    LinearLayout buildEdgeRightSlider() {
        LinearLayout edgeRightBox = __jinHost.createVerticalBox();
        TextView edgeRightLabel = __jinHost.createSecondaryLabel();
        edgeRightLabel.setText("右边缘触发距离：" + __jinHost.edgeDpLabel(__jinHost.gestureEdgeRightDp));
        SeekBar edgeRightBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(edgeRightBar);   // 与「搜索框透明度」同一套：按下透出、只剩这条滑块
        edgeRightBar.setMax(__jinHost.GESTURE_EDGE_DP_MAX - __jinHost.GESTURE_EDGE_DP_MIN);
        edgeRightBar.setProgress(Math.max(0, __jinHost.gestureEdgeRightDp - __jinHost.GESTURE_EDGE_DP_MIN));
        __jinHost.autoOpt723_3(edgeRightBar, edgeRightLabel);
        edgeRightBox.addView(edgeRightLabel);
        edgeRightBox.addView(edgeRightBar);
        return edgeRightBox;
    }

    View[] buildFullBackgroundOpacityRow() {
            // 全屏背景透明度：整页底板（含状态栏那条）一起淡出
            TextView bgLabel = __jinHost.createSecondaryTextLabel();
            final SeekBar bgBar = new SeekBar(__jinHost);
            __jinHost.attachSliderPreview(bgBar);
            bgBar.setMax(100);
            int bgStart = 100 - Math.max(0, Math.min(100,
                    __jinHost.prefs().getInt(__jinHost.KEY_FULL_SURFACE, __jinHost.SURFACE_SOLID)));
            bgBar.setProgress(bgStart);
            bgLabel.setText("全屏背景透明度：" + bgStart + "%");
            __jinHost.autoOpt712_4(bgBar, bgLabel);
        return new View[]{bgLabel, bgBar};
    }

    View[] buildInnerOpacityRow() {
            // 半屏内侧（面板本体）透明度
            TextView innerLabel = __jinHost.createSecondaryTextLabel();
            final SeekBar innerBar = new SeekBar(__jinHost);
            __jinHost.attachSliderPreview(innerBar);
            innerBar.setMax(100);
            int innerStart = 100 - Math.max(0, Math.min(100,
                    __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_SURFACE), __jinHost.SURFACE_SOLID)));
            innerBar.setProgress(innerStart);
            innerLabel.setText("半屏列表背景透明度：" + innerStart + "%");
            __jinHost.autoOpt727_1(innerBar, innerLabel);
        return new View[]{innerLabel, innerBar};
    }

    LinearLayout buildWallpaperBlurSection() {
        // 壁纸自己的模糊度：0 完全清晰（默认），只影响这张壁纸，不动透明度/背景模糊那几条
        TextView wpBlurLabel = __jinHost.createSecondaryTextLabel();
        wpBlurLabel.setText("壁纸模糊度：" + __jinHost.wallpaperBlur + "%");
        SeekBar wpBlurBar = __jinHost.createSeekBarWithMax(100);
        wpBlurBar.setProgress(__jinHost.wallpaperBlur);
        __jinHost.autoOpt690_3(wpBlurBar, wpBlurLabel);
        LinearLayout wpBlurSectionBox = __jinHost.createVerticalBox();
        wpBlurSectionBox.addView(wpBlurLabel);
        wpBlurSectionBox.addView(wpBlurBar);
        __jinHost.wpBlurSection = wpBlurSectionBox;
        return wpBlurSectionBox;
    }

    android.widget.ScrollView createSettingsScrollView(LinearLayout root, LinearLayout box) {
        android.widget.ScrollView dialogScroll = new android.widget.ScrollView(__jinHost);
        __jinHost.settingsScrollView = dialogScroll;
        dialogScroll.setClipToPadding(false);
        dialogScroll.setFillViewport(true);
        // 去掉设置列表右侧滚动条：那条竖线在弹窗里像多出来的「尾巴」
        dialogScroll.setVerticalScrollBarEnabled(false);
        dialogScroll.addView(box, new android.widget.ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(dialogScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return dialogScroll;
    }

    int dockBallSurfacePct() {
        int def;
        if (__jinHost.dockUsesWallpaperBg()) {
            // 自定义壁纸：悬浮最近按钮透明度默认 50%
            def = 50;
        } else if (Skin.get(__jinHost) == Skin.GOAT) {
            // 羊年皮肤：悬浮最近按钮透明度默认 10%（存储的是不透明度 90）
            def = 90;
        } else if (Skin.get(__jinHost) == Skin.TREASURE) {
            // 默认皮肤：悬浮最近按钮透明度默认 30%（存储的是不透明度 70）
            def = 70;
        } else {
            def = __jinHost.DOCK_BALL_SURFACE_DEFAULT;
        }
        return Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.KEY_DOCK_BALL_SURFACE, def)));
    }

    View[] buildFullBlurOpacityRow() {
            // 全屏外模糊：0 = 外面一点不糊（透明），越大越模糊；与「全屏背景」解耦
            TextView blurLabel = __jinHost.createSecondaryTextLabel();
            final SeekBar blurBar = new SeekBar(__jinHost);
            __jinHost.attachSliderPreview(blurBar);
            blurBar.setMax(100);
            int blurStart = __jinHost.fullBlurPct();
            blurBar.setProgress(blurStart);
            blurLabel.setText("全屏外模糊：" + blurStart + "%");
            __jinHost.autoOpt735_2(blurBar, blurLabel);
            __jinHost.fullBlurLabelView = blurLabel;
            __jinHost.fullBlurBarView = blurBar;
        return new View[]{blurLabel, blurBar};
    }

    FreezeListActivity.IconSizeSlider buildIconSizeSlider() {
        // 图标大小：与列数同一套滑块样式，放在列数下面；范围随列宽自适应（一格放得下且不溢出）
        TextView sizeLabel = __jinHost.createSecondaryTextLabel();

        final SeekBar sizeBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(sizeBar);
        sizeBar.setMax(Math.max(1, __jinHost.iconSizeMaxDp() - __jinHost.iconSizeMinDp()));
        sizeBar.setProgress(Math.max(0, Math.min(sizeBar.getMax(),
                __jinHost.currentIconDp() - __jinHost.iconSizeMinDp())));
        __jinHost.autoOpt706_1(sizeBar, sizeLabel);
        sizeLabel.setText("应用图标大小：" + (sizeBar.getProgress() + __jinHost.iconSizeMinDp()) + "dp");

        return new FreezeListActivity.IconSizeSlider(sizeLabel, sizeBar);
    }

    int openSliderMaxDp() {
        int maxPx = __jinHost.openHeightMaxPx();
        if (__jinHost.panelMode) {
            int limit = __jinHost.openBottomLimitPx();
            if (limit > 0) {
                // 上沿留白：原来留 24dp，半屏设置页顶边偏低；收到 12dp 让最上沿再上移一点
                // （2026-12-10 用户要求，底边仍锚在面板上沿不变）
                maxPx = Math.min(maxPx,
                        limit - __jinHost.statusBarHeightPx() - Ui.dp(__jinHost, 12) - Ui.dp(__jinHost, 8));
            }
        }
        int dp = Math.round(maxPx / __jinHost.getResources().getDisplayMetrics().density);
        return __jinHost.clampInt(dp, 170, __jinHost.LAYOUT_OPEN_MAX_DP);
    }

    static int parseSliderNumber(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(-?\\d+)")
                .matcher(text.replace("+", ""));
        if (!m.find()) {
            return 0;
        }
        int first = Integer.parseInt(m.group(1));
        if (text.contains("分")) {
            java.util.regex.Matcher sec = java.util.regex.Pattern.compile("(\\d+)\\s*秒")
                    .matcher(text);
            return first * 60 + (sec.find() ? Integer.parseInt(sec.group(1)) : 0);
        }
        return first;
    }

    void refreshCompactCardTheme(AlertDialog d) {
        if (d == null || !d.isShowing() || d.getWindow() == null) {
            return;
        }
        View decor = d.getWindow().getDecorView();
        if (decor == null) {
            return;
        }
        View card = decor.findViewWithTag("compact_card");
        if (card != null) {
            __jinHost.applyFreshCompactCardBg(card);
        }
        __jinHost.refreshCompactCardText(decor);
    }

    void applyDockSkinBg() {
        if (__jinHost.dockShell == null || __jinHost.dockToggle == null) {
            return;
        }
        boolean leftSide = __jinHost.dockBallOnLeftSide(__jinHost.dockRootWidth());
        __jinHost.dockPillBg = __jinHost.buildDockPillBg(leftSide);
        __jinHost.updateDockShellOutline(leftSide);
        __jinHost.dockToggleStyleState = -1;
        __jinHost.applyDockArrowTint();
        __jinHost.applyDockToggleStyle(leftSide);
        if (!__jinHost.dockCollapsed && __jinHost.dockHost != null && __jinHost.dockHost.getVisibility() == View.VISIBLE) {
            __jinHost.dockShell.setBackground(__jinHost.dockPillBg);
            __jinHost.dockShell.setClipToOutline(true);
        }
    }

    void applyFullStyleTopButtons(boolean simple, boolean halfPanel) {
        int iconVis = simple ? View.GONE : View.VISIBLE;
        for (int id : new int[]{R.id.back, R.id.btn_settings, R.id.edit, R.id.add}) {
            View v = __jinHost.findViewById(id);
            if (v != null) {
                v.setVisibility(iconVis);
            }
        }
        // 半屏式：edit/add 隐藏，替换成右上角快面板按钮；新「半屏式」整条顶栏都隐藏
        View qpBtn = __jinHost.findViewById(R.id.btn_quick_panel_full);
        if (qpBtn != null) {
            qpBtn.setVisibility(simple && !halfPanel && __jinHost.geekMode ? View.VISIBLE : View.GONE);
            __jinHost.applyQuickPanelIconSize();
        }
    }

    LinearLayout buildWallpaperDimSection() {
        // 弹窗壁纸明暗度：0 = 全黑，100 = 原图，100–200 叠白提亮；出厂 100。
        // 放在模糊度上面，改完立刻刷新开着的设置页/快面板
        TextView wpDimLabel = __jinHost.createSecondaryTextLabel();
        wpDimLabel.setText("弹窗壁纸明暗度：" + __jinHost.wallpaperBright + "%");
        SeekBar wpDimBar = __jinHost.createSeekBarWithMax(200);
        wpDimBar.setProgress(__jinHost.wallpaperBright);
        __jinHost.autoOpt709_3(wpDimBar, wpDimLabel);
        // 这一段只在设了自定义壁纸时出现，没壁纸时整段收起
        LinearLayout wpDimSectionBox = __jinHost.createVerticalBox();
        wpDimSectionBox.addView(wpDimLabel);
        wpDimSectionBox.addView(wpDimBar);
        __jinHost.wpDimSection = wpDimSectionBox;
        return wpDimSectionBox;
    }

    SeekBar findSeekBar(View v) {
        if (v instanceof SeekBar) {
            return (SeekBar) v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                SeekBar s = __jinHost.findSeekBar(g.getChildAt(i));
                if (s != null) {
                    return s;
                }
            }
        }
        return null;
    }

    void applyFullscreenBarIcons() {
        if (__jinHost.panelMode) {
            return;
        }
        boolean lightBars = __jinHost.fullBarIconsLight(__jinHost.coldStartMask);
        WindowInsetsControllerCompat controller = __jinHost.statusIconsController();
        controller.setAppearanceLightStatusBars(lightBars);
        controller.setAppearanceLightNavigationBars(lightBars);
        // 半屏会写旧的 systemUiVisibility LIGHT 标志；来回切换后只走新版 controller 在部分
        // HyperOS 机型上不会清掉旧标志，表现为全屏不反色。这里新旧两条一起按最终明暗覆盖。
        android.view.Window w = __jinHost.getWindow();
        if (w == null) {
            return;
        }
        __jinHost.autoOpt738_2(lightBars, w);
    }

    void applyKeepLauncherIcon(boolean on) {
        // 两个方向（暂停↔冻结）切换都先彻底收起设置页，只留转化进度弹窗浮在列表上
        // （2026-12-15 用户：设置页挡住进度弹窗、要返回才看得见）。
        // commitKeepLauncherIcon 末尾对「开着的设置页」会 dismiss 后 post 重建，
        // 这里提前收起并置空，让它判定「没开过」从而不重建。
        __jinHost.dismissSettingsForMigrate();
        __jinHost.commitKeepLauncherIcon(on);
        if (on) {
            // 已有停用态的应用逐个迁到暂停态，否则图标仍缺失
            __jinHost.grayIconChecked = true;
            __jinHost.migrateFrozenToSuspend();
        } else {
            // 恢复默认冻结：暂停态应用立刻转回停用，图标随之消失
            __jinHost.migrateSuspendedToDisabled();
        }
    }

    void attachSliderPreview(SeekBar bar) {
        bar.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                __jinHost.beginSliderPreview((SeekBar) v);
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                __jinHost.endSliderPreview();
            } else {
                // 拖动过程里数值气泡跟着分组文本走：本条事件先到，SeekBar 还没算进度，
                // 所以 post 到下一拍再取，拿到的是刚更新过的文本
                __jinHost.refreshSliderPreviewValue();
            }
            return false;
        });
    }

    void buildFabBlurSource() {
        __jinHost.fabBlurSource = null;
        __jinHost.fabPlateKey = 0;
        if (__jinHost.wallpaperBitmap == null || __jinHost.wallpaperBitmap.isRecycled()) {
            return;
        }
        int pct = __jinHost.fabWpBlurPct();
        // 降采样倍数越大，放大回去越糊：0 档 4 倍（基本清晰），100 档 24 倍（很糊）
        __jinHost.fabBlurDiv = 4 + Math.round(pct * 0.2f);
        try {
            __jinHost.fabBlurSource = android.graphics.Bitmap.createScaledBitmap(__jinHost.wallpaperBitmap,
                    Math.max(1, __jinHost.wallpaperBitmap.getWidth() / __jinHost.fabBlurDiv),
                    Math.max(1, __jinHost.wallpaperBitmap.getHeight() / __jinHost.fabBlurDiv), true);
        } catch (Throwable ignored) {
        }
    }

    View[] buildSearchOpacityRow() {
        // 搜索框透明度：只属于全屏（半屏底部没有搜索框）；独立档位，与背景档位解耦
        if (!__jinHost.panelMode) {
            TextView searchLabel = __jinHost.createSecondaryTextLabel();

            final SeekBar searchBar = new SeekBar(__jinHost);
            __jinHost.attachSliderPreview(searchBar);
            searchBar.setMax(100);
            int searchStart = 100 - __jinHost.searchPct();
            searchBar.setProgress(searchStart);
            searchLabel.setText("搜索框透明度：" + searchStart + "%");
            __jinHost.autoOpt726_1(searchBar, searchLabel);
            return new View[]{searchLabel, searchBar};
        }
        return null;
    }

    LinearLayout buildWallpaperCurrentRow() {
        // 当前壁纸状态：左边「当前壁纸：」，右边值与「同步全局」那一行同字号、右对齐
        LinearLayout wpCurRow = __jinHost.createHorizontalBox();
        wpCurRow.setGravity(Gravity.CENTER_VERTICAL);
        wpCurRow.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        wpCurRow.setTag("ok_raw");
        TextView wpCurLabel = new TextView(__jinHost);
        wpCurLabel.setText("当前壁纸：");
        wpCurLabel.setTextSize(12);
        wpCurLabel.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        wpCurRow.addView(wpCurLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView wpState = __jinHost.createSecondaryTextLabel();
        __jinHost.autoOpt733_3(wpCurRow, wpState);
        return wpCurRow;
    }

    void showSoftGlowStylePickerDialog() {
        __jinHost.settingsSubKey = "softglow";
        __jinHost.showRadioChoiceDialog("色彩风格",
                "选择柔光的配色风格，切换后页面与所有弹窗立即生效。",
                Skin.SOFT_GLOW_NAMES, null,
                Skin.softGlowVariant(__jinHost),
                (dialog, which) -> {
                    dialog.dismiss();
                    Skin.setSoftGlowVariant(__jinHost, which);
                    if (__jinHost.softGlowStyleState != null) {
                        __jinHost.softGlowStyleState.setText(Skin.SOFT_GLOW_NAMES[which]);
                    }
                    __jinHost.applySkin(Skin.get(__jinHost), __jinHost.skinStateView);
                    LiquidBgDrawable.refreshAllThemes();
                });
    }

    void beginSliderPreview(SeekBar bar) {
        if (__jinHost.settingsSurfaceRoot == null || !__jinHost.sliderPreviewHidden.isEmpty() || __jinHost.sliderPreviewBgSaved) {
            return;
        }
        __jinHost.autoOpt728_2(bar);
        // 卡片背景临时摘掉，首页从这块区域透出来
        __jinHost.sliderPreviewBg = __jinHost.settingsSurfaceRoot.getBackground();
        __jinHost.sliderPreviewBgSaved = true;
        __jinHost.settingsSurfaceRoot.setBackground(null);
        // 只摘背景不够：applyDialogBg 给卡片设了圆角 outline，elevation 阴影还照着这块圆角画，
        // 于是页面已经透了、四边却残留一圈灰边。这里把 outline 一起清掉，阴影随之消失。
        __jinHost.sliderPreviewOutline = __jinHost.settingsSurfaceRoot.getOutlineProvider();
        __jinHost.sliderPreviewOutlineSaved = true;
        __jinHost.autoOpt664_1();
        // 整页隐掉后只剩这条滑块，数值靠一个小气泡显示
        __jinHost.showSliderPreviewValue(bar);
    }

    LinearLayout buildFabBlurSection() {
        // 底部冻结按钮模糊度：只在设了自定义壁纸时有意义。
        // 0 = 不模糊（清晰壁纸块），越大越模糊；底板透明度由「透明度」滑块单独控制
        TextView fabBlurLabel = __jinHost.createSecondaryTextLabel();
        fabBlurLabel.setText("底部按钮模糊度：" + __jinHost.fabWpBlurPct() + "%");
        SeekBar fabBlurBar = __jinHost.createSeekBarWithMax(100);
        fabBlurBar.setProgress(__jinHost.fabWpBlurPct());
        __jinHost.autoOpt695_4(fabBlurBar, fabBlurLabel);
        // 这一条只在设了自定义壁纸时出现；没设壁纸时底部按钮照旧走「透明度」那一档。
        // 不重建整页，只切显隐，设完壁纸立刻出现
        LinearLayout fabBlurRow = __jinHost.createVerticalBox();
        fabBlurRow.addView(fabBlurLabel);
        fabBlurRow.addView(fabBlurBar);
        fabBlurRow.setVisibility(View.GONE);
        __jinHost.fabBlurSection = fabBlurRow;
        return fabBlurRow;
    }

    FreezeListActivity.HeightSliderHolder buildSettingsHeightSlider(LinearLayout root, LinearLayout itsBody) {
        TextView openLabel = __jinHost.createSecondaryTextLabel();
        // 对齐「界面调节」其他行：正文子项统一 42dp 左缩进（okDotRowsIn 的规则，此控件在其之后才加入，需手动补上）
        openLabel.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        final SeekBar openBar = new SeekBar(__jinHost);
        itsBody.addView(openLabel);
        itsBody.addView(openBar);

        View divider = new View(__jinHost);
        divider.setBackgroundColor(__jinHost.getColor(R.color.divider));
        if (__jinHost.panelMode) {
            root.addView(divider, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(__jinHost, 0.5f))));
        }

        return new FreezeListActivity.HeightSliderHolder(openLabel, openBar);
    }

    void loadWallpaperFromPrefs() {
        __jinHost.wallpaperUri = __jinHost.prefs().getString(__jinHost.lk(__jinHost.KEY_WALLPAPER_URI), null);
        __jinHost.autoOpt725_3();
        __jinHost.wallpaperBright = Math.max(0, Math.min(200,
                __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_DIM), WallpaperSource.BRIGHT_DEFAULT)));
        if (__jinHost.wallpaperUri == null || __jinHost.wallpaperUri.isEmpty()) {
            return;
        }
        __jinHost.wallpaperSourceBitmap = __jinHost.decodeWallpaper(Uri.parse(__jinHost.wallpaperUri));
        if (__jinHost.wallpaperSourceBitmap == null) {
            // 图片被删或权限失效：清掉配置，回到原来的纯色/圆角底板
            __jinHost.wallpaperUri = null;
            __jinHost.prefs().edit().remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_URI)).apply();
            return;
        }
        __jinHost.rebuildWallpaperDrawable();
    }

    void mirrorWallpaperToOtherIfGlobal() {
        if (!__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
            return;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        String uri = __jinHost.prefs().getString(__jinHost.lk(__jinHost.KEY_WALLPAPER_URI), null);
        if (uri == null || uri.isEmpty()) {
            e.remove(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_URI));
        } else {
            e.putString(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_URI), uri);
        }
        e.putInt(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_BLUR), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_BLUR), 0));
        e.putInt(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_DIM),
                __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_DIM), WallpaperSource.BRIGHT_DEFAULT));
        e.apply();
        WallpaperSource.drop(__jinHost.panelMode ? WallpaperSource.MODE_FULL : WallpaperSource.MODE_PANEL);
    }

    void refreshForEffectiveSkinChange() {
        __jinHost.applySkinRowForWallpaper();
        __jinHost.applyLiquidWallpaperRows(__jinHost.hidesTuningRows());
        __jinHost.applyLiquidOpacityRows(__jinHost.hidesTuningRows());
        __jinHost.applyFullscreenSurface();
        __jinHost.applyWallpaperBackground();
        __jinHost.refreshFabWallpaperRows();
        __jinHost.refreshGlobalSurfaceBg();
        __jinHost.applySearchSurface();
        if (__jinHost.settingsDialog != null && __jinHost.settingsDialog.isShowing()) {
            if (Skin.flowing(__jinHost)) {
                Ui.attachLiquidBg(__jinHost.settingsDialog);
            } else {
                Ui.detachLiquidBg(__jinHost.settingsDialog);
            }
        }
    }

    void showRenameAppDialog(FreezeListActivity.Item it) {
        String system = __jinHost.systemLabel(it.pkg);
        String custom = __jinHost.customName(it.pkg);
        String initial = custom.isEmpty() ? system : custom;
        __jinHost.showRenameDialog("重命名应用", initial, "显示名称（留空恢复原名）", name -> {
            // 改回系统原名时不再存冗余的自定义名
            __jinHost.setCustomName(it.pkg, name.equals(system) ? "" : name);
            __jinHost.reload();
            __jinHost.toast(name.isEmpty() ? "已恢复系统名称" : "已重命名为「" + name + "」");
            return true;
        }, () -> {
            // 恢复默认名：清掉自定义名称，回到系统应用名
            __jinHost.setCustomName(it.pkg, "");
            __jinHost.reload();
            __jinHost.toast("已恢复系统名称");
        });
    }

    void showSkinPickerDialog(final TextView state) {
        __jinHost.settingsSubKey = "skin";
        __jinHost.showRadioChoiceDialog("主题皮肤", Skin.PICKER_NAMES, null,
                Skin.indexOf(Skin.get(__jinHost)),
                (dialog, which) -> {
                    dialog.dismiss();
                    int newSkin;
                    if (which == Skin.SOFT_GLOW_PICKER_INDEX) {
                        // 柔光行：已在组内则保持当前变体，否则默认光晕（行号用常量，别写字面量）
                        int cur = Skin.get(__jinHost);
                        newSkin = Skin.isSoftGlow(cur) ? cur : Skin.LIQUID_GLASS;
                    } else {
                        newSkin = Skin.at(which);
                    }
                    __jinHost.applySkin(newSkin, state);
                });
    }

    static boolean sliderNumberLike(CharSequence cs) {
        if (cs == null) {
            return false;
        }
        String s = cs.toString().trim();
        if (s.isEmpty()) {
            return false;
        }
        if (s.contains("立即")) {
            return true;
        }
        if (!s.matches(".*\\d.*")) {
            return false;
        }
        return s.contains("dp") || s.contains("%") || s.contains("秒") || s.contains("分")
                || s.matches("^[-+]?\\d+$");
    }

    void applyFlowingFabBackdrop() {
        if (__jinHost.fabGroup == null) {
            return;
        }
        // 玻璃只盖两成多不透明，色光直接垫在按钮底板里，雪花背后就是流动色光。
        // 半径必须始终等于整颗按钮的一半（fab_group = 按钮 + 四周 4dp 内边距）：固定 26dp 时
        // 按钮调到 50dp 以上就不再是正圆，会看到四个角被削成圆角方块
        float radius = Ui.dp(__jinHost, __jinHost.fabSizeDp + 8) / 2f;
        // 默认：玻璃层叠底（见 Ui.glassFabBg），关掉 elevation 系统阴影
        // 羊年皮肤底部按钮沿用默认皮肤的按钮结构与表现，底色由 GoatBg 提供。
        boolean treasure = Skin.treasure(__jinHost) || Skin.get(__jinHost) == Skin.GOAT;
        __jinHost.fabGroup.setBackground(__jinHost.fabLayerBg(radius));
        __jinHost.autoOpt662_3(radius, treasure);
        __jinHost.autoOpt720_2(treasure);
        // 羊年底部冻结圆钮保持 50% 不透明度；长按浮出的解冻圆钮为 55% 不透明度。
        if (Skin.get(__jinHost) == Skin.GOAT) {
            __jinHost.applySurface(__jinHost.fabGroup, 50);
            __jinHost.applySurface(__jinHost.unfreezeFab, 55);
            android.content.res.ColorStateList iconTint = ColorStateList.valueOf(
                    GoatBg.titleGold(Skin.night(__jinHost)));
            if (__jinHost.freezeBtn instanceof ImageView) {
                ((ImageView) __jinHost.freezeBtn).setImageTintList(iconTint);
            }
            if (__jinHost.unfreezeFab instanceof ImageView) {
                ((ImageView) __jinHost.unfreezeFab).setImageTintList(iconTint);
            }
        }
        // -2 标记当前是玻璃底，切回默认时 applyFabBackdrop 会按主题底恢复
        __jinHost.fabPlateKey = -2;
        __jinHost.applyMoveDoneFabSkin();
        // 半屏不再单独摘底/摘投影（2026-12-12 口径）：流光半屏那颗按钮要和全屏一致，
        // 默认/玻璃家族半屏也要保留玻璃底——统一按全屏的外观走。
    }

    void clearCustomWallpaper() {
        __jinHost.prefs().edit()
                .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_URI))
                .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_ZOOM))
                .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_DX))
                .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_DY))
                .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_BLUR))
                .remove(__jinHost.KEY_WALLPAPER_PREV_SKIN)
                .apply();
        __jinHost.wallpaperUri = null;
        __jinHost.wallpaperBlur = 0;
        __jinHost.releaseWallpaper();
        WallpaperSource.drop(__jinHost.srcMode());
        WallpaperSource.setLiveBlur(__jinHost.srcMode(), -1);
        __jinHost.mirrorWallpaperToOtherIfGlobal();
        __jinHost.refreshForEffectiveSkinChange();
        __jinHost.applySkin(Skin.get(__jinHost), null);
    }

    void dropWindowBlur() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
            return;
        }
        try {
            android.view.Window w = __jinHost.getWindow();
            if (w == null) {
                return;
            }
            android.view.WindowManager.LayoutParams attrs = w.getAttributes();
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            attrs.setBlurBehindRadius(0);
            w.setAttributes(attrs);
            __jinHost.appliedWindowBlurRadius = 0;
            __jinHost.appliedPanelBlurRadius = 0;
        } catch (Throwable ignored) {
        }
    }

    void showLiquidThemePickerDialog() {
        __jinHost.settingsSubKey = "liquid_theme";
        __jinHost.showRadioChoiceDialog("色光风格",
                "选择流光的色光配色，切换后页面与所有弹窗立即生效。",
                LiquidThemes.NAMES, null,
                Skin.theme(__jinHost),
                (dialog, which) -> {
                    dialog.dismiss();
                    Skin.setTheme(__jinHost, which);
                    if (__jinHost.liquidThemeState != null) {
                        __jinHost.liquidThemeState.setText(LiquidThemes.NAMES[which]);
                    }
                    // 切色光要重建液态层：设置页/快面板底板换新配色
                    __jinHost.applySkin(Skin.LIQUID, __jinHost.skinStateView);
                    // 页面色光层走 installLiquidPageBg 原地换色；其他还开着的弹窗底板一起刷
                    LiquidBgDrawable.refreshAllThemes();
                });
    }

    void applyFullscreenSurfaces(int pct) {
        // page_root 的底板已经交给窗口背景（applyWindowBackdrop），这里不再给它上第二层 alpha
        // 半屏式 / 典藏的顶栏底色交给各自容器，跳过 applySurface 避免无意义操作
        if (__jinHost.fullStyle() == 0) {
            __jinHost.applySurface(__jinHost.findViewById(R.id.page_header), __jinHost.headerSurfacePct());
        }
        // 横幅档位变了，顶栏文字/图标跟着重新取色（实心横幅用主题色，透出壁纸用壁纸色）
        __jinHost.applyHeaderTone();
        // 分组页胶囊整条一组：选中/未选中一起缩放，与页面背景互不影响
        if (__jinHost.tabBar != null) {
            int tabPct = __jinHost.tabSurfacePct();
            for (int i = 0; i < __jinHost.tabBar.getChildCount(); i++) {
                __jinHost.applySurface(__jinHost.tabBar.getChildAt(i), tabPct);
            }
        }
        // 格子自身没有底板（图标直接落在页面背景上），不需要遍历列表子 View
        // 搜索框颜色归自己的档位单独管，上面这轮铺完再盖回自己的 alpha
        __jinHost.applySearchSurface();
    }

    boolean darkBackdrop() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            try {
                android.app.WallpaperColors colors = android.app.WallpaperManager
                        .getInstance(__jinHost)
                        .getWallpaperColors(android.app.WallpaperManager.FLAG_SYSTEM);
                if (colors != null && colors.getPrimaryColor() != null) {
                    int c = colors.getPrimaryColor().toArgb();
                    double lum = (0.299 * android.graphics.Color.red(c)
                            + 0.587 * android.graphics.Color.green(c)
                            + 0.114 * android.graphics.Color.blue(c)) / 255.0;
                    return lum < 0.55;
                }
            } catch (Throwable ignored) {
                // 部分系统不给壁纸颜色，退回深浅色判断
            }
        }
        return __jinHost.nightMode();
    }

    void setSliderRowVisibility(View child, int visibility) {
        if (child == null) {
            return;
        }
        android.view.ViewParent p = child.getParent();
        if (p instanceof View && "ok_raw".equals(((View) p).getTag())) {
            View row = (View) p;
            row.setVisibility(visibility);
            if (visibility == View.VISIBLE && row instanceof ViewGroup) {
                // 上一轮可能只把某个子项设成了 GONE，整行恢复时一并还原
                ViewGroup g = (ViewGroup) row;
                for (int i = 0; i < g.getChildCount(); i++) {
                    g.getChildAt(i).setVisibility(View.VISIBLE);
                }
            }
            return;
        }
        child.setVisibility(visibility);
    }

    void showColumnsDialog(final Runnable onChanged) {
        __jinHost.settingsSubKey = "columns";
        final int[] values = {4, 5, 6, 7, 8};
        final String[] labels = new String[values.length];
        int current = 0;
        for (int i = 0; i < values.length; i++) {
            labels[i] = values[i] + " 个";
            if (values[i] == __jinHost.gridColumns) {
                current = i;
            }
        }
        __jinHost.showRadioChoiceDialog("每行图标个数", labels, null, current, (d, which) -> {
            d.dismiss();
            __jinHost.applyColumns(values[which]);
            if (onChanged != null) {
                onChanged.run();
            }
        });
    }

    void showTabFlipEffectDialog(final Runnable onChanged) {
        __jinHost.settingsSubKey = "tab_flip_effect";
        final String[] labels = FreezeListActivity.TAB_FLIP_EFFECT_NAMES;
        __jinHost.showRadioChoiceDialog("翻页效果", labels, null, __jinHost.tabFlipEffect,
                (d, which) -> {
                    d.dismiss();
                    __jinHost.tabFlipEffect = which;
                    __jinHost.prefs().edit()
                            .putInt(__jinHost.lk(FreezeListActivity.KEY_TAB_FLIP_EFFECT), which)
                            .apply();
                    __jinHost.listStateController.resetTabTransforms();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                });
    }

    void showTabFlipRateDialog(final Runnable onChanged) {
        __jinHost.settingsSubKey = "tab_flip_rate";
        final String[] labels = FreezeListActivity.TAB_FLIP_RATE_NAMES;
        __jinHost.showRadioChoiceDialog("翻页动画速率", labels, null, __jinHost.tabFlipRate,
                (d, which) -> {
                    d.dismiss();
                    __jinHost.tabFlipRate = which;
                    __jinHost.prefs().edit()
                            .putInt(__jinHost.lk(FreezeListActivity.KEY_TAB_FLIP_RATE), which)
                            .apply();
                    if (onChanged != null) {
                        onChanged.run();
                    }
                });
    }

    void applySkin(int which, TextView state) {
        // 液态→默认要重建底板，设置页会重新布局；先记住滚动位置，切完原样放回，别跳到顶部
        final int keepY = __jinHost.settingsScrollView == null ? 0 : __jinHost.settingsScrollView.getScrollY();
        Skin.set(__jinHost, which);
        TextView label = state != null ? state : __jinHost.skinStateView;
        if (label != null) {
            label.setText(Skin.isSoftGlow(which) ? "柔光" : Skin.name(which));
        }
        // 色光风格 / 流光形态只有流光有；柔光色彩风格只有柔光组有
        // 「性能 / 省电」给流光 / 柔光组 / 典藏
        boolean liquidOnly = which == Skin.LIQUID;
        boolean softGlow = Skin.isSoftGlow(which);
        boolean powerVisible = Skin.powerApplicable(__jinHost);
        __jinHost.autoOpt663_2(liquidOnly, powerVisible, softGlow);
        __jinHost.autoOpt720_3(which);
        if (__jinHost.settingsScrollView != null) {
            final int y = keepY;
            __jinHost.settingsScrollView.postDelayed(() -> __jinHost.settingsScrollView.scrollTo(0, y), 32);
        }
    }

    void applySliderTitleTextSize(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            if (!(g.getChildAt(i) instanceof SeekBar)) {
                continue;
            }
            // 往左找最近的 TextView：是标题就用它；若先碰到的是数值（（50%）这种）说明标题不在这一层
            for (int j = i - 1; j >= 0; j--) {
                View c = g.getChildAt(j);
                if (!(c instanceof TextView)) {
                    continue;
                }
                String s = ((TextView) c).getText().toString().trim();
                if (s.startsWith("（") && s.endsWith("）")) {
                    break;
                }
                ((TextView) c).setTextSize(12);
                break;
            }
        }
    }

    LinearLayout buildFullStyleRow(boolean panelMode) {
        // 全屏风格：默认 = 存值 2，经典 = 存值 0，典藏 = 存值 1；半屏形态不显示该设置。
        TextView fullStyleState = __jinHost.createSecondaryTextLabel();
        fullStyleState.setGravity(Gravity.END);
        String styleName = __jinHost.fullStyle() == 2 ? "默认"
                : __jinHost.fullStyle() == 3 ? "半屏式"
                : __jinHost.fullStyle() == 1 ? "典藏" : "经典";
        fullStyleState.setText(styleName);
        LinearLayout fullStyleRow = __jinHost.createHorizontalBox();
        fullStyleRow.setGravity(Gravity.CENTER_VERTICAL);
        fullStyleRow.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        fullStyleRow.setTag("ok_raw");
        fullStyleRow.setClickable(true);
        TextView fullStyleLabel = new TextView(__jinHost);
        fullStyleLabel.setText("全屏风格");
        __jinHost.autoOpt714_4(fullStyleLabel, fullStyleRow, fullStyleState);
        __jinHost.addSubRowArrow(fullStyleRow);
        fullStyleRow.setVisibility(panelMode ? View.GONE : View.VISIBLE);
        return fullStyleRow;
    }

    void refreshFabWallpaperRows() {
        __jinHost.applySkinRowForWallpaper();
        boolean glass = __jinHost.hidesTuningRows();
        boolean wp = __jinHost.wallpaperBitmap != null && !glass;
        if (__jinHost.fabBlurSection != null) {
            // 自定义壁纸下按钮与贴边条同用全局壁纸底（走壁纸模糊度），不再保留独立的按钮模糊度
            __jinHost.fabBlurSection.setVisibility(View.GONE);
        }
        if (__jinHost.fabAlphaSection != null) {
            // 自定义壁纸下也保留「透明度」滑块：手动调底板不透明度，和上面的模糊度解耦
            __jinHost.fabAlphaSection.setVisibility(glass ? View.GONE : View.VISIBLE);
        }
        // 明暗度 / 壁纸模糊度只对自定义壁纸有意义，没壁纸时收起
        if (__jinHost.wpDimSection != null) {
            __jinHost.wpDimSection.setVisibility(wp ? View.VISIBLE : View.GONE);
        }
        if (__jinHost.wpBlurSection != null) {
            __jinHost.wpBlurSection.setVisibility(wp ? View.VISIBLE : View.GONE);
        }
    }

    void resetSurfaceAlphaDeep(View v) {
        Drawable bg = v.getBackground();
        if (bg != null) {
            Object tag = v.getTag(__jinHost.TAG_BASE_BG_ALPHA);
            int base;
            if (tag instanceof Integer) {
                base = (Integer) tag;
            } else {
                base = bg.getAlpha();
                v.setTag(__jinHost.TAG_BASE_BG_ALPHA, base);
            }
            bg.mutate().setAlpha(base);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                __jinHost.resetSurfaceAlphaDeep(g.getChildAt(i));
            }
        }
    }

    void applyFullscreenSurface() {
        if (__jinHost.panelMode) {
            return;
        }
        int pct = __jinHost.fullSurfacePct();
        // 拖动滑块时窗口底板也跟着走：整页背景的 alpha 始终只有一个来源
        __jinHost.applyWindowBackdrop();
        __jinHost.applyFullscreenSurfaces(pct);
        android.view.Window w = __jinHost.getWindow();
        if (w == null) {
            return;
        }
        transparentSystemBars(w);
        __jinHost.applyWindowBlur(w, __jinHost.fullBlurPct());
    }

    private void transparentSystemBars(android.view.Window w) {
        // 窗口背景已经覆盖整块窗口（含状态栏/导航栏那两条），系统栏再刷一层同色会比页面更实；
        // 首帧前也不该让系统栏先按主题里的 page_bg 实心铺一条白，所以这里统一保持完全透明。
        // 锁罩盖着时同样保持透明：罩子本身是 MATCH_PARENT 挂在 content 上、已经覆盖到状态栏
        // 和导航区，系统栏再刷一层同色会让顶部比中间更暗（2026-12-11 20:06 反馈的色差）。
        int sysBar = android.graphics.Color.TRANSPARENT;
        w.setStatusBarColor(sysBar);
        w.setNavigationBarColor(sysBar);
    }

    TextView findSliderValueSource(SeekBar bar) {
        android.view.ViewParent p = bar.getParent();
        if (!(p instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) p;
        int idx = group.indexOfChild(bar);
        for (int i = idx + 1; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView && __jinHost.sliderNumberLike(((TextView) child).getText())) {
                return (TextView) child;
            }
        }
        for (int i = idx - 1; i >= 0; i--) {
            View child = group.getChildAt(i);
            if (child instanceof TextView) {
                return (TextView) child;
            }
        }
        return null;
    }

    void showSliderNumberDialog(final SeekBar bar, final TextView label) {
        String text = label.getText().toString().trim();
        int current = __jinHost.parseSliderNumber(text);
        int offset = current - bar.getProgress();
        int min = offset;
        int max = offset + bar.getMax();
        String unit = __jinHost.sliderNumberUnit(text);

        EditText[] inputRef = new EditText[1];
        TextView[] backRef = new TextView[1];
        TextView[] okRef = new TextView[1];
        LinearLayout card = __jinHost.buildSliderNumberCard(unit, min, max, current, inputRef, backRef, okRef);
        final EditText input = inputRef[0];
        final TextView back = backRef[0];
        final TextView ok = okRef[0];
        AlertDialog d = new AlertDialog.Builder(__jinHost).setView(card).create();
        d.show();
        Ui.roundAlertDialog(d);
        __jinHost.autoOpt659_2(d, input);
        __jinHost.autoOpt710_4(back, bar, d, input, max, min, offset, ok);
    }

    String sliderPreviewLabelText() {
        if (__jinHost.sliderPreviewValueSource == null) {
            return "";
        }
        String value = __jinHost.sliderPreviewValueSource.getText().toString().trim();
        if (__jinHost.sliderPreviewTitleSource == null) {
            return value;
        }
        // 去掉两端的中文括号，气泡里只留「32dp / 73%」这种
        if (value.startsWith("（")) {
            value = value.substring(1);
        }
        if (value.endsWith("）")) {
            value = value.substring(0, value.length() - 1);
        }
        String title = __jinHost.sliderPreviewTitleSource.getText().toString().trim();
        if (title.isEmpty()) {
            return value;
        }
        return title + "：" + value;
    }

    void splitSliderValue(TextView label, TextView value) {
        String full = label.getText().toString();
        int cut = Math.max(full.lastIndexOf('：'), full.lastIndexOf(':'));
        if (cut <= 0 || cut >= full.length() - 1) {
            return;
        }
        String title = full.substring(0, cut).trim();
        String tail = full.substring(cut + 1).trim();
        if (title.isEmpty() || tail.isEmpty()) {
            return;
        }
        value.setText("（" + tail + "）");
        // 手势调节那几行跟 LSPosed 特权一样带「└ 」前缀：外部 setText 写的是不带前缀的文案，
        // 切分后在这里统一补回去
        if (__jinHost.branchSliderLabels.contains(label) && !title.startsWith("└")) {
            title = "└ " + title;
        }
        __jinHost.splittingSliderValue = true;
        label.setText(title);
        __jinHost.splittingSliderValue = false;
    }

    void bindSliderNumberWalk(View v, TextView[] lastValue) {
        if (v instanceof TextView && __jinHost.sliderNumberLike(((TextView) v).getText())) {
            lastValue[0] = (TextView) v;
        }
        if (v instanceof SeekBar) {
            SeekBar bar = (SeekBar) v;
            TextView label = lastValue[0];
            if (label != null && __jinHost.sliderNumberBound.get(bar) == null
                    && __jinHost.sliderNumberBound.get(label) == null) {
                __jinHost.autoOpt707_2(bar, label);
                __jinHost.sliderNumberBound.put(label, Boolean.TRUE);
            }
            lastValue[0] = null;
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                __jinHost.bindSliderNumberWalk(g.getChildAt(i), lastValue);
            }
        }
    }

    TextView buildSettingsTitleRow(LinearLayout header) {
        LinearLayout titleRow = __jinHost.createHorizontalBox();
        // 权限段贴着「设置」的底部对齐
        titleRow.setGravity(Gravity.BOTTOM);
        titleRow.setPadding(0, Ui.dp(__jinHost, 4), 0, 0);
        TextView title = new TextView(__jinHost);
        title.setText("设置");
        // 与 OK 浏览器菜单左上角「菜单」同档：20sp 粗体、正文主色
        title.setTextSize(20);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        title.setSingleLine(true);
        title.setIncludeFontPadding(false);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Object[] __autoOut_autoOpt714_2 = new Object[1];
        __jinHost.privilegeSettingsController.buildPrivilegeTitleRow(header, titleRow, __autoOut_autoOpt714_2);
        TextView privTitle = (TextView) __autoOut_autoOpt714_2[0];
        __jinHost.privilegeSettingsController.bindPrivilegeTitle(privTitle);
        return title;
    }

    void splitSliderValueRow(ViewGroup parent, final TextView label, SeekBar bar) {
        Object[] __autoOut_autoOpt724_3 = new Object[3];
        __jinHost.autoOpt724_3(bar, label, parent, __autoOut_autoOpt724_3);
        int idx = ((Integer) __autoOut_autoOpt724_3[0]).intValue();
        ViewGroup.LayoutParams rowLp = (ViewGroup.LayoutParams) __autoOut_autoOpt724_3[1];
        LinearLayout row = (LinearLayout) __autoOut_autoOpt724_3[2];

        TextView value = __jinHost.createSecondaryLabel();
        __jinHost.refactorStep590(parent, label, idx, rowLp, row, value);
        label.setLongClickable(false);
        __jinHost.sliderNumberBound.remove(label);
        value.setOnLongClickListener(v -> {
            if (!__jinHost.sliderNumberLike(value.getText())) {
                return false;
            }
            __jinHost.showSliderNumberDialog(bar, value);
            return true;
        });
        __jinHost.sliderNumberBound.put(bar, Boolean.TRUE);
        __jinHost.sliderNumberBound.put(value, Boolean.TRUE);
        __jinHost.autoOpt670_4(label, row, value);
    }

    void applyFloatingWindowType() {
        if (!__jinHost.floatPanelRequested || !__jinHost.panelMode) {
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        // Android 12 起系统禁止窗口 add 后修改 type，直接保留普通半屏 Activity，
        // 避免快捷方式「打开半屏列表」触发 Window type can not be changed。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            __jinHost.floatPanelApplied = false;
            return;
        }
        if (!Settings.canDrawOverlays(__jinHost)) {
            return;
        }
        try {
            android.view.WindowManager.LayoutParams lp = __jinHost.getWindow().getAttributes();
            lp.type = android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            lp.windowAnimations = 0;
            lp.flags &= ~android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            // setAttributes 内部会同步到 decor 并调用 updateViewLayout，无需重复调用。
            __jinHost.getWindow().setAttributes(lp);
            __jinHost.floatPanelApplied = true;
        } catch (Throwable ignored) {
            // 个别 ROM 禁止 Activity 窗口换类型：保留原本 Activity 页面，不影响列表功能。
            __jinHost.floatPanelApplied = false;
        }
    }

    void applySettingsFontScale(View root, int pct) {
        Ui.applyFontScale(root, pct / 100f);
    }

    void endSliderPreview() {
        __jinHost.hideSliderPreviewValue();
        if (!__jinHost.sliderPreviewHidden.isEmpty()) {
            for (View v : __jinHost.sliderPreviewHidden) {
                v.setVisibility(View.VISIBLE);
            }
            __jinHost.sliderPreviewHidden.clear();
        }
        __jinHost.autoOpt711_4();
        if (__jinHost.sliderPreviewDim >= 0f) {
            if (__jinHost.settingsDialog != null && __jinHost.settingsDialog.getWindow() != null) {
                android.view.Window w = __jinHost.settingsDialog.getWindow();
                android.view.WindowManager.LayoutParams lp = w.getAttributes();
                lp.dimAmount = __jinHost.sliderPreviewDim;
                w.setAttributes(lp);
            }
            __jinHost.sliderPreviewDim = -1f;
        }
        if (__jinHost.sliderPreviewScrimHidden) {
            __jinHost.showPanelScrim();
            __jinHost.sliderPreviewScrimHidden = false;
        }
    }

    void showClearWallpaperDialog(final TextView stateView) {
        __jinHost.settingsSubKey = "wallpaper";
        // 标题用系统弹窗标题样式，和「主题皮肤 / 全屏风格」一致；正文单独用紧凑小字
        TextView desc = Ui.text(__jinHost, "清除后设置页与列表恢复默认底色。", 12, Ui.TEXT_SECONDARY, false);
        int padH = Ui.dp(__jinHost, 20);
        desc.setPadding(padH, Ui.dp(__jinHost, 4), padH, Ui.dp(__jinHost, 4));
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setTitle("是否清除壁纸？")
                .setView(desc)
                .setNegativeButton("清除", (dialog, which) -> {
                    __jinHost.clearCustomWallpaper();
                    if (stateView != null) {
                        stateView.setText("未设置");
                        stateView.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
                    }
                })
                .setPositiveButton("返回", null)
                .create();
        d.setOnDismissListener(dialog -> __jinHost.onSettingsSubClosed("wallpaper"));
        d.show();
        Ui.roundAlertDialog(d);
        __jinHost.applySettingsAlignment(d);
    }

    LinearLayout buildThemeModeRow() {
        final TextView themeModeState = new TextView(__jinHost);
        __jinHost.themeModeStateView = themeModeState;
        themeModeState.setTextSize(11);
        themeModeState.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        themeModeState.setGravity(Gravity.END);
        themeModeState.setText(ThemeMode.name(__jinHost));
        LinearLayout themeModeRow = __jinHost.createHorizontalBox();
        themeModeRow.setGravity(Gravity.CENTER_VERTICAL);
        themeModeRow.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        themeModeRow.setTag("ok_raw");
        themeModeRow.setClickable(true);
        TextView themeModeLabel = new TextView(__jinHost);
        themeModeLabel.setText("深浅主题");
        themeModeLabel.setTextSize(12);
        themeModeLabel.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        themeModeRow.addView(themeModeLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        themeModeRow.addView(themeModeState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        themeModeRow.setOnClickListener(v -> __jinHost.showThemeModePicker());
        __jinHost.addSubRowArrow(themeModeRow);
        return themeModeRow;
    }

    void addTagPickerHeading(LinearLayout root, final int mode) {
        // 标题与「白名单列表」同一套：内容内左对齐，16sp 加粗，不再用系统标题的内缩。
        String headingText = mode == __jinHost.TAG_MODE_LOCK ? __jinHost.channelActionName("锁屏") + "分组"
                : mode == __jinHost.TAG_MODE_BG ? __jinHost.channelActionName("后台定时") + "分组"
                : mode == __jinHost.TAG_MODE_TOMB ? "即停(LSPosed)分组"
                : mode == __jinHost.TAG_MODE_LAUNCHER ? "桌面始终显示分组"
                : __jinHost.channelActionName("划卡") + "分组";
        TextView heading = Ui.text(__jinHost, headingText, 15, Ui.TEXT_PRIMARY, true);
        root.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(__jinHost);
        hint.setText(mode == __jinHost.TAG_MODE_LOCK
                ? "锁屏定时压制时，应用的分组与勾选项有交集才压制；一个都不勾则不压制。"
                : mode == __jinHost.TAG_MODE_BG
                ? "应用退到后台时，分组与勾选项有交集才压制；一个都不勾则不压制。"
                : mode == __jinHost.TAG_MODE_TOMB
                ? "应用退到后台时，分组与勾选项有交集才即停；一个都不勾则不即停。"
                : mode == __jinHost.TAG_MODE_LAUNCHER
                ? "应用的分组与勾选项有交集时，冻结后仍在桌面显示；一个都不勾则全部隐藏。"
                : "应用的分组与勾选项有交集才压制；一个都不勾则不压制。");
        hint.setTextSize(10);
        hint.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(__jinHost, 5);
        root.addView(hint, hlp);
    }

    void pushBeautyToOther() {
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        String wpUri = __jinHost.prefs().getString(__jinHost.lk(__jinHost.KEY_WALLPAPER_URI), null);
        if (wpUri == null || wpUri.isEmpty()) {
            e.remove(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_URI));
        } else {
            e.putString(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_URI), wpUri);
        }
        e.putInt(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_BLUR), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_BLUR), 0))
                .putInt(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_DIM),
                        __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_DIM), WallpaperSource.BRIGHT_DEFAULT))
                .putBoolean(__jinHost.otherKey(__jinHost.KEY_HIDE_TAB_ROW),
                        __jinHost.prefs().getBoolean(__jinHost.lk(__jinHost.KEY_HIDE_TAB_ROW), false))
                .putBoolean(__jinHost.otherKey(__jinHost.KEY_SHOW_NAME),
                        __jinHost.prefs().getBoolean(__jinHost.lk(__jinHost.KEY_SHOW_NAME), true))
                .putInt(__jinHost.otherKey(__jinHost.KEY_COLUMNS), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_COLUMNS), __jinHost.COLUMNS))
                .putInt(__jinHost.otherKey(__jinHost.KEY_ICON_DP), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_ICON_DP), 52))
                .putBoolean(__jinHost.otherKey(__jinHost.KEY_ICON_MANUAL),
                        __jinHost.prefs().getBoolean(__jinHost.lk(__jinHost.KEY_ICON_MANUAL), false))
                .putInt(__jinHost.otherKey(__jinHost.KEY_SETTINGS_SURFACE),
                        __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_SETTINGS_SURFACE), 0))
                .putInt(__jinHost.otherKey(__jinHost.KEY_ICON_ALPHA), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_ICON_ALPHA), 0));
        __jinHost.autoOpt698_1(e);
        WallpaperSource.drop(__jinHost.panelMode ? WallpaperSource.MODE_FULL : WallpaperSource.MODE_PANEL);
    }

    void applyFullStyle() {
        if (__jinHost.panelMode) {
            return;
        }
        Object[] __autoOut_autoOpt717_0 = new Object[2];
        __jinHost.autoOpt717_0(__autoOut_autoOpt717_0);
        boolean simple = ((Boolean) __autoOut_autoOpt717_0[0]).booleanValue();
        View pageHeader = (View) __autoOut_autoOpt717_0[1];
        __jinHost.autoOpt654_0(pageHeader, simple);
        __jinHost.applyFullStyleTitle(simple);
        View bar = __jinHost.findViewById(R.id.full_bottom_bar);
        if (bar != null) {
            bar.setVisibility(simple ? View.VISIBLE : View.GONE);
        }
        View barDivider = __jinHost.findViewById(R.id.full_bar_divider);
        if (barDivider != null) {
            barDivider.setVisibility(simple ? View.VISIBLE : View.GONE);
        }
        __jinHost.autoOpt665_0(simple);
        __jinHost.applyFullBottomIconTone();
        // 顶栏文字/图标色放最后：上面恢复底卡、切标题对齐时都动过颜色，
        // 这里统一按「当前横幅是否实心 + 壁纸明暗」收口一次，和重进页面时的取色一致
        __jinHost.applyHeaderTone();
        // 典藏头部放最后：applyHeaderTone 会统一改标题色与快面板图标 tint，
        // 这里再按参考图覆盖一次（白色卡片、大标题、统计副标题、蓝色圆按钮、纯白搜索框）
        __jinHost.applyDianzangHeader();
    }

    void applyFullStyleTitle(boolean simple) {
        // 半屏式：标题左对齐，首字与下方搜索框左边缘对齐（1～N 个字都一致）
        if (__jinHost.titleView != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) __jinHost.titleView.getLayoutParams();
            if (simple) {
                // 关键：去掉 minimumWidth 的撑宽，否则 1～3 个字时文字会在被撑宽的框里居中显示
                __jinHost.titleView.setMinimumWidth(0);
                lp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
                // 14dp（搜索容器 paddingStart）+ 12dp（搜索框 marginStart）= 26dp 是搜索框左缘对齐位；
                // 再 +4.4dp 是用户按 PS 微调后的最终位置（1280px 宽屏上文字左沿 x=103px，原 26dp 落在 x=89px）
                lp.leftMargin = Ui.dp(__jinHost, 30.4f);
                __jinHost.titleView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                __jinHost.titleView.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY); // 文字对齐跟随 gravity，防止被主题/皮肤设成居中
                // 保留长按热区：右侧补 24dp padding，不影响文字左边缘
                __jinHost.titleView.setPadding(0, __jinHost.titleView.getPaddingTop(), Ui.dp(__jinHost, 24), __jinHost.titleView.getPaddingBottom());
            } else {
                __jinHost.titleView.setMinimumWidth(Ui.dp(__jinHost, 88));
                lp.gravity = Gravity.CENTER;
                lp.leftMargin = 0;
                __jinHost.titleView.setGravity(Gravity.CENTER);
                __jinHost.titleView.setTextAlignment(View.TEXT_ALIGNMENT_GRAVITY);
                __jinHost.titleView.setPadding(0, __jinHost.titleView.getPaddingTop(), 0, __jinHost.titleView.getPaddingBottom());
                __jinHost.titleView.setTextColor(Skin.get(__jinHost) == Skin.GOAT
                ? GoatBg.titleGold(Skin.night(__jinHost))
                : Ui.color(__jinHost, R.color.text_primary));
            }
            __jinHost.titleView.setLayoutParams(lp);
        }
    }

    void applyFullscreenTextColors() {
        if (__jinHost.panelMode) {
            return;
        }
        int color = __jinHost.getColor(R.color.fs_text_muted);
        int[] ids = {R.id.count};
        for (int id : ids) {
            View v = __jinHost.findViewById(id);
            if (v instanceof TextView) {
                ((TextView) v).setTextColor(color);
            }
        }
        // 系统应用页那句提示按用户口径保持灰色（次要文字色），不跟着上面压成实心黑/白
        if (__jinHost.sysHint != null) {
            __jinHost.sysHint.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        }
        if (__jinHost.search != null) {
            // 占位文字跟设置页条目同一种次要灰；压在壁纸上时按壁纸明暗取可读色
            int sc = searchPageFg();
            __jinHost.search.setTextColor(sc);
            __jinHost.search.setHintTextColor(sc);
            // 左侧放大镜与占位文字同色（矢量图内置灰色，这里统一改 tint）
            __jinHost.search.setCompoundDrawableTintList(ColorStateList.valueOf(sc));
        }
    }

    void bindSettingsDismissCleanup(android.app.Dialog dialog) {
        dialog.setOnDismissListener(d -> {
            Ui.unregisterSheetCard(dialog);
            Ui.clearSettingsHost(dialog);
            if (__jinHost.settingsDialog == dialog) {
                __jinHost.settingsDialog = null;
            }
            __jinHost.settingsBox = null;
            __jinHost.settingsSearchBtn = null;
            __jinHost.settingsSearchInput = null;
            __jinHost.settingsSearchOpen = false;
            __jinHost.settingsVisibilityBackup.clear();
            if (__jinHost.dialogFrameAnim != null) {
                __jinHost.dialogFrameAnim.cancel();
                __jinHost.dialogFrameAnim = null;
            }
            __jinHost.layoutExpanded = false;
            __jinHost.layoutOpenY = Integer.MIN_VALUE;
            __jinHost.layoutDialog = null;
            __jinHost.panelOpenHeightDp = -1;
            __jinHost.settingsSurfaceRoot = null;
            __jinHost.settingsScrollView = null;
            // 设置页关闭：撤掉宿主 Activity 上的压暗层，状态栏图标恢复常态
            __jinHost.hidePanelScrim();
        });
        // 压暗在 show 前一瞬挂上：Activity 层 scrim 管背景压暗 + 状态栏图标，替代窗口 dim
    }

    LinearLayout buildLiquidThemeRow() {
        // 色光风格：选流光才显示，点开选不同色光配色
        __jinHost.liquidThemeState = new TextView(__jinHost);
        __jinHost.liquidThemeState.setTextSize(11);
        __jinHost.liquidThemeState.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        __jinHost.liquidThemeState.setGravity(Gravity.END);
        __jinHost.liquidThemeState.setText(LiquidThemes.NAMES[Skin.theme(__jinHost)]);
        LinearLayout row = new LinearLayout(__jinHost);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        row.setTag("ok_raw");
        row.setClickable(true);
        TextView themeLabel = new TextView(__jinHost);
        themeLabel.setText("色光风格");
        themeLabel.setTextSize(12);
        themeLabel.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        row.addView(themeLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(__jinHost.liquidThemeState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(v -> __jinHost.showLiquidThemePickerDialog());
        __jinHost.addSubRowArrow(row);
        row.setVisibility(Skin.liquid(__jinHost) ? View.VISIBLE : View.GONE);
        __jinHost.liquidThemeRow = row;
        return row;
    }

    LinearLayout buildSkinRow() {
        // 主题皮肤：默认（静止浅灰白底）/ 流光（渐变 + 缓慢漂移的色光）/ 经典（纯色或自定义壁纸）
        final TextView skinState = new TextView(__jinHost);
        __jinHost.skinStateView = skinState;
        skinState.setTextSize(11);
        skinState.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        skinState.setGravity(Gravity.END);
        skinState.setText(Skin.pickerName(__jinHost));
        LinearLayout row = new LinearLayout(__jinHost);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        row.setTag("ok_raw");
        row.setClickable(true);
        TextView skinLabel = new TextView(__jinHost);
        skinLabel.setText("主题皮肤");
        skinLabel.setTextSize(12);
        skinLabel.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        row.addView(skinLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(skinState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(v -> __jinHost.showSkinPickerDialog(skinState));
        __jinHost.addSubRowArrow(row);
        __jinHost.skinRow = row;
        return row;
    }

    LinearLayout buildSoftGlowStyleRow() {
        // 柔光色彩风格：选柔光组才显示，光晕/光影/冰霜/深海
        __jinHost.softGlowStyleState = new TextView(__jinHost);
        __jinHost.softGlowStyleState.setTextSize(11);
        __jinHost.softGlowStyleState.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        __jinHost.softGlowStyleState.setGravity(Gravity.END);
        __jinHost.softGlowStyleState.setText(Skin.SOFT_GLOW_NAMES[Skin.softGlowVariant(__jinHost)]);
        LinearLayout row = new LinearLayout(__jinHost);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        row.setTag("ok_raw");
        row.setClickable(true);
        TextView softGlowLabel = new TextView(__jinHost);
        softGlowLabel.setText("色彩风格");
        softGlowLabel.setTextSize(12);
        softGlowLabel.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        row.addView(softGlowLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(__jinHost.softGlowStyleState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(v -> __jinHost.showSoftGlowStylePickerDialog());
        __jinHost.addSubRowArrow(row);
        row.setVisibility(Skin.isSoftGlow(Skin.get(__jinHost)) ? View.VISIBLE : View.GONE);
        __jinHost.softGlowStyleRow = row;
        return row;
    }

    void refreshGlobalSurfaceBg() {
        // uiMode 是静态槽位：在设置页里点同步时不会走 applyWallpaperBackground，
        // 这里先对齐当前形态，弹窗才能取到对应那张壁纸
        WallpaperSource.setUiMode(__jinHost.srcMode());
        // 底部冻结/解冻按钮：主题圆底（浅色浅蓝白 + 蓝雪花，深色深灰），颜色随主题反色。
        // 透明度按用户档位走（2.10.29 口径，默认 60% → 通透），不再强制 255 实心。
        // 只在「没有自定义壁纸、也不是流光」时套主题圆底：否则会把壁纸磨砂底 / 流光玻璃底覆盖掉。
        // 经典皮肤与默认同款按钮，也走这条。
        if (!__jinHost.fabUsesGlass() && __jinHost.wallpaperBitmap == null) {
            if (__jinHost.fabGroup != null) {
                __jinHost.fabGroup.setBackgroundResource(R.drawable.bg_fab_freeze);
            }
            if (__jinHost.unfreezeFab != null) {
                __jinHost.unfreezeFab.setBackgroundResource(R.drawable.bg_fab_freeze);
            }
            __jinHost.applyFabSurface();
        }
        if (__jinHost.settingsSurfaceRoot != null) {
            __jinHost.settingsSurfaceRoot.setTag(Ui.TAG_GOAT_FULL_WATERMARK, Boolean.TRUE);
            Ui.applyDialogBg(__jinHost.settingsSurfaceRoot);
            __jinHost.applySettingsSurfaceAlpha(__jinHost.settingsSurfaceRoot);
        }
        if (__jinHost.quickPanelRootView != null) {
            Ui.applyDialogBg(__jinHost.quickPanelRootView);
            __jinHost.applyQuickPanelSurfaceAlpha(__jinHost.quickPanelRootView);
        }
        __jinHost.applyDockSkinBg();
    }

    void applySliderNumberTo(SeekBar bar, int progress) {
        SeekBar.OnSeekBarChangeListener l = null;
        // mOnSeekBarChangeListener 声明在 ProgressBar 上（不是 SeekBar），
        // 直接对 SeekBar 取 declaredField 会抛 NoSuchFieldException，导致「只动滑块不写设置」：
        // 这里沿父类往上找，找不到再退回 setProgress。
        for (Class<?> c = bar.getClass(); c != null && l == null; c = c.getSuperclass()) {
            try {
                java.lang.reflect.Field f = c.getDeclaredField("mOnSeekBarChangeListener");
                f.setAccessible(true);
                Object v = f.get(bar);
                if (v instanceof SeekBar.OnSeekBarChangeListener) {
                    l = (SeekBar.OnSeekBarChangeListener) v;
                }
            } catch (NoSuchFieldException ignored) {
                // 继续往父类找
            } catch (Throwable ignored) {
                break;
            }
        }
        bar.setOnSeekBarChangeListener(null);
        bar.setProgress(Math.max(0, Math.min(bar.getMax(), progress)));
        bar.setOnSeekBarChangeListener(l);
        if (l != null) {
            l.onStartTrackingTouch(bar);
            l.onProgressChanged(bar, bar.getProgress(), true);
            l.onStopTrackingTouch(bar);
        }
    }

    LinearLayout[] buildGestureSettingsSection() {
        // 手势功能：说明已改为开启「长按列表空白处手势」时弹窗；下面是长按空白后上滑
        // （半屏进全屏）/ 下滑（全屏回半屏）的触发距离滑块，实时生效；整块最后插到「分组」上面

        // 手势滑块与边缘设置收进这一层，标题右侧箭头负责折叠
        final LinearLayout gestureBody = __jinHost.createGestureSettingsBody();

        Object[] __autoOut_autoOpt701_2 = new Object[3];
        __jinHost.autoOpt701_2(gestureBody, __autoOut_autoOpt701_2);
        LinearLayout gestureTail = (LinearLayout) __autoOut_autoOpt701_2[0];
        final LinearLayout[] gestureAdjustRef = (LinearLayout[]) __autoOut_autoOpt701_2[1];
        TextView gestureAdjustTitle = (TextView) __autoOut_autoOpt701_2[2];
        gestureAdjustTitle.setTextSize(12);
        gestureAdjustTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        gestureAdjustTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));
        // 「查看说明」已去掉：说明改为开启「长按列表空白处手势」时弹一次
        LinearLayout gestureAdjustHead = __jinHost.collapsibleHead(gestureAdjustTitle, gestureBody,
                __jinHost.KEY_SETTINGS_GESTURE_COLLAPSED, null, null,
                R.drawable.ic_qp_hold_head, "触发距离与边缘触发");
        gestureAdjustRef[0] = gestureAdjustHead;
        gestureAdjustHead.setVisibility(View.VISIBLE);
        __jinHost.autoOpt657_4(gestureAdjustHead, gestureBody);
        if (gestureBody.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) gestureBody.getParent()).removeView(gestureBody);
        }
        gestureTail.setVisibility(__jinHost.gestureEnabled ? View.VISIBLE : View.GONE);
        return new LinearLayout[]{gestureAdjustHead, gestureBody};
    }

    FreezeListActivity.SettingsHeaderHolder buildSettingsHeader(LinearLayout root, LinearLayout box, int pad) {
        // 标题行：右侧加一个高度调节入口，不挤占「完成」与关闭位置
        LinearLayout header = __jinHost.createHorizontalBox();
        header.setGravity(Gravity.CENTER_VERTICAL);
        // 右缘与内容列一致（box 右 padding 16dp）：× 的笔画右缘对齐「个性设置」行尾 ›
        header.setPadding(pad, Ui.dp(__jinHost, 2), 0, 0);
        // 标题拆成「设置」（可长按拖动）+「（当前权限：X）」（只保留单击刷新）两段：
        // 拖动只在「设置」两个字上生效，权限段的点击与长按不会被拖动手势吞掉
        TextView title = __jinHost.buildSettingsTitleRow(header);

        // 中间留白，把右上角搜索与关闭入口推到最右；搜索框与耗电审计同一套放大镜 ↔ 输入框展开逻辑
        header.addView(new View(__jinHost), new LinearLayout.LayoutParams(
                0, 1, 1f));

        final ImageView settingsSearchBtn = __jinHost.buildSettingsSearchButton(header);

        final EditText settingsInput = __jinHost.buildSettingsSearchInput(header, box);

        __jinHost.bindSettingsSearchActions(settingsInput, settingsSearchBtn, box);

        final int doneHitLeft = Ui.dp(__jinHost, 16);
        final android.widget.ImageButton done = __jinHost.buildSettingsCloseButton(header, settingsSearchBtn, doneHitLeft);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 搜索图标：热区向上延到设置页边缘、向右延到 X 最左缘；X 保持现有范围
        __jinHost.installHeaderTouchTargets(root, settingsSearchBtn, done, doneHitLeft);
        return new FreezeListActivity.SettingsHeaderHolder(title, done);
    }

    void applyPageWallpaperTextColors() {
        if (__jinHost.panelMode) {
            __jinHost.autoOpt695_0();
            if (__jinHost.search != null) {
                // 搜索框文字与设置页条目同一种次要灰；羊年皮肤用暖棕色
                int sc = searchPageFg();
                __jinHost.search.setTextColor(sc);
                __jinHost.search.setHintTextColor(sc);
                __jinHost.search.setCompoundDrawableTintList(ColorStateList.valueOf(sc));
            }
        } else {
            // 全屏「半屏式」底栏与半屏那一行同款，一起跟随壁纸明暗
            __jinHost.applyFullBottomIconTone();
        }
        // 应用名的颜色不是绑定时现算的，而是 render 时算好存进 cellNameColor 再复用；
        // 壁纸一变（尤其清除自定义壁纸）必须在这里重算，否则重绑上去的还是上一套反色，
        // 表现为「名称要重进页面才恢复」
        __jinHost.cellNameColor = __jinHost.wpPageFg(Ui.color(__jinHost, R.color.text_primary));
        if (__jinHost.gridAdapter != null) {
            __jinHost.gridAdapter.notifyDataSetChanged();
        }
        __jinHost.renderTabBar();
        __jinHost.applyHeaderTone();
        // 全屏搜索框的文字/提示/放大镜也跟随壁纸明暗（壁纸变更后重刷）
        __jinHost.applyFullscreenTextColors();
        __jinHost.applyEmptyStateWallpaperColors();
    }

    void applyPrettySeekBar(SeekBar bar) {
        int trackColor = (Ui.color(__jinHost, R.color.text_secondary) & 0x00FFFFFF) | 0x3D000000;
        int arrowColor = (Ui.color(__jinHost, R.color.text_secondary) & 0x00FFFFFF) | 0x99000000;
        int thumbColor = Ui.color(__jinHost, R.color.text_secondary);
        // 固定宽度的小滑块（如「面板未展开高度」76dp）不做右边收窄、把手也缩小一档
        ViewGroup.LayoutParams lp = bar.getLayoutParams();
        boolean narrow = lp != null && lp.width > 0 && lp.width < Ui.dp(__jinHost, 150);
        bar.setProgressDrawable(new FreezeListActivity.SlimSeekTrack(trackColor, arrowColor,
                Ui.dp(__jinHost, narrow ? 1.5f : 2f), 0));
        bar.setSplitTrack(false);
        // 胶囊把手：高度只比滑杆（2dp/1.5dp）略大一点，宽度不变方便手指按住
        // 把手宽度：12dp 视觉上偏胖，按用户 2026-12-13 19:29 口径再缩一档
        int tw = Ui.dp(__jinHost, narrow ? 7 : 8);
        int th = Ui.dp(__jinHost, narrow ? 2.5f : 3.5f);
        android.graphics.drawable.GradientDrawable thumb =
                new android.graphics.drawable.GradientDrawable();
        thumb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        thumb.setColor(thumbColor);
        thumb.setCornerRadius(th / 2f);
        thumb.setSize(tw, th);
        bar.setThumb(thumb);
        bar.setThumbOffset(0);
        bar.setPadding(bar.getPaddingLeft(), Ui.dp(__jinHost, 4),
                narrow ? bar.getPaddingRight() : Ui.dp(__jinHost, 24), Ui.dp(__jinHost, 4));
        // 触摸高度不跟着把手一起缩，维持原来的 10dp/8dp，不然细把手很难拖中
        int barH = Math.max(th + Ui.dp(__jinHost, 4), Ui.dp(__jinHost, narrow ? 8 : 10));
        bar.setMinimumHeight(barH);
        bar.setMaxHeight(barH);
    }

    void commitKeepLauncherIcon(boolean on) {
        __jinHost.keepLauncherIcon = on;
        __jinHost.prefs().edit().putBoolean(__jinHost.KEY_KEEP_LAUNCHER_ICON, on).apply();
        // 显示图标模式下专属通道实际走 suspend：开关名称同步改成「暂停」
        __jinHost.refreshChannelNames();
        // 冻结方式变了要立刻下发：LSPosed 配置 + Shizuku/守护的 suspend 字段
        FreezeSync.syncAsync(__jinHost);
        ShizukuLite.syncAsync(__jinHost);
        if (__jinHost.layoutKeepIconEntry != null) {
            // 左边分组已经是「当前方式」，这里只刷右边的值
            __jinHost.okSetValue(__jinHost.layoutKeepIconEntry, __jinHost.okValue(__jinHost.keepIconEntryText()));
        }
        // 方式切换后标题跟随刷新（默认名时变：暂停列表/冻结列表；用户自定义则不变）
        __jinHost.applyListTitle();
        // 底部按钮的图标也跟着「当前方式」换：暂停 → 双杠，冻结 → 雪花
        __jinHost.updateFabIcon();
        // 设置页里「底部冻结按钮 / 底部暂停按钮」「冻结保护 / 暂停保护」这些小标题是建页时定下的，
        // 切完方式不重建就一直是旧字样（2026-12-12 用户反馈）；与授权方式切换同一套做法：重建一次
        if (__jinHost.settingsDialog != null && __jinHost.settingsDialog.isShowing()) {
            android.app.Dialog old = __jinHost.settingsDialog;
            __jinHost.settingsDialog = null;
            old.dismiss();
            __jinHost.main.postDelayed(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed() && __jinHost.settingsDialog == null) {
                    __jinHost.showLayoutDialog();
                }
            }, 120);
        }
    }

    void applyHeaderTone() {
        __jinHost.applyQuickPanelIconSkin();
        if (__jinHost.panelMode) {
            return;
        }
        if (__jinHost.fullStyle() == 2) {
            // 典藏（现「默认」）：头部完全透明、没有横幅底色，标题必须按自定义壁纸
            // 明暗反色（用户 18:30「自定义壁纸下，那个标题不反色」）。
            // 用 wpPageFg 而不是 headerFgColor，避免被「横幅透明度」档位挡住。
            // 右上角图标已无底色，跟随顶栏文字色，不能固定白色。
            if (__jinHost.titleView != null) {
                __jinHost.titleView.setTextColor(Skin.get(__jinHost) == Skin.GOAT
                        ? GoatBg.titleGold(Skin.night(__jinHost))
                        : __jinHost.wpPageFg(Ui.color(__jinHost, R.color.text_primary)));
            }
            View qp = __jinHost.findViewById(R.id.btn_quick_panel_full);
            if (qp instanceof ImageView) {
                ((ImageView) qp).setImageTintList(ColorStateList.valueOf(__jinHost.headerFgColor()));
            }
            return;
        }
        int fg = __jinHost.headerFgColor();
        if (__jinHost.titleView != null) {
            __jinHost.titleView.setTextColor(fg);
        }
        for (int id : new int[]{R.id.back, R.id.btn_settings, R.id.edit, R.id.add,
                R.id.btn_quick_panel_full}) {
            View v = __jinHost.findViewById(id);
            if (v instanceof ImageView) {
                ((ImageView) v).setImageTintList(ColorStateList.valueOf(fg));
            }
        }
    }

    void applyWindowBackdrop() {
        android.view.Window w = __jinHost.getWindow();
        if (w == null || __jinHost.panelMode) {
            return;
        }
        int pct = __jinHost.fullSurfacePct();
        int alpha = __jinHost.coldStartMask ? 255 : Math.round(255f * pct / 100f);
        // 窗口背景保持全透明，整页底色只由 page_root 一层承担，避免两层各带一次 alpha
        w.setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
        transparentSystemBars(w);
        // 新系统默认会给透明导航栏/状态栏加一层对比度保护色（那条灰底），
        // 会让状态栏区域和页面背景不是同一个颜色；全屏页统一关掉
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            try {
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            } catch (Throwable ignored) {
            }
        }
        __jinHost.setPageBackdropAlpha(alpha);
        // 外面糊到什么程度由「全屏外模糊」单独控制（0 = 外面看得清，100 = 最糊）
        __jinHost.applyWindowBlur(w, __jinHost.fullBlurPct());
        __jinHost.applyFullscreenBarIcons();
    }

    FreezeListActivity.FabSliderRows buildFabSliderRows() {
        // 悬浮按钮位置：横向以「底部居中」为 0 左右偏，纵向以贴底为 0 往上抬，拖动即时生效
        final float density = __jinHost.getResources().getDisplayMetrics().density;
        final int xMinDp = Math.round((__jinHost.fabInsetPx() - __jinHost.fabCenterX()) / density);
        final int xMaxDp = Math.round((__jinHost.fabMaxX() - __jinHost.fabCenterX()) / density);
        // 「距底部」滑块最大值 = 按钮到列表顶部的真实空间：大屏平板可一直拖到顶部，但不会超过顶部
        final int maxLiftDp = Math.max(0, Math.round(__jinHost.fabMaxLiftPx() / density));

        TextView fabTitle = new TextView(__jinHost);
        // 暂停模式（保留桌面图标）下这块调的是暂停按钮，标题与图标一起换（2026-12-12 用户口径）
        fabTitle.setText("底部按钮");
        fabTitle.setTextSize(12);
        fabTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        fabTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));

        TextView xValue = __jinHost.createSecondaryTextLabel();
        TextView sizeValue = __jinHost.createSecondaryTextLabel();
        sizeValue.setText("按钮大小：" + __jinHost.fabSizeDp + "dp");
        SeekBar fabSizeBar = __jinHost.createFabSizeSlider(sizeValue);
        TextView yValue = __jinHost.createSecondaryTextLabel();
        final Runnable refreshFabLabels = () -> {
            xValue.setText("左右偏移：" + (__jinHost.fabDx > 0 ? "+" : "") + __jinHost.fabDx + "dp");
            yValue.setText("距底部：" + __jinHost.fabDy + "dp");
        };
        SeekBar xBar = __jinHost.createFabXSlider(xValue, xMinDp, xMaxDp, refreshFabLabels);
        SeekBar yBar = __jinHost.createFabYSlider(yValue, maxLiftDp, refreshFabLabels);
        refreshFabLabels.run();
        return new FreezeListActivity.FabSliderRows(fabTitle, fabSizeBar, sizeValue, xValue, yValue,
                refreshFabLabels, xBar, yBar);
    }



    EditText buildSettingsSearchInput(LinearLayout header, LinearLayout box) {
        Object[] __autoOut_autoOpt691_2 = new Object[1];
        __jinHost.autoOpt691_2(__autoOut_autoOpt691_2);
        final EditText settingsInput = (EditText) __autoOut_autoOpt691_2[0];
        // 搜索框内放大镜固定为 13.5dp × 13.5dp，不影响其它页面共用图标
        android.graphics.drawable.Drawable scIcon = settingsInput.getCompoundDrawablesRelative()[0];
        if (scIcon != null) {
            scIcon = scIcon.mutate();
            int scSize = Ui.dp(__jinHost, 13.5f);
            scIcon.setBounds(0, 0, scSize, scSize);
            settingsInput.setCompoundDrawablesRelative(scIcon, null, null, null);
        }
        settingsInput.setCompoundDrawablePadding(Ui.dp(__jinHost, 6));
        settingsInput.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                Ui.color(__jinHost, R.color.text_secondary)));
        settingsInput.setPadding(Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 3), Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 3));
        settingsInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        settingsInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        settingsInput.setVisibility(View.GONE);
        LinearLayout.LayoutParams settingsInputLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 129), Ui.dp(__jinHost, 25));
        settingsInputLp.gravity = Gravity.CENTER_VERTICAL;
        settingsInputLp.leftMargin = Ui.dp(__jinHost, 3);
        __jinHost.settingsSearchInput = settingsInput;
        __jinHost.settingsBox = box;
        // 光标只跟随输入法：键盘未拉起时不显示也不闪烁，拉起后才显示并闪烁
        __jinHost.bindCursorToIme(settingsInput);
        header.addView(settingsInput, settingsInputLp);
        return settingsInput;
    }

    LinearLayout buildWallpaperSettingsSection() {
        // 自定义壁纸：作为背景层的底图，透明度/模糊仍由上面的背景滑块叠加；半屏与全屏各存各的。
        // 视图先收进 wps，最后整体插到「底部冻结按钮调节」上面
        LinearLayout wps = __jinHost.createVerticalBox();
        TextView wpTitle = __jinHost.buildWallpaperSectionTitle();
        LinearLayout wpCurRow = __jinHost.buildWallpaperCurrentRow();
        // 壁纸状态/操作/模糊/同步选项都收进这一层，标题右侧箭头可折叠
        LinearLayout wpBody = __jinHost.createVerticalBox();
        __jinHost.addWallpaperCollapsibleHead(wps, wpTitle, wpBody);
        // 主题模式：跟随系统 / 浅色模式 / 深色模式，放在「主题皮肤」上面
        LinearLayout themeModeRow = __jinHost.buildThemeModeRow();
        LinearLayout globalSyncRow = __jinHost.buildGlobalSyncRow();
        wpBody.addView(globalSyncRow);
        wpBody.addView(themeModeRow);
        LinearLayout skinRow = __jinHost.buildSkinRow();
        LinearLayout liquidThemeRow = __jinHost.buildLiquidThemeRow();
        LinearLayout liquidShapeRow = __jinHost.buildLiquidShapeRow();
        wpBody.addView(skinRow);
        wpBody.addView(liquidThemeRow);
        Object[] __autoOut_autoOpt691_3 = new Object[1];
        __jinHost.autoOpt691_3(globalSyncRow, liquidShapeRow, liquidThemeRow, skinRow, themeModeRow, wpBody, wpCurRow, __autoOut_autoOpt691_3);
        LinearLayout wpDimSectionBox = (LinearLayout) __autoOut_autoOpt691_3[0];
        wpBody.addView(wpDimSectionBox);

        __jinHost.autoOpt660_2(wpBody, wpCurRow, wpDimSectionBox);
        __jinHost.applyLiquidWallpaperRows(__jinHost.hidesTuningRows());
        // 没设自定义壁纸时，明暗度与壁纸模糊度不显示
        __jinHost.refreshFabWallpaperRows();
        // 普通模式保留「主题界面」
        return wps;
    }

    void rebuildWallpaperDrawable() {
        if (__jinHost.wallpaperSourceBitmap == null) {
            __jinHost.wallpaperDrawable = null;
            return;
        }
        final Bitmap base = __jinHost.wallpaperSourceBitmap;
        final int pct = __jinHost.wallpaperBlur;
        final String uri = __jinHost.wallpaperUri;
        final int mode = __jinHost.srcMode();
        if (pct <= 0 || uri == null) {
            __jinHost.swapWallpaperBitmap(base);
            return;
        }
        __jinHost.swapWallpaperBitmap(WallpaperSource.quickBlur(__jinHost, uri, base, pct, mode));
        __jinHost.IO.execute(() -> {
            final Bitmap full = WallpaperSource.blurred(__jinHost, uri, base, pct, mode);
            __jinHost.main.post(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed() || full == null) {
                    return;
                }
                // 期间又换了图/档位，就丢弃这次结果，避免把旧档位的模糊挂上去
                if (__jinHost.wallpaperBlur != pct || !uri.equals(__jinHost.wallpaperUri)
                        || __jinHost.wallpaperSourceBitmap != base) {
                    return;
                }
                __jinHost.swapWallpaperBitmap(full);
                __jinHost.applyWallpaperBackground();
            });
        });
    }

    void showSliderPreviewValue(SeekBar bar) {
        if (__jinHost.settingsSurfaceRoot == null || bar == null) {
            return;
        }
        android.view.ViewParent pp = __jinHost.settingsSurfaceRoot.getParent();
        if (!(pp instanceof ViewGroup)) {
            return;
        }
        ViewGroup host = (ViewGroup) pp;
        __jinHost.sliderPreviewValueSource = __jinHost.findSliderValueSource(bar);
        if (__jinHost.sliderPreviewValueSource == null) {
            return;
        }
        Object[] __autoOut_autoOpt690_0 = new Object[2];
        __jinHost.autoOpt690_0(bar, __autoOut_autoOpt690_0);
        TextView chip = (TextView) __autoOut_autoOpt690_0[0];
        android.graphics.drawable.GradientDrawable bubble = (android.graphics.drawable.GradientDrawable) __autoOut_autoOpt690_0[1];
        Object[] __autoOut_autoOpt723_4 = new Object[3];
        __jinHost.autoOpt723_4(bar, bubble, chip, host, __autoOut_autoOpt723_4);
        int[] barLoc = (int[]) __autoOut_autoOpt723_4[0];
        int[] hostLoc = (int[]) __autoOut_autoOpt723_4[1];
        final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) __autoOut_autoOpt723_4[2];
        __jinHost.autoOpt660_3(bar, barLoc, host, hostLoc, lp);
        int above = barLoc[1] - hostLoc[1] - host.getPaddingTop() - Ui.dp(__jinHost, 26);
        // 默认贴在滑块上沿外侧；滑块贴屏幕顶时改放下沿，别压住滑块
        lp.topMargin = above >= 0 ? above
                : barLoc[1] - hostLoc[1] - host.getPaddingTop() + bar.getHeight() + Ui.dp(__jinHost, 4);
        host.addView(chip, lp);
        __jinHost.sliderPreviewValueChip = chip;
    }

    boolean sliderPressOnNumber(TextView tv, float x) {
        CharSequence cs = tv == null ? null : tv.getText();
        if (cs == null || x < 0f) {
            return true;
        }
        String s = cs.toString();
        int start = -1;
        for (int i = 0; i < s.length(); i++) {
            if (Character.isDigit(s.charAt(i))) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return true;
        }
        Object[] __autoOut_autoOpt717_3 = new Object[2];
        __jinHost.autoOpt717_3(s, start, tv, __autoOut_autoOpt717_3);
        int end = ((Integer) __autoOut_autoOpt717_3[0]).intValue();
        android.text.Layout lay = (android.text.Layout) __autoOut_autoOpt717_3[1];
        if (lay == null || lay.getLineCount() > 1) {
            return true;
        }
        float padLeft = tv.getTotalPaddingLeft();
        float left = lay.getPrimaryHorizontal(start) + padLeft;
        float right = lay.getPrimaryHorizontal(end) + padLeft;
        // 两侧各放宽 2dp：手指很难压在像素级边界上
        float slop = Ui.dp(__jinHost, 2);
        return x >= left - slop && x <= right + slop;
    }

    FreezeListActivity.ExpandToggleHolder buildSettingsExpandToggle(LinearLayout root) {
        // 倒三角那一行的整行都是热区：图形本身不吃点击，点到两侧空白同样能展开/收起
        LinearLayout toggleRow = __jinHost.createHorizontalBox();
        toggleRow.setGravity(Gravity.CENTER);
        toggleRow.setPadding(0, Ui.dp(__jinHost, 2), 0, Ui.dp(__jinHost, 2));
        toggleRow.setBackground(null);
        toggleRow.setStateListAnimator(null);
        toggleRow.setElevation(0f);
        final android.widget.ImageButton sizeToggle = new android.widget.ImageButton(__jinHost);
        // 一开就是展开态时箭头直接朝上，不做「先朝下再翻上去」的那一下
        sizeToggle.setImageResource(__jinHost.buildExpanded
                ? R.drawable.ic_chevron_up : R.drawable.ic_chevron_down);
        // 纯图形开关：不要水波纹、背景和阴影，按下只做展开/收起
        sizeToggle.setBackground(null);
        sizeToggle.setStateListAnimator(null);
        sizeToggle.setElevation(0f);
        sizeToggle.setClickable(false);
        sizeToggle.setFocusable(false);
        sizeToggle.setContentDescription("调节面板高度");
        sizeToggle.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sizeToggle.setPadding(Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4), Ui.dp(__jinHost, 4));
        toggleRow.addView(sizeToggle, new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 28), Ui.dp(__jinHost, 28)));
        // 全屏取消设置页折叠功能，同时不显示折叠页底栏
        if (__jinHost.panelMode) {
            root.addView(toggleRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        return new FreezeListActivity.ExpandToggleHolder(toggleRow, sizeToggle);
    }

    void setPageBackdropAlpha(int alpha) {
        View root = __jinHost.findViewById(R.id.page_root);
        if (root == null) {
            return;
        }
        // 液态皮肤：底色交给 decor 最底层的 LiquidBgView，页面根必须完全透明
        if (Skin.flowing(__jinHost)) {
            root.setBackground(null);
            // 默认（浅灰白底）皮肤的整页底就是那层静止底色，让「全屏列表背景透明度」
            // 也能调到它：透明度调低时露出窗口后面的内容，配合「全屏外模糊」一起用；
            // 流光仍按色光整页铺满，不跟着这一档走
            View pageBg = ((ViewGroup) __jinHost.getWindow().getDecorView()).findViewWithTag("liquid_page_bg");
            if (pageBg != null) {
                pageBg.setAlpha(__jinHost.hidesTuningRows() ? 1f : alpha / 255f);
            }
            return;
        }
        if (__jinHost.wallpaperDrawable != null) {
            // 新实例：同一个 drawable 重复 setBackground 不会触发重绘
            WallpaperDrawable next = new WallpaperDrawable(__jinHost.wallpaperBitmap, 0);
            next.setAlpha(alpha);
            root.setBackground(next);
        } else {
            // 底色沿用 2.10.13 的 page_bg；列表区与底栏同色，透明度只由这一层承担
            int base = Ui.color(__jinHost, R.color.page_bg);
            root.setBackground(new ColorDrawable(android.graphics.Color.argb(alpha,
                    android.graphics.Color.red(base),
                    android.graphics.Color.green(base),
                    android.graphics.Color.blue(base))));
        }
    }

    void styleDianzangSearchAndTabs(View rightGroup, View search) {
        if (rightGroup != null) {
            // 用户 14:52「快面板回到之前的位置」：撤销上一步的 9dp 右对齐，
            // 回到原来的 26dp（参考图蓝圆按钮右边缘 366.9dp / 屏宽 392.7dp → 右距约 25.8dp）。
            rightGroup.setPadding(rightGroup.getPaddingLeft(), rightGroup.getPaddingTop(),
                    Ui.dp(__jinHost, 26), rightGroup.getPaddingBottom());
        }
        if (search instanceof EditText) {
            EditText et = (EditText) search;
            // 用户 17:40 口径：搜索框外观恢复 app 默认（跟随「搜索框透明度」档位、
            // 16dp 圆角、focus 描边），不铺纯白；只保留按参考图调好的宽高尺寸。
            LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) et.getLayoutParams();
            // 搜索区 padding 14dp + 这里 7dp = 21dp，贴参考图左右约 24.5dp
            slp.leftMargin = Ui.dp(__jinHost, 7);
            slp.rightMargin = Ui.dp(__jinHost, 7);
            slp.height = Ui.dp(__jinHost, 44);
            et.setLayoutParams(slp);
            et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            // 尺寸改完后按当前皮肤档位重刷一次默认底色，避免残留上一次的纯白框
            __jinHost.applySearchSurface();
        }
        // 参考图原口径：搜索框底 → 「用户应用」文字顶 27.3dp（topMargin 16dp 推得）。
        // 用户 22:05「搜索框到分组页行距不美观」：16 → 10dp，视觉收到约 21dp，
        // 与副标题→搜索框新间距 16dp 的节奏接近（分组自带 8dp padding + 3dp ascent）。
        View tabRow = __jinHost.findViewById(R.id.tab_row);
        if (tabRow != null) {
            LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) tabRow.getLayoutParams();
            tlp.topMargin = Ui.dp(__jinHost, 10);
            tabRow.setLayoutParams(tlp);
        }
    }

    void applyFabBackdrop() {
        if (__jinHost.fabGroup == null) {
            return;
        }
        // 流光/光影皮肤：底板是玻璃层，不能被壁纸磨砂底或主题圆底覆盖（否则按钮看着像没渲染）
        // 经典皮肤要与默认完全一致，所以这里只认铺底玻璃的那两款
        if (__jinHost.fabUsesGlass()) {
            __jinHost.applyFlowingFabBackdrop();
            return;
        }
        if (__jinHost.wallpaperBitmap == null || WallpaperSource.globalBitmap(__jinHost) == null) {
            __jinHost.autoOpt695_1();
            return;
        }
        int[] p = new int[2];
        __jinHost.fabGroup.getLocationOnScreen(p);
        int key = (p[0] * 31 + p[1]) * 31 + __jinHost.fabGroup.getWidth() * 31 + __jinHost.fabGroup.getHeight();
        if (__jinHost.unfreezeFab != null && __jinHost.unfreezeFab.getVisibility() == View.VISIBLE) {
            __jinHost.unfreezeFab.getLocationOnScreen(p);
            key = (key * 31 + p[0]) * 31 + p[1];
        }
        if (__jinHost.fabGroup.getWidth() > 0 && key == __jinHost.fabPlateKey) {
            return;
        }
        __jinHost.fabPlateKey = key;
        android.graphics.drawable.Drawable plate = __jinHost.frostedFabPlate(__jinHost.fabGroup, true);
        if (plate != null) {
            __jinHost.fabGroup.setBackground(plate);
        }
        android.graphics.drawable.Drawable unfreezePlate = __jinHost.frostedFabPlate(__jinHost.unfreezeFab, false);
        __jinHost.autoOpt660_0(unfreezePlate);
    }

    int goatSearchFg() {
        return Skin.night(__jinHost) ? 0xFFD8B79A : 0xFF9A6A4F;
    }

    int searchPageFg() {
        if (Skin.get(__jinHost) == Skin.GOAT) {
            return goatSearchFg();
        }
        return __jinHost.pageOnWallpaper()
                ? __jinHost.wpPageFgSecondary(Ui.color(__jinHost, R.color.text_secondary))
                : Ui.color(__jinHost, R.color.text_secondary);
    }

    void applySearchSurface() {
        if (__jinHost.search == null) {
            return;
        }
        // 用户 17:40 口径：典藏风格搜索框同样走 app 默认的「搜索框透明度」档位，
        // 不铺纯白；尺寸（44dp 高 / 左右 7dp）由 applyDianzangHeader() 单独按参考图调整。
        int radius = Ui.dp(__jinHost, 16);
        // 经典皮肤：搜索框是纯白，但同样吃「搜索框透明度」档位——
        // 满档是截图那种纯白实心，往左拉就按白雾渐隐到页面底色
        if (Skin.classic(__jinHost)) {
            Object[] __autoOut_autoOpt689_1 = new Object[1];
            __jinHost.autoOpt689_1(radius, __autoOut_autoOpt689_1);
            android.graphics.drawable.StateListDrawable cSld = (android.graphics.drawable.StateListDrawable) __autoOut_autoOpt689_1[0];
            __jinHost.search.setBackground(cSld);
            return;
        }
        if (Skin.get(__jinHost) == Skin.GOAT) {
            // 羊年皮肤：暖米白底 + 淡金细边，聚焦时酒红/淡金描边；占位文字与放大镜用暖棕色。
            boolean night = Skin.night(__jinHost);
            int pct = __jinHost.searchPct();
            int fill = __jinHost.scaleAlpha(night ? 0xFF2E1518 : 0xFFFFF8EE, pct);
            int normalStroke = __jinHost.scaleAlpha(GoatBg.paneStroke(night), pct);
            int focusedStroke = __jinHost.scaleAlpha(night ? 0xFFE8C37A : 0xFFB5413B, pct);

            android.graphics.drawable.GradientDrawable normal =
                    new android.graphics.drawable.GradientDrawable();
            normal.setCornerRadius(radius);
            normal.setColor(fill);
            normal.setStroke(Ui.dp(__jinHost, 1), normalStroke);

            android.graphics.drawable.GradientDrawable focused =
                    new android.graphics.drawable.GradientDrawable();
            focused.setCornerRadius(radius);
            focused.setColor(fill);
            focused.setStroke(Ui.dp(__jinHost, 1), focusedStroke);

            android.graphics.drawable.StateListDrawable sld =
                    new android.graphics.drawable.StateListDrawable();
            sld.addState(new int[]{android.R.attr.state_focused}, focused);
            sld.addState(new int[0], normal);
            __jinHost.search.setBackground(sld);

            int fg = goatSearchFg();
            __jinHost.search.setTextColor(fg);
            __jinHost.search.setHintTextColor(fg);
            __jinHost.search.setCompoundDrawableTintList(ColorStateList.valueOf(fg));
            return;
        }
        int pct = __jinHost.searchPct();
        int fill = __jinHost.scaleAlpha(__jinHost.getColor(R.color.accent_surface_bg), pct);

        android.graphics.drawable.GradientDrawable normal =
                new android.graphics.drawable.GradientDrawable();
        normal.setCornerRadius(radius);
        normal.setColor(fill);
        normal.setStroke(Ui.dp(__jinHost, 1),
                __jinHost.scaleAlpha(__jinHost.getColor(R.color.accent_surface_stroke_soft), pct));

        android.graphics.drawable.GradientDrawable focused =
                new android.graphics.drawable.GradientDrawable();
        focused.setCornerRadius(radius);
        focused.setColor(fill);
        __jinHost.autoOpt663_0(focused, normal, pct);
    }

    void applyWallpaperBackground() {
        // 液态皮肤：忽略自定义壁纸。半屏与全屏的铺法不同：
        // 半屏只把色光铺进列表面板内，列表外保持默认透明（透桌面）；
        // 全屏才是整页铺一层流动色光。
        if (Skin.flowing(__jinHost)) {
            __jinHost.autoOpt680_0();
            return;
        }
        __jinHost.autoOpt703_3();
        if (__jinHost.panelMode) {
            View panel = __jinHost.findViewById(R.id.panel);
            if (panel == null) {
                return;
            }
            if (__jinHost.wallpaperDrawable != null) {
                panel.setBackground(__jinHost.wallpaperDrawable);
            } else {
                panel.setBackgroundResource(R.drawable.bg_sheet);
            }
            __jinHost.applyPanelSurface();
            __jinHost.applyPanelRadius();
            __jinHost.applyPanelBottomIconTone();
        } else {
            View root = __jinHost.findViewById(R.id.page_root);
            if (root == null) {
                return;
            }
            // 底色由 page_root 这一层统一承担（见 applyWindowBackdrop），窗口背景保持全透明
            root.setBackground(null);
            __jinHost.applyFullscreenSurface();
        }
    }

    void applyWindowBlur(android.view.Window w, int pct) {
        if (w == null || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
            return;
        }
        // 半屏的窗口模糊只由 applyBackdropStrength（半屏外侧遮蔽罩档位）负责。
        // 这里再压一次「全屏外模糊」（默认 100 → 28dp）会把半屏外侧从原来的淡透明
        // 直接变成一层重模糊，表现就是「点一下设置，外面突然糊了」——2.9.99 没有这个入口。
        if (__jinHost.panelMode) {
            return;
        }
        // 隐私锁罩盖着时，窗口模糊/压暗由 AppLock 按冰箱的做法统一设置（16dp + dim 0.2）。
        if (com.jin.freeze.core.AppLock.hasCover(__jinHost)) {
            return;
        }
        try {
            Object[] __autoOut_autoOpt685_1 = new Object[2];
            __jinHost.autoOpt685_1(pct, w, __autoOut_autoOpt685_1);
            android.view.WindowManager.LayoutParams attrs = (android.view.WindowManager.LayoutParams) __autoOut_autoOpt685_1[0];
            int want = ((Integer) __autoOut_autoOpt685_1[1]).intValue();
            if (want > 0 && __jinHost.blurPausedForUnlock) {
                // 解锁回来的这一次不补压：系统会为每次下发重放一段模糊过渡，
                // 整屏（含列表）都会先糊一下再弹回来，那下闪比模糊本身更明显
                return;
            }
            boolean flagOn = (attrs.flags
                    & android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0;
            // 档位没变、窗口上的模糊标志也还在：不写属性（系统会重放一次模糊过渡）。
            // 切后台时系统可能把标志刷掉，这种情况仍然要重压一次。
            if (want == __jinHost.appliedWindowBlurRadius && (want > 0) == flagOn) {
                return;
            }
            __jinHost.autoOpt698_0(attrs, w, want);
        } catch (Throwable ignored) {
        }
    }

    void applyBackdropStrength() {
        if (!__jinHost.panelMode) {
            return;
        }
        // 隐私锁罩盖着时，模糊/压暗统一由 AppLock 按冰箱的做法设置（16dp + dim 0.2）。
        // 半屏的 schedulePanelBackdrop 会在 0/120/350/700/1200ms 反复调到这里，
        // 把锁罩那层 16dp 改回 5.6dp——模糊一弱，壁纸的明暗就露出来，
        // 表现就是「状态栏那条和锁罩中间深浅不一」（2026-12-11 20:24 反馈）。
        if (com.jin.freeze.core.AppLock.hasCover(__jinHost)) {
            return;
        }
        // 2.10.63-donghua：半屏外侧遮罩仍走冰箱的窗口模糊通道，但压暗与模糊强度必须继续
        // 跟随“半屏外侧透明度”滑块（KEY_BLUR），否则拖动滑块没有反应。
        if (com.jin.freeze.ui.donghua.DonghuaConfig.ENABLED) {
            int dPct = Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_BLUR), 20)));
            int blurPx = Math.round(Ui.dp(__jinHost, 28) * dPct / 100f);
            com.jin.freeze.ui.donghua.DonghuaLaunch.applyBackdrop(
                    __jinHost, __jinHost.blurPausedForUnlock, __jinHost.panelScrimColor(), blurPx);
            return;
        }
        Object[] __autoOut_autoOpt692_2 = new Object[1];
        __jinHost.autoOpt692_2(__autoOut_autoOpt692_2);
        int pct = ((Integer) __autoOut_autoOpt692_2[0]).intValue();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            try {
                android.view.Window w = __jinHost.getWindow();
                // 满档 28dp，与 2.9.9 一致：默认 20 档约 5.6dp。
                // 新窗口的头一两帧系统还没把模糊叠上，模糊半径越小这段过渡越看不出
                int maxRadius = Ui.dp(__jinHost, 28);
                int want = Math.round(maxRadius * pct / 100f);
                // 解锁回来的这一次先不压（理由见 applyWindowBlur 里的同一处）
                if (__jinHost.blurPausedForUnlock && want > 0) {
                    return;
                }
                __jinHost.autoOpt677_3(w, want);
            } catch (Exception ignored) {
            }
        }
    }

    boolean filterSettingsRecursive(View v, String q) {
        if (v == null) return false;
        if (__jinHost.isNormalModeHiddenSettingsView(v)) {
            v.setVisibility(View.GONE);
            return false;
        }
        Object tag = v.getTag();
        // 搜索时不显示栏目头，只保留命中的子页行。
        if ("ok_group_head".equals(tag)) {
            v.setVisibility(View.GONE);
            return false;
        }
        // 一整行作为一个整体命中：标题 / 副标题 / 右侧状态任一命中，就恢复整行原貌
        // （图标、开关、箭头、点击事件都保留），避免只露一段文字、看起来像坏行。
        if (__jinHost.isSettingsRowUnit(v)) {
            boolean hit = __jinHost.settingsViewMatches(v, q) && __jinHost.originallyVisible(v);
            if (hit) {
                __jinHost.restoreSettingsVisibility(v);
                v.setVisibility(View.VISIBLE);
            } else {
                v.setVisibility(View.GONE);
            }
            return hit;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            if (__jinHost.containsSettingsRowUnit(g)) {
                boolean any = false;
                for (int i = 0; i < g.getChildCount(); i++) {
                    any |= __jinHost.filterSettingsRecursive(g.getChildAt(i), q);
                }
                v.setVisibility(any ? View.VISIBLE : View.GONE);
                return any;
            }
            Object[] __autoOut_autoOpt695_2 = new Object[1];
            __jinHost.autoOpt695_2(q, v, __autoOut_autoOpt695_2);
            boolean hit = ((Boolean) __autoOut_autoOpt695_2[0]).booleanValue();
            return hit;
        }
        // 独立文本（分区小标题胶囊等）不算子页，搜索时一律隐藏
        v.setVisibility(View.GONE);
        return false;
    }

    void applyEmptyStateWallpaperColors() {
        View empty = __jinHost.findViewById(R.id.panel_empty);
        if (empty == null) {
            return;
        }
        int fg = __jinHost.wpPageFg(Ui.color(__jinHost, R.color.text_primary));
        int fg2 = __jinHost.wpPageFgSecondary(Ui.color(__jinHost, R.color.text_secondary));
        int accent = __jinHost.wpPageFg(Ui.color(__jinHost, R.color.blue));
        boolean goat = Skin.get(__jinHost) == Skin.GOAT;
        int goatEmptyFg = goat ? GoatBg.titleGold(Skin.night(__jinHost)) : fg;
        if (empty instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) empty;
            TextView title = g.findViewWithTag("empty_title");
            TextView hint = g.findViewById(R.id.empty_hint);
            TextView add = g.findViewById(R.id.empty_add);
            if (title == null) {
                // 半屏布局里标题没有 tag，按子项顺序找第一个 TextView
                for (int i = 0; i < g.getChildCount(); i++) {
                    View c = g.getChildAt(i);
                    if (c instanceof TextView && c.getId() != R.id.empty_hint
                            && c.getId() != R.id.empty_add) {
                        title = (TextView) c;
                        break;
                    }
                }
            }
            __jinHost.autoOpt677_2(accent, add, goatEmptyFg, fg2, hint, title);
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof ImageView) {
                    // 羊年皮肤统一用深金；压着自定义壁纸时才按壁纸明暗给空态图案反色；
                    // 默认皮肤恢复图案原本的着色（清除临时 tint），不要染成灰色
                    ((ImageView) c).setImageTintList(goat
                            ? ColorStateList.valueOf(goatEmptyFg)
                            : (__jinHost.pageOnWallpaper()
                                    ? ColorStateList.valueOf(fg) : null));
                } else if (c instanceof TextView) {
                    TextView tv = (TextView) c;
                    if (tv == title) {
                        continue;
                    }
                    __jinHost.autoOpt685_3(accent, fg2, tv);
                }
            }
        }
    }

    void reopenSettingsSub(String key) {
        switch (key) {
            case "skin":
                __jinHost.showSkinPickerDialog(__jinHost.skinStateView);
                break;
            case "softglow":
                __jinHost.showSoftGlowStylePickerDialog();
                break;
            case "liquid_theme":
                __jinHost.showLiquidThemePickerDialog();
                break;
            case "liquid_shape":
                __jinHost.showLiquidShapePickerDialog();
                break;
            case "liquid_power":
                __jinHost.showLiquidPowerPickerDialog();
                break;
            case "wallpaper":
                __jinHost.showClearWallpaperDialog(__jinHost.layoutWpState);
                break;
            case "icon_theme":
                __jinHost.showIconThemeDialog();
                break;
            case "icon_pack":
                __jinHost.showIconPackPicker();
                break;
            case "icon_style":
                __jinHost.showIconStyleDialog();
                break;
            case "columns":
                __jinHost.showColumnsDialog(null);
                break;
            case "tag":
                // 摘要控件是设置面板里的局部 View，重建后给一个临时控件接收关闭回写即可
                __jinHost.showTagPickerDialog(new TextView(__jinHost), __jinHost.settingsTagMode);
                break;
            case "theme_mode":
                __jinHost.showThemeModePicker();
                break;
            default:
                break;
        }
    }

    Bitmap decodeWallpaper(Uri uri) {
        return WallpaperSource.decode(__jinHost, uri == null ? null : uri.toString(), __jinHost.srcMode());
    }

    boolean dockUsesWallpaperBg() {
        return Skin.get(__jinHost) == Skin.DEFAULT && Ui.globalWallpaperBg(__jinHost) != null;
    }

    int expandDialogHeightPx() {
        return Math.max(Ui.dp(__jinHost, 170), __jinHost.expandHeightMaxPx());
    }

    boolean softGlowSkin() {
        return Skin.glassLike(__jinHost) && !Skin.treasure(__jinHost);
    }

    int tabSurfacePct() {
        return Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.KEY_TAB_SURFACE, __jinHost.SURFACE_SOLID)));
    }

    void applySettingsSurfaceAlpha(View v) {
        if (v == null) {
            return;
        }
        __jinHost.resetSurfaceAlphaDeep(v);
        __jinHost.fadeElevationDeep(v);
        Drawable bg = v.getBackground();
        if (bg != null) {
            bg.mutate().setAlpha(__jinHost.settingsSurfaceAlpha());
        }
        v.invalidate();
    }

    String settingsSurfaceText(int p) {
        return "设置/快面板透明度：" + p + "%";
    }


    void showTagPickerDialog(TextView summary) {
        __jinHost.showTagPickerDialog(summary, __jinHost.TAG_MODE_SWIPE);
    }

    void showTagPickerDialog(TextView summary, final boolean forLock) {
        __jinHost.showTagPickerDialog(summary, forLock ? __jinHost.TAG_MODE_LOCK : __jinHost.TAG_MODE_SWIPE);
    }

    void applySettingsSurfaceAlpha(android.app.Dialog d) {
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
        if (card != null) {
            __jinHost.applySettingsSurfaceAlpha(card);
            // 首帧兜底：部分 ROM 会在 show 后的第一帧重新铺一次底板
            card.post(() -> {
                View again = __jinHost.findPanelCard(w.getDecorView());
                if (again != null) {
                    __jinHost.applySettingsSurfaceAlpha(again);
                }
            });
        }
    }

    void showTagPickerDialog(TextView summary, final int mode) {
        __jinHost.settingsSubKey = "tag";
        Object[] __autoOut_autoOpt698_4 = new Object[2];
        __jinHost.autoOpt698_4(mode, __autoOut_autoOpt698_4);
        LinearLayout root = (LinearLayout) __autoOut_autoOpt698_4[0];
        final List<SwipeFreeze.Tag> tags = (List<SwipeFreeze.Tag>) __autoOut_autoOpt698_4[1];
        Set<String> selected = mode == __jinHost.TAG_MODE_LOCK
                ? LspFreezePrefs.lockSelectedTags(__jinHost)
                : mode == __jinHost.TAG_MODE_BG
                ? LspFreezePrefs.bgSelectedTags(__jinHost)
                : mode == __jinHost.TAG_MODE_TOMB
                ? TombConfig.tombSelectedTags(__jinHost)
                : mode == __jinHost.TAG_MODE_LAUNCHER
                ? LspFreezePrefs.launcherShowSelectedTags(__jinHost)
                : LspFreezePrefs.selectedTags(__jinHost);
        final Set<String> checkedIds = new HashSet<>();

        LinearLayout tagList = __jinHost.createVerticalBox();
        __jinHost.addTagPickerCheckboxes(tagList, tags, selected, mode, checkedIds);

        android.widget.ScrollView scroller = new android.widget.ScrollView(__jinHost);
        scroller.addView(tagList);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                tags.size() > 8 ? Ui.dp(__jinHost, 300) : ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(__jinHost, 5);
        root.addView(scroller, slp);

        __jinHost.autoOpt656_1(mode, root, summary);
    }

    void autoOpt663_0(final android.graphics.drawable.GradientDrawable focused, final android.graphics.drawable.GradientDrawable normal, final int pct) {
        focused.setStroke(Ui.dp(__jinHost, 1),
                __jinHost.scaleAlpha(__jinHost.getColor(R.color.accent_surface_stroke), pct));

        android.graphics.drawable.StateListDrawable sld =
                new android.graphics.drawable.StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[0], normal);
        __jinHost.search.setBackground(sld);
    }

    void autoOpt685_3(final int accent, final int fg2, final TextView tv) {
        if (tv.getId() == R.id.empty_hint) {
            tv.setTextColor(fg2);
        } else if (tv.getId() == R.id.empty_add) {
            tv.setTextColor(accent);
        } else {
            // 半屏空态里没有 id 的提示行
            tv.setTextColor(fg2);
        }
    }

    void autoOpt677_2(final int accent, final TextView add, final int fg, final int fg2, final TextView hint, final TextView title) {
        if (title != null) {
            title.setTextColor(fg);
        }
        if (hint != null) {
            hint.setTextColor(fg2);
        }
        if (add != null) {
            add.setTextColor(accent);
        }
    }

    void autoOpt695_2(final String q, final View v, final Object[] __autoOut_autoOpt695_2) {
        // 不含子页行的块（说明块、状态块）：整块按文字决定显隐
        boolean hit = __jinHost.settingsViewMatches(v, q) && __jinHost.originallyVisible(v);
        if (hit) {
            __jinHost.restoreSettingsVisibility(v);
            v.setVisibility(View.VISIBLE);
        } else {
            v.setVisibility(View.GONE);
        }
        __autoOut_autoOpt695_2[0] = hit;
    }

    void autoOpt698_0(final android.view.WindowManager.LayoutParams attrs, final android.view.Window w, final int want) {
        if (want <= 0) {
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            attrs.setBlurBehindRadius(0);
        } else {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            attrs.setBlurBehindRadius(want);
        }
        w.setAttributes(attrs);
        __jinHost.appliedWindowBlurRadius = want;
    }

    void autoOpt660_3(final SeekBar bar, final int[] barLoc, final ViewGroup host, final int[] hostLoc, final FrameLayout.LayoutParams lp) {
        // 子视图坐标从内边距之内算起，外壳还留着 12dp 阴影空间，这里扣掉。
        // 气泡落在整行的左端（原先标题那一格）、轨道上方，正文是「标题：数值」（2026-12-13 19:34 口径）
        int left = barLoc[0] - hostLoc[0] - host.getPaddingLeft();
        ViewParent barParent = bar.getParent();
        if (barParent instanceof View) {
            int[] rowLoc = new int[2];
            ((View) barParent).getLocationOnScreen(rowLoc);
            left = rowLoc[0] - hostLoc[0] - host.getPaddingLeft();
        }
        lp.leftMargin = Math.max(0, left);
    }


    void autoOpt703_3() {
        __jinHost.removeLiquidPageBg();
        // 「同步全局」的弹窗底图跟随当前形态：形态/壁纸一变，开着的设置页、快面板一起换底
        WallpaperSource.setUiMode(__jinHost.srcMode());
        __jinHost.refreshGlobalSurfaceBg();
        __jinHost.applyPageWallpaperTextColors();
        // 底部按钮的磨砂底素材跟着壁纸走
        __jinHost.buildFabBlurSource();
        __jinHost.applyFabBackdrop();
        // 设置页开着时，壁纸下的「模糊度 / 透明度」两条立刻切换
        __jinHost.refreshFabWallpaperRows();
    }

    void autoOpt660_2(final LinearLayout wpBody, final LinearLayout wpCurRow, final LinearLayout wpDimSectionBox) {
        LinearLayout wpBlurSectionBox = __jinHost.buildWallpaperBlurSection();
        wpBody.addView(wpBlurSectionBox);

        LinearLayout fabBlurRow = __jinHost.buildFabBlurSection();
        wpBody.addView(fabBlurRow);

        // 流光皮肤忽略自定义壁纸：当前壁纸/弹窗明暗/壁纸模糊三条切显隐（同步全局默认同步已隐藏）
        for (View v : new View[]{wpCurRow, wpDimSectionBox,
                wpBlurSectionBox}) {
            __jinHost.liquidWallpaperRows.add(v);
        }
    }

    void autoOpt680_0() {
        __jinHost.autoOpt674_1();
        // 「默认」也走铺底分支，但它的按钮是主题圆底，不能套色光玻璃
        if (__jinHost.fabUsesGlass()) {
            __jinHost.applyFlowingFabBackdrop();
        } else {
            __jinHost.applyFabBackdrop();
        }
        __jinHost.refreshGlobalSurfaceBg();
        // 页面文字/搜索框/分组/四角图标：切到流光是原地刷新，不重建 Activity，
        // 这里必须重算一遍，否则会保留上一套壁纸反色（深壁纸白字压在浅色色光上看不见）
        __jinHost.applyPageWallpaperTextColors();
    }

    void autoOpt680_1(final SeekBar fabAlphaBar, final TextView fabAlphaLabel, final LinearLayout fabBody) {
        // 按钮底板透明度也归「底部冻结按钮」这一组，跟着标题一起折叠
        // 透明度：紧挨「距底部」，与上面几条同一套小字样式；两种形态各自记忆。
        // 自定义壁纸下也保留「透明度」滑块：底板不透明度单独控制，模糊度只管磨砂程度
        LinearLayout fabAlphaRow = __jinHost.createVerticalBox();
        fabAlphaRow.addView(fabAlphaLabel);
        fabAlphaRow.addView(fabAlphaBar);
        // 默认（典藏）/ 经典 / 黑白 / 柔光同款按钮，滑块照常可用且可见
        fabAlphaRow.setVisibility(!__jinHost.hidesTuningRows()
                ? View.VISIBLE : View.GONE);
        __jinHost.fabAlphaSection = fabAlphaRow;
        fabBody.addView(fabAlphaRow);
    }

    void autoOpt660_0(final android.graphics.drawable.Drawable unfreezePlate) {
        if (__jinHost.unfreezeFab != null && unfreezePlate != null) {
            __jinHost.unfreezeFab.setBackground(unfreezePlate);
        }
        // 自定义壁纸下使用独立档位，默认透明度 50%；清除壁纸后仍回原档位
        int surfacePct = __jinHost.fabSurfaceStored();
        int alpha = Math.round(255f * surfacePct / 100f);
        if (__jinHost.fabGroup.getBackground() != null) {
            __jinHost.fabGroup.getBackground().mutate().setAlpha(alpha);
        }
        if (__jinHost.unfreezeFab != null && __jinHost.unfreezeFab.getBackground() != null) {
            __jinHost.unfreezeFab.getBackground().mutate().setAlpha(alpha);
        }
    }


    void autoOpt685_1(final int pct, final android.view.Window w, final Object[] __autoOut_autoOpt685_1) {
        android.view.WindowManager.LayoutParams attrs = w.getAttributes();
        // 整页已是实心（全屏背景 100%）时，窗口模糊被这层底色完全挡住，一点看不见；
        // 但只要窗口带着模糊标志，解锁/回前台时系统就会把它重放一遍，
        // 表现是列表自己糊一下再弹回来。看不见的模糊一律不下发。
        // 反过来整页完全透明（背景 alpha = 0）时同样不该糊：这时透出来的就是桌面本身，
        // 再压一层模糊只会显得「背景都透明了外面还糊着」（用户 2026-12-13 反馈）。
        int surface = __jinHost.fullSurfacePct();
        boolean invisible = surface >= __jinHost.SURFACE_SOLID || surface <= 0;
        int want = (pct <= 0 || __jinHost.hidesTuningRows() || invisible)
                ? 0 : Math.round(Ui.dp(__jinHost, 28) * pct / 100f);
        __autoOut_autoOpt685_1[0] = attrs;
        __autoOut_autoOpt685_1[1] = want;
    }

    void autoOpt695_1() {
        // -1 表示已经恢复过主题底板，避免 layout 回调反复重设
        if (__jinHost.fabPlateKey != -1) {
            // 冻结/解冻两颗都回主题圆底：之前解冻用的是 bg_fab_group（圆角矩形），
            // 与冻结按钮的正圆对不上，看着像「底色不反色」
            __jinHost.fabGroup.setBackgroundResource(R.drawable.bg_fab_freeze);
            if (__jinHost.unfreezeFab != null) {
                __jinHost.unfreezeFab.setBackgroundResource(R.drawable.bg_fab_freeze);
            }
            __jinHost.fabPlateKey = -1;
        }
        // 没有壁纸：底板透明度回到用户档位（2.10.29 口径，默认 60% → 通透），
        // 不再强制 255 实心；冻结/解冻两颗都用正圆 bg_fab_freeze，颜色随主题反色
        __jinHost.applyFabSurface();
    }

    void autoOpt703_1(final Object[] __autoOut_autoOpt703_1) {
        // 透明度：紧挨「距底部」，与上面几条同一套小字样式；两种形态各自记忆
        TextView fabAlphaLabel = __jinHost.createSecondaryTextLabel();
        // 行距统一成「按钮大小 / 左右偏移」那一档：小字不再额外加上间距

        final SeekBar fabAlphaBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(fabAlphaBar);
        fabAlphaBar.setMax(100);
        int fabAlphaStored = __jinHost.fabSurfaceStored();
        int fabAlphaPct = 100 - fabAlphaStored;
        fabAlphaBar.setProgress(fabAlphaPct);
        fabAlphaLabel.setText("透明度：" + fabAlphaPct + "%");
        __autoOut_autoOpt703_1[0] = fabAlphaLabel;
        __autoOut_autoOpt703_1[1] = fabAlphaBar;
    }

    void autoOpt717_3(final String s, final int start, final TextView tv, final Object[] __autoOut_autoOpt717_3) {
        int end = start;
        while (end < s.length()) {
            char ch = s.charAt(end);
            if (Character.isDigit(ch) || ch == '.' || ch == '+' || ch == '-'
                    || ch == '%' || ch == '秒' || ch == '分' || ch == 'd' || ch == 'p') {
                end++;
            } else {
                break;
            }
        }
        android.text.Layout lay = tv.getLayout();
        __autoOut_autoOpt717_3[0] = end;
        __autoOut_autoOpt717_3[1] = lay;
    }

    void autoOpt723_4(final SeekBar bar, final android.graphics.drawable.GradientDrawable bubble, final TextView chip, final ViewGroup host, final Object[] __autoOut_autoOpt723_4) {
        bubble.setCornerRadius(Ui.dp(__jinHost, 11));
        bubble.setStroke(Ui.dp(__jinHost, 1), TipStyle.edge(__jinHost));
        chip.setBackground(bubble);
        chip.setClickable(false);
        chip.setFocusable(false);
        int[] barLoc = new int[2];
        bar.getLocationOnScreen(barLoc);
        int[] hostLoc = new int[2];
        host.getLocationOnScreen(hostLoc);
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        __autoOut_autoOpt723_4[0] = barLoc;
        __autoOut_autoOpt723_4[1] = hostLoc;
        __autoOut_autoOpt723_4[2] = lp;
    }

    void autoOpt665_0(final boolean simple) {
        // 默认风格底栏留白里那条分割线，在半屏式下由底栏自己的分割线代替
        View innerDivider = __jinHost.findViewById(R.id.full_inner_divider);
        if (innerDivider != null) {
            innerDivider.setVisibility(simple ? View.GONE : View.VISIBLE);
        }
        if (__jinHost.grid != null) {
            __jinHost.grid.setPadding(__jinHost.grid.getPaddingLeft(), __jinHost.grid.getPaddingTop(), __jinHost.grid.getPaddingRight(),
                    Ui.dp(__jinHost, simple ? 4 : 58));
        }
        // 空态提示跟着入口走：半屏式没有右上角 +，改成指向左下角
        View emptyHint = __jinHost.findViewById(R.id.empty_hint);
        if (emptyHint instanceof TextView) {
            ((TextView) emptyHint).setText(simple
                    ? "点左下角＋添加应用" : "点击右上角+号添加应用");
        }
    }

    void autoOpt690_0(final SeekBar bar, final Object[] __autoOut_autoOpt690_0) {
        __jinHost.refactorStep600(bar);
        TextView chip = new TextView(__jinHost);
        chip.setText(__jinHost.sliderPreviewLabelText());
        chip.setTextSize(12);
        // 与「LSPosed 未激活」胶囊同一套：TipStyle 打底 + 1dp 淡描边 + 灰字，宽度随文字自适应
        chip.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        chip.setIncludeFontPadding(false);
        int padH = Ui.dp(__jinHost, 9);
        int padV = Ui.dp(__jinHost, 3);
        chip.setPadding(padH, padV, padH, padV);
        chip.setSingleLine(true);
        android.graphics.drawable.GradientDrawable bubble =
                new android.graphics.drawable.GradientDrawable();
        bubble.setColor(TipStyle.bg(__jinHost));
        __autoOut_autoOpt690_0[0] = chip;
        __autoOut_autoOpt690_0[1] = bubble;
    }

    void refactorStep600(SeekBar bar) {
// 数值在右端时，气泡正文要带标题，标题取滑块左边那个 TextView
__jinHost.sliderPreviewTitleSource = null;
if (__jinHost.sliderValueOnRight(bar, __jinHost.sliderPreviewValueSource)) {
    android.view.ViewParent bp = bar.getParent();
    if (bp instanceof ViewGroup) {
        ViewGroup g = (ViewGroup) bp;
        for (int i = g.indexOfChild(bar) - 1; i >= 0; i--) {
            View c = g.getChildAt(i);
            if (c instanceof TextView) {
                __jinHost.sliderPreviewTitleSource = (TextView) c;
                break;
            }
        }
    }
}
    }

    void autoOpt695_0() {
        // 半屏左下角「添加应用」、右下角「布局设置」两枚图标，以及顶部小白条，
        // 一起跟着壁纸明暗切换
        int fg2 = __jinHost.pageOnWallpaper()
                ? __jinHost.wpPageFgSecondary(Ui.color(__jinHost, R.color.text_secondary))
                : Ui.color(__jinHost, R.color.text_secondary);
        for (int id : new int[]{R.id.panel_search, R.id.layout}) {
            View v = __jinHost.findViewById(id);
            if (v instanceof ImageView) {
                ((ImageView) v).setImageTintList(ColorStateList.valueOf(fg2));
            }
        }
        View handleBar = __jinHost.findViewById(R.id.panel_handle_bar);
        if (handleBar != null) {
            // 半屏小白条固定与快面板把手同色，不跟随壁纸明暗
            handleBar.setBackgroundTintList(ColorStateList.valueOf(0xFFB4BAC2));
        }
    }

    void autoOpt711_4() {
        if (__jinHost.sliderPreviewBgSaved) {
            if (__jinHost.settingsSurfaceRoot != null) {
                if (__jinHost.sliderPreviewOutlineSaved) {
                    __jinHost.settingsSurfaceRoot.setOutlineProvider(__jinHost.sliderPreviewOutline);
                    __jinHost.sliderPreviewOutlineSaved = false;
                }
                if (__jinHost.sliderPreviewElevation >= 0f) {
                    __jinHost.settingsSurfaceRoot.setElevation(__jinHost.sliderPreviewElevation);
                    __jinHost.sliderPreviewElevation = -1f;
                }
                __jinHost.settingsSurfaceRoot.setBackground(__jinHost.sliderPreviewBg);
                __jinHost.applySettingsSurfaceAlpha(__jinHost.settingsSurfaceRoot);
            }
            __jinHost.sliderPreviewBg = null;
            __jinHost.sliderPreviewBgSaved = false;
        }
    }

    void autoOpt717_0(final Object[] __autoOut_autoOpt717_0) {
        // 典藏/半屏式走与「默认」相同的下半部分，所以这里按「非经典」判定
        boolean simple = __jinHost.fullStyle() != 0;
        boolean halfPanel = __jinHost.fullStyle() == 3;
        __jinHost.applyFullStyleTopButtons(simple, halfPanel);
        __jinHost.applyHalfPanelChrome(halfPanel);
        // 半屏式：右侧按钮组右边缘比搜索框右边缘再往右 4dp（搜索框 marginEnd=13dp + 容器 paddingEnd=14dp = 27dp，
        // 这里取 23dp，让快面板图标在视觉上更贴屏幕右缘，不再和搜索框右缘严丝合缝）
        View rightGroup = __jinHost.findViewById(R.id.header_right_group);
        if (rightGroup != null) {
            int padEnd = simple ? Ui.dp(__jinHost, 23) : Ui.dp(__jinHost, 14);
            rightGroup.setPadding(rightGroup.getPaddingLeft(), rightGroup.getPaddingTop(), padEnd, rightGroup.getPaddingBottom());
        }
        // 半屏式：横幅顶栏去掉浅蓝色底色（只作用全屏半屏式，半屏 panelMode 不受影响）
        View pageHeader = __jinHost.findViewById(R.id.page_header);
        __autoOut_autoOpt717_0[0] = simple;
        __autoOut_autoOpt717_0[1] = pageHeader;
    }

    void autoOpt663_2(final boolean liquidOnly, final boolean powerVisible, final boolean softGlow) {
        if (__jinHost.liquidThemeRow != null) {
            __jinHost.liquidThemeRow.setVisibility(liquidOnly ? View.VISIBLE : View.GONE);
        }
        if (__jinHost.liquidShapeRow != null) {
            __jinHost.liquidShapeRow.setVisibility(liquidOnly ? View.VISIBLE : View.GONE);
        }
        if (__jinHost.softGlowStyleRow != null) {
            __jinHost.softGlowStyleRow.setVisibility(softGlow ? View.VISIBLE : View.GONE);
            if (softGlow && __jinHost.softGlowStyleState != null) {
                __jinHost.softGlowStyleState.setText(Skin.SOFT_GLOW_NAMES[Skin.softGlowVariant(__jinHost)]);
            }
        }
        if (__jinHost.liquidPowerRow != null) {
            __jinHost.liquidPowerRow.setVisibility(powerVisible ? View.VISIBLE : View.GONE);
        }
        // 自定义壁纸只在流光下隐藏；默认 / 经典 / 黑白 / 柔光都显示
        __jinHost.applyLiquidWallpaperRows(__jinHost.hidesTuningRows());
    }

    void autoOpt720_3(final int which) {
        // 全屏列表背景透明度 / 全屏外模糊 / 设置页与快面板透明度：只有流光收起
        __jinHost.applyLiquidOpacityRows(__jinHost.hidesTuningRows());
        // 切皮肤后整页底板的 alpha 口径变了（默认皮肤那层静止底也能被透明度调），重刷一遍
        __jinHost.applyFullscreenSurface();
        __jinHost.applyWallpaperBackground();
        // 底部按钮的「透明度 / 模糊度」两条：流光下底板是玻璃层，两条都失效，切皮肤即时收起
        __jinHost.refreshFabWallpaperRows();
        __jinHost.refreshGlobalSurfaceBg();
        // 经典/默认的搜索框底色口径不同（纯白实心 vs 半透明灰面），切完皮肤就地重刷一遍
        __jinHost.applySearchSurface();
        if (__jinHost.settingsDialog != null && __jinHost.settingsDialog.isShowing()) {
            if (which == Skin.DEFAULT) {
                Ui.detachLiquidBg(__jinHost.settingsDialog);
            } else {
                Ui.attachLiquidBg(__jinHost.settingsDialog);
            }
        }
    }

    void autoOpt738_2(final boolean lightBars, final android.view.Window w) {
        android.view.View dv = w.getDecorView();
        if (dv != null) {
            int vis = dv.getSystemUiVisibility();
            int lightFlags = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            dv.setSystemUiVisibility(lightBars ? (vis | lightFlags) : (vis & ~lightFlags));
        }
        try {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            if (w.getStatusBarColor() != android.graphics.Color.TRANSPARENT) {
                w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
            }
            if (w.getNavigationBarColor() != android.graphics.Color.TRANSPARENT) {
                w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            }
        } catch (Throwable ignored) {
        }
    }

    void refactorStep590(final ViewGroup parent, TextView label, int idx, final ViewGroup.LayoutParams rowLp, LinearLayout row, TextView value) {
value.setGravity(android.view.Gravity.END);
row.addView(value, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

if (rowLp instanceof LinearLayout.LayoutParams) {
    ((LinearLayout.LayoutParams) rowLp).width = ViewGroup.LayoutParams.MATCH_PARENT;
    ((LinearLayout.LayoutParams) rowLp).height = ViewGroup.LayoutParams.WRAP_CONTENT;
    parent.addView(row, idx, rowLp);
} else {
    parent.addView(row, idx, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
}

__jinHost.splitSliderValue(label, value);
// 长按数值弹输入框（原实现保留），标题本身不再响应长按
label.setOnLongClickListener(null);
label.setOnTouchListener(null);
    }

    void autoOpt654_0(final View pageHeader, final boolean simple) {
        if (pageHeader != null) {
            if (simple) {
                pageHeader.setBackground(null); // 半屏式去掉横幅浅蓝色底卡
                // 兜底：防止后续刷新设回。只在该风格仍是半屏式时执行，
                // 否则「半屏式 → 默认」连点两下时，这条延迟任务会把刚恢复的横幅底卡又摘掉
                pageHeader.post(() -> {
                    if (__jinHost.fullStyle() != 0) {
                        pageHeader.setBackground(null);
                    }
                });
            } else {
                pageHeader.setBackgroundResource(R.drawable.bg_header);
                // 恢复底卡后必须按「横幅透明度」重新压一次 alpha：
                // drawable 原色是不透明的，光 setBackgroundResource 会以 100% 实心显示，
                // 要重进页面（onCreate 那条链上的 applyFullscreenSurfaces）才恢复设置的透明度
                __jinHost.applySurface(pageHeader, __jinHost.headerSurfacePct());
            }
        }
    }

    void autoOpt659_2(final AlertDialog d, final EditText input) {
        // 宽度/对齐与其它设置二级弹窗一致（2.10.33 口径），不再用 ad-hoc 240dp
        __jinHost.applySettingsAlignment(d);
        // 点开就拉起输入法：数值输入是弹窗的唯一交互，不让用户再手点输入框
        input.requestFocus();
        if (d.getWindow() != null) {
            d.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
        }
        input.post(() -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) __jinHost.getSystemService(
                            __jinHost.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    void autoOpt664_1() {
        __jinHost.settingsSurfaceRoot.setOutlineProvider(null);
        // 再把 elevation 也归零：设置页那圈阴影是 elevation 画的，透出首页时不该留着
        __jinHost.sliderPreviewElevation = __jinHost.settingsSurfaceRoot.getElevation();
        __jinHost.settingsSurfaceRoot.setElevation(0f);
        // 遮罩压暗归零，首页才是原色；只改 dimAmount，不动 FLAG_DIM_BEHIND
        if (__jinHost.settingsDialog != null && __jinHost.settingsDialog.getWindow() != null) {
            android.view.Window w = __jinHost.settingsDialog.getWindow();
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            __jinHost.sliderPreviewDim = lp.dimAmount;
            lp.dimAmount = 0f;
            w.setAttributes(lp);
        }
        // 设置页的压暗不是窗口 dim，而是宿主 Activity 上那层页面 scrim：只清 dimAmount 清不掉它，
        // 透出时首页整片发灰，看着就像「阴影还在」。这里把页面 scrim 一并撤掉，松手再挂回来。
        if (!__jinHost.panelMode) {
            __jinHost.hidePanelScrim();
            __jinHost.sliderPreviewScrimHidden = true;
        }
    }

    void autoOpt689_1(final int radius, final Object[] __autoOut_autoOpt689_1) {
        int cPct = __jinHost.searchPct();
        int solid = __jinHost.scaleAlpha(ClassicBg.searchFill(Skin.night(__jinHost)), cPct);
        android.graphics.drawable.GradientDrawable cNormal =
                new android.graphics.drawable.GradientDrawable();
        cNormal.setCornerRadius(radius);
        cNormal.setColor(solid);

        android.graphics.drawable.GradientDrawable cFocused =
                new android.graphics.drawable.GradientDrawable();
        cFocused.setCornerRadius(radius);
        cFocused.setColor(solid);
        cFocused.setStroke(Ui.dp(__jinHost, 1), __jinHost.getColor(R.color.accent_surface_stroke));

        android.graphics.drawable.StateListDrawable cSld =
                new android.graphics.drawable.StateListDrawable();
        cSld.addState(new int[]{android.R.attr.state_focused}, cFocused);
        cSld.addState(new int[0], cNormal);
        __autoOut_autoOpt689_1[0] = cSld;
    }

    void autoOpt698_1(final SharedPreferences.Editor e) {
        if (__jinHost.panelMode) {
            e.putInt(__jinHost.KEY_FULL_SURFACE, __jinHost.prefs().getInt("panel_" + __jinHost.KEY_SURFACE, __jinHost.SURFACE_SOLID));
        } else {
            e.putInt("panel_" + __jinHost.KEY_SURFACE, __jinHost.prefs().getInt(__jinHost.KEY_FULL_SURFACE, __jinHost.SURFACE_SOLID));
        }
        e.putInt(__jinHost.otherKey(__jinHost.KEY_FAB_SIZE), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_FAB_SIZE),
                        __jinHost.panelMode ? __jinHost.PANEL_FAB_SIZE_DEFAULT : __jinHost.FAB_SIZE_DEFAULT))
                .putInt(__jinHost.otherKey(__jinHost.KEY_FAB_DX), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_FAB_DX), 0))
                .putInt(__jinHost.otherKey(__jinHost.KEY_FAB_DY), __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_FAB_DY),
                        __jinHost.panelMode ? __jinHost.PANEL_FAB_DY_DEFAULT : __jinHost.FAB_DY_DEFAULT));
        if (__jinHost.panelMode) {
            e.putInt(__jinHost.KEY_FULL_FAB_SURFACE,
                    __jinHost.prefs().getInt("panel_" + __jinHost.KEY_FAB_SURFACE, __jinHost.PANEL_FAB_SURFACE_DEFAULT));
        } else {
            e.putInt("panel_" + __jinHost.KEY_FAB_SURFACE,
                    __jinHost.prefs().getInt(__jinHost.KEY_FULL_FAB_SURFACE, __jinHost.FULL_FAB_SURFACE_DEFAULT));
        }
        e.apply();
    }

    void autoOpt707_2(final SeekBar bar, final TextView label) {
        final TextView target = label;
        // 数值编辑改成长按：单击不再弹输入框（2026-12-12 用户要求）；
        // 且只有长按在「数字那一段」上才生效，长按前面的标题文字不弹（同日后补口径）
        final float[] downX = {-1f};
        target.setOnTouchListener((view, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                downX[0] = e.getX();
            }
            return false;
        });
        target.setOnLongClickListener(view -> {
            if (!__jinHost.sliderPressOnNumber(target, downX[0])) {
                return false;
            }
            __jinHost.showSliderNumberDialog(bar, target);
            return true;
        });
        __jinHost.sliderNumberBound.put(bar, Boolean.TRUE);
    }

    void autoOpt710_4(final TextView back, final SeekBar bar, final AlertDialog d, final EditText input, final int max, final int min, final int offset, final TextView ok) {
        back.setOnClickListener(v -> {
            __jinHost.hideIme(input);
            d.dismiss();
        });
        ok.setOnClickListener(v -> {
            String raw = input.getText().toString().trim();
            if (raw.isEmpty()) {
                return;
            }
            try {
                int value = Integer.parseInt(raw);
                value = Math.max(min, Math.min(max, value));
                __jinHost.applySliderNumberTo(bar, value - offset);
                __jinHost.hideIme(input);
                d.dismiss();
            } catch (NumberFormatException ignored) {
            }
        });
    }

    void autoOpt714_4(final TextView fullStyleLabel, final LinearLayout fullStyleRow, final TextView fullStyleState) {
        fullStyleLabel.setTextSize(12);
        fullStyleLabel.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        fullStyleRow.addView(fullStyleLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fullStyleRow.addView(fullStyleState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 弹窗只保留标题与四个选项，顺序为默认 / 经典 / 典藏 / 半屏式。
        fullStyleRow.setOnClickListener(v -> __jinHost.showRadioChoiceDialog("全屏风格", null,
                new String[]{"默认", "经典", "典藏", "半屏式"}, null,
                __jinHost.fullStyle() == 2 ? 0 : __jinHost.fullStyle() == 0 ? 1 : __jinHost.fullStyle() == 1 ? 2 : 3,
                (d, which) -> {
                    // 顺序是「默认(2)、经典(0)、典藏(1)、半屏式(3)」，这里换算回存值
                    int style = which == 0 ? 2 : which == 1 ? 0 : which == 2 ? 1 : 3;
                    __jinHost.prefs().edit().putInt(__jinHost.KEY_FULL_STYLE, style).apply();
                    fullStyleState.setText(style == 2 ? "默认" : style == 3 ? "半屏式"
                            : style == 1 ? "典藏" : "经典");
                    __jinHost.applyFullStyle();
                }));
    }

    void autoOpt728_2(final SeekBar bar) {
        // 沿祖先链向上，逐层把「不包含这个滑块」的兄弟设为 INVISIBLE（保留占位，滑块不跳位）
        View cur = bar;
        while (cur != null && cur != __jinHost.settingsSurfaceRoot) {
            android.view.ViewParent parent = cur.getParent();
            if (!(parent instanceof ViewGroup)) {
                break;
            }
            ViewGroup group = (ViewGroup) parent;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child == cur || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                __jinHost.sliderPreviewHidden.add(child);
                child.setVisibility(View.INVISIBLE);
            }
            cur = group;
        }
    }

    void autoOpt733_3(final LinearLayout wpCurRow, final TextView wpState) {
        wpState.setGravity(Gravity.END);
        wpState.setText(__jinHost.wallpaperUri == null || __jinHost.wallpaperUri.isEmpty()
                ? "未设置" : "已设置（点击清除）");
        wpCurRow.addView(wpState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        __jinHost.layoutWpState = wpState;
        __jinHost.addSubRowArrow(wpCurRow);

        // 点「当前」这一行：未设置去选图，已设置给清除提示；下面不再单独放「选择图片 / 清除」
        wpCurRow.setClickable(true);
        wpCurRow.setOnClickListener(v -> {
            boolean has = __jinHost.wallpaperUri != null && !__jinHost.wallpaperUri.isEmpty();
            if (!has) {
                __jinHost.wallpaperPicker.launch(new String[]{"image/*"});
            } else {
                __jinHost.showClearWallpaperDialog(wpState);
            }
        });
    }

    void autoOpt657_4(final LinearLayout gestureAdjustHead, final LinearLayout gestureBody) {
        // 正文可见性完全交给折叠态（collapsibleHead 已按 KEY_SETTINGS_GESTURE_COLLAPSED 设好）

        // 「长按列表空白处手势」已移进「手势调节」卡片里（2026-12-13 21:30 用户口径），
        // 开关本身还在 personalBody 里建，建好后挪进 gestureBody 顶部。
        // 长按底栏打开快面板：默认关闭，关掉后长按底栏不弹面板
        LinearLayout quickPanelBox = __jinHost.buildQuickPanelToggleRow();
        // 「全局美化同步」已移到「主题界面」，改名「美化同步：全局/独立」（2026-12-21）；
        // 行本身在主题界面 wpBody 里创建（globalSyncStateView 指向那里的状态字）
        // 两个开关都进了 gestureBody（长按手势第 0 行、长按底栏第 1 行），
        // personalBody 里只放栏目头与正文
        // 「长按底栏打开快面板」排在「长按列表空白处手势」上面（2026-12-13 21:33）
        gestureBody.removeView(quickPanelBox);
        gestureBody.addView(quickPanelBox, 0);
        // 「手势调节」是独立栏目（2026-12-13 21:43 用户口径）：不再挂在个性设置的正文里，
        // 否则个性设置一收，它跟着消失。这里先只留引用，等 box 里的顺序排好再单独挂上去。
        if (gestureAdjustHead.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) gestureAdjustHead.getParent())
                    .removeView(gestureAdjustHead);
        }
    }

    void autoOpt674_1() {
        if (__jinHost.panelMode) {
            // 半屏：列表外不铺色光，避免「液态跑到列表外」
            __jinHost.removeLiquidPageBg();
            View panelLiquid = __jinHost.findViewById(R.id.panel);
            if (panelLiquid != null) {
                // 圆角与 outline 交给 applyPanelRadius（读「顶部圆角」档位），这里不再写死 20dp
                panelLiquid.setBackground(__jinHost.liquidGlassBg(true));
            }
            __jinHost.applyPanelSurface();
            __jinHost.applyPanelRadius();
            __jinHost.applyPanelBottomIconTone();
        } else {
            __jinHost.installLiquidPageBg();
            View rootLiquid = __jinHost.findViewById(R.id.page_root);
            if (rootLiquid != null) {
                rootLiquid.setBackground(null);
            }
            __jinHost.applyFullscreenSurface();
        }
    }

    void autoOpt691_2(final Object[] __autoOut_autoOpt691_2) {
        final EditText settingsInput = new EditText(__jinHost);
        settingsInput.setSingleLine(true);
        settingsInput.setHint("搜索功能");
        settingsInput.setTextSize(11);
        settingsInput.setMaxLines(1);
        settingsInput.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        settingsInput.setHintTextColor(Ui.color(__jinHost, R.color.text_secondary));
        settingsInput.setBackgroundResource(R.drawable.bg_settings_search);
        // 与首页搜索框同风格：背景透明度按首页口径 80%（即 alpha 0.2），只影响底色不影响文字
        android.graphics.drawable.Drawable settingsInputBg = settingsInput.getBackground();
        if (settingsInputBg != null) {
            settingsInputBg = settingsInputBg.mutate();
            settingsInputBg.setAlpha(51); // 20% 不透明 = 80% 透明
            settingsInput.setBackground(settingsInputBg);
        }
        settingsInput.setBackgroundTintList(null);
        settingsInput.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_sc_search, 0, 0, 0);
        __autoOut_autoOpt691_2[0] = settingsInput;
    }

    void autoOpt691_3(final LinearLayout globalSyncRow, final LinearLayout liquidShapeRow, final LinearLayout liquidThemeRow, final LinearLayout skinRow, final LinearLayout themeModeRow, final LinearLayout wpBody, final LinearLayout wpCurRow, final Object[] __autoOut_autoOpt691_3) {
        wpBody.addView(liquidShapeRow);
        LinearLayout softGlowStyleRow = __jinHost.buildSoftGlowStyleRow();
        LinearLayout liquidPowerRow = __jinHost.buildLiquidPowerRow();
        LinearLayout fullStyleRow = __jinHost.buildFullStyleRow(__jinHost.panelMode);
        wpBody.addView(softGlowStyleRow);
        wpBody.addView(liquidPowerRow);
        wpBody.addView(fullStyleRow);
        wpBody.addView(wpCurRow);
        // 主题界面这些手写行行尾都带 ›，上下内边距收到 5dp 后行高回到 98px
        // （2026-12-13 用户口径：与个性设置子页行距一致）
        for (LinearLayout r : new LinearLayout[]{globalSyncRow, themeModeRow, skinRow, liquidThemeRow,
                liquidShapeRow, softGlowStyleRow, liquidPowerRow, fullStyleRow, wpCurRow}) {
            __jinHost.okRowSpacing98Arrow(r);
        }
        View layoutWpGlobalEntry = __jinHost.buildWpGlobalEntryRow();
        wpBody.addView(layoutWpGlobalEntry);

        LinearLayout wpDimSectionBox = __jinHost.buildWallpaperDimSection();
        __autoOut_autoOpt691_3[0] = wpDimSectionBox;
    }

    void autoOpt720_2(final boolean treasure) {
        // 光晕浅色：把 24dp 的系统投影也去掉——细边换成淡灰蓝后（见 LiquidGlassBg），
        // 投影在浅底上会变成一圈发灰的光晕，跟默认皮肤那颗「页面色圆 + 一排细边」不一个语言。
        // 深色仍留投影（亮白细边 + 深底需要那点厚薄）。
        if (!treasure && Skin.liquidGlass(__jinHost) && !Skin.night(__jinHost)) {
            __jinHost.fabGroup.setElevation(0f);
            if (__jinHost.unfreezeFab != null) {
                __jinHost.unfreezeFab.setElevation(0f);
            }
        }
        // 「透明度」档位照常压在玻璃底板上（2.10.40 口径）：滑块改动时 applySurface 只压
        // 当时那份背景，底板一重建就被不透明重铺抹掉——默认皮肤下最明显（调到全透明背景不消失）。
        // 玻璃家族（含默认）每次重建后都按档位重压一次；流光的色光底保持固定，
        // 压 alpha 会把色光几乎压没，看着像没渲染。
        if (treasure) {
            int pct = __jinHost.prefs().getInt(__jinHost.panelMode ? __jinHost.lk(__jinHost.KEY_FAB_SURFACE) : __jinHost.KEY_FULL_FAB_SURFACE,
                    __jinHost.panelMode ? __jinHost.PANEL_FAB_SURFACE_DEFAULT : __jinHost.FULL_FAB_SURFACE_DEFAULT);
            __jinHost.applySurface(__jinHost.fabGroup, pct);
            __jinHost.applySurface(__jinHost.unfreezeFab, pct);
        }
    }

    void autoOpt725_3() {
        // 旧版的裁剪参数已废弃，顺手清掉，避免残留键
        if (__jinHost.prefs().contains(__jinHost.lk(__jinHost.KEY_WALLPAPER_ZOOM))) {
            __jinHost.prefs().edit()
                    .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_ZOOM))
                    .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_DX))
                    .remove(__jinHost.lk(__jinHost.KEY_WALLPAPER_DY))
                    .apply();
        }
        __jinHost.wallpaperBlur = Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_BLUR), 0)));
        // 老版本存的是「压暗值」（40 = 明亮度 60%），一次性换算成新的明暗度（100 = 原图）
        if (!__jinHost.prefs().getBoolean(__jinHost.KEY_WALLPAPER_BRIGHT_SEED, false)) {
            SharedPreferences.Editor se = __jinHost.prefs().edit();
            for (String k : new String[]{"panel_wallpaper_dim", "wallpaper_dim"}) {
                if (__jinHost.prefs().contains(k)) {
                    se.putInt(k, Math.max(0, 100 - __jinHost.prefs().getInt(k, 40)));
                }
            }
            se.putBoolean(__jinHost.KEY_WALLPAPER_BRIGHT_SEED, true).apply();
        }
    }

    void autoOpt656_1(final int mode, final LinearLayout root, final TextView summary) {
        // 与「主副应用关联」同一套 AlertDialog：标题在内容内左对齐，底部确认按钮
        AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setView(root)
                .setNegativeButton("确认", null)
                .create();
        dialog.setOnDismissListener(d -> {
            summary.setText(mode == __jinHost.TAG_MODE_LOCK
                    ? TagSelectionSummary.lock(__jinHost)
                    : mode == __jinHost.TAG_MODE_BG ? TagSelectionSummary.bg(__jinHost)
                    : mode == __jinHost.TAG_MODE_TOMB ? __jinHost.tombLiteController.tombTagSummaryText()
                    : mode == __jinHost.TAG_MODE_LAUNCHER ? TagSelectionSummary.launcherShow(__jinHost)
                    : TagSelectionSummary.swipe(__jinHost));
            // 即停分组改动后立刻重刷列表：v2 标识要按新勾选的分组命中即时更新，
            // 不能等下次进前台才纠正（半屏面板与主列表是两个实例，各自都要刷新）。
            if (mode == __jinHost.TAG_MODE_TOMB) {
                __jinHost.reload();
            }
            __jinHost.onSettingsSubClosed("tag");
        });
        dialog.show();
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
    }

    void autoOpt681_1(final LinearLayout spBody, final Object[] __autoOptOut) {
        // 隐私模式（2026-12-21 从冻结保护移到执行模式，排在「当前界面」下面）：
        // 与「当前授权」同一档 okRow 文字状态行（开启蓝 / 关闭灰），右侧仍带 ›。
        // 没设锁屏时点开关只提示、不写偏好 —— 否则一开就把自己锁在门外。
        final boolean[] privacyOn = {__jinHost.prefs().getBoolean(PrivacyGate.KEY_ENABLED, false)};
        // 滑块行要在开关回调里显隐，先留个引用位（回调创建时它还没建出来）
        final LinearLayout[] privacyBarRef = new LinearLayout[1];
        final LinearLayout privacyRow = __jinHost.okRow(R.drawable.ic_privacy_lock,
                "隐私模式",
                PrivacyGate.deviceSecure(__jinHost)
                        ? "打开凚前先验证锁屏" : "手机未设锁屏，请先设密码或图案",
                privacyOn[0] ? "开启" : "关闭",
                null, null);
        __jinHost.okRowSmallTitle(privacyRow);
        __jinHost.okKeepArrow(privacyRow);
        __jinHost.okRowSpacing98Arrow(privacyRow);
        spBody.addView(privacyRow);

        __jinHost.addPrivacyTimeoutSlider(spBody, privacyOn, privacyBarRef);
        __autoOptOut[0] = privacyBarRef;
        __autoOptOut[1] = privacyRow;
    }

    void autoOpt698_4(final int mode, final Object[] __autoOut_autoOpt698_4) {
        __jinHost.settingsTagMode = mode;
        LinearLayout root = __jinHost.createVerticalBox();
        int padH = Ui.dp(__jinHost, 16);
        root.setPadding(padH, Ui.dp(__jinHost, 6), padH, Ui.dp(__jinHost, 2));

        __jinHost.addTagPickerHeading(root, mode);

        // 分组按稳定 id 存取，改名不会让已勾选的过滤失效
        final List<SwipeFreeze.Tag> tags = new ArrayList<>(SwipeFreezeTags.allTags(__jinHost));
        // 即停Lite 对系统应用不生效：只在即停的分组勾选里隐藏「系统应用」，
        // 划卡/锁屏/后台与强冻结那套的系统应用分组保持不变。
        if (mode == __jinHost.TAG_MODE_TOMB) {
            for (int i = tags.size() - 1; i >= 0; i--) {
                if (__jinHost.TAB_SYSTEM.equals(tags.get(i).id)) {
                    tags.remove(i);
                }
            }
        }
        __autoOut_autoOpt698_4[0] = root;
        __autoOut_autoOpt698_4[1] = tags;
    }

    void autoOpt725_1(final LinearLayout row, final FreezeListActivity.Tab t, final Object[] __autoOut_autoOpt725_1) {
        // 与栏目名第一个字对齐；这一行不参与统一的正文缩进
        // 行距收成 7dp，行高与个性设置子页一致（2026-12-13 21:37 用户口径 98px）
        row.setPadding(Ui.dp(__jinHost, 42), Ui.dp(__jinHost, 7), 0, Ui.dp(__jinHost, 7));
        row.setTag("ok_raw");
        final TextView tabName = new TextView(__jinHost);
        tabName.setText(__jinHost.tabDisplayName(t.name));
        tabName.setTextSize(12);
        // 「分组设定」下面这一排分组名统一用灰色小字（2026-12-13 19:18 用户口径），
        // 与上面的栏目标题区分开；星标 / 眼睛 / 垃圾桶这些入口图标各自保留状态色
        tabName.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        tabName.setSingleLine(true);
        tabName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(tabName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 显示/隐藏用眼睛图标：可见=两段开口弧 eye，隐藏=带斜杠 eye（与用户指定造型一致）
        final ImageButton visBtn = __jinHost.settingsRowIconBtn(
                t.visible ? R.drawable.ic_tag_eye : R.drawable.ic_qp_eye_off,
                t.visible ? "隐藏分组" : "显示分组");
        __autoOut_autoOpt725_1[0] = tabName;
        __autoOut_autoOpt725_1[1] = visBtn;
    }

    void autoOpt701_2(final LinearLayout gestureBody, final Object[] __autoOut_autoOpt701_2) {
        View[] upRows = __jinHost.buildGestureUpSlider();
        View[] downRows = __jinHost.buildGestureDownSlider();
        // 只在屏幕左右边缘区域长按滑动才切换形态，避免和列表里的滑动操作误触
        LinearLayout edgeLeftBox = __jinHost.buildEdgeLeftSlider();
        LinearLayout edgeRightBox = __jinHost.buildEdgeRightSlider();
        LinearLayout gestureTail = __jinHost.buildGestureTail(upRows, downRows, edgeLeftBox, edgeRightBox);
        gestureBody.addView(gestureTail);
        // 长按手势开关：开启时先弹一次说明（不再提醒 / 确认 / 返回），确认才真正开启
        final LinearLayout[] gestureAdjustRef = new LinearLayout[1];
        LinearLayout gestureEnabledBox = __jinHost.buildGestureEnabledToggleRow(gestureTail);
        // 长按手势开关与「长按底栏打开快面板」都挪进「手势调节」正文最上面（2026-12-13 21:30/21:31）：
        // 卡片展开时前两行就是这两个开关
        gestureBody.addView(gestureEnabledBox, 0);
        // 手势调节：就地折叠，展开后是长按手势开关与四条触发距离
        TextView gestureAdjustTitle = new TextView(__jinHost);
        // 栏目名改为「手势功能」（2026-12-13 22:07 用户口径）
        gestureAdjustTitle.setText("手势功能");
        __autoOut_autoOpt701_2[0] = gestureTail;
        __autoOut_autoOpt701_2[1] = gestureAdjustRef;
        __autoOut_autoOpt701_2[2] = gestureAdjustTitle;
    }

    void autoOpt724_3(final SeekBar bar, final TextView label, final ViewGroup parent, final Object[] __autoOut_autoOpt724_3) {
        int idx = parent.indexOfChild(label);
        ViewGroup.LayoutParams rowLp = label.getLayoutParams();
        parent.removeView(label);
        parent.removeView(bar);

        // 完全按 LSPosed 特权那行（delaySliderRow）的构建逻辑：
        // 一行 LinearLayout.HORIZONTAL、CENTER_VERTICAL → 标题 wrap_content →
        // 滑块 width=0 + weight=1 占满中间 → 数值 wrap_content 贴行尾，
        // 三段之间不留 margin、滑块本身不留内边距（特权行就是这样量出来的）。
        LinearLayout row = __jinHost.createHorizontalBox();
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setTag("ok_raw");

        label.setSingleLine(true);
        label.setEllipsize(null);
        // 手势调节那四行按 LSPosed 特权滑块的走法：10sp 标题 +「└ 」前缀（2026-12-13 21:24 用户口径）
        final boolean branchRow = __jinHost.inGestureSection(parent);
        __jinHost.refactorStep602(label, bar, row, branchRow);
        __autoOut_autoOpt724_3[0] = idx;
        __autoOut_autoOpt724_3[1] = rowLp;
        __autoOut_autoOpt724_3[2] = row;
    }

    void refactorStep602(TextView label, SeekBar bar, LinearLayout row, boolean branchRow) {
if (branchRow) {
    label.setTextSize(10);
    __jinHost.branchSliderLabels.add(label);
}
LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
row.addView(label, titleLp);

LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
row.addView(bar, barLp);
// 特权行那根 SeekBar 保留系统默认左右内边距（轨道不贴标题、也不贴数值）。
// okDotRowsIn 塞进来的 42dp 左内边距要清掉，但两边仍按特权行的默认量留出空隙，
// 否则轨道会顶到标题和数值两端（2026-12-13 21:21 用户反馈）。
bar.setPadding(Ui.dp(__jinHost, 16), bar.getPaddingTop(),
        Ui.dp(__jinHost, 16), bar.getPaddingBottom());
    }

    void autoOpt745_3(final LinearLayout privacyRow, final LinearLayout[] privacyBarRef) {
        privacyRow.setOnClickListener(v -> __jinHost.showRadioChoiceDialog("隐私模式",
                new String[]{"开启", "关闭"},
                new String[]{"打开前先验证", "直接打开"},
                __jinHost.prefs().getBoolean(PrivacyGate.KEY_ENABLED, false) ? 0 : 1, (d, which) -> {
                    d.dismiss();
                    boolean next = which == 0;
                    boolean cur = __jinHost.prefs().getBoolean(PrivacyGate.KEY_ENABLED, false);
                    if (next == cur) {
                        return; // 选的跟现在一样
                    }
                    if (!next) {
                        // 关掉不需要再确认，直接生效
                        PrivacyGate.setEnabled(__jinHost, false);
                        __jinHost.okSetValue(privacyRow, "关闭", null);
                        if (privacyBarRef[0] != null) {
                            privacyBarRef[0].setVisibility(View.GONE);
                        }
                        return;
                    }
                    if (!PrivacyGate.deviceSecure(__jinHost)) {
                        __jinHost.toast("请先给手机设置锁屏密码或图案");
                        return;
                    }
                    android.text.SpannableString hint = __jinHost.autoOpt746_1();
                    __jinHost.showEnableHintRich("privacy_mode", hint,
                            () -> {
                                PrivacyGate.setEnabled(__jinHost, true);
                                __jinHost.okSetValue(privacyRow, "开启", null);
                                if (privacyBarRef[0] != null) {
                                    privacyBarRef[0].setVisibility(View.VISIBLE);
                                }
                            }, null);
                }));
    }

    android.text.SpannableString autoOpt746_1() {
        // 开启前先讲清楚代价：与「美化同步」同一套说明卡片
        // （不再提醒 / 确认 / 返回），点外面或返回键 = 不开启
        // 说明卡片：只有这一处标题要「加黑」（主色、加粗），
        // 正文仍是通用的灰字，所以走富文本版而不是 showEnableHint
        String hintText = "「隐私模式」\n"
                + "隐私模式：每次进入凚都需要验证，与系统锁屏验证一致；"
                + "可设置再次验证时长 0-5 分钟；点击凚创建的快捷方式无需验证；";
        android.text.SpannableString hint =
                new android.text.SpannableString(hintText);
        int titleEnd = "「隐私模式」".length();
        hint.setSpan(new android.text.style.StyleSpan(
                        android.graphics.Typeface.BOLD),
                0, titleEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hint.setSpan(new android.text.style.ForegroundColorSpan(
                        Ui.color(__jinHost, R.color.text_primary)),
                0, titleEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        // 正文开头的「隐私模式：」也加黑（与标题同色同字重）。
        // 用户口径：这段是个小标题性质的引子，跟着整段灰字走会被当成正文一部分。
        int bodyHead = hintText.indexOf("隐私模式：", titleEnd);
        if (bodyHead >= 0) {
            int bodyHeadEnd = bodyHead + "隐私模式：".length();
            hint.setSpan(new android.text.style.StyleSpan(
                            android.graphics.Typeface.BOLD),
                    bodyHead, bodyHeadEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            hint.setSpan(new android.text.style.ForegroundColorSpan(
                            Ui.color(__jinHost, R.color.text_primary)),
                    bodyHead, bodyHeadEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return hint;
    }



    boolean dhizukuActive() {
        return DhizukuGate.only(__jinHost) || AuthMode.DHIZUKU.equals(AuthMode.get(__jinHost));
    }

    boolean fabUsesWallpaperSurface() {
        return __jinHost.wallpaperBitmap != null && !__jinHost.fabUsesGlass();
    }

    int fabWpBlurPct() {
        return __jinHost.clampInt(__jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_FAB_WP_BLUR), 60), 0, 100);
    }

    int fullSurfacePct() {
        return Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.KEY_FULL_SURFACE, __jinHost.SURFACE_SOLID)));
    }

    boolean halfPanelFullStyle() {
        return !__jinHost.panelMode && __jinHost.fullStyle() == 3;
    }

    int iconSizeMinDp() {
        return 28;
    }

    static boolean isRuntimeSettingKey(String key) {
        return BackupRestoreController.isRuntimeSettingKey(key);
    }





    int panelRadiusPct() {
        if (Skin.get(__jinHost) == Skin.GOAT
                && !__jinHost.prefs().contains(__jinHost.KEY_PANEL_RADIUS)) {
            // 羊年皮肤：面板带金边和暖米白底，默认给上圆角，避免顶边直角显得生硬。
            return 70;
        }
        return __jinHost.clampInt(__jinHost.prefs().getInt(__jinHost.KEY_PANEL_RADIUS, __jinHost.PANEL_RADIUS_DEFAULT), 0, 100);
    }

    float panelRadiusPx() {
        return Ui.dp(__jinHost, __jinHost.PANEL_RADIUS_MAX_DP * __jinHost.panelRadiusPct() / 100f);
    }

    static String privacyValueText(int sec) {
        return "（" + PrivacyGate.timeoutLabel(sec) + "）";
    }

    void refreshShizukuStatus(final TextView status, final View dot) {
        __jinHost.aboutUpdateController.refreshShizukuStatus(status, dot);
    }


    void restyleSliderValueRows(View v) {
        __jinHost.restyleSliderValueRows(v, false);
    }

    void schedulePanelBackdrop() {
        __jinHost.planController.schedulePanelBackdrop();
    }

    int settingsDialogWidth() {
        return __jinHost.settingsPanelCardWidth > 0 ? __jinHost.settingsPanelCardWidth : __jinHost.defaultDialogWidth();
    }

    int settingsOpenWidth() {
        return __jinHost.panelMode ? __jinHost.panelSheetWidth() : __jinHost.homeSearchCardWidth();
    }

    int settingsSurfaceAlpha() {
        return Math.round(255f * (100 - __jinHost.settingsSurfacePct()) / 100f);
    }

    int settingsSurfacePct() {
        return __jinHost.clampInt(__jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_SETTINGS_SURFACE), 0), 0, 100);
    }






    void showShizukuStatusDialog() {
        __jinHost.aboutUpdateController.showShizukuStatusDialog();
    }

    void showShizukuStatusDialogUi(String raw) {
        __jinHost.aboutUpdateController.showShizukuStatusDialogUi(raw);
    }
















    void refreshShizukuStatus(final TextView status, final View dot, final int attempt) {
        __jinHost.aboutUpdateController.refreshShizukuStatus(status, dot, attempt);
    }

        void setShizukuZoneEnabled(View[] controls, boolean enabled) {
        ShizukuZoneUi.setShizukuZoneEnabled(__jinHost, controls, enabled);
    }


        String shizukuFeatureHint(String title, String action) {
        return ShizukuZoneUi.shizukuFeatureHint(__jinHost, title, action);
    }


        boolean shizukuZoneAvailable() {
        return ShizukuZoneUi.shizukuZoneAvailable(__jinHost);
    }





    static String refreezeDelayLabel(int seconds) {
        if (seconds < 0) {
            return "不回冻";
        }
        return FreezeListActivity.lockDelayLabel(seconds);
    }

























    void showThemeModePicker() {
        __jinHost.settingsSubKey = "theme_mode";
        __jinHost.showRadioChoiceDialog("深浅主题", ThemeMode.NAMES, null, ThemeMode.get(__jinHost),
                (d, which) -> {
                    __jinHost.settingsSubKey = null;
                    d.dismiss();
                    ThemeMode.set(__jinHost, which);
                    if (__jinHost.themeModeStateView != null) {
                        __jinHost.themeModeStateView.setText(ThemeMode.NAMES[which]);
                    }
                });
    }








    void relayoutPanelDialog(android.app.Dialog dialog) {
        if (!__jinHost.panelMode || dialog == null) {
            return;
        }
        android.view.Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        int shadowPad = __jinHost.layoutShadowPad;
        int height = __jinHost.openDialogHeightPx();
        android.view.WindowManager.LayoutParams lp = w.getAttributes();
        // 窗口向上多吃了状态栏，高度同步补同一个 inset（内容由宿主壳 padding 顶回）
        lp.height = height + shadowPad * 2 + __jinHost.barCoverInset;
        lp.y = __jinHost.panelDialogY(shadowPad);
        w.setAttributes(lp);
    }

    ImageView buildSettingsSearchButton(LinearLayout header) {
        final ImageView settingsSearchBtn = new ImageView(__jinHost);
        settingsSearchBtn.setImageResource(R.drawable.ic_search);
        settingsSearchBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        settingsSearchBtn.setImageTintList(android.content.res.ColorStateList.valueOf(
                Ui.color(__jinHost, R.color.text_secondary)));
        // 实际图标显示 13.5dp × 13.5dp，保持原中心位置不变
        settingsSearchBtn.setPadding(Ui.dp(__jinHost, 33.25f), Ui.dp(__jinHost, 10.25f),
                Ui.dp(__jinHost, 1.25f), Ui.dp(__jinHost, 10.25f));
        // 搜索标识右移 10dp，不改变布局宽度，右侧关闭 X 保持原位
        settingsSearchBtn.setTranslationX(Ui.dp(__jinHost, 6));
        LinearLayout.LayoutParams searchBtnLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 48), Ui.dp(__jinHost, 34));
        __jinHost.settingsSearchBtn = settingsSearchBtn;
        header.addView(settingsSearchBtn, searchBtnLp);
        return settingsSearchBtn;
    }


        LinearLayout[] buildShizukuSwipeRows(final TextView status, final View statusDot) {
        return ShizukuZoneUi.buildShizukuSwipeRows(__jinHost, status, statusDot);
    }





    void showIconStyleDialog() {
        __jinHost.settingsSubKey = "icon_style";
        AlertDialog d = IconStylePicker.show(__jinHost, "冻结图标样式", __jinHost.iconStyle, style -> {
            __jinHost.iconStyle = style;
            __jinHost.prefs().edit().putInt(__jinHost.KEY_ICON_STYLE, __jinHost.iconStyle).apply();
            if (__jinHost.layoutIconStyleEntry != null) {
                __jinHost.okSetValue(__jinHost.layoutIconStyleEntry, __jinHost.okValue(__jinHost.iconStyleEntryText()));
            }
            __jinHost.rebindCells();
            // 样式对所有冻结图标生效：滑出屏幕被缓存的旧格子也要重新绑定，
            // 否则滚回屏幕时会直接复用旧样式（被设置弹窗挡住/列表底部时最明显）
            if (__jinHost.gridAdapter != null) {
                __jinHost.gridAdapter.rebindAllCached();
            }
        });
        d.setOnDismissListener(dialog -> __jinHost.onSettingsSubClosed("icon_style"));
        __jinHost.applySettingsAlignment(d);
    }



    void showLayoutDialog() {
        Object[] __autoOut_autoOpt687_2 = new Object[6];
        __jinHost.autoOpt687_2(__autoOut_autoOpt687_2);
        FreezeListActivity.LayoutDialogBase base = (FreezeListActivity.LayoutDialogBase) __autoOut_autoOpt687_2[0];
        final TextView tabTitle = (TextView) __autoOut_autoOpt687_2[1];
        final LinearLayout tabList = (LinearLayout) __autoOut_autoOpt687_2[2];
        final TextView newTab = (TextView) __autoOut_autoOpt687_2[3];
        final LinearLayout personalBody = (LinearLayout) __autoOut_autoOpt687_2[4];
        final LinearLayout personalHead = (LinearLayout) __autoOut_autoOpt687_2[5];
        base.box.addView(personalHead);
        base.box.addView(personalBody);
        final LinearLayout autoJumpBox = __jinHost.privilegeSectionsController.buildRootLspSettingsSections(base.box);
        LinearLayout[] tabViews = __jinHost.buildTabSection(base.box, tabList, newTab, tabTitle);
        final LinearLayout tabHead = tabViews[0];
        final LinearLayout tabBody = tabViews[1];
        if (!__jinHost.geekMode) {
            __jinHost.hideNormalModeSettingsView(tabHead);
            __jinHost.hideNormalModeSettingsView(tabBody);
        }
        LinearLayout[] fabViews = __jinHost.buildFabSection(base.box, base.fabRows.title, base.fabRows.sizeValue,
                base.fabRows.sizeBar, base.fabRows.xValue, base.fabRows.xBar, base.fabRows.yValue,
                base.fabRows.yBar, __jinHost.keepLauncherIcon);
        __jinHost.autoOpt715_0(autoJumpBox, base, fabViews, personalHead, tabBody, tabHead);
    }




    void addPairSettingsSection() {
        // 关联应用：极客模式专属，普通模式整块隐藏；没有关联应用时整组隐藏
        if (__jinHost.geekMode && !__jinHost.groupedPairs().isEmpty()) {
            // 关联应用：栏目行就地展开，正文是管理入口（新 UI 行，点整行开管理窗）
            TextView pairTitle = new TextView(__jinHost);
            pairTitle.setText("关联应用");
            pairTitle.setTextSize(12);
            pairTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
            pairTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));
            LinearLayout pairBody = __jinHost.createVerticalBox();
            __jinHost.layoutPairEntry = __jinHost.okRow(R.drawable.ic_pair_link, "主副应用关联",
                    "添加或移除主应用与副应用", __jinHost.pairEnabledCount(), null,
                    v -> __jinHost.openPairWithHint());
            __jinHost.okRowSmallTitle(__jinHost.layoutPairEntry);
            __jinHost.okKeepArrow(__jinHost.layoutPairEntry);
            pairBody.addView(__jinHost.layoutPairEntry);
            LinearLayout pairHead = __jinHost.collapsibleHead(pairTitle, pairBody,
                    __jinHost.KEY_SETTINGS_PAIR_COLLAPSED, null, null,
                    R.drawable.ic_pair_link, "主副应用一起冻结 / 解冻");
            __jinHost.layoutPairHead = pairHead;
            __jinHost.layoutPairBody = pairBody;
            __jinHost.okPermViews.add(pairHead);
            __jinHost.okPermViews.add(pairBody);
        } else {
            __jinHost.layoutPairEntry = null;
            __jinHost.layoutPairHead = null;
            __jinHost.layoutPairBody = null;
        }
    }

        void addShizukuZoneSection(LinearLayout box) {
        ShizukuZoneUi.addShizukuZoneSection(__jinHost, box);
    }





        LinearLayout[] buildShizukuBgRows(final TextView status, final View statusDot) {
        return ShizukuZoneUi.buildShizukuBgRows(__jinHost, status, statusDot);
    }




    void resetSettingsPanelState() {
        // 计划任务：「当前计划」行的显隐与状态字在面板重建后刷新
        __jinHost.onPlanActivityResume();
        // 一次性的「一开就展开」：内容、箭头、窗口高度都直接按展开态建，不再开小后补一次点击
        // 全屏列表设置页取消折叠功能：始终默认展开，重建时也保持展开态
        __jinHost.buildExpanded = !__jinHost.panelMode || __jinHost.expandLayoutOnShow;
        __jinHost.expandLayoutOnShow = false;
        // 每次重建设置面板都重新登记分组，清掉上一版的引用
        __jinHost.settingsCollapsers.clear();
        __jinHost.okPermViews.clear();
        __jinHost.arrowRows98.clear();
        __jinHost.refreezeUpdateRows.clear();
        __jinHost.relaySettingsController.relayToggleRows.clear();
        __jinHost.relaySettingsController.relayToggleDelayRows.clear();
        __jinHost.planRows.clear();
        // 特权区块是字段缓存的：切换授权方式后必须按新条件重新判定，
        // 否则「手动选 Dhizuku」重建设置页时，上一版建好的 Shizuku 卡片
        // 会因为在下面 mountCached 时字段仍非 null 被原样挂回来
        // （用户 15:26「我都切了 dhizuku，怎还显示 shizuku 特权」）。
        __jinHost.rootFastUiController.resetSectionRefs();
        __jinHost.lspUiController.resetSectionRefs();
        __jinHost.szSectionHead = null;
        __jinHost.szSectionBody = null;
    }

        LinearLayout[] buildShizukuLockRows(final TextView status, final View statusDot) {
        return ShizukuZoneUi.buildShizukuLockRows(__jinHost, status, statusDot);
    }


    void restyleSliderValueRows(View v, boolean privileged) {
        if (!(v instanceof ViewGroup)) {
            return;
        }
        ViewGroup g = (ViewGroup) v;
        // LSPosed / Shizuku 特权那两块的滑块保持原样（2026-12-13 19:42 用户口径）
        final boolean priv = PrivilegedSliderPolicy.isPrivileged(__jinHost, v, privileged);

        if (!priv) {
            // 其余滑块行的标题字号统一成「列表应用图标 / 冻结图标样式」那一档（14sp）
            __jinHost.applySliderTitleTextSize(g);
        }
        // 先处理子层再处理本层：本层动手会改动子 View 的父容器
        for (int i = 0; i < g.getChildCount(); i++) {
            __jinHost.restyleSliderValueRows(g.getChildAt(i), priv);
        }
        java.util.List<View[]> pairs = new java.util.ArrayList<>();
        for (int i = 0; i + 1 < g.getChildCount(); i++) {
            View a = g.getChildAt(i);
            View b = g.getChildAt(i + 1);
            if (a instanceof TextView && b instanceof SeekBar
                    && __jinHost.sliderTitleHasValue(((TextView) a).getText().toString())) {
                pairs.add(new View[]{a, b});
            }
        }
        for (View[] pair : pairs) {
            __jinHost.splitSliderValueRow(g, (TextView) pair[0], (SeekBar) pair[1]);
        }
    }







        void autoOpt731_2(final LinearLayout[] bgRows, final LinearLayout box, final LinearLayout lockRow, final LinearLayout[] lockRows, final LinearLayout swipeChild, final LinearLayout swipeRow, final LinearLayout[] instantRows, final Object[] __autoOut_autoOpt731_2) {
        ShizukuZoneUi.autoOpt731_2(__jinHost, bgRows, box, lockRow, lockRows, swipeChild, swipeRow, instantRows, __autoOut_autoOpt731_2);
    }




    void autoOpt715_0(final LinearLayout autoJumpBox, final FreezeListActivity.LayoutDialogBase base, final LinearLayout[] fabViews, final LinearLayout personalHead, final LinearLayout tabBody, final LinearLayout tabHead) {
        final LinearLayout fabHead = fabViews[0];
        final LinearLayout fabBody = fabViews[1];

        __jinHost.addFabAlphaSlider(fabBody);

        LinearLayout[] gestureSection = __jinHost.buildGestureSettingsSection();
        final LinearLayout gestureAdjustHead = gestureSection[0];
        final LinearLayout gestureBody = gestureSection[1];

        FreezeListActivity.IconAdjustSection iconSection = __jinHost.buildIconAdjustSection(base.box, fabHead, base.sizeLabel, base.sizeBar);
        final LinearLayout ias = iconSection.ias;
        final LinearLayout colsEntry = iconSection.colsEntry;
        final LinearLayout iconBody = iconSection.iconBody;

        __jinHost.refactorStep564(base.pad, base.dhizukuCh, base.box, base.tips, base.rowExpanded,
                base.refreshTipsHeader, base.dialogRef, base.collapseHeightRow, personalHead,
                autoJumpBox, tabHead, tabBody, fabHead, gestureAdjustHead, gestureBody, ias,
                colsEntry, iconBody);
    }

    void refactorStep564(int pad, boolean dhizukuCh, LinearLayout box, FreezeListActivity.TipsSection tips, boolean[] rowExpanded, final Runnable refreshTipsHeader, final android.app.Dialog[] dialogRef, final Runnable[] collapseHeightRow, LinearLayout personalHead, LinearLayout autoJumpBox, LinearLayout tabHead, LinearLayout tabBody, LinearLayout fabHead, LinearLayout gestureAdjustHead, LinearLayout gestureBody, LinearLayout ias, LinearLayout colsEntry, LinearLayout iconBody) {
LinearLayout[] execSection = __jinHost.executionModeSectionController.buildExecutionModeSection(dhizukuCh);
__jinHost.refactorStep560(dhizukuCh, box, autoJumpBox, tabHead, tabBody, ias, execSection);

final LinearLayout itsBody = __jinHost.buildInterfaceAdjustSection(box, fabHead, colsEntry, iconBody);

LinearLayout[] storeRows = __jinHost.buildStoreSettingsSections(box);
final LinearLayout backupEntry = storeRows[0];
__jinHost.refactorStep553(pad, box, tips, rowExpanded, refreshTipsHeader, dialogRef, collapseHeightRow, personalHead, gestureAdjustHead, gestureBody, itsBody, storeRows, backupEntry);
    }

    void refactorStep560(boolean dhizukuCh, LinearLayout box, LinearLayout autoJumpBox, LinearLayout tabHead, LinearLayout tabBody, LinearLayout ias, LinearLayout[] execSection) {
final LinearLayout layoutPlanRowLsp = execSection[2];

// 免解中继开关与桥接例外挂到当前可见的 RootFlash / Shizuku 特权区块；
// 免解中继另在 LSPosed特权 放一份，状态与点击共用。
LinearLayout[] relayRows = __jinHost.relaySettingsController.buildRelaySettingsRows();
final LinearLayout relayToggleRowLsp = relayRows[0];
__jinHost.privilegeSectionsController.assembleSettingsSectionsWithPrivilege(dhizukuCh, box, autoJumpBox, tabHead, tabBody, ias, layoutPlanRowLsp, relayRows, relayToggleRowLsp);
    }

    void refactorStep553(int pad, LinearLayout box, FreezeListActivity.TipsSection tips, boolean[] rowExpanded, final Runnable refreshTipsHeader, final android.app.Dialog[] dialogRef, final Runnable[] collapseHeightRow, LinearLayout personalHead, LinearLayout gestureAdjustHead, LinearLayout gestureBody, LinearLayout itsBody, LinearLayout[] storeRows, LinearLayout backupEntry) {
final LinearLayout restoreEntry = storeRows[1];
final LinearLayout donateEntry = storeRows[2];
final LinearLayout aboutEntry = storeRows[3];
final LinearLayout thanksEntry = storeRows[4];


__jinHost.arrangeSettingsSections(box, gestureAdjustHead, personalHead, gestureBody);

__jinHost.presentSettingsDialog(box, pad, dialogRef, itsBody, tips, rowExpanded,
        refreshTipsHeader, collapseHeightRow, backupEntry, restoreEntry,
        donateEntry, aboutEntry, thanksEntry);
    }

        void autoOpt725_0(final TextView status, final View statusDot, final LinearLayout swipeChild, final boolean swipeOn, final LinearLayout swipeRow, final TextView swipeSummary) {
        ShizukuZoneUi.autoOpt725_0(__jinHost, status, statusDot, swipeChild, swipeOn, swipeRow, swipeSummary);
    }



    void refactorStep605(final android.app.Dialog dialog, TextView retry) {
    retry.setTextSize(12);
    retry.setTypeface(null, android.graphics.Typeface.BOLD);
    retry.setTextColor(Ui.color(__jinHost, R.color.blue));
    retry.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    retry.setPadding(Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 9), Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 7));
    retry.setOnClickListener(v -> {
// 先关掉「您未授权于凚」，再弹授权方式选择框，避免两层弹窗叠在一起。
// 默认切到自动授权并勾选，但选择框不会立刻消失；用户仍可点其他通道立即切换。
if (dialog.isShowing()) {
    dialog.dismiss();
}
AuthMode.set(__jinHost, AuthMode.AUTO);
PrivShell.reset();
if (__jinHost.privTitleRefresh != null) {
    __jinHost.privTitleRefresh.run();
}
__jinHost.privilegeSettingsController.showAuthModePicker(__jinHost.privTitleRefresh, true);
    });
    }

        void autoOpt696_2(final LinearLayout lockRow, final Object[] __autoOut_autoOpt696_2) {
        ShizukuZoneUi.autoOpt696_2(__jinHost, lockRow, __autoOut_autoOpt696_2);
    }


        void autoOpt698_3(final boolean bgOn, final Object[] __autoOut_autoOpt698_3) {
        ShizukuZoneUi.autoOpt698_3(__jinHost, bgOn, __autoOut_autoOpt698_3);
    }


    
        void autoOpt708_3(final LinearLayout box, final Object[] __autoOut_autoOpt708_3) {
        ShizukuZoneUi.autoOpt708_3(__jinHost, box, __autoOut_autoOpt708_3);
    }



    void autoOpt687_2(final Object[] __autoOut_autoOpt687_2) {
        FreezeListActivity.LayoutDialogBase base = __jinHost.prepareLayoutDialogBase();
        FreezeListActivity.TabSettingsSection tabSection = __jinHost.buildTabSettingsSection();
        final TextView tabTitle = tabSection.title;
        final LinearLayout tabList = tabSection.list;
        final TextView newTab = tabSection.newTab;

        // 个性设置：与「列表图标调整」「底部冻结按钮调节」同一档小标题；
        // 默认形态改成下面的勾选项，不再点标题切换
        // 与上方「面板未展开高度」保持与标题下方相同的间距（其它分组标题仍是 12dp）
        TextView personalTitle = __jinHost.createSettingsSectionTitle("特色功能", 2, 2);

        final LinearLayout personalBody = __jinHost.buildPersonalSettingsBody(base.topRows.tipRow,
                base.topRows.dismissRow, base.topRows.hideRecentsRow, base.topRows.desktopWidgetRow,
                base.topRows.unfrozenRecentsRow, base.topRows.recentIconsRow, base.topRows.tabOnlyRow,
                base.topRows.longPressRevealRow, base.topRows.autoCheckUpdateRow);
        final LinearLayout personalHead = __jinHost.collapsibleHead(personalTitle, personalBody,
                __jinHost.KEY_SETTINGS_PERSONAL_COLLAPSED, null, null, R.drawable.ic_qp_personal,
                "应用名称、手势、最近打开与半屏行为");
        __autoOut_autoOpt687_2[0] = base;
        __autoOut_autoOpt687_2[1] = tabTitle;
        __autoOut_autoOpt687_2[2] = tabList;
        __autoOut_autoOpt687_2[3] = newTab;
        __autoOut_autoOpt687_2[4] = personalBody;
        __autoOut_autoOpt687_2[5] = personalHead;
    }





    void reloadIconsAfterThemeChange() {
        for (FreezeListActivity.Item it : __jinHost.items) {
            it.icon = null;
        }
        if (__jinHost.gridAdapter != null) {
            __jinHost.gridAdapter.rebindAllCached();
        }
        // 点击刷新时模式可能没变，这里主动作废缓存，保证一定重新解码；
        // 磁盘 PNG 逐个删除较耗时，放到 IO 线程，清完再回主线程整表重取
        final Context appCtx = __jinHost.getApplicationContext();
        __jinHost.IO.execute(() -> {
            AppIconCache.clear(appCtx);
            __jinHost.runOnUiThread(__jinHost::reload);
        });
    }






    View[] buildHeaderOpacityRow() {
        // 横幅（全屏顶部冻结列表那条）透明度：半屏式 / 典藏无原横幅底色，隐藏此滑块
        TextView headerLabel = __jinHost.createSecondaryTextLabel();
        SeekBar headerBar = __jinHost.createSeekBarWithMax(100);
        int headerStart = 100 - __jinHost.headerSurfacePct();
        headerBar.setProgress(headerStart);
        headerLabel.setText("横幅透明度：" + headerStart + "%");
        headerBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.prefs().edit().putInt(__jinHost.KEY_HEADER_SURFACE, 100 - p).apply();
                headerLabel.setText("横幅透明度：" + p + "%");
                __jinHost.applyFullscreenSurface();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
        return new View[]{headerLabel, headerBar};
    }

    void applyEdgeGestureExclusion() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {
            return;
        }
        View decor = __jinHost.getWindow().getDecorView();
        if (decor == null) {
            return;
        }
        if (!__jinHost.gestureEnabled || !__jinHost.gestureEdgeOnly) {
            decor.setSystemGestureExclusionRects(java.util.Collections.emptyList());
            return;
        }
        int w = decor.getWidth();
        int h = decor.getHeight();
        if (w <= 0 || h <= 0) {
            decor.post(__jinHost::applyEdgeGestureExclusion);
            return;
        }
        int leftW = Math.min(w, Math.max(0, Ui.dp(__jinHost, __jinHost.gestureEdgeLeftDp)));
        int rightW = Math.min(w, Math.max(0, Ui.dp(__jinHost, __jinHost.gestureEdgeRightDp)));
        java.util.List<android.graphics.Rect> rects = new java.util.ArrayList<>();
        if (leftW > 0) {
            rects.add(new android.graphics.Rect(0, 0, leftW, h));
        }
        if (rightW > 0) {
            rects.add(new android.graphics.Rect(w - rightW, 0, w, h));
        }
        decor.setSystemGestureExclusionRects(rects);
    }

    void showIconThemeDialog() {
        Object[] __autoOut_autoOpt682_3 = new Object[3];
        __jinHost.autoOpt682_3(__autoOut_autoOpt682_3);
        final int current = ((Integer) __autoOut_autoOpt682_3[0]).intValue();
        final String[] titles = (String[]) __autoOut_autoOpt682_3[1];
        final String[] subs = (String[]) __autoOut_autoOpt682_3[2];
        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override
            public int getCount() {
                return titles.length;
            }

            @Override
            public Object getItem(int position) {
                return titles[position];
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                return __jinHost.autoOpt748_2(position, titles, subs, current);
            }
        };
        __jinHost.autoOpt672_1(adapter);
    }

    View[] buildOuterOpacityRow() {
            // 半屏外侧（上方遮罩）透明度：越大越透明，背后页面看得越清
            TextView outerLabel = __jinHost.createSecondaryTextLabel();
            final SeekBar outerBar = new SeekBar(__jinHost);
            __jinHost.attachSliderPreview(outerBar);
            outerBar.setMax(100);
            int outerStart = 100 - Math.max(0, Math.min(100,
                    __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_BLUR), 20)));
            outerBar.setProgress(outerStart);
            outerLabel.setText("半屏外侧透明度：" + outerStart + "%");
            outerBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                    if (!fromUser) {
                        return;
                    }
                    __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_BLUR), 100 - p).apply();
                    outerLabel.setText("半屏外侧透明度：" + p + "%");
                    __jinHost.applyBackdropStrength();
                }

                @Override
                public void onStartTrackingTouch(SeekBar sb) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar sb) {
                }
            });
        return new View[]{outerLabel, outerBar};
    }

    View[] buildGestureDownSlider() {
        TextView downLabel = __jinHost.createSecondaryLabel();
        downLabel.setText("下滑手势触发距离：" + __jinHost.gestureDownDp + "dp");

        SeekBar downBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(downBar);   // 与「搜索框透明度」同一套：按下透出、只剩这条滑块
        downBar.setMax(__jinHost.GESTURE_DP_MAX);
        downBar.setProgress(__jinHost.gestureDownDp);
        downBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.gestureDownDp = p;
                __jinHost.prefs().edit().putInt(__jinHost.KEY_GESTURE_DOWN, p).apply();
                downLabel.setText("下滑手势触发距离：" + p + "dp");
                // 调节时在屏幕下方显示对应高度的触发区
                __jinHost.showGestureZone("down", p);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.hideGestureZone();
            }
        });
        return new View[]{downLabel, downBar};
    }

    View[] buildGestureUpSlider() {
        TextView upLabel = __jinHost.createSecondaryLabel();
        upLabel.setText("上滑手势触发距离：" + __jinHost.gestureUpDp + "dp");

        SeekBar upBar = new SeekBar(__jinHost);
        __jinHost.attachSliderPreview(upBar);   // 与「搜索框透明度」同一套：按下透出、只剩这条滑块
        upBar.setMax(__jinHost.GESTURE_DP_MAX);
        upBar.setProgress(__jinHost.gestureUpDp);
        upBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.gestureUpDp = p;
                __jinHost.prefs().edit().putInt(__jinHost.KEY_GESTURE_UP, p).apply();
                upLabel.setText("上滑手势触发距离：" + p + "dp");
                // 调节时在屏幕上方显示对应高度的触发区
                __jinHost.showGestureZone("up", p);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.hideGestureZone();
            }
        });
        return new View[]{upLabel, upBar};
    }




    
    void autoOpt682_3(final Object[] __autoOut_autoOpt682_3) {
        __jinHost.settingsSubKey = "icon_theme";
        final boolean themeMode = AppIconCache.getMode(__jinHost) == AppIconCache.MODE_THEME;
        final String override = AppIconCache.getIconPackOverride(__jinHost);
        final int current = !themeMode ? 0 : (override != null ? 2 : 1);
        final boolean hasPacks = !AppIconCache.listIconPacks(__jinHost).isEmpty();
        final String[] titles = {"原生图标", "系统默认", "选取安装APK图标包"};
        final String[] subs = {
                "应用自身携带的图标",
                "当前桌面显示的图标样式",
                override != null ? "当前：" + __jinHost.packLabel(override)
                        : (hasPacks ? "从已装的图标包里挑一个" : "本机未安装图标包")
        };
        __autoOut_autoOpt682_3[0] = current;
        __autoOut_autoOpt682_3[1] = titles;
        __autoOut_autoOpt682_3[2] = subs;
    }

    
    void autoOpt662_3(final float radius, final boolean treasure) {
        __jinHost.autoOpt652_2(treasure);
        if (__jinHost.unfreezeFab != null) {
            __jinHost.unfreezeFab.setBackground(__jinHost.fabLayerBg(radius));
            if (treasure) {
                __jinHost.unfreezeFab.setElevation(0f);
                __jinHost.unfreezeFab.setOutlineProvider(null);
                __jinHost.unfreezeFab.setClipToOutline(false);
            } else {
                __jinHost.unfreezeFab.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override
                    public void getOutline(android.view.View view, android.graphics.Outline outline) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                                Math.min(view.getWidth(), view.getHeight()) / 2f);
                    }
                });
                __jinHost.unfreezeFab.setClipToOutline(true);
            }
        }
    }

    void autoOpt652_2(final boolean treasure) {
        if (treasure) {
            // 默认皮肤同样走玻璃层叠底（GradientDrawable + GlassPane 0.42f），见 Ui.glassFabBg。
            // 必须关掉 view 的 elevation 系统阴影：它不受 background alpha 影响，
            // 透明度拉到 100%（存储 0）时底色没了、阴影还在，浅色下就是一圈八角形 + 残影。
            __jinHost.fabGroup.setElevation(0f);
            __jinHost.fabGroup.setOutlineProvider(null);
            __jinHost.fabGroup.setClipToOutline(false);
        } else {
            __jinHost.fabGroup.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(android.view.View view, android.graphics.Outline outline) {
                    // 按实际宽高取一半，拖动大小滑块后不用重建也是正圆
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                            Math.min(view.getWidth(), view.getHeight()) / 2f);
                }
            });
            __jinHost.fabGroup.setClipToOutline(true);
        }
    }

    void autoOpt670_4(final TextView label, final LinearLayout row, final TextView value) {
        row.setVisibility(label.getVisibility());
        label.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (__jinHost.splittingSliderValue) {
                    return;
                }
                __jinHost.splitSliderValue(label, value);
            }
        });
    }

    
    void autoOpt726_1(final SeekBar searchBar, final TextView searchLabel) {
        searchBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                // 滑块值 = 透明度：0 不透明，100 全透明
                __jinHost.putSearchTransparency(p);
                searchLabel.setText("搜索框透明度：" + p + "%");
                __jinHost.applySearchSurface();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }

    void autoOpt735_2(final SeekBar blurBar, final TextView blurLabel) {
        blurBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.prefs().edit().putInt(__jinHost.KEY_FULL_BLUR, p).apply();
                blurLabel.setText("全屏外模糊：" + p + "%");
                // 窗口模糊半径在 applyWindowBackdrop 里统一挂
                __jinHost.applyFullscreenSurface();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }

    void autoOpt727_1(final SeekBar innerBar, final TextView innerLabel) {
        innerBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_SURFACE), 100 - p).apply();
                // 半屏面板透明度 ↔ 全屏背景：开了同步就一起写
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.KEY_FULL_SURFACE, 100 - p).apply();
                }
                innerLabel.setText("半屏列表背景透明度：" + p + "%");
                __jinHost.applyPanelSurface();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }

    void autoOpt723_2(final SeekBar edgeLeftBar, final TextView edgeLeftLabel) {
        edgeLeftBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int value = p + __jinHost.GESTURE_EDGE_DP_MIN;
                __jinHost.gestureEdgeLeftDp = value;
                __jinHost.prefs().edit().putInt(__jinHost.KEY_GESTURE_EDGE_LEFT, value).apply();
                edgeLeftLabel.setText("左边缘触发距离：" + __jinHost.edgeDpLabel(value));
                __jinHost.applyEdgeGestureExclusion();
                // 调节时在屏幕左侧显示对应宽度的触发区
                __jinHost.showGestureZone("left", value);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.hideGestureZone();
            }
        });
    }

    void autoOpt723_3(final SeekBar edgeRightBar, final TextView edgeRightLabel) {
        edgeRightBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int value = p + __jinHost.GESTURE_EDGE_DP_MIN;
                __jinHost.gestureEdgeRightDp = value;
                __jinHost.prefs().edit().putInt(__jinHost.KEY_GESTURE_EDGE_RIGHT, value).apply();
                edgeRightLabel.setText("右边缘触发距离：" + __jinHost.edgeDpLabel(value));
                __jinHost.applyEdgeGestureExclusion();
                // 调节时在屏幕右侧显示对应宽度的触发区
                __jinHost.showGestureZone("right", value);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.hideGestureZone();
            }
        });
    }

    void autoOpt709_3(final SeekBar wpDimBar, final TextView wpDimLabel) {
        wpDimBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                wpDimLabel.setText("弹窗壁纸明暗度：" + p + "%");
                __jinHost.wallpaperBright = Math.max(0, Math.min(200, p));
                __jinHost.refreshGlobalSurfaceBg();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.wallpaperBright = Math.max(0, Math.min(200, sb.getProgress()));
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_DIM), __jinHost.wallpaperBright).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_WALLPAPER_DIM), __jinHost.wallpaperBright).apply();
                }
                __jinHost.refreshGlobalSurfaceBg();
            }
        });
    }

    void autoOpt712_4(final SeekBar bgBar, final TextView bgLabel) {
        bgBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.prefs().edit().putInt(__jinHost.KEY_FULL_SURFACE, 100 - p).apply();
                // 全屏背景 ↔ 半屏面板透明度：开了同步就一起写
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt("panel_" + __jinHost.KEY_SURFACE, 100 - p).apply();
                }
                bgLabel.setText("全屏背景透明度：" + p + "%");
                // 真正改窗口底板 alpha 与模糊的是 applyFullscreenSurface（整页背景唯一出口）
                __jinHost.applyFullscreenSurface();
                // 背景全不透明时「全屏外模糊」没有意义，跟着这一档即时显隐
                __jinHost.refreshFullBlurRow();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }


    void autoOpt724_0(final SeekBar settingsBar, final TextView settingsLabel) {
        settingsBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_SETTINGS_SURFACE), p).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_SETTINGS_SURFACE), p).apply();
                }
                settingsLabel.setText(__jinHost.settingsSurfaceText(p));
                __jinHost.applySettingsSurfaceAlpha(__jinHost.settingsSurfaceRoot);
                // 快面板共用同一档：开着就立刻一起变
                if (__jinHost.quickPanelRootView != null) {
                    __jinHost.applyQuickPanelSurfaceAlpha(__jinHost.quickPanelRootView);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }

    void autoOpt706_1(final SeekBar sizeBar, final TextView sizeLabel) {
        sizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                // 拖动过程只做实时预览，松手再落盘
                __jinHost.iconDp = p + __jinHost.iconSizeMinDp();
                __jinHost.iconManual = true;
                sizeLabel.setText("应用图标大小：" + __jinHost.iconDp + "dp");
                __jinHost.render();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_ICON_DP), __jinHost.iconDp)
                        .putBoolean(__jinHost.lk(__jinHost.KEY_ICON_MANUAL), true).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_ICON_DP), __jinHost.iconDp)
                            .putBoolean(__jinHost.otherKey(__jinHost.KEY_ICON_MANUAL), true).apply();
                }
            }
        });
    }

    void autoOpt732_1(final SeekBar fabAlphaBar, final TextView fabAlphaLabel) {
        fabAlphaBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                // 滑块值 = 透明度：0 不透明（原观感），100 全透明；自定义壁纸走独立档位，不动无壁纸档位
                __jinHost.prefs().edit().putInt(__jinHost.fabSurfaceKey(), 100 - p).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.fabOtherSurfaceKey(), 100 - p).apply();
                }
                fabAlphaLabel.setText("透明度：" + p + "%");
                if (__jinHost.panelMode) {
                    __jinHost.applyFabSurface();
                } else {
                    __jinHost.applyFullscreenFabSurface();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }

    void autoOpt695_4(final SeekBar fabBlurBar, final TextView fabBlurLabel) {
        fabBlurBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                fabBlurLabel.setText("底部按钮模糊度：" + p + "%");
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_FAB_WP_BLUR), p).apply();
                // 拖动时实时重建磨砂底并刷新按钮
                __jinHost.buildFabBlurSource();
                __jinHost.applyFabBackdrop();
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                int p = Math.max(0, Math.min(100, sb.getProgress()));
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_FAB_WP_BLUR), p).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_FAB_WP_BLUR), p).apply();
                }
                __jinHost.buildFabBlurSource();
                __jinHost.applyFabBackdrop();
            }
        });
    }

    void autoOpt719_0(final SeekBar fontBar, final TextView fontLabel) {
        fontBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int pct = __jinHost.SETTINGS_FONT_MIN + p;
                __jinHost.prefs().edit().putInt(__jinHost.KEY_SETTINGS_FONT, pct).apply();
                fontLabel.setText("界面字体大小：" + pct + "%");
                // 正在拖动这一条时只存值、不重排（2026-12-13 22:20 用户反馈拖动时字体抖动）：
                // 拖动中每一帧都改字号会让整页重新测量、行高跟着变，视觉上就是文字和行在跳。
                // 松手（onStopTrackingTouch）再统一铺一次。
                if (!__jinHost.fontBarTouching) {
                    __jinHost.applyFontPctToSettingsPage(pct);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                __jinHost.fontBarTouching = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.fontBarTouching = false;
                __jinHost.applyFontPctToSettingsPage(__jinHost.SETTINGS_FONT_MIN + sb.getProgress());
            }
        });
    }

    View autoOpt748_2(int position, String[] titles, String[] subs, int current) {
        LinearLayout row = new LinearLayout(__jinHost);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(__jinHost, 20), Ui.dp(__jinHost, 5),
                Ui.dp(__jinHost, 20), Ui.dp(__jinHost, 5));

        // 左侧单选圆点：选中实心蓝，未选灰色空心。不用图形标识，避免和文字对不上
        FreezeListActivity.SelectDotView dot = new FreezeListActivity.SelectDotView(__jinHost, position == current);
        row.addView(dot, new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 16), Ui.dp(__jinHost, 16)));

        LinearLayout texts = new LinearLayout(__jinHost);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(__jinHost, titles[position], 13,
                position == current ? Ui.BLUE : Ui.TEXT_PRIMARY, position == current));
        TextView sub = Ui.text(__jinHost, subs[position], 11,
                Ui.TEXT_SECONDARY, false);
        // 图标包名可能很长，副标题只留一行，尾部省略，别把弹窗撑高
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(__jinHost, 2);
        texts.addView(sub, slp);

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(__jinHost, 12);
        row.addView(texts, tlp);
        return row;
    }

    void autoOpt672_1(final android.widget.BaseAdapter adapter) {
        AlertDialog d = new AlertDialog.Builder(__jinHost)
                .setCustomTitle(__jinHost.makeDotDialogTitle("列表应用图标"))
                .setAdapter(adapter, (dialog, which) -> {
                    // 手动指定要先挑包，留在二级列表里完成，这里只负责把模式切到主题
                    if (which == 2) {
                        dialog.dismiss();
                        AppIconCache.setMode(__jinHost, AppIconCache.MODE_THEME);
                        __jinHost.showIconPackPicker();
                        return;
                    }
                    dialog.dismiss();
                    if (which == 0) {
                        AppIconCache.setIconPackOverride(__jinHost, null);
                        AppIconCache.setMode(__jinHost, AppIconCache.MODE_SYSTEM);
                    } else {
                        AppIconCache.setIconPackOverride(__jinHost, null);
                        AppIconCache.setMode(__jinHost, AppIconCache.MODE_THEME);
                    }
                    __jinHost.refreshAfterThemeChange();
                })
                .setNeutralButton("刷新图标", (dialog, which) -> {
                    __jinHost.reloadIconsAfterThemeChange();
                    __jinHost.toast("图标已刷新");
                })
                .setNegativeButton("返回", null)
                .create();
        d.setOnDismissListener(dialog -> __jinHost.onSettingsSubClosed("icon_theme"));
        d.show();
        Ui.roundAlertDialog(d);
        __jinHost.applySettingsAlignment(d);
        __jinHost.clampDialogAbovePanel(d);
    }


    void autoOpt690_3(final SeekBar wpBlurBar, final TextView wpBlurLabel) {
        wpBlurBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                wpBlurLabel.setText("壁纸模糊度：" + p + "%");
                // 拖动过程中就用降采样快速模糊跟住：任何时候都是模糊图，不会回退到清晰帧
                __jinHost.wallpaperBlur = Math.max(0, Math.min(100, p));
                // 弹窗（设置页/选项框）底图也走这个实时档位，不等松手
                WallpaperSource.setLiveBlur(__jinHost.srcMode(), __jinHost.wallpaperBlur);
                if (__jinHost.wallpaperSourceBitmap != null && __jinHost.wallpaperUri != null) {
                    __jinHost.swapWallpaperBitmap(WallpaperSource.quickBlur(
                            __jinHost, __jinHost.wallpaperUri, __jinHost.wallpaperSourceBitmap,
                            __jinHost.wallpaperBlur, __jinHost.srcMode()));
                    __jinHost.applyWallpaperBackground();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                __jinHost.wallpaperBlur = Math.max(0, Math.min(100, sb.getProgress()));
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_WALLPAPER_BLUR), __jinHost.wallpaperBlur).apply();
                __jinHost.mirrorWallpaperToOtherIfGlobal();
                // 松手结束实时档位，之后弹窗底图按偏好里的精确模糊重算
                WallpaperSource.setLiveBlur(__jinHost.srcMode(), -1);
                __jinHost.rebuildWallpaperDrawable();
                __jinHost.applyWallpaperBackground();
            }
        });
    }

    void autoOpt736_2(final Runnable refreshFabLabels, final SeekBar yBar) {
        yBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.fabDy = p;
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_FAB_DY), __jinHost.fabDy).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_FAB_DY), __jinHost.fabDy).apply();
                }
                refreshFabLabels.run();
                __jinHost.applyFabPosition();
                // 按钮上下移动后，展开范围的上限与当前高度一起实时收放
                __jinHost.getWindow().getDecorView().postDelayed(
                        __jinHost::refreshExpandRange, 40);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }

    void autoOpt732_2(final SeekBar fabSizeBar, final TextView sizeValue) {
        fabSizeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.fabSizeDp = __jinHost.FAB_SIZE_MIN + p;
                __jinHost.prefs().edit().putInt(__jinHost.lk(__jinHost.KEY_FAB_SIZE), __jinHost.fabSizeDp).apply();
                if (__jinHost.prefs().getBoolean(__jinHost.KEY_GLOBAL_THEME, true)) {
                    __jinHost.prefs().edit().putInt(__jinHost.otherKey(__jinHost.KEY_FAB_SIZE), __jinHost.fabSizeDp).apply();
                }
                sizeValue.setText("按钮大小：" + __jinHost.fabSizeDp + "dp");
                __jinHost.applyFabSize();
                __jinHost.fabGroup.post(__jinHost::applyFabPosition);
                // 按钮变大/变小会改变上沿，展开范围随之上限实时跟着走
                __jinHost.getWindow().getDecorView().postDelayed(
                        __jinHost::refreshExpandRange, 40);
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });
    }


    void autoOpt692_2(final Object[] __autoOut_autoOpt692_2) {
        // 默认 20：滑块显示 80% 透明度
        int pct = Math.max(0, Math.min(100, __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_BLUR), 20)));
        // 按 2.9.9 的做法：压暗用布局里的 panel_scrim 自己叠一层很淡的黑
        // （0x33 × 档位）。窗口级 FLAG_DIM_BEHIND 会由系统做一段淡入，
        // 切形态时新窗口头一两帧既没模糊也没压暗，看起来就是「先透明一下再回模糊」
        View scrim = __jinHost.findViewById(R.id.panel_scrim);
        if (scrim != null) {
            scrim.setBackgroundColor(__jinHost.panelScrimColor());
        }
        __autoOut_autoOpt692_2[0] = pct;
    }

    void autoOpt677_3(final android.view.Window w, final int want) {
        // 回前台会被排到 0/120/350/700/1200 五个时间点重压；同档位重复下发时，
        // 系统会每次都重放一段模糊过渡（列表跟着糊一下），所以只在变化时才写属性。
        // 切后台时系统可能把模糊标志刷掉，那种情况（标志不在）仍然重压一次。
        android.view.WindowManager.LayoutParams cur = w.getAttributes();
        boolean flagOn = (cur.flags
                & android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0;
        if (want != __jinHost.appliedPanelBlurRadius || !flagOn) {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            cur.setBlurBehindRadius(want);
            w.setAttributes(cur);
            __jinHost.appliedPanelBlurRadius = want;
        }
    }
}
