package com.jin.freeze.ui;

import com.jin.freeze.core.auth.root.RootFastLite;

/** RootFlash 前台保活、同步与停止的宿主生命周期入口。 */
final class RootFastLifecycleController {
    private final FreezeListActivity __jinHost;

    RootFastLifecycleController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void onForeground() {
        RootFastLite.setForegroundKeepAlive(__jinHost, true);
    }

    void onBackground() {
        RootFastLite.setForegroundKeepAlive(__jinHost, false);
    }

    void sync() {
        RootFastLite.syncAsync(__jinHost);
    }

    void stop() {
        RootFastLite.stopAsync();
    }
}
