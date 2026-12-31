package com.jin.freeze.ui;

import android.view.View;
import android.widget.LinearLayout;

import com.jin.freeze.core.lsp.SwipeFreeze;

/** LSPosed 专属开关提示文案与控制行收起。 */
final class LspSettingsController {
    private final FreezeListActivity __jinHost;

    LspSettingsController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    String lspBgHint() {
        return __jinHost.lspSettingsController.lspFeatureHint(__jinHost.lspSettingsController.lspChannelName("后台定时"),
                "退到后台按设定秒数压制；已标记隐藏的应用改为隐藏。");
    }



    String lspLockHint() {
        return __jinHost.lspSettingsController.lspFeatureHint(__jinHost.lspSettingsController.lspChannelName("锁屏"),
                "锁屏计时，亮屏重计，到点后压制；已标记隐藏的应用改为隐藏。");
    }



    String lspSilentHint() {
        return __jinHost.lspSettingsController.lspFeatureHint("静默打开置灰图标",
                "使用暂停模式的用户，可以直接打开置灰图标，无需二次确认。");
    }



    String lspSwipeHint() {
        return __jinHost.lspSettingsController.lspFeatureHint(__jinHost.lspSettingsController.lspChannelName("划卡"),
                "滑动最近任务卡片压制；已标记隐藏的应用改为隐藏。");
    }



    String lspFeatureHint(String title, String action) {
        return "「" + title + "」\n"
                + "·作用：" + action + "\n"
                + "·提示：该功能走LSPosed通道，在系统内执行；";
    }



    String lspLauncherShowHint() {
        return "「桌面始终显示冻结应用」\n"
                + "·作用：冻结后，图标不会消失，可以直接在桌面进行打开；\n"
                + "·说明：部分设备重启图标会消失，一键解禁在一键压制即可。\n"
                + "·提示：当前适配设备不多，如果未生效，请反馈，需要适配；";
    }

    String lspBlockFrozenNotifyHint() {
        return "「禁止系统唤起冻结通知」\n"
                + "·作用：冻结应用期间，拦截系统推送或应用自身重新挂出的通知；\n"
                + "·说明：按冻结/暂停状态实时判断，解冻后恢复正常通知；\n"
                + "·提示：仅走 LSPosed 特权，不新增常驻服务或轮询；";
    }



    String lspAutoJumpHint() {
        return __jinHost.lspSettingsController.lspFeatureHint("网页免解与无感跳转",
                "网页、口令、消息卡片可直接唤起冻结应用（如夸克链接唤起冻结中的夸克），"
                        + "应用之间跳转也会自动临时唤醒被冻结应用（如购物软件拉起支付宝），"
                        + "凚创建的快捷方式 / 磁贴也能直接打开冻结应用；"
                        + "用毕退回后台按下方「回冻延时」自动回冻，设为不回冻则用完保持解冻；需激活 LSPosed 模块。");
    }



    String relayToggleHintLsp() {
        return __jinHost.rootFastSettingsController.relayToggleHintRootFlash();
    }



    void closeLspControlRow(LinearLayout row, LinearLayout child) {
        if (row != null) {
            __jinHost.okSetValue(row, "已关闭", null);
        }
        if (child != null) {
            child.setVisibility(View.GONE);
        }
    }



    String lspChannelName(String base) {
        return __jinHost.channelActionName(base);
    }
}
