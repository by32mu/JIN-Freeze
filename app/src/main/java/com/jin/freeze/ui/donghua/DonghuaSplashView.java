package com.jin.freeze.ui.donghua;

import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.10.63-donghua：冰箱启动欢迎卡（蓝底 + 6 片 0.4 透明度飘落凚 logo + 底部欢迎文案）。
 *
 * <p>对照冰箱录屏 f_023~f_034：整屏 #3174B7 蓝底，右上/上方是 SnowflakeBackground(alpha=0.4, count=6)
 * 的白色雪花（凚按要求换成自己的 logo），下方居中「欢迎使用…」标题和两行副标题。
 * 只由 {@link DonghuaSplashActivity} / {@link com.jin.freeze.ui.LaunchActivity} 使用。
 */
public class DonghuaSplashView extends FrameLayout {

    private final DonghuaSnowflakeView snow;

    public DonghuaSplashView(Context context) {
        super(context);
        setBackgroundColor(DonghuaConfig.SPLASH_BLUE);
        setClickable(true);

        snow = new DonghuaSnowflakeView(context,
                DonghuaConfig.SPLASH_SNOWFLAKE_COUNT,
                DonghuaConfig.SPLASH_SNOWFLAKE_ALPHA);
        snow.setAutoStart(true);
        addView(snow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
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

    private static int dp(Context context, float dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }
}