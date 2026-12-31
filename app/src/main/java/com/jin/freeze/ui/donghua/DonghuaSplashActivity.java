package com.jin.freeze.ui.donghua;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import com.jin.freeze.ui.FreezeListActivity;

/**
 * 2.10.63-donghua：冰箱式欢迎 Splash（对应 IceBox 的 SplashScreen2Activity）。
 *
 * <p>流程（按 2026-12-17 冰箱真机录屏 f_022~f_041 逐帧还原）：
 * <ol>
 *   <li>由 LaunchActivity 以 NEW_TASK|CLEAR_TASK 拉起，进入默认 task（与 FreezePanelActivity 同 task）；</li>
 *   <li>首帧就是整屏蓝底 + 6 片 0.4 透明度凚 logo 飘落 + 底部「欢迎使用凚 / 一键冻结…」；</li>
 *   <li>停留 {@link DonghuaConfig#SPLASH_HOLD_MS} 后启动半屏面板（singleTask 同 task 叠在本页之上）；</li>
 *   <li>面板首帧画出后回调 {@link #onPanelFirstDraw()}：本页窗口背景设透明、根视图 1→0 淡出
 *       {@link DonghuaConfig#SPLASH_FADE_MS}，露出面板上方的模糊桌面与下方磨砂列表，然后 finish。</li>
 * </ol>
 * 整个类只在 {@link DonghuaConfig#ENABLED} 时被 LaunchActivity 使用。
 */
public class DonghuaSplashActivity extends AppCompatActivity implements DonghuaLaunch.SplashHost {

    /** LaunchActivity 传入：目标是否用隐藏后台版面板（FreezePanelHiddenActivity）。 */
    public static final String EXTRA_HIDE_RECENTS = "donghua_hide_recents";

    private DonghuaSplashView splash;
    private boolean fading;
    private boolean panelStarted;
    private boolean jinSplash;
    private long firstFrameUptime;

    private final Runnable startPanelRunnable = new Runnable() {
        @Override
        public void run() {
            startPanel();
        }
    };

    private final Runnable forceFadeRunnable = new Runnable() {
        @Override
        public void run() {
            fadeOutAndFinish();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!DonghuaConfig.ENABLED) {
            startPanel();
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        jinSplash = DonghuaConfig.useJinSplash(this);
        applyWindow();
        splash = new DonghuaSplashView(this, jinSplash);
        setContentView(splash);
        DonghuaLaunch.setSplashCallback(this);
        // 第三版：必须等蓝底 Splash 真正画出首帧后再拉起面板，这样系统的“图标→圆角卡展开”
        // 启动动画仍绑定在蓝底 Splash 上；同时只留极短间隔，让面板在圆角卡展开途中就叠上来
        // （冰箱 f_024 蓝卡文字 → f_026 列表已在圆角卡内），而不是像第二版那样等卡展开完
        // 才突兀出现无圆角全屏面板。
        splash.getViewTreeObserver().addOnDrawListener(new ViewTreeObserver.OnDrawListener() {
            private boolean fired;

            @Override
            public void onDraw() {
                if (fired) {
                    return;
                }
                fired = true;
                firstFrameUptime = SystemClock.uptimeMillis();
                final ViewTreeObserver.OnDrawListener self = this;
                // 不在 onDraw 分发过程中直接 remove/add listener：先 post 到下一消息再移除，
                // 避免个别 ROM 的 ViewTreeObserver 在分发中改列表导致异常闪退。
                splash.post(new Runnable() {
                    @Override
                    public void run() {
                        ViewTreeObserver vto = splash.getViewTreeObserver();
                        if (vto.isAlive()) {
                            vto.removeOnDrawListener(self);
                        }
                        splash.removeCallbacks(startPanelRunnable);
                        splash.postDelayed(startPanelRunnable, DonghuaConfig.SPLASH_HOLD_MS);
                    }
                });
            }
        });
        // 极端情况下首帧未回调的兜底
        splash.postDelayed(startPanelRunnable, 400L);
    }

    private void applyWindow() {
        Window w = getWindow();
        if (w == null) {
            return;
        }
        w.setBackgroundDrawable(new ColorDrawable(DonghuaConfig.SPLASH_BLUE));
        WindowCompat.setDecorFitsSystemWindows(w, false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                w.setStatusBarContrastEnforced(false);
                w.setNavigationBarContrastEnforced(false);
            } catch (Throwable ignored) {
            }
        }
        w.addFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        View decor = w.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        // 蓝底上用白色状态栏图标
        WindowCompat.getInsetsController(w, decor).setAppearanceLightStatusBars(false);
        WindowCompat.getInsetsController(w, decor).setAppearanceLightNavigationBars(false);
    }

    private void startPanel() {
        if (panelStarted || isFinishing()) {
            return;
        }
        panelStarted = true;
        if (splash != null) {
            splash.removeCallbacks(startPanelRunnable);
            splash.postDelayed(forceFadeRunnable, DonghuaConfig.SPLASH_WAIT_PANEL_FALLBACK_MS);
        }
        Intent intent = new Intent(this, FreezeListActivity.class);
        // 与 LaunchActivity.enter() 保持同一组参数：权限探测 + 面板冷启动标记 + 强制半屏
        intent.putExtra(FreezeListActivity.EXTRA_CHECK_PRIV, true);
        intent.putExtra(FreezeListActivity.EXTRA_PLAY_INTRO, true);
        intent.putExtra(FreezeListActivity.EXTRA_FORCE_PANEL, true);
        if (getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_RECENTS, false)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        }
        if (FreezeListActivity.isVivoOriginOs()) {
            // vivo / iQOO 兼容：面板接棒时不播系统转场，避免 OriginOS 在转场期间
            // 先展示旧分组预览帧；Splash 自身的淡出动画与面板入场动画完全不变。
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        }
        startActivity(intent);
        // 禁止系统默认切页动画，面板透明窗口直接叠在蓝色 Splash 上
        overridePendingTransition(0, 0);
    }

    /** 兼容新版桌面：欢迎页首帧起至少展示这么久，再把压暗/淡出一起放行。 */
    @Override
    public long panelRevealDelayMs() {
        if (!jinSplash || firstFrameUptime <= 0L) {
            return 0L;
        }
        long elapsed = SystemClock.uptimeMillis() - firstFrameUptime;
        return Math.max(0L, DonghuaConfig.LEGACY_ICON_MIN_HOLD_MS - elapsed);
    }

    /** 由半屏面板画完首帧后经 {@link DonghuaLaunch} 回调（主线程）。 */
    public void onPanelFirstDraw() {
        fadeOutAndFinish();
    }

    private void fadeOutAndFinish() {
        if (fading || isFinishing()) {
            return;
        }
        fading = true;
        if (splash != null) {
            splash.removeCallbacks(startPanelRunnable);
            splash.removeCallbacks(forceFadeRunnable);
            // 直接用窗口级 alpha 淡出：不调用 setBackgroundDrawable（HyperOS 上给底层窗口改
            // 背景会触发窗口重排/时间重排，Splash 会盖回面板上方闪一整屏蓝色）。窗口级
            // alpha 只让位于面板下方的 Splash 整窗渐隐，面板始终压在上面不受影响。
            final Window w = getWindow();
            if (w != null) {
                splash.animate().cancel();
                android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(1f, 0f);
                va.setDuration(DonghuaConfig.SPLASH_FADE_MS);
                va.setInterpolator(new DecelerateInterpolator());
                va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    @Override
                    public void onAnimationUpdate(android.animation.ValueAnimator anim) {
                        try {
                            WindowManager.LayoutParams lp = w.getAttributes();
                            lp.alpha = (Float) anim.getAnimatedValue();
                            w.setAttributes(lp);
                        } catch (Throwable ignored) {
                        }
                    }
                });
                va.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        finish();
                        overridePendingTransition(0, 0);
                    }
                });
                va.start();
            } else {
                finish();
                overridePendingTransition(0, 0);
            }
        } else {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    @Override
    public void onBackPressed() {
        if (splash != null) {
            splash.removeCallbacks(startPanelRunnable);
            splash.removeCallbacks(forceFadeRunnable);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        DonghuaLaunch.clearSplashCallback(this);
        if (splash != null) {
            splash.removeCallbacks(startPanelRunnable);
            splash.removeCallbacks(forceFadeRunnable);
            splash.releaseSnow();
        }
        super.onDestroy();
    }
}