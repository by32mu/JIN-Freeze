package com.jin.freeze.core.auth.root;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.lsp.SwipeFreezeTags;

import com.jin.freeze.core.lsp.LspStatus;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.CompanionPairs;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.FreezeProtect;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.PackageUpdateReceiver;
import com.jin.freeze.core.PlanStore;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.relay.RelayConfig;
import com.jin.freeze.core.Shell;
import com.jin.freeze.core.shizuku.ShizukuLite;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.Whitelist;

import android.content.Context;
import android.content.SharedPreferences;

import com.jin.freeze.JinApp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * Root（极速）通道：用 root 身份通过 app_process 拉起常驻的 uid=0 守护进程
 * （{@link com.jin.freeze.lite.RootFastDaemon}），配置与状态放 /data/system/jin_fast。
 *
 * 计划任务由守护进程每秒 tick 自己执行，不依赖凚 App 存活；
 * 与 Shizuku 侧的 jin_lite 守护同一套实现，只是身份从 shell 换成 root。
 */
public final class RootFastLite {

    private static final String DIR = "/data/system/jin_fast";
    private static final String CONFIG = DIR + "/config.json";
    private static final String STATUS = DIR + "/status.txt";
    private static final String VERSION = DIR + "/version";
    private static final String PREFS = "freeze_list";
    /** Root极速自己的划卡 / 锁屏 / 回后台开关：与 LSPosed 开关分开，避免隐藏 LSPosed 时把 Root极速一起关掉。 */
    private static final String KEY_SWIPE = "root_fast_swipe_enabled";
    private static final String KEY_LOCK = "root_fast_lock_enabled";
    private static final String KEY_BG = "root_fast_bg_enabled";
    private static final String KEY_INSTANT = "root_fast_instant_enabled";
    /** 列表页在前台时临时保活 Root 守护，保证点击暂停/冻结应用的极速解冻通道可用。 */
    private static volatile boolean foregroundKeepAlive = false;
    /** 上一次成功写入守护进程的配置；配置完全一致时不再重复起 root 写文件。 */
    private static volatile String sLastConfigB64;
    /** 最近一次确认守护存活且版本/心跳正常的时间（elapsedRealtime）。 */
    private static volatile long sLastDaemonOkAt;
    /** 是否已确认守护停止（用于跳过重复的 onStop pkill）。 */
    private static volatile boolean sDaemonStopped;
    /** App 私有 files 目录是否已确认归属当前应用（修复历史 Root 守护以 root 身份误建目录导致本地统计等写盘失败）。 */
    private static volatile boolean sFilesDirChecked;
    /** 非 Root 通道下是否已清理过被误拉起的 RootFlash 守护。 */
    private static volatile boolean sStaleDaemonCleaned;
    /** App 侧探测 Root 是否可直接写 cgroup.freeze：1 可用、0 不可用、-1 未探测；失败 30s 后可重试。 */
    private static volatile int sCgroupCap = -1;
    private static volatile long sCgroupCapAt;

    private RootFastLite() {
    }

    /** Root极速划卡冻结开关；首次读取时从旧的共用配置继承一次，之后互不影响。 */
    public static boolean swipeEnabled(Context context) {
        return getBool(context, KEY_SWIPE, LspFreezePrefs.enabled(context));
    }

    public static void setSwipeEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_SWIPE, on).apply();
    }

    /** Root极速锁屏冻结开关；首次读取时从旧的共用配置继承一次。 */
    public static boolean lockEnabled(Context context) {
        return getBool(context, KEY_LOCK, LspFreezePrefs.lockEnabled(context));
    }

    public static void setLockEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LOCK, on).apply();
    }

    /** Root极速回后台冻结开关；首次读取时从旧的共用配置继承一次。 */
    public static boolean bgEnabled(Context context) {
        return getBool(context, KEY_BG, LspFreezePrefs.bgFreezeEnabled(context));
    }

    public static void setBgEnabled(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_BG, on).apply();
    }

    /** RootFlash 即停/即止开关；默认关闭，与 Shizuku/LSPosed 开关互不影响。 */
    public static boolean instantStopEnabled(Context context) {
        return context != null && prefs(context).getBoolean(KEY_INSTANT, false);
    }

    public static void setInstantStopEnabled(Context context, boolean on) {
        if (context != null) {
            prefs(context).edit().putBoolean(KEY_INSTANT, on).apply();
        }
    }

    private static boolean getBool(Context context, String key, boolean legacyValue) {
        SharedPreferences sp = prefs(context);
        if (sp.contains(key)) {
            return sp.getBoolean(key, false);
        }
        sp.edit().putBoolean(key, legacyValue).apply();
        return legacyValue;
    }

    /**
     * 列表在前台时临时保活 root 守护（退出列表后仍按原规则在没有后台功能时停下，避免常驻耗电）。
     * RootFlash（手动或自动判定为 Root）才有意义。
     */
    public static void setForegroundKeepAlive(Context context, final boolean on) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        if (on) {
            String mode = AuthMode.get(app);
            boolean useRootFast = AuthMode.ROOT_FAST.equals(mode)
                    || (AuthMode.AUTO.equals(mode) && PrivShell.rootLike());
            if (!useRootFast) {
                return;
            }
            foregroundKeepAlive = true;
            syncAsync(app);
        } else if (foregroundKeepAlive) {
            foregroundKeepAlive = false;
            syncAsync(app);
        }
    }

    /** 异步把当前计划/配置推给 root 守护并确保它在跑（可在主线程调用）。 */
    public static void syncAsync(final Context context) {
        if (context == null) {
            return;
        }
        final Context app = context.getApplicationContext();
        JinApp.IO.execute(() -> syncBlocking(app));
    }

    /** 在 IO 线程调用：写配置 + 拉起/复用 root 守护。 */
    public static synchronized boolean syncBlocking(Context app) {
        if (app == null) {
            return false;
        }
        // 只有当前授权真的以 uid 0 执行（Root 或 root 身份 Shizuku）时才允许写 /data/system 并拉起 RootFlash 守护。
        // 否则（典型：无 root 的 Shizuku 手机）由 Shizuku 的 shell(uid 2000) 去启动守护会写不进状态文件，
        // 每次同步都误判“守护没起来”并重新拉起一个约 180MB 的 jin_fast 进程，几十分钟即可累积上百个把系统拖死。
        String auth = AuthMode.get(app);
        boolean rootAllowed = AuthMode.ROOT_FAST.equals(auth) || AuthMode.AUTO.equals(auth);
        boolean rootExec = PrivShell.mode() == PrivShell.Mode.ROOT || PrivShell.rootLike();
        if (!rootAllowed || !rootExec) {
            cleanupStaleDaemonOnNonRoot();
            return false;
        }
        ensureFilesDirOwned(app);
        try {
            JSONObject root = new JSONObject();
            Set<String> white = Whitelist.enabled(app)
                    ? prefs(app).getStringSet("freeze_whitelist", null) : null;
            Set<String> whitelist = white == null ? new HashSet<>() : new HashSet<>(white);
            whitelist.add(app.getPackageName());
            Set<String> hidden = HideSupport.hiddenIntentKeys(app);
            // 划卡 / 锁屏 / 回后台冻结：与 LSPosed 同一份开关和分组配置，
            // 由 root 守护进程独立监听任务栈/屏幕状态执行，凚不在后台也能生效
            Set<String> swipe = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.selectedTags(app));
            Set<String> lock = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.lockSelectedTags(app));
            Set<String> unfreeze = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.lockUnfreezeSelectedTags(app));
            Set<String> bg = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.bgSelectedTags(app));
            boolean swipeOn = swipeEnabled(app);
            boolean lockOn = lockEnabled(app);
            boolean bgOn = bgEnabled(app);
            int delay = LspFreezePrefs.lockDelaySeconds(app);
            int bgDelay = LspFreezePrefs.bgDelaySeconds(app);
            boolean suspend = LspFreezePrefs.keepLauncherIcon(app);
            root.put("swipe", new JSONArray(swipe));
            root.put("lock", new JSONArray(lock));
            root.put("unfreeze", new JSONArray(unfreeze));
            root.put("bg", new JSONArray(bg));
            root.put("white", new JSONArray(whitelist));
            root.put("hidden", new JSONArray(hidden));
            root.put("swipeOn", swipeOn);
            root.put("lockOn", lockOn);
            root.put("bgOn", bgOn);
            root.put("delay", delay);
            root.put("bgDelay", bgDelay);
            root.put("lockUnfreeze", LspFreezePrefs.lockUnfreezeEnabled(app));
            root.put("lockUnfreezeDelay", LspFreezePrefs.lockUnfreezeDelaySeconds(app));
            root.put("suspend", suspend);
            root.put("protectCharging", FreezeProtect.chargingEnabled(app));
            root.put("protectNotify", FreezeProtect.notifyEnabled(app));
            root.put("protectForeground", FreezeProtect.foregroundEnabled(app));
            try {
                root.put("protectExtra", new JSONObject(FreezeProtect.extraJson(app)));
            } catch (Throwable ignored) {
            }
            try {
                root.put("pairs", new JSONObject(CompanionPairs.json(app)));
            } catch (Throwable ignored) {
            }
            // 免解中转：常驻进程侧按前台任务预解冻显式跳转目标（拼多多 → 支付宝支付页）
            boolean relayOn = RelayConfig.isEnabled(app);
            Set<String> relayExceptions = java.util.Collections.emptySet();
            Set<String> frozen = new HashSet<>(FreezeListStore.keys(app));
            root.put("relayOn", relayOn);
            root.put("jumpOn", RelayConfig.relayJumpEnabled(app));
            root.put("relayRefreeze", RelayConfig.relayRefreezeSeconds(app));
            // 快捷方式免解已并入无感跳转：共用 relay jump 开关与统一回冻延时
            root.put("shortcutOn", RelayConfig.relayJumpEnabled(app));
            root.put("shortcutRefreeze", RelayConfig.relayRefreezeSeconds(app));
            root.put("relayExceptions", new JSONArray(relayExceptions));
            root.put("frozen", new JSONArray(frozen));
            // 定时任务互斥：LSPosed 模块在线且带计划调度时，计划由 LSPosed 执行，
            // 不再下发给 RootFlash 守护，避免两边同时跑同一份计划。
            boolean hasPlans = PlanStore.hasEnabled(app);
            boolean lspOwnsPlans = false;
            if (hasPlans) {
                try {
                    lspOwnsPlans = LspStatus.moduleActive() && LspStatus.scheduleActive();
                } catch (Throwable ignored) {
                }
            }
            boolean rootPlans = hasPlans && !lspOwnsPlans;
            root.put("plans", rootPlans ? PlanStore.liteJson(app) : new JSONArray());
            // 列表应用更新重新压制：RootFlash 特权区块开启时由本守护监听更新并补压；
            // LSPosed 原生 hook 已接管或当前走 Shizuku 通道时不下发给 Root 守护，避免重复。
            boolean refreezeOn = PackageUpdateReceiver.isEnabled(app);
            String authMode = AuthMode.get(app);
            boolean rootFlashSection = AuthMode.ROOT_FAST.equals(authMode)
                    || (AuthMode.AUTO.equals(authMode) && PrivShell.peek() == PrivShell.Mode.ROOT);
            boolean lspOwnsRefreeze = false;
            if (refreezeOn && rootFlashSection) {
                try {
                    lspOwnsRefreeze = LspStatus.refreezeUpdateActive();
                } catch (Throwable ignored) {
                }
            }
            boolean daemonRefreeze = refreezeOn && rootFlashSection && !lspOwnsRefreeze;
            root.put("refreezeOnUpdate", daemonRefreeze);
            root.put("refreezeSnapshot", PackageUpdateReceiver.snapshotJson(app));
            boolean instantOn = RootFlashInstantStop.effectiveEnabled(app);
            Set<String> instantTargets = RootFlashInstantStop.targets(app);
            root.put("instantOn", instantOn);
            root.put("instantTargets", new JSONArray(instantTargets));
            String b64 = android.util.Base64.encodeToString(
                    root.toString().getBytes("UTF-8"), android.util.Base64.NO_WRAP);
            // 只要还有任一 RootFlash 功能开着（计划任务 / 划卡 / 锁屏 / 回后台 / 即停 / 免解中转 / 更新重新压制），守护就必须常驻：
            // 划卡、锁屏、回后台、即停、免解中转不依赖计划任务，不能因为「没有启用的计划」就把守护停掉。
            boolean needDaemon = rootPlans || swipeOn || lockOn || bgOn || instantOn || relayOn
                    || daemonRefreeze
                    || RelayConfig.liteShortcutThawEnabled(app) || foregroundKeepAlive;
            if (!needDaemon) {
                if (!sDaemonStopped) {
                    stopBlocking();
                }
                return true;
            }
            boolean configChanged = !b64.equals(sLastConfigB64);
            if (configChanged) {
                PrivShell.Result wr = PrivShell.exec("mkdir -p " + DIR + " && echo " + b64
                        + " | base64 -d > " + CONFIG, 8);
                if (wr != null && !wr.timeout && wr.code == 0) {
                    sLastConfigB64 = b64;
                    configChanged = false;
                }
            }
            // 配置没变且刚刚确认过守护存活：onResume/onStop 连续触发时不再多起 pgrep/version/stat。
            if (!configChanged && !sDaemonStopped && sLastDaemonOkAt > 0
                    && android.os.SystemClock.elapsedRealtime() - sLastDaemonOkAt < 15000L) {
                return true;
            }
            ensureDaemon(app);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 旧版 Root 守护以 root 身份先调用 getFilesDir()，会把 App 私有 files 目录建/改成 root 所有，
     * 导致 App 进程无法写 jin_stats_events.log、快捷方式图标等本地文件。启动守护前一次性修复归属与 SELinux 标签。
     */
    private static void ensureFilesDirOwned(Context app) {
        if (sFilesDirChecked) {
            return;
        }
        try {
            java.io.File dir = app.getFilesDir();
            if (dir == null) {
                return;
            }
            if (dir.exists() && dir.canWrite()) {
                sFilesDirChecked = true;
                return;
            }
            int uid = app.getApplicationInfo().uid;
            String path = dir.getAbsolutePath();
            PrivShell.exec("chown -R " + uid + ":" + uid + " '" + path + "'; "
                    + "chmod 771 '" + path + "'; restorecon -R '" + path + "' >/dev/null 2>&1", 10);
            sFilesDirChecked = dir.exists() && dir.canWrite();
        } catch (Throwable ignored) {
        }
    }

    /** 当前不是 Root 通道时，清掉可能被旧版误拉起的 jin_fast（如 Shizuku shell 启动的残留进程）。 */
    private static void cleanupStaleDaemonOnNonRoot() {
        if (sStaleDaemonCleaned) {
            return;
        }
        PrivShell.Mode m = PrivShell.mode();
        if (m != PrivShell.Mode.ROOT && m != PrivShell.Mode.SHIZUKU) {
            return;
        }
        sStaleDaemonCleaned = true;
        try {
            PrivShell.exec("P=$(/system/bin/pidof jin_fast 2>/dev/null); "
                    + "if [ -n \"$P\" ]; then kill -9 $P 2>/dev/null; fi; "
                    + "rm -f " + STATUS + " 2>/dev/null", 5);
        } catch (Throwable ignored) {
        }
    }

    private static void ensureDaemon(Context app) {
        try {
            final String vc = String.valueOf(serviceVersion(app));
            int state = daemonState(vc);
            if (state == 1) {
                sDaemonStopped = false;
                sLastDaemonOkAt = android.os.SystemClock.elapsedRealtime();
                return;
            }
            if (state == 2 || state == 3) {
                // 进程在，但版本/心跳不对，或已出现重复守护：全部收掉后只重启一个
                stopDaemon();
            }
            String apk = app.getPackageCodePath();
            // 再次确认当前执行身份是 uid 0：Shizuku shell 绝不能拉起 RootFlash 守护。
            // setsid + nohup + &：脱离 App 会话，凚被划掉/杀进程后守护仍在
            String cmd = "if [ \"$(id -u 2>/dev/null)\" != \"0\" ]; then exit 7; fi; "
                    + "mkdir -p " + DIR
                    + "; echo " + vc + " > " + VERSION
                    + "; CLASSPATH=" + apk
                    + " setsid nohup app_process /system/bin --nice-name=jin_fast"
                    + " com.jin.freeze.lite.RootFastDaemon >/dev/null 2>&1 &";
            PrivShell.Result r = PrivShell.exec(cmd, 8);
            if (r != null && r.code == 7) {
                return;
            }
            // 只启动一次，等待守护写完首份 status；不再因 800ms 内没就绪就递归重复拉起。
            long deadline = android.os.SystemClock.elapsedRealtime() + 6000L;
            while (android.os.SystemClock.elapsedRealtime() < deadline) {
                try {
                    Thread.sleep(400L);
                } catch (InterruptedException ignored) {
                }
                state = daemonState(vc);
                if (state == 1) {
                    sDaemonStopped = false;
                    sLastDaemonOkAt = android.os.SystemClock.elapsedRealtime();
                    return;
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 一次 root 调用同时查存活、版本、心跳；返回 1=健康，2=活着但版本/心跳不对，3=重复进程，0=没运行。
     * 用 /system/bin/pidof 精确按进程名统计（旧版 pgrep 部分机型/环境匹配不到会导致反复重复拉起）。
     */
    private static int daemonState(String expectedVersion) {
        try {
            PrivShell.Result r = PrivShell.exec(
                    "set -- $(/system/bin/pidof jin_fast 2>/dev/null); "
                            + "if [ $# -gt 0 ]; then echo YES $#; else echo NO 0; fi"
                            + "; cat " + VERSION + " 2>/dev/null; echo"
                            + "; stat -c %Y " + STATUS + " 2>/dev/null", 6);
            if (r == null || r.out == null) {
                return 0;
            }
            String[] raw = r.out.split("\n", -1);
            // version 文件自带换行，echo 后会多一个空行；过滤空行再按位置解析
            String[] lines = new String[3];
            int n = 0;
            for (String line : raw) {
                String t = line.trim();
                if (!t.isEmpty() && n < lines.length) {
                    lines[n++] = t;
                }
            }
            if (n == 0 || !lines[0].startsWith("YES")) {
                return 0;
            }
            int count = 1;
            try {
                String[] head = lines[0].split("\\s+");
                if (head.length > 1) {
                    count = Integer.parseInt(head[1]);
                }
            } catch (Throwable ignored) {
            }
            if (count > 1) {
                return 3;
            }
            String ver = n > 1 ? lines[1] : "";
            long ts = 0L;
            if (n > 2) {
                try {
                    ts = Long.parseLong(lines[2]);
                } catch (Throwable ignored) {
                }
            }
            boolean fresh = ts > 0 && System.currentTimeMillis() / 1000 - ts <= 15;
            return expectedVersion.equals(ver) && fresh ? 1 : 2;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static void stopBlocking() {
        sLastDaemonOkAt = 0;
        sDaemonStopped = true;
        // 用 su 直接收尾：切到 Shizuku/其它通道后 PrivShell 已不走 root，不能借它停守护。
        // 先收掉 jin_fast，再把即停记录里仍冻结的进程 unfreeze，避免关闭功能/切通道后遗留冻结应用。
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c",
                    "P=$(/system/bin/pidof jin_fast 2>/dev/null); "
                            + "if [ -n \"$P\" ]; then kill -9 $P 2>/dev/null; fi; "
                            + "STATE=/data/system/jin_fast/instant_stop_state; "
                            + "if [ -r \"$STATE\" ]; then "
                            + "while IFS='|' read -r k pid; do "
                            + "case \"$k\" in boot=*|'') continue;; esac; "
                            + "if [ -n \"$pid\" ]; then "
                            + "for one in $(echo \"$pid\" | tr ',' ' '); do "
                            + "while IFS=: read -r h c cg; do "
                            + "if [ \"$h\" = \"0\" ] && [ -n \"$cg\" ]; then "
                            + "echo 0 > \"/sys/fs/cgroup${cg}/cgroup.freeze\" 2>/dev/null; break; "
                            + "fi; done < \"/proc/$one/cgroup\" 2>/dev/null; "
                            + "done; "
                            + "p=${k%@*}; /system/bin/am unfreeze \"$p\" >/dev/null 2>&1; "
                            + "fi; done < \"$STATE\"; fi; "
                            + "rm -f \"$STATE\" /data/system/jin_fast/instant_stop_state.tmp " + STATUS)
                    .redirectErrorStream(true).start();
            p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Throwable ignored) {
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    /** 切出 Root（极速）时调用：停掉守护，避免旧计划继续在后台执行。 */
    public static void stopAsync() {
        JinApp.IO.execute(RootFastLite::stopBlocking);
    }

    public static void stopDaemon() {
        stopBlocking();
    }

    private static int versionCode(Context app) {
        try {
            return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 1;
        }
    }

    private static int serviceVersion(Context app) {
        try {
            long stamp = new java.io.File(app.getPackageCodePath()).lastModified() / 60000L;
            return versionCode(app) * 1000 + (int) (stamp % 1000);
        } catch (Throwable t) {
            return versionCode(app);
        }
    }

    /**
     * 读取 RootFlash 守护状态与自检原文（IO 线程调用）。
     * 返回 "状态码|status.txt 原文"：状态码 1=健康，2=存活但版本/心跳异常，0=未运行。
     */
    public static String statusSnapshotBlocking(Context app) {
        int state = 0;
        String raw = "";
        try {
            if (app != null) {
                state = daemonState(String.valueOf(serviceVersion(app)));
            }
        } catch (Throwable ignored) {
        }
        try {
            PrivShell.Result r = PrivShell.exec("cat " + STATUS + " 2>/dev/null", 5);
            if (r != null && r.out != null) {
                raw = r.out.trim();
            }
        } catch (Throwable ignored) {
        }
        return state + "|" + raw;
    }

    /** RootFlash 守护是否已接管更新重新压制（status 带 refreeze=1）。 */
    public static boolean rootFlashDaemonRefreezeActive(Context app) {
        if (app == null) {
            return false;
        }
        try {
            String mode = AuthMode.get(app);
            boolean section = AuthMode.ROOT_FAST.equals(mode)
                    || (AuthMode.AUTO.equals(mode) && PrivShell.peek() == PrivShell.Mode.ROOT);
            if (!section) {
                return false;
            }
            PrivShell.Result r = PrivShell.exec("cat " + DIR + "/status.txt", 4);
            return r != null && r.code == 0 && r.out != null
                    && r.out.contains(";refreeze=1");
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 通过 root 常驻守护做极速解冻（全程进程内 binder 调用，不 spawn su / pm / app_process）。
     * 在 IO 线程调用；写请求到自己的 files 目录后短轮询回执（典型 20-60ms）。
     */
    public static boolean requestFastUnfreeze(Context context, String pkg, int userId) {
        if (context == null || pkg == null || pkg.isEmpty()) {
            return false;
        }
        // Dhizuku 直接在凚进程内调 DPM，不走守护；RootLite 不走常驻根守护
        String mode = AuthMode.get(context);
        if (AuthMode.DHIZUKU.equals(mode) || AuthMode.ROOT.equals(mode)) {
            return false;
        }
        if (AuthMode.SHIZUKU.equals(mode)) {
            return ShizukuLite.fastUnfreeze(context, pkg, userId);
        }
        try {
            java.io.File dir = context.getApplicationContext().getFilesDir();
            java.io.File req = new java.io.File(dir, "jin_fast_req");
            java.io.File ack = new java.io.File(dir, "jin_fast_ack");
            String nonce = Long.toString(System.nanoTime());
            byte[] payload = ("u|" + nonce + "|" + pkg + "|" + userId).getBytes("UTF-8");
            java.io.FileOutputStream out = new java.io.FileOutputStream(req);
            out.write(payload);
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 140L;
            byte[] buf = new byte[128];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String s = new String(buf, 0, n, "UTF-8");
                        if (s.startsWith(nonce + "|")) {
                            return s.contains("|ok");
                        }
                    }
                }
                Thread.sleep(4L);
            }
        } catch (Throwable ignored) {
        }
        // 自动模式且 root 守护没在跑时，若 Shizuku 常驻可用也走极速通道
        if (AuthMode.AUTO.equals(mode)) {
            return ShizukuLite.fastUnfreeze(context, pkg, userId);
        }
        return false;
    }

    /**
     * 列表点击前的即停解冻：让 root 守护撤掉 am freeze 并清掉即停记录。
     * 返回值："ok" / "skip"（未处于即停）/ "err"；文件通道不可用时返回 ""。
     */
    public static String requestFastThawInstant(Context context, String pkg, int userId) {
        if (context == null || pkg == null || pkg.isEmpty()) {
            return "skip";
        }
        String mode = AuthMode.get(context);
        if (AuthMode.SHIZUKU.equals(mode) || AuthMode.DHIZUKU.equals(mode)
                || AuthMode.ROOT.equals(mode)) {
            return "";
        }
        return requestDaemonString(context, "i|", "|" + pkg + "|" + userId, 300L);
    }

    /** 清除即停(RootFlash)的系统解冻计数（「忽略且重新测算」）。 */
    public static boolean clearInstantThawStats(Context context, String key) {
        if (context == null || key == null || key.isEmpty()) {
            return false;
        }
        String r = requestDaemonString(context, "c|", "|" + key, 180L);
        return r != null && r.contains("ok");
    }

    /** 向 RootFlash 守护发送短请求并等回执；payloadPrefix 形如 "i|" / "c|"，suffix 为参数部分。 */
    private static String requestDaemonString(Context context, String payloadPrefix,
            String suffix, long timeoutMs) {
        try {
            java.io.File dir = context.getApplicationContext().getFilesDir();
            java.io.File req = new java.io.File(dir, "jin_fast_req");
            java.io.File ack = new java.io.File(dir, "jin_fast_ack");
            String nonce = Long.toString(System.nanoTime());
            byte[] payload = (payloadPrefix + nonce + suffix).getBytes("UTF-8");
            java.io.FileOutputStream out = new java.io.FileOutputStream(req);
            out.write(payload);
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[256];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String s = new String(buf, 0, n, "UTF-8");
                        if (s.startsWith(nonce + "|")) {
                            return s.substring(nonce.length() + 1).trim();
                        }
                    }
                }
                Thread.sleep(4L);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /**
     * 向前台查询当前前台信息（JSON：cur/lastReal/visible）。
     * RootFlash 走 root 守护的文件请求（q|nonce），不需要额外 su；失败返回空串。
     */
    public static String requestForegroundInfo(Context context) {
        if (context == null) {
            return "";
        }
        try {
            String mode = AuthMode.get(context);
            if (AuthMode.SHIZUKU.equals(mode) || AuthMode.DHIZUKU.equals(mode)
                    || AuthMode.ROOT.equals(mode)) {
                return "";
            }
            java.io.File dir = context.getApplicationContext().getFilesDir();
            java.io.File req = new java.io.File(dir, "jin_fast_req");
            java.io.File ack = new java.io.File(dir, "jin_fast_ack");
            String nonce = Long.toString(System.nanoTime());
            byte[] payload = ("q|" + nonce).getBytes("UTF-8");
            java.io.FileOutputStream out = new java.io.FileOutputStream(req);
            out.write(payload);
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 180L;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String s = new String(buf, 0, n, "UTF-8");
                        if (s.startsWith(nonce + "|")) {
                            return s.substring(nonce.length() + 1);
                        }
                    }
                }
                Thread.sleep(4L);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /**
     * Root 直冻能力探测：用 su 对凚自身进程的 cgroup.freeze 写 0（本就未冻结，无状态副作用），
     * 确认 root 真的可写该文件。成功结果永久缓存，失败 30 秒内不重复 spawn su。
     */
    public static boolean rootCgroupFreezeAvailable(Context c) {
        if (sCgroupCap == 1) {
            return true;
        }
        long now = System.currentTimeMillis();
        if (sCgroupCap == 0 && now - sCgroupCapAt < 30000L) {
            return false;
        }
        synchronized (RootFastLite.class) {
            if (sCgroupCap == 1) {
                return true;
            }
            if (sCgroupCap == 0 && System.currentTimeMillis() - sCgroupCapAt < 30000L) {
                return false;
            }
            boolean ok = probeRootCgroupFreeze();
            sCgroupCap = ok ? 1 : 0;
            sCgroupCapAt = System.currentTimeMillis();
            return ok;
        }
    }

    private static boolean probeRootCgroupFreeze() {
        Process p = null;
        try {
            String cmd = "p=$(/system/bin/pidof com.jin.freeze 2>/dev/null); "
                    + "set -- $p; [ $# -gt 0 ] || exit 1; pid=$1; cg=; "
                    + "while IFS=: read -r a b d; do "
                    + "if [ \"$a\" = \"0\" ] && [ -n \"$d\" ]; then cg=$d; break; fi; "
                    + "done < /proc/$pid/cgroup; "
                    + "[ -n \"$cg\" ] || exit 1; "
                    + "f=/sys/fs/cgroup${cg}/cgroup.freeze; [ -f \"$f\" ] || exit 1; "
                    + "v=$(cat \"$f\" 2>/dev/null); [ \"$v\" = \"0\" ] || exit 1; "
                    + "echo 0 > \"$f\" 2>/dev/null || exit 1; echo OK";
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            if (!p.waitFor(900L, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                p.destroy();
                return false;
            }
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), "UTF-8"));
            String line;
            boolean ok = false;
            while ((line = r.readLine()) != null) {
                if ("OK".equals(line.trim())) {
                    ok = true;
                    break;
                }
            }
            r.close();
            return ok;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}