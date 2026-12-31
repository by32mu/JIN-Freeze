package com.jin.freeze.ui;

/**
 * 「光晕」皮肤配色（内部代号 LiquidGlass / LIQUID_GLASS，显示名见 {@link Skin#NAMES}）。
 *
 * <p><b>不要流光</b>：没有漂移色团、没有彩色渐变、不跑 10fps。
 * 背景由 {@link LiquidGlassBackdrop} 直接画渐变 / 模糊壁纸；这里只定义玻璃盖面的颜色。
 *
 * <p>2.10.42-3 定版：边缘改为「光影」模式（{@link LiquidGlassPane} 只画 1dp 细描边 +
 * 左上椭圆高光，中心几乎透明）；深色背景按用户参考图改为<b>均匀藏青 / 深蓝黑</b>
 * （左上 #152235 → 右下 #0C0F1E，蓝&gt;绿&gt;红），<b>不画任何彩色光晕或色团</b>，
 * 青绿只留在细描边和界面文字点缀上。浅色一个值未动。
 *
 * <p>「性能 / 省电」档：省电时 {@link LiquidGlassBackdrop} 跳过壁纸采样 / 缩放 / 色块，
 * 只画纯色渐变底；性能档保留完整玻璃效果。两档都不跑表。
 */
public final class LiquidGlassBg {

    /** 没壁纸时的回退渐变（实际绘制在 {@link LiquidGlassBackdrop} 里，常量在此留档）。 */
    private static final int DAY_TOP = 0xFFEAF0FA;
    private static final int DAY_BOTTOM = 0xFFD6E2F4;
    /**
     * 深色：用户要求「以下半部分的色彩为准，覆盖上半部分」——整屏统一成参考图
     * 下半部那种更暗的近黑蓝，不做上亮下暗的渐变。蓝&gt;绿&gt;红，均匀无色块。
     */
    private static final int NIGHT_TOP = 0xFF0D1323;
    private static final int NIGHT_BOTTOM = 0xFF0D1323;

    private LiquidGlassBg() {
    }

    /** 光晕没有任何漂移色团：背景是渐变 / 壁纸，不是流光。空数组让渲染层跳过色光循环。 */
    public static LiquidShape.Spec[] specs(boolean night) {
        return new LiquidShape.Spec[0];
    }

    public static int bgTop(boolean night) {
        return night ? NIGHT_TOP : DAY_TOP;
    }

    public static int bgBottom(boolean night) {
        return night ? NIGHT_BOTTOM : DAY_BOTTOM;
    }

    public static int blobColor(boolean night, int index) {
        return bgTop(night);
    }

    public static int baseAlpha(boolean night) {
        return 0;
    }

    // ---------- 玻璃盖面色（LiquidGlassPane 用） ----------

    /**
     * 中心填充：极淡，能透出背后渐变 / 壁纸的颜色。
     * 深色压一层蓝黑（不是墨绿），浅色压一层白，都不是白雾 / 纯色。
     */
    public static int frostTop(boolean night) {
        return night ? 0x1C16233A : 0x20FFFFFF;
    }

    public static int frostBottom(boolean night) {
        return night ? 0x0A0C1422 : 0x0CFFFFFF;
    }


    /**
     * 左上椭圆高光：光影模式同款，但要淡得多——光晕中心必须保持透明，
     * 不能像 GlassPane 那样铺一颗 61% 的大白斑。深色用冷蓝白，不掺青绿。
     */
    public static int paneSpecular(boolean night) {
        return night ? 0x38DAE6FF : 0x54FFFFFF;
    }

    // ---------- 圆形按钮（浅色）专用：与「默认」浅色 FAB 同口径 ----------
    //
    // 默认浅色那颗（TreasureBg）2026-12-06 定稿为「圆内=页面底色，边缘一圈淡灰蓝细边」。
    // 光晕浅色这颗照同一套做：把原来那颗「白雾 + 亮白圈」的玻璃感收掉——
    // 中心不再压白光（0x54 白 ×0.78 会在圆里糊一层雾），描边从 0xE6 白换成冷灰蓝、
    // 浓度压到与默认那颗同一档（≈10%），于是圆里仍是页面渐变的颜色，只留一圈轮廓。
    // 深色分支不动：夜景那套亮边是皮肤特征。

    /** 圆形按钮左上高光（浅色）：0x54 → 0x18，只留一点玻璃反光。 */
    private static final int FAB_DAY_SPECULAR = 0x18FFFFFF;
    /** 圆形按钮描边（浅色）：冷灰蓝，上略亮下略暗，别给白色。 */
    private static final int FAB_DAY_STROKE_TOP = 0x2A7E9CBE;
    private static final int FAB_DAY_STROKE_BOTTOM = 0x167E9CBE;

    /**
     * 一圈 1dp 细描边：上亮下暗，玻璃的「厚度」。
     * 深色用极淡冷蓝白（参考图里那圈干净亮边），保持光影那种干净单色边，
     * 不做色散、不做青绿光晕。
     */
    public static int strokeTop(boolean night) {
        return night ? 0x80DAE8FF : 0xE6FFFFFF;
    }

    public static int strokeBottom(boolean night) {
        return night ? 0x163C5A80 : 0x40FFFFFF;
    }


    /** 圆形按钮 / 卡片底色：半透明蓝黑，让背后的深蓝黑渐变透出来。 */
    public static int fabBgTop(boolean night) {
        return night ? 0x2A1B2C48 : 0x4ADCEBFF;
    }

    public static int fabBgBottom(boolean night) {
        return night ? 0x160E1728 : 0x20C4D6F5;
    }

    /** 圆形按钮高光（浅色已收成「一点反光」；深色仍走面板那套）。 */
    public static int fabSpecular(boolean night) {
        return night ? paneSpecular(true) : FAB_DAY_SPECULAR;
    }

    /** 圆形按钮描边 上沿（浅色为冷灰蓝；深色仍走面板的亮白细边）。 */
    public static int fabStrokeTop(boolean night) {
        return night ? strokeTop(true) : FAB_DAY_STROKE_TOP;
    }

    /** 圆形按钮描边 下沿。 */
    public static int fabStrokeBottom(boolean night) {
        return night ? strokeBottom(true) : FAB_DAY_STROKE_BOTTOM;
    }

    // ---------- 以下为早期「边缘折射 / RGB 色散」方案的配色，光影边缘模式下不再使用 ----------
    // 保留常量只是为了避免改动历史调用点；LiquidGlassPane 已不读取它们。




}