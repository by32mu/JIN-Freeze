package com.jin.freeze.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.ProcCpuInfo;
import com.jin.freeze.core.ProcStatCpu;
import com.jin.freeze.core.StatsStore;
import com.jin.freeze.core.SystemProcNames;
import com.jin.freeze.core.SystemUids;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 快面板里的两张小卡：正在运行 / 耗电审计。
 * 移植搞机助手首页右侧那张小卡的外观（小图标 + 名称 + 右侧数值），
 * 数据仍走凚自己的 PrivShell（root 优先、Shizuku 兜底），点整卡进半屏页看全部。
 */
public final class QuickPanelCards {

    /** 面板里先展示 6 条：快面板本身可滚动，条数太多会把下面的设置项顶出视野。 */
    private static final int ROWS = 6;
    private static final String METRIC_KEY = "qp_proc_metric";

    private QuickPanelCards() {
    }

    private static final class AppRef {
        String pkg = "";
        String label = "";
        Drawable icon;
    }

    private static final class Row {
        String key = "";
        String label = "";
        Drawable icon;
        String value = "";
    }

    // ==================== 正在运行 ====================

    /** 与搞机助手首页同款的小行：小图标 + 名称 + 右侧数值，按所选指标排序。 */
    public static View running(Context c, Runnable openAll, boolean cpuMetric) {
        final LinearLayout list = contentBox(c);
        // 面板开着的时候每 3 秒重新采一次（原来只在创建时采一次，看着像不刷新）。
        // CPU 与运存错峰 900ms，避免同一时刻三条 su 一起排队、后两张卡被拖住
        // 5 秒一刷足够（手机 CPU 占用不会 3 秒内翻天覆地），比原来少三分之一的采集次数
        startPolling(list, () -> {
            if (cpuMetric) {
                if (uidCputimeBlocked) {
                    // Shizuku 等受限通道读不到 uid_cputime：改走 /proc 增量
                    //（dumpsys cpuinfo 是系统缓存，好几分钟不更新，不能用）
                    sampleRunning(c, list, null, true);
                } else {
                    sampleUidCpu(c, list);
                }
            } else {
                sampleRunning(c, list, null, false);
            }
        }, cpuMetric ? 0 : 1200, RUNNING_POLL_MS);
        return list;
    }

    /** 挂在 anchor 上的标记，保证一个列表只跑一条轮询链。 */
    private static final Object POLL_TAG = new Object();


    /** 正在运行的轮询间隔（面板可见时）。 */
    private static final long RUNNING_POLL_MS = 3000;

    /**
     * 面板显示期间定时刷新；面板收起（视图脱离窗口）立刻停掉，等下一次挂上窗口再自己续上。
     *
     * <p>2026-12-11 性能口径：原来脱离窗口要「连挂 3 次」才停，也就是收起面板后还会多跑
     * 6~9 秒的 su 采集，这段时间面板已经看不见了，纯属白烧 CPU。现在改成一脱离就 removeCallbacks，
     * 挂回来时补一帧；屏幕熄掉时也不再采集（只是保持轻量的定时器）。
     */
    private static void startPolling(final View anchor, final Runnable tick,
                                     final long staggerMs, final long intervalMs) {
        Object tag = anchor.getTag();
        if (tag == POLL_TAG) {
            // 同一个列表已经有一条轮询链了，避免重复挂链把 CPU 翻倍
            return;
        }
        anchor.setTag(POLL_TAG);
        final boolean[] busy = {false};
        final boolean[] active = {true};
        final Runnable[] loop = new Runnable[1];
        loop[0] = () -> {
            if (!active[0]) {
                return;
            }
            if (!anchor.isAttachedToWindow()) {
                active[0] = false;
                return;
            }
            if (!interactive(anchor.getContext())) {
                // 熄屏：不起 shell，只留一个轻量定时器等亮屏
                anchor.postDelayed(loop[0], intervalMs);
                return;
            }
            if (!busy[0]) {
                busy[0] = true;
                tick.run();
                anchor.postDelayed(() -> busy[0] = false, Math.max(1200, intervalMs - 1200));
            }
            anchor.postDelayed(loop[0], intervalMs);
        };
        anchor.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(android.view.View v) {
                if (!active[0]) {
                    active[0] = true;
                    busy[0] = false;
                    tick.run();
                    anchor.postDelayed(loop[0], intervalMs);
                }
            }

            @Override
            public void onViewDetachedFromWindow(android.view.View v) {
                active[0] = false;
                anchor.removeCallbacks(loop[0]);
            }
        });
        tick.run();
        // 首帧立即给数据，后续按错峰偏移排下一轮，几张卡不会撞在同一时刻
        anchor.postDelayed(loop[0], intervalMs + staggerMs);
    }

    /** 屏幕是否亮着：熄屏后没人看卡片，别再反复 su 采样。 */
    private static boolean interactive(Context c) {
        try {
            android.os.PowerManager pm = (android.os.PowerManager)
                    c.getSystemService(Context.POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) {
            return true;
        }
    }

    /** 两帧 /proc/stat + 一次 ps，算每个 pid 的 CPU 增量，再按 uid 汇成应用。 */
    private static void sampleRunning(Context c, final LinearLayout list,
                                      final TextView stat, final boolean cpuMetric) {
        // 保留上一帧内容直到新数据回来：只有首次加载才显示「读取中…」，
        // 否则每 3 秒先清空再填一次，整块小卡会明显一闪一闪
        if (list.getChildCount() == 0) {
            list.addView(Ui.text(c, "读取中…", 10, Ui.TEXT_SECONDARY, false));
        }
        // 与搞机助手同一口径：六列（含 PPID、USER），按固定下标取 UID/RSS，避免进程名含空格时错列。
        // 2026-12-11 性能：第一次（或上一帧太旧）才连读两帧 proc 下的 stat；之后只读一帧，
        // 前半段用上一次的缓存。少一半 cat（每个 tick 少开销 ~1000 次文件打开），
        // 这是「面板开着 CPU 忽高忽低」的主要来源之一。
        // 运存卡根本不需要 CPU 增量（排序也用不上），只跑一次 ps 就够；
        // 原来两张卡都连读两遍 /proc/[0-9]*/stat，等于白扫两千次 proc 目录项
        final boolean needCpu = cpuMetric;
        final boolean reuse = needCpu && lastSnap != null
                && android.os.SystemClock.elapsedRealtime() - lastSnapAt < 15000;
        final String frame = "grep '^cpu ' /proc/stat; cat /proc/[0-9]*/stat 2>/dev/null; ";
        final String cmd = (needCpu
                ? (reuse ? "echo '@@B'; " : "echo '@@A'; " + frame + "echo '@@B'; ") + frame
                : "")
                + "echo '@@P'; ps -A -o PID,PPID,USER,UID,RSS,NAME 2>/dev/null; echo '@@E'";
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            final PrivShell.Result r = PrivShell.exec(cmd, 25);
            final String raw = r == null || r.out == null ? "" : r.out;
            final List<Row> rows = parseRunning(c, raw, cpuMetric);
            final boolean readFailed = raw.trim().isEmpty();
            android.app.Activity act = unwrap(c);
            if (act == null) {
                return;
            }
            act.runOnUiThread(() -> {
                if (!list.isAttachedToWindow()) {
                    return;
                }
                if (rows.isEmpty()) {
                    // 读取失败时保留上一帧，不把已有内容清成一行错误提示；
                    // 命令成功但过滤后没有第三方应用时，给中性提示，别误报「授权失败」
                    if (list.getChildCount() == 0) {
                        list.addView(Ui.text(c,
                                readFailed ? "读取失败，请检查授权" : "暂无应用占用记录",
                                10, Ui.TEXT_SECONDARY, false));
                    }
                    return;
                }
                // 原地更新（行数没变就不重建），避免每次刷新都重新测量整块小卡
                renderRows(c, list, rows);
            });
        }, "qp-running").start();
    }

    private static List<Row> parseRunning(Context c, String raw, boolean cpuMetric) {
        List<Row> out = new ArrayList<>();
        String a = section(raw, "@@A", "@@B");
        String b = section(raw, "@@B", "@@P");
        String ps = section(raw, "@@P", "@@E");
        // 复用了上一帧：命令里没有 @@A 段，直接用缓存
        Snap sb = snap(b);
        Snap sa = a.trim().isEmpty() ? lastSnap : snap(a);
        if (cpuMetric && sb.total > 0) {
            // 只有真读了 stat 的卡才更新缓存（运存卡只跑 ps，别把缓存冲掉）
            lastSnap = sb;
            lastSnapAt = android.os.SystemClock.elapsedRealtime();
        }
        long dTotal = (sa != null && sb != null) ? sb.total - sa.total : 0;
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        Map<Integer, Proc> procs = new HashMap<>();
        for (String line : ps.split("\n")) {
            // 与搞机助手同口径：最多切 6 段（第 6 段是含空格的进程名）
            String[] p = line.trim().split("\\s+", 6);
            if (p.length < 6) {
                continue;
            }
            int pid, uid;
            long rss;
            try {
                pid = Integer.parseInt(p[0]);
                uid = Integer.parseInt(p[3]);
                rss = Long.parseLong(p[4]);
            } catch (Exception e) {
                continue;
            }
            if (procs.containsKey(pid)) {
                continue;
            }
            Proc pr = new Proc();
            pr.uid = uid;
            pr.rss = Math.max(0, rss);
            pr.name = p[5].trim();
            if (sa != null && sb != null && sa.ticks.containsKey(pid)
                    && sb.ticks.containsKey(pid) && dTotal > 0) {
                long d = sb.ticks.get(pid) - sa.ticks.get(pid);
                pr.cpu = Math.max(0, 100.0 * d / dTotal * cores);
            }
            procs.put(pid, pr);
        }
        Map<String, Row> byKey = new HashMap<>();
        for (Proc p : procs.values()) {
            // 快面板小卡只列用户安装的应用：系统 uid 与内核线程交给半屏页的「全部」筛选。
            // 否则 CPU 卡会被 [rcu/os2]、sh(命令行)、system_server 这类进程占满，
            // 反查不到包名就变成一堆问号图标 + 「命令行」文字，一眼看不出谁在占资源。
            if (p.uid < 10000 || p.name.startsWith("[")) {
                continue;
            }
            AppRef ref = resolve(c, p.uid, p.name);
            String key = ref.pkg.isEmpty() ? p.name : ref.pkg;
            Row row = byKey.get(key);
            if (row == null) {
                row = new Row();
                row.key = key;
                row.label = ref.label;
                row.icon = ref.icon;
                byKey.put(key, row);
            }
            // CPU 用字符串累加会失真，这里直接按 proc 占比相加；内存直接求和
            if (cpuMetric) {
                double v = num(row.value) + p.cpu;
                row.value = String.format(Locale.US, "%.0f%%", v);
            } else {
                row.value = mem((long) num(row.value) + p.rss);
            }
        }
        out.addAll(byKey.values());
        final boolean metric = cpuMetric;
        Collections.sort(out, (x, y) -> metric
                ? Double.compare(num(y.value), num(x.value))
                : Long.compare((long) num(y.value), (long) num(x.value)));
        if (metric) {
            // 与 uid_cputime 快路径同一门槛（0.5%）：别让一串 0% 的活进程占满 6 行
            List<Row> kept = new ArrayList<>();
            for (Row r : out) {
                if (num(r.value) >= 0.5) {
                    kept.add(r);
                }
            }
            out = kept;
        }
        return out.size() > ROWS ? new ArrayList<>(out.subList(0, ROWS)) : out;
    }

    private static final class Proc {
        int uid;
        long rss;
        double cpu;
        String name = "";
    }

    // ---------- CPU 卡：按 uid 的累计 CPU（两个小文件就够） ----------

    /** 上一次渲染出来的 CPU 行：面板重新打开时先顶上，避免先看到「读取中…」。 */
    private static List<Row> lastCpuRows;

    /** 当前通道读不到 /proc/uid_cputime（Shizuku / shell 身份）：第一次探测到后改走 /proc 增量。 */
    private static volatile boolean uidCputimeBlocked;

    /** 上一次的 uid → 累计 CPU 微秒，以及当时的系统总 jiffies。 */
    private static Map<Integer, Long> lastUidUs;
    private static long lastTotalUs;

    /**
     * CPU 小卡：只读 {@code /proc/uid_cputime/show_uid_stat}（几千字节）和
     * {@code /proc/stat} 的第一行，两次小文件读取就能算出每个 uid 的 CPU 增量。
     *
     * <p>2026-12-11 实测：原来这张卡每次 tick 要 cat 一遍全部进程的 stat
     * （~1000 个文件、200KB）+ 一次 ps（又扫一遍 /proc），一条命令 0.3 秒 CPU，
     * 5 秒一次就是 6% 的单核占用——这正是「快面板一开 CPU 就高」的主因。
     * 换成 uid_cputime 后同样的 5 秒刷新只花几毫秒。
     */
    private static void sampleUidCpu(Context c, final LinearLayout list) {
        if (list.getChildCount() == 0) {
            // 面板重新打开时先用上一帧的行顶上：su / Shizuku 起进程要 100~600ms，
            // 这段时间停在「读取中…」最容易被感觉成「读得慢」
            if (lastCpuRows != null && !lastCpuRows.isEmpty()) {
                renderRows(c, list, lastCpuRows);
            } else {
                list.addView(Ui.text(c, "读取中…", 10, Ui.TEXT_SECONDARY, false));
            }
        }
        // 冷启动（页面刚起来、上一次缓存已过时）在同一条命令里连取两帧（中间 300ms），
        // 这样第一屏就有数据；稳态只取一帧，增量靠上一次缓存。以前冷启动要等下一轮 5 秒才出数。
        final boolean cold = lastUidUs == null
                || android.os.SystemClock.elapsedRealtime() - lastSnapAt > 60000;
        final String one = "cat /proc/uid_cputime/show_uid_stat 2>/dev/null; grep '^cpu ' /proc/stat; ";
        final String cmd = cold ? (one + "echo '@@M'; sleep 0.3; " + one) : one;
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            final PrivShell.Result r = PrivShell.exec(cmd, 12);
            final String raw = r == null || r.out == null ? "" : r.out;
            if (!ProcStatCpu.hasUidStat(raw)) {
                // uid_cputime 被 SELinux 挡住（Shizuku / 非 root 通道）：dumpsys cpuinfo 是系统缓存
                // （实测好几分钟才更新一次），拿它兜底就是整张卡「不刷新」；改成读 /proc 增量。
                uidCputimeBlocked = true;
                sampleRunning(c, list, null, true);
                return;
            }
            List<Row> rows = parseUidCpu(c, raw);
            if (rows.isEmpty()) {
                // 这一帧所有 uid 增量都低于阈值（全机几乎空闲）时退回 dumpsys 兜底，至少别空着
                rows = cpuinfoRows(c);
            }
            final List<Row> picked = rows;
            if (!picked.isEmpty()) {
                lastCpuRows = picked;
            }
            android.app.Activity act = unwrap(c);
            if (act == null) {
                return;
            }
            act.runOnUiThread(() -> {
                if (!list.isAttachedToWindow()) {
                    return;
                }
                if (picked.isEmpty()) {
                    if (list.getChildCount() == 0) {
                        list.addView(Ui.text(c,
                                raw.trim().isEmpty() ? "读取失败，请检查授权" : "暂无应用占用记录",
                                10, Ui.TEXT_SECONDARY, false));
                    }
                    return;
                }
                renderRows(c, list, picked);
            });
        }, "qp-cpu").start();
    }

    /**
     * 兜底采样：{@code dumpsys cpuinfo} 顶层每行就是「百分比 pid/包名」，直接按包名累加。
     * Shizuku / 无 root 通道也能读，实测 20ms 左右，比重扫 /proc 便宜得多。
     */
    private static List<Row> cpuinfoRows(Context c) {
        // 解析统一放在 core/ProcCpuInfo（正在运行页也用它），这里只负责拼成卡片行
        Map<String, Double> pct = ProcCpuInfo.read(8);
        List<Row> out = new ArrayList<>();
        for (Map.Entry<String, Double> e : pct.entrySet()) {
            AppRef ref = resolve(c, 999999, e.getKey());
            Row row = new Row();
            row.key = ref.pkg.isEmpty() ? e.getKey() : ref.pkg;
            row.label = ref.label;
            row.icon = ref.icon;
            row.value = Math.round(e.getValue()) + "%";
            out.add(row);
        }
        Collections.sort(out, (x, y) -> Double.compare(num(y.value), num(x.value)));
        return out.size() > ROWS ? new ArrayList<>(out.subList(0, ROWS)) : out;
    }

    /** uid_cputime 每行「uid: utime_us stime_us」，末行是 {@code cpu ...}。 */
    private static List<Row> parseUidCpu(Context c, String raw) {
        List<Row> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        Map<Integer, Long> cur = new HashMap<>();
        long[] total = new long[1];
        // 冷启动那一帧带 @@M 分隔：前半段是上一帧，用来立刻算出增量（不用等下一轮）
        int mark = raw.indexOf("@@M");
        Map<Integer, Long> prev;
        long[] prevTotal = new long[1];
        if (mark >= 0) {
            prev = new HashMap<>();
            parseUidBlock(raw.substring(0, mark), prev, prevTotal);
            parseUidBlock(raw.substring(mark + 3), cur, total);
        } else {
            prev = lastUidUs;
            prevTotal[0] = lastTotalUs;
            parseUidBlock(raw, cur, total);
        }
        long totalUs = total[0] * 10000L;
        lastUidUs = cur;
        lastTotalUs = totalUs;
        if (prev == null || prevTotal[0] <= 0 || totalUs <= prevTotal[0] * 10000L) {
            return out;
        }
        long dTotal = totalUs - prevTotal[0] * 10000L;
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        for (Map.Entry<Integer, Long> e : cur.entrySet()) {
            int uid = e.getKey();
            if (uid < 10000) {
                continue;
            }
            Long before = prev.get(uid);
            if (before == null) {
                continue;
            }
            double pct = 100.0 * (e.getValue() - before) / dTotal * cores;
            if (pct < 0.5) {
                continue;
            }
            AppRef ref = resolve(c, uid, "");
            if (ref.pkg.isEmpty()) {
                continue;
            }
            Row row = new Row();
            row.key = ref.pkg;
            row.label = ref.label;
            row.icon = ref.icon;
            row.value = Math.round(pct) + "%";
            out.add(row);
        }
        Collections.sort(out, (x, y) -> Double.compare(num(y.value), num(x.value)));
        return out.size() > ROWS ? new ArrayList<>(out.subList(0, ROWS)) : out;
    }

    /** 解析一段 uid_cputime 输出（uid 行 + 末行 cpu 汇总），total 里带回总 jiffies。 */
    private static void parseUidBlock(String raw, Map<Integer, Long> ticks, long[] total) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        final int n = raw.length();
        int i = 0;
        while (i < n) {
            int eol = raw.indexOf('\n', i);
            if (eol < 0) {
                eol = n;
            }
            int p = i;
            while (p < eol && raw.charAt(p) <= ' ') {
                p++;
            }
            if (p < eol) {
                char c0 = raw.charAt(p);
                if (c0 >= '0' && c0 <= '9') {
                    int q = p;
                    while (q < eol && raw.charAt(q) != ':') {
                        q++;
                    }
                    if (q < eol) {
                        int uid = (int) parseLong(raw, p, q);
                        long u = 0;
                        long st = 0;
                        int r = q + 1;
                        int idx = 0;
                        while (r < eol) {
                            while (r < eol && raw.charAt(r) == ' ') {
                                r++;
                            }
                            int b = r;
                            while (r < eol && raw.charAt(r) != ' ') {
                                r++;
                            }
                            if (r > b) {
                                if (idx == 0) {
                                    u = parseLong(raw, b, r);
                                } else if (idx == 1) {
                                    st = parseLong(raw, b, r);
                                    break;
                                }
                                idx++;
                            }
                        }
                        ticks.put(uid, u + st);
                    }
                } else if (raw.startsWith("cpu ", p)) {
                    int q = p + 3;
                    int idx = 0;
                    while (q < eol && idx < 8) {
                        while (q < eol && raw.charAt(q) == ' ') {
                            q++;
                        }
                        int b = q;
                        while (q < eol && raw.charAt(q) != ' ') {
                            q++;
                        }
                        if (q > b) {
                            total[0] += parseLong(raw, b, q);
                            idx++;
                        }
                    }
                }
            }
            i = eol + 1;
        }
    }

    // ==================== 统计数据 ====================

    /** 快面板·统计数据：今日冻结时长前 5 的应用；每打开一次面板读一次。 */
    public static View stats(Context c, Runnable openAll) {
        final LinearLayout list = contentBox(c);
        startOnce(list, () -> sampleStats(c, list), 0);
        return list;
    }

    private static void sampleStats(Context c, final LinearLayout list) {
        if (list.getChildCount() == 0) {
            list.addView(Ui.text(c, "读取中…", 10, Ui.TEXT_SECONDARY, false));
        }
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            final List<Row> rows = new ArrayList<>();
            try {
                StatsStore.Snapshot snap = StatsStore.load(c);
                if (snap != null && snap.today != null) {
                    int max = Math.min(5, snap.today.benefitTop.size());
                    for (int i = 0; i < max; i++) {
                        StatsStore.AppStat st = snap.today.benefitTop.get(i);
                        AppRef ref = resolvePkg(c, StatsStore.packagePart(st.key));
                        Row row = new Row();
                        row.key = st.key;
                        row.label = ref.label;
                        row.icon = ref.icon;
                        row.value = "压" + (st.freezeCount + st.refreezeCount)
                                + "次/解" + st.unfreezeCount + "次";
                        rows.add(row);
                    }
                }
            } catch (Throwable ignored) {
            }
            android.app.Activity act = unwrap(c);
            if (act == null) {
                return;
            }
            act.runOnUiThread(() -> {
                if (!list.isAttachedToWindow()) {
                    return;
                }
                if (rows.isEmpty()) {
                    list.removeAllViews();
                    list.addView(Ui.text(c, "今日暂无统计数据", 10, Ui.TEXT_SECONDARY, false));
                    return;
                }
                renderRows(c, list, rows);
            });
        }, "qp-stats").start();
    }

    private static AppRef resolvePkg(Context c, String pkg) {
        AppRef ref = new AppRef();
        ref.pkg = pkg == null ? "" : pkg;
        if (!ref.pkg.isEmpty()) {
            try {
                ApplicationInfo ai = c.getPackageManager().getApplicationInfo(
                        ref.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                ref.label = c.getPackageManager().getApplicationLabel(ai).toString();
                ref.icon = AppIconCache.load(c, ref.pkg, ai);
            } catch (Exception ignored) {
            }
        }
        if (ref.label == null || ref.label.isEmpty()) {
            ref.label = ref.pkg.isEmpty() ? "未知应用" : ref.pkg;
        }
        return ref;
    }

    // ==================== 耗电审计 ====================

    public static View audit(Context c, Runnable openAll) {
        final LinearLayout list = contentBox(c);
        // 2026-12-11 用户口径：不要再定时轮询——dumpsys alarm 一次要把所有闹钟 dump 成文本
        //（实测 ~1 秒 CPU），45 秒一刷就是常驻开销；这张卡的数据是「自开机累计」的唤醒次数，
        // 变化极慢，改成「每次进入面板刷一次」足够。错开 600ms，别和 CPU 卡同时起进程。
        startOnce(list, () -> sampleAudit(c, list, null), 600);
        return list;
    }

    /** 耗电审计：唤醒次数 + 醒来一共跑了多久：一次命令取 alarm stats 与 uid 进程名单，按唤醒排前 6 个。 */
    private static void sampleAudit(Context c, final LinearLayout list, final TextView stat) {
        // 同正在运行：保留上一帧，只有首次加载才显示「读取中…」，避免定时刷新时闪烁
        if (list.getChildCount() == 0) {
            list.addView(Ui.text(c, "读取中…", 10, Ui.TEXT_SECONDARY, false));
        }
        final String cmd = "echo '@@AL'; dumpsys alarm 2>/dev/null | sed -n '/Alarm Stats:/,$p'; "
                + "echo '@@PS'; ps -A -o UID,NAME 2>/dev/null; echo '@@E'";
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            PrivShell.Result r = PrivShell.exec(cmd, 25);
            final String raw = r == null ? "" : r.out;
            final List<Row> rows = parseAudit(c, raw);
            android.app.Activity act = unwrap(c);
            if (act == null) {
                return;
            }
            act.runOnUiThread(() -> {
                if (!list.isAttachedToWindow()) {
                    return;
                }
                if (rows.isEmpty()) {
                    // 过滤后没有第三方唤醒时给一句说明，已有内容则原样保留
                    if (list.getChildCount() == 0) {
                        list.addView(Ui.text(c, "暂无应用唤醒记录", 10, Ui.TEXT_SECONDARY, false));
                    }
                    return;
                }
                renderRows(c, list, rows);
            });
        }, "qp-audit").start();
    }

    /** Alarm Stats 包行：u0a336:com.tencent.mm +19s24ms running, 199 wakeups: */
    /** 两种格式都要认：数字 uid（1000:com.xxx）与 u0a336 形式。 */
    private static final java.util.regex.Pattern ALARM_PKG = java.util.regex.Pattern.compile(
            "^(u\\d+a\\d+|\\d+):(\\S+) \\+(.+?) running, (\\d+) wakeups:$");

    private static List<Row> parseAudit(Context c, String raw) {
        Map<Integer, Row> byUid = new HashMap<>();
        for (String line : section(raw, "@@AL", "@@PS").split("\n")) {
            java.util.regex.Matcher m = ALARM_PKG.matcher(line.trim());
            if (!m.matches()) {
                continue;
            }
            int uid;
            try {
                uid = uidOf(m.group(1));
            } catch (Exception e) {
                continue;
            }
            if (uid <= 0 || uid < 10000) {
                // 小卡只列用户安装的应用：系统共享 uid 全部留给耗电审计页，
                // 否则前 6 条会被系统进程占满，图标也只能拿进程名猜包
                continue;
            }
            int wakes = 0;
            try {
                wakes = Integer.parseInt(m.group(4));
            } catch (Exception ignored) {
            }
            if (wakes <= 0) {
                continue;
            }
            Row row = byUid.get(uid);
            if (row == null) {
                AppRef ref = resolve(c, uid, m.group(2));
                row = new Row();
                row.key = ref.pkg.isEmpty() ? "uid" + uid : ref.pkg;
                row.label = ref.label;
                row.icon = ref.icon;
                row.value = "";
                byUid.put(uid, row);
            }
            row.value = (row.value.isEmpty() ? "" : row.value + " · ")
                    + wakes + "次 / " + durationText(m.group(3));
        }
        List<Row> out = new ArrayList<>(byUid.values());
        Collections.sort(out, (x, y) -> Long.compare(wakeCount(y.value), wakeCount(x.value)));
        return out.size() > ROWS ? new ArrayList<>(out.subList(0, ROWS)) : out;
    }

    /** Alarm 原始时长（如 19s24ms）压成短文案。 */
    private static String durationText(String raw) {
        long ms = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+)(ms|s|m|h|d)").matcher(raw);
        while (m.find()) {
            long n = Long.parseLong(m.group(1));
            switch (m.group(2)) {
                case "d": ms += n * 86400000L; break;
                case "h": ms += n * 3600000L; break;
                case "m": ms += n * 60000L; break;
                case "s": ms += n * 1000L; break;
                default: ms += n; break;
            }
        }
        return PowerAuditActivity.fmtShort(ms);
    }

    private static long wakeCount(String value) {
        try {
            return Long.parseLong(value.split("次")[0].trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * u0a336 → 10336（用户 0 的第三方 appId 336，uid = 0*100000 + 10000 + 336）。
     * 漏掉 10000 会把所有第三方应用算成 uid 336（&lt;10000），于是全被当成系统共享 uid，
     * 显示成「系统进程」且图标反查错包——与耗电审计页 {@code PowerAuditActivity.uidOf} 保持同一口径。
     */
    private static int uidOf(String s) {
        if (s.startsWith("u") && s.indexOf('a') > 0) {
            int a = s.indexOf('a');
            return Integer.parseInt(s.substring(1, a)) * 100000
                    + 10000 + Integer.parseInt(s.substring(a + 1));
        }
        return Integer.parseInt(s.replace("u", ""));
    }

    // ==================== 设备电量 ====================

    /**
     * 设备电量小卡（2026-12-11 用户口径）：只显示电池温度、电压、功率、当前容量、满充估算。
     * 数据来自 {@link com.jin.freeze.core.BatteryRepo}（/sys/class/power_supply + BatteryManager），
     * 变了才刷新界面，30 秒一帧——电池这几项本来就跳得很慢。
     */
    public static View battery(Context c) {
        final LinearLayout list = contentBox(c);
        startPolling(list, () -> sampleBattery(c, list), 0, BATTERY_POLL_MS);
        return list;
    }

    /** 电池读数 5 秒一帧：电压/温度/电流跳得慢，但 30 秒一帧会显得「卡住不动」；
     *  CPU 温度那一条仍按 30 秒读一次（见 BatteryRepo 里的缓存）。 */
    private static final long BATTERY_POLL_MS = 3000;

    private static void sampleBattery(Context c, final LinearLayout list) {
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            final com.jin.freeze.core.BatteryRepo.Info info =
                    com.jin.freeze.core.BatteryRepo.read(c);
            final List<Row> rows = batteryRows(info);
            android.app.Activity act = unwrap(c);
            if (act == null) {
                return;
            }
            act.runOnUiThread(() -> {
                if (!list.isAttachedToWindow()) {
                    return;
                }
                // 只有五行、30 秒才刷一次，直接重建最省事，也不会有图标错位
                list.removeAllViews();
                for (Row r : rows) {
                    list.addView(batteryRowView(c, r));
                }
            });
        }, "qp-battery").start();
    }

    /** 五项，固定顺序：电池温度 / 电压 / 功率 / 当前容量 / 满充估算。 */
    private static List<Row> batteryRows(com.jin.freeze.core.BatteryRepo.Info info) {
        List<Row> out = new ArrayList<>();
        if (info == null || !info.ok) {
            Row err = new Row();
            err.key = "battery_err";
            err.label = "读取失败";
            err.value = info != null && info.error != null ? info.error : "请检查授权";
            out.add(err);
            return out;
        }
        out.add(batteryRow("电池温度", info.tempTenths > 0
                ? String.format(Locale.US, "%.1f ℃", info.tempC()) : "—", "temp"));
        out.add(batteryRow("电压", info.voltageUv > 0
                ? String.format(Locale.US, "%.2f V", info.voltageV()) : "—", "volt"));
        // 未充电（放电）显示负数：-0.4 W；充电显示正数：1.4 W（用户口径 2026-12-11）
        double watts = info.powerW();
        out.add(batteryRow("功率", info.charging
                ? String.format(Locale.US, "%.1f W", watts)
                : String.format(Locale.US, "-%.1f W", watts), "power"));
        // 「当前电量」按用户口径就是当前容量：charge_counter（µAh）→ mAh，没有就退回百分比
        long counter = info.chargeCounter > 0 ? info.chargeCounter : 0;
        String now = counter > 0
                ? (counter / 1000) + " mAh"
                : (info.capacity >= 0 ? info.capacity + "%" : "—");
        out.add(batteryRow("当前容量", now, "now"));
        out.add(batteryRow("满充估算", info.chargeFull > 0
                ? (info.chargeFull / 1000) + " mAh" : "—", "full"));
        // 循环次数放最后一行（用户口径 2026-12-11）：这个节点是 root-only，
        // 非 root / 仅 Shizuku 的机型读不到，就整行不显示（用户口径：非 root 模式下不显示循环次数）
        if (info.cycleCount > 0) {
            out.add(batteryRow("循环次数", info.cycleCount + " 次", "cycle"));
        }
        return out;
    }

    /** 电量行：左标签、右数值，和其他卡一样 10sp/9sp，但不带应用图标。 */
    private static View batteryRowView(Context c, Row row) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(c, 3), 0, Ui.dp(c, 3));
        TextView name = Ui.text(c, row.label, 10, Ui.TEXT_SECONDARY, false);
        name.setSingleLine(true);
        r.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = Ui.text(c, row.value, 9, Ui.BLUE, true);
        value.setSingleLine(true);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.leftMargin = Ui.dp(c, 4);
        r.addView(value, vp);
        return r;
    }

    private static Row batteryRow(String label, String value, String key) {
        Row row = new Row();
        row.key = key;
        row.label = label;
        row.value = value;
        return row;
    }

    // ==================== 公共小组件 ====================

    /** 标题行 + 数值 + 小列表；整卡点击进半屏页。 */
    /** 右侧承载区：只有内容列表，标题由快面板那行统一渲染（左标题、右内容，与关联应用同款）。 */
    private static LinearLayout contentBox(Context c) {
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return list;
    }

    /**
     * 渲染小卡列表：行数没变就原地改文字/图标，不再 removeAllViews 重建。
     * 每 5 秒把 6~8 行 View 全拆了重加，会连带触发测量、布局和图标重设，
     * 面板开着时那点「时高时低」的 CPU 有相当一部分来自这里。
     */
    /**
     * 「进入面板刷一次」：挂上窗口时跑一帧，之后不再定时；脱离窗口就把这次补刷撤掉，
     * 下次重新挂上（再次打开面板）再跑一次。给 dumpsys alarm 这种单次开销大的卡用。
     */
    private static void startOnce(final View anchor, final Runnable tick, final long delayMs) {
        if (anchor.getTag() == POLL_TAG) {
            return;
        }
        anchor.setTag(POLL_TAG);
        final boolean[] fired = {false};
        final Runnable run = () -> {
            if (!anchor.isAttachedToWindow()) {
                return;
            }
            fired[0] = true;
            tick.run();
        };
        anchor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (!fired[0]) {
                    anchor.postDelayed(run, delayMs);
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                anchor.removeCallbacks(run);
                fired[0] = false;
            }
        });
        anchor.postDelayed(run, delayMs);
    }

    private static void renderRows(Context c, LinearLayout list, List<Row> rows) {
        final int n = rows.size();
        if (n > 0 && list.getChildCount() == n) {
            boolean reusable = true;
            for (int i = 0; i < n; i++) {
                View v = list.getChildAt(i);
                if (!(v instanceof LinearLayout) || ((LinearLayout) v).getChildCount() < 3) {
                    reusable = false;
                    break;
                }
                LinearLayout rowView = (LinearLayout) v;
                TextView name = (TextView) rowView.getChildAt(1);
                TextView value = (TextView) rowView.getChildAt(2);
                Row row = rows.get(i);
                if (!TextUtils.equals(name.getText(), row.label)) {
                    name.setText(row.label);
                }
                if (!TextUtils.equals(value.getText(), row.value)) {
                    value.setText(row.value);
                }
                applyIcon(row, (ImageView) rowView.getChildAt(0));
            }
            if (reusable) {
                return;
            }
        }
        list.removeAllViews();
        for (Row row : rows) {
            list.addView(rowView(c, row));
        }
    }

    /** 图标只在这一行的应用换了才重设，避免每次刷新都 setImageDrawable。 */
    private static void applyIcon(Row row, ImageView icon) {
        if (icon == null) {
            return;
        }
        String key = "qp_icon:" + row.key;
        if (key.equals(icon.getTag())) {
            return;
        }
        if (row.icon != null) {
            icon.setImageDrawable(row.icon);
        } else {
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        icon.setTag(key);
    }

    private static View rowView(Context c, Row row) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(c, 3), 0, Ui.dp(c, 3));
        ImageView icon = new ImageView(c);
        if (row.icon != null) {
            icon.setImageDrawable(row.icon);
        } else {
            // 与列表页同一套图案：取不到图标就用系统默认应用图标，不另造问号
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        // 真裁切圆角（透明底、随尺寸自适应），与 AppFreezeActivity / FreezeListActivity 同口径
        int iconPx = Ui.dp(c, 18);
        android.graphics.drawable.GradientDrawable round =
                new android.graphics.drawable.GradientDrawable();
        round.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(Math.max(Ui.dp(c, 6), (int) (iconPx * 0.18f)));
        icon.setBackground(round);
        icon.setClipToOutline(true);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(
                iconPx, iconPx);
        ip.rightMargin = Ui.dp(c, 5);
        r.addView(icon, ip);
        TextView name = Ui.text(c, row.label, 10, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView value = Ui.text(c, row.value, 9, Ui.BLUE, true);
        value.setSingleLine(true);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.leftMargin = Ui.dp(c, 4);
        r.addView(value, vp);
        applyIcon(row, icon);
        return r;
    }

    /** uid → 包名/名称/图标，系统共享 uid 用中文化表，第三方按 uid 反查安装包。 */
    private static AppRef resolve(Context c, int uid, String procName) {
        AppRef ref = new AppRef();
        String name = procName == null ? "" : procName;
        if (uid > 0 && uid < 10000) {
            String label = SystemUids.name(uid);
            if (label == null) {
                label = SystemProcNames.of(name);
            }
            ref.label = label == null || label.isEmpty() ? "系统进程" : label;
            String base = name.contains(":") ? name.substring(0, name.indexOf(':')) : name;
            ref.pkg = base.contains(".") ? base : "";
        } else {
            ApplicationInfo ai = byUid(c).get(uid);
            if (ai != null) {
                ref.pkg = ai.packageName;
                try {
                    ref.label = c.getPackageManager().getApplicationLabel(ai).toString();
                } catch (Exception ignored) {
                }
            } else {
                // Alarm Stats 那行本身带包名；uid 反查不到（多用户 / 缓存未命中）时用它兜底，
                // 否则会退化成「应用 10336」且没有图标
                String base = name.contains(":") ? name.substring(0, name.indexOf(':')) : name;
                if (base.contains(".")) {
                    ref.pkg = base;
                    try {
                        ref.label = c.getPackageManager().getApplicationLabel(
                                c.getPackageManager().getApplicationInfo(base,
                                        PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString();
                    } catch (Exception ignored) {
                    }
                }
            }
            if (ref.label == null || ref.label.isEmpty()) {
                ref.label = name.isEmpty() ? "应用 " + uid : name;
            }
        }
        if (!ref.pkg.isEmpty()) {
            try {
                ref.icon = AppIconCache.load(c, ref.pkg,
                        c.getPackageManager().getApplicationInfo(ref.pkg,
                                PackageManager.MATCH_UNINSTALLED_PACKAGES));
            } catch (Exception ignored) {
            }
        }
        return ref;
    }

    private static volatile Map<Integer, ApplicationInfo> uidCache;

    private static Map<Integer, ApplicationInfo> byUid(Context c) {
        Map<Integer, ApplicationInfo> cache = uidCache;
        if (cache != null) {
            return cache;
        }
        Map<Integer, ApplicationInfo> out = new HashMap<>();
        try {
            for (PackageInfo pi : c.getPackageManager()
                    .getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null || ai.uid < 10000) {
                    continue;
                }
                ApplicationInfo old = out.get(ai.uid);
                if (old == null || old.packageName.length() > ai.packageName.length()) {
                    out.put(ai.uid, ai);
                }
            }
        } catch (Exception ignored) {
        }
        uidCache = out;
        return out;
    }

    // ==================== 小工具 ====================

    /** 上一帧的 CPU 采样：稳态下只读一帧 proc stat，另一半拿它补。 */
    private static Snap lastSnap;
    private static long lastSnapAt;

    private static final class Snap {
        long total;
        long idle;
        final Map<Integer, Long> ticks = new HashMap<>();
    }

    private static Snap snap(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        // 2026-12-11 性能：这里原来是 raw.split("\n") + 每行 split("\\s+") 的正则解析，
        // 一次要处理近两千行、20 万个字符，正则匹配是面板开着时 app 自己那部分 CPU 的大头。
        // 改成手写游标扫描，不建中间数组、不编译正则。
        Snap s = new Snap();
        boolean saw = false;
        final int n = raw.length();
        int i = 0;
        while (i < n) {
            int eol = raw.indexOf('\n', i);
            if (eol < 0) {
                eol = n;
            }
            int p = i;
            while (p < eol && raw.charAt(p) <= ' ') {
                p++;
            }
            if (p < eol) {
                char c0 = raw.charAt(p);
                if (c0 == 'c' && raw.startsWith("cpu ", p)) {
                    long sum = 0;
                    long idle = 0;
                    int q = p + 3;
                    int idx = 0;
                    while (q < eol) {
                        while (q < eol && raw.charAt(q) == ' ') {
                            q++;
                        }
                        int st = q;
                        while (q < eol && raw.charAt(q) != ' ') {
                            q++;
                        }
                        if (q > st) {
                            long v = parseLong(raw, st, q);
                            if (idx < 8) {
                                sum += v;
                            }
                            if (idx == 3 || idx == 4) {
                                idle += v;
                            }
                            idx++;
                        }
                    }
                    s.total = sum;
                    s.idle = idle;
                    saw = true;
                } else if (c0 >= '0' && c0 <= '9') {
                    int q = p;
                    while (q < eol && raw.charAt(q) != ' ') {
                        q++;
                    }
                    int pid = (int) parseLong(raw, p, q);
                    // comm 里可能有空格和括号，取这一行最后一个 ')' 之后才是字段区
                    int lp = -1;
                    for (int k = eol - 1; k > q; k--) {
                        if (raw.charAt(k) == ')') {
                            lp = k;
                            break;
                        }
                    }
                    if (lp < 0) {
                        i = eol + 1;
                        continue;
                    }
                    long utime = 0;
                    long stime = 0;
                    int r = lp + 1;
                    int idx = 0;
                    while (r < eol) {
                        while (r < eol && raw.charAt(r) == ' ') {
                            r++;
                        }
                        int st = r;
                        while (r < eol && raw.charAt(r) != ' ') {
                            r++;
                        }
                        if (r > st) {
                            if (idx == 11) {
                                utime = parseLong(raw, st, r);
                            } else if (idx == 12) {
                                stime = parseLong(raw, st, r);
                                break;
                            }
                            idx++;
                        }
                    }
                    if (pid > 0) {
                        s.ticks.put(pid, utime + stime);
                        saw = true;
                    }
                }
            }
            i = eol + 1;
        }
        return saw ? s : null;
    }

    /** 不带正则、不建子串的整数解析：面板轮询时按毫秒算，这里省下来的都是实打实的。 */
    private static long parseLong(String s, int from, int to) {
        long v = 0;
        int i = from;
        boolean neg = false;
        if (i < to && (s.charAt(i) == '-' || s.charAt(i) == '+')) {
            neg = s.charAt(i) == '-';
            i++;
        }
        for (; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            v = v * 10 + (c - '0');
        }
        return neg ? -v : v;
    }

    private static String section(String raw, String from, String to) {
        if (raw == null) {
            return "";
        }
        int a = raw.indexOf(from);
        if (a < 0) {
            return "";
        }
        a = raw.indexOf('\n', a);
        if (a < 0) {
            return "";
        }
        int b = to == null ? raw.length() : raw.indexOf(to, a);
        if (b < 0) {
            b = raw.length();
        }
        return raw.substring(a, b);
    }

    private static String mem(long kb) {
        if (kb <= 0) {
            return "0 KB";
        }
        if (kb < 1024) {
            return kb + " KB";
        }
        if (kb < 1024 * 1024) {
            return String.format(Locale.US, "%.0f M", kb / 1024.0);
        }
        return String.format(Locale.US, "%.1f G", kb / 1048576.0);
    }

    /** 从 "34m15s" / "1h20m" 里取数值，内存从 "512 M" 里取数值。 */
    private static double num(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        String t = s.replace("%", "").replace(" ", "");
        try {
            if (t.endsWith("ms")) {
                return Double.parseDouble(t.substring(0, t.length() - 2));
            }
            if (t.endsWith("s")) {
                return Double.parseDouble(t.substring(0, t.length() - 1));
            }
            if (t.endsWith("m")) {
                return Double.parseDouble(t.substring(0, t.length() - 1)) * 60;
            }
            if (t.endsWith("h")) {
                return Double.parseDouble(t.substring(0, t.length() - 1)) * 3600;
            }
            if (t.endsWith("KB")) {
                return Double.parseDouble(t.substring(0, t.length() - 2));
            }
            if (t.endsWith("M")) {
                return Double.parseDouble(t.substring(0, t.length() - 1)) * 1024;
            }
            if (t.endsWith("G")) {
                return Double.parseDouble(t.substring(0, t.length() - 1)) * 1048576;
            }
            return Double.parseDouble(t);
        } catch (Exception e) {
            return 0;
        }
    }

    private static android.app.Activity unwrap(Context c) {
        while (c instanceof android.content.ContextWrapper) {
            if (c instanceof android.app.Activity) {
                return (android.app.Activity) c;
            }
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return c instanceof android.app.Activity ? (android.app.Activity) c : null;
    }
}
