package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;

import java.util.HashSet;
import java.util.Set;

/** 即停Lite 解冻次数提示：检测、弹窗与加入不执行即停名单。 */
final class TombThawAlertController {
    private static final int THAW_ALERT_THRESHOLD = 10;
    private static final String KEY_THAW_IGNORE = "thaw_alert_ignored";
    private static final long THAW_ALERT_WINDOW_MS = 30L * 60L * 1000L;

    private final FreezeListActivity __jinHost;

    TombThawAlertController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void checkThawAlert() {
        boolean tombOn = !TombConfig.tombMode(__jinHost).isEmpty();
        boolean rootInstantOn = com.jin.freeze.core.auth.root.RootFlashInstantStop
                .effectiveEnabled(__jinHost);
        boolean shizukuInstantOn = com.jin.freeze.core.shizuku.ShizukuInstantStop
                .effectiveEnabled(__jinHost);
        boolean instantOn = rootInstantOn || shizukuInstantOn;
        if (__jinHost.tombLiteController.thawAlertShown || (!tombOn && !instantOn)) {
            return;
        }
        final boolean readLsp = tombOn;
        final boolean readRootInstant = rootInstantOn;
        final boolean readShizukuInstant = shizukuInstantOn;
        __jinHost.tombLiteController.thawAlertShown = true;
        final Set<String> listed = __jinHost.pkgs();
        final Set<String> exempt = TombConfig.tombExemptKeys(__jinHost);
        final Set<String> ignored = new HashSet<>(
                __jinHost.prefs().getStringSet(KEY_THAW_IGNORE, new HashSet<>()));
        final long now = System.currentTimeMillis();
        JinApp.IO.execute(() -> {
            StringBuilder all = new StringBuilder();
            if (readLsp) {
                PrivShell.Result result = PrivShell.exec(
                        "cat /data/system/jin_thaw_stats.json 2>/dev/null", 10);
                String text = result == null || result.out == null ? "" : result.out;
                all.append(text).append('\n');
            }
            if (readRootInstant) {
                PrivShell.Result result = PrivShell.exec(
                        "cat /data/system/jin_fast/instant_stop_stats.json 2>/dev/null", 10);
                String text = result == null || result.out == null ? "" : result.out;
                all.append(shizukuStatsToLines(text)).append('\n');
            }
            if (readShizukuInstant) {
                PrivShell.Result result = PrivShell.exec(
                        "cat /data/local/tmp/jin_lite/instant_stop_stats.json 2>/dev/null", 10);
                String text = result == null || result.out == null ? "" : result.out;
                all.append(shizukuStatsToLines(text)).append('\n');
            }
            String[] best = autoOpt745_2(all.toString(), listed, exempt, ignored, now);
            if (best == null) {
                return;
            }
            final String key = best[0];
            final String pkg = best[1];
            final int userId = Integer.parseInt(best[2]);
            final int count = Integer.parseInt(best[3]);

            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                if (!canShowThawAlertOutsidePanel()) {
                    // 半屏已展开：上方没有「半屏外」的位置，这次不弹，收起后再提示
                    __jinHost.tombLiteController.thawAlertShown = false;
                    return;
                }
                showThawAlert(pkg, userId, key, count);
            });
        });
    }



    boolean canShowThawAlertOutsidePanel() {
        if (!__jinHost.panelMode) {
            return true;
        }
        View panel = __jinHost.findViewById(R.id.panel);
        if (panel == null || panel.getHeight() <= 0) {
            return false;
        }
        // 只看面板上方剩余空间：默认半屏上方约半屏高，能放下就贴在上方显示；
        // 面板被拖高（展开）后上方放不下，这次不弹。
        int[] loc = new int[2];
        panel.getLocationOnScreen(loc);
        int freeTop = loc[1] - __jinHost.statusBarHeightPx();
        return freeTop >= Ui.dp(__jinHost, 150);
    }



/** 提示正文固定；样式、宽度与字号对齐「未授权」弹窗，正按钮加入即停豁免，负按钮清计数重新测算。 */
    void showThawAlert(String pkg, int userId, String key, int count) {
        final android.app.Dialog dialog = new android.app.Dialog(__jinHost);
        Object[] __autoOut_autoOpt692_0 = new Object[2];
        autoOpt692_0(dialog, pkg, __autoOut_autoOpt692_0);
        LinearLayout root = (LinearLayout) __autoOut_autoOpt692_0[0];
        TextView message = (TextView) __autoOut_autoOpt692_0[1];
        message.setText("该应用被系统解冻次数过多，为了不影响功耗，请把该应用添加到不执行即停列表。");
        message.setTextSize(11);
        message.setLineSpacing(Ui.dp(__jinHost, 2), 1f);
        message.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        LinearLayout.LayoutParams messageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        messageLp.topMargin = Ui.dp(__jinHost, 7);
        root.addView(message, messageLp);

        LinearLayout actions = __jinHost.createHorizontalBox();
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        TextView ignore = new TextView(__jinHost);
        ignore.setText("忽略且重新测算");
        ignore.setTextSize(12);
        autoOpt655_2(dialog, ignore, key);

        TextView add = new TextView(__jinHost);
        add.setText("加入不执行即停");
        add.setTextSize(12);
        add.setTypeface(null, android.graphics.Typeface.BOLD);
        add.setTextColor(Ui.color(__jinHost, R.color.blue));
        autoOpt662_2(actions, add, dialog, ignore, pkg, root, userId);
        refactorStep579(dialog, root);
        __jinHost.applySettingsSurfaceAlpha(dialog);
    }



/** 写入同一份「不执行即停」名单：实例键给 UI，落盘键给模块（主用户是纯包名）。 */
    void addThawExempt(String pkg, int userId) {
        Set<String> set = TombConfig.tombExemptKeys(__jinHost);
        set.add(FreezeListActivity.instanceKey(pkg, userId));
        set.add(FreezeListActivity.storageKey(pkg, userId));
        TombConfig.setTombExemptKeys(__jinHost, set);
        FreezeSync.syncAsync(__jinHost);
        __jinHost.rebindCells();
        __jinHost.tombLiteController.refreshTombSetSummary(false);
    }




    void autoOpt692_0(final android.app.Dialog dialog, final String pkg, final Object[] __autoOut_autoOpt692_0) {
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        // 规矩：点空白处不关弹窗，只认按钮 / 返回手势（用户 15:54）
        dialog.setCanceledOnTouchOutside(false);

        LinearLayout root = __jinHost.createVerticalBox();
        int padH = Ui.dp(__jinHost, 15);
        root.setPadding(padH, Ui.dp(__jinHost, 13), padH, Ui.dp(__jinHost, 4));

        TextView title = new TextView(__jinHost);
        title.setText(__jinHost.labelFor(pkg) + " 解冻次数过多");
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView message = new TextView(__jinHost);
        __autoOut_autoOpt692_0[0] = root;
        __autoOut_autoOpt692_0[1] = message;
    }








    void autoOpt655_2(final android.app.Dialog dialog, final TextView ignore, final String key) {
        ignore.setTypeface(null, android.graphics.Typeface.BOLD);
        ignore.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        ignore.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        ignore.setPadding(Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 9), 0, Ui.dp(__jinHost, 7));
        ignore.setOnClickListener(v -> {
            // 清掉模块内存计数和落盘记录，从头累计；之后再达到阈值才会再弹
            TombConfig.clearThawStats(__jinHost, key);
            if (com.jin.freeze.core.auth.root.RootFlashInstantStop.switchOn(__jinHost)) {
                final String clearKey = key;
                JinApp.IO.execute(() -> com.jin.freeze.core.auth.root.RootFlashInstantStop
                        .clearThawStats(__jinHost, clearKey));
            }
            if (com.jin.freeze.core.shizuku.ShizukuInstantStop.switchOn(__jinHost)) {
                final String clearKey = key;
                JinApp.IO.execute(() -> com.jin.freeze.core.shizuku.ShizukuInstantStop
                        .clearThawStats(__jinHost, clearKey));
            }
            __jinHost.toast("已清除解冻计数，重新测算");
            dialog.dismiss();
        });
    }




    void autoOpt662_2(final LinearLayout actions, final TextView add, final android.app.Dialog dialog, final TextView ignore, final String pkg, final LinearLayout root, final int userId) {
        autoOpt650_1(actions, add, dialog, ignore, pkg, userId);

        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = Ui.dp(__jinHost, 2);
        root.addView(actions, actionsLp);

        // 与未授权框同款：显式 WRAP_CONTENT，避免被 FrameLayout 默认 MATCH_PARENT 撑成整屏高
        dialog.setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }




    void autoOpt650_1(final LinearLayout actions, final TextView add, final android.app.Dialog dialog, final TextView ignore, final String pkg, final int userId) {
        add.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        add.setPadding(Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 9), Ui.dp(__jinHost, 12), Ui.dp(__jinHost, 7));
        add.setOnClickListener(v -> {
            addThawExempt(pkg, userId);
            __jinHost.toast("已加入不执行即停：" + __jinHost.labelFor(pkg));
            dialog.dismiss();
        });

        actions.addView(add, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        actions.addView(ignore, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }




    void refactorStep579(final android.app.Dialog dialog, LinearLayout root) {
int insetDp = 98;
Ui.roundDialog(dialog, root, insetDp);
dialog.setOnShowListener(d -> Ui.roundDialog(dialog, root, insetDp));
dialog.show();
android.view.Window window = dialog.getWindow();
if (window != null) {
    // 二级弹窗遮罩统一到长按图标弹窗口径（0.42 / 液态 0.12），并补状态栏反色
    __jinHost.dimDialogLikeSheet(dialog);
    if (__jinHost.panelMode) {
        // 半屏：贴到面板外的上方，避免压在面板内容上
        window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        android.view.WindowManager.LayoutParams lp = window.getAttributes();
        lp.y = __jinHost.statusBarHeightPx() + Ui.dp(__jinHost, 16);
        window.setAttributes(lp);
    } else {
        window.setGravity(Gravity.CENTER);
    }
}
    }




    String[] autoOpt745_2(String text, Set<String> listed, Set<String> exempt, Set<String> ignored, long now) {
        String bestKey = null;
        String bestPkg = null;
        int bestUser = 0;
        int bestCount = 0;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("boot=") || line.startsWith("updated=")) {
                continue;
            }
            String[] parts = line.split("\\|", 5);
            if (parts.length < 5) {
                continue;
            }
            String key = parts[0].trim();
            String pkg = FreezeListActivity.packagePart(key);
            int userId = FreezeListActivity.userIdPart(key);
            if (!listed.contains(FreezeListActivity.storageKey(pkg, userId)) && !listed.contains(pkg)) {
                continue;
            }
            if (exempt.contains(key) || exempt.contains(pkg)
                    || exempt.contains(FreezeListActivity.instanceKey(pkg, userId))) {
                continue;
            }
            if (ignored.contains(key) || ignored.contains(pkg)) {
                continue;
            }
            Object[] __autoOptOut = new Object[1];
            autoOpt681_4(now, parts, __autoOptOut);
            int count = ((Integer) __autoOptOut[0]).intValue();
            if (count > bestCount) {
                bestCount = count;
                bestKey = key;
                bestPkg = pkg;
                bestUser = userId;
            }
        }
        if (bestKey == null || bestCount < THAW_ALERT_THRESHOLD) {
            return null;
        }
        return new String[]{bestKey, bestPkg, String.valueOf(bestUser), String.valueOf(bestCount)};
    }



    /** 即停(Shizuku) 的 JSON 统计转成与模块相同的 key|pkg|user|0|时间戳 行格式，复用同一套筛选。 */
    private static String shizukuStatsToLines(String json) {
        StringBuilder sb = new StringBuilder();
        if (json == null || json.trim().isEmpty()) {
            return "";
        }
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            org.json.JSONObject stats = root.optJSONObject("stats");
            if (stats == null) {
                return "";
            }
            java.util.Iterator<String> it = stats.keys();
            while (it.hasNext()) {
                String key = it.next();
                org.json.JSONArray arr = stats.optJSONArray(key);
                if (key == null || key.isEmpty() || arr == null || arr.length() == 0) {
                    continue;
                }
                String pkg = FreezeListActivity.packagePart(key);
                int userId = FreezeListActivity.userIdPart(key);
                sb.append(key).append('|').append(pkg).append('|').append(userId).append("|0|");
                for (int i = 0; i < arr.length(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(arr.optLong(i, 0L));
                }
                sb.append('\n');
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    void autoOpt681_4(final long now, final String[] parts, final Object[] __autoOptOut) {
        int count = 0;
        for (String stamp : parts[4].split(",")) {
            try {
                if (now - Long.parseLong(stamp.trim()) <= THAW_ALERT_WINDOW_MS) {
                    count++;
                }
            } catch (NumberFormatException ignoredStamp) {
            }
        }
        __autoOptOut[0] = count;
    }



}
