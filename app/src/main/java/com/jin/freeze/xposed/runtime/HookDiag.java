package com.jin.freeze.xposed.runtime;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hook 侧诊断：内存里按功能累计「命中 / 跳过 / 失败」，并把关键事件追加到
 * /data/system/jin_hook_events.log（最近 200 条、64KB 上限，跨重启保留）。
 *
 * 平时只累加内存计数，不写盘、不轮询；只有凚导出诊断包写 /data/system/jin_diag_req 时
 * 才由 QueryShield 的 flush 链顺带把计数落一次 /data/system/jin_hook_stats.json。
 * 事件只在关键动作时追加写一行，并做同键 3 秒去重，避免桌面批量查询刷爆文件。
 */
public final class HookDiag {

    public static final String STATS_PATH = "/data/system/jin_hook_stats.json";
    public static final String EVENTS_PATH = "/data/system/jin_hook_events.log";
    private static final String DIAG_REQ_PATH = "/data/system/jin_diag_req";

    private static final int MAX_EVENTS = 200;
    private static final int MAX_FILE_BYTES = 64 * 1024;
    private static final long EVENT_DEDUPE_MS = 3000L;

    private static final Object LOCK = new Object();
    private static final LinkedHashMap<String, Stat> STATS = new LinkedHashMap<>();
    private static final ArrayDeque<String> EVENTS = new ArrayDeque<>();
    private static final Set<String> LOGGED_ONCE = new HashSet<>();
    private static final Map<String, Long> LAST_EVENT_AT = new HashMap<>();
    private static final SimpleDateFormat TIME_FMT =
            new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
    private static boolean eventsLoaded;
    private static long diagReqStamp = -1L;

    private HookDiag() {
    }

    private static final class Stat {
        final String key;
        final String name;
        int hit;
        int skip;
        int fail;
        long lastAt;
        String lastPkg = "";
        String lastNote = "";

        Stat(String key, String name) {
            this.key = key;
            this.name = name;
        }
    }

    private static String displayName(String key) {
        if ("dol".equals(key)) return "DoL 解冻放行";
        if ("silent".equals(key)) return "静默打开";
        if ("link".equals(key)) return "网页免解链";
        if ("jump".equals(key)) return "跳转唤醒";
        if ("shortcut".equals(key)) return "快捷方式免解";
        if ("jin_open".equals(key)) return "凚列表/快捷打开";
        if ("lock".equals(key)) return "锁屏压制";
        if ("swipe".equals(key)) return "划卡压制";
        if ("bg".equals(key)) return "后台定时压制";
        if ("schedule".equals(key)) return "定时任务";
        if ("refreeze".equals(key)) return "更新重新压制";
        if ("launcher_filter".equals(key)) return "桌面入口过滤";
        if ("launcher_oplus".equals(key)) return "ColorOS 桌面保活";
        if ("notify".equals(key)) return "冻结通知拦截";
        if ("query".equals(key)) return "入口补全 QueryShield";
        if ("tomb".equals(key)) return "即停/进程冻结";
        return key;
    }

    private static Stat stat(String key) {
        Stat s = STATS.get(key);
        if (s == null) {
            s = new Stat(key, displayName(key));
            STATS.put(key, s);
        }
        return s;
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        String v = s.replace('|', '/').replace('\n', ' ').replace('\r', ' ').trim();
        return v.length() > max ? v.substring(0, max) : v;
    }

    public static void hit(String feature, String pkg, String note) {
        record(feature, pkg, "命中", note, 1, 0, 0);
    }

    public static void skip(String feature, String pkg, String reason) {
        record(feature, pkg, "跳过", reason, 0, 1, 0);
    }

    public static void fail(String feature, String pkg, String reason) {
        record(feature, pkg, "失败", reason, 0, 0, 1);
    }

    public static void batch(String feature, int ok, int skip, int fail,
                             String pkg, String note) {
        if (ok <= 0 && skip <= 0 && fail <= 0) {
            return;
        }
        record(feature, pkg, "批量", note, ok, skip, fail);
    }

    private static void record(String feature, String pkg, String kind, String note,
                               int addHit, int addSkip, int addFail) {
        if (feature == null || feature.isEmpty()) {
            return;
        }
        String p = clean(pkg, 96);
        String n = clean(note, 120);
        synchronized (LOCK) {
            Stat s = stat(feature);
            s.hit += addHit;
            s.skip += addSkip;
            s.fail += addFail;
            s.lastAt = System.currentTimeMillis();
            if (!p.isEmpty()) {
                s.lastPkg = p;
            }
            if (!n.isEmpty()) {
                s.lastNote = n;
            }
            logFirstLocked(s.name, p, kind, n);
            String dedupeKey = feature + "|" + p + "|" + kind + "|" + n;
            long now = android.os.SystemClock.elapsedRealtime();
            Long last = LAST_EVENT_AT.get(dedupeKey);
            if (last == null || now - last >= EVENT_DEDUPE_MS) {
                if (LAST_EVENT_AT.size() > 256) {
                    LAST_EVENT_AT.clear();
                }
                LAST_EVENT_AT.put(dedupeKey, now);
                String detail = n;
                if (addHit + addSkip + addFail > 1 || "批量".equals(kind)) {
                    detail = "成功" + addHit + " 跳过" + addSkip + " 失败" + addFail
                            + (n.isEmpty() ? "" : " " + n);
                }
                appendEventLocked(formatEventLocked(s.name, kind, p, detail));
            }
        }
    }

    private static void logFirstLocked(String name, String pkg, String kind, String note) {
        String key = name + "|" + pkg + "|" + kind;
        if (LOGGED_ONCE.contains(key)) {
            return;
        }
        if (LOGGED_ONCE.size() > 256) {
            LOGGED_ONCE.clear();
        }
        LOGGED_ONCE.add(key);
        try {
            android.util.Log.i("JinHookDiag", name + " " + kind
                    + (pkg.isEmpty() ? "" : " pkg=" + pkg)
                    + (note.isEmpty() ? "" : " " + note));
        } catch (Throwable ignored) {
        }
    }

    private static String formatEventLocked(String name, String kind, String pkg, String detail) {
        String time;
        try {
            time = TIME_FMT.format(new Date());
        } catch (Throwable t) {
            time = String.valueOf(System.currentTimeMillis());
        }
        StringBuilder sb = new StringBuilder();
        sb.append(time).append(" | ").append(name).append(" | ").append(kind);
        if (pkg != null && !pkg.isEmpty()) {
            sb.append(" | ").append(pkg);
        }
        if (detail != null && !detail.isEmpty()) {
            sb.append(" | ").append(detail);
        }
        String line = sb.toString().replace('\n', ' ').replace('\r', ' ');
        return line.length() > 260 ? line.substring(0, 260) : line;
    }

    private static void ensureEventsLoadedLocked() {
        if (eventsLoaded) {
            return;
        }
        eventsLoaded = true;
        File f = new File(EVENTS_PATH);
        if (!f.exists() || !f.isFile()) {
            return;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            int len = (int) Math.min(f.length(), MAX_FILE_BYTES);
            byte[] buf = new byte[len];
            int off = 0;
            while (off < len) {
                int n = in.read(buf, off, len - off);
                if (n <= 0) break;
                off += n;
            }
            String text = new String(buf, 0, off, StandardCharsets.UTF_8);
            for (String line : text.split("\r?\n")) {
                String t = line.trim();
                if (t.isEmpty()) continue;
                EVENTS.addLast(t);
                while (EVENTS.size() > MAX_EVENTS) {
                    EVENTS.removeFirst();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void appendEventLocked(String line) {
        ensureEventsLoadedLocked();
        EVENTS.addLast(line);
        while (EVENTS.size() > MAX_EVENTS) {
            EVENTS.removeFirst();
        }
        File f = new File(EVENTS_PATH);
        try {
            if (f.length() > MAX_FILE_BYTES || f.length() + line.length() + 2 > MAX_FILE_BYTES) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                for (String e : EVENTS) {
                    bos.write(e.getBytes(StandardCharsets.UTF_8));
                    bos.write('\n');
                }
                try (FileOutputStream out = new FileOutputStream(f, false)) {
                    out.write(bos.toByteArray());
                }
            } else {
                try (FileOutputStream out = new FileOutputStream(f, true)) {
                    out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
            //noinspection ResultOfMethodCallIgnored
            f.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    /** 凚导出诊断包时触发：把内存计数落一次盘；没有请求时只有一次 stat。 */
    public static void flushIfRequested() {
        try {
            long stamp = new File(DIAG_REQ_PATH).lastModified();
            if (stamp == 0L || stamp == diagReqStamp) {
                return;
            }
            diagReqStamp = stamp;
            writeStatsLocked(stamp);
        } catch (Throwable ignored) {
        }
    }

    private static void writeStatsLocked(long stamp) {
        List<Stat> copy = new ArrayList<>();
        synchronized (LOCK) {
            copy.addAll(STATS.values());
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"boot_ms\":")
                .append(System.currentTimeMillis() - android.os.SystemClock.elapsedRealtime())
                .append(",\"req_stamp\":").append(stamp)
                .append(",\"features\":[");
        boolean first = true;
        synchronized (LOCK) {
            for (Stat s : copy) {
                if (!first) sb.append(',');
                first = false;
                sb.append("{\"key\":\"").append(esc(s.key))
                        .append("\",\"name\":\"").append(esc(s.name))
                        .append("\",\"hit\":").append(s.hit)
                        .append(",\"skip\":").append(s.skip)
                        .append(",\"fail\":").append(s.fail)
                        .append(",\"last_at\":").append(s.lastAt)
                        .append(",\"last_pkg\":\"").append(esc(s.lastPkg))
                        .append("\",\"last_note\":\"").append(esc(s.lastNote))
                        .append("\"}");
            }
        }
        sb.append("]}");
        File f = new File(STATS_PATH);
        try (FileOutputStream out = new FileOutputStream(f, false)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            //noinspection ResultOfMethodCallIgnored
            f.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '"') {
                out.append('\\').append(c);
            } else if (c == '\n' || c == '\r' || c == '\t') {
                out.append(' ');
            } else if (c < 0x20) {
                out.append(' ');
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}