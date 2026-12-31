package com.jin.freeze.ui;

/**
 * 光影家族（光影 / 冰霜 / 深海 / 羊年 / 典藏）的配色分发器。
 *
 * <p>五款皮肤共用同一套渲染引擎（{@link LiquidBgView} 色光层、{@link GlassPane}
 * 玻璃盖面、Ui 的面板/按钮底），引擎只认「皮肤值」，配色由这里按皮肤值转发到
 * {@link GlassBg} / {@link FrostBg} / {@link AbyssBg} / {@link GoatBg} / {@link TreasureBg} /
 * {@link DeepGrayBg} / {@link ClassicGrayBg}。未知值一律回落光影。
 *
 * <p><b>深色两轮替换（用户 2026-12-06 指定，均完整替换）：</b>
 * <ul>
 *   <li>默认皮肤（TREASURE）深色 = 经典灰整套（{@link ClassicGrayBg}，页面 #171B22）；
 *       原「深空灰」皮肤由此并入默认深色，入口已移除（旧存档值 9 映射回 TREASURE）。</li>
 *   <li>柔光-光影（GLASS）深色 = 原默认皮肤深色整套（{@link DeepGrayBg}，页面 #121A26）。</li>
 * </ul>
 * 浅色：TREASURE 仍走 {@link TreasureBg}，GLASS 仍走 {@link GlassBg}，其余不变。
 */
public final class GlassPalettes {

    private GlassPalettes() {
    }

    /** 默认皮肤（TREASURE）的深色模式——用 ClassicGrayBg（经典灰 #171B22）整套配色。 */
    private static boolean treasureDark(int skin, boolean night) {
        return skin == Skin.TREASURE && night;
    }

    /** 「光影」（GLASS）的深色模式——用 DeepGrayBg（原默认皮肤深色）整套配色。 */
    private static boolean glassDark(int skin, boolean night) {
        return skin == Skin.GLASS && night;
    }

    /** 「羊年」：暖红金配色，与冰霜/深海并列的柔光色盘。 */
    private static boolean goat(int skin) {
        return skin == Skin.GOAT;
    }

    public static LiquidShape.Spec[] specs(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.specs(night);
        if (glassDark(skin, night)) return DeepGrayBg.specs(night);
        return goat(skin) ? GoatBg.specs(night)
                : skin == Skin.TREASURE ? TreasureBg.specs(night)
                : skin == Skin.FROST ? FrostBg.specs(night)
                : skin == Skin.ABYSS ? AbyssBg.specs(night)
                : GlassBg.specs(night);
    }

    public static int bgTop(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.bgTop(night);
        if (glassDark(skin, night)) return DeepGrayBg.bgTop(night);
        return goat(skin) ? GoatBg.bgTop(night)
                : skin == Skin.FROST ? FrostBg.bgTop(night)
                : skin == Skin.ABYSS ? AbyssBg.bgTop(night)
                : skin == Skin.TREASURE ? TreasureBg.bgTop(night)
                : GlassBg.bgTop(night);
    }

    public static int bgBottom(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.bgBottom(night);
        if (glassDark(skin, night)) return DeepGrayBg.bgBottom(night);
        return goat(skin) ? GoatBg.bgBottom(night)
                : skin == Skin.FROST ? FrostBg.bgBottom(night)
                : skin == Skin.ABYSS ? AbyssBg.bgBottom(night)
                : skin == Skin.TREASURE ? TreasureBg.bgBottom(night)
                : GlassBg.bgBottom(night);
    }

    public static int blobColor(int skin, boolean night, int index) {
        if (treasureDark(skin, night)) return ClassicGrayBg.blobColor(night, index);
        if (glassDark(skin, night)) return DeepGrayBg.blobColor(night, index);
        return goat(skin) ? GoatBg.blobColor(night, index)
                : skin == Skin.FROST ? FrostBg.blobColor(night, index)
                : skin == Skin.ABYSS ? AbyssBg.blobColor(night, index)
                : skin == Skin.TREASURE ? TreasureBg.blobColor(night, index)
                : GlassBg.blobColor(night, index);
    }

    public static int baseAlpha(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.baseAlpha(night);
        if (glassDark(skin, night)) return DeepGrayBg.baseAlpha(night);
        return goat(skin) ? GoatBg.baseAlpha(night)
                : skin == Skin.FROST ? FrostBg.baseAlpha(night)
                : skin == Skin.ABYSS ? AbyssBg.baseAlpha(night)
                : skin == Skin.TREASURE ? TreasureBg.baseAlpha(night)
                : GlassBg.baseAlpha(night);
    }

    // ---------- 玻璃面板（GlassPane 用） ----------

    public static int paneTop(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.paneTop(night);
        if (glassDark(skin, night)) return DeepGrayBg.paneTop(night);
        return goat(skin) ? GoatBg.paneTop(night)
                : skin == Skin.FROST ? FrostBg.paneTop(night)
                : skin == Skin.ABYSS ? AbyssBg.paneTop(night)
                : skin == Skin.TREASURE ? TreasureBg.paneTop(night)
                : GlassBg.paneTop(night);
    }

    public static int paneBottom(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.paneBottom(night);
        if (glassDark(skin, night)) return DeepGrayBg.paneBottom(night);
        return goat(skin) ? GoatBg.paneBottom(night)
                : skin == Skin.FROST ? FrostBg.paneBottom(night)
                : skin == Skin.ABYSS ? AbyssBg.paneBottom(night)
                : skin == Skin.TREASURE ? TreasureBg.paneBottom(night)
                : GlassBg.paneBottom(night);
    }

    public static int paneSpecular(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.paneSpecular(night);
        if (glassDark(skin, night)) return DeepGrayBg.paneSpecular(night);
        return goat(skin) ? GoatBg.paneSpecular(night)
                : skin == Skin.FROST ? FrostBg.paneSpecular(night)
                : skin == Skin.ABYSS ? AbyssBg.paneSpecular(night)
                : skin == Skin.TREASURE ? TreasureBg.paneSpecular(night)
                : GlassBg.paneSpecular(night);
    }

    public static int paneStroke(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.paneStroke(night);
        if (glassDark(skin, night)) return DeepGrayBg.paneStroke(night);
        return goat(skin) ? GoatBg.paneStroke(night)
                : skin == Skin.FROST ? FrostBg.paneStroke(night)
                : skin == Skin.ABYSS ? AbyssBg.paneStroke(night)
                : skin == Skin.TREASURE ? TreasureBg.paneStroke(night)
                : GlassBg.paneStroke(night);
    }

    // ---------- 圆形按钮（fab） ----------

    public static int fabTop(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.fabTop(night);
        if (glassDark(skin, night)) return DeepGrayBg.fabTop(night);
        return goat(skin) ? GoatBg.fabTop(night)
                : skin == Skin.FROST ? FrostBg.fabTop(night)
                : skin == Skin.ABYSS ? AbyssBg.fabTop(night)
                : skin == Skin.TREASURE ? TreasureBg.fabTop(night)
                : GlassBg.fabTop(night);
    }

    public static int fabBottom(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.fabBottom(night);
        if (glassDark(skin, night)) return DeepGrayBg.fabBottom(night);
        return goat(skin) ? GoatBg.fabBottom(night)
                : skin == Skin.FROST ? FrostBg.fabBottom(night)
                : skin == Skin.ABYSS ? AbyssBg.fabBottom(night)
                : skin == Skin.TREASURE ? TreasureBg.fabBottom(night)
                : GlassBg.fabBottom(night);
    }

    public static int fabSpecular(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.fabSpecular(night);
        if (glassDark(skin, night)) return DeepGrayBg.fabSpecular(night);
        return goat(skin) ? GoatBg.fabSpecular(night)
                : skin == Skin.FROST ? FrostBg.fabSpecular(night)
                : skin == Skin.ABYSS ? AbyssBg.fabSpecular(night)
                : skin == Skin.TREASURE ? TreasureBg.fabSpecular(night)
                : GlassBg.fabSpecular(night);
    }

    public static int fabStroke(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.fabStroke(night);
        if (glassDark(skin, night)) return DeepGrayBg.fabStroke(night);
        return goat(skin) ? GoatBg.fabStroke(night)
                : skin == Skin.FROST ? FrostBg.fabStroke(night)
                : skin == Skin.ABYSS ? AbyssBg.fabStroke(night)
                : skin == Skin.TREASURE ? TreasureBg.fabStroke(night)
                : GlassBg.fabStroke(night);
    }

    public static int fabBgTop(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.fabBgTop(night);
        if (glassDark(skin, night)) return DeepGrayBg.fabBgTop(night);
        return goat(skin) ? GoatBg.fabBgTop(night)
                : skin == Skin.FROST ? FrostBg.fabBgTop(night)
                : skin == Skin.ABYSS ? AbyssBg.fabBgTop(night)
                : skin == Skin.TREASURE ? TreasureBg.fabBgTop(night)
                : GlassBg.fabBgTop(night);
    }

    public static int fabBgBottom(int skin, boolean night) {
        if (treasureDark(skin, night)) return ClassicGrayBg.fabBgBottom(night);
        if (glassDark(skin, night)) return DeepGrayBg.fabBgBottom(night);
        return goat(skin) ? GoatBg.fabBgBottom(night)
                : skin == Skin.FROST ? FrostBg.fabBgBottom(night)
                : skin == Skin.ABYSS ? AbyssBg.fabBgBottom(night)
                : skin == Skin.TREASURE ? TreasureBg.fabBgBottom(night)
                : GlassBg.fabBgBottom(night);
    }
}
