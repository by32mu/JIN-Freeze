package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.runtime.ProcessFreezer;

import static com.jin.freeze.xposed.runtime.ProcessFreezer.MODE_API;
import static com.jin.freeze.xposed.runtime.ProcessFreezer.MODE_KILL;
import static com.jin.freeze.xposed.runtime.ProcessFreezer.MODE_V1;
import static com.jin.freeze.xposed.runtime.ProcessFreezer.MODE_V2;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedList;
import java.util.List;

/**
 * 即停Lite 的底层冻结实现：cgroup v2/v1、SIGSTOP 与 Process.setProcessFrozen 反射。
 * 方法从 ProcessFreezer 原样迁出，不改变时序、回退与判定逻辑。
 */
public final class ProcessFreezerCgroup {

    private static final int SIGSTOP = 19;
    private static final int SIGCONT = 18;

    private static volatile Boolean apiMethod;

    /** cgroup v1 的两组目录：FROZEN 组用于冻结，THAWED 组用于解冻。 */
    public static volatile String v1FrozenDir;
    public static volatile String v1ThawedDir;
    private static volatile boolean v1Scanned;

    private ProcessFreezerCgroup() {
    }

    /** v2 / v1 / kill 在内核栈里的冻结指纹。只认冻结器自身的栈帧，
     * 不用 get_signal / do_notify_resume（普通信号处理也会出现，会误判成已冻结）。 */
    private static final String[] STACK_V2 = {"do_freezer_trap", "freezable_schedule"};
    private static final String[] STACK_V1 = {"__refrigerator"};
    private static final String[] STACK_KILL = {"do_signal_stop"};

    /**
     * 是否真被冻住：v2 优先读 cgroup.freeze 权威真值（与内核符号名无关），
     * 读不到再读 /proc/&lt;pid&gt;/stack 匹配冻结指纹；其它方式读栈，栈读不到再降级。
     * 判定为「没冻住」时交给看门狗补冻。
     */
    public static boolean isPidFrozen(int pid, String mode) {
        // v2 以 cgroup.freeze 为权威真值：与内核符号名无关，避免部分内核
        // 栈指纹不一致时把已冻住的进程判成未冻，被看门狗反复补冻。
        if (MODE_V2.equals(mode)) {
            Boolean flag = readFreezeFlag(pid);
            if (flag != null) {
                return flag;
            }
        }
        String stack = readText(new File("/proc/" + pid + "/stack"));
        if (!stack.isEmpty()) {
            if (MODE_V2.equals(mode)) {
                return containsAny(stack, STACK_V2);
            }
            if (MODE_API.equals(mode)) {
                // setProcessFrozen 在 GKI 上最终走 cgroup v2，老内核可能走 v1
                return containsAny(stack, STACK_V2) || containsAny(stack, STACK_V1);
            }
            if (MODE_V1.equals(mode)) {
                return containsAny(stack, STACK_V1);
            }
            if (MODE_KILL.equals(mode)) {
                return containsAny(stack, STACK_KILL);
            }
            return false;
        }
        return isPidFrozenByState(pid, mode);
    }

    private static boolean containsAny(String text, String[] keys) {
        for (String key : keys) {
            if (text.contains(key)) {
                return true;
            }
        }
        return false;
    }

    /** v2 权威真值：cgroup.freeze=1 已冻结、0 未冻结，读不到返回 null。 */
    private static Boolean readFreezeFlag(int pid) {
        String relative = cgroupRelativePath(pid);
        if (relative == null || relative.isEmpty()) {
            return null;
        }
        String path = "/sys/fs/cgroup"
                + (relative.startsWith("/") ? relative : "/" + relative)
                + "/cgroup.freeze";
        String value = readText(new File(path)).trim();
        if ("1".equals(value)) {
            return true;
        }
        if ("0".equals(value)) {
            return false;
        }
        return null;
    }

    /** 栈读不到时的降级判定：v2 回读 cgroup.freeze，kill 看进程状态。 */
    private static boolean isPidFrozenByState(int pid, String mode) {
        if (MODE_V2.equals(mode)) {
            return Boolean.TRUE.equals(readFreezeFlag(pid));
        }
        if (MODE_KILL.equals(mode)) {
            String st = readText(new File("/proc/" + pid + "/status"));
            return st.contains("State:	T");
        }
        // v1 / api 没有可靠的回读手段：维持旧行为，交给补冻逻辑（幂等）
        return true;
    }

    /** 失败细分：路径不存在 / 写入被拒 / v1 无挂载或无组 / 信号失败 / 系统接口不可用。 */    public static String failureCode(String mode, List<Integer> pids) {
        switch (mode) {
            case MODE_V2:
                for (int pid : pids) {
                    String relative = cgroupRelativePath(pid);
                    if (relative == null || relative.isEmpty()) {
                        continue;
                    }
                    File file = new File("/sys/fs/cgroup"
                            + (relative.startsWith("/") ? relative : "/" + relative),
                            "cgroup.freeze");
                    if (file.exists()) {
                        return "write_denied";
                    }
                }
                return "no_path";
            case MODE_V1:
                if (freezerMount() == null) {
                    return "v1_no_mount";
                }
                scanV1();
                return v1FrozenDir == null ? "v1_no_group" : "write_denied";
            case MODE_KILL:
                return "signal_failed";
            case MODE_API:
                return apiMethodAvailable() ? "write_denied" : "api_unavailable";
            default:
                return "write_denied";
        }
    }

    public static boolean apiMethodAvailable() {
        Boolean cached = apiMethod;
        if (cached != null) {
            return cached;
        }
        boolean found = false;
        try {
            found = findFrozenMethod(Class.forName("android.os.Process")) != null;
        } catch (Throwable ignored) {
        }
        apiMethod = found;
        return found;
    }

    public static boolean freezePid(String pkg, int userId, int pid, int uid, String mode) {
        boolean ok;
        switch (mode) {
            case MODE_V2:
                ok = writeFreeze(uid, pid, true);
                break;
            case MODE_V1:
                ok = moveV1(pid, true);
                break;
            case MODE_KILL:
                ok = signal(pid, SIGSTOP);
                break;
            case MODE_API:
                return apiFreeze(pid, uid, true);
            default:
                return false;
        }
        if (ok) {
            // 同步冻结 binder，避免 system_server 调冻结进程时被卡住。
            // 拿不到系统接口也只记录，绝不能定时解冻：否则音乐这类后台服务会在
            // 两分钟后自行恢复播放（即停等于失效）。
            apiFreeze(pid, uid, true);
        }
        return ok;
    }

    public static boolean thawPid(int pid, int uid) {
        // 四种方式都试一遍：不知道这条进程当初用哪种方式冻的，解冻操作本身幂等
        boolean ok = false;
        try {
            ok |= writeFreeze(uid, pid, false);
        } catch (Throwable ignored) {
        }
        try {
            ok |= moveV1(pid, false);
        } catch (Throwable ignored) {
        }
        try {
            ok |= signal(pid, SIGCONT);
        } catch (Throwable ignored) {
        }
        try {
            ok |= apiFreeze(pid, uid, false);
        } catch (Throwable ignored) {
        }
        return ok;
    }

    // ---------------- v2 ----------------

    /**
     * 用 /proc/&lt;pid&gt;/cgroup 里的真实层级定位 cgroup.freeze：
     * HyperOS 是 /sys/fs/cgroup/apps/uid_x/pid_y，AOSP 老布局是 /sys/fs/cgroup/uid_x/pid_y，
     * 不能写死路径。
     */
    private static boolean writeFreeze(int uid, int pid, boolean freeze) {
        String relative = cgroupRelativePath(pid);
        if (relative == null || relative.isEmpty()) {
            return false;
        }
        File dir = new File("/sys/fs/cgroup" + (relative.startsWith("/") ? relative : "/" + relative));
        File file = new File(dir, "cgroup.freeze");
        return file.exists() && writeText(file, freeze ? "1" : "0");
    }

    /** /proc/pid/cgroup 里 v2 统一层级那一行（0::/apps/uid_x/pid_y）。 */
    public static String cgroupRelativePath(int pid) {
        String text = readText(new File("/proc/" + pid + "/cgroup"));
        for (String line : text.split("\n")) {
            if (line.startsWith("0::")) {
                return line.substring(3).trim();
            }
        }
        return null;
    }

    // ---------------- v1 ----------------

    private static boolean moveV1(int pid, boolean freeze) {
        scanV1();
        String dir = freeze ? v1FrozenDir : v1ThawedDir;
        if (dir == null) {
            return false;
        }
        return writeText(new File(dir, "cgroup.procs"), String.valueOf(pid) + "\n");
    }

    /** 找 cgroup v1 freezer 的挂载点，再递归找 FROZEN / THAWED 两组目录（结果缓存）。 */
    public static void scanV1() {
        if (v1Scanned) {
            return;
        }
        synchronized (ProcessFreezer.class) {
            if (v1Scanned) {
                return;
            }
            v1Scanned = true;
            String mount = freezerMount();
            if (mount == null) {
                return;
            }
            List<File> queue = new LinkedList<>();
            queue.add(new File(mount));
            int visited = 0;
            while (!queue.isEmpty() && visited < 2000) {
                File dir = queue.remove(0);
                visited++;
                File[] children = dir.listFiles();
                if (children == null) {
                    continue;
                }
                boolean hasState = false;
                for (File child : children) {
                    if ("freezer.state".equals(child.getName())) {
                        hasState = true;
                        String state = readText(child).trim();
                        if ("FROZEN".equals(state)) {
                            v1FrozenDir = dir.getAbsolutePath();
                        } else if ("THAWED".equals(state)) {
                            v1ThawedDir = dir.getAbsolutePath();
                        }
                        break;
                    }
                }
                if (hasState) {
                    // 冻结组下面不再继续展开，避免把子组当成候选
                    continue;
                }
                for (File child : children) {
                    if (child.isDirectory()) {
                        queue.add(child);
                    }
                }
            }
        }
    }

    /** 从 /proc/mounts 找挂载了 freezer 的 cgroup v1 路径。 */
    public static String freezerMount() {
        String mounts = readText(new File("/proc/mounts"));
        for (String line : mounts.split("\n")) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 4) {
                continue;
            }
            String mountPoint = parts[1];
            String options = parts[3];
            if (options.contains("freezer") || mountPoint.endsWith("/freezer")) {
                return mountPoint;
            }
        }
        return null;
    }

    // ---------------- kill ----------------

    public static boolean signal(int pid, int sig) {
        try {
            android.os.Process.sendSignal(pid, sig);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------- api ----------------

    private static boolean apiFreeze(int pid, int uid, boolean frozen) {
        Method method = null;
        try {
            Class<?> process = Class.forName("android.os.Process");
            method = findFrozenMethod(process);
            if (method != null) {
                method.setAccessible(true);
                method.invoke(null, pid, uid, frozen);
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object am = Class.forName("android.app.ActivityManager")
                    .getMethod("getService").invoke(null);
            if (am != null) {
                method = findFrozenMethod(am.getClass());
                if (method != null) {
                    method.setAccessible(true);
                    method.invoke(am, pid, uid, frozen);
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Method findFrozenMethod(Class<?> clazz) {
        for (Method m : clazz.getMethods()) {
            if (!"setProcessFrozen".equals(m.getName())) {
                continue;
            }
            Class<?>[] types = m.getParameterTypes();
            if (types.length == 3 && types[0] == int.class
                    && types[1] == int.class && types[2] == boolean.class) {
                return m;
            }
        }
        return null;
    }

    private static boolean writeText(File file, String text) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String readText(File file) {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            int total = 0;
            while ((n = in.read(buffer)) > 0 && total < 131072) {
                out.write(buffer, 0, n);
                total += n;
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }
}