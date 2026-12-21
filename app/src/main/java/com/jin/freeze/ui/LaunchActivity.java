package com.jin.freeze.ui;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.content.Intent;
import android.os.Bundle;

import com.jin.freeze.R;
import com.jin.freeze.ui.donghua.DonghuaConfig;
import com.jin.freeze.ui.donghua.DonghuaSplashActivity;

/**
 * 桌面图标入口：只做一次分流，不显示任何界面。
 * 默认进全屏冻结列表；「全屏打开模式」关掉后进半屏面板。
 *
 * <p>隐私模式照冰箱的做法：入口壳不再负责验证，只是分流。验证由目标页面
 * （{@link com.jin.freeze.ui.BaseActivity} 的 onResume）统一盖锁罩 + 弹验证框。
 */
public class LaunchActivity extends androidx.appcompat.app.AppCompatActivity {

    private static final String PREFS = "freeze_list";
    private static final String KEY_FULLSCREEN_OPEN = "fullscreen_open";
    /** 「隐藏后台」：两种形态共用一个 hide_recents 开关。 */
    private static final String KEY_HIDE_RECENTS = "hide_recents";
    /** 半屏外侧遮罩档位（与 FreezeListActivity.KEY_BLUR 同一个键，越大越暗）。 */
    private static final String KEY_BACKDROP_BLUR = "backdrop_blur";
    /** 半屏外侧遮罩的默认档位（与 FreezeListActivity 一致）。 */
    private static final int BACKDROP_BLUR_DEFAULT = 20;
    /** 遮罩最深处的不透明度：与半屏外侧压暗同一个上限（0x33），再深就「黑乎乎」了。 */
    private static final int SCRIM_MAX_ALPHA = 0x33;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 入口壳本身不显示内容：这层半透明底只管分流这一两帧的观感（背后是桌面壁纸）。
        // 隐私模式的验证/锁罩已挪到目标页面（BaseActivity），这里不再弹验证框。
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean fullscreen = sp.getBoolean(KEY_FULLSCREEN_OPEN, true);
        boolean hideRecents = sp.getBoolean(KEY_HIDE_RECENTS, false);
        // 借鉴冰箱：半屏实例还活着时直接把旧窗口拉到前台，不重建任务、不走欢迎页、不清栈；
        // 窗口内容始终停在退出时的标签，系统打开动画也不会拿到旧任务快照。
        if (!fullscreen) {
            Class<?> panelClass = hideRecents
                    ? FreezePanelHiddenActivity.class : FreezePanelActivity.class;
            if (FreezePanelActivity.isAliveFor(panelClass)) {
                enter();
                return;
            }
        }
        boolean donghuaPanel = DonghuaConfig.ENABLED && !fullscreen;
        if (donghuaPanel) {
            // 2.10.63：完全照 IceBox MainAppActivity 的做法——入口壳是透明主题、不画任何内容，
            // 在 onCreate 里立刻用 NEW_TASK|CLEAR_TASK 在同任务切到欢迎 Splash 并 finish，
            // 避免入口壳自己的窗口/任务切换闪一下。
            startDonghuaSplash();
            return;
        }
        applyEntryScrim();
        enter();
    }

    private void startDonghuaSplash() {
        boolean hideRecents = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_HIDE_RECENTS, false);
        Intent target = new Intent(this, DonghuaSplashActivity.class);
        target.putExtra(DonghuaSplashActivity.EXTRA_HIDE_RECENTS, hideRecents);
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(target);
        overridePendingTransition(0, 0);
        finish();
    }

    /**
     * 走人，而且不在最近任务里留下空壳。
     * 入口壳与目标页同属默认 task，finish() 后任务里还有目标页，不会产生空卡。
     */
    private void leaveAndForget() {
        leaveAndForget(false);
    }

    private void leaveAndForget(boolean donghuaSlide) {
        finish();
        overridePendingTransition(0, 0);
    }

    /**
     * 2.10.63：半屏模式关闭时的普通入口底色，跟着「半屏外侧透明度」走。
     */
    private void applyEntryScrim() {
        int blur = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_BACKDROP_BLUR, BACKDROP_BLUR_DEFAULT);
        blur = Math.max(0, Math.min(100, blur));
        int alpha = SCRIM_MAX_ALPHA * blur / 100;
        int rgb = getColor(R.color.launch_scrim) & 0x00FFFFFF;
        int color = rgb | (alpha << 24);
        android.view.Window w = getWindow();
        if (w == null) {
            return;
        }
        w.setBackgroundDrawable(new ColorDrawable(color));
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            try {
                w.setStatusBarContrastEnforced(false);
                w.setNavigationBarContrastEnforced(false);
            } catch (Throwable ignored) {
            }
        }
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(color);
        w.setContentView(root);
        android.view.View decor = w.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        androidx.core.view.WindowInsetsControllerCompat insets =
                androidx.core.view.WindowCompat.getInsetsController(w, decor);
        insets.setAppearanceLightStatusBars(false);
        insets.setAppearanceLightNavigationBars(false);
    }

    /** 验证通过（或没开隐私模式）后的真正分流。 */
    private void enter() {
        boolean fullscreen = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_FULLSCREEN_OPEN, true);
        boolean hideRecents = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_HIDE_RECENTS, false);
        Intent target = new Intent(this, fullscreen
                ? (hideRecents ? FreezeListHiddenActivity.class : FreezeListActivity.class)
                : (hideRecents ? FreezePanelHiddenActivity.class : FreezePanelActivity.class));
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        target.putExtra(FreezeListActivity.EXTRA_CHECK_PRIV, true);
        if (!fullscreen) {
            // 冰箱式单实例复用：不再 CLEAR_TASK 重建任务，已有面板由 singleTask 直接
            // onNewIntent 拉到前台；只有冷启动时才是新任务。
            target.putExtra(FreezeListActivity.EXTRA_PLAY_INTRO, true);
        }
        startActivity(target);
        leaveAndForget(!fullscreen && DonghuaConfig.ENABLED);
    }
}