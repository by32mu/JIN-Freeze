package com.jin.freeze.core.shizuku;

import android.content.Context;

import com.jin.freeze.core.PrivShell;

/** Shizuku 权限启动申请流程：可用则申请，授权成功清理通道缓存，拒绝则回退后续通道。 */
public final class ShizukuRequest {

    private ShizukuRequest() {
    }

    public static boolean ready(Context app) {
        return ShizukuGate.available(app);
    }

    public static void request(Runnable onGranted, Runnable onDenied) {
        ShizukuGate.requestAnyway(() -> {
            if (ShizukuGate.authorized()) {
                PrivShell.reset();
                if (onGranted != null) {
                    onGranted.run();
                }
            } else if (onDenied != null) {
                onDenied.run();
            }
        });
    }
}
