package com.jin.freeze.ui;

import com.jin.freeze.R;
import com.jin.freeze.core.shizuku.ShizukuGate;

import android.widget.LinearLayout;
import android.widget.TextView;

/** Shizuku 特权设置区的构建组件。 */
final class ShizukuSections {

    private ShizukuSections() {
    }

    static void addIfAvailable(FreezeListActivity host, boolean dhizukuCh) {
        if (host.geekMode && !dhizukuCh
                && ShizukuGate.installed(host) && ShizukuGate.authorized()
                && ShizukuGate.available(host)) {
            LinearLayout szBody = host.createVerticalBox();
            TextView szTitle = new TextView(host);
            szTitle.setText("Shizuku特权");
            szTitle.setTextSize(12);
            szTitle.setTextColor(Ui.color(host, R.color.text_primary));
            szTitle.setPadding(0, Ui.dp(host, 12), 0, Ui.dp(host, 2));
            final LinearLayout szHead = host.collapsibleHead(szTitle, szBody,
                    host.KEY_SETTINGS_SZ_COLLAPSED, null, null,
                    R.drawable.ic_qp_shizuku, "冻结走 Shizuku，免 root");
            host.addShizukuZoneSection(szBody);
            // 与 LSPosed / 关联应用等一起归到「特殊功能」分区；
            // 实际顺序由 okPermViews 的登记顺序决定，这里先留引用，等「隐藏应用列表」建好后再登记
            host.szSectionHead = szHead;
            host.szSectionBody = szBody;
        }
    }
}
