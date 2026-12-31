package com.jin.freeze.ui.donghua;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import com.jin.freeze.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 2.10.63-donghua：IceBox 3.30.14 M 的“飘雪背景”纯 View 移植。
 *
 * <p>原实现（反编译源码，见 donghua_port/reference）：
 * <ul>
 *   <li>view_stub_snowflake.xml：snowflakeCount=2，snowflakeAlpha=0.15，alpha=0（进场前透明）</li>
 *   <li>SnowflakeBackgroundKt：20s 一圈、LinearEasing、Restart 无限循环；每片雪花
 *       见 {@link #drawFlake} 的公式（与原 Kotlin 逐行对应）</li>
 *   <li>L.m.N0 / Q0：onCreate 后延迟 800ms 才 inflate，然后 view.animate().alpha(1f).start()</li>
 * </ul>
 *
 * <p>没有引 Compose（凚不依赖 Compose），只用 Canvas + Bitmap 缓存实现同样轨迹和节奏。
 * 整个类只在 {@link DonghuaConfig#ENABLED} 时被布局加载，关掉开关即可完全退出。
 */
public class DonghuaSnowflakeView extends View {

    /** 与 IceBox SnowflakeData 一一对应（字段名沿用其 getter/构造顺序）。 */
    private static final class Flake {
        float initialX;      // (i % 3) * 0.5 + rand * 0.2
        float initialY;      // rand * 0.9
        float sizeDp;        // (rand * 2.5 + 1) * 60
        @SuppressWarnings("unused")
        float speedY;        // 0.02 + rand * 0.02（当前 IceBox 公式未参与计算，保留原字段）
        float amplitudeX;    // 0.25 + rand * 0.15
        float phaseX;        // PI * rand * 2
        float rotationSpeed; // rand + 0.5
        float startOffset;   // rand
        Bitmap bitmap;
    }

    private final List<Flake> flakes = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final float flakeOpacity;
    private ValueAnimator animator;
    private float progress;
    private boolean revealed;
    private boolean revealScheduled;
    private boolean autoStart;

    private final Runnable revealRunnable = new Runnable() {
        @Override
        public void run() {
            revealScheduled = false;
            if (revealed) {
                return;
            }
            revealed = true;
            if (!isAttachedToWindow()) {
                return;
            }
            startRevealNow();
        }
    };

    public DonghuaSnowflakeView(Context context) {
        this(context, null);
    }

    public DonghuaSnowflakeView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DonghuaSnowflakeView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setWillNotDraw(false);
        flakeOpacity = DonghuaConfig.SNOWFLAKE_ALPHA;
        buildFlakes(DonghuaConfig.SNOWFLAKE_COUNT);
    }

    /** 2.10.63-donghua 欢迎 Splash 用：自定义片数与每片不透明度（冰箱 Splash 是 6 片 / 0.4）。 */
    public DonghuaSnowflakeView(Context context, int count, float opacity) {
        super(context);
        setWillNotDraw(false);
        flakeOpacity = opacity;
        buildFlakes(count);
    }

    /** 挂上窗口就开始飘（Splash 背景用），不等 800ms 也不从透明淡入。 */
    public void setAutoStart(boolean autoStart) {
        this.autoStart = autoStart;
        if (autoStart && isAttachedToWindow()) {
            startImmediately();
        }
    }

    private void startImmediately() {
        if (revealed) {
            return;
        }
        revealed = true;
        ensureBitmaps();
        setVisibility(VISIBLE);
        setAlpha(1f);
        ensureAnimator();
        if (animator != null && !animator.isStarted()) {
            animator.start();
        } else if (animator != null && animator.isPaused()) {
            animator.resume();
        }
        invalidate();
    }

    /** 对应 SnowflakeBackgroundKt.d(count)：随机数的调用顺序与 IceBox 完全一致。 */
    private void buildFlakes(int count) {
        flakes.clear();
        Random random = new Random();
        for (int i = 0; i < count; i++) {
            Flake f = new Flake();
            f.initialX = (i % 3) * 0.5f + random.nextFloat() * 0.2f;
            f.initialY = random.nextFloat() * 0.9f;
            f.sizeDp = (random.nextFloat() * 2.5f + 1.0f) * 60.0f;
            f.speedY = 0.02f + random.nextFloat() * 0.02f;
            f.amplitudeX = 0.25f + random.nextFloat() * 0.15f;
            f.phaseX = 3.1415927f * random.nextFloat() * 2.0f;
            f.rotationSpeed = random.nextFloat() + 0.5f;
            f.startOffset = random.nextFloat();
            flakes.add(f);
        }
    }

    /**
     * 对应 IceBox L.m.N0 的 800ms 延迟 + Q0 的 inflate 后淡入：
     * 延迟到点后显示视图、启动 20s 循环、alpha 0 → 1（不指定时长/插值器，与
     * view.animate().alpha(1f).start() 的默认行为一致）。
     */
    public void scheduleReveal(long delayMs) {
        if (revealed || revealScheduled) {
            return;
        }
        revealScheduled = true;
        removeCallbacks(revealRunnable);
        postDelayed(revealRunnable, delayMs);
    }

    private void startRevealNow() {
        ensureBitmaps();
        setVisibility(VISIBLE);
        setAlpha(0f);
        ensureAnimator();
        if (animator != null && !animator.isStarted()) {
            animator.start();
        } else if (animator != null && animator.isPaused()) {
            animator.resume();
        }
        animate().cancel();
        animate().alpha(1f).start();
        invalidate();
    }

    private void ensureAnimator() {
        if (animator != null) {
            return;
        }
        // IceBox: 20000ms, LinearEasing, RepeatMode.Restart
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(DonghuaConfig.SNOWFLAKE_CYCLE_MS);
        a.setInterpolator(new LinearInterpolator());
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.setRepeatMode(ValueAnimator.RESTART);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                progress = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator = a;
    }

    private void ensureBitmaps() {
        float density = getResources().getDisplayMetrics().density;
        Drawable drawable = null;
        for (Flake f : flakes) {
            if (f.bitmap != null) {
                continue;
            }
            try {
                if (drawable == null) {
                    // 2026-12-17：用透明底凚雪花 logo（裁掉自适应图标透明安全区的独立 vector），
                    // 不再用带深蓝圆角底板的 ic_launcher，也不在 VectorDrawable 上做负 bounds 裁切。
                    drawable = getResources().getDrawable(R.drawable.ic_donghua_logo,
                            getContext().getTheme());
                }
                int size = Math.max(1, Math.round(f.sizeDp * density));
                // 防御：极端 density / 内存受限时限制单张位图边长，避免 createBitmap 抛异常闪退
                size = Math.min(size, 1024);
                Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                drawable.setBounds(0, 0, size, size);
                drawable.draw(c);
                f.bitmap = bmp;
            } catch (Throwable ignored) {
                // 绘制飘落物失败绝不能影响主流程（闪退），最多不显示该片雪花
            }
        }
    }

    /** 后台省电：暂停轨迹推进，回到前台原地续上（不重置相位）。 */
    public void pauseAnimation() {
        if (animator != null && animator.isStarted() && !animator.isPaused()) {
            animator.pause();
        }
    }

    public void resumeAnimation() {
        if (animator != null && animator.isPaused()) {
            animator.resume();
        }
    }

    /** 页面销毁/彻底退出时调用，清掉定时器和动画。 */
    public void release() {
        removeCallbacks(revealRunnable);
        revealScheduled = false;
        if (animator != null) {
            animator.removeAllUpdateListeners();
            animator.cancel();
            animator = null;
        }
        animate().cancel();
        for (Flake f : flakes) {
            if (f.bitmap != null) {
                f.bitmap.recycle();
                f.bitmap = null;
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(revealRunnable);
        if (animator != null && animator.isStarted() && !animator.isPaused()) {
            animator.pause();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (autoStart && !revealed) {
            startImmediately();
        } else if (revealed && animator != null && animator.isPaused()) {
            animator.resume();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (flakes.isEmpty()) {
            return;
        }
        ensureBitmaps();
        for (Flake f : flakes) {
            if (f.bitmap == null) {
                continue;
            }
            try {
                drawFlake(canvas, f);
            } catch (Throwable ignored) {
                // 不让飘落物绘制异常拖垮宿主 Activity
            }
        }
    }

    /** 对应 SnowflakeBackgroundKt.c() + b() + Image 的 graphicsLayer。 */
    private void drawFlake(Canvas canvas, Flake f) {
        // val t = (progress + startOffset) % 1f
        float t = (progress + f.startOffset) % 1.0f;
        // val c2 = (initialY + t) % 3f（Kotlin 取模可能为负，这里补正）
        float c2 = (f.initialY + t) % 3.0f;
        if (c2 < 0f) {
            c2 += 3.0f;
        }
        // x = initialX + sin(c2 * 3 + phaseX) * amplitudeX
        float x = f.initialX + (float) Math.sin(c2 * 3.0f + f.phaseX) * f.amplitudeX;
        // y = c2 - 1
        float y = c2 - 1.0f;
        // rotationZ = t * 360 * rotationSpeed
        float rotation = t * 360.0f * f.rotationSpeed;
        // alpha = b(t) * snowflakeAlpha
        float fade = cycleAlpha(t);
        int alpha = Math.round(fade * flakeOpacity * 255f);
        if (alpha <= 0) {
            return;
        }
        paint.setAlpha(Math.max(0, Math.min(255, alpha)));

        Bitmap bmp = f.bitmap;
        float size = bmp.getWidth();
        // translationX = x * 1000 - size/2, translationY = y * 1000 - size/2
        float left = x * 1000.0f - size / 2.0f;
        float top = y * 1000.0f - size / 2.0f;
        canvas.save();
        canvas.translate(left, top);
        canvas.rotate(rotation, size / 2.0f, size / 2.0f);
        canvas.drawBitmap(bmp, 0f, 0f, paint);
        canvas.restore();
    }

    /** 对应 SnowflakeBackgroundKt.b(t)：0~0.2 平方淡入，0.8~1 线性淡出，中段全亮。 */
    private static float cycleAlpha(float t) {
        if (t < 0.2f) {
            float v = t / 0.2f;
            return clamp01(v * v);
        }
        if (t > 0.8f) {
            return clamp01(1.0f - ((t - 0.8f) / 0.19999999f));
        }
        return 1.0f;
    }

    private static float clamp01(float v) {
        if (v < 0f) {
            return 0f;
        }
        if (v > 1f) {
            return 1f;
        }
        return v;
    }
}