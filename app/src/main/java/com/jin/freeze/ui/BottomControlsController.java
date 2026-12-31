package com.jin.freeze.ui;

import android.view.View;
import android.view.ViewGroup;

import com.jin.freeze.R;

import java.util.Set;

/**
 * 底部按钮、悬浮最近按钮与空态等界面控件的独立维护入口。
 */
final class BottomControlsController {
    private final FreezeListActivity __jinHost;

    BottomControlsController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }

    boolean inFullBottomBar(float rawX, float rawY) {
        return !__jinHost.panelMode && __jinHost.bottomBarTopPx() >= 0
                && rawY >= __jinHost.bottomBarTopPx()
                && __jinHost.inGridArea(rawX, rawY);
    }

    android.graphics.drawable.Drawable selectedBackground() {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(0x1F4E7CF6);
        g.setCornerRadius(Ui.dp(__jinHost, 14));
        g.setStroke(Math.max(1, Ui.dp(__jinHost, 2)), Ui.color(__jinHost, R.color.blue));
        return g;
    }

    static String multiButtonLabel(int multi, Set<String> checked, int sourceSize) {
        if (multi == 0) {
            return "多选";
        }
        if (checked.isEmpty()) {
            return "全选";
        }
        if (checked.size() >= sourceSize) {
            return "全不选";
        }
        return "反选";
    }

    int bottomBarTopOnScreen() {
        View anchor = __jinHost.findViewById(__jinHost.panelMode
                ? R.id.panel_bottom_bar : R.id.fab_group);
        if (anchor == null || anchor.getHeight() <= 0) {
            return -1;
        }
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        return loc[1];
    }

    int fabInsetPx() {
        return Ui.dp(__jinHost, 8);
    }

    int fabCenterX() {
        View parent = (View) __jinHost.fabGroup.getParent();
        return Math.max(fabInsetPx(), (parent.getWidth() - __jinHost.fabGroup.getWidth()) / 2);
    }

    int fabMaxX() {
        View parent = (View) __jinHost.fabGroup.getParent();
        return Math.max(fabInsetPx(),
                parent.getWidth() - __jinHost.fabGroup.getWidth() - fabInsetPx());
    }

    int fabMaxLiftPx() {
        View parent = (View) __jinHost.fabGroup.getParent();
        int top = (__jinHost.scrollView == null ? 0 : __jinHost.scrollView.getTop()) + fabInsetPx();
        // 半屏 parent 现在铺到屏幕底，底部安全区 panelNavBottomInsetPx 要扣掉，
        // 可上抬范围与改造前（content 底部让出导航栏时）保持一致。
        int nav = __jinHost.panelMode ? __jinHost.panelNavBottomInsetPx : 0;
        int bottom = parent.getHeight() - nav - fabInsetPx() - __jinHost.fabGroup.getHeight();
        return Math.max(0, bottom - top);
    }

    int bottomBarTopPx() {
        int[] loc = new int[2];
        if (__jinHost.panelMode) {
            View bar = __jinHost.findViewById(R.id.panel_bottom_bar);
            if (bar != null && bar.getHeight() > 0) {
                bar.getLocationOnScreen(loc);
                return loc[1];
            }
            return -1;
        }
        View fullBar = __jinHost.findViewById(R.id.full_bottom_bar);
        if (fullBar != null && fullBar.getVisibility() == View.VISIBLE
                && fullBar.getHeight() > 0) {
            fullBar.getLocationOnScreen(loc);
            return loc[1];
        }
        if (__jinHost.grid != null && __jinHost.grid.getHeight() > 0) {
            __jinHost.grid.getLocationOnScreen(loc);
            return loc[1] + __jinHost.grid.getHeight() - Ui.dp(__jinHost, 54);
        }
        return -1;
    }

    boolean inListViewArea(float rawX, float rawY) {
        if (__jinHost.scrollView == null
                || __jinHost.scrollView.getVisibility() != View.VISIBLE) {
            return false;
        }
        int[] loc = new int[2];
        __jinHost.scrollView.getLocationOnScreen(loc);
        if (rawX < loc[0] || rawX > loc[0] + __jinHost.scrollView.getWidth()
                || rawY < loc[1] || rawY > loc[1] + __jinHost.scrollView.getHeight()) {
            return false;
        }
        return !inView(__jinHost.fabGroup, rawX, rawY)
                && !inView(__jinHost.unfreezeFab, rawX, rawY);
    }

    boolean inView(View v, float rawX, float rawY) {
        if (v == null || v.getVisibility() != View.VISIBLE) {
            return false;
        }
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        return rawX >= loc[0] && rawX <= loc[0] + v.getWidth()
                && rawY >= loc[1] && rawY <= loc[1] + v.getHeight();
    }

    void applyFabSize() {
        if (__jinHost.fabGroup == null) {
            return;
        }
        View btn = __jinHost.findViewById(R.id.btn_freeze);
        int px = Ui.dp(__jinHost, __jinHost.fabSizeDp);
        btn.setLayoutParams(new android.widget.LinearLayout.LayoutParams(px, px));
        int pad = Math.round(px * 0.2f);
        btn.setPadding(pad, pad, pad, pad);
        if (__jinHost.fabUsesGlass()) {
            __jinHost.applyFlowingFabBackdrop();
        }
    }

    void positionMoveDoneFab() {
        if (__jinHost.moveDoneFab == null || __jinHost.fabGroup == null
                || __jinHost.moveDoneFab.getVisibility() != View.VISIBLE
                || !(__jinHost.fabGroup.getParent() instanceof View)) {
            return;
        }
        View freeze = __jinHost.findViewById(R.id.btn_freeze);
        if (freeze == null) {
            return;
        }
        int w = freeze.getWidth() > 0 ? freeze.getWidth() : Ui.dp(__jinHost, 40);
        int h = freeze.getHeight() > 0 ? freeze.getHeight() : Ui.dp(__jinHost, 40);
        ViewGroup.LayoutParams lp = __jinHost.moveDoneFab.getLayoutParams();
        if (lp.width != w || lp.height != h) {
            lp.width = w;
            lp.height = h;
            __jinHost.moveDoneFab.setLayoutParams(lp);
        }
        int x = __jinHost.fabGroup.getLeft()
                + Math.round(__jinHost.fabGroup.getTranslationX())
                + freeze.getLeft() + Math.round(freeze.getTranslationX());
        int y = __jinHost.fabGroup.getTop()
                + Math.round(__jinHost.fabGroup.getTranslationY())
                + freeze.getTop() + Math.round(freeze.getTranslationY());
        __jinHost.moveDoneFab.setTranslationX(x);
        __jinHost.moveDoneFab.setTranslationY(y);
    }

    void setupUnfreezeFab() {
        __jinHost.unfreezeFab = __jinHost.findViewById(R.id.btn_unfreeze_fab);
        if (__jinHost.unfreezeFab == null) {
            return;
        }
        __jinHost.autoOpt669_0();
        __jinHost.unfreezeFab.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                __jinHost.scheduleFabCollapse();
            }
            return false;
        });
        if (__jinHost.freezeBtn != null) {
            __jinHost.autoOpt679_1();
        }
        __jinHost.autoOpt735_1();
    }

    void expandUnfreezeFab() {
        if (__jinHost.unfreezeFab == null || __jinHost.isFinishing()) {
            return;
        }
        __jinHost.fabExpanded = true;
        __jinHost.unfreezeFab.setAlpha(0f);
        __jinHost.unfreezeFab.setScaleX(0.7f);
        __jinHost.unfreezeFab.setScaleY(0.7f);
        __jinHost.unfreezeFab.setVisibility(View.VISIBLE);
        __jinHost.unfreezeFab.post(() -> {
            positionUnfreezeFab();
            __jinHost.applyFabBackdrop();
            __jinHost.unfreezeFab.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(140).start();
        });
        __jinHost.scheduleFabCollapse();
    }

    void collapseUnfreezeFab(boolean immediate) {
        __jinHost.fabHandler.removeCallbacks(__jinHost.fabCollapseRunnable);
        if (!__jinHost.fabExpanded || __jinHost.unfreezeFab == null
                || __jinHost.unfreezeFab.getVisibility() != View.VISIBLE) {
            return;
        }
        __jinHost.fabExpanded = false;
        __jinHost.unfreezeFab.animate().cancel();
        if (immediate) {
            __jinHost.unfreezeFab.setAlpha(1f);
            __jinHost.unfreezeFab.setScaleX(1f);
            __jinHost.unfreezeFab.setScaleY(1f);
            __jinHost.unfreezeFab.setVisibility(View.GONE);
            return;
        }
        __jinHost.unfreezeFab.animate().alpha(0f).scaleX(0.7f).scaleY(0.7f).setDuration(120)
                .withEndAction(() -> {
                    if (!__jinHost.fabExpanded) {
                        __jinHost.unfreezeFab.setVisibility(View.GONE);
                    }
                }).start();
    }

    void collapseUnfreezeFab() {
        collapseUnfreezeFab(false);
    }

    void positionUnfreezeFab() {
        if (__jinHost.unfreezeFab == null || __jinHost.fabGroup == null
                || !(__jinHost.fabGroup.getParent() instanceof View)) {
            return;
        }
        int uw = __jinHost.unfreezeFab.getWidth() > 0
                ? __jinHost.unfreezeFab.getWidth() : Ui.dp(__jinHost, 40);
        int uh = __jinHost.unfreezeFab.getHeight() > 0
                ? __jinHost.unfreezeFab.getHeight() : Ui.dp(__jinHost, 40);
        int x = __jinHost.fabGroup.getLeft()
                + Math.round(__jinHost.fabGroup.getTranslationX())
                + (__jinHost.fabGroup.getWidth() - uw) / 2;
        int y = __jinHost.fabGroup.getTop()
                + Math.round(__jinHost.fabGroup.getTranslationY())
                - uh - Ui.dp(__jinHost, 8);
        __jinHost.unfreezeFab.setTranslationX(x);
        __jinHost.unfreezeFab.setTranslationY(y);
    }

    void dismissFloatingLayersForPrivacy() {
        FreezeListActivity.settingsReopenPending = false;
        __jinHost.settingsHiddenForPanelPage = false;
        FreezeListActivity.quickPanelReopenPending = false;
        FreezeListActivity.infoDialogReopenKey = null;
        dismissDialogIfShowing(__jinHost.infoDialog);
        dismissDialogIfShowing(__jinHost.settingsDialog);
        dismissDialogIfShowing(__jinHost.quickPanelDialog);
    }

    static void dismissDialogIfShowing(android.app.Dialog d) {
        if (d == null) {
            return;
        }
        try {
            if (d.isShowing()) {
                d.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }

    int dockDefaultBottomMarginPx() {
        int fallback = Ui.dp(__jinHost, 58)
                + __jinHost.navBottomInsetPx;
        if (__jinHost.dockHost == null) {
            return fallback;
        }
        android.view.View parent = __jinHost.dockHost.getParent() instanceof android.view.View
                ? (android.view.View) __jinHost.dockHost.getParent() : null;
        int barTop = __jinHost.bottomBarTopPx();
        if (parent == null || barTop <= 0 || parent.getHeight() <= 0) {
            return fallback;
        }
        int[] loc = new int[2];
        parent.getLocationOnScreen(loc);
        int barTopRel = barTop - loc[1];
        if (barTopRel <= 0 || barTopRel >= parent.getHeight()) {
            return fallback;
        }
        int desired = parent.getHeight() - barTopRel + Ui.dp(__jinHost, 4);
        return desired > 0 ? desired : fallback;
    }

    void createDockScrollView() {
        __jinHost.dockScroll = new android.widget.HorizontalScrollView(__jinHost);
        __jinHost.dockScroll.setHorizontalScrollBarEnabled(false);
        __jinHost.dockScroll.setFillViewport(false);
        __jinHost.dockScroll.setOverScrollMode(android.view.View.OVER_SCROLL_NEVER);
        __jinHost.dockScroll.setClipToPadding(false);
        __jinHost.dockScroll.setPadding(Ui.dp(__jinHost, 10), 0, Ui.dp(__jinHost, 2), 0);
        __jinHost.dockRow = new android.widget.LinearLayout(__jinHost);
        __jinHost.dockRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        __jinHost.dockRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        __jinHost.dockScroll.addView(__jinHost.dockRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        __jinHost.dockScroll.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) {
                __jinHost.dockTouching = true;
                __jinHost.stopDockMarquee();
            } else if (a == android.view.MotionEvent.ACTION_UP
                    || a == android.view.MotionEvent.ACTION_CANCEL) {
                __jinHost.dockTouching = false;
                __jinHost.startDockMarquee(900);
            }
            return false;
        });
    }

    void stopDockMarquee() {
        if (__jinHost.dockHost != null) {
            __jinHost.dockHost.removeCallbacks(__jinHost.dockMarqueeTick);
        }
    }

    void startDockMarquee(long delay) {
        stopDockMarquee();
    }

    void revealEmptyState() {
        __jinHost.emptyPlaced = true;
        if (__jinHost.emptyShowPending) {
            __jinHost.emptyShowPending = false;
            if (__jinHost.emptyState != null) {
                __jinHost.emptyState.setVisibility(
                        __jinHost.onboardingHidesEmpty ? android.view.View.INVISIBLE
                                : android.view.View.VISIBLE);
            }
        }
    }

    void setEmptyStateShown(boolean show) {
        if (__jinHost.emptyState == null) {
            return;
        }
        if (show && __jinHost.onboardingHidesEmpty) {
            __jinHost.emptyShowPending = false;
            __jinHost.onboardingEmptyWanted = true;
            __jinHost.emptyState.setVisibility(android.view.View.INVISIBLE);
            return;
        }
        if (!show) {
            __jinHost.emptyShowPending = false;
            __jinHost.onboardingEmptyWanted = false;
            __jinHost.emptyState.setVisibility(android.view.View.GONE);
            return;
        }
        if (__jinHost.panelMode) {
            __jinHost.emptyState.setVisibility(android.view.View.VISIBLE);
        } else {
            if (__jinHost.emptyTyValidForConfig()) {
                __jinHost.emptyState.setTranslationY(FreezeListActivity.sEmptyTy);
                __jinHost.emptyState.setVisibility(android.view.View.VISIBLE);
                __jinHost.emptyPlaced = true;
                __jinHost.emptyShowPending = false;
                return;
            }
            __jinHost.emptyShowPending = true;
            __jinHost.emptyState.setVisibility(android.view.View.INVISIBLE);
            __jinHost.centerEmptyStateInList();
        }
    }

    void setupMoveDoneFab() {
        __jinHost.moveDoneFab = __jinHost.findViewById(R.id.btn_move_done);
        if (__jinHost.moveDoneFab == null) {
            return;
        }
        __jinHost.moveDoneFab.setOnClickListener(v -> {
            if (__jinHost.selectMode) {
                if (__jinHost.selectedPkgs.isEmpty()) {
                    __jinHost.toast("先点图标选择要操作的应用");
                } else {
                    __jinHost.showBatchSheet();
                }
                return;
            }
            if (__jinHost.editMode) {
                __jinHost.setEditMode(false);
            } else if (__jinHost.moveMode) {
                __jinHost.setMoveMode(false);
            } else if (__jinHost.panelMode && __jinHost.quickRemove) {
                __jinHost.setQuickRemove(false);
            }
        });
        __jinHost.updateFabDone();
    }

    void flyRecentIconToFreezeButton(FreezeListActivity.Cell cell) {
        if (cell == null || cell.icon == null || __jinHost.freezeBtn == null
                || !__jinHost.freezeBtn.isShown() || __jinHost.isFinishing()) {
            return;
        }
        android.view.ViewGroup content = __jinHost.findViewById(android.R.id.content);
        if (content == null) {
            return;
        }
        android.graphics.drawable.Drawable src = cell.icon.getDrawable();
        if (src == null) {
            return;
        }
        android.graphics.drawable.Drawable copy = src.getConstantState() == null
                ? src : src.getConstantState().newDrawable(__jinHost.getResources()).mutate();
        int size = Math.max(cell.icon.getWidth(), Ui.dp(__jinHost, 40));
        android.widget.ImageView flying = new android.widget.ImageView(__jinHost);
        flying.setImageDrawable(copy);
        Object[] __autoOut_autoOpt717_1 = new Object[4];
        autoOpt717_1(cell, content, flying, size, __autoOut_autoOpt717_1);
        float startX = ((Float) __autoOut_autoOpt717_1[0]).floatValue();
        float startY = ((Float) __autoOut_autoOpt717_1[1]).floatValue();
        float endX = ((Float) __autoOut_autoOpt717_1[2]).floatValue();
        float endY = ((Float) __autoOut_autoOpt717_1[3]).floatValue();
        flying.setX(startX);
        flying.setY(startY);
        autoOpt661_0(cell, content, endX, endY, flying);
        __jinHost.setRecentIconChromeAlpha(cell, 1f);
    }

    void autoOpt717_1(final FreezeListActivity.Cell cell, final android.view.ViewGroup content,
            final android.widget.ImageView flying, final int size,
            final Object[] __autoOut_autoOpt717_1) {
        flying.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        content.addView(flying, new android.widget.FrameLayout.LayoutParams(size, size));
        int[] iconLoc = new int[2];
        int[] parentLoc = new int[2];
        int[] targetLoc = new int[2];
        cell.icon.getLocationOnScreen(iconLoc);
        content.getLocationOnScreen(parentLoc);
        __jinHost.freezeBtn.getLocationOnScreen(targetLoc);
        float startX = iconLoc[0] - parentLoc[0];
        float startY = iconLoc[1] - parentLoc[1];
        float endX = targetLoc[0] - parentLoc[0]
                + (__jinHost.freezeBtn.getWidth() - size) / 2f;
        float endY = targetLoc[1] - parentLoc[1]
                + (__jinHost.freezeBtn.getHeight() - size) / 2f;
        __autoOut_autoOpt717_1[0] = startX;
        __autoOut_autoOpt717_1[1] = startY;
        __autoOut_autoOpt717_1[2] = endX;
        __autoOut_autoOpt717_1[3] = endY;
    }

    void autoOpt661_0(final FreezeListActivity.Cell cell,
            final android.view.ViewGroup content, final float endX, final float endY,
            final android.widget.ImageView flying) {
        flying.setElevation(Ui.dp(__jinHost, 16));
        flying.animate()
                .x(endX)
                .y(endY)
                .scaleX(0.28f)
                .scaleY(0.28f)
                .alpha(0f)
                .setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .withEndAction(() -> content.removeView(flying))
                .start();
        cell.root.animate().translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(120).start();
        cell.root.setElevation(0f);
        if (cell.nameRow != null) {
            cell.nameRow.animate().alpha(1f).setDuration(120).start();
        }
    }

    void applyFabPosition() {
        if (__jinHost.panelMode) {
            __jinHost.applyPanelFabPosition();
            return;
        }
        if (__jinHost.fabGroup == null || __jinHost.fabGroup.getWidth() == 0
                || !(__jinHost.fabGroup.getParent() instanceof android.view.View)) {
            return;
        }
        Object[] __autoOut_autoOpt706_0 = new Object[4];
        autoOpt706_0(__autoOut_autoOpt706_0);
        int x = ((Integer) __autoOut_autoOpt706_0[0]).intValue();
        int y = ((Integer) __autoOut_autoOpt706_0[1]).intValue();
        android.widget.FrameLayout.LayoutParams lp =
                (android.widget.FrameLayout.LayoutParams) __autoOut_autoOpt706_0[2];
        int gravity = ((Integer) __autoOut_autoOpt706_0[3]).intValue();
        if (__jinHost.fabAppliedX == x && __jinHost.fabAppliedY == y
                && lp.gravity == gravity && lp.leftMargin == x && lp.topMargin == y) {
            return;
        }
        autoOpt731_1(gravity, lp, x, y);
    }

    void autoOpt706_0(final Object[] __autoOut_autoOpt706_0) {
        android.view.View parent = (android.view.View) __jinHost.fabGroup.getParent();
        int inset = __jinHost.fabInsetPx();
        int x = __jinHost.fabCenterX() + Ui.dp(__jinHost, __jinHost.fabDx);
        x = Math.max(inset, Math.min(__jinHost.fabMaxX(), x));
        int topLimit = (__jinHost.scrollView == null ? 0
                : __jinHost.scrollView.getTop()) + inset;
        int bottomLimit = parent.getHeight() - __jinHost.fabGroup.getHeight()
                - __jinHost.navBottomInsetPx;
        int y = bottomLimit - Ui.dp(__jinHost, __jinHost.fabDy);
        y = Math.max(topLimit, Math.min(bottomLimit, y));
        android.widget.FrameLayout.LayoutParams lp =
                (android.widget.FrameLayout.LayoutParams)
                        __jinHost.fabGroup.getLayoutParams();
        int gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        __autoOut_autoOpt706_0[0] = x;
        __autoOut_autoOpt706_0[1] = y;
        __autoOut_autoOpt706_0[2] = lp;
        __autoOut_autoOpt706_0[3] = gravity;
    }

    void autoOpt731_1(final int gravity,
            final android.widget.FrameLayout.LayoutParams lp, final int x, final int y) {
        __jinHost.fabAppliedX = x;
        __jinHost.fabAppliedY = y;
        lp.gravity = gravity;
        lp.leftMargin = x;
        lp.topMargin = y;
        __jinHost.fabGroup.setLayoutParams(lp);
        __jinHost.fabGroup.post(__jinHost::positionUnfreezeFab);
        __jinHost.fabGroup.post(__jinHost::positionMoveDoneFab);
        __jinHost.fabGroup.post(__jinHost::applyFabBackdrop);
    }

    void bindSearchAndFreezeButton() {
        if (__jinHost.search != null) {
            __jinHost.search.addTextChangedListener(new android.text.TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a, int b, int c) {
                }

                @Override
                public void afterTextChanged(android.text.Editable s) {
                    if (__jinHost.anchorPending) {
                        __jinHost.clearScrollAnchor();
                    }
                    __jinHost.searchHandler.removeCallbacks(__jinHost.searchRunnable);
                    __jinHost.searchHandler.postDelayed(__jinHost.searchRunnable, 150);
                }
            });
        }
        autoOpt689_3();
    }

    void autoOpt689_3() {
        __jinHost.freezeBtn.setOnClickListener(v -> {
            if (FreezeListActivity.working) {
                return;
            }
            java.util.List<FreezeListActivity.Item> targets = __jinHost.batchTargets();
            if (targets.isEmpty() && !__jinHost.pkgs().isEmpty()) {
                java.util.Set<String> wanted = __jinHost.pkgs();
                __jinHost.items.clear();
                __jinHost.items.addAll(__jinHost.quickItems(wanted,
                        __jinHost.savedOrder(), __jinHost.customOrder()));
                __jinHost.rememberClonePackages();
                targets = __jinHost.batchTargets();
            }
            if (targets.isEmpty()) {
                FrozenTip.show(__jinHost, "冻结名单为空");
                return;
            }
            __jinHost.runBatch(true, targets, __jinHost.batchCurrentTabOnly);
        });
    }

    void applyPanelFabPosition() {
        if (__jinHost.fabGroup == null
                || !(__jinHost.fabGroup.getParent() instanceof android.view.View)) {
            return;
        }
        android.view.View parent = (android.view.View) __jinHost.fabGroup.getParent();
        int w = parent.getWidth();
        if (w > 0 && __jinHost.fabGroup.getWidth() > 0) {
            applyPanelFabPositionImmediate();
            return;
        }
        __jinHost.fabGroup.post(this::applyPanelFabPositionImmediate);
    }

    void applyPanelFabPositionImmediate() {
        if (__jinHost.fabGroup == null
                || !(__jinHost.fabGroup.getParent() instanceof android.view.View)) {
            return;
        }
        android.view.View parent = (android.view.View) __jinHost.fabGroup.getParent();
        int w = parent.getWidth();
        if (w <= 0 || __jinHost.fabGroup.getWidth() <= 0) {
            return;
        }
        int maxX = Math.max(0, (w - __jinHost.fabGroup.getWidth()) / 2 - Ui.dp(__jinHost, 8));
        int x = Math.max(-maxX, Math.min(maxX, Ui.dp(__jinHost, __jinHost.fabDx)));
        // 半屏页面已铺到屏幕底，按钮要从屏幕底整体抬起「小白条/导航栏高度 + 距底偏移」，
        // 视觉位置才和改造前（content 底部先让出导航栏再抬 fabDy）完全一致。
        int maxUp = __jinHost.fabMaxLiftPx();
        int lift = Math.min(maxUp + __jinHost.panelNavBottomInsetPx,
                __jinHost.panelNavBottomInsetPx + Ui.dp(__jinHost, __jinHost.fabDy));
        int y = -lift;
        __jinHost.fabGroup.setTranslationX(x);
        __jinHost.fabGroup.setTranslationY(y);
        __jinHost.positionUnfreezeFab();
        __jinHost.positionMoveDoneFab();
        __jinHost.applyFabBackdrop();
    }

    void centerEmptyStateInList() {
        if (__jinHost.emptyState == null) {
            return;
        }
        autoOpt665_1();
        if (__jinHost.panelMode || __jinHost.grid == null
                || !(__jinHost.grid.getParent() instanceof View)) {
            __jinHost.emptyState.setTranslationY(0);
            revealEmptyState();
            return;
        }
        View listBox = (View) __jinHost.grid.getParent();
        View root = (View) __jinHost.emptyState.getParent();
        if (root == null) {
            return;
        }
        int[] loc = new int[2];
        root.getLocationInWindow(loc);
        int rootTop = loc[1];
        int rootH = root.getHeight();
        if (rootH <= 0 || listBox.getHeight() <= 0) {
            __jinHost.emptyState.post(this::centerEmptyStateInList);
            return;
        }
        autoOpt705_3(listBox, loc, rootH, rootTop);
    }

    void autoOpt665_1() {
        if (!__jinHost.emptyCenterHooked && __jinHost.grid != null) {
            __jinHost.emptyCenterHooked = true;
            __jinHost.grid.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                if (__jinHost.emptyState != null && __jinHost.emptyShowPending) {
                    centerEmptyStateInList();
                }
            });
        }
    }

    void autoOpt705_3(final View listBox, final int[] loc, final int rootH, final int rootTop) {
        listBox.getLocationInWindow(loc);
        int top = loc[1] - rootTop;
        int bottom = top + listBox.getHeight() - Ui.dp(__jinHost, 54);
        int listCenter = (top + bottom) / 2 - Ui.dp(__jinHost, 20);
        float ty = listCenter - rootH / 2f;
        FreezeListActivity.sEmptyTy = ty;
        android.content.res.Configuration cfg = __jinHost.getResources().getConfiguration();
        FreezeListActivity.sEmptyOrientation = cfg.orientation;
        FreezeListActivity.sEmptyWidthDp = cfg.screenWidthDp;
        FreezeListActivity.sEmptyHeightDp = cfg.screenHeightDp;
        __jinHost.emptyState.setTranslationY(ty);
        revealEmptyState();
    }
}