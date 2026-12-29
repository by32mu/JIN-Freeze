package com.jin.freeze.xposed;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;

/**
 * libxposed 新 API 入口（由 META-INF/xposed/java_init.list 声明）。
 * 只在 LSPosed 激活且凚 被勾选作用域时被加载；未激活时这段代码不会被任何人引用。
 */
public final class JinModule extends XposedModule {

    /** 每个功能模块的注入结果：key~名称~成功Hook数~失败Hook数~备注，; 分隔。 */
    private static final java.util.List<String> FEATURES = new java.util.ArrayList<>();
    private static final Object STATUS_LOCK = new Object();
    private static Kit lastKit;
    private static boolean installDone;

    @Override
    public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        Kit kit = new Kit(this);
        lastKit = kit;
        installDone = false;
        synchronized (STATUS_LOCK) {
            FEATURES.clear();
        }
        final ClassLoader cl = param.getClassLoader();
        try {
            runFeature(kit, "swipe", "划卡压制", () -> SwipeFreezeHook.install(cl, kit));
            runFeature(kit, "lock", "锁屏压制", () -> LockFreezeHook.install(cl, kit));
            runFeature(kit, "bg", "后台定时压制", () -> BackgroundFreezeHook.install(cl, kit));
            // 计划任务（定时冻结/定时解冻）：system_server 侧系统闹钟调度
            runFeature(kit, "schedule", "定时任务", () -> ScheduleHook.install(cl, kit));
            // 列表应用更新重新压制：应用覆盖更新后直接在 system_server 补压
            runFeature(kit, "refreeze", "更新重新压制", () -> RefreezeUpdateHook.install(cl, kit));
            runFeature(kit, "dol", "无感跳转（DoL）", () -> DoLHook.install(cl, kit));
            runFeature(kit, "wakeup", "跳转唤醒", () -> WakeupThawHook.install(cl, kit));
            // 在桌面显示：hook 桌面查询，把冻结中的列表应用从结果里滤掉（开关在配置里）
            runFeature(kit, "launcher", "桌面入口过滤", () -> LauncherHideHook.install(cl, kit));
            // 禁止系统唤起冻结通知：冻结期间拦截名单内应用的通知与系统推送代发
            runFeature(kit, "notify", "冻结通知拦截", () -> NotifyBlockHook.install(cl, kit));
            // PMS 查询层同口径过滤（冻结管家 QueryPatch 同款手法）：
            // MIUI 桌面的工作区恢复 / 补图标不走 LauncherAppsService，直接查 PMS
            runFeature(kit, "query", "入口补全（QueryShield）", () -> QueryShield.install(cl, kit));
                    } catch (Throwable t) {
            kit.fail++;
            kit.errors.append("install:").append(t).append(';');
            android.util.Log.e("JinSwipeFreeze", "install 失败", t);
        }
        // 落盘 hook 安装结果：App 诊断包和「方式不可用」提示据此判断是路径问题还是模块没装上
        synchronized (STATUS_LOCK) {
            installDone = true;
            writeHookStatus(kit);
        }
        // 开机显式预热一次配置：不依赖「先打开凚做过动作」，hook 装好就按磁盘名单生效
        try {
            JinHookConfig.snapshot();
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "配置预热失败 " + t);
        }
        // 看门狗线程每 30 秒无条件重解析一次，避免只靠 mtime + 长度吃旧快照
        try {
            ProcessFreezer.startConfigWatch();
        } catch (Throwable t) {
            android.util.Log.w("JinSwipeFreeze", "配置复核启动失败 " + t);
        }
        // 上次开机的冻结结果不能带进本次判定（文件里没有 boot id，留着会误判方式不可用）
        resetTombResult();
        scheduleCapabilityReport();
    }

    /** 清掉上次开机的即停结果，保证 App 判定只看本次开机的真实尝试。 */
    private static void resetTombResult() {
        try {
            java.io.File file = new java.io.File("/data/system/jin_tomb_result");
            if (file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 开机自检：分批跑几次，等系统里出现普通应用进程后再采样 cgroup 可写性。
     * 结果写 /data/system/jin_tomb_cap，供 App 计算「本机推荐方式」与弹窗禁选。
     */
    private static void scheduleCapabilityReport() {
        Thread thread = new Thread(() -> {
            long[] waits = {5000L, 15000L, 30000L, 60000L};
            for (long wait : waits) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ignored) {
                    return;
                }
                try {
                    ProcessFreezer.writeCapabilityReport();
                } catch (Throwable ignored) {
                }
            }
        }, "jin-tomb-cap");
        thread.setDaemon(true);
        thread.start();
    }

    /** 包一层安装过程：记录该功能模块新增的成功/失败 Hook 数与最后一条日志。 */
    private static void runFeature(Kit kit, String key, String name, Runnable body) {
        int ok0 = kit.ok;
        int fail0 = kit.fail;
        kit.beginCapture();
        Throwable err = null;
        try {
            body.run();
        } catch (Throwable t) {
            err = t;
            kit.fail++;
        }
        int dok = kit.ok - ok0;
        int dfail = kit.fail - fail0;
        String note = kit.endCapture();
        if (err != null) {
            note = "异常: " + err;
        }
        if ("refreeze".equals(key) && RefreezeUpdateHook.isRegistered()) {
            dok = Math.max(dok, 1);
            note = "接收器注册成功";
        }
        if (dok == 0 && dfail == 0 && isAsyncFeature(key)) {
            // 这些模块不 hook 方法，而是等 AMS 就绪后注册广播 / 任务栈监听，成功时回调 markFeatureReady
            note = "等待 AMS 就绪后注册";
        }
        if ("probe".equals(key) && dok == 0 && dfail == 0) {
            // ColorOS 等非小米系统没有 GreezeManagerService；若连 AOSP 解冻入口也挂不到，
            // 说明当前系统没有可探测的入口，不算失败
            note = "不适用：当前系统没有可挂的解冻入口";
        }
        String item = key + "~" + name + "~" + dok + "~" + dfail + "~" + cleanNote(note);
        synchronized (STATUS_LOCK) {
            FEATURES.add(item);
        }
    }

    private static boolean isAsyncFeature(String key) {
        return "lock".equals(key) || "bg".equals(key)
                || "schedule".equals(key) || "refreeze".equals(key);
    }

    /** 异步注册型功能（锁屏/后台定时/定时任务/更新重压制）注册成功时补记并重写状态文件。 */
    static void markFeatureReady(String key, String note) {
        synchronized (STATUS_LOCK) {
            if (FEATURES.isEmpty()) {
                return;
            }
            boolean changed = false;
            for (int i = 0; i < FEATURES.size(); i++) {
                String[] p = FEATURES.get(i).split("~", 5);
                if (p.length >= 4 && key.equals(p[0])) {
                    FEATURES.set(i, p[0] + "~" + p[1] + "~1~" + p[3] + "~" + cleanNote(note));
                    changed = true;
                    break;
                }
            }
            if (changed && installDone && lastKit != null) {
                writeHookStatus(lastKit);
            }
        }
    }

    private static String cleanNote(String s) {
        if (s == null) {
            return "";
        }
        String out = s.replace('|', '/').replace(';', '，')
                .replace('~', ' ').replace('\n', ' ').replace('\r', ' ').trim();
        return out.length() > 80 ? out.substring(0, 80) : out;
    }

    private static void writeHookStatus(Kit kit) {
        try {
            String boot = readSmall("/proc/sys/kernel/random/boot_id").trim();
            String detail = kit.errors.length() > 1500
                    ? kit.errors.substring(0, 1500) : kit.errors.toString();
            StringBuilder feats = new StringBuilder();
            for (String f : FEATURES) {
                if (feats.length() > 0) {
                    feats.append(';');
                }
                feats.append(f);
            }
            String line = "boot=" + boot
                    + "|time=" + System.currentTimeMillis()
                    + "|ok=" + kit.ok
                    + "|fail=" + kit.fail
                    + "|detail=" + detail.replace('|', ' ').replace('\n', ' ')
                    + "|features=" + feats + "\n";
            java.io.File file = new java.io.File("/data/system/jin_hook_status");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(file, false)) {
                out.write(line.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static String readSmall(String path) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(path)) {
            byte[] buf = new byte[256];
            int n = in.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 把 libxposed 的 Chain 适配成 HookKit 的回调。 */
    private static final class Kit implements HookKit {

        private final XposedModule module;
        private int ok;
        private int fail;
        private final StringBuilder errors = new StringBuilder();
        private String capturedLog;

        Kit(XposedModule module) {
            this.module = module;
        }

        void beginCapture() {
            capturedLog = null;
        }

        String endCapture() {
            return capturedLog == null ? "" : capturedLog;
        }

        @Override
        public boolean hook(Method method, Around around) {
            try {
                method.setAccessible(true);
                module.hook(method).intercept(chain -> around.invoke(
                        chain.getThisObject(),
                        chain.getArgs().toArray(),
                        new Proceed() {
                            @Override
                            public Object run() throws Throwable {
                                return chain.proceed();
                            }

                            @Override
                            public Object run(Object[] args) throws Throwable {
                                return chain.proceed(args);
                            }
                        }));
                ok++;
                return true;
            } catch (Throwable t) {
                fail++;
                if (errors.length() < 1200) {
                    errors.append(method == null ? "?" : method.getName())
                            .append(':').append(t).append(';');
                }
                log("hook 失败 " + method + ": " + t);
                return false;
            }
        }

        @Override
        public void log(String message) {
            capturedLog = message;
            try {
                module.log(android.util.Log.INFO, "JinSwipeFreeze", message);
            } catch (Throwable ignored) {
                android.util.Log.w("JinSwipeFreeze", message);
            }
        }
    }
}
