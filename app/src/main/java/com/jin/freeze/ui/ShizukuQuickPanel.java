package com.jin.freeze.ui;

import com.jin.freeze.core.shizuku.ShizukuLite;

/** 快面板 Shizuku 专属开关组件（划卡 / 锁屏 / 后台定时）。 */
final class ShizukuQuickPanel {

    private ShizukuQuickPanel() {
    }

    static boolean isId(String id) {
        return "sz_swipe".equals(id) || "sz_lock".equals(id) || "sz_bg".equals(id)
                || "sz_instant".equals(id);
    }

    static boolean apply(FreezeListActivity host, String id, boolean on) {
        switch (id) {
            case "sz_swipe":
                ShizukuLite.setEnabled(host, on);
                ShizukuLite.syncAsync(host);
                return true;
            case "sz_lock":
                ShizukuLite.setLockEnabled(host, on);
                ShizukuLite.syncAsync(host);
                return true;
            case "sz_bg":
                ShizukuLite.setBgEnabled(host, on);
                ShizukuLite.syncAsync(host);
                return true;
            case "sz_instant":
                ShizukuLite.setInstantStopEnabled(host, on);
                host.rebindCells();
                ShizukuLite.syncAsync(host);
                return true;
            default:
                return false;
        }
    }

    static Boolean state(FreezeListActivity host, String id) {
        switch (id) {
            case "sz_swipe":
                return ShizukuLite.enabled(host);
            case "sz_lock":
                return ShizukuLite.lockEnabled(host);
            case "sz_bg":
                return ShizukuLite.bgEnabled(host);
            case "sz_instant":
                return ShizukuLite.instantStopEnabled(host);
            default:
                return null;
        }
    }

    static String text(FreezeListActivity host, String id) {
        switch (id) {
            case "sz_swipe":
                return host.channelActionName("划卡");
            case "sz_lock":
                return host.channelActionName("锁屏");
            case "sz_bg":
                return host.channelActionName("后台定时");
            case "sz_instant":
                return com.jin.freeze.core.shizuku.ShizukuInstantStop.compatMode(host)
                        ? "即止" : "即停";
            default:
                return null;
        }
    }

    static boolean available(FreezeListActivity host) {
        return host.shizukuZoneAvailable();
    }
}
