package com.jin.freeze.core;

import java.util.HashMap;
import java.util.Map;

/**
 * {@code dumpsys cpuinfo} 兜底采样：解析出「包名 → 百分比」。
 *
 * <p>正路是 {@code /proc/uid_cputime/show_uid_stat}（按 uid 取增量，最准最省），
 * 但它在新 ROM 上常被 SELinux 挡住 —— HyperOS / Android 14 的 Redmi K30 Pro 上
 * 连 shell（uid 2000，Shizuku 就是它）读都是 Permission denied，结果整页 CPU 全是 0%。
 * 这时退回 {@code dumpsys cpuinfo}：一条命令实测 20ms，够填满列表。
 *
 * <p>解析规则：顶层条目是「两个空格缩进 + 百分比 + pid/名字」，四个空格的是这一项自己的
 * user/kernel 拆分（跳过，否则会翻倍）。冒号后面的线程名归到前面的进程名下累加。
 */
public final class ProcCpuInfo {

    private ProcCpuInfo() {
    }

    /** 起一次 dumpsys cpuinfo 并解析；失败返回空表（调用方据此保持原值）。 */
    public static Map<String, Double> read(long timeoutSeconds) {
        PrivShell.Result r = PrivShell.exec("dumpsys cpuinfo", (int) timeoutSeconds);
        String raw = r == null || r.out == null ? "" : r.out;
        return parse(raw);
    }

    /** 纯解析，方便单独核对输出。 */
    public static Map<String, Double> parse(String raw) {
        Map<String, Double> pct = new HashMap<>();
        if (raw == null || raw.isEmpty()) {
            return pct;
        }
        for (String line : raw.split("\n")) {
            if (!line.startsWith("  ") || line.startsWith("   ")) {
                continue;      // 只取顶层条目
            }
            String s = line.trim();
            int pctEnd = s.indexOf('%');
            if (pctEnd <= 0) {
                continue;
            }
            double v;
            try {
                v = Double.parseDouble(s.substring(0, pctEnd).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            if (v <= 0) {
                continue;
            }
            String rest = s.substring(pctEnd + 1).trim();
            int slash = rest.indexOf('/');
            if (slash < 0) {
                continue;
            }
            String tail = rest.substring(slash + 1);
            int colon = tail.indexOf(':');
            String name = (colon > 0 ? tail.substring(0, colon) : tail).trim();
            if (name.isEmpty()) {
                continue;
            }
            // 形如 com.foo:remote → 归到 com.foo
            String base = name.contains(":") ? name.substring(0, name.indexOf(':')) : name;
            if (!base.contains(".")) {
                continue;      // 纯进程名（system_server 之类）没有包名，跳过
            }
            Double before = pct.get(base);
            pct.put(base, (before == null ? 0 : before) + v);
        }
        return pct;
    }
}