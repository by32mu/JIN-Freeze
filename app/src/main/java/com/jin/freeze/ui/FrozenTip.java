package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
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

    public static void show(Context c) {
        show(c, "已冻结");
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

    /** 可手动收起的提示窗口：先弹出来一直显示，操作完毕再 dismiss。 */
    public static final class Tip {
        private TextView view;
        private WindowManager wm;
        private boolean dismissed;

        /** 改文案（例如整批失败时改成「冻结失败」）。 */
        public void setText(final String text) {
            runOnMain(() -> {
                if (view != null) {
                    view.setText(text);
                }
            });
        }

        /** 收起提示。可以在任意线程调用。 */
        public void dismiss() {
            runOnMain(() -> {
                if (dismissed) {
                    return;
                }
                dismissed = true;
                if (wm != null && view != null) {
                    try {
                        wm.removeView(view);
                    } catch (Exception ignored) {
                    }
                }
                view = null;
                wm = null;
            });
        }

        private static void runOnMain(Runnable r) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
        }
    }

    /**
     * 快捷方式批量提示：TYPE_TOAST 窗口，不需要「显示在其他应用上层」权限，
     * 也不受系统 Toast 的前台/后台压制。调用后立刻挂出，操作结束再 {@link Tip#dismiss()}。
     */
    public static Tip showToastWindow(Context c, String text) {
        final Tip tip = new Tip();
        if (muted(c)) {
            return tip;
        }
        Context app = c.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            try {
                WindowManager wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
                TextView tv = buildView(app, text);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_TOAST,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.y = dp(app, 128);
                wm.addView(tv, lp);
                tip.view = tv;
                tip.wm = wm;
                if (tip.dismissed) {
                    // 还没挂出来就已经被要求收起（整批一开始就失败）
                    try {
                        wm.removeView(tv);
                    } catch (Exception ignored) {
                    }
                }
            } catch (Exception e) {
                // TYPE_TOAST 被 ROM 拒绝：退回自绘提示（同样带凚 logo），
                // 不能用系统 Toast——Android 12 起它会在文字左边塞一个应用图标，
                // 取不到时就显示成「未知图标」。showToastWindow 已判过 muted，这里走 showAlways
                JinToast.showAlways(app, text);
            }
        });
        return tip;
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
