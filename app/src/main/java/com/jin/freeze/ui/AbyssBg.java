package com.jin.freeze.ui;

/**
 * 「深海」皮肤配色——参照深海底 + 磨砂玻璃面板参考图（图2）。
 *
 * <p>深色（即参考图本身）：深海军蓝的洋面底（比冰霜 / 光影深色都亮一档，
 * 蓝味足），三团缓慢漂移的海流柔光（亮蓝 / 青），像从上空看海底透上来的光。
 * 浅色：同一片海到了浅海——浅蓝底 + 白 / 湖蓝 / 浅青柔光。
 *
 * <p>动效引擎与光影完全共用（{@link LiquidBgView} / {@link LiquidBgDrawable} /
 * {@link GlassPane}），本类只提供配色；分发见 {@link GlassPalettes}。
 */
public final class AbyssBg {

    /** 浅色：浅海天光，往下压深到湖蓝。 */
    private static final int DAY_TOP = 0xFFE6F2FA;
    private static final int DAY_BOTTOM = 0xFFBBD8EC;

    /**
     * 深色：参考图的洋面。上沿 #10283F → 下沿 #081B2E，
     * 比光影深色（#06070C）明显亮一档、蓝味足，才像「海」而不是「夜空」。
     */
    private static final int NIGHT_TOP = 0xFF10283F;
    private static final int NIGHT_BOTTOM = 0xFF081B2E;

    /** 浅色四团柔光：白高光 / 湖蓝 / 海蓝 / 浅青。 */
    private static final int[] DAY_BLOBS = {0xFFFFFFFF, 0xFF9BD0F2, 0xFF7FC2E6, 0xFFAEE2DE};

    /**
     * 深色海流：亮蓝 / 中蓝 / 深蓝 / 一团偏青的远海光，
     * 同为蓝系但允许一点青，呼应参考图里洋流的冷暖变化。
     */
    private static final int[] NIGHT_BLOBS = {0xFF3E86C8, 0xFF2C6BAE, 0xFF1E5691, 0xFF2E8FB4};

    private AbyssBg() {
    }

    /** 布局与光影同款（四团大半径软雾 / 深色两团对角海流），只换颜色。 */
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

    /** 深海底本身亮，柔光不用抬太高；浅色和光影接近。 */
    public static int baseAlpha(boolean night) {
        return night ? 70 : 106;
    }

    // ---------- 玻璃面板（GlassPane 用） ----------

    public static int paneTop(boolean night) {
        return night ? 0x26FFFFFF : 0x9EFFFFFF;
    }

    public static int paneBottom(boolean night) {
        return night ? 0x0AFFFFFF : 0x2CFFFFFF;
    }

    public static int paneSpecular(boolean night) {
        return night ? 0x32FFFFFF : 0x9EFFFFFF;
    }

    public static int paneStroke(boolean night) {
        return night ? 0x42FFFFFF : 0xC8FFFFFF;
    }

    // ---------- 圆形按钮（fab） ----------

    public static int fabTop(boolean night) {
        return night ? 0x28FFFFFF : 0x4CFFFFFF;
    }

    public static int fabBottom(boolean night) {
        return night ? 0x07FFFFFF : 0x12FFFFFF;
    }

    public static int fabSpecular(boolean night) {
        return night ? 0x2CFFFFFF : 0x52FFFFFF;
    }

    public static int fabStroke(boolean night) {
        return night ? 0x2CFFFFFF : 0x92FFFFFF;
    }

    /** 按钮自己的底色：跟页面同色的海蓝调。 */
    public static int fabBgTop(boolean night) {
        return night ? 0xFF122C46 : 0x4AD8ECF8;
    }

    public static int fabBgBottom(boolean night) {
        return night ? 0xFF0A1C30 : 0x14BCD8EE;
    }
}