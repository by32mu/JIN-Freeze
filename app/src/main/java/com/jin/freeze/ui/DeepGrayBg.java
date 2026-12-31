package com.jin.freeze.ui;

/**
 * 「深灰」配色——默认皮肤（TREASURE）深色模式的整套配色（原独立「深灰」皮肤已并入默认深色，
 * 入口移除；旧存档值在 {@link Skin} 里映射回 TREASURE）。
 *
 * <p>色值全部反编译自用户给的 Luma 深色模式（base(5).apk，包名 com.aurora.luma，
 * 默认调色板「银灰」）：
 * <ul>
 *   <li>背景 {@code #121A26} = RGB(18,26,38) —— 整页统一色（用户指定不要上亮下深渐变）。
 *       按浮光影音实拍逐档试色后用户定档此值（#101C2A → #121A26 → #14202E → #111924 → 回 #121A26）。</li>
 *   <li>选择应用页分组框与默认深色同款玻璃样式（用户指定搬默认深色，不做 Luma 分组特例）</li>
 *   <li>dock 底 {@code #0A1420}、dock 柔边 {@code #42505F}、accent {@code #B9C2CC}</li>
 * </ul>
 *
 * <p>格式与 {@link TreasureBg} 一致（默认皮肤深色也是整套静态、无色团）。
 * 设置页 / 快面板走 {@code GlassPalettes.bgTop/bgBottom}，正好是背景色（用户第 3 点）。
 */
public final class DeepGrayBg {

    /**
     * 页面背景（统一色，不做上亮下深渐变——用户指定）。
     * {@code #121A26} = RGB(18,26,38)：试色后用户定档浮光主色（2026-12-06）。
     */
    private static final int BG_TOP = 0xFF121A26;
    /** 与 {@link #BG_TOP} 同值：上下统一，渲染层拿到同色就不会画渐变。 */
    private static final int BG_BOTTOM = 0xFF121A26;
    /** 玻璃面板细描边（Luma getDockSoft，半透明）。 */
    private static final int STROKE = 0x6642505F;
    /** 面板 / 按钮高光（Luma accent 半透明）。 */
    private static final int SPECULAR = 0x33B9C2CC;
    /** 圆形按钮玻璃底（从背景 / 分组框派生的半透明灰）。 */
    private static final int FAB_BG_TOP = 0x2A2A3A4E;
    private static final int FAB_BG_BOTTOM = 0x16142230;

    private DeepGrayBg() {
    }

    /** 与光晕 / 典藏深色一致：无漂移色团，背景是静态渐变。 */
    public static LiquidShape.Spec[] specs(boolean night) {
        return new LiquidShape.Spec[0];
    }

    // ---------- 页面背景（「深色背景」用户第 2 点） ----------

    public static int bgTop(boolean night) {
        return BG_TOP;
    }

    public static int bgBottom(boolean night) {
        return BG_BOTTOM;
    }

    public static int blobColor(boolean night, int index) {
        return BG_TOP;
    }

    public static int baseAlpha(boolean night) {
        return 0;
    }

    // ---------- 玻璃面板（设置页 / 快面板走 bgTop/bgBottom = 背景色，这里只给描边/高光） ----------

    public static int paneTop(boolean night) {
        return BG_TOP;
    }

    public static int paneBottom(boolean night) {
        return BG_BOTTOM;
    }

    public static int paneSpecular(boolean night) {
        return SPECULAR;
    }

    public static int paneStroke(boolean night) {
        return STROKE;
    }

    // ---------- 圆形按钮（fab） ----------

    public static int fabTop(boolean night) {
        return BG_TOP;
    }

    public static int fabBottom(boolean night) {
        return BG_BOTTOM;
    }

    public static int fabSpecular(boolean night) {
        return SPECULAR;
    }

    public static int fabStroke(boolean night) {
        return STROKE;
    }

    public static int fabBgTop(boolean night) {
        return FAB_BG_TOP;
    }

    public static int fabBgBottom(boolean night) {
        return FAB_BG_BOTTOM;
    }
}