package com.jin.freeze.ui;

import android.view.View;

/** 判断设置页节点是否属于 LSPosed / Shizuku / RootFlash 特权滑块区；特权滑块保持原样式，不做统一字号。 */
final class PrivilegedSliderPolicy {
    private PrivilegedSliderPolicy() {
    }

    static boolean isPrivileged(FreezeListActivity host, View v, boolean inherited) {
        return inherited
                || v == host.lspUiController.lspSectionBody
                || v == host.szSectionBody
                || v == host.rootFastUiController.rootFastSectionBody;
    }
}