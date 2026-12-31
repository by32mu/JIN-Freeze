package com.jin.freeze.core;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「统计事件」事件流水与聚合。
 *
 * <p>冻结/解冻事件由各常驻通道追加到自己的日志（LSPosed 写 /data/system，
 * RootFlash 写 /data/system/jin_fast，Shizuku 写 /data/local/tmp/jin_lite），
 * 凚 App 侧操作写本地 files/jin_stats_events.log。打开统计页时统一读取并聚合，
 * 凚被杀后只要常驻通道还在，事件仍会继续记录。
 */
public final class StatsStore {

    public static final String ACTION_FREEZE = "freeze";
    public static final String ACTION_UNFREEZE = "unfreeze";
    public static final String ACTION_REFREEZE = "refreeze";

    public static final String PATH_LSP = "/data/system/jin_freeze_stats.log";
    public static final String PATH_ROOTFLASH = "/data/system/jin_fast/stats.log";
    public static final String PATH_SHIZUKU = "/data/local/tmp/jin_lite/stats.log";
    public static final String LOCAL_FILE = "jin_stats_events.log";

    private static final long MAX_LOG_BYTES = 256L * 1024L;
    private static final long KEEP_LOG_BYTES = 160L * 1024L;

    private StatsStore() {
    }

    /** 一条冻结/解冻事件。 */
    public static final class Event {
        public long t;
        public String key = "";
        public String action = "";
        public String trigger = "";
        public String channel = "";

    }

    /** 单个应用在统计周期内的冻结收益。 */
    public static final class AppStat {
        public String key = "";
        public String pkg = "";
        public long frozenMs;
        public long unfrozenMs;
        public int freezeCount;
        public int refreezeCount;
        public int unfreezeCount;
        public int tempThawCount;
        public String tag = "继续冻结";


    }

    /** 一个时间窗口（近 7 天或今日）的汇总。 */
    public static final class Summary {
        public long startMs;
        public long endMs;
        public long frozenMs;
        public int freezeCount;
        public int refreezeCount;
        public int unfreezeCount;
        public int tempThawCount;
        public final List<AppStat> apps = new ArrayList<>();
        public final List<AppStat> unfreezeTop = new ArrayList<>();
        public final List<AppStat> stubbornTop = new ArrayList<>();
        public final List<AppStat> tempThawTop = new ArrayList<>();
        public final List<AppStat> benefitTop = new ArrayList<>();
    }

    /** 页面一次加载得到的完整结果。 */
    public static final class Snapshot {
        public final List<Event> events = new ArrayList<>();
        public Summary week;
        public Summary today;
        public final long[] dayFrozenMs = new long[7];
        public final long[] dayFreezeCount = new long[7];
        public final long[] dayStarts = new long[7];
        public long loadedAt;
        public int sourceCount;
    }

    public static String localPath(Context c) {
        return new File(c.getFilesDir(), LOCAL_FILE).getAbsolutePath();
    }

    public static String packagePart(String key) {
        return AppKey.packagePart(key);
    }

    public static void record(Context ctx, String key, String action, String trigger, String channel) {
        if (ctx == null || key == null || key.isEmpty()) {
            return;
        }
        appendLine(localPath(ctx), key, action, trigger, channel);
    }

    /**
     * 向指定日志追加一行事件。可在 system_server / root 守护 / shell 守护 / App 进程里调用，
     * 不依赖 Context，也不主动弹任何提示；失败静默。
     */
    public static void appendLine(String path, String key, String action, String trigger, String channel) {
        if (path == null || path.isEmpty() || key == null || key.isEmpty()) {
            return;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("k", key);
            o.put("a", action == null ? "" : action);
            o.put("tr", trigger == null ? "" : trigger);
            o.put("ch", channel == null ? "" : channel);
            byte[] line = (o.toString() + "\n").getBytes(StandardCharsets.UTF_8);
            File f = new File(path);
            synchronized (StatsStore.class) {
                File parent = f.getParentFile();
                if (parent != null && !parent.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    parent.mkdirs();
                }
                try (FileOutputStream out = new FileOutputStream(f, true)) {
                    out.write(line);
                }
                try {
                    // 让 App 侧读取时不必依赖 root 也能拿到（仍保留 root/shizuku 读取兜底）
                    //noinspection ResultOfMethodCallIgnored
                    f.setReadable(true, false);
                } catch (Throwable ignored) {
                }
                trimFile(f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void trimFile(File f) {
        try {
            if (f.length() <= MAX_LOG_BYTES) {
                return;
            }
            byte[] all;
            try (FileInputStream in = new FileInputStream(f)) {
                long len = f.length();
                long skip = Math.max(0L, len - KEEP_LOG_BYTES);
                long skipped = 0L;
                while (skipped < skip) {
                    long n = in.skip(skip - skipped);
                    if (n <= 0) {
                        break;
                    }
                    skipped += n;
                }
                byte[] buf = new byte[(int) Math.min(KEEP_LOG_BYTES + 4096L, len)];
                int n = in.read(buf);
                all = n > 0 ? java.util.Arrays.copyOf(buf, n) : new byte[0];
            }
            int start = 0;
            while (start < all.length && all[start] != '\n') {
                start++;
            }
            if (start < all.length) {
                start++;
            }
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp, false)) {
                out.write(all, start, all.length - start);
            }
            if (!tmp.renameTo(f)) {
                // 个别 SELinux 环境 rename 被拒时退回原文件重写
                try (FileOutputStream out = new FileOutputStream(f, false)) {
                    out.write(all, start, all.length - start);
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            try {
                //noinspection ResultOfMethodCallIgnored
                f.setReadable(true, false);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    /** 后台线程读取：本地日志 + 三条常驻通道日志，解析后按时间排序。 */
    private static void collectLocalLogBlocks(Context ctx, List<String> blocks, Snapshot snap) {
    try {
        String local = readTextFile(new File(localPath(ctx)));
        if (!local.trim().isEmpty()) {
            blocks.add(local);
            snap.sourceCount++;
        }
    } catch (Throwable ignored) {
    }
    }

    private static void collectChannelLogBlocks(List<String> blocks, Snapshot snap) {
    try {
        String cmd = "echo '@@LSP'; cat " + PATH_LSP + " 2>/dev/null; "
                + "echo '@@RF'; cat " + PATH_ROOTFLASH + " 2>/dev/null; "
                + "echo '@@SH'; cat " + PATH_SHIZUKU + " 2>/dev/null; "
                + "echo '@@END'";
        PrivShell.Result r = PrivShell.exec(cmd, 5);
        String out = r == null || r.out == null ? "" : r.out;
        String[] names = {"lsp", "rf", "sh"};
        for (String name : names) {
            String body = section(out, "@@" + name.toUpperCase(Locale.US), name.equals("sh") ? "@@END" : "@@" + (name.equals("lsp") ? "RF" : "SH"));
            if (!body.trim().isEmpty() && body.contains("{")) {
                blocks.add(body);
                snap.sourceCount++;
            }
        }
    } catch (Throwable ignored) {
    }
    }

    private static void summarizeOverall(Snapshot snap, List<String> blocks, long now) {
        for (String block : blocks) {
            parseInto(block, snap.events);
        }
        Collections.sort(snap.events, Comparator.comparingLong(e -> e.t));
        long todayStart = startOfDay(now, 0);
        long weekStart = startOfDay(now, 6);
        snap.week = summarize(snap.events, weekStart, now, now);
        snap.today = summarize(snap.events, todayStart, now, now);
    }

    private static void summarizeRecentDays(Snapshot snap, long now) {
    for (int i = 0; i < 7; i++) {
        long ds = startOfDay(now, 6 - i);
        snap.dayStarts[i] = ds;
        long de = startOfDay(now, 5 - i);
        Summary one = summarize(snap.events, ds, de, now);
        snap.dayFrozenMs[i] = one.frozenMs;
        snap.dayFreezeCount[i] = one.freezeCount + one.refreezeCount;
    }
    }

    public static Snapshot load(Context ctx) {
        Snapshot snap = new Snapshot();
        snap.loadedAt = System.currentTimeMillis();
        List<String> blocks = new ArrayList<>();
        collectLocalLogBlocks(ctx, blocks, snap);
        collectChannelLogBlocks(blocks, snap);
        long now = snap.loadedAt;
        summarizeOverall(snap, blocks, now);
        summarizeRecentDays(snap, now);
        return snap;
    }

    private static String readTextFile(File f) {
        try {
            if (!f.exists() || !f.canRead()) {
                return "";
            }
            byte[] buf = new byte[(int) Math.min(f.length(), MAX_LOG_BYTES + 32 * 1024)];
            int n;
            try (FileInputStream in = new FileInputStream(f)) {
                n = in.read(buf);
            }
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String section(String all, String startMark, String endMark) {
        if (all == null) {
            return "";
        }
        int s = all.indexOf(startMark);
        if (s < 0) {
            return "";
        }
        s += startMark.length();
        int e = all.indexOf(endMark, s);
        if (e < 0) {
            e = all.length();
        }
        return all.substring(s, e);
    }

    private static void parseInto(String block, List<Event> out) {
        if (block == null) {
            return;
        }
        for (String raw : block.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || !line.startsWith("{")) {
                continue;
            }
            try {
                JSONObject o = new JSONObject(line);
                Event e = new Event();
                e.t = o.optLong("t", 0L);
                e.key = o.optString("k", "");
                e.action = o.optString("a", "");
                e.trigger = o.optString("tr", "");
                e.channel = o.optString("ch", "");
                if (e.t > 0L && !e.key.isEmpty() && !e.action.isEmpty()) {
                    out.add(e);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static long startOfDay(long timeMs, int daysAgo) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(timeMs);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (daysAgo != 0) {
            cal.add(Calendar.DAY_OF_YEAR, -daysAgo);
        }
        return cal.getTimeInMillis();
    }


    private static boolean isRefreeze(Event e) {
        if (ACTION_REFREEZE.equals(e.action)) {
            return true;
        }
        String t = e.trigger == null ? "" : e.trigger.toLowerCase(Locale.US);
        return ACTION_FREEZE.equals(e.action)
                && (t.contains("refreeze") || t.contains("relay") || t.contains("shortcut"));
    }

    /**
     * 聚合一个时间窗口。冻结时长按「冻结→解冻」配对，并在窗口边界裁切；
     * 仍处于冻结态的持续时长按 now 截止。
     */
    public static Summary summarize(List<Event> events, long winStart, long winEnd, long now) {
        Summary s = new Summary();
        s.startMs = winStart;
        s.endMs = winEnd;
        Map<String, AppStat> byKey = new LinkedHashMap<>();
        Map<String, Long> frozenSince = new HashMap<>();
        Map<String, Long> unfrozenSince = new HashMap<>();

        for (Event e : events) {
            if (e.t > now) {
                continue;
            }
            if (e.t > winEnd) {
                break;
            }
            String key = e.key;
            AppStat st = byKey.get(key);
            boolean inWin = e.t >= winStart && e.t <= winEnd;
            boolean freezeAct = ACTION_FREEZE.equals(e.action) || ACTION_REFREEZE.equals(e.action);
            if (freezeAct) {
                if (inWin) {
                    if (st == null) {
                        st = newStat(key);
                        byKey.put(key, st);
                    }
                    if (isRefreeze(e)) {
                        st.refreezeCount++;
                        s.refreezeCount++;
                    } else {
                        st.freezeCount++;
                        s.freezeCount++;
                    }
                }
                Long unf = unfrozenSince.remove(key);
                if (unf != null) {
                    long ua = Math.max(unf, winStart);
                    long ub = Math.min(e.t, winEnd);
                    if (ub > ua) {
                        if (st == null) {
                            st = newStat(key);
                            byKey.put(key, st);
                        }
                        st.unfrozenMs += (ub - ua);
                    }
                }
                frozenSince.put(key, e.t);
            } else if (ACTION_UNFREEZE.equals(e.action)) {
                Long since = frozenSince.remove(key);
                if (since != null) {
                    long a = Math.max(since, winStart);
                    long b = Math.min(e.t, winEnd);
                    if (b > a) {
                        if (st == null) {
                            st = newStat(key);
                            byKey.put(key, st);
                        }
                        st.frozenMs += (b - a);
                    }
                }
                if (inWin) {
                    if (st == null) {
                        st = newStat(key);
                        byKey.put(key, st);
                    }
                    st.unfreezeCount++;
                    s.unfreezeCount++;
                }
                unfrozenSince.put(key, e.t);
            }
        }
        // 截至 now 仍在冻结：只把窗口内那一段算进去
        long capEnd = Math.min(winEnd, now);
        for (Map.Entry<String, Long> en : frozenSince.entrySet()) {
            String key = en.getKey();
            long a = Math.max(en.getValue(), winStart);
            long b = capEnd;
            if (b > a) {
                AppStat st = byKey.get(key);
                if (st == null) {
                    st = newStat(key);
                    byKey.put(key, st);
                }
                st.frozenMs += (b - a);
            }
        }
        // 当前仍处于解禁状态的，也把窗口内的解禁时长算进去
        for (Map.Entry<String, Long> en : unfrozenSince.entrySet()) {
            String key = en.getKey();
            long a = Math.max(en.getValue(), winStart);
            long b = capEnd;
            if (b > a) {
                AppStat st = byKey.get(key);
                if (st == null) {
                    st = newStat(key);
                    byKey.put(key, st);
                }
                st.unfrozenMs += (b - a);
            }
        }

        for (AppStat st : byKey.values()) {
            s.frozenMs += st.frozenMs;
            if (st.frozenMs <= 0 && st.freezeCount + st.refreezeCount == 0) {
                st.tag = "观察中";
            } else if (st.unfreezeCount == 0 && (st.freezeCount + st.refreezeCount) > 0) {
                st.tag = "持续冻结中";
            } else {
                st.tag = "继续冻结";
            }
            s.apps.add(st);
        }
        sortTop(s.unfreezeTop, new ArrayList<>(s.apps), (a, b) -> Integer.compare(b.unfreezeCount, a.unfreezeCount), st -> st.unfreezeCount > 0);
        sortTop(s.stubbornTop, new ArrayList<>(s.apps), (a, b) -> Integer.compare(b.refreezeCount + b.freezeCount, a.refreezeCount + a.freezeCount), st -> st.refreezeCount + st.freezeCount > 0);
        sortTop(s.tempThawTop, new ArrayList<>(s.apps), (a, b) -> Integer.compare(b.tempThawCount, a.tempThawCount), st -> st.tempThawCount > 0);
        sortTop(s.benefitTop, new ArrayList<>(s.apps), (a, b) -> Long.compare(b.frozenMs, a.frozenMs), st -> st.frozenMs > 0 || st.freezeCount + st.refreezeCount > 0);
        return s;
    }

    private interface Cmp {
        int compare(AppStat a, AppStat b);
    }

    private interface Filter {
        boolean ok(AppStat st);
    }

    private static void sortTop(List<AppStat> out, List<AppStat> all, Cmp cmp, Filter filter) {
        List<AppStat> tmp = new ArrayList<>();
        for (AppStat st : all) {
            if (filter.ok(st)) {
                tmp.add(st);
            }
        }
        Collections.sort(tmp, (a, b) -> {
            int r = cmp.compare(a, b);
            if (r != 0) {
                return r;
            }
            return a.key.compareTo(b.key);
        });
        for (AppStat st : tmp) {
            out.add(st);
        }
    }

    private static AppStat newStat(String key) {
        AppStat st = new AppStat();
        st.key = key;
        st.pkg = packagePart(key);
        return st;
    }

    /**
     * 从诊断/手动命令原文里解析 pm 冻结/解冻命令并记入本地事件流水。
     * 用于 App 侧手动冻结、解冻、批量脚本（不走常驻通道时也能统计）。
     */
    public static void recordCommands(Context ctx, String commandText, int exitCode) {
        if (ctx == null || commandText == null || commandText.isEmpty() || exitCode != 0) {
            return;
        }
        try {
            String ch = "app";
            try {
                PrivShell.Mode m = PrivShell.peek();
                if (m != null) {
                    ch = String.valueOf(m).toLowerCase(Locale.US);
                }
            } catch (Throwable ignored) {
            }
            Pattern p = Pattern.compile("pm\\s+(disable-user|enable|suspend|unsuspend|disable|re-enable)\\b([^;\\n\\r]*)");
            Matcher m = p.matcher(commandText);
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (m.find()) {
                String verb = m.group(1);
                String rest = m.group(2) == null ? "" : m.group(2);
                String[] tokens = rest.trim().split("\\s+");
                String pkg = "";
                for (int i = tokens.length - 1; i >= 0; i--) {
                    String tok = tokens[i].replace("\\", "").replace("'", "").replace("\"", "").trim();
                    if (!tok.isEmpty() && !tok.startsWith("-")) {
                        pkg = tok;
                        break;
                    }
                }
                if (pkg.isEmpty() || pkg.contains("/") || pkg.startsWith("pm")) {
                    continue;
                }
                boolean freeze;
                if ("disable-user".equals(verb) || "disable".equals(verb) || "suspend".equals(verb)) {
                    freeze = true;
                } else if ("enable".equals(verb) || "unsuspend".equals(verb) || "re-enable".equals(verb)) {
                    freeze = false;
                } else {
                    continue;
                }
                if (!seen.add(pkg + "|" + (freeze ? "f" : "u"))) {
                    continue;
                }
                record(ctx, pkg, freeze ? ACTION_FREEZE : ACTION_UNFREEZE,
                        freeze ? "manual-freeze" : "manual-unfreeze", ch);
            }
        } catch (Throwable ignored) {
        }
    }

    public static String formatDuration(long ms) {
        if (ms <= 0L) {
            return "0 分钟";
        }
        long mins = Math.round(ms / 60000.0);
        if (mins < 1) {
            mins = 1;
        }
        long h = mins / 60;
        long m = mins % 60;
        if (h <= 0) {
            return m + " 分钟";
        }
        return m == 0 ? h + " 小时" : h + " 小时 " + m + " 分";
    }

    public static String formatDayLabel(long dayStartMs) {
        return new SimpleDateFormat("MM/dd", Locale.CHINA).format(new Date(dayStartMs));
    }
}