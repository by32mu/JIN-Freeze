package com.jin.freeze.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

/**
 * 轻提示（{@link FrozenTip} / {@link JinToast}）的配色：跟随当前主题皮肤。
 *
 * <p>做法：底色取当前皮肤的页面主底色 {@link GlassPalettes#bgTop}，再往白里掺一点
 * （浅色 22%、深色 14%），让它比页面底色略亮一档——提示条压在不特定内容上，
 * 必须看得出是浮起来的一层。文字与描边按底色亮度自动切深/浅，任何皮肤都不会糊。
 *
 * <p>原来这里是写死的「白色 85%」/「中性灰 70%」，与皮肤无关；用户 2026-12-06 要求
 * 「toast 背景色跟随当前主题皮肤」后改为按皮肤取色。
 */
final class TipStyle {

    /** 浅色：往白里掺得更多（浅色皮肤本身就是近白，需要靠这点亮度差浮起来）。 */
    private static final float LIFT_LIGHT = 0.22f;
    /** 深色：掺一档就够，多了会变成灰板，和深色皮肤脱节。 */
    private static final float LIFT_DARK = 0.14f;
    /** 不透明度：浅色 90%、深色 85%，压在文字/图片上也读得清。 */
    private static final int ALPHA_LIGHT = 0xE6;
    private static final int ALPHA_DARK = 0xD9;

    private static final int TEXT_ON_LIGHT = 0xFF1A1A1A;
    private static final int TEXT_ON_DARK = 0xFFFFFFFF;
    private static final int EDGE_ON_LIGHT = 0x14000000;
    private static final int EDGE_ON_DARK = 0x33FFFFFF;

    private TipStyle() {
    }

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 提示条填充色（含不透明度）。 */
    static int bg(Context c) {
        boolean night = night(c);
        int base = GlassPalettes.bgTop(Skin.get(c), night);
        int lifted = blendTowardWhite(base, night ? LIFT_DARK : LIFT_LIGHT);
        return (night ? ALPHA_DARK : ALPHA_LIGHT) << 24 | (lifted & 0x00FFFFFF);
    }

    /** 文字色：按填充色亮度自动取深字/白字。 */
    static int text(Context c) {
        return darkBackground(c) ? TEXT_ON_DARK : TEXT_ON_LIGHT;
    }

    /** 一圈细描边：浅底用极淡黑影，深底用淡白边，保留玻璃的「厚度」感。 */
    static int edge(Context c) {
        return darkBackground(c) ? EDGE_ON_DARK : EDGE_ON_LIGHT;
    }

    private static boolean darkBackground(Context c) {
        boolean night = night(c);
        int base = GlassPalettes.bgTop(Skin.get(c), night);
        return Color.luminance(blendTowardWhite(base, night ? LIFT_DARK : LIFT_LIGHT)) < 0.5f;
    }

    /** 把颜色按 ratio 掺向白色（保留原色透明度不变，透明度另由调用方给）。 */
    private static int blendTowardWhite(int color, float ratio) {
        int r = Color.red(color);
        int g = Color.green(color);
        int b = Color.blue(color);
        int nr = Math.round(r + (255 - r) * ratio);
        int ng = Math.round(g + (255 - g) * ratio);
        int nb = Math.round(b + (255 - b) * ratio);
        return 0xFF000000 | (nr << 16) | (ng << 8) | nb;
    }
}