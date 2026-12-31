package com.jin.freeze.core.auth.root;

import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.Shell;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Field;
import java.util.Locale;

/**
 * Root 通道冻结系统应用的补充路径。
 *
 * 部分 ROM 的 shell 身份 {@code pm disable-user} 会拒绝系统应用（Cannot disable system packages），
 * 但以 uid 0 身份直调 {@code IPackageManager.setApplicationEnabledSetting} 可以成功；
 * 成功后补一次 {@code am force-stop}，让目标真正进入 stopped 状态。
 *
 * 只在 Root（RootLite / RootFlash 的手动、批量等 shell 路径）且目标是系统应用时生效；
 * Shizuku、Dhizuku 以及普通第三方应用的命令和速度保持不变。
 */
public final class RootFreeze {

    private static volatile int tx = -2; // -2 未读取，-1 读取失败

    private RootFreeze() {
    }

    public static final class Outcome {
        public final PrivShell.Result result;
        public final String cmd;

        Outcome(PrivShell.Result result, String cmd) {
            this.result = result;
            this.cmd = cmd;
        }
    }

    public static boolean isRootShell() {
        return PrivShell.mode() == PrivShell.Mode.ROOT;
    }

    public static String pkgName(String pkgOrKey) {
        if (pkgOrKey == null) {
            return "";
        }
        int i = pkgOrKey.indexOf('@');
        return i >= 0 ? pkgOrKey.substring(0, i) : pkgOrKey;
    }

    public static boolean isSystemApp(Context c, String pkgOrKey) {
        if (c == null) {
            return false;
        }
        String pkg = pkgName(pkgOrKey);
        if (pkg.isEmpty()) {
            return false;
        }
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(pkg,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                    | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    public static String forceStopCmd(String pkgOrKey, int userId) {
        return "am force-stop --user " + userId + " " + pkgName(pkgOrKey);
    }

    /** Root 下直调 IPackageManager 停用系统应用的事务命令；拿不到事务号返回 null。 */
    public static String binderDisableCmd(String pkgOrKey, int userId) {
        int code = transactionCode();
        if (code <= 0) {
            return null;
        }
        return "service call package " + code + " s16 " + pkgName(pkgOrKey)
                + " i32 3 i32 0 i32 " + userId + " >/dev/null 2>&1";
    }

    /**
     * 单次冻结/解冻统一入口。
     * 非 Root 或非系统应用直接返回原 pm 结果；Root 系统应用冻结失败时再走 binder 兜底，
     * 以系统停用名单核验兜底是否真的成功，成功后补 force-stop。
     */
    public static Outcome execPm(Context c, String pkgOrKey, int userId, boolean freeze,
                                 String pmCmd, int timeoutSeconds) {
        PrivShell.Result r = PrivShell.exec(pmCmd, timeoutSeconds);
        String executed = pmCmd;
        if (!freeze || c == null || !isRootShell()) {
            return new Outcome(r, executed);
        }
        String pkg = pkgName(pkgOrKey);
        if (!isSystemApp(c, pkg)) {
            return new Outcome(r, executed);
        }
        if (!pmOk(r)) {
            String binder = binderDisableCmd(pkg, userId);
            if (binder != null) {
                executed = executed + " || " + binder;
                PrivShell.Result br = PrivShell.exec(binder, timeoutSeconds);
                if (!br.timeout && isDisabled(pkg, userId, timeoutSeconds)) {
                    r = new PrivShell.Result(0,
                            "Package " + pkg + " new state: disabled-user", false);
                }
            }
        }
        if (pmOk(r)) {
            String fs = forceStopCmd(pkg, userId);
            executed = executed + " ; " + fs;
            PrivShell.exec(fs, timeoutSeconds);
        }
        return new Outcome(r, executed);
    }

    /**
     * 给批量 shell 脚本生成单个包的冻结命令。
     * 非 Root / 非系统应用原样返回 pm 命令；Root 系统应用先跑 pm，失败或未输出 disabled 时
     * 用 service call 直调 binder 并核验停用名单，成功打印干净的 disabled 输出后补 force-stop。
     */
    public static String batchFreezeCommand(Context c, String pkgOrKey, int userId, String baseCmd) {
        if (c == null || !isRootShell()) {
            return baseCmd;
        }
        String pkg = pkgName(pkgOrKey);
        if (!isSystemApp(c, pkg)) {
            return baseCmd;
        }
        int code = transactionCode();
        StringBuilder s = new StringBuilder();
        s.append("orig=$(").append(baseCmd).append(" 2>&1); out=\"$orig\"; ")
                .append("case \"$orig\" in *\"new state: disabled\"*) ;; *) ");
        if (code > 0) {
            s.append("service call package ").append(code).append(" s16 ").append(pkg)
                    .append(" i32 3 i32 0 i32 ").append(userId).append(" >/dev/null 2>&1; ")
                    .append("if pm list packages -d --user ").append(userId)
                    .append(" | grep -qx \"package:").append(pkg).append("\"; then out=\"Package ")
                    .append(pkg).append(" new state: disabled-user\"; fi; ");
        }
        s.append(";; esac; echo \"$out\"; ")
                .append("case \"$out\" in *\"new state: disabled\"*) ")
                .append(forceStopCmd(pkg, userId)).append(" ;; esac");
        return s.toString();
    }

    /** 后台并发批量任务：保持原命令的 >/dev/null 2>&1 & 语义，根路径复杂命令整体加子 shell。 */
    public static String backgroundFreezeJob(Context c, String pkgOrKey, int userId, String baseCmd) {
        String snippet = batchFreezeCommand(c, pkgOrKey, userId, baseCmd);
        if (snippet.equals(baseCmd)) {
            return baseCmd + " >/dev/null 2>&1 & ";
        }
        return "{ " + snippet + "; } >/dev/null 2>&1 & ";
    }

    private static boolean pmOk(PrivShell.Result r) {
        if (r == null || r.timeout || r.code != 0) {
            return false;
        }
        String low = r.out == null ? "" : r.out.toLowerCase(Locale.ROOT);
        return !low.contains("error") && !low.contains("exception")
                && !low.contains("failure") && !low.contains("denied");
    }

    private static boolean isDisabled(String pkg, int userId, int timeoutSeconds) {
        PrivShell.Result d = PrivShell.exec("pm list packages -d --user " + userId, timeoutSeconds);
        if (d == null || d.timeout || d.out == null) {
            return false;
        }
        String want = "package:" + pkg;
        for (String line : d.out.split("\n")) {
            if (line.trim().equals(want)) {
                return true;
            }
        }
        return false;
    }

    /** 反射读取 IPackageManager$Stub 的 setApplicationEnabledSetting 事务号（同冰箱做法）。 */
    private static int transactionCode() {
        int cached = tx;
        if (cached != -2) {
            return cached;
        }
        synchronized (RootFreeze.class) {
            if (tx != -2) {
                return tx;
            }
            try {
                HiddenApiBypass.setHiddenApiExemptions("L");
                Class<?> stub = Class.forName("android.content.pm.IPackageManager$Stub");
                Field f = stub.getDeclaredField("TRANSACTION_setApplicationEnabledSetting");
                f.setAccessible(true);
                tx = f.getInt(null);
            } catch (Throwable t) {
                tx = -1;
            }
            return tx;
        }
    }
}