package com.jin.freeze.ui;

/**
 * 「经典」皮肤配色：一块均匀的浅灰蓝底（#F2F5F9）+ 纯白搜索框，深色自动配套。
 *
 * <p>用户给的实物截图实测：背景大空白区均值 (242,245,249)，四角到中心几乎无色差，
 * 既没有渐变也没有色团光晕；搜索框内部是 (254,255,255) 的纯白实心。
 * 所以这里 top/bottom 取同一个值，blobColor 也直接回底色——
 * 即便渲染层仍遍历色团，叠加的也是与底色同色的透明圆，肉眼不可见。
 */
public final class ClassicBg {

    /** 浅色纯色底：#F2F5F9（截图实测均值 242,245,249）。 */
    private static final int BG_DAY = 0xFFF2F5F9;
    /** 深色配套：均匀深灰 #171B22（与深色模式系统底色一致）。 */
    private static final int BG_NIGHT = 0xFF171B22;

    /** 浅色搜索框：纯白实心，压在灰蓝底上才「反」得出来。 */
    private static final int SEARCH_DAY = 0xFFFFFFFF;
    /** 深色搜索框：比底色略亮一档的深灰，保持同样的层次关系。 */
    private static final int SEARCH_NIGHT = 0xFF23262E;

    private ClassicBg() {
    }

    /** 色团与底色同色，叠加后不产生任何可见光晕。 */
    public static int blobColor(boolean night, int blobIndex) {
        return night ? BG_NIGHT : BG_DAY;
    }

    public static int bgTop(boolean night) {
        return night ? BG_NIGHT : BG_DAY;
    }

    public static int bgBottom(boolean night) {
        return night ? BG_NIGHT : BG_DAY;
    }

    /** 搜索框底色：经典皮肤下是实心的，不吃「搜索框颜色」档位。 */
    public static int searchFill(boolean night) {
        return night ? SEARCH_NIGHT : SEARCH_DAY;
    }

    /**
     * 设置页 / 快面板的卡片底色：与列表页底色完全一致（浅 #F2F5F9 / 深 #171B22）。
     *
     * <p>用户要求「设置页、快面板的背景和全屏列表的背景一致」，所以不再用白卡片。
     * 早期用过纯白（#FFFFFF）来让「设置页与快面板透明度」一拉就看得出白→灰过渡，
     * 但那会让面板比页面亮一档，看着像两种底色；现在层次交给圆角阴影，
     * 透明度拉高时透出的是面板底下的列表内容（搜索框、图标、文字），依然看得出来。
     * <b>别再改回白色</b>，除非用户重新要求面板比页面亮。
     */
    public static int panelFill(boolean night) {
        return night ? BG_NIGHT : BG_DAY;
    }
}