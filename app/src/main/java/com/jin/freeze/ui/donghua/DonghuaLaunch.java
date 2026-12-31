package com.jin.freeze.ui.donghua;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import com.jin.freeze.R;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * 2.10.63-donghua：把 IceBox 3.30.14 M 的「打开冰箱」启动动画链路接到凚的半屏面板。
 *
 * <p>只由 {@code FreezeListActivity} / {@code FreezePanelActivity} / {@code LaunchActivity}
 * 的几个明确钩子调用；不修改凚原有视图层级、数据与冻结逻辑。
 *
 * <p>逐项对应（详见项目根 DONGHUA_PORT.md）：
 * <ol>
 *   <li><b>整窗上滑</b>：IceBox L.m.onCreate 的
 *       {@code overridePendingTransition(swipe_in_main, swipe_out_main)} →
 *       凚 res/anim/jin_donghua_slide_in_up.xml / slide_out_up.xml；</li>
 *   <li><b>外侧遮蔽罩</b>：IceBox L.j.onStart 的 API31+ 16dp 背景模糊 + dim 0.2
 *       （低版本 dim 0.36）→ 凚 panel_scrim 改成同色 + 窗口 blurBehindRadius 16dp；</li>
 *   <li><b>800ms 后飘雪</b>：IceBox L.m.N0 + Q0 →
 *       {@link #onSetupPanel} 里对 {@link DonghuaSnowflakeView} 调 scheduleReveal(800)；</li>
 *   <li><b>暖启动复用</b>：IceBox singleTask 复用无窗口过渡 → 凚 onNewIntent 时用
 *       decor translationY 0.75×屏高 → 0 补播同款上滑（200ms decelerate）；</li>
 *   <li><b>收起</b>：用与入场相反的整窗下滑（slide_in_top + slide_out_down）
 *       替换 2.10.62 的“压黑再结束”。</li>
 * </ol>
 */
public final class DonghuaLaunch {

    /** 记录每扇窗口最近一次下发的 blurBehindRadius，避免重复写属性触发系统重放模糊动画。 */
    private static final WeakHashMap<Window, Integer> APPLIED_BLUR_BEHIND = new WeakHashMap<>();
    private static final WeakHashMap<Window, Integer> APPLIED_BG_BLUR = new WeakHashMap<>();

    private DonghuaLaunch() {
    }

    /** 半屏 onCreate -> setupPanel 末尾：启动 800ms 延迟雪花；同时套用冰箱遮罩。 */
    public static void onSetupPanel(Activity activity) {
        if (!DonghuaConfig.ENABLED || activity == null) {
            return;
        }
        DonghuaSnowflakeView snow = findSnowflake(activity);
        if (snow != null) {
            snow.scheduleReveal(DonghuaConfig.SNOWFLAKE_DELAY_MS);
        }
    }

    /**
     * 对应 2.10.62 的 playIntro()（donghua 版）。
     *
     * <p>2026-12-17 对照冰箱真机录屏后改：冰箱半屏列表**不做整窗上滑**——它是蓝色欢迎
     * Splash 卡先铺满整窗，半屏面板直接叠上来（列表一开始就在底部最终位置），然后 Splash
     * 蓝色底板淡出露出模糊桌面。整窗上滑会与系统启动卡动画叠加成白板/灰块，已废弃。
     *
     * <p>这里只做两件事：把 DecorView 位移归零；冷启动（replay=false）挂一次首帧绘制监听，
     * 面板真正上屏后通知 {@link DonghuaSplashActivity} 开始淡出。
     */
    public static void playIntro(Activity activity, boolean replay) {
        if (!DonghuaConfig.ENABLED || activity == null) {
            return;
        }
        Window window = activity.getWindow();
        View decor = window == null ? null : window.getDecorView();
        if (decor == null) {
            return;
        }
        decor.setTranslationY(0f);
        if (replay) {
            return;
        }
        final View target = decor;
        // 第三版（对照冰箱 f_031/f_034 取样）：冰箱在蓝色欢迎卡还在时，顶部蓝色保持
        // 原始亮蓝 RGB(47,114,181)，并没有被面板的 20% 黑罩压暗；直到蓝色淡出才一起进入
        // 压暗的模糊桌面。凚的压暗是 panel_scrim 视图（不是系统 dim 层），会直接盖在
        // Splash 蓝底上把它压成暗蓝灰，所以这里先让 panel_scrim 透明，等面板首帧、
        // Splash 开始淡出时再同步 230ms 淡入压暗。
        final View scrim = activity.findViewById(R.id.panel_scrim);
        // 面板内容区默认在状态栏下方，panel_scrim 只盖到状态栏下沿，顶部状态栏那一条会
        // 漏出没压暗的清晰/模糊桌面，和下面形成一条横缝。这里在 DecorView 顶部补一条等宽
        // 同色的状态栏遮罩，和 panel_scrim 同步 alpha，让状态栏区域与下面完全一致。
        final View statusScrim = ensureStatusScrim(activity);
        boolean hasSplash = sSplashCallback != null && sSplashCallback.get() != null;
        if (hasSplash) {
            if (scrim != null) {
                scrim.animate().cancel();
                scrim.setAlpha(0f);
            }
            if (statusScrim != null) {
                statusScrim.animate().cancel();
                statusScrim.setAlpha(0f);
            }
        } else if (statusScrim != null) {
            statusScrim.animate().cancel();
            statusScrim.setAlpha(1f);
        }
        target.getViewTreeObserver().addOnDrawListener(new ViewTreeObserver.OnDrawListener() {
            private boolean fired;

            @Override
            public void onDraw() {
                if (fired) {
                    return;
                }
                fired = true;
                // 本帧画完再移除监听并回调，保证面板像素真的已上屏
                final ViewTreeObserver.OnDrawListener self = this;
                target.post(new Runnable() {
                    @Override
                    public void run() {
                        ViewTreeObserver vto = target.getViewTreeObserver();
                        if (vto.isAlive()) {
                            vto.removeOnDrawListener(self);
                        }
                        final long revealDelay = panelRevealDelayMs();
                        Runnable reveal = new Runnable() {
                            @Override
                            public void run() {
                                if (scrim != null && scrim.getAlpha() < 1f) {
                                    scrim.animate()
                                            .alpha(1f)
                                            .setDuration(DonghuaConfig.SPLASH_FADE_MS)
                                            .setInterpolator(new DecelerateInterpolator())
                                            .start();
                                }
                                if (statusScrim != null && statusScrim.getAlpha() < 1f) {
                                    statusScrim.animate()
                                            .alpha(1f)
                                            .setDuration(DonghuaConfig.SPLASH_FADE_MS)
                                            .setInterpolator(new DecelerateInterpolator())
                                            .start();
                                }
                                notifyPanelFirstDraw();
                            }
                        };
                        if (revealDelay > 0L) {
                            target.postDelayed(reveal, revealDelay);
                        } else {
                            reveal.run();
                        }
                    }
                });
            }
        });
    }

    /** 当前等待面板首帧的欢迎 Splash（最多一个）。 */
    private static WeakReference<SplashHost> sSplashCallback;

    /** 承载欢迎 Splash 的页面（LaunchActivity 直接承载，或旧的独立 SplashActivity）。 */
    public interface SplashHost {
        void onPanelFirstDraw();

        /** 面板首帧已画出后，是否需要等欢迎页补足最短展示时间再开始淡出。 */
        default long panelRevealDelayMs() {
            return 0L;
        }
    }

    /** 由欢迎 Splash 启动面板前登记。 */
    public static void setSplashCallback(SplashHost splash) {
        sSplashCallback = splash == null ? null : new WeakReference<>(splash);
    }

    public static void clearSplashCallback(SplashHost splash) {
        WeakReference<SplashHost> ref = sSplashCallback;
        if (ref != null && ref.get() == splash) {
            sSplashCallback = null;
        }
    }

    private static long panelRevealDelayMs() {
        SplashHost splash = sSplashCallback == null ? null : sSplashCallback.get();
        return splash == null ? 0L : Math.max(0L, splash.panelRevealDelayMs());
    }

    /** 面板首帧已绘制：通知欢迎 Splash 开始 230ms 淡出。 */
    private static void notifyPanelFirstDraw() {
        SplashHost splash = sSplashCallback == null ? null : sSplashCallback.get();
        if (splash != null) {
            splash.onPanelFirstDraw();
        }
    }

    /**
     * 外侧遮罩（半屏列表上方那块“遮蔽罩”）：
     * IceBox L.j.onStart -> API31+ setBackgroundBlurRadius(16dp) + blurBehindRadius(16dp) +
     * dimAmount=0.2；否则 dimAmount=0.36。
     *
     * <p>凚的 Theme.Jin.Panel 关了 backgroundDimEnabled，沿用现有 panel_scrim 视图来画那层
     * 20%/36% 的黑色压暗；窗口级 blur 直接下发给 WindowManager，与 IceBox 完全一致。
     */
    public static void applyBackdrop(Activity activity) {
        applyBackdrop(activity, false);
    }

    /**
     * @param pauseBlur 熄屏解锁回来的过渡期（2.10.62 的 blurPausedForUnlock）为 true：
     *                  仍刷新压暗色，但不重压窗口模糊，避免 HyperOS 把整屏模糊重放一遍。
     */
    public static void applyBackdrop(Activity activity, boolean pauseBlur) {
        // 兼容旧调用：保持冰箱默认 16dp + 20%/36% 压暗
        boolean blurOn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        float dim = blurOn ? DonghuaConfig.DIM_AMOUNT_BLUR_ON : DonghuaConfig.DIM_AMOUNT_BLUR_OFF;
        int dimColor = Math.round(Math.max(0f, Math.min(1f, dim)) * 255f) << 24;
        applyBackdrop(activity, pauseBlur, dimColor,
                activity == null ? 0 : dp(activity, DonghuaConfig.BLUR_RADIUS_DP));
    }

    /**
     * 2.10.63-donghua：使用调用方按“半屏外侧透明度”滑块算好的压暗色与模糊半径，
     * 让面板半屏状态下的滑块拖动实时生效（压暗与模糊一起变）。
     */
    public static void applyBackdrop(Activity activity, boolean pauseBlur, int dimColor, int radiusPx) {
        if (!DonghuaConfig.ENABLED || activity == null) {
            return;
        }
        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        boolean blurOn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
        View scrim = activity.findViewById(R.id.panel_scrim);
        if (scrim != null) {
            scrim.setBackgroundColor(dimColor);
        }
        View statusScrim = ensureStatusScrim(activity);
        if (statusScrim != null) {
            statusScrim.setBackgroundColor(dimColor);
        }
        if (!blurOn || pauseBlur) {
            return;
        }
        try {
            radiusPx = Math.max(0, radiusPx);
            WindowManager.LayoutParams attrs = window.getAttributes();
            boolean flagOn = (attrs.flags & WindowManager.LayoutParams.FLAG_BLUR_BEHIND) != 0;
            Integer last = APPLIED_BLUR_BEHIND.get(window);
            if (!flagOn || last == null || last != radiusPx) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                attrs = window.getAttributes();
                attrs.setBlurBehindRadius(radiusPx);
                window.setAttributes(attrs);
                APPLIED_BLUR_BEHIND.put(window, radiusPx);
            }
            Integer lastBg = APPLIED_BG_BLUR.get(window);
            if (lastBg == null || lastBg != radiusPx) {
                window.setBackgroundBlurRadius(radiusPx);
                APPLIED_BG_BLUR.put(window, radiusPx);
            }
        } catch (Throwable ignored) {
            // 个别 ROM 不支持窗口模糊：保留上面的压暗色即可
        }
    }

    /** 当前正在播关闭动画的 Activity，避免连点触发两次 finish。 */
    private static final WeakHashMap<Activity, Boolean> CLOSING = new WeakHashMap<>();

    /**
     * 收起：入场动画的逆向——整窗 DecorView 0 → +75% 屏高，config_shortAnimTime、加速；
     * 动画结束后再真正 finish，替换 2.10.62 的“压黑遮罩再结束”。
     * （同样不依赖 overridePendingTransition，因为 HyperOS 实测不播。）
     */
    public static void close(final Activity activity, final Runnable finishAction) {
        if (!DonghuaConfig.ENABLED || activity == null) {
            if (finishAction != null) {
                finishAction.run();
            }
            return;
        }
        if (Boolean.TRUE.equals(CLOSING.get(activity))) {
            return;
        }
        final Window window = activity.getWindow();
        final View decor = window == null ? null : window.getDecorView();
        if (decor == null) {
            finishNow(activity, finishAction);
            return;
        }
        CLOSING.put(activity, true);
        final int screenH = screenHeight(activity);
        final int duration = shortAnimTime(activity);
        decor.animate().cancel();
        decor.animate()
                .translationY(screenH * 0.75f)
                .setDuration(duration)
                .setInterpolator(new AccelerateInterpolator())
                .setListener(new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                        decor.animate().setListener(null);
                        CLOSING.remove(activity);
                        finishNow(activity, finishAction);
                    }
                })
                .start();
    }

    private static void finishNow(Activity activity, Runnable finishAction) {
        try {
            if (finishAction != null) {
                finishAction.run();
            }
        } finally {
            try {
                activity.overridePendingTransition(0, 0);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 离开前台：暂停飘雪推进，省电；不做重置。 */
    public static void onPause(Activity activity) {
        if (!DonghuaConfig.ENABLED || activity == null) {
            return;
        }
        DonghuaSnowflakeView snow = findSnowflake(activity);
        if (snow != null) {
            snow.pauseAnimation();
        }
    }

    /** 回到前台：从暂停位置继续飘雪。 */
    public static void onResume(Activity activity) {
        if (!DonghuaConfig.ENABLED || activity == null) {
            return;
        }
        DonghuaSnowflakeView snow = findSnowflake(activity);
        if (snow != null) {
            snow.resumeAnimation();
        }
    }

    /** 窗口销毁：释放动画与位图缓存。 */
    public static void onDestroy(Activity activity) {
        if (activity == null) {
            return;
        }
        DonghuaSnowflakeView snow = findSnowflake(activity);
        if (snow != null) {
            snow.release();
        }
        Window window = activity.getWindow();
        if (window != null) {
            APPLIED_BLUR_BEHIND.remove(window);
            APPLIED_BG_BLUR.remove(window);
        }
    }

    /** DecorView 顶部“状态栏同色压暗条”的 tag，避免重复添加。 */
    private static final String STATUS_SCRIM_TAG = "donghua_status_scrim";

    /**
     * 面板内容区从状态栏下方开始，panel_scrim 盖不到状态栏那一条；在 DecorView 最上层补一条
     * 与 panel_scrim 同色、同高度（状态栏+挖孔）的遮罩，把状态栏区域和下面统一同步压暗。
     */
    private static View ensureStatusScrim(Activity activity) {
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return null;
            }
            View decor = window.getDecorView();
            if (decor == null) {
                return null;
            }
            View existing = decor.findViewWithTag(STATUS_SCRIM_TAG);
            if (existing != null) {
                return existing;
            }
            int top = statusInsetPx(activity);
            if (top <= 0) {
                return null;
            }
            View v = new View(activity);
            v.setTag(STATUS_SCRIM_TAG);
            v.setClickable(false);
            v.setFocusable(false);
            v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, top, android.view.Gravity.TOP);
            ((ViewGroup) decor).addView(v, lp);
            return v;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int statusInsetPx(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                android.view.WindowInsets ins = activity.getWindowManager()
                        .getCurrentWindowMetrics().getWindowInsets();
                int top = ins.getInsetsIgnoringVisibility(
                        android.view.WindowInsets.Type.statusBars()
                                | android.view.WindowInsets.Type.displayCutout()).top;
                if (top > 0) {
                    return top;
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            int id = activity.getResources().getIdentifier(
                    "status_bar_height", "dimen", "android");
            if (id > 0) {
                return activity.getResources().getDimensionPixelSize(id);
            }
        } catch (Throwable ignored) {
        }
        return Math.round(24f * activity.getResources().getDisplayMetrics().density);
    }

    private static DonghuaSnowflakeView findSnowflake(Activity activity) {
        try {
            View v = activity.findViewById(R.id.donghua_snowflake);
            return v instanceof DonghuaSnowflakeView ? (DonghuaSnowflakeView) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 与 IceBox L.j.x0() 同一口径的窗口高度：优先当前 window metrics，退回 decor/资源。 */
    public static int screenHeight(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Rect b = activity.getWindowManager().getCurrentWindowMetrics().getBounds();
                if (b != null && b.height() > 0) {
                    return b.height();
                }
            } catch (Throwable ignored) {
            }
        }
        Window w = activity.getWindow();
        View decor = w == null ? null : w.getDecorView();
        if (decor != null && decor.getHeight() > 0) {
            return decor.getHeight();
        }
        return activity.getResources().getDisplayMetrics().heightPixels;
    }

    /** 系统 @android:integer/config_shortAnimTime，取不到退回 200ms。 */
    public static int shortAnimTime(Activity activity) {
        try {
            int v = activity.getResources().getInteger(android.R.integer.config_shortAnimTime);
            if (v > 0) {
                return v;
            }
        } catch (Throwable ignored) {
        }
        return DonghuaConfig.WINDOW_ANIM_MS_FALLBACK;
    }

    private static int dp(Activity activity, float dp) {
        return Math.round(dp * activity.getResources().getDisplayMetrics().density);
    }
}