package com.jin.freeze.core;

import android.content.Context;

/**
 * 锁屏：与 Hail 的 {@code HShell.lockScreen} 同一条路子 —— 走特权通道注入电源键，
 * 不申请设备管理器（DeviceAdmin 要用户单独去系统里勾一遍，快捷方式点了却先弹授权页就不是静默了）。
 *
 * <p>用 KEYCODE_SLEEP（223）而不是 KEYCODE_POWER：POWER 是开关键，连点两下会把屏幕又点亮，
 * 自动化场景下等于「锁了又开」；SLEEP 只熄屏，幂等。
 */
public final class LockScreen {

    /** 熄屏并上锁。返回是否真的送到系统（没 root / Shizuku 时返回 false，调用方据此提示）。 */
    public static boolean lock(Context c) {
        PrivShell.Result r = PrivShell.exec("input keyevent 223", 4);
        return r != null && r.code == 0 && !r.timeout;
    }

    private LockScreen() {
    }
}