package com.jin.freeze.core.shizuku;

import android.content.pm.PackageManager;
import android.os.SystemClock;

import com.jin.freeze.core.PrivShell;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import rikka.shizuku.Shizuku;

/** Shizuku 命令执行、授权可用性验证和远程进程等待。 */
public final class ShizukuShell {

    private ShizukuShell() {
    }

    public static PrivShell.Result run(String cmd, int timeoutSeconds) {
        Process p = null;
        try {
            p = Shizuku.newProcess(new String[]{"sh", "-c", cmd}, null, null);
            final Process proc = p;
            final StringBuilder err = new StringBuilder();
            Thread errReader = new Thread(() -> {
                try (InputStream es = proc.getErrorStream()) {
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(es, StandardCharsets.UTF_8));
                    String line;
                    while ((line = r.readLine()) != null) {
                        err.append(line).append('\n');
                    }
                } catch (Exception ignored) {
                }
            });
            errReader.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            if (!awaitExit(p, timeoutSeconds * 1000L)) {
                p.destroy();
                return new PrivShell.Result(-1, sb.toString(), true);
            }
            errReader.join(500);
            if (err.length() > 0) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(err);
            }
            return new PrivShell.Result(p.exitValue(), sb.toString().trim(), false);
        } catch (Throwable e) {
            if (p != null) {
                p.destroy();
            }
            return new PrivShell.Result(-1, "Shizuku 执行失败：" + e.getClass().getSimpleName(), false);
        }
    }

    public static boolean granted() {
        try {
            // 必须以「用户在 Shizuku 弹窗里点过允许」为准：
            // 部分 ROM 把 API_V23 定为安装即授予，checkSelfPermission() 甚至服务端执行都会放行，
            // 但 Shizuku 的「应用管理」并没登记本应用，会出现「显示已授权却还要授权」的矛盾。
            if (!ShizukuGate.authorized()) {
                return false;
            }
            if (!Shizuku.pingBinder()) {
                return false;
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            // 再真跑一条 id，确认服务端确实放行
            PrivShell.Result r = run("id", 4);
            return r.code == 0 && r.out != null && r.out.contains("uid=");
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 等进程退出。不能用 Process#waitFor(long, TimeUnit)：Shizuku 的远程进程把该方法
     * 的服务端异常映射成了 IllegalArgumentException（进程还活着时 exitValue 抛的
     * IllegalThreadStateException 经 Binder 变成 IAE），父类默认实现的 catch 抓不到，
     * 会直接冒泡成「执行失败」，但命令其实已经成功。
     * 这里自己轮询 exitValue()，IAE 与 ITSE 都当成「还没退出」。
     */
    private static boolean awaitExit(Process p, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (true) {
            try {
                p.exitValue();
                return true;
            } catch (IllegalArgumentException stillRunning) {
                // IllegalThreadStateException 是它的子类，统一按「进程还活着」处理
            } catch (Throwable t) {
                return false;
            }
            if (SystemClock.elapsedRealtime() >= deadline) {
                return false;
            }
            SystemClock.sleep(50);
        }
    }
}
