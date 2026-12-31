package com.jin.freeze.core.lsp.tomb;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.content.Context;


import com.jin.freeze.core.AppKey;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.Whitelist;
import java.util.HashMap;
import java.util.Map;

/**
 * 列表即停Lite 的本机能力判定：
 * - 模块写下的 hook 安装结果（/data/system/jin_hook_status）
 * - 模块每种方式最近一次真实结果（/data/system/jin_tomb_result）
 * - 本机 cgroup 布局、freezer 挂载、SELinux、路径可写性
 *
 * 用于两处：进入凚时提示「当前方式在本机不可用 + 建议换哪个」，以及诊断包。
 */
public final class TombCapability {

    public static final class Report {
        public String mode = "";
        /** 最近一次实测已成功冻结。 */
        public boolean ok;
        /** 当前方式是否可用（未实测过时按能力探测判断）。 */
        public boolean available = true;
        public String reason = "";
        public String reasonText = "";
        /** 能力仍可用、但最近一次运行失败的原因（仅提示，不影响推荐）。 */
        public String lastFailure = "";
        public String suggestionMode;
        public String suggestionText;

        public boolean hookLoaded;
        public boolean hookPartial;
        public String hookRaw = "";
        /** 模块实际加载时间（毫秒时间戳），0 = 未知。 */
        public long hookTime;
        public String selinux = "";
        /** 本次开机的 boot id 与模块能力自检原文（/data/system/jin_tomb_cap）。 */
        public String bootId = "";
        public String capRaw = "";
        public String capBoot = "";
        public String capV2 = "";
        public String capV1 = "";
        public String capKill = "";
        public String capApi = "";
        public String selfCgroup = "";
        public String freezePath = "";
        public boolean freezeExists;
        public boolean freezeWritable;
        public boolean v1Mount;
        public boolean v1Group;
        public String resultRaw = "";
        public String statusRaw = "";
        public Map<String, String[]> results = new HashMap<>();
        public boolean v2Ok = true;
        public boolean v1Ok = true;
        public boolean killOk = true;
        public boolean apiOk = true;
    }

    private static final long CACHE_MS = 15000L;
    private static volatile Report cached;
    private static volatile long cachedAt;

    private TombCapability() {
    }

    public static Report probe(Context context, boolean force) {
        String mode = TombConfig.tombMode(context);
        long now = android.os.SystemClock.elapsedRealtime();
        Report hit = cached;
        if (!force && hit != null && mode.equals(hit.mode) && now - cachedAt < CACHE_MS) {
            return hit;
        }
        Report report = probeNow(context, mode);
        cached = report;
        cachedAt = now;
        return report;
    }

    private static Report probeNow(Context context, String mode) {
        Report r = new Report();
        r.mode = mode;

        String raw = run(
                "echo '#SELF#'; cat /proc/self/cgroup 2>/dev/null\n"
                        + "echo '#BOOT#'; cat /proc/sys/kernel/random/boot_id 2>/dev/null\n"
                        + "echo '#SELINUX#'; getenforce 2>/dev/null\n"
                        + "echo '#HOOK#'; cat /data/system/jin_hook_status 2>/dev/null\n"
                        + "echo '#CAP#'; cat /data/system/jin_tomb_cap 2>/dev/null\n"
                        + "echo '#RESULT#'; cat /data/system/jin_tomb_result 2>/dev/null\n"
                        + "echo '#STATUS#'; cat /data/system/jin_tomb_status 2>/dev/null\n");
        r.selfCgroup = section(raw, "#SELF#", "#BOOT#").trim();
        String bootId = section(raw, "#BOOT#", "#SELINUX#").trim();
        r.bootId = bootId;
        r.selinux = section(raw, "#SELINUX#", "#HOOK#").trim();
        r.hookRaw = section(raw, "#HOOK#", "#CAP#").trim();
        r.capRaw = section(raw, "#CAP#", "#RESULT#").trim();
        r.resultRaw = section(raw, "#RESULT#", "#STATUS#").trim();
        r.statusRaw = section(raw, "#STATUS#", null).trim();

        parseHook(r, bootId);
        parseCap(r, bootId);
        parseResults(r);

        // 用真实应用进程的 0:: cgroup 拼 cgroup.freeze，和模块冻结时的定位方式完全一致
        // （root shell 自己的 0:: 往往是 /，拼出来的路径根本不存在，不能拿它判断）
        probeFreezePath(r);

        // cgroup v1 freezer 挂载与 FROZEN 组
        String v1 = run("mp=$(grep -w freezer /proc/mounts | head -1 | awk '{print $2}'); "
                + "if [ -n \"$mp\" ]; then echo MOUNT:$mp; "
                + "find \"$mp\" -maxdepth 4 -name freezer.state 2>/dev/null | head -3; "
                + "else echo NO_MOUNT; fi");
        r.v1Mount = v1.contains("MOUNT:");
        r.v1Group = false;
        for (String line : v1.split("\n")) {
            if (!line.contains("freezer.state")) {
                continue;
            }
            String state = run("cat '" + line.trim() + "' 2>/dev/null").trim();
            if ("FROZEN".equals(state)) {
                r.v1Group = true;
                break;
            }
        }

        evaluate(r);
        if (!mode.isEmpty() && !r.available) {
            pickSuggestion(r);
        }
        return r;
    }

    /**
     * 与模块真实冻结同一套路径定位：挑一个普通应用进程，读它的 /proc/pid/cgroup 的 0:: 相对路径，
     * 拼成 /sys/fs/cgroup&lt;相对&gt;/cgroup.freeze 再检查存在与可写。
     */
    private static void probeFreezePath(Report r) {
        String out = run(
                "f=\"\"\n"
                        + "for d in /proc/[0-9]*; do\n"
                        + "  pid=${d#/proc/}\n"
                        + "  [ \"$pid\" = \"$$\" ] && continue\n"
                        + "  uid=$(awk '/^Uid:/{print $2; exit}' \"$d/status\" 2>/dev/null)\n"
                        + "  [ -n \"$uid\" ] && [ \"$uid\" -ge 10000 ] || continue\n"
                        + "  rel=$(awk -F'::' '/^0::/{print $2; exit}' \"$d/cgroup\" 2>/dev/null)\n"
                        + "  [ -n \"$rel\" ] || continue\n"
                        + "  f=\"/sys/fs/cgroup$rel/cgroup.freeze\"\n"
                        + "  [ -e \"$f\" ] || continue\n"
                        + "  break\n"
                        + "done\n"
                        + "echo \"$f\"\n"
                        + "if [ -n \"$f\" ]; then\n"
                        + "  if [ -e \"$f\" ]; then echo EXISTS; else echo MISSING; fi\n"
                        + "  if [ -w \"$f\" ]; then echo WRITABLE; else echo NOWRITE; fi\n"
                        + "fi\n");
        int nl = out.indexOf('\n');
        r.freezePath = (nl >= 0 ? out.substring(0, nl) : out).trim();
        r.freezeExists = out.contains("EXISTS");
        r.freezeWritable = out.contains("WRITABLE");
    }

    private static void parseHook(Report r, String bootId) {
        if (r.hookRaw.isEmpty()) {
            r.hookLoaded = false;
            return;
        }
        String line = r.hookRaw.split("\n")[0].trim();
        for (String part : line.split("\\|")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = part.substring(0, eq);
            String value = part.substring(eq + 1);
            if ("boot".equals(key)) {
                r.hookLoaded = bootId != null && bootId.equals(value.trim());
            } else if ("time".equals(key)) {
                try {
                    r.hookTime = Long.parseLong(value.trim());
                } catch (NumberFormatException ignored) {
                }
            } else if ("fail".equals(key)) {
                try {
                    r.hookPartial = Integer.parseInt(value.trim()) > 0;
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    /**
     * 解析模块开机自检写下的能力报告：v2/v1/kill/api 的真实可写性。
     * 只认本次开机的报告，boot id 对不上就丢弃，避免上次开机的旧结论误导。
     */
    private static void parseCap(Report r, String bootId) {
        if (r.capRaw.isEmpty()) {
            return;
        }
        for (String line : r.capRaw.split("\n")) {
            line = line.trim();
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq);
            String value = line.substring(eq + 1).trim();
            switch (key) {
                case "boot":
                    r.capBoot = value;
                    break;
                case "selinux":
                    if (r.selinux.isEmpty()) {
                        r.selinux = value;
                    }
                    break;
                case "v2":
                    r.capV2 = firstPart(value);
                    break;
                case "v1":
                    r.capV1 = firstPart(value);
                    break;
                case "kill":
                    r.capKill = value;
                    break;
                case "api":
                    r.capApi = value;
                    break;
                default:
                    break;
            }
        }
        if (bootId != null && !bootId.isEmpty() && !r.capBoot.isEmpty()
                && !bootId.equals(r.capBoot)) {
            r.capV2 = "";
            r.capV1 = "";
            r.capKill = "";
            r.capApi = "";
        }
    }

    /** cap 行格式是「状态|路径」，只取状态。 */
    private static String firstPart(String value) {
        int bar = value.indexOf('|');
        return bar >= 0 ? value.substring(0, bar) : value;
    }

    private static void parseResults(Report r) {
        for (String line : r.resultRaw.split("\n")) {
            String[] parts = line.trim().split("\\|", -1);
            if (parts.length < 5) {
                continue;
            }
            r.results.put(parts[0], new String[]{
                    parts[1], parts[2], parts[3], parts[4]});
        }
    }

    private static void evaluate(Report r) {
        // 推荐与禁选只看「能不能写」：模块在 system_server 里实测的 cap 最可信，
        // 没有 cap 再退回 App 侧采样探测。最近一次运行失败（应用没进程等）不能推翻能力结论，
        // 否则会出现「v2 可写却推荐 kill」。
        boolean canV2 = !r.capV2.isEmpty() ? "ok".equals(r.capV2)
                : (r.freezeExists && r.freezeWritable);
        boolean canV1 = !r.capV1.isEmpty() ? "ok".equals(r.capV1)
                : (r.v1Mount && r.v1Group);
        boolean canKill = !r.capKill.isEmpty() ? !"denied".equals(r.capKill)
                : r.hookLoaded;
        boolean canApi = !r.capApi.isEmpty() ? "ok".equals(r.capApi)
                : r.hookLoaded;
        r.v2Ok = canV2;
        r.v1Ok = canV1;
        r.killOk = canKill;
        r.apiOk = canApi;

        if (r.mode.isEmpty()) {
            r.available = true;
            return;
        }
        if (!r.hookLoaded) {
            r.available = false;
            r.reason = "hook_missing";
            r.reasonText = "LSPosed 模块没有加载到系统框架（作用域未勾选「系统框架」，或更新后还没重启）";
            return;
        }
        String[] last = r.results.get(r.mode);
        if (last != null && "true".equals(last[0])) {
            r.ok = true;
            r.available = true;
            r.reason = "ok";
            r.reasonText = "最近一次冻结已成功（" + last[2] + "）";
            return;
        }
        // 能力不可用：给出明确原因，并允许降级推荐
        String capabilityReason = capabilityFailure(r);
        if (capabilityReason != null) {
            r.available = false;
            r.reason = capabilityReason;
            r.reasonText = reasonText(capabilityReason);
            return;
        }
        // 能力可用：即使上次运行失败也保持可选与推荐（多半是目标应用当时没进程）
        r.available = true;
        if (last != null) {
            r.lastFailure = last[1];
            r.reason = last[1];
            r.reasonText = "方式可用；最近一次冻结失败：" + reasonText(last[1]);
        } else {
            r.reason = "ok";
            r.reasonText = "方式可用（还没实测到冻结）";
        }
    }

    /** 当前方式在能力层面不可用时返回失败码；能力可用返回 null。 */
    private static String capabilityFailure(Report r) {
        switch (r.mode) {
            case "v2":
                if (r.v2Ok) {
                    return null;
                }
                return !r.capV2.isEmpty() ? capReason("v2", r.capV2)
                        : (r.freezeExists ? "write_denied" : "no_path");
            case "v1":
                if (r.v1Ok) {
                    return null;
                }
                return !r.capV1.isEmpty() ? capReason("v1", r.capV1)
                        : (!r.v1Mount ? "v1_no_mount" : "v1_no_group");
            case "kill":
                return r.killOk ? null : "signal_failed";
            case "api":
                return r.apiOk ? null : "api_unavailable";
            default:
                return null;
        }
    }

    /** 把模块自检的状态翻译成统一的失败码。 */
    private static String capReason(String mode, String cap) {
        if ("v2".equals(mode)) {
            if ("no_path".equals(cap)) {
                return "no_path";
            }
            return "write_denied";
        }
        if ("v1".equals(mode)) {
            if ("no_mount".equals(cap)) {
                return "v1_no_mount";
            }
            if ("no_group".equals(cap)) {
                return "v1_no_group";
            }
            return "write_denied";
        }
        return "write_denied";
    }

    private static void pickSuggestion(Report r) {
        String[][] candidates = {
                {"v2", r.v2Ok ? "cgroup v2 进程冻结" : ""},
                {"v1", r.v1Ok ? "cgroup v1 freezer" : ""},
                {"kill", r.killOk ? "SIGSTOP，兼容性最好" : ""},
                {"api", r.apiOk ? "系统 freezer（实验性）" : ""},
        };
        for (String[] candidate : candidates) {
            if (candidate[0].equals(r.mode) || candidate[1].isEmpty()) {
                continue;
            }
            r.suggestionMode = candidate[0];
            r.suggestionText = candidate[1];
            return;
        }
    }

    public static String reasonText(String reason) {
        if (reason == null) {
            return "未知原因";
        }
        switch (reason) {
            case "hook_missing":
                return "LSPosed 模块没有加载到系统框架（作用域未勾选「系统框架」，或更新后还没重启）";
            case "no_path":
                return "找不到 cgroup.freeze 路径（内核或 ROM 不支持该方式）";
            case "write_denied":
                return "写入 cgroup.freeze 被拒绝（SELinux 或权限不足）";
            case "permission":
                return "权限不足（需要 root 或 Shizuku）";
            case "v1_no_mount":
                return "本机没有挂载 cgroup v1 freezer";
            case "v1_no_group":
                return "freezer 已挂载，但没有可用的 FROZEN 组";
            case "api_unavailable":
                return "系统冻结接口不可用（Process.setProcessFrozen 不存在或被隐藏）";
            case "signal_failed":
                return "发送 SIGSTOP 失败";
            case "no_pid":
                return "目标应用当前没有运行中的进程";
            case "no_uid":
                return "找不到目标应用的 uid";
            case "ok":
                return "已生效";
            default:
                return reason;
        }
    }

    private static String section(String raw, String start, String end) {
        int from = raw.indexOf(start);
        if (from < 0) {
            return "";
        }
        from += start.length();
        int to = end == null ? raw.length() : raw.indexOf(end, from);
        if (to < 0) {
            to = raw.length();
        }
        return raw.substring(from, to);
    }

    private static String run(String script) {
        PrivShell.Result result = PrivShell.exec(script, 15);
        if (result == null) {
            return "";
        }
        return result.out == null ? "" : result.out;
    }

    /** 诊断包用：即停Lite 专项完整报告。 */
    public static String buildReport(Context context) {
        Report r = probe(context, true);
        StringBuilder sb = new StringBuilder();
        sb.append("列表即停Lite 诊断\n==========\n\n");
        sb.append("选中方式：").append(r.mode.isEmpty() ? "未开启" : r.mode).append('\n');
        sb.append("判定：").append(r.mode.isEmpty() ? "未开启"
                : (r.available
                ? (r.ok ? "已生效"
                : (!r.lastFailure.isEmpty()
                ? "方式可用；最近一次失败：" + reasonText(r.lastFailure)
                : "方式可用（还没实测到冻结）"))
                : "不可用：" + r.reasonText)).append('\n');
        sb.append("本次 boot id：").append(r.bootId.isEmpty() ? "未知" : r.bootId).append('\n');
        if (r.suggestionMode != null) {
            sb.append("建议：改用 ").append(r.suggestionMode)
                    .append("（").append(r.suggestionText).append("）\n");
        }
        sb.append('\n');
        sb.append("hook 状态：").append(r.hookLoaded ? "已加载到 system_server"
                        : "未加载或本次开机未写入")
                .append(r.hookPartial ? "（部分 hook 安装失败）" : "")
                .append(r.hookTime > 0 ? "，加载于 " + new java.text.SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                        .format(new java.util.Date(r.hookTime)) : "")
                .append('\n');
        sb.append("SELinux：").append(r.selinux.isEmpty() ? "未知" : r.selinux).append('\n');
        sb.append("能力自检（/data/system/jin_tomb_cap）：")
                .append(r.capRaw.isEmpty() ? "（无，模块可能未加载或还没自检）"
                        : r.capRaw.replace("\n", " | "))
                .append('\n');
        sb.append('\n');
        sb.append("cgroup 布局\n");
        sb.append("  root 自身 cgroup：").append(r.selfCgroup.replace("\n", " | ")).append('\n');
        sb.append("  freeze 路径：").append(r.freezePath.isEmpty() ? "未找到" : r.freezePath)
                .append(r.freezeExists ? "（存在" : "（不存在")
                .append(r.freezeWritable ? "，可写）" : "，不可写）").append('\n');
        sb.append("  cgroup v1：").append(r.v1Mount ? "有 freezer 挂载" : "没有 freezer 挂载")
                .append(r.v1Group ? "，有 FROZEN 组" : "，无 FROZEN 组").append('\n');
        sb.append('\n');
        sb.append("四种方式\n");
        sb.append("  v1  ：").append(r.v1Ok ? "可用" : "不可用")
                .append(lastOf(r, "v1")).append('\n');
        sb.append("  v2  ：").append(r.v2Ok ? "可用" : "不可用")
                .append(lastOf(r, "v2")).append('\n');
        sb.append("  kill：").append(r.killOk ? "可用" : "不可用")
                .append(lastOf(r, "kill")).append('\n');
        sb.append("  api ：").append(r.apiOk ? "可用/未验证" : "不可用")
                .append(lastOf(r, "api")).append('\n');
        sb.append('\n');
        sb.append("最近一次结果原文（/data/system/jin_tomb_result）\n")
                .append(r.resultRaw.isEmpty() ? "（无）\n" : r.resultRaw).append('\n');
        sb.append("hook 状态原文（/data/system/jin_hook_status）\n")
                .append(r.hookRaw.isEmpty() ? "（无）\n" : r.hookRaw).append('\n');
        sb.append("当前即停集合（/data/system/jin_tomb_status）\n")
                .append(r.statusRaw.isEmpty() ? "（无）\n" : r.statusRaw).append('\n');
        return sb.toString();
    }

    private static String lastOf(Report r, String mode) {
        String[] value = r.results.get(mode);
        if (value == null) {
            return "（本次开机还没尝试过）";
        }
        return "；最近一次：" + ("true".equals(value[0]) ? "成功" : "失败（" + reasonText(value[1]) + "）")
                + "，应用 " + value[2];
    }
}