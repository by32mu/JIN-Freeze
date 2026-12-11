package com.jin.freeze.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;

import com.jin.freeze.R;
import com.jin.freeze.core.PrivacyGate;

/**
 * 桌面图标入口：只做一次分流，不显示任何界面。
 * 默认进全屏冻结列表；「全屏打开模式」关掉后进半屏面板。
 *
 * <p>开了隐私模式时，这里是唯一的分流点（桌面图标 / 磁贴 / LSPosed 模块入口 / 老式快捷方式
 * 最终都汇到这里），所以验证也放在这里：通过才往下走，取消就直接回桌面。
 */
public class LaunchActivity extends Activity {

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

    private static final int REQ_UNLOCK = 0x9A01;

    /** 本次实例是否已经过验证（避免 onActivityResult 回来又被判一次）。 */
    private boolean verified;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 被系统回收后重建：上一次的验证结果随实例一起丢了，当作「未验证」重新判
        if (savedInstanceState != null) {
            verified = false;
        }
        final boolean needVerify = !verified && PrivacyGate.needVerify(this);
        applyEntryScrim();
        if (needVerify) {
            // 弹系统验证界面（指纹 / 图案 / PIN / 密码）。给不出验证界面时不放行：
            // 宁可退回桌面，也不能因为 ROM 限制就把内容露出来
            if (!PrivacyGate.request(this, REQ_UNLOCK)) {
                finish();
                overridePendingTransition(0, 0);
            }
            return;
        }
        enter();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_UNLOCK) {
            return;
        }
        if (resultCode == RESULT_OK) {
            PrivacyGate.markVerified(this);
            verified = true;
            enter();
        } else {
            // 取消 / 验证失败：不进入凚，直接回桌面
            finish();
            overridePendingTransition(0, 0);
        }
    }

    /**
     * 入口壳这一两帧的底色：跟着「半屏外侧透明度」走，不再是一块死黑。
     *
     * <p>原来固定吃主题里的 {@code launch_scrim}（#111318 实心），隐私模式弹系统验证时整屏就是
     * 一块黑，跟半屏面板外侧那层浅压暗完全不是一个观感。现在按同一个档位算这层色的 alpha：
     * 档位取 {@code backdrop_blur}（0 = 外侧全透明、背后看得清，100 = 最暗），上限与
     * {@code FreezeListActivity.panelScrimColor()} 同为 {@link #SCRIM_MAX_ALPHA}，
     * 用色仍是 launch_scrim 的 RGB，所以只是「同样一块底，深浅跟滑块一起变」。
     *
     * <p>只动这一层窗口底色：不碰面板、不碰系统验证卡，也不影响窗口动画与
     * {@code PrivacyCoverActivity}（补验页必须实心，否则列表内容会透出来）。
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
        // 两层都要：窗口背景管「系统还没画内容」的那一帧，
        // 自带一块铺满整屏的 View 管「窗口已经上屏、状态栏那条也被自己盖住」。
        // 只挂 windowBackground 时实测状态栏那 70px 仍是纯黑（窗口的 decor 内容区不含系统栏，
        // 那个区域露出的是窗口下面的黑，不是我们这层色）。
        w.setBackgroundDrawable(new ColorDrawable(color));
        // 系统栏必须让窗口自己画到最顶：交给系统填时它按不透明黑处理
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            try {
                // 系统默认会给透明系统栏补一层对比度灰底，那条灰会在状态栏里显出来
                w.setStatusBarContrastEnforced(false);
                w.setNavigationBarContrastEnforced(false);
            } catch (Throwable ignored) {
            }
        }
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(color);
        w.setContentView(root);
        // 兜底：部分 ROM 的 decor 仍按 fitsSystemWindows 留出状态栏，补旧版布局旗标让它铺到顶
        android.view.View decor = w.getDecorView();
        decor.setSystemUiVisibility(decor.getSystemUiVisibility()
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        // 关键：SystemUI 那条状态栏是独立窗口，盖在应用窗口之上。只把 statusBarColor 设透明不够，
        // 它仍可能按「不透明黑」画一条。补上这个老旗标，SystemUI 就整条不画背景，
        // 露出我们这层铺满整屏的底色（壁纸透出来，跟半屏外侧同观感）。
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        // 状态栏图标：入口壳是深色底，图标必须是浅色（false = 白图标）。
        // 不设时继承主题的浅色模式，MIUI 会按壁纸取色画成深绿，压在深底上几乎看不见。
        androidx.core.view.WindowInsetsControllerCompat insets =
                androidx.core.view.WindowCompat.getInsetsController(w, decor);
        insets.setAppearanceLightStatusBars(false);
        insets.setAppearanceLightNavigationBars(false);
    }

    /** 验证通过（或没开隐私模式）后的真正分流。 */
    private void enter() {
        boolean fullscreen = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_FULLSCREEN_OPEN, true);
        // 与冰箱一致：勾了「隐藏后台」就走带 excludeFromRecents 的入口，
        // 任务从创建起就不进最近任务，系统不会截快照，最近任务里也就没有旧帧残影
        // 「隐藏最近任务卡片」两种形态共用一个开关
        boolean hideRecents = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_HIDE_RECENTS, false);
        Intent target = new Intent(this, fullscreen
                ? (hideRecents ? FreezeListHiddenActivity.class : FreezeListActivity.class)
                : (hideRecents ? FreezePanelHiddenActivity.class : FreezePanelActivity.class));
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // 打开 app 先检查 root / Shizuku：目标页面起来后在后台探测，未授权再弹统一提示
        target.putExtra(FreezeListActivity.EXTRA_CHECK_PRIV, true);
        if (!fullscreen) {
            // 半屏窗口是透明的：若复用旧任务，上次全屏列表的窗口会留在半屏背后，
            // 打开瞬间上半屏就闪一下全屏页面。清掉旧任务再进半屏，背后才是桌面/原来的应用。
            target.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
            // 桌面图标入口每次都要播放下滑压暗过渡，面板被复用时同样生效
            target.putExtra(FreezeListActivity.EXTRA_PLAY_INTRO, true);
        }
        startActivity(target);
        finish();
        // 入口壳本身不可见：与半屏面板之间不留第二段窗口动画，避免再闪一层底色
        overridePendingTransition(0, 0);
    }
}
