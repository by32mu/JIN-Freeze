package com.jin.freeze.xposed.runtime;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Xposed 开机注入结果收集与状态文件 /data/system/jin_hook_status 上报。 */
public final class HookStatusReporter {
    /** 每个功能模块的注入结果：key~名称~成功Hook数~失败Hook数~备注，; 分隔。 */
    private static final List<String> FEATURES = new ArrayList<>();
    private static final Object STATUS_LOCK = new Object();
    private static int lastOk;
    private static int lastFail;
    private static String lastErrors = "";
    private static boolean installDone;

    private HookStatusReporter() {
    }

    public static void beginInstall() {
        synchronized (STATUS_LOCK) {
            FEATURES.clear();
            installDone = false;
            lastOk = 0;
            lastFail = 0;
            lastErrors = "";
        }
    }

    public static void addFeature(String key, String name, int ok, int fail, String note) {
        String item = key + "~" + name + "~" + ok + "~" + fail + "~" + cleanNote(note);
        synchronized (STATUS_LOCK) {
            FEATURES.add(item);
        }
    }

    public static void finishInstall(int ok, int fail, String errors) {
        synchronized (STATUS_LOCK) {
            lastOk = ok;
            lastFail = fail;
            lastErrors = errors == null ? "" : errors;
            installDone = true;
            writeHookStatus();
        }
    }

    /** 异步注册型功能注册成功时补记并重写状态文件。 */
    public static void markFeatureReady(String key, String note) {
        synchronized (STATUS_LOCK) {
            if (FEATURES.isEmpty()) {
                return;
            }
            boolean changed = false;
            for (int i = 0; i < FEATURES.size(); i++) {
                String[] p = FEATURES.get(i).split("~", 5);
                if (p.length >= 4 && key.equals(p[0])) {
                    FEATURES.set(i, p[0] + "~" + p[1] + "~1~" + p[3] + "~" + cleanNote(note));
                    changed = true;
                    break;
                }
            }
            if (changed && installDone) {
                writeHookStatus();
            }
        }
    }

    private static String cleanNote(String s) {
        if (s == null) {
            return "";
        }
        String out = s.replace('|', '/').replace(';', '，')
                .replace('~', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return out.length() > 80 ? out.substring(0, 80) : out;
    }

    private static void writeHookStatus() {
        try {
            String boot = readSmall("/proc/sys/kernel/random/boot_id").trim();
            String detail = lastErrors.length() > 1500
                    ? lastErrors.substring(0, 1500) : lastErrors;
            StringBuilder feats = new StringBuilder();
            for (String f : FEATURES) {
                if (feats.length() > 0) {
                    feats.append(';');
                }
                feats.append(f);
            }
            String line = "boot=" + boot
                    + "|time=" + System.currentTimeMillis()
                    + "|ok=" + lastOk
                    + "|fail=" + lastFail
                    + "|detail=" + detail.replace('|', ' ').replace('\n', ' ')
                    + "|features=" + feats + "\n";
            File file = new File("/data/system/jin_hook_status");
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static String readSmall(String path) {
        try (FileInputStream in = new FileInputStream(path)) {
            byte[] buf = new byte[256];
            int n = in.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }
}
