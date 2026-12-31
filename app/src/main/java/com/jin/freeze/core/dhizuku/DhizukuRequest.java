package com.jin.freeze.core.dhizuku;

import android.content.Context;

import com.jin.freeze.core.PrivRequest;
import com.jin.freeze.core.PrivShell;

/** 权限申请流程中的 Dhizuku 申请步骤组件。 */
public final class DhizukuRequest {

    private DhizukuRequest() {
    }

    public static void request(Context app, PrivRequest.Callback cb) {
        if (DhizukuGate.authorized(app)) {
            if (cb != null) {
                cb.onDone(true);
            }
            return;
        }
        if (!DhizukuGate.available(app)) {
            if (cb != null) {
                cb.onDone(false);
            }
            return;
        }
        DhizukuGate.requestAnyway(() -> {
            PrivShell.reset();
            if (cb != null) {
                cb.onDone(DhizukuGate.authorized(app));
            }
        });
    }
}
