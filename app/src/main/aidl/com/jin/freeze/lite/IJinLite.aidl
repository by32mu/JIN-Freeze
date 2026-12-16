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
            boolean useSuspend) = 1;

    /** 服务自检：监听器注册情况、三套名单条数、最近一次事件。 */
    String status() = 2;

    /** 冻结保护：充电中 / 有通知时跳过本次冻结。 */
    void syncProtect(boolean blockCharging, boolean blockNotify) = 3;

    /**
     * 计划任务（定时冻结 / 定时解冻）。
     * plansJson 为 JSON 数组，每项：id / action(freeze|unfreeze) / keys(已解析好的实例键) /
     * repeat(once|daily|weekly) / h / m / y / mo / d / wd / enabled。
     * 由本服务每秒 tick 比对到点直接执行，不依赖凚 App 进程存活。
     */
    void syncPlans(in String plansJson) = 4;
}
