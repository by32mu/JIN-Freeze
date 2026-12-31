package com.jin.freeze.core.sync;

import android.content.Context;

import com.jin.freeze.JinApp;
import com.jin.freeze.core.lsp.LspConfigSync;
import com.jin.freeze.core.relay.RelayConfig;
import com.jin.freeze.core.auth.root.RootFastLite;
import com.jin.freeze.core.shizuku.ShizukuLite;

/** 冻结名单/分组/开关变化后的统一异步同步触发：LSP 配置、中继、Root 极速守护与 Shizuku。 */
public final class FreezeSync {
    private FreezeSync() {
    }

    /** 后台同步，不阻塞 UI；非 root 直接跳过（Shizuku 是 uid 2000，写不进 /data/system）。 */
    public static void syncAsync(Context context) {
        Context app = context.getApplicationContext();
        // 独立 SYNC 队列：写 hook 配置、中继/极速守护同步在 Motorola 上可能耗时数秒，
        // 不能占 JinApp.IO，否则紧随其后的 reload() 会被堵住，底部冻结图标迟迟不刷新。
        JinApp.SYNC.execute(() -> {
            LspConfigSync.sync(app);
            // 冻结/解冻/开关变化后同步支付宝桥接别名：仅在免解中继开启且支付宝冻结时暴露。
            RelayConfig.sync(app);
            // Root极速通道：名单/分组/开关每次变化都无条件同步给 root 守护，
            // 不再看授权方式或 LSPosed 计划通道判定，避免 RootFlash 守护拿旧配置。
            try {
                RootFastLite.syncBlocking(app);
            } catch (Throwable ignored) {
            }
        });
        // 名单/分组/开关的任何变更都顺带推给 Shizuku 通道（未启用时内部直接跳过）
        ShizukuLite.syncAsync(app);
    }
}
