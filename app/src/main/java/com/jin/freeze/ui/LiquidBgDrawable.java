package com.jin.freeze.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;

/**
 * 液态色光的 Drawable 形态：给 Dialog 窗口背景用。
 * 窗口背景不参与 measure/layout，所以不会像往 decor 塞 MATCH_PARENT View 那样
 * 把 WRAP_CONTENT 的弹窗撑成整屏高。配色/漂移与 {@link LiquidBgView} 完全同一套。
 */
public class LiquidBgDrawable extends Drawable {

    private static final class Blob {
        float baseX, baseY;
        float travelX, travelY;
        float radius;
        float speedX, speedY;
        float phase;
        int color;
        int falloff;
        float alphaScale;
        RadialGradient shader;
        /** FALLOFF_SILK 专用：软件逐像素渲染的色团位图（噪声抖动，零 GPU 色阶圈线）。 */
        android.graphics.Bitmap silkBmp;
    }

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 位图绘制 + 背景渐变专用：构造时带 DITHER_FLAG，消除色阶圈线。 */
    private final Paint silkPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private Blob[] blobs;
    private final long startTime = SystemClock.uptimeMillis();
    private final boolean night;
    private final Context appContext;

    /** 还活着的液态 Drawable：换色光风格/形态时统一原地换色。弱引用，背景被替换后自动回收。 */
    private static final java.util.Set<LiquidBgDrawable> LIVE =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private int width, height;
    private boolean running;
    /** 整层不透明度（0–255）：「设置页与快面板透明度」派发下来的那一档。 */
    private int drawAlpha = 255;
    /** 与 LiquidBgView 同一档：10fps 慢速漂移。 */
    // 玻璃底板本身不再各自定时重绘：页面里往往有十几块，
    // 每块 10fps 会叠加成 120fps 的逐帧刷新。漂移动画统一交给页面的 LiquidBgView，
    // 底板只画一次静态底色（半透明叠加，肉眼几乎看不出差别）。

    public LiquidBgDrawable(Context context) {
        appContext = context.getApplicationContext();
        night = (context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        rebuildBlobs();
        LIVE.add(this);
    }

    /**
     * 按当前流光形态 + 配色重建色团（形态切换可能改个数）。
     * 构造与换主题/换形态共用。
     */
    private void rebuildBlobs() {
        boolean classic = Skin.classic(appContext);
        // 光影家族（光影 / 冰霜 / 深海）：同一套布局与引擎，配色走 GlassPalettes 分发
        int family = Skin.glassFamily(appContext);
        boolean lg = Skin.liquidGlass(appContext);
        // 两款玻璃各带一套「软雾」布局（无硬边），不跟流光的形态走
        int shape = Skin.shape(appContext);
        LiquidShape.Spec[] specs = lg ? LiquidGlassBg.specs(night)
                : family >= 0 ? GlassPalettes.specs(family, night) : LiquidShape.specs(shape);
        int theme = Skin.theme(appContext);
        int alpha = lg ? LiquidGlassBg.baseAlpha(night)
                : family >= 0 ? GlassPalettes.baseAlpha(family, night)
                : LiquidShape.baseAlpha(shape, night);
        blobs = new Blob[specs.length];
        for (int i = 0; i < specs.length; i++) {
            LiquidShape.Spec s = specs[i];
            Blob b = new Blob();
            b.baseX = s.baseX;
            b.baseY = s.baseY;
            b.travelX = s.travelX;
            b.travelY = s.travelY;
            b.radius = s.radius;
            b.speedX = s.speedX;
            b.speedY = s.speedY;
            b.phase = s.phase;
            b.falloff = s.falloff;
            b.alphaScale = s.alphaScale;
            int color = lg ? LiquidGlassBg.blobColor(night, i % 4)
                    : family >= 0 ? GlassPalettes.blobColor(family, night, i % 4)
                    : classic ? ClassicBg.blobColor(night, i % 4)
                    : LiquidThemes.blobColor(theme, night, i % 4);
            int a = Math.round((classic ? alpha * 0.55f : alpha) * s.alphaScale);
            b.color = withAlpha(color, a);
            blobs[i] = b;
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    /**
     * 软件逐像素渲染色团到位图：噪声抖动打破色阶，零 GPU shader 插值，物理上无圈线。
     * 半分辨率渲染 + 双线性放大，速度与平滑兼顾。
     * falloff 参数决定衰减曲线，与 LiquidShape.shader() 的色阶定义一致。
     */
    private static android.graphics.Bitmap renderBlobBitmap(float radiusPx, int color, int falloff) {
        final int size = Math.max(2, Math.min(512, (int) (radiusPx * 2)));
        final int half = size / 2;
        android.graphics.Bitmap bmp =
                android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
        final int baseA = (color >>> 24) & 0xFF;
        final int rgb = color & 0x00FFFFFF;
        final java.util.Random rng = new java.util.Random(42);
        final float r = half;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            float dy = y - r;
            for (int x = 0; x < size; x++) {
                float dx = x - r;
                float dist = (float) Math.sqrt(dx * dx + dy * dy) / r;
                if (dist >= 1f) { pixels[y * size + x] = 0; continue; }
                float scale = LiquidShape.falloffAlphaScale(falloff, dist);
                float noise = (rng.nextFloat() - 0.5f) * 3f;
                int a = Math.max(0, Math.min(255, (int) (baseA * scale + noise)));
                pixels[y * size + x] = (a << 24) | rgb;
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size);
        return bmp;
    }

    /** 按色团半径/衰减档重建渐变（换色/换形态/尺寸变化后必调）。 */
    private void rebuildShaders() {
        if (width <= 0 || blobs == null) {
            return;
        }
        boolean classic = Skin.classic(appContext);
        int family = Skin.glassFamily(appContext);
        boolean lg = Skin.liquidGlass(appContext);
        int theme = Skin.theme(appContext);
        int top = lg ? LiquidGlassBg.bgTop(night)
                : family >= 0 ? GlassPalettes.bgTop(family, night)
                : classic ? ClassicBg.bgTop(night) : LiquidThemes.bgTop(theme, night);
        int bottom = lg ? LiquidGlassBg.bgBottom(night)
                : family >= 0 ? GlassPalettes.bgBottom(family, night)
                : classic ? ClassicBg.bgBottom(night) : LiquidThemes.bgBottom(theme, night);
        bgPaint.setShader(new LinearGradient(0, 0, width * 0.42f, height,
                top, bottom, Shader.TileMode.CLAMP));
        for (Blob b : blobs) {
            // 所有色团统一位图渲染，彻底消除 GPU shader 色阶圈线
            if (b.silkBmp != null) b.silkBmp.recycle();
            b.silkBmp = renderBlobBitmap(b.radius * width, b.color, b.falloff);
            b.shader = null;
        }
    }

    /**
     * 换色光风格 / 流光形态时原地刷新：只换颜色与布局，不动漂移时间轴。
     * 弹窗卡片还在屏上时立刻跟着新配色走，不用关了重开。
     */
    public void applyTheme() {
        rebuildBlobs();
        rebuildShaders();
        invalidateSelf();
    }

    /** 换色光风格/形态后，把还活着的液态 Drawable 全部原地换色（页面层走 {@link LiquidBgView#applyTheme()}）。 */
    public static void refreshAllThemes() {
        for (LiquidBgDrawable d : LIVE) {
            if (d != null) {
                d.applyTheme();
            }
        }
    }

    /** 启动 10fps 漂移；省电模式下只画一帧，重复调用安全。 */
    public void start() {
        // 只画一帧静态底色，不再参与漂移
        running = false;
        invalidateSelf();
    }

    /** 流光性能切换后重画一帧（底板始终静态）。 */
    public void refreshPower() {
        running = false;
        invalidateSelf();
    }

    public static void refreshAllPower() {
        for (LiquidBgDrawable d : LIVE) {
            if (d != null) {
                d.refreshPower();
            }
        }
    }

    /** 停止重绘；窗口还在时静止一帧不耗电。 */
    public void stop() {
        running = false;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        width = bounds.width();
        height = bounds.height();
        rebuildShaders();
    }

    @Override
    public void draw(Canvas canvas) {
        if (width <= 0 || height <= 0 || blobs == null) {
            return;
        }
        if (Skin.liquidGlass(appContext)) {
            // 卡片底：放大 + 轻微错位的同一份模糊壁纸，遮住后面的列表 UI，
            // 同时让玻璃里的色块和页面错开，形成折射感
            int save = canvas.saveLayerAlpha(0, 0, width, height, drawAlpha);
            LiquidGlassBackdrop.draw(appContext, canvas, width, height, night,
                    1.38f, width * 0.06f, -height * 0.04f, true);
            canvas.restoreToCount(save);
            return;
        }
        // 所有色团都走位图渲染，背景渐变也走 silkPaint（DITHER_FLAG）消除色阶
        silkPaint.setAlpha(drawAlpha);
        silkPaint.setShader(bgPaint.getShader());
        canvas.drawRect(0, 0, width, height, silkPaint);
        silkPaint.setShader(null); // 画完背景清掉 shader，避免影响后续 drawBitmap
        // 经典皮肤时间轴锁死为 0（静息位置），其余皮肤按启动时刻漂移
        float seconds = Skin.classic(appContext) ? 0f
                : (SystemClock.uptimeMillis() - startTime) / 1000f;
        for (Blob b : blobs) {
            float x = width * (b.baseX
                    + b.travelX * (float) Math.sin(seconds * b.speedX * 1000f + b.phase));
            float y = height * (b.baseY
                    + b.travelY * (float) Math.cos(seconds * b.speedY * 1000f + b.phase * 1.3f));
            if (b.silkBmp != null) {
                // 位图绘制：双线性放大 + 抖动 Paint，零 GPU 色阶
                silkPaint.setAlpha(drawAlpha);
                float rr = b.radius * width;
                canvas.drawBitmap(b.silkBmp, null,
                        new android.graphics.RectF(x - rr, y - rr, x + rr, y + rr), silkPaint);
            } else {
                if (b.shader == null) {
                    b.shader = LiquidShape.shader(b.radius * width, b.color, b.falloff);
                }
                blobPaint.setAlpha(drawAlpha);
                blobPaint.setShader(b.shader);
                canvas.save();
                canvas.translate(x, y);
                canvas.drawCircle(0, 0, Math.max(1f, b.radius * width), blobPaint);
                canvas.restore();
            }
        }
    }

    @Override
    public void setAlpha(int alpha) {
        // 铺底 drawable 是自绘的（底色 + 色团），必须自己吃 alpha：
        // 「设置页与快面板透明度」就是靠 LayerDrawable 把 alpha 派发到这一层来生效的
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