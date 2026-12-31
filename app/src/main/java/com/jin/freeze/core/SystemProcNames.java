package com.jin.freeze.core;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 系统进程/服务名 → 中文名。仅用于系统进程（uid < 10000 / root），
 * 第三方应用有自身 label，不经过这里。翻译以「看得懂是什么」为准，
 * 厂商专有缩写保留英文后缀，避免误导。
 */
public final class SystemProcNames {

    private SystemProcNames() {
    }

    private static final Map<String, String> EXACT = new HashMap<>();

    static {
        // —— Android 核心 ——
        EXACT.put("system_server", "系统服务");
        EXACT.put("zygote", "进程孵化");
        EXACT.put("zygote64", "进程孵化(64位)");
        EXACT.put("zygote_next", "进程孵化(新)");
        EXACT.put("webview_zygote", "WebView 进程孵化");
        EXACT.put("surfaceflinger", "显示合成服务");
        EXACT.put("init", "系统初始化");
        EXACT.put("ueventd", "设备事件守护");
        EXACT.put("adbd", "ADB 调试守护");
        EXACT.put("installd", "应用安装服务");
        EXACT.put("vold", "存储挂载服务");
        EXACT.put("netd", "网络服务");
        EXACT.put("logd", "日志服务");
        EXACT.put("lmkd", "低内存查杀");
        EXACT.put("servicemanager", "服务管理器");
        EXACT.put("vndservicemanager", "厂商服务管理");
        EXACT.put("hwservicemanager", "硬件服务管理");
        EXACT.put("keystore2", "密钥库服务");
        EXACT.put("gatekeeperd", "门锁服务");
        EXACT.put("audioserver", "音频服务");
        EXACT.put("cameraserver", "相机服务");
        EXACT.put("mediaserver", "媒体服务");
        EXACT.put("mediaserver64", "媒体服务(64位)");
        EXACT.put("media.extractor", "媒体提取服务");
        EXACT.put("media.swcodec", "软件编解码服务");
        EXACT.put("media.hwcodec", "硬件编解码服务");
        EXACT.put("media.metrics", "媒体统计服务");
        EXACT.put("media.audio.qc.codec", "音频编解码服务");
        EXACT.put("statsd", "系统统计服务");
        EXACT.put("storaged", "存储统计服务");
        EXACT.put("incidentd", "故障报告服务");
        EXACT.put("traced", "系统追踪服务");
        EXACT.put("traced_probes", "系统追踪探针");
        EXACT.put("tombstoned", "崩溃转储服务");
        EXACT.put("perfservice", "性能服务");
        EXACT.put("mi_thermald", "温控服务");
        EXACT.put("wpa_supplicant", "WiFi 认证服务");
        EXACT.put("ipacm", "数据连接管理");
        EXACT.put("ipacm-diag", "数据连接诊断");
        EXACT.put("qseecomd", "安全环境服务");
        EXACT.put("sh", "命令行");
        EXACT.put("ps", "进程列表");
        EXACT.put("artd", "ART 运行时守护");
        EXACT.put("adpl", "音频 DSP 服务");
        EXACT.put("adsprpcd", "DSP 服务");
        EXACT.put("audioadsprpcd", "音频 DSP 服务");
        EXACT.put("cdsprpcd", "计算 DSP 服务");
        EXACT.put("dspservice", "DSP 服务");
        EXACT.put("qccsyshal_aidl-service", "音频 HAL 服务");
        EXACT.put("audiohalservice.qti", "音频 HAL 服务");
        EXACT.put("gpuservice", "GPU 服务");
        EXACT.put("displayfeature", "显示特性服务");
        EXACT.put("gateway", "网关服务");
        EXACT.put("batterysecret", "电池密钥服务");
        EXACT.put("cnss-daemon", "WiFi 固件守护");
        EXACT.put("loc_launcher", "定位服务");
        EXACT.put("lowi-server", "网络优化服务");
        EXACT.put("ximbeta", "系统服务");
        EXACT.put("tidad", "时间服务");
        EXACT.put("time_daemon", "时间守护");
        EXACT.put("tee-supplicant", "可信执行环境");
        EXACT.put("trusteduilistener", "可信界面服务");
        EXACT.put("usap64", "应用进程池");
        EXACT.put("vsimd", "SIM 卡服务");
        EXACT.put("wfdhdcphalservice", "投屏 HIDL 服务");
        EXACT.put("wfdvndservice", "投屏厂商服务");
        EXACT.put("wifidisplayhalservice", "WiFi 显示服务");
        EXACT.put("xtra-daemon", "定位辅助守护");
        EXACT.put("cnss_diag", "WiFi 诊断");
        EXACT.put("dpmd", "显示电源管理");

        // —— 系统应用（com.android.* / com.miui.* / com.xiaomi.*）——
        EXACT.put("com.android.bluetooth", "蓝牙");
        EXACT.put("com.android.nfc", "NFC 服务");
        EXACT.put("com.android.phone", "电话");
        EXACT.put("com.android.keychain", "密钥链");
        EXACT.put("com.android.se", "安全芯片服务");
        EXACT.put("com.android.shell", "Shell");
        EXACT.put("com.android.settings", "设置");
        EXACT.put("com.android.networkstack.process", "网络协议栈");
        EXACT.put("com.android.thememanager", "主题管理");
        EXACT.put("com.miui.misightservice", "视觉服务");
        EXACT.put("com.miui.powerkeeper", "省电策略");
        EXACT.put("com.miui.securitycenter", "手机管家");
        EXACT.put("com.miui.securitycenter.power", "手机管家(省电)");
        EXACT.put("com.miui.securitycenter.remote", "手机管家(远程)");
        EXACT.put("com.xiaomi.bluetooth", "小米蓝牙");
        EXACT.put("com.xiaomi.mi_connect_service", "互联服务");
        EXACT.put("com.xiaomi.hypercomm", "互联通信");
        EXACT.put("com.xiaomi.cameramind", "相机算法");

        // —— Google / Android 官方组件（含 isolated 沙箱进程）——
        EXACT.put("com.google.android.webview", "系统 WebView");
        EXACT.put("com.google.android.gms", "Google 服务");
        EXACT.put("com.google.android.gservices", "Google 服务框架");
        EXACT.put("com.google.android.documentsui", "文件管理");
        EXACT.put("com.google.android.inputmethod.latin", "Gboard 输入法");

        // —— 小米 / 厂商守护 ——
        EXACT.put("mifaced", "人脸识别服务");
        EXACT.put("mlipayd", "支付服务");
        EXACT.put("millet_monitor", "性能监控");
        EXACT.put("minetd", "网络服务");
        EXACT.put("misight", "视觉服务");
        EXACT.put("mrmd", "内存回收服务");
        EXACT.put("mtd", "内存管理");
        EXACT.put("mtio", "性能服务");
        EXACT.put("scene-daemon", "场景服务");
        EXACT.put("slad", "智能加载服务");
        EXACT.put("sns", "传感器服务");
        EXACT.put("poweropt-service", "省电优化");
        EXACT.put("toucheventcheck", "触控检测");
        EXACT.put("hypsys_system", "系统Hyper服务");
        EXACT.put("hypsys_vendor", "厂商Hyper服务");
        EXACT.put("zn-daemon", "优化守护");
        EXACT.put("zn-companion64", "优化伴随服务");
        EXACT.put("zn-nsdaemon-zygote", "优化孵化");
        EXACT.put("zn-zygisk-companion64", "Magisk 伴随服务");

        // —— 高通 / 通信 ——
        EXACT.put("qcrilNrd", "射频通信服务");
        EXACT.put("qcrosvm", "跨域服务");
        EXACT.put("qti", "高通服务");
        EXACT.put("qvrservice", "VR 服务");
        EXACT.put("qwesd", "无线服务");
        EXACT.put("qms", "调制解调器服务");
        EXACT.put("rmt_storage", "远程存储");
        EXACT.put("imsdaemon", "VoLTE 服务");
        EXACT.put("ims_rtp_daemon", "VoLTE 媒体服务");
        EXACT.put("ims-dataservice-daemon", "VoLTE 数据服务");
        EXACT.put("tftp_server", "固件传输服务");
        EXACT.put("subsystem_ramdump", "子系统转储");
        EXACT.put("pd-mapper", "处理器通信");
        EXACT.put("port-bridge", "端口桥接");
        EXACT.put("qrtr", "通信路由");
    }

    /**
     * 取系统进程中文名；取不到返回空串（调用方显示原进程名）。
     * rawName 为 ps 的 NAME 列（可能带 : 后缀）。
     */
    public static String of(String rawName) {
        if (rawName == null || rawName.isEmpty()) {
            return "";
        }
        String name = rawName.trim();
        // 完整名精确匹配
        String hit = EXACT.get(name);
        if (hit != null) {
            return hit;
        }
        // 带 : 后缀的子进程：取冒号前部分再匹配
        int colon = name.indexOf(':');
        if (colon > 0) {
            String base = name.substring(0, colon);
            hit = EXACT.get(base);
            if (hit != null) {
                return hit;
            }
            // 子进程标注：主进程名(子进程)
            if (!base.isEmpty()) {
                String sub = of(base);
                if (!sub.isEmpty()) {
                    return sub + "(子)";
                }
            }
        }

        // —— 内核线程 [xxx] ——
        if (name.startsWith("[")) {
            return kernelThread(name);
        }

        String lower = name.toLowerCase(Locale.US);

        // —— Android 硬件 HAL：android.hardware.xxx ——
        if (lower.startsWith("android.hardware.") || lower.startsWith("android.system.")) {
            String core = lower.replace("android.hardware.", "").replace("android.system.", "");
            String hw = hardware(core);
            if (!hw.isEmpty()) {
                return hw;
            }
        }

        // —— 厂商 HAL：vendor.xxx ——
        if (lower.startsWith("vendor.")) {
            String core = lower.substring("vendor.".length());
            // 厂商标识
            String vendor = "";
            if (core.startsWith("qti.") || core.startsWith("qti")) {
                vendor = "高通";
                core = core.substring(3);
            } else if (core.startsWith("xiaomi.") || core.startsWith("xiaomi")) {
                vendor = "小米";
                core = core.substring(6);
            } else if (core.startsWith("dolby.")) {
                vendor = "杜比";
                core = core.substring(6);
            } else if (core.startsWith("novatek.")) {
                vendor = "联咏";
                core = core.substring(8);
            } else if (core.startsWith("nxp.")) {
                vendor = "恩智浦";
                core = core.substring(4);
            }
            String hw = hardware(core);
            if (!hw.isEmpty()) {
                return vendor + hw;
            }
        }

        // —— com.android.* 兜底 ——
        if (lower.startsWith("com.android.")) {
            String tail = lower.substring("com.android.".length());
            String hw = hardware(tail);
            if (!hw.isEmpty()) {
                return hw;
            }
        }

        // —— 关键词兜底（通用守护）——
        return keyword(lower);
    }

    /** 硬件/系统服务关键词翻译：core 为去掉厂商/前缀后的小写串。 */
    private static String hardware(String core) {
        String s = core;
        if (s.isEmpty()) {
            return "";
        }
        // 按「更长更具体」优先
        if (s.contains("keymint")) return "密钥服务";
        if (s.contains("secure_element") || s.contains("secureelement")) return "安全芯片服务";
        if (s.contains("gatekeeper")) return "门锁服务";
        if (s.contains("trustedui") || s.contains("trusted")) return "可信界面服务";
        if (s.contains("soter")) return "安全服务";
        if (s.contains("weaver")) return "安全存储服务";
        if (s.contains("bluetooth")) return "蓝牙服务";
        if (s.contains("wifi") || s.contains("wlan")) return "WiFi 服务";
        if (s.contains("gnss") || s.contains("gps") || s.contains("loc_launcher")) return "定位服务";
        if (s.contains("nfc")) return "NFC 服务";
        if (s.contains("sensor")) return "传感器服务";
        if (s.contains("thermal") || s.contains("thermald")) return "温控服务";
        if (s.contains("battery") || s.contains("charger") || s.contains("micharge")
                || s.contains("power")) return "电源服务";
        if (s.contains("usb")) return "USB 服务";
        if (s.contains("display") || s.contains("composer") || s.contains("allocator")
                || s.contains("crtc")) return "显示服务";
        if (s.contains("camera")) return "相机服务";
        if (s.contains("audio")) return "音频服务";
        if (s.contains("media") || s.contains("codec") || s.contains("vpp")
                || s.contains("video") || s.contains("dms")) return "媒体服务";
        if (s.contains("drm") || s.contains("clearkey") || s.contains("widevine")) return "版权服务";
        if (s.contains("health")) return "健康服务";
        if (s.contains("ir") && s.length() <= 20) return "红外服务";
        if (s.contains("boot")) return "启动服务";
        if (s.contains("vibrator")) return "振动服务";
        if (s.contains("touch")) return "触控服务";
        if (s.contains("fingerprint") || s.contains("biometric")) return "指纹服务";
        if (s.contains("lights")) return "灯光服务";
        if (s.contains("memtrack") || s.contains("memhal")) return "内存跟踪服务";
        if (s.contains("alarm")) return "闹钟服务";
        if (s.contains("suspend")) return "休眠服务";
        if (s.contains("perf") || s.contains("miperf")) return "性能服务";
        if (s.contains("insight") || s.contains("misight")) return "视觉服务";
        if (s.contains("network") || s.contains("connectivity")) return "网络服务";
        if (s.contains("secureprocessor") || s.contains("qseecom")) return "安全处理服务";
        if (s.contains("qspi") || s.contains("qspm")) return "高通电源服务";
        if (s.contains("syshealth")) return "健康监控服务";
        if (s.contains("binder") || s.contains("service")) return "系统服务";
        return "";
    }

    /** 内核线程归类翻译。 */
    private static String kernelThread(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.startsWith("[irq/")) return "中断线程";
        if (n.startsWith("[crtc_commit")) return "显示提交线程";
        if (n.startsWith("[crtc_event")) return "显示事件线程";
        if (n.startsWith("[kworker")) return "内核工作线程";
        if (n.startsWith("[ksoftirqd")) return "软中断线程";
        if (n.startsWith("[migration")) return "CPU 迁移线程";
        if (n.startsWith("[rcu")) return "RCU 线程";
        if (n.startsWith("[cpuhp")) return "CPU 热插拔";
        if (n.startsWith("[f2fs") || n.startsWith("[erofs")) return "文件系统线程";
        if (n.startsWith("[glink")) return "处理器通信线程";
        if (n.startsWith("[dmabuf")) return "显存线程";
        if (n.startsWith("[watchdog")) return "看门狗线程";
        return "内核线程";
    }

    /** 通用守护关键词（未命中精确表与 HAL 规则时）。 */
    private static String keyword(String lower) {
        if (lower.contains("daemon")) return "守护进程";
        if (lower.contains("service")) return "系统服务";
        if (lower.contains("hal")) return "硬件服务";
        if (lower.contains("modem") || lower.contains("qmi") || lower.contains("ril")) return "通信服务";
        if (lower.contains("audio")) return "音频服务";
        if (lower.contains("camera")) return "相机服务";
        if (lower.contains("display") || lower.contains("disp")) return "显示服务";
        if (lower.contains("thermal") || lower.contains("temp")) return "温控服务";
        if (lower.contains("power") || lower.contains("charg")) return "电源服务";
        if (lower.contains("perf")) return "性能服务";
        if (lower.contains("sensor")) return "传感器服务";
        if (lower.contains("fingerprint")) return "指纹服务";
        return "";
    }
}