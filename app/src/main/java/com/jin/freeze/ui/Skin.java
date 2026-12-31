package com.jin.freeze.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/**
 * 背景皮肤（出厂默认是「默认」= TREASURE，值 7）：
 * <ul>
 *   <li>{@link #CLASSIC} 「默认」——静止浅灰白底（{@code #F2F5F9}），深色自动配套，无漂移不耗电</li>
 *   <li>{@link #GLASS} 「光影」——冷调渐变 + 柔光 + 玻璃面板（渐变 / 高光 / 细描边）</li>
 *   <li>{@link #LIQUID_GLASS} 「光晕」——参照 rdev/liquid-glass-react：
 *       模糊壁纸透底 + 光影式干净细边，中心保持透明；深色为均匀深蓝黑底。
 *       类名 LiquidGlass* 与枚举 LIQUID_GLASS 是内部代号，不再等于显示名</li>
 *   <li>{@link #LIQUID} 「流光」——渐变 + 缓慢漂移的色光</li>
 *   <li>{@link #DEFAULT} 「经典」——纯色底或自定义壁纸（原默认皮肤，改名后排在列表末尾）</li>
 *   <li>{@link #GOAT} 「羊年」——2027 丁未羊年主题，暖红金柔光 + 玻璃面板</li>
 * </ul>
 * 列表顺序见 {@link #ORDER}；取值与列表行号的互转用 {@link #indexOf(int)} / {@link #at(int)}。
 * 「默认」与流光都属「铺底皮肤」：忽略自定义壁纸、整页铺一层底色、弹窗/按钮走玻璃底，
 * 用 {@link #flowing(Context)} 判断；「色光风格 / 形态 / 性能」这些流光专属项仍用
 * {@link #liquid(Context)} 判断，「默认」下不显示。
 */
public final class Skin {

    public static final int DEFAULT = 0;
    public static final int LIQUID = 1;
    /** 静止的浅灰白底（出厂默认外观，显示名「默认」）。 */
    public static final int CLASSIC = 2;
    /** 光影（柔光玻璃）：冷调渐变 + 柔光 + 玻璃面板（渐变 / 高光 / 细描边）。 */
    public static final int GLASS = 3;
    /**
     * 「光晕」（内部代号 LiquidGlass / LIQUID_GLASS，显示名见 {@link #NAMES}）。
     * 参照 rdev/liquid-glass-react：模糊壁纸透底 + 光影式干净细边，中心保持透明。
     */
    public static final int LIQUID_GLASS = 4;
    /**
     * 「冰霜」——参照冰蓝白霜玻璃参考图：近白冰蓝底 + 极淡冰蓝/虹彩柔光 +
     * 白色磨砂玻璃面板；深色为冰夜蓝底 + 暗蓝冰光。动效引擎与光影共用。
     */
    public static final int FROST = 5;
    /**
     * 「深海」——参照深海底 + 磨砂面板参考图：深海军蓝流动洋光底 +
     * 玻璃面板；浅色为浅海蓝。动效引擎与光影共用。
     */
    public static final int ABYSS = 6;
    /**
     * 「典藏」——浅色取冰霜配色但色团用 FALLOFF_SILK（21 档连续衰减）平滑无圈线；
     * 两模式都静态不跑表。现名「默认」（出厂默认皮肤）：
     * **深色整套走 ClassicGrayBg**（原「深空灰」皮肤的配色完整替换默认深色，页面 #171B22，
     * 入口已移除）；浅色仍走 TreasureBg 原配色。见 GlassPalettes。
     */
    public static final int TREASURE = 7;
    /** 旧「深灰」皮肤的存档值（已移除）：读档时映射到 {@link #TREASURE}。 */
    private static final int LEGACY_DEEP_GRAY = 8;
    /** 旧「深空灰」皮肤的存档值（已移除）：其配色已成为默认深色，读档映射回 {@link #TREASURE}。 */
    private static final int LEGACY_CLASSIC_GRAY = 9;
    /** 「羊年」——2027 丁未羊年主题，暖红金配色，复用光影家族的柔光 + 玻璃引擎。 */
    public static final int GOAT = 10;

    /** 皮肤显示名，下标即皮肤值。下标 8 / 9 是旧「深灰」「深空灰」占位（读档已被映射，不会被取到）。
     *  典藏改名「默认」（出厂默认皮肤），原「默认」改「经典」，原「经典」改「黑白」。 */
    public static final String[] NAMES = {"黑白", "流光", "经典", "光影", "光晕", "冰霜", "深海", "默认",
            "（旧深灰，已并入默认）", "（旧深空灰，已并入默认）", "羊年"};
    public static final int COUNT = NAMES.length;

    /**
     * 「柔光」组：光影 / 光晕 / 冰霜 / 深海四款归为一个主题皮肤，
     * 默认变体是光晕。组内通过「色彩风格」切换。「深空灰」不属于柔光组，不在此列。
     */
    public static final int[] SOFT_GLOW_VALUES = {LIQUID_GLASS, GLASS, FROST, ABYSS};
    public static final String[] SOFT_GLOW_NAMES = {"光晕", "光影", "冰霜", "深海"};

    /** 选择列表的显示顺序：默认、经典、黑白、柔光、流光、羊年。 */
    public static final String[] PICKER_NAMES = {"默认", "经典", "黑白", "柔光", "流光", "羊年"};
    /** PICKER_NAMES 各行对应的皮肤值；柔光行用 {@link #SOFT_GLOW_VALUES}[0] 作默认。 */
    private static final int[] PICKER_SKINS = {TREASURE, CLASSIC, DEFAULT, LIQUID_GLASS, LIQUID, GOAT};
    /** 「柔光」行在 PICKER_NAMES 里的下标：3；弹窗的 which 判断一律用这个常量。 */
    public static final int SOFT_GLOW_PICKER_INDEX = 3;

    private static final String PREFS = "freeze_list";
    private static final String KEY = "bg_skin";
    private static final String THEME_KEY = "bg_skin_theme";
    private static final String SHAPE_KEY = "bg_skin_shape";
    private static final String POWER_KEY = "liquid_power";
    /** 色光动效档位：1 = 性能（默认，正常漂移），0 = 省电（色光静止）。流光 / 光影共用。 */
    public static final int POWER_PERFORMANCE = 1;
    public static final int POWER_SAVER = 0;

    private Skin() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** V27.1-1 首次启动自动选羊年的一次性迁移标记。 */
    private static final String KEY_GOAT_UPGRADE_DONE = "goat_v2711_upgrade_done";

    /**
     * 仅 V27.1-1：全新安装和旧版本升级用户首次启动都自动选为羊年；
     * 后续版本 versionName 改变后不再执行。stored() 的出厂缺省仍保持 TREASURE。
     */
    public static void migrateGoatForV2711Upgrade(Context c) {
        if (c == null) {
            return;
        }
        try {
            String vn = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0).versionName;
            if (!"V27.1-1".equals(vn)) {
                return;
            }
            SharedPreferences p = prefs(c);
            if (p.getBoolean(KEY_GOAT_UPGRADE_DONE, false)) {
                return;
            }
            p.edit().putInt(KEY, GOAT)
                    .putBoolean(KEY_GOAT_UPGRADE_DONE, true)
                    .commit();
        } catch (Throwable ignored) {
        }
    }

    private static int valid(int v) {
        // 旧存档的「深灰」（8）并入默认；「深空灰」（9）的配色已成为默认深色，同样并入
        if (v == LEGACY_DEEP_GRAY || v == LEGACY_CLASSIC_GRAY) {
            return TREASURE;
        }
        if (v == LIQUID || v == CLASSIC || v == GLASS || v == LIQUID_GLASS
                || v == FROST || v == ABYSS || v == TREASURE || v == GOAT) {
            return v;
        }
        return DEFAULT;
    }

    /**
     * 当前皮肤值。没存过这个键时固定「默认」（典藏，{@link #TREASURE}）。
     *
     * <p>2026-12-07 修：原逻辑按「有没有壁纸键」在 TREASURE / DEFAULT 之间选默认皮肤，
     * 而壁纸键是全屏裸键 / 半屏 panel_ 前缀两套、且删壁纸后可能残留，导致同一个
     * 「默认皮肤」在 TREASURE（浅 #EBF3FC 纯色 / 深 ClassicGrayBg #171B22）与
     * DEFAULT（浅渐变带色团 / 深 GlassBg 老深蓝黑）之间跳变——用户表现为浅色会
     * 「变成另一个颜色」、深色换好的深灰又跳回老深蓝。现在固定返回 TREASURE，
     * 与设置页皮肤列表第一项「默认」一致；手动选过皮肤的用户仍走下面的存档分支。
     */
    public static int stored(Context c) {
        SharedPreferences p = prefs(c);
        if (!p.contains(KEY)) {
            return TREASURE;
        }
        return valid(p.getInt(KEY, TREASURE));
    }

    public static int get(Context c) {
        int v = stored(c);
        if (v != DEFAULT && WallpaperSource.hasWallpaperCurrent(c)) {
            return DEFAULT;
        }
        return v;
    }

    public static boolean liquid(Context c) {
        return c != null && get(c) == LIQUID;
    }

    /** 当前是否为「经典」皮肤（静止浅灰白底）。不含「深空灰」，后者走光影家族链路。 */
    public static boolean classic(Context c) {
        return c != null && get(c) == CLASSIC;
    }


    /** 当前是否为「光晕」皮肤（模糊壁纸透底 + 光影式细边，中心透明）。 */
    public static boolean liquidGlass(Context c) {
        return c != null && get(c) == LIQUID_GLASS;
    }



    /** 当前是否为「典藏」皮肤（浅色冰霜平滑 + 深色光晕）。 */
    public static boolean treasure(Context c) {
        return c != null && get(c) == TREASURE;
    }

    /**
     * 光影家族：光影 / 冰霜 / 深海 / 典藏 四款共用同一套
     * 「渐变底 + 柔光色团 + 玻璃面板（页面同色 + 1dp 高亮细边）」引擎，只有配色不同。
     * 非家族返回 -1。配色分发见 {@link GlassPalettes}。
     */
    public static int glassFamily(Context c) {
        if (c == null) {
            return -1;
        }
        int v = get(c);
        return v == GLASS || v == FROST || v == ABYSS || v == TREASURE || v == GOAT ? v : -1;
    }

    /** 四款玻璃皮肤都算：弹窗/按钮/卡片要走玻璃层而不是纯色卡片。 */
    public static boolean glassLike(Context c) {
        return glassFamily(c) >= 0 || liquidGlass(c);
    }

    /**
     * 是否「铺底皮肤」（默认或流光）：忽略壁纸、整页铺底、弹窗/按钮走玻璃层。
     * 与 {@link #liquid(Context)} 的区别是「默认」也算铺底，但它没有色光漂移与流光专属设置。
     */
    public static boolean flowing(Context c) {
        if (c == null) {
            return false;
        }
        int v = get(c);
        return v == LIQUID || v == CLASSIC || glassFamily(c) >= 0 || v == LIQUID_GLASS;
    }


    /** 指定皮肤值对应的显示名。 */
    public static String name(int skin) {
        int v = valid(skin);
        return NAMES[v];
    }

    /** 皮肤在选择列表中显示的名称（柔光组统一显示「柔光」）。 */
    public static String pickerName(Context c) {
        int v = get(c);
        return isSoftGlow(v) ? "柔光" : NAMES[v];
    }

    /** 是否属于「柔光」组（光影 / 光晕 / 冰霜 / 深海）。 */
    public static boolean isSoftGlow(int v) {
        return v == GLASS || v == LIQUID_GLASS || v == FROST || v == ABYSS;
    }

    /** 柔光组当前变体在 {@link #SOFT_GLOW_VALUES} 中的下标；非组内回 0（光晕）。 */
    public static int softGlowVariant(Context c) {
        int v = get(c);
        for (int i = 0; i < SOFT_GLOW_VALUES.length; i++) {
            if (SOFT_GLOW_VALUES[i] == v) return i;
        }
        return 0;
    }

    /** 切换柔光组变体（0=光晕 / 1=光影 / 2=冰霜 / 3=深海）。 */
    public static void setSoftGlowVariant(Context c, int variantIndex) {
        if (variantIndex >= 0 && variantIndex < SOFT_GLOW_VALUES.length) {
            set(c, SOFT_GLOW_VALUES[variantIndex]);
        }
    }

    /** 皮肤值在选择列表里的行号（{@link #PICKER_NAMES} 下标）；柔光组统一回柔光行。 */
    public static int indexOf(int skin) {
        int v = valid(skin);
        if (isSoftGlow(v)) return SOFT_GLOW_PICKER_INDEX;
        for (int i = 0; i < PICKER_SKINS.length; i++) {
            if (PICKER_SKINS[i] == v) {
                return i;
            }
        }
        return 0;
    }

    /** 选择列表行号 → 皮肤值；柔光行回光晕（默认变体），越界回第 0 行。 */
    public static int at(int index) {
        return (index >= 0 && index < PICKER_SKINS.length) ? PICKER_SKINS[index] : PICKER_SKINS[0];
    }

    public static void set(Context c, int skin) {
        prefs(c).edit().putInt(KEY, valid(skin)).apply();
    }

    public static int liquidPower(Context c) {
        return prefs(c).getInt(POWER_KEY, POWER_PERFORMANCE) == POWER_SAVER
                ? POWER_SAVER : POWER_PERFORMANCE;
    }

    public static void setLiquidPower(Context c, int power) {
        prefs(c).edit().putInt(POWER_KEY,
                power == POWER_SAVER ? POWER_SAVER : POWER_PERFORMANCE).apply();
    }


    /**
     * 有「性能 / 省电」这一档的皮肤：只有流光。
     * 「默认」（典藏）与「柔光」组都固定省电不设选择项，「经典」「黑白」是纯静态底。
     */
    public static boolean powerApplicable(Context c) {
        if (c == null) {
            return false;
        }
        int v = get(c);
        return v == LIQUID;
    }

    /**
     * 省电档是否生效。柔光组（光影/光晕/冰霜/深海）与典藏（默认）固定省电无选择项；
     * 流光看用户设置。省电 = 色光画一帧就停、光晕只画纯色底不采壁纸。
     */
    public static boolean lowPower(Context c) {
        if (c == null) {
            return true;
        }
        int v = get(c);
        if (isSoftGlow(v) || v == TREASURE || v == GOAT) {
            return true;
        }
        return powerApplicable(c) && liquidPower(c) == POWER_SAVER;
    }

    public static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 流光色光风格索引（{@link LiquidThemes}），0 = 幻彩。 */
    public static int theme(Context c) {
        return prefs(c).getInt(THEME_KEY, 0);
    }

    public static void setTheme(Context c, int theme) {
        prefs(c).edit().putInt(THEME_KEY,
                Math.max(0, Math.min(LiquidThemes.COUNT - 1, theme))).apply();
    }

    /** 流光形态索引（{@link LiquidShape}），0 = 球状。 */
    public static int shape(Context c) {
        return prefs(c).getInt(SHAPE_KEY, LiquidShape.BALL);
    }

    public static void setShape(Context c, int shape) {
        prefs(c).edit().putInt(SHAPE_KEY,
                Math.max(0, Math.min(LiquidShape.COUNT - 1, shape))).apply();
    }
}