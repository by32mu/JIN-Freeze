package com.jin.freeze.core;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * 应用更新后重新压制：列表里原本处于冻结/暂停状态的应用被覆盖安装后，
 * 系统可能把启用/暂停状态清掉，这里按原方式补压一次。
 *
 * <p>Android 8+ 的 ACTION_PACKAGE_REPLACED 是隐式广播，静态清单接收器收不到，
 * 所以用三层兜底：进程活着时用动态接收器，后台由 15 分钟周期 JobScheduler 巡检，
 * 打开凚时再按安装更新时间兜底检查一次。是否升级过用 PackageInfo.lastUpdateTime 判断，
 * 避免把用户手动解冻/临时打开的应用误重新压制。
 */
public final class PackageUpdateReceiver extends BroadcastReceiver {

    private static final String PREFS = "freeze_list";
    /** 个性设置开关：应用更新后重新压制。 */
    public static final String KEY_ENABLED = "refreeze_on_update";
    /** 已压制快照：JSON，key=实例键，value=上次记录时的 package lastUpdateTime。 */
    private static final String KEY_SNAPSHOT = "refreeze_suppressed_times";
    private static final String KEY_KEEP_LAUNCHER_ICON = "keep_launcher_icon";
    private static final int JOB_ID = 0x4A1F;

    public static boolean isEnabled(Context c) {
        return c != null && prefs(c).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context c, boolean on) {
        if (c == null) {
            return;
        }
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
        if (on) {
            scheduleJob(c);
        } else {
            cancelJob(c);
        }
    }

    /** 按列表当前真值同步「已压制」快照：冻结/暂停/隐藏生效的记入，手动解冻的移除。 */
    public static void syncSnapshot(Context c, Set<String> frozenKeys) {
        if (c == null) {
            return;
        }
        Map<String, Long> old = snapshot(c);
        Map<String, Long> next = new HashMap<>();
        if (frozenKeys != null) {
            for (String key : frozenKeys) {
                long t = updateTime(c, packagePart(key));
                if (t > 0) {
                    next.put(key, t);
                }
            }
        }
        // 旧快照里本次未处于冻结态、但安装时间已变的包：保留旧时间，交给巡检补压；
        // 安装时间没变说明是用户手动解冻或临时打开，直接从快照移除。
        if (!old.isEmpty()) {
            Set<String> listed = FreezeListStore.keys(c);
            for (Map.Entry<String, Long> e : old.entrySet()) {
                String key = e.getKey();
                if (next.containsKey(key) || !listed.contains(key)) {
                    continue;
                }
                long now = updateTime(c, packagePart(key));
                if (now > 0 && now != e.getValue()) {
                    next.put(key, e.getValue());
                }
            }
        }
        saveSnapshot(c, next);
    }

    public static void markSuppressed(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) {
            return;
        }
        long t = updateTime(c, packagePart(key));
        if (t <= 0) {
            return;
        }
        Map<String, Long> m = snapshot(c);
        if (!m.containsKey(key) || m.get(key) != t) {
            m.put(key, t);
            saveSnapshot(c, m);
        }
    }

    public static void clearSuppressed(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) {
            return;
        }
        Map<String, Long> m = snapshot(c);
        if (m.remove(key) != null) {
            saveSnapshot(c, m);
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Map<String, Long> snapshot(Context c) {
        Map<String, Long> out = new HashMap<>();
        try {
            String raw = prefs(c).getString(KEY_SNAPSHOT, "");
            if (raw == null || raw.isEmpty()) {
                return out;
            }
            JSONObject o = new JSONObject(raw);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                long v = o.optLong(k, 0L);
                if (v > 0) {
                    out.put(k, v);
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void saveSnapshot(Context c, Map<String, Long> map) {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Long> e : map.entrySet()) {
            try {
                o.put(e.getKey(), e.getValue());
            } catch (Throwable ignored) {
            }
        }
        prefs(c).edit().putString(KEY_SNAPSHOT, o.toString()).apply();
    }

    public static long updateTime(Context c, String pkg) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, 0);
            return pi.lastUpdateTime;
        } catch (Throwable t) {
            return 0L;
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null
                || !Intent.ACTION_PACKAGE_REPLACED.equals(intent.getAction())) {
            return;
        }
        Uri data = intent.getData();
        String pkg = data == null ? null : data.getSchemeSpecificPart();
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                refreezeUpdated(app, pkg);
            } catch (Throwable ignored) {
            } finally {
                pending.finish();
            }
        }, "jin-refreeze-update").start();
    }

    /** 巡检所有快照里安装时间发生变化的应用并补压；返回是否做了补压。 */
    public static boolean refreezeAllUpdated(Context c) {
        if (!isEnabled(c)) {
            return false;
        }
        Set<String> pkgs = new HashSet<>();
        Set<String> listed = FreezeListStore.keys(c);
        Map<String, Long> snap = snapshot(c);
        for (String key : snap.keySet()) {
            if (listed.contains(key)) {
                pkgs.add(packagePart(key));
            }
        }
        boolean changed = false;
        for (String pkg : pkgs) {
            if (refreezeUpdated(c, pkg)) {
                changed = true;
            }
        }
        return changed;
    }

    /** 只处理某个包名：仅当快照记录存在且 lastUpdateTime 已变化时才重新压制。 */
    public static boolean refreezeUpdated(Context c, String replacedPkg) {
        if (!isEnabled(c) || replacedPkg == null || replacedPkg.isEmpty()) {
            return false;
        }
        Set<String> listed = FreezeListStore.keys(c);
        Map<String, Long> snap = snapshot(c);
        if (snap.isEmpty()) {
            return false;
        }
        Set<String> whitelist = Whitelist.enabled(c)
                ? Whitelist.keys(c) : new HashSet<>();
        boolean globalPause = prefs(c).getBoolean(KEY_KEEP_LAUNCHER_ICON, false);
        boolean dhizuku = DhizukuGate.only(c) || AuthMode.isDhizuku(c);
        boolean changed = false;
        for (String key : new HashSet<>(snap.keySet())) {
            int userId = userIdPart(key);
            String pkg = packagePart(key);
            if (!replacedPkg.equals(pkg)) {
                continue;
            }
            Long savedTime = snap.get(key);
            if (savedTime == null) {
                continue;
            }
            long now = updateTime(c, pkg);
            if (now <= 0) {
                continue;
            }
            if (now == savedTime) {
                // 没升级过：不碰（可能是用户手动解冻，或只是应用被打开过）
                continue;
            }
            if (!listed.contains(key)) {
                continue;
            }
            if (whitelist.contains(key) || whitelist.contains(pkg)) {
                continue;
            }
            String label = appLabel(c, pkg);
            boolean pause = dhizuku
                    || FreezeStyle.usePause(c, key, pkg, globalPause);
            boolean ok;
            if (pause) {
                PrivShell.Result r = SuspendSupport.suspend(c, pkg, label, userId);
                ok = r == null || r.code == 0;
            } else {
                PrivShell.Result r = PrivShell.exec(
                        "pm disable-user --user " + userId + " " + pkg, 20);
                if (r != null && r.code == 0 && !SuspendSupport.romBlocked(r.out)) {
                    FreezeListStore.clearRomLocked(c, pkg);
                    ok = true;
                } else {
                    // 停用被 ROM 拦截时退回暂停，与列表内冻结逻辑一致
                    PrivShell.Result s = SuspendSupport.suspend(c, pkg, label, userId);
                    ok = s == null || s.code == 0;
                }
            }
            if (ok) {
                snap.put(key, now);
                changed = true;
            }
        }
        if (changed) {
            saveSnapshot(c, snap);
        }
        return changed;
    }

    public static void scheduleJob(Context c) {
        if (c == null) {
            return;
        }
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) {
                return;
            }
            JobInfo job = new JobInfo.Builder(JOB_ID,
                    new ComponentName(c, RefreezeJobService.class))
                    .setPeriodic(15 * 60 * 1000L)
                    .setPersisted(true)
                    .build();
            js.schedule(job);
        } catch (Throwable ignored) {
        }
    }

    public static void cancelJob(Context c) {
        if (c == null) {
            return;
        }
        try {
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.cancel(JOB_ID);
            }
        } catch (Throwable ignored) {
        }
    }

    private static String appLabel(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES);
            CharSequence cs = pm.getApplicationLabel(ai);
            return cs == null ? pkg : cs.toString();
        } catch (Throwable t) {
            return pkg;
        }
    }

    private static String packagePart(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    private static int userIdPart(String key) {
        int at = key.lastIndexOf('@');
        if (at >= 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }
}