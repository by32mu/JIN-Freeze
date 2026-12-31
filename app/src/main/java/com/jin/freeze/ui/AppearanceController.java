package com.jin.freeze.ui;

import android.view.View;

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;

import java.util.List;

/**
 * 主题、壁纸、颜色与透明度策略的独立维护入口。
 */
final class AppearanceController {
    private final FreezeListActivity __jinHost;

    AppearanceController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }

    int panelScrimColor() {
        int pct = Math.max(0, Math.min(100,
                __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_BLUR), 20)));
        return (0x33 * pct / 100) << 24;
    }

    boolean fabUsesGlass() {
        return Skin.liquid(__jinHost) || Skin.glassLike(__jinHost);
    }

    boolean hidesTuningRows() {
        return Skin.liquid(__jinHost) || __jinHost.softGlowSkin();
    }

    int headerFgColor() {
        if (Skin.get(__jinHost) == Skin.GOAT) {
            return GoatBg.titleGold(Skin.night(__jinHost));
        }
        if (__jinHost.panelMode) {
            return Ui.color(__jinHost, R.color.text_primary);
        }
        boolean onWallpaper = __jinHost.pageOnWallpaper()
                && __jinHost.headerSurfacePct() < 50;
        return onWallpaper
                ? __jinHost.wpPageFg(Ui.color(__jinHost, R.color.text_primary))
                : Ui.color(__jinHost, R.color.text_primary);
    }

    boolean fullBarIconsLight(boolean coldStartMask) {
        if (__jinHost.pageOnWallpaper()) {
            return !Ui.wallpaperDark(__jinHost.wallpaperBitmap, 100);
        }
        if (coldStartMask) {
            return !__jinHost.nightMode();
        }
        return __jinHost.fullSurfacePct() >= 50;
    }

    android.graphics.drawable.Drawable fabLayerBg(float radius) {
        boolean night = Skin.night(__jinHost);
        boolean goat = Skin.get(__jinHost) == Skin.GOAT;
        boolean defaultFabStyle = Skin.treasure(__jinHost) || goat;
        if (Skin.liquidGlass(__jinHost)) {
            return Ui.liquidGlassFabBg(__jinHost, night, radius);
        }
        if (defaultFabStyle && night) {
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            // 样式同默认皮肤，底色跟随各自页面底色：羊年用底部暖米白/深酒红同款。
            g.setColor(goat ? GoatBg.fabBgTop(true) : GlassPalettes.bgTop(Skin.TREASURE, true));
            g.setStroke(Ui.dp(__jinHost, 1), goat
                    ? GlassPalettes.paneStroke(Skin.GOAT, true)
                    : GlassPalettes.paneStroke(Skin.TREASURE, true));
            return g;
        }
        if (Skin.glassFamily(__jinHost) >= 0) {
            // 羊年皮肤的底部冻结/解冻圆钮：沿用默认皮肤的结构与玻璃盖面，
            // 底色通过 GoatBg.fabBgTop/fabBgBottom 对齐羊年页面底色。
            return Ui.glassFabBg(__jinHost, night, radius);
        }
        if (Skin.liquid(__jinHost)) {
            return Ui.liquidLayerBg(__jinHost, night, Ui.liquidGlassPct(__jinHost, night), radius);
        }
        android.graphics.drawable.Drawable d =
                __jinHost.getResources().getDrawable(R.drawable.bg_fab_freeze, __jinHost.getTheme());
        return d == null ? null : d.mutate();
    }

    int wpPageFg(int fallback) {
        return __jinHost.pageOnWallpaper()
                ? Ui.wallpaperFg(__jinHost.wallpaperBitmap, 100) : fallback;
    }

    int wpPageFgSecondary(int fallback) {
        return __jinHost.pageOnWallpaper()
                ? Ui.wallpaperFgSecondary(__jinHost.wallpaperBitmap, 100) : fallback;
    }

    void applyLiquidFrameRate() {
        try {
            android.view.Window w = __jinHost.getWindow();
            android.view.WindowManager.LayoutParams attrs = w.getAttributes();
            float rate = 0f;
            if (Skin.powerApplicable(__jinHost)) {
                rate = Skin.lowPower(__jinHost) ? 30f : 60f;
            }
            attrs.preferredRefreshRate = rate;
            w.setAttributes(attrs);
        } catch (Throwable ignored) {
        }
    }

    void applyPanelBottomIconTone() {
        if (!__jinHost.panelMode) {
            return;
        }
        int tint = __jinHost.pageOnWallpaper()
                ? Ui.wallpaperFgSecondary(__jinHost.wallpaperBitmap, 100)
                : Ui.color(__jinHost, R.color.text_secondary);
        __jinHost.tintHeaderIcon(R.id.panel_search, tint);
        __jinHost.tintHeaderIcon(R.id.layout, tint);
    }

    android.graphics.drawable.Drawable frostedFabPlate(View v, boolean circle) {
        if (v == null || v.getWidth() <= 0 || v.getHeight() <= 0) {
            return null;
        }
        android.graphics.drawable.GradientDrawable edge =
                new android.graphics.drawable.GradientDrawable();
        edge.setShape(circle ? android.graphics.drawable.GradientDrawable.OVAL
                : android.graphics.drawable.GradientDrawable.RECTANGLE);
        if (!circle) {
            edge.setCornerRadius(Ui.dp(__jinHost, 26));
        }
        edge.setColor(0x00000000);
        edge.setStroke(Math.max(1, Math.round(
                        __jinHost.getResources().getDisplayMetrics().density)),
                Ui.panelEdgeStroke(__jinHost));
        return edge;
    }

    void applyFullBottomIconTone() {
        if (__jinHost.panelMode || __jinHost.fullStyle() == 0) {
            return;
        }
        int tint;
        if (Skin.get(__jinHost) == Skin.GOAT) {
            // 羊年皮肤底栏左右图标统一用暖棕色。
            tint = Skin.night(__jinHost) ? 0xFFD8B79A : 0xFF9A6A4F;
        } else {
            tint = __jinHost.pageOnWallpaper()
                    ? Ui.wallpaperFgSecondary(__jinHost.wallpaperBitmap, 100)
                    : Ui.color(__jinHost, R.color.text_secondary);
        }
        __jinHost.tintHeaderIcon(R.id.full_bottom_search, tint);
        __jinHost.tintHeaderIcon(R.id.full_bottom_layout, tint);
    }

    int searchPct() {
        if (Skin.classic(__jinHost)) {
            int transparency = __jinHost.prefs().getInt(
                    __jinHost.KEY_CLASSIC_SEARCH_ALPHA, 80);
            return 100 - Math.max(0, Math.min(100, transparency));
        }
        int def = __jinHost.panelMode ? __jinHost.SURFACE_SOLID : 20;
        return Math.max(0, Math.min(100,
                __jinHost.prefs().getInt(__jinHost.lk(__jinHost.KEY_SEARCH_SURFACE), def)));
    }

    void putSearchTransparency(int transparencyPct) {
        int t = Math.max(0, Math.min(100, transparencyPct));
        if (Skin.classic(__jinHost)) {
            __jinHost.prefs().edit().putInt(__jinHost.KEY_CLASSIC_SEARCH_ALPHA, t).apply();
        } else {
            __jinHost.prefs().edit().putInt(
                    __jinHost.lk(__jinHost.KEY_SEARCH_SURFACE), 100 - t).apply();
        }
    }

    static int scaleAlpha(int color, int pct) {
        int a = Math.round(android.graphics.Color.alpha(color) * pct / 100f);
        return android.graphics.Color.argb(a,
                android.graphics.Color.red(color),
                android.graphics.Color.green(color),
                android.graphics.Color.blue(color));
    }
    int pageDividerColor() {
        return __jinHost.pageOnWallpaper()
                ? Ui.wallpaperDivider(__jinHost.wallpaperBitmap, 100)
                : Ui.color(__jinHost, R.color.divider_bar);
    }

    String shortPack(String pkg) {
        String p = pkg == null ? "" : pkg.trim();
        return p.length() > 20 ? p.substring(0, 20) + "…" : p;
    }

    String packLabel(String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) {
            return "未设置";
        }
        try {
            android.content.pm.PackageManager pm = __jinHost.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable t) {
            return pkg;
        }
    }

    String iconStyleEntryText() {
        return "· 冻结图标样式：" + FreezeListActivity.ICON_STYLE_NAMES[iconStyleIndex()];
    }

    int iconStyleIndex() {
        for (int i = 0; i < FreezeListActivity.ICON_STYLE_VALUES.length; i++) {
            if (FreezeListActivity.ICON_STYLE_VALUES[i] == __jinHost.iconStyle) {
                return i;
            }
        }
        return 0;
    }

    int okValueColor(String text, Integer color) {
        if (text != null) {
            String t = text.trim();
            if (t.startsWith("已开启") || t.startsWith("已选") || t.equals("开启")) {
                return Ui.color(__jinHost, R.color.blue);
            }
            if (t.startsWith("未开启") || t.startsWith("已关闭") || t.equals("关闭")) {
                return Ui.color(__jinHost, R.color.text_secondary);
            }
        }
        return color == null ? Ui.color(__jinHost, R.color.text_secondary) : color;
    }

    void setStatusDotColor(View dot, int color) {
        if (dot == null) {
            return;
        }
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        dot.setBackground(g);
    }

    String keepIconEntryText() {
        return "· 当前方式：" + (__jinHost.keepLauncherIcon ? "暂停" : "冻结");
    }

    void setRecentIconChromeAlpha(FreezeListActivity.Cell cell, float alpha) {
        if (cell == null) {
            return;
        }
        if (cell.nameRow != null) {
            cell.nameRow.setAlpha(alpha);
        }
        if (cell.badge != null) {
            cell.badge.setAlpha(alpha);
        }
        if (cell.hiddenBadge != null) {
            cell.hiddenBadge.setAlpha(alpha);
        }
        if (cell.whiteBadge != null) {
            cell.whiteBadge.setAlpha(alpha);
        }
    }

    void requestKeepIconOff() {
        if (FreezeListActivity.working) {
            __jinHost.toast("正在执行其他操作，请稍后再试");
            return;
        }
        unifyIconMode(false);
    }

    void unifyIconMode(boolean pause) {
        for (String key : com.jin.freeze.core.FreezeStyle.all(__jinHost).keySet()) {
            com.jin.freeze.core.FreezeStyle.set(__jinHost, key,
                    pause ? com.jin.freeze.core.FreezeStyle.PAUSE
                            : com.jin.freeze.core.FreezeStyle.FREEZE);
        }
        __jinHost.applyKeepLauncherIcon(pause);
    }

    void showIconPackPicker() {
        __jinHost.settingsSubKey = "icon_pack";
        List<String[]> packs = AppIconCache.listIconPacks(__jinHost);
        if (packs.isEmpty()) {
            __jinHost.autoOpt705_1();
            return;
        }
        List<String> names = new java.util.ArrayList<>();
        List<String> pkgs = new java.util.ArrayList<>();
        names.add("跟随系统");
        pkgs.add("");
        for (String[] p : packs) {
            names.add(p[1] + "（" + p[0] + "）");
            pkgs.add(p[0]);
        }
        String cur = AppIconCache.getIconPackOverride(__jinHost);
        int checked = 0;
        for (int i = 1; i < pkgs.size(); i++) {
            if (pkgs.get(i).equals(cur)) {
                checked = i;
                break;
            }
        }
        __jinHost.autoOpt661_3(checked, names, pkgs);
    }

    int computedIconPx() {
        int cell = __jinHost.computedCellPx();
        int icon = __jinHost.iconManual ? Ui.dp(__jinHost, __jinHost.iconDp)
                : Ui.dp(__jinHost, 52) * FreezeListActivity.COLUMNS
                        / Math.max(2, __jinHost.gridColumns);
        int min = Ui.dp(__jinHost, 28);
        int max = Math.max(min, cell - Ui.dp(__jinHost, 10));
        return Math.max(min, Math.min(max, icon));
    }

    int[] iconBadgeGeometry() {
        int iconPx = computedIconPx();
        int artInset = Math.round(iconPx * 0.06f);
        int artCorner = Math.round(iconPx * 0.235f);
        int size = Math.min(Ui.dp(__jinHost, 18), Math.round(iconPx * 0.42f));
        int r = Math.round(size * 5 / 12f);
        int center = artCorner - (int) Math.floor((artCorner - r) / 1.414f);
        int inset = artInset + center - size / 2;
        return new int[]{size, inset};
    }

    int currentIconDp() {
        return Math.round(computedIconPx()
                / __jinHost.getResources().getDisplayMetrics().density);
    }

    void ensureGrayIcons() {
        if (__jinHost.grayIconChecked || !__jinHost.keepLauncherIcon
                || FreezeListActivity.working
                || com.jin.freeze.core.FreezeListStore.isMigrateMuted(__jinHost)) {
            return;
        }
        if (__jinHost.items.isEmpty() && __jinHost.grayIconTries < 3) {
            __jinHost.grayIconTries++;
            __jinHost.main.postDelayed(__jinHost::ensureGrayIcons, 1500);
            return;
        }
        __jinHost.grayIconChecked = true;
        java.util.Set<String> freezeOnly =
                com.jin.freeze.core.FreezeListStore.freezeOnlyKeys(__jinHost);
        for (FreezeListActivity.Item it : __jinHost.items) {
            if (it.userId != 0 || !it.frozen || it.suspended || it.hidden) {
                continue;
            }
            // 系统限制只能冻结的应用：进列表自动检测直接跳过，不尝试转换、不弹窗。
            if (freezeOnly.contains(FreezeListActivity.packagePart(it.pkg))) {
                continue;
            }
            __jinHost.migrateFrozenToSuspendAuto();
            return;
        }
    }

    static int lerpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int inv = Math.round((1f - t) * 256);
        int k = Math.round(t * 256);
        return android.graphics.Color.argb(
                (android.graphics.Color.alpha(a) * inv + android.graphics.Color.alpha(b) * k) >> 8,
                (android.graphics.Color.red(a) * inv + android.graphics.Color.red(b) * k) >> 8,
                (android.graphics.Color.green(a) * inv + android.graphics.Color.green(b) * k) >> 8,
                (android.graphics.Color.blue(a) * inv + android.graphics.Color.blue(b) * k) >> 8);
    }

    void applyDockBallSurfaceAlpha() {
        int alpha = Math.round(255f * __jinHost.dockBallSurfacePct() / 100f);
        if (__jinHost.dockToggle != null) {
            android.graphics.drawable.Drawable toggleBg = __jinHost.dockToggle.getBackground();
            if (toggleBg != null) {
                toggleBg.mutate().setAlpha(alpha);
            }
        }
        if (__jinHost.dockShell != null) {
            android.graphics.drawable.Drawable shellBg = __jinHost.dockShell.getBackground();
            if (shellBg != null) {
                shellBg.mutate().setAlpha(alpha);
            }
        }
    }

    void refreshDockAlphaRowVisibility() {
        boolean show = __jinHost.showUnfrozenRecents;
        if (__jinHost.dockAlphaLabelView != null) {
            __jinHost.dockAlphaLabelView.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
        }
        if (__jinHost.dockAlphaBarView != null) {
            __jinHost.dockAlphaBarView.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
        }
    }

    android.view.View[] buildDockAlphaOpacityRow() {
        android.widget.TextView dockAlphaLabel = __jinHost.createSecondaryTextLabel();
        final android.widget.SeekBar dockAlphaBar = new android.widget.SeekBar(__jinHost);
        __jinHost.attachSliderPreview(dockAlphaBar);
        dockAlphaBar.setMax(100);
        int dockAlphaStart = 100 - __jinHost.dockBallSurfacePct();
        dockAlphaBar.setProgress(dockAlphaStart);
        dockAlphaLabel.setText("悬浮最近按钮透明度：" + dockAlphaStart + "%");
        dockAlphaBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                __jinHost.prefs().edit().putInt(FreezeListActivity.KEY_DOCK_BALL_SURFACE,
                        100 - p).apply();
                dockAlphaLabel.setText("悬浮最近按钮透明度：" + p + "%");
                __jinHost.applyDockBallSurfaceAlpha();
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar sb) {
            }
        });
        __jinHost.dockAlphaLabelView = dockAlphaLabel;
        __jinHost.dockAlphaBarView = dockAlphaBar;
        return new android.view.View[]{dockAlphaLabel, dockAlphaBar};
    }

    int applyCellIconStyle(FreezeListActivity.Cell cell, FreezeListActivity.Item it) {
        // 冻结图标样式：0=全彩（名称左侧补雪花），1..8=按方向灰化半边
        int splitStyle = it.frozen ? __jinHost.iconStyle : 0;
        cell.icon.clearColorFilter();
        // 列表图标透明度：0 不透明，100 全透明
        cell.icon.setAlpha(__jinHost.iconAlpha <= 0 ? 1f : (100 - __jinHost.iconAlpha) / 100f);
        if (cell.icon instanceof HalfGrayImageView) {
            ((HalfGrayImageView) cell.icon).setSplitStyle(splitStyle);
        }
        return splitStyle;
    }

    void bindCellStateIcon(FreezeListActivity.Cell cell, FreezeListActivity.Item it, int splitStyle) {
        if (cell.snow != null) {
            boolean paused = it.suspended;
            boolean sysOff = it.sysOff;
            boolean showRow = sysOff || paused || (it.frozen && !it.suspended);
            cell.snow.setImageResource(sysOff ? R.drawable.ic_no_disable_badge
                    : paused ? R.drawable.ic_state_pause : R.drawable.ic_state_freeze);
            cell.snow.setVisibility(showRow ? android.view.View.VISIBLE : android.view.View.GONE);
        }
    }

    void loadPendingIconsAsync() {
        final java.util.List<FreezeListActivity.Item> pending = new java.util.ArrayList<>();
        for (FreezeListActivity.Item it : __jinHost.items) {
            if (it.icon == null) {
                pending.add(it);
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        final java.util.concurrent.atomic.AtomicInteger left =
                new java.util.concurrent.atomic.AtomicInteger(pending.size());
        final android.content.pm.PackageManager pm = __jinHost.getPackageManager();
        for (final FreezeListActivity.Item it : pending) {
            if (!__jinHost.iconLoadingPkgs.add(it.pkg)) {
                left.decrementAndGet();
                continue;
            }
            AppIconCache.EXEC.execute(() -> {
                android.graphics.drawable.Drawable icon = null;
                try {
                    String name = FreezeListActivity.packagePart(it.pkg);
                    android.content.pm.ApplicationInfo info = pm.getApplicationInfo(name,
                            android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    icon = AppIconCache.load(__jinHost, name, info);
                } catch (Exception ignored) {
                }
                final android.graphics.drawable.Drawable loaded = icon;
                __jinHost.main.post(() -> {
                    __jinHost.iconLoadingPkgs.remove(it.pkg);
                    if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                        return;
                    }
                    it.icon = loaded;
                    __jinHost.bindIconToBoundCell(it);
                    if (left.decrementAndGet() == 0) {
                        __jinHost.render();
                    }
                });
            });
        }
    }

    void bindIconToBoundCell(FreezeListActivity.Item it) {
        if (__jinHost.grid == null || __jinHost.gridAdapter == null
                || it == null || it.icon == null) {
            return;
        }
        for (int i = 0; i < __jinHost.grid.getChildCount(); i++) {
            androidx.recyclerview.widget.RecyclerView.ViewHolder vh =
                    __jinHost.grid.getChildViewHolder(__jinHost.grid.getChildAt(i));
            if (!(vh instanceof FreezeListActivity.GridAdapter.VH)) {
                continue;
            }
            FreezeListActivity.Cell cell = ((FreezeListActivity.GridAdapter.VH) vh).cell;
            if (cell != null && cell.item == it) {
                cell.icon.setImageDrawable(it.icon);
                break;
            }
        }
    }

    FreezeListActivity.CellIconParts buildCellIconBox(int iconPx) {
        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(__jinHost);
        android.widget.LinearLayout.LayoutParams ibLp =
                new android.widget.LinearLayout.LayoutParams(iconPx, iconPx);
        iconBox.setLayoutParams(ibLp);
        HalfGrayImageView icon = new HalfGrayImageView(__jinHost);
        Object[] __autoOut_autoOpt737_1 = new Object[3];
        autoOpt737_1(icon, iconBox, iconPx, __autoOut_autoOpt737_1);
        android.widget.TextView badge = (android.widget.TextView) __autoOut_autoOpt737_1[0];
        android.widget.ImageView hiddenBadge =
                (android.widget.ImageView) __autoOut_autoOpt737_1[1];
        android.widget.ImageView whiteBadge =
                (android.widget.ImageView) __autoOut_autoOpt737_1[2];
        FreezeListActivity.CellIconParts parts = new FreezeListActivity.CellIconParts();
        parts.iconBox = iconBox;
        parts.icon = icon;
        parts.badge = badge;
        parts.hiddenBadge = hiddenBadge;
        parts.whiteBadge = whiteBadge;
        return parts;
    }

    void autoOpt737_1(final HalfGrayImageView icon, final android.widget.FrameLayout iconBox,
            final int iconPx, final Object[] __autoOut_autoOpt737_1) {
        icon.setGrayFilter(FreezeListActivity.GRAY_SOFT);
        iconBox.addView(icon, new android.widget.FrameLayout.LayoutParams(iconPx, iconPx));
        int radius = Math.max(Ui.dp(__jinHost, 6), (int) (iconPx * 0.18f));
        android.graphics.drawable.GradientDrawable round =
                new android.graphics.drawable.GradientDrawable();
        round.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(radius);
        icon.setBackground(round);
        icon.setClipToOutline(true);

        android.widget.TextView badge = addRemoveBadge(iconBox);
        android.widget.ImageView hiddenBadge =
                addCornerBadge(iconBox, R.drawable.ic_hidden_badge, false);
        android.widget.ImageView whiteBadge =
                addCornerBadge(iconBox, R.drawable.ic_whitelist_badge, true);
        __autoOut_autoOpt737_1[0] = badge;
        __autoOut_autoOpt737_1[1] = hiddenBadge;
        __autoOut_autoOpt737_1[2] = whiteBadge;
    }

    android.widget.TextView addRemoveBadge(android.widget.FrameLayout iconBox) {
        android.widget.TextView badge = new android.widget.TextView(__jinHost);
        badge.setText("−");
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(13);
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setBackgroundResource(R.drawable.bg_remove_badge);
        android.widget.FrameLayout.LayoutParams bLp =
                new android.widget.FrameLayout.LayoutParams(
                        Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 18));
        bLp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
        badge.setLayoutParams(bLp);
        iconBox.addView(badge);
        return badge;
    }

    android.widget.ImageView addCornerBadge(android.widget.FrameLayout iconBox,
            int resId, boolean atStart) {
        android.widget.ImageView badge = new android.widget.ImageView(__jinHost);
        badge.setImageResource(resId);
        android.widget.FrameLayout.LayoutParams lp =
                new android.widget.FrameLayout.LayoutParams(
                        Ui.dp(__jinHost, 14), Ui.dp(__jinHost, 14));
        lp.gravity = android.view.Gravity.BOTTOM
                | (atStart ? android.view.Gravity.START : android.view.Gravity.END);
        lp.bottomMargin = Ui.dp(__jinHost, 1);
        if (atStart) {
            lp.leftMargin = Ui.dp(__jinHost, 1);
        } else {
            lp.rightMargin = Ui.dp(__jinHost, 1);
        }
        badge.setLayoutParams(lp);
        badge.setVisibility(android.view.View.GONE);
        iconBox.addView(badge);
        return badge;
    }

    android.graphics.drawable.Drawable liquidGlassBg(boolean panel) {
        float panelRadius = panel ? __jinHost.panelRadiusPx() : Ui.dp(__jinHost, 16);
        if (Skin.liquidGlass(__jinHost)) {
            return Ui.liquidGlassLayerBg(__jinHost, Skin.night(__jinHost), panelRadius);
        }
        boolean night = Skin.night(__jinHost);
        float radius = panelRadius;
        if (Skin.get(__jinHost) == Skin.GOAT) {
            return new GoatPanelDrawable(__jinHost, night, radius, panel);
        }
        if (Skin.treasure(__jinHost)) {
            Object[] __autoOut_autoOpt696_0 = new Object[2];
            autoOpt696_0(night, radius, __autoOut_autoOpt696_0);
            android.graphics.drawable.GradientDrawable g =
                    (android.graphics.drawable.GradientDrawable)
                            __autoOut_autoOpt696_0[0];
            float r = ((Float) __autoOut_autoOpt696_0[1]).floatValue();
            g.setCornerRadii(panel
                    ? new float[]{r, r, r, r, 0, 0, 0, 0}
                    : new float[]{r, r, r, r, r, r, r, r});
            return g;
        }
        android.graphics.drawable.Drawable layer =
                Ui.liquidLayerBg(__jinHost, night,
                        Ui.liquidGlassPct(__jinHost, night), radius);
        autoOpt659_4(layer, panel, radius);
        return layer;
    }

    void autoOpt696_0(final boolean night, final float radius,
            final Object[] __autoOut_autoOpt696_0) {
        int skin = Skin.get(__jinHost);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        int top = GlassPalettes.bgTop(skin, night);
        int bottom = GlassPalettes.bgBottom(skin, night);
        if (top == bottom) {
            g.setColor(top);
        } else {
            g.setColors(new int[]{top, bottom});
            g.setOrientation(android.graphics.drawable.GradientDrawable
                    .Orientation.TOP_BOTTOM);
        }
        float r = radius;
        __autoOut_autoOpt696_0[0] = g;
        __autoOut_autoOpt696_0[1] = r;
    }

    void autoOpt659_4(final android.graphics.drawable.Drawable layer,
            final boolean panel, final float radius) {
        if (panel && layer instanceof android.graphics.drawable.LayerDrawable) {
            android.graphics.drawable.LayerDrawable ld =
                    (android.graphics.drawable.LayerDrawable) layer;
            float r = radius;
            float[] radii = new float[]{r, r, r, r, 0, 0, 0, 0};
            for (int i = 0; i < ld.getNumberOfLayers(); i++) {
                android.graphics.drawable.Drawable d = ld.getDrawable(i);
                if (d instanceof android.graphics.drawable.GradientDrawable) {
                    ((android.graphics.drawable.GradientDrawable) d).setCornerRadii(radii);
                }
            }
        }
    }

    void refreshLauncherIcons() {
        if (__jinHost.panelMode) {
            return;
        }
        String pkg = launcherPackage();
        if (pkg == null) {
            return;
        }
        com.jin.freeze.core.PrivShell.exec("am force-stop " + pkg, 15);
    }

    private String launcherPackage() {
        try {
            android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = __jinHost.getPackageManager()
                    .resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            String pkg = ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
            if (pkg == null || pkg.isEmpty() || pkg.equals(__jinHost.getPackageName())) {
                return null;
            }
            return pkg;
        } catch (Throwable ignored) {
            return null;
        }
    }

    void openKeepIconWithHint() {
        if (com.jin.freeze.core.AuthMode.DHIZUKU.equals(
                com.jin.freeze.core.AuthMode.get(__jinHost))) {
            __jinHost.toast("Dhizuku 通道没有冻结，不支持执行方式");
            return;
        }
        showKeepIconChoiceDialog();
    }

    void showKeepIconChoiceDialog() {
        boolean dhizukuCh = com.jin.freeze.core.dhizuku.DhizukuGate.only(__jinHost)
                || com.jin.freeze.core.AuthMode.DHIZUKU.equals(
                        com.jin.freeze.core.AuthMode.get(__jinHost));
        if (dhizukuCh) {
            __jinHost.compactOnboardingCard("选择执行方式",
                    "暂停：暂停时，桌面图标保留并置灰，可在桌面点击后左下角继续打开。",
                    new String[]{"暂停"},
                    new Runnable[]{
                            () -> unifyIconMode(true)
                    },
                    () -> {
                    });
            return;
        }
        __jinHost.compactOnboardingCard("选择执行方式",
                "冻结：冻结时，桌面图标消失，仍可在列表打开，打开时桌面显示图标；\n"
                        + "暂停：暂停时，桌面图标保留并置灰，可在桌面点击后左下角继续打开。",
                new String[]{"冻结", "暂停"},
                new Runnable[]{
                        () -> requestKeepIconOff(),
                        () -> unifyIconMode(true)
                },
                () -> {
                });
    }

    android.widget.LinearLayout buildKeepIconEntry(boolean execDhizuku) {
        android.widget.LinearLayout row = __jinHost.okRow(R.drawable.ic_exec_mode, "当前方式", null,
                FreezeListActivity.okValue(execDhizuku ? "暂停" : __jinHost.keepIconEntryText()), null,
                execDhizuku ? v -> __jinHost.toast("Dhizuku 只有暂停")
                        : v -> openKeepIconWithHint());
        __jinHost.okRowSmallTitle(row);
        __jinHost.okRowSpacing98Arrow(row);
        if (execDhizuku) {
            __jinHost.okKeepArrowSlot(row);
        } else {
            __jinHost.okKeepArrow(row);
        }
        return row;
    }

    void showIconModeForNormal(Runnable after) {
        boolean dhizukuCh = com.jin.freeze.core.dhizuku.DhizukuGate.only(__jinHost)
                || com.jin.freeze.core.AuthMode.DHIZUKU.equals(
                        com.jin.freeze.core.AuthMode.get(__jinHost));
        if (dhizukuCh) {
            __jinHost.compactOnboardingCard("选择执行方式",
                    "先把名单内应用统一转成暂停方式：\n"
                            + "· 暂停 = 图标保留并置灰，可在桌面点击后左下角继续打开。\n"
                            + "选完立即把名单内应用全部转成该模式。",
                    new String[]{"暂停", "取消"},
                    new Runnable[]{
                            () -> __jinHost.switchToNormal(true, after),
                            null
                    },
                    () -> {
                    });
            return;
        }
        __jinHost.compactOnboardingCard("选择执行方式",
                "先定一个统一的执行方式，把名单内应用一次性转过去（之后仍可逐个互转）：\n"
                        + "· 暂停 = 图标保留并置灰，可在桌面点击后左下角继续打开；\n"
                        + "· 冻结 = 图标从桌面消失，仍在冻结列表打开。\n"
                        + "选完立即把名单内应用全部转成该模式。",
                new String[]{"暂停", "冻结", "取消"},
                new Runnable[]{
                        () -> __jinHost.switchToNormal(true, after),
                        () -> __jinHost.switchToNormal(false, after),
                        null
                },
                () -> {
                });
    }

    void showIconModeOnboardingCard() {
        __jinHost.modeOnboardingShown = true;
        FreezeListActivity.modeOnboardingUiStep = 2;
        boolean dhizukuCh = com.jin.freeze.core.dhizuku.DhizukuGate.only(__jinHost)
                || com.jin.freeze.core.AuthMode.DHIZUKU.equals(
                        com.jin.freeze.core.AuthMode.get(__jinHost));
        Object[] out = new Object[1];
        autoOpt706_4(dhizukuCh, out);
        android.app.AlertDialog d = (android.app.AlertDialog) out[0];
        lockModeOnboardingCard(d);
    }

    void lockModeOnboardingCard(android.app.AlertDialog d) {
        __jinHost.modeOnboardingDialog = d;
        __jinHost.onboardingHidesEmpty = true;
        if (__jinHost.emptyState != null
                && __jinHost.emptyState.getVisibility() == View.VISIBLE) {
            __jinHost.onboardingEmptyWanted = true;
            __jinHost.emptyState.setVisibility(View.INVISIBLE);
        }
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);
        android.view.Window dw = d.getWindow();
        autoOpt738_3(d, dw);
    }

    void autoOpt706_4(final boolean dhizukuCh, final Object[] out) {
        android.app.AlertDialog d;
        if (dhizukuCh) {
            d = __jinHost.compactOnboardingCard("选择执行方式",
                    "暂停：暂停时，桌面图标保留并置灰；\n"
                            + "可在「设置 - 特殊功能 - 执行模式」切换",
                    new String[]{"暂停"},
                    new Runnable[]{
                            () -> {
                                __jinHost.clearModeOnboardingCard();
                                __jinHost.commitKeepLauncherIcon(true);
                                __jinHost.enterWelcomeOnboarding();
                            }
                    });
        } else {
            d = __jinHost.compactOnboardingCard("选择执行方式",
                    "冻结：冻结时，桌面图标消失；\n"
                            + "暂停：暂停时，桌面图标保留并置灰；\n"
                            + "可在「设置 - 特殊功能 - 执行模式」切换",
                    new String[]{"冻结", "暂停"},
                    new Runnable[]{
                            () -> {
                                __jinHost.clearModeOnboardingCard();
                                __jinHost.commitKeepLauncherIcon(false);
                                __jinHost.enterWelcomeOnboarding();
                            },
                            () -> {
                                __jinHost.clearModeOnboardingCard();
                                __jinHost.commitKeepLauncherIcon(true);
                                __jinHost.enterWelcomeOnboarding();
                            }
                    });
        }
        out[0] = d;
    }

    void autoOpt738_3(final android.app.AlertDialog d, final android.view.Window dw) {
        if (dw != null) {
            __jinHost.dimDialogLikeSheet(d);
            dw.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            View decor = dw.getDecorView();
            View content = decor == null ? null : decor.findViewById(android.R.id.content);
            if (content instanceof android.view.ViewGroup
                    && ((android.view.ViewGroup) content).getChildCount() > 0) {
                View panel = ((android.view.ViewGroup) content).getChildAt(0);
                View card = decor.findViewWithTag("compact_card");
                if (panel != null && panel != card) {
                    panel.setBackground(null);
                }
            }
        }
    }
}