package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * 「光晕」皮肤的背景内容层（内部代号 LiquidGlass）。
 *
 * <p><b>深色</b>（用户参考图）：用户要求「以下半部分的色彩为准，覆盖上半部分」——
 * 整屏统一成参考图下半部那种更暗的近黑蓝 #0D1323，蓝&gt;绿&gt;红，
 * <b>不做上亮下暗的渐变、不画任何彩色光晕或色团</b>，青绿只留在细描边与界面文字点缀上。
 * 没设壁纸时就是这层纯色；设了壁纸也用深蓝黑罩压成同一色调，隐约透出一点层次。
 *
 * <p><b>浅色</b>：柔和浅蓝白底 + 三团静态粉 / 青 / 杏色块（模拟一张虚化壁纸），不变。
 *
 * <p><b>性能 / 省电</b>（{@link Skin#lowPower}）：省电档跳过壁纸采样、缩放、放大错位与
 * 色块绘制，只画一条纯色渐变底，省掉 createScaledBitmap 与多层 drawBitmap 的开销；
 * 性能档保留完整玻璃效果。两档都不跑 10fps 表。
 *
 * <p>Android 没有通用 backdrop 采样 API，这里用项目自己的壁纸源重画一份「模糊壁纸」
 * 垫在玻璃底下，不依赖窗口底是否被 ROM 绘制。模糊做法：缩到约 1/22 再双线性放大。
 */
public final class LiquidGlassBackdrop {

    private LiquidGlassBackdrop() {
    }

    /** 任一形态槽位的壁纸；没设过壁纸返回 null，交给 draw() 回退到柔和渐变。 */
    private static Bitmap wallpaper(Context c) {
        Bitmap b = WallpaperSource.globalBitmap(c);
        if (b == null || b.isRecycled()) {
            b = WallpaperSource.sheetBitmap(c, WallpaperSource.MODE_FULL);
        }
        if (b == null || b.isRecycled()) {
            b = WallpaperSource.sheetBitmap(c, WallpaperSource.MODE_PANEL);
        }
        return (b == null || b.isRecycled()) ? null : b;
    }

    /** 极小的模糊源：放大后就是柔和色块。 */
    private static Bitmap small(Context c) {
        Bitmap src = wallpaper(c);
        if (src == null) {
            return null;
        }
        int sw = Math.max(2, src.getWidth() / 22);
        int sh = Math.max(2, src.getHeight() / 22);
        try {
            return Bitmap.createScaledBitmap(src, sw, sh, true);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 页面层：原尺寸的模糊壁纸 / 渐变。 */
    public static void draw(Context c, Canvas canvas, int w, int h, boolean night) {
        draw(c, canvas, w, h, night, 1f, 0f, 0f, false);
    }

    /**
     * 卡片层：同一份壁纸放大并轻微错位，近似参考库 {@code feDisplacementMap} 的折射感；
     * 同时遮住弹窗后面的列表文字（不垫这层会叠字）。静态一帧。
     */
    public static void draw(Context c, Canvas canvas, int w, int h, boolean night,
                            float zoom, float dx, float dy, boolean panel) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        // 省电档：光晕皮肤下跳过所有壁纸采样 / 缩放 / 放大错位 / 色块，只画一条渐变。
        boolean saver = Skin.liquidGlass(c) && Skin.lowPower(c);
        Bitmap s = saver ? null : small(c);

        if (s != null) {
            float scale = Math.max((float) w / s.getWidth(),
                    (float) h / s.getHeight()) * zoom;
            float dw = s.getWidth() * scale;
            float dh = s.getHeight() * scale;
            float l = (w - dw) / 2f + dx;
            float t = (h - dh) / 2f + dy;
            canvas.drawBitmap(s, null, new RectF(l, t, l + dw, t + dh), p);
            if (night) {
                // 深色：把彩色壁纸压成参考图那种藏青 / 深蓝黑，只隐约留一点层次。
                // 用带蓝味的深罩，不用纯黑，也不叠青绿光晕。
                canvas.drawColor(0xD20B1424);
            }
        } else {
            // 没设壁纸、或省电档：纯渐变底，深色零色块，浅色保留柔和静态色块。
            p.setShader(new LinearGradient(0, 0, w, h,
                    night ? LiquidGlassBg.bgTop(true) : LiquidGlassBg.bgTop(false),
                    night ? LiquidGlassBg.bgBottom(true) : LiquidGlassBg.bgBottom(false),
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, p);
            p.setShader(null);
            if (!night && !saver) {
                blob(canvas, p, w * 0.22f, h * 0.14f, Math.max(w, h) * 0.75f, 0x78F2C4FF);
                blob(canvas, p, w * 0.86f, h * 0.44f, Math.max(w, h) * 0.70f, 0x70A6E8D2);
                blob(canvas, p, w * 0.42f, h * 0.92f, Math.max(w, h) * 0.80f, 0x70FFD6B4);
            }
        }
        // 层次罩：卡片比页面略暗一档拉开层次；深色渐变本身已足够暗，只压很轻一层，
        // 避免把藏青压成纯黑（上一版 0x48/0x50 太重，白字虽清晰但底色发死）。
        canvas.drawColor(night
                ? (panel ? 0x1C000000 : 0x0A000000)
                : (panel ? 0x0C000000 : 0x00000000));
    }

    /** 一个大而软的静态色块（仅浅色非省电档使用；深色绝不能调用）。 */
    private static void blob(Canvas canvas, Paint p, float x, float y, float r, int color) {
        p.setShader(new RadialGradient(x, y, r,
                new int[]{color, 0x00FFFFFF}, new float[]{0f, 1f},
                Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, r, p);
        p.setShader(null);
    }
}