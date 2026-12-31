package com.jin.freeze.core.shizuku;
import com.jin.freeze.core.PrefKeys;
import com.jin.freeze.core.Whitelist;
import com.jin.freeze.core.PlanStore;
import com.jin.freeze.core.FreezeProtect;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.CompanionPairs;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.PrivShell;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.core.lsp.SwipeFreezeTags;

import com.jin.freeze.core.lsp.SwipeFreeze;


import com.jin.freeze.core.relay.RelayConfig;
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
    /** 应用回后台定时冻结：开关与延时（秒）。 */
    public static final String KEY_BG = "sz_bg_enabled";
    public static final String KEY_INSTANT_STOP = "sz_instant_stop_enabled";
    private static final String KEY_KEEP_ICON = com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON;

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
        return ShizukuLitePrefs.enabled(c);
    }

    public static void setEnabled(Context c, boolean on) {
        ShizukuLitePrefs.setEnabled(c, on);
    }

    public static boolean lockEnabled(Context c) {
        return ShizukuLitePrefs.lockEnabled(c);
    }

    public static void setLockEnabled(Context c, boolean on) {
        ShizukuLitePrefs.setLockEnabled(c, on);
    }

    public static int lockDelaySeconds(Context c) {
        return ShizukuLitePrefs.lockDelaySeconds(c);
    }

    public static void setLockDelaySeconds(Context c, int seconds) {
        ShizukuLitePrefs.setLockDelaySeconds(c, seconds);
    }

    /** 应用回后台定时冻结：默认关。 */
    public static boolean bgEnabled(Context c) {
        return ShizukuLitePrefs.bgEnabled(c);
    }

    public static void setBgEnabled(Context c, boolean on) {
        ShizukuLitePrefs.setBgEnabled(c, on);
    }

    /** 退到后台后的延时秒数：0 表示立即，范围 0-300。 */
    public static int bgDelaySeconds(Context c) {
        return ShizukuLitePrefs.bgDelaySeconds(c);
    }

    public static void setBgDelaySeconds(Context c, int seconds) {
        ShizukuLitePrefs.setBgDelaySeconds(c, seconds);
    }

    /** 即停(Shizuku)：只对列表内尚未冻结、命分组与系统应用规则的主用户应用生效。 */
    public static boolean instantStopEnabled(Context c) {
        return ShizukuLitePrefs.instantStopEnabled(c);
    }

    public static void setInstantStopEnabled(Context c, boolean on) {
        ShizukuLitePrefs.setInstantStopEnabled(c, on);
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
        return ShizukuLitePrefs.anySwitchOn(c);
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
                && !ShizukuInstantStop.effectiveEnabled(app)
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
                    lastError = ShizukuLiteDaemon.ensure(appCtx);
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
        Set<String> swipe = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.selectedTags(app));
        Set<String> lock = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.lockSelectedTags(app));
        Set<String> unfreeze = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.lockUnfreezeSelectedTags(app));
        Set<String> bg = SwipeFreezeTags.packagesForTags(app, LspFreezePrefs.bgSelectedTags(app));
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
        boolean lockUnfreeze = LspFreezePrefs.lockUnfreezeEnabled(app);
        int lockUnfreezeDelay = LspFreezePrefs.lockUnfreezeDelaySeconds(app);
        // 用户标记隐藏的实例键：划卡/锁屏不再冻结它们
        Set<String> hidden = HideSupport.hiddenIntentKeys(app);
        boolean instantOn = ShizukuInstantStop.effectiveEnabled(app);
        Set<String> instantTargets = ShizukuInstantStop.targets(app);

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
                    s.syncJump(RelayConfig.relayJumpEnabled(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncRelay(RelayConfig.isEnabled(app),
                            new String[0],
                            FreezeListStore.keys(app).toArray(new String[0]),
                            RelayConfig.relayRefreezeSeconds(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncShortcut(RelayConfig.relayJumpEnabled(app),
                            RelayConfig.relayRefreezeSeconds(app));
                } catch (Throwable ignored) {
                }
                try {
                    s.syncInstantStop(instantOn,
                            instantTargets.toArray(new String[0]));
                } catch (Throwable ignored) {
                }
                lastError = "";
                ShizukuLiteDaemon.stop();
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
        String configError = ShizukuLiteDaemonConfig.write(app, swipe, lock, bg, whitelist, hidden,
                swipeOn, lockOn, bgOn, delay, bgDelay, suspend,
                lockUnfreeze, lockUnfreezeDelay, unfreeze,
                instantOn, instantTargets);
        if (!configError.isEmpty()) {
            lastError = configError;
        }
        boolean relayOn = RelayConfig.isEnabled(app);
        boolean on = swipeOn || lockOn || bgOn || relayOn || instantOn
                || RelayConfig.liteShortcutThawEnabled(app)
                || PlanStore.hasEnabled(app);
        if (!on) {
            // 若此前开着即停（尤其仅即停一个开关），先让守护把已冻住的进程全部 unfreeze 再停，避免遗留冻结进程
            ShizukuLiteBridge.releaseInstant(app);
            ShizukuLiteDaemon.stop();
            return;
        }
        // Shizuku UserService 在部分 ROM（如 Android 17 上 Shizuku 13.6 的 starter NPE）
        // 根本起不来：1.5 秒还没连上就直接拉 app_process 守护，不用干等 binder 回调。
        boolean bindTimedOut = bindAt == 0
                || android.os.SystemClock.elapsedRealtime() - bindAt > 1500L;
        if (bindTimedOut) {
            lastError = ShizukuLiteDaemon.ensure(app);
        }
    }

    // ---------------- app_process 守护（UserService 起不来时的载体） ----------------

    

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
        return ShizukuLiteBridge.fastUnfreeze(context, pkg, userId);
    }

    /**
     * 列表点击前的即停解冻：UserService 直连 binder；不可用时走守护文件通道。
     * 返回值："ok" / "skip"（未处于即停）/ "err" / ""（通道不可用）。
     */
    public static String fastThawInstant(Context context, String pkg, int userId) {
        if (pkg == null || pkg.isEmpty()) {
            return "skip";
        }
        IJinLite s = service;
        if (s != null) {
            try {
                String r = s.thawInstant(pkg, userId);
                return r == null ? "" : r;
            } catch (Throwable t) {
                lastError = String.valueOf(t);
                service = null;
                binding = false;
            }
        }
        return ShizukuLiteBridge.thawInstant(context, pkg, userId);
    }

    /** 清除即停(Shizuku)的系统解冻计数；优先 binder，失败走守护请求通道。 */
    public static boolean clearInstantThawStats(Context context, String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        IJinLite s = service;
        if (s != null) {
            try {
                s.clearInstantThawStats(key);
                return true;
            } catch (Throwable t) {
                lastError = String.valueOf(t);
                service = null;
                binding = false;
            }
        }
        return ShizukuLiteBridge.clearInstantStats(context, key);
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
        return ShizukuLiteBridge.foregroundInfo(context);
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
        return ShizukuLiteStatus.fallback(appCtx, lastError, bindAt);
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