package com.jin.freeze.core.shizuku;

import android.app.Application;

import com.jin.freeze.core.AuthMode;

/** 应用进程启动阶段的 Shizuku 初始化组件。 */
public final class ShizukuProcessInit {

    private ShizukuProcessInit() {
    }

    /** 先让 ShizukuGate 拿到 Context，避免免解中继首入口误判未授权。 */
    public static void prepare(Application app) {
        ShizukuGate.installed(app);
    }

    public static boolean isHotChannel(String authPref) {
        return AuthMode.SHIZUKU.equals(authPref) || AuthMode.AUTO.equals(authPref);
    }

    /** 主动向 ShizukuProvider 请求一次 Binder，确保服务端下发 Binder 已注册。 */
    public static void requestBinder(Application app) {
        try {
            rikka.shizuku.ShizukuProvider.requestBinderForNonProviderProcess(app);
        } catch (Throwable ignored) {
        }
    }
}
