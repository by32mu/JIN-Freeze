package com.jin.freeze.core;

/** 偏好键集中定义，避免同义键名字面量散落导致读写不一致。 */
public final class PrefKeys {

    private PrefKeys() {
    }

    /** 冻结后保留桌面图标（暂停模式）；写入与读取必须统一用这个常量。 */
    public static final String KEEP_LAUNCHER_ICON = "keep_launcher_icon";

    /** 标签页应用归属 JSON。 */
    public static final String APP_TABS = "app_tabs";

    /** 排序 JSON。 */
    public static final String ORDER = "order";

    /** 隐藏 toast 提示。 */
    public static final String HIDE_TOASTS = "hide_toasts";

    /** 隐藏最近任务。 */
    public static final String HIDE_RECENTS = "hide_recents";

    /** 标签页列表 JSON。 */
    public static final String TABS = "tabs";

    /** 主偏好文件名（冻结列表等）。 */
    public static final String PREFS_FREEZE_LIST = "freeze_list";

    /** 快捷启动偏好文件名。 */
    public static final String PREFS_QUICK_LAUNCH = "quick_launch";

    /** 特权 shell 命令偏好文件名。 */
    public static final String PREFS_SHELL_COMMANDS = "shell_commands";
}