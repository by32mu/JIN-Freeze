package com.jin.freeze.core;

import android.content.Context;
import android.os.BatteryManager;


/**
 * 电池信息（快面板「设备电量」小卡）：只读 /sys/class/power_supply/battery 与 BatteryManager，
 * 不做任何写入。移植搞机助手首页「设备数据-电量」的口径，命令由凚自己的 PrivShell 执行
 * （root 优先、Shizuku 兜底）。
 */
public final class BatteryRepo {

    private static final String NODE = "/sys/class/power_supply/battery/";

    /** 循环次数缓存：sysfs 只有 root 读得到，走特权通道读一次缓存 30 秒（读不到则 60 秒后再试）。 */
    private static volatile long cycleCountCache = -1;
    private static volatile long cycleCountAt;



    public static final class Info {
        public boolean ok;
        public String error;
        public int capacity = -1;
        public long voltageUv;
        /** 内核原始值（µA），带符号：充电为负、放电为正，展示符号另行处理。 */
        public long currentUa;
        /** 功率（µW），优先 power_now，没有则电压×电流。 */
        public long powerUw;
        public long tempTenths;
        public long chargeFull = -1;
        public long chargeCounter = -1;
        /** 电池循环次数（sysfs 有就显示，没有就是 -1）。 */
        public long cycleCount = -1;
        /** 是否在充电（含充满）：未充电时功率显示成负数，表示在放电。 */
        public boolean charging;


        public double tempC() {
            return tempTenths / 10.0;
        }


        public double voltageV() {
            return voltageUv / 1_000_000.0;
        }


        public double powerW() {
            return Math.abs(powerUw) / 1_000_000.0;
        }

    }

    private BatteryRepo() {
    }

    /**
     * 三层取值，先便宜后贵：
     * ① 公开接口（BatteryManager + ACTION_BATTERY_CHANGED）：任何权限都没有也能拿到
     *    电压 / 电池温度 / 当前容量（charge_counter）/ 电流 / 电量百分比，功率由电压×电流算；
     * ② 直接读 /sys/class/power_supply 与 /sys/class/thermal（应用 uid 能读到的就读，不启进程）；
     * ③ 还缺 CPU 温度才动用 root / Shizuku 通道，只跑一条 thermal 命令。
     * 这样 Shizuku 模式（甚至两条通道都没授权）也能正常显示这一卡。
     */
    public static Info read(Context context) {
        Info info = new Info();
        fillFromPublic(context, info);
        fillFromSysfs(info);
        // 2026-12-11 用户口径：卡片不再显示 CPU 温度，这一卡就完全走公开接口 + 直接读节点，
        // 不再为它起 root / Shizuku 进程（3 秒一帧也是零开销）
        fillCycleCount(info);
        finish(info);
        return info;
    }

    /** ① 公开接口：零权限可用，任何机型都有。 */
    private static void fillFromPublic(Context context, Info info) {
        try {
            android.content.Intent it = context.registerReceiver(null,
                    new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            if (it != null) {
                int t = it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
                if (t > 0) {
                    info.tempTenths = t;
                }
                int v = it.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
                if (v > 0) {
                    info.voltageUv = v * 1000L;      // mV → µV
                }
                int status = it.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                info.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                        || status == BatteryManager.BATTERY_STATUS_FULL;
                int level = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = it.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0) {
                    info.capacity = Math.round(level * 100f / scale);
                }
            }
        } catch (Throwable ignored) {
        }
        BatteryManager bm = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        if (bm == null) {
            return;
        }
        try {
            if (info.capacity < 0) {
                int cap = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                if (cap >= 0) {
                    info.capacity = cap;
                }
            }
            long counter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            if (counter > 0 && info.chargeCounter <= 0) {
                info.chargeCounter = counter;         // µAh
            }
            long cur = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (cur != 0 && info.currentUa == 0) {
                info.currentUa = normCurrentMicro(cur, info.voltageUv);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 电流单位归一：部分 ROM 的 BATTERY_PROPERTY_CURRENT_NOW 给的是 mA 不是 µA。
     * 用「电压×电流」的功率是否落在手机合理区间来判断，比按数值大小硬猜稳。
     */
    private static long normCurrentMicro(long raw, long voltageUv) {
        long abs = Math.abs(raw);
        if (abs == 0) {
            return 0;
        }
        if (voltageUv <= 0) {
            return abs >= 20000 ? raw : raw * 1000;
        }
        double asMicro = Math.abs(voltageUv * (double) abs) / 1_000_000_000_000.0;         // 当 µA：瓦
        double asMilli = Math.abs(voltageUv * (double) abs * 1000) / 1_000_000_000_000.0; // 当 mA：瓦
        if (asMicro >= 0.03 && asMicro <= 60) {
            return raw;
        }
        if (asMilli >= 0.03 && asMilli <= 60) {
            return raw * 1000;
        }
        return raw;
    }

    /** ② 直接读节点：应用 uid 读得到就用，读不到就跳过（不启 shell、不报错）。 */
    private static void fillFromSysfs(Info info) {
        if (info.tempTenths <= 0) {
            info.tempTenths = readNodeLong(NODE + "temp", 0);
        }
        if (info.voltageUv <= 0) {
            info.voltageUv = readNodeLong(NODE + "voltage_now", 0);
        }
        if (info.currentUa == 0) {
            info.currentUa = readNodeLong(NODE + "current_now", 0);
        }
        if (info.powerUw <= 0) {
            info.powerUw = readNodeLong(NODE + "power_now", 0);
        }
        if (info.capacity < 0) {
            info.capacity = (int) readNodeLong(NODE + "capacity", -1);
        }
        if (info.chargeCounter <= 0) {
            info.chargeCounter = readNodeLong(NODE + "charge_counter", -1);
        }
        if (info.chargeFull <= 0) {
            info.chargeFull = readNodeLong(NODE + "charge_full", -1);
        }
        if (info.cycleCount <= 0) {
            // 循环次数：多数机型只暴露在 battery / bms 的 cycle_count 上，读不到就留 -1 显示「—」
            long cyc = readNodeLong(NODE + "cycle_count", -1);
            if (cyc <= 0) {
                cyc = readNodeLong("/sys/class/power_supply/bms/cycle_count", -1);
            }
            info.cycleCount = cyc;
        }
    }

    private static long readNodeLong(String path, long def) {
        java.io.BufferedReader br = null;
        try {
            br = new java.io.BufferedReader(new java.io.FileReader(path));
            String line = br.readLine();
            if (line == null) {
                return def;
            }
            line = line.trim();
            return line.isEmpty() ? def : Long.parseLong(line);
        } catch (Throwable e) {
            return def;
        } finally {
            if (br != null) {
                try {
                    br.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }


    /**
     * 循环次数兜底：`battery/cycle_count` 在本机是 root-only（应用/普通 shell 都读不到），
     * 所以先用直接读的结果，读不到再让 root / Shizuku 通道读一次，成功缓存 30 秒、失败 60 秒后再试。
     * 两条通道都没有时完全不发起调用（不白白起进程）。
     */
    private static void fillCycleCount(Info info) {
        if (info.cycleCount > 0) {
            cycleCountCache = info.cycleCount;
            cycleCountAt = android.os.SystemClock.uptimeMillis();
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        long ttl = cycleCountCache > 0 ? 30000 : 60000;
        if (cycleCountAt > 0 && now - cycleCountAt < ttl) {
            info.cycleCount = cycleCountCache;
            return;
        }
        if (PrivShell.peek() == PrivShell.Mode.NONE) {
            return;      // 明确没有特权通道：保持 -1，界面显示「—」（peek 为 null 时试一次，顺便探测）
        }
        try {
            PrivShell.Result r = PrivShell.exec("cat " + NODE + "cycle_count 2>/dev/null", 4);
            if (r != null && r.out != null) {
                String text = r.out.trim();
                if (!text.isEmpty()) {
                    long v = Long.parseLong(text.split("\n")[0].trim());
                    if (v > 0 && v < 100000) {
                        cycleCountCache = v;
                        info.cycleCount = v;
                        cycleCountAt = now;
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        cycleCountCache = -1;
        cycleCountAt = now;
    }

    /** 收口：功率靠电压×电流补、满充靠「当前容量 ÷ 电量百分比」估。 */
    private static void finish(Info info) {
        if (info.powerUw <= 0 && info.voltageUv > 0 && info.currentUa != 0) {
            info.powerUw = Math.abs(info.voltageUv * info.currentUa) / 1_000_000L;
        }
        if (info.chargeFull <= 0 && info.chargeCounter > 0 && info.capacity > 0) {
            // 没有 charge_full 权限时（Shizuku / 无特权）：当前容量按百分比反推满充，与别家一致
            info.chargeFull = info.chargeCounter * 100L / info.capacity;
        }
        info.ok = info.capacity >= 0 || info.voltageUv > 0 || info.tempTenths > 0;
        if (!info.ok) {
            info.error = "读取电池数据失败";
        }
    }





}