package com.jin.freeze.core.shizuku;

import android.content.Context;

import com.jin.freeze.core.PrivShell;

/** Shizuku Lite app_process 守护进程的启动、状态健康检查与停止。 */
public final class ShizukuLiteDaemon {

    private ShizukuLiteDaemon() {
    }

    /** 启动或复用守护进程；返回空串表示正常，否则返回错误描述。 */
    public static String ensure(Context app) {
        return ensure(app, 0);
    }

    private static String ensure(Context app, int attempt) {
        try {
            final String vc = String.valueOf(serviceVersion(app));
            int count = runningCount();
            if (count > 0) {
                PrivShell.Result v = PrivShell.exec(
                        "cat /data/local/tmp/jin_lite/version 2>/dev/null", 4);
                if (count == 1 && v.out != null && vc.equals(v.out.trim()) && statusFresh()) {
                    return "";
                }
                stop();
            }
            String apk = app.getPackageCodePath();
            String cmd = "if [ \"$(id -u 2>/dev/null)\" = \"0\" ]; then exit 7; fi; "
                    + "mkdir -p /data/local/tmp/jin_lite"
                    + "; echo " + vc + " > /data/local/tmp/jin_lite/version"
                    + "; CLASSPATH=" + apk
                    + " setsid nohup app_process /system/bin --nice-name=jin_lite"
                    + " com.jin.freeze.lite.LiteDaemon >/dev/null 2>&1 &";
            PrivShell.Result start = PrivShell.exec(cmd, 8);
            if (start != null && start.code == 7) {
                return "当前不是 shell 身份，跳过启动守护";
            }
            if (attempt < 1) {
                try {
                    Thread.sleep(800L);
                } catch (InterruptedException ignored) {
                }
                if (!daemonRunning()) {
                    return ensure(app, attempt + 1).isEmpty() ? "" : "守护未启动，重试中";
                }
            }
            return "";
        } catch (Throwable t) {
            return "启动守护失败:" + t;
        }
    }

    /** 用 pidof 按进程名精确统计 jin_lite 数量（避免个别环境 pgrep 匹配不到而重复启动）。 */
    private static int runningCount() {
        try {
            PrivShell.Result r = PrivShell.exec(
                    "set -- $(/system/bin/pidof jin_lite 2>/dev/null); echo $#", 5);
            if (r == null || r.out == null) {
                return 0;
            }
            return Integer.parseInt(r.out.trim());
        } catch (Throwable t) {
            return 0;
        }
    }

    public static boolean daemonRunning() {
        return runningCount() > 0;
    }

    /** 守护进程每 2 秒写一次 status.txt；超过 15 秒说明进程卡死，不能复用。 */
    private static boolean statusFresh() {
        PrivShell.Result r = PrivShell.exec(
                "stat -c %Y /data/local/tmp/jin_lite/status.txt 2>/dev/null", 4);
        try {
            long ts = Long.parseLong(r.out == null ? "" : r.out.trim());
            return System.currentTimeMillis() / 1000 - ts <= 15;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void stop() {
        if (runningCount() == 0) {
            return;
        }
        PrivShell.exec("P=$(/system/bin/pidof jin_lite 2>/dev/null); "
                + "if [ -n \"$P\" ]; then kill -9 $P 2>/dev/null; fi; "
                + "rm -f /data/local/tmp/jin_lite/status.txt 2>/dev/null", 5);
    }

    private static int versionCode(Context app) {
        try {
            return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 1;
        }
    }

    private static int serviceVersion(Context app) {
        try {
            long stamp = new java.io.File(app.getPackageCodePath()).lastModified() / 60000L;
            return versionCode(app) * 1000 + (int) (stamp % 1000);
        } catch (Throwable t) {
            return versionCode(app);
        }
    }
}
