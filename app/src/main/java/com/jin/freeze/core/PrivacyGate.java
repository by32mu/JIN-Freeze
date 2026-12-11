package com.jin.freeze.core;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * 隐私模式：照冰箱 com.catchingnow.icebox 的 {@code f0.m0} 重写（2026-12-11）。
 *
 * <p>冰箱的做法（与原来用系统验证页 + SharedPreferences 时间戳的旧实现不同）：
 * <ul>
 *   <li>开关存 shared_prefs（凚里是 {@code privacy_mode}）；</li>
 *   <li>「上次记时」是<strong>内存变量</strong>{@link #lastMark}，进程活着期间有效：
 *       验证成功记一次、页面 onPause 记一次；</li>
 *   <li>需不需要验证 = 开关开 <b>且</b> 距上次记时超过宽限时间（默认 10 秒）。</li>
 * </ul>
 * 这 10 秒就是「宽限期」：退到后台 10 秒内回来不锁，超过才重新验证。计时点放在
 * onPause（离开页面）而不是进程退后台，与冰箱 {@code L.n.onPause -> m0.k()} 完全一致。
 *
 * <p>认证器组合 / PromptInfo / 锁罩都在 {@link AppLock}，本类只管开关、计时与判定。
 *
 * <p><b>这是界面门禁，不是数据加密</b>：开关在 shared_prefs 里，root 下一条命令能改掉。
 * 它防的是「手机借给别人、孩子拿去玩、同事顺手翻」，不防技术手段。
 */
public final class PrivacyGate {

    private static final String PREFS = "freeze_list";
    /** 隐私模式总开关。 */
    public static final String KEY_ENABLED = "privacy_mode";
    /** 重新验证间隔（秒），保留设置页滑块用；默认 10 秒，与冰箱的 10 秒宽限一致。 */
    public static final String KEY_TIMEOUT_SEC = "privacy_timeout_sec";

    /** 默认 10 秒（冰箱硬编码 10000ms）。 */
    public static final int DEFAULT_TIMEOUT_SEC = 10;
    /** 滑块上限（立即 ~ 300 秒）。 */
    public static final int MAX_TIMEOUT_SEC = 300;
    /** 滑块步进：10 秒一档，0 单独表示「立即」。 */
    public static final int STEP_SEC = 10;

    /**
     * 上次「记时」（毫秒，内存变量；冰箱的 mLastUnlockTime）。
     * 写点：认证成功（{@link #markVerified}）与页面 onPause（{@link #mark}）。
     */
    private static long lastMark = 0L;

    private PrivacyGate() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 设备是否设了锁屏（指纹 / 图案 / PIN / 密码任一）。没设的话隐私模式没有意义。 */
    public static boolean deviceSecure(Context c) {
        try {
            KeyguardManager km =
                    (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
            return km != null && km.isDeviceSecure();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 隐私模式是否真正生效（开关打开 **且** 设备有锁屏）。 */
    public static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false) && deviceSecure(c);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
        if (on) {
            // 刚打开时清掉计时：下一次进入必定要验证（冰箱开开关时 mLastUnlockTime 也是 0）
            lastMark = 0L;
        }
    }

    public static int timeoutSec(Context c) {
        int v = prefs(c).getInt(KEY_TIMEOUT_SEC, DEFAULT_TIMEOUT_SEC);
        if (v < 0) {
            v = 0;
        }
        return Math.min(v, MAX_TIMEOUT_SEC);
    }

    public static void setTimeoutSec(Context c, int sec) {
        int v = Math.max(0, Math.min(sec, MAX_TIMEOUT_SEC));
        prefs(c).edit().putInt(KEY_TIMEOUT_SEC, v).apply();
    }

    /** 记一次时：等价于冰箱 {@code m0.k()}（onPause）与 {@code m0.i()}（认证成功）。 */
    public static void mark() {
        lastMark = System.currentTimeMillis();
    }

    /** 兼容旧调用点：语义与 {@link #mark()} 相同。 */
    public static void markVerified(Context c) {
        mark();
    }

    /**
     * 现在需不需要验证 = 开关开 且 距上次记时超过宽限时间（冰箱 {@code m0.g()}）。
     * 进程刚起来 {@code lastMark=0}，必然超过宽限，所以冷启动第一次进来一定锁。
     */
    public static boolean needVerify(Context c) {
        if (!enabled(c)) {
            return false;
        }
        return System.currentTimeMillis() - lastMark > timeoutSec(c) * 1000L;
    }

    /** 刚刚验证完（3 秒内）。保留给可能的相关调用点。 */
    public static boolean justVerified(Context c) {
        return lastMark > 0 && System.currentTimeMillis() - lastMark < 3000;
    }

    /**
     * 弹系统验证界面（旧版实现残留，现已改走应用内 BiometricPrompt，正常不会被调用）。
     *
     * @return false 表示这台机器给不出验证界面，调用方应当**不放行**。
     */
    public static boolean request(Activity a, int requestCode) {
        try {
            KeyguardManager km =
                    (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null) {
                return false;
            }
            Intent it = km.createConfirmDeviceCredentialIntent("已在凚开启隐私模式", "验证身份后才能进入");
            if (it == null) {
                return false;
            }
            a.startActivityForResult(it, requestCode);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 滑块档位 → 秒数（0 档 = 立即）。 */
    public static int progressToSec(int progress) {
        return Math.max(0, Math.min(progress, MAX_TIMEOUT_SEC / STEP_SEC)) * STEP_SEC;
    }

    /** 秒数 → 滑块档位。 */
    public static int secToProgress(int sec) {
        return Math.round(Math.max(0, Math.min(sec, MAX_TIMEOUT_SEC)) / (float) STEP_SEC);
    }

    /** 档位文案：立即 / 30 秒 / 1 分钟 / 5 分钟。 */
    public static String timeoutLabel(int sec) {
        if (sec <= 0) {
            return "立即";
        }
        if (sec < 60) {
            return sec + " 秒";
        }
        int m = sec / 60;
        int s = sec % 60;
        return s == 0 ? m + " 分钟" : m + " 分 " + s + " 秒";
    }
}
