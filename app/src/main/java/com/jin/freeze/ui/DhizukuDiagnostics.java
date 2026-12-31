package com.jin.freeze.ui;

import android.os.Build;

import com.jin.freeze.core.dhizuku.DhizukuGate;

/** Dhizuku 自检诊断行组件。 */
final class DhizukuDiagnostics {

    private DhizukuDiagnostics() {
    }

    static String line(FreezeListActivity host) {
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("已安装=").append(DhizukuGate.installed(host));
            sb.append("，服务可连=").append(DhizukuGate.available(host));
            sb.append("，已授权=").append(DhizukuGate.authorized(host));
            sb.append("，可走暂停/隐藏(only)=").append(DhizukuGate.only(host));
            sb.append("，API+委托可用(>=8.0)=")
                    .append(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O);
        } catch (Throwable t) {
            sb.append("读取失败=").append(t.getClass().getSimpleName());
        }
        return sb.toString();
    }
}
