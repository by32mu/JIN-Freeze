package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;
import android.widget.Toast;

import com.jin.freeze.R;

/**
 * 「已冻结」/「无需冻结」提示：自绘小胶囊，和搞机助手那边同一套尺寸与配色，
 * 两个应用来回切换时看得出是一家的。
 * 系统 Toast 的字号、内边距、底色都改不了，所以这里用自定义 Toast 视图。
 * 底窗拿不到背后内容，做不了真实高斯模糊，用「半透明底色 + 一圈很淡的亮边」近似。
 * 底色/文字/描边跟随当前主题皮肤（{@link TipStyle}），不再是写死的白/灰。
 */
public final class FrozenTip {

    private FrozenTip() {
    }


    /** 同一套自绘提示，只换文案（例如「无需冻结」），字号/尺寸/位置/圆角/时长保持一致。 */
    public static void show(Context c, String text) {
        if (muted(c)) {
            return;
        }
        Context app = c.getApplicationContext();
        // Toast 构造要求当前线程有 Looper：快捷方式批量执行在工作线程里调到这里，
        // 直接 new Toast 会 NPE 崩溃（shortcut-batch 线程），统一投到主线程再建
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> showOnMain(app, text));
    }

    /** 设置里勾了「去掉 toast 提示」后，所有自绘提示与 toast 都静默。 */
    private static boolean muted(Context c) {
        return c.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, Context.MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_TOASTS, false);
    }

    private static void showOnMain(Context app, String text) {
        Toast t = new Toast(app);
        t.setView(buildView(app, text));
        t.setDuration(Toast.LENGTH_SHORT);
        // 2026-12-10 用户口径「凚里面的 toast 往下移，移到红框那个位置」：
        // 原来 128dp 实测落在距底约 142dp（系统按手势条探针额外垫了约 14dp），
        // 红框目标约 116dp，故下调 26dp 到 102dp。与 JinToast 同高。
        t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(app, 102));
        t.show();
    }

    private static TextView buildView(Context app, String text) {
        TextView tv = new TextView(app);
        tv.setText(text);
        // 与系统 Toast 同量级：14sp 正文、左右 16dp 上下 10dp，跟在别处看到的提示一样大
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        // 配色跟随当前主题皮肤（见 TipStyle）：浅色皮肤近白、深色皮肤近黑，
        // 文字与描边按底色亮度自动切深/浅
        tv.setTextColor(TipStyle.text(app));
        // 左侧贴凚 logo：用 compound drawable 而不是改成 ViewGroup，这样 Tip.setText
        // 仍能直接改文案；drawable 必须 setBounds，否则 108dp 的 vector 会被原尺寸撑开
        android.graphics.drawable.Drawable logo = app.getDrawable(R.drawable.ic_launcher);
        if (logo != null) {
            int side = dp(app, 18);
            logo.setBounds(0, 0, side, side);
            tv.setCompoundDrawables(logo, null, null, null);
            tv.setCompoundDrawablePadding(dp(app, 8));
        }
        tv.setGravity(Gravity.CENTER);
        int padH = dp(app, 16);
        int padV = dp(app, 10);
        tv.setPadding(padH, padV, padH, padV);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(TipStyle.bg(app));
        bg.setCornerRadius(dp(app, 22));
        bg.setStroke(dp(app, 1), TipStyle.edge(app));
        tv.setBackground(bg);
        return tv;
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }
}