package com.jin.freeze.core;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

/**
 * 隐私模式：进入凚之前先过一遍系统锁屏验证（指纹 / 图案 / PIN / 密码）。
 *
 * <p>用的是系统自己的验证界面（{@link KeyguardManager#createConfirmDeviceCredentialIntent}），
 * 不申请任何权限，也不自绘密码键盘 —— 自绘要自己处理四种验证方式、错误冷却和 PUK，
 * 工作量翻几倍而且安全性不如系统。
 *
 * <p>验证时机是两层的：
 * <ul>
 *   <li>从桌面图标 / 磁贴 / 快捷方式打开：{@code LaunchActivity} 里必判一次；</li>
 *   <li>从最近任务切回：{@link com.jin.freeze.JinApp} 统计前台，超时才补一次验证。</li>
 * </ul>
 * 「超时」由设置里的滑块控制（0 = 每次回来都验，300 = 5 分钟，默认 300）。
 *
 * <p><b>这是界面门禁，不是数据加密</b>：开关就存在 shared_prefs 里，root 下一条命令能改掉。
 * 它防的是「手机借给别人、孩子拿去玩、同事顺手翻」，不防技术手段。
 */
public final class PrivacyGate {

    private static final String PREFS = "freeze_list";
    /** 隐私模式总开关。 */
    public static final String KEY_ENABLED = "privacy_mode";
    /** 重新验证间隔（秒），0 表示每次都验。 */
    public static final String KEY_TIMEOUT_SEC = "privacy_timeout_sec";
    /** 上次验证通过的时间戳（毫秒）。 */
    private static final String KEY_LAST_VERIFIED = "privacy_last_verified";

    /** 默认 5 分钟。 */
    public static final int DEFAULT_TIMEOUT_SEC = 300;
    /** 滑块上限（与用户口径一致：立即 ~ 300 秒）。 */
    public static final int MAX_TIMEOUT_SEC = 300;
    /** 滑块步进：15 秒一档，0 单独表示「立即」。 */
    public static final int STEP_SEC = 15;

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
            // 刚打开时不要立刻把当前这次会话算成「已验证」，
            // 否则用户从设置页退出去再进来，超时内不会验证，像是没生效
            prefs(c).edit().remove(KEY_LAST_VERIFIED).apply();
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

    /** 现在需不需要验证。 */
    public static boolean needVerify(Context c) {
        if (!enabled(c)) {
            return false;
        }
        int timeout = timeoutSec(c);
        if (timeout <= 0) {
            return true;
        }
        long last = prefs(c).getLong(KEY_LAST_VERIFIED, 0);
        return System.currentTimeMillis() - last >= timeout * 1000L;
    }

    /** 验证通过：记下时间，超时窗口从这里重新算。 */
    public static void markVerified(Context c) {
        prefs(c).edit().putLong(KEY_LAST_VERIFIED, System.currentTimeMillis()).apply();
    }

    /**
     * 刚刚验证完（默认 3 秒内）。入口页验证通过后要接着 startActivity 目标页，
     * 这中间会有一瞬间「全部页面都停了」，不做防抖会被前台回调误判成「从后台切回」再弹一次。
     */
    public static boolean justVerified(Context c) {
        long last = prefs(c).getLong(KEY_LAST_VERIFIED, 0);
        return last > 0 && System.currentTimeMillis() - last < 3000;
    }

    /**
     * 弹系统验证界面。
     *
     * @return false 表示这台机器给不出验证界面（没设锁屏、或被 ROM 限制），调用方应当**不放行**。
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

    /** 档位文案：立即 / 15 秒 / 1 分钟 / 1 分 15 秒 / 5 分钟。 */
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
