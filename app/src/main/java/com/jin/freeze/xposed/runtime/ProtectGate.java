package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.hook.BackgroundFreezeHook;

import android.content.Context;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;

import com.jin.freeze.core.OplusCompat;
import com.jin.freeze.core.ProtectParse;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 压制保护判断（LSPosed system_server 侧）。
 *
 * 充电与通知直接读系统服务；扩展条件（窗口可见、音乐、录音、VPN、
 * 无障碍）通过 binder dump 复用 App/守护同一套 ProtectParse 解析。
 * 任何检测失败一律按「不保护」放行，绝不因为检测异常让应用永远冻不住。
 */
public final class ProtectGate {

    private static volatile Context context;

    /** 一次批处理开始时的保护快照：前台键、窗口可见键集合、扩展原因表。 */
    public static final class Prep {
        String fgKey;
        Set<String> visible = Collections.emptySet();
        Map<String, String> extra = Collections.emptyMap();
        boolean allowForeground;
    }

    private ProtectGate() {
    }

    public static Prep prepare(String reason) {
        Prep p = new Prep();
        p.allowForeground = foregroundExempt(reason);
        try {
            if (!p.allowForeground && JinHookConfig.protectForeground()) {
                p.fgKey = BackgroundFreezeHook.foregroundKey();
            }
        } catch (Throwable ignored) {
        }
        int mask = extraMask();
        // 划卡/一键清后台是用户明确清任务：Oplus/ColorOS 的音频、网络、无障碍 dump 会拖 5 秒，
        // 仅在该品牌机型跳过这组慢查询，保证划卡冻结及时执行；其他机型仍走完整保护检查。
        if (OplusCompat.isOplus() && p.allowForeground) {
            mask = 0;
        }
        String top = null;
        try {
            top = BackgroundFreezeHook.foregroundKey();
        } catch (Throwable ignored) {
        }
        try {
            if (JinHookConfig.protectVisible() && !p.allowForeground) {
                p.visible = visibleKeys(top);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (mask != 0) {
                p.extra = queryExtra(mask);
            }
        } catch (Throwable ignored) {
        }
        return p;
    }

    private static int extraMask() {
        int m = 0;
        if (JinHookConfig.protectMusic()) m |= 2;
        if (JinHookConfig.protectRecording()) m |= 16;
        if (JinHookConfig.protectVpn()) m |= 64;
        if (JinHookConfig.protectAccessibility()) m |= 128;
        return m;
    }

    /** 跳过原因；null = 放行。prep 由调用方在本次批处理开始时取一次。 */
    public static String skipReason(String pkg, int userId, Prep prep) {
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        if (JinHookConfig.protectCharging() && isCharging()) {
            return "充电中";
        }
        if (JinHookConfig.protectNotify() && hasNotification(pkg)) {
            return "有通知";
        }
        if (prep == null) {
            return null;
        }
        if (isForeground(prep.fgKey, pkg, userId)) {
            return "当前应用";
        }
        if (!prep.allowForeground && isInSet(prep.visible, pkg, userId)) {
            return "分屏/小窗/画中画";
        }
        String er = prep.extra.get(pkg);
        if (er != null) {
            return reasonText(er);
        }
        return null;
    }


    private static String reasonText(String code) {
        switch (code) {
            case "music": return "正在播放";
            case "recording": return "正在录音";
            case "vpn": return "已连接VPN";
            case "accessibility": return "无障碍服务";
            default: return code;
        }
    }

    private static boolean isInSet(Set<String> keys, String pkg, int userId) {
        if (keys == null || keys.isEmpty()) {
            return false;
        }
        if (keys.contains(pkg)) {
            return true;
        }
        return userId != 0 && keys.contains(pkg + "@" + userId);
    }

    /** 划卡/一键清后台属于用户明确清任务，允许强行压制，不走前台/窗口可见保护。 */
    public static boolean foregroundExempt(String reason) {
        if (reason == null) {
            return false;
        }
        return "clear-all".equals(reason) || reason.contains("swipe");
    }


    private static Set<String> visibleKeys(String topExclude) {
        String dump = dumpService("activity", "activities");
        if (dump.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = new HashSet<>();
        String topPkg = topExclude == null ? "" : topExclude;
        int atTop = topPkg.lastIndexOf('@');
        if (atTop > 0) {
            topPkg = topPkg.substring(0, atTop);
        }
        for (String k : ProtectParse.visibleKeys(dump, Collections.emptySet(), "com.jin.freeze")) {
            if (k == null || k.isEmpty()) {
                continue;
            }
            int at = k.lastIndexOf('@');
            String pkg = at > 0 ? k.substring(0, at) : k;
            if (pkg.startsWith("com.android.systemui") || "com.jin.freeze".equals(pkg)) {
                continue;
            }
            // 正在打开的前台应用归「前台时不压制」管，这里只留分屏/小窗/画中画等其它可见窗口
            if (!topPkg.isEmpty() && (k.equals(topExclude) || pkg.equals(topPkg))) {
                continue;
            }
            out.add(k);
        }
        return out;
    }

    private static Map<String, String> queryExtra(int mask) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean needAudio = (mask & (2 | 16)) != 0;
        boolean needVpn = (mask & 64) != 0;
        boolean needAcc = (mask & 128) != 0;

        String audio = needAudio ? dumpService("audio") : "";
        if ((mask & 2) != 0) {
            for (String pk : ProtectParse.musicPkgs(audio, uidLookup())) {
                out.putIfAbsent(pk, "music");
            }
        }
        if ((mask & 16) != 0) {
            for (String pk : ProtectParse.recordingPkgs(audio)) {
                out.putIfAbsent(pk, "recording");
            }
        }
        if (needVpn) {
            String on = "";
            try {
                Context c = context();
                if (c != null) {
                    on = Settings.Secure.getString(c.getContentResolver(), "always_on_vpn_app");
                }
            } catch (Throwable ignored) {
            }
            String conn = dumpService("connectivity");
            for (String pk : ProtectParse.vpnPkgs(conn, on, null)) {
                out.putIfAbsent(pk, "vpn");
            }
        }
        if (needAcc) {
            for (String pk : ProtectParse.accessibilityPkgs(dumpService("accessibility"))) {
                out.putIfAbsent(pk, "accessibility");
            }
        }
        return out;
    }

    private static ProtectParse.UidLookup uidLookup() {
        final Map<Integer, String> map = new HashMap<>();
        try {
            Context c = context();
            if (c != null) {
                android.app.ActivityManager am =
                        (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    List<android.app.ActivityManager.RunningAppProcessInfo> procs =
                            am.getRunningAppProcesses();
                    if (procs != null) {
                        for (android.app.ActivityManager.RunningAppProcessInfo pi : procs) {
                            if (pi == null || pi.processName == null) {
                                continue;
                            }
                            String name = pi.processName;
                            int colon = name.indexOf(':');
                            if (colon > 0) {
                                name = name.substring(0, colon);
                            }
                            if (name.indexOf('.') > 0 && !map.containsKey(pi.uid)) {
                                map.put(pi.uid, name);
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return uid -> map.get(uid);
    }

    /** 通过 Binder.dump 取得某个系统服务的文本输出（system_server 内调用，不 fork shell）。 */
    private static String dumpService(String name, String... args) {
        ParcelFileDescriptor[] pipe = null;
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, name);
            if (binder == null) {
                return "";
            }
            pipe = ParcelFileDescriptor.createPipe();
            final InputStream in = new FileInputStream(pipe[0].getFileDescriptor());
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                try {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { in.close(); } catch (Throwable ignored) {
                    }
                }
            }, "jin-protect-dump-reader");
            reader.start();
            OutputStream os = new java.io.FileOutputStream(pipe[1].getFileDescriptor());
            try {
                binder.dump(pipe[1].getFileDescriptor(), args);
            } finally {
                try { os.close(); } catch (Throwable ignored) {
                }
            }
            reader.join(1800L);
            synchronized (bos) {
                return new String(bos.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (pipe != null) {
                try { pipe[0].close(); } catch (Throwable ignored) {
                }
                try { pipe[1].close(); } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean isForeground(String fgKey, String pkg, int userId) {
        if (fgKey == null || fgKey.isEmpty() || pkg == null || pkg.isEmpty()) {
            return false;
        }
        String key = userId == 0 ? pkg : pkg + "@" + userId;
        return fgKey.equals(key) || fgKey.equals(pkg);
    }

    public static boolean isCharging() {
        try {
            Context c = context();
            if (c == null) {
                return false;
            }
            BatteryManager bm = (BatteryManager) c.getSystemService(Context.BATTERY_SERVICE);
            return bm != null && bm.isCharging();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 该包是否有活跃通知；任何异常都按「没有」处理。 */
    public static boolean hasNotification(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        try {
            Context c = context();
            if (c == null) {
                return false;
            }
            Object nm = c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                // NotificationManager.getAppActiveNotifications(pkg, userId)（@hide）
                try {
                    Method m = nm.getClass().getMethod(
                            "getAppActiveNotifications", String.class, int.class);
                    Object list = m.invoke(nm, pkg, 0);
                    if (!isEmpty(list)) {
                        return true;
                    }
                } catch (Throwable ignored) {
                }
            }
            // 兜底：直接问 NMS
            Object service = notificationService();
            if (service != null) {
                Method m = service.getClass().getMethod(
                        "getAppActiveNotifications", String.class, int.class);
                return !isEmpty(m.invoke(service, pkg, 0));
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** List 或 ParceledListSlice 都判空。 */
    private static boolean isEmpty(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof List) {
            return ((List<?>) value).isEmpty();
        }
        try {
            Object list = value.getClass().getMethod("getList").invoke(value);
            return !(list instanceof List) || ((List<?>) list).isEmpty();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static Object notificationService() {
        try {
            Object binder = Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "notification");
            if (binder == null) {
                return null;
            }
            return Class.forName("android.app.INotificationManager$Stub")
                    .getMethod("asInterface", Class.forName("android.os.IBinder"))
                    .invoke(null, binder);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 反射取 system_server 常驻 Context。 */
    private static Context context() {
        Context cached = context;
        if (cached != null) {
            return cached;
        }
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Object current = activityThread.getMethod("currentActivityThread").invoke(null);
            Method method = activityThread.getDeclaredMethod("getSystemContext");
            method.setAccessible(true);
            Context c = (Context) method.invoke(current);
            context = c;
            return c;
        } catch (Throwable ignored) {
            return null;
        }
    }
}