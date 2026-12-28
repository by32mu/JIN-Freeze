package com.jin.freeze.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.jin.freeze.R;

/** 复刻宿主卡片式列表的最小 UI 工厂。 */
public final class Ui {

    /**
     * 弹窗遮罩统一口径（2026-12-10 用户口径「所有弹窗都按长按图标弹窗的一样的压暗度」）：
     * 与 {@link AppActionSheet} 一致——液态 0.12f，其余皮肤 0.42f。
     * 宿主主题 {@code backgroundDimEnabled=false}，窗口默认不挂遮罩，所以必须显式补
     * {@code FLAG_DIM_BEHIND}，只 setDimAmount 不会生效。
     */
    /**
     * 页面内遮罩色（与窗口 dim 同档，实测本机 0.42 落成约 12%：页面 235→206）。
     * 卡片页 / 半屏这类没有窗口 dim 的浮层用它压暗身后页面，观感与长按图标弹窗一致。
     */
    public static final int SHEET_SCRIM = 0x1F000000;

    /** 应用图标为空时回退到系统默认应用图标（不另造占位图案）。 */
    public static Drawable iconOrFallback(Context context, Drawable icon) {
        return icon != null ? icon : ContextCompat.getDrawable(context, android.R.drawable.sym_def_app_icon);
    }

    public static void dimLikeSheet(Window w) {
        if (w == null) {
            return;
        }
        // 半屏浮层页的弹窗一律不压暗（2026-12-10 用户口径「半屏弹窗不压暗，仅改半屏」）：
        // 半屏本来就把桌面/壁纸露在外面，再压一层只会让画面脏；窗口 dim 还会把状态栏图标刷白。
        if (isPanelPage(w.getContext())) {
            return;
        }
        w.setDimAmount(Skin.flowing(w.getContext()) ? 0.12f : 0.42f);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    }

    /**
     * 弹窗的状态栏/导航栏图标明暗：与长按图标弹窗（BottomSheetDialog）保持一致。
     * 浅色皮肤下发浅色图标会在压暗后的背景上「发虚发白」，所以按深浅色模式显式压成深色。
     */
    public static void barIconsLikeSheet(Window w) {
        if (w == null) {
            return;
        }
        Activity a = unwrapActivity(w.getContext());
        // 半屏浮层页、以及全屏自定义壁纸：图标深浅由页面按壁纸亮度自己算，
        // 弹窗自己的窗口和宿主窗口一起交给页面重设，不能按主题直接刷。
        if (a != null && restorePanelBars(a, w)) {
            if (a.getWindow() != null && a.getWindow() != w) {
                restorePanelBars(a, a.getWindow());
            }
            return;
        }
        applyBarIcons(w);
        // Dialog 一般不持焦点（实测 mCurrentFocus 仍是宿主 Activity），状态栏图标由 Activity
        // 那一扇窗口的 appearance 决定，只改 Dialog 不生效——设置页/快面板压暗后图标发白就是
        // 这个原因（2026-12-10 用户反馈「设置页、快面板没处理状态栏反色」）。这里连宿主的
        // Activity 窗口一起压，弹窗关掉后 Activity 那边本来也是同一套深浅色口径，不用恢复。
        if (a != null && a.getWindow() != w) {
            applyBarIcons(a.getWindow());
        }
    }

    private static void applyBarIcons(Window w) {
        if (w == null) {
            return;
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        // 半屏浮层页（JinPanelActivity 家族、半屏形态的列表页）状态栏透明压在桌面/壁纸上，
        // 图标深浅由页面按壁纸亮度自己算（FreezeListActivity.applyPanelStatusIcons：深色壁纸→白图标）。
        // 这里若再按「浅色主题→深色图标」刷一遍，深壁纸上就成黑图标、看不见——半屏下长按图标
        // 弹窗状态栏直接变黑就是这个原因；设置页那条还会被页面随后改回白色，于是「先黑再白」闪一下
        // （2026-12-10 用户反馈）。这类页面一律不动图标外观，也不动它的状态栏底色。
        if (isPanelPage(w.getContext())) {
            return;
        }
        boolean night = (w.getContext().getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat ic = WindowCompat.getInsetsController(w, decor);
        ic.setAppearanceLightStatusBars(!night);
        ic.setAppearanceLightNavigationBars(!night);
        // 少数 ROM（本机 HyperOS 实测）对 Dialog 窗口只认旧的 systemUiVisibility flag，
        // InsetsController 那条路设了不生效；旧 flag 还要求窗口自己绘制系统栏背景，
        // 所以连同 FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS 一起补，状态栏色保持透明。
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        try {
            if (w.getStatusBarColor() != Color.TRANSPARENT) {
                w.setStatusBarColor(Color.TRANSPARENT);
            }
        } catch (Throwable ignored) {
        }
        int vis = decor.getSystemUiVisibility();
        int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(night ? (vis & ~lightFlags) : (vis | lightFlags));
    }

    // ---------------- 页面内压暗层（替代窗口 dim，状态栏图标才不会被刷白） ----------------

    /**
     * 容器（Activity decor / 浮层卡片外的壳 / 二级弹窗的内容区）→ 该容器上的压暗层。
     *
     * <p>为什么不再用窗口 dim：{@code FLAG_DIM_BEHIND} 会把状态栏那条一起压下去，HyperOS
     * 随即把状态栏图标强制刷成白色，无论 appearance/systemUiVisibility 怎么声明 LIGHT 都
     * 不生效（2026-12-10 实测根因）。改成在页面里盖一层 {@link #SHEET_SCRIM}：状态栏不受
     * 影响，图标沿用宿主 Activity 的深色，观感与长按图标弹窗（BottomSheet）一致。
     *
     * <p>按容器做引用计数：多层弹窗叠在一起时只挂一层 scrim，不会越叠越黑；每扇弹窗以自身
     * 为 token 登记，窗口销毁时自动摘掉。
     */
    private static final java.util.WeakHashMap<ViewGroup, ScrimLayer> SCRIM_LAYERS =
            new java.util.WeakHashMap<>();
    /** token（弹窗 / Activity）→ 它压暗过的容器，用于一次性撤干净。 */
    private static final java.util.WeakHashMap<Object, java.util.ArrayList<ViewGroup>> SCRIM_TOKENS =
            new java.util.WeakHashMap<>();
    /** 已改由页面 scrim 压暗的弹窗：几何方法会反复调用，这里保证只接一次。 */
    private static final java.util.WeakHashMap<Dialog, Boolean> DIM_SAFE =
            new java.util.WeakHashMap<>();
    /** 需要连带压暗的浮层（设置页 / 快面板）：它们是独立窗口，Activity 的 scrim 盖不到。 */
    private static final java.util.WeakHashMap<Dialog, View> SHEET_CARDS =
            new java.util.WeakHashMap<>();
    private static final Object SCRIM_LOCK = new Object();

    /**
     * 自带压暗的半屏浮层页（{@link JinPanelActivity} 那一类）：它的遮罩铺不到状态栏那条，
     * 是用 {@code setStatusBarColor(SHEET_SCRIM)} 补齐接缝的。这类页面的状态栏底色不能被
     * 「图标反色」那套改成透明，否则状态栏会比页面浅一档、露出横带（2026-12-10 用户反馈
     * 「返回上一页，状态栏和下面颜色不一致」）。
     */
    private static final java.util.WeakHashMap<Activity, Boolean> PANEL_PAGES =
            new java.util.WeakHashMap<>();

    /** 标记这一页自带压暗层（状态栏底色也是遮罩色），图标反色时不要动它的状态栏底色。 */
    public static void markPanelPage(Activity a) {
        if (a == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            PANEL_PAGES.put(a, Boolean.TRUE);
        }
    }

    /** 撤销标记：同一个 FreezeListActivity 在「全屏列表」形态下不是浮层页。 */
    public static void unmarkPanelPage(Activity a) {
        if (a == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            PANEL_PAGES.remove(a);
        }
    }

    private static boolean isPanelPage(Context c) {
        Activity a = unwrapActivity(c);
        if (a == null) {
            return false;
        }
        synchronized (SCRIM_LOCK) {
            return PANEL_PAGES.containsKey(a);
        }
    }

    private static final class ScrimLayer {
        final ViewGroup container;
        final View scrim;
        final java.util.ArrayList<Object> tokens = new java.util.ArrayList<>(2);

        ScrimLayer(ViewGroup container, View scrim) {
            this.container = container;
            this.scrim = scrim;
        }
    }

    /** 登记一个要连带压暗的浮层（设置页 / 快面板），cardRoot 用它的父容器承载 scrim。 */
    public static void registerSheetCard(Dialog host, View cardRoot) {
        if (host == null || cardRoot == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            SHEET_CARDS.put(host, cardRoot);
        }
    }

    public static void unregisterSheetCard(Dialog host) {
        if (host == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            SHEET_CARDS.remove(host);
        }
    }

    /** 宿主 Activity 上的页面压暗层（设置页 / 快面板自己就是浮层，由它来压身后的页面）。 */
    public static void pushPageScrim(Activity a) {
        if (a == null) {
            return;
        }
        Window w = a.getWindow();
        View decor = w == null ? null : w.getDecorView();
        if (decor instanceof ViewGroup) {
            pushScrimLayer((ViewGroup) decor, a, a);
        }
    }

    public static void popPageScrim(Activity a) {
        releaseScrim(a);
    }

    /**
     * 半屏浮层页自己算状态栏图标深浅（按壁纸亮度），这里登记它的“重算一次”入口。
     * 弹窗窗口挂上来时系统会按弹窗主题（浅色 → 深色图标）先把图标刷一遍，必须由页面
     * 把这口气改回来，否则深色壁纸上就是黑图标、看不见（长按图标操作单就是这样）。
     */
    public interface PanelBarRestorer {
        /**
         * @param target 需要重设外观的窗口：弹窗自己的窗口、以及宿主 Activity 的窗口
         * @return true 表示已按页面背景接管（半屏 / 全屏自定义壁纸），false 表示沿用默认主题口径
         */
        boolean restore(Window target);
    }

    private static final java.util.WeakHashMap<Activity, PanelBarRestorer> PANEL_BAR_RESTORERS =
            new java.util.WeakHashMap<>();

    public static void registerPanelBarRestorer(Activity a, PanelBarRestorer r) {
        if (a == null || r == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            PANEL_BAR_RESTORERS.put(a, r);
        }
    }

    public static void unregisterPanelBarRestorer(Activity a) {
        if (a == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            PANEL_BAR_RESTORERS.remove(a);
        }
    }

    private static boolean restorePanelBars(Context c, Window target) {
        Activity a = unwrapActivity(c);
        if (a == null || target == null) {
            return false;
        }
        PanelBarRestorer r;
        synchronized (SCRIM_LOCK) {
            r = PANEL_BAR_RESTORERS.get(a);
        }
        if (r != null) {
            try {
                return r.restore(target);
            } catch (Throwable ignored) {
                // 页面正在销毁，忽略
            }
        }
        return false;
    }

    /**
     * 弹窗统一压暗：清掉窗口 {@code FLAG_DIM_BEHIND}，改在宿主页面里挂 scrim。
     * show() 前后都能调、可以重复调（几何方法会反复进来），token 用弹窗自身。
     */
    public static void dimDialogSafe(final Dialog d) {
        if (d == null) {
            return;
        }
        Window w = d.getWindow();
        if (w == null) {
            return;
        }
        clearWindowDim(d);
        // 半屏浮层页：弹窗不压暗（用户口径「半屏弹窗不压暗」），但图标还是要按壁纸亮度
        // 先把外观压进弹窗自己的窗口，系统 attach 时才不会先刷成深色再改回白。
        if (isPanelPage(w.getContext())) {
            restorePanelBars(w.getContext(), w);
            return;
        }
        barIconsLikeSheet(w);
        final View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        boolean first;
        synchronized (SCRIM_LOCK) {
            first = DIM_SAFE.put(d, Boolean.TRUE) == null;
        }
        if (first) {
            decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    pushDimLayers(d);
                    // show() 里抛到主线程队列的 onShow 回调（roundDialog / roundAlertDialog）会
                    // 再补一次窗口 dim，这里 post 一次把它们补的那份清掉，保证最终没有 dim。
                    v.post(new Runnable() {
                        @Override
                        public void run() {
                            clearWindowDim(d);
                        }
                    });
                    // 半屏浮层页：弹窗窗口一挂上来，系统会先按弹窗主题把状态栏图标刷成深色
                    // （浅色主题），页面得把这口气改回「按壁纸亮度」算出来的深浅。
                    // 注意要作用在弹窗自己的窗口上：系统是按最上层窗口的 appearance 决定的，
                    // 只改宿主 Activity 不生效（长按操作单就是这样，2026-12-10 实测图标仍黑）。
                    if (isPanelPage(v.getContext())) {
                        final Context ctx = v.getContext();
                        final Window dw = w;
                        for (final int delay : new int[]{60, 240}) {
                            v.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    restorePanelBars(ctx, dw);
                                    Activity host = unwrapActivity(ctx);
                                    if (host != null && host.getWindow() != dw) {
                                        restorePanelBars(ctx, host.getWindow());
                                    }
                                }
                            }, delay);
                        }
                    }
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    // 只撤层、不移除监听：窗口重设属性（隐藏到定位、淡入、改 gravity）会短暂
                    // detach/attach，若这里顺手把监听摘掉，重新 attach 后就再也不会挂层——
                    // 表现为「弹窗刚出来页面是暗的，80ms 后凭空变亮」（2026-12-10 实测。
                    // 「分组设定」提示框走的正是 hideUntilPositioned 的这条时序）。
                    releaseScrim(d);
                }
            });
        }
        // 幂等：同一 token/容器只挂一层，重复调用不会叠黑；attach 时序在 show() 内/外都可能，
        // 先立即试一次，再 post 一帧兜一次。
        if (decor.isAttachedToWindow()) {
            pushDimLayers(d);
        }
        decor.post(new Runnable() {
            @Override
            public void run() {
                clearWindowDim(d);
                pushDimLayers(d);
            }
        });
    }

    /** 这扇弹窗是否已经改由页面 scrim 压暗（是则几何方法不要再补窗口 dim）。 */
    public static boolean isDimHandled(Dialog d) {
        if (d == null) {
            return false;
        }
        synchronized (SCRIM_LOCK) {
            return DIM_SAFE.containsKey(d);
        }
    }

    /** 清掉窗口 dim：这是状态栏图标变白的开关，压暗全部交给页面 scrim。 */
    private static void clearWindowDim(Dialog d) {
        Window w = d == null ? null : d.getWindow();
        if (w == null) {
            return;
        }
        WindowManager.LayoutParams lp = w.getAttributes();
        if ((lp.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) == 0
                && lp.dimAmount == 0f) {
            return;
        }
        lp.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
        lp.dimAmount = 0f;
        try {
            w.setAttributes(lp);
        } catch (Throwable ignored) {
            // 窗口刚好在销毁途中，跳过
        }
    }

    /** 把这一扇弹窗的 scrim 挂到它身下所有还亮着的窗口上：宿主 Activity + 浮层卡片 + 其它弹窗。 */
    private static void pushDimLayers(Dialog d) {
        Activity host = unwrapActivity(d.getContext());
        if (host == null) {
            return;
        }
        Window hw = host.getWindow();
        if (hw != null && hw.getDecorView() instanceof ViewGroup) {
            pushScrimLayer((ViewGroup) hw.getDecorView(), d, host);
        }
        java.util.ArrayList<Dialog> others = new java.util.ArrayList<>();
        synchronized (SCRIM_LOCK) {
            others.addAll(SHEET_CARDS.keySet());
            others.addAll(DIM_SAFE.keySet());
        }
        for (int i = 0; i < others.size(); i++) {
            Dialog other = others.get(i);
            if (other == null || other == d || !other.isShowing()) {
                continue;
            }
            if (unwrapActivity(other.getContext()) != host) {
                continue;
            }
            ViewGroup container = dimContainerOf(other);
            if (container != null) {
                pushScrimLayer(container, d, host);
            }
        }
    }

    /**
     * 一扇浮层该压在哪：优先用登记过的卡片根（设置页 / 快面板），否则用弹窗内容区
     * 第一个子 View 的父级（卡片式弹窗那是留阴影的壳，刚好包住卡片）。
     */
    private static ViewGroup dimContainerOf(Dialog other) {
        View anchor;
        synchronized (SCRIM_LOCK) {
            anchor = SHEET_CARDS.get(other);
        }
        Window w = other.getWindow();
        View decor = w == null ? null : w.getDecorView();
        if (anchor == null && decor != null) {
            View content = decor.findViewById(android.R.id.content);
            if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
                anchor = ((ViewGroup) content).getChildAt(0);
            }
        }
        if (anchor == null) {
            return decor instanceof ViewGroup ? (ViewGroup) decor : null;
        }
        android.view.ViewParent parent = anchor.getParent();
        if (parent instanceof ViewGroup) {
            return (ViewGroup) parent;
        }
        return anchor instanceof ViewGroup ? (ViewGroup) anchor : null;
    }

    private static void pushScrimLayer(ViewGroup container, Object token, Activity barHost) {
        if (container == null || token == null) {
            return;
        }
        boolean added = false;
        synchronized (SCRIM_LOCK) {
            ScrimLayer layer = SCRIM_LAYERS.get(container);
            if (layer == null) {
                View scrim = new View(container.getContext());
                scrim.setBackgroundColor(SHEET_SCRIM);
                // 吞掉浮层外的触摸：和窗口 dim 一样，点不到身后的列表
                scrim.setClickable(true);
                container.addView(scrim, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
                layer = new ScrimLayer(container, scrim);
                SCRIM_LAYERS.put(container, layer);
                added = true;
            }
            if (!layer.tokens.contains(token)) {
                layer.tokens.add(token);
                java.util.ArrayList<ViewGroup> containers = SCRIM_TOKENS.get(token);
                if (containers == null) {
                    containers = new java.util.ArrayList<>(2);
                    SCRIM_TOKENS.put(token, containers);
                }
                containers.add(container);
            }
        }
        if (added && barHost != null) {
            // 状态栏保持透明，只声明图标明暗：scrim 已经铺到状态栏底下那片，
            // 再给状态栏上色会和 scrim 叠成双倍，接缝处更深。
            // 半屏浮层页例外：它的状态栏底色是遮罩色，check 在 applyBarIcons 里跳过。
            applyBarIcons(barHost.getWindow());
        }
    }

    /** 撤掉某个 token 压过的所有 scrim；同一容器上还有别的 token 时保留这层。 */
    public static void releaseScrim(Object token) {
        if (token == null) {
            return;
        }
        synchronized (SCRIM_LOCK) {
            java.util.ArrayList<ViewGroup> containers = SCRIM_TOKENS.remove(token);
            if (containers == null) {
                return;
            }
            for (int i = 0; i < containers.size(); i++) {
                ViewGroup container = containers.get(i);
                ScrimLayer layer = container == null ? null : SCRIM_LAYERS.get(container);
                if (layer == null) {
                    continue;
                }
                layer.tokens.remove(token);
                if (!layer.tokens.isEmpty()) {
                    continue;
                }
                SCRIM_LAYERS.remove(container);
                try {
                    container.removeView(layer.scrim);
                } catch (Throwable ignored) {
                    // 容器已经跟着窗口一起销毁
                }
            }
        }
    }

    /** 主题色占位标记：真实颜色按当前深浅色从资源解析，见 {@link #resolve}。 */
    public static final int BLUE = 0x0100FF01;
    public static final int TEXT_PRIMARY = 0x0100FF02;
    public static final int TEXT_SECONDARY = 0x0100FF03;

    private Ui() {
    }

    /** 深色模式：把三个标记色解析成 values / values-night 中的实际颜色。 */
    public static int resolve(Context c, int color) {
        if (color == BLUE) {
            return color(c, R.color.blue);
        }
        if (color == TEXT_PRIMARY) {
            return color(c, R.color.text_primary);
        }
        if (color == TEXT_SECONDARY) {
            return color(c, R.color.text_secondary);
        }
        return color;
    }

    public static int primary(Context c) {
        return color(c, R.color.text_primary);
    }

    public static int secondary(Context c) {
        return color(c, R.color.text_secondary);
    }

    public static int blue(Context c) {
        return color(c, R.color.blue);
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(resolve(c, color));
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    public static LinearLayout card(Context c, int bgRes) {
        LinearLayout ll = new LinearLayout(c);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackgroundResource(bgRes);
        int p = dp(c, 12);
        ll.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 8);
        ll.setLayoutParams(lp);
        return ll;
    }

    public static TextView sectionTitle(Context c, String s) {
        TextView t = text(c, s, 14, BLUE, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(c, 6);
        lp.topMargin = dp(c, 14);
        lp.bottomMargin = dp(c, 8);
        t.setLayoutParams(lp);
        return t;
    }

    /** 状态卡片：左侧标题/说明，右侧若干胶囊按钮。 */
    public static LinearLayout statusCard(Context c, TextView title, TextView subtitle, TextView[] buttons) {
        LinearLayout card = card(c, R.drawable.bg_status);
        // 状态条按参考稿固定：左右 16dp、整体 55dp 高，内容在条内垂直居中
        card.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        card.setMinimumHeight(dp(c, 55));
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        title.setTextSize(17);
        title.setTextColor(resolve(c, TEXT_PRIMARY));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        subtitle.setTextSize(12);
        subtitle.setTextColor(resolve(c, TEXT_SECONDARY));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(c, 4);
        left.addView(title);
        left.addView(subtitle, subLp);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(left, leftLp);

        for (TextView b : buttons) {
            stylePill(c, b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(c, 8);
            row.addView(b, lp);
        }
        card.addView(row);
        return card;
    }

    public static void stylePill(Context c, TextView b) {
        b.setBackgroundResource(R.drawable.bg_btn_white);
        b.setTextColor(resolve(c, BLUE));
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        int px = dp(c, 14);
        int py = dp(c, 7);
        b.setPadding(px, py, px, py);
        b.setGravity(Gravity.CENTER);
    }

    /** 胶囊下拉的选中回调：参数是选项下标。 */
    public interface ChipPick {
        void onPick(int index);
    }

    /**
     * 胶囊下拉：点胶囊才展开选项，选中的一项用蓝色加粗标出。
     * 「正在运行 / 耗电审计」上方的范围筛选与排序共用这一套，不再「点一下闷头切换」。
     *
     * @param labels   选项文案
     * @param selected 当前选中下标（-1 表示无）
     * @param onPick   选中回调，参数是下标
     */
    public static void showChipMenu(final View anchor, String[] labels, int selected,
                                    final ChipPick onPick) {
        Context c = anchor.getContext();
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        applyDialogBg(panel);
        // 框本身几乎不留内边距，宽度直接等于胶囊文字宽度，看起来才像「贴在上面那行字下面」
        panel.setPadding(0, dp(c, 4), 0, dp(c, 4));

        final android.widget.PopupWindow pw = new android.widget.PopupWindow(panel,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(c, 6));

        int hp = dp(c, 12);
        int vp = dp(c, 7);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on = i == selected;
            TextView t = text(c, labels[i], 13, on ? BLUE : TEXT_PRIMARY, on);
            t.setPadding(hp, vp, hp, vp);
            t.setSingleLine(true);
            // 左对齐：选项文字与上方胶囊文字同一条竖线
            t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            t.setOnClickListener(v -> {
                pw.dismiss();
                onPick.onPick(index);
            });
            panel.addView(t, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        // 先量一遍，再把每行统一成最宽那行：框是规整的矩形，文字仍左对齐
        panel.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int maxW = 0;
        for (int i = 0; i < panel.getChildCount(); i++) {
            maxW = Math.max(maxW, panel.getChildAt(i).getMeasuredWidth());
        }
        for (int i = 0; i < panel.getChildCount(); i++) {
            View child = panel.getChildAt(i);
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) child.getLayoutParams();
            lp.width = maxW;
            child.setLayoutParams(lp);
        }
        try {
            // 贴胶囊正下方展开，左边缘与胶囊对齐（胶囊自身 12dp 内边距 = 选项的 12dp 内边距）；
            // 底部空间不够时系统会自动翻到上方
            pw.showAsDropDown(anchor, 0, dp(c, 4));
        } catch (Exception ignored) {
        }
    }

    /** 统计卡：左侧分组 + 右侧大数字。 */
    public static LinearLayout statCard(Context c, String label, TextView value, View.OnClickListener click) {
        LinearLayout card = card(c, R.drawable.bg_card);
        if (click != null) {
            card.setClickable(true);
            card.setOnClickListener(click);
        }
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = text(c, label, 15, TEXT_PRIMARY, false);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        value.setTextSize(24);
        value.setTextColor(resolve(c, BLUE));
        value.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(value);
        card.addView(row);
        return card;
    }

    /** 列表项：标题 + 说明 + 右侧箭头。 */
    public static LinearLayout itemCard(Context c, String title, String subtitle, View.OnClickListener click) {
        LinearLayout card = card(c, R.drawable.bg_card);
        card.setClickable(true);
        card.setOnClickListener(click);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(text(c, title, 16, TEXT_PRIMARY, false));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, 12, TEXT_SECONDARY, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(c, 5);
            left.addView(sub, lp);
        }
        card.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView arrow = new ImageView(c);
        arrow.setImageResource(R.drawable.ic_chevron);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20));
        al.leftMargin = dp(c, 8);
        card.addView(arrow, al);
        return card;
    }

    public static void addCard(LinearLayout container, View v) {
        container.addView(v);
    }

    /** 弹窗输入框统一处理：打开即聚焦并弹出输入法，键盘不遮挡输入框。 */
    public static void focusInputWhenShown(Dialog dialog, EditText input) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        input.setFocusableInTouchMode(true);
        input.requestFocus();
        input.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) input.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 200);
    }

    /** 提示类弹窗的统一圆角（dp），与 bg_dialog 共用同一个 dimen。 */
    public static int promptRadius(Context c) {
        return c.getResources().getDimensionPixelSize(R.dimen.prompt_radius);
    }

    /**
     * 自定义内容弹窗做真圆角：窗口底透明、内容铺 bg_dialog 并按统一圆角裁切、宽度收窄不贴屏边。
     * 需在 {@link Dialog#show()} 之后（onShow 回调里）调用。
     */
    public static void roundDialog(Dialog dialog, View root, int widthInsetDp) {
        roundDialog(dialog, root, widthInsetDp, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** 指定高度版本：heightPx 传 WRAP_CONTENT 以外时固定高度，内部滚动区用 weight 撑开。 */
    public static void roundDialog(Dialog dialog, View root, int widthInsetDp, int heightPx) {
        int width = root.getContext().getResources().getDisplayMetrics().widthPixels
                - dp(root.getContext(), widthInsetDp);
        roundDialogWidth(dialog, root, width, heightPx);
    }

    /** 设置页弹窗：二级弹窗打开时先隐藏它，二级弹窗关掉后再恢复显示。 */
    static Dialog settingsHost;
    private static int settingsChildCount;
    /** 已登记过自动隐藏的弹窗 decor，避免同一弹窗被重复圆角化时重复计数。 */
    private static final java.util.WeakHashMap<View, Boolean> autoHideTracked =
            new java.util.WeakHashMap<>();

    /** 设置页弹窗创建后登记；之后所有经 Ui 圆角化的二级弹窗都会自动隐藏/恢复它。 */
    public static void setSettingsHost(Dialog host) {
        settingsHost = host;
        settingsChildCount = 0;
    }

    /** 设置页弹窗关闭时取消登记。 */
    public static void clearSettingsHost(Dialog host) {
        if (settingsHost == host) {
            settingsHost = null;
            settingsChildCount = 0;
        }
    }

    /** 直接关掉设置页并取消登记（全屏快面板这类从列表调起的浮层用）。 */
    public static void dismissSettingsHost() {
        Dialog host = settingsHost;
        settingsHost = null;
        settingsChildCount = 0;
        if (host != null) {
            try {
                host.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * 标记这个弹窗不算设置页的二级弹窗：打开/关闭都不隐藏、不恢复设置页。
     * 必须在圆角化（autoHideSettings）之前调用。
     */
    public static void skipAutoHide(Dialog dialog) {
        Window w = dialog == null ? null : dialog.getWindow();
        View decor = w == null ? null : w.getDecorView();
        if (decor == null) {
            return;
        }
        synchronized (autoHideTracked) {
            autoHideTracked.put(decor, Boolean.TRUE);
        }
    }

    /**
     * 二级弹窗挂载时隐藏设置页，最后一个二级弹窗卸载时恢复设置页。
     * 覆盖「完成 / 取消 / 手势返回」三种关闭方式；嵌套弹窗用计数处理。
     */
    public static void autoHideSettings(Dialog child) {
        final Dialog host = settingsHost;
        Window window = child.getWindow();
        if (host == null || host == child || window == null) {
            return;
        }
        final View decor = window.getDecorView();
        if (decor == null) {
            return;
        }
        // 只处理同一页面内的二级弹窗：选择应用等另一个页面里的弹窗不能去恢复
        // 别处登记的设置页（宿主窗口 token 已失效，host.show() 会抛 BadTokenException 闪退）
        Activity hostActivity = unwrapActivity(host.getContext());
        Activity childActivity = unwrapActivity(child.getContext());
        if (hostActivity == null || childActivity == null || hostActivity != childActivity) {
            return;
        }
        synchronized (autoHideTracked) {
            if (autoHideTracked.put(decor, Boolean.TRUE) != null) {
                return;
            }
        }
        final boolean[] counted = {false};
        if (decor.isAttachedToWindow()) {
            counted[0] = true;
            settingsChildCount++;
            if (host.isShowing()) {
                host.hide();
            }
        }
        decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (settingsHost != host || counted[0]) {
                    return;
                }
                counted[0] = true;
                settingsChildCount++;
                if (host.isShowing()) {
                    host.hide();
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                if (!counted[0]) {
                    return;
                }
                counted[0] = false;
                settingsChildCount = Math.max(0, settingsChildCount - 1);
                if (settingsHost != host || settingsChildCount > 0 || host.isShowing()) {
                    return;
                }
                Activity a = unwrapActivity(host.getContext());
                if (a == null || a.isFinishing()
                        || (Build.VERSION.SDK_INT >= 17 && a.isDestroyed())) {
                    return;
                }
                try {
                    host.show();
                } catch (Exception ignored) {
                    // 页面刚好在销毁途中时窗口 token 可能已失效，恢复失败不影响后续使用
                }
            }
        });
    }

    /** 从 Context / ContextThemeWrapper 里取出宿主 Activity。 */
    private static Activity unwrapActivity(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** 字体缩放基准字号（px），统一挂在 TextView 的 tag 上，重复应用不会叠加缩放。 */
    public static final int TAG_BASE_TEXT_SIZE = 0x0A1B2C69;

    public static int uiFontPct(Context c) {
        if (c == null) {
            return 100;
        }
        try {
            int pct = c.getSharedPreferences(
                    com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, Context.MODE_PRIVATE)
                    .getInt("settings_font_pct", 100);
            return Math.max(80, Math.min(200, pct));
        } catch (Throwable ignored) {
            return 100;
        }
    }

    /** 按比例缩放整棵 View 树里的文字；只改字号，行高由 wrap_content/minHeight 自适应。 */
    public static void applyFontScale(View root, float scale) {
        if (root == null) {
            return;
        }
        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            Object tag = tv.getTag(TAG_BASE_TEXT_SIZE);
            float base;
            if (tag instanceof Float) {
                base = (Float) tag;
            } else {
                base = tv.getTextSize();
                tv.setTag(TAG_BASE_TEXT_SIZE, base);
            }
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, base * scale);
        } else if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyFontScale(group.getChildAt(i), scale);
            }
        }
    }

    public static void applyUiFontScale(View root) {
        if (root == null || root.getContext() == null) {
            return;
        }
        applyFontScale(root, uiFontPct(root.getContext()) / 100f);
    }

    /** 直接指定宽度（px）的版本，给需要收窄的小弹窗用。 */
    public static void roundDialogWidth(Dialog dialog, View root, int widthPx, int heightPx) {
        Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        // 液态皮肤先铺窗口底色光；非液态保持全透明
        if (Skin.flowing(root.getContext())) {
            attachLiquidBg(dialog);
        } else {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        // 遮罩/状态栏图标统一按长按图标弹窗口径（2026-12-10 用户要求所有弹窗一致）
        // 已改由页面 scrim 压暗的弹窗不再补窗口 dim：dim 会把状态栏图标刷白（见 dimDialogSafe）
        if (!isDimHandled(dialog)) {
            dimLikeSheet(w);
        }
        barIconsLikeSheet(w);
        applyDialogBg(root);
        final int radius = promptRadius(root.getContext());
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        applyUiFontScale(root);
        root.setClipToOutline(true);
        w.setLayout(widthPx, heightPx);
        autoHideSettings(dialog);
    }

    /**
     * 「同步全局」壁纸底：没开同步全局或没设壁纸时返回 null，调用方回落默认 bg_dialog。
     */
    public static android.graphics.drawable.Drawable globalWallpaperBg(Context c) {
        android.graphics.Bitmap bmp = WallpaperSource.globalBitmap(c);
        if (bmp == null) {
            return null;
        }
        return wallpaperWithScrim(bmp, WallpaperSource.globalBrightness(c));
    }

    /**
     * 当前皮肤的整页背景：有「同步全局」壁纸就用壁纸，否则按皮肤/深浅取页面底渐变色。
     * 半屏浮层页用它整页铺底，替代原来那层压暗主界面的透黑遮罩。
     */
    public static android.graphics.drawable.Drawable pageBg(Context c) {
        android.graphics.drawable.Drawable wp = globalWallpaperBg(c);
        if (wp != null) {
            return wp;
        }
        boolean night = Skin.night(c);
        int family = Skin.glassFamily(c);
        int top, bottom;
        if (Skin.liquidGlass(c)) {
            top = LiquidGlassBg.bgTop(night);
            bottom = LiquidGlassBg.bgBottom(night);
        } else if (family >= 0) {
            top = GlassPalettes.bgTop(family, night);
            bottom = GlassPalettes.bgBottom(family, night);
        } else if (Skin.classic(c)) {
            top = ClassicBg.bgTop(night);
            bottom = ClassicBg.bgBottom(night);
        } else {
            top = LiquidThemes.bgTop(Skin.theme(c), night);
            bottom = LiquidThemes.bgBottom(Skin.theme(c), night);
        }
        return new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, bottom});
    }

    /**
     * 全应用统一的一套壁纸底：明暗度 0–100 叠黑（100 = 原图），
     * 100–200 叠白提亮（200 = 全白）；出厂 100 就是原图亮度。
     */
    public static android.graphics.drawable.Drawable wallpaperWithScrim(android.graphics.Bitmap bmp, int brightPct) {
        int b = Math.max(0, Math.min(200, brightPct));
        int overlay;
        if (b <= 100) {
            overlay = Math.round(255f * (100 - b) / 100f) << 24;
        } else {
            overlay = (Math.round(255f * (b - 100) / 100f) << 24) | 0x00FFFFFF;
        }
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new WallpaperDrawable(bmp, 0),
                new ColorDrawable(overlay)});
    }

    /**
     * 壁纸底上的正文色：按「壁纸调过明暗度后的实际亮度」自动选白字或黑字，
     * 亮壁纸用黑字、暗壁纸用白字，避免高亮壁纸上白字看不见。
     */
    public static int wallpaperFg(android.graphics.Bitmap bmp, int brightPct) {
        return wallpaperDark(bmp, brightPct) ? Color.WHITE : 0xFF1A1A1A;
    }

    /** 壁纸底上的次要文字色：与正文同一套明暗判断，透明度略低。 */
    public static int wallpaperFgSecondary(android.graphics.Bitmap bmp, int brightPct) {
        return wallpaperDark(bmp, brightPct) ? 0xCCFFFFFF : 0x991A1A1A;
    }

    /** 壁纸底上的分割线色：跟着正文色一起切换。 */
    public static int wallpaperDivider(android.graphics.Bitmap bmp, int brightPct) {
        return wallpaperDark(bmp, brightPct) ? 0x33FFFFFF : 0x1F000000;
    }

    /**
     * 设置页圆形标识底：跟壁纸明暗成对切换，圈在壁纸上要跳出来，图标跟圈反衬。
     * 暗壁纸 → 浅色圈；亮壁纸 → 深色圈；没壁纸跟主题（白天浅圈、夜间深圈）。
     */
    public static android.graphics.drawable.Drawable okBadgeBg(Context c) {
        // 流光下壁纸被忽略，标识底跟主题走
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        boolean lightDisc;
        if (bmp != null) {
            lightDisc = wallpaperDark(bmp, WallpaperSource.globalBrightness(c));
        } else {
            lightDisc = !Skin.night(c);
        }
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(lightDisc ? 0xFFF1F5FF : 0xFF1C1F24);
        g.setStroke(dp(c, 1), lightDisc ? 0x33000000 : 0x55FFFFFF);
        return g;
    }

    /** 圆形标识里的图标色：跟 okBadgeBg 反衬，浅圈深标、深圈浅标。 */
    public static int okBadgeIconColor(Context c) {
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        boolean lightDisc = bmp != null
                ? wallpaperDark(bmp, WallpaperSource.globalBrightness(c))
                : !Skin.night(c);
        return lightDisc ? 0xFF1A1A1A : Color.WHITE;
    }

    /**
     * 壁纸调过明暗度后是否偏暗：12×12 网格采样取平均相对亮度，
     * 低于 0.30 视为暗底用白字，否则用黑字。
     */
    public static boolean wallpaperDark(android.graphics.Bitmap bmp, int brightPct) {
        if (bmp == null || bmp.isRecycled()) {
            return true;
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int stepX = Math.max(1, w / 12);
        int stepY = Math.max(1, h / 12);
        double sum = 0;
        int n = 0;
        for (int y = stepY / 2; y < h; y += stepY) {
            for (int x = stepX / 2; x < w; x += stepX) {
                int p = bmp.getPixel(x, y);
                sum += 0.2126 * linear(((p >> 16) & 0xff) / 255.0)
                        + 0.7152 * linear(((p >> 8) & 0xff) / 255.0)
                        + 0.0722 * linear((p & 0xff) / 255.0);
                n++;
            }
        }
        if (n == 0) {
            return true;
        }
        // 0–100 压黑只剩 b% 亮度；100–200 往白色方向提亮
        int b = Math.max(0, Math.min(200, brightPct));
        double l = sum / n;
        if (b <= 100) {
            l = l * b / 100.0;
        } else {
            l = l + (1 - l) * (b - 100) / 100.0;
        }
        return l < 0.30;
    }

    /** sRGB 分量转线性亮度（相对亮度公式用）。 */
    private static double linear(double v) {
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /**
     * 标记「面板卡片底板」的 tag 键：applyDialogBg 设背景时打上，
     * 「设置页与快面板透明度」只认这一层（不去猜 decor 里哪个容器是卡片）。
     */
    public static final int TAG_PANEL_CARD = 0x0A1B2C60;

    /**
     * 弹窗/面板底板：开了「同步全局」就用壁纸做底，否则默认 bg_dialog。
     * 壁纸底不是圆角 drawable，按 bg_dialog 同款圆角裁切，换底后保持原有圆角。
     */
    public static void applyDialogBg(View v) {
        Context c = v.getContext();
        v.setTag(TAG_PANEL_CARD, Boolean.TRUE);
        // 光晕优先：面板中心几乎透明，边缘按「光影」模式只留 1dp 细描边 + 高光
        if (Skin.liquidGlass(c)) {
            applyLiquidGlassPanelBg(v, Skin.night(c));
            hostTint(v);
            return;
        }
        // 光影家族（光影 / 冰霜 / 深海）：卡片是「柔光 + 渐变 + 顶部高光 + 细描边」，
        // 不是一层平白雾；配色由 GlassPane 内部按皮肤分发
        if (Skin.glassFamily(c) >= 0) {
            applyGlassPanelBg(v, Skin.night(c));
            hostTint(v);
            return;
        }
        // 液态皮肤优先：面板做成半透明玻璃，让窗口底下的液态层透出来
        if (Skin.flowing(c)) {
            // 玻璃只留薄雾：压太厚（72%/68%）会把卡片里的色光盖成纯白/纯黑，
            // 看起来就是「边缘外渲染了、里面没渲染」
            if (Skin.classic(c)) {
                // 浅灰白「默认」皮肤：页面底是 #F2F5F9，面板必须亮一档才分得出层次。
                // 面板与页面同色时，「设置页与快面板透明度」拉低后透出来的还是同一块浅灰，
                // 中间看着完全没变（只有边缘阴影在动），所以这里用纯白卡片。
                applyFlatPanelBg(v, ClassicBg.panelFill(Skin.night(c)));
            } else {
                applyLiquidPanelBg(v, liquidGlassPct(c, Skin.night(c)));
            }
            hostTint(v);
            return;
        }
        android.graphics.drawable.Drawable wp = globalWallpaperBg(c);
        if (wp != null) {
            // 壁纸底也补一圈边缘光：半屏的弹窗压在壁纸上，没有描边会和设置页对不上
            v.setBackground(withPanelEdge(c, wp, promptRadius(c)));
            final int radius = promptRadius(c);
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            v.setClipToOutline(true);
        } else {
            android.graphics.drawable.Drawable base =
                    ContextCompat.getDrawable(c, R.drawable.bg_dialog).mutate();
            v.setBackground(withPanelEdge(c, base, promptRadius(c)));
        }
        hostTint(v);
    }

    /**
     * 给居中卡片补一圈 1dp 边缘高光。
     *
     * <p>设置页的卡片底本身带细描边，勾得出轮廓；「正在运行 / 耗电审计」这类页面的底板
     * 与页面同色（{@link #applyDialogBg} 的纯色分支），两层像素完全相同，
     * 边界就消失了——用户看到的就是「设置页有高光、这两页没有」。
     * 玻璃家族与光晕的面板底自带细边，这里不重复叠，避免边缘发粗。
     */
    public static void applyPanelEdge(View v) {
        if (v == null) {
            return;
        }
        Context c = v.getContext();
        if (Skin.glassFamily(c) >= 0 || Skin.liquidGlass(c)) {
            return;
        }
        boolean night = Skin.night(c);
        int edge = night ? 0x2EFFFFFF : 0xB8FFFFFF;
        GradientDrawable rim = new GradientDrawable();
        rim.setShape(GradientDrawable.RECTANGLE);
        rim.setCornerRadius(promptRadius(c));
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(Math.max(1, Math.round(
                c.getResources().getDisplayMetrics().density)), edge);
        android.graphics.drawable.Drawable base = v.getBackground();
        if (base == null) {
            v.setBackground(rim);
            return;
        }
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{base, rim});
        v.setBackground(ld);
    }

    /** 纯色面板（浅灰白皮肤）：一块整色圆角卡片，圆角与 bg_dialog 一致。 */
    private static void applyFlatPanelBg(View v, int color) {        Context c = v.getContext();
        float radius = promptRadius(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        g.setColor(color);
        // 边缘光：与玻璃家族同一圈 1dp 细边，半屏的弹窗才和设置页摆在一起也是同一套轮廓
        g.setStroke(Math.max(1, Math.round(c.getResources().getDisplayMetrics().density)),
                panelEdgeStroke(c));
        v.setBackground(g);
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 玻璃皮肤的面板：柔光垫底 + 玻璃盖面（渐变 / 高光 / 细描边），圆角与 bg_dialog 一致。
     * 盖面自己也吃 alpha，所以「设置页与快面板透明度」拉滑块时卡片会整体变淡。
     */
    private static void applyGlassPanelBg(View v, boolean night) {
        Context c = v.getContext();
        float radius = promptRadius(c);
        // 光影 / 冰霜 / 深海（深浅两种模式都是）：设置页 / 快面板卡片与页面背景**同色**，
        // 不再叠玻璃白 / 渐变，不发亮也不发黑；只留 1dp 细描边勾轮廓。
        // 不走 LiquidBgDrawable + GlassPane 自绘层——实测这台机器（vivo V2352A）弹窗里
        // 自绘底色/填充整层不上屏，只有普通 Paint（描边）和系统 GradientDrawable 能稳定渲染。
        // 配色由 GlassPalettes 按皮肤分发（FROST / GLASS / ABYSS 各取各的 bgTop / bgBottom）。
        if (Skin.glassFamily(c) >= 0) {
            int family = Skin.glassFamily(c);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(radius);
            int top = GlassPalettes.bgTop(family, night);
            int bottom = GlassPalettes.bgBottom(family, night);
            if (top == bottom) {
                g.setColor(top);
            } else {
                g.setColors(new int[]{top, bottom});
                g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            }
            g.setStroke(Math.max(1, Math.round(c.getResources().getDisplayMetrics().density)),
                    GlassPalettes.paneStroke(family, night));
            v.setBackground(g);
            final float r = radius;
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                }
            });
            v.setClipToOutline(true);
            return;
        }
        v.setBackground(glassLayerBg(c, night, radius));
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /** 玻璃底：柔光（{@link LiquidBgDrawable}）+ 玻璃盖面（{@link GlassPane}）。 */
    public static android.graphics.drawable.Drawable glassLayerBg(
            Context c, boolean night, float radiusPx) {
        LiquidBgDrawable glow = new LiquidBgDrawable(c);
        glow.start();
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                glow, new GlassPane(c, night, radiusPx)});
    }

    /**
     * 光影皮肤下的圆形按钮底（底部冻结/解冻那颗）：页面同色的冷调渐变 + 减浓玻璃盖面。
     *
     * <p>两处都跟面板不同：其一底色不用柔光层——四团柔光压进 48dp 的小圆里会全叠在一起，
     * 整颗被糊成一片白，比页面亮一大截；其二盖面倍率降到 0.42，否则面板那套
     * （#96 白 → #28 白 + 61% 高光）铺在小圆上同样是死白。现在保留的是
     * 「上亮下暗 + 左上高光 + 一圈细边」的玻璃结构，亮度与页面基本齐平。
     */
    public static android.graphics.drawable.Drawable glassFabBg(
            Context c, boolean night, float radiusPx) {
        // 底色只是一层和页面底部同色的冷调渐变，玻璃感靠 GlassPane 的白高光 + 细描边，
        // 不再往按钮里塞柔光（小圆会把柔光压缩成一整片白）；
        // 配色按皮肤分发（光影 / 冰霜 / 深海各自一套）
        int skin = Skin.get(c);
        // 与参考 APK 一致：默认皮肤（典藏 TREASURE）也走这套
        // GradientDrawable(fabBgTop/Bottom) + GlassPane(0.42f, fab=true) 玻璃层叠，
        // 不另造专用底；系统阴影由 applyFlowingFabBackdrop 的 elevation=0 关掉。
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{GlassPalettes.fabBgTop(skin, night),
                                GlassPalettes.fabBgBottom(skin, night)});
        base.setCornerRadius(radiusPx);
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                base, new GlassPane(c, night, radiusPx, 0.42f, true)});
    }

    // ---------- 光晕：透明底 + 光影式干净细边 ----------

    /** 面板/卡片那圈 1dp「边缘光」描边色：与设置页、快面板同一套取色。 */
    public static int panelEdgeStroke(Context c) {
        boolean night = Skin.night(c);
        int family = Skin.glassFamily(c);
        return family >= 0 ? GlassPalettes.paneStroke(family, night)
                : LiquidGlassBg.strokeTop(night);
    }

    /**
     * 给已有背景补一圈「边缘光」描边（设置页那种 1dp 细边）。
     * 半屏的选项单、详情弹窗原来只有一块平底，和设置页摆在一起明显缺一圈轮廓。
     */
    public static android.graphics.drawable.Drawable withPanelEdge(
            Context c, android.graphics.drawable.Drawable base, float radiusPx) {
        GradientDrawable edge = new GradientDrawable();
        edge.setShape(GradientDrawable.RECTANGLE);
        edge.setCornerRadius(radiusPx);
        edge.setColor(Color.TRANSPARENT);
        edge.setStroke(Math.max(1, Math.round(c.getResources().getDisplayMetrics().density)),
                panelEdgeStroke(c));
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{base, edge});
    }

    /** 光晕面板：模糊壁纸垫底 + 光影式细边盖面，圆角与 bg_dialog 一致。 */
    private static void applyLiquidGlassPanelBg(View v, boolean night) {
        Context c = v.getContext();
        float radius = promptRadius(c);
        // 光晕：设置页 / 快面板卡片与页面背景同色（深色 #0D1323、浅色冰蓝渐变），
        // 不走自绘层——同冰霜 / 深海，这台机器弹窗里自绘填充不上屏，只有
        // 系统 GradientDrawable 能稳定渲染；只留 1dp 细描边勾轮廓。
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        if (night) {
            g.setColor(LiquidGlassBg.bgTop(true));
        } else {
            g.setColors(new int[]{LiquidGlassBg.bgTop(false), LiquidGlassBg.bgBottom(false)});
            g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        }
        g.setStroke(Math.max(1, Math.round(c.getResources().getDisplayMetrics().density)),
                LiquidGlassBg.strokeTop(night));
        v.setBackground(g);
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 光晕底：卡片自己画一份「放大错位的模糊壁纸」垫底。
     * 不垫这层就会把弹窗后面的列表文字/图标一起透出来造成叠字；
     * 垫了之后玻璃里的色块与页面错开，才有「透过玻璃看」的层次。
     */
    public static android.graphics.drawable.Drawable liquidGlassLayerBg(
            Context c, boolean night, float radiusPx) {
        LiquidBgDrawable glow = new LiquidBgDrawable(c);
        glow.start();
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                glow, new LiquidGlassPane(c, night, radiusPx)});
    }

    /** 光晕圆形按钮：半透底 + 光影式细描边（小圆不能铺满高光）。 */
    public static android.graphics.drawable.Drawable liquidGlassFabBg(
            Context c, boolean night, float radiusPx) {
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{LiquidGlassBg.fabBgTop(night),
                                LiquidGlassBg.fabBgBottom(night)});
        base.setCornerRadius(radiusPx);
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                base, new LiquidGlassPane(c, night, radiusPx, true)});
    }

    /**
     * 「选择应用」页卡片：半透底 + 光影式细边，选中态压一层蓝。
     * 纯白卡片在模糊壁纸上会像贴纸，这里和页面同一套玻璃语言。
     */
    public static android.graphics.drawable.Drawable liquidGlassCardBg(
            Context c, boolean night, float radiusPx, boolean selected) {
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{LiquidGlassBg.fabBgTop(night),
                                LiquidGlassBg.fabBgBottom(night)});
        base.setCornerRadius(radiusPx);
        if (selected) {
            base.setColor(night ? 0x405B7FD0 : 0x60C7DEFF);
        }
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                base, new LiquidGlassPane(c, night, radiusPx)});
    }

    /** 液态皮肤的玻璃面板：液态色光垫底 + 半透明玻璃盖面，圆角与 bg_dialog 一致。 */
    private static void applyLiquidPanelBg(View v, int pct) {
        Context c = v.getContext();
        boolean night = Skin.night(c);
        float radius = promptRadius(c);
        // 玻璃本身不透明、窗口底在部分 ROM 上不画，所以液态必须叠进卡片自己的背景，
        // 否则只剩一层半透明玻璃 = 「直接透明了、没渲染」
        v.setBackground(liquidLayerBg(c, night, pct, radius));
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 玻璃层统一档位：只留一层薄雾保证文字可读，色光要明显透出来。
     * 夜间色团更饱和，多压一点点给浅色文字让路。
     */
    public static int liquidGlassPct(boolean night) {
        return night ? 22 : 12;
    }

    /**
     * 带皮肤判断的玻璃档位：经典是纯色底板，不能再叠白雾（会把 #F1F4F9 提亮 1~2 阶，
     * 偏离用户给的实物色），玻璃层直接透明，卡片底色就是 ClassicBg 的纯色。
     */
    public static int liquidGlassPct(Context c, boolean night) {
        if (Skin.classic(c)) {
            return 0;
        }
        return liquidGlassPct(night);
    }

    /**
     * 流光玻璃底：底层 LiquidBgDrawable（10fps 漂移）+ 上层半透明玻璃。
     * 圆角由调用方 clipToOutline 裁，这里两层都画满 bounds。
     */
    public static android.graphics.drawable.Drawable liquidLayerBg(
            Context c, boolean night, int glassPct, float radiusPx) {
        LiquidBgDrawable liquid = new LiquidBgDrawable(c);
        liquid.start();
        GradientDrawable glass = new GradientDrawable();
        glass.setShape(GradientDrawable.RECTANGLE);
        glass.setCornerRadius(radiusPx);
        glass.setColor(LiquidBgView.glassColor(c, night, glassPct));
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{liquid, glass});
    }

    /** AlertDialog 的确定/取消按钮统一蓝色，避免夜间主题下深底深字。 */
    private static void tintAlertButtons(View v) {
        if (v instanceof android.widget.Button) {
            ((android.widget.Button) v).setTextColor(color(v.getContext(), R.color.blue));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                tintAlertButtons(g.getChildAt(i));
            }
        }
    }

    /** 分组展开、动态重建都在布局之后发生：每次布局完都校一遍字色（幂等，只在颜色变化时动）。 */
    private static void hostTint(View v) {
        if (v.getTag(TAG_TINT_HOOKED) == null) {
            v.setTag(TAG_TINT_HOOKED, Boolean.TRUE);
            v.getViewTreeObserver().addOnGlobalLayoutListener(() -> tintTree(v));
        }
        v.post(() -> tintTree(v));
    }

    /**
     * 弹窗窗口底统一清成透明。
     * 液态皮肤的色光由卡片自己的 liquidLayerBg 承担（View 背景必画）；
     * 以前把色光挂在窗口底，会在卡片四周的阴影留白里露出一圈，看起来就是「边缘多了一层」。
     */
    public static void attachLiquidBg(Dialog dialog) {
        if (dialog == null || dialog.getWindow() == null) {
            return;
        }
        Window w = dialog.getWindow();
        View decor = w.getDecorView();
        if (decor != null) {
            stopLiquid(decor.getBackground());
            decor.setBackground(null);
        }
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    /** 切回默认皮肤时同样保证窗口底全透明（与 attachLiquidBg 现在同义，保留调用点）。 */
    public static void detachLiquidBg(Dialog dialog) {
        attachLiquidBg(dialog);
    }

    private static void stopLiquid(android.graphics.drawable.Drawable d) {
        if (d instanceof LiquidBgDrawable) {
            ((LiquidBgDrawable) d).stop();
        }
    }

    /** 记录 TextView 原始文字色，壁纸关掉时按原样还原。 */
    private static final int TAG_ORIG_TEXT_COLOR = 0x0A1B2C40;
    /** 布局监听只挂一次。 */
    private static final int TAG_TINT_HOOKED = 0x0A1B2C42;
    /** 图标原始 tint，壁纸关掉时还原。 */
    private static final int TAG_ORIG_TINT = 0x0A1B2C43;
    /**
     * 文字原本是哪一档（1=主色 2=次要色）。深浅色切换后 values 与 values-night 的主/次色
     * 可能都是深色，只比对颜色会把主色误判成次要色（表现为「名单为空」被压成浅灰）。
     */
    private static final int TAG_ORIG_ROLE = 0x0A1B2C44;
    private static final int TAG_ORIG_TINT_ROLE = 0x0A1B2C45;
    /** 状态值（已开启/已关闭等）的原始色：壁纸底上按「蓝色=开 / 灰色=关」重新取色。 */
    private static final int TAG_ORIG_VALUE_COLOR = 0x0A1B2C46;
    private static final int ROLE_PRIMARY = 1;
    private static final int ROLE_SECONDARY = 2;

    /** 普通页面（选择应用等）：开了同步全局时按壁纸明暗统一文字/图标色。 */
    public static void tintPage(View root) {
        tintTree(root);
    }

    /** 一次取好壁纸与明暗度，整棵树共用。 */
    private static void tintTree(View root) {
        Context c = root.getContext();
        // 流光皮肤下自定义壁纸被忽略：底是色光玻璃，若还按看不见的壁纸反色，
        // 浅色流光会被反成白字（深色流光反而看着正常）
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        tintForWallpaper(root, c, bmp, WallpaperSource.globalBrightness(c));
    }

    /** 状态值被业务代码改写后调用：清掉旧快照，下次布局按新语义重新反色。 */
    public static void resetValueTint(TextView tv) {
        if (tv == null) {
            return;
        }
        tv.setTag(TAG_ORIG_VALUE_COLOR, null);
        tv.post(() -> tintTree(tv));
    }

    /** 按壁纸明暗统一切换正文/次要文字色（只换主题主/次文字色，蓝色等的强调色保持原样）；
     * 没有壁纸底时还原成原始色。
     */
    private static void tintForWallpaper(View v, Context c, android.graphics.Bitmap bmp, int dim) {
        // 圆形标识底跟着壁纸明暗换色，和图标反衬，避免「深底深标」看不见
        if ("ok_badge".equals(v.getTag())) {
            v.setBackground(okBadgeBg(c));
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            // 状态值（已开启/已关闭）配色只认 okValueColor 口径：壁纸/还原都不能改它别的语义，
            // 但压在壁纸底上必须跟着反色，否则深壁纸下「已关闭」的灰字直接看不见。
            if ("ok_val".equals(tv.getTag())) {
                int cur = tv.getCurrentTextColor();
                Object savedVal = tv.getTag(TAG_ORIG_VALUE_COLOR);
                if (!(savedVal instanceof Integer)) {
                    savedVal = cur;
                    tv.setTag(TAG_ORIG_VALUE_COLOR, cur);
                }
                int origVal = (Integer) savedVal;
                int target = origVal;
                if (bmp != null) {
                    // 蓝色代表「开」，反成壁纸高对比色；灰色代表「关」，反成次要色
                    target = origVal == color(c, R.color.blue)
                            ? wallpaperFg(bmp, dim)
                            : wallpaperFgSecondary(bmp, dim);
                }
                if (cur != target) {
                    tv.setTextColor(target);
                }
                return;
            }
            Object saved = tv.getTag(TAG_ORIG_TEXT_COLOR);
            if (!(saved instanceof Integer)) {
                int cur = tv.getCurrentTextColor();
                saved = cur;
                tv.setTag(TAG_ORIG_TEXT_COLOR, saved);
                // 首次记录时把「主色 / 次要色」的语义一起记住，后续不再靠颜色值比对
                Object role = tv.getTag(TAG_ORIG_ROLE);
                if (!(role instanceof Integer)) {
                    int r = cur == color(c, R.color.text_primary) ? ROLE_PRIMARY
                            : (cur == color(c, R.color.text_secondary) ? ROLE_SECONDARY : 0);
                    if (r != 0) {
                        tv.setTag(TAG_ORIG_ROLE, r);
                    }
                }
            }
            int orig = (Integer) saved;
            int target = orig;
            if (bmp != null) {
                Object roleObj = tv.getTag(TAG_ORIG_ROLE);
                int role = roleObj instanceof Integer ? (Integer) roleObj : 0;
                if (role == ROLE_PRIMARY) {
                    target = wallpaperFg(bmp, dim);
                } else if (role == ROLE_SECONDARY) {
                    target = wallpaperFgSecondary(bmp, dim);
                }
            }
            if (tv.getCurrentTextColor() != target) {
                tv.setTextColor(target);
            }
        } else if (v instanceof ImageView) {
            // 左侧小图标这类用 tint 上色的图标，也一起跟随壁纸
            ImageView iv = (ImageView) v;
            android.content.res.ColorStateList tint = iv.getImageTintList();
            if (tint != null) {
                int cur = tint.getDefaultColor();
                Object savedTint = iv.getTag(TAG_ORIG_TINT);
                if (!(savedTint instanceof Integer)
                        && (cur == color(c, R.color.text_primary)
                        || cur == color(c, R.color.text_secondary))) {
                    iv.setTag(TAG_ORIG_TINT, cur);
                    iv.setTag(TAG_ORIG_TINT_ROLE, cur == color(c, R.color.text_primary)
                            ? ROLE_PRIMARY : ROLE_SECONDARY);
                    savedTint = cur;
                }
                if (savedTint instanceof Integer) {
                    int orig = (Integer) savedTint;
                    int target = orig;
                    if (bmp != null) {
                        Object tintRoleObj = iv.getTag(TAG_ORIG_TINT_ROLE);
                        int role = tintRoleObj instanceof Integer ? (Integer) tintRoleObj : 0;
                        if (role == ROLE_PRIMARY) {
                            target = wallpaperFg(bmp, dim);
                        } else if (role == ROLE_SECONDARY) {
                            target = wallpaperFgSecondary(bmp, dim);
                        }
                    }
                    if (cur != target) {
                        iv.setImageTintList(android.content.res.ColorStateList.valueOf(target));
                    }
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                tintForWallpaper(g.getChildAt(i), c, bmp, dim);
            }
        }
    }

    /**
     * 富文本（加粗标题、更新日志版本号等）在壁纸底上的主色：
     * 开了同步全局就按壁纸明暗自动取白/黑，否则用主题主色；构建富文本时直接用它。
     */
    public static int wpPrimary(Context c) {
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        return bmp == null ? color(c, R.color.text_primary)
                : wallpaperFg(bmp, WallpaperSource.globalBrightness(c));
    }

    /** 富文本在壁纸底上的次要色：与主色同一套明暗判断。 */
    public static int wpSecondary(Context c) {
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        return bmp == null ? color(c, R.color.text_secondary)
                : wallpaperFgSecondary(bmp, WallpaperSource.globalBrightness(c));
    }

    /** 弹窗卡片是否已套过阴影壳（避免重复 wrap）。 */
    private static final int TAG_SHADOW_SHELL = 0x0A1B2C3F;

    /**
     * 与设置面板同款的弹窗阴影：把弹窗内容卡片包进带 12dp 留白的壳里（上下左右一致），
     * 卡片本体按圆角画 elevation 阴影；窗口底改成透明，阴影才画得出来。
     * 返回留白宽度（px），调用方按 width + pad * 2 设窗口宽度、height + pad * 2 设窗口高度。
     */
    public static int wrapShadow(Dialog dialog) {
        Context c = dialog.getContext();
        int pad = dp(c, 12);
        Window w = dialog.getWindow();
        if (w == null) {
            return pad;
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return pad;
        }
        View content = decor.findViewById(android.R.id.content);
        View card = content;
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            card = ((ViewGroup) content).getChildAt(0);
        }
        if (card == null || !(card.getParent() instanceof ViewGroup)) {
            return pad;
        }
        if (card.getTag(TAG_SHADOW_SHELL) == null) {
            ViewGroup parent = (ViewGroup) card.getParent();
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            int childHeight = lp != null && lp.height == ViewGroup.LayoutParams.MATCH_PARENT
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            parent.removeView(card);
            FrameLayout shell = new FrameLayout(c);
            shell.setClipChildren(false);
            shell.setClipToPadding(false);
            shell.setPadding(pad, pad, pad, pad);
            shell.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, childHeight));
            if (lp != null) {
                parent.addView(shell, lp);
            } else {
                parent.addView(shell, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            card.setTag(TAG_SHADOW_SHELL, Boolean.TRUE);
            // 窗口底透明，阴影才能画到窗口里
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        boolean night = (c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        card.setElevation(dp(c, night ? 18 : 10));
        // 只要四周淡淡的环境阴影：点光源阴影（主要落在下方，底部会比顶部明显）不要
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            card.setOutlineSpotShadowColor(Color.TRANSPARENT);
        }
        return pad;
    }

    /**
     * 半屏形态：把弹窗整体抬到面板上沿之上（limitY 为面板上沿的屏幕 y），
     * 先等首帧量到真实高度再定位；上方空间不够时收高度，绝压住下面的半屏列表。
     */
    public static void keepAboveBottomLimit(Dialog dialog, int limitY,
                                            int statusBarInset, int gapPx) {
        if (dialog == null || limitY <= 0) {
            return;
        }
        Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        decor.post(() -> {
            int h = decor.getHeight();
            if (h <= 0) {
                return;
            }
            int avail = limitY - gapPx - statusBarInset;
            WindowManager.LayoutParams lp = w.getAttributes();
            if (h > avail && avail > dp(decor.getContext(), 170)) {
                lp.height = avail;
                h = avail;
            }
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = Math.max(0, avail - h);
            w.setAttributes(lp);
        });
    }

    /**
     * 失败/短提示小弹窗：比系统 AlertDialog 更窄，圆角卡片，按钮只有一句。
     * 冻结失败、解冻失败、打开失败这类提示统一用它。
     */
    public static android.app.AlertDialog smallDialog(Context c, String title,
                                                      CharSequence message, String button) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        applyDialogBg(card);
        int pad = dp(c, 16);
        card.setPadding(pad, dp(c, 14), pad, dp(c, 6));
        card.addView(text(c, title, 14, TEXT_PRIMARY, true));
        if (message != null && message.length() > 0) {
            TextView m = text(c, message, 12, TEXT_SECONDARY, false);
            m.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(c, 8);
            card.addView(m, mlp);
        }
        TextView b = text(c, button, 12, BLUE, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        android.util.TypedValue ripple = new android.util.TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            b.setBackgroundResource(ripple.resourceId);
        }
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 32));
        blp.gravity = Gravity.END;
        blp.topMargin = dp(c, 4);
        card.addView(b, blp);

        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(c)
                .setView(card).create();
        b.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        int screen = c.getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(screen - dp(c, 72), dp(c, 280));
        roundDialogWidth(dialog, card, width, ViewGroup.LayoutParams.WRAP_CONTENT);
        return dialog;
    }

    /**
     * 标准 AlertDialog 的圆角兜底：系统内容面板自带一张不透明方角底，会把主题里
     * bg_dialog 的圆角盖住。这里把窗口底清空，内容面板换成同一张 bg_dialog，并按
     * 同一个圆角裁切，内部按钮的底与触感也一起收进圆角。
     * 需在 {@link Dialog#show()} 之后调用。
     */
    public static void roundAlertDialog(Dialog dialog) {
        // 统一规矩（用户 15:54）：所有弹窗点空白处都不许消失，只认按钮或返回手势。
        // 放在最前面，窗口还没挂上也要先把这条定下来。
        dialog.setCanceledOnTouchOutside(false);
        Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        // 液态先铺色光窗口底；非液态才清成全透明（避免把已铺的色光盖掉）
        if (Skin.flowing(dialog.getContext())) {
            attachLiquidBg(dialog);
        } else {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        // 遮罩/状态栏图标统一按长按图标弹窗口径（2026-12-10 用户要求所有弹窗一致）
        // 已改由页面 scrim 压暗的弹窗不再补窗口 dim（dim 会把状态栏图标刷白，见 dimDialogSafe）
        if (!isDimHandled(dialog)) {
            dimLikeSheet(w);
        }
        barIconsLikeSheet(w);
        View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        View content = decor.findViewById(android.R.id.content);
        View panel = content;
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            panel = ((ViewGroup) content).getChildAt(0);
        } else if (panel == null && decor instanceof ViewGroup
                && ((ViewGroup) decor).getChildCount() > 0) {
            // 个别 ROM 的对话框没有 android.R.id.content，退一格用 decor 的第一个子 View
            panel = ((ViewGroup) decor).getChildAt(0);
        }
        if (panel == null) {
            return;
        }
        applyDialogBg(panel);
        // 系统 AlertDialog 的标题用的是平台主题色，不是我们的 text_primary：
        // 壁纸反色按「主色/次要色」识别，认不出它就一直黑字压在深壁纸上。
        // 这里先归一到主题主色并清掉旧快照，之后的统一下发就能正常反色。
        int titleId = panel.getResources().getIdentifier("alertTitle", "id", "android");
        View alertTitle = titleId != 0 ? panel.findViewById(titleId) : null;
        if (alertTitle instanceof TextView) {
            alertTitle.setTag(TAG_ORIG_TEXT_COLOR, null);
            alertTitle.setTag(TAG_ORIG_ROLE, null);
            TextView at = (TextView) alertTitle;
            at.setTextColor(color(panel.getContext(), R.color.text_primary));
            // 所有系统 AlertDialog 的标题统一成「执行模式-切换模式」弹窗口径：15sp 加粗
            at.setTextSize(15);
            at.setTypeface(at.getTypeface(), android.graphics.Typeface.BOLD);
        }
        applyUiFontScale(panel);
        // 系统 AlertDialog 的按钮色不跟随我们的主题：夜间会变成深底深字，统一改成蓝色
        final View tintPanel = panel;
        tintAlertButtons(tintPanel);
        tintPanel.post(() -> tintAlertButtons(tintPanel));
        final int radius = promptRadius(panel.getContext());
        panel.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        panel.setClipToOutline(true);
        autoHideSettings(dialog);
    }

    /**
     * pm 失败原因归类：弹框/提示只给人话短句，完整原始输出只进日志，绝不贴栈。
     * 两类 ROM 拦截（小米核心组件、系统应用）单独识别，其余统一短句。
     * 单条、批量、快捷方式批处理共用这一份口径。
     */
    /** 停用与降级通道（pm suspend）都被本机拒绝时的一句兜底：只在这里出现，不贴原始输出。 */
    public static final String NO_FREEZE_CHANNEL = "本机既不允许停用也不允许暂停，无法冻结";

    public static String pmReason(com.jin.freeze.core.PrivShell.Result r, boolean freeze) {
        String out = r == null || r.out == null ? "" : r.out.trim();
        android.util.Log.w("JinPm", (freeze ? "freeze" : "unfreeze") + " failed: code="
                + (r == null ? -1 : r.code) + " timeout=" + (r != null && r.timeout) + "\n" + out);
        return pmReason(out, freeze);
    }

    /** 纯文本版本：批量脚本按包切出来的输出走这里。返回值是一句可直接拼到应用名后面的原因。 */
    public static String pmReason(String out, boolean freeze) {
        String low = out == null ? "" : out.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("cannot disable miui core packages")) {
            return "属小米核心组件，系统禁止停用，无法冻结";
        }
        if (low.contains("cannot disable system packages")) {
            return "本机系统不允许停用系统应用，无法冻结";
        }
        if (low.contains("securityexception") || low.contains("permission denial")) {
            return freeze ? "系统拒绝停用（ROM 限制），无法冻结" : "系统拒绝启用（ROM 限制），无法解冻";
        }
        if (low.contains("timed out") || low.contains("timeout")) {
            return "执行超时，请重试";
        }
        if (low.contains("unknown package") || low.contains("not found")) {
            return "系统里找不到该应用";
        }
        return freeze ? "停用未生效，可能被系统限制" : "启用未生效，可能被系统限制";
    }

    /** 暂停通道的失败原因：不提「停用」，避免 Dhizuku 下误导成启用/停用问题。 */
    public static String suspendReason(String out) {
        String low = out == null ? "" : out.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("timed out") || low.contains("timeout")) {
            return "执行超时，请重试";
        }
        if (low.contains("unknown package") || low.contains("not found")) {
            return "系统里找不到该应用";
        }
        if (low.contains("denied") || low.contains("security")
                || low.contains("permission") || low.contains("not authorized")) {
            return "系统拒绝暂停（权限不足）";
        }
        return "系统拒绝暂停（ROM 限制）";
    }

    public static int color(Context c, int id) {
        return ContextCompat.getColor(c, id);
    }

    public static int white() {
        return Color.WHITE;
    }
}
