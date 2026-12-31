package com.jin.freeze.ui;

/**
 * 默认皮肤（TREASURE）深色模式整套配色——原「深空灰」皮肤的配色：
 * 把「经典」皮肤的深色整套提出来，完整替换默认皮肤的深色（用户 2026-12-06 指定）。
 *
 * <p>页面底色恒定 {@code #171B22}（{@link ClassicBg} 的深色底），深色模式下不再走
 * {@link DeepGrayBg} 的 #121A26；深灰那套配色整体让给柔光-光影的深色（见 {@link GlassPalettes}）。
 *
 * <p>框框（设置页 / 快面板 / 弹窗 / 分组框 / 底部圆按钮）沿用默认皮肤深色同款高亮细边：
 * 描边 / 高光仍委托 {@link DeepGrayBg}（值相同，深灰已并入光影深色，两边永远一致）。
 * 面板是「页面同色底 + 1dp 高亮细边」，静态、无柔光色团、不跑表。
 */
public final class ClassicGrayBg {

    /** 经典皮肤深色页面底，恒定使用（与 ClassicBg 的深色底同值）。 */
    private static final int BG = 0xFF171B22;

    private ClassicGrayBg() {
    }

    /** 无色团：静态一帧，最省电。 */
    public static LiquidShape.Spec[] specs(boolean night) {
        return new LiquidShape.Spec[0];
    }

    // ---------- 页面背景（恒定深灰 #171B22） ----------

    public static int bgTop(boolean night) {
        return BG;
    }

    public static int bgBottom(boolean night) {
        return BG;
    }

    public static int blobColor(boolean night, int index) {
        return BG;
    }

    public static int baseAlpha(boolean night) {
        return 0;
    }

    // ---------- 玻璃面板：与页面同色，高亮边与光影深色同款 ----------

    public static int paneTop(boolean night) {
        return BG;
    }

    public static int paneBottom(boolean night) {
        return BG;
    }

    public static int paneSpecular(boolean night) {
        return DeepGrayBg.paneSpecular(true);
    }

    public static int paneStroke(boolean night) {
        return DeepGrayBg.paneStroke(true);
    }

    // ---------- 圆形按钮（fab） ----------

    public static int fabTop(boolean night) {
        return DeepGrayBg.fabTop(true);
    }

    public static int fabBottom(boolean night) {
        return DeepGrayBg.fabBottom(true);
    }

    public static int fabSpecular(boolean night) {
        return DeepGrayBg.fabSpecular(true);
    }

    public static int fabStroke(boolean night) {
        return DeepGrayBg.fabStroke(true);
    }

    public static int fabBgTop(boolean night) {
        return DeepGrayBg.fabBgTop(true);
    }

    public static int fabBgBottom(boolean night) {
        return DeepGrayBg.fabBgBottom(true);
    }
}