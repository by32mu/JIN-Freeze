package com.jin.freeze.core;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/**
 * 免解中继（2.10.64-zhongji 隔离实验功能）配置。
 *
 * <p>中继 Activity 在 Manifest 里默认 enabled=false，只有这里打开开关后才向系统
 * 暴露「打开方式 / 分享」入口；关闭后立即回收，不留常驻组件。
 *
 * <p>支付宝桥接别名默认停用，仅在免解中继开启且支付宝冻结时启用，用于接住购物 App
 * 直接发出的隐式 alipays:// 启动；支付宝正常可用时立即关闭，避免系统多出选择项。
 */
public final class RelayConfig {

    private static final String PREFS = "freeze_list";
    private static final String KEY_ENABLED = "relay_enabled";
    public static final String COMPONENT = "com.jin.freeze.ui.RelayActivity";
    public static final String ALIPAY_BRIDGE_COMPONENT = "com.jin.freeze.ui.RelayAlipayBridge";
    private static final String ALIPAY_PKG = "com.eg.android.AlipayGphone";

    private RelayConfig() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
        sync(c);
    }

    /** 应用启动 / 名单变化 / 解冻后按偏好和支付宝实际状态同步组件。 */
    public static void sync(Context c) {
        boolean on = isEnabled(c);
        applyComponent(c, on);
        applyComponent(c, on && shouldBridgeAlipay(c), ALIPAY_BRIDGE_COMPONENT);
    }

    public static void syncAsync(Context c) {
        Context app = c.getApplicationContext();
        com.jin.freeze.JinApp.IO.execute(() -> sync(app));
    }

    private static boolean shouldBridgeAlipay(Context c) {
        try {
            if (!FreezeListStore.keys(c).contains(ALIPAY_PKG)) {
                return false;
            }
            if (!LaunchTarget.enabled(c, ALIPAY_PKG)) {
                return true;
            }
            return SuspendSupport.cached(c).contains(ALIPAY_PKG);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void applyComponent(Context c, boolean on) {
        applyComponent(c, on, COMPONENT);
    }

    /**
     * 通知 RootFlash / Shizuku 常驻进程：某个目标刚被隐式中继解冻并转发，
     * 交给它按「回冻延时」托管；目标退到后台后再自动回冻。
     */
    public static void notifyRelayThawed(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String safe = pkg.replaceAll("[^A-Za-z0-9._@-]", "");
        if (safe.isEmpty()) {
            return;
        }
        // root 模式两条路径都能写；Shizuku 模式只能写 /data/local/tmp，写失败静默忽略。
        PrivShell.exec("mkdir -p /data/system/jin_fast /data/local/tmp/jin_lite 2>/dev/null; "
                + "(echo " + safe + " > /data/system/jin_fast/relay_req) 2>/dev/null; "
                + "(echo " + safe + " > /data/local/tmp/jin_lite/relay_req) 2>/dev/null", 5);
    }

    private static void applyComponent(Context c, boolean on, String component) {
        try {
            ComponentName cn = new ComponentName(c.getApplicationContext(), component);
            c.getPackageManager().setComponentEnabledSetting(cn,
                    on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Throwable ignored) {
        }
    }
}