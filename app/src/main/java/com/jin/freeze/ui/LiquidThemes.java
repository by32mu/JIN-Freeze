package com.jin.freeze.ui;

/**
 * 流光皮肤的多组色光配色：每组含深色/浅色两套色团与背景渐变。
 * 色团位置/漂移参数共用一套，只换颜色和底色，保证动效一致。
 */
public final class LiquidThemes {

    /** 主题名称，顺序与下面的颜色数组一致。 */
    public static final String[] NAMES = {"幻彩", "极光", "晚霞", "深海", "霓虹"};
    public static final int COUNT = NAMES.length;

    /**
     * 色团颜色 [theme][0=night / 1=day][4 blobs]。
     * 顺序：紫 / 蓝 / 粉 / 青（与 LiquidBgView 色团位置一一对应）。
     */
    private static final int[][][] BLOB_COLORS = {
            // 0 幻彩（原始）
            {{0xFF7C3AED, 0xFF1D4ED8, 0xFFBE185D, 0xFF0F766E},
                    {0xFFA78BFA, 0xFF7CC3FF, 0xFFF5A8E8, 0xFF7BE7D4}},
            // 1 极光
            {{0xFF059669, 0xFF0891B2, 0xFF2563EB, 0xFF7C3AED},
                    {0xFF34D399, 0xFF22D3EE, 0xFF60A5FA, 0xFFA78BFA}},
            // 2 晚霞
            {{0xFFEA580C, 0xFFDC2626, 0xFFDB2777, 0xFF9333EA},
                    {0xFFFB923C, 0xFFF87171, 0xFFF472B6, 0xFFC084FC}},
            // 3 深海
            {{0xFF1E3A5F, 0xFF1D4ED8, 0xFF0D9488, 0xFF06B6D4},
                    {0xFF60A5FA, 0xFF93C5FD, 0xFF5EEAD4, 0xFF67E8F9}},
            // 4 霓虹
            {{0xFFD946EF, 0xFF06B6D4, 0xFFFACC15, 0xFFA855F7},
                    {0xFFE879F9, 0xFF22D3EE, 0xFFFDE047, 0xFFC084FC}},
    };

    /** 背景渐变 [theme][0=night / 1=day][top, bottom]。 */
    private static final int[][][] BG_COLORS = {
            {{0xFF0A0A12, 0xFF111426}, {0xFFF8F6FF, 0xFFE9F3FE}},
            {{0xFF040D12, 0xFF0A1628}, {0xFFF0FDF4, 0xFFE0F2FE}},
            {{0xFF120808, 0xFF1A0F1A}, {0xFFFFF7ED, 0xFFFDF2F8}},
            {{0xFF050A14, 0xFF0A1628}, {0xFFF0F9FF, 0xFFE0F2FE}},
            {{0xFF0D0514, 0xFF140A1E}, {0xFFFAF5FF, 0xFFE0F2FE}},
    };

    private LiquidThemes() {
    }

    private static int idx(int theme) {
        return Math.max(0, Math.min(COUNT - 1, theme));
    }

    /** 取指定主题某颗色团的颜色。night=false 走浅色。 */
    public static int blobColor(int theme, boolean night, int blobIndex) {
        int[] set = BLOB_COLORS[idx(theme)][night ? 0 : 1];
        return set[Math.max(0, Math.min(3, blobIndex))];
    }

    /** 取指定主题的背景渐变顶色。 */
    public static int bgTop(int theme, boolean night) {
        return BG_COLORS[idx(theme)][night ? 0 : 1][0];
    }

    /** 取指定主题的背景渐变底色。 */
    public static int bgBottom(int theme, boolean night) {
        return BG_COLORS[idx(theme)][night ? 0 : 1][1];
    }
}