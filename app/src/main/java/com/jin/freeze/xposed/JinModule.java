package com.jin.freeze.xposed;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.lang.reflect.Method;

/**
 * libxposed 新 API 入口（由 META-INF/xposed/java_init.list 声明）。
 * 只在 LSPosed 激活且凚 被勾选作用域时被加载；未激活时这段代码不会被任何人引用。
 */
public final class JinModule extends XposedModule {

    @Override
    public void onSystemServerStarting(XposedModuleInterface.SystemServerStartingParam param) {
        Kit kit = new Kit(this);
        try {
            SwipeFreezeHook.install(param.getClassLoader(), kit);
            LockFreezeHook.install(param.getClassLoader(), kit);
            BackgroundFreezeHook.install(param.getClassLoader(), kit);
            // 计划任务（定时冻结/定时解冻）：system_server 侧系统闹钟调度
            ScheduleHook.install(param.getClassLoader(), kit);
            // 列表应用更新重新压制：应用覆盖更新后直接在 system_server 补压
            RefreezeUpdateHook.install(param.getClassLoader(), kit);
            DoLHook.install(param.getClassLoader(), kit);
            WakeupThawHook.install(param.getClassLoader(), kit);
            // 在桌面显示：hook 桌面查询，把冻结中的列表应用从结果里滤掉（开关在配置里）
            LauncherHideHook.install(param.getClassLoader(), kit);
            // PMS 查询层同口径过滤（冻结管家 QueryPatch 同款手法）：
            // MIUI 桌面的工作区恢复 / 补图标不走 LauncherAppsService，直接查 PMS
            QueryShield.install(param.getClassLoader(), kit);
            // 只记日志的冻结探测（不改行为），排查 HyperOS 解冻来源
            FreezeProbe.install(param.getClassLoader(), kit);
        } catch (Throwable t) {
            kit.fail++;
            kit.errors.append("install:").append(t).append(';');
            android.util.Log.e("JinSwipeFreeze", "install 失败", t);
        }
        // 落盘 hook 安装结果：App 诊断包和「方式不可用」提示据此判断是路径问题还是模块没装上
        writeHookStatus(kit);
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

    private static void writeHookStatus(Kit kit) {
        try {
            String boot = readSmall("/proc/sys/kernel/random/boot_id").trim();
            String detail = kit.errors.length() > 1500
                    ? kit.errors.substring(0, 1500) : kit.errors.toString();
            String line = "boot=" + boot
                    + "|time=" + System.currentTimeMillis()
                    + "|ok=" + kit.ok
                    + "|fail=" + kit.fail
                    + "|detail=" + detail.replace('|', ' ').replace('\n', ' ') + "\n";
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

        Kit(XposedModule module) {
            this.module = module;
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
            try {
                module.log(android.util.Log.INFO, "JinSwipeFreeze", message);
            } catch (Throwable ignored) {
                android.util.Log.w("JinSwipeFreeze", message);
            }
        }
    }
}
