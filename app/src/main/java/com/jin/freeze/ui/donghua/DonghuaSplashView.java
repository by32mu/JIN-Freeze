package com.jin.freeze.ui.donghua;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.widget.FrameLayout;

import com.jin.freeze.R;

/**
 * 2.10.63-donghua：冰箱启动欢迎卡（蓝底 + 6 片 0.4 透明度飘落凚 logo + 底部欢迎文案）。
 *
 * <p>对照冰箱录屏 f_023~f_034：原版为整屏蓝底 + 6 片飘雪；现统一在底层叠加
 * 桌面图标同款蓝色渐变底 + 居中大号雪花，补回「图标放大 → 全屏大雪花」的启动过渡，
 * 其上继续叠原来的 6 片飘雪。只由 {@link DonghuaSplashActivity} 使用。
 */
public class DonghuaSplashView extends FrameLayout {

    private final DonghuaSnowflakeView snow;
    private final boolean legacyIcon;
    private final Paint legacyBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Drawable legacySnow;

    public DonghuaSplashView(Context context) {
        this(context, true);
    }

    /**
     * @param legacyIcon true = 凚启动动画（补画蓝底渐变 + 居中大雪花）；
     *                   false = 系统启动动画（只保留原欢迎页 6 片飘雪）。
     */
    public DonghuaSplashView(Context context, boolean legacyIcon) {
        super(context);
        this.legacyIcon = legacyIcon;
        setBackground(null);
        if (legacyIcon) {
            try {
                legacySnow = getResources().getDrawable(
                        R.drawable.ic_launcher_foreground, context.getTheme());
            } catch (Throwable ignored) {
                legacySnow = null;
            }
        } else {
            legacySnow = null;
        }
        setClickable(true);

        snow = new DonghuaSnowflakeView(context,
                DonghuaConfig.SPLASH_SNOWFLAKE_COUNT,
                DonghuaConfig.SPLASH_SNOWFLAKE_ALPHA);
        snow.setAutoStart(true);
        addView(snow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!legacyIcon || w <= 0 || h <= 0) {
            return;
        }
        // 与桌面图标 ic_launcher_background 同款渐变：右下亮蓝 → 左上深蓝。
        legacyBgPaint.setShader(new LinearGradient(
                w * 0.58f, h * 0.48f, 0f, 0f,
                0xFF2E63C8, 0xFF0E2248, Shader.TileMode.CLAMP));
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (legacyIcon && w > 0 && h > 0) {
            canvas.drawRect(0f, 0f, w, h, legacyBgPaint);
            if (legacySnow != null) {
                float size = w * DonghuaConfig.LEGACY_ICON_SIZE_RATIO;
                float cx = w * 0.5f;
                float cy = h * DonghuaConfig.LEGACY_ICON_CENTER_Y_RATIO;
                int left = Math.round(cx - size * 0.5f);
                int top = Math.round(cy - size * 0.5f);
                int side = Math.round(size);
                legacySnow.setBounds(left, top, left + side, top + side);
                legacySnow.draw(canvas);
            }
        }
        super.dispatchDraw(canvas);
    }

    public void pauseSnow() {
        snow.pauseAnimation();
    }

    public void resumeSnow() {
        snow.resumeAnimation();
    }

    public void releaseSnow() {
        snow.release();
    }
}
