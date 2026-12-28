package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 系统应用冻结的降级通道：
 * ROM 拒绝对系统应用执行 pm disable-user（Cannot disable miui core packages /
 * Cannot disable system packages）时，改用 pm suspend 让应用无法后台运行。
 *
 * 状态真值：暂停态读 dumpsys package &lt;包名&gt; 里的 suspended=；
 * 批量只在「本机暂停过」的缓存集合里做一次 shell 批量查询，
 * 不对全量应用逐包 dumpsys，避免拖慢列表刷新。
 */
public final class SuspendSupport {

    private static final String PREFS = "freeze_list";
    /** 本机通过降级通道暂停过的包，仅用于后续查真值与展示。 */
    private static final String KEY_SUSPENDED = "suspended_pkgs";
    /** 旧版 suspender=root 的暂停记录已经重建过（一次性迁移标记，v2 兼容旧标记）。 */
    private static final String KEY_SUSPENDER_REPAIRED = "suspender_shell_repaired_v2";
    /** 迁移尝试次数：失败也不无限重试，最多 3 次。 */
    private static final String KEY_SUSPENDER_TRIES = "suspender_shell_tries";
    private static volatile boolean repairing;

    private static Context appCtx;

    private SuspendSupport() {
    }

    /** 无 shell（root/Shizuku 都不可用）且已授权 Dhizuku 时，走 DPM 暂停通道。 */
    private static boolean dhizukuOnly() {
        return DhizukuGate.onlyFast(appCtx);
    }

    /** pm disable-user 的返回是否属于这两类 ROM 拦截。 */
    public static boolean romBlocked(String out) {
        String low = out == null ? "" : out.toLowerCase(Locale.ROOT);
        return low.contains("cannot disable miui core packages")
                || low.contains("cannot disable system packages");
    }

    /**
     * 暂停一个包，并尽量把系统暂停提示框换成凚自己的文案。
     *
     * 通道选择与「之后怎么撤销」绑定：系统只允许 suspendingPackage 匹配的调用撤销暂停，
     * 所以 root 模式统一走 app_process CLI（suspender=com.android.shell，与 pm 命令身份一致），
     * 只有没有 root 时才走 Shizuku 的 SuspendDialogInfo（suspender 同样是 com.android.shell）。
     * suspender 绝不能写 "root"：系统的暂停弹窗会拿它当包名取资源与上报交互，
     * 不存在的包名会让系统界面进程崩溃（Package root does not exist!）。
     */
    public static PrivShell.Result suspend(Context c, String pkg, String label) {
        return suspend(c, pkg, label, 0);
    }

    /**
     * 指定用户暂停：分身（userId != 0）同样支持。
     * 系统侧 pm suspend --user N 实测可用；root 下仍走 app_process CLI，
     * 避免 pm 以 root 身份暂停后 suspender 记成 root、系统界面取不到资源而崩溃。
     */
    public static PrivShell.Result suspend(Context c, String pkg, String label, int userId) {
        if (userId != 0) {
            return suspendAsUser(c, pkg, label, userId);
        }
        if (DhizukuGate.only(c)) {
            return DhizukuGate.suspend(c, pkg, label);
        }
        // 手动选了 Dhizuku 时不允许悄悄改用 Shizuku 对话框通道
        if (AuthMode.isDhizuku(c)) {
            return new PrivShell.Result(-1, "Dhizuku 暂不可用，请重新授权", false);
        }
        if (PrivShell.rootLike() && rootSuspend(c, pkg, label)) {
            return new PrivShell.Result(0, "", false);
        }
        if (SuspendDialog.suspend(c, pkg, label)) {
            // binder 转发没有 shell 输出，成败由调用方按 dumpsys 真值复核
            return new PrivShell.Result(0, "", false);
        }
        if (PrivShell.rootLike()) {
            // uid 0 下 pm suspend 的身份是 root，PMS 会把 suspendingPackage 记成不存在的 "root"，
            // 用户点灰色图标时系统界面取不到它的资源直接崩溃（Package root does not exist!）。
            // 宁可这次失败，也绝不降级到 pm。
            Log.w("JinPm", "root suspend failed and no dialog channel: " + pkg);
            return new PrivShell.Result(-1, "suspend failed", false);
        }
        // 不静默降级：对话框通道失败必须留痕，便于区分「ROM 不支持」和「我们没传对」
        Log.w("JinPm", "dialog channel failed for " + pkg + ", fallback to pm suspend (message only)");
        return PrivShell.exec(suspendCommand(pkg, label), 20);
    }

    /**
     * root 通道：app_process 以 uid 0 调 setPackagesSuspendedAsUser 并带 SuspendDialogInfo。
     * 应用名可能带空格/中文，按 Base64(UTF-8) 传参，不经过 shell 引号。
     * suspender 用 CLI 默认值 com.android.shell，和 pm 命令身份一致，之后 pm unsuspend 能撤销。
     */
    private static PrivShell.Result suspendAsUser(Context c, String pkg, String label, int userId) {
        // Dhizuku 的 DPM 暂停只作用主用户
        if (DhizukuGate.only(c) || AuthMode.isDhizuku(c)) {
            return new PrivShell.Result(-1, "Dhizuku 只作用于主用户", false);
        }
        if (PrivShell.rootLike() && rootSuspend(c, pkg, label, userId)) {
            return new PrivShell.Result(0, "", false);
        }
        // 分身没有定制弹窗通道（SuspendDialog 拿不到目标 userId），直接走 pm；
        // suspender 是 com.android.shell，之后 pm unsuspend 能撤销
        return PrivShell.exec(suspendCommand(pkg, label, userId), 20);
    }

    private static boolean rootSuspend(Context c, String pkg, String label) {
        return rootSuspend(c, pkg, label, 0);
    }

    private static boolean rootSuspend(Context c, String pkg, String label, int userId) {
        try {
            String b64 = Base64.encodeToString(
                    (label == null ? "" : label).getBytes(StandardCharsets.UTF_8),
                    Base64.NO_WRAP);
            PrivShell.Result r = PrivShell.exec(
                    cliCommand(c, pkg, b64, null, null, userId), 20);
            if (r.code == 0 && r.out != null && r.out.contains("JIN_SUSPEND_OK")) {
                return true;
            }
            Log.w("JinPm", "root suspend failed: code=" + r.code + " out=" + r.out);
            return false;
        } catch (Throwable t) {
            Log.w("JinPm", "root suspend error: " + t);
            return false;
        }
    }

    /**
     * root 批量暂停/撤销：一条 su 命令起一个 app_process 进程处理整份名单。
     * 列表很长时逐个起进程太慢（每个要半秒以上），会表现成「转不过去」；
     * 非 root 返回 null，调用方按原来的逐个通道（Shizuku/Dhizuku）处理。
     */
    public static Map<String, Boolean> cliBatch(Context c, Collection<String> pkgs,
                                                Map<String, String> labels, boolean suspended) {
        return cliBatch(c, pkgs, labels, suspended, 0);
    }

    /** 同上，指定用户：分身实例的暂停同样由 com.android.shell 建立，pm 撤不掉。 */
    public static Map<String, Boolean> cliBatch(Context c, Collection<String> pkgs,
                                                Map<String, String> labels, boolean suspended,
                                                int userId) {
        return cliBatch(c, pkgs, labels, suspended, userId, null);
    }

    /** 批量 CLI 每处理完一个包回调一次（读取线程触发，回调里要自己切主线程）。 */
    public interface BatchListener {
        void onPackageDone(String pkg);
    }

    /** 同上，额外指定 suspender 身份（null=com.android.shell）；调 CLI 的 uid 必须是 0。 */
    public static Map<String, Boolean> cliBatch(Context c, Collection<String> pkgs,
                                                Map<String, String> labels, boolean suspended,
                                                int userId, String caller) {
        return cliBatch(c, pkgs, labels, suspended, userId, caller, null);
    }

    /** 同上；listener 非空时按 CLI 逐包输出实时回调「这个包处理完了」，用来驱动真实进度。 */
    public static Map<String, Boolean> cliBatch(Context c, Collection<String> pkgs,
                                                Map<String, String> labels, boolean suspended,
                                                int userId, String caller, BatchListener listener) {
        return cliBatch(c, pkgs, labels, suspended, userId, caller, listener, false);
    }

    /**
     * 批量暂停并在同一 CLI 进程里 force-stop（2026-12-15 优化：替代调用方再拼一条
     * `am force-stop` 脚本——200 个包 200 个 am 子进程，实测 3.4 秒）。
     * forceStop 只有 suspended=true（暂停）时生效；撤销暂停时忽略。
     */
    public static Map<String, Boolean> cliBatchForceStop(Context c, Collection<String> pkgs,
                                                         Map<String, String> labels,
                                                         int userId, BatchListener listener) {
        return cliBatch(c, pkgs, labels, true, userId, null, listener, true);
    }

    private static Map<String, Boolean> cliBatch(Context c, Collection<String> pkgs,
                                                Map<String, String> labels, boolean suspended,
                                                int userId, String caller, BatchListener listener,
                                                boolean forceStop) {
        if (c == null || pkgs == null || pkgs.isEmpty() || !PrivShell.rootLike()) {
            return null;
        }
        StringBuilder payload = new StringBuilder();
        for (String p : pkgs) {
            String label = labels == null ? null : labels.get(p);
            String b64 = label == null || label.isEmpty() ? "-"
                    : Base64.encodeToString(label.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            payload.append(p).append('|').append(b64).append('\n');
        }
        String arg = Base64.encodeToString(
                payload.toString().getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        StringBuilder cmd = new StringBuilder("CLASSPATH=")
                .append(shellQuote(c.getApplicationInfo().sourceDir))
                .append(" app_process /system/bin com.jin.freeze.lite.SuspendCli -b ")
                .append(arg).append(' ').append(userId);
        // 参数位是固定的：-b <arg> <userId> [u] [suspender]。suspended=true 时没有 "u"，
        // 但 suspender 仍必须落在 args[4] —— 用 "-" 占住 args[3] 的 u 位（CLI 里只有 "u"
        // 会被当成撤暂停；"-" 走默认的暂停分支）。
        if (!suspended) {
            cmd.append(" u");
        } else {
            cmd.append(" -");
        }
        if (caller != null && !caller.isEmpty()) {
            cmd.append(' ').append(forceStop ? caller + "#fs" : caller);
        } else if (forceStop) {
            cmd.append(' ').append("com.android.shell#fs");
        }
        PrivShell.Result r;
        if (listener != null) {
            PrivShell.LineListener ll = line -> {
                if (line != null && line.startsWith("JIN_SUSPEND_OK:")) {
                    String p = line.substring("JIN_SUSPEND_OK:".length()).trim();
                    if (!p.isEmpty()) {
                        try {
                            listener.onPackageDone(p);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            };
            r = PrivShell.exec(cmd.toString(), Math.max(30, 10 + pkgs.size()), ll);
        } else {
            r = PrivShell.exec(cmd.toString(), Math.max(30, 10 + pkgs.size()));
        }
        String out = r == null || r.out == null ? "" : r.out;
        Map<String, Boolean> result = new HashMap<>();
        for (String p : pkgs) {
            result.put(p, out.contains("JIN_SUSPEND_OK:" + p));
        }
        return result;
    }

    /**
     * 批量撤销暂停（主用户），返回真值复核后仍处于暂停态的包。
     *
     * 关键：root 跑 pm 的身份是 root，而凚的 root 通道 / 划卡锁屏用的是
     * suspendingPackage=com.android.shell；PMS 只允许 suspender 相同的调用撤销暂停，
     * 所以 pm unsuspend 会打印 "new suspended state: true" 却不生效（静默失败）。
     * 这里先批量 pm（快，覆盖 pm 自己的记录），再按真值把剩下的用一个 CLI 进程撤掉，
     * 最后才逐个按候选 suspender 兜底。
     */
    public static Set<String> unsuspendBatch(Context c, Collection<String> pkgs) {
        return unsuspendBatch(c, pkgs, null);
    }

    /** 同上；listener 非空时每撤销掉一个包就回调一次（读取线程触发），用来驱动真实进度。 */
    public static Set<String> unsuspendBatch(Context c, Collection<String> pkgs, BatchListener listener) {
        if (pkgs == null || pkgs.isEmpty()) {
            return new HashSet<>();
        }
        if (c != null) {
            prefs(c); // 初始化 appCtx，供 unsuspend / Dhizuku 判断使用
        }
        // 解冻时调用方常常把「停用态（disabled-user）」的包也递进来，这些包没被暂停过，
        // 对它们 pm unsuspend 只会空转（200 个包约 10 秒）。这里先查一次系统真值、
        // 只把确实处于暂停态的包送进 pm/CLI；不再用本地缓存做白名单——缓存可能缺项
        // （外部/旧版本挂起的包），按缓存筛会漏解冻。
        List<String> valid = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String p : pkgs) {
            if (p != null && p.matches("[A-Za-z0-9._]+") && seen.add(p)) {
                valid.add(p);
            }
        }
        if (valid.isEmpty()) {
            return new HashSet<>();
        }
        Collection<String> work = valid;
        if (!dhizukuOnly()) {
            Set<String> truth = suspendedTruth(valid);
            if (truth != null) {
                List<String> onlySusp = new ArrayList<>();
                for (String p : valid) {
                    if (truth.contains(p)) {
                        onlySusp.add(p);
                    }
                }
                work = onlySusp;
            }
        }
        if (work.isEmpty()) {
            return new HashSet<>();
        }
        if (dhizukuOnly()) {
            // 一次 DPM 调用批量恢复，避免逐包 binder（与 Hail / 冻结批量路径一致）
            DhizukuGate.setSuspendedBatch(appCtx, valid, false);
            for (String p : valid) {
                notifyDone(listener, p);
            }
            return suspendedAmong(valid);
        }
        List<String> list = new ArrayList<>();
        StringBuilder script = new StringBuilder();
        for (String p : work) {
            if (p == null || !p.matches("[A-Za-z0-9._]+")) {
                continue;
            }
            list.add(p);
            script.append("pm unsuspend --user 0 ").append(p).append(" >/dev/null 2>&1; ");
        }
        if (list.isEmpty()) {
            return new HashSet<>();
        }
        PrivShell.exec(script.toString(), Math.max(30, 8 + list.size() * 3));
        Set<String> left = suspendedTruth(list);
        if (left != null && left.isEmpty()) {
            return left;
        }
        if (left == null) {
            left = new LinkedHashSet<>(list);
        }
        // 一个进程批量撤销（处理 com.android.shell 身份的暂停）
        Map<String, Boolean> cli = cliBatch(c, left, null, false, 0, null, listener);
        Set<String> still = suspendedTruth(new ArrayList<>(left));
        if (still != null) {
            left = still;
        } else if (cli != null) {
            Set<String> remain = new LinkedHashSet<>();
            for (String p : left) {
                if (!Boolean.TRUE.equals(cli.get(p))) {
                    remain.add(p);
                }
            }
            left = remain;
        }
        if (!left.isEmpty() && cli != null) {
            // Shizuku 以 root 身份运行时，暂停记的是本应用包名（com.jin.freeze），
            // 用同一个 CLI 再按这个 suspender 撤一次
            Map<String, Boolean> jin = cliBatch(c, left, null, false, 0, "com.jin.freeze", listener);
            Set<String> afterJin = suspendedTruth(new ArrayList<>(left));
            if (afterJin != null) {
                left = afterJin;
            } else if (jin != null) {
                Set<String> remain = new LinkedHashSet<>();
                for (String p : left) {
                    if (!Boolean.TRUE.equals(jin.get(p))) {
                        remain.add(p);
                    }
                }
                left = remain;
            }
        }
        // 还有残留（hook/旧版本用了别的 suspender）：逐个按候选身份再撤一次
        if (!left.isEmpty()) {
            for (String p : new ArrayList<>(left)) {
                clearForeignSuspension(p);
                notifyDone(listener, p);
            }
            Set<String> after = suspendedTruth(new ArrayList<>(left));
            if (after != null) {
                left = after;
            }
        }
        return left;
    }

    private static void notifyDone(BatchListener listener, String pkg) {
        if (listener == null || pkg == null) {
            return;
        }
        try {
            listener.onPackageDone(pkg);
        } catch (Throwable ignored) {
        }
    }

    /**
     * pm 撤不掉时按候选 suspender 再撤一次：系统只允许 suspendingPackage 一致的调用撤销，
     * 所以逐个试 shell / 凚 / root（JinLite 服务以 shell 身份暂停、旧版本 CLI 以凚身份暂停）。
     */
    private static boolean rootUnsuspend(Context c, String pkg) {
        return rootUnsuspend(c, pkg, 0);
    }

    private static boolean rootUnsuspend(Context c, String pkg, int userId) {
        for (String caller : new String[]{"com.android.shell", "com.jin.freeze", "root"}) {
            PrivShell.Result r = PrivShell.exec(cliCommand(c, pkg, "", "u", caller, userId), 20);
            if (r.code != 0 || r.out == null || !r.out.contains("JIN_SUSPEND_OK")) {
                continue;
            }
            if (!Boolean.TRUE.equals(suspendedOne(pkg, userId))) {
                return true;
            }
        }
        return false;
    }

    /** app_process CLI 命令：CLASSPATH=<apk> app_process /system/bin <SuspendCli> pkg userId label [u] [caller]。 */
    private static String cliCommand(Context c, String pkg, String labelB64,
                                     String mode, String caller) {
        return cliCommand(c, pkg, labelB64, mode, caller, 0);
    }

    private static String cliCommand(Context c, String pkg, String labelB64,
                                     String mode, String caller, int userId) {
        String apk = c.getApplicationInfo().sourceDir;
        StringBuilder cmd = new StringBuilder("CLASSPATH=").append(shellQuote(apk))
                .append(" app_process /system/bin com.jin.freeze.lite.SuspendCli ")
                .append(pkg).append(' ').append(userId).append(' ')
                // 空正文也要占位，否则后面的 u / caller 参数会整体前移
                .append(labelB64 == null || labelB64.isEmpty() ? "-" : labelB64);
        if (mode != null) {
            cmd.append(' ').append(mode);
            if (caller != null) {
                cmd.append(' ').append(caller);
            }
        }
        return cmd.toString();
    }

    /**
     * pm suspend 的脚本形态：带上凚的正文，替换系统默认的「由 shell 所管理」。
     * 应用名可能含空格和中文标点，统一用单引号包住并转义单引号本身。
     */
    public static String suspendCommand(String pkg, String label) {
        return suspendCommand(pkg, label, 0);
    }

    /** 同上，指定用户：分身（userId != 0）也要暂停时用。 */
    public static String suspendCommand(String pkg, String label, int userId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return "pm suspend --user " + userId + " " + pkg;
        }
        return "pm suspend --user " + userId + " --dialogMessage "
                + shellQuote(SuspendDialog.message(label)) + " " + pkg;
    }

    /** POSIX shell 单引号转义：' → '\''。 */
    private static String shellQuote(String s) {
        return "'" + (s == null ? "" : s.replace("'", "'\\''")) + "'";
    }

    /**
     * 撤销暂停：先走 pm（快），输出仍是「suspended state: true」说明暂停不是 pm 身份建的
     *（JinLite 服务的 shell 身份、旧版 root CLI 的凚身份），再按候选 suspender 用 CLI 撤一次。
     */
    public static PrivShell.Result unsuspend(String pkg) {
        return unsuspend(pkg, 0);
    }

    /** 指定用户撤销暂停：分身与主用户各自独立，不能拿 --user 0 去撤 999。 */
    public static PrivShell.Result unsuspend(String pkg, int userId) {
        if (userId != 0) {
            PrivShell.Result r = PrivShell.exec("pm unsuspend --user " + userId + " " + pkg, 20);
            if (r.out == null || !r.out.contains("new suspended state: true")) {
                return r;
            }
            if (clearForeignSuspension(pkg, userId)) {
                return new PrivShell.Result(0, "", false);
            }
            return r;
        }
        if (AuthMode.isDhizuku(appCtx)) {
            // 手动 Dhizuku：只走一次 DPM 调用，不再先跑 dhizukuOnly() 的完整 ready 检查
            return DhizukuGate.unsuspend(appCtx, pkg);
        }
        if (dhizukuOnly()) {
            return DhizukuGate.unsuspend(appCtx, pkg);
        }
        // Shizuku 直接走 binder 撤销并核对真值，避免再 spawn pm 进程；
        // 旧记录挂在 com.jin.freeze/root 名下时也会逐个候选 suspender 试。
        if (PrivShell.mode() == PrivShell.Mode.SHIZUKU && appCtx != null
                && SuspendDialog.unsuspend(appCtx, pkg, userId)) {
            return new PrivShell.Result(0, "", false);
        }
        PrivShell.Result r = PrivShell.exec("pm unsuspend --user 0 " + pkg, 20);
        if (r.out == null || !r.out.contains("new suspended state: true")) {
            return r;
        }
        if (clearForeignSuspension(pkg)) {
            Log.w("JinPm", "pm unsuspend 未生效，已用 CLI 撤销 " + pkg);
            return new PrivShell.Result(0, "", false);
        }
        return r;
    }

    /**
     * 点开暂停应用时的快速撤销：root 模式下本机暂停就是 CLI 以 shell 身份建的，
     * 直接起一次 CLI 用同一身份撤销，不再先跑必然失败的 pm unsuspend、也不再 dumpsys 复核，
     * 省掉两次进程/查询耗时；CLI 失败时才退回完整兜底链路。
     */
    public static PrivShell.Result unsuspendFast(Context c, String pkg, int userId) {
        if (c != null && appCtx == null) {
            prefs(c);
        }
        // 与 Hail 的 launchApp 一致：点到暂停应用时同步做一次 DPM 取消暂停（进程内直接 binder，
        // 校验状态已缓存），回来立刻 startActivity，就不会再弹系统「应用已被暂停」确认框。
        if (userId == 0 && AuthMode.isDhizuku(appCtx)) {
            PrivShell.Result dr = DhizukuGate.unsuspend(appCtx, pkg);
            if (dr != null && dr.code == 0) {
                return dr;
            }
        }
        // Shizuku 模式优先直接 binder 撤销：毫秒级且带真值复核；
        // 不能像 root 那样只跑一次 shell CLI 就信 JIN_SUSPEND_OK（suspender 不一致时实际没撤掉）。
        if (userId == 0 && !dhizukuOnly() && !AuthMode.isDhizuku(appCtx)
                && PrivShell.prefersShizuku() && appCtx != null
                && SuspendDialog.unsuspend(appCtx, pkg, userId)) {
            return new PrivShell.Result(0, "", false);
        }
        if (userId == 0 && !dhizukuOnly() && !AuthMode.isDhizuku(appCtx)
                && !PrivShell.prefersShizuku() && appCtx != null) {
            PrivShell.Result r = PrivShell.execFast(cliCommand(appCtx, pkg, "", "u",
                    "com.android.shell", userId), 20);
            if (r != null && r.code == 0 && r.out != null && r.out.contains("JIN_SUSPEND_OK")) {
                return new PrivShell.Result(0, "", false);
            }
        }
        return unsuspend(pkg, userId);
    }

    /**
     * 仅 Shizuku 通道：按 Hail 的 HShizuku.setAppDisabled 方式 binder 直接启用并回读校验。
     * 返回 false 表示未成功或不是 Shizuku 通道，调用方自行回退原有 pm enable 路径。
     */
    public static boolean enableFastShizuku(Context c, String pkg, int userId) {
        if (c == null || pkg == null) {
            return false;
        }
        if (c != null && appCtx == null) {
            prefs(c);
        }
        if (PrivShell.mode() != PrivShell.Mode.SHIZUKU) {
            return false;
        }
        Context ctx = appCtx != null ? appCtx : c;
        return SuspendDialog.setEnabled(ctx, pkg, true, userId);
    }

    /**
     * 快捷方式热路径快速启用：Shizuku 模式直接走 binder（与 Hail 的 setAppDisabled(false) 同路），
     * 不再新起一个 pm 进程；root / Dhizuku / 其它情况回退现有 pm enable。
     */
    public static boolean enableFast(Context c, String pkg, int userId) {
        if (c != null && appCtx == null) {
            prefs(c);
        }
        if (!dhizukuOnly() && !AuthMode.isDhizuku(appCtx)
                && PrivShell.prefersShizuku() && appCtx != null
                && SuspendDialog.setEnabled(appCtx, pkg, true, userId)) {
            return true;
        }
        PrivShell.Result r = PrivShell.execFast("pm enable --user " + userId + " " + pkg, 20);
        return r != null && !r.timeout && r.code == 0;
    }

    /**
     * pm 撤不掉的暂停，按候选 suspender（shell / 凚 / root）逐个试到真值变 false。
     * 只有 root 模式可用（要起 app_process）；返回是否已撤销。
     */
    public static boolean clearForeignSuspension(String pkg) {
        return clearForeignSuspension(pkg, 0);
    }

    public static boolean clearForeignSuspension(String pkg, int userId) {
        if (appCtx == null) {
            return false;
        }
        // Shizuku（包括 shell 身份）也能通过 binder 撤销自己或其他可撤销的暂停记录，
        // 不再只有 root 模式才能兜底。
        if (PrivShell.mode() == PrivShell.Mode.SHIZUKU
                && SuspendDialog.unsuspend(appCtx, pkg, userId)) {
            return true;
        }
        if (!PrivShell.rootLike()) {
            return false;
        }
        return rootUnsuspend(appCtx, pkg, userId);
    }

    /**
     * 一次性迁移：旧版本 root 通道把 suspender 写成 "root"，系统的暂停弹窗会拿它当包名
     * 取资源、上报点击交互，点「确定」后系统界面进程直接崩溃
     * （Package root does not exist!）。升级后把仍在暂停的应用按新口径
     * （suspender=com.android.shell）重建一遍，状态保持不变。
     *
     * 关键：只有在真正处理完一轮后才落标记。之前「先落标记再判断 root」，
     * 开机时 su 还没就绪就会永久跳过，旧记录留着重演崩溃。
     */
    public static void repairLegacyRootSuspender(Context c) {
        if (c == null || repairing) {
            return;
        }
        SharedPreferences p = prefs(c);
        if (p.getBoolean(KEY_SUSPENDER_REPAIRED, false)
                || p.getInt(KEY_SUSPENDER_TRIES, 0) >= 3) {
            return;
        }
        Set<String> cached = cached(c);
        // 关键：按整机真值找 suspender=root 的暂停记录，纯靠本地缓存会漏
        //（用户清过数据 / 缓存丢过，系统里仍留着旧记录，点灰色图标还会崩）
        Set<String> legacy = findLegacyRootSuspended();
        if (legacy == null) {
            legacy = cached;
        }
        if (legacy.isEmpty()) {
            p.edit().putBoolean(KEY_SUSPENDER_REPAIRED, true).apply();
            return;
        }
        // 只有 root 通道才会写出不存在的 suspender；su 还没就绪就下次再试，不落标记
        if (PrivShell.mode() != PrivShell.Mode.ROOT) {
            return;
        }
        repairing = true;
        try {
            p.edit().putInt(KEY_SUSPENDER_TRIES, p.getInt(KEY_SUSPENDER_TRIES, 0) + 1).apply();
            boolean allDone = true;
            for (String pkg : legacy) {
                try {
                    if (!Boolean.TRUE.equals(suspendedOne(pkg))) {
                        continue;
                    }
                    if (!unsuspendAnyCaller(c, pkg)) {
                        allDone = false;
                        continue;
                    }
                    String label = labelOf(c, pkg);
                    boolean ok = rootSuspend(c, pkg, label);
                    if (!ok) {
                        PrivShell.exec(suspendCommand(pkg, label), 20);
                        ok = Boolean.TRUE.equals(suspendedOne(pkg));
                    }
                    if (!ok) {
                        allDone = false;
                        continue;
                    }
                    Log.w("JinPm", "暂停身份已重建为 shell: " + pkg);
                } catch (Throwable t) {
                    allDone = false;
                    Log.w("JinPm", "重建暂停身份失败 " + pkg + ": " + t);
                }
            }
            if (allDone) {
                p.edit().putBoolean(KEY_SUSPENDER_REPAIRED, true).apply();
            }
        } finally {
            repairing = false;
        }
    }

    /**
     * 从整机 dumpsys 里找出 suspender 写成 "root" 的暂停记录。
     * dumpsys 片段：Package [pkg] (hash): … Suspend params:
     *   suspendingPackage=&lt;0&gt;root dialogInfo=null …
     * 读不到返回 null（调用方退回本地缓存）。
     */
    private static Set<String> findLegacyRootSuspended() {
        PrivShell.Result r = PrivShell.exec("dumpsys package", 90);
        if (r == null || r.timeout || r.out == null) {
            return null;
        }
        Set<String> out = new HashSet<>();
        String current = null;
        for (String line : r.out.split("\n")) {
            String t = line.trim();
            if (t.startsWith("Package [")) {
                int end = t.indexOf(']');
                current = end > 9 ? t.substring(9, end) : null;
                continue;
            }
            if (current == null || !t.startsWith("suspendingPackage=")) {
                continue;
            }
            String v = t.substring("suspendingPackage=".length()).trim();
            int gt = v.indexOf('>');
            String pkg = gt >= 0 ? v.substring(gt + 1) : v;
            int space = pkg.indexOf(' ');
            if (space > 0) {
                pkg = pkg.substring(0, space);
            }
            if (pkg.isEmpty() || "root".equals(pkg)) {
                out.add(current);
            }
        }
        return out;
    }

    /** 按候选 suspender 逐个尝试撤销，直到真值变 false。 */
    private static boolean unsuspendAnyCaller(Context c, String pkg) {
        for (String caller : new String[]{"root", "com.android.shell", "com.jin.freeze"}) {
            PrivShell.Result r = PrivShell.exec(cliCommand(c, pkg, "", "u", caller, 0), 20);
            if (r.code == 0 && r.out != null && r.out.contains("JIN_SUSPEND_OK")
                    && !Boolean.TRUE.equals(suspendedOne(pkg))) {
                return true;
            }
        }
        return false;
    }

    /** 应用名：暂停弹窗正文用；读不到就退回包名。 */
    private static String labelOf(Context c, String pkg) {
        try {
            android.content.pm.PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    public static Set<String> cached(Context c) {
        return new HashSet<>(prefs(c).getStringSet(KEY_SUSPENDED, Collections.emptySet()));
    }

    /** 记下本机暂停成功的包。 */
    public static void remember(Context c, Collection<String> pkgs) {
        if (pkgs == null || pkgs.isEmpty()) {
            return;
        }
        Set<String> now = new HashSet<>(cached(c));
        now.addAll(pkgs);
        prefs(c).edit().putStringSet(KEY_SUSPENDED, now).apply();
    }

    public static void forget(Context c, String pkg) {
        Set<String> now = new HashSet<>(cached(c));
        if (now.remove(pkg)) {
            prefs(c).edit().putStringSet(KEY_SUSPENDED, now).apply();
        }
    }

    /** 用真值覆盖缓存（列表刷新时把已经不再暂停的清掉）。 */
    public static void replace(Context c, Collection<String> verified) {
        Set<String> next = new HashSet<>(verified);
        if (!next.equals(cached(c))) {
            prefs(c).edit().putStringSet(KEY_SUSPENDED, next).apply();
        }
    }

    /**
     * 单个包的真值：TRUE=已暂停、FALSE=未暂停、null=没读到。
     * 只给单条操作/成败判定用；列表刷新走 {@link #suspendedAmong} 的批量口径。
     */
    public static Boolean suspendedOne(String pkg) {
        return suspendedOne(pkg, 0);
    }

    /**
     * 单个包在指定用户下的暂停真值。
     * dumpsys 里每个用户一行「User 999: … suspended=true …」，所以要按行取，
     * 不能像主用户那样直接 grep 第一个 suspended=（那读到的是 User 0）。
     */
    public static Boolean suspendedOne(String pkg, int userId) {
        if (pkg == null || !pkg.matches("[A-Za-z0-9._]+")) {
            return null;
        }
        if (dhizukuOnly()) {
            return userId == 0 ? DhizukuGate.isSuspended(appCtx, pkg) : Boolean.FALSE;
        }
        if (userId != 0) {
            PrivShell.Result rr = PrivShell.exec("dumpsys package " + pkg
                    + " 2>/dev/null | grep -m1 -E '^ +User " + userId + ":'"
                    + " | grep -o 'suspended=[a-z]*'", 20);
            if (rr.timeout || rr.out == null) {
                return null;
            }
            if (rr.out.contains("suspended=true")) {
                return Boolean.TRUE;
            }
            if (rr.out.contains("suspended=false")) {
                return Boolean.FALSE;
            }
            return null;
        }
        PrivShell.Result r = PrivShell.exec("dumpsys package " + pkg
                + " 2>/dev/null | grep -m1 -o 'suspended=[a-z]*'", 20);
        if (r.timeout || r.out == null) {
            return null;
        }
        if (r.out.contains("suspended=true")) {
            return Boolean.TRUE;
        }
        if (r.out.contains("suspended=false")) {
            return Boolean.FALSE;
        }
        return null;
    }

    /**
     * 批量读真值：一条 shell 循环里逐个 dumpsys package，输出「包名 suspended=true/false」。
     * 调用方只传缓存里的暂停集合（通常 0~几个），所以开销可控。
     */
    public static Set<String> suspendedAmong(Collection<String> pkgs) {
        if (pkgs == null || pkgs.isEmpty()) {
            return new HashSet<>();
        }
        if (dhizukuOnly()) {
            return DhizukuGate.suspendedAmong(appCtx, pkgs);
        }
        String script = truthScript(pkgs);
        if (script == null) {
            return new HashSet<>();
        }
        // 名单长时逐个 dumpsys 会超过固定 30s，按包数放宽，否则会被截断成「没暂停」
        PrivShell.Result r = PrivShell.exec(script, Math.max(30, 8 + pkgs.size() * 2));
        if (r.out == null) {
            return new HashSet<>();
        }
        return parseTruth(r.out);
    }

    /**
     * 与 {@link #suspendedAmong} 同一份查询，但用哨兵区分「确实没有暂停」和「这次没读到」：
     * 返回 null 表示读失败，调用方不要拿空集合覆盖缓存；正常读到没有暂停项时返回空集合。
     */
    public static Set<String> suspendedTruth(Collection<String> pkgs) {
        return suspendedTruth(pkgs, 0);
    }

    /** 同上，读指定用户的暂停真值（分身用）。 */
    public static Set<String> suspendedTruth(Collection<String> pkgs, int userId) {
        if (pkgs == null || pkgs.isEmpty()) {
            return new HashSet<>();
        }
        if (userId != 0) {
            String script = truthScript(pkgs, userId);
            if (script == null) {
                return new HashSet<>();
            }
            PrivShell.Result r = PrivShell.exec(script + "echo __JIN_DONE__",
                    Math.max(30, 8 + pkgs.size() * 2));
            if (r == null || r.timeout || r.out == null || !r.out.contains("__JIN_DONE__")) {
                return null;
            }
            return parseTruth(r.out);
        }
        if (dhizukuOnly()) {
            // Dhizuku 的批量查询保留三态：读不到返回 null，不能当成「没有暂停」
            Map<String, Boolean> map = DhizukuGate.suspendedMap(appCtx, pkgs);
            if (map == null) {
                return null;
            }
            Set<String> out = new HashSet<>();
            for (Map.Entry<String, Boolean> e : map.entrySet()) {
                if (Boolean.TRUE.equals(e.getValue())) {
                    out.add(e.getKey());
                }
            }
            return out;
        }
        String script = truthScript(pkgs);
        if (script == null) {
            return new HashSet<>();
        }
        PrivShell.Result r = PrivShell.exec(script + "echo __JIN_DONE__",
                Math.max(30, 8 + pkgs.size() * 2));
        if (r == null || r.timeout || r.out == null || !r.out.contains("__JIN_DONE__")) {
            return null;
        }
        return parseTruth(r.out);
    }

    /**
     * 批量读暂停的创建者：包名 → suspendingPackage。
     * 系统只允许 suspendingPackage 相同的调用撤销暂停，切权失败时要靠它告诉用户
     * 这个暂停是 Dhizuku、Shell 还是凚身份留下的。读不到的不放进结果。
     */
    public static Map<String, String> suspendersAmong(Collection<String> pkgs) {
        Map<String, String> out = new HashMap<>();
        if (pkgs == null || pkgs.isEmpty()) {
            return out;
        }
        StringBuilder cmd = new StringBuilder();
        for (String p : pkgs) {
            if (p == null || !p.matches("[A-Za-z0-9._]+")) {
                continue;
            }
            cmd.append("echo -n '").append(p).append(" '; ")
                    .append("dumpsys package ").append(p)
                    .append(" 2>/dev/null | grep -m1 'suspendingPackage=' || true; ");
        }
        if (cmd.length() == 0) {
            return out;
        }
        PrivShell.Result r = PrivShell.exec(cmd.toString(),
                Math.max(20, 8 + pkgs.size() * 2));
        if (r == null || r.out == null) {
            return out;
        }
        for (String line : r.out.split("\n")) {
            String t = line.trim();
            int sp = t.indexOf(' ');
            if (sp <= 0) {
                continue;
            }
            String pkg = t.substring(0, sp);
            String rest = t.substring(sp + 1);
            int idx = rest.indexOf("suspendingPackage=");
            if (idx < 0) {
                continue;
            }
            String v = rest.substring(idx + "suspendingPackage=".length()).trim();
            int gt = v.indexOf('>');
            if (gt >= 0) {
                v = v.substring(gt + 1);
            }
            int sp2 = v.indexOf(' ');
            if (sp2 > 0) {
                v = v.substring(0, sp2);
            }
            v = v.trim();
            if (!v.isEmpty() && !"null".equals(v)) {
                out.put(pkg, v);
            }
        }
        return out;
    }

    private static final int BATCH_MIN = 24;

    private static String truthScript(Collection<String> pkgs) {
        return truthScript(pkgs, 0);
    }

    private static String truthScript(Collection<String> pkgs, int userId) {
        List<String> valid = new ArrayList<>();
        for (String p : pkgs) {
            if (p != null && p.matches("[A-Za-z0-9._]+")) {
                valid.add(p);
            }
        }
        if (valid.isEmpty()) {
            return null;
        }
        if (valid.size() >= BATCH_MIN) {
            // 全量 dump 一次，awk 里用 index(" 包1 包2 ", " " cur " ") 匹配候选包（不用正则、
            // 不受包名里 . 的影响），命中该用户第一条 User 行后取行内 suspended= 字段。
            // 实测 200 包：全量 dump + awk ≈ 1.5s，等价逐包 dumpsys ~6s。
            StringBuilder want = new StringBuilder(" ");
            for (String p : valid) {
                want.append(p).append(' ');
            }
            String sWant = want.toString();
            if (sWant.contains("'")) {
                // 合法包名字符集不含 '，这里只是兜底
                sWant = sWant.replace("'", "");
            }
            StringBuilder cmd = new StringBuilder();
            cmd.append("dumpsys package 2>/dev/null | awk -v want='").append(sWant)
                    .append("' -v uid=").append(userId)
                    .append(" '/^  Package \\[/ { split($0,a,\" \\\\[|\\\\]\"); cur=a[2]; next } ")
                    .append("cur != \"\" && index(want, \" \" cur \" \") { ")
                    .append("if (!seen[cur] && $1 == \"User\" && $2 == (uid \":\")) { seen[cur]=1; v=\"\"; ")
                    .append("for (i=1;i<=NF;i++) if ($i ~ /^suspended=/) v=$i; ")
                    .append("if (v != \"\") print cur \" \" v } }'; ");
            return cmd.toString();
        }
        StringBuilder cmd = new StringBuilder();
        for (String p : valid) {
            cmd.append("echo -n '").append(p).append(" '; ")
                    .append("dumpsys package ").append(p).append(" 2>/dev/null");
            if (userId == 0) {
                cmd.append(" | grep -m1 -o 'suspended=[a-z]*' || true; ");
            } else {
                // 分身必须取该用户自己的 User <uid>: 行；主用户那行不是它的状态。
                // 该分身没装这个包时查不到，用 echo 补换行，避免相邻包名粘成一行。
                cmd.append(" | grep \"^ *User ").append(userId)
                        .append(":\" | grep -m1 -o 'suspended=[a-z]*' || true; echo; ");
            }
        }
        return cmd.toString();
    }

    /** 解析 truthScript 的输出，只收集 suspended=true 的包名。 */
    private static Set<String> parseTruth(String out) {
        Set<String> result = new HashSet<>();
        for (String line : out.split("\n")) {
            String t = line.trim();
            int i = t.lastIndexOf(' ');
            if (i <= 0) {
                continue;
            }
            if ("suspended=true".equals(t.substring(i + 1))) {
                result.add(t.substring(0, i));
            }
        }
        return result;
    }

    private static SharedPreferences prefs(Context c) {
        if (c != null && appCtx == null) {
            appCtx = c.getApplicationContext();
        }
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
