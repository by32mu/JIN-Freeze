package com.jin.freeze.ui.donghua;

/**
 * 2.10.63-donghua 隔离移植开关与参数。
 *
 * <p>来源：IceBox 3.30.14 M（com.catchingnow.icebox，versionCode 159437413）
 * 启动动画链路，详见项目根目录 DONGHUA_PORT.md。
 *
 * <p><b>怎么回退：</b>把 {@link #ENABLED} 改成 false 并重新打包即可回到 2.10.62 的
 * 旧版半屏过渡（黑遮罩 playIntro / closeWithIntro），其它改动全部不生效；
 * 更彻底的回退是直接丢弃这份隔离副本 {@code jinwork_donghua}。
 */
public final class DonghuaConfig {

    /** 总开关：false = 完全走 2.10.62 原逻辑。 */
    public static final boolean ENABLED = true;

    /** IceBox L.m.N0：首帧后延迟 800ms 才膨胀雪花并淡入。 */
    public static final long SNOWFLAKE_DELAY_MS = 800L;

    /** IceBox view_stub_snowflake：snowflakeCount = 2。 */
    public static final int SNOWFLAKE_COUNT = 2;

    /** IceBox view_stub_snowflake：snowflakeAlpha = 0.15（每片雪花自身的不透明度上限）。 */
    public static final float SNOWFLAKE_ALPHA = 0.15f;

    /** IceBox SnowflakeBackgroundKt：一圈 20000ms，LinearEasing，Restart。 */
    public static final long SNOWFLAKE_CYCLE_MS = 20000L;

    /** IceBox L.j.onStart：API 31+ 窗口背景模糊半径 16dp。 */
    public static final float BLUR_RADIUS_DP = 16f;

    /** IceBox L.j.onStart：API 31+ 开启模糊时 dimAmount = 0.2。 */
    public static final float DIM_AMOUNT_BLUR_ON = 0.20f;

    /** IceBox L.j.onStart：关闭模糊（或低版本）走 dimAmount = 0.36。 */
    public static final float DIM_AMOUNT_BLUR_OFF = 0.36f;

    /** IceBox L.j.onStart 的窗口尺寸基准：折叠半屏列表的 translationY = screenHeight * 0.35。 */
    public static final float HALF_SCREEN_TRANSLATE_RATIO = 0.35f;

    /** IceBox 入场/退场动画同步使用的系统短动画时长。 */
    public static final int WINDOW_ANIM_MS_FALLBACK = 200;

    // ===== 2.10.63-donghua 欢迎 Splash（对照冰箱录屏 f_023~f_041） =====

    /** 冰箱欢迎卡蓝底取样色（720×1568 录屏主色 rgb(49,116,183)）。 */
    public static final int SPLASH_BLUE = 0xFF3174B7;

    /** Splash 背景雪花：IceBox SplashScreenKt 调 SnowflakeBackground(alpha=0.4f, count=6)。 */
    public static final int SPLASH_SNOWFLAKE_COUNT = 6;
    public static final float SPLASH_SNOWFLAKE_ALPHA = 0.4f;

    /** Splash 完整画面停留（等系统图标放大/卡片展开动画走完）。 */
    public static final long SPLASH_HOLD_MS = 32L;

    /** 上半蓝色遮罩淡出时长（冰箱录屏 f_034→f_041 约 7 帧 = 230ms）。 */
    public static final long SPLASH_FADE_MS = 230L;

    /** 面板迟迟没画首帧时的兜底淡出时间，避免 Splash 卡死。 */
    public static final long SPLASH_WAIT_PANEL_FALLBACK_MS = 1200L;

    private DonghuaConfig() {
    }
}