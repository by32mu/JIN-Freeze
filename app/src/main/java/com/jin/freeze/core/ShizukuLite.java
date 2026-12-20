package com.jin.freeze.core;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.jin.freeze.JinApp;
import com.jin.freeze.lite.IJinLite;
import com.jin.freeze.lite.JinLiteService;

import java.util.HashSet;
import java.util.Set;

import rikka.shizuku.Shizuku;

/**
 * Shizuku 通道的划卡/锁屏冻结：通过 Shizuku.bindUserService 拉起 shell(uid 2000) 进程里的
 * {@link JinLiteService}，并把名单/开关/延时推给它。凚主进程被冻结或退出后服务仍按 daemon 存活。
 */
public final class ShizukuLite {

    /** 与 SwipeFreeze 同一份偏好文件，不新建存储。 */
    private static final String PREFS = "freeze_list";
    public static final String KEY_SWIPE = "sz_swipe_enabled";
    public static final String KEY_LOCK = "sz_lock_enabled";
    private static final String KEY_DELAY = "sz_lock_delay";
    /** 应用回后台定时冻结：开关与延时（秒）。 */
    public static final String KEY_BG = "sz_bg_enabled";
    private static final String KEY_BG_DELAY = "sz_bg_delay";
    private static final String KEY_KEEP_ICON = "keep_launcher_icon";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Context appCtx;
    private static Shizuku.UserServiceArgs args;
    private static IJinLite service;
    private static boolean binding;
    private static volatile long bindAt;
    private static volatile String lastError = "";

    private ShizukuLite() {
    }

    private static ServiceConnection connection;

    private static ServiceConnection conn() {
        if (connection == null) {
            connection = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    service = IJinLite.Stub.asInterface(binder);
                    binding = false;
                    lastError = "";
                    syncAsync(appCtx);
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    service = null;
                    binding = false;
                }
            };
        }
        return connection;
    }

    // ---------------- 开关（Shizuku 专区独立于 LSPosed 通道） ----------------

    public static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_SWIPE, false);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_SWIPE, on).apply();
    }

    public static boolean lockEnabled(Context c) {
        return prefs(c).getBoolean(KEY_LOCK, false);
    }

    public static void setLockEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_LOCK, on).apply();
    }

    public static int lockDelaySeconds(Context c) {
        return SwipeFreeze.lockDelaySeconds(c);
    }

    public static void setLockDelaySeconds(Context c, int seconds) {
        SwipeFreeze.setLockDelaySeconds(c, seconds);
    }

    /** 应用回后台定时冻结：默认关。 */
    public static boolean bgEnabled(Context c) {
        return prefs(c).getBoolean(KEY_BG, false);
    }

    public static void setBgEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_BG, on).apply();
    }

    /** 退到后台后的延时秒数：0 表示立即，范围 0-300。 */
    public static int bgDelaySeconds(Context c) {
        return SwipeFreeze.bgDelaySeconds(c);
    }

    public static void setBgDelaySeconds(Context c, int seconds) {
        SwipeFreeze.setBgDelaySeconds(c, seconds);
    }

    public static boolean ready() {
        return service != null;
    }

    /**
     * 三个 Shizuku 开关是否至少开了一个。
     * 全关时服务本来就不需要常驻（push 会主动停掉守护），状态应叫「未启用」，
     * 不能报「服务未连接」——那是故障口径，会让人以为 Shizuku 挂了。
     */
    public static boolean anySwitchOn(Context c) {
        return c != null && (enabled(c) || lockEnabled(c) || bgEnabled(c)
                || RelayConfig.isEnabled(c));
    }

    public static String lastError() {
        return lastError;
    }

    // ---------------- 绑定 / 同步 ----------------

    /** 启动时如果开关是开的，自动把服务拉起来并同步一次。 */
    public static void autoStart(Context context) {
        final Context app = context.getApplicationContext();
        appCtx = app;
        if (!ShizukuGate.installed(app) || !ShizukuGate.authorized()
                || !ShizukuGate.available(app)) {
            return;
        }
        if (!enabled(app) && !lockEnabled(app) && !bgEnabled(app)
                && !RelayConfig.isEnabled(app)
                && !PlanStore.hasEnabled(app)) {
            return;
        }
        bind(app);
        JinApp.IO.execute(() -> push(app));
        // UserService 在本机 ROM 起不来时，切到 Shizuku.newProcess + app_process 的常驻守护
        MAIN.postDelayed(() -> {
            if (service == null && appCtx != null) {
                JinApp.IO.execute(() -> push(appCtx));
            }
        }, 4000L);
    }

    public static void syncAsync(Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        appCtx = app;
        if (service == null) {
            bind(app);
        }
        JinApp.IO.execute(() -> push(app));
        // UserService 可能迟迟不回调 onServiceConnected：4 秒后还没连上就再推一次，
        // 让 push 走 app_process 守护兜底，避免切到 Shizuku 后一直停在「服务未连接」。
        MAIN.postDelayed(() -> {
            if (service == null && appCtx != null) {
                JinApp.IO.execute(() -> push(appCtx));
            }
        }, 4000L);
    }

    /** 授权方式从 Dhizuku/Root 切回 Shizuku 时强制重连：清掉可能卡住的 binding 标记。 */
    public static void reconnect(Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        appCtx = app;
        if (service != null) {
            // 切换授权后旧 binder 可能已经死了，但对象还在：
            // 先自检一次，确认还能用；不能用就清掉重新绑定，别一直显示「服务未连接」。
            JinApp.IO.execute(() -> {
                boolean alive = false;
                try {
                    String st = service.status();
                    alive = st != null && st.startsWith("listener=");
                } catch (Throwable ignored) {
                }
                if (!alive) {
                    service = null;
                    binding = false;
                    bind(app);
                    JinApp.IO.execute(() -> push(app));
                }
            });
            return;
        }
        // 正在连接且未超时就先等回调；超过 4 秒视为卡死，允许重新 bind
        if (binding && android.os.SystemClock.elapsedRealtime() - bindAt < 4000L) {
            return;
        }
        binding = false;
        bind(app);
        JinApp.IO.execute(() -> push(app));
        // 切换授权后 Shizuku UserService 可能起不来（Android 17 上会 NPE），
        // 1.5 秒还没连上就提前拉起 app_process 守护，别让界面一直停在「服务未连接」。
        MAIN.postDelayed(() -> {
            if (service == null && appCtx != null) {
                JinApp.IO.execute(() -> {
                    push(appCtx);
                    // 旧守护可能进程还在但状态早已不更新，直接复用会一直显示未连接
                    ensureDaemon(appCtx);
                });
            }
        }, 1500L);
        MAIN.postDelayed(() -> {
            if (service == null && appCtx != null) {
                JinApp.IO.execute(() -> push(appCtx));
            }
        }, 4000L);
    }

    private static void bind(final Context app) {
        if (binding) {
            // Shizuku 偶尔不回调 onServiceConnected：超过 4 秒允许重新绑定
            if (android.os.SystemClock.elapsedRealtime() - bindAt < 4000L) {
                return;
            }
            binding = false;
        }
        if (service != null) {
            return;
        }
        if (!ShizukuGate.installed(app) || !ShizukuGate.authorized()
                || !ShizukuGate.available(app)) {
            lastError = "Shizuku 未授权或未运行";
            return;
        }
        binding = true;
        bindAt = android.os.SystemClock.elapsedRealtime();
        MAIN.post(() -> {
            try {
                if (args == null) {
                    args = new Shizuku.UserServiceArgs(
                            new ComponentName(app, JinLiteService.class))
                            .daemon(true)
                            .processNameSuffix("lite")
                            .debuggable(false)
                            // 跟应用版本 + APK 时间戳走：升级后 Shizuku 会重启 lite 服务，避免继续跑旧 dex
                            .version(serviceVersion(app));
                }
                Shizuku.bindUserService(args, conn());
            } catch (Throwable t) {
                binding = false;
                lastError = String.valueOf(t);
                bindAt = 0;
            }
        });
    }

    private static void push(Context app) {
        Set<String> swipe = SwipeFreeze.packagesForTags(app, SwipeFreeze.selectedTags(app));
        Set<String> lock = SwipeFreeze.packagesForTags(app, SwipeFreeze.lockSelectedTags(app));
        Set<String> unfreeze = SwipeFreeze.packagesForTags(app, SwipeFreeze.lockUnfreezeSelectedTags(app));
        Set<String> bg = SwipeFreeze.packagesForTags(app, SwipeFreeze.bgSelectedTags(app));
        Set<String> white = Whitelist.enabled(app)
                ? prefs(app).getStringSet("freeze_whitelist", null)
                : null;
        Set<String> whitelist = white == null ? new HashSet<>() : new HashSet<>(white);
        whitelist.add(app.getPackageName());
        boolean suspend = prefs(app).getBoolean(KEY_KEEP_ICON, false);
        boolean swipeOn = enabled(app);
        boolean lockOn = lockEnabled(app);
        boolean bgOn = bgEnabled(app);
        int delay = lockDelaySeconds(app);
        int bgDelay = bgDelaySeconds(app);
        boolean lockUnfreeze = SwipeFreeze.lockUnfreezeEnabled(app);
        int lockUnfreezeDelay = SwipeFreeze.lockUnfreezeDelaySeconds(app);
        // 用户标记隐藏的实例键：划卡/锁屏不再冻结它们
        Set<String> hidden = HideSupport.hiddenIntentKeys(app);

        IJinLite s = service;
        if (s != null) {
            try {
                s.syncConfig(swipe.toArray(new String[0]), lock.toArray(new String[0]),
                        bg.toArray(new String[0]),
                        whitelist.toArray(new String[0]), hidden.toArray(new String[0]),
                        swipeOn, lockOn, bgOn, delay, bgDelay, suspend,
                        lockUnfreeze, lockUnfreezeDelay,
                        unfreeze.toArray(new String[0]));
                try {
                    s.syncPlans(PlanStore.liteJson(app).toString());
                } catch (Throwable ignored) {
                }
                s.syncProtect(FreezeProtect.chargingEnabled(app),
                        FreezeProtect.notifyEnabled(app),
                        FreezeProtect.foregroundEnabled(app));
                try {
                    s.syncProtectExtra(FreezeProtect.extraJson(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncPairs(CompanionPairs.json(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncJump(SwipeFreeze.relayJumpEnabled(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncRelay(RelayConfig.isEnabled(app),
                            new String[0],
                            FreezeListStore.keys(app).toArray(new String[0]),
                            SwipeFreeze.relayRefreezeSeconds(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncShortcut(SwipeFreeze.liteShortcutThawEnabled(app),
                            SwipeFreeze.liteShortcutRefreezeSeconds(app));
                } catch (Throwable ignored) {
                }
                lastError = "";
                stopDaemon();
                return;
            } catch (Throwable t) {
                // 旧 binder 已经不可用：清掉并走下面的 app_process 守护兜底，
                // 不能直接 return，否则状态会一直停在「服务未连接」。
                lastError = String.valueOf(t);
                service = null;
                binding = false;
            }
        }
        // UserService 没连上：配置写到 /data/local/tmp，交给 app_process 守护
        writeDaemonConfig(app, swipe, lock, bg, whitelist, hidden,
                swipeOn, lockOn, bgOn, delay, bgDelay, suspend,
                lockUnfreeze, lockUnfreezeDelay, unfreeze);
        boolean relayOn = RelayConfig.isEnabled(app);
        boolean on = swipeOn || lockOn || bgOn || relayOn
                || SwipeFreeze.liteShortcutThawEnabled(app)
                || PlanStore.hasEnabled(app);
        if (!on) {
            stopDaemon();
            return;
        }
        // Shizuku UserService 在部分 ROM（如 Android 17 上 Shizuku 13.6 的 starter NPE）
        // 根本起不来：1.5 秒还没连上就直接拉 app_process 守护，不用干等 binder 回调。
        boolean bindTimedOut = bindAt == 0
                || android.os.SystemClock.elapsedRealtime() - bindAt > 1500L;
        if (bindTimedOut) {
            ensureDaemon(app);
        }
    }

    // ---------------- app_process 守护（UserService 起不来时的载体） ----------------

    private static void writeDaemonConfig(Context app, Set<String> swipe, Set<String> lock,
                                          Set<String> bg, Set<String> whitelist,
                                          Set<String> hidden,
                                          boolean swipeOn, boolean lockOn, boolean bgOn,
                                          int delay, int bgDelay, boolean suspend,
                                          boolean lockUnfreeze, int lockUnfreezeDelay,
                                          Set<String> unfreeze) {
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("swipe", new org.json.JSONArray(swipe));
            root.put("lock", new org.json.JSONArray(lock));
            root.put("unfreeze", new org.json.JSONArray(unfreeze));
            root.put("bg", new org.json.JSONArray(bg));
            root.put("white", new org.json.JSONArray(whitelist));
            root.put("hidden", new org.json.JSONArray(hidden));
            root.put("swipeOn", swipeOn);
            root.put("lockOn", lockOn);
            root.put("bgOn", bgOn);
            root.put("delay", delay);
            root.put("bgDelay", bgDelay);
            root.put("lockUnfreeze", lockUnfreeze);
            root.put("lockUnfreezeDelay", lockUnfreezeDelay);
            root.put("suspend", suspend);
            root.put("protectCharging", FreezeProtect.chargingEnabled(app));
            root.put("protectNotify", FreezeProtect.notifyEnabled(app));
            root.put("protectForeground", FreezeProtect.foregroundEnabled(app));
            try {
                root.put("protectExtra", new org.json.JSONObject(FreezeProtect.extraJson(app)));
            } catch (Throwable ignored) {
            }
            try {
                root.put("pairs", new org.json.JSONObject(CompanionPairs.json(app)));
            } catch (Throwable ignored) {
            }
            root.put("relayOn", RelayConfig.isEnabled(app));
            root.put("jumpOn", SwipeFreeze.relayJumpEnabled(app));
            root.put("relayRefreeze", SwipeFreeze.relayRefreezeSeconds(app));
            root.put("shortcutOn", SwipeFreeze.liteShortcutThawEnabled(app));
            root.put("shortcutRefreeze", SwipeFreeze.liteShortcutRefreezeSeconds(app));
            root.put("relayExceptions", new org.json.JSONArray());
            root.put("frozen", new org.json.JSONArray(FreezeListStore.keys(app)));
            // 计划任务：到点由守护进程自己执行，不依赖凚 App 进程存活
            root.put("plans", PlanStore.liteJson(app));
            String b64 = android.util.Base64.encodeToString(
                    root.toString().getBytes("UTF-8"), android.util.Base64.NO_WRAP);
            PrivShell.exec("mkdir -p /data/local/tmp/jin_lite && echo " + b64
                    + " | base64 -d > /data/local/tmp/jin_lite/config.json", 8);
        } catch (Throwable t) {
            lastError = "写守护配置失败:" + t;
        }
    }

    private static void ensureDaemon(Context app) {
        ensureDaemon(app, 0);
    }

    private static void ensureDaemon(Context app, int attempt) {
        try {
            final String vc = String.valueOf(serviceVersion(app));
            if (daemonRunning()) {
                // 守护进程把 dex 加载在内存里，应用升级后它仍在跑旧逻辑（例如不认识隐藏名单）：
                // 版本不一致就重启它，否则划卡/锁屏会一直按旧代码冻结
                PrivShell.Result v = PrivShell.exec(
                        "cat /data/local/tmp/jin_lite/version 2>/dev/null", 4);
                if (v.out != null && vc.equals(v.out.trim()) && statusFresh()) {
                    return;
                }
                stopDaemon();
            }
            String apk = app.getPackageCodePath();
            // setsid + nohup + &：部分 ROM 的 Shizuku.newProcess 在调用返回后会把子进程一起
            // 收掉（表现为守护刚起来就 System.exit）。setsid 让守护脱离会话，
            // 输出丢弃，不在用户存储里留日志文件。
            String cmd = "mkdir -p /data/local/tmp/jin_lite"
                    + "; echo " + vc + " > /data/local/tmp/jin_lite/version"
                    + "; CLASSPATH=" + apk
                    + " setsid nohup app_process /system/bin --nice-name=jin_lite"
                    + " com.jin.freeze.lite.LiteDaemon >/dev/null 2>&1 &";
            PrivShell.exec(cmd, 8);
            // 启动后 0.8 秒自检一次：进程没活就重来（最多 2 次），别让界面停在「未连接」
            if (attempt < 2) {
                try {
                    Thread.sleep(800L);
                } catch (InterruptedException ignored) {
                }
                if (!daemonRunning()) {
                    lastError = "守护未启动，重试中";
                    ensureDaemon(app, attempt + 1);
                } else {
                    lastError = "";
                }
            }
        } catch (Throwable t) {
            lastError = "启动守护失败:" + t;
        }
    }

    private static boolean daemonRunning() {
        // 用 jin_lit[e] 防止 pgrep 匹配到自己这条命令
        PrivShell.Result r = PrivShell.exec(
                "if pgrep -f 'jin_lit[e]' >/dev/null 2>&1; then echo yes; fi", 5);
        return r.out != null && r.out.contains("yes");
    }

    /** 守护进程每 2 秒写一次 status.txt；超过 15 秒说明进程卡死，不能复用。 */
    private static boolean statusFresh() {
        PrivShell.Result r = PrivShell.exec(
                "stat -c %Y /data/local/tmp/jin_lite/status.txt 2>/dev/null", 4);
        try {
            long ts = Long.parseLong(r.out == null ? "" : r.out.trim());
            return System.currentTimeMillis() / 1000 - ts <= 15;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void stopDaemon() {
        if (!daemonRunning()) {
            return;
        }
        PrivShell.exec("pkill -f 'jin_lit[e]'; "
                + "rm -f /data/local/tmp/jin_lite/status.txt", 5);
    }

    /**
     * 列表点击极速解冻：优先直接调 Shizuku UserService binder（毫秒级）；
     * UserService 不可用时退回常驻 jin_lite 守护的请求文件通道（双方可访问的外部 files 目录）。
     */
    public static boolean fastUnfreeze(Context context, String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        IJinLite s = service;
        if (s != null) {
            try {
                return "ok".equals(s.fastUnfreeze(pkg, userId));
            } catch (Throwable t) {
                lastError = String.valueOf(t);
                service = null;
                binding = false;
            }
        }
        if (context == null) {
            return false;
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return false;
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("u|" + nonce + "|" + pkg + "|" + userId).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 120L;
            byte[] buf = new byte[128];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            return str.contains("|ok");
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * 向前台查询当前前台信息（JSON：cur/lastReal/visible）。
     * 优先走 UserService binder；连不上时走 app_process 守护的请求文件通道。
     */
    public static String foregroundInfo(Context context) {
        IJinLite s = service;
        if (s != null) {
            try {
                String out = s.foregroundInfo();
                if (out != null && !out.isEmpty()) {
                    return out;
                }
            } catch (Throwable t) {
                lastError = String.valueOf(t);
                service = null;
                binding = false;
            }
        }
        if (context == null) {
            return "";
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return "";
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("q|" + nonce).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 160L;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            return str.substring(nonce.length() + 1);
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 读服务自检信息（在 IO 线程调用）。 */
    public static String statusBlocking() {
        IJinLite s = service;
        if (s != null) {
            try {
                return s.status();
            } catch (Throwable t) {
                lastError = String.valueOf(t);
            }
        }
        // 开关全关：服务按设计不常驻，读到的旧状态/旧错误都不代表故障
        if (appCtx != null && !anySwitchOn(appCtx)) {
            return "未启用";
        }
        // UserService 没连上时读守护进程状态。pgrep 在部分 ROM/Shizuku 环境下不可用，
        // 不能因为 daemonRunning() 返回 false 就显示「服务未连接」；直接读状态文件，
        // 并用 mtime 排除进程已退出的陈旧文件。
        PrivShell.Result r = PrivShell.exec(
                "cat /data/local/tmp/jin_lite/status.txt 2>/dev/null", 5);
        String out = r.out == null ? "" : r.out.trim();
        if (!out.isEmpty()) {
            PrivShell.Result age = PrivShell.exec(
                    "stat -c %Y /data/local/tmp/jin_lite/status.txt 2>/dev/null", 4);
            try {
                long ts = Long.parseLong(age.out == null ? "" : age.out.trim());
                if (System.currentTimeMillis() / 1000 - ts <= 30) {
                    return out;
                }
            } catch (Throwable ignored) {
                // 读不到 mtime 时按状态文件内容为准
                return out;
            }
        }
        // 刚切到 Shizuku / 刚重绑时，binder 和守护都可能还在启动：
        // 先显示「服务启动中」，不要立刻报「服务未连接」。
        if (appCtx != null && ShizukuGate.available(appCtx)
                && bindAt > 0 && android.os.SystemClock.elapsedRealtime() - bindAt < 6000L) {
            return "服务启动中";
        }
        return lastError.isEmpty() ? "服务未连接" : ("未连接：" + lastError);
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static int versionCode(Context app) {
        try {
            return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 1;
        }
    }

    /**
     * 服务版本号：versionCode + APK 修改时间（分钟）。
     * 不升 versionCode 时，重装新 APK 也会变化，从而让 Shizuku UserService 与
     * app_process 守护重启、加载新代码，避免继续跑旧 dex。
     */
    private static int serviceVersion(Context app) {
        try {
            long stamp = new java.io.File(app.getPackageCodePath()).lastModified() / 60000L;
            return versionCode(app) * 1000 + (int) (stamp % 1000);
        } catch (Throwable t) {
            return versionCode(app);
        }
    }
}
