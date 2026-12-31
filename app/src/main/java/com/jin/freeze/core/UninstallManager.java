package com.jin.freeze.core;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import com.jin.freeze.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 卸载应用 / 卸载恢复。
 *
 * <p>系统预装应用只通过 {@code pm uninstall -k --user 0} 为当前用户移除：
 * APK 仍保留在系统分区，可在「设置 → 特殊功能 → 卸载恢复」里用
 * {@code cmd package install-existing --user 0} 恢复。普通用户应用走
 * {@code pm uninstall}，删除 APK 与数据，不进入恢复列表。
 *
 * <p>所有特权命令都统一走 {@link PrivShell}，调用方必须在 IO 线程调用；
 * Dhizuku-only 场景由调用方拉系统卸载框，不调用这里。
 */
public final class UninstallManager {

    /** 只记录经由凚临时卸载的系统应用，避免把其他方式移除的系统应用也列进恢复页。 */
    private static final String PREFS_TEMP_UNINSTALL = "jin_temp_uninstall";
    private static final String KEY_TEMP_PKGS = "pkgs";
    /** 设置 → 特色功能：临时卸载恢复是否显示非凚卸载的系统应用。 */
    public static final String PREF_SHOW_OTHERS = "uninstall_restore_show_other";

    private UninstallManager() {
    }

    public static final class Result {
        public final boolean ok;
        public final String message;

        public Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message == null ? "" : message;
        }
    }

    public static final class RestorableApp {
        public final String pkg;
        public final String label;
        public final Drawable icon;

        RestorableApp(String pkg, String label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    /** 系统预装应用：临时卸载，保留 APK 与数据，可恢复。 */
    public static Result tempUninstall(Context c, String pkg) {
        if (!validTarget(c, pkg)) {
            return new Result(false, "无效的应用包名");
        }
        if (!shellReady()) {
            return new Result(false, "需要 Root、Shizuku 或已授权 Dhizuku");
        }
        String p = pkg.trim();
        String cmd = "pm uninstall -k --user 0 " + shellQuote(p);
        PrivShell.Result r = PrivShell.exec(cmd, 25);
        if (!commandOk(r)) {
            return new Result(false, failureMessage(r));
        }
        if (isInstalledForCurrentUser(c, p)) {
            return new Result(false, "系统仍显示该应用已安装，未完成临时卸载。\n" + failureMessage(r));
        }
        rememberTempUninstall(c, p);
        return new Result(true, "已为当前用户临时卸载，可在「设置 → 特殊功能 → 临时卸载恢复」恢复。");
    }

    /** 用户安装应用：永久卸载，删除 APK 与数据，不进入恢复列表。 */
    public static Result permanentUninstall(Context c, String pkg) {
        if (!validTarget(c, pkg)) {
            return new Result(false, "无效的应用包名");
        }
        if (!shellReady()) {
            return new Result(false, "需要 Root、Shizuku 或已授权 Dhizuku");
        }
        String p = pkg.trim();
        String cmd = "pm uninstall " + shellQuote(p);
        PrivShell.Result r = PrivShell.exec(cmd, 30);
        if (!commandOk(r)) {
            return new Result(false, failureMessage(r));
        }
        if (isInstalledForCurrentUser(c, p)) {
            return new Result(false, "系统仍显示该应用已安装，未完成卸载。\n" + failureMessage(r));
        }
        return new Result(true, "已永久卸载。");
    }

    /** 为当前用户恢复临时卸载的系统预装应用（不重新下载）。 */
    public static Result restoreForCurrentUser(Context c, String pkg) {
        if (!validPkg(pkg)) {
            return new Result(false, "无效的应用包名");
        }
        String p = pkg.trim();
        if (isInstalledForCurrentUser(c, p)) {
            return new Result(false, "该应用已经安装，无需恢复。");
        }
        if (!shellReady()) {
            return new Result(false, "当前没有可用的 Root 或 Shizuku 通道，暂时无法恢复应用。Dhizuku 不支持此功能。");
        }
        String cmd = "cmd package install-existing --user 0 " + shellQuote(p);
        PrivShell.Result r = PrivShell.exec(cmd, 30);
        if (!commandOk(r)) {
            return new Result(false, failureMessage(r));
        }
        if (!isInstalledForCurrentUser(c, p)) {
            return new Result(false, "系统未确认恢复成功，请重试。\n" + failureMessage(r));
        }
        forgetTempUninstall(c, p);
        return new Result(true, "已恢复。");
    }

    /** 列出被临时卸载（仅当前用户移除）且仍保留在系统分区的系统预装应用。 */
    public static List<RestorableApp> listRestorable(Context c) {
        boolean showOthers = c != null && c.getApplicationContext()
                .getSharedPreferences(PrefKeys.PREFS_FREEZE_LIST, Context.MODE_PRIVATE)
                .getBoolean(PREF_SHOW_OTHERS, false);
        return listRestorable(c, showOthers);
    }

    public static List<RestorableApp> listRestorable(Context c, boolean showOthers) {
        List<RestorableApp> out = new ArrayList<>();
        if (c == null) {
            return out;
        }
        String self = c.getPackageName();
        Set<String> tracked = readTrackedTempUninstalls(c);
        if (tracked.isEmpty() && !showOthers) {
            return out;
        }
        Set<String> stillThere = new HashSet<>();
        PackageManager pm = c.getPackageManager();
        List<PackageInfo> all;
        try {
            all = pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (Exception e) {
            return out;
        }
        for (PackageInfo pi : all) {
            if (pi == null || pi.applicationInfo == null || pi.packageName == null) {
                continue;
            }
            String p = pi.packageName;
            ApplicationInfo ai = pi.applicationInfo;
            boolean isTracked = tracked.contains(p);
            if (p.equals(self) || (!isTracked && !showOthers)) {
                continue;
            }
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0) {
                continue;
            }
            if ((ai.flags & ApplicationInfo.FLAG_INSTALLED) != 0) {
                continue;
            }
            String label;
            try {
                CharSequence cs = pm.getApplicationLabel(ai);
                label = cs == null ? p : cs.toString();
            } catch (Exception e) {
                label = p;
            }
            Drawable icon = null;
            try {
                icon = pm.getApplicationIcon(ai);
            } catch (Exception ignored) {
            }
            if (isTracked) {
                stillThere.add(p);
            }
            out.add(new RestorableApp(p, label, icon));
        }
        // 清理已在别处恢复、卸载或不再存在的记录，避免恢复列表残留。
        Set<String> stale = new HashSet<>(tracked);
        stale.removeAll(stillThere);
        if (!stale.isEmpty()) {
            updateTrackedTempUninstalls(c, stale, false);
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private static SharedPreferences tempUninstallPrefs(Context c) {
        Context app = c.getApplicationContext();
        return (app != null ? app : c).getSharedPreferences(
                PREFS_TEMP_UNINSTALL, Context.MODE_PRIVATE);
    }

    private static Set<String> readTrackedTempUninstalls(Context c) {
        SharedPreferences sp = tempUninstallPrefs(c);
        Set<String> raw = sp.getStringSet(KEY_TEMP_PKGS, null);
        return raw == null ? new HashSet<>() : new HashSet<>(raw);
    }

    private static synchronized void rememberTempUninstall(Context c, String pkg) {
        SharedPreferences sp = tempUninstallPrefs(c);
        Set<String> pkgs = new HashSet<>(sp.getStringSet(KEY_TEMP_PKGS, Collections.emptySet()));
        if (pkgs.add(pkg)) {
            sp.edit().putStringSet(KEY_TEMP_PKGS, pkgs).commit();
        }
    }

    private static synchronized void forgetTempUninstall(Context c, String pkg) {
        updateTrackedTempUninstallsLocked(c, Collections.singleton(pkg), false);
    }

    private static void updateTrackedTempUninstalls(Context c, Set<String> pkgs, boolean add) {
        synchronized (UninstallManager.class) {
            updateTrackedTempUninstallsLocked(c, pkgs, add);
        }
    }

    private static void updateTrackedTempUninstallsLocked(
            Context c, Set<String> pkgs, boolean add) {
        SharedPreferences sp = tempUninstallPrefs(c);
        Set<String> cur = new HashSet<>(sp.getStringSet(
                KEY_TEMP_PKGS, Collections.emptySet()));
        boolean changed;
        if (add) {
            changed = cur.addAll(pkgs);
        } else {
            changed = cur.removeAll(pkgs);
        }
        if (changed) {
            sp.edit().putStringSet(KEY_TEMP_PKGS, cur).commit();
        }
    }

    public static boolean isSystemApp(Context c, String pkg) {
        if (c == null || !validPkg(pkg)) {
            return false;
        }
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(
                    pkg.trim(), PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return ai != null && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isInstalledForCurrentUser(Context c, String pkg) {
        if (c == null || !validPkg(pkg)) {
            return false;
        }
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(
                    pkg.trim(), PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return ai != null && (ai.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (Exception e) {
            return false;
        }
    }

    public static Intent systemUninstallIntent(String pkg) {
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
        i.putExtra(Intent.EXTRA_RETURN_RESULT, false);
        return i;
    }

    public static String shellQuote(String s) {
        if (s == null) {
            return "''";
        }
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static boolean validPkg(String pkg) {
        return pkg != null && !pkg.trim().isEmpty();
    }

    private static boolean validTarget(Context c, String pkg) {
        return c != null && validPkg(pkg) && !c.getPackageName().equals(pkg.trim());
    }

    private static boolean shellReady() {
        PrivShell.Mode m = PrivShell.mode();
        return m == PrivShell.Mode.ROOT || m == PrivShell.Mode.SHIZUKU;
    }

    private static boolean commandOk(PrivShell.Result r) {
        if (r == null || r.timeout || r.code != 0) {
            return false;
        }
        String low = r.out == null ? "" : r.out.toLowerCase(Locale.ROOT);
        return !low.contains("failure") && !low.contains("exception");
    }

    private static String failureMessage(PrivShell.Result r) {
        if (r == null) {
            return "未拿到命令返回结果。";
        }
        if (r.timeout) {
            return "操作超时，请稍后重试。";
        }
        String out = r.out == null ? "" : r.out.trim();
        if (out.isEmpty()) {
            return "命令执行失败（退出码 " + r.code + "）。";
        }
        if (out.length() > 200) {
            out = out.substring(0, 200) + "…";
        }
        return out;
    }
}
