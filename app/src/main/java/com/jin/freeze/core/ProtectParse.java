package com.jin.freeze.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 压制保护的系统状态解析（纯 Java，App / Shizuku-Root 守护 / LSPosed 共用）。
 * 只做文本解析，查询由各通道按需完成；查询失败一律返回空集合（放行）。
 */
public final class ProtectParse {

    public interface UidLookup {
        String pkgOf(int uid);
    }

    private ProtectParse() {
    }

    /** ps -A -o UID,PID,NAME 输出 → uid 到主包名。 */
    public static Map<Integer, String> parsePsUidMap(String ps) {
        Map<Integer, String> out = new HashMap<>();
        if (ps == null) {
            return out;
        }
        for (String line : ps.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("UID")) {
                continue;
            }
            String[] cols = t.split("\\s+");
            if (cols.length < 3) {
                continue;
            }
            try {
                int uid = Integer.parseInt(cols[0]);
                String name = cols[2];
                int colon = name.indexOf(':');
                if (colon > 0) {
                    name = name.substring(0, colon);
                }
                if (name.indexOf('.') > 0 && !name.startsWith("[")) {
                    if (!out.containsKey(uid)) {
                        out.put(uid, name);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    public static UidLookup mapLookup(final Map<Integer, String> map) {
        return uid -> map == null ? null : map.get(uid);
    }

    private static String uidPkg(UidLookup lookup, int uid) {
        if (lookup == null) {
            return null;
        }
        try {
            String pkg = lookup.pkgOf(uid);
            return pkg == null || pkg.isEmpty() ? null : pkg;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final Pattern AUDIO_UID_PID = Pattern.compile("u/pid:(\\d+)/(\\d+)");
    private static final Pattern AUDIO_USAGE = Pattern.compile("usage=([A-Z0-9_]+)");
    private static final Pattern REC_LINE = Pattern.compile(
            "\\brec (start|update|stop) riid:(\\d+).*?\\bpack:([^\\s]+)");
    private static final Pattern MODE_LINE = Pattern.compile(
            "(?:Requested|Actual) mode\\s*=\\s*([A-Z_]+)");

    /** 正在播放音乐的应用：有 state:started 且 usage=USAGE_MEDIA 的活跃播放器。 */
    public static Set<String> musicPkgs(String audio, UidLookup lookup) {
        Set<String> out = new HashSet<>();
        if (audio == null) {
            return out;
        }
        boolean inPlayers = false;
        for (String line : audio.split("\n")) {
            if (line.contains("  players:")) {
                inPlayers = true;
                continue;
            }
            if (inPlayers && line.contains("ducked players")) {
                inPlayers = false;
                continue;
            }
            if (!inPlayers || !line.contains("AudioPlaybackConfiguration")
                    || !line.contains("state:started")) {
                continue;
            }
            Matcher um = AUDIO_USAGE.matcher(line);
            if (!um.find() || !"USAGE_MEDIA".equals(um.group(1))) {
                continue;
            }
            Matcher pm = AUDIO_UID_PID.matcher(line);
            if (pm.find()) {
                String pkg = uidPkg(lookup, parseInt(pm.group(1)));
                if (pkg != null) {
                    out.add(pkg);
                }
            }
        }
        return out;
    }

    /** 正在播放铃声的应用：活跃播放器 usage=USAGE_NOTIFICATION_RINGTONE，或系统处于 RINGTONE 模式时的电话应用。 */
    public static Set<String> ringtonePkgs(String audio, UidLookup lookup,
            Set<String> phoneFallback) {
        Set<String> out = new HashSet<>();
        if (audio == null) {
            return out;
        }
        boolean ringingMode = false;
        boolean inPlayers = false;
        for (String line : audio.split("\n")) {
            Matcher mm = MODE_LINE.matcher(line);
            if (mm.find()) {
                String mode = mm.group(1);
                if ("MODE_RINGTONE".equals(mode)) {
                    ringingMode = true;
                }
                continue;
            }
            if (line.contains("  players:")) {
                inPlayers = true;
                continue;
            }
            if (inPlayers && line.contains("ducked players")) {
                inPlayers = false;
                continue;
            }
            if (!inPlayers || !line.contains("AudioPlaybackConfiguration")
                    || !line.contains("state:started")) {
                continue;
            }
            Matcher um = AUDIO_USAGE.matcher(line);
            if (!um.find() || !"USAGE_NOTIFICATION_RINGTONE".equals(um.group(1))) {
                continue;
            }
            ringingMode = true;
            Matcher pm = AUDIO_UID_PID.matcher(line);
            if (pm.find()) {
                String pkg = uidPkg(lookup, parseInt(pm.group(1)));
                if (pkg != null) {
                    out.add(pkg);
                }
            }
        }
        if (ringingMode && phoneFallback != null) {
            out.addAll(phoneFallback);
        }
        return out;
    }

    /** 正在录音的应用：按 AudioService 录音事件流维护每个 riid 的最新 start/update/stop 状态。 */
    public static Set<String> recordingPkgs(String audio) {
        Set<String> out = new HashSet<>();
        if (audio == null) {
            return out;
        }
        Map<String, String> active = new LinkedHashMap<>();
        for (String line : audio.split("\n")) {
            Matcher m = REC_LINE.matcher(line);
            if (!m.find()) {
                continue;
            }
            String act = m.group(1);
            String riid = m.group(2);
            String pkg = m.group(3);
            if ("stop".equals(act)) {
                active.remove(riid);
            } else {
                active.put(riid, pkg);
            }
        }
        out.addAll(active.values());
        return out;
    }

    /** 正在通话中的应用：Telecom 活跃通话里的连接服务 / 呼叫包名；音频模式 IN_CALL 时兜底电话应用。 */
    public static Set<String> callPkgs(String telecom, String audio, Set<String> phoneFallback) {
        Set<String> out = new HashSet<>();
        boolean activeCall = false;
        if (telecom != null) {
            boolean inCalls = false;
            for (String line : telecom.split("\n")) {
                if (line.matches("^\\s*mCalls:\\s*$")) {
                    inCalls = true;
                    continue;
                }
                if (line.matches("^\\s*mCallAudioManager:\\s*$")) {
                    inCalls = false;
                    continue;
                }
                if (!inCalls) {
                    continue;
                }
                Matcher sm = Pattern.compile("^\\s*state:\\s*([A-Z_]+)").matcher(line);
                if (sm.find()) {
                    String st = sm.group(1);
                    if ("ACTIVE".equals(st) || "DIALING".equals(st)
                            || "CONNECTING".equals(st) || "RINGING".equals(st)
                            || "HOLDING".equals(st)) {
                        activeCall = true;
                    }
                    continue;
                }
                Matcher cm = Pattern.compile(
                        "(?:connectionService|callingPackage|packageName|callerPackage):\\s*([A-Za-z0-9_.]+)/")
                        .matcher(line);
                if (cm.find()) {
                    out.add(cm.group(1));
                }
            }
        }
        boolean inCallMode = false;
        if (audio != null) {
            for (String line : audio.split("\n")) {
                Matcher mm = MODE_LINE.matcher(line);
                if (mm.find() && ("MODE_IN_CALL".equals(mm.group(1))
                        || "MODE_IN_COMMUNICATION".equals(mm.group(1)))) {
                    inCallMode = true;
                }
            }
        }
        if ((activeCall || inCallMode) && phoneFallback != null) {
            out.addAll(phoneFallback);
        }
        return out;
    }

    private static final Pattern CAMERA_PKG = Pattern.compile(
            "Client Package Name:\\s*([A-Za-z0-9_.]+)");

    /** 正在使用相机的应用：Active Camera Clients 里的客户端包名。 */
    public static Set<String> cameraPkgs(String camera) {
        Set<String> out = new HashSet<>();
        if (camera == null) {
            return out;
        }
        boolean scanning = false;
        for (String line : camera.split("\n")) {
            if (line.contains("Active Camera Clients:")) {
                scanning = true;
                continue;
            }
            if (scanning && line.contains("Allowed user IDs:")) {
                break;
            }
            if (!scanning) {
                continue;
            }
            Matcher m = CAMERA_PKG.matcher(line);
            if (m.find()) {
                out.add(m.group(1));
            }
        }
        return out;
    }

    private static final Pattern TASK_PKG = Pattern.compile("(?:A=\\d+:|I=)([A-Za-z0-9_.]+)(?:/|[\\s}])");
    private static final Pattern TASK_USER = Pattern.compile("\\bU=(\\d+)");

    /** 有可见窗口的任务实例键（分屏 / 小窗 / 画中画都含）；跳过桌面/系统界面/凚自身。 */
    public static Set<String> visibleKeys(String activities, Set<String> shell, String self) {
        Set<String> out = new HashSet<>();
        if (activities == null) {
            return out;
        }
        for (String line : activities.split("\n")) {
            if (!line.contains("Task{") || !line.contains("visible=true")) {
                continue;
            }
            Matcher pm = TASK_PKG.matcher(line);
            if (!pm.find()) {
                continue;
            }
            String pkg = pm.group(1);
            if (pkg.equals("??") || pkg.isEmpty() || pkg.equals(self)
                    || (shell != null && shell.contains(pkg))) {
                continue;
            }
            int u = 0;
            Matcher um = TASK_USER.matcher(line);
            if (um.find()) {
                u = parseInt(um.group(1));
            }
            out.add(u == 0 ? pkg : pkg + "@" + u);
        }
        return out;
    }

    private static final Pattern OWNER_UID = Pattern.compile("(?:OwnerUid|ownerUid):\\s*(\\d+)");
    private static final Pattern REQUESTOR_PKG = Pattern.compile("RequestorPkg:\\s*([A-Za-z0-9_.]+)");

    /** 已连接 VPN 对应的应用包名（VPN 网络 owner / always-on-vpn 包）。 */
    public static Set<String> vpnPkgs(String connectivity, String alwaysOnVpnApp,
            UidLookup lookup) {
        Set<String> out = new HashSet<>();
        if (alwaysOnVpnApp != null) {
            String t = alwaysOnVpnApp.trim();
            if (!t.isEmpty() && !"null".equals(t) && t.indexOf('.') > 0) {
                out.add(t);
            }
        }
        if (connectivity == null) {
            return out;
        }
        for (String line : connectivity.split("\n")) {
            if (!line.contains("NetworkAgentInfo")) {
                continue;
            }
            Matcher tm = Pattern.compile("Transports:\\s*([A-Z_|]+)").matcher(line);
            if (!tm.find()) {
                continue;
            }
            boolean vpn = false;
            for (String tok : tm.group(1).split("\\|")) {
                if ("VPN".equals(tok)) {
                    vpn = true;
                    break;
                }
            }
            if (!vpn) {
                continue;
            }
            Matcher om = OWNER_UID.matcher(line);
            if (om.find()) {
                String pkg = uidPkg(lookup, parseInt(om.group(1)));
                if (pkg != null) {
                    out.add(pkg);
                }
            }
            Matcher rm = REQUESTOR_PKG.matcher(line);
            if (rm.find()) {
                out.add(rm.group(1));
            }
        }
        return out;
    }

    private static final Pattern ACC_PKG1 = Pattern.compile("packageName=([A-Za-z0-9_.]+)");
    private static final Pattern ACC_PKG2 = Pattern.compile("ComponentInfo\\{([A-Za-z0-9_.]+)/");
    private static final Pattern ACC_PKG3 = Pattern.compile("\\b([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+");

    /** 无障碍服务对应的应用（已启用 / 已绑定）。 */
    public static Set<String> accessibilityPkgs(String accessibility) {
        Set<String> out = new HashSet<>();
        if (accessibility == null) {
            return out;
        }
        boolean scanning = false;
        for (String line : accessibility.split("\n")) {
            if (line.contains("Bound services:") || line.contains("Enabled services:")) {
                scanning = true;
            }
            if (line.contains("Client list info:") || line.contains("Global client list info:")
                    || line.contains("Registered clients:")) {
                scanning = false;
            }
            if (!scanning) {
                continue;
            }
            Matcher m1 = ACC_PKG1.matcher(line);
            while (m1.find()) {
                out.add(m1.group(1));
            }
            Matcher m2 = ACC_PKG2.matcher(line);
            while (m2.find()) {
                out.add(m2.group(1));
            }
            if (line.contains("Service[") || line.contains("ComponentInfo{")) {
                Matcher m3 = ACC_PKG3.matcher(line);
                while (m3.find()) {
                    out.add(m3.group(1));
                }
            }
        }
        return out;
    }

    private static final Pattern IME_ID = Pattern.compile(
            "(?:mCurMethodId|mCurId)=([A-Za-z0-9_.]+)/");

    /** 输入法服务对应的应用：当前输入法与已启用输入法。 */
    public static Set<String> inputMethodPkgs(String dump) {
        Set<String> out = new HashSet<>();
        if (dump == null) {
            return out;
        }
        for (String line : dump.split("\n")) {
            Matcher m = IME_ID.matcher(line);
            while (m.find()) {
                out.add(m.group(1));
            }
            if (line.contains("mEnabledInputMethodsStrCache=")) {
                Matcher all = Pattern.compile("([A-Za-z0-9_.]+)/[A-Za-z0-9_.$]+").matcher(line);
                while (all.find()) {
                    out.add(all.group(1));
                }
            }
        }
        return out;
    }

    /** 自动填充服务包名。 */
    public static String autofillPkg(String setting) {
        if (setting == null) {
            return null;
        }
        String t = setting.trim();
        int ci = t.indexOf("ComponentInfo{");
        if (ci >= 0) {
            t = t.substring(ci + "ComponentInfo{".length());
        }
        int slash = t.indexOf('/');
        if (slash > 0) {
            t = t.substring(0, slash);
        }
        if (t.isEmpty() || "null".equals(t) || t.indexOf('.') <= 0) {
            return null;
        }
        return t;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable ignored) {
            return -1;
        }
    }
}