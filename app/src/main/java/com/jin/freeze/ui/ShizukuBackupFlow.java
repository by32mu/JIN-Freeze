package com.jin.freeze.ui;

import com.jin.freeze.JinApp;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.shizuku.ShizukuGate;

/** 备份恢复中 Shizuku 兜底流程组件。 */
final class ShizukuBackupFlow {

    private ShizukuBackupFlow() {
    }

    static boolean isShizukuMode(PrivShell.Mode mode) {
        return mode == PrivShell.Mode.SHIZUKU;
    }

    static void enterShizukuRepair(FreezeListActivity host) {
        // Shizuku 对 Download 可读可列，但 chown 会 Operation not permitted：跳过修属主
        host.toast("已刷新");
        host.showRestoreFilesNow();
    }

    static void requestAndRefresh(final FreezeListActivity host) {
        ShizukuGate.requestAnyway(() -> JinApp.IO.execute(() -> {
            PrivShell.Mode now = PrivShell.mode();
            host.main.post(() -> {
                if (now == PrivShell.Mode.SHIZUKU) {
                    host.toast("已刷新");
                    host.showRestoreFilesNow();
                } else {
                    host.showAllFilesAccessCard();
                }
            });
        }));
    }
}
