package com.jin.freeze.core;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.dhizuku.DhizukuRequest;
import com.jin.freeze.core.shizuku.ShizukuRequest;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.jin.freeze.JinApp;

/**
 * 冻结/解冻失败时补一次权限申请：root → Shizuku → Dhizuku。
 * 已有任意可用通道（root / Shizuku 已授权 / Dhizuku 已授权）时直接回调，不弹任何窗口。
 * 拒绝过 Shizuku 但 Dhizuku 没授权时，仍会继续申请 Shizuku（与启动检查同一套规则）。
 */
public final class PrivRequest {

    public interface Callback {
        void onDone(boolean got);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PrivRequest() {
    }

    public static void ensure(Context ctx, Callback cb) {
        final Context app = ctx.getApplicationContext();
        JinApp.IO.execute(() -> {
            // 已有通道：root / Shizuku 已授权都不再打扰
            if (PrivShell.mode() != PrivShell.Mode.NONE || DhizukuGate.authorized(app)) {
                MAIN.post(() -> {
                    if (cb != null) {
                        cb.onDone(true);
                    }
                });
                return;
            }
            final boolean shizukuReady = ShizukuRequest.ready(app);
            MAIN.post(() -> {
                if (!shizukuReady) {
                    DhizukuRequest.request(app, cb);
                    return;
                }
                ShizukuRequest.request(() -> {
                    if (cb != null) {
                        cb.onDone(true);
                    }
                }, () -> {
                    // 拒绝了 Shizuku：按顺序转 Dhizuku
                    DhizukuRequest.request(app, cb);
                });
            });
        });
    }


}