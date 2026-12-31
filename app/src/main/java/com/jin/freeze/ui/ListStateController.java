package com.jin.freeze.ui;
import com.jin.freeze.core.shizuku.ShizukuGate;

import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.SwipeFreeze;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.jin.freeze.R;
import com.jin.freeze.ui.Ui;

import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;
import java.util.Set;

/**
 * 列表标签、搜索、多选与滚动恢复状态的独立维护入口。
 */
final class ListStateController {
    private final FreezeListActivity __jinHost;
    private boolean tabSettleAnimating;
    private boolean tabSettleSwitched;
    private int tabSettleDir;
    private long tabSettleSeq;
    /** 「平移」翻页效果：相邻分组预览页及其分组 id。 */
    private View tabPreview;
    private String tabPreviewId;

    ListStateController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }

    void rememberCurrentTab(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        __jinHost.prefs().edit().putString(__jinHost.KEY_CURRENT_TAB, id).apply();
    }

    Set<String> tabsOfKey(String pkgKey, boolean system) {
        java.util.LinkedHashSet<String> set = __jinHost.appTabs.get(pkgKey);
        if (set != null) {
            java.util.LinkedHashSet<String> valid = new java.util.LinkedHashSet<>();
            for (String id : set) {
                if (__jinHost.findTab(id) != null) {
                    valid.add(id);
                }
            }
            if (!valid.isEmpty()) {
                return valid;
            }
        }
        java.util.LinkedHashSet<String> fallback = new java.util.LinkedHashSet<>();
        fallback.add(system ? FreezeListActivity.TAB_SYSTEM : FreezeListActivity.TAB_USER);
        return fallback;
    }

    String tabNameOf(String id) {
        FreezeListActivity.Tab t = __jinHost.findTab(id);
        return t == null ? id : t.name;
    }

    String tabDisplayName(String name) {
        if (name == null || !com.jin.freeze.core.LangManager.isEnglish(__jinHost)) {
            return name;
        }
        if ("用户应用".equals(name)) {
            return "UserApps";
        }
        if ("系统应用".equals(name)) {
            return "SystemApps";
        }
        if ("全部应用".equals(name)) {
            return "All Apps";
        }
        return com.jin.freeze.core.LangManager.tr(name);
    }

    void scrollToTop() {
        if (__jinHost.grid != null) {
            __jinHost.grid.scrollToPosition(0);
        }
    }

    FreezeListActivity.Tab findTab(String id) {
        if (id == null) {
            return null;
        }
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    int visibleTabCount() {
        int n = 0;
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (t.visible) {
                n++;
            }
        }
        return n;
    }

    boolean hasHiddenTabs() {
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (!t.visible) {
                return true;
            }
        }
        return false;
    }

    String firstVisibleTabId() {
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (t.visible) {
                return t.id;
            }
        }
        return FreezeListActivity.TAB_USER;
    }

    boolean inOtherTabs(FreezeListActivity.Item it) {
        for (String id : __jinHost.tabsOf(it)) {
            if (!id.equals(__jinHost.currentTabId)) {
                return true;
            }
        }
        return false;
    }

    String defaultTabId() {
        String id = __jinHost.prefs().getString(__jinHost.KEY_DEFAULT_TAB, null);
        if (id != null) {
            FreezeListActivity.Tab t = findTab(id);
            if (t != null && t.visible) {
                return id;
            }
        }
        String remembered = __jinHost.prefs().getString(__jinHost.KEY_CURRENT_TAB, null);
        if (remembered != null) {
            FreezeListActivity.Tab t = findTab(remembered);
            if (t != null && t.visible) {
                return remembered;
            }
        }
        return firstVisibleTabId();
    }

    void clearDefaultTabIf(String tabId) {
        if (tabId != null
                && tabId.equals(__jinHost.prefs().getString(__jinHost.KEY_DEFAULT_TAB, ""))) {
            __jinHost.prefs().edit().remove(__jinHost.KEY_DEFAULT_TAB).apply();
        }
    }

    boolean addAppToTab(String pkgKey, String tabId, boolean system) {
        java.util.LinkedHashSet<String> set = __jinHost.appTabs.get(pkgKey);
        if (set == null) {
            set = new java.util.LinkedHashSet<>();
            set.add(system ? FreezeListActivity.TAB_SYSTEM : FreezeListActivity.TAB_USER);
            __jinHost.appTabs.put(pkgKey, set);
        }
        return set.add(tabId);
    }

    boolean removeAppFromTab(String pkgKey, String tabId) {
        java.util.LinkedHashSet<String> set = __jinHost.appTabs.get(pkgKey);
        if (set == null || !set.remove(tabId)) {
            return false;
        }
        if (set.isEmpty()) {
            __jinHost.appTabs.remove(pkgKey);
        }
        return true;
    }

    String landingTabOf(FreezeListActivity.Item it) {
        Set<String> mine = __jinHost.tabsOf(it);
        if (__jinHost.pickerTargetTab != null && mine.contains(__jinHost.pickerTargetTab)) {
            return __jinHost.pickerTargetTab;
        }
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (t.visible && mine.contains(t.id)) {
                return t.id;
            }
        }
        for (String id : mine) {
            return id;
        }
        return firstVisibleTabId();
    }

    void saveTabs() {
        JSONArray arr = new JSONArray();
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", t.id);
                o.put("name", t.name);
                o.put("visible", t.visible);
                o.put("custom", t.custom);
            } catch (Exception ignored) {
            }
            arr.put(o);
        }
        __jinHost.prefs().edit().putString(__jinHost.KEY_TABS, arr.toString()).apply();
        FreezeSync.syncAsync(__jinHost);
    }

    void loadAppTabs() {
        __jinHost.appTabs.clear();
        String raw = __jinHost.prefs().getString(__jinHost.KEY_APP_TABS, "");
        if (raw.isEmpty()) {
            return;
        }
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray names = o.names();
            if (names == null) {
                return;
            }
            for (int i = 0; i < names.length(); i++) {
                String pkg = names.optString(i);
                if (pkg.isEmpty()) {
                    continue;
                }
                java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
                Object v = o.opt(pkg);
                if (v instanceof JSONArray) {
                    JSONArray arr = (JSONArray) v;
                    for (int k = 0; k < arr.length(); k++) {
                        String tab = arr.optString(k, "");
                        if (!tab.isEmpty() && findTab(tab) != null) {
                            set.add(tab);
                        }
                    }
                } else if (v instanceof String) {
                    String tab = (String) v;
                    if (!tab.isEmpty() && findTab(tab) != null) {
                        set.add(tab);
                    }
                }
                if (!set.isEmpty()) {
                    __jinHost.appTabs.put(pkg, set);
                }
            }
        } catch (Exception ignored) {
        }
    }

    void saveAppTabs() {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, java.util.LinkedHashSet<String>> e : __jinHost.appTabs.entrySet()) {
            try {
                JSONArray arr = new JSONArray();
                for (String tab : e.getValue()) {
                    arr.put(tab);
                }
                if (arr.length() > 0) {
                    o.put(e.getKey(), arr);
                }
            } catch (Exception ignored) {
            }
        }
        __jinHost.prefs().edit().putString(__jinHost.KEY_APP_TABS, o.toString()).apply();
        FreezeSync.syncAsync(__jinHost);
    }

    java.util.List<FreezeListActivity.Item> filtered() {
        return filteredForTab(__jinHost.currentTabId);
    }

    java.util.List<FreezeListActivity.Item> filteredForTab(String tabId) {
        String q = __jinHost.search == null ? ""
                : __jinHost.search.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
        java.util.List<FreezeListActivity.Item> shown = new java.util.ArrayList<>();
        for (FreezeListActivity.Item it : __jinHost.items) {
            if (!__jinHost.inTab(it, tabId)) {
                continue;
            }
            if (!q.isEmpty() && !__jinHost.matchesQuery(it, q)) {
                continue;
            }
            shown.add(it);
        }
        return shown;
    }

    void applyTabRowVisibility(boolean show) {
        if (__jinHost.tabBar == null) {
            return;
        }
        View tabRow = __jinHost.tabBar.getParent() instanceof View
                ? (View) __jinHost.tabBar.getParent() : null;
        if (tabRow == null) {
            return;
        }
        int want = show ? View.VISIBLE : View.GONE;
        if (tabRow.getVisibility() == want) {
            return;
        }
        tabRow.setVisibility(want);
        __jinHost.autoOpt704_1(show, tabRow);
        if (__jinHost.grid != null) {
            __jinHost.grid.requestLayout();
        }
        View panel = __jinHost.findViewById(R.id.panel);
        if (panel != null) {
            panel.requestLayout();
        }
    }

    void scrollTabIntoView(View item) {
        if (item == null || __jinHost.tabBar == null) {
            return;
        }
        if (!(__jinHost.tabBar.getParent() instanceof android.widget.HorizontalScrollView)) {
            return;
        }
        final android.widget.HorizontalScrollView hsv =
                (android.widget.HorizontalScrollView) __jinHost.tabBar.getParent();
        hsv.post(() -> {
            int target = item.getLeft() - (hsv.getWidth() - item.getWidth()) / 2;
            hsv.smoothScrollTo(Math.max(0, target), 0);
        });
    }

    void selectTab(String id) {
        FreezeListActivity.Tab t = findTab(id);
        if (!__jinHost.tabAvailable(t)) {
            return;
        }
        __jinHost.clearScrollAnchor();
        resetTabTransforms();
        __jinHost.currentTabId = id;
        __jinHost.rememberCurrentTab(id);
        __jinHost.setSysHintVisible();
        __jinHost.renderTabBar();
        __jinHost.render();
        __jinHost.scrollToTop();
    }

    void setSysHintVisible() {
        // 系统应用分组上方的「冻结系统应用可能影响系统功能」小字提醒已取消，始终不显示
        if (__jinHost.sysHintRow != null) {
            __jinHost.sysHintRow.setVisibility(View.GONE);
        }
    }

    int tabBarScrollX() {
        if (__jinHost.tabBar != null
                && __jinHost.tabBar.getParent() instanceof android.widget.HorizontalScrollView) {
            return ((android.widget.HorizontalScrollView) __jinHost.tabBar.getParent()).getScrollX();
        }
        return 0;
    }

    void enterSelectMode() {
        __jinHost.selectMode = true;
        __jinHost.selectedPkgs.clear();
        JinToast.show(__jinHost, selectModeTip(), Toast.LENGTH_LONG);
        __jinHost.updateSelectHint();
        __jinHost.refreshSelectStrip();
        __jinHost.updateFabDone();
    }

    CharSequence selectModeTip() {
        String tip = "点击图标多选，底部「⋮」操作";
        android.text.SpannableString ss = new android.text.SpannableString(tip);
        int at = tip.indexOf('⋮');
        if (at < 0) {
            return tip;
        }
        Drawable d = androidx.core.content.ContextCompat.getDrawable(__jinHost, R.drawable.ic_more_vert);
        if (d == null) {
            return tip.replace("⋮", "更多");
        }
        d = d.mutate();
        int sz = Ui.dp(__jinHost, 14);
        d.setBounds(0, 0, sz, sz);
        d.setTint(Ui.blue(__jinHost));
        ss.setSpan(new android.text.style.ImageSpan(d, android.text.style.ImageSpan.ALIGN_BOTTOM),
                at, at + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return ss;
    }

    void exitSelectMode() {
        __jinHost.selectMode = false;
        __jinHost.selectedPkgs.clear();
        for (FreezeListActivity.Cell c : __jinHost.allCells()) {
            __jinHost.removeSelectRing(c);
        }
        if (__jinHost.count != null && __jinHost.gridAdapter != null) {
            __jinHost.updateCount(__jinHost.gridAdapter.shown());
        }
        __jinHost.refreshSelectStrip();
        __jinHost.updateFabDone();
    }

    void toggleSelect(FreezeListActivity.Item it) {
        if (it == null) return;
        FreezeListActivity.Cell c = __jinHost.findCell(it.pkg);
        boolean already = __jinHost.selectedPkgs.contains(it.pkg);
        if (already) {
            __jinHost.selectedPkgs.remove(it.pkg);
            if (c != null) __jinHost.removeSelectRing(c);
        } else {
            __jinHost.selectedPkgs.add(it.pkg);
            if (c != null) __jinHost.addSelectRing(c);
        }
        for (FreezeListActivity.Cell x : __jinHost.allCells()) {
            if (x.item != null && __jinHost.selectedPkgs.contains(x.item.pkg)) {
                __jinHost.addSelectRing(x);
            }
        }
        __jinHost.updateSelectHint();
        __jinHost.refreshSelectStrip();
    }

    void refreshAllCellSelection() {
        for (FreezeListActivity.Cell c : __jinHost.allCells()) {
            if (c.item == null || c.iconBox == null) continue;
            if (__jinHost.selectedPkgs.contains(c.item.pkg)) __jinHost.addSelectRing(c);
            else __jinHost.removeSelectRing(c);
        }
    }

    View tabSlideView() {
        return __jinHost.scrollView;
    }

    boolean hasTabNeighbor(int dir) {
        return neighborTabId(dir) != null;
    }

    /** 当前分组左右相邻分组 id；没有相邻分组返回 null。 */
    String neighborTabId(int dir) {
        List<FreezeListActivity.Tab> visible = new ArrayList<>();
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (__jinHost.tabAvailable(t) || t.id.equals(__jinHost.currentTabId)) {
                visible.add(t);
            }
        }
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).id.equals(__jinHost.currentTabId)) {
                int next = i + dir;
                return next >= 0 && next < visible.size() ? visible.get(next).id : null;
            }
        }
        return null;
    }

    void switchTabBySwipe(int dir) {
        List<FreezeListActivity.Tab> visible = new ArrayList<>();
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (__jinHost.tabAvailable(t) || t.id.equals(__jinHost.currentTabId)) {
                visible.add(t);
            }
        }
        int index = -1;
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).id.equals(__jinHost.currentTabId)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return;
        }
        int next = index + dir;
        if (next < 0 || next >= visible.size()) {
            return;
        }
        __jinHost.selectTab(visible.get(next).id);
    }

    CharSequence tabHintBody() {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        sb.append("「分组设定」\n");
        int titleEnd = sb.length() - 1;
        sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, titleEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new android.text.style.ForegroundColorSpan(Ui.wpPrimary(__jinHost)),
                0, titleEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        appendIconLine(sb, R.drawable.ic_tag_eye, "为显示该分组；\n",
                Ui.color(__jinHost, R.color.blue));
        appendIconLine(sb, R.drawable.ic_qp_eye_off, "为隐藏该分组；\n",
                Ui.color(__jinHost, R.color.text_secondary));
        appendIconLine(sb, R.drawable.ic_star_filled, "点亮星标，启动优先打开。",
                __jinHost.getColor(R.color.star_default));
        return sb;
    }

    void appendIconLine(android.text.SpannableStringBuilder sb, int iconRes,
                                String tail, int tint) {
        int start = sb.length();
        sb.append("· ");
        int iconStart = sb.length();
        sb.append("　");
        android.graphics.drawable.Drawable d =
                androidx.core.content.ContextCompat.getDrawable(__jinHost, iconRes);
        if (d != null) {
            d = d.mutate();
            int sz = Ui.dp(__jinHost, 13);
            d.setBounds(0, 0, sz, sz);
            d.setTint(tint);
            sb.setSpan(new android.text.style.ImageSpan(d,
                            android.text.style.ImageSpan.ALIGN_CENTER),
                    iconStart, iconStart + 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.append(tail);
        sb.setSpan(new android.text.style.LeadingMarginSpan.Standard(Ui.dp(__jinHost, 2), 0),
                start, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    android.widget.ScrollView currentManagerScroll() {
        if (__jinHost.openSheetKey == null) {
            return null;
        }
        switch (__jinHost.openSheetKey) {
            case "pair":
                return __jinHost.pairManagerScroll;
            case "whitelist":
                return __jinHost.whitelistManagerScroll;
            case "hidden":
                return __jinHost.hiddenManagerScroll;
            case "tomb":
                return __jinHost.tombLiteController.managerScroll;
            default:
                return null;
        }
    }

    int currentManagerScrollY() {
        android.widget.ScrollView sv = currentManagerScroll();
        return sv == null ? 0 : sv.getScrollY();
    }

    static final int TAB_EFFECT_DEFAULT = 0;
    static final int TAB_EFFECT_SLIDE = 0;
    static final int TAB_EFFECT_CLASSIC = 1;
    static final int TAB_EFFECT_FADE = 2;
    static final int TAB_EFFECT_STACK = 3;
    static final int TAB_EFFECT_FLIP = 4;
    static final int TAB_EFFECT_ZOOM = 5;
    static final int TAB_EFFECT_CUBE = 6;
    static final int TAB_EFFECT_SPIN = 7;
    static final int TAB_RATE_DEFAULT = 0;
    static final int TAB_RATE_FAST = 1;
    static final int TAB_RATE_UNIFORM = 2;

    long tabAnimDuration(long base) {
        if (__jinHost.tabFlipRate == TAB_RATE_FAST) {
            return Math.max(48L, Math.round(base * 0.6f));
        }
        return base;
    }

    android.view.animation.Interpolator tabAnimInterpolator() {
        if (__jinHost.tabFlipRate == TAB_RATE_UNIFORM) {
            return new android.view.animation.LinearInterpolator();
        }
        return new android.view.animation.DecelerateInterpolator();
    }

    void ensureTabFlipCamera(View v) {
        if (v == null) {
            return;
        }
        float d = 8000f * v.getResources().getDisplayMetrics().density;
        if (Math.abs(v.getCameraDistance() - d) > 1f) {
            v.setCameraDistance(d);
        }
    }

    void setTabViewState(View v, float tx, float ty, float alpha, float scale, float rotY, float rotZ) {
        if (v == null) {
            return;
        }
        if (rotY != 0f || rotZ != 0f) {
            ensureTabFlipCamera(v);
        }
        v.setTranslationX(tx);
        v.setTranslationY(ty);
        v.setAlpha(alpha);
        v.setScaleX(scale);
        v.setScaleY(scale);
        v.setRotationY(rotY);
        v.setRotation(rotZ);
    }

    /** 立即把同样的变换铺到列表页与空态页（拖动跟手/切换后落位用）。 */
    void applyTabState(float tx, float ty, float alpha, float scale, float rotY, float rotZ) {
        View v = tabSlideView();
        setTabViewState(v, tx, ty, alpha, scale, rotY, rotZ);
        View e = __jinHost.emptyState;
        if (e != null && e != v) {
            setTabViewState(e, tx, ty, alpha, scale, rotY, rotZ);
        }
    }

    void resetTabTransforms() {
        dismissTabPreview();
        if (tabSettleAnimating) {
            tabSettleSeq++;
            tabSettleAnimating = false;
            tabSettleSwitched = true;
            __jinHost.tabAnimating = false;
        }
        View v = tabSlideView();
        if (v != null) {
            v.animate().cancel();
            setTabViewState(v, 0f, 0f, 1f, 1f, 0f, 0f);
        }
        View e = __jinHost.emptyState;
        if (e != null && e != v) {
            e.animate().cancel();
            setTabViewState(e, 0f, 0f, 1f, 1f, 0f, 0f);
        }
    }

    void animateTabTo(float tx, float ty, float alpha, float scale, float rotY, float rotZ,
                      long baseDuration, Runnable endAction) {
        View v = tabSlideView();
        if (v == null) {
            return;
        }
        long duration = tabAnimDuration(baseDuration);
        android.view.animation.Interpolator ip = tabAnimInterpolator();
        if (rotY != 0f || rotZ != 0f) {
            ensureTabFlipCamera(v);
        }
        v.animate().cancel();
        android.view.ViewPropertyAnimator anim = v.animate()
                .translationX(tx).translationY(ty).alpha(alpha)
                .scaleX(scale).scaleY(scale).rotationY(rotY).rotation(rotZ)
                .setDuration(duration)
                .setInterpolator(ip);
        if (endAction != null) {
            anim.withEndAction(endAction);
        }
        anim.start();
        View e = __jinHost.emptyState;
        if (e != null && e != v) {
            if (rotY != 0f || rotZ != 0f) {
                ensureTabFlipCamera(e);
            }
            e.animate().cancel();
            e.animate().translationX(tx).translationY(ty).alpha(alpha)
                    .scaleX(scale).scaleY(scale).rotationY(rotY).rotation(rotZ)
                    .setDuration(duration)
                    .setInterpolator(ip)
                    .start();
        }
    }

    /** 上一次滑动切分组动画还没走完又起手：先把这次切换瞬间落定，再跟新手势。 */
    private void finishPendingTabSwipe() {
        if (!tabSettleAnimating) {
            return;
        }
        int dir = tabSettleDir;
        boolean switched = tabSettleSwitched;
        tabSettleSeq++;
        tabSettleAnimating = false;
        tabSettleSwitched = true;
        __jinHost.tabAnimating = false;
        View v = tabSlideView();
        if (v != null) {
            v.animate().cancel();
        }
        View e = __jinHost.emptyState;
        if (e != null && e != v) {
            e.animate().cancel();
        }
        if (!switched) {
            switchTabBySwipe(dir);
        }
        dismissTabPreview();
        applyTabState(0f, 0f, 1f, 1f, 0f, 0f);
    }

    private void completePendingTabSwitch(int dir, long seq) {
        if (seq != tabSettleSeq || tabSettleSwitched) {
            return;
        }
        tabSettleSwitched = true;
        switchTabBySwipe(dir);
    }

    private void finishTabSwipeAnim(long seq) {
        if (seq != tabSettleSeq) {
            return;
        }
        tabSettleAnimating = false;
        tabSettleSwitched = true;
        __jinHost.tabAnimating = false;
    }

    /** 移除「平移」翻页效果的第二页预览。 */
    private void dismissTabPreview() {
        View p = tabPreview;
        tabPreview = null;
        tabPreviewId = null;
        if (p != null) {
            p.animate().cancel();
            View parent = p.getParent() instanceof View ? (View) p.getParent() : null;
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView(p);
            }
        }
    }

    /** 为相邻分组创建预览页并放到列表同层；首帧手动测量布局，保证跟手立即显示内容。 */
    private View ensureTabPreview(String tabId, View current) {
        if (tabPreview != null && tabId != null && tabId.equals(tabPreviewId)) {
            return tabPreview;
        }
        dismissTabPreview();
        if (tabId == null || !(current.getParent() instanceof ViewGroup)) {
            return null;
        }
        ViewGroup parent = (ViewGroup) current.getParent();
        androidx.recyclerview.widget.RecyclerView preview = __jinHost.createTabPreview(tabId);
        ViewGroup.LayoutParams lp = parent instanceof android.widget.FrameLayout
                ? new android.widget.FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                : new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        int insertAt = Math.max(0, parent.indexOfChild(current));
        parent.addView(preview, insertAt, lp);
        int w = current.getWidth();
        int h = current.getHeight();
        if (w > 0 && h > 0) {
            preview.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            preview.layout(0, 0, w, h);
        }
        preview.setTranslationX(w);
        tabPreview = preview;
        tabPreviewId = tabId;
        return preview;
    }

    /** 「平移」效果跟手：当前页与相邻页并排同步移动，第二页从对侧一起进入。 */
    private void followTabSwipeSlide(float dx, View v, int dir) {
        v.animate().cancel();
        View e0 = __jinHost.emptyState;
        if (e0 != null && e0 != v) {
            e0.animate().cancel();
        }
        String nid = neighborTabId(dir);
        View preview;
        if (nid == null) {
            dismissTabPreview();
            preview = null;
        } else {
            preview = ensureTabPreview(nid, v);
        }
        if (preview != null) {
            preview.animate().cancel();
        }
        float move = nid != null ? dx : dx * 0.25f;
        float w = Math.max(1f, v.getWidth());
        float cap = w * 0.6f;
        float clamped = Math.max(-cap, Math.min(cap, move));
        setTabViewState(v, clamped, 0f, 1f, 1f, 0f, 0f);
        if (e0 != null && e0 != v) {
            setTabViewState(e0, clamped, 0f, 1f, 1f, 0f, 0f);
        }
        if (preview != null) {
            setTabViewState(preview, dir > 0 ? w + clamped : -w + clamped,
                    0f, 1f, 1f, 0f, 0f);
        }
    }

    /** 「平移」松手/切换：同时把当前页和预览页动画到目标位置。 */
    private void animateSlideSettle(View current, View preview,
                                    float curTx, float previewTx, long baseDuration,
                                    final Runnable endAction) {
        long duration = tabAnimDuration(baseDuration);
        android.view.animation.Interpolator ip = tabAnimInterpolator();
        current.animate().cancel();
        if (preview != null) {
            preview.animate().cancel();
        }
        final View empty = __jinHost.emptyState != null && __jinHost.emptyState != current
                ? __jinHost.emptyState : null;
        if (empty != null) {
            empty.animate().cancel();
        }
        final int[] pending = {1 + (preview != null ? 1 : 0) + (empty != null ? 1 : 0)};
        final Runnable one = () -> {
            pending[0]--;
            if (pending[0] == 0 && endAction != null) {
                endAction.run();
            }
        };
        current.animate().translationX(curTx).translationY(0f).alpha(1f)
                .scaleX(1f).scaleY(1f).rotationY(0f).rotation(0f)
                .setDuration(duration).setInterpolator(ip).withEndAction(one).start();
        if (empty != null) {
            empty.animate().translationX(curTx).translationY(0f).alpha(1f)
                    .scaleX(1f).scaleY(1f).rotationY(0f).rotation(0f)
                    .setDuration(duration).setInterpolator(ip).withEndAction(one).start();
        }
        if (preview != null) {
            preview.animate().translationX(previewTx).translationY(0f).alpha(1f)
                    .scaleX(1f).scaleY(1f).rotationY(0f).rotation(0f)
                    .setDuration(duration).setInterpolator(ip).withEndAction(one).start();
        }
    }

    void followTabSwipe(float dx) {
        finishPendingTabSwipe();
        View v = tabSlideView();
        if (v == null) {
            return;
        }
        int dir = dx < 0 ? 1 : -1;
        if (__jinHost.tabFlipEffect == TAB_EFFECT_SLIDE) {
            followTabSwipeSlide(dx, v, dir);
            return;
        }
        dismissTabPreview();
        v.animate().cancel();
        View e0 = __jinHost.emptyState;
        if (e0 != null && e0 != v) {
            e0.animate().cancel();
        }
        float move = hasTabNeighbor(dir) ? dx : dx * 0.25f;
        float w = Math.max(1f, v.getWidth());
        float cap = w * 0.6f;
        float clamped = Math.max(-cap, Math.min(cap, move));
        float progress = Math.min(1f, Math.abs(clamped) / cap);
        switch (__jinHost.tabFlipEffect) {
            case TAB_EFFECT_FADE:
                applyTabState(0f, 0f, 1f - 0.75f * progress, 1f, 0f, 0f);
                break;
            case TAB_EFFECT_STACK:
                applyTabState(clamped * 0.88f, 0f, 1f, 1f - 0.12f * progress, 0f, 0f);
                break;
            case TAB_EFFECT_FLIP:
                applyTabState(0f, 0f, 1f, 1f, (clamped / w) * 110f, 0f);
                break;
            case TAB_EFFECT_ZOOM:
                applyTabState(0f, 0f, 1f - 0.65f * progress,
                        1f - 0.16f * progress, 0f, 0f);
                break;
            case TAB_EFFECT_CUBE:
                applyTabState(clamped * 0.45f, 0f, 1f,
                        1f - 0.12f * progress, (clamped / w) * 72f, 0f);
                break;
            case TAB_EFFECT_SPIN:
                applyTabState(0f, 0f, 1f - 0.45f * progress,
                        1f - 0.1f * progress, 0f, (clamped / w) * 45f);
                break;
            default:
                applyTabState(clamped, 0f, 1f, 1f, 0f, 0f);
                break;
        }
    }

    void settleTabSwipe(final float dx, long dt) {
        finishPendingTabSwipe();
        final View v = tabSlideView();
        if (v == null) {
            return;
        }
        final int dir = dx < 0 ? 1 : -1;
        float dist = Math.abs(dx);
        boolean flick = dt > 0 && dt < 300 && dist > Ui.dp(__jinHost, 18);
        boolean canSwitch = (dist > Ui.dp(__jinHost, 30) || flick) && hasTabNeighbor(dir);
        final int effect = __jinHost.tabFlipEffect;
        if (!canSwitch) {
            if (effect == TAB_EFFECT_SLIDE) {
                View preview = tabPreview;
                float w = Math.max(1f, v.getWidth());
                animateSlideSettle(v, preview, 0f,
                        preview != null ? (dir > 0 ? w : -w) : 0f, 180, () -> {
                            dismissTabPreview();
                            applyTabState(0f, 0f, 1f, 1f, 0f, 0f);
                        });
                return;
            }
            animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 180, null);
            return;
        }
        final float w = Math.max(1f, v.getWidth());
        if (effect == TAB_EFFECT_SLIDE) {
            View preview = tabPreview;
            if (!canSwitch) {
                animateSlideSettle(v, preview, 0f,
                        preview != null ? (dir > 0 ? w : -w) : 0f, 180, () -> {
                            dismissTabPreview();
                            applyTabState(0f, 0f, 1f, 1f, 0f, 0f);
                        });
                return;
            }
            __jinHost.tabAnimating = true;
            __jinHost.tabAnimatingAt = android.os.SystemClock.uptimeMillis();
            tabSettleAnimating = true;
            tabSettleSwitched = false;
            tabSettleDir = dir;
            final long seq = ++tabSettleSeq;
            final View slidePreview = preview != null ? preview
                    : ensureTabPreview(neighborTabId(dir), v);
            final float outX = dir > 0 ? -w : w;
            animateSlideSettle(v, slidePreview, outX, 0f, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                dismissTabPreview();
                applyTabState(0f, 0f, 1f, 1f, 0f, 0f);
                finishTabSwipeAnim(seq);
            });
            return;
        }
        __jinHost.tabAnimating = true;
        __jinHost.tabAnimatingAt = android.os.SystemClock.uptimeMillis();
        tabSettleAnimating = true;
        tabSettleSwitched = false;
        tabSettleDir = dir;
        final long seq = ++tabSettleSeq;
        final Runnable finish = () -> finishTabSwipeAnim(seq);
        if (effect == TAB_EFFECT_FADE) {
            animateTabTo(0f, 0f, 0f, 1f, 0f, 0f, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                applyTabState(0f, 0f, 0f, 1f, 0f, 0f);
                animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
            });
            return;
        }
        if (effect == TAB_EFFECT_STACK) {
            final float awayX = dir > 0 ? -w * 0.32f : w * 0.32f;
            animateTabTo(awayX, 0f, 0.35f, 0.86f, 0f, 0f, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                applyTabState(-awayX * 0.55f, 0f, 0f, 0.92f, 0f, 0f);
                animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
            });
            return;
        }
        if (effect == TAB_EFFECT_FLIP) {
            final float awayRot = dir > 0 ? -90f : 90f;
            animateTabTo(0f, 0f, 1f, 1f, awayRot, 0f, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                applyTabState(0f, 0f, 1f, 1f, -awayRot, 0f);
                animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
            });
            return;
        }
        if (effect == TAB_EFFECT_ZOOM) {
            animateTabTo(0f, 0f, 0f, 0.78f, 0f, 0f, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                applyTabState(0f, 0f, 0f, 1.14f, 0f, 0f);
                animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
            });
            return;
        }
        if (effect == TAB_EFFECT_CUBE) {
            final float awayRot = dir > 0 ? -72f : 72f;
            final float awayX = dir > 0 ? -w * 0.12f : w * 0.12f;
            animateTabTo(awayX, 0f, 0.3f, 0.88f, awayRot, 0f, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                applyTabState(-awayX, 0f, 0.3f, 0.88f, -awayRot, 0f);
                animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
            });
            return;
        }
        if (effect == TAB_EFFECT_SPIN) {
            final float awayRot = dir > 0 ? -35f : 35f;
            animateTabTo(0f, 0f, 0.2f, 0.86f, 0f, awayRot, 150, () -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    finishTabSwipeAnim(seq);
                    return;
                }
                completePendingTabSwitch(dir, seq);
                applyTabState(0f, 0f, 0.2f, 0.86f, 0f, -awayRot);
                animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
            });
            return;
        }
        // 默认：完全沿用原来的左右滑出再滑入
        final float outX = dir > 0 ? -w : w;
        final float inX = dir > 0 ? w : -w;
        animateTabTo(outX, 0f, 1f, 1f, 0f, 0f, 150, () -> {
            if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                finishTabSwipeAnim(seq);
                return;
            }
            completePendingTabSwitch(dir, seq);
            applyTabState(inX, 0f, 1f, 1f, 0f, 0f);
            animateTabTo(0f, 0f, 1f, 1f, 0f, 0f, 190, finish);
        });
    }
    void setTabSlideTranslation(float tx) {
        applyTabState(tx, 0f, 1f, 1f, 0f, 0f);
    }

    void animateTabSlideTo(float tx, long duration, Runnable endAction) {
        animateTabTo(tx, 0f, 1f, 1f, 0f, 0f, duration, endAction);
    }

    void scrubSwitchTabs(int dir, int count) {
        if (FreezeListActivity.working || count <= 0) {
            return;
        }
        finishPendingTabSwipe();
        List<FreezeListActivity.Tab> visible = new ArrayList<>();
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (__jinHost.tabAvailable(t) || t.id.equals(__jinHost.currentTabId)) {
                visible.add(t);
            }
        }
        if (visible.size() < 2) {
            return;
        }
        int idx = 0;
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).id.equals(__jinHost.currentTabId)) {
                idx = i;
                break;
            }
        }
        int next = Math.max(0, Math.min(visible.size() - 1, idx + dir * count));
        if (next == idx) {
            return;
        }
        __jinHost.autoOpt731_4(next, visible);
    }

    void ensureSelectStrip() {
        if (__jinHost.selectStrip != null && __jinHost.selectStrip.getParent() != null) return;
        if (__jinHost.grid == null || !(__jinHost.grid.getParent() instanceof ViewGroup)) return;
        Object[] out = new Object[3];
        __jinHost.autoOpt737_3(out);
        ViewGroup host = (ViewGroup) out[0];
        int idx = ((Integer) out[1]).intValue();
        LinearLayout strip = (LinearLayout) out[2];
        strip.setPadding(0, Ui.dp(__jinHost, 6), 0, 0);

        int idx2 = idx < 0 ? host.getChildCount() : idx;
        if (host instanceof LinearLayout) {
            host.addView(strip, idx2, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            host.addView(strip, idx2);
        }
        __jinHost.selectStrip = strip;
    }

    void refreshSelectStrip() {
        if (__jinHost.selectMode) ensureSelectStrip();
        if (__jinHost.selectStrip == null) return;
        __jinHost.selectStrip.removeAllViews();
        if (!__jinHost.selectMode) {
            __jinHost.selectStrip.setVisibility(View.GONE);
            return;
        }
        java.util.List<FreezeListActivity.Item> picked = new ArrayList<>();
        for (FreezeListActivity.Item it : __jinHost.items) {
            if (__jinHost.selectedPkgs.contains(it.pkg)) picked.add(it);
        }
        if (picked.isEmpty()) {
            __jinHost.selectStrip.setVisibility(View.GONE);
            return;
        }
        Object[] out = new Object[6];
        __jinHost.autoOpt716_1(out);
        int padStart = ((Integer) out[0]).intValue();
        int padEnd = ((Integer) out[1]).intValue();
        int sz = ((Integer) out[2]).intValue();
        int gap = ((Integer) out[3]).intValue();
        int avail = ((Integer) out[4]).intValue();
        int perRow = ((Integer) out[5]).intValue();
        int fullGap = perRow > 1 ? Math.max(gap, (avail - perRow * sz) / (perRow - 1)) : gap;
        __jinHost.autoOpt655_3(fullGap, padEnd, padStart, perRow, picked, sz);
        __jinHost.selectStrip.setVisibility(View.VISIBLE);
    }

    void removeSelectRing(FreezeListActivity.Cell c) {
        if (c.iconBox == null || c.selectRing == null) return;
        c.iconBox.removeView(c.selectRing);
        c.selectRing = null;
    }

    FreezeListActivity.Cell findCell(String pkg) {
        for (FreezeListActivity.Cell c : allCells()) {
            if (c.item != null && pkg.equals(c.item.pkg)) return c;
        }
        return null;
    }

    List<FreezeListActivity.Cell> allCells() {
        List<FreezeListActivity.Cell> out = new ArrayList<>();
        if (__jinHost.grid == null) return out;
        for (int i = 0; i < __jinHost.grid.getChildCount(); i++) {
            View v = __jinHost.grid.getChildAt(i);
            Object tag = v.getTag();
            if (tag instanceof FreezeListActivity.Cell) {
                out.add((FreezeListActivity.Cell) tag);
            }
        }
        return out;
    }

    String hideTabRowLabel() {
        if (__jinHost.panelMode) {
            return "隐藏半屏分组文字";
        }
        if (__jinHost.prefs().getBoolean(FreezeListActivity.KEY_GLOBAL_THEME, true)) {
            return "隐藏分组文字";
        }
        return "隐藏全屏分组文字";
    }

    void setHideTabRowPref(boolean on) {
        android.content.SharedPreferences.Editor e = __jinHost.prefs().edit()
                .putBoolean(__jinHost.lk(FreezeListActivity.KEY_HIDE_TAB_ROW), on);
        if (__jinHost.prefs().getBoolean(FreezeListActivity.KEY_GLOBAL_THEME, true)) {
            e.putBoolean(__jinHost.otherKey(FreezeListActivity.KEY_HIDE_TAB_ROW), on);
        }
        e.apply();
    }

    void showTabExpandHint() {
        __jinHost.showEnableHintRich("tab_expand", tabHintBody(), null, null);
    }

    void resetToDefaultTab() {
        String id = defaultTabId();
        if (id.equals(__jinHost.currentTabId)) {
            return;
        }
        __jinHost.currentTabId = id;
        rememberCurrentTab(id);
        __jinHost.setSysHintVisible();
        __jinHost.renderTabBar();
        __jinHost.render();
        __jinHost.scrollToTop();
    }

    boolean emptyTyValidForConfig() {
        if (Float.isNaN(FreezeListActivity.sEmptyTy)) {
            return false;
        }
        android.content.res.Configuration cfg =
                __jinHost.getResources().getConfiguration();
        return cfg.orientation == FreezeListActivity.sEmptyOrientation
                && cfg.screenWidthDp == FreezeListActivity.sEmptyWidthDp
                && cfg.screenHeightDp == FreezeListActivity.sEmptyHeightDp;
    }

    void showTabNameDialog(FreezeListActivity.Tab tab, Runnable done) {
        showTabNameDialog(tab, done, false, null);
    }


    void showTabNameDialog(final FreezeListActivity.Tab tab, final Runnable done,
                           boolean backLabel, Runnable onBack) {
        __jinHost.showRenameDialog(tab == null ? "新建分组" : "重命名分组",
                tab == null ? "" : tab.name, "分组名称", name -> {
                    if (!name.isEmpty()) {
                        for (FreezeListActivity.Tab t : __jinHost.tabs) {
                            if (t != tab && t.name.equals(name)) {
                                __jinHost.toast("已有同名分组");
                                return false;
                            }
                        }
                    }
                    if (tab == null) {
                        FreezeListActivity.Tab t = new FreezeListActivity.Tab();
                        t.id = "tab_" + System.currentTimeMillis();
                        t.name = name;
                        t.custom = true;
                        __jinHost.tabs.add(t);
                    } else {
                        tab.name = name;
                        clearDefaultTabIf(tab.id);
                    }
                    saveTabs();
                    __jinHost.renderTabBar();
                    if (done != null) {
                        done.run();
                    }
                    return true;
                }, null, backLabel ? "返回" : "取消", onBack);
    }

    void reopenTabLongPressMenu(final FreezeListActivity.Tab t) {
        if (t == null || __jinHost.isFinishing() || __jinHost.isDestroyed()) {
            return;
        }
        __jinHost.getWindow().getDecorView().postDelayed(() -> {
            if (!__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                __jinHost.showTabLongPressMenu(t);
            }
        }, 200);
    }

    void runTabBatch(FreezeListActivity.Tab t, boolean freeze) {
        if (t == null || FreezeListActivity.working) {
            return;
        }
        List<FreezeListActivity.Item> targets = filteredForTab(t.id);
        if (targets.isEmpty()) {
            FrozenTip.show(__jinHost, "该分组为空");
            return;
        }
        __jinHost.runBatch(freeze, targets, true);
    }

    void loadTabs() {
        __jinHost.tabs.clear();
        String raw = __jinHost.prefs().getString(FreezeListActivity.KEY_TABS, "");
        if (!raw.isEmpty()) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    FreezeListActivity.Tab t = new FreezeListActivity.Tab();
                    t.id = o.optString("id", "");
                    t.name = o.optString("name", "");
                    t.visible = o.optBoolean("visible", true);
                    if (t.id.isEmpty() || findTab(t.id) != null) {
                        continue;
                    }
                    t.custom = !FreezeListActivity.TAB_USER.equals(t.id)
                            && !FreezeListActivity.TAB_SYSTEM.equals(t.id);
                    __jinHost.tabs.add(t);
                }
            } catch (Exception ignored) {
            }
        }
        if (findTab(FreezeListActivity.TAB_USER) == null) {
            FreezeListActivity.Tab t = new FreezeListActivity.Tab();
            t.id = FreezeListActivity.TAB_USER;
            t.name = "用户应用";
            __jinHost.tabs.add(0, t);
        }
        __jinHost.autoOpt666_0();
    }

    void showTabSortDialog(final Runnable refresh, Runnable onBack) {
        List<TabSortDialog.Tab> entries = new ArrayList<>();
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            entries.add(new TabSortDialog.Tab(t.id, t.name));
        }
        TabSortDialog.show(__jinHost, entries, ordered -> {
            List<FreezeListActivity.Tab> reordered = new ArrayList<>();
            for (TabSortDialog.Tab o : ordered) {
                FreezeListActivity.Tab t = findTab(o.id);
                if (t != null) {
                    reordered.add(t);
                }
            }
            for (FreezeListActivity.Tab t : __jinHost.tabs) {
                if (!reordered.contains(t)) {
                    reordered.add(t);
                }
            }
            __jinHost.tabs.clear();
            __jinHost.tabs.addAll(reordered);
            saveTabs();
            __jinHost.renderTabBar();
            __jinHost.render();
            if (refresh != null) {
                refresh.run();
            }
        }, 0, __jinHost.settingsSurfaceAlpha(),
                __jinHost.panelMode ? __jinHost.openBottomLimitPx() : -1,
                __jinHost.statusBarHeightPx(), onBack);
    }

    void showTabLongPressMenu(final FreezeListActivity.Tab t) {
        if (t == null) {
            return;
        }
        List<AppActionSheet.TextItem> items = new java.util.ArrayList<>();
        List<AppActionSheet.TextItem> headerActions = new java.util.ArrayList<>();
        headerActions.add(new AppActionSheet.TextItem(R.drawable.ic_action_edit, "重命名", null,
                () -> __jinHost.showTabNameDialog(t, __jinHost::renderTabBar, true,
                        () -> __jinHost.reopenTabLongPressMenu(t))));
        headerActions.add(new AppActionSheet.TextItem(R.drawable.ic_tag_add, "新建分组", null,
                () -> __jinHost.showTabNameDialog(null, null, true,
                        () -> __jinHost.reopenTabLongPressMenu(t))));
        __jinHost.autoOpt662_4(items, t);
        __jinHost.autoOpt697_3(items, t);
        items.add(new AppActionSheet.TextItem(R.drawable.ic_drag_handle, "排序分组", null,
                () -> __jinHost.showTabSortDialog(null,
                        () -> __jinHost.reopenTabLongPressMenu(t))));
        int sheetAlpha = __jinHost.panelMode
                ? __jinHost.prefs().getInt(__jinHost.lk(FreezeListActivity.KEY_SURFACE),
                        FreezeListActivity.SURFACE_SOLID)
                : __jinHost.prefs().getInt(FreezeListActivity.KEY_FULL_SURFACE,
                        FreezeListActivity.SURFACE_SOLID);
        AppActionSheet.showTextMenu(__jinHost, "「" + t.name + "」",
                __jinHost.srcMode(), sheetAlpha, items, true, 5, null,
                __jinHost.sheetBottomDp(), headerActions);
    }

    void confirmDeleteTab(FreezeListActivity.Tab tab, final Runnable done) {
        Object[] out = new Object[2];
        __jinHost.autoOpt691_1(tab, out);
        int count = ((Integer) out[0]).intValue();
        LinearLayout card = (LinearLayout) out[1];

        TextView body = new TextView(__jinHost);
        body.setText("其中的 " + count + " 个应用只从这个分组移出；同时在其他分组里的应用照常保留，不会丢失。");
        body.setTextSize(13);
        body.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        body.setPadding(0, Ui.dp(__jinHost, 8), 0, Ui.dp(__jinHost, 8));
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = __jinHost.createHorizontalBox();
        btnRow.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        final TextView[] buttons = new TextView[2];
        String[] labels = {"取消", "删除"};
        __jinHost.refactorStep581(btnRow, buttons, labels);
        card.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        android.app.AlertDialog del = new android.app.AlertDialog.Builder(__jinHost)
                .setView(card)
                .create();
        del.show();
        Ui.roundAlertDialog(del);
        __jinHost.applySettingsAlignment(del);
        buttons[0].setOnClickListener(v -> del.dismiss());
        __jinHost.autoOpt651_1(buttons, del, done, tab);
    }

    boolean addHiddenEmptyViewIfNeeded(android.widget.LinearLayout listBox, boolean isEmpty) {
        if (!isEmpty) {
            return false;
        }
        android.widget.TextView empty = new android.widget.TextView(__jinHost);
        empty.setText("没有隐藏的应用，点右上角＋添加");
        empty.setTextSize(12);
        empty.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        empty.setPadding(0, Ui.dp(__jinHost, 10), 0,
                Ui.dp(__jinHost, 12));
        listBox.addView(empty);
        return true;
    }

    boolean addWhitelistEmptyViewIfNeeded(android.widget.LinearLayout listBox, boolean empty) {
        if (!empty) {
            return false;
        }
        android.widget.TextView emptyView = new android.widget.TextView(__jinHost);
        emptyView.setText("白名单为空，点右上角＋添加");
        emptyView.setTextSize(12);
        emptyView.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        emptyView.setPadding(0, Ui.dp(__jinHost, 10), 0,
                Ui.dp(__jinHost, 12));
        listBox.addView(emptyView);
        return true;
    }

    void addTombEmptyView(android.widget.LinearLayout listBox) {
        android.widget.TextView empty = new android.widget.TextView(__jinHost);
        empty.setText("名单为空，点右上角＋添加");
        empty.setTextSize(12);
        empty.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        empty.setPadding(0, Ui.dp(__jinHost, 10), 0,
                Ui.dp(__jinHost, 12));
        listBox.addView(empty);
    }

    static int nonEmptyLines(String s) {
        int n = 0;
        for (String line : s.split("\\r?\\n")) {
            if (!line.trim().isEmpty()) {
                n++;
            }
        }
        return n;
    }

    android.view.View buildIconGridSummary(java.util.Collection<String> keys, String emptyText) {
        if (keys.isEmpty()) {
            return Ui.text(__jinHost, emptyText, 12, Ui.TEXT_SECONDARY, false);
        }
        android.widget.LinearLayout col = __jinHost.createVerticalBox();
        int size = Ui.dp(__jinHost, 20);
        int gap = Ui.dp(__jinHost, 4);
        final int perLine = 6;
        android.widget.LinearLayout line = null;
        int i = 0;
        for (String key : keys) {
            if (i % perLine == 0) {
                line = new android.widget.LinearLayout(__jinHost);
                line.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                line.setGravity(android.view.Gravity.CENTER_VERTICAL);
                col.addView(line);
            }
            android.widget.ImageView icon = new android.widget.ImageView(__jinHost);
            android.graphics.drawable.Drawable d = __jinHost.quickPanelIconFor(key);
            icon.setImageDrawable(Ui.iconOrFallback(__jinHost, d));
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(size, size);
            lp.rightMargin = gap;
            line.addView(icon, lp);
            i++;
        }
        return col;
    }

    android.widget.TextView buildTabSectionTitle() {
        android.widget.TextView tabTitle = new android.widget.TextView(__jinHost);
        tabTitle.setText("分组设定");
        tabTitle.setTextSize(12);
        tabTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        tabTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 2));
        return tabTitle;
    }

    android.widget.TextView buildNewTabButton() {
        android.widget.TextView newTab = new android.widget.TextView(__jinHost);
        newTab.setText("＋ 新建分组");
        newTab.setTextSize(11);
        newTab.setTextColor(Ui.color(__jinHost, R.color.blue));
        newTab.setPadding(0, Ui.dp(__jinHost, 8), 0, 0);
        return newTab;
    }

    android.widget.LinearLayout buildTabOnlyToggleRow() {
        android.widget.LinearLayout tabOnlyRow = __jinHost.okRow(R.drawable.ic_qp_crosshair,
                __jinHost.batchTabOnlyLabel(), "分组栏可见时长按分组也能切换",
                __jinHost.batchCurrentTabOnly ? "已开启" : "已关闭",
                __jinHost.batchCurrentTabOnly ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    __jinHost.batchCurrentTabOnly = !__jinHost.batchCurrentTabOnly;
                    __jinHost.prefs().edit().putBoolean(FreezeListActivity.KEY_BATCH_CURRENT_TAB_ONLY,
                            __jinHost.batchCurrentTabOnly).apply();
                    __jinHost.okSetValue(v, __jinHost.batchCurrentTabOnly, null);
                });
        tabOnlyRow.setVisibility(android.view.View.VISIBLE);
        return tabOnlyRow;
    }

    android.widget.LinearLayout buildRecentIconsToggleRow() {
        android.widget.LinearLayout recentIconsRow = __jinHost.okRow(R.drawable.ic_qp_recents,
                "列表显示最近打开应用", "列表顶部显示最近从列表打开过的应用图标",
                __jinHost.showRecentIcons ? "已开启" : "已关闭",
                __jinHost.showRecentIcons ? Ui.color(__jinHost, R.color.blue) : null, v -> {
                    __jinHost.showRecentIcons = !__jinHost.showRecentIcons;
                    __jinHost.prefs().edit().putBoolean(FreezeListActivity.KEY_RECENT_ICONS,
                            __jinHost.showRecentIcons).apply();
                    __jinHost.render();
                    __jinHost.okSetValue(v, __jinHost.showRecentIcons, null);
                    if (__jinHost.showRecentIcons) {
                        __jinHost.scrollToTop();
                    }
                });
        return recentIconsRow;
    }

    android.widget.LinearLayout buildTabBarDisplayRow() {
        final android.widget.TextView[] tabBarStateRef = new android.widget.TextView[1];
        android.widget.LinearLayout tabBarRow = __jinHost.subLinkRow("列表分组栏",
                __jinHost.hideTabRow ? "隐藏" : "显示", tabBarStateRef);
        final android.widget.TextView tabBarState = tabBarStateRef[0];
        tabBarRow.setOnClickListener(v -> __jinHost.showRadioChoiceDialog("列表分组栏",
                new String[]{"显示", "隐藏"},
                new String[]{"在列表顶部显示分组栏", "隐藏列表顶部的分组栏"},
                __jinHost.hideTabRow ? 1 : 0, (d, which) -> {
                    d.dismiss();
                    boolean to = which == 1;
                    if (to == __jinHost.hideTabRow) {
                        return;
                    }
                    __jinHost.hideTabRow = to;
                    __jinHost.setHideTabRowPref(to);
                    tabBarState.setText(to ? "隐藏" : "显示");
                    __jinHost.renderTabBar();
                    if (__jinHost.grid != null) {
                        __jinHost.grid.requestLayout();
                    }
                }));
        __jinHost.addSubRowArrow(tabBarRow);
        __jinHost.okRowSpacing98Arrow(tabBarRow);
        __jinHost.settingsHideTabRowBox = tabBarRow;
        return tabBarRow;
    }

    void configureTabVisibilityToggle(final android.widget.ImageButton visBtn,
            final FreezeListActivity.Tab t, android.widget.TextView tabName) {
        Runnable toggleVisible = () -> {
            boolean on = !t.visible;
            if (!on && __jinHost.visibleTabCount() == 1) {
                __jinHost.toast("至少保留一个分组");
                return;
            }
            t.visible = on;
            visBtn.setImageResource(on ? R.drawable.ic_tag_eye : R.drawable.ic_qp_eye_off);
            visBtn.setImageTintList(android.content.res.ColorStateList.valueOf(
                    __jinHost.getColor(on ? R.color.blue : R.color.text_secondary)));
            visBtn.setContentDescription(on ? "隐藏分组" : "显示分组");
            FreezeListActivity.Tab curTab = __jinHost.findTab(__jinHost.currentTabId);
            if (curTab == null || !curTab.visible) {
                __jinHost.currentTabId = on ? t.id : __jinHost.firstVisibleTabId();
                __jinHost.rememberCurrentTab(__jinHost.currentTabId);
            }
            __jinHost.saveTabs();
            __jinHost.setSysHintVisible();
            __jinHost.renderTabBar();
            __jinHost.render();
        };
        visBtn.setOnClickListener(v -> toggleVisible.run());
        tabName.setOnClickListener(v -> toggleVisible.run());
    }

    void addTabDeleteAndDefaultButtons(android.widget.LinearLayout row,
            final FreezeListActivity.Tab t, final Runnable refreshTab) {
        final boolean isDefault = t.id.equals(
                __jinHost.prefs().getString(FreezeListActivity.KEY_DEFAULT_TAB, null));
        if (t.custom) {
            android.widget.ImageButton del =
                    __jinHost.settingsRowIconBtn(R.drawable.ic_action_delete, "删除分组");
            del.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFE5484D));
            del.setOnClickListener(v -> __jinHost.confirmDeleteTab(t, refreshTab));
            row.addView(del);
        }
        android.widget.ImageButton def = __jinHost.settingsRowIconBtn(
                isDefault ? R.drawable.ic_star_filled : R.drawable.ic_star_outline,
                isDefault ? "取消默认分组" : "设为默认分组");
        def.setImageTintList(android.content.res.ColorStateList.valueOf(
                __jinHost.getColor(isDefault ? R.color.star_default : R.color.text_secondary)));
        autoOpt720_1(def, refreshTab, row, t);
    }

    void autoOpt720_1(final android.widget.ImageButton def, final Runnable refreshTab,
            final android.widget.LinearLayout row, final FreezeListActivity.Tab t) {
        if (!t.visible) {
            def.setAlpha(0.4f);
        } else {
            def.setOnClickListener(v -> {
                if (t.id.equals(
                        __jinHost.prefs().getString(FreezeListActivity.KEY_DEFAULT_TAB, null))) {
                    __jinHost.prefs().edit().remove(FreezeListActivity.KEY_DEFAULT_TAB)
                            .putString(FreezeListActivity.KEY_CURRENT_TAB,
                                    __jinHost.currentTabId).apply();
                    __jinHost.toast("已取消默认分组，下次进入退出时分组");
                } else {
                    __jinHost.prefs().edit()
                            .putString(FreezeListActivity.KEY_DEFAULT_TAB, t.id).apply();
                    __jinHost.toast("「" + t.name + "」已设为默认分组");
                }
                refreshTab.run();
            });
        }
        row.addView(def);
    }

    void captureScrollAnchor() {
        if (__jinHost.grid == null || __jinHost.gridAdapter == null
                || !(__jinHost.grid.getLayoutManager()
                instanceof androidx.recyclerview.widget.LinearLayoutManager)) {
            return;
        }
        androidx.recyclerview.widget.LinearLayoutManager lm =
                (androidx.recyclerview.widget.LinearLayoutManager) __jinHost.grid.getLayoutManager();
        int first = lm.findFirstVisibleItemPosition();
        int index = first - __jinHost.gridAdapter.headerOffset();
        __jinHost.pendingAnchorTab = __jinHost.currentTabId;
        if (index < 0 || index >= __jinHost.gridAdapter.shownCount()) {
            __jinHost.pendingAnchorPkg = index < 0 ? "" : null;
            __jinHost.pendingAnchorOffset = 0;
            __jinHost.pendingAnchorPos = -1;
            __jinHost.anchorPending = __jinHost.pendingAnchorPkg != null;
            __jinHost.anchorSetAt = android.os.SystemClock.uptimeMillis();
            persistScrollAnchor();
            return;
        }
        android.view.View firstView = lm.findViewByPosition(first);
        __jinHost.pendingAnchorPkg = __jinHost.gridAdapter.pkgAt(index);
        __jinHost.pendingAnchorOffset = firstView == null ? 0
                : firstView.getTop() - __jinHost.grid.getPaddingTop();
        __jinHost.pendingAnchorPos = index;
        __jinHost.anchorPending = true;
        __jinHost.anchorSetAt = android.os.SystemClock.uptimeMillis();
        persistScrollAnchor();
    }

    void persistScrollAnchor() {
        __jinHost.prefs().edit()
                .putString(FreezeListActivity.KEY_ANCHOR_PKG, __jinHost.pendingAnchorPkg)
                .putInt(FreezeListActivity.KEY_ANCHOR_OFF, __jinHost.pendingAnchorOffset)
                .putString(FreezeListActivity.KEY_ANCHOR_TAB, __jinHost.pendingAnchorTab)
                .putInt(FreezeListActivity.KEY_ANCHOR_POS, __jinHost.pendingAnchorPos)
                .putLong(FreezeListActivity.KEY_ANCHOR_AT, System.currentTimeMillis())
                .apply();
    }

    void applyAnchorScroll(final int attempt) {
        if (__jinHost.grid == null || __jinHost.gridAdapter == null
                || !__jinHost.anchorPending) {
            return;
        }
        final String pkg = __jinHost.pendingAnchorPkg;
        final int offset = __jinHost.pendingAnchorOffset;
        final int posHint = __jinHost.pendingAnchorPos;
        __jinHost.grid.post(() -> {
            if (__jinHost.grid == null || __jinHost.gridAdapter == null
                    || !__jinHost.anchorPending
                    || pkg == null || !pkg.equals(__jinHost.pendingAnchorPkg)
                    || !(__jinHost.grid.getLayoutManager()
                    instanceof androidx.recyclerview.widget.LinearLayoutManager)) {
                return;
            }
            androidx.recyclerview.widget.LinearLayoutManager lm =
                    (androidx.recyclerview.widget.LinearLayoutManager)
                            __jinHost.grid.getLayoutManager();
            if (pkg.isEmpty()) {
                lm.scrollToPosition(0);
                clearScrollAnchor();
                return;
            }
            int pos = __jinHost.gridAdapter.positionOf(pkg);
            if (pos < 0 && posHint >= 0) {
                pos = Math.min(posHint + __jinHost.gridAdapter.headerOffset(),
                        Math.max(0, __jinHost.gridAdapter.getItemCount() - 1));
            }
            if (pos < 0) {
                clearScrollAnchor();
                return;
            }
            lm.scrollToPositionWithOffset(pos, offset);
            final int target = pos;
            __jinHost.grid.postDelayed(() -> autoOpt744_4(attempt, target, offset), 32);
        });
    }

    void removePersistedAnchor() {
        __jinHost.prefs().edit()
                .remove(FreezeListActivity.KEY_ANCHOR_PKG)
                .remove(FreezeListActivity.KEY_ANCHOR_OFF)
                .remove(FreezeListActivity.KEY_ANCHOR_TAB)
                .remove(FreezeListActivity.KEY_ANCHOR_POS)
                .remove(FreezeListActivity.KEY_ANCHOR_AT)
                .apply();
    }

    void clearScrollAnchor() {
        __jinHost.pendingAnchorPkg = null;
        __jinHost.pendingAnchorOffset = 0;
        __jinHost.pendingAnchorTab = null;
        __jinHost.pendingAnchorPos = -1;
        __jinHost.anchorPending = false;
        __jinHost.anchorSetAt = 0;
        __jinHost.anchorFromDisk = false;
        removePersistedAnchor();
    }

    void autoOpt744_4(final int attempt, final int target, final int offset) {
        if (__jinHost.grid == null || __jinHost.gridAdapter == null
                || !__jinHost.anchorPending) {
            return;
        }
        androidx.recyclerview.widget.RecyclerView.LayoutManager m =
                __jinHost.grid.getLayoutManager();
        if (!(m instanceof androidx.recyclerview.widget.LinearLayoutManager)) {
            clearScrollAnchor();
            return;
        }
        android.view.View v = m.findViewByPosition(target);
        int delta = v == null ? Integer.MIN_VALUE
                : v.getTop() - __jinHost.grid.getPaddingTop() - offset;
        if (v != null && Math.abs(delta) <= 2) {
            clearScrollAnchor();
        } else if (attempt < 2) {
            applyAnchorScroll(attempt + 1);
        } else {
            clearScrollAnchor();
        }
    }

    void batchMoveTab() {
        if (__jinHost.tabs.size() <= 1) {
            __jinHost.toast("只有一个分组，先在布局设置里新建分组");
            return;
        }
        final List<FreezeListActivity.Tab> allTabs = __jinHost.tabs;
        List<MoveTabDialog.Tab> entries = new ArrayList<>();
        for (FreezeListActivity.Tab t : allTabs) {
            boolean all = !__jinHost.batchTargets.isEmpty();
            for (FreezeListActivity.Item it : __jinHost.batchTargets) {
                if (!__jinHost.inTab(it, t.id)) {
                    all = false;
                    break;
                }
            }
            entries.add(new MoveTabDialog.Tab(t.id, t.name, t.visible, all));
        }
        final int n = __jinHost.batchTargets.size();
        FreezeListActivity.Item first = __jinHost.batchTargets.isEmpty()
                ? null : __jinHost.batchTargets.get(0);
        String title = n == 1 && first != null ? first.label : "已选 " + n + " 个应用";
        android.graphics.drawable.Drawable icon = first != null ? first.icon : null;
        MoveTabDialog.show(__jinHost, title, icon, entries, "移动到分组", target -> {
            if (FreezeListActivity.TAB_SYSTEM.equals(target.id)) {
                for (FreezeListActivity.Item it : __jinHost.batchTargets) {
                    if (!it.system) {
                        __jinHost.toast("用户应用禁止移入系统应用分组");
                        return false;
                    }
                }
            }
            int moved = 0;
            for (FreezeListActivity.Item it : __jinHost.batchTargets) {
                java.util.Set<String> cur = __jinHost.tabsOf(it);
                if (cur.size() == 1 && cur.contains(target.id)) {
                    continue;
                }
                // 与长按图标「更改分组」一致：移动语义，覆盖原有归属，不保留原分组
                java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
                set.add(target.id);
                __jinHost.appTabs.put(it.pkg, set);
                moved++;
            }
            if (moved == 0) {
                __jinHost.toast("已在「" + target.name + "」");
                return true;
            }
            __jinHost.saveAppTabs();
            __jinHost.exitSelectMode();
            __jinHost.render();
            __jinHost.toast("已移动到「" + target.name + "」 " + moved + " 个");
            return true;
        }, () -> {
            if (__jinHost.selectMode) {
                __jinHost.exitSelectMode();
            }
        });
    }

    void addSelectRing(FreezeListActivity.Cell c) {
        if (c.iconBox == null) return;
        if (c.selectRing != null) return;
        final int strokePx = Math.max(2, Math.round(
                3f * __jinHost.getResources().getDisplayMetrics().density));
        final float density = __jinHost.getResources().getDisplayMetrics().density;
        final int radius = Math.max(Ui.dp(__jinHost, 6),
                (int) (__jinHost.computedIconPx() * 0.18f));
        final int innerColor = Ui.blue(__jinHost);
        final int outerColor = Skin.night(__jinHost) ? 0xFF05080C : 0xFFFFFFFF;
        Object[] __autoOut_autoOpt706_3 = new Object[1];
        autoOpt706_3(density, innerColor, outerColor, radius, strokePx, __autoOut_autoOpt706_3);
        android.view.View ring = (android.view.View) __autoOut_autoOpt706_3[0];
        autoOpt687_0(c, ring);
    }

    void autoOpt687_0(final FreezeListActivity.Cell c, final android.view.View ring) {
        ring.setContentDescription("已选中");
        ring.setClickable(false);
        ring.setFocusable(false);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT);
        c.iconBox.addView(ring, lp);
        c.selectRing = ring;
        ring.invalidate();
    }

    void autoOpt706_3(final float density, final int innerColor, final int outerColor,
            final int radius, final int strokePx, final Object[] __autoOut_autoOpt706_3) {
        android.view.View ring = new android.view.View(__jinHost) {
            private final android.graphics.Paint paint =
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                float w = getWidth();
                float h = getHeight();
                if (w <= 0 || h <= 0) {
                    return;
                }
                float outerW = strokePx + 2 * density;
                float inset = outerW / 2f;
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor((innerColor & 0x00FFFFFF) | 0x22000000);
                canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, paint);
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                paint.setStrokeWidth(outerW);
                paint.setColor(outerColor);
                canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, paint);
                paint.setStrokeWidth(strokePx);
                paint.setColor(innerColor);
                canvas.drawRoundRect(inset, inset, w - inset, h - inset, radius, radius, paint);
            }
        };
        __autoOut_autoOpt706_3[0] = ring;
    }

    boolean onAppIcon(float rawX, float rawY) {
        if (__jinHost.grid == null
                || __jinHost.grid.getVisibility() != android.view.View.VISIBLE) {
            return false;
        }
        int[] loc = new int[2];
        __jinHost.grid.getLocationOnScreen(loc);
        float x = rawX - loc[0];
        float y = rawY - loc[1];
        if (x < 0 || y < 0 || x >= __jinHost.grid.getWidth()
                || y >= __jinHost.grid.getHeight()) {
            return false;
        }
        android.view.View child = __jinHost.grid.findChildViewUnder(x, y);
        FreezeListActivity.Cell hit = null;
        if (child != null && child.getTag() instanceof FreezeListActivity.Cell) {
            hit = (FreezeListActivity.Cell) child.getTag();
        } else if (child != null && child.getTag(R.id.recent_header_tag) != null) {
            hit = __jinHost.findRecentCellAt(__jinHost.grid, x, y);
        }
        if (hit == null) {
            return false;
        }
        android.view.View icon = hit.icon;
        if (icon == null || icon.getVisibility() != android.view.View.VISIBLE) {
            return false;
        }
        int[] ip = new int[2];
        icon.getLocationOnScreen(ip);
        return rawX >= ip[0] && rawX < ip[0] + icon.getWidth()
                && rawY >= ip[1] && rawY < ip[1] + icon.getHeight();
    }

    void renderTabBar() {
        if (__jinHost.tabBar == null) {
            return;
        }
        __jinHost.tabBar.removeAllViews();
        __jinHost.applyTabRowVisibility(!__jinHost.hideTabRow);
        if (__jinHost.visibleTabCount() == 0) {
            return;
        }
        boolean firstPanelTab = true;
        android.view.View onView = null;
        for (FreezeListActivity.Tab t : __jinHost.tabs) {
            if (!__jinHost.tabAvailable(t)) {
                continue;
            }
            boolean on = t.id.equals(__jinHost.currentTabId);
            android.widget.LinearLayout item = __jinHost.createVerticalBox();
            android.widget.LinearLayout labelColumn = autoOpt672_4(item, on, t);
            autoOpt695_3(labelColumn, on);
            autoOpt676_2(item, on, t);
            android.widget.LinearLayout.LayoutParams lp =
                    new android.widget.LinearLayout.LayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!firstPanelTab) {
                lp.leftMargin = Ui.dp(__jinHost, 10);
            }
            firstPanelTab = false;
            __jinHost.tabBar.addView(item, lp);
            if (on) {
                onView = item;
            }
        }
        __jinHost.scrollTabIntoView(onView);
        Ui.applyFontScale(__jinHost.tabBar, __jinHost.settingsFontPct() / 100f);
        __jinHost.reapplyFullscreenSurfaces();
    }

    android.widget.LinearLayout autoOpt672_4(final android.widget.LinearLayout item, final boolean on,
            final FreezeListActivity.Tab t) {
        item.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        android.widget.TextView label = new android.widget.TextView(__jinHost);
        label.setText(__jinHost.tabDisplayName(t.name));
        label.setTextSize(14);
        label.setSingleLine(true);
        label.setGravity(android.view.Gravity.CENTER);
        label.setPadding(Ui.dp(__jinHost, 2), Ui.dp(__jinHost, 8),
                Ui.dp(__jinHost, 2), Ui.dp(__jinHost, 8));
        boolean tabOnWp = __jinHost.pageOnWallpaper();
        int labelColor = on && Skin.get(__jinHost) == Skin.GOAT
                ? GoatBg.accent(Skin.night(__jinHost))
                : (on
                ? (tabOnWp ? __jinHost.wpPageFg(Ui.color(__jinHost, R.color.text_primary))
                : Ui.color(__jinHost, R.color.text_primary))
                : (tabOnWp ? __jinHost.wpPageFgSecondary(Ui.color(__jinHost, R.color.text_secondary))
                : Ui.color(__jinHost, R.color.text_secondary)));
        label.setTextColor(labelColor);
        label.setTypeface(null, on ? android.graphics.Typeface.BOLD
                : android.graphics.Typeface.NORMAL);
        android.widget.LinearLayout labelColumn = new android.widget.LinearLayout(__jinHost);
        labelColumn.setOrientation(android.widget.LinearLayout.VERTICAL);
        labelColumn.addView(label, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        android.widget.LinearLayout labelRow = new android.widget.LinearLayout(__jinHost);
        labelRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        labelRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        labelRow.addView(labelColumn, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        item.addView(labelRow, new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        return labelColumn;
    }

    void autoOpt695_3(final android.widget.LinearLayout labelColumn, final boolean on) {
        android.view.View underline = new android.view.View(__jinHost);
        underline.setBackgroundColor(Ui.color(__jinHost, R.color.blue));
        underline.setVisibility(on ? android.view.View.VISIBLE : android.view.View.INVISIBLE);
        android.widget.LinearLayout.LayoutParams ulp =
                new android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(__jinHost, 2));
        ulp.leftMargin = Ui.dp(__jinHost, 4);
        ulp.rightMargin = Ui.dp(__jinHost, 4);
        // 横线挂在文字列里，只覆盖分组名，不把右侧倒三角的宽度算进来
        labelColumn.addView(underline, ulp);
    }

    void autoOpt676_2(final android.widget.LinearLayout item, final boolean on,
            final FreezeListActivity.Tab t) {
        item.setMinimumWidth(Ui.dp(__jinHost, 24));
        item.setOnClickListener(v -> {
            if (on) {
                // 点击当前分组：打开分组菜单
                FreezeListActivity.Tab cur = __jinHost.findTab(__jinHost.currentTabId);
                __jinHost.showTabLongPressMenu(cur != null ? cur : t);
            } else {
                __jinHost.selectTab(t.id);
            }
        });
        // 其它标签页长按仍保留「临时显示隐藏分组」行为。
        if (on) {
            item.setOnLongClickListener(v -> {
                FreezeListActivity.Tab cur = __jinHost.findTab(__jinHost.currentTabId);
                __jinHost.showTabLongPressMenu(cur != null ? cur : t);
                return true;
            });
            return;
        }
        item.setOnLongClickListener(v -> {
            if (__jinHost.longPressRevealHiddenTabsEnabled()
                    && __jinHost.hasHiddenTabs()) {
                if (!__jinHost.hiddenTabsTempShown) {
                    __jinHost.hiddenTabsTempShown = true;
                    renderTabBar();
                }
            }
            return true;
        });
    }

    void addTabSortHandle(android.widget.LinearLayout row, final FreezeListActivity.Tab t,
            android.widget.LinearLayout tabList, final Runnable refreshTab) {
        android.widget.ImageButton sortBtn =
                __jinHost.settingsRowIconBtn(R.drawable.ic_drag_handle, "分组排序");
        row.post(() -> {
            android.graphics.Rect touch = new android.graphics.Rect(
                    sortBtn.getLeft() - Ui.dp(__jinHost, 10),
                    sortBtn.getTop() - Ui.dp(__jinHost, 10),
                    sortBtn.getRight() + Ui.dp(__jinHost, 10),
                    sortBtn.getBottom() + Ui.dp(__jinHost, 10));
            row.setTouchDelegate(new android.view.TouchDelegate(touch, sortBtn));
        });
        installTabSortTouch(sortBtn, row, t, tabList, refreshTab);
        row.addView(sortBtn);
    }
    void installTabSortTouch(android.widget.ImageButton sortBtn, android.widget.LinearLayout row,
            final FreezeListActivity.Tab t, android.widget.LinearLayout tabList,
            final Runnable refreshTab) {
        final float[] downRaw = new float[2];
        final boolean[] dragging = new boolean[2];
        final int[] curIndex = new int[1];
        final Runnable[] armDrag = new Runnable[1];
        // 触发拖动时的反馈：整行浮起 + 淡蓝底 + 手柄变蓝 + 震动，明确表示「现在可以拖」
        final android.graphics.drawable.GradientDrawable dragBg =
                new android.graphics.drawable.GradientDrawable();
        dragBg.setColor(0x1F2F7BFF);
        dragBg.setCornerRadius(Ui.dp(__jinHost, 10));
        final android.content.res.ColorStateList sortTintNormal =
                android.content.res.ColorStateList.valueOf(Ui.color(__jinHost, R.color.text_secondary));
        final android.content.res.ColorStateList sortTintActive =
                android.content.res.ColorStateList.valueOf(Ui.color(__jinHost, R.color.blue));
        // 进入拖动：高亮与震动同时出现（按住不动也立刻触发，不等第一个 MOVE）
        armDrag[0] = () -> {
            if (dragging[0]) {
                return;
            }
            dragging[0] = true;
            curIndex[0] = __jinHost.tabs.indexOf(t);
            row.setAlpha(1f);
            row.setElevation(Ui.dp(__jinHost, 6));
            row.setBackground(dragBg);
            sortBtn.setImageTintList(sortTintActive);
            // 忽略系统「触感反馈」开关：排序触发必须有这一下震动（与分组滑动同口径）
            row.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS,
                    android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        };
        sortBtn.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downRaw[0] = ev.getRawY();
                    dragging[0] = false;
                    // 按住排序手柄时别再让外层 ScrollView 抢走滑动，否则拖动会变成滚页面
                    android.view.ViewParent vpSort = v.getParent();
                    if (vpSort != null) {
                        vpSort.requestDisallowInterceptTouchEvent(true);
                    }
                    // 长按判定走计时器：按住不动 180ms 也立刻高亮 + 震动，
                    // 不再依赖 MOVE 事件（之前必须手指动了才出高亮，观感就是「很慢」）
                    v.postDelayed(armDrag[0], 180);
                    return true;
                case android.view.MotionEvent.ACTION_MOVE: {
                    if (!dragging[0]
                            && Math.abs(ev.getRawY() - downRaw[0]) > Ui.dp(__jinHost, 6)) {
                        // 按住直接拖：不等计时器，立刻进入拖动
                        v.removeCallbacks(armDrag[0]);
                        armDrag[0].run();
                    }
                    if (dragging[0]) {
                        float dy = ev.getRawY() - downRaw[0];
                        int rowH = row.getHeight() > 0
                                ? row.getHeight() : Ui.dp(__jinHost, 32);
                        // 实时换位：被拖行越过相邻行中线，就让中间那些行立刻让位，
                        // 看起来位置已经是新的了，而不是松手才跳
                        int from = __jinHost.tabs.indexOf(t);
                        int shift = Math.round(dy / rowH);
                        int to = Math.max(0, Math.min(__jinHost.tabs.size() - 1, from + shift));
                        if (to != curIndex[0]) {
                            curIndex[0] = to;
                            // 被拖行不参与位移；其余行各让一格：夹在 from 与 to 之间的行
                            // 分别上移/下移一行的高度
                            for (int i = 0; i < tabList.getChildCount(); i++) {
                                android.view.View child = tabList.getChildAt(i);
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
                        row.setTranslationY(dy);
                    }
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    v.removeCallbacks(armDrag[0]);
                    // 清掉所有行的让位位移（被拖行也回位），再按最终顺序重建
                    for (int i = 0; i < tabList.getChildCount(); i++) {
                        tabList.getChildAt(i).setTranslationY(0);
                    }
                    row.setAlpha(1f);
                    row.setElevation(0);
                    row.setBackground(null);
                    sortBtn.setImageTintList(sortTintNormal);
                    android.view.ViewParent vpUp = v.getParent();
                    if (vpUp != null) {
                        vpUp.requestDisallowInterceptTouchEvent(false);
                    }
                    if (dragging[0]) {
                        dragging[0] = false;
                        final int from = __jinHost.tabs.indexOf(t);
                        final int to = curIndex[0];
                        // 手势结束后再改数据：不能在触摸回调里直接移除当前按住的视图
                        sortBtn.post(() -> {
                            if (to != from) {
                                __jinHost.tabs.add(to, __jinHost.tabs.remove(from));
                                __jinHost.saveTabs();
                                __jinHost.renderTabBar();
                            }
                            refreshTab.run();
                        });
                    } else if (ev.getActionMasked()
                            == android.view.MotionEvent.ACTION_UP) {
                        __jinHost.toast("长按排序图标可上下拖动排序");
                    }
                    return true;
                }
                default:
                    return false;
            }
        });
    }

    void syncDefaultTabBeforeLeave() {
        if (__jinHost.isFinishing() || __jinHost.isDestroyed()
                || __jinHost.isChangingConfigurations()) {
            return;
        }
        if (FreezeListActivity.sRecreatePanelMode != null
                || __jinHost.pendingAnchorPkg != null || __jinHost.pendingRevealPkg != null) {
            return;
        }
        if (__jinHost.pickerOpen) {
            return;
        }
        String target = __jinHost.defaultTabId();
        if (target == null || target.isEmpty()) {
            return;
        }
        autoOpt729_1(target);
    }

    void autoOpt729_1(final String target) {
        boolean changed = !target.equals(__jinHost.currentTabId);
        if (changed) {
            __jinHost.currentTabId = target;
            __jinHost.rememberCurrentTab(target);
            __jinHost.setSysHintVisible();
            __jinHost.renderTabBar();
            __jinHost.render();
            __jinHost.scrollToTop();
        } else {
            __jinHost.renderTabBar();
            __jinHost.render();
        }
        if (__jinHost.grid != null) {
            __jinHost.grid.invalidate();
        }
    }

    int serviceDotColor() {
        String pref = com.jin.freeze.core.AuthMode.get(__jinHost);
        int explicitColor = PrivilegeStatusDot.explicitChannelColor(__jinHost, pref);
        if (explicitColor != -1) {
            return explicitColor;
        }
        if (com.jin.freeze.core.AuthMode.ROOT.equals(pref)) {
            if (!__jinHost.lspUiController.lspFrameworkPresent()) {
                return FreezeListActivity.DOT_RED;
            }
            return Boolean.TRUE.equals(__jinHost.lspUiController.lsposedAlive)
                    ? FreezeListActivity.DOT_GREEN : FreezeListActivity.DOT_YELLOW;
        }
        boolean hasLsp = __jinHost.lspUiController.lspFrameworkPresent();
        boolean hasShi = PrivilegeStatusDot.shizukuInstalled(__jinHost);
        if (!hasLsp && !hasShi) {
            return FreezeListActivity.DOT_RED;
        }
        boolean lspOn = hasLsp && Boolean.TRUE.equals(__jinHost.lspUiController.lsposedAlive);
        boolean shiOn = hasShi && PrivilegeStatusDot.shizukuAvailable(__jinHost);
        int present = (hasLsp ? 1 : 0) + (hasShi ? 1 : 0);
        int on = (lspOn ? 1 : 0) + (shiOn ? 1 : 0);
        if (on == 0) {
            return FreezeListActivity.DOT_RED;
        }
        return on == present ? FreezeListActivity.DOT_GREEN : FreezeListActivity.DOT_YELLOW;
    }
}