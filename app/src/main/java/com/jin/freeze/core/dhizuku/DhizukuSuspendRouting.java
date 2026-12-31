package com.jin.freeze.core.dhizuku;

import android.content.Context;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;

/** 暂停/恢复主流程中的 Dhizuku 路由组件。 */
public final class DhizukuSuspendRouting {

    private DhizukuSuspendRouting() {
    }

    /** 主用户暂停：Dhizuku 通道处理返回结果；非 Dhizuku 返回 null。 */
    public static PrivShell.Result trySuspendMain(Context c, String pkg, String label) {
        if (DhizukuGate.only(c)) {
            return DhizukuGate.suspend(c, pkg, label);
        }
        // 手动选了 Dhizuku 时不允许悄悄改用 Shizuku 对话框通道
        if (AuthMode.isDhizuku(c)) {
            return new PrivShell.Result(-1, "Dhizuku 暂不可用，请重新授权", false);
        }
        return null;
    }

    /** 分身暂停是否应被 Dhizuku 规则拒绝。 */
    public static boolean rejectsSubUser(Context c) {
        return DhizukuGate.only(c) || AuthMode.isDhizuku(c);
    }

    /** 主用户撤销暂停：Dhizuku 通道处理返回结果；非 Dhizuku 返回 null。 */
    public static PrivShell.Result tryUnsuspendMain(Context appCtx, String pkg) {
        if (AuthMode.isDhizuku(appCtx)) {
            // 手动 Dhizuku：只走一次 DPM 调用，不再先跑 onlyFast 的完整 ready 检查
            return DhizukuGate.unsuspend(appCtx, pkg);
        }
        if (DhizukuGate.onlyFast(appCtx)) {
            return DhizukuGate.unsuspend(appCtx, pkg);
        }
        return null;
    }
}
