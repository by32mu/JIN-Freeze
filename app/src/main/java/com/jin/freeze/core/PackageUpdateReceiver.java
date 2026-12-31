package com.jin.freeze.core;

import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.sync.FreezeSync;

import com.jin.freeze.core.lsp.SwipeFreeze;

import com.jin.freeze.core.lsp.LspStatus;


import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.jin.freeze.core.auth.root.RootFastLite;
import com.jin.freeze.core.auth.root.RootFreeze;

/**
 * 应用更新后重新压制：列表里原本处于冻结/暂停状态的应用被覆盖安装后，
 * 系统可能把启用/暂停状态清掉，这里按原方式补压一次。
 *
 * <p>Android 8+ 的 ACTION_PACKAGE_REPLACED 是隐式广播，静态清单接收器收不到，
 * 所以用三层兜底：开关开启时在进程内动态接收，后台由 15 分钟周期 JobScheduler 巡检，
 * 打开凚时再按安装更新时间兜底检查一次。是否升级过用 PackageInfo.lastUpdateTime 判断，
 * 避免把用户手动解冻/临时打开的应用误重新压制。
 */
public final class PackageUpdateReceiver extends BroadcastReceiver {

    private static final String PREFS = "freeze_list";
    /** LSPosed特权 / RootFlash特权 开关：应用更新后重新压制（Dhizuku 下禁用）。 */
    public static final String KEY_ENABLED = "refreeze_on_update";
    /** 已压制快照：JSON，key=实例键，value=上次记录时的 package lastUpdateTime。 */
    private static final String KEY_SNAPSHOT = "refreeze_suppressed_times";

    private static final String KEY_SNAPSHOT_DIRTY = "refreeze_snapshot_dirty";
    private static final String KEY_LAST_MAINTAIN = "refreeze_last_maintain";
    private static final String KEY_LAST_KEYS = "refreeze_last_keys";
    private static final String KEY_KEEP_LAUNCHER_ICON = com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON;
    private static final int JOB_ID = 0x4A1F;
    /** 打开列表后等界面稳定再检查快照，合并同一轮多次 reload。 */
    private static final long MAINTAIN_DELAY_MS = 1500L;
    /** 没有更新事件时也保留一次兜底巡检，避免进程被杀期间漏掉广播。 */
    private static final long MAINTAIN_FALLBACK_MS = 15 * 60 * 1000L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable sPendingMaintain;

    /** 串行化所有快照读改写，避免主线程/IO/Receiver 并发写回旧值。 */
    private static final Object SNAPSHOT_LOCK = new Object();
    /** 每次快照写入递增；syncSnapshot 扫描期间发生写入就放弃本次旧结果。 */
    private static long sMutationSeq;

    private static Context sReceiverContext;
    private static BroadcastReceiver sRegisteredReceiver;

    /** Dhizuku 模式下禁用「列表应用更新重新压制」：开关判定、注册、执行全部拦截。 */
    public static boolean isBlocked(Context c) {
        return c != null && (AuthMode.isDhizuku(c) || DhizukuGate.only(c));
    }

    public static boolean isEnabled(Context c) {
        return c != null && !isBlocked(c) && prefs(c).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context c, boolean on) {
        if (c == null) {
            return;
        }
        Context app = c.getApplicationContext();
        if (on && isBlocked(app)) {
            on = false; // Dhizuku 下禁止开启
        }
        prefs(app).edit().putBoolean(KEY_ENABLED, on).apply();
        com.jin.freeze.core.sync.FreezeSync.syncAsync(app);
        if (on) {
            registerReceiverIfNeeded(app);
            scheduleJob(app);
        } else {
            unregisterReceiver(app);
            cancelJob(app);
        }
    }

    /** 进程启动时恢复：只在开关开启时注册动态接收器并按需补 Job。 */
    public static void init(Context c) {
        if (c == null) {
            return;
        }
        Context app = c.getApplicationContext();
        if (isBlocked(app)) {
            // 切到 Dhizuku 后立即停用接收器与周期任务（不改偏好，切回原通道仍按原开关恢复）
            unregisterReceiver(app);
            cancelJob(app);
            return;
        }
        if (!isEnabled(app)) {
            return;
        }
        registerReceiverIfNeeded(app);
        scheduleJob(app);
    }

    /** 只读检查更新重新压制在 App 进程侧是否已就绪：开关开启且动态接收器、保底巡检均已生效。 */
    public static boolean isRuntimeReady(Context c) {
        if (c == null) {
            return false;
        }
        Context app = c.getApplicationContext();
        if (!isEnabled(app) || sRegisteredReceiver == null) {
            return false;
        }
        try {
            JobScheduler js = (JobScheduler) app.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            return js != null && js.getPendingJob(JOB_ID) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void registerReceiverIfNeeded(Context app) {
        if (app == null || sRegisteredReceiver != null) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_REPLACED);
            filter.addDataScheme("package");
            BroadcastReceiver receiver = new PackageUpdateReceiver();
            ContextCompat.registerReceiver(app, receiver, filter,
                    ContextCompat.RECEIVER_EXPORTED);
            sRegisteredReceiver = receiver;
            sReceiverContext = app;
        } catch (Throwable ignored) {
            sRegisteredReceiver = null;
            sReceiverContext = null;
        }
    }

    private static void unregisterReceiver(Context app) {
        BroadcastReceiver receiver = sRegisteredReceiver;
        Context ctx = sReceiverContext != null ? sReceiverContext : app;
        sRegisteredReceiver = null;
        sReceiverContext = null;
        if (receiver == null || ctx == null) {
            return;
        }
        try {
            ctx.unregisterReceiver(receiver);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 按列表当前真值同步「已压制」快照：冻结/暂停/隐藏生效的记入，手动解冻的移除。
     * 可在任意线程调用；内部会串行化写入并避免旧扫描覆盖新的手动变更。
     */
    public static void syncSnapshot(Context c, Set<String> frozenKeys) {
        if (c == null) {
            return;
        }
        final Context app = c.getApplicationContext();
        final Set<String> frozenCopy = frozenKeys == null
                ? Collections.<String>emptySet() : new HashSet<>(frozenKeys);

        final Map<String, Long> old;
        final Set<String> listed;
        final long seq;
        synchronized (SNAPSHOT_LOCK) {
            old = snapshotLocked(app);
            listed = FreezeListStore.keys(app);
            seq = sMutationSeq;
        }

        final Map<String, Long> next = new HashMap<>();
        final Map<String, Long> timeCache = new HashMap<>();
        for (String key : frozenCopy) {
            long t = cachedUpdateTime(app, packagePart(key), timeCache);
            if (t > 0) {
                next.put(key, t);
            }
        }
        // 旧快照里本次未处于冻结态、但安装时间已变的包：保留旧时间，交给巡检补压；
        // 安装时间没变说明是用户手动解冻或临时打开，直接从快照移除。
        if (!old.isEmpty()) {
            for (Map.Entry<String, Long> e : old.entrySet()) {
                String key = e.getKey();
                if (next.containsKey(key) || !listed.contains(key)) {
                    continue;
                }
                long now = cachedUpdateTime(app, packagePart(key), timeCache);
                if (now > 0 && now != e.getValue()) {
                    next.put(key, e.getValue());
                }
            }
        }

        synchronized (SNAPSHOT_LOCK) {
            if (seq != sMutationSeq) {
                // 扫描期间有冻结/解冻/补压写入，丢弃本次基于旧状态的结果，等下次刷新再同步
                return;
            }
            Map<String, Long> cur = snapshotLocked(app);
            if (!cur.equals(next)) {
                saveSnapshotLocked(app, next);
                sMutationSeq++;
                com.jin.freeze.core.sync.FreezeSync.syncAsync(app);
            }
        }
    }

    /** 把快照同步丢到后台单线程队列，不在主线程做 PackageManager 查询。 */
    public static void syncSnapshotAsync(Context c, Set<String> frozenKeys) {
        if (c == null) {
            return;
        }
        final Context app = c.getApplicationContext();
        final Set<String> copy = frozenKeys == null
                ? Collections.<String>emptySet() : new HashSet<>(frozenKeys);
        com.jin.freeze.JinApp.SNAPSHOT.execute(() -> {
            syncSnapshot(app, copy);
            markMaintained(app, copy);
        });
    }

    /**
     * 打开列表时的兜底维护：不再每次 reload 全量扫描。
     *
     * <p>只有收到应用更新广播、冻结名单与快照不一致、或距上次巡检超过 15 分钟时才真正扫描；
     * 且延迟到界面稳定后合并执行，避免刚打开列表/连续刷新时反复查 PackageManager。
     */
    public static void maintainAsync(Context c, Set<String> frozenKeys,
                                     java.util.function.Consumer<Boolean> onRefroze) {
        if (c == null) {
            return;
        }
        final Context app = c.getApplicationContext();
        if (!isEnabled(app)) {
            return;
        }
        final Set<String> copy = frozenKeys == null
                ? Collections.<String>emptySet() : new HashSet<>(frozenKeys);
        Runnable task = () -> {
            sPendingMaintain = null;
            if (!isEnabled(app)) {
                return;
            }
            com.jin.freeze.JinApp.SNAPSHOT.execute(() -> {
                if (!isEnabled(app) || !needsMaintain(app, copy)) {
                    return;
                }
                syncSnapshot(app, copy);
                boolean refroze = refreezeAllUpdated(app);
                markMaintained(app, copy);
                if (refroze && onRefroze != null) {
                    onRefroze.accept(true);
                }
            });
        };
        if (sPendingMaintain != null) {
            MAIN.removeCallbacks(sPendingMaintain);
        }
        sPendingMaintain = task;
        MAIN.postDelayed(task, MAINTAIN_DELAY_MS);
    }

    /** 记录一次完整巡检完成，并清掉更新广播留下的脏标记。 */
    public static void markMaintained(Context c, Set<String> frozenKeys) {
        if (c == null) {
            return;
        }
        prefs(c.getApplicationContext()).edit()
                .putLong(KEY_LAST_MAINTAIN, System.currentTimeMillis())
                .putBoolean(KEY_SNAPSHOT_DIRTY, false)
                .putString(KEY_LAST_KEYS, keySignature(frozenKeys))
                .apply();
    }

    /** 周期巡检只代表“查过更新”，不改当前冻结名单签名。 */
    public static void markChecked(Context c) {
        if (c == null) {
            return;
        }
        prefs(c.getApplicationContext()).edit()
                .putLong(KEY_LAST_MAINTAIN, System.currentTimeMillis())
                .putBoolean(KEY_SNAPSHOT_DIRTY, false)
                .apply();
    }

    private static String keySignature(Set<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return "";
        }
        List<String> list = new ArrayList<>(keys);
        Collections.sort(list);
        return list.toString();
    }

    private static boolean needsMaintain(Context c, Set<String> frozenKeys) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean(KEY_SNAPSHOT_DIRTY, false)) {
            return true; // 收到过应用更新广播
        }
        if (!keySignature(frozenKeys).equals(p.getString(KEY_LAST_KEYS, null))) {
            return true; // 冻结/解冻/名单变化，快照需要对齐
        }
        long last = p.getLong(KEY_LAST_MAINTAIN, 0L);
        long now = System.currentTimeMillis();
        return last <= 0L || now < last || now - last >= MAINTAIN_FALLBACK_MS;
    }

    public static void markSuppressed(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) {
            return;
        }
        final long t = updateTime(c, packagePart(key));
        if (t <= 0) {
            return;
        }
        synchronized (SNAPSHOT_LOCK) {
            Map<String, Long> m = snapshotLocked(c);
            Long old = m.get(key);
            if (old == null || old.longValue() != t) {
                m.put(key, t);
                saveSnapshotLocked(c, m);
                sMutationSeq++;
                com.jin.freeze.core.sync.FreezeSync.syncAsync(c);
            }
        }
    }

    public static void clearSuppressed(Context c, String key) {
        if (c == null || key == null || key.isEmpty()) {
            return;
        }
        synchronized (SNAPSHOT_LOCK) {
            Map<String, Long> m = snapshotLocked(c);
            if (m.remove(key) != null) {
                saveSnapshotLocked(c, m);
                sMutationSeq++;
                com.jin.freeze.core.sync.FreezeSync.syncAsync(c);
            }
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static Map<String, Long> snapshotLocked(Context c) {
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

    private static Map<String, Long> snapshotCopy(Context c) {
        synchronized (SNAPSHOT_LOCK) {
            return snapshotLocked(c);
        }
    }

    /** 给 LSPosed system_server hook 的配置快照：实例键 -> 上次压制时的 lastUpdateTime。 */
    public static JSONObject snapshotJson(Context c) {
        JSONObject o = new JSONObject();
        if (c == null) {
            return o;
        }
        Map<String, Long> m = snapshotCopy(c);
        for (Map.Entry<String, Long> e : m.entrySet()) {
            try {
                o.put(e.getKey(), e.getValue());
            } catch (Throwable ignored) {
            }
        }
        return o;
    }

    private static void saveSnapshotLocked(Context c, Map<String, Long> map) {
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

    private static long cachedUpdateTime(Context c, String pkg, Map<String, Long> cache) {
        Long v = cache.get(pkg);
        if (v == null) {
            v = updateTime(c, pkg);
            cache.put(pkg, v);
        }
        return v;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null
                || !Intent.ACTION_PACKAGE_REPLACED.equals(intent.getAction())) {
            return;
        }
        if (!isEnabled(context)) {
            return;
        }
        Uri data = intent.getData();
        String pkg = data == null ? null : data.getSchemeSpecificPart();
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        final Context app = context.getApplicationContext();
        // 更新广播是“有更新”的明确信号：标记脏，下次打开列表只补一次延迟巡检
        prefs(app).edit().putBoolean(KEY_SNAPSHOT_DIRTY, true).apply();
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
        if (c == null || !isEnabled(c)) {
            return false;
        }
        Set<String> listed = FreezeListStore.keys(c);
        Map<String, Long> snap = snapshotCopy(c);
        if (snap.isEmpty()) {
            return false;
        }
        Map<String, List<String>> keysByPkg = new HashMap<>();
        for (String key : snap.keySet()) {
            if (!listed.contains(key)) {
                continue;
            }
            String pkg = packagePart(key);
            List<String> keys = keysByPkg.get(pkg);
            if (keys == null) {
                keys = new ArrayList<>();
                keysByPkg.put(pkg, keys);
            }
            keys.add(key);
        }
        if (keysByPkg.isEmpty()) {
            return false;
        }
        return refreezePackages(c, keysByPkg, snap);
    }

    /** 只处理某个包名：仅当快照记录存在且 lastUpdateTime 已变化时才重新压制。 */
    public static boolean refreezeUpdated(Context c, String replacedPkg) {
        if (c == null || !isEnabled(c) || replacedPkg == null || replacedPkg.isEmpty()) {
            return false;
        }
        Set<String> listed = FreezeListStore.keys(c);
        Map<String, Long> snap = snapshotCopy(c);
        if (snap.isEmpty()) {
            return false;
        }
        List<String> keys = new ArrayList<>();
        for (String key : snap.keySet()) {
            if (listed.contains(key) && replacedPkg.equals(packagePart(key))) {
                keys.add(key);
            }
        }
        if (keys.isEmpty()) {
            return false;
        }
        Map<String, List<String>> keysByPkg = new HashMap<>();
        keysByPkg.put(replacedPkg, keys);
        return refreezePackages(c, keysByPkg, snap);
    }

    private static boolean refreezePackages(Context c, Map<String, List<String>> keysByPkg,
                                            Map<String, Long> snap) {
        if (isBlocked(c)) {
            return false; // Dhizuku 下禁止重新压制
        }
        Set<String> whitelist = Whitelist.enabled(c) ? Whitelist.keys(c) : new HashSet<>();
        // 先判断是否真有升级项；没有升级时直接返回，不再每次执行 root 探测
        Map<String, List<String>> pending = new HashMap<>();
        Map<String, Long> pendingTimes = new HashMap<>();
        for (Map.Entry<String, List<String>> pe : keysByPkg.entrySet()) {
            String pkg = pe.getKey();
            long now = updateTime(c, pkg);
            if (now <= 0) {
                continue;
            }
            List<String> changed = null;
            for (String key : pe.getValue()) {
                Long savedTime = snap.get(key);
                if (savedTime == null || now == savedTime.longValue()) {
                    // 没升级过：不碰（可能是用户手动解冻，或只是应用被打开过）
                    continue;
                }
                if (whitelist.contains(key) || whitelist.contains(pkg)) {
                    continue;
                }
                if (changed == null) {
                    changed = new ArrayList<>();
                }
                changed.add(key);
            }
            if (changed != null) {
                pending.put(pkg, changed);
                pendingTimes.put(pkg, now);
            }
        }
        if (pending.isEmpty()) {
            return false;
        }
        if (com.jin.freeze.core.lsp.LspStatus.refreezeUpdateActive()) {
            return false; // LSPosed system_server hook 已在原生处理，不再走 shell 补压
        }
        if (com.jin.freeze.core.auth.root.RootFastLite.rootFlashDaemonRefreezeActive(c)) {
            return false; // RootFlash 守护进程已接管更新监听与补压
        }
        boolean globalPause = prefs(c).getBoolean(KEY_KEEP_LAUNCHER_ICON, false);
        Map<String, Long> updates = new HashMap<>();
        for (Map.Entry<String, List<String>> pe : pending.entrySet()) {
            String pkg = pe.getKey();
            long now = pendingTimes.get(pkg);
            String label = appLabel(c, pkg);
            for (String key : pe.getValue()) {
                boolean pause = FreezeStyle.usePause(c, key, pkg, globalPause);
                boolean ok;
                if (pause) {
                    PrivShell.Result r = SuspendSupport.suspend(c, pkg, label, userIdPart(key));
                    ok = r == null || r.code == 0;
                } else {
                    int userId = userIdPart(key);
                    String base = "pm disable-user --user " + userId + " " + pkg;
                    PrivShell.Result r = RootFreeze.execPm(c, pkg, userId, true, base, 20).result;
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
                    updates.put(key, now);
                }
            }
        }
        if (!updates.isEmpty()) {
            applySnapshotUpdates(c, updates);
            return true;
        }
        return false;
    }

    /** 只更新仍存在于快照中的 key，避免和用户手动解冻的 clearSuppressed 并发时写回旧记录。 */
    private static void applySnapshotUpdates(Context c, Map<String, Long> updates) {
        if (updates == null || updates.isEmpty()) {
            return;
        }
        synchronized (SNAPSHOT_LOCK) {
            Map<String, Long> cur = snapshotLocked(c);
            boolean changed = false;
            for (Map.Entry<String, Long> e : updates.entrySet()) {
                Long old = cur.get(e.getKey());
                if (old != null && old.longValue() != e.getValue().longValue()) {
                    cur.put(e.getKey(), e.getValue());
                    changed = true;
                }
            }
            if (changed) {
                saveSnapshotLocked(c, cur);
                sMutationSeq++;
            }
        }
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
            if (js.getPendingJob(JOB_ID) != null) {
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
        return AppKey.packagePart(key);
    }

    private static int userIdPart(String key) {
        return AppKey.userIdPart(key);
    }
}