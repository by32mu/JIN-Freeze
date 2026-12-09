package com.jin.freeze.core;

import android.content.Context;
import android.os.BatteryManager;
import android.os.SystemClock;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 冻结保护：冻结动作发生前同步判断一次，不做常驻监听、不轮询、不补冻。
 *
 * - 充电时不冻结：充电中任何冻结入口都不执行。
 * - 有通知不冻结：有活跃通知的应用跳过本次冻结（通知划掉后也不补冻）。
 *
 * 普通模式原先的「42 个系统关键应用永不冻结」名单已取消（2026-12-09 用户要求）：
 * 两种模式的冻结口径完全一致，系统应用可以正常加入列表、冻结、参与冻结/暂停互转。
 *
 * 通知必须借 root / Shizuku 通道查（普通 App 进程与 Dhizuku 都查不到其它应用的通知）；
 * 查询结果缓存 2 秒，一次批量冻结只起一次 shell，避免逐包 dumpsys 慢到卡顿。
 * 任何查询失败都按「没有通知」放行，避免保护失效导致应用永远冻不住。
 */
public final class FreezeProtect {

    /** 充电中所有冻结都不执行。 */
    public static final String KEY_CHARGING = "freeze_protect_charging";
    /** 有通知的应用跳过本次冻结。 */
    public static final String KEY_NOTIFY = "freeze_protect_notify";
    /** 功能模式偏好键，与凚列表（freeze_list）里的 geek_mode 同一份 prefs。 */
    public static final String KEY_GEEK_MODE = "geek_mode";

    private static final long NOTIFY_CACHE_MS = 2000L;
    private static volatile long notifyAt;
    private static volatile Set<String> notifyPkgs = Collections.emptySet();

    private FreezeProtect() {
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(SwipeFreeze.PREFS, Context.MODE_PRIVATE);
    }

    public static boolean chargingEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_CHARGING, false);
    }

    public static void setChargingEnabled(Context c, boolean on) {
        if (c != null) {
            prefs(c).edit().putBoolean(KEY_CHARGING, on).apply();
        }
    }

    public static boolean notifyEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_NOTIFY, false);
    }

    public static void setNotifyEnabled(Context c, boolean on) {
        if (c != null) {
            prefs(c).edit().putBoolean(KEY_NOTIFY, on).apply();
        }
    }

    /** 当前是否正在充电（电池服务，毫秒级）。 */
    public static boolean isCharging(Context c) {
        if (c == null) {
            return false;
        }
        try {
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            return bm != null && bm.isCharging();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 当前进程能否查其它应用的通知：
     * root / Shizuku 通道可以；Dhizuku 只有 DPM 权限，查不到。
     */
    public static boolean canQueryNotifications(Context c) {
        if (c == null || AuthMode.DHIZUKU.equals(AuthMode.get(c))) {
            return false;
        }
        PrivShell.Mode m = PrivShell.peek();
        return m == PrivShell.Mode.ROOT || m == PrivShell.Mode.SHIZUKU;
    }

    /** 功能模式：true = 极客（全部功能不限制），false = 普通（精简部分功能）。 */
    public static boolean geekMode(Context c) {
        return c == null || prefs(c).getBoolean(KEY_GEEK_MODE, true);
    }

    /**
     * 本次冻结是否该跳过：返回 null = 放行，否则返回原因（{@link #REASON_CHARGING} /
     * {@link #REASON_NOTIFY}）。必须在 IO 线程调用（可能要起一次 shell 查通知）。
     */
    public static String skipReason(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) {
            return null;
        }
        if (chargingEnabled(c) && isCharging(c)) {
            return REASON_CHARGING;
        }
        if (notifyEnabled(c) && activeNotificationPkgs(c).contains(packageOf(key))) {
            return REASON_NOTIFY;
        }
        return null;
    }

    public static final String REASON_CHARGING = "charging";
    public static final String REASON_NOTIFY = "notification";

    /** 跳过原因给用户看的中文。 */
    public static String reasonText(String reason) {
        if (REASON_CHARGING.equals(reason)) {
            return "充电中";
        }
        if (REASON_NOTIFY.equals(reason)) {
            return "有通知";
        }
        return "";
    }

    /** 当前有活跃通知的包名集合；查不到返回空集合（放行）。 */
    public static Set<String> activeNotificationPkgs(Context c) {
        long now = SystemClock.elapsedRealtime();
        if (now - notifyAt < NOTIFY_CACHE_MS) {
            return notifyPkgs;
        }
        Set<String> out = new HashSet<>();
        if (canQueryNotifications(c)) {
            PrivShell.Result r = PrivShell.exec(
                    "dumpsys notification --noredact 2>/dev/null | grep -o 'pkg=[^ ]*'", 10);
            if (r != null && r.out != null && r.code == 0) {
                for (String line : r.out.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("pkg=") && t.length() > 4) {
                        out.add(t.substring(4).trim());
                    }
                }
            }
        }
        notifyPkgs = out;
        notifyAt = now;
        return out;
    }

    /** 实例键（pkg 或 pkg@用户）取纯包名。 */
    public static String packageOf(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }
}
