package com.jin.freeze.core;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.dhizuku.DhizukuHide;
import com.jin.freeze.core.shizuku.ShizukuHide;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.IBinder;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 隐藏应用模式：把一个应用从桌面/其他应用（分享、跳转、第三方登录）里隐藏。
 *
 * 三条通道按现有权限自动选：
 * - root：am force-stop + pm hide --user N；
 * - Shizuku：IPackageManager.setApplicationHiddenSettingAsUser（shizuku 以 root 运行时可用）；
 * - Dhizuku：DevicePolicyManager.setApplicationHidden（仅主用户）。
 *
 * 真值：主用户读 ApplicationInfo.privateFlags 的 HIDDEN 位；分身用户系统不暴露隐藏位，
 * 用本地账本 hide_keys 兜底（与凚列表实例键一致：主用户纯包名，分身 pkg@uid）。
 */
public final class HideSupport {

    public static final String PREFS = "freeze_list";
    public static final String KEY_MODE = "hide_mode";
    public static final String KEY_KEYS = "hide_keys";
    private static final String KEY_CLONE_PRE_DISABLED = "hide_clone_pre_disabled";

    /** ApplicationInfo.PRIVATE_FLAG_HIDDEN */
    private static final int PRIVATE_FLAG_HIDDEN = 1;
    private static final String STUB = "android.content.pm.IPackageManager$Stub";
    private static final String DESC = "android.content.pm.IPackageManager";

    private static volatile Boolean exempted;

    private HideSupport() {
    }

    // ---------------- 开关 ----------------

    /** 隐藏应用模式默认开启；设置页不再提供开关，磁贴仍可临时关闭。 */
    public static boolean modeOn(Context c) {
        return prefs(c).getBoolean(KEY_MODE, true);
    }

    public static void setModeOn(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_MODE, on).apply();
    }

    /**
     * 当前环境能否真正隐藏（只做快速判断，不触发 PrivShell 的阻塞探测）：
     * root、以 root 运行的 Shizuku、或已授权的 Dhizuku 才显示「隐藏应用模式」。
     */
    public static boolean available(Context c) {
        try {
            if (ShizukuHide.root()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (new File("/system/bin/su").canExecute()
                    || new File("/system/xbin/su").canExecute()
                    || new File("/sbin/su").canExecute()
                    || new File("/su/bin/su").canExecute()
                    || new File("/debug_ramdisk/su").canExecute()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            return DhizukuGate.only(c);
        } catch (Throwable t) {
            return false;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------------- 实例键 ----------------

    public static String key(String pkg, int userId) {
        return AppKey.keyOf(pkg, userId);
    }

    public static String pkgOf(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    public static int userIdOf(String key) {
        int at = key == null ? -1 : key.lastIndexOf('@');
        if (at <= 0) {
            return 0;
        }
        try {
            return Integer.parseInt(key.substring(at + 1).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    // ---------------- 保护名单 ----------------

    /** 凚自身、SystemUI、当前桌面不允许隐藏，避免把手机变砖。 */
    public static boolean isProtected(Context c, String pkg) {
        return isProtected(c, pkg, homePackage(c));
    }

    // ---------------- 读真值 ----------------

    private static boolean systemHiddenResolved(Context c, String pkg, int userId,
                                                ApplicationInfo aiOrNull) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        if (userId != 0) {
            return ledger(c).contains(key(pkg, userId));
        }
        ApplicationInfo ai = aiOrNull;
        if (ai == null) {
            try {
                exemptHiddenApi();
                ai = c.getPackageManager()
                        .getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            } catch (Throwable t) {
                return ledger(c).contains(pkg);
            }
        }
        try {
            exemptHiddenApi();
            Field f = ApplicationInfo.class.getField("privateFlags");
            return (f.getInt(ai) & PRIVATE_FLAG_HIDDEN) != 0;
        } catch (Throwable t) {
            return ledger(c).contains(pkg);
        }
    }

    /** 系统层是否真的隐藏（不含「为了打开而临时取消隐藏」的意图记录）。 */
    public static boolean systemHiddenOne(Context c, String pkg, int userId) {
        return systemHiddenResolved(c, pkg, userId, null);
    }

    /** 已知 ApplicationInfo 时复用同一份，避免首帧循环里对每个包重复 getApplicationInfo。 */
    public static boolean systemHiddenOne(Context c, String pkg, int userId, ApplicationInfo ai) {
        return systemHiddenResolved(c, pkg, userId, ai);
    }

    private static Boolean flagsHidden(ApplicationInfo ai) {
        try {
            exemptHiddenApi();
            Field f = ApplicationInfo.class.getField("privateFlags");
            return (f.getInt(ai) & PRIVATE_FLAG_HIDDEN) != 0;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 批量读真值：返回已隐藏的实例键。主用户复用传入的 ApplicationInfo，读不到的按账本。 */
    public static Set<String> hiddenAmong(Context c, Collection<String> keys,
            Map<String, ApplicationInfo> infos) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        Set<String> book = null;
        for (String k : keys) {
            if (k == null || k.isEmpty()) {
                continue;
            }
            if (book == null) {
                book = ledger(c);
            }
            String pkg = pkgOf(k);
            int uid = userIdOf(k);
            Boolean hidden;
            if (uid != 0) {
                hidden = book.contains(k);
            } else {
                ApplicationInfo ai = infos == null ? null : infos.get(pkg);
                if (ai != null) {
                    Boolean h = flagsHidden(ai);
                    hidden = h == null ? null : (h || book.contains(pkg));
                } else {
                    hidden = hiddenOne(c, pkg, 0);
                }
            }
            if (hidden == null) {
                hidden = book.contains(k) || book.contains(pkg);
            }
            if (hidden) {
                out.add(k);
            }
        }
        return out;
    }

    /** TRUE=已隐藏、FALSE=未隐藏、null=没读到（调用方按账本兜底）。 */
    public static Boolean hiddenOne(Context c, String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        if (userId != 0) {
            // 分身隐藏位系统不对外暴露，账本是唯一真值
            return ledger(c).contains(key(pkg, userId));
        }
        try {
            exemptHiddenApi();
            ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            Field f = ApplicationInfo.class.getField("privateFlags");
            int flags = f.getInt(ai);
            // 隐藏位 + 账本：打开应用时只临时取消系统隐藏位，账本保留「用户想隐藏」的意图
            return (flags & PRIVATE_FLAG_HIDDEN) != 0 || ledger(c).contains(pkg);
        } catch (Throwable t) {
            Set<String> keys = ledger(c);
            return keys.contains(pkg) ? Boolean.TRUE : null;
        }
    }

    /** 批量读真值：返回已隐藏的实例键。读不到的按账本。 */
    public static Set<String> hiddenAmong(Context c, Collection<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        Set<String> book = null;
        for (String k : keys) {
            if (k == null || k.isEmpty()) {
                continue;
            }
            if (book == null) {
                book = ledger(c);
            }
            Boolean hidden = hiddenOne(c, pkgOf(k), userIdOf(k));
            if (hidden == null) {
                hidden = book.contains(k) || book.contains(pkgOf(k));
            }
            if (hidden) {
                out.add(k);
            }
        }
        return out;
    }

    // ---------------- 写 ----------------

    public static final class Result {
        public final boolean ok;
        public final String message;
        /** 诊断用：实际走的通道（root / shizuku / dhizuku），空表示未进入执行。 */
        public final String channel;
        /** 诊断用：实际下发的命令或调用描述。 */
        public final String cmd;

        public Result(boolean ok, String message) {
            this(ok, message, "", "");
        }

        public Result(boolean ok, String message, String channel, String cmd) {
            this.ok = ok;
            this.message = message == null ? "" : message;
            this.channel = channel == null ? "" : channel;
            this.cmd = cmd == null ? "" : cmd;
        }
    }

    public static Result hide(Context c, String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return new Result(false, "包名为空");
        }
        if (isProtected(c, pkg)) {
            return new Result(false, "凚自身、系统界面或当前桌面不能隐藏");
        }
        return apply(c, pkg, userId, true, false);
    }

    public static Result unhide(Context c, String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return new Result(false, "包名为空");
        }
        return apply(c, pkg, userId, false, false);
    }

    /**
     * 为了打开应用临时取消系统隐藏位：不动「用户想隐藏」的账本，
     * 列表继续按隐藏显示；之后点一键冻结会恢复隐藏，而不是改成冻结。
     */
    public static Result unhideForLaunch(Context c, String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return new Result(false, "包名为空");
        }
        return apply(c, pkg, userId, false, true);
    }

    private static Result apply(Context c, String pkg, int userId, boolean hidden, boolean keepIntent) {
        PrivShell.Mode mode = PrivShell.mode();
        Result r;
        if (userId != 0 && (mode == PrivShell.Mode.ROOT || mode == PrivShell.Mode.SHIZUKU)) {
            // 双开/分身走 pm hide --user 999 会被部分 ROM 当成移除双开（直接卸载分身），
            // 改用与冻结相同的 disable-user 通道实现隐藏：桌面不显示但仍保留双开与数据。
            r = cloneApply(c, pkg, userId, hidden, keepIntent, mode);
        } else if (mode == PrivShell.Mode.ROOT) {
            r = rootApply(c, pkg, userId, hidden);
        } else if (mode == PrivShell.Mode.SHIZUKU) {
            r = ShizukuHide.apply(c, pkg, userId, hidden);
        } else if (DhizukuGate.only(c)) {
            r = DhizukuHide.apply(c, pkg, userId, hidden);
        } else {
            return new Result(false, "隐藏需要 root、Shizuku 或 Dhizuku 授权");
        }
        if (r.ok && (hidden || !keepIntent)) {
            remember(c, pkg, userId, hidden);
        }
        return r;
    }

    /** 双开/分身专用隐藏：不走 pm hide，改用 disable-user 停用/启用，避免被 ROM 当成卸载双开。 */
    private static Result cloneApply(Context c, String pkg, int userId, boolean hidden,
                                     boolean keepIntent, PrivShell.Mode mode) {
        String channel = mode == PrivShell.Mode.ROOT ? "root" : "shizuku";
        String key = key(pkg, userId);
        if (hidden) {
            if (isDisabledForUser(pkg, userId)) {
                Set<String> markers = clonePreDisabled(c);
                if (markers.add(key)) {
                    prefs(c).edit().putStringSet(KEY_CLONE_PRE_DISABLED, markers).apply();
                }
            }
            return execClonePm("pm disable-user --user " + userId + " " + pkg, channel);
        }
        Result r = execClonePm("pm enable --user " + userId + " " + pkg, channel);
        if (!r.ok) {
            return r;
        }
        if (!keepIntent) {
            Set<String> markers = clonePreDisabled(c);
            if (markers.remove(key)) {
                prefs(c).edit().putStringSet(KEY_CLONE_PRE_DISABLED, markers).apply();
                // 隐藏前本来就处于冻结态：取消隐藏后恢复冻结，不悄悄解冻
                PrivShell.exec("pm disable-user --user " + userId + " " + pkg
                        + " >/dev/null 2>&1", 20);
            }
        }
        return r;
    }

    private static Result execClonePm(String cmd, String channel) {
        PrivShell.Result r = PrivShell.exec(cmd, 20);
        if (r == null) {
            return new Result(false, "命令没有返回", channel, cmd);
        }
        String out = r.out == null ? "" : r.out;
        boolean bad = out.contains("Exception") || out.contains("Error:") || out.contains("error:");
        if (r.code != 0 || bad) {
            return new Result(false, firstLine(out), channel, cmd);
        }
        return new Result(true, "", channel, cmd);
    }

    private static boolean isDisabledForUser(String pkg, int userId) {
        PrivShell.Result r = PrivShell.exec("pm list packages -d --user " + userId, 20);
        if (r == null || r.out == null) {
            return false;
        }
        String target = "package:" + pkg;
        for (String line : r.out.split("\\n")) {
            if (target.equals(line.trim())) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> clonePreDisabled(Context c) {
        Set<String> old = prefs(c).getStringSet(KEY_CLONE_PRE_DISABLED, null);
        return old == null ? new HashSet<>() : new HashSet<>(old);
    }

    private static Result rootApply(Context c, String pkg, int userId, boolean hidden) {
        // 隐藏不要先 am force-stop：那会让划卡/锁屏冻结抢在隐藏生效前把应用停用，
        // 结果变成「隐藏 + 冻结」。pm hide 自己会结束进程，等它生效后，
        // 划卡通道 200ms 后回读真值时已能看到隐藏位，从而跳过冻结。
        String cmd = hidden
                ? "pm hide --user " + userId + " " + pkg
                : "pm unhide --user " + userId + " " + pkg;
        PrivShell.Result r = PrivShell.exec(cmd, 20);
        if (r == null) {
            return new Result(false, "root 命令没有返回", "root", cmd);
        }
        String out = r.out == null ? "" : r.out;
        boolean bad = out.contains("Exception") || out.contains("Error:") || out.contains("error:");
        if (r.code != 0 || bad) {
            return new Result(false, firstLine(out), "root", cmd);
        }
        // 分身用户的隐藏位系统不对外暴露，不能用账本反查校验（账本要成功后才会写入）；
        // 命令成功即视为成功，避免取消隐藏也被误判成「系统未接受隐藏状态变更」。
        if (userId != 0) {
            return new Result(true, "", "root", cmd);
        }
        // 只看系统隐藏位：账本里的「隐藏意图」不参与这次真值校验，
        // 否则带意图的应用永远撤不掉（会被误判成系统没接受）
        Boolean truth = systemHiddenOne(c, pkg, userId);
        if (truth != null && truth != hidden) {
            return new Result(false, "系统未接受隐藏状态变更", "root", cmd);
        }
        return new Result(true, "", "root", cmd);
    }



    /** 用户标记为隐藏的实例键（账本）；划卡/锁屏/快捷方式据此跳过或改走隐藏。 */
    public static Set<String> hiddenIntentKeys(Context c) {
        if (c == null) {
            return Collections.emptySet();
        }
        return new HashSet<>(ledger(c));
    }

    /** 只记账「用户想隐藏」，不改系统隐藏位。
     * 打开隐藏应用时用来保住意图：即使系统隐藏位被临时取消，列表仍然显示 ×。
     */
    public static void markHiddenIntent(Context c, String pkg, int userId, boolean hidden) {
        if (c == null || pkg == null || pkg.isEmpty()) {
            return;
        }
        remember(c, pkg, userId, hidden);
    }

    // ---------------- 进程是否还在跑 ----------------


    /**
     * 桌面（Launcher）包名。批量判断 {@link #isProtected} 时先取一次传进去，
     * 不必为每个应用都做一次 resolveActivity（那是跨进程查询）。
     */
    public static String homePackage(Context c) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = c.getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) {
                return ri.activityInfo.packageName;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 同 {@link #isProtected(Context, String)}，但桌面包名由调用方一次算好复用。 */
    public static boolean isProtected(Context c, String pkg, String homePkg) {
        if (pkg == null || pkg.isEmpty()) {
            return true;
        }
        if (pkg.equals(c.getPackageName()) || pkg.equals("com.android.systemui")) {
            return true;
        }
        return !homePkg.isEmpty() && pkg.equals(homePkg);
    }



    // ---------------- 账本 ----------------

    private static Set<String> ledger(Context c) {
        Set<String> keys = prefs(c).getStringSet(KEY_KEYS, null);
        return keys == null ? Collections.<String>emptySet() : keys;
    }

    private static void remember(Context c, String pkg, int userId, boolean hidden) {
        String key = key(pkg, userId);
        Set<String> next = new HashSet<>(ledger(c));
        boolean changed = hidden ? next.add(key) : next.remove(key);
        if (changed) {
            prefs(c).edit().putStringSet(KEY_KEYS, next).apply();
        }
    }

    // ---------------- 工具 ----------------

    private static synchronized void exemptHiddenApi() {
        if (exempted != null) {
            return;
        }
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions("L");
            exempted = Boolean.TRUE;
        } catch (Throwable t) {
            exempted = Boolean.FALSE;
        }
    }

    private static String firstLine(String s) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        int nl = t.indexOf('\n');
        if (nl > 0) {
            t = t.substring(0, nl);
        }
        return t.length() > 160 ? t.substring(0, 160) : t;
    }
}