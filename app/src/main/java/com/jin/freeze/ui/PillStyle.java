package com.jin.freeze.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;

import com.jin.freeze.R;

/**
 * 胶囊的统一底色与文字色：与「选择应用」页顶部那排标签胶囊（用户应用 / 系统应用、
 * 全部 / 已冻结 …）同一套口径，别的页面要胶囊就直接取这里，不再各写一份静态 drawable。
 *
 * <p>两档皮肤：
 * <ul>
 *   <li>黑白 / 经典：浅蓝实底 {@code bg_btn_blue_soft} 与白底 {@code bg_btn_white}；</li>
 *   <li>其余（流光 / 光影 / 冰霜 / 深海 / 液体玻璃）：玻璃家族「页面同色渐变 + 细描边」，
 *       选中态叠一层半透明浅蓝，压在渐变页上不会出现一排死白框。</li>
 * </ul>
 *
 * <p>文字色两档皮肤统一：选中走深蓝 {@code tab_selected_text}，未选中走 {@code blue}，
 * 都是加粗 13sp（字号由调用方给）。
 */
public final class PillStyle {

    /** 胶囊圆角：与「选择应用」的标签胶囊一致（22dp，矮的胶囊会自然收成半圆头）。 */
    public static final float RADIUS_DP = 22f;

    private PillStyle() {
    }

    /** 胶囊底：选中 / 未选中，圆角按 {@link #RADIUS_DP}。 */
    public static Drawable bg(Context c, boolean selected) {
        return bg(c, selected, Ui.dp(c, RADIUS_DP), false);
    }

    /**
     * 加深一档的选中底：小页面上（自身快捷方式这类）胶囊就那么两三颗、
     * 默认那层浅蓝和白底分不出来，选中态要再压深一点才看得清。
     * 只给明确要「看清选中」的页面用，选择应用页仍走 {@link #bg(Context, boolean)}。
     */
    public static Drawable bgStrong(Context c, boolean selected) {
        return bg(c, selected, Ui.dp(c, RADIUS_DP), true);
    }

    /** 同 {@link #bgStrong(Context, boolean)}，圆角自定（选择应用页的筛选胶囊是 22dp 同一档）。 */
    public static Drawable bgStrong(Context c, boolean selected, int radiusPx) {
        return bg(c, selected, radiusPx, true);
    }

    /** 胶囊底，指定圆角像素（卡片用 16dp、胶囊用 22dp，同一套玻璃口径）。 */
    public static Drawable bg(Context c, boolean selected, int radiusPx) {
        return bg(c, selected, radiusPx, false);
    }

    /**
     * @param strong 选中态是否加深一档（见 {@link #bgStrong}）
     */
    public static Drawable bg(Context c, boolean selected, int radiusPx, boolean strong) {
        boolean night = Skin.night(c);
        if (Skin.get(c) == Skin.DEFAULT || Skin.classic(c)) {
            if (selected && strong) {
                // 这两档是白卡片页面，选中直接用一档实心浅蓝，白底上一眼能分出来
                GradientDrawable g = new GradientDrawable();
                g.setColor(night ? 0xFF33496F : 0xFFC3D8F8);
                g.setCornerRadius(radiusPx);
                return g;
            }
            // 这两档页面本身是浅灰白，直接用现成的实底 drawable
            return androidx.core.content.ContextCompat.getDrawable(c,
                    selected ? R.drawable.bg_btn_blue_soft : R.drawable.bg_btn_white);
        }
        // 深灰与默认深色同款（用户指定）：玻璃家族「页面同色 + 细描边」，不做 Luma 标签特例
        return glassBg(c, selected, radiusPx, strong);
    }

    /** 胶囊文字色：全部皮肤统一蓝/白口径（深灰与默认深色同款，用户指定）。 */
    public static int textColor(Context c, boolean selected) {
        return c.getColor(selected ? R.color.tab_selected_text : R.color.blue);
    }

    /** 玻璃家族 / 流光的底色：页面同色渐变 + 1dp 细描边，选中叠半透明浅蓝。 */
    public static Drawable glassBg(Context c, boolean selected, int radiusPx) {
        return glassBg(c, selected, radiusPx, false);
    }

    public static Drawable glassBg(Context c, boolean selected, int radiusPx, boolean strong) {
        if (Skin.liquidGlass(c) && !(selected && strong)) {
            return Ui.liquidGlassCardBg(c, Skin.night(c), radiusPx, selected);
        }
        int family = Skin.glassFamily(c);
        if (family >= 0) {
            // 玻璃家族（默认 / 光影 / 冰霜 / 深海）：与设置页同款「页面同色渐变 + 细描边」，
            // 不再铺纯白或半透明白块，否则渐变页上会出现一排白框。
            boolean night = Skin.night(c);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(radiusPx);
            int top = GlassPalettes.bgTop(family, night);
            int bottom = GlassPalettes.bgBottom(family, night);
            if (top == bottom) {
                g.setColor(top);
            } else {
                g.setColors(new int[]{top, bottom});
                g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
            }
            if (selected) {
                // strong：同色系压深一档（压在白/浅灰渐变上一眼能看出选中）
                g.setColor(strong
                        ? (night ? 0xB03E63B0 : 0xA0A9C8FA)
                        : (night ? 0x405B7FD0 : 0x60C7DEFF));
            }
            g.setStroke(Math.max(1, Ui.dp(c, 1)), GlassPalettes.paneStroke(family, night));
            return g;
        }
        // 流光：半透明磨砂玻璃（能透出背景色光）+ 一圈淡描边，深浅色各一套
        boolean night = Skin.night(c);
        int fill = selected
                ? (strong
                        ? (night ? 0xB03E63B0 : 0xB0B4CDF7)
                        : (night ? 0x4A5B7FD0 : 0x8CC7DEFF))
                : (night ? 0x1CFFFFFF : 0x5CFFFFFF);
        int stroke = night ? 0x24FFFFFF : 0x8CFFFFFF;
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        g.setStroke(Math.max(1, Ui.dp(c, 1)), stroke);
        return g;
    }
}
