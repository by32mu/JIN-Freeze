package com.jin.freeze;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.PrivacyGate;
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

    @Override
    public void onCreate() {
        super.onCreate();
        // 「主题模式」先于任何界面创建下发，避免冷启动先按系统深浅画一帧再跳色
        ThemeMode.apply(this);
        LiquidClock.init(this);
        AuthMode.init(this);
        PrivShell.init(this);
        ShortcutSync.publish(this);
        // 旧版自身快捷方式记的是「显式指向落地壳」的 Intent，桌面会按应用打开动画播一遍。
        // 这里在后台把它们就地换成隐式 Intent（位置、图标、名字都不动），用户不用重建图标。
        IO.execute(() -> {
            try {
                com.jin.freeze.core.SelfShortcutStore.migratePinned(this);
            } catch (Throwable ignored) {
                // 迁移失败不影响启动，图标还能用，只是仍旧带打开动画
            }
        });
        // 「去 debug 痕迹」也包括设备侧：旧调试版曾往偏好写 zz_dbg_*，当前代码已不再写，
        // 升级后一次性清掉这些键（仅清明确登记过的调试键，不动用户数据）
        purgeLegacyDebugPrefs();
        // 旧版 root 通道的暂停记录 suspender 写成 "root"，系统暂停弹窗点确定会让系统界面崩溃：
        // 升级后一次性按 shell 身份重建（只跑一次，没有暂停记录或不是 root 时直接跳过）
        IO.execute(() -> com.jin.freeze.core.SuspendSupport.repairLegacyRootSuspender(this));
        // MIUIOP(10017) 是 MIUI 的「桌面快捷方式」：只在小米设备且尚未允许时补授。
        // 不再让非小米设备、已授权设备以及每次快捷方式冷启动都白跑一次 su。
        if ("xiaomi".equalsIgnoreCase(android.os.Build.MANUFACTURER)
                && !miuiShortcutAllowed()) {
            IO.execute(() -> PrivShell.exec("appops set " + getPackageName()
                    + " 10017 allow", 8));
        }
        watchPrivacyForeground();
    }

    /**
     * 隐私模式的第二层：凚已经在后台、超时后从最近任务切回来时补一次验证。
     *
     * <p>只认「进程从后台回到前台」这一刻（started 计数 0 → 1），页面之间来回跳不打扰。
     * {@link com.jin.freeze.ui.LaunchActivity} 自己会验证、{@link com.jin.freeze.ui.PrivacyCoverActivity}
     * 就是验证页本身，两者都跳过，避免一次进门弹两个验证框。
     */
    private void watchPrivacyForeground() {
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            private int started;

            @Override
            public void onActivityStarted(Activity a) {
                // 隐私模式只守「能看到冻结列表的页面」：FreezeListActivity 及其三个变体
                // （全屏 / 全屏隐藏后台 / 半屏 / 半屏隐藏后台）都是它的子类。
                // 快捷方式、静默启动、正在运行 / 耗电审计这类子页一律不拦 ——
                // 它们不露列表，或者本来就是在已经验证过的列表之上打开的。
                if (started == 0
                        && a instanceof com.jin.freeze.ui.FreezeListActivity
                        && !PrivacyGate.justVerified(JinApp.this)
                        && PrivacyGate.needVerify(JinApp.this)) {
                    try {
                        a.startActivity(new Intent(a, com.jin.freeze.ui.PrivacyCoverActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Throwable ignored) {
                        // 起不来就算了：宁可少拦一次，也不能让用户卡在黑屏
                    }
                }
                started++;
            }

            @Override
            public void onActivityStopped(Activity a) {
                started--;
                if (started < 0) {
                    started = 0;
                }
            }

            @Override
            public void onActivityCreated(Activity a, Bundle b) {
            }

            @Override
            public void onActivityResumed(Activity a) {
            }

            @Override
            public void onActivityPaused(Activity a) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle b) {
            }

            @Override
            public void onActivityDestroyed(Activity a) {
            }
        });
    }

    /** 历史调试版留在 freeze_list 偏好里的键；只清这些，避免误删用户数据。 */
    private static final String[] LEGACY_DEBUG_KEYS = {
            "zz_dbg_hook", "zz_dbg_panel", "zz_dbg_post", "zz_dbg_post_txt", "zz_dbg_shown"
    };

    private void purgeLegacyDebugPrefs() {
        try {
            android.content.SharedPreferences sp =
                    getSharedPreferences("freeze_list", MODE_PRIVATE);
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
