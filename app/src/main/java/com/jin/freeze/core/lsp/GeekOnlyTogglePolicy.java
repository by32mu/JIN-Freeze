package com.jin.freeze.core.lsp;

import static com.jin.freeze.core.lsp.LspFreezePrefs.*;

import android.content.Context;
import android.content.SharedPreferences;

import com.jin.freeze.core.auth.root.RootFastLite;
import com.jin.freeze.core.shizuku.ShizukuLite;
import com.jin.freeze.core.lsp.tomb.TombConfig;

/** 普通模式 / 极客模式切换时，极客专属开关的实际关闭与恢复策略。 */
public final class GeekOnlyTogglePolicy {
    static final String KEY_BACKUP = "geek_only_backup";
    private static final String KEY_RF_SWIPE = "rf_swipe";
    private static final String KEY_RF_LOCK = "rf_lock";
    private static final String KEY_RF_BG = "rf_bg";
    private static final String KEY_RF_INSTANT = "rf_instant";

    private GeekOnlyTogglePolicy() {
    }

    // ---------------- 极客模式专属开关联动（2026-12-07） ----------------
    // 口径（用户要求）：切普通模式时，LSPosed/Shizuku 特权区的极客专属开关
    // 立即实际关闭（不只是藏入口），原状态记在 KEY_BACKUP；
    // 切回极客模式按记忆原样恢复。快面板的条目隐藏走既有 quickPanel 口径，
    // 与这里互不影响；关联应用、冻结暂停互转是纯界面功能，不参与联动。

    /** 切普通模式前预览：当前已开启、切换后会被实际关闭的极客专属功能（按通道分组）。 */
    public static String activeFeatureSummary(Context context) {
        StringBuilder out = new StringBuilder();
        try {
            StringBuilder lsp = new StringBuilder();
            appendFeature(lsp, enabled(context), "划卡压制");
            appendFeature(lsp, lockEnabled(context), "锁屏定时压制");
            appendFeature(lsp, bgFreezeEnabled(context), "后台定时压制");
            appendFeature(lsp, !TombConfig.tombMode(context).isEmpty(), "即停/即止");
            appendFeature(lsp, launcherShowEnabled(context), "桌面始终显示冻结应用");
            appendFeature(lsp, silentOpenEnabled(context), "静默打开置灰图标");
            appendFeature(lsp, linkThawEnabled(context) || jumpThawEnabled(context), "网页免解与无感跳转");
            if (lsp.length() > 0) {
                out.append("· LSPosed：").append(lsp).append('\n');
            }
            StringBuilder sz = new StringBuilder();
            appendFeature(sz, ShizukuLite.enabled(context), "划卡压制");
            appendFeature(sz, ShizukuLite.lockEnabled(context), "锁屏定时压制");
            appendFeature(sz, ShizukuLite.bgEnabled(context), "后台定时压制");
            appendFeature(sz, ShizukuLite.instantStopEnabled(context), "即停/即止");
            if (sz.length() > 0) {
                out.append("· Shizuku：").append(sz).append('\n');
            }
            StringBuilder rf = new StringBuilder();
            appendFeature(rf, RootFastLite.swipeEnabled(context), "划卡压制");
            appendFeature(rf, RootFastLite.lockEnabled(context), "锁屏定时压制");
            appendFeature(rf, RootFastLite.bgEnabled(context), "后台定时压制");
            appendFeature(rf, RootFastLite.instantStopEnabled(context), "即停/即止");
            if (rf.length() > 0) {
                out.append("· RootFlash：").append(rf).append('\n');
            }
        } catch (Exception ignored) {
        }
        return out.toString();
    }

    private static void appendFeature(StringBuilder sb, boolean on, String name) {
        if (!on) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('、');
        }
        sb.append(name);
    }

    /** 切普通模式：记录当前开着的极客专属开关并实际关闭。已有记忆时跳过
     * （普通模式内重复切换不覆盖记忆）；全关着时不留记忆。 */
    public static void suspend(Context context) {
        SharedPreferences sp = prefs(context);
        if (!sp.getString(KEY_BACKUP, "").isEmpty()) {
            return;
        }
        org.json.JSONObject backup = new org.json.JSONObject();
        try {
            if (enabled(context)) {
                backup.put(KEY_ENABLED, true);
            }
            if (lockEnabled(context)) {
                backup.put(KEY_LOCK_ENABLED, true);
            }
            if (bgFreezeEnabled(context)) {
                backup.put(KEY_BG_ENABLED, true);
            }
            String tomb = TombConfig.tombMode(context);
            if (!tomb.isEmpty()) {
                backup.put(TombConfig.KEY_TOMB_MODE, tomb);
            }
            if (launcherShowEnabled(context)) {
                backup.put(KEY_LAUNCHER_SHOW, true);
            }
            if (silentOpenEnabled(context)) {
                backup.put(KEY_SILENT_OPEN, true);
            }
            if (linkThawEnabled(context)) {
                backup.put(KEY_LINK_THAW, true);
            }
            if (jumpThawEnabled(context)) {
                backup.put(KEY_JUMP_THAW, true);
            }
                        if (ShizukuLite.enabled(context)) {
                backup.put(ShizukuLite.KEY_SWIPE, true);
            }
            if (ShizukuLite.lockEnabled(context)) {
                backup.put(ShizukuLite.KEY_LOCK, true);
            }
            if (ShizukuLite.bgEnabled(context)) {
                backup.put(ShizukuLite.KEY_BG, true);
            }
            if (ShizukuLite.instantStopEnabled(context)) {
                backup.put(ShizukuLite.KEY_INSTANT_STOP, true);
            }
            if (RootFastLite.swipeEnabled(context)) {
                backup.put(KEY_RF_SWIPE, true);
            }
            if (RootFastLite.lockEnabled(context)) {
                backup.put(KEY_RF_LOCK, true);
            }
            if (RootFastLite.bgEnabled(context)) {
                backup.put(KEY_RF_BG, true);
            }
            if (RootFastLite.instantStopEnabled(context)) {
                backup.put(KEY_RF_INSTANT, true);
            }
        } catch (Exception ignored) {
        }
        if (backup.length() == 0) {
            return;
        }
        sp.edit()
                .putString(KEY_BACKUP, backup.toString())
                .putBoolean(KEY_ENABLED, false)
                .putBoolean(KEY_LOCK_ENABLED, false)
                .putBoolean(KEY_BG_ENABLED, false)
                .putString(TombConfig.KEY_TOMB_MODE, "")
                .putBoolean(KEY_LAUNCHER_SHOW, false)
                .putBoolean(KEY_SILENT_OPEN, false)
                .putBoolean(KEY_LINK_THAW, false)
                .putBoolean(KEY_JUMP_THAW, false)
                .apply();
        ShizukuLite.setEnabled(context, false);
        ShizukuLite.setLockEnabled(context, false);
        ShizukuLite.setBgEnabled(context, false);
        ShizukuLite.setInstantStopEnabled(context, false);
        RootFastLite.setSwipeEnabled(context, false);
        RootFastLite.setLockEnabled(context, false);
        RootFastLite.setBgEnabled(context, false);
        RootFastLite.setInstantStopEnabled(context, false);
    }

    /** 切回极客模式：按 KEY_BACKUP 原样恢复极客专属开关，然后清空记忆。 */
    public static void restore(Context context) {
        SharedPreferences sp = prefs(context);
        String raw = sp.getString(KEY_BACKUP, "");
        if (raw.isEmpty()) {
            return;
        }
        boolean szChanged = false;
        try {
            org.json.JSONObject backup = new org.json.JSONObject(raw);
            SharedPreferences.Editor ed = sp.edit();
            if (backup.has(KEY_ENABLED)) {
                ed.putBoolean(KEY_ENABLED, backup.getBoolean(KEY_ENABLED));
            }
            if (backup.has(KEY_LOCK_ENABLED)) {
                ed.putBoolean(KEY_LOCK_ENABLED, backup.getBoolean(KEY_LOCK_ENABLED));
            }
            if (backup.has(KEY_BG_ENABLED)) {
                ed.putBoolean(KEY_BG_ENABLED, backup.getBoolean(KEY_BG_ENABLED));
            }
            if (backup.has(TombConfig.KEY_TOMB_MODE)) {
                ed.putString(TombConfig.KEY_TOMB_MODE, backup.getString(TombConfig.KEY_TOMB_MODE));
            }
            if (backup.has(KEY_LAUNCHER_SHOW)) {
                ed.putBoolean(KEY_LAUNCHER_SHOW, backup.getBoolean(KEY_LAUNCHER_SHOW));
            }
            if (backup.has(KEY_SILENT_OPEN)) {
                ed.putBoolean(KEY_SILENT_OPEN, backup.getBoolean(KEY_SILENT_OPEN));
            }
            if (backup.has(KEY_LINK_THAW)) {
                ed.putBoolean(KEY_LINK_THAW, backup.getBoolean(KEY_LINK_THAW));
            }
            if (backup.has(KEY_JUMP_THAW)) {
                ed.putBoolean(KEY_JUMP_THAW, backup.getBoolean(KEY_JUMP_THAW));
            }
                        if (backup.has(ShizukuLite.KEY_SWIPE)) {
                ShizukuLite.setEnabled(context, backup.getBoolean(ShizukuLite.KEY_SWIPE));
                szChanged = true;
            }
            if (backup.has(ShizukuLite.KEY_LOCK)) {
                ShizukuLite.setLockEnabled(context, backup.getBoolean(ShizukuLite.KEY_LOCK));
                szChanged = true;
            }
            if (backup.has(ShizukuLite.KEY_BG)) {
                ShizukuLite.setBgEnabled(context, backup.getBoolean(ShizukuLite.KEY_BG));
                szChanged = true;
            }
            if (backup.has(ShizukuLite.KEY_INSTANT_STOP)) {
                ShizukuLite.setInstantStopEnabled(context, backup.getBoolean(ShizukuLite.KEY_INSTANT_STOP));
                szChanged = true;
            }
            if (backup.has(KEY_RF_SWIPE)) {
                RootFastLite.setSwipeEnabled(context, backup.getBoolean(KEY_RF_SWIPE));
            }
            if (backup.has(KEY_RF_LOCK)) {
                RootFastLite.setLockEnabled(context, backup.getBoolean(KEY_RF_LOCK));
            }
            if (backup.has(KEY_RF_BG)) {
                RootFastLite.setBgEnabled(context, backup.getBoolean(KEY_RF_BG));
            }
            if (backup.has(KEY_RF_INSTANT)) {
                RootFastLite.setInstantStopEnabled(context, backup.getBoolean(KEY_RF_INSTANT));
            }
            ed.remove(KEY_BACKUP).apply();
        } catch (Exception e) {
            // 记忆坏了就丢弃，不留悬挂状态
            sp.edit().remove(KEY_BACKUP).apply();
        }
    }
}
