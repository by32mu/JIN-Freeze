package com.jin.freeze.lite;

import android.os.Process;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.channels.FileLock;
import java.util.concurrent.TimeUnit;

/**
 * app_process 守护进程的单实例保护：
 * 启动最早期先对固定锁文件 tryLock，拿不到锁说明已有实例在跑，当前进程立即退出，
 * 避免重复守护各自持有 JinLiteService（每个约 180MB）把系统内存耗尽。
 */
public final class DaemonGuard {

    /** 静态持有，保证锁与文件描述符在进程存活期间不被回收。 */
    private static volatile FileOutputStream lockOut;
    private static volatile FileLock lock;

    private DaemonGuard() {
    }

    public static boolean acquire(String dirPath, String lockName, String processName) {
        try {
            File dir = new File(dirPath);
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            FileOutputStream out = new FileOutputStream(new File(dir, lockName));
            FileLock acquired = out.getChannel().tryLock();
            if (acquired == null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
                return false;
            }
            lockOut = out;
            lock = acquired;
            killOtherProcesses(processName);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 清掉升级前已遗留的重复旧守护（旧版没有单实例锁），保留当前进程。 */
    private static void killOtherProcesses(String processName) {
        java.lang.Process p = null;
        BufferedReader reader = null;
        try {
            p = new ProcessBuilder("/system/bin/pidof", processName)
                    .redirectErrorStream(true).start();
            reader = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append(' ');
            }
            p.waitFor(1, TimeUnit.SECONDS);
            int myPid = Process.myPid();
            for (String token : sb.toString().trim().split("\\s+")) {
                if (token.isEmpty()) {
                    continue;
                }
                try {
                    int pid = Integer.parseInt(token);
                    if (pid > 0 && pid != myPid) {
                        Process.killProcess(pid);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
            if (p != null) {
                p.destroy();
            }
        }
    }
}