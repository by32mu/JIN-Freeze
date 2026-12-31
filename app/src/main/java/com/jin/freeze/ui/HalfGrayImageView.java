package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;

/**
 * 冻结图标「灰化」专用 ImageView。
 *
 * 复用同一份缓存的彩色 Bitmap：彩色半边按原色绘制，灰化半边只画灰度版本，
 * 两边各自裁剪、互不叠加，灰色区域不会透出下面的彩色。
 * 样式 1..9 对应不同方向的灰化半边与全灰，见 {@link #setSplitStyle(int)}。
 */
public class HalfGrayImageView extends ImageView {

    /** 左灰右彩（老版本默认样式）。 */
    public static final int SPLIT_LEFT = 1;
    public static final int SPLIT_RIGHT = 2;
    public static final int SPLIT_TOP = 3;
    public static final int SPLIT_BOTTOM = 4;
    /** 左上三角灰。 */
    public static final int SPLIT_TOP_LEFT = 5;
    /** 右上三角灰。 */
    public static final int SPLIT_TOP_RIGHT = 6;
    /** 左下三角灰。 */
    public static final int SPLIT_BOTTOM_LEFT = 7;
    /** 右下三角灰。 */
    public static final int SPLIT_BOTTOM_RIGHT = 8;
    /** 全灰。 */
    public static final int SPLIT_FULL = 9;

    /** 灰度滤镜（含透明度），由调用方统一传入，避免每个格子各建一份。 */
    private ColorFilter grayFilter;
    /** 灰化半边样式：0 表示不灰化，按普通图标整张绘制。 */
    private int splitStyle;
    /** 三角灰化用的裁剪路径；按尺寸/样式缓存，滚动时不再每帧重建。 */
    private final Path grayClip = new Path();
    private final Path colorClip = new Path();
    private int clipW;
    private int clipH;
    private int clipStyle;

    public HalfGrayImageView(Context c) {
        super(c);
    }



    public void setGrayFilter(ColorFilter filter) {
        grayFilter = filter;
        invalidate();
    }

    /** 0=不灰化，1..9=按方向灰化半边或全灰（见本类 SPLIT_* 常量）。 */
    public void setSplitStyle(int style) {
        if (splitStyle == style) {
            return;
        }
        splitStyle = style;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable d = getDrawable();
        int w = getWidth();
        int h = getHeight();
        if (splitStyle <= 0 || grayFilter == null || d == null || w <= 0 || h <= 0) {
            super.onDraw(canvas);
            return;
        }
        if (splitStyle == SPLIT_FULL) {
            // 全灰只需一次绘制，不用裁剪
            d.setColorFilter(grayFilter);
            super.onDraw(canvas);
            d.setColorFilter(null);
            return;
        }
        if (splitStyle <= SPLIT_BOTTOM) {
            // 上下/左右各半：先整张画灰度，再在彩色那半边叠画原色，
            // 只用一次 clipRect，比原来两次裁剪更省
            d.setColorFilter(grayFilter);
            super.onDraw(canvas);
            d.setColorFilter(null);
            canvas.save();
            switch (splitStyle) {
                case SPLIT_LEFT:
                    canvas.clipRect(w / 2f, 0, w, h);
                    break;
                case SPLIT_RIGHT:
                    canvas.clipRect(0, 0, w / 2f, h);
                    break;
                case SPLIT_TOP:
                    canvas.clipRect(0, h / 2f, w, h);
                    break;
                default:
                    canvas.clipRect(0, 0, w, h / 2f);
                    break;
            }
            super.onDraw(canvas);
            canvas.restore();
            return;
        }
        buildTriangleClips(w, h);
        // 彩色半边：只在这一半画原色
        canvas.save();
        canvas.clipPath(colorClip);
        d.setColorFilter(null);
        super.onDraw(canvas);
        canvas.restore();
        // 灰化半边：只画灰度，不与彩色叠加，灰色是干净的灰
        canvas.save();
        canvas.clipPath(grayClip);
        d.setColorFilter(grayFilter);
        super.onDraw(canvas);
        d.setColorFilter(null);
        canvas.restore();
    }

    /** 三角样式拆出灰化半边和彩色半边的裁剪区域；尺寸/样式不变时复用上次结果。 */
    private void buildTriangleClips(int w, int h) {
        if (clipW == w && clipH == h && clipStyle == splitStyle) {
            return;
        }
        grayClip.reset();
        colorClip.reset();
        switch (splitStyle) {
            case SPLIT_TOP_LEFT:
                triangle(grayClip, 0, 0, w, 0, 0, h);
                triangle(colorClip, w, 0, w, h, 0, h);
                break;
            case SPLIT_TOP_RIGHT:
                triangle(grayClip, 0, 0, w, 0, w, h);
                triangle(colorClip, 0, 0, 0, h, w, h);
                break;
            case SPLIT_BOTTOM_LEFT:
                triangle(grayClip, 0, 0, 0, h, w, h);
                triangle(colorClip, w, 0, w, h, 0, h);
                break;
            case SPLIT_BOTTOM_RIGHT:
                triangle(grayClip, w, 0, w, h, 0, h);
                triangle(colorClip, 0, 0, w, 0, 0, h);
                break;
            default:
                break;
        }
        clipW = w;
        clipH = h;
        clipStyle = splitStyle;
    }

    private static void triangle(Path p, float x1, float y1, float x2, float y2,
                                 float x3, float y3) {
        p.moveTo(x1, y1);
        p.lineTo(x2, y2);
        p.lineTo(x3, y3);
        p.close();
    }
}