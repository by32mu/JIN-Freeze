package com.jin.freeze.core.shizuku;

import android.content.Context;

/** Shizuku 门面：兼容旧调用点，具体状态与授权逻辑在 ShizukuStatus / ShizukuAuth。 */
public final class ShizukuGate {

    public static final String PKG = ShizukuStatus.PKG;
    /** 第三方 Shizuku 兼容管理器 Stellar（内置 Shizuku 兼容层，走同一套 Shizuku API/Binder）。 */
    public static final String STELLAR_PKG = ShizukuStatus.STELLAR_PKG;

    private ShizukuGate() {
    }

    public static boolean authorized() {
        return ShizukuAuth.authorized();
    }

    /** 是否被用户拒绝过（拒绝后不再自动弹 Shizuku 授权）。 */
    public static boolean declined() {
        return ShizukuAuth.declined();
    }

    public static boolean installed(Context c) {
        return ShizukuStatus.installed(c);
    }

    /** Shizuku 已安装且服务正在运行（不代表已授权）。 */
    public static boolean available(Context c) {
        return ShizukuStatus.available(c);
    }

    /**
     * 向 Shizuku 发一次授权请求（不看本地判定）。
     * 部分系统把 API_V23 定为安装即授予，checkSelfPermission() 会误报已授权，
     * 只有真正 requestPermission 过，应用才会出现在 Shizuku 的「应用管理」列表里。
     * 已授权时服务端直接回调，不弹窗；未授权才会弹「要允许凚使用 Shizuku 吗？」。
     */
    public static void requestAnyway(Runnable onDone) {
        ShizukuAuth.requestAnyway(onDone);
    }
}
