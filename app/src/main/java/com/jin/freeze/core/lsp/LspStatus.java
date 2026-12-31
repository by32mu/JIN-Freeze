package com.jin.freeze.core.lsp;

import com.jin.freeze.xposed.hook.ScheduleHook;

import android.os.SystemClock;

import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;

/** LSPosed 模块在线状态、能力心跳与状态广播常量。 */
public final class LspStatus {
    public static final String ACTION_STATUS_PING = "com.jin.freeze.action.STATUS_PING";
    public static final String ACTION_STATUS_PONG = "com.jin.freeze.action.STATUS_PONG";
    /** ping 里的附加项：请求模块清掉该应用的解冻计数（「忽略且重新测算」）。 */
    public static final String EXTRA_THAW_CLEAR_KEY = "thaw_clear_key";
    private static final String HEARTBEAT_PATH = "/data/system/jin_freeze_hb";
    /** 新版 system_server 模块（带 ScheduleHook）启动/刷新时写的能力心跳。 */
    private static final String SCHED_HEARTBEAT_PATH = "/data/system/jin_freeze_sched";
    private static final String REFREEZE_UPDATE_HEARTBEAT_PATH = "/data/system/jin_freeze_refreeze";

    private LspStatus() {
    }

    public static boolean dolSelfActive() {
        if (!SwipeFreeze.hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("cat /data/system/jin_freeze_dol_self 2>/dev/null", 6);
        return r.out != null && r.out.contains("1");
    }

    public static boolean moduleActive() {
        if (!SwipeFreeze.hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("cat " + HEARTBEAT_PATH + " 2>/dev/null", 6);
        if (r.out == null || r.out.trim().isEmpty()) {
            return false;
        }
        String[] parts = r.out.trim().split("\\s+");
        try {
            long written = Long.parseLong(parts[parts.length - 1]);
            long bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime();
            // 允许 2 分钟误差：心跳必须产生在本次开机之后
            return written >= bootAt - 120_000L;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean scheduleActive() {
        if (!SwipeFreeze.hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec("cat " + SCHED_HEARTBEAT_PATH + " 2>/dev/null", 6);
        if (r.out == null || r.out.trim().isEmpty()) {
            return false;
        }
        String[] parts = r.out.trim().split("\\s+");
        try {
            long written = Long.parseLong(parts[parts.length - 1]);
            long bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime();
            return written >= bootAt - 120_000L;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean refreezeUpdateActive() {
        if (!SwipeFreeze.hasRoot()) {
            return false;
        }
        PrivShell.Result r = PrivShell.exec(
                "cat " + REFREEZE_UPDATE_HEARTBEAT_PATH + " 2>/dev/null", 6);
        if (r.out == null || r.out.trim().isEmpty()) {
            return false;
        }
        String[] parts = r.out.trim().split("\\s+");
        try {
            long written = Long.parseLong(parts[parts.length - 1]);
            long bootAt = System.currentTimeMillis() - SystemClock.elapsedRealtime();
            return written >= bootAt - 120_000L;
        } catch (Throwable t) {
            return false;
        }
    }
}
