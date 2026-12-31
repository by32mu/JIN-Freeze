package com.jin.freeze.ui;

/**
 * 「冰霜」皮肤配色——参照冰蓝白霜玻璃参考图（图1）。
 *
 * <p>浅色：近白的冰蓝底，四团极淡的冰蓝 / 淡粉 / 淡青柔光，还原参考图里
 * 「白霜玻璃板下透着一丝虹彩」的感觉；整体对比度压得比光影更低，像结了霜。
 * 深色：冰夜蓝底（蓝 &gt; 绿 &gt; 红，不掺青绿），柔光收成两团暗蓝冰光，中间留暗。
 *
 * <p>动效引擎与光影完全共用（{@link LiquidBgView} / {@link LiquidBgDrawable} /
 * {@link GlassPane}），本类只提供配色；分发见 {@link GlassPalettes}。
 */
public final class FrostBg {

    /** 浅色：近白冰蓝天光，越往下越压深一档，像隔着霜玻璃看阴天的雪原。 */
    private static final int DAY_TOP = 0xFFF5FAFE;
    private static final int DAY_BOTTOM = 0xFFDFEAF7;

    /**
     * 深色：冰夜蓝。比光影深色（近黑）亮一档、蓝味更足，呼应参考图的冷冰蓝；
     * 底色仍然够暗，柔光才像「亮在暗处」。
     */
    private static final int NIGHT_TOP = 0xFF0C1626;
    private static final int NIGHT_BOTTOM = 0xFF060C16;

    /**
     * 浅色四团柔光：白高光 / 冰蓝 / 淡粉 / 淡青——参考图左下那一抹淡淡的虹彩，
     * 拆成粉 + 青两团，alpha 压得很低，只可意会不能抢戏。
     */
    private static final int[] DAY_BLOBS = {0xFFFFFFFF, 0xFFBFDDFA, 0xFFEBD6F0, 0xFFBEEFF2};

    /** 深色：收在冰蓝区间，不掺紫也不掺青绿，四团同色系。 */
    private static final int[] NIGHT_BLOBS = {0xFF2E5C96, 0xFF254A7C, 0xFF1D3E68, 0xFF2C6BA4};

    private FrostBg() {
    }

    /** 布局与光影同款（四团大半径软雾 / 深色两团），只换颜色。 */
    public static LiquidShape.Spec[] specs(boolean night) {
        return GlassBg.specs(night);
    }

    public static int bgTop(boolean night) {
        return night ? NIGHT_TOP : DAY_TOP;
    }

    public static int bgBottom(boolean night) {
        return night ? NIGHT_BOTTOM : DAY_BOTTOM;
    }

    public static int blobColor(boolean night, int index) {
        int[] set = night ? NIGHT_BLOBS : DAY_BLOBS;
        return set[Math.max(0, Math.min(set.length - 1, index))];
    }

    /** 冰霜比光影更「淡」：浅色柔光再压一档（霜是哑光的），深色略升保证暗底可见。 */
    public static int baseAlpha(boolean night) {
        return night ? 62 : 96;
    }

    // ---------- 玻璃面板（GlassPane 用） ----------

    public static int paneTop(boolean night) {
        return night ? 0x24FFFFFF : 0xA8FFFFFF;
    }

    public static int paneBottom(boolean night) {
        return night ? 0x08FFFFFF : 0x30FFFFFF;
    }

    public static int paneSpecular(boolean night) {
        return night ? 0x30FFFFFF : 0xA0FFFFFF;
    }

    public static int paneStroke(boolean night) {
        return night ? 0x3AFFFFFF : 0xD2FFFFFF;
    }

    // ---------- 圆形按钮（fab） ----------

    public static int fabTop(boolean night) {
        return night ? 0x26FFFFFF : 0x4EFFFFFF;
    }

    public static int fabBottom(boolean night) {
        return night ? 0x06FFFFFF : 0x12FFFFFF;
    }

    public static int fabSpecular(boolean night) {
        return night ? 0x2AFFFFFF : 0x54FFFFFF;
    }

    public static int fabStroke(boolean night) {
        return night ? 0x2AFFFFFF : 0x94FFFFFF;
    }

    /** 按钮自己的底色：跟页面同色的冰蓝调。 */
    public static int fabBgTop(boolean night) {
        return night ? 0xFF0E1A2C : 0x4AE0F0FB;
    }

    public static int fabBgBottom(boolean night) {
        return night ? 0xFF060C16 : 0x16C8DFF2;
    }
}