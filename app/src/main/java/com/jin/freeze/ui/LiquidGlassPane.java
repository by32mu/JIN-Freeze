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
 * 「光晕」的盖面层：边缘按「光影」皮肤的模式处理。
 *
 * <p>2.10.42-3 修整：原先参照 rdev/liquid-glass-react 画的是 EVEN_ODD 折射亮带 +
 * 左上暖 / 右下冷色散 + 三道错位描边，落在底部冻结按钮、设置页、快面板这些
 * 圆角控件上会显得花、边缘发脏。现改为与 {@link GlassPane} 完全一致的边缘语言：
 * <ol>
 *   <li>1dp 细描边（上亮下暗的竖向渐变）—— 玻璃的「边界感」全靠它；</li>
 *   <li>左上方一颗大而软的椭圆高光，像光源擦过玻璃表面；</li>
 *   <li>中心只铺一层几乎看不见的磨砂渐变，保持透明、透出底下模糊壁纸。</li>
 * </ol>
 * 与 {@link GlassPane} 的唯一差别是填充浓度：那边是「整块上亮下暗的玻璃板」，
 * 这边是「中心几乎不加东西，只有边缘在勾轮廓」，所以光晕依旧是透明的。
 */
public class LiquidGlassPane extends Drawable {

    private final Paint frostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path shape = new Path();
    private final RectF rect = new RectF();
    private final RectF border = new RectF();

    private final boolean night;
    private final boolean fab;
    private final float radius;
    private final float strokeW;
    private final float strength;

    private int width, height;
    private int drawAlpha = 255;
    /** 按下态：高光略微下移、描边稍亮，近似参考库的 elasticity，不额外加彩边。 */
    private boolean pressed;

    /** 面板用。 */
    public LiquidGlassPane(Context context, boolean night, float radiusPx) {
        this(context, night, radiusPx, false);
    }

    public LiquidGlassPane(Context context, boolean night, float radiusPx, boolean fab) {
        this.night = night;
        this.fab = fab;
        this.radius = Math.max(0f, radiusPx);
        float d = context.getResources().getDisplayMetrics().density;
        // 与 GlassPane 一致：1dp 细描边
        this.strokeW = Math.max(1f, d);
        // 圆形按钮只有 48dp，高光/描边浓度收一档，否则整颗被白光填满
        this.strength = fab ? 0.78f : 1f;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(strokeW);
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
        rebuild();
    }

    private void rebuild() {
        if (width <= 0 || height <= 0) {
            return;
        }
        rect.set(0, 0, width, height);
        shape.reset();
        shape.addRoundRect(rect, radius, radius, Path.Direction.CW);

        // 1) 中心磨砂：极淡，几乎不加东西，透出底下的模糊壁纸
        frostPaint.setShader(new LinearGradient(0, 0, 0, height,
                dilute(LiquidGlassBg.frostTop(night)),
                dilute(LiquidGlassBg.frostBottom(night)), Shader.TileMode.CLAMP));

        // 2) 左上椭圆高光：与 GlassPane 同款，圆心在卡片外上方，只有下半边落进面板；
        //    小圆按钮把光斑收小（0.85 → 0.55），否则 48dp 圆整颗被白光糊死
        float sy = pressed ? -height * (fab ? 0.10f : 0.06f)
                : -height * (fab ? 0.16f : 0.10f);
        specPaint.setShader(new RadialGradient(
                width * (fab ? 0.34f : 0.30f), sy,
                Math.max(width, height) * (fab ? 0.55f : 0.85f),
                new int[]{dilute(fab ? LiquidGlassBg.fabSpecular(night)
                        : LiquidGlassBg.paneSpecular(night)), 0x00FFFFFF},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));

        // 3) 1dp 细描边：上亮下暗的竖向渐变，光影皮肤同款「厚度感」
        //    圆形按钮走自己那套（浅色 = 冷灰蓝细边，与默认皮肤那颗同口径），
        //    否则 0xE6 的白边落在浅色渐变底上就是一圈亮白光环。
        strokePaint.setShader(new LinearGradient(0, 0, 0, height,
                dilute(fab ? LiquidGlassBg.fabStrokeTop(night)
                        : LiquidGlassBg.strokeTop(night)),
                dilute(fab ? LiquidGlassBg.fabStrokeBottom(night)
                        : LiquidGlassBg.strokeBottom(night)), Shader.TileMode.CLAMP));

        float inset = strokeW / 2f;
        border.set(inset, inset, width - inset, height - inset);
    }

    @Override
    public void draw(Canvas canvas) {
        if (width <= 0 || height <= 0) {
            return;
        }
        frostPaint.setAlpha(drawAlpha);
        specPaint.setAlpha(drawAlpha);
        strokePaint.setAlpha(drawAlpha);

        // 填充与高光都按圆角裁切，保证不越出圆角
        canvas.save();
        canvas.clipPath(shape);
        canvas.drawRect(rect, frostPaint);
        canvas.drawRect(rect, specPaint);
        canvas.restore();

        // 描边压在边缘内侧，避免和圆角外的背景锯齿混在一起
        float inset = strokeW / 2f;
        canvas.drawRoundRect(border, Math.max(0f, radius - inset),
                Math.max(0f, radius - inset), strokePaint);
    }

    /** 让 View 的 pressed 状态自动传给这块玻璃：按下时高光略微下移，松手回弹。 */
    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean now = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) {
                now = true;
                break;
            }
        }
        if (now == pressed) {
            return false;
        }
        pressed = now;
        rebuild();
        invalidateSelf();
        return true;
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