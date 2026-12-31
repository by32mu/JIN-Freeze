package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspStatus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;

import com.jin.freeze.core.lsp.SwipeFreeze;

/** LSPosed 模块在线 pong 接收：更新状态、收起 RootFlash 特权区并刷新服务点。 */
final class LspStatusReceiver extends BroadcastReceiver {
    private final FreezeListActivity __jinHost;

    LspStatusReceiver(FreezeListActivity host) {
        this.__jinHost = host;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!LspStatus.ACTION_STATUS_PONG.equals(intent.getAction())) {
            return;
        }
        __jinHost.lspUiController.lsposedAlive = true;
        __jinHost.lspUiController.lspModuleActive = true;
        // LSPosed 已激活：RootFlash特权隐藏，并关闭其已开启的功能
        __jinHost.rootFastUiController.disableRootFastFeaturesForLsp();
        // LSPosed 已激活：划卡 / 锁屏 / 后台定时 / 定时任务不再隐藏（即使当前是 RootFlash 通道）
        if (__jinHost.lspUiController.lspHiddenBody != null) {
            __jinHost.lspUiController.lspHiddenBody.setVisibility(View.VISIBLE);
        }
        // 设置页若正开着：直接把 RootFlash特权 区块摘掉（不要 dismiss 重开，
        // 重建会再次发 ping→pong，造成循环重建/点不进设置）。
        if (__jinHost.rootFastUiController.rootFastSectionHead != null && __jinHost.rootFastUiController.rootFastSectionHead.getParent() instanceof ViewGroup) {
            ((ViewGroup) __jinHost.rootFastUiController.rootFastSectionHead.getParent()).removeView(__jinHost.rootFastUiController.rootFastSectionHead);
        }
        if (__jinHost.rootFastUiController.rootFastSectionBody != null && __jinHost.rootFastUiController.rootFastSectionBody.getParent() instanceof ViewGroup) {
            ((ViewGroup) __jinHost.rootFastUiController.rootFastSectionBody.getParent()).removeView(__jinHost.rootFastUiController.rootFastSectionBody);
        }
        Runnable refresh = __jinHost.privTitleRefresh;
        if (refresh != null) {
            refresh.run();
        }
        // 模块在线状态刚变，副标题中间的服务点跟着重刷一次
        __jinHost.updateDianzangSubtitle();
    }
}
