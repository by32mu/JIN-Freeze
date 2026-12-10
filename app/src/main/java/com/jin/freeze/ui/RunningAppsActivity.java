package com.jin.freeze.ui;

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

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SystemProcNames;
import com.jin.freeze.core.SystemUids;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 正在运行：按 uid 汇总当前有进程在跑的应用/系统服务，按占用内存从高到低排。
 *
 * <p>数据来自一次 {@code ps -A -o PID,UID,RSS,NAME}：同 uid 的多个进程合成一行，
 * 行内显示进程数与内存合计。系统共享 uid（&lt;10000）用系统服务名，不拿某个包名顶账。
 *
 * <p>只读页面：不做结束进程这类高风险操作；要处理某个应用时，
 * 可以直接把它加入冻结列表，后续由凚的名单统一管理。
 */
public class RunningAppsActivity extends JinPanelActivity {

    /** 与搞机助手同一口径：六列，按固定下标取 UID/RSS，进程名含空格也不错列。 */
    private static final String CMD = "ps -A -o PID,PPID,USER,UID,RSS,NAME";
    /** CPU 口径要两帧 /proc/stat 求增量，和 ps 塞进同一条命令一次取回。 */
    /** 诊断包会原样跑这条命令做段级自检，别在别处另抄一份。 */
    public static final String CMD_CPU =
            "echo '@@A'; grep '^cpu ' /proc/stat; cat /proc/[0-9]*/stat 2>/dev/null; "
            + "echo '@@B'; grep '^cpu ' /proc/stat; cat /proc/[0-9]*/stat 2>/dev/null; "
            + "echo '@@P'; " + CMD + " 2>/dev/null; echo '@@E'";

    private static final class Proc {
        int pid;
        String name = "";
        long rssKb;
        double cpu;
    }

    private static final class Entry {
        int uid;
        String pkg = "";
        String label = "";
        boolean system;
        long rssKb;
        double cpu;
        int procCount;
        Drawable icon;
        final List<Proc> procs = new ArrayList<>();
    }

    private final List<Entry> all = new ArrayList<>();
    private LinearLayout listBox;
    private TextView summaryView;
    private boolean loading;
    /** 是否已经拿到过第一帧数据：只有首帧才显示「正在读取…」，之后轮询不闪。 */
    private boolean loadedOnce;
    /** 后台线程算好的统计文案，交给主线程一次性贴上去。 */
    private String summaryText = "";
    /** 排序口径：false = 运存（默认），true = CPU。设置页「正在运行列表」两种都能看。 */
    private boolean sortByCpu;
    private TextView sortChip;
    /** 范围筛选：0 全部、1 仅系统、2 仅第三方；点胶囊依次切换。 */
    private int scope;
    /** 搜索关键词（小写）：匹配应用名、包名或 uid。 */
    private String query = "";
    /** 标题栏搜索入口（放大镜 ↔ 输入框）；没有标题栏时为 null。 */
    private PanelSearchBar searchBar;
    private TextView filterChip;

    /** 范围筛选选项：胶囊点开才出现；「用户」即第三方应用，与标签页的叫法一致。 */
    private static final String[] SCOPE_LABELS = {"全部", "系统", "用户"};
    /** 排序口径选项：运存 / CPU。 */
    private static final String[] SORT_LABELS = {"运存", "CPU"};

    /** 页面打开期间持续采样：与快面板同一口径，数据实时但不清空中间帧。 */
    private static final long POLL_MS = 3000;
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || listBox == null) {
                return;
            }
            if (!loading) {
                load();
            }
            listBox.postDelayed(this, POLL_MS);
        }
    };

    @Override
    protected void onDestroy() {
        if (listBox != null) {
            listBox.removeCallbacks(poll);
        }
        super.onDestroy();
    }

    /** 搜索框开着时，返回键先收搜索，不关页面。 */
    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.onBack()) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        // 宽度刚好盖住全屏首页的搜索框：搜索框左右各留 21dp，弹窗同款宽度即可齐平
        // （默认居中卡片 min(86%屏宽,340dp) 偏窄，盖不住搜索框）。
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        setPanelTitle("正在运行");
        // 标题栏右上角的放大镜（与「创建快捷方式」页同一套）：点开就地换成搜索框
        searchBar = PanelSearchBar.install(this, q -> {
            query = q == null ? "" : q.toLowerCase(java.util.Locale.US);
            render();
        });

        summaryView = Ui.text(this, "正在读取进程…", 12, Ui.TEXT_SECONDARY, false);
        summaryView.setLineSpacing(Ui.dp(this, 2), 1f);
        body.addView(summaryView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 4);
        tlp.bottomMargin = Ui.dp(this, 2);
        // 与耗电审计同一套：切换标签（带胶囊）在左，点胶囊才展开选项
        filterChip = chip("全部 ▾");
        filterChip.setOnClickListener(v -> Ui.showChipMenu(filterChip, SCOPE_LABELS, scope, i -> {
            scope = i;
            filterChip.setText(SCOPE_LABELS[i] + " ▾");
            render();
        }));
        tools.addView(filterChip);

        sortChip = chip("运存 ▾");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(this, 8);
        sortChip.setOnClickListener(v -> Ui.showChipMenu(sortChip, SORT_LABELS,
                sortByCpu ? 1 : 0, i -> {
                    sortByCpu = i == 1;
                    sortChip.setText(SORT_LABELS[i] + " ▾");
                    if (!loading) {
                        load();
                    }
                }));
        tools.addView(sortChip, slp);
        // 不用手动刷新：页面打开期间每 3 秒自动采一帧，右上角不再放「刷新」
        body.addView(tools, tlp);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(listBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView note = Ui.text(this,
                "按 uid 汇总，同一应用的多条进程合成一行；系统共享 uid 里跑着多个服务，"
                        + "不能算到某一个应用头上。内存是该 uid 下所有进程的常驻合计。",
                11, Ui.TEXT_SECONDARY, false);
        note.setLineSpacing(Ui.dp(this, 3), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(this, 10);
        body.addView(note, nlp);

        load();
        // 打开期间每 3 秒自动刷新，不再只有「打开那一刻 / 手动点刷新」才有数据
        listBox.postDelayed(poll, POLL_MS);
    }

    /** 切换标签胶囊：与耗电审计页同款 bg_btn_soft 圆角底。 */
    private TextView chip(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setBackgroundResource(R.drawable.bg_btn_soft);
        int px = Ui.dp(this, 12);
        int py = Ui.dp(this, 6);
        t.setPadding(px, py, px, py);
        return t;
    }

    private void load() {
        loading = true;
        // 自动轮询时保留上一帧统计文字，不清成「正在读取进程…」，避免每 3 秒闪一下
        if (summaryView != null && !loadedOnce) {
            summaryView.setText("正在读取进程…");
        }
        new Thread(() -> {
            List<Entry> list = read();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loading = false;
                loadedOnce = true;
                all.clear();
                all.addAll(list);
                if (summaryView != null) {
                    summaryView.setText(summaryText);
                }
                render();
            });
        }, "jin-running").start();
    }

    private List<Entry> read() {
        // 两种口径共用一套命令：CPU 口径顺带取两帧 /proc/stat，运存口径只用 ps 段
        PrivShell.Result r = PrivShell.exec(CMD_CPU, 25);
        String all = r == null || r.out == null ? "" : r.out;
        if (all.trim().isEmpty()) {
            summaryText = "读取失败：没有返回进程列表";
            return new ArrayList<>();
        }
        String out = section(all, "@@P", "@@E");
        if (out.trim().isEmpty()) {
            out = all;
        }
        // pid → CPU%：两帧 /proc/stat 的 utime+stime 增量
        Map<Integer, Double> cpuOf = new HashMap<>();
        if (sortByCpu) {
            Snap a = snap(section(all, "@@A", "@@B"));
            Snap b = snap(section(all, "@@B", "@@P"));
            if (a != null && b != null && b.total > a.total) {
                long d = b.total - a.total;
                int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
                for (Map.Entry<Integer, Long> e : b.ticks.entrySet()) {
                    Long prev = a.ticks.get(e.getKey());
                    if (prev == null || e.getValue() <= prev) {
                        continue;
                    }
                    cpuOf.put(e.getKey(), 100.0 * (e.getValue() - prev) / d * cores);
                }
            }
        }
        Map<Integer, Entry> byUid = new HashMap<>();
        int totalProc = 0;
        long totalRss = 0;
        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) {
                continue;
            }
            // 六列：PID PPID USER UID RSS NAME；最多切 6 段，第 6 段是含空格的进程名
            String[] p = line.split("\\s+", 6);
            if (p.length < 6) {
                continue;
            }
            int pid;
            int uid;
            long rss;
            try {
                pid = Integer.parseInt(p[0]);      // PID：表头这一列不是数字，直接跳过
                uid = Integer.parseInt(p[3]);
                rss = Long.parseLong(p[4]);
            } catch (NumberFormatException e) {
                continue;
            }
            if (uid < 0) {
                continue;
            }
            Entry e = byUid.get(uid);
            if (e == null) {
                e = new Entry();
                e.uid = uid;
                byUid.put(uid, e);
            }
            Proc proc = new Proc();
            proc.pid = pid;
            proc.name = p[5].trim();
            proc.rssKb = Math.max(0, rss);
            Double cpu = cpuOf.get(pid);
            proc.cpu = cpu == null ? 0 : cpu;
            e.procs.add(proc);
            e.procCount++;
            e.rssKb += proc.rssKb;
            e.cpu += proc.cpu;
            totalProc++;
            totalRss += proc.rssKb;
        }

        List<Entry> list = new ArrayList<>(byUid.values());
        resolve(list);
        Collections.sort(list, sortByCpu
                ? (a, b) -> Double.compare(b.cpu, a.cpu)
                : (a, b) -> Long.compare(b.rssKb, a.rssKb));

        summaryText = sortByCpu
                ? String.format(Locale.US, "%d 个应用与服务 · %d 个进程 · CPU 合计 %.0f%%",
                list.size(), totalProc, totalCpu(list))
                : String.format(Locale.US, "%d 个应用与服务 · %d 个进程 · 内存合计 %s",
                list.size(), totalProc, mem(totalRss));
        return list;
    }

    private static double totalCpu(List<Entry> list) {
        double sum = 0;
        for (Entry e : list) {
            sum += e.cpu;
        }
        return sum;
    }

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

    /** uid → 应用名/图标；系统共享 uid 用服务名，图标借同 uid 下的真实应用。 */
    private void resolve(List<Entry> list) {
        PackageManager pm = getPackageManager();
        Map<Integer, ApplicationInfo> byUid = new HashMap<>();
        try {
            for (PackageInfo pi : pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                ApplicationInfo ai = pi.applicationInfo;
                if (ai == null || ai.uid < 0) {
                    continue;
                }
                ApplicationInfo old = byUid.get(ai.uid);
                if (old == null || old.packageName.length() > ai.packageName.length()) {
                    byUid.put(ai.uid, ai);
                }
            }
        } catch (Exception ignored) {
        }

        for (Entry e : list) {
            if (e.uid > 0 && e.uid < 10000) {
                e.system = true;
                String label = SystemUids.name(e.uid);
                if (label == null) {
                    label = nameFromProcs(pm, e.procs);
                }
                e.label = label != null ? label : "系统进程";
                if (e.procCount == 1) {
                    String base = baseName(e.procs.get(0).name);
                    e.pkg = base.contains(".") ? base : "";
                }
                String iconPkg = e.pkg;
                if (iconPkg.isEmpty() && e.uid != 1000 && e.uid != 2000 && e.uid != 9999) {
                    iconPkg = iconPackage(pm, e.procs);
                }
                if (!iconPkg.isEmpty()) {
                    try {
                        ApplicationInfo ai = pm.getApplicationInfo(iconPkg,
                                PackageManager.MATCH_UNINSTALLED_PACKAGES);
                        e.icon = AppIconCache.load(this, iconPkg, ai);
                    } catch (Exception ignored) {
                    }
                }
                continue;
            }
            ApplicationInfo ai = byUid.get(e.uid);
            if (ai != null) {
                e.pkg = ai.packageName;
                try {
                    e.label = pm.getApplicationLabel(ai).toString();
                } catch (Exception ignored) {
                }
                e.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                try {
                    e.icon = AppIconCache.load(this, e.pkg, ai);
                } catch (Exception ignored) {
                }
            }
            if (e.label == null || e.label.isEmpty()) {
                String fromProc = nameFromProcs(pm, e.procs);
                if (fromProc != null) {
                    e.label = fromProc;
                } else {
                    e.label = e.procs.isEmpty() ? "未知进程" : baseName(e.procs.get(0).name);
                    e.system = true;
                }
            }
        }
    }

    private static String nameFromProcs(PackageManager pm, List<Proc> procs) {
        if (procs == null || procs.isEmpty()) {
            return null;
        }
        for (Proc p : procs) {
            String t = SystemProcNames.of(baseName(p.name));
            if (!t.isEmpty()) {
                return t;
            }
        }
        for (Proc p : procs) {
            String base = baseName(p.name);
            if (!base.contains(".")) {
                continue;
            }
            try {
                ApplicationInfo ai = pm.getApplicationInfo(base,
                        PackageManager.MATCH_UNINSTALLED_PACKAGES);
                String label = pm.getApplicationLabel(ai).toString();
                if (label != null && !label.isEmpty()) {
                    return label;
                }
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static String baseName(String n) {
        if (n == null) {
            return "";
        }
        int c = n.indexOf(':');
        return c > 0 ? n.substring(0, c) : n;
    }

    private static String iconPackage(PackageManager pm, List<Proc> procs) {
        if (procs == null || procs.isEmpty()) {
            return "";
        }
        String fallback = "";
        for (Proc p : procs) {
            String base = baseName(p.name);
            if (!base.startsWith("com.")) {
                continue;
            }
            try {
                pm.getApplicationInfo(base, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            } catch (Exception e) {
                continue;
            }
            if (base.startsWith("com.android.")) {
                return base;
            }
            if (fallback.isEmpty()) {
                fallback = base;
            }
        }
        return fallback;
    }

    // ==================== 列表 ====================

    private void render() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        if (all.isEmpty()) {
            TextView empty = Ui.text(this, "没有读到运行中的进程", 12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 20));
            listBox.addView(empty);
            return;
        }
        int shownCount = 0;
        for (Entry e : all) {
            // 系统 / 第三方筛选：系统共享 uid 一律算系统
            if (scope == 1 && !e.system) {
                continue;
            }
            if (scope == 2 && e.system) {
                continue;
            }
            // 搜索：应用名 / 包名 / uid 任一命中即可（与耗电审计同一口径）
            if (!query.isEmpty()) {
                String label = e.label == null ? "" : e.label.toLowerCase(java.util.Locale.US);
                String pkg = e.pkg == null ? "" : e.pkg.toLowerCase(java.util.Locale.US);
                if (!label.contains(query) && !pkg.contains(query)
                        && !String.valueOf(e.uid).equals(query)) {
                    continue;
                }
            }
            listBox.addView(entryRow(e));
            shownCount++;
        }
        if (shownCount == 0) {
            TextView empty = Ui.text(this, !query.isEmpty() ? "没有匹配的应用"
                            : (scope == 1 ? "没有运行中的系统应用"
                            : (scope == 2 ? "没有运行中的用户应用" : "没有运行中的进程")),
                    12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 20));
            listBox.addView(empty);
        }
    }

    private View entryRow(final Entry e) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);

        ImageView icon = new ImageView(this);
        if (e.icon != null) {
            icon.setImageDrawable(e.icon);
        } else {
            icon.setImageDrawable(defaultIcon());
        }
        // 与列表页 / 快面板同一套真裁切圆角：透明底，不额外加白卡片
        int iconPx = Ui.dp(this, 32);
        android.graphics.drawable.GradientDrawable round =
                new android.graphics.drawable.GradientDrawable();
        round.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(Math.max(Ui.dp(this, 6), (int) (iconPx * 0.18f)));
        icon.setBackground(round);
        icon.setClipToOutline(true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                iconPx, iconPx);
        ilp.rightMargin = Ui.dp(this, 12);
        row.addView(icon, ilp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.text(this, e.label, 14, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        TextView sub = Ui.text(this, subText(e), 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 3), 0, 0);
        left.addView(sub);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右侧数值跟着当前口径：CPU 态显示占比，运存态显示内存。
        // 只留一行数值、不套白色胶囊，避免每行右边鼓一个白底块
        TextView badge = Ui.text(this, sortByCpu
                ? String.format(Locale.US, "%.0f%%", e.cpu) : mem(e.rssKb),
                13, Ui.BLUE, true);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = Ui.dp(this, 8);
        bl.rightMargin = Ui.dp(this, 2);
        row.addView(badge, bl);

        row.setOnClickListener(v -> showDetail(e));
        return row;
    }

    private Drawable defaultIcon() {
        try {
            return getPackageManager().getDefaultActivityIcon();
        } catch (Exception e) {
            return androidx.core.content.ContextCompat.getDrawable(this,
                    android.R.drawable.sym_def_app_icon);
        }
    }

    private static String subText(Entry e) {
        StringBuilder sb = new StringBuilder();
        if (e.system && !e.label.contains("系统")) {
            sb.append("系统 · ");
        }
        sb.append(e.procCount).append(" 个进程");
        if (e.procCount == 1 && !e.procs.isEmpty()) {
            sb.append(" · ").append(e.procs.get(0).name);
        }
        return sb.toString();
    }

    private void showDetail(final Entry e) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 18);
        content.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 4));

        content.addView(Ui.text(this, e.label, 16, Ui.TEXT_PRIMARY, true));
        String detail = !e.pkg.isEmpty() ? e.pkg
                : (e.system ? "系统共享 uid " + e.uid : "uid " + e.uid);
        TextView sub = Ui.text(this, detail, 11, Ui.TEXT_SECONDARY, false);
        sub.setTextIsSelectable(true);
        sub.setPadding(0, Ui.dp(this, 4), 0, 0);
        content.addView(sub);

        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f)));
        ll.topMargin = Ui.dp(this, 10);
        ll.bottomMargin = Ui.dp(this, 4);
        content.addView(line, ll);

        content.addView(detailRow("内存合计", mem(e.rssKb)));
        content.addView(detailRow("CPU 占用", String.format(Locale.US, "%.1f%%", e.cpu)));
        content.addView(detailRow("进程数", e.procCount + " 个"));

        if (!e.procs.isEmpty()) {
            TextView head = Ui.text(this, "进程明细", 12, Ui.BLUE, true);
            head.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 2));
            content.addView(head);
            List<Proc> rows = new ArrayList<>(e.procs);
            Collections.sort(rows, (a, b) -> Long.compare(b.rssKb, a.rssKb));
            int max = Math.min(rows.size(), 12);
            for (int i = 0; i < max; i++) {
                Proc p = rows.get(i);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
                TextView n = Ui.text(this, p.name, 12, Ui.TEXT_PRIMARY, false);
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                row.addView(n, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView v = Ui.text(this, mem(p.rssKb), 11, Ui.TEXT_SECONDARY, false);
                row.addView(v);
                content.addView(row);
            }
            if (rows.size() > max) {
                content.addView(Ui.text(this, "还有 " + (rows.size() - max) + " 个进程未显示",
                        11, Ui.TEXT_SECONDARY, false));
            }
        }

        final boolean joinable = !e.pkg.isEmpty() && e.uid >= 10000;
        final boolean inList = joinable && FreezeListStore.contains(this, e.pkg);

        java.util.List<JinInfoDialog.Action> actions = new java.util.ArrayList<>();
        actions.add(new JinInfoDialog.Action("返回", null));
        if (joinable) {
            // 文案按用户口径（2026-12-10）：「关闭」其实是强制停止这个应用，写成「强制停止」；
            // 「加入列表」写明是加到哪张表
            actions.add(new JinInfoDialog.Action("强制停止", () -> forceStop(e.pkg)));
            actions.add(new JinInfoDialog.Action(inList ? "移出列表" : "添加到冻结列表", () -> {
                if (inList) {
                    FreezeListStore.remove(this, e.pkg);
                    JinToast.show(this, "已移出冻结列表");
                } else {
                    boolean added = FreezeListStore.add(this, e.pkg);
                    JinToast.show(this, added ? "已加入冻结列表" : "已经在列表里了");
                }
            }, true));
        }
        showDetailOverCard(content, actions.toArray(new JinInfoDialog.Action[0]));
    }

    /** 强制停止：与系统「强行停止」同一条命令。 */
    private void forceStop(final String pkg) {
        JinToast.show(this, "正在关闭「" + pkg + "」…");
        new Thread(() -> {
            PrivShell.Result r = PrivShell.exec("am force-stop " + pkg, 15);
            runOnUiThread(() -> JinToast.show(this,
                    r != null && r.code == 0 ? "已强制停止" : "关闭失败，请检查授权"));
        }).start();
    }

    private View detailRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        row.addView(Ui.text(this, label, 13, Ui.TEXT_SECONDARY, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = Ui.text(this, value, 13, Ui.TEXT_PRIMARY, false);
        v.setGravity(Gravity.END);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vl.leftMargin = Ui.dp(this, 12);
        row.addView(v, vl);
        return row;
    }

    /** 内存口径：与系统设置一致，KB → M/G，保留一位小数。 */
    private static String mem(long kb) {
        if (kb <= 0) {
            return "—";
        }
        if (kb < 1024) {
            return kb + " KB";
        }
        if (kb < 1024 * 1024) {
            return String.format(Locale.US, "%.0f M", kb / 1024.0);
        }
        return String.format(Locale.US, "%.1f G", kb / 1024.0 / 1024.0);
    }
}
