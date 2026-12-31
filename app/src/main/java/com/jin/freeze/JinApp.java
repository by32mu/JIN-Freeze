package com.jin.freeze;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.relay.RelayConfig;
import com.jin.freeze.core.shizuku.ShizukuProcessInit;
import com.jin.freeze.core.ShortcutSync;
import com.jin.freeze.ui.LiquidClock;
import com.jin.freeze.ui.ThemeMode;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 应用入口：启动时补发动态快捷方式（静态已声明时不重复）。 */
public class JinApp extends Application {

    /**
     * 进程内共用的后台线程：原来每个 Activity 各建一个单线程池，且线程非守护、
     * 永不回收，反复打开面板会累积线程。这里改成进程级单线程守护线程，
     * 语义仍是串行执行，只是不再随 Activity 重复创建。
     */
    public static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-io");
        t.setDaemon(true);
        return t;
    });

    /**
     * 点开应用专用的后台线程：列表刷新、图标加载都排在 IO 的串行队列里，
     * 点击后再排到它们后面会白等几百毫秒，所以解冻 + 拉起走这条独立队列。
     */
    public static final ExecutorService OPEN = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-open");
        t.setDaemon(true);
        return t;
    });

    /** 底部一键冻结/解冻专用：不排在列表刷新、图标加载、快照扫描后面。 */
    public static final ExecutorService BATCH = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-batch");
        t.setDaemon(true);
        return t;
    });

    /** 应用更新后的已压制快照同步：独立于列表/冻结队列，避免每次 reload 都堵住按钮。 */
    public static final ExecutorService SNAPSHOT = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-snapshot");
        t.setDaemon(true);
        return t;
    });

    /** 进程启动后的维护性后台任务（快捷方式迁移、旧暂停修复、应用更新注册等）。 */
    public static final ExecutorService INIT = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-init");
        t.setDaemon(true);
        return t;
    });

    /** 系统启动预览缓存清理：单独队列，不占用底部冻结或列表刷新线程。 */
    public static final ExecutorService PREVIEW = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-preview");
        t.setDaemon(true);
        return t;
    });

    /** 名单/开关下发配置到 hook/守护的同步：写文件/root 命令可能较慢，不阻塞列表刷新与底部按钮。 */
    public static final ExecutorService SYNC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-sync");
        t.setDaemon(true);
        return t;
    });

    /**
     * vivo / iQOO 兼容：只把桌面解析到的入口 alias 切到 LaunchActivity（独立 entry 任务，
     * 与用户此前确认 vivo 正常的 2.30.4 入口结构一致）。其他品牌保持 MainLauncher
     * 直启 FreezeListActivity，避免 HyperOS/kpad 冷启动白卡。两个 Activity 自身都能被
     * 内部正常调用；这里不涉及任何欢迎动画或面板动画参数。
     */
    void applyVivoLauncherAlias() {
        try {
            final boolean vivo = com.jin.freeze.ui.FreezeListActivity.isVivoOriginOs();
            PackageManager pm = getPackageManager();
            ComponentName main = new ComponentName(this, "com.jin.freeze.ui.MainLauncher");
            ComponentName vivoAlias = new ComponentName(this, "com.jin.freeze.ui.VivoLauncher");
            boolean mainOn = isLauncherAliasOn(pm, main, true);
            boolean vivoOn = isLauncherAliasOn(pm, vivoAlias, false);
            if (vivo) {
                // 先启用新入口再停用旧入口，尽量避免桌面图标短暂消失。
                if (!vivoOn) {
                    pm.setComponentEnabledSetting(vivoAlias,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                            PackageManager.DONT_KILL_APP);
                }
                if (mainOn) {
                    pm.setComponentEnabledSetting(main,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP);
                }
            } else {
                if (!mainOn) {
                    pm.setComponentEnabledSetting(main,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                            PackageManager.DONT_KILL_APP);
                }
                if (vivoOn) {
                    pm.setComponentEnabledSetting(vivoAlias,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isLauncherAliasOn(PackageManager pm, ComponentName name, boolean defaultOn) {
        int state = pm.getComponentEnabledSetting(name);
        if (state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            return true;
        }
        if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED) {
            return false;
        }
        // COMPONENT_ENABLED_STATE_DEFAULT：按清单里的 enabled 默认值（升级后重置时会回到这里）。
        return defaultOn;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // V27.1-1：全新安装和升级用户首次启动都自动选中羊年
        com.jin.freeze.ui.Skin.migrateGoatForV2711Upgrade(this);
        applyVivoLauncherAlias();
        // 「主题模式」先于任何界面创建下发，避免冷启动先按系统深浅画一帧再跳色
        ThemeMode.apply(this);
        com.jin.freeze.core.LangManager.init(this);
        LiquidClock.init(this);
        AuthMode.init(this);
        PrivShell.init(this);
        installCrashRecorder();
        // 免解中继可能作为进程首个入口被系统拉起：先让 ShizukuGate 拿到 Context，
        // 否则 authorized() 会因 appCtx==null 误判未授权，Shizuku 通道直接退化。
        ShizukuProcessInit.prepare(this);
        // Shizuku 模式必须同步把 Binder 注册好，快捷方式解冻要靠它；
        // root / Dhizuku 模式不在快捷方式热路径上，丢后台做，避免冷启动白白多等 30~50ms。
        String authPref = AuthMode.get();
        final boolean shizukuHot = ShizukuProcessInit.isHotChannel(authPref);
        if (shizukuHot) {
            // 与第三方 Shizuku 兼容管理器（如 Stellar）对齐：主动向本应用的 ShizukuProvider
            // 请求一次 Binder，确保服务端下发的 Binder 已在进程内完成注册。
            ShizukuProcessInit.requestBinder(this);
        }
        // 以下是 UI / 定时任务 / 快捷方式维护类初始化，QuickLaunchActivity 热路径用不到；
        // 全部并进一次后台初始化，把冷启动点快捷方式的 Application.onCreate 压到最短。
        INIT.execute(() -> {
            if (!shizukuHot) {
                ShizukuProcessInit.requestBinder(this);
            }
            try {
                RelayConfig.sync(this);
            } catch (Throwable ignored) {
            }
            try {
                // 更新后重新压制：仅开关开启时注册动态广播并按需恢复周期 Job
                com.jin.freeze.core.PackageUpdateReceiver.init(this);
            } catch (Throwable ignored) {
            }
            try {
                ShortcutSync.publish(this);
            } catch (Throwable ignored) {
            }
            // 旧版自身快捷方式记的是「显式指向落地壳」的 Intent，桌面会按应用打开动画播一遍。
            // 这里在后台把它们就地换成隐式 Intent（位置、图标、名字都不动），用户不用重建图标。
            try {
                com.jin.freeze.core.SelfShortcutStore.migratePinned(this);
            } catch (Throwable ignored) {
                // 迁移失败不影响启动，图标还能用，只是仍旧带打开动画
            }
            try {
                // 应用 / 页面快捷方式同样清理旧版显式 Intent（桌面录音里对应“点图标还播放大动画”）
                com.jin.freeze.ui.ShortcutPin.migrateLegacyPinned(this);
            } catch (Throwable ignored) {
            }
            // 「去 debug 痕迹」也包括设备侧：旧调试版曾往偏好写 zz_dbg_*，当前代码已不再写，
            // 升级后一次性清掉这些键（仅清明确登记过的调试键，不动用户数据）
            purgeLegacyDebugPrefs();
            // 旧版 root 通道的暂停记录 suspender 写成 "root"，系统暂停弹窗点确定会让系统界面崩溃：
            // 升级后一次性按 shell 身份重建（只跑一次，没有暂停记录或不是 root 时直接跳过）
            try {
                com.jin.freeze.core.SuspendSupport.repairLegacyRootSuspender(this);
            } catch (Throwable ignored) {
            }
        });
        // MIUIOP(10017) 是 MIUI 的「桌面快捷方式」：只在小米设备且尚未允许时补授。
        // 不再让非小米设备、已授权设备以及每次快捷方式冷启动都白跑一次 su。
        boolean miuiShortcutNeedsGrant = "xiaomi".equalsIgnoreCase(android.os.Build.MANUFACTURER)
                && !miuiShortcutAllowed();
        if (miuiShortcutNeedsGrant) {
            INIT.execute(() -> PrivShell.exec("appops set " + getPackageName()
                    + " 10017 allow", 8));
        }
        // 隐私模式：照冰箱做法，锁的生命周期挂在 BaseActivity 的 onResume/onPause（见 AppLock）
    }

    /** 未捕获异常留证：写 files/crash_last.txt，供诊断包 crash_anr.txt 读取；不改变原有崩溃流程。 */
    private static volatile boolean crashRecording;

    private void installCrashRecorder() {
        try {
            final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((thread, err) -> {
                try {
                    recordCrash(thread, err);
                } catch (Throwable ignored) {
                }
                if (prev != null) {
                    prev.uncaughtException(thread, err);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void recordCrash(Thread thread, Throwable err) {
        if (crashRecording || err == null) {
            return;
        }
        crashRecording = true;
        try {
            String ver = "?";
            try {
                PackageManager pm = getPackageManager();
                android.content.pm.PackageInfo pi = pm.getPackageInfo(getPackageName(), 0);
                ver = pi.versionName + "(" + pi.versionCode + ")";
            } catch (Throwable ignored) {
            }
            StringBuilder sb = new StringBuilder();
            sb.append("==== ").append(new java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date()))
                    .append(" | 凚 ").append(ver)
                    .append(" | 通道 ").append(AuthMode.get())
                    .append(" | 线程 ").append(thread == null ? "?" : thread.getName())
                    .append(" ====\n");
            java.io.StringWriter sw = new java.io.StringWriter();
            err.printStackTrace(new java.io.PrintWriter(sw));
            String trace = sw.toString();
            if (trace.length() > 6000) {
                trace = trace.substring(0, 6000) + "\n…（截断）";
            }
            sb.append(trace).append('\n');
            byte[] data = sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            java.io.File f = new java.io.File(getFilesDir(), "crash_last.txt");
            try {
                if (f.exists() && f.length() + data.length > 32768L) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            } catch (Throwable ignored) {
            }
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(f, true)) {
                out.write(data);
            }
        } catch (Throwable ignored) {
        } finally {
            crashRecording = false;
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // 跟随系统时系统语言切换会派发到这里：只更新一次内存状态，不轮询、不常驻监听
        com.jin.freeze.core.LangManager.onConfigurationChanged(newConfig);
    }

    /** 历史调试版留在 freeze_list 偏好里的键；只清这些，避免误删用户数据。 */
    private static final String[] LEGACY_DEBUG_KEYS = {
            "zz_dbg_hook", "zz_dbg_panel", "zz_dbg_post", "zz_dbg_post_txt", "zz_dbg_shown"
    };

    private void purgeLegacyDebugPrefs() {
        try {
            android.content.SharedPreferences sp =
                    getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE);
            android.content.SharedPreferences.Editor ed = null;
            for (String key : LEGACY_DEBUG_KEYS) {
                if (!sp.contains(key)) {
                    continue;
                }
                if (ed == null) {
                    ed = sp.edit();
                }
                ed.remove(key);
            }
            if (ed != null) {
                ed.apply();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 直接读 AppOps 当前状态，避免为了确认权限再启动一次特权进程。 */
    private boolean miuiShortcutAllowed() {
        try {
            android.app.AppOpsManager am = (android.app.AppOpsManager)
                    getSystemService(APP_OPS_SERVICE);
            if (am == null) {
                return false;
            }
            java.lang.reflect.Method m = android.app.AppOpsManager.class.getMethod(
                    "checkOpNoThrow", int.class, int.class, String.class);
            int mode = (int) m.invoke(am, 10017,
                    android.os.Process.myUid(), getPackageName());
            return mode == android.app.AppOpsManager.MODE_ALLOWED;
        } catch (Throwable ignored) {
            // 读不到时保留原来的补授逻辑；实际添加快捷方式前还会再次检查。
            return false;
        }
    }
}