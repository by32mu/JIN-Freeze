package com.jin.freeze.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;

/**
 * 「羊年」皮肤配色——2027 丁未羊年主题。
 *
 * <p>浅色：暖米白羊脂玉底 + 金 / 珊瑚红 / 琥珀柔光，像新年灯笼下透出的暖色；
 * 深色：深酒红底 + 暗金 / 朱砂柔光，保留年味但不压暗页面文字。
 *
 * <p>复用光影家族的柔光 + 玻璃渲染引擎，只为「羊年」提供配色；
 * 分发见 {@link GlassPalettes}。页面背景还会叠一层低透明度「2027 / 丁未羊年」
 * 与羊形徽章水印（{@link #drawWatermark}），让主题元素可感知但不抢内容。
 */
public final class GoatBg {

    /** 浅色：暖米白羊脂玉底，往下压到浅杏色，整体保持亮底以承载深色文字。 */
    private static final int DAY_TOP = 0xFFFFF8EE;
    private static final int DAY_BOTTOM = 0xFFF4DDC0;

    /** 深色：深酒红底，接近节庆红纸的暗部，但足够暗，柔光才有层次。 */
    private static final int NIGHT_TOP = 0xFF2A1014;
    private static final int NIGHT_BOTTOM = 0xFF14070A;

    /** 浅色四团柔光：暖杏高光 / 流金 / 珊瑚红 / 琥珀（高光改用暖杏色，压住左上角发白）。 */
    private static final int[] DAY_BLOBS = {0xFFFFDCA8, 0xFFFFD59B, 0xFFF3B3A2, 0xFFE9BE72};
    /** 深色：朱砂 / 暗金 / 酒红 / 香槟金，四团都收在红金区间。 */
    private static final int[] NIGHT_BLOBS = {0xFF9B2B2D, 0xFFC69A4D, 0xFF6C1A22, 0xFFD6B36E};

    private GoatBg() {
    }

    /** 布局与玻璃皮肤同款（浅色四团大半径软雾 / 深色两团对角柔光）。 */
    public static LiquidShape.Spec[] specs(boolean night) {
        return GlassBg.specs(night);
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

    /** 暖色柔光压得比冰霜略淡，避免浅色底被染成一片橘黄。 */
    public static int baseAlpha(boolean night) {
        return night ? 72 : 104;
    }

    // ---------- 玻璃面板（GlassPane 用） ----------

    public static int paneTop(boolean night) {
        return night ? 0x26FFF8E8 : 0xA8FFFDF8;
    }

    public static int paneBottom(boolean night) {
        return night ? 0x08FFF2E0 : 0x2CFFE8C8;
    }

    public static int paneSpecular(boolean night) {
        return night ? 0x32FFE8B0 : 0xA6FFF8E2;
    }

    /** 细描边走暗金，浅深两套都保留节日金边。 */
    public static int paneStroke(boolean night) {
        return night ? 0x40E8C37A : 0xD9D3A45E;
    }

    // ---------- 羊年强调色 / 文字色（替换默认蓝与冷灰） ----------

    /** 主强调色：浅色酒红、深色淡金。 */
    public static int accent(boolean night) {
        return night ? 0xFFE8C37A : 0xFFB5413B;
    }

    /** 标题与快面板按钮用深金色（浅色深金、深色淡金以保证可读）。 */
    public static int titleGold(boolean night) {
        return night ? 0xFFE8C37A : 0xFF9A6B1F;
    }

    /** 主文字色：浅色暖深棕、深色暖白。 */
    public static int textPrimary(boolean night) {
        return night ? 0xFFF6E9D8 : 0xFF2E1E18;
    }

    /** 次要文字色：浅色暖棕、深色浅暖棕。 */
    public static int textSecondary(boolean night) {
        return night ? 0xFFD8B79A : 0xFF9A6A4F;
    }

    // ---------- 圆形按钮（fab） ----------

    public static int fabTop(boolean night) {
        return night ? 0x2AFFFFFF : 0x52FFF4DD;
    }

    public static int fabBottom(boolean night) {
        return night ? 0x08FFFFFF : 0x16F8D9A8;
    }

    public static int fabSpecular(boolean night) {
        return night ? 0x30FFE8B0 : 0x56FFF8E8;
    }

    public static int fabStroke(boolean night) {
        return night ? 0x40E8C37A : 0x99C89B55;
    }

    /** 按钮自己的底色：与默认皮肤一样取当前页面底色（羊年底部暖米白/深酒红）。 */
    public static int fabBgTop(boolean night) {
        return bgBottom(night);
    }

    public static int fabBgBottom(boolean night) {
        return bgBottom(night);
    }

    // ---------- 2027 / 羊年背景水印 ----------

    /**
     * 页面背景水印：右下角大号「2027」+「丁未 · 羊年」+ 金圈羊形徽章。
     * 透明度压得很低，只作为底色纹样，不参与正文与卡片的对比度。
     */
    public static void drawWatermark(Canvas canvas, int width, int height, boolean night) {
        drawWatermark(canvas, width, height, night, 1f);
    }

    /** 弹窗只要年份水印时用：右下角大号「2027」，不带小字和羊形徽章。 */
    public static void drawYearOnly(Canvas canvas, int width, int height, boolean night,
            float opacity) {
        if (canvas == null || width <= 0 || height <= 0) {
            return;
        }
        float o = Math.max(0f, Math.min(1f, opacity));
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("serif", Typeface.BOLD));
        p.setTextAlign(Paint.Align.RIGHT);
        p.setTextSize(width * 0.31f);
        p.setColor(scaleAlpha(night ? 0x34D8B46C : 0x28B84A3A, o));
        canvas.drawText("2027", width * 0.94f, height * 0.82f, p);
    }

    /** 面板/弹窗用：同一套水印，opacity 控制整体淡入程度，避免盖住密集文字。 */
    public static void drawWatermark(Canvas canvas, int width, int height, boolean night,
            float opacity) {
        if (canvas == null || width <= 0 || height <= 0) {
            return;
        }
        float o = Math.max(0f, Math.min(1f, opacity));
        float x = width * 0.94f;
        float baseline = height * 0.82f;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("serif", Typeface.BOLD));
        p.setTextAlign(Paint.Align.RIGHT);
        p.setTextSize(width * 0.31f);
        p.setColor(scaleAlpha(night ? 0x34D8B46C : 0x28B84A3A, o));
        canvas.drawText("2027", x, baseline, p);

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(width * 0.047f);
        p.setColor(scaleAlpha(night ? 0x66D8B46C : 0x55A63E2E, o));
        // 矮弹窗底部空间有限，省略小字，只留 2027 与羊形徽章，避免压到「返回」等底部控件。
        if (height >= width * 1.15f) {
            canvas.drawText("丁未 · 羊年", x, baseline + width * 0.085f, p);
        }

        drawSheepMedallion(canvas, width * 0.80f, height * 0.60f, width * 0.135f, night, o);
    }

    /** 页面右上：「公历2027 / 农历丁未年」竖排日历水印（羊年主题专属）。 */
    public static void drawDateMark(Canvas canvas, int width, int height, boolean night,
            float density) {
        if (canvas == null || width <= 0 || height <= 0) {
            return;
        }
        float ts = width * 0.0266f;
        float top = height * 0.223f - 15f * Math.max(0f, density);
        float rightCenter = width * 0.94f - ts * 0.5f;
        float leftCenter = rightCenter - width * 0.0328f;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        p.setTextSize(ts);
        p.setColor(night ? 0xFFE8C59A : 0xFF473626);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        float centerOffset = -(fm.ascent + fm.descent) / 2f;

        String left = "农历丁未年";
        for (int i = 0; i < left.length(); i++) {
            float centerY = top + (i + 0.5f) * ts;
            canvas.drawText(left, i, i + 1, leftCenter, centerY + centerOffset, p);
        }
        String right = "公历";
        for (int i = 0; i < right.length(); i++) {
            float centerY = top + (i + 0.5f) * ts;
            canvas.drawText(right, i, i + 1, rightCenter, centerY + centerOffset, p);
        }
        // 年份数字顺时针旋转 90° 竖排，接在「公历」下方
        canvas.save();
        canvas.translate(rightCenter, top + 2f * ts);
        canvas.rotate(90f);
        p.setTextAlign(Paint.Align.LEFT);
        canvas.drawText("2027", 0f, centerOffset, p);
        canvas.restore();
    }

    private static int scaleAlpha(int color, float opacity) {
        int a = Math.round(((color >>> 24) & 0xFF) * opacity);
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, a)) << 24);
    }

    private static void drawSheepMedallion(Canvas canvas, float cx, float cy, float r, boolean night) {
        drawSheepMedallion(canvas, cx, cy, r, night, 1f);
    }

    private static void drawSheepMedallion(Canvas canvas, float cx, float cy, float r,
            boolean night, float opacity) {
        int ring = scaleAlpha(night ? 0x66E2BD73 : 0x66B44736, opacity);
        int wool = scaleAlpha(night ? 0x36E2BD73 : 0x30F0B14C, opacity);
        int dark = scaleAlpha(night ? 0x88E2BD73 : 0x80B44736, opacity);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, r * 0.032f));
        p.setColor(ring);
        canvas.drawCircle(cx, cy, r, p);
        p.setStrokeWidth(Math.max(1.5f, r * 0.016f));
        canvas.drawCircle(cx, cy, r * 0.86f, p);

        // 云朵形羊身：五团重合的圆形，简化成剪影；头部朝右。
        float s = r * 0.34f;
        float bx = cx - r * 0.06f;
        float by = cy + r * 0.08f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(wool);
        canvas.drawCircle(bx - s * 0.62f, by + s * 0.06f, s * 0.52f, p);
        canvas.drawCircle(bx - s * 0.15f, by - s * 0.28f, s * 0.62f, p);
        canvas.drawCircle(bx + s * 0.38f, by - s * 0.15f, s * 0.55f, p);
        canvas.drawCircle(bx - s * 0.18f, by + s * 0.32f, s * 0.52f, p);
        canvas.drawCircle(bx + s * 0.40f, by + s * 0.22f, s * 0.42f, p);

        float hx = bx + s * 0.92f;
        float hy = by + s * 0.10f;
        RectF head = new RectF(hx - s * 0.42f, hy - s * 0.32f, hx + s * 0.44f, hy + s * 0.36f);
        canvas.drawOval(head, p);
        RectF ear = new RectF(hx - s * 0.66f, hy - s * 0.52f, hx - s * 0.16f, hy - s * 0.20f);
        canvas.drawOval(ear, p);

        // 腿与羊角：线条比羊身略深，保证小尺寸下轮廓也能认出来。
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(2f, r * 0.034f));
        p.setColor(dark);
        canvas.drawLine(bx - s * 0.28f, by + s * 0.55f, bx - s * 0.28f, by + s * 0.95f, p);
        canvas.drawLine(bx + s * 0.20f, by + s * 0.55f, bx + s * 0.20f, by + s * 0.95f, p);

        Path horn = new Path();
        horn.moveTo(hx - s * 0.08f, hy - s * 0.28f);
        horn.cubicTo(hx - s * 0.78f, hy - s * 0.88f,
                hx - s * 1.02f, hy - s * 0.28f,
                hx - s * 0.34f, hy - s * 0.12f);
        canvas.drawPath(horn, p);
        Path horn2 = new Path();
        horn2.moveTo(hx + s * 0.18f, hy - s * 0.28f);
        horn2.cubicTo(hx + s * 0.62f, hy - s * 0.80f,
                hx + s * 0.92f, hy - s * 0.40f,
                hx + s * 0.48f, hy - s * 0.12f);
        canvas.drawPath(horn2, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(dark);
        canvas.drawCircle(hx + s * 0.17f, hy + s * 0.02f, Math.max(1.5f, r * 0.022f), p);
    }
}
