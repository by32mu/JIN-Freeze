package com.jin.freeze.core.dhizuku;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import com.jin.freeze.core.PrivShell;
import com.rosan.dhizuku.api.Dhizuku;
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener;

/** Dhizuku 授权状态持久化、刷新与授权申请流程组件。 */
final class DhizukuAuthFlow {

    private static final String PREFS = "dhizuku_gate";
    private static final String KEY_GRANTED = "authorized";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private DhizukuAuthFlow() {
    }

static boolean authorized(Context c) {
        DhizukuGate.remember(c);
        Context app = DhizukuGate.app();
        return app != null
                && app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_GRANTED, false);
    }

static void refresh(Context c) {
        DhizukuGate.remember(c);
        if (DhizukuGate.app() == null) {
            return;
        }
        try {
            if (!DhizukuGate.init()) {
                return;
            }
            DhizukuGate.markProviderSeen();
            boolean granted = Dhizuku.isPermissionGranted();
            if (granted != authorized(DhizukuGate.app())) {
                setAuthorized(granted);
            }
            if (granted) {
                // 启动/回前台时顺手预热一次，第一次点列表里的暂停应用也不用再等权限/委托校验
                DhizukuGate.setReadyCache(DhizukuGate.init() && Dhizuku.isPermissionGranted() && DhizukuGate.ensureDelegation());
            } else {
                DhizukuGate.invalidateReady();
            }
        } catch (Throwable ignored) {
            // 读不到就沿用旧记录
        }
    }

static void setAuthorized(boolean granted) {
        Context app = DhizukuGate.app();
        if (app != null) {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_GRANTED, granted).apply();
        }
        if (!granted) {
            DhizukuGate.invalidateReady();
        }
    }

static void requestAnyway(Runnable onDone) {
        DhizukuGate.remember(null);
        try {
            if (!DhizukuGate.init()) {
                if (onDone != null) {
                    onDone.run();
                }
                return;
            }
            Dhizuku.requestPermission(new DhizukuRequestPermissionListener() {
                @Override
                public void onRequestPermission(int grantResult) {
                    MAIN.post(() -> {
                        boolean granted = grantResult == PackageManager.PERMISSION_GRANTED;
                        setAuthorized(granted);
                        if (granted) {
                            DhizukuGate.setReadyCache(DhizukuGate.ensureDelegation());
                        } else {
                            DhizukuGate.invalidateReady();
                        }
                        PrivShell.reset();
                        if (onDone != null) {
                            onDone.run();
                        }
                    });
                }
            });
        } catch (Throwable e) {
            if (onDone != null) {
                onDone.run();
            }
        }
    }
}
