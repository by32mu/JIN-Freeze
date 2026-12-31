package com.jin.freeze.core;

import java.util.HashMap;
import java.util.Map;

/**
 * 按 pid 的 CPU 增量采样（{@code /proc/stat} + {@code /proc/<pid>/stat}）。
 *
 * <p>给「读不到 uid_cputime」的通道兜底：Shizuku（shell uid 2000）在大多数 ROM 上读
 * {@code /proc/uid_cputime/show_uid_stat} 是 Permission denied，而原来的兜底
 * {@code dumpsys cpuinfo} 是系统缓存结果 —— 实测输出里的结束时间戳好几分钟才动一次，
 * 同一段时间内重复调用得到的是同一份百分比，表现就是快面板 CPU / 正在运行页「不刷新」。
 *
 * <p>shell 身份能读 {@code /proc/stat} 与全部 {@code /proc/<pid>/stat}（ps 也是靠它），
 * 所以这里自己采两帧求增量：百分比 = 本 pid 的 utime+stime 增量 ÷ 系统总增量 × 100 × 核数，
 * 与原先 uid_cputime 口径一致。稳态每 tick 只跑一条命令；冷启动（没有上一帧或上一帧已过时）
 * 在同一条命令里连取两帧（中间 0.3s），保证第一屏就有数。
 */
public final class ProcStatCpu {

    private ProcStatCpu() {
    }

    /** 一帧：系统总 jiffies（cpu 第一行前 8 列）+ 每个 pid 的 utime+stime。 */
    private static final class Frame {
        long total;
        final Map<Integer, Long> ticks = new HashMap<>();
    }

    private static Frame lastFrame;
    private static long lastAt;

    /** 读一帧的最小命令片段（不建正则、不关心列名，直接 cat）。 */
    private static final String FRAME_CMD =
            "grep '^cpu ' /proc/stat; cat /proc/[0-9]*/stat 2>/dev/null; ";

    /** 上一帧太旧就重新连取两帧，避免拿着很久以前的帧算出无意义的平均值。 */
    private static final long REUSE_MS = 30000;

    /**
     * 采一帧并返回「pid → CPU%」。首次或上一帧已超时时命令里会连取两帧，
     * 所以第一帧就有结果；返回空表表示这次没取到有效增量（调用方可继续走旧兜底）。
     */
    public static Map<Integer, Double> sample(int timeoutSeconds) {
        boolean cold = lastFrame == null
                || android.os.SystemClock.elapsedRealtime() - lastAt > REUSE_MS;
        String cmd = cold ? (FRAME_CMD + "echo '@@M'; sleep 0.3; " + FRAME_CMD) : FRAME_CMD;
        PrivShell.Result r = PrivShell.exec(cmd, timeoutSeconds);
        String raw = r == null || r.out == null ? "" : r.out;
        return parse(raw);
    }

    /** 解析 {@link #sample} 的命令输出并更新缓存。 */
    public static Map<Integer, Double> parse(String raw) {
        Map<Integer, Double> out = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        int mark = raw.indexOf("@@M");
        Frame prev;
        Frame cur;
        if (mark >= 0) {
            prev = parseFrame(raw.substring(0, mark));
            cur = parseFrame(raw.substring(mark + 3));
        } else {
            prev = lastFrame;
            cur = parseFrame(raw);
        }
        if (cur == null || cur.total <= 0 || cur.ticks.isEmpty()) {
            // 这次没读到（权限 / 中断），不冲掉上一帧缓存
            return out;
        }
        lastFrame = cur;
        lastAt = android.os.SystemClock.elapsedRealtime();
        if (prev == null || prev.total <= 0 || cur.total <= prev.total) {
            return out;
        }
        long dTotal = cur.total - prev.total;
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        for (Map.Entry<Integer, Long> e : cur.ticks.entrySet()) {
            Long before = prev.ticks.get(e.getKey());
            if (before == null) {
                continue;
            }
            long d = e.getValue() - before;
            if (d <= 0) {
                continue;
            }
            double pct = 100.0 * d / dTotal * cores;
            if (pct >= 0.05) {
                out.put(e.getKey(), pct);
            }
        }
        return out;
    }

    /**
     * raw 里是否带有 {@code /proc/uid_cputime/show_uid_stat} 的「uid: utime stime」行。
     * 被 SELinux 挡住时 cat 没有任何输出，raw 里只剩 cpu 行与 ps 表。
     */
    public static boolean hasUidStat(String raw) {
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        final int n = raw.length();
        int i = 0;
        while (i < n) {
            int eol = raw.indexOf('\n', i);
            if (eol < 0) {
                eol = n;
            }
            int p = i;
            while (p < eol && raw.charAt(p) == ' ') {
                p++;
            }
            if (p < eol && raw.charAt(p) >= '0' && raw.charAt(p) <= '9') {
                int q = p;
                while (q < eol && raw.charAt(q) >= '0' && raw.charAt(q) <= '9') {
                    q++;
                }
                if (q < eol && raw.charAt(q) == ':') {
                    return true;
                }
            }
            i = eol + 1;
        }
        return false;
    }

    /** 解析一帧：cpu 行 + 各进程 stat 行（手写游标，避免每 tick 编译正则）。 */
    private static Frame parseFrame(String block) {
        if (block == null || block.isEmpty()) {
            return null;
        }
        Frame f = new Frame();
        boolean saw = false;
        final int n = block.length();
        int i = 0;
        while (i < n) {
            int eol = block.indexOf('\n', i);
            if (eol < 0) {
                eol = n;
            }
            int p = i;
            while (p < eol && block.charAt(p) <= ' ') {
                p++;
            }
            if (p < eol) {
                char c0 = block.charAt(p);
                if (c0 == 'c' && block.startsWith("cpu ", p)) {
                    long sum = 0;
                    int q = p + 3;
                    int idx = 0;
                    while (q < eol && idx < 8) {
                        while (q < eol && block.charAt(q) == ' ') {
                            q++;
                        }
                        int st = q;
                        while (q < eol && block.charAt(q) != ' ') {
                            q++;
                        }
                        if (q > st) {
                            sum += parseLong(block, st, q, 0);
                            idx++;
                        }
                    }
                    if (idx > 0) {
                        f.total = sum;
                        saw = true;
                    }
                } else if (c0 >= '0' && c0 <= '9') {
                    int q = p;
                    while (q < eol && block.charAt(q) != ' ') {
                        q++;
                    }
                    int pid = (int) parseLong(block, p, q, 0);
                    // comm 里可能有空格和括号，取这一行最后一个 ')' 之后才是字段区
                    int lp = -1;
                    for (int k = eol - 1; k > q; k--) {
                        if (block.charAt(k) == ')') {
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
                        while (r < eol && block.charAt(r) == ' ') {
                            r++;
                        }
                        int st = r;
                        while (r < eol && block.charAt(r) != ' ') {
                            r++;
                        }
                        if (r > st) {
                            if (idx == 11) {
                                utime = parseLong(block, st, r, 0);
                            } else if (idx == 12) {
                                stime = parseLong(block, st, r, 0);
                                break;
                            }
                            idx++;
                        }
                    }
                    if (pid > 0) {
                        f.ticks.put(pid, utime + stime);
                        saw = true;
                    }
                }
            }
            i = eol + 1;
        }
        return saw ? f : null;
    }

    private static long parseLong(String s, int from, int to, long def) {
        long v = 0;
        int i = from;
        boolean neg = false;
        if (i < to && (s.charAt(i) == '-' || s.charAt(i) == '+')) {
            neg = s.charAt(i) == '-';
            i++;
        }
        boolean any = false;
        for (; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            v = v * 10 + (c - '0');
            any = true;
        }
        if (!any) {
            return def;
        }
        return neg ? -v : v;
    }
}