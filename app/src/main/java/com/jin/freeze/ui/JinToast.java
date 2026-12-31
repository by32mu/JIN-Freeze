package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.jin.freeze.R;

/**
 * 凚统一的轻提示：自绘小胶囊 = 凚的 logo + 文案。
 *
 * 不用系统 Toast 的默认样式的原因：Android 12 起系统会在文字左边自动塞一个应用图标，
 * 这个图标在 SystemUI 里按包名二次加载，取不到时就显示成「未知图标」（灰色机器人）。
 * 这里自己贴 {@link R.drawable#ic_launcher}，任何机型、任何皮肤下都是凚自己的标志。
 * 尺寸、圆角、配色与 {@link FrozenTip} 的「已冻结」提示同一套，视觉上是一家的。
 * 底色/文字/描边跟随当前主题皮肤（{@link TipStyle}）。
 */
public final class JinToast {

    private JinToast() {
    }

    public static void show(Context c, CharSequence text) {
        show(c, text, Toast.LENGTH_SHORT);
    }

    public static void show(Context c, CharSequence text, int duration) {
        if (c == null || text == null) {
            return;
        }
        final Context app = c.getApplicationContext();
        // 设置里勾了「去掉 toast 提示」后统一静默，调用点不用各写一遍
        if (app.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, Context.MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_TOASTS, false)) {
            return;
        }
        // 批量冻结等工作线程也会调到，Toast 构造要求有 Looper，统一投到主线程
        new Handler(Looper.getMainLooper()).post(() -> showOnMain(app, text, duration));
    }

    /** 已经确认要显示、且跳过「去掉提示」判断的入口（服务里用）。 */
    public static void showAlways(Context c, CharSequence text) {
        if (c == null || text == null) {
            return;
        }
        final Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(
                () -> showOnMain(app, text, Toast.LENGTH_SHORT));
    }

    private static Toast showing;

    private static void showOnMain(Context app, CharSequence text, int duration) {
        Toast t = buildToast(app, text, duration);
        if (t == null) {
            return;
        }
        // 系统 Toast 是排队播放的：上一条「正在…」没走完，新的一条要等 2 秒才出来，
        // 安装结束就关页时成功提示会被吃掉。这里直接取消上一条，保证伸手就见。
        if (showing != null) {
            showing.cancel();
        }
        showing = t;
        t.show();
    }

    private static Toast buildToast(Context app, CharSequence text, int duration) {
        Toast t = new Toast(app);
        t.setView(buildCard(app, text));
        t.setDuration(duration);
        // 与 FrozenTip 同高（2026-12-10 用户口径：凚内提示统一到红框那个高度，距底 102dp）。
        t.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, dp(app, 102));
        return t;
    }

    /** 提示胶囊本体：Toast 的外观都从这里出。 */
    private static View buildCard(Context app, CharSequence text) {
        int padH = dp(app, 14);
        int padV = dp(app, 10);

        LinearLayout row = new LinearLayout(app);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(padH, padV, padH, padV);
        GradientDrawable bg = new GradientDrawable();
        // 配色跟随当前主题皮肤（见 TipStyle），与 FrozenTip 同一套口径
        bg.setColor(TipStyle.bg(app));
        bg.setCornerRadius(dp(app, 22));
        bg.setStroke(Math.max(1, dp(app, 0.6f)), TipStyle.edge(app));
        row.setBackground(bg);

        ImageView logo = new ImageView(app);
        logo.setImageResource(R.drawable.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int side = dp(app, 18);
        row.addView(logo, new LinearLayout.LayoutParams(side, side));

        TextView tv = new TextView(app);
        CharSequence shown = text;
        if (com.jin.freeze.core.LangManager.isEnglish(app) && text != null) {
            shown = com.jin.freeze.core.LangManager.tr(text.toString());
        }
        tv.setText(shown);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTextColor(TipStyle.text(app));
        // 叠层显示时没有系统 Toast 那层宽度限制，这里自己限一下，避免长句顶到屏幕边
        int screenW = app.getResources().getDisplayMetrics().widthPixels;
        tv.setMaxWidth(Math.max(dp(app, 160), screenW - dp(app, 14 * 2 + 18 + 8 + 32)));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(app, 8);
        row.addView(tv, tlp);
        return row;
    }

    private static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }
}