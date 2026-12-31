package com.jin.freeze.core.shizuku;

import android.content.Context;

import com.jin.freeze.core.PrivShell;

/** ShizukuLite 服务未连接时的状态文件读取与启动宽限判断组件。 */
final class ShizukuLiteStatus {

    private ShizukuLiteStatus() {
    }

    static String fallback(Context appCtx, String lastError, long bindAt) {
        // 开关全关：服务按设计不常驻，读到的旧状态/旧错误都不代表故障
        if (appCtx != null && !ShizukuLite.anySwitchOn(appCtx)) {
            return "未启用";
        }
        // UserService 没连上时读守护进程状态。pgrep 在部分 ROM/Shizuku 环境下不可用，
        // 不能因为 daemonRunning() 返回 false 就显示「服务未连接」；直接读状态文件，
        // 并用 mtime 排除进程已退出的陈旧文件。
        PrivShell.Result r = PrivShell.exec(
                "cat /data/local/tmp/jin_lite/status.txt 2>/dev/null", 5);
        String out = r.out == null ? "" : r.out.trim();
        if (!out.isEmpty()) {
            PrivShell.Result age = PrivShell.exec(
                    "stat -c %Y /data/local/tmp/jin_lite/status.txt 2>/dev/null", 4);
            try {
                long ts = Long.parseLong(age.out == null ? "" : age.out.trim());
                if (System.currentTimeMillis() / 1000 - ts <= 30) {
                    return out;
                }
            } catch (Throwable ignored) {
                // 读不到 mtime 时按状态文件内容为准
                return out;
            }
        }
        // 刚切到 Shizuku / 刚重绑时，binder 和守护都可能还在启动：
        // 先显示「服务启动中」，不要立刻报「服务未连接」。
        if (appCtx != null && ShizukuGate.available(appCtx)
                && bindAt > 0 && android.os.SystemClock.elapsedRealtime() - bindAt < 6000L) {
            return "服务启动中";
        }
        return lastError.isEmpty() ? "服务未连接" : ("未连接：" + lastError);
    }
}
