package com.jin.freeze.core;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.view.animation.DecelerateInterpolator;
import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * 隐私模式的锁：逐条照抄冰箱 com.catchingnow.icebox（2026-12-11）。
 *
 * <p>对应冰箱源码：
 * <ul>
 *   <li>{@code f0.m0}       —— 认证封装：BiometricPrompt + 认证器 33023 + 10 秒内存计时；</li>
 *   <li>{@code L.n}         —— 页面基类：onResume 判锁 / 加 FLAG_SECURE，onPause 记时；</li>
 *   <li>{@code LockPanelView} + {@code view_lock_panel.xml} —— 锁罩：半透明黑
 *       ({@code #60000000}) + 距顶 20%、80dp 指纹图标 + 下方提示文字；</li>
 *   <li>{@code LockPanelView.m()} —— 解锁动画：罩子淡出上移、内容淡入。</li>
 * </ul>
 *
 * <p>凚与冰箱的差别只有一处：中间图标按用户要求用<b>锁头</b>而不是指纹。
 * 其余（半透明透出壁纸、认证器组合、PromptInfo、10 秒计时点、解锁动画）全部一致。
 *
 * <p>白名单：真正「不露内容」的静默入口 —— {@code QuickLaunchActivity}（桌面快捷方式）、
 * {@code AppFreezeActivity}（一键冻结）与入口壳 {@code LaunchActivity}，与更新日志一致。
 */
public final class AppLock {

    /** 当前盖在各页面上的锁罩（每个活动一个）。 */
    private static final List<View> COVERS = new ArrayList<>();

    /** 正在弹验证框的活动，避免重复弹。 */
    private static Activity prompting;

    /** 冰箱 f0.m0 的认证器组合：BIOMETRIC_WEAK | DEVICE_CREDENTIAL = 0x80FF = 33023。 */
    private static final int AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK
            | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    private AppLock() {
    }

    /** 静默入口：不露列表内容，按更新日志「快捷方式无需验证」放行。 */
    private static boolean silent(Activity a) {
        if (a instanceof com.jin.freeze.ui.QuickLaunchActivity) {
            return true;
        }
        String n = a.getClass().getSimpleName();
        return "AppFreezeActivity".equals(n) || "LaunchActivity".equals(n);
    }

    /**
     * 页面回到前台时调用（BaseActivity.onResume）。等价于冰箱 {@code L.n.onResume}：
     * <ol>
     *   <li>锁开着就给窗口加 {@code FLAG_SECURE}（最近任务拍不到内容）；</li>
     *   <li>开关开且距上次离开超过宽限（默认 10 秒）就盖锁罩 + 弹验证。</li>
     * </ol>
     */
    public static void onActivityResumed(final Activity a) {
        boolean on = PrivacyGate.enabled(a);
        if (on) {
            a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        if (silent(a) || !PrivacyGate.needVerify(a)) {
            return;
        }
        // 已经盖过罩的就不再重复弹（比如验证框开着时 onResume 又走一遍）
        View content = a.findViewById(android.R.id.content);
        if (content instanceof ViewGroup && ((ViewGroup) content).getTag() != null) {
            return;
        }
        cover(a);
        // 不能在 onResume 当场弹：这一刻 FragmentManager 还不能提交事务，
        // BiometricPrompt 会立刻回 ERROR_CANCELED。挪到下一帧（冰箱是 post）。
        a.getWindow().getDecorView().post(new Runnable() {
            @Override
            public void run() {
                if (!a.isFinishing() && prompting != a) {
                    prompt(a);
                }
            }
        });
    }

    /** 页面离开时调用（BaseActivity.onPause）。等价于冰箱 {@code L.n.onPause -> m0.k()}：记时。 */
    public static void onActivityPaused(Activity a) {
        // 静默入口不刷新宽限期：它们放行是因为「本身不露内容」，但紧随其后打开的
        // 设置页 / 快面板若因此被当成「刚验证过」，隐私模式在这两页上就等于没开
        // （2026-12-14 用户反馈「设置页、快面板不隐藏」）。宽限期只从真正的内容页算。
        if (silent(a)) {
            return;
        }
        if (PrivacyGate.enabled(a)) {
            PrivacyGate.mark();
        }
    }

    /** 弹验证框；失败 / 取消时留在锁罩上（冰箱行为），用户可再点图标重试。 */
    private static void prompt(final Activity a) {
        if (!(a instanceof FragmentActivity)) {
            // 非 AppCompat 页面（极少）：保守起见把罩子摘掉，不让用户卡死
            removeCover(a);
            return;
        }
        prompting = a;
        startPrompt((FragmentActivity) a, new Runnable() {
            @Override
            public void run() {
                prompting = null;
                PrivacyGate.mark();       // 冰箱 m0.i()：认证成功记时
                unlockAnimate(a);          // 冰箱 LockPanelView.m() 的淡出动画
            }
        }, new Runnable() {
            @Override
            public void run() {
                prompting = null;
                // 取消 / 失败：保持锁罩，用户点图标或提示文字可再次验证
            }
        });
    }

    /** 弹指纹 / 图案 / PIN（冰箱同款 PromptInfo：标题就是 app 名，无副标题）。 */
    private static void startPrompt(final FragmentActivity a, final Runnable onOk,
                                    final Runnable onAbort) {
        BiometricPrompt.PromptInfo info;
        try {
            BiometricPrompt.PromptInfo.Builder b = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle("已在凚开启隐私模式")
                    .setConfirmationRequired(false);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                b.setAllowedAuthenticators(AUTHENTICATORS);
            } else {
                b.setDeviceCredentialAllowed(true);
            }
            info = b.build();
        } catch (Throwable t) {
            onAbort.run();
            return;
        }
        try {
            BiometricPrompt bp = new BiometricPrompt(a,
                    ContextCompat.getMainExecutor(a),
                    new BiometricPrompt.AuthenticationCallback() {
                        private boolean done;

                        @Override
                        public void onAuthenticationSucceeded(
                                BiometricPrompt.AuthenticationResult result) {
                            if (done) {
                                return;
                            }
                            done = true;
                            onOk.run();
                        }

                        @Override
                        public void onAuthenticationError(int code, CharSequence msg) {
                            if (done) {
                                return;
                            }
                            done = true;
                            onAbort.run();
                        }
                    });
            bp.authenticate(info);
        } catch (Throwable t) {
            onAbort.run();
        }
    }

    /** 锁罩颜色：与冰箱 @color/black_overlay 一致，#60000000（37.5% 黑，透出壁纸）。 */
    public static final int SCRIM = 0x60000000;

    /** 盖罩前的窗口状态（dimAmount / blurRadius），解锁时按原值还原，别破坏页面自己的模糊档位。 */
    private static final java.util.WeakHashMap<Activity, float[]> SAVED_WINDOW =
            new java.util.WeakHashMap<>();

    /**
     * 每个页面的锁罩 View。
     *
     * <p>锁罩<strong>挂在 DecorView</strong>、不是 {@code android.R.id.content}：半屏浮层的
     * content 会被窗口 inset 顶到状态栏下方，挂在 content 上的罩子盖不到状态栏那条，
     * 于是「状态栏一色、锁罩一色」（2026-12-11 20:24 反馈）。挂 DecorView 才能整窗覆盖，
     * 和冰箱 {@code activity_main.xml} 里 {@code match_parent} 的 LockPanelView 等价。
     */
    private static final java.util.WeakHashMap<Activity, View> COVER_OF =
            new java.util.WeakHashMap<>();

    /**
     * 冰箱 {@code L/j.onStart} 的遮蔽罩做法：整窗 dim + 系统级背景模糊（16dp）。
     *
     * <p>关键差别：模糊和压暗是<strong>系统对「窗口后面的一切」一次性合成</strong>的，
     * 状态栏、列表、导航区天然在同一层里，所以不可能出现「某一条更暗」的色差；
     * 而凚自己铺背景 + 单独给系统栏补色，是拿两层去凑一层，凑不准就出色差。
     *
     * <p>数值照抄冰箱：{@code dimAmount=0.2f}、{@code setBackgroundBlurRadius(16dp)}、
     * {@code setBlurBehindRadius(16dp)}、{@code FLAG_DIM_BEHIND} + {@code FLAG_BLUR_BEHIND}。
     */
    private static void applyLockDimBlur(Activity a, boolean on) {
        android.view.Window w = a.getWindow();
        if (w == null) {
            return;
        }
        try {
            android.view.WindowManager.LayoutParams attrs = w.getAttributes();
            if (on) {
                // 记下页面原来的窗口状态，解锁时原样还回去
                if (!SAVED_WINDOW.containsKey(a)) {
                    float blur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                            ? attrs.getBlurBehindRadius() : 0f;
                    SAVED_WINDOW.put(a, new float[]{attrs.dimAmount, blur});
                }
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                attrs.dimAmount = 0.2f;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    int r = Math.round(16 * a.getResources().getDisplayMetrics().density);
                    w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    attrs.setBlurBehindRadius(r);
                    w.setBackgroundBlurRadius(r);
                }
            } else {
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                float[] saved = SAVED_WINDOW.remove(a);
                attrs.dimAmount = saved == null ? 0f : saved[0];
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    int blur = saved == null ? 0 : Math.round(saved[1]);
                    if (blur > 0) {
                        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    } else {
                        w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    }
                    attrs.setBlurBehindRadius(blur);
                    w.setBackgroundBlurRadius(blur);
                }
            }
            w.setAttributes(attrs);
        } catch (Throwable ignored) {
            // 个别 ROM 不支持背景模糊：退化为纯 #60000000 罩子（冰箱在无模糊时也是 dim 0.36）
            try {
                if (on) {
                    w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                    android.view.WindowManager.LayoutParams at = w.getAttributes();
                    at.dimAmount = 0.36f;
                    w.setAttributes(at);
                }
            } catch (Throwable ignored2) {
            }
        }
    }

    /**
     * 当前页面是否正盖着锁罩。供页面自身在重刷系统栏（如熄屏解锁回来 applyWindowBackdrop）
     * 时判断：锁罩在就继续用罩色，别把状态栏/导航栏刷回透明造成色差。
     */
    public static boolean hasCover(Activity a) {
        View box = COVER_OF.get(a);
        return box != null && box.getParent() != null;
    }

    /**
     * 给窗口的状态栏 / 导航栏也压上同款半透明黑。
     *
     * <p>锁罩 box 加在 {@code android.R.id.content} 上，盖不到系统栏区域（顶部状态栏、
     * 底部手势/导航区）；不补这一层，那两条就是「壁纸原色」，与中间「壁纸+黑罩」对不上，
     * 表现为顶部状态栏色差、底部一条发亮的浅色带（用户 2026-12-11 19:57 两处反馈）。
     * 半透明色会与系统栏后面的壁纸叠加，等效于给那两条也盖上同一张罩。
     *
     * @param color 0x60000000 = 盖罩；0 = 透明（解锁/初始态，与全屏页 applyWindowBackdrop 一致）
     */
    private static void applyBarsScrim(Activity a, int color) {
        android.view.Window w = a.getWindow();
        if (w == null) {
            return;
        }
        w.setStatusBarColor(color);
        w.setNavigationBarColor(color);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                // 关掉透明导航栏的对比度保护色，否则底部会被系统多刷一层灰
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 盖锁罩：冰箱 {@code view_lock_panel.xml} + {@code black_overlay(#60000000)}。
     * 半透明黑铺满全屏（透出下面的壁纸/内容），距顶 20% 是锁头图标 + 提示文字。
     * 点图标或文字会再次触发验证（冰箱 LockPanelView 的点击回调）。
     */
    private static void cover(final Activity a) {
        View content = a.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }
        final ViewGroup root = (ViewGroup) content;
        if (COVER_OF.get(a) != null) {
            return;
        }
        final FrameLayout box = new FrameLayout(a);
        box.setBackgroundColor(SCRIM);   // @color/black_overlay：半透明，壁纸透出来

        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);

        // 冰箱是 80dp 白色指纹图标；凚按用户要求换成锁头（2026-12-11），尺寸/颜色一致
        final ImageView icon = new ImageView(a);
        icon.setImageResource(com.jin.freeze.R.drawable.ic_lock_cover);
        icon.setColorFilter(0xFFFFFFFF);
        int s = (int) (80 * a.getResources().getDisplayMetrics().density);
        mid.addView(icon, new LinearLayout.LayoutParams(s, s));

        TextView tip = new TextView(a);
        tip.setText("请验证身份");
        tip.setTextColor(0xFFFFFFFF);
        tip.setTextSize(16);
        tip.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = (int) (24 * a.getResources().getDisplayMetrics().density);
        mid.addView(tip, tp);

        // 冰箱 constraintGuide_percent=0.2：内容从屏幕 20% 高度往下
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.2f);
        box.addView(mid, lp);

        // 点罩子/图标/文字 -> 再弹一次验证（冰箱 LockPanelView.g() 的点击回调）
        View.OnClickListener again = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!a.isFinishing() && prompting != a) {
                    prompt(a);
                }
            }
        };
        box.setOnClickListener(again);
        icon.setOnClickListener(again);
        tip.setOnClickListener(again);

        // 冰箱 L.n.T0() 的关键一步：盖罩时把下面真实内容整个藏掉 + 移出屏幕，
        // 这样半透明罩透出的就是桌面壁纸，而不是「盖在列表上的一层黑」。
        // android.R.id.content 是 DecorView 里装 Activity 布局的那一层，把它下面的
        // 所有子视图记下来、GONE 掉；解锁动画里再逐个淡入移回（冰箱 L.n.m()）。
        final List<Hidden> hidden = new ArrayList<>();
        float down = a.getResources().getDisplayMetrics().heightPixels * 0.12f;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            Hidden h = new Hidden(child, child.getVisibility(), child.getAlpha(), child.getTranslationY());
            hidden.add(h);
            child.setVisibility(View.GONE);
            child.setAlpha(0f);
            child.setTranslationY(down);
        }

        // 挂到 DecorView：content 在半屏浮层里会被 inset 顶到状态栏下方，挂 content 的罩子
        // 盖不到状态栏那条；DecorView 是整窗，等于冰箱布局里 match_parent 的 LockPanelView。
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
        decor.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.setClickable(true);
        box.setFocusable(true);
        COVER_OF.put(a, box);
        box.setTag(hidden);   // box 上挂「被藏起来的内容」，解锁/摘罩时恢复
        COVERS.add(box);
        // 锁罩 box 是 MATCH_PARENT 挂在 content 上，而本页 content 已经延伸到状态栏/导航区，
        // 系统栏区域本来就在罩子的覆盖范围内。这里只需要把系统栏刷成透明、并关掉系统的
        // 对比度保护色，让「罩子那一层」成为唯一的一层。
        // 如果这里再刷一遍同色 SCRIM，状态栏会被压两层黑，比中间更暗（2026-12-11 20:06 反馈）。
        applyBarsScrim(a, android.graphics.Color.TRANSPARENT);
        // 照冰箱 L/j.onStart：整窗 dim + 系统级背景模糊，由系统统一合成，顶/中/底永远同一层
        applyLockDimBlur(a, true);
    }

    /** 记录一个被锁罩盖住的内容视图的原始状态，解锁时还原。 */
    private static final class Hidden {
        final View view;
        final int visibility;
        final float alpha;
        final float translationY;

        Hidden(View view, int visibility, float alpha, float translationY) {
            this.view = view;
            this.visibility = visibility;
            this.alpha = alpha;
            this.translationY = translationY;
        }

        void restore() {
            view.setVisibility(visibility);
            view.setAlpha(alpha);
            view.setTranslationY(translationY);
        }
    }

    /** 把某个锁罩藏起来的内容视图恢复原状（冰箱 L.n.m() 的内容淡入）。 */
    private static void restoreHidden(View box, boolean animate) {
        if (!(box.getTag() instanceof List)) {
            return;
        }
        @SuppressWarnings("unchecked")
        List<Hidden> hidden = (List<Hidden>) box.getTag();
        float down = box.getResources().getDisplayMetrics().heightPixels * 0.12f;
        for (final Hidden h : hidden) {
            if (animate) {
                h.view.setVisibility(View.VISIBLE);
                h.view.setAlpha(0f);
                h.view.setTranslationY(down);
                h.view.animate().alpha(h.alpha).translationY(h.translationY).setDuration(520L).start();
            } else {
                h.restore();
            }
        }
    }

    /** 冰箱 {@code L.n.m()}：锁罩淡出上移、内容淡入；动画结束再真正把罩子移除。 */
    private static void unlockAnimate(final Activity a) {
        View content = a.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }
        final ViewGroup root = (ViewGroup) content;
        final View box = COVER_OF.get(a);
        float down = a.getResources().getDisplayMetrics().heightPixels * 0.12f;
        if (box == null) {
            return;
        }
        // 冰箱 L.n.m()：内容淡入移回（罩子同时淡出上移）
        restoreHidden(box, true);
        box.animate().alpha(0f).translationY(-down).setDuration(440L)
                .setInterpolator(new DecelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (box.getParent() instanceof ViewGroup) {
                            ((ViewGroup) box.getParent()).removeView(box);
                        }
                        COVERS.remove(box);
                        COVER_OF.remove(a);
                        // 解锁完成：系统栏恢复透明、整窗 dim/模糊还原（冰箱解锁后窗口回到原状态）
                        applyBarsScrim(a, android.graphics.Color.TRANSPARENT);
                        applyLockDimBlur(a, false);
                    }
                }).start();
    }

    private static void removeCover(Activity a) {
        View content = a.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }
        ViewGroup root = (ViewGroup) content;
        View box = COVER_OF.get(a);
        if (box != null) {
            restoreHidden(box, false);
            if (box.getParent() instanceof ViewGroup) {
                ((ViewGroup) box.getParent()).removeView(box);
            }
            COVERS.remove(box);
            COVER_OF.remove(a);
            applyBarsScrim(a, android.graphics.Color.TRANSPARENT);
            applyLockDimBlur(a, false);
        }
    }

    /** 页面销毁时清掉它的罩子（供外部在 onActivityDestroyed 调用）。 */
    public static void onActivityDestroyed(Activity a) {
        removeCover(a);
        if (prompting == a) {
            prompting = null;
        }
    }

    /** 万一有页面没走生命周期（极少），供外部强制摘罩。 */
    public static void clearCovers(Context c) {
        for (View v : new ArrayList<>(COVERS)) {
            ViewGroup parent = v.getParent() instanceof ViewGroup ? (ViewGroup) v.getParent() : null;
            if (parent != null) {
                restoreHidden(v, false);
                parent.removeView(v);
            }
        }
        COVERS.clear();
        COVER_OF.clear();
    }
}
