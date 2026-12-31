package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import com.jin.freeze.R;

/**
 * 「羊年」面板底：与玻璃家族同色的上下渐变 + 金边 + 低透明度 2027 / 羊形徽章。
 *
 * <p>设置页、快面板和弹窗都走 {@link Ui#applyDialogBg}；玻璃家族原本用
 * {@link android.graphics.drawable.GradientDrawable} 平铺底色，这里补一层自绘水印。
 * 底色仍是系统圆角路径填充，描边压在最上层，不影响文字色和面板透明度。
 */
final class GoatPanelDrawable extends Drawable {

    private final boolean night;
    private final boolean squareBottom;
    private final boolean yearOnly;
    private final Drawable settingGreeting;
    private float radius;
    private final float strokeWidth;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private int alpha = 255;

    GoatPanelDrawable(Context context, boolean night, float radius) {
        this(context, night, radius, false);
    }

    GoatPanelDrawable(Context context, boolean night, float radius, boolean squareBottom) {
        this(context, night, radius, squareBottom, false);
    }

    GoatPanelDrawable(Context context, boolean night, float radius, boolean squareBottom,
            boolean settingGreeting) {
        this(context, night, radius, squareBottom, settingGreeting, false);
    }

    /** yearOnly=true：弹窗水印只画「2027」，不画小字和羊形徽章。 */
    GoatPanelDrawable(Context context, boolean night, float radius, boolean squareBottom,
            boolean settingGreeting, boolean yearOnly) {
        this.night = night;
        this.radius = radius;
        this.squareBottom = squareBottom;
        this.yearOnly = yearOnly;
        this.settingGreeting = settingGreeting
                ? context.getResources().getDrawable(R.drawable.goat_settings_greeting, null)
                : null;
        this.strokeWidth = Math.max(1f,
                context.getResources().getDisplayMetrics().density);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(strokeWidth);
        stroke.setColor(GoatBg.paneStroke(night));
    }

    void setTopRadius(float radius) {
        if (this.radius == radius) {
            return;
        }
        this.radius = radius;
        rebuildClip();
        invalidateSelf();
    }

    private void rebuildClip() {
        clip.reset();
        float r = radius;
        float[] radii = squareBottom
                ? new float[]{r, r, r, r, 0, 0, 0, 0}
                : new float[]{r, r, r, r, r, r, r, r};
        clip.addRoundRect(rect, radii, Path.Direction.CW);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        rect.set(bounds);
        fill.setShader(new LinearGradient(bounds.left, bounds.top, bounds.left, bounds.bottom,
                GoatBg.bgTop(night), GoatBg.bgBottom(night), Shader.TileMode.CLAMP));
        rebuildClip();
    }

    @Override
    public void draw(Canvas canvas) {
        if (rect.width() <= 0f || rect.height() <= 0f) {
            return;
        }
        int save = canvas.saveLayerAlpha(rect.left, rect.top, rect.right, rect.bottom, alpha);
        canvas.drawPath(clip, fill);
        int content = canvas.save();
        canvas.clipPath(clip);
        if (yearOnly) {
            GoatBg.drawYearOnly(canvas, (int) rect.width(), (int) rect.height(), night, 0.7f);
        } else {
            GoatBg.drawWatermark(canvas, (int) rect.width(), (int) rect.height(), night, 0.7f);
        }
        if (settingGreeting != null) {
            // 设置页专属「羊年大吉」：按参考截图的位置和比例铺在卡片上部
            float w = rect.width();
            int left = Math.round(rect.left + w * 0.09974f);
            int top = Math.round(rect.top + w * 0.24322f);
            int gw = Math.round(w * 0.77165f);
            int gh = Math.round(w * 0.37620f);
            settingGreeting.setBounds(left, top, left + gw, top + gh);
            settingGreeting.draw(canvas);
        }
        canvas.restoreToCount(content);
        canvas.drawPath(clip, stroke);
        canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        if (this.alpha == a) {
            return;
        }
        this.alpha = a;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
