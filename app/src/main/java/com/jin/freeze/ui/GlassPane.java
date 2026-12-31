package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * 玻璃面板的盖面层（「玻璃」皮肤专用）。
 *
 * <p>画三样东西，缺一样就不像玻璃：
 * <ol>
 *   <li>竖向渐变填充：上沿亮、下沿暗，模拟板子的厚薄；</li>
 *   <li>左上角一颗大而软的椭圆高光，像光源打在玻璃表面；</li>
 *   <li>1dp 细描边：玻璃的「边界感」全靠它，去掉就变成一坨白色雾。</li>
 * </ol>
 *
 * <p>它总是叠在 {@link LiquidBgDrawable}（玻璃配色柔光）之上，
 * 所以卡片里能透出柔光、卡片边缘有高光和描边——这才是「液态玻璃」而不是「半透明白块」。
 * alpha 会透传给画笔，这样「设置页与快面板透明度」拉滑块时它跟着一起淡。
 */
public class GlassPane extends Drawable {

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final RectF rect = new RectF();

    private final boolean night;
    /** 当前皮肤值：光影家族（光影 / 冰霜 / 深海）共用这套渲染，配色走 {@link GlassPalettes}。 */
    private final int skin;
    private final float radius;
    private final float strokeWidth;
    /** 盖面浓度倍率：面板用 1，圆形按钮这种小面积用 0.6 左右，否则整颗糊成实心白。 */
    private final float strength;
    /** 圆形按钮专用配色：按钮只有 48dp，面板那套浓度按面积铺开会偏白偏厚。 */
    private final boolean fab;
    /** 描边基色（已按浓度稀释）：纯色画笔的 alpha 会被 drawAlpha 覆盖，所以要自己留底。 */
    private int strokeBase = 0xFF000000;

    private int width, height;
    private int drawAlpha = 255;

    public GlassPane(Context context, boolean night, float radiusPx) {
        this(context, night, radiusPx, 1f, false);
    }


    public GlassPane(Context context, boolean night, float radiusPx, float strength, boolean fab) {
        this.night = night;
        this.skin = Skin.get(context);
        this.radius = Math.max(0f, radiusPx);
        this.strength = Math.max(0f, Math.min(1f, strength));
        this.fab = fab;
        this.strokeWidth = Math.max(1f, context.getResources().getDisplayMetrics().density * 1f);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(strokeWidth);
    }

    /** 按浓度倍率缩放颜色里的 alpha，色相不变。 */
    private int dilute(int color) {
        int a = Math.round(((color >>> 24) & 0xFF) * strength);
        return (a << 24) | (color & 0x00FFFFFF);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        width = bounds.width();
        height = bounds.height();
        rebuildShaders();
    }

    private void rebuildShaders() {
        if (width <= 0 || height <= 0) {
            return;
        }
        rect.set(0, 0, width, height);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);

        fillPaint.setShader(new LinearGradient(0, 0, 0, height,
                dilute(fab ? GlassPalettes.fabTop(skin, night)
                        : GlassPalettes.paneTop(skin, night)),
                dilute(fab ? GlassPalettes.fabBottom(skin, night)
                        : GlassPalettes.paneBottom(skin, night)),
                Shader.TileMode.CLAMP));

        // 高光圆心放在卡片外上方，光斑只有下半边落在卡片里，过渡才自然。
        // 按钮上要把光斑收小（0.85 → 0.55），否则一颗 48dp 的圆整个被白光填满，
        // 就只剩「白片」没有「反光」，通透感全丢
        specPaint.setShader(new RadialGradient(
                width * (fab ? 0.34f : 0.30f), -height * (fab ? 0.16f : 0.10f),
                Math.max(width, height) * (fab ? 0.55f : 0.85f),
                new int[]{dilute(fab ? GlassPalettes.fabSpecular(skin, night)
                        : GlassPalettes.paneSpecular(skin, night)),
                        0x00FFFFFF},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));

        strokeBase = dilute(fab ? GlassPalettes.fabStroke(skin, night)
                : GlassPalettes.paneStroke(skin, night));
        strokePaint.setColor(strokeBase);
    }

    @Override
    public void draw(Canvas canvas) {
        if (width <= 0 || height <= 0) {
            return;
        }
        fillPaint.setAlpha(drawAlpha);
        specPaint.setAlpha(drawAlpha);
        // 渐变/高光是 shader，setAlpha 作乘数；描边是纯色，setAlpha 会直接顶掉颜色里的 alpha，
        // 结果就是滑块拉到 0 边上还是一条硬白线。这里按基色 alpha × drawAlpha 重算。
        int sa = Math.round(((strokeBase >>> 24) & 0xFF) * drawAlpha / 255f);
        strokePaint.setColor((sa << 24) | (strokeBase & 0x00FFFFFF));

        canvas.save();
        canvas.clipPath(clip);
        canvas.drawRect(rect, fillPaint);
        canvas.drawRect(rect, specPaint);
        canvas.restore();

        // 描边压在边缘内侧，避免和圆角外的背景锯齿混在一起
        float inset = strokeWidth / 2f;
        RectF border = new RectF(inset, inset, width - inset, height - inset);
        canvas.drawRoundRect(border, radius - inset, radius - inset, strokePaint);
    }

    @Override
    public void setAlpha(int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        if (drawAlpha == a) {
            return;
        }
        drawAlpha = a;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return drawAlpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}