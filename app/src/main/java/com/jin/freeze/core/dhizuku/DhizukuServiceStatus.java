package com.jin.freeze.core.dhizuku;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.os.Build;
import android.util.Log;

import com.rosan.dhizuku.api.Dhizuku;

/** Dhizuku 服务连接、授权校验与委托 scope 预热组件。 */
final class DhizukuServiceStatus {

    private static final String PKG = DhizukuGate.PKG;
    private static final String TAG = "JinPm";

    private static Context appCtx;
    /** 进程内缓存：一次验证通过后不再每次暂停/解冻都重跑 init + 权限 + 委托 scope 查询（Hail 同款做法）。 */
    private static volatile boolean readyCache;
    /** 曾经通过 Dhizuku.init() 连上过 provider（兼容沿用官方协议的第三方包名）。 */
    private static volatile boolean providerSeen;
    private static volatile DevicePolicyManager dpmCache;
    private static final Object DPM_LOCK = new Object();
    private static final Object SCOPE_LOCK = new Object();

    private DhizukuServiceStatus() {
    }

    static Context app() {
        return appCtx;
    }

    static void setReadyCache(boolean v) {
        readyCache = v;
    }

    static void markProviderSeen() {
        providerSeen = true;
    }

    static void remember(Context c) {
        if (c != null && appCtx == null) {
            appCtx = c.getApplicationContext();
        }
    }

    static void invalidateReady() {
        readyCache = false;
        synchronized (DPM_LOCK) {
            dpmCache = null;
        }
    }

    static DevicePolicyManager dpm() {
        DevicePolicyManager d = dpmCache;
        if (d != null) {
            return d;
        }
        synchronized (DPM_LOCK) {
            d = dpmCache;
            if (d == null && appCtx != null) {
                d = (DevicePolicyManager) appCtx.getSystemService(Context.DEVICE_POLICY_SERVICE);
                dpmCache = d;
            }
            return d;
        }
    }

    static boolean installed(Context c) {
        remember(c);
        // 官方包名之外，沿用官方 provider 协议的第三方实现只要 init 成功过也视为已安装；
        // 这里只读缓存，不在主线程频繁调 Dhizuku.init()。
        if (providerSeen) {
            return true;
        }
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static boolean available(Context c) {
        remember(c);
        return init();
    }

    static boolean init() {
        try {
            boolean ok = appCtx != null && Dhizuku.init(appCtx);
            if (ok) {
                providerSeen = true;
            }
            return ok;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean ready() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        if (readyCache) {
            return true;
        }
        try {
            boolean ok = init() && Dhizuku.isPermissionGranted() && ensureDelegation();
            readyCache = ok;
            return ok;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean ensureDelegation() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        synchronized (SCOPE_LOCK) {
            try {
                if (hasPackageAccessScope(Dhizuku.getDelegatedScopes())) {
                    return true;
                }
                Dhizuku.setDelegatedScopes(
                        new String[]{DevicePolicyManager.DELEGATION_PACKAGE_ACCESS});
                return hasPackageAccessScope(Dhizuku.getDelegatedScopes());
            } catch (Throwable t) {
                Log.w(TAG, "dhizuku setDelegatedScopes failed", t);
                return false;
            }
        }
    }

    private static boolean hasPackageAccessScope(String[] scopes) {
        if (scopes == null) {
            return false;
        }
        for (String s : scopes) {
            if (DevicePolicyManager.DELEGATION_PACKAGE_ACCESS.equals(s)) {
                return true;
            }
        }
        return false;
    }
}
