package com.jin.freeze.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jin.freeze.R;

/**
 * 关于凚 / 更新日志同款信息弹窗：圆角底板固定在窗口里，内容在内部滚动，
 * 底部一条固定按钮栏。偷电审计详情复用这套外观与关闭逻辑。
 */
public final class JinInfoDialog {

    /** 底部按钮：primary 用蓝色加粗，其余用次要色。点了先关弹窗再执行动作。 */
    public static final class Action {
        public final String text;
        public final Runnable onClick;
        public final boolean primary;

        public Action(String text, Runnable onClick) {
            this(text, onClick, false);
        }

        public Action(String text, Runnable onClick, boolean primary) {
            this.text = text;
            this.onClick = onClick;
            this.primary = primary;
        }
    }

    private JinInfoDialog() {
    }

    public static Dialog show(Context c, LinearLayout card, Action... actions) {
        return show(c, card, false, actions);
    }

    /**
     * 从「正在运行 / 耗电审计」这类居中卡片页里弹出的详情：宽高与位置跟页面卡片完全一致
     * （宽 min(86% 屏宽, 340dp)、高 80% 屏高、顶部让出状态栏 + 40dp），
     * 相当于原地换内容，避免同屏出现两个大小不同的卡片。
     */
    public static Dialog showPanelSized(Context c, LinearLayout card, Action... actions) {
        return show(c, card, true, actions);
    }

    private static Dialog show(Context c, LinearLayout card, boolean panelSized,
                               Action... actions) {
        // 与页面卡片同尺寸时用页面自己的内边距（page 内容区左右 14dp），
        // 内容左边缘才和「应用管理-应用详情」那一页逐像素对齐；关于凚这类老路径仍是 18dp
        int pad = Ui.dp(c, panelSized ? 14 : 18);
        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        int screenH = c.getResources().getDisplayMetrics().heightPixels;
        // 与页面卡片同尺寸时不要另算一遍宽度：屏幕宽/密度两边口径可能不同（差一个导航栏、
        // 或 dp 取整不同就会宽出一圈），直接抄页面卡片的实测宽度，卡片多宽弹窗就多宽
        int pageWidth = panelSized ? JinPanelActivity.lastCardWidth() : 0;
        int width = pageWidth > 0
                ? pageWidth
                : Math.min(Math.round(screenW * 0.86f), Ui.dp(c, 340));
        int radius = Ui.promptRadius(c);
        final Dialog[] holder = new Dialog[1];

        LinearLayout shell = new LinearLayout(c);
        shell.setOrientation(LinearLayout.VERTICAL);
        Ui.applyDialogBg(shell);
        shell.setClipToOutline(true);
        shell.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });

        card.setPadding(pad, pad, pad, Ui.dp(c, 6));
        ScrollView scroller = new ScrollView(c);
        scroller.setFillViewport(false);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroller.addView(card, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(scroller, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int barH = 0;
        if (actions != null && actions.length > 0) {
            // 与关于凚同款：底部一条全宽按钮栏。关于凚只有一个「返回」，
            // 这里有多个操作时每个占一整行，样式（字号/颜色/高度）仍与那个「返回」一致。
            // 按钮栏上方不再画分隔线：卡片底与按钮区同色，那条线看着像多出来的一道横杠
            for (final Action a : actions) {
                TextView t = Ui.text(c, a.text, 14,
                        a.primary ? c.getColor(R.color.blue) : Ui.TEXT_SECONDARY, true);
                t.setGravity(Gravity.CENTER);
                t.setOnClickListener(v -> {
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                    if (a.onClick != null) {
                        a.onClick.run();
                    }
                });
                t.setFocusable(false);
                int rowH = Ui.dp(c, 32);
                barH += rowH;
                shell.addView(t, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, rowH));
            }
        }

        holder[0] = new Dialog(c);
        holder[0].requestWindowFeature(Window.FEATURE_NO_TITLE);
        // 规矩：点空白处不关弹窗，只认按钮 / 返回手势（用户 15:54）
        holder[0].setCanceledOnTouchOutside(false);
        holder[0].setContentView(shell);
        Window w = holder[0].getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        holder[0].show();
        // 压暗 / 状态栏反色与长按图标弹窗同口径（2026-12-10 用户口径「所有弹窗一致」）；
        // 压暗走宿主页面 scrim，窗口 dim 会把状态栏图标刷白
        Ui.dimDialogSafe(holder[0]);
        Ui.attachLiquidBg(holder[0]);
        Ui.autoHideSettings(holder[0]);

        card.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        // 与页面卡片对齐时不能再给窗口留四周阴影空间：窗口多大卡片就多大，
        // 否则左右各多出 12dp，看起来比主列表宽一圈（关于凚那条老路径保持原样）
        int shadowPad = panelSized ? 0 : Ui.dp(c, 12);
        int statusTop = Ui.dp(c, 24);
        if (w != null && w.getDecorView().getRootWindowInsets() != null) {
            statusTop = w.getDecorView().getRootWindowInsets()
                    .getInsets(android.view.WindowInsets.Type.statusBars()).top;
        }
        int h;
        int cardTop;
        if (panelSized) {
            // 与居中卡片页（正在运行 / 耗电审计）完全对齐：直接取页面卡片实测的顶边与高度，
            // 两个窗口各自的 inset 口径不同，自己再算一遍会差几十 px
            int pageTop = JinPanelActivity.lastCardTop();
            int pageH = JinPanelActivity.lastCardHeight();
            if (pageTop >= 0 && pageH > 0) {
                h = pageH;
                cardTop = pageTop;
            } else {
                h = Math.round(screenH * 0.8f);
                cardTop = statusTop + Ui.dp(c, 40);
            }
        } else {
            h = Math.min(card.getMeasuredHeight() + barH + pad,
                    Math.round(screenH * 0.8f));
            // 与关于凚一致：顶部对齐状态栏下沿，底部给半屏面板留一截
            cardTop = statusTop;
        }
        if (w != null) {
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = width + shadowPad * 2;
            lp.height = h + shadowPad * 2;
            // 定位只能用「顶部 + 水平居中」这一套：换成 LEFT 精确给 x 的时候，
            // 窗口管理器会把 lp.y 当成含状态栏的绝对坐标，整张卡片会往下掉一个状态栏的高度。
            // 卡片本来就是屏幕居中的，居中定位算出的左边与实测只差 0~1px
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = cardTop - shadowPad;
            w.setAttributes(lp);
        }
        // 内容超高时强制回到顶部（与关于页一致）
        scroller.post(() -> scroller.scrollTo(0, 0));
        return holder[0];
    }
}
