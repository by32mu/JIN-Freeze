package com.jin.freeze.ui;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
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
import com.jin.freeze.core.FreezeStyle;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SystemProcNames;
import com.jin.freeze.core.SystemUids;

import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 耗电审计：把「谁在后台耗电」用三项系统级硬数据排出来。
 *
 * <p>数据全部自本次开机累计，一次命令取回（root 优先，没有 root 走 Shizuku）：
 * <ul>
 *   <li>{@code /proc/uid_cputime/show_uid_stat}：每个 uid 的累计 CPU 时间（微秒），
 *       最接近真实耗电的指标，与 {@code dumpsys cpuinfo} 的排位一致；</li>
 *   <li>{@code dumpsys alarm} 的 Alarm Stats 段：每个包被闹钟唤醒的次数、回调运行时长；</li>
 *   <li>{@code dumpsys power} 的 Wake Locks 段：当前被持有的唤醒锁及持有时长。</li>
 * </ul>
 *
 * <p>Shizuku 是 shell 身份，{@code show_uid_stat} 会被 SELinux 拒绝（实测
 * Permission denied），但 {@code /proc/<pid>/stat} 与 {@code ps} 可读（readproc 组）。
 * 于是同一次命令顺带取回全进程 stat，CPU 段为空时按 uid 累加 utime+stime，
 * 用 {@code getconf CLK_TCK} 把 tick 换算成微秒，账单口径与 root 保持一致。
 *
 * <p>页面只读，不改任何系统设置；需要处理时可以把应用「加入冻结列表」，
 * 后续的冻结/解冻仍由凚的名单统一管理。
 */
public class PowerAuditActivity extends JinPanelActivity {

    /** 一次取全：开机时长、每 uid CPU、当前唤醒锁、闹钟统计，用 @@段名 分隔避免多次 su 往返。 */
    /** 诊断包会原样跑这条命令做段级自检，别在别处另抄一份。 */
    public static final String SCRIPT =
            "echo '@@UP'; cat /proc/uptime 2>/dev/null; "
                    + "echo '@@CPU'; cat /proc/uid_cputime/show_uid_stat 2>/dev/null; "
                    + "echo '@@WL'; dumpsys power 2>/dev/null | sed -n '/Wake Locks/,/^$/p'; "
                    + "echo '@@AL'; dumpsys alarm 2>/dev/null | sed -n '/Alarm Stats:/,$p'; "
                    + "echo '@@PS'; ps -A -o UID,NAME 2>/dev/null; "
                    + "echo '@@PMAP'; ps -A -o PID,UID 2>/dev/null; "
                    + "echo '@@PSTAT'; cat /proc/[0-9]*/stat 2>/dev/null; "
                    + "echo '@@HZ'; getconf CLK_TCK 2>/dev/null; "
                    + "echo '@@END'";

    /** Alarm Stats 的包行：{@code u0a336:com.tencent.mm +19s24ms running, 199 wakeups:} */
    private static final Pattern PKG_LINE =
            Pattern.compile("^(u?\\d+(?:a\\d+)?):(\\S+) \\+(.+?) running, (\\d+) wakeups:$");
    /** 包下面每个闹钟标签的统计行：{@code +15s987ms 153 wakes 153 alarms, last -1m1s728ms:} */
    private static final Pattern ALARM_LINE =
            Pattern.compile("^\\+(.+?) (\\d+) wakes (\\d+) alarms, last (.+):$");
    private static final Pattern DUR_TOKEN = Pattern.compile("(\\d+)(ms|us|d|h|m|s)");

    private static final int AMBER = 0xFFFF9500;
    private static final int RED = 0xFFFF3B30;

    private static final int SORT_WAKE = 1;
    private static final int SORT_LOCK = 2;
    private static final int SORT_CPU = 3;

    /** 范围筛选选项：胶囊点开才出现；「用户」即第三方应用，与标签页的叫法一致。 */
    private static final String[] SCOPE_LABELS = {"全部", "系统", "用户"};
    /** 排序口径选项：被叫醒次数 / 持锁时长 / 累计 CPU 时间（都统计自本次开机）。 */
    private static final String[] SORT_LABELS = {"唤醒", "持锁", "累计CPU"};

    private static final class AlarmRow {
        String tag = "";
        int wakes;
        int count;
        long lastAgoMs;
    }

    private static final class LockRow {
        String tag = "";
        long heldMs;
    }

    /** 一个 uid 的耗电账单。 */
    private static final class Bill {
        int uid;
        String pkg = "";
        String label = "";
        boolean system;
        long cpuUs;
        long alarmMs;
        int wakeups;
        int alarms;
        long lockMs;
        int lockCount;
        int procCount;
        Drawable icon;
        final List<AlarmRow> alarmRows = new ArrayList<>();
        final List<LockRow> lockRows = new ArrayList<>();

        long cpuMs() {
            return cpuUs / 1000;
        }
    }

    private static final class Snapshot {
        long uptimeSec;
        String error;
        long totalCpuUs;
        long totalWakeups;
        final List<Bill> bills = new ArrayList<>();
    }

    private final List<Bill> all = new ArrayList<>();
    private final List<Bill> shown = new ArrayList<>();
    private LinearLayout listBox;
    private TextView summaryView;
    private TextView filterChip;
    private TextView sortChip;
    private TextView emptyView;
    private String query = "";
    /** 标题栏搜索入口（放大镜 ↔ 输入框）；没有标题栏时为 null。 */
    private PanelSearchBar searchBar;
    /** 范围筛选：0 全部、1 仅系统、2 仅第三方；点胶囊依次切换。 */
    private int scope;
    private int sortMode = SORT_WAKE;
    private boolean loading;
    /** 是否已经拿到过第一帧数据：只有首帧才显示「正在读取…」，之后轮询不闪。 */
    private boolean loadedOnce;
    private long snapshotUptime;

    /**
     * 页面可见期间持续采样：耗电审计读的是 dumpsys alarm + uid_cputime，很贵，
     * 而数据本身是「自开机累计」，15 秒一帧完全够看（原来是 3 秒，等于每秒都在 dump 闹钟）。
     *
     * <p>详情卡弹出（主卡片 INVISIBLE）或熄屏时不再采样。
     */
    private static final long POLL_MS = 15000;
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || listBox == null) {
                return;
            }
            if (!panelShown() || !isInteractive()) {
                listBox.postDelayed(this, 2000);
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
        // 卡片宽度与首页搜索框齐平（屏宽 - 42dp），与正在运行/应用详情等页面统一
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        setPanelTitle("耗电审计");
        alignPanelTitleToContent();
        // 标题栏右上角的放大镜（与「创建快捷方式」页同一套）：点开就地换成搜索框。
        // 首页不进详情，右上角只留这一个入口，关闭按钮收掉（用户口径 2026-12-11）
        hidePanelClose();
        searchBar = PanelSearchBar.install(this, q -> {
            query = q == null ? "" : q.toLowerCase(Locale.US);
            render();
        });

        summaryView = Ui.text(this, "正在读取耗电数据…", 12, Ui.TEXT_SECONDARY, false);
        summaryView.setLineSpacing(Ui.dp(this, 2), 1f);
        body.addView(summaryView, lp(0, 2, 0, 6));

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER_VERTICAL);

        filterChip = chip("全部 ▾");
        filterChip.setOnClickListener(v -> Ui.showChipMenu(filterChip, SCOPE_LABELS, scope, i -> {
            scope = i;
            filterChip.setText(SCOPE_LABELS[i] + " ▾");
            render();
        }));
        tools.addView(filterChip);

        sortChip = chip("唤醒 ▾");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(this, 8);
        sortChip.setOnClickListener(v -> Ui.showChipMenu(sortChip, SORT_LABELS,
                sortIndexOf(sortMode), i -> {
                    // 三种口径都是本次开机累计：被叫醒次数 / 持锁时长 / 累计 CPU 时间
                    sortMode = i == 2 ? SORT_CPU : (i == 1 ? SORT_LOCK : SORT_WAKE);
                    sortChip.setText(SORT_LABELS[i] + " ▾");
                    render();
                }));
        tools.addView(sortChip, slp);

        // 不用手动刷新：页面打开期间每 3 秒自动采一帧，右上角不再放「刷新」
        // 胶囊自带 8dp 内边距：整行左移 8dp，文字与下面图标左缘对齐
        body.addView(tools, lp(-8, 0, 0, 4));

        emptyView = Ui.text(this, "", 12, Ui.TEXT_SECONDARY, false);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(0, Ui.dp(this, 24), 0, Ui.dp(this, 24));
        emptyView.setVisibility(View.GONE);
        body.addView(emptyView);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(listBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView note = Ui.text(this,
                "累计 CPU 含你自己用手机的时间，常用应用天然偏高；"
                        + "被系统叫醒次数多、每次醒来跑得久，都是真耗电。"
                        + "数据统计自本次开机，只审计不改任何设置。",
                11, Ui.TEXT_SECONDARY, false);
        note.setLineSpacing(Ui.dp(this, 3), 1f);
        body.addView(note, lp(0, 12, 0, 8));

        load();
        // 打开期间每 3 秒自动刷新，不再只有「打开那一刻 / 手动点刷新」才有数据
        listBox.postDelayed(poll, POLL_MS);
    }

    private LinearLayout.LayoutParams lp(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = Ui.dp(this, l);
        p.topMargin = Ui.dp(this, t);
        p.rightMargin = Ui.dp(this, r);
        p.bottomMargin = Ui.dp(this, b);
        return p;
    }

    private TextView chip(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setBackgroundResource(R.drawable.bg_btn_soft);
        // 横向 8dp：配合整行左移，胶囊里的文字正好落在内容左边缘（图标那条线）
        int px = Ui.dp(this, 8);
        int py = Ui.dp(this, 6);
        t.setPadding(px, py, px, py);
        return t;
    }

    /** 排序模式 → 胶囊菜单里的下标（三种口径一一对应）。 */
    private static int sortIndexOf(int mode) {
        if (mode == SORT_LOCK) {
            return 1;
        }
        return mode == SORT_CPU ? 2 : 0;
    }

    private void updateChips() {
        if (filterChip != null) {
            filterChip.setText(SCOPE_LABELS[scope] + " ▾");
        }
        if (sortChip != null) {
            sortChip.setText(SORT_LABELS[sortIndexOf(sortMode)] + " ▾");
        }
    }

    // ==================== 读取 ====================

    private void load() {
        loading = true;
        // 自动轮询时保留上一帧统计文字，不清成「正在读取耗电数据…」，避免每 3 秒闪一下
        if (summaryView != null && !loadedOnce) {
            summaryView.setText("正在读取耗电数据…");
        }
        new Thread(() -> {
            Snapshot snap = read();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loading = false;
                loadedOnce = true;
                snapshotUptime = snap.uptimeSec;
                all.clear();
                all.addAll(snap.bills);
                if (summaryView != null) {
                    summaryView.setText(snap.error != null ? snap.error
                            : String.format(Locale.US, "开机 %s · 应用 CPU %s · 唤醒 %d",
                            fmtShort(uptime(snap.uptimeSec)), cpuTotalText(snap.totalCpuUs),
                            snap.totalWakeups));
                }
                render();
            });
        }, "jin-power-audit").start();
    }

    /** 开机时长按秒存，展示时转毫秒；个别 ROM 的 /proc/uptime 只有整数部分。 */
    private static long uptime(long sec) {
        return sec * 1000L;
    }

    private Snapshot read() {
        Snapshot snap = new Snapshot();
        PrivShell.Result r = PrivShell.exec(SCRIPT, 40);
        String out = r == null || r.out == null ? "" : r.out;
        if (out.trim().isEmpty()) {
            snap.error = "读取失败：没有返回数据，请确认已授予 Root / Shizuku 权限";
            return snap;
        }

        Map<Integer, Bill> byUid = new HashMap<>();
        Map<Integer, List<String>> procs = new HashMap<>();
        // shell 身份读不到 show_uid_stat 时，用这两张表按 uid 累加 /proc/<pid>/stat 的 CPU tick
        Map<Integer, Integer> pidUid = new HashMap<>();
        Map<Integer, Long> ticksByUid = new HashMap<>();
        final long[] clkTck = {100};   // Android 的 USER_HZ 基本都是 100，仍以 getconf 为准
        String section = "";
        Bill cur = null;
        AlarmRow pending = null;
        boolean sawCpu = false;

        for (String raw : out.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("@@")) {
                section = line.substring(2).trim();
                cur = null;
                pending = null;
                continue;
            }
            if (line.isEmpty()) {
                continue;
            }
            switch (section) {
                case "UP": {
                    String[] p = line.split("\\s+");
                    try {
                        snap.uptimeSec = (long) Double.parseDouble(p[0]);
                    } catch (Exception ignored) {
                    }
                    break;
                }
                case "PS": {
                    String[] p = line.split("\\s+", 2);
                    if (p.length < 2) {
                        break;
                    }
                    int uid;
                    try {
                        uid = Integer.parseInt(p[0]);
                    } catch (NumberFormatException e) {
                        break; // 表头 UID NAME
                    }
                    List<String> names = procs.get(uid);
                    if (names == null) {
                        names = new ArrayList<>();
                        procs.put(uid, names);
                    }
                    names.add(p[1].trim());
                    break;
                }
                case "PMAP": {
                    // pid → uid：把 /proc/<pid>/stat 的 CPU tick 归到应用账上
                    String[] p = line.split("\\s+");
                    if (p.length >= 2) {
                        try {
                            pidUid.put(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    break;
                }
                case "HZ": {
                    try {
                        int hz = Integer.parseInt(line.trim());
                        if (hz > 0) {
                            clkTck[0] = hz;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                }
                case "PSTAT": {
                    // comm 可能含空格/右括号，从最后一个 ')' 之后切；
                    // f[0]=state(3) … f[11]=utime(14), f[12]=stime(15)，单位是 clock tick
                    int close = line.lastIndexOf(')');
                    int sp = line.indexOf(' ');
                    if (close < 0 || sp <= 0) {
                        break;
                    }
                    String[] f = line.substring(close + 1).trim().split("\\s+");
                    if (f.length < 13) {
                        break;
                    }
                    try {
                        int pid = Integer.parseInt(line.substring(0, sp));
                        Integer uid = pidUid.get(pid);
                        if (uid == null || uid <= 0) {
                            break;
                        }
                        long ticks = Math.max(0, Long.parseLong(f[11]))
                                + Math.max(0, Long.parseLong(f[12]));
                        Long old = ticksByUid.get(uid);
                        ticksByUid.put(uid, (old == null ? 0L : old) + ticks);
                    } catch (NumberFormatException ignored) {
                    }
                    break;
                }
                case "CPU": {
                    int c = line.indexOf(':');
                    if (c <= 0) {
                        break;
                    }
                    String[] v = line.substring(c + 1).trim().split("\\s+");
                    if (v.length < 2) {
                        break;
                    }
                    int uid;
                    long u1;
                    long u2;
                    try {
                        uid = Integer.parseInt(line.substring(0, c).trim());
                        u1 = Long.parseLong(v[0]);
                        u2 = Long.parseLong(v[1]);
                    } catch (NumberFormatException e) {
                        break;
                    }
                    if (uid <= 0) {
                        break;
                    }
                    bill(byUid, uid).cpuUs += Math.max(0, u1) + Math.max(0, u2);
                    sawCpu = true;
                    break;
                }
                case "WL": {
                    int q1 = line.indexOf('\'');
                    int q2 = q1 < 0 ? -1 : line.indexOf('\'', q1 + 1);
                    if (q1 < 0 || q2 < 0) {
                        break;
                    }
                    int acq = line.indexOf("ACQ=", q2);
                    int uidPos = line.indexOf("uid=", q2);
                    if (acq < 0 || uidPos < 0) {
                        break;
                    }
                    int from = uidPos + 4;
                    int to = from;
                    while (to < line.length() && Character.isDigit(line.charAt(to))) {
                        to++;
                    }
                    int uid;
                    try {
                        uid = Integer.parseInt(line.substring(from, to));
                    } catch (Exception e) {
                        break;
                    }
                    String acqText = line.substring(acq + 4, uidPos).trim();
                    if (acqText.endsWith("(")) {
                        acqText = acqText.substring(0, acqText.length() - 1).trim();
                    }
                    long held = Math.abs(dur(acqText));
                    Bill b = bill(byUid, uid);
                    b.lockCount++;
                    b.lockMs += held;
                    LockRow lr = new LockRow();
                    lr.tag = line.substring(q1 + 1, q2);
                    lr.heldMs = held;
                    b.lockRows.add(lr);
                    break;
                }
                case "AL": {
                    Matcher m = PKG_LINE.matcher(line);
                    if (m.matches()) {
                        int uid = uidOf(m.group(1));
                        if (uid < 0) {
                            break;
                        }
                        Bill b = bill(byUid, uid);
                        if (b.pkg.isEmpty() && m.group(2).contains(".")) {
                            b.pkg = m.group(2);
                        }
                        b.alarmMs += Math.abs(dur(m.group(3)));
                        b.wakeups += num(m.group(4));
                        cur = b;
                        pending = null;
                        break;
                    }
                    Matcher d = ALARM_LINE.matcher(line);
                    if (d.matches() && cur != null) {
                        AlarmRow ar = new AlarmRow();
                        ar.wakes = num(d.group(2));
                        ar.count = num(d.group(3));
                        ar.lastAgoMs = Math.abs(dur(d.group(4)));
                        cur.alarmRows.add(ar);
                        cur.alarms += ar.count;
                        pending = ar;
                        break;
                    }
                    if (pending != null && line.startsWith("*")) {
                        pending.tag = stripTag(line);
                        pending = null;
                    }
                    break;
                }
                default:
                    break;
            }
        }

        // root 下 @@CPU 直接给微秒；Shizuku(shell) 读不到 show_uid_stat，
        // 就把 /proc/<pid>/stat 累加的 tick 按 CLK_TCK 换成微秒，账单口径保持一致。
        if (!sawCpu && !ticksByUid.isEmpty()) {
            for (Map.Entry<Integer, Long> e : ticksByUid.entrySet()) {
                bill(byUid, e.getKey()).cpuUs += e.getValue() * 1000000L / clkTck[0];
            }
            sawCpu = true;
        }

        for (Bill b : byUid.values()) {
            if (b.cpuUs == 0 && b.wakeups == 0 && b.alarmMs == 0 && b.lockCount == 0) {
                continue;
            }
            snap.bills.add(b);
            snap.totalCpuUs += b.cpuUs;
            snap.totalWakeups += b.wakeups;
        }
        if (snap.bills.isEmpty()) {
            snap.error = sawCpu
                    ? "本次开机还没有耗电记录"
                    : "读取失败：拿不到 CPU 与闹钟数据，请确认已授权 Root / Shizuku";
            return snap;
        }
        resolveApps(snap.bills, procs);
        return snap;
    }

    private static Bill bill(Map<Integer, Bill> byUid, int uid) {
        Bill b = byUid.get(uid);
        if (b == null) {
            b = new Bill();
            b.uid = uid;
            byUid.put(uid, b);
        }
        return b;
    }

    /** uid → 应用名 / 图标 / 是否系统应用：闹钟段已带包名的直接用包名查，否则按 uid 反查。 */
    private void resolveApps(List<Bill> bills, Map<Integer, List<String>> procs) {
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

        for (Bill b : bills) {
            // uid < 10000 是系统里一组同类组件共用的 uid，不能拿某个包名去顶账
            if (b.uid > 0 && b.uid < 10000) {
                b.system = true;
                List<String> names = procs.get(b.uid);
                b.procCount = names == null ? 0 : names.size();
                String label = SystemUids.name(b.uid);
                if (label == null) {
                    label = nameFromProcs(pm, names);
                }
                b.label = label != null ? label : "系统进程";
                if (names != null && names.size() == 1) {
                    String base = baseName(names.get(0));
                    b.pkg = base.contains(".") ? base : "";
                } else {
                    b.pkg = "";
                }
                String iconPkg = b.pkg;
                if (iconPkg.isEmpty() && b.uid != 1000 && b.uid != 2000 && b.uid != 9999) {
                    iconPkg = iconPackage(pm, names);
                }
                if (!iconPkg.isEmpty()) {
                    try {
                        ApplicationInfo ai = pm.getApplicationInfo(iconPkg,
                                PackageManager.MATCH_UNINSTALLED_PACKAGES);
                        b.icon = AppIconCache.load(this, iconPkg, ai);
                    } catch (Exception ignored) {
                    }
                }
                continue;
            }
            ApplicationInfo ai = null;
            if (!b.pkg.isEmpty()) {
                try {
                    ai = pm.getApplicationInfo(b.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                } catch (Exception ignored) {
                }
            }
            if (ai == null) {
                ai = byUid.get(b.uid);
            }
            if (ai != null) {
                if (b.pkg.isEmpty()) {
                    b.pkg = ai.packageName;
                }
                try {
                    b.label = pm.getApplicationLabel(ai).toString();
                } catch (Exception ignored) {
                }
                b.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                try {
                    b.icon = AppIconCache.load(this, b.pkg, ai);
                } catch (Exception ignored) {
                }
            }
            if (b.label == null || b.label.isEmpty()) {
                if (!b.pkg.isEmpty()) {
                    b.label = b.pkg;
                    continue;
                }
                b.system = true;
                String fromProc = nameFromProcs(pm, procs.get(b.uid));
                b.label = fromProc != null ? fromProc : "未知进程";
            }
        }
    }

    private static String nameFromProcs(PackageManager pm, List<String> names) {
        if (names == null || names.isEmpty()) {
            return null;
        }
        for (String n : names) {
            String t = SystemProcNames.of(baseName(n));
            if (!t.isEmpty()) {
                return t;
            }
        }
        for (String n : names) {
            String base = baseName(n);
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
        int c = n.indexOf(':');
        return c > 0 ? n.substring(0, c) : n;
    }

    private static String iconPackage(PackageManager pm, List<String> names) {
        if (names == null || names.isEmpty()) {
            return "";
        }
        String fallback = "";
        for (String n : names) {
            String base = baseName(n);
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
        shown.clear();
        for (Bill b : all) {
            // 系统 / 第三方筛选：系统共享 uid 一律算系统
            if (scope == 1 && !b.system) {
                continue;
            }
            if (scope == 2 && b.system) {
                continue;
            }
            if (!query.isEmpty()) {
                String name = b.label == null ? "" : b.label.toLowerCase(Locale.US);
                if (!name.contains(query)
                        && !b.pkg.toLowerCase(Locale.US).contains(query)
                        && !String.valueOf(b.uid).equals(query)) {
                    continue;
                }
            }
            shown.add(b);
        }
        Collections.sort(shown, (a, b) -> {
            // 三种耗电口径：唤醒次数 / 持锁时长 / 累计 CPU 时间；同值时互相兜底
            if (sortMode == SORT_CPU) {
                if (a.cpuUs != b.cpuUs) {
                    return Long.compare(b.cpuUs, a.cpuUs);
                }
                if (a.lockMs != b.lockMs) {
                    return Long.compare(b.lockMs, a.lockMs);
                }
                return b.wakeups - a.wakeups;
            }
            if (sortMode == SORT_LOCK) {
                if (a.lockMs != b.lockMs) {
                    return Long.compare(b.lockMs, a.lockMs);
                }
            } else if (a.wakeups != b.wakeups) {
                return b.wakeups - a.wakeups;
            }
            if (a.cpuUs != b.cpuUs) {
                return Long.compare(b.cpuUs, a.cpuUs);
            }
            return b.wakeups - a.wakeups;
        });

        listBox.removeAllViews();
        if (shown.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(all.isEmpty() ? "没有可显示的数据"
                    : (scope == 1 ? "没有系统应用的数据"
                    : (scope == 2 ? "没有用户应用的数据" : "没有匹配的应用")));
            return;
        }
        emptyView.setVisibility(View.GONE);
        for (Bill b : shown) {
            listBox.addView(billRow(b));
        }
    }

    /** 一行：图标 + 名称/副标题 + 右侧 CPU 胶囊。点行看详情。 */
    private View billRow(final Bill b) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);

        ImageView icon = new ImageView(this);
        if (b.icon != null) {
            icon.setImageDrawable(b.icon);
        } else {
            icon.setImageDrawable(defaultIcon());
        }
        // 与列表页 / 快面板同一套真裁切圆角：透明底，不额外加白卡片
        int iconPx = Ui.dp(this, 34);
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
        TextView name = Ui.text(this, b.label, 14, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        TextView sub = Ui.text(this, subText(b), 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = Ui.dp(this, 3);
        left.addView(sub, sl);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 右侧只留一行 CPU 时间，不套白色胶囊（避免整列白底块）
        TextView badge = Ui.text(this, b.cpuUs == 0 ? "—" : fmtShort(b.cpuMs()),
                13, levelColor(b.cpuMs()), true);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.leftMargin = Ui.dp(this, 8);
        bl.rightMargin = Ui.dp(this, 2);
        row.addView(badge, bl);

        row.setOnClickListener(v -> showDetail(b));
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

    private static String subText(Bill b) {
        List<String> metrics = new ArrayList<>();
        if (b.wakeups > 0) {
            metrics.add("被叫醒 " + b.wakeups + " 次");
        }
        if (b.lockCount > 0) {
            metrics.add(b.wakeups > 0 ? "正按着 CPU" : "正按着 CPU 不让睡");
        } else if (b.wakeups > 0 && b.alarmMs >= 1000) {
            metrics.add("共跑 " + fmtShort(b.alarmMs));
        }
        if (metrics.isEmpty()) {
            metrics.add("后台没动静");
        }
        if (b.system && !b.label.contains("系统")) {
            metrics.add(0, "系统");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < metrics.size(); i++) {
            if (i > 0) {
                sb.append(" · ");
            }
            sb.append(metrics.get(i));
        }
        return sb.toString();
    }

    private static int levelColor(long cpuMs) {
        if (cpuMs >= 20 * 60_000L) {
            return RED;
        }
        if (cpuMs >= 4 * 60_000L) {
            return AMBER;
        }
        return Ui.BLUE;
    }

    // ==================== 详情 ====================

    private void showDetail(final Bill b) {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        // 头部与「应用管理-应用详情」同一套：图标 + 名称 + 包名（2026-12-11 用户要求）。
        // 系统共享 uid 没有包名，头部的副标题留空，改用下面的灰字补 uid 说明。
        String detail;
        if (!b.pkg.isEmpty()) {
            detail = b.pkg;
        } else if (b.procCount > 0) {
            detail = "系统共享 uid " + b.uid + " · 这个 uid 下同时跑着 "
                    + b.procCount + " 个系统进程";
        } else {
            detail = "系统共享 uid " + b.uid;
        }
        // 只有真实应用（有包名、非共享系统 uid）才能强制停止 / 加入冻结名单
        final boolean joinable = !b.pkg.isEmpty() && b.uid >= 10000;
        final boolean inList = joinable && FreezeListStore.contains(this, b.pkg);
        final android.app.Dialog[] dd = new android.app.Dialog[1];

        View stopIcon = joinable ? cornerIcon(R.drawable.ic_corner_x, () -> {
            if (dd[0] != null) {
                dd[0].dismiss();
            }
            forceStop(b.pkg);
        }) : null;
        View listIcon = joinable ? cornerIcon(
                inList ? R.drawable.ic_corner_minus : R.drawable.ic_corner_plus, () -> {
            if (dd[0] != null) {
                dd[0].dismiss();
            }
            if (inList) {
                FreezeListStore.remove(this, b.pkg);
                JinToast.show(this, "已移出冻结列表");
            } else {
                showAddDialog(b);
            }
        }) : null;
        // 系统共享 uid 没有图标，用列表同款默认图标补位，头部左侧不留空档
        addDetailHeader(content, b.pkg, b.label, b.icon != null ? b.icon : defaultIcon(),
                joinable ? new View[]{stopIcon, listIcon} : null);
        if (b.pkg.isEmpty()) {
            content.addView(Ui.text(this, detail, 11, Ui.TEXT_SECONDARY, false));
        }

        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 0.5f)));
        ll.topMargin = Ui.dp(this, 10);
        ll.bottomMargin = Ui.dp(this, 4);
        content.addView(line, ll);

        content.addView(detailRow("累计 CPU", fmtFull(b.cpuMs())));
        content.addView(detailRow("被系统叫醒", b.wakeups == 0 ? "没有" : b.wakeups + " 次"));
        content.addView(detailRow("醒来后一共跑了", b.alarmMs <= 0 ? "没有" : fmtFull(b.alarmMs)));
        content.addView(detailRow("此刻按着 CPU", b.lockCount == 0
                ? "没有" : b.lockCount + " 个锁 · 已按住 " + fmtShort(b.lockMs)));

        if (!b.alarmRows.isEmpty()) {
            content.addView(detailSectionLabel("闹钟明细"));
            List<AlarmRow> rows = new ArrayList<>(b.alarmRows);
            Collections.sort(rows, (x, y) -> Integer.compare(y.wakes, x.wakes));
            int max = Math.min(rows.size(), 10);
            for (int i = 0; i < max; i++) {
                content.addView(alarmRow(rows.get(i)));
            }
            if (rows.size() > max) {
                content.addView(Ui.text(this, "还有 " + (rows.size() - max) + " 个闹钟未显示",
                        11, Ui.TEXT_SECONDARY, false));
            }
        }
        if (!b.lockRows.isEmpty()) {
            content.addView(detailSectionLabel("唤醒锁明细"));
            for (LockRow lr : b.lockRows) {
                content.addView(lockRow(lr));
            }
        }

        content.addView(detailSectionLabel("怎么看"));
        TextView legend = Ui.text(this,
                "累计 CPU 含你自己用手机的时间，常用应用天然偏高。"
                        + "被系统叫醒的次数多、每次醒来跑得久，都是真耗电；"
                        + "「按着 CPU」是它此刻还攥着唤醒锁，手机想睡也睡不下去。",
                11, Ui.TEXT_SECONDARY, false);
        legend.setLineSpacing(Ui.dp(this, 3), 1f);
        content.addView(legend, lp(0, 4, 0, 0));

        // 底部只剩「返回」（用户口径 2026-12-11：放到最下面、用上一页的蓝色）；
        // 强制停止 / 加入或移出冻结列表 已挪到头部右上角的圆形图标。
        dd[0] = showDetailOverCard(content, new JinInfoDialog.Action("返回", null, true));
    }

    /** 强制停止：与系统「强行停止」同一条命令，真正掐掉后台进程。 */
    private void forceStop(final String pkg) {
        JinToast.show(this, "正在关闭「" + pkg + "」…");
        new Thread(() -> {
            PrivShell.Result r = PrivShell.exec("am force-stop " + pkg, 15);
            runOnUiThread(() -> JinToast.show(this,
                    r != null && r.code == 0 ? "已强制停止" : "关闭失败，请检查授权"));
        }).start();
    }

    /**
     * 加入列表前的选择：落在哪个标签、按哪种方式处理（隐藏 / 冻结 / 暂停）。
     * 与关于页同款弹窗，选项就地勾，确定后一次写回。
     */
    private void showAddDialog(final Bill b) {
        final String pkg = b.pkg;
        final android.content.SharedPreferences sp =
                getSharedPreferences("freeze_list", android.content.Context.MODE_PRIVATE);
        final java.util.List<String> ids = new java.util.ArrayList<>();
        final java.util.List<String> names = new java.util.ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString("tabs", ""));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String id = o.optString("id", "");
                String name = o.optString("name", "");
                if (!id.isEmpty() && !name.isEmpty() && !ids.contains(id)) {
                    ids.add(id);
                    names.add(name);
                }
            }
        } catch (Exception ignored) {
        }
        if (ids.isEmpty()) {
            ids.add("user");
            names.add("用户应用");
            ids.add("system");
            names.add("系统应用");
        } else {
            if (!ids.contains("user")) {
                ids.add(0, "user");
                names.add(0, "用户应用");
            }
            if (!ids.contains("system")) {
                int at = Math.min(1, ids.size());
                ids.add(at, "system");
                names.add(at, "系统应用");
            }
        }
        String current = b.system ? "system" : "user";
        try {
            Object v = new JSONObject(sp.getString("app_tabs", "{}")).opt(pkg);
            if (v instanceof JSONArray && ((JSONArray) v).length() > 0) {
                current = ((JSONArray) v).optString(0, current);
            } else if (v instanceof String) {
                current = (String) v;
            }
        } catch (Exception ignored) {
        }
        final String[] tab = {ids.contains(current) ? current : ids.get(0)};
        String style = FreezeStyle.ofAny(this, pkg, pkg);
        final String[] mode = {FreezeStyle.PAUSE.equals(style) ? "pause" : "freeze"};

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, "加入冻结列表", 17, Ui.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);
        TextView sub = Ui.text(this, b.label + (b.pkg.isEmpty() ? "" : " · " + b.pkg),
                11, Ui.TEXT_SECONDARY, false);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 3);
        card.addView(sub, slp);

        final LinearLayout tabBox = new LinearLayout(this);
        tabBox.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout modeBox = new LinearLayout(this);
        modeBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(sectionLabel("加入标签"));
        card.addView(tabBox);
        card.addView(sectionLabel("使用模式"));
        card.addView(modeBox);
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            final TextView check = Ui.text(this, "", 13, Ui.BLUE, true);
            LinearLayout row = choiceRow(names.get(i), check, () -> tab[0] = id);
            row.setTag(id);
            tabBox.addView(row);
        }
        final String[] modeIds = {"freeze", "pause"};
        final String[] modeNames = {"冻结", "暂停"};
        final String[] modeDesc = {"图标从桌面消失", "图标保留并置灰"};
        for (int i = 0; i < modeIds.length; i++) {
            final String id = modeIds[i];
            final TextView check = Ui.text(this, "", 13, Ui.BLUE, true);
            LinearLayout row = choiceRow(modeNames[i] + " · " + modeDesc[i], check,
                    () -> mode[0] = id);
            row.setTag(id);
            modeBox.addView(row);
        }
        Runnable refresh = () -> {
            for (int i = 0; i < tabBox.getChildCount(); i++) {
                View v = tabBox.getChildAt(i);
                ((TextView) v.findViewWithTag("check")).setText(
                        tab[0].equals(v.getTag()) ? "✓" : "");
            }
            for (int i = 0; i < modeBox.getChildCount(); i++) {
                View v = modeBox.getChildAt(i);
                ((TextView) v.findViewWithTag("check")).setText(
                        mode[0].equals(v.getTag()) ? "✓" : "");
            }
        };
        for (int i = 0; i < tabBox.getChildCount(); i++) {
            final View v = tabBox.getChildAt(i);
            v.setOnClickListener(x -> {
                tab[0] = (String) v.getTag();
                refresh.run();
            });
        }
        for (int i = 0; i < modeBox.getChildCount(); i++) {
            final View v = modeBox.getChildAt(i);
            v.setOnClickListener(x -> {
                mode[0] = (String) v.getTag();
                refresh.run();
            });
        }
        refresh.run();

        JinInfoDialog.show(this, card,
                new JinInfoDialog.Action("取消", null),
                new JinInfoDialog.Action("确定", () -> {
                    FreezeListStore.add(this, pkg, tab[0]);
                    if ("pause".equals(mode[0])) {
                        FreezeStyle.set(this, pkg, FreezeStyle.PAUSE);
                    } else {
                        FreezeStyle.set(this, pkg, FreezeStyle.FREEZE);
                    }
                    JinToast.show(this, "已加入冻结列表 · " + modeName(mode[0]));
                }, true));
    }

    private String modeName(String id) {
        return "pause".equals(id) ? "暂停" : "冻结";
    }

    /** 一行可勾选的选项：左侧文字，右侧勾选标记（带 check tag）。 */
    private LinearLayout choiceRow(String text, TextView check, Runnable ignored) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.addView(Ui.text(this, text, 12, Ui.TEXT_PRIMARY, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        check.setTag("check");
        row.addView(check, new LinearLayout.LayoutParams(
                Ui.dp(this, 20), ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    /** 关于凚同款：整行居中，可带上下外边距。 */
    private LinearLayout.LayoutParams centeredLp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(this, topDp);
        p.bottomMargin = Ui.dp(this, bottomDp);
        return p;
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

    /** 详情页里的分组标题：左 6dp，与字段行 / 应用详情页的分组标题同一条竖线。 */
    private View detailSectionLabel(String s) {
        TextView t = Ui.text(this, s, 12, Ui.BLUE, true);
        t.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), 0, Ui.dp(this, 2));
        return t;
    }

    private View sectionLabel(String s) {
        TextView t = Ui.text(this, s, 12, Ui.BLUE, true);
        t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 2));
        return t;
    }

    private View alarmRow(AlarmRow a) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        String tag = a.tag == null || a.tag.isEmpty() ? "（未命名闹钟）" : a.tag;
        TextView name = Ui.text(this, tag, 12, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        top.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView cnt = Ui.text(this, a.wakes + " 次唤醒", 12,
                a.wakes > 0 ? AMBER : Ui.TEXT_SECONDARY, true);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cl.leftMargin = Ui.dp(this, 8);
        top.addView(cnt, cl);
        box.addView(top);

        TextView detail = Ui.text(this, "共 " + a.count + " 次触发 · 上次 " + ago(a.lastAgoMs),
                11, Ui.TEXT_SECONDARY, false);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dl.topMargin = Ui.dp(this, 2);
        box.addView(detail, dl);
        return box;
    }

    private View lockRow(LockRow lr) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // 左侧 6dp：与「应用管理-应用详情」的字段行同一条竖线（logo 4dp / 字段 6dp）
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));
        TextView name = Ui.text(this, lr.tag, 12, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        row.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView held = Ui.text(this, "已持有 " + fmtShort(lr.heldMs), 12, AMBER, true);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hl.leftMargin = Ui.dp(this, 8);
        row.addView(held, hl);
        return row;
    }

    // ==================== 解析与格式化 ====================

    private static long dur(String s) {
        if (s == null) {
            return 0;
        }
        String t = s.trim();
        boolean neg = t.startsWith("-");
        if (neg || t.startsWith("+")) {
            t = t.substring(1);
        }
        long ms = 0;
        Matcher m = DUR_TOKEN.matcher(t);
        while (m.find()) {
            long v;
            try {
                v = Long.parseLong(m.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            switch (m.group(2)) {
                case "d":
                    ms += v * 86_400_000L;
                    break;
                case "h":
                    ms += v * 3_600_000L;
                    break;
                case "m":
                    ms += v * 60_000L;
                    break;
                case "s":
                    ms += v * 1_000L;
                    break;
                case "ms":
                    ms += v;
                    break;
                default:
                    ms += v / 1_000L;
                    break;
            }
        }
        return neg ? -ms : ms;
    }

    private static String stripTag(String s) {
        int c = s.indexOf(':');
        if (s.startsWith("*") && c > 0) {
            return s.substring(c + 1).trim();
        }
        return s;
    }

    private static int uidOf(String s) {
        if (s == null) {
            return -1;
        }
        try {
            if (s.matches("u\\d+a\\d+")) {
                int a = s.indexOf('a');
                int user = Integer.parseInt(s.substring(1, a));
                int appId = Integer.parseInt(s.substring(a + 1));
                return user * 100_000 + 10_000 + appId;
            }
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    static String fmtShort(long ms) {
        if (ms < 0) {
            ms = 0;
        }
        if (ms < 1000) {
            return ms + "ms";
        }
        long s = Math.round(ms / 1000.0);
        if (s < 60) {
            return s + "s";
        }
        long m = s / 60;
        if (m < 60) {
            return s % 60 == 0 ? m + "m" : m + "m" + (s % 60) + "s";
        }
        long h = m / 60;
        return h + "h" + (m % 60) + "m";
    }

    static String fmtFull(long ms) {
        if (ms < 0) {
            ms = 0;
        }
        long s = Math.round(ms / 1000.0);
        if (s < 60) {
            return s + " 秒";
        }
        long m = s / 60;
        if (m < 60) {
            return s % 60 == 0 ? m + " 分钟" : m + " 分 " + (s % 60) + " 秒";
        }
        long h = m / 60;
        return (m % 60 == 0 ? h + " 小时" : h + " 小时 " + (m % 60) + " 分");
    }

    private static String ago(long ms) {
        if (ms < 60_000L) {
            return "刚刚";
        }
        long m = ms / 60_000L;
        if (m < 60) {
            return m + " 分钟前";
        }
        long h = m / 60;
        if (h < 24) {
            return h + " 小时前";
        }
        return (h / 24) + " 天前";
    }

    private static String cpuTotalText(long cpuUs) {
        if (cpuUs >= 3_600_000_000L) {
            return String.format(Locale.US, "%.1fh", cpuUs / 3_600_000_000.0);
        }
        return Math.max(1, Math.round(cpuUs / 60_000_000.0)) + "m";
    }
}
