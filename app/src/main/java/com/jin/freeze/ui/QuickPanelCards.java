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
        startPolling(list, () -> sampleRunning(c, list, null, cpuMetric), cpuMetric ? 0 : 900);
        return list;
    }

    /** 轮询间隔：快面板本身是常驻小卡，3 秒一刷既能看出变化又不至于一直 su。 */
    private static final long POLL_MS = 3000;

    /**
     * 面板显示期间定时刷新；列表脱离窗口（面板收起/切换）后自动停，不留下后台轮询。
     * 上一轮还没回来就不叠加下一轮，避免 su 排队把面板拖慢。
     */
    private static void startPolling(final View anchor, final Runnable tick, final long staggerMs) {
        final boolean[] busy = {false};
        final int[] away = {0};
        final Runnable[] loop = new Runnable[1];
        loop[0] = () -> {
            if (!anchor.isAttachedToWindow()) {
                // 面板收起 / 切深浅重建时会短暂脱离窗口，一掉就 return 会让轮询永久停掉，
                // 表现为「不打开页面就不刷新」。连续 3 次不在窗口才真正停，避免留下后台轮询
                if (++away[0] > 2) {
                    return;
                }
            } else {
                away[0] = 0;
                if (!busy[0]) {
                    busy[0] = true;
                    tick.run();
                    anchor.postDelayed(() -> busy[0] = false, POLL_MS - 500);
                }
            }
            anchor.postDelayed(loop[0], POLL_MS);
        };
        tick.run();
        // 首帧立即给数据，后续按错峰偏移排下一轮，三张卡不会撞在同一时刻
        anchor.postDelayed(loop[0], POLL_MS + staggerMs);
    }

    /** 两帧 /proc/stat + 一次 ps，算每个 pid 的 CPU 增量，再按 uid 汇成应用。 */
    private static void sampleRunning(Context c, final LinearLayout list,
                                      final TextView stat, final boolean cpuMetric) {
        // 保留上一帧内容直到新数据回来：只有首次加载才显示「读取中…」，
        // 否则每 3 秒先清空再填一次，整块小卡会明显一闪一闪
        if (list.getChildCount() == 0) {
            list.addView(Ui.text(c, "读取中…", 10, Ui.TEXT_SECONDARY, false));
        }
        // 与搞机助手同一口径：六列（含 PPID、USER），按固定下标取 UID/RSS，避免进程名含空格时错列
        final String cmd = "echo '@@A'; grep '^cpu ' /proc/stat; cat /proc/[0-9]*/stat 2>/dev/null; "
                + "echo '@@B'; grep '^cpu ' /proc/stat; cat /proc/[0-9]*/stat 2>/dev/null; "
                + "echo '@@P'; ps -A -o PID,PPID,USER,UID,RSS,NAME 2>/dev/null; echo '@@E'";
        new Thread(() -> {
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
                // 同帧替换：不给中间留空白帧，视觉上不会闪
                list.removeAllViews();
                for (Row row : rows) {
                    list.addView(rowView(c, row));
                }
            });
        }, "qp-running").start();
    }

    private static List<Row> parseRunning(Context c, String raw, boolean cpuMetric) {
        List<Row> out = new ArrayList<>();
        String a = section(raw, "@@A", "@@B");
        String b = section(raw, "@@B", "@@P");
        String ps = section(raw, "@@P", "@@E");
        Snap sa = snap(a), sb = snap(b);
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
        return out.size() > ROWS ? new ArrayList<>(out.subList(0, ROWS)) : out;
    }

    private static final class Proc {
        int uid;
        long rss;
        double cpu;
        String name = "";
    }

    // ==================== 耗电审计 ====================

    public static View audit(Context c, Runnable openAll) {
        final LinearLayout list = contentBox(c);
        // 耗电审计再往后错 1800ms：三张卡轮流采样，互不抢 su
        startPolling(list, () -> sampleAudit(c, list, null), 1800);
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
                list.removeAllViews();
                for (Row row : rows) {
                    list.addView(rowView(c, row));
                }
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

    private static final class Snap {
        long total;
        long idle;
        final Map<Integer, Long> ticks = new HashMap<>();
    }

    private static Snap snap(String raw) {
        Snap s = new Snap();
        boolean saw = false;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.startsWith("cpu ")) {
                String[] f = t.split("\\s+");
                long sum = 0;
                for (int i = 1; i < f.length && i <= 8; i++) {
                    try {
                        sum += Long.parseLong(f[i]);
                    } catch (Exception ignored) {
                    }
                }
                s.total = sum;
                try {
                    s.idle = Long.parseLong(f[4]) + Long.parseLong(f[5]);
                } catch (Exception ignored) {
                }
                saw = true;
                continue;
            }
            int sp = t.indexOf(' ');
            int lp = t.lastIndexOf(')');
            if (sp < 0 || lp <= sp) {
                continue;
            }
            int pid;
            try {
                pid = Integer.parseInt(t.substring(0, sp));
            } catch (Exception e) {
                continue;
            }
            String[] f = t.substring(lp + 1).trim().split("\\s+");
            if (f.length < 13) {
                continue;
            }
            try {
                s.ticks.put(pid, Long.parseLong(f[11]) + Long.parseLong(f[12]));
                saw = true;
            } catch (Exception ignored) {
            }
        }
        return saw ? s : null;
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
