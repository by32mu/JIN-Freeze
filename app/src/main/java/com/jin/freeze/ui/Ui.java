package com.jin.freeze.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.jin.freeze.R;

/** 复刻宿主卡片式列表的最小 UI 工厂。 */
public final class Ui {

    /** 主题色占位标记：真实颜色按当前深浅色从资源解析，见 {@link #resolve}。 */
    public static final int BLUE = 0x0100FF01;
    public static final int TEXT_PRIMARY = 0x0100FF02;
    public static final int TEXT_SECONDARY = 0x0100FF03;

    private Ui() {
    }

    /** 深色模式：把三个标记色解析成 values / values-night 中的实际颜色。 */
    public static int resolve(Context c, int color) {
        if (color == BLUE) {
            return color(c, R.color.blue);
        }
        if (color == TEXT_PRIMARY) {
            return color(c, R.color.text_primary);
        }
        if (color == TEXT_SECONDARY) {
            return color(c, R.color.text_secondary);
        }
        return color;
    }

    public static int primary(Context c) {
        return color(c, R.color.text_primary);
    }

    public static int secondary(Context c) {
        return color(c, R.color.text_secondary);
    }

    public static int blue(Context c) {
        return color(c, R.color.blue);
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(resolve(c, color));
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    public static LinearLayout card(Context c, int bgRes) {
        LinearLayout ll = new LinearLayout(c);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setBackgroundResource(bgRes);
        int p = dp(c, 12);
        ll.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 8);
        ll.setLayoutParams(lp);
        return ll;
    }

    public static TextView sectionTitle(Context c, String s) {
        TextView t = text(c, s, 14, BLUE, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(c, 6);
        lp.topMargin = dp(c, 14);
        lp.bottomMargin = dp(c, 8);
        t.setLayoutParams(lp);
        return t;
    }

    /** 状态卡片：左侧标题/说明，右侧若干胶囊按钮。 */
    public static LinearLayout statusCard(Context c, TextView title, TextView subtitle, TextView[] buttons) {
        LinearLayout card = card(c, R.drawable.bg_status);
        // 状态条按参考稿固定：左右 16dp、整体 55dp 高，内容在条内垂直居中
        card.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        card.setMinimumHeight(dp(c, 55));
        card.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        title.setTextSize(17);
        title.setTextColor(resolve(c, TEXT_PRIMARY));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        subtitle.setTextSize(12);
        subtitle.setTextColor(resolve(c, TEXT_SECONDARY));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(c, 4);
        left.addView(title);
        left.addView(subtitle, subLp);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(left, leftLp);

        for (TextView b : buttons) {
            stylePill(c, b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(c, 8);
            row.addView(b, lp);
        }
        card.addView(row);
        return card;
    }

    public static void stylePill(Context c, TextView b) {
        b.setBackgroundResource(R.drawable.bg_btn_white);
        b.setTextColor(resolve(c, BLUE));
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        int px = dp(c, 14);
        int py = dp(c, 7);
        b.setPadding(px, py, px, py);
        b.setGravity(Gravity.CENTER);
    }

    /** 胶囊下拉的选中回调：参数是选项下标。 */
    public interface ChipPick {
        void onPick(int index);
    }

    /**
     * 胶囊下拉：点胶囊才展开选项，选中的一项用蓝色加粗标出。
     * 「正在运行 / 耗电审计」上方的范围筛选与排序共用这一套，不再「点一下闷头切换」。
     *
     * @param labels   选项文案
     * @param selected 当前选中下标（-1 表示无）
     * @param onPick   选中回调，参数是下标
     */
    public static void showChipMenu(final View anchor, String[] labels, int selected,
                                    final ChipPick onPick) {
        Context c = anchor.getContext();
        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        applyDialogBg(panel);
        // 框本身几乎不留内边距，宽度直接等于胶囊文字宽度，看起来才像「贴在上面那行字下面」
        panel.setPadding(0, dp(c, 4), 0, dp(c, 4));

        final android.widget.PopupWindow pw = new android.widget.PopupWindow(panel,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setOutsideTouchable(true);
        pw.setElevation(dp(c, 6));

        int hp = dp(c, 12);
        int vp = dp(c, 7);
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on = i == selected;
            TextView t = text(c, labels[i], 13, on ? BLUE : TEXT_PRIMARY, on);
            t.setPadding(hp, vp, hp, vp);
            t.setSingleLine(true);
            // 左对齐：选项文字与上方胶囊文字同一条竖线
            t.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            t.setOnClickListener(v -> {
                pw.dismiss();
                onPick.onPick(index);
            });
            panel.addView(t, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        // 先量一遍，再把每行统一成最宽那行：框是规整的矩形，文字仍左对齐
        panel.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int maxW = 0;
        for (int i = 0; i < panel.getChildCount(); i++) {
            maxW = Math.max(maxW, panel.getChildAt(i).getMeasuredWidth());
        }
        for (int i = 0; i < panel.getChildCount(); i++) {
            View child = panel.getChildAt(i);
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) child.getLayoutParams();
            lp.width = maxW;
            child.setLayoutParams(lp);
        }
        try {
            // 贴胶囊正下方展开，左边缘与胶囊对齐（胶囊自身 12dp 内边距 = 选项的 12dp 内边距）；
            // 底部空间不够时系统会自动翻到上方
            pw.showAsDropDown(anchor, 0, dp(c, 4));
        } catch (Exception ignored) {
        }
    }

    /** 统计卡：左侧标签 + 右侧大数字。 */
    public static LinearLayout statCard(Context c, String label, TextView value, View.OnClickListener click) {
        LinearLayout card = card(c, R.drawable.bg_card);
        if (click != null) {
            card.setClickable(true);
            card.setOnClickListener(click);
        }
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = text(c, label, 15, TEXT_PRIMARY, false);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        value.setTextSize(24);
        value.setTextColor(resolve(c, BLUE));
        value.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(value);
        card.addView(row);
        return card;
    }

    /** 列表项：标题 + 说明 + 右侧箭头。 */
    public static LinearLayout itemCard(Context c, String title, String subtitle, View.OnClickListener click) {
        LinearLayout card = card(c, R.drawable.bg_card);
        card.setClickable(true);
        card.setOnClickListener(click);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(text(c, title, 16, TEXT_PRIMARY, false));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, 12, TEXT_SECONDARY, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(c, 5);
            left.addView(sub, lp);
        }
        card.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView arrow = new ImageView(c);
        arrow.setImageResource(R.drawable.ic_chevron);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20));
        al.leftMargin = dp(c, 8);
        card.addView(arrow, al);
        return card;
    }

    public static void addCard(LinearLayout container, View v) {
        container.addView(v);
    }

    /** 弹窗输入框统一处理：打开即聚焦并弹出输入法，键盘不遮挡输入框。 */
    public static void focusInputWhenShown(Dialog dialog, EditText input) {
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        input.setFocusableInTouchMode(true);
        input.requestFocus();
        input.postDelayed(() -> {
            InputMethodManager imm = (InputMethodManager) input.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 200);
    }

    /** 提示类弹窗的统一圆角（dp），与 bg_dialog 共用同一个 dimen。 */
    public static int promptRadius(Context c) {
        return c.getResources().getDimensionPixelSize(R.dimen.prompt_radius);
    }

    /**
     * 自定义内容弹窗做真圆角：窗口底透明、内容铺 bg_dialog 并按统一圆角裁切、宽度收窄不贴屏边。
     * 需在 {@link Dialog#show()} 之后（onShow 回调里）调用。
     */
    public static void roundDialog(Dialog dialog, View root, int widthInsetDp) {
        roundDialog(dialog, root, widthInsetDp, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    /** 指定高度版本：heightPx 传 WRAP_CONTENT 以外时固定高度，内部滚动区用 weight 撑开。 */
    public static void roundDialog(Dialog dialog, View root, int widthInsetDp, int heightPx) {
        int width = root.getContext().getResources().getDisplayMetrics().widthPixels
                - dp(root.getContext(), widthInsetDp);
        roundDialogWidth(dialog, root, width, heightPx);
    }

    /** 设置页弹窗：二级弹窗打开时先隐藏它，二级弹窗关掉后再恢复显示。 */
    private static Dialog settingsHost;
    private static int settingsChildCount;
    /** 已登记过自动隐藏的弹窗 decor，避免同一弹窗被重复圆角化时重复计数。 */
    private static final java.util.WeakHashMap<View, Boolean> autoHideTracked =
            new java.util.WeakHashMap<>();

    /** 设置页弹窗创建后登记；之后所有经 Ui 圆角化的二级弹窗都会自动隐藏/恢复它。 */
    public static void setSettingsHost(Dialog host) {
        settingsHost = host;
        settingsChildCount = 0;
    }

    /** 设置页弹窗关闭时取消登记。 */
    public static void clearSettingsHost(Dialog host) {
        if (settingsHost == host) {
            settingsHost = null;
            settingsChildCount = 0;
        }
    }

    /** 直接关掉设置页并取消登记（全屏快面板这类从列表调起的浮层用）。 */
    public static void dismissSettingsHost() {
        Dialog host = settingsHost;
        settingsHost = null;
        settingsChildCount = 0;
        if (host != null) {
            try {
                host.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * 标记这个弹窗不算设置页的二级弹窗：打开/关闭都不隐藏、不恢复设置页。
     * 必须在圆角化（autoHideSettings）之前调用。
     */
    public static void skipAutoHide(Dialog dialog) {
        Window w = dialog == null ? null : dialog.getWindow();
        View decor = w == null ? null : w.getDecorView();
        if (decor == null) {
            return;
        }
        synchronized (autoHideTracked) {
            autoHideTracked.put(decor, Boolean.TRUE);
        }
    }

    /**
     * 二级弹窗挂载时隐藏设置页，最后一个二级弹窗卸载时恢复设置页。
     * 覆盖「完成 / 取消 / 手势返回」三种关闭方式；嵌套弹窗用计数处理。
     */
    public static void autoHideSettings(Dialog child) {
        final Dialog host = settingsHost;
        Window window = child.getWindow();
        if (host == null || host == child || window == null) {
            return;
        }
        final View decor = window.getDecorView();
        if (decor == null) {
            return;
        }
        // 只处理同一页面内的二级弹窗：选择应用等另一个页面里的弹窗不能去恢复
        // 别处登记的设置页（宿主窗口 token 已失效，host.show() 会抛 BadTokenException 闪退）
        Activity hostActivity = unwrapActivity(host.getContext());
        Activity childActivity = unwrapActivity(child.getContext());
        if (hostActivity == null || childActivity == null || hostActivity != childActivity) {
            return;
        }
        synchronized (autoHideTracked) {
            if (autoHideTracked.put(decor, Boolean.TRUE) != null) {
                return;
            }
        }
        final boolean[] counted = {false};
        if (decor.isAttachedToWindow()) {
            counted[0] = true;
            settingsChildCount++;
            if (host.isShowing()) {
                host.hide();
            }
        }
        decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (settingsHost != host || counted[0]) {
                    return;
                }
                counted[0] = true;
                settingsChildCount++;
                if (host.isShowing()) {
                    host.hide();
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                if (!counted[0]) {
                    return;
                }
                counted[0] = false;
                settingsChildCount = Math.max(0, settingsChildCount - 1);
                if (settingsHost != host || settingsChildCount > 0 || host.isShowing()) {
                    return;
                }
                Activity a = unwrapActivity(host.getContext());
                if (a == null || a.isFinishing()
                        || (Build.VERSION.SDK_INT >= 17 && a.isDestroyed())) {
                    return;
                }
                try {
                    host.show();
                } catch (Exception ignored) {
                    // 页面刚好在销毁途中时窗口 token 可能已失效，恢复失败不影响后续使用
                }
            }
        });
    }

    /** 从 Context / ContextThemeWrapper 里取出宿主 Activity。 */
    private static Activity unwrapActivity(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) {
                return (Activity) c;
            }
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** 直接指定宽度（px）的版本，给需要收窄的小弹窗用。 */
    public static void roundDialogWidth(Dialog dialog, View root, int widthPx, int heightPx) {
        Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        // 液态皮肤先铺窗口底色光；非液态保持全透明
        if (Skin.flowing(root.getContext())) {
            attachLiquidBg(dialog);
            // 系统遮罩压得太黑会把色光吃掉，只留一点点保证文字对比
            w.setDimAmount(0.10f);
        } else {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        applyDialogBg(root);
        final int radius = promptRadius(root.getContext());
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        root.setClipToOutline(true);
        w.setLayout(widthPx, heightPx);
        autoHideSettings(dialog);
    }

    /**
     * 「同步全局」壁纸底：没开同步全局或没设壁纸时返回 null，调用方回落默认 bg_dialog。
     */
    public static android.graphics.drawable.Drawable globalWallpaperBg(Context c) {
        android.graphics.Bitmap bmp = WallpaperSource.globalBitmap(c);
        if (bmp == null) {
            return null;
        }
        return wallpaperWithScrim(bmp, WallpaperSource.globalBrightness(c));
    }

    /**
     * 当前皮肤的整页背景：有「同步全局」壁纸就用壁纸，否则按皮肤/深浅取页面底渐变色。
     * 半屏浮层页用它整页铺底，替代原来那层压暗主界面的透黑遮罩。
     */
    public static android.graphics.drawable.Drawable pageBg(Context c) {
        android.graphics.drawable.Drawable wp = globalWallpaperBg(c);
        if (wp != null) {
            return wp;
        }
        boolean night = Skin.night(c);
        int family = Skin.glassFamily(c);
        int top, bottom;
        if (Skin.liquidGlass(c)) {
            top = LiquidGlassBg.bgTop(night);
            bottom = LiquidGlassBg.bgBottom(night);
        } else if (family >= 0) {
            top = GlassPalettes.bgTop(family, night);
            bottom = GlassPalettes.bgBottom(family, night);
        } else if (Skin.classic(c)) {
            top = ClassicBg.bgTop(night);
            bottom = ClassicBg.bgBottom(night);
        } else {
            top = LiquidThemes.bgTop(Skin.theme(c), night);
            bottom = LiquidThemes.bgBottom(Skin.theme(c), night);
        }
        return new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top, bottom});
    }

    /**
     * 全应用统一的一套壁纸底：明暗度 0–100 叠黑（100 = 原图），
     * 100–200 叠白提亮（200 = 全白）；出厂 100 就是原图亮度。
     */
    public static android.graphics.drawable.Drawable wallpaperWithScrim(android.graphics.Bitmap bmp, int brightPct) {
        int b = Math.max(0, Math.min(200, brightPct));
        int overlay;
        if (b <= 100) {
            overlay = Math.round(255f * (100 - b) / 100f) << 24;
        } else {
            overlay = (Math.round(255f * (b - 100) / 100f) << 24) | 0x00FFFFFF;
        }
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                new WallpaperDrawable(bmp, 0),
                new ColorDrawable(overlay)});
    }

    /**
     * 壁纸底上的正文色：按「壁纸调过明暗度后的实际亮度」自动选白字或黑字，
     * 亮壁纸用黑字、暗壁纸用白字，避免高亮壁纸上白字看不见。
     */
    public static int wallpaperFg(android.graphics.Bitmap bmp, int brightPct) {
        return wallpaperDark(bmp, brightPct) ? Color.WHITE : 0xFF1A1A1A;
    }

    /** 壁纸底上的次要文字色：与正文同一套明暗判断，透明度略低。 */
    public static int wallpaperFgSecondary(android.graphics.Bitmap bmp, int brightPct) {
        return wallpaperDark(bmp, brightPct) ? 0xCCFFFFFF : 0x991A1A1A;
    }

    /** 壁纸底上的分割线色：跟着正文色一起切换。 */
    public static int wallpaperDivider(android.graphics.Bitmap bmp, int brightPct) {
        return wallpaperDark(bmp, brightPct) ? 0x33FFFFFF : 0x1F000000;
    }

    /**
     * 设置页圆形标识底：跟壁纸明暗成对切换，圈在壁纸上要跳出来，图标跟圈反衬。
     * 暗壁纸 → 浅色圈；亮壁纸 → 深色圈；没壁纸跟主题（白天浅圈、夜间深圈）。
     */
    public static android.graphics.drawable.Drawable okBadgeBg(Context c) {
        // 流光下壁纸被忽略，标识底跟主题走
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        boolean lightDisc;
        if (bmp != null) {
            lightDisc = wallpaperDark(bmp, WallpaperSource.globalBrightness(c));
        } else {
            lightDisc = !Skin.night(c);
        }
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(lightDisc ? 0xFFF1F5FF : 0xFF1C1F24);
        g.setStroke(dp(c, 1), lightDisc ? 0x33000000 : 0x55FFFFFF);
        return g;
    }

    /** 圆形标识里的图标色：跟 okBadgeBg 反衬，浅圈深标、深圈浅标。 */
    public static int okBadgeIconColor(Context c) {
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        boolean lightDisc = bmp != null
                ? wallpaperDark(bmp, WallpaperSource.globalBrightness(c))
                : !Skin.night(c);
        return lightDisc ? 0xFF1A1A1A : Color.WHITE;
    }

    /**
     * 壁纸调过明暗度后是否偏暗：12×12 网格采样取平均相对亮度，
     * 低于 0.30 视为暗底用白字，否则用黑字。
     */
    public static boolean wallpaperDark(android.graphics.Bitmap bmp, int brightPct) {
        if (bmp == null || bmp.isRecycled()) {
            return true;
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int stepX = Math.max(1, w / 12);
        int stepY = Math.max(1, h / 12);
        double sum = 0;
        int n = 0;
        for (int y = stepY / 2; y < h; y += stepY) {
            for (int x = stepX / 2; x < w; x += stepX) {
                int p = bmp.getPixel(x, y);
                sum += 0.2126 * linear(((p >> 16) & 0xff) / 255.0)
                        + 0.7152 * linear(((p >> 8) & 0xff) / 255.0)
                        + 0.0722 * linear((p & 0xff) / 255.0);
                n++;
            }
        }
        if (n == 0) {
            return true;
        }
        // 0–100 压黑只剩 b% 亮度；100–200 往白色方向提亮
        int b = Math.max(0, Math.min(200, brightPct));
        double l = sum / n;
        if (b <= 100) {
            l = l * b / 100.0;
        } else {
            l = l + (1 - l) * (b - 100) / 100.0;
        }
        return l < 0.30;
    }

    /** sRGB 分量转线性亮度（相对亮度公式用）。 */
    private static double linear(double v) {
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /**
     * 标记「面板卡片底板」的 tag 键：applyDialogBg 设背景时打上，
     * 「设置页与快面板透明度」只认这一层（不去猜 decor 里哪个容器是卡片）。
     */
    public static final int TAG_PANEL_CARD = 0x0A1B2C60;

    /**
     * 弹窗/面板底板：开了「同步全局」就用壁纸做底，否则默认 bg_dialog。
     * 壁纸底不是圆角 drawable，按 bg_dialog 同款圆角裁切，换底后保持原有圆角。
     */
    public static void applyDialogBg(View v) {
        Context c = v.getContext();
        v.setTag(TAG_PANEL_CARD, Boolean.TRUE);
        // 光晕优先：面板中心几乎透明，边缘按「光影」模式只留 1dp 细描边 + 高光
        if (Skin.liquidGlass(c)) {
            applyLiquidGlassPanelBg(v, Skin.night(c));
            hostTint(v);
            return;
        }
        // 光影家族（光影 / 冰霜 / 深海）：卡片是「柔光 + 渐变 + 顶部高光 + 细描边」，
        // 不是一层平白雾；配色由 GlassPane 内部按皮肤分发
        if (Skin.glassFamily(c) >= 0) {
            applyGlassPanelBg(v, Skin.night(c));
            hostTint(v);
            return;
        }
        // 液态皮肤优先：面板做成半透明玻璃，让窗口底下的液态层透出来
        if (Skin.flowing(c)) {
            // 玻璃只留薄雾：压太厚（72%/68%）会把卡片里的色光盖成纯白/纯黑，
            // 看起来就是「边缘外渲染了、里面没渲染」
            if (Skin.classic(c)) {
                // 浅灰白「默认」皮肤：页面底是 #F2F5F9，面板必须亮一档才分得出层次。
                // 面板与页面同色时，「设置页与快面板透明度」拉低后透出来的还是同一块浅灰，
                // 中间看着完全没变（只有边缘阴影在动），所以这里用纯白卡片。
                applyFlatPanelBg(v, ClassicBg.panelFill(Skin.night(c)));
            } else {
                applyLiquidPanelBg(v, liquidGlassPct(c, Skin.night(c)));
            }
            hostTint(v);
            return;
        }
        android.graphics.drawable.Drawable wp = globalWallpaperBg(c);
        if (wp != null) {
            v.setBackground(wp);
            final int radius = promptRadius(c);
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            v.setClipToOutline(true);
        } else {
            v.setBackgroundResource(R.drawable.bg_dialog);
        }
        hostTint(v);
    }

    /**
     * 给居中卡片补一圈 1dp 边缘高光。
     *
     * <p>设置页的卡片底本身带细描边，勾得出轮廓；「正在运行 / 耗电审计」这类页面的底板
     * 与页面同色（{@link #applyDialogBg} 的纯色分支），两层像素完全相同，
     * 边界就消失了——用户看到的就是「设置页有高光、这两页没有」。
     * 玻璃家族与光晕的面板底自带细边，这里不重复叠，避免边缘发粗。
     */
    public static void applyPanelEdge(View v) {
        if (v == null) {
            return;
        }
        Context c = v.getContext();
        if (Skin.glassFamily(c) >= 0 || Skin.liquidGlass(c)) {
            return;
        }
        boolean night = Skin.night(c);
        int edge = night ? 0x2EFFFFFF : 0xB8FFFFFF;
        GradientDrawable rim = new GradientDrawable();
        rim.setShape(GradientDrawable.RECTANGLE);
        rim.setCornerRadius(promptRadius(c));
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(Math.max(1, Math.round(
                c.getResources().getDisplayMetrics().density)), edge);
        android.graphics.drawable.Drawable base = v.getBackground();
        if (base == null) {
            v.setBackground(rim);
            return;
        }
        LayerDrawable ld = new LayerDrawable(new android.graphics.drawable.Drawable[]{base, rim});
        v.setBackground(ld);
    }

    /** 纯色面板（浅灰白皮肤）：一块整色圆角卡片，圆角与 bg_dialog 一致。 */
    private static void applyFlatPanelBg(View v, int color) {        Context c = v.getContext();
        float radius = promptRadius(c);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        g.setColor(color);
        v.setBackground(g);
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 玻璃皮肤的面板：柔光垫底 + 玻璃盖面（渐变 / 高光 / 细描边），圆角与 bg_dialog 一致。
     * 盖面自己也吃 alpha，所以「设置页与快面板透明度」拉滑块时卡片会整体变淡。
     */
    private static void applyGlassPanelBg(View v, boolean night) {
        Context c = v.getContext();
        float radius = promptRadius(c);
        // 光影 / 冰霜 / 深海（深浅两种模式都是）：设置页 / 快面板卡片与页面背景**同色**，
        // 不再叠玻璃白 / 渐变，不发亮也不发黑；只留 1dp 细描边勾轮廓。
        // 不走 LiquidBgDrawable + GlassPane 自绘层——实测这台机器（vivo V2352A）弹窗里
        // 自绘底色/填充整层不上屏，只有普通 Paint（描边）和系统 GradientDrawable 能稳定渲染。
        // 配色由 GlassPalettes 按皮肤分发（FROST / GLASS / ABYSS 各取各的 bgTop / bgBottom）。
        if (Skin.glassFamily(c) >= 0) {
            int family = Skin.glassFamily(c);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(radius);
            int top = GlassPalettes.bgTop(family, night);
            int bottom = GlassPalettes.bgBottom(family, night);
            if (top == bottom) {
                g.setColor(top);
            } else {
                g.setColors(new int[]{top, bottom});
                g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            }
            g.setStroke(Math.max(1, Math.round(c.getResources().getDisplayMetrics().density)),
                    GlassPalettes.paneStroke(family, night));
            v.setBackground(g);
            final float r = radius;
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                }
            });
            v.setClipToOutline(true);
            return;
        }
        v.setBackground(glassLayerBg(c, night, radius));
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /** 玻璃底：柔光（{@link LiquidBgDrawable}）+ 玻璃盖面（{@link GlassPane}）。 */
    public static android.graphics.drawable.Drawable glassLayerBg(
            Context c, boolean night, float radiusPx) {
        LiquidBgDrawable glow = new LiquidBgDrawable(c);
        glow.start();
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                glow, new GlassPane(c, night, radiusPx)});
    }

    /**
     * 光影皮肤下的圆形按钮底（底部冻结/解冻那颗）：页面同色的冷调渐变 + 减浓玻璃盖面。
     *
     * <p>两处都跟面板不同：其一底色不用柔光层——四团柔光压进 48dp 的小圆里会全叠在一起，
     * 整颗被糊成一片白，比页面亮一大截；其二盖面倍率降到 0.42，否则面板那套
     * （#96 白 → #28 白 + 61% 高光）铺在小圆上同样是死白。现在保留的是
     * 「上亮下暗 + 左上高光 + 一圈细边」的玻璃结构，亮度与页面基本齐平。
     */
    public static android.graphics.drawable.Drawable glassFabBg(
            Context c, boolean night, float radiusPx) {
        // 底色只是一层和页面底部同色的冷调渐变，玻璃感靠 GlassPane 的白高光 + 细描边，
        // 不再往按钮里塞柔光（小圆会把柔光压缩成一整片白）；
        // 配色按皮肤分发（光影 / 冰霜 / 深海各自一套）
        int skin = Skin.get(c);
        // 与参考 APK 一致：默认皮肤（典藏 TREASURE）也走这套
        // GradientDrawable(fabBgTop/Bottom) + GlassPane(0.42f, fab=true) 玻璃层叠，
        // 不另造专用底；系统阴影由 applyFlowingFabBackdrop 的 elevation=0 关掉。
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{GlassPalettes.fabBgTop(skin, night),
                                GlassPalettes.fabBgBottom(skin, night)});
        base.setCornerRadius(radiusPx);
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                base, new GlassPane(c, night, radiusPx, 0.42f, true)});
    }

    // ---------- 光晕：透明底 + 光影式干净细边 ----------

    /** 光晕面板：模糊壁纸垫底 + 光影式细边盖面，圆角与 bg_dialog 一致。 */
    private static void applyLiquidGlassPanelBg(View v, boolean night) {
        Context c = v.getContext();
        float radius = promptRadius(c);
        // 光晕：设置页 / 快面板卡片与页面背景同色（深色 #0D1323、浅色冰蓝渐变），
        // 不走自绘层——同冰霜 / 深海，这台机器弹窗里自绘填充不上屏，只有
        // 系统 GradientDrawable 能稳定渲染；只留 1dp 细描边勾轮廓。
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(radius);
        if (night) {
            g.setColor(LiquidGlassBg.bgTop(true));
        } else {
            g.setColors(new int[]{LiquidGlassBg.bgTop(false), LiquidGlassBg.bgBottom(false)});
            g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        }
        g.setStroke(Math.max(1, Math.round(c.getResources().getDisplayMetrics().density)),
                LiquidGlassBg.strokeTop(night));
        v.setBackground(g);
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 光晕底：卡片自己画一份「放大错位的模糊壁纸」垫底。
     * 不垫这层就会把弹窗后面的列表文字/图标一起透出来造成叠字；
     * 垫了之后玻璃里的色块与页面错开，才有「透过玻璃看」的层次。
     */
    public static android.graphics.drawable.Drawable liquidGlassLayerBg(
            Context c, boolean night, float radiusPx) {
        LiquidBgDrawable glow = new LiquidBgDrawable(c);
        glow.start();
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                glow, new LiquidGlassPane(c, night, radiusPx)});
    }

    /** 光晕圆形按钮：半透底 + 光影式细描边（小圆不能铺满高光）。 */
    public static android.graphics.drawable.Drawable liquidGlassFabBg(
            Context c, boolean night, float radiusPx) {
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{LiquidGlassBg.fabBgTop(night),
                                LiquidGlassBg.fabBgBottom(night)});
        base.setCornerRadius(radiusPx);
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                base, new LiquidGlassPane(c, night, radiusPx, true)});
    }

    /**
     * 「选择应用」页卡片：半透底 + 光影式细边，选中态压一层蓝。
     * 纯白卡片在模糊壁纸上会像贴纸，这里和页面同一套玻璃语言。
     */
    public static android.graphics.drawable.Drawable liquidGlassCardBg(
            Context c, boolean night, float radiusPx, boolean selected) {
        android.graphics.drawable.GradientDrawable base =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{LiquidGlassBg.fabBgTop(night),
                                LiquidGlassBg.fabBgBottom(night)});
        base.setCornerRadius(radiusPx);
        if (selected) {
            base.setColor(night ? 0x405B7FD0 : 0x60C7DEFF);
        }
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{
                base, new LiquidGlassPane(c, night, radiusPx)});
    }

    /** 液态皮肤的玻璃面板：液态色光垫底 + 半透明玻璃盖面，圆角与 bg_dialog 一致。 */
    private static void applyLiquidPanelBg(View v, int pct) {
        Context c = v.getContext();
        boolean night = Skin.night(c);
        float radius = promptRadius(c);
        // 玻璃本身不透明、窗口底在部分 ROM 上不画，所以液态必须叠进卡片自己的背景，
        // 否则只剩一层半透明玻璃 = 「直接透明了、没渲染」
        v.setBackground(liquidLayerBg(c, night, pct, radius));
        final float r = radius;
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * 玻璃层统一档位：只留一层薄雾保证文字可读，色光要明显透出来。
     * 夜间色团更饱和，多压一点点给浅色文字让路。
     */
    public static int liquidGlassPct(boolean night) {
        return night ? 22 : 12;
    }

    /**
     * 带皮肤判断的玻璃档位：经典是纯色底板，不能再叠白雾（会把 #F1F4F9 提亮 1~2 阶，
     * 偏离用户给的实物色），玻璃层直接透明，卡片底色就是 ClassicBg 的纯色。
     */
    public static int liquidGlassPct(Context c, boolean night) {
        if (Skin.classic(c)) {
            return 0;
        }
        return liquidGlassPct(night);
    }

    /**
     * 流光玻璃底：底层 LiquidBgDrawable（10fps 漂移）+ 上层半透明玻璃。
     * 圆角由调用方 clipToOutline 裁，这里两层都画满 bounds。
     */
    public static android.graphics.drawable.Drawable liquidLayerBg(
            Context c, boolean night, int glassPct, float radiusPx) {
        LiquidBgDrawable liquid = new LiquidBgDrawable(c);
        liquid.start();
        GradientDrawable glass = new GradientDrawable();
        glass.setShape(GradientDrawable.RECTANGLE);
        glass.setCornerRadius(radiusPx);
        glass.setColor(LiquidBgView.glassColor(c, night, glassPct));
        return new LayerDrawable(new android.graphics.drawable.Drawable[]{liquid, glass});
    }

    /** AlertDialog 的确定/取消按钮统一蓝色，避免夜间主题下深底深字。 */
    private static void tintAlertButtons(View v) {
        if (v instanceof android.widget.Button) {
            ((android.widget.Button) v).setTextColor(color(v.getContext(), R.color.blue));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                tintAlertButtons(g.getChildAt(i));
            }
        }
    }

    /** 分组展开、动态重建都在布局之后发生：每次布局完都校一遍字色（幂等，只在颜色变化时动）。 */
    private static void hostTint(View v) {
        if (v.getTag(TAG_TINT_HOOKED) == null) {
            v.setTag(TAG_TINT_HOOKED, Boolean.TRUE);
            v.getViewTreeObserver().addOnGlobalLayoutListener(() -> tintTree(v));
        }
        v.post(() -> tintTree(v));
    }

    /**
     * 弹窗窗口底统一清成透明。
     * 液态皮肤的色光由卡片自己的 liquidLayerBg 承担（View 背景必画）；
     * 以前把色光挂在窗口底，会在卡片四周的阴影留白里露出一圈，看起来就是「边缘多了一层」。
     */
    public static void attachLiquidBg(Dialog dialog) {
        if (dialog == null || dialog.getWindow() == null) {
            return;
        }
        Window w = dialog.getWindow();
        View decor = w.getDecorView();
        if (decor != null) {
            stopLiquid(decor.getBackground());
            decor.setBackground(null);
        }
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    /** 切回默认皮肤时同样保证窗口底全透明（与 attachLiquidBg 现在同义，保留调用点）。 */
    public static void detachLiquidBg(Dialog dialog) {
        attachLiquidBg(dialog);
    }

    private static void stopLiquid(android.graphics.drawable.Drawable d) {
        if (d instanceof LiquidBgDrawable) {
            ((LiquidBgDrawable) d).stop();
        }
    }

    /** 记录 TextView 原始文字色，壁纸关掉时按原样还原。 */
    private static final int TAG_ORIG_TEXT_COLOR = 0x0A1B2C40;
    /** 布局监听只挂一次。 */
    private static final int TAG_TINT_HOOKED = 0x0A1B2C42;
    /** 图标原始 tint，壁纸关掉时还原。 */
    private static final int TAG_ORIG_TINT = 0x0A1B2C43;
    /**
     * 文字原本是哪一档（1=主色 2=次要色）。深浅色切换后 values 与 values-night 的主/次色
     * 可能都是深色，只比对颜色会把主色误判成次要色（表现为「名单为空」被压成浅灰）。
     */
    private static final int TAG_ORIG_ROLE = 0x0A1B2C44;
    private static final int TAG_ORIG_TINT_ROLE = 0x0A1B2C45;
    /** 状态值（已开启/已关闭等）的原始色：壁纸底上按「蓝色=开 / 灰色=关」重新取色。 */
    private static final int TAG_ORIG_VALUE_COLOR = 0x0A1B2C46;
    private static final int ROLE_PRIMARY = 1;
    private static final int ROLE_SECONDARY = 2;

    /** 普通页面（选择应用等）：开了同步全局时按壁纸明暗统一文字/图标色。 */
    public static void tintPage(View root) {
        tintTree(root);
    }

    /** 一次取好壁纸与明暗度，整棵树共用。 */
    private static void tintTree(View root) {
        Context c = root.getContext();
        // 流光皮肤下自定义壁纸被忽略：底是色光玻璃，若还按看不见的壁纸反色，
        // 浅色流光会被反成白字（深色流光反而看着正常）
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        tintForWallpaper(root, c, bmp, WallpaperSource.globalBrightness(c));
    }

    /** 状态值被业务代码改写后调用：清掉旧快照，下次布局按新语义重新反色。 */
    public static void resetValueTint(TextView tv) {
        if (tv == null) {
            return;
        }
        tv.setTag(TAG_ORIG_VALUE_COLOR, null);
        tv.post(() -> tintTree(tv));
    }

    /** 按壁纸明暗统一切换正文/次要文字色（只换主题主/次文字色，蓝色等的强调色保持原样）；
     * 没有壁纸底时还原成原始色。
     */
    private static void tintForWallpaper(View v, Context c, android.graphics.Bitmap bmp, int dim) {
        // 圆形标识底跟着壁纸明暗换色，和图标反衬，避免「深底深标」看不见
        if ("ok_badge".equals(v.getTag())) {
            v.setBackground(okBadgeBg(c));
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            // 状态值（已开启/已关闭）配色只认 okValueColor 口径：壁纸/还原都不能改它别的语义，
            // 但压在壁纸底上必须跟着反色，否则深壁纸下「已关闭」的灰字直接看不见。
            if ("ok_val".equals(tv.getTag())) {
                int cur = tv.getCurrentTextColor();
                Object savedVal = tv.getTag(TAG_ORIG_VALUE_COLOR);
                if (!(savedVal instanceof Integer)) {
                    savedVal = cur;
                    tv.setTag(TAG_ORIG_VALUE_COLOR, cur);
                }
                int origVal = (Integer) savedVal;
                int target = origVal;
                if (bmp != null) {
                    // 蓝色代表「开」，反成壁纸高对比色；灰色代表「关」，反成次要色
                    target = origVal == color(c, R.color.blue)
                            ? wallpaperFg(bmp, dim)
                            : wallpaperFgSecondary(bmp, dim);
                }
                if (cur != target) {
                    tv.setTextColor(target);
                }
                return;
            }
            Object saved = tv.getTag(TAG_ORIG_TEXT_COLOR);
            if (!(saved instanceof Integer)) {
                int cur = tv.getCurrentTextColor();
                saved = cur;
                tv.setTag(TAG_ORIG_TEXT_COLOR, saved);
                // 首次记录时把「主色 / 次要色」的语义一起记住，后续不再靠颜色值比对
                Object role = tv.getTag(TAG_ORIG_ROLE);
                if (!(role instanceof Integer)) {
                    int r = cur == color(c, R.color.text_primary) ? ROLE_PRIMARY
                            : (cur == color(c, R.color.text_secondary) ? ROLE_SECONDARY : 0);
                    if (r != 0) {
                        tv.setTag(TAG_ORIG_ROLE, r);
                    }
                }
            }
            int orig = (Integer) saved;
            int target = orig;
            if (bmp != null) {
                Object roleObj = tv.getTag(TAG_ORIG_ROLE);
                int role = roleObj instanceof Integer ? (Integer) roleObj : 0;
                if (role == ROLE_PRIMARY) {
                    target = wallpaperFg(bmp, dim);
                } else if (role == ROLE_SECONDARY) {
                    target = wallpaperFgSecondary(bmp, dim);
                }
            }
            if (tv.getCurrentTextColor() != target) {
                tv.setTextColor(target);
            }
        } else if (v instanceof ImageView) {
            // 左侧小图标这类用 tint 上色的图标，也一起跟随壁纸
            ImageView iv = (ImageView) v;
            android.content.res.ColorStateList tint = iv.getImageTintList();
            if (tint != null) {
                int cur = tint.getDefaultColor();
                Object savedTint = iv.getTag(TAG_ORIG_TINT);
                if (!(savedTint instanceof Integer)
                        && (cur == color(c, R.color.text_primary)
                        || cur == color(c, R.color.text_secondary))) {
                    iv.setTag(TAG_ORIG_TINT, cur);
                    iv.setTag(TAG_ORIG_TINT_ROLE, cur == color(c, R.color.text_primary)
                            ? ROLE_PRIMARY : ROLE_SECONDARY);
                    savedTint = cur;
                }
                if (savedTint instanceof Integer) {
                    int orig = (Integer) savedTint;
                    int target = orig;
                    if (bmp != null) {
                        Object tintRoleObj = iv.getTag(TAG_ORIG_TINT_ROLE);
                        int role = tintRoleObj instanceof Integer ? (Integer) tintRoleObj : 0;
                        if (role == ROLE_PRIMARY) {
                            target = wallpaperFg(bmp, dim);
                        } else if (role == ROLE_SECONDARY) {
                            target = wallpaperFgSecondary(bmp, dim);
                        }
                    }
                    if (cur != target) {
                        iv.setImageTintList(android.content.res.ColorStateList.valueOf(target));
                    }
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                tintForWallpaper(g.getChildAt(i), c, bmp, dim);
            }
        }
    }

    /**
     * 富文本（加粗标题、更新日志版本号等）在壁纸底上的主色：
     * 开了同步全局就按壁纸明暗自动取白/黑，否则用主题主色；构建富文本时直接用它。
     */
    public static int wpPrimary(Context c) {
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        return bmp == null ? color(c, R.color.text_primary)
                : wallpaperFg(bmp, WallpaperSource.globalBrightness(c));
    }

    /** 富文本在壁纸底上的次要色：与主色同一套明暗判断。 */
    public static int wpSecondary(Context c) {
        android.graphics.Bitmap bmp = Skin.flowing(c) ? null : WallpaperSource.globalBitmap(c);
        return bmp == null ? color(c, R.color.text_secondary)
                : wallpaperFgSecondary(bmp, WallpaperSource.globalBrightness(c));
    }

    /** 弹窗卡片是否已套过阴影壳（避免重复 wrap）。 */
    private static final int TAG_SHADOW_SHELL = 0x0A1B2C3F;

    /**
     * 与设置面板同款的弹窗阴影：把弹窗内容卡片包进带 12dp 留白的壳里（上下左右一致），
     * 卡片本体按圆角画 elevation 阴影；窗口底改成透明，阴影才画得出来。
     * 返回留白宽度（px），调用方按 width + pad * 2 设窗口宽度、height + pad * 2 设窗口高度。
     */
    public static int wrapShadow(Dialog dialog) {
        Context c = dialog.getContext();
        int pad = dp(c, 12);
        Window w = dialog.getWindow();
        if (w == null) {
            return pad;
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return pad;
        }
        View content = decor.findViewById(android.R.id.content);
        View card = content;
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            card = ((ViewGroup) content).getChildAt(0);
        }
        if (card == null || !(card.getParent() instanceof ViewGroup)) {
            return pad;
        }
        if (card.getTag(TAG_SHADOW_SHELL) == null) {
            ViewGroup parent = (ViewGroup) card.getParent();
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            int childHeight = lp != null && lp.height == ViewGroup.LayoutParams.MATCH_PARENT
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;
            parent.removeView(card);
            FrameLayout shell = new FrameLayout(c);
            shell.setClipChildren(false);
            shell.setClipToPadding(false);
            shell.setPadding(pad, pad, pad, pad);
            shell.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, childHeight));
            if (lp != null) {
                parent.addView(shell, lp);
            } else {
                parent.addView(shell, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            card.setTag(TAG_SHADOW_SHELL, Boolean.TRUE);
            // 窗口底透明，阴影才能画到窗口里
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        boolean night = (c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        card.setElevation(dp(c, night ? 18 : 10));
        // 只要四周淡淡的环境阴影：点光源阴影（主要落在下方，底部会比顶部明显）不要
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            card.setOutlineSpotShadowColor(Color.TRANSPARENT);
        }
        return pad;
    }

    /**
     * 半屏形态：把弹窗整体抬到面板上沿之上（limitY 为面板上沿的屏幕 y），
     * 先等首帧量到真实高度再定位；上方空间不够时收高度，绝压住下面的半屏列表。
     */
    public static void keepAboveBottomLimit(Dialog dialog, int limitY,
                                            int statusBarInset, int gapPx) {
        if (dialog == null || limitY <= 0) {
            return;
        }
        Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        decor.post(() -> {
            int h = decor.getHeight();
            if (h <= 0) {
                return;
            }
            int avail = limitY - gapPx - statusBarInset;
            WindowManager.LayoutParams lp = w.getAttributes();
            if (h > avail && avail > dp(decor.getContext(), 170)) {
                lp.height = avail;
                h = avail;
            }
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = Math.max(0, avail - h);
            w.setAttributes(lp);
        });
    }

    /**
     * 失败/短提示小弹窗：比系统 AlertDialog 更窄，圆角卡片，按钮只有一句。
     * 冻结失败、解冻失败、打开失败这类提示统一用它。
     */
    public static android.app.AlertDialog smallDialog(Context c, String title,
                                                      CharSequence message, String button) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        applyDialogBg(card);
        int pad = dp(c, 16);
        card.setPadding(pad, dp(c, 14), pad, dp(c, 6));
        card.addView(text(c, title, 14, TEXT_PRIMARY, true));
        if (message != null && message.length() > 0) {
            TextView m = text(c, message, 12, TEXT_SECONDARY, false);
            m.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(c, 8);
            card.addView(m, mlp);
        }
        TextView b = text(c, button, 12, BLUE, true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        android.util.TypedValue ripple = new android.util.TypedValue();
        if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            b.setBackgroundResource(ripple.resourceId);
        }
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 32));
        blp.gravity = Gravity.END;
        blp.topMargin = dp(c, 4);
        card.addView(b, blp);

        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(c)
                .setView(card).create();
        b.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        int screen = c.getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(screen - dp(c, 72), dp(c, 280));
        roundDialogWidth(dialog, card, width, ViewGroup.LayoutParams.WRAP_CONTENT);
        return dialog;
    }

    /**
     * 标准 AlertDialog 的圆角兜底：系统内容面板自带一张不透明方角底，会把主题里
     * bg_dialog 的圆角盖住。这里把窗口底清空，内容面板换成同一张 bg_dialog，并按
     * 同一个圆角裁切，内部按钮的底与触感也一起收进圆角。
     * 需在 {@link Dialog#show()} 之后调用。
     */
    public static void roundAlertDialog(Dialog dialog) {
        Window w = dialog.getWindow();
        if (w == null) {
            return;
        }
        // 液态先铺色光窗口底；非液态才清成全透明（避免把已铺的色光盖掉）
        if (Skin.flowing(dialog.getContext())) {
            attachLiquidBg(dialog);
            w.setDimAmount(0.10f);
        } else {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        View decor = w.getDecorView();
        if (decor == null) {
            return;
        }
        View content = decor.findViewById(android.R.id.content);
        View panel = content;
        if (content instanceof ViewGroup && ((ViewGroup) content).getChildCount() > 0) {
            panel = ((ViewGroup) content).getChildAt(0);
        } else if (panel == null && decor instanceof ViewGroup
                && ((ViewGroup) decor).getChildCount() > 0) {
            // 个别 ROM 的对话框没有 android.R.id.content，退一格用 decor 的第一个子 View
            panel = ((ViewGroup) decor).getChildAt(0);
        }
        if (panel == null) {
            return;
        }
        applyDialogBg(panel);
        // 系统 AlertDialog 的标题用的是平台主题色，不是我们的 text_primary：
        // 壁纸反色按「主色/次要色」识别，认不出它就一直黑字压在深壁纸上。
        // 这里先归一到主题主色并清掉旧快照，之后的统一下发就能正常反色。
        int titleId = panel.getResources().getIdentifier("alertTitle", "id", "android");
        View alertTitle = titleId != 0 ? panel.findViewById(titleId) : null;
        if (alertTitle instanceof TextView) {
            alertTitle.setTag(TAG_ORIG_TEXT_COLOR, null);
            alertTitle.setTag(TAG_ORIG_ROLE, null);
            ((TextView) alertTitle).setTextColor(color(panel.getContext(), R.color.text_primary));
        }
        // 系统 AlertDialog 的按钮色不跟随我们的主题：夜间会变成深底深字，统一改成蓝色
        final View tintPanel = panel;
        tintAlertButtons(tintPanel);
        tintPanel.post(() -> tintAlertButtons(tintPanel));
        final int radius = promptRadius(panel.getContext());
        panel.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        panel.setClipToOutline(true);
        autoHideSettings(dialog);
    }

    /**
     * pm 失败原因归类：弹框/提示只给人话短句，完整原始输出只进日志，绝不贴栈。
     * 两类 ROM 拦截（小米核心组件、系统应用）单独识别，其余统一短句。
     * 单条、批量、快捷方式批处理共用这一份口径。
     */
    /** 停用与降级通道（pm suspend）都被本机拒绝时的一句兜底：只在这里出现，不贴原始输出。 */
    public static final String NO_FREEZE_CHANNEL = "本机既不允许停用也不允许暂停，无法冻结";

    public static String pmReason(com.jin.freeze.core.PrivShell.Result r, boolean freeze) {
        String out = r == null || r.out == null ? "" : r.out.trim();
        android.util.Log.w("JinPm", (freeze ? "freeze" : "unfreeze") + " failed: code="
                + (r == null ? -1 : r.code) + " timeout=" + (r != null && r.timeout) + "\n" + out);
        return pmReason(out, freeze);
    }

    /** 纯文本版本：批量脚本按包切出来的输出走这里。返回值是一句可直接拼到应用名后面的原因。 */
    public static String pmReason(String out, boolean freeze) {
        String low = out == null ? "" : out.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("cannot disable miui core packages")) {
            return "属小米核心组件，系统禁止停用，无法冻结";
        }
        if (low.contains("cannot disable system packages")) {
            return "本机系统不允许停用系统应用，无法冻结";
        }
        if (low.contains("securityexception") || low.contains("permission denial")) {
            return freeze ? "系统拒绝停用（ROM 限制），无法冻结" : "系统拒绝启用（ROM 限制），无法解冻";
        }
        if (low.contains("timed out") || low.contains("timeout")) {
            return "执行超时，请重试";
        }
        if (low.contains("unknown package") || low.contains("not found")) {
            return "系统里找不到该应用";
        }
        return freeze ? "停用未生效，可能被系统限制" : "启用未生效，可能被系统限制";
    }

    /** 暂停通道的失败原因：不提「停用」，避免 Dhizuku 下误导成启用/停用问题。 */
    public static String suspendReason(String out) {
        String low = out == null ? "" : out.toLowerCase(java.util.Locale.ROOT);
        if (low.contains("timed out") || low.contains("timeout")) {
            return "执行超时，请重试";
        }
        if (low.contains("unknown package") || low.contains("not found")) {
            return "系统里找不到该应用";
        }
        if (low.contains("denied") || low.contains("security")
                || low.contains("permission") || low.contains("not authorized")) {
            return "系统拒绝暂停（权限不足）";
        }
        return "系统拒绝暂停（ROM 限制）";
    }

    public static int color(Context c, int id) {
        return ContextCompat.getColor(c, id);
    }

    public static int white() {
        return Color.WHITE;
    }
}
