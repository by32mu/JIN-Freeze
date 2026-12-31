package com.jin.freeze.ui;

/**
 * 「典藏」皮肤配色。
 *
 * <p>浅色：整套纯色——底色统一 {@code #DFE9F6}（用户指定不上渐变、连柔光也去掉，
 * 与深灰皮肤同一做法），{@link #specs} 返回空，不含任何色团。
 *
 * <p>深色：整套走「光晕」（{@link LiquidGlassBg}）——均匀深蓝黑底 {@code #0D1323}，
 * 无色团、无渐变、无壁纸采样，完全静态。（实际默认皮肤夜间已改走
 * {@link DeepGrayBg}，这里的夜间分支只作兜底。）
 */
public final class TreasureBg {

    private TreasureBg() {
    }

    /**
     * 色团布局——**浅色也返回空**（用户指定「连柔光也去掉」：整页只剩统一底色，
     * 与深灰皮肤同一做法，不含任何渐层或色团）。深色本来就走光晕无色团。
     */
    public static LiquidShape.Spec[] specs(boolean night) {
        return new LiquidShape.Spec[0];
    }

    // 浅色：整页统一底色（用户指定「统一背景颜色，不上渐变」，与深灰同一做法）；
    // 深色：与光晕一致（默认皮肤深色实际已走 DeepGrayBg，这里只是兜底）

    /**
     * 浅色页面底色——统一纯色，不上渐变、不含柔光色团（用户指定，与深灰皮肤同一做法）。
     *
     * <p>用户 2026-12-06 逐档试色（均纯色 + 去柔光）：
     * <ul>
     *   <li>{@code #EBF3FC} = RGB(235,243,252) 原渐变中间档（试过）</li>
     *   <li>{@code #DFE9F6} = RGB(223,233,246) 原渐变底端档——**用户认可「看着不错」的色调，留档**</li>
     *   <li>{@code #F0F7FD} = RGB(240,247,253) 原渐变顶部档（试过，最亮）</li>
     * </ul>
     * 现用中间档 {@code #EBF3FC}（用户 09:28 指定「用回中间的」）。
     */
    private static final int DAY_UNIFORM = 0xFFEBF3FC;

    /** 用户认可过的色调（原渐变底端档），换色时首选回落此值。 */

    public static int bgTop(boolean night) {
        return night ? LiquidGlassBg.bgTop(true) : DAY_UNIFORM;
    }

    public static int bgBottom(boolean night) {
        return night ? LiquidGlassBg.bgBottom(true) : DAY_UNIFORM;
    }

    public static int blobColor(boolean night, int index) {
        return night ? LiquidGlassBg.bgTop(true) : FrostBg.blobColor(false, index);
    }

    public static int baseAlpha(boolean night) {
        return night ? 0 : FrostBg.baseAlpha(false);
    }

    // ---------- 玻璃面板（GradientDrawable 面板 / GlassPane 用） ----------

    public static int paneTop(boolean night) {
        return night ? LiquidGlassBg.frostTop(true) : FrostBg.paneTop(false);
    }

    public static int paneBottom(boolean night) {
        return night ? LiquidGlassBg.frostBottom(true) : FrostBg.paneBottom(false);
    }

    public static int paneSpecular(boolean night) {
        return night ? LiquidGlassBg.paneSpecular(true) : FrostBg.paneSpecular(false);
    }

    public static int paneStroke(boolean night) {
        return night ? LiquidGlassBg.strokeTop(true) : FrostBg.paneStroke(false);
    }

    // ---------- 圆形按钮（fab） ----------
    //
    // 浅色页面改成统一纯色后，按钮底下没有渐变/色团可「反射」，原来那套
    // 「白描边 + 低alpha 白填充」在当前底色上几乎看不见（用户 2026-12-06 反馈
    // 「冻结按钮背景看不清」）。这里给浅色单独一套：填充提到接近实白、
    // 描边改冷灰蓝细边，边界靠这两样撑住，玻璃高光仍压在顶上。
    //
    // 定稿口径（用户 09:40）：以「透明度 70%（档位 30%）时看到的观感」为
    // 「无透明度（档位 100%）」的蓝本——把当时整套渲染按 0.30 折算成实心定值。
    // 也就是说按钮最浓只到现在这个样子：圆内=页面底色，边缘一圈约 7% 的灰蓝细边。
    // 换档位（0.3 → 1.0）时观感不再突然变白变厚。

    /**
     * 按钮底色：就是当前浅色页面底色本身（用户指定「底部按钮要当前浅色的背景色」），
     * 圆形的边界靠描边 + 顶部高光交代，不再往圆里塞白。
     */
    private static final int FAB_BG_TOP = DAY_UNIFORM;
    /** 与 {@link #FAB_BG_TOP} 同色：纯色按钮，不做上亮下深。 */
    private static final int FAB_BG_BOTTOM = DAY_UNIFORM;
    /** 玻璃盖面（上/下）：压到很低，让圆内基本保持页面底色，只留一点玻璃反光。 */
    // 0x28 / 0x06 × 0.30 → 0x0C / 0x02（以透明度 70% 的观感为实心蓝本）
    private static final int FAB_GLASS_TOP = 0x0CFFFFFF;
    private static final int FAB_GLASS_BOTTOM = 0x02FFFFFF;
    /** 左上高光：仍是玻璃感的主要来源，压在底色上只微亮。0x50 × 0.30 → 0x18 */
    private static final int FAB_SPECULAR = 0x18FFFFFF;
    /**
     * 冷灰蓝细边——浅底上唯一能勾出圆形的元素，别调成白色。
     * 注意 GlassPane 会把这里给的 alpha 再乘 strength(0.42)，所以要给足原值，
     * 否则会被稀释成一条看不见的线（第一版给 0x3F 就是这么消失的）。
     * 0x8C × 0.30 ≈ 0x2A，落到像素上约 17/255（≈7%），与前一张实测截图同浓。
     */
    private static final int FAB_STROKE = 0x2A7E9CBE;

    public static int fabTop(boolean night) {
        return night ? LiquidGlassBg.frostTop(true) : FAB_GLASS_TOP;
    }

    public static int fabBottom(boolean night) {
        return night ? LiquidGlassBg.frostBottom(true) : FAB_GLASS_BOTTOM;
    }

    public static int fabSpecular(boolean night) {
        return night ? LiquidGlassBg.paneSpecular(true) : FAB_SPECULAR;
    }

    public static int fabStroke(boolean night) {
        return night ? LiquidGlassBg.strokeTop(true) : FAB_STROKE;
    }

    public static int fabBgTop(boolean night) {
        return night ? LiquidGlassBg.fabBgTop(true) : FAB_BG_TOP;
    }

    public static int fabBgBottom(boolean night) {
        return night ? LiquidGlassBg.fabBgBottom(true) : FAB_BG_BOTTOM;
    }
}