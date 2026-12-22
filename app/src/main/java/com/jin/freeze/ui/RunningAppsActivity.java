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
import com.jin.freeze.core.ProcCpuInfo;
import com.jin.freeze.core.ProcStatCpu;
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

    /**
     * 采样用的轻量命令（2026-12-11）：CPU 走 /proc/uid_cputime（按 uid 的累计 CPU，几 KB），
     * 进程表只跑一次 ps。原来的 {@link #CMD_CPU} 每次要 cat 两遍全进程 stat（~0.3 秒 CPU、
     * 200KB 文本），5 秒一次就是单核 6% 以上，页面开着明显烫手。
     */
    private static final String CMD_FAST =
            "cat /proc/uid_cputime/show_uid_stat 2>/dev/null; "
            + "grep '^cpu ' /proc/stat; echo '@@P'; " + CMD + " 2>/dev/null; echo '@@E'";

    /** 上一帧的「uid → 累计 CPU 微秒」与系统总微秒，用来求增量。 */
    private static java.util.Map<Integer, Long> lastUidUs;
    private static long lastTotalUs;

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

    /**
     * 页面可见期间持续采样：5 秒一帧足够，比原来的 3 秒少三分之一次 su/扫 /proc。
     *
     * <p>2026-12-11 性能口径：详情卡弹出来时主卡片是 INVISIBLE 的、页面也可能被切到后台，
     * 这时候继续每 3 秒扫一遍全部进程纯属白烧 CPU；改成看不见就只留一个轻量定时器等它回来。
     */
    private static final long POLL_MS = 5000;
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || listBox == null) {
                return;
            }
            if (!panelShown() || !isInteractive()) {
                listBox.postDelayed(this, 1500);
                return;
            }
            if (!loading) {
                load();
            }
            listBox.postDelayed(this, POLL_MS);
        }
    };

    /** 屏幕亮着、页面在前台才采样。 */
    private boolean isInteractive() {
        if (isFinishing() || isDestroyed()) {
            return false;
        }
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }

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
        alignPanelTitleToContent();
        // 标题栏右上角的放大镜（与「创建快捷方式」页同一套）：点开就地换成搜索框。
        // 首页不进详情，右上角只留这一个入口，关闭按钮收掉（用户口径 2026-12-11）
        hidePanelClose();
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
        tlp.topMargin = Ui.dp(this, 6);
        tlp.bottomMargin = Ui.dp(this, 6);
        // 第一颗胶囊不能再负边距外推：左侧背景会被卡片裁掉，只保留正常内容边距
        tlp.leftMargin = 0;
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

        // 2026-12-15 用户：主页最底部小灰字（说明文字）去掉。
        load();
        // 打开期间每 3 秒自动刷新，不再只有「打开那一刻 / 手动点刷新」才有数据
        listBox.postDelayed(poll, POLL_MS);
    }

    /** 切换标签胶囊：与耗电审计页同款 bg_btn_soft 圆角底。 */
    private TextView chip(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setBackgroundResource(R.drawable.bg_btn_soft);
        // 横向 8dp：配合整行左移，胶囊里的文字正好落在内容左边缘（图标那条线）
        int px = Ui.dp(this, 8);
        int py = Ui.dp(this, 8);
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
        // 采样走轻量命令：uid 级 CPU + 一次 ps（诊断包自检仍用原来那条 CMD_CPU，不动）
        PrivShell.Result r = PrivShell.exec(CMD_FAST, 20);
        String all = r == null || r.out == null ? "" : r.out;
        if (all.trim().isEmpty()) {
            summaryText = "读取失败：没有返回进程列表";
            return new ArrayList<>();
        }
        String out = section(all, "@@P", "@@E");
        if (out.trim().isEmpty()) {
            out = all;
        }
        // uid → CPU%：/proc/uid_cputime 的累计微秒增量 ÷ 系统总增量
        Map<Integer, Double> cpuByUid = uidCpuPct(all);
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
            proc.cpu = 0;
            e.procs.add(proc);
            e.procCount++;
            e.rssKb += proc.rssKb;
            totalProc++;
            totalRss += proc.rssKb;
        }

        List<Entry> list = new ArrayList<>(byUid.values());
        for (Entry e : list) {
            Double c = cpuByUid.get(e.uid);
            e.cpu = c == null ? 0 : c;
        }
        resolve(list);
        // uid_cputime 被 SELinux 挡住时 cpuByUid 是空的（新 ROM 上连 shell / Shizuku 都读不到，
        // 整页 CPU 会全是 0%）。原来的兜底 dumpsys cpuinfo 是系统缓存结果：实测结束时间戳
        // 好几分钟才动一次，重复调用拿到同一份百分比，看着就是「不刷新」。
        // Shizuku（shell 身份）能读 /proc/stat 和全部 /proc/<pid>/stat，这里自己采两帧求增量。
        if (cpuByUid.isEmpty() && !ProcStatCpu.hasUidStat(all)) {
            Map<Integer, Double> pidPct = ProcStatCpu.sample(12);
            if (!pidPct.isEmpty()) {
                for (Entry e : list) {
                    for (Proc p : e.procs) {
                        Double c = pidPct.get(p.pid);
                        if (c != null) {
                            p.cpu = c;
                            e.cpu += c;
                        }
                    }
                }
            }
        }
        // 两条路都拿不到（连 /proc/<pid>/stat 也被挡）才退回 dumpsys cpuinfo，至少不全为 0
        boolean cpuEmpty = true;
        if (!cpuByUid.isEmpty()) {
            cpuEmpty = false;
        } else {
            for (Entry e : list) {
                if (e.cpu > 0) {
                    cpuEmpty = false;
                    break;
                }
            }
        }
        if (cpuEmpty) {
            Map<String, Double> byPkg = ProcCpuInfo.read(8);
            for (Entry e : list) {
                if (e.pkg == null || e.pkg.isEmpty()) {
                    continue;
                }
                Double c = byPkg.get(e.pkg);
                if (c != null) {
                    e.cpu = c;
                }
            }
        }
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

    /**
     * /proc/uid_cputime/show_uid_stat 增量 → 每个 uid 的 CPU 占比。
     * 行格式「uid: utime_us stime_us」，末尾还有一行 {@code cpu ...} 给系统总 jiffies。
     * 公式与快面板一致：增量 / 系统总增量 × 100 × 核数。
     */
    private static Map<Integer, Double> uidCpuPct(String raw) {
        Map<Integer, Double> out = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        Map<Integer, Long> cur = new HashMap<>();
        long totalJiffies = 0;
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
                        int uid = (int) num(raw, p, q);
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
                                    u = num(raw, b, r);
                                } else if (idx == 1) {
                                    st = num(raw, b, r);
                                    break;
                                }
                                idx++;
                            }
                        }
                        cur.put(uid, u + st);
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
                            totalJiffies += num(raw, b, q);
                            idx++;
                        }
                    }
                }
            }
            i = eol + 1;
        }
        long totalUs = totalJiffies * 10000L;
        Map<Integer, Long> prev = lastUidUs;
        long prevTotal = lastTotalUs;
        lastUidUs = cur;
        lastTotalUs = totalUs;
        if (prev == null || prevTotal <= 0 || totalUs <= prevTotal) {
            return out;
        }
        long dTotal = totalUs - prevTotal;
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        for (Map.Entry<Integer, Long> e : cur.entrySet()) {
            Long before = prev.get(e.getKey());
            if (before == null) {
                continue;
            }
            double pct = 100.0 * (e.getValue() - before) / dTotal * cores;
            if (pct > 0) {
                out.put(e.getKey(), pct);
            }
        }
        return out;
    }

    /** 不建子串的整数解析（这几处每 5 秒都要跑，省下来的都是真开销）。 */
    private static long num(String s, int from, int to) {
        long v = 0;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            v = v * 10 + (c - '0');
        }
        return v;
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
    /** uid 的应用解析结果缓存：名称/包名/图标与进程无关，算一次就够，别每 5 秒重算。 */
    private static final class Resolved {
        String pkg = "";
        String label = "";
        boolean system;
        android.graphics.drawable.Drawable icon;
    }

    /** uid → ApplicationInfo，整个页面生命周期只建一次（getInstalledPackages 很贵）。 */
    private Map<Integer, ApplicationInfo> uidApps;
    private final Map<Integer, Resolved> resolvedCache = new HashMap<>();

    private void resolve(List<Entry> list) {
        if (uidApps == null) {
            uidApps = new HashMap<>();
            PackageManager pm = getPackageManager();
            try {
                for (PackageInfo pi : pm.getInstalledPackages(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                    ApplicationInfo ai = pi.applicationInfo;
                    if (ai == null || ai.uid < 0) {
                        continue;
                    }
                    ApplicationInfo old = uidApps.get(ai.uid);
                    if (old == null || old.packageName.length() > ai.packageName.length()) {
                        uidApps.put(ai.uid, ai);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        for (Entry e : list) {
            Resolved r = resolvedCache.get(e.uid);
            if (r == null) {
                r = computeResolved(e);
                resolvedCache.put(e.uid, r);
            }
            e.pkg = r.pkg;
            e.label = r.label;
            e.system = r.system;
            e.icon = r.icon;
        }
    }

    /** 单个 uid 的解析：系统共享 uid 走中文化表，第三方按 uid 反查安装包。 */
    private Resolved computeResolved(Entry e) {
        Resolved r = new Resolved();
        PackageManager pm = getPackageManager();
        if (e.uid > 0 && e.uid < 10000) {
            r.system = true;
            String label = SystemUids.name(e.uid);
            if (label == null) {
                label = nameFromProcs(pm, e.procs);
            }
            r.label = label != null ? label : "系统进程";
            if (e.procCount == 1) {
                String base = baseName(e.procs.get(0).name);
                r.pkg = base.contains(".") ? base : "";
            }
            String iconPkg = r.pkg;
            if (iconPkg.isEmpty() && e.uid != 1000 && e.uid != 2000 && e.uid != 9999) {
                iconPkg = iconPackage(pm, e.procs);
            }
            if (!iconPkg.isEmpty()) {
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(iconPkg,
                            PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    r.icon = AppIconCache.load(this, iconPkg, ai);
                } catch (Exception ignored) {
                }
            }
            return r;
        }
        ApplicationInfo ai = uidApps == null ? null : uidApps.get(e.uid);
        if (ai != null) {
            r.pkg = ai.packageName;
            try {
                r.label = pm.getApplicationLabel(ai).toString();
            } catch (Exception ignored) {
            }
            r.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            try {
                r.icon = AppIconCache.load(this, r.pkg, ai);
            } catch (Exception ignored) {
            }
        }
        if (r.label == null || r.label.isEmpty()) {
            String fromProc = nameFromProcs(pm, e.procs);
            if (fromProc != null) {
                r.label = fromProc;
            } else {
                r.label = e.procs.isEmpty() ? "未知进程" : baseName(e.procs.get(0).name);
                r.system = true;
            }
        }
        return r;
    }

    /** 范围筛选选项：胶囊点开才出现；「用户」即第三方应用，与标签页的叫法一致。 */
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
        if (all.isEmpty()) {
            listBox.removeAllViews();
            TextView empty = Ui.text(this, "没有读到运行中的进程", 12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 20));
            listBox.addView(empty);
            return;
        }
        // 先算出这一帧要显示哪些行
        List<Entry> vis = new ArrayList<>();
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
            vis.add(e);
        }
        if (!vis.isEmpty() && sameAsRendered(vis)) {
            // 顺序和应用没变：只把会变的数字改掉，不重建 100 多行 View
            // （每次重建 ~800 个 View 是这一页开着时 CPU 高的另一半原因）
            for (int i = 0; i < vis.size(); i++) {
                updateRow(listBox.getChildAt(i), vis.get(i));
            }
            return;
        }
        listBox.removeAllViews();
        for (Entry e : vis) {
            listBox.addView(entryRow(e));
        }
        if (vis.isEmpty()) {
            TextView empty = Ui.text(this, !query.isEmpty() ? "没有匹配的应用"
                            : (scope == 1 ? "没有运行中的系统应用"
                            : (scope == 2 ? "没有运行中的用户应用" : "没有运行中的进程")),
                    12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 20));
            listBox.addView(empty);
        }
    }

    /** 这一帧的行序列与屏幕上已有的是否一致（只看顺序和身份，不看数值）。 */
    private boolean sameAsRendered(List<Entry> vis) {
        if (listBox.getChildCount() != vis.size()) {
            return false;
        }
        for (int i = 0; i < vis.size(); i++) {
            Entry e = vis.get(i);
            Object tag = listBox.getChildAt(i).getTag();
            String want = "row:" + (e.pkg.isEmpty() ? "uid" + e.uid : e.pkg);
            if (!want.equals(tag)) {
                return false;
            }
        }
        return true;
    }

    /** 原地更新一行：名称/副标题/右侧数值变了才 setText。 */
    private void updateRow(View row, Entry e) {
        if (row == null) {
            return;
        }
        TextView name = row.findViewWithTag("rp_name");
        TextView sub = row.findViewWithTag("rp_sub");
        TextView value = row.findViewWithTag("rp_value");
        if (name != null && !e.label.contentEquals(name.getText())) {
            name.setText(e.label);
        }
        String subStr = subText(e);
        if (sub != null && !subStr.contentEquals(sub.getText())) {
            sub.setText(subStr);
        }
        String valueStr = sortByCpu
                ? String.format(Locale.US, "%.0f%%", e.cpu) : mem(e.rssKb);
        if (value != null && !valueStr.contentEquals(value.getText())) {
            value.setText(valueStr);
        }
        ImageView icon = row.findViewWithTag("rp_icon");
        if (icon != null) {
            Object cur = icon.getTag();
            String key = "icon:" + (e.pkg.isEmpty() ? "uid" + e.uid : e.pkg);
            if (!key.equals(cur)) {
                if (e.icon != null) {
                    icon.setImageDrawable(e.icon);
                } else {
                    icon.setImageDrawable(defaultIcon());
                }
            }
        }
    }

    private View entryRow(final Entry e) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);
        row.setTag("row:" + (e.pkg.isEmpty() ? "uid" + e.uid : e.pkg));

        ImageView icon = new ImageView(this);
        icon.setTag("rp_icon");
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
        name.setTag("rp_name");
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        TextView sub = Ui.text(this, subText(e), 11, Ui.TEXT_SECONDARY, false);
        sub.setTag("rp_sub");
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
        badge.setTag("rp_value");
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
        // 外面列表不显示具体进程名（单进程也不显示），详情弹窗里仍有进程明细
        return sb.toString();
    }

    private void showDetail(final Entry e) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 18);
        content.setPadding(pad, Ui.dp(this, 4), pad, Ui.dp(this, 4));

        // 头部与「应用管理-应用详情」同一套：图标 + 名称 + 包名；右侧两个圆形操作图标
        // （强制停止 / 加入或移出冻结列表），与 logo 同一水平线（2026-12-11 用户要求）。
        // 系统共享 uid 没有包名，头部的副标题留空，改用下面的灰字补 uid 说明。
        final boolean joinable = !e.pkg.isEmpty() && e.uid >= 10000;
        final boolean[] inList = {joinable && FreezeListStore.contains(this, e.pkg)};
        final android.app.Dialog[] dd = new android.app.Dialog[1];

        View stopIcon = joinable ? cornerIcon(R.drawable.ic_corner_x,
                () -> confirmStop(e, dd[0])) : null;
        // 加号 / 减号：同一个位置，`inList` 决定现在点它是「加入」还是「移出」；
        // 加完 / 移完原地把图形翻过来，不重建这张详情卡（滚动位置也不动）
        final View[] listIcon = new View[1];
        listIcon[0] = joinable ? cornerIcon(
                inList[0] ? R.drawable.ic_corner_minus : R.drawable.ic_corner_plus, () -> {
            if (inList[0]) {
                confirmRemove(e, dd[0], () -> {
                    inList[0] = false;
                    swapCornerIcon(listIcon[0], R.drawable.ic_corner_plus);
                });
            } else {
                AddToListDialog.show(this, dd[0], e.pkg, e.label, () -> {
                    inList[0] = true;
                    swapCornerIcon(listIcon[0], R.drawable.ic_corner_minus);
                });
            }
        }) : null;
        // 系统共享 uid 没有图标，用列表同款默认图标补位，头部左侧不留空档
        addDetailHeader(content, e.pkg, e.label, e.icon != null ? e.icon : defaultIcon(),
                joinable ? new View[]{stopIcon, listIcon[0]} : null);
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
            head.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), 0, Ui.dp(this, 2));
            content.addView(head);
            List<Proc> rows = new ArrayList<>(e.procs);
            Collections.sort(rows, (a, b) -> Long.compare(b.rssKb, a.rssKb));
            final int step = 30;
            LinearLayout procList = new LinearLayout(this);
            procList.setOrientation(LinearLayout.VERTICAL);
            android.widget.ScrollView procScroll = new android.widget.ScrollView(this);
            procScroll.setVerticalScrollBarEnabled(false);
            procScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            procScroll.setFillViewport(false);
            procScroll.addView(procList, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            final int[] loaded = {0};
            final Runnable[] loadMore = new Runnable[1];
            loadMore[0] = () -> {
                int end = Math.min(rows.size(), loaded[0] + step);
                for (int i = loaded[0]; i < end; i++) {
                    Proc p = rows.get(i);
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), 0, Ui.dp(this, 4));
                    TextView n = Ui.text(this, p.name, 12, Ui.TEXT_PRIMARY, false);
                    n.setSingleLine(true);
                    n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                    row.addView(n, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView v = Ui.text(this, mem(p.rssKb), 11, Ui.TEXT_SECONDARY, false);
                    row.addView(v);
                    procList.addView(row);
                }
                loaded[0] = end;
            };
            procScroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
                View child = procScroll.getChildAt(0);
                if (child != null && loaded[0] < rows.size()
                        && procScroll.getScrollY() + procScroll.getHeight()
                        >= child.getHeight() - Ui.dp(this, 80)) {
                    loadMore[0].run();
                }
            });
            int visibleRows = Math.min(rows.size(), 6);
            content.addView(procScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 30 * visibleRows)));
            loadMore[0].run();
            // 进程明细自适应铺到底部「返回」栏上方：外层视口高度减去其余内容高度后，
            // 剩余空间全给进程列表，列表内滚动看没显示的进程。
            procScroll.post(() -> {
                if (!(content.getParent() instanceof android.widget.ScrollView)) {
                    return;
                }
                android.widget.ScrollView outer = (android.widget.ScrollView) content.getParent();
                int outerH = outer.getHeight();
                if (outerH <= 0) {
                    return;
                }
                int listH = procScroll.getHeight();
                int otherH = content.getHeight() - listH;
                int target = Math.max(Ui.dp(this, 60),
                        outerH - otherH - Ui.dp(this, 6));
                target = Math.min(target, procList.getHeight());
                if (target > 0 && target != listH) {
                    LinearLayout.LayoutParams lp =
                            (LinearLayout.LayoutParams) procScroll.getLayoutParams();
                    lp.height = target;
                    procScroll.setLayoutParams(lp);
                }
            });
        }

        // 底部只剩「返回」（用户口径 2026-12-11：放到最下面、用上一页的蓝色）；
        // 强制停止 / 加入或移出冻结列表 已挪到头部右上角的圆形图标。
        dd[0] = showDetailOverCard(content, new JinInfoDialog.Action("返回", null, true));
    }

    /**
     * 强制停止前的确认：详情卡暂时隐掉，屏上只留这一张居中卡；
     * 「返回」或「强制停止」之后都回到那张应用详情（用户 2026-12-11 口径）。
     */
    private void confirmStop(final Entry e, android.app.Dialog detail) {
        JinCompactDialog.show(this, detail, e.pkg, e.label, "强制停止",
                "会立刻结束它的后台进程，正在进行的下载、保存可能中断。",
                null,
                new String[]{"返回", "强制停止"},
                new Runnable[]{null, () -> forceStop(e.pkg)});
    }

    /** 移出冻结列表前的确认：与强制停止同款，只留一张居中卡，关掉后回到应用详情。 */
    private void confirmRemove(final Entry e, android.app.Dialog detail, Runnable onRemoved) {
        JinCompactDialog.show(this, detail, e.pkg, e.label, "移出冻结列表",
                "将不再受凚管理，之后可以照常自启。",
                null,
                new String[]{"返回", "移出"},
                new Runnable[]{null, () -> {
                    FreezeListStore.remove(this, e.pkg);
                    JinToast.show(this, "已移出冻结列表");
                    if (onRemoved != null) {
                        onRemoved.run();
                    }
                }});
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
        // 左侧 6dp：与「应用管理-应用详情」的字段行同一条竖线（logo 4dp / 字段 6dp）
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));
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
