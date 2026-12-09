package com.jin.freeze.core;

/**
 * Android 标准系统 uid（AID）的中文叫法。
 *
 * <p>1000–1099 这一段不是「某个应用」，而是系统里一组同类组件共用的 uid：
 * 例如 1000 同时挂着 system_server、surfaceflinger、com.miui.powerkeeper 等上百个进程，
 * 它们的 CPU 时间都记在这一个 uid 上。所以列表里不能拿某个包名去顶账，
 * 统一按这里的叫法显示成「系统核心」「蓝牙」这类看得懂的名字。
 *
 * <p>表里没有的（厂商定制的 1036=logd、1046=媒体编解码之类）返回 null，
 * 由调用方按该 uid 下实际进程名去翻译。
 */
public final class SystemUids {

    private SystemUids() {
    }

    /** 标准 AID 的中文名；非标准 uid 返回 null。 */
    public static String name(int uid) {
        switch (uid) {
            case 1000:
                return "系统核心";
            case 1001:
                return "电话与移动网络";
            case 1002:
                return "蓝牙";
            case 1003:
                return "图形显示";
            case 1004:
                return "输入设备";
            case 1005:
                return "音频";
            case 1006:
                return "相机";
            case 1007:
                return "系统日志";
            case 1008:
                return "方向传感器";
            case 1009:
                return "存储挂载";
            case 1010:
                return "Wi-Fi";
            case 1011:
                return "ADB 调试";
            case 1012:
                return "应用安装";
            case 1013:
                return "媒体与 DRM";
            case 1014:
                return "网络地址分配";
            case 1015:
                return "存储读写";
            case 1016:
                return "VPN";
            case 1017:
                return "密钥库";
            case 1018:
                return "USB";
            case 1019:
                return "DRM 版权";
            case 1020:
                return "网络发现";
            case 1021:
                return "定位";
            case 1023:
                return "媒体存储";
            case 1024:
                return "USB 传输";
            case 1025:
                return "NFC";
            case 1026:
                return "DNS 解析";
            case 1027:
                return "网络共享";
            case 1028:
                return "WebView 渲染";
            case 2000:
                return "命令行";
            case 9999:
                return "系统后台任务";
            default:
                return null;
        }
    }

    /** 是否是多个系统组件共用的 uid（不是某个具体应用）。 */
    public static boolean shared(int uid) {
        return uid > 0 && uid < 10000;
    }
}
