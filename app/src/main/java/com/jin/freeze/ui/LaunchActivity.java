package com.jin.freeze.ui;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.content.Intent;
import android.os.Bundle;

import com.jin.freeze.R;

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
        applyEntryScrim();
        enter();
    }


    /**
     * 走人，而且**把这条任务从最近任务里摘掉**。
     *
     * <p>{@code finish()} 只销毁 activity，任务记录还留在 RecentTasks 里；这一步没进凚、
     * 也没起任何目标页，任务就剩个空壳。HyperOS 的最近任务会把这个空任务当成一张卡片画出来
     * （没有快照，于是是一块白/黑底板），未解锁来回进几次就攒几张 —— 用户 2026-12-11 报的
     * 「没解锁来回进最近任务会多出一张凚的卡」就是这么来的。
     *
     * <p>{@link #finishAndRemoveTask()} 会连同任务在 RecentTasks 里的记录一起删掉（API 21+），
     * 所以退出后最近任务里不会留下凚的空卡。
     */
    private void leaveAndForget() {
        finishAndRemoveTask();
        // 入口壳本身不可见：与半屏面板之间不留第二段窗口动画，避免再闪一层底色
        overridePendingTransition(0, 0);
    }

    /**
     * 入口壳这一两帧的底色：跟着「半屏外侧透明度」走，不是一块死黑。
     *
     * <p>档位取 {@code backdrop_blur}（0 = 外侧全透明、背后看得清，100 = 最暗），上限与
     * {@code FreezeListActivity.panelScrimColor()} 同为 {@link #SCRIM_MAX_ALPHA}，
     * 用色是 launch_scrim 的 RGB，所以只是「同样一块底，深浅跟滑块一起变」。
     *
     * <p><b>要弹系统验证时也保持这层半透明（用户 2026-12-11 18:39 定稿）</b>：验证卡背后
     * 能看见桌面壁纸，跟平时打开凚的观感一致。曾经试过验证态改成实心不透明
     * （alpha=0xFF + {@code PixelFormat.OPAQUE}）来让「上滑回桌面」的关闭动画变成整窗缩小，
     * 但那会把壁纸整个盖掉，用户看过之后选择保留壁纸 —— 所以这里不再有不透明分支。
     *
     * <p>只动这一层窗口底色：不碰面板、不碰验证框本身。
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
        // 同上：入口壳这条任务用完即弃，不在最近任务里留空卡
        leaveAndForget();
    }
}
