package com.jin.freeze.core.lsp;

import android.content.Context;

import com.jin.freeze.core.PrivShell;

/** 划卡冻结（LSPosed 模块）的应用侧实现：分组模型与跨进程通知入口。 */
public final class SwipeFreeze {

    /** 分组：id 稳定，name 只用于显示（改名不会影响已勾选的过滤）。 */
    public static final class Tag {
        public final String id;
        public final String name;

        Tag(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private SwipeFreeze() {
    }

    /**
     * 通知 RootFlash / Shizuku 常驻进程：某个冻结应用刚由凚的快捷方式 / 磁贴中转解冻并启动，
     * 交给它按「快捷方式回冻」延时托管；目标退到后台后再自动回冻。
     */
    public static void notifyShortcutThawed(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String safe = pkg.replaceAll("[^A-Za-z0-9._@-]", "");
        if (safe.isEmpty()) {
            return;
        }
        // root 模式两条路径都能写；Shizuku 模式只能写 /data/local/tmp，写失败静默忽略。
        PrivShell.exec("mkdir -p /data/system/jin_fast /data/local/tmp/jin_lite 2>/dev/null; "
                + "(echo " + safe + " > /data/system/jin_fast/shortcut_req) 2>/dev/null; "
                + "(echo " + safe + " > /data/local/tmp/jin_lite/shortcut_req) 2>/dev/null", 5);
    }

    public static boolean hasRoot() {
        return PrivShell.mode() == PrivShell.Mode.ROOT;
    }
}
