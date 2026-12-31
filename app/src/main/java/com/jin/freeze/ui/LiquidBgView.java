package com.jin.freeze.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * 液态背景：一层基础渐变 + 四团缓慢漂移的柔性色光。
 * 只用径向渐变画圆，不做实时模糊/截图，单帧就 5 次绘制调用，功耗很低。
 * 不可见时（弹窗关闭、页面切走）自动停止重绘，不占 CPU/GPU。
 */
public class LiquidBgView extends View {

    private static final class Blob {
        float baseX, baseY;      // 静息位置（相对宽高）
        float travelX, travelY;  // 漂移幅度
        float radius;            // 半径（相对宽度）
        float speedX, speedY;    // 角速度
        float phase;
        int color;
        int falloff;
        float alphaScale;
        RadialGradient shader;
        /** FALLOFF_SILK 专用：软件逐像素渲染的色团位图（噪声抖动，零 GPU 色阶圈线）。 */
        android.graphics.Bitmap silkBmp;
    }

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 位图绘制 + 背景渐变专用：构造时带 DITHER_FLAG，消除色阶圈线。 */
    private final Paint silkPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    /** 色团位图绘制复用的目标矩形，避免每帧 new RectF。 */
    private final android.graphics.RectF blobRect = new android.graphics.RectF();
    private Blob[] blobs;
    private final long startTime = SystemClock.uptimeMillis();

    private int width, height;
    private boolean night;
    /** 色团移动很慢，10fps 足够顺滑；比 60fps 省大约六分之五的绘制开销。 */
    private static final long FRAME_DELAY_MS = 100;
    private boolean attached;
    /** 页面是否在前台且可见（BaseActivity 的 onResume / onPause 维护）。 */
    private boolean pageActive = true;
    /** 所在窗口是否可见；被切走时窗口会变 INVISIBLE / GONE。 */
    private boolean windowVisible = true;

    public LiquidBgView(Context context) {
        super(context);
        night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        rebuildBlobs();
    }

    /**
     * 按当前流光形态 + 配色重建色团（形态切换可能改个数）。
     * 构造与换主题/换形态共用。
     */
    private void rebuildBlobs() {
        boolean classic = Skin.classic(getContext());
        // 光影家族（光影 / 冰霜 / 深海）：同一套布局与引擎，配色走 GlassPalettes 分发
        int family = Skin.glassFamily(getContext());
        boolean lg = Skin.liquidGlass(getContext());
        // 两款玻璃各带一套「软雾」布局（无硬边），不跟流光的形态走
        int shape = Skin.shape(getContext());
        // 经典：色团颜色恒等于底色（ClassicBg.blobColor），叠上去肉眼完全看不见，
        // 却要软件逐像素渲染 4 张 512² 位图（约 4MB）再每帧画 4 次空位图。
        // 直接空数组跳过整条色光链路，外观一像素都不变。
        LiquidShape.Spec[] specs = classic ? new LiquidShape.Spec[0]
                : lg ? LiquidGlassBg.specs(night)
                : family >= 0 ? GlassPalettes.specs(family, night) : LiquidShape.specs(shape);
        int theme = Skin.theme(getContext());
        int alpha = lg ? LiquidGlassBg.baseAlpha(night)
                : family >= 0 ? GlassPalettes.baseAlpha(family, night)
                : LiquidShape.baseAlpha(shape, night);
        blobs = new Blob[specs.length];
        for (int i = 0; i < specs.length; i++) {
            LiquidShape.Spec s = specs[i];
            Blob b = new Blob();
            b.baseX = s.baseX;
            b.baseY = s.baseY;
            b.travelX = s.travelX;
            b.travelY = s.travelY;
            b.radius = s.radius;
            b.speedX = s.speedX;
            b.speedY = s.speedY;
            b.phase = s.phase;
            b.falloff = s.falloff;
            b.alphaScale = s.alphaScale;
            int color = lg ? LiquidGlassBg.blobColor(night, i % 4)
                    : family >= 0 ? GlassPalettes.blobColor(family, night, i % 4)
                    : classic ? ClassicBg.blobColor(night, i % 4)
                    : LiquidThemes.blobColor(theme, night, i % 4);
            // 经典是静态雾面：色光对比度再压低一档，避免看成四团彩色光斑
            int a = Math.round((classic ? alpha * 0.55f : alpha) * s.alphaScale);
            b.color = withAlpha(color, a);
            blobs[i] = b;
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (Math.max(0, Math.min(255, alpha)) << 24);
    }

    /**
     * 软件逐像素渲染色团到位图：噪声抖动打破色阶，零 GPU shader 插值，物理上无圈线。
     * falloff 参数决定衰减曲线，与 LiquidShape.shader() 的色阶定义一致。
     */
    private static android.graphics.Bitmap renderBlobBitmap(float radiusPx, int color, int falloff) {
        final int size = Math.max(2, Math.min(512, (int) (radiusPx * 2)));
        final int half = size / 2;
        android.graphics.Bitmap bmp =
                android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
        final int baseA = (color >>> 24) & 0xFF;
        final int rgb = color & 0x00FFFFFF;
        final java.util.Random rng = new java.util.Random(42);
        final float r = half;
        int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            float dy = y - r;
            for (int x = 0; x < size; x++) {
                float dx = x - r;
                float dist = (float) Math.sqrt(dx * dx + dy * dy) / r;
                if (dist >= 1f) { pixels[y * size + x] = 0; continue; }
                float scale = LiquidShape.falloffAlphaScale(falloff, dist);
                // 大色团的位图边缘若还带 ±1.5 抖动噪声，透过半透明面板会显出一条
                // 「噪声纹理带 + 硬直边界」（快面板展开后那条横线的来源）：
                // 噪声在最后 25% 半径内渐隐到 0，alpha 也在最后 2% 内归零，边界就再也看不见了
                float tail = 1f - dist;
                float noiseWin = Math.min(1f, tail / 0.25f);
                float noise = (rng.nextFloat() - 0.5f) * 3f * noiseWin;
                int a = Math.max(0, Math.min(255, (int) (baseA * scale + noise)));
                a = Math.max(0, Math.min(255, Math.round(a * Math.min(1f, tail / 0.02f))));
                pixels[y * size + x] = (a << 24) | rgb;
            }
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size);
        return bmp;
    }

    /** 按色团半径/衰减档重建渐变（换色/换形态/尺寸变化后必调）。 */
    private void rebuildShaders() {
        if (width <= 0 || blobs == null) {
            return;
        }
        int top = baseTopColor();
        int bottom = baseBottomColor();
        bgPaint.setShader(new LinearGradient(0, 0, w(0.42f), height,
                top, bottom, Shader.TileMode.CLAMP));
        for (Blob b : blobs) {
            // 所有色团统一位图渲染，彻底消除 GPU shader 色阶圈线
            if (b.silkBmp != null) b.silkBmp.recycle();
            b.silkBmp = renderBlobBitmap(b.radius * width, b.color, b.falloff);
            b.shader = null;
        }
    }

    /** 页面底渐变的顶色（按当前皮肤分发）。 */
    public int baseTopColor() {
        int family = Skin.glassFamily(getContext());
        return Skin.liquidGlass(getContext()) ? LiquidGlassBg.bgTop(night)
                : family >= 0 ? GlassPalettes.bgTop(family, night)
                : Skin.classic(getContext()) ? ClassicBg.bgTop(night)
                : LiquidThemes.bgTop(Skin.theme(getContext()), night);
    }

    /** 页面底渐变的底色（按当前皮肤分发）。 */
    public int baseBottomColor() {
        int family = Skin.glassFamily(getContext());
        return Skin.liquidGlass(getContext()) ? LiquidGlassBg.bgBottom(night)
                : family >= 0 ? GlassPalettes.bgBottom(family, night)
                : Skin.classic(getContext()) ? ClassicBg.bgBottom(night)
                : LiquidThemes.bgBottom(Skin.theme(getContext()), night);
    }

    /**
     * 页面底渐变在本视图内某点的取值比例（0 = 顶色，1 = 底色）。
     * 渐变轴与 {@link #rebuildShaders()} 一致：从左上角 (0,0) 指向 (0.42 × 宽, 高)。
     * 弹窗卡片想和身后页面「逐点同色」时，用它按卡片位置取样渐变的两端颜色。
     */
    public float gradientFraction(float x, float y) {
        if (width <= 0 || height <= 0) {
            return 0f;
        }
        float dx = w(0.42f);
        float dy = height;
        return (dx * x + dy * y) / (dx * dx + dy * dy);
    }

    /**
     * 换色光风格 / 流光形态时原地刷新：只换颜色与布局，不动漂移时间轴，
     * 这样页面背景立刻跟着设置变，不用重进 App。
     */
    public void applyTheme() {
        rebuildBlobs();
        rebuildShaders();
        invalidate();
    }

    private float w(float ratio) {
        return width * ratio;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        width = w;
        height = h;
        rebuildShaders();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (width == 0 || height == 0 || blobs == null) {
            return;
        }
        boolean classic = Skin.classic(getContext());
        if (Skin.liquidGlass(getContext())) {
            // 光晕：背景是强模糊壁纸，玻璃半透浮在上面；静态一帧，不跑 10fps
            LiquidGlassBackdrop.draw(getContext(), canvas, width, height, night);
            return;
        }
        silkPaint.setShader(bgPaint.getShader());
        canvas.drawRect(0, 0, width, height, silkPaint);
        silkPaint.setShader(null); // 画完背景清掉 shader，避免影响后续 drawBitmap
        // 经典皮肤完全静止：时间轴锁死为 0，色团停在静息位置，只画这一帧
        float seconds = classic ? 0f : (SystemClock.uptimeMillis() - startTime) / 1000f;
        for (Blob b : blobs) {
            float x = width * (b.baseX
                    + b.travelX * (float) Math.sin(seconds * b.speedX * 1000f + b.phase));
            float y = height * (b.baseY
                    + b.travelY * (float) Math.cos(seconds * b.speedY * 1000f + b.phase * 1.3f));
            if (b.silkBmp != null) {
                // 位图绘制：双线性放大 + 抖动 Paint，零 GPU 色阶
                float rr = b.radius * width;
                blobRect.set(x - rr, y - rr, x + rr, y + rr);
                canvas.drawBitmap(b.silkBmp, null, blobRect, silkPaint);
            } else {
                if (b.shader == null) {
                    b.shader = LiquidShape.shader(b.radius * width, b.color, b.falloff);
                }
                blobPaint.setShader(b.shader);
                canvas.save();
                canvas.translate(x, y);
                canvas.drawCircle(0, 0, Math.max(1f, b.radius * width), blobPaint);
                canvas.restore();
            }
        }
        // 10fps 慢速漂移：肉眼几乎看不出跳帧，绘制开销远低于 60fps。
        // 羊年皮肤：在柔光层之上叠低透明度 2027 / 羊形徽章，正文和卡片仍由上层控件遮盖。
        if (Skin.get(getContext()) == Skin.GOAT) {
            GoatBg.drawWatermark(canvas, width, height, night);
            // 日期水印暂先隐藏，保留 GoatBg.drawDateMark 以便后续恢复
            // GoatBg.drawDateMark(canvas, width, height, night,
            //         getResources().getDisplayMetrics().density);
        }
        // 经典静态底、深色光影无色团、省电档、页面退后台 / 被盖住、息屏，任一命中就停表
        if (clockRunning(classic)) {
            postInvalidateDelayed(FRAME_DELAY_MS);
        }
    }

    /**
     * 还要不要继续按 10fps 重绘。任一条件不满足就停表、不再 post 下一帧：
     * 默认/经典静态底、深色光影没有色团、View 未挂载、窗口不可见、页面被盖住或退后台、
     * 屏幕熄灭、用户选了省电档。
     */
    private boolean clockRunning(boolean classic) {
        return !classic && blobs.length > 0 && attached && windowVisible && pageActive
                && LiquidClock.screenOn() && !Skin.lowPower(getContext());
    }

    /** 页面级前后台：BaseActivity 在 onResume / onPause 里调；回前台主动重画一帧把表重新起步。 */
    public void setPageActive(boolean active) {
        if (pageActive == active) {
            return;
        }
        pageActive = active;
        if (active) {
            invalidate();
        }
    }

    /** 亮灭屏翻转：亮屏时重画一帧重启 10fps；息屏什么都不用做（下一次 onDraw 自然不再 post）。 */
    public void onClockChanged() {
        if (LiquidClock.screenOn() && pageActive && windowVisible && attached) {
            invalidate();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        boolean v = visibility == VISIBLE;
        if (windowVisible != v) {
            windowVisible = v;
            if (v) {
                invalidate();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        LiquidClock.register(this);
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        LiquidClock.unregister(this);
        super.onDetachedFromWindow();
    }

    /** 按透明度百分比取一层玻璃底（给弹窗内容面板用）。 */
    public static int glassColor(Context c, boolean night, int pct) {
        int base = night ? Color.BLACK : Color.WHITE;
        int a = Math.round(255 * Math.max(0, Math.min(100, pct)) / 100f);
        return Color.argb(a, Color.red(base), Color.green(base), Color.blue(base));
    }
}