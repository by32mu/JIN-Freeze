package com.jin.freeze.ui;

/**
 * 「玻璃」皮肤（纯液态玻璃）的配色。
 *
 * <p>和流光的关系：动效引擎完全共用（{@link LiquidBgView} / {@link LiquidBgDrawable}），
 * 只换一套颜色 + 一套形态（固定用「星云」，因为玻璃要的是大团柔光而不是清亮的色球）。
 * 底色走冷调（浅色偏蓝灰、深色近墨），高光压得很淡，视觉上像一块磨砂玻璃板下面透光。
 *
 * <p>面板侧另有一套：{@link GlassPane} 用这里的 {@link #paneTop}/{@link #paneBottom}
 * 画「上亮下暗」的玻璃渐变 + 顶部高光 + 一圈细描边，做出厚度感。
 */
public final class GlassBg {

    /** 浅色：冷蓝天光，越往下越压深，制造玻璃板背后的纵深。 */
    private static final int DAY_TOP = 0xFFEDF3FD;
    private static final int DAY_BOTTOM = 0xFFC6D6EF;
    /**
     * 深色：压到近黑。上一版是 #0C0F14，四团大半径柔光叠上去后整屏被抬到 #17 左右的
     * 灰蓝，色相又被青绿掺了一脚，看着就是「脏」——底色够黑，光才有「亮在暗处」的层次。
     */
    private static final int NIGHT_TOP = 0xFF06070C;
    private static final int NIGHT_BOTTOM = 0xFF020308;

    /** 四团柔光：白高光 / 冰蓝 / 淡紫 / 青，顺序对应色团位置。 */
    private static final int[] DAY_BLOBS = {0xFFFFFFFF, 0xFF8FC0FF, 0xFFC3AEFF, 0xFF9BE7E0};
    /**
     * 深色：全部收在蓝紫区间，不掺青绿也不掺灰。
     * 旧值里的 #5D7BB0（灰蓝）与 #2C7C80（青绿）在暗底上混出来的中间调最脏，
     * 现在改成「纯度略高、明度略低」的蓝 → 蓝紫，四团同色系才像夜色，不像雾霾。
     */
    private static final int[] NIGHT_BLOBS = {0xFF3E5CD2, 0xFF4450C6, 0xFF4A52BE, 0xFF2C48A6};

    private GlassBg() {
    }

    /**
     * 玻璃专用的色光布局：四团极大、极淡的软雾，用 {@link LiquidShape#FALLOFF_SOFT}
     * （指数雾，中心不聚光、边缘不结圈）。
     *
     * <p>为什么不用流光的「星云 / 球状」：那两套的 BOKEH / HARD 衰减在深色底上会画出一圈
     * 看得见的硬边，像贴了四个圆片；玻璃要的是「整块板下面透光」，边界必须化开。
     */
    public static LiquidShape.Spec[] specs(boolean night) {
        final int soft = LiquidShape.FALLOFF_SOFT;
        if (night) {
            // 深色：半径收一档。原来 1.05~1.3 的雾把整屏都糊上一层，暗底上没有「暗」的地方，
            // 只剩一层灰；收小后中间留黑，光团边界化开但看得出位置，画面才干净。
            return new LiquidShape.Spec[]{
                    // 只有两团对角光：左上偏蓝、右下偏蓝紫，中间和另外两个角留黑。
                    // 四团时代每团半径都过 0.9，四色在屏幕中间交叉混合，谁也不占主导，
                    // 只剩一层「灰蓝雾」——那才是脏的来源。
                    new LiquidShape.Spec(0.26f, 0.20f, 0.05f, 0.04f, 1.05f,
                            0.00005f, 0.00004f, 0f, soft, 1.00f),
                    new LiquidShape.Spec(0.82f, 0.74f, 0.05f, 0.05f, 1.00f,
                            0.00006f, 0.00005f, 2.1f, soft, 0.90f),
            };
        }
        return new LiquidShape.Spec[]{
                new LiquidShape.Spec(0.24f, 0.26f, 0.06f, 0.05f, 1.30f,
                        0.00005f, 0.00004f, 0f, soft, 1.00f),
                new LiquidShape.Spec(0.82f, 0.22f, 0.05f, 0.06f, 1.15f,
                        0.00006f, 0.00005f, 1.2f, soft, 0.90f),
                new LiquidShape.Spec(0.28f, 0.80f, 0.07f, 0.05f, 1.25f,
                        0.00004f, 0.00006f, 2.1f, soft, 0.88f),
                new LiquidShape.Spec(0.86f, 0.84f, 0.05f, 0.06f, 1.05f,
                        0.00007f, 0.00005f, 3.0f, soft, 0.80f),
        };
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

    /**
     * 柔光基础透明度：比流光低一档（玻璃是「透光」不是「发光」），
     * 深色下反而要略高一点，否则黑底上什么都看不见。
     */
    public static int baseAlpha(boolean night) {
        return night ? 66 : 118;
    }

    /** 玻璃面板填充：上沿偏亮、下沿偏暗，alpha 直接写进色值（0–255）。 */
    public static int paneTop(boolean night) {
        return night ? 0x1EFFFFFF : 0x96FFFFFF;
    }

    public static int paneBottom(boolean night) {
        return night ? 0x06FFFFFF : 0x28FFFFFF;
    }

    /** 顶部高光（一颗椭圆光斑，压在左上角）。 */
    public static int paneSpecular(boolean night) {
        return night ? 0x2CFFFFFF : 0x9CFFFFFF;
    }

    /** 一圈细描边：玻璃的「厚度」全靠它，别省。 */
    public static int paneStroke(boolean night) {
        return night ? 0x33FFFFFF : 0xC4FFFFFF;
    }

    /**
     * 圆形按钮（底部冻结/解冻那颗）专用：面积小、四周全是亮柔光，
     * 面板那套「#96 白 → #28 白 + 61% 高光」铺在 48dp 圆上会糊成一块死白，
     * 这里整体降一档，靠描边保留边界感，里面该透出的色才透得出来。
     */
    public static int fabTop(boolean night) {
        return night ? 0x24FFFFFF : 0x4CFFFFFF;
    }

    public static int fabBottom(boolean night) {
        return night ? 0x05FFFFFF : 0x10FFFFFF;
    }

    public static int fabSpecular(boolean night) {
        return night ? 0x28FFFFFF : 0x52FFFFFF;
    }

    /**
     * 圆形按钮自己的底色：直接沿用页面底部那道冷调（浅色偏蓝白、深色近墨），
     * 不再用 {@link LiquidBgDrawable} 的柔光层——四团柔光压进 48dp 的小圆里会糊成
     * 一整片白，按钮比页面亮一大截，那才是「浅色太亮」的根源。
     */
    public static int fabBgTop(boolean night) {
        return night ? 0xFF0E1220 : 0x4AD6E2F7;
    }

    public static int fabBgBottom(boolean night) {
        return night ? 0xFF05070E : 0x14C2D2ED;
    }

    public static int fabStroke(boolean night) {
        return night ? 0x28FFFFFF : 0x92FFFFFF;
    }
}