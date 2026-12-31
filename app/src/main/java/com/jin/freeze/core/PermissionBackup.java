package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * 应用权限管理的本地恢复副本。
 *
 * <p>只记录用户在「应用管理 → 权限管理」里主动改过的目标值（电池优化白名单 +
 * 四个后台 appops）。页面展示仍以系统实时回读为准；每次重新打开凚、拿到
 * Root / Shizuku 后，按这里的目标值补偿一次，用于系统重启后把被还原的权限
 * 恢复成用户上一次的设定。不新增服务、轮询或广播。
 */
public final class PermissionBackup {

    private static final String PREFS = "permission_restore";
    private static final String K_WL = "wl|";
    private static final String K_OP = "op|";
    private static final Pattern PKG_PATTERN = Pattern.compile("[A-Za-z0-9_.]+");
    private static final Pattern OP_PATTERN = Pattern.compile(
            "RUN_IN_BACKGROUND|RUN_ANY_IN_BACKGROUND|WAKE_LOCK|START_FOREGROUND");
    private static final AtomicBoolean DONE = new AtomicBoolean(false);
    private static final Object LOCK = new Object();

    private PermissionBackup() {
    }

    /** 凚回到前台时调用（IO 线程）：当前已有 Root / Shizuku 就补偿一次。 */
    public static void restoreOnForeground(Context c) {
        if (c == null || DONE.get()) {
            return;
        }
        Context ctx = c.getApplicationContext();
        if (prefs(ctx).getAll().isEmpty()) {
            DONE.set(true);
            return;
        }
        PrivShell.Mode m = PrivShell.mode();
        if (m == PrivShell.Mode.ROOT || m == PrivShell.Mode.SHIZUKU) {
            restoreIfNeeded(ctx);
        }
    }

    public static void saveWhitelist(Context c, String pkg, boolean on) {
        if (c == null || !validPkg(pkg)) {
            return;
        }
        prefs(c).edit().putBoolean(K_WL + pkg, on).apply();
    }

    public static void saveOp(Context c, String pkg, String op, String mode) {
        if (c == null || !validPkg(pkg) || op == null || !OP_PATTERN.matcher(op).matches()
                || (!"allow".equals(mode) && !"ignore".equals(mode))) {
            return;
        }
        prefs(c).edit().putString(K_OP + pkg + "|" + op, mode).apply();
    }

    /**
     * 重新打开凚并拿到特权 shell 后调用一次：
     * 按本地保存的目标值重新写回系统。没有记录或当前无 Root / Shizuku 时直接跳过。
     */
    public static boolean restoreIfNeeded(Context c) {
        if (c == null || DONE.get()) {
            return false;
        }
        synchronized (LOCK) {
            return restoreLocked(c);
        }
    }

    private static boolean restoreLocked(Context c) {
        if (DONE.get()) {
            return false;
        }
        Context ctx = c.getApplicationContext();
        Map<String, ?> all = prefs(ctx).getAll();
        if (all.isEmpty()) {
            DONE.set(true);
            return false;
        }
        List<String> cmds = new ArrayList<>();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            String key = e.getKey();
            Object val = e.getValue();
            if (key == null || val == null) {
                continue;
            }
            if (key.startsWith(K_WL) && val instanceof Boolean) {
                String pkg = key.substring(K_WL.length());
                if (!validPkg(pkg)) {
                    continue;
                }
                cmds.add("dumpsys deviceidle whitelist "
                        + (((Boolean) val) ? "+" : "-") + pkg);
            } else if (key.startsWith(K_OP) && val instanceof String) {
                String[] parts = key.substring(K_OP.length()).split("\\|", 2);
                if (parts.length != 2 || !validPkg(parts[0])
                        || !OP_PATTERN.matcher(parts[1]).matches()) {
                    continue;
                }
                String mode = (String) val;
                if (!"allow".equals(mode) && !"ignore".equals(mode)) {
                    continue;
                }
                cmds.add("appops set " + parts[0] + " " + parts[1] + " " + mode);
            }
        }
        if (cmds.isEmpty()) {
            DONE.set(true);
            return false;
        }
        // 分批执行，避免用户改过的应用很多时单条命令过长。
        boolean ok = true;
        int chunk = 24;
        for (int i = 0; i < cmds.size(); i += chunk) {
            String script = TextUtils.join("; ", cmds.subList(i, Math.min(cmds.size(), i + chunk))) + ";";
            PrivShell.Result r = PrivShell.exec(script, 25);
            if (r == null || r.code != 0) {
                ok = false;
            }
        }
        if (ok) {
            DONE.set(true);
        }
        return ok;
    }

    private static boolean validPkg(String pkg) {
        return !TextUtils.isEmpty(pkg) && PKG_PATTERN.matcher(pkg).matches();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}