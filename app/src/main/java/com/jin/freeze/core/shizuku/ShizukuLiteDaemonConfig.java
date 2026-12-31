package com.jin.freeze.core.shizuku;

import android.content.Context;

import com.jin.freeze.core.CompanionPairs;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.FreezeProtect;
import com.jin.freeze.core.PlanStore;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.relay.RelayConfig;

import java.util.Set;

/** ShizukuLite 守护进程配置文件写入组件。 */
final class ShizukuLiteDaemonConfig {

    private ShizukuLiteDaemonConfig() {
    }

    /** 写入成功返回空串，失败返回错误说明。 */
    static String write(Context app, Set<String> swipe, Set<String> lock,
            Set<String> bg, Set<String> whitelist, Set<String> hidden,
            boolean swipeOn, boolean lockOn, boolean bgOn,
            int delay, int bgDelay, boolean suspend,
            boolean lockUnfreeze, int lockUnfreezeDelay,
            Set<String> unfreeze, boolean instantOn, Set<String> instantTargets) {
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("swipe", new org.json.JSONArray(swipe));
            root.put("lock", new org.json.JSONArray(lock));
            root.put("unfreeze", new org.json.JSONArray(unfreeze));
            root.put("bg", new org.json.JSONArray(bg));
            root.put("white", new org.json.JSONArray(whitelist));
            root.put("hidden", new org.json.JSONArray(hidden));
            root.put("instantOn", instantOn);
            root.put("instantTargets", new org.json.JSONArray(instantTargets));
            root.put("swipeOn", swipeOn);
            root.put("lockOn", lockOn);
            root.put("bgOn", bgOn);
            root.put("delay", delay);
            root.put("bgDelay", bgDelay);
            root.put("lockUnfreeze", lockUnfreeze);
            root.put("lockUnfreezeDelay", lockUnfreezeDelay);
            root.put("suspend", suspend);
            root.put("protectCharging", FreezeProtect.chargingEnabled(app));
            root.put("protectNotify", FreezeProtect.notifyEnabled(app));
            root.put("protectForeground", FreezeProtect.foregroundEnabled(app));
            try {
                root.put("protectExtra", new org.json.JSONObject(FreezeProtect.extraJson(app)));
            } catch (Throwable ignored) {
            }
            try {
                root.put("pairs", new org.json.JSONObject(CompanionPairs.json(app)));
            } catch (Throwable ignored) {
            }
            root.put("relayOn", RelayConfig.isEnabled(app));
            root.put("jumpOn", RelayConfig.relayJumpEnabled(app));
            root.put("relayRefreeze", RelayConfig.relayRefreezeSeconds(app));
            root.put("shortcutOn", RelayConfig.relayJumpEnabled(app));
            root.put("shortcutRefreeze", RelayConfig.relayRefreezeSeconds(app));
            root.put("relayExceptions", new org.json.JSONArray());
            root.put("frozen", new org.json.JSONArray(FreezeListStore.keys(app)));
            // 计划任务：到点由守护进程自己执行，不依赖凚 App 进程存活
            root.put("plans", PlanStore.liteJson(app));
            String b64 = android.util.Base64.encodeToString(
                    root.toString().getBytes("UTF-8"), android.util.Base64.NO_WRAP);
            PrivShell.exec("mkdir -p /data/local/tmp/jin_lite && echo " + b64
                    + " | base64 -d > /data/local/tmp/jin_lite/config.json", 8);
            return "";
        } catch (Throwable t) {
            return "写守护配置失败:" + t;
        }
    }
}
