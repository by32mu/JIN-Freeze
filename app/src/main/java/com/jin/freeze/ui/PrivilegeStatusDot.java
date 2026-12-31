package com.jin.freeze.ui;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.shizuku.ShizukuGate;

/** 首页/列表服务状态圆点中的 Shizuku / Dhizuku 判定组件。 */
final class PrivilegeStatusDot {

    private PrivilegeStatusDot() {
    }

    /** 手动选择 Dhizuku / Shizuku 时的圆点颜色；非这两种模式返回 -1。 */
    static int explicitChannelColor(FreezeListActivity host, String pref) {
        if (AuthMode.DHIZUKU.equals(pref)) {
            if (!DhizukuGate.installed(host)) {
                return FreezeListActivity.DOT_RED;
            }
            return DhizukuGate.authorized(host)
                    ? FreezeListActivity.DOT_GREEN : FreezeListActivity.DOT_YELLOW;
        }
        if (AuthMode.SHIZUKU.equals(pref)) {
            if (!ShizukuGate.installed(host)) {
                return FreezeListActivity.DOT_RED;
            }
            return ShizukuGate.authorized()
                    && ShizukuGate.available(host)
                    ? FreezeListActivity.DOT_GREEN : FreezeListActivity.DOT_YELLOW;
        }
        return -1;
    }

    static boolean shizukuInstalled(FreezeListActivity host) {
        return ShizukuGate.installed(host);
    }

    static boolean shizukuAvailable(FreezeListActivity host) {
        return ShizukuGate.available(host);
    }
}
