// 凚 Shizuku UserService：shell(uid 2000) 进程里的划卡/锁屏/后台定时冻结配置通道。
package com.jin.freeze.lite;

interface IJinLite {
    /**
     * 同步冻结配置。
     * swipePkgs / lockPkgs / bgPkgs 是实例键（主用户纯包名，分身 pkg@uid）；
     * whitelist 里的键任何情况下都不冻结。
     */
    void syncConfig(in String[] swipePkgs, in String[] lockPkgs, in String[] bgPkgs,
            in String[] whitelist, in String[] hiddenPkgs,
            boolean swipeEnabled, boolean lockEnabled, boolean bgEnabled,
            int lockDelaySeconds, int bgDelaySeconds,
            boolean useSuspend, boolean lockUnfreezeEnabled,
            int lockUnfreezeDelaySeconds, in String[] unfreezePkgs) = 1;

    /** 服务自检：监听器注册情况、三套名单条数、最近一次事件。 */
    String status() = 2;

    /** 冻结保护：充电中 / 有通知 / 正在前台时跳过本次冻结。 */
    void syncProtect(boolean blockCharging, boolean blockNotify, boolean blockForeground) = 3;

    /**
     * 计划任务（定时冻结 / 定时解冻）。
     * plansJson 为 JSON 数组，每项：id / action(freeze|unfreeze) / keys(已解析好的实例键) /
     * repeat(once|daily|weekly) / h / m / y / mo / d / wd / enabled。
     * 由本服务每秒 tick 比对到点直接执行，不依赖凚 App 进程存活。
     */
    void syncPlans(in String plansJson) = 4;

    /**
     * 免解中转（Root/Shizuku 常驻进程侧兜底）：
     * 应用间显式组件跳转（如拼多多 → 支付宝支付页）无法靠隐式中继 Activity 接住，
     * 由常驻进程监听任务栈，调用方进入前台时先解冻对应冻结目标，离开后回冻。
     * relayExceptions 是桥接例外包名；frozenPkgs 是当前冻结名单（实例键）。
     */
    void syncRelay(boolean relayEnabled, in String[] relayExceptions,
            in String[] frozenPkgs, int refreezeSeconds) = 5;

    /** RootFlash / Shizuku 无感跳转总开关：开=全部冻结应用可跳转，关=不预解冻。 */
    void syncJump(boolean enabled) = 6;

    /** 列表点击极速解冻：在常驻服务进程内直接 Binder 调 IPackageManager 撤暂停+启用。 */
    String fastUnfreeze(in String pkg, int userId) = 7;

    /** 主副应用关联：pairsJson 为 {"主键":["副键"...]}，主应用到前台时自动解冻副应用。 */
    void syncPairs(in String pairsJson) = 8;

    /** 当前前台信息（JSON）：cur / lastReal / visible，供「忽略前台应用」判断。 */
    String foregroundInfo() = 9;

    /** 扩展压制保护开关（JSON）：窗口可见/音乐/通话/铃声/录音/相机/VPN/无障碍/输入法/自动填充。 */
    void syncProtectExtra(in String json) = 10;

    /**
     * 快捷方式免解打开（RootFlash / Shizuku）：凚创建的快捷方式 / 磁贴解冻并启动目标后，
     * 按 refreezeSeconds（-1 不回冻 / 0 立即 / 1-300 秒）在目标退后台时自动回冻。
     */
    void syncShortcut(boolean enabled, int refreezeSeconds) = 11;

    /** 即停(Shizuku)：只对列表内尚未冻结、且已解析命中的主用户包生效。 */
    void syncInstantStop(boolean enabled, in String[] targetPkgs) = 12;

    /** 从凚列表点击打开前，同步撤掉该包的即停进程冻结；未处于即停则返回 skip。 */
    String thawInstant(in String pkg, int userId) = 13;

    /** 清除某个实例键的系统解冻计数（对应「忽略且重新测算」）。 */
    void clearInstantThawStats(in String key) = 14;
}
