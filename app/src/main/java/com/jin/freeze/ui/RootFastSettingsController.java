package com.jin.freeze.ui;

import android.view.View;
import android.widget.LinearLayout;

import com.jin.freeze.core.lsp.SwipeFreeze;

/** RootFlash 专属开关提示文案、控制行收起与策略恢复。 */
final class RootFastSettingsController {
    private final FreezeListActivity __jinHost;

    RootFastSettingsController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    String rootFastBgHint() {
        return __jinHost.rootFastSettingsController.rootFastFeatureHint(__jinHost.lspSettingsController.lspChannelName("后台定时"),
                "退到后台按设定秒数压制；已标记隐藏的应用改为隐藏。");
    }



    String rootFastLockHint() {
        return __jinHost.rootFastSettingsController.rootFastFeatureHint(__jinHost.lspSettingsController.lspChannelName("锁屏"),
                "锁屏计时，亮屏重计，到点后压制；已标记隐藏的应用改为隐藏。");
    }



    String rootFastInstantHint(boolean compat) {
        if (compat) {
            return "「即止(RootFlash)」\n"
                    + "·作用：列表内尚未冻结的应用退到后台后立即停掉，回到前台后可重新打开；\n"
                    + "·只对列表应用生效，名单外的应用和已冻结应用不处理；\n"
                    + "·提示：列表会显示R标识，标识该应用处于即止状态；";
        }
        return "「即停(RootFlash)」\n"
                + "·作用：列表内尚未冻结的应用退到后台后立即冻住进程，回到前台自动解冻；\n"
                + "·只对列表应用生效，名单外的应用和已冻结应用不处理；\n"
                + "·提示：列表会显示R标识，标识该应用处于即停状态；";
    }



    String rootFastSwipeHint() {
        return __jinHost.rootFastSettingsController.rootFastFeatureHint(__jinHost.lspSettingsController.lspChannelName("划卡"),
                "滑动最近任务卡片压制；已标记隐藏的应用改为隐藏。");
    }



    String rootFastFeatureHint(String title, String action) {
        return "「" + title + "」\n"
                + "·作用：" + action + "\n"
                + "·提示：该功能走RootFlash通道，靠Root守护进程执行；";
    }



    String relayToggleHintRootFlash() {
        return "「分享免解冻结应用」\n"
                + "·作用：在系统「打开方式 / 分享」里选择凚，自动解冻匹配的冻结应用并转发；"
                + "用毕退回后台按下方「回冻延时」自动回冻。\n"
                + "·提示：该功能走RootFlash通道，靠Root守护进程执行；";
    }



    void closeRootFastControlRow(LinearLayout row, LinearLayout child) {
        if (row != null) {
            __jinHost.okSetValue(row, "已关闭", null);
        }
        if (child != null) {
            child.setVisibility(View.GONE);
        }
    }



    void saveRootFastPolicyState() {
        __jinHost.prefs().edit()
                .putBoolean("root_fast_restore_swipe", com.jin.freeze.core.auth.root.RootFastLite.swipeEnabled(__jinHost))
                .putBoolean("root_fast_restore_lock", com.jin.freeze.core.auth.root.RootFastLite.lockEnabled(__jinHost))
                .putBoolean("root_fast_restore_bg", com.jin.freeze.core.auth.root.RootFastLite.bgEnabled(__jinHost))
                .putBoolean("root_fast_restore_instant", com.jin.freeze.core.auth.root.RootFastLite.instantStopEnabled(__jinHost))
                .apply();
    }



    void restoreRootFastPolicyState() {
        com.jin.freeze.core.auth.root.RootFastLite.setSwipeEnabled(__jinHost,
                __jinHost.prefs().getBoolean("root_fast_restore_swipe", false));
        com.jin.freeze.core.auth.root.RootFastLite.setLockEnabled(__jinHost,
                __jinHost.prefs().getBoolean("root_fast_restore_lock", false));
        com.jin.freeze.core.auth.root.RootFastLite.setBgEnabled(__jinHost,
                __jinHost.prefs().getBoolean("root_fast_restore_bg", false));
        com.jin.freeze.core.auth.root.RootFastLite.setInstantStopEnabled(__jinHost,
                __jinHost.prefs().getBoolean("root_fast_restore_instant", false));
    }

}
