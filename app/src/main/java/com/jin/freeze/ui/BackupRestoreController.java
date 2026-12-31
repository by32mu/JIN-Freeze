package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.jin.freeze.R;
import com.jin.freeze.JinApp;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.lsp.SwipeFreeze;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import com.jin.freeze.core.auth.root.RootFastLite;

final class BackupRestoreController {
    private final FreezeListActivity __jinHost;
    BackupRestoreController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }
    void restoreStatusBarIcons() {
        __jinHost.introIconsLight = false;
        __jinHost.statusIconsController().setAppearanceLightStatusBars(!__jinHost.nightMode());
    }

    void scheduleOwnSnapshotPurge(long delayMs) {
        final int taskId = __jinHost.getTaskId();
        __jinHost.main.postDelayed(() -> com.jin.freeze.JinApp.PREVIEW.execute(() -> __jinHost.purgeOwnTaskSnapshot(taskId)), delayMs);
    }

    String decodeBackupText(String raw) {
        if (raw == null || !raw.startsWith(__jinHost.BACKUP_TEXT_PREFIX)) {
            return null;
        }
        return __jinHost.decodeDeflated(raw.substring(__jinHost.BACKUP_TEXT_PREFIX.length()));
    }

    void restoreScrollAnchor() {
        if (!__jinHost.anchorPending || __jinHost.grid == null || __jinHost.gridAdapter == null) {
            return;
        }
        __jinHost.applyAnchorScroll(0);
    }

    int backupAutomationCount() {
        int n = 0;
        for (String key : __jinHost.BACKUP_AUTOMATION_KEYS) {
            if (__jinHost.prefs().contains(key)) {
                n++;
            }
        }
        return n;
    }

    int backupSettingCount() {
        int n = 0;
        for (String key : __jinHost.prefs().getAll().keySet()) {
            if (__jinHost.ownSettingKey(key)) {
                n++;
            }
        }
        return n;
    }

    String encodeBackupText(String json) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            DeflaterOutputStream out = new DeflaterOutputStream(bos, new Deflater(9));
            out.write(json.getBytes("UTF-8"));
            out.close();
            return __jinHost.BACKUP_TEXT_PREFIX + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    void restoreSettingsVisibility(View v) {
        if (v == null) return;
        Integer saved = __jinHost.settingsVisibilityBackup.get(v);
        v.setVisibility(saved == null ? View.VISIBLE : saved);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                __jinHost.restoreSettingsVisibility(g.getChildAt(i));
            }
        }
    }

    StringBuilder buildRestoreSourceDesc(JSONObject data, String source) {
        StringBuilder desc = new StringBuilder("来源：").append(source);
        String created = data.optString("createdAt", "");
        String ver = data.optString("appVersion", "");
        if (!created.isEmpty()) {
            desc.append("\n备份时间：").append(created);
        }
        if (!ver.isEmpty()) {
            desc.append("  ·  版本 ").append(ver);
        }
        return desc;
    }

    JSONObject buildBackupSettingsSection() throws Exception {
            JSONObject settings = new JSONObject();
            for (Map.Entry<String, ?> en : __jinHost.prefs().getAll().entrySet()) {
                if (!__jinHost.ownSettingKey(en.getKey())) {
                    continue;
                }
                JSONObject one = __jinHost.typedPrefValue(en.getValue());
                if (one != null) {
                    settings.put(en.getKey(), one);
                }
            }
        return settings;
    }

    JSONObject buildBackupShortcutsSection() throws Exception {
            // 桌面快捷方式：只记录备份时确实固定在桌面的包名，恢复时补桌面缺失的
            JSONArray scArr = new JSONArray();
            List<String> pinned = new ArrayList<>(ShortcutPin.pinnedPackages(__jinHost));
            Collections.sort(pinned);
            for (String p : pinned) {
                scArr.put(p);
            }
            JSONObject shortcuts = new JSONObject();
            shortcuts.put("count", scArr.length());
            shortcuts.put("pkgs", scArr);
        return shortcuts;
    }

    JSONObject buildBackupWhitelistSection() throws Exception {
            // 列表白名单：单独成段，恢复时可以只恢复它
            List<String> whiteKeys = new ArrayList<>(__jinHost.whitelistSet());
            Collections.sort(whiteKeys);
            JSONArray whiteArr = new JSONArray();
            for (String k : whiteKeys) {
                whiteArr.put(k);
            }
            JSONObject whitelist = new JSONObject();
            whitelist.put("count", whiteArr.length());
            whitelist.put("keys", whiteArr);
        return whitelist;
    }

    void restoreWindowBlurAfterUnlock() {
        __jinHost.getWindow().getDecorView().postDelayed(() -> {
            if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                return;
            }
            __jinHost.blurPausedForUnlock = false;
            if (__jinHost.panelMode) {
                __jinHost.applyBackdropStrength();
            } else {
                __jinHost.applyWindowBackdrop();
            }
        }, 1200);
    }

    int backupQuickLaunchCount() {
        int n = 0;
        SharedPreferences qp = __jinHost.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_QUICK_LAUNCH, __jinHost.MODE_PRIVATE);
        for (String key : qp.getAll().keySet()) {
            if (__jinHost.ownQuickLaunchKey(key)) {
                n++;
            }
        }
        String shell = __jinHost.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_SHELL_COMMANDS, __jinHost.MODE_PRIVATE).getString("list", "");
        if (shell != null && !shell.trim().isEmpty() && !"[]".equals(shell.trim())) {
            n++;
        }
        return n;
    }

    JSONObject buildBackupPairsSection() throws Exception {
            // 主副应用关联：单独成段，恢复时可以只恢复它
            JSONArray pairArr = new JSONArray();
            for (FreezeListActivity.Pair p : __jinHost.allPairs()) {
                JSONObject one = new JSONObject();
                one.put("main", p.main);
                one.put("sub", p.sub);
                one.put("enabled", p.enabled);
                pairArr.put(one);
            }
            JSONObject pairs = new JSONObject();
            pairs.put("count", pairArr.length());
            pairs.put("items", pairArr);
        return pairs;
    }

    List<FreezeListActivity.Item> dockItemsSnapshot() {
        List<FreezeListActivity.Item> out = new ArrayList<>();
        if (!__jinHost.showUnfrozenRecents) {
            return out;
        }
        Set<String> added = new HashSet<>();
        __jinHost.autoOpt736_0(added, out);
        return out;
    }

    void restoreTabAfterUiRecreate() {
        // 切深浅重建后回到原分组页：currentTabId 是实例字段，不补回来就落回默认分组
        if (__jinHost.uiRestoreTabId != null) {
            final String wantTab = __jinHost.uiRestoreTabId;
            __jinHost.uiRestoreTabId = null;
            FreezeListActivity.Tab restoreTab = __jinHost.findTab(wantTab);
            if (restoreTab != null && restoreTab.visible && !wantTab.equals(__jinHost.currentTabId)) {
                __jinHost.currentTabId = wantTab;
                __jinHost.rememberCurrentTab(__jinHost.currentTabId);
                __jinHost.renderTabBar();
                __jinHost.render();
            }
        }
    }

    List<File> collectBackupFiles() {
        List<File> files = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        File external = android.os.Environment.getExternalStorageDirectory();
        File[] dirs = {
                __jinHost.backupDir(),
                new File("/storage/emulated/0/Download/凚/备份"),
                new File("/storage/emulated/0/Download/凚"),
                new File("/storage/emulated/0/凚/备份"),
                new File(external, "Download/凚/备份"),
                new File(external, "凚/备份")
        };
        for (File dir : dirs) {
            __jinHost.autoOpt729_0(dir, files, seen);
        }
        return files;
    }

    void restoreEmptyStateAfterOnboarding() {
        if (!__jinHost.onboardingHidesEmpty) {
            return;
        }
        __jinHost.onboardingHidesEmpty = false;
        boolean wanted = __jinHost.onboardingEmptyWanted;
        __jinHost.onboardingEmptyWanted = false;
        if (wanted && __jinHost.emptyState != null) {
            // 等卡片这帧收掉再亮，避免空态和卡片同帧重叠
            __jinHost.emptyState.post(() -> {
                if (!__jinHost.onboardingHidesEmpty && __jinHost.emptyState != null
                        && __jinHost.emptyState.getVisibility() != View.GONE) {
                    __jinHost.setEmptyStateShown(true);
                }
            });
        }
    }

    JSONObject buildBackupAutomationSection() throws Exception {
            // 自动化特权：开关 + 分组 + 延时单独成段，恢复时可单独勾选
            JSONObject autoItems = new JSONObject();
            Map<String, ?> all = __jinHost.prefs().getAll();
            int autoN = 0;
            for (String key : __jinHost.BACKUP_AUTOMATION_KEYS) {
                if (!all.containsKey(key)) {
                    continue;
                }
                JSONObject one = __jinHost.typedPrefValue(all.get(key));
                if (one != null) {
                    autoItems.put(key, one);
                    autoN++;
                }
            }
            JSONObject automation = new JSONObject();
            automation.put("count", autoN);
            automation.put("items", autoItems);
        return automation;
    }

    void importBackupUri(final Uri uri) {
        JinApp.IO.execute(() -> {
            String text = null;
            String err = null;
            try {
                java.io.InputStream in = __jinHost.getContentResolver().openInputStream(uri);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                }
                in.close();
                text = new String(bo.toByteArray(), "UTF-8");
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            __jinHost.finishReadBackup(text, err, __jinHost.displayNameOf(uri));
        });
    }

    JSONObject parseBackup(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            JSONObject o = new JSONObject(raw.trim());
            if (!__jinHost.BACKUP_FORMAT.equals(o.optString("format"))) {
                return null;
            }
            if (o.optInt("version", 0) > __jinHost.BACKUP_VERSION) {
                return null;
            }
            if (o.optJSONObject("freeze") == null && o.optJSONObject("settings") == null) {
                return null;
            }
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    void restoreSearchFocusAfterUiRecreate() {
        // 搜索框焦点与键盘：只补文字会让「搜到一半」变成键盘收起、输入中断
        final boolean wasSearchFocused = __jinHost.uiRestoreSearchFocus;
        __jinHost.uiRestoreSearchFocus = false;
        if (wasSearchFocused && !__jinHost.settingsReopenPending) {
            __jinHost.getWindow().getDecorView().postDelayed(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed() || __jinHost.search == null) {
                    return;
                }
                __jinHost.search.requestFocus();
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager)
                                __jinHost.getSystemService(__jinHost.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(__jinHost.search,
                            android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                }
            }, 260);
        }
    }

    void showBackup() {
        final String json = __jinHost.buildBackupJson();
        if (json == null) {
            __jinHost.toast("备份内容生成失败");
            return;
        }
        Object[] __autoOut_autoOpt693_4 = new Object[11];
        __jinHost.autoOpt693_4(json, __autoOut_autoOpt693_4);
        final int listCount = ((Integer) __autoOut_autoOpt693_4[0]).intValue();
        final int hiddenCount = ((Integer) __autoOut_autoOpt693_4[1]).intValue();
        final int settingCount = ((Integer) __autoOut_autoOpt693_4[2]).intValue();
        final int shortcutCount = ((Integer) __autoOut_autoOpt693_4[3]).intValue();
        final int whiteCount = ((Integer) __autoOut_autoOpt693_4[4]).intValue();
        final int pairCount = ((Integer) __autoOut_autoOpt693_4[5]).intValue();
        final int quickCount = ((Integer) __autoOut_autoOpt693_4[6]).intValue();
        final int autoCount = ((Integer) __autoOut_autoOpt693_4[7]).intValue();
        final AlertDialog[] ref = (AlertDialog[]) __autoOut_autoOpt693_4[8];
        LinearLayout content = (LinearLayout) __autoOut_autoOpt693_4[9];
        LinearLayout optFile = (LinearLayout) __autoOut_autoOpt693_4[10];
        __jinHost.autoOpt707_3(autoCount, content, hiddenCount, json, listCount, optFile, pairCount, quickCount, ref, settingCount, shortcutCount, whiteCount);
        __jinHost.trackInfoDialog(ref[0], "backup");
    }

    JSONObject parseAnyBackup(String text) {
        JSONObject o = __jinHost.parseBackup(text);
        if (o != null) {
            return o;
        }
        if (text == null) {
            return null;
        }
        try {
            JSONObject loose = new JSONObject(text.trim());
            if (loose.optJSONObject("freeze") == null
                    && loose.optJSONObject("settings") == null) {
                return null;
            }
            loose.put("format", __jinHost.BACKUP_FORMAT);
            if (!loose.has("version")) {
                loose.put("version", __jinHost.BACKUP_VERSION);
            }
            return loose;
        } catch (Exception ignored) {
        }
        return __jinHost.parseLegacyText(text);
    }

    void restoreModeOnboardingAfterRecreate() {
        if (__jinHost.modeOnboardingUiStep != 0 && !__jinHost.modeOnboardingShown) {
            final int step = __jinHost.modeOnboardingUiStep;
            final boolean offerIcon = __jinHost.modeOnboardingUiOfferIcon;
            __jinHost.getWindow().getDecorView().post(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                // step3（欢迎/功能介绍）时功能模式已落盘，不能因这个 key 把第三张卡片吞掉
                if (step != 3 && __jinHost.prefs().getBoolean(__jinHost.KEY_GEEK_MODE_CHOSEN, false)) {
                    __jinHost.modeOnboardingUiStep = 0;
                    return;
                }
                if (step == 1) {
                    __jinHost.showModeOnboardingCard(offerIcon);
                } else if (step == 2) {
                    __jinHost.showIconModeOnboardingCard();
                } else if (step == 3) {
                    __jinHost.showWelcomeOnboardingCard();
                }
            });
        }
    }

    JSONObject buildBackupQuickLaunchSection() throws Exception {
            // 快捷方式配置：quick_launch（快捷方式列表 / 自身快捷 / 磁贴 / 快捷目标）+ 自定义 Shell 指令
            JSONObject qlPrefs = new JSONObject();
            SharedPreferences qp = __jinHost.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_QUICK_LAUNCH, __jinHost.MODE_PRIVATE);
            for (Map.Entry<String, ?> en : qp.getAll().entrySet()) {
                if (!__jinHost.ownQuickLaunchKey(en.getKey())) {
                    continue;
                }
                JSONObject one = __jinHost.typedPrefValue(en.getValue());
                if (one != null) {
                    qlPrefs.put(en.getKey(), one);
                }
            }
            String shellRaw = __jinHost.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_SHELL_COMMANDS, __jinHost.MODE_PRIVATE)
                    .getString("list", "");
            if (shellRaw == null) {
                shellRaw = "";
            }
            boolean hasShell = !shellRaw.trim().isEmpty() && !"[]".equals(shellRaw.trim());
            JSONObject quicklaunch = new JSONObject();
            quicklaunch.put("count", qlPrefs.length() + (hasShell ? 1 : 0));
            quicklaunch.put("prefs", qlPrefs);
            quicklaunch.put("shell_commands", shellRaw);
        return quicklaunch;
    }

    void showRestorePaste() {
        EditText input = new EditText(__jinHost);
        input.setHint("粘贴 " + __jinHost.BACKUP_TEXT_PREFIX + " 开头的备份串；旧版备份文本（[用户应用]…）也能直接粘");
        input.setTextSize(12);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(6);
        input.setMaxLines(12);
        input.setBackground(null);
        input.setPadding(0, Ui.dp(__jinHost, 4), 0, Ui.dp(__jinHost, 4));
        android.widget.ScrollView sv = new android.widget.ScrollView(__jinHost);
        sv.addView(input);
        Object[] __autoOut_autoOpt704_3 = new Object[1];
        __jinHost.autoOpt704_3(input, sv, __autoOut_autoOpt704_3);
        final AlertDialog pasteCard = (AlertDialog) __autoOut_autoOpt704_3[0];
        // 打开即拉起输入法：先给窗口设 ALWAYS_VISIBLE，再用两段延时兜底——慢机 / 第三方 ROM
        // 上弹窗窗口还没拿到焦点时 showSoftInput 会被系统直接忽略，一次调用不够
        if (pasteCard != null && pasteCard.getWindow() != null) {
            pasteCard.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        __jinHost.raiseImeDelayed(input, 120);
        __jinHost.raiseImeDelayed(input, 420);
    }

    int writeBackupPairs(JSONObject pairs) {
        // 名单是唯一依据：主或副不在当前清单里的关联不再恢复
        Set<String> live = __jinHost.pkgs();
        List<FreezeListActivity.Pair> list = new ArrayList<>();
        JSONArray arr = pairs == null ? null : pairs.optJSONArray("items");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject one = arr.optJSONObject(i);
                if (one == null) {
                    continue;
                }
                String main = one.optString("main", "");
                String sub = one.optString("sub", "");
                if (main.isEmpty() || sub.isEmpty() || main.equals(sub)) {
                    continue;
                }
                if (!live.contains(main) || !live.contains(sub)) {
                    continue;
                }
                list.add(new FreezeListActivity.Pair(main, sub, one.optBoolean("enabled", true)));
            }
        }
        __jinHost.persistPairs(list);
        return list.size();
    }

    int writeBackupSettings(JSONObject settings) {
        if (settings == null) {
            return 0;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        int n = 0;
        Iterator<String> it = settings.keys();
        while (it.hasNext()) {
            String key = it.next();
            // 新备份把白名单/主副关联单独成段；旧备份里它们还在 settings 段，这里照样兼容写回
            if (!__jinHost.ownSettingKey(key)
                    && !__jinHost.KEY_WHITELIST.equals(key) && !__jinHost.KEY_SUB_PAIRS.equals(key)) {
                continue;
            }
            JSONObject one = settings.optJSONObject(key);
            if (one == null) {
                continue;
            }
            if (__jinHost.writeTypedPref(e, key, one)) {
                n++;
            }
        }
        e.apply();
        return n;
    }

    int restoreRomLockedSuspended(List<String> failedPkgs, List<String> onlyPauseOut) {
            // ROM 不让 shell 停用的系统应用：补回暂停（保持冻结），不再计入失败名单。
            // 补不回暂停的说明它已经被放行，那是真失败，留在名单里报出来。
            int romLocked = 0;
            if (!failedPkgs.isEmpty()) {
                List<String> restorable = new ArrayList<>();
                for (String pkg : failedPkgs) {
                    if (pkg != null && !pkg.isEmpty() && !pkg.contains("@")) {
                        restorable.add(pkg);
                    }
                }
                if (!restorable.isEmpty()) {
                    Set<String> back = __jinHost.resuspendQuiet(restorable);
                    List<String> locked = new ArrayList<>();
                    for (String pkg : restorable) {
                        if (back.contains(pkg)) {
                            failedPkgs.remove(pkg);
                            locked.add(pkg);
                            romLocked++;
                            if (onlyPauseOut != null) onlyPauseOut.add(pkg);
                        }
                    }
                    if (!locked.isEmpty()) __jinHost.autoOpt728_0(locked, romLocked);
                }
            }
        return romLocked;
    }

    void restoreBatchProgressUiAfterRecreate() {
        if (__jinHost.working && __jinHost.batchStartStamp > 0
                && android.os.SystemClock.uptimeMillis() - __jinHost.batchStartStamp > 60000) {
            __jinHost.finishWorking();
        }
        if (__jinHost.working) {
            final String progress = __jinHost.batchProgressText;
            __jinHost.getWindow().getDecorView().post(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                if (progress != null && __jinHost.count != null) {
                    __jinHost.count.setText(progress);
                }
                __jinHost.startFreezeSpin();
                __jinHost.render();
            });
        } else if (__jinHost.batchDoneStamp > __jinHost.createdStamp) {
            // 上一轮刚跑完（或跑完的瞬间被重建）：补一次刷新，图标与计数别停在中间态
            __jinHost.batchDoneStamp = 0;
            __jinHost.getWindow().getDecorView().post(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                    __jinHost.render();
                }
            });
        }
    }

    void restoreHiddenKeys(JSONArray arr, Set<String> keys, Set<String> list) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            String key = arr.optString(i, "").trim();
            if (key.isEmpty()) {
                continue;
            }
            int uid = __jinHost.userIdPart(key);
            if (uid != 0) {
                // 分身按对应 user 判断；查不到时宁可直接写入，交给 reload 兜底
                if (Boolean.FALSE.equals(__jinHost.cloneInstalled(__jinHost.packagePart(key), uid))) {
                    continue;
                }
            } else {
                try {
                    __jinHost.getPackageManager().getApplicationInfo(__jinHost.packagePart(key),
                            PackageManager.MATCH_UNINSTALLED_PACKAGES);
                } catch (Exception e) {
                    continue;
                }
            }
            keys.add(key);
            list.add(key);
        }
    }

    void restorePageModesAfterRecreate() {
        // 切深浅色重建后恢复页面级临时状态：多选（含已选应用）、移除模式、移动模式。
        // 这些状态只活在内存里，不恢复就会表现为「一切深浅，多选/移除/移动全没了」。
        final boolean wantSelect = __jinHost.uiRestoreSelectMode;
        final List<String> wantSel = __jinHost.uiRestoreSelectPkgs;
        final boolean wantEditMode = __jinHost.uiRestoreEditMode;
        final boolean wantEditUnfreeze = __jinHost.uiRestoreEditUnfreeze;
        final boolean wantMoveMode = __jinHost.uiRestoreMoveMode;
        __jinHost.uiRestoreSelectMode = false;
        __jinHost.autoOpt691_0(wantEditMode, wantEditUnfreeze, wantMoveMode);
        if (wantSelect) {
            __jinHost.selectMode = true;
            __jinHost.selectedPkgs.clear();
            if (wantSel != null) {
                __jinHost.selectedPkgs.addAll(wantSel);
            }
            __jinHost.getWindow().getDecorView().post(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed() || !__jinHost.selectMode) {
                    return;
                }
                // 列表可能还在异步刷新：等一帧再补圈/补顶部图标条/换底部按钮
                __jinHost.refreshAllCellSelection();
                __jinHost.updateSelectHint();
                __jinHost.refreshSelectStrip();
                __jinHost.updateFabDone();
            });
        }
    }

    int writeBackupQuickLaunch(JSONObject quicklaunch) {
        if (quicklaunch == null) {
            return -1;
        }
        JSONObject qlPrefs = quicklaunch.optJSONObject("prefs");
        if (qlPrefs == null) {
            return -1;
        }
        SharedPreferences.Editor qe = __jinHost.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_QUICK_LAUNCH, __jinHost.MODE_PRIVATE).edit();
        qe.clear();
        int n = 0;
        Iterator<String> it = qlPrefs.keys();
        while (it.hasNext()) {
            String key = it.next();
            if (!__jinHost.ownQuickLaunchKey(key)) {
                continue;
            }
            JSONObject one = qlPrefs.optJSONObject(key);
            if (__jinHost.writeTypedPref(qe, key, one)) {
                n++;
            }
        }
        qe.apply();
        String shellRaw = quicklaunch.optString("shell_commands", "");
        SharedPreferences.Editor se = __jinHost.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_SHELL_COMMANDS, __jinHost.MODE_PRIVATE).edit();
        if (shellRaw == null || shellRaw.trim().isEmpty() || "[]".equals(shellRaw.trim())) {
            se.remove("list");
        } else {
            se.putString("list", shellRaw);
            n++;
        }
        se.apply();
        return n;
    }

    FreezeListActivity.BackupRestoreCounts countBackupRestore(JSONObject data) {
        FreezeListActivity.BackupRestoreCounts c = new FreezeListActivity.BackupRestoreCounts();
        JSONObject freeze = data.optJSONObject("freeze");
        if (freeze != null) {
            JSONArray arr = freeze.optJSONArray("pkgs");
            c.listCount = arr == null ? freeze.optInt("count", 0) : arr.length();
        }
        JSONObject settings = data.optJSONObject("settings");
        c.setCount = settings == null ? 0 : settings.length();
        JSONObject shortcuts = data.optJSONObject("shortcuts");
        if (shortcuts != null) {
            JSONArray arr = shortcuts.optJSONArray("pkgs");
            c.shortcutCount = arr == null ? shortcuts.optInt("count", 0) : arr.length();
        }
        JSONObject whitelist = data.optJSONObject("whitelist");
        if (whitelist != null) {
            JSONArray arr = whitelist.optJSONArray("keys");
            c.whiteCount = arr == null ? whitelist.optInt("count", 0) : arr.length();
        }
        JSONObject pairsObj = data.optJSONObject("pairs");
        if (pairsObj != null) {
            JSONArray arr = pairsObj.optJSONArray("items");
            c.pairCount = arr == null ? pairsObj.optInt("count", 0) : arr.length();
        }
        JSONObject hiddenObj = data.optJSONObject("hidden");
        if (hiddenObj != null) {
            JSONArray arr = hiddenObj.optJSONArray("keys");
            c.hiddenCount = arr == null ? hiddenObj.optInt("count", 0) : arr.length();
        }
        JSONObject quickObj = data.optJSONObject("quicklaunch");
        c.quickCount = quickObj == null ? 0 : quickObj.optInt("count", 0);
        JSONObject autoObj = data.optJSONObject("automation");
        c.autoCount = autoObj == null ? 0 : autoObj.optInt("count", 0);
        return c;
    }

    JSONObject buildBackupFreezeSection() throws Exception {
            Set<String> cur = __jinHost.pkgs();
            Set<String> put = new HashSet<>();
            JSONArray pkgsArr = new JSONArray();
            for (FreezeListActivity.Item it : __jinHost.items) {
                // 隐藏应用不进备份：恢复时它们仍应保持隐藏，不能把隐藏状态写进冻结列表
                if (cur.contains(it.pkg) && !it.hidden && put.add(it.pkg)) {
                    pkgsArr.put(it.pkg);
                }
            }
            for (String p : cur) {
                if (__jinHost.hiddenKnown.contains(p)) {
                    continue;
                }
                if (put.add(p)) {
                    pkgsArr.put(p);
                }
            }
            JSONArray orderArr = new JSONArray();
            for (String p : __jinHost.savedOrder()) {
                if (__jinHost.hiddenKnown.contains(p)) {
                    continue;
                }
                orderArr.put(p);
            }
            JSONObject freeze = new JSONObject();
            freeze.put("count", pkgsArr.length());
            freeze.put("pkgs", pkgsArr);
            freeze.put("order", orderArr);
            freeze.put("custom_order", __jinHost.customOrder());
            freeze.put("app_tabs", __jinHost.prefs().getString(__jinHost.KEY_APP_TABS, "{}"));
            freeze.put("tabs", __jinHost.prefs().getString(__jinHost.KEY_TABS, ""));
            freeze.put("current_tab", __jinHost.prefs().getString(__jinHost.KEY_CURRENT_TAB, ""));
            freeze.put("default_tab", __jinHost.prefs().getString(__jinHost.KEY_DEFAULT_TAB, ""));
            freeze.put("tab_bar_hidden", __jinHost.prefs().getBoolean(__jinHost.KEY_HIDE_TAB_ROW, false));
        return freeze;
    }

    int restoreShortcutPkgs(JSONArray arr) {
        if (arr == null || arr.length() == 0) {
            return 0;
        }
        Set<String> pinned = ShortcutPin.pinnedPackages(__jinHost);
        android.content.pm.PackageManager pm = __jinHost.getPackageManager();
        List<String> todo = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            String pkg = arr.optString(i, "").trim();
            if (pkg.isEmpty() || pinned.contains(pkg)) {
                continue;
            }
            // 实例键（pkg@999）不能直接喂给 PackageManager，先取纯包名再查
            String pure = __jinHost.packagePart(pkg);
            if (pure.isEmpty()) {
                continue;
            }
            int userId = __jinHost.userIdPart(pkg);
            if (userId != 0) {
                // 分身装在自己的用户空间里，PackageManager 查不到，按 user 判断；查不到也照常排队
                if (Boolean.FALSE.equals(__jinHost.cloneInstalled(pure, userId))) {
                    continue;
                }
            } else {
                try {
                    pm.getApplicationInfo(pure,
                            android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
                } catch (Exception e) {
                    continue;
                }
            }
            todo.add(pkg);
        }
        if (!todo.isEmpty()) {
            ShortcutPin.pinAll(__jinHost, todo, null);
        }
        return todo.size();
    }

    void applyRestore(JSONObject data, int mode) {
        Object[] __autoOut_autoOpt682_0 = new Object[12];
        __jinHost.autoOpt682_0(mode, __autoOut_autoOpt682_0);
        boolean doSettings = ((Boolean) __autoOut_autoOpt682_0[0]).booleanValue();
        boolean doFreeze = ((Boolean) __autoOut_autoOpt682_0[1]).booleanValue();
        boolean doShortcuts = ((Boolean) __autoOut_autoOpt682_0[2]).booleanValue();
        boolean doWhitelist = ((Boolean) __autoOut_autoOpt682_0[3]).booleanValue();
        boolean doPairs = ((Boolean) __autoOut_autoOpt682_0[4]).booleanValue();
        boolean doHidden = ((Boolean) __autoOut_autoOpt682_0[5]).booleanValue();
        boolean doAutomation = ((Boolean) __autoOut_autoOpt682_0[6]).booleanValue();
        boolean doQuickLaunch = ((Boolean) __autoOut_autoOpt682_0[7]).booleanValue();
        int setCount = ((Integer) __autoOut_autoOpt682_0[8]).intValue();
        int listCount = ((Integer) __autoOut_autoOpt682_0[9]).intValue();
        int missing = ((Integer) __autoOut_autoOpt682_0[10]).intValue();
        int hiddenRestoreSkipped = ((Integer) __autoOut_autoOpt682_0[11]).intValue();
        Object[] __autoOut_autoOpt682_1 = new Object[9];
        __jinHost.autoOpt682_1(__autoOut_autoOpt682_1);
        int hiddenCount = ((Integer) __autoOut_autoOpt682_1[0]).intValue();
        int shortcutTotal = ((Integer) __autoOut_autoOpt682_1[1]).intValue();
        int shortcutRequested = ((Integer) __autoOut_autoOpt682_1[2]).intValue();
        int whiteCount = ((Integer) __autoOut_autoOpt682_1[3]).intValue();
        int pairCount = ((Integer) __autoOut_autoOpt682_1[4]).intValue();
        int autoCount = ((Integer) __autoOut_autoOpt682_1[5]).intValue();
        int quickCount = ((Integer) __autoOut_autoOpt682_1[6]).intValue();
        boolean plansRestored = ((Boolean) __autoOut_autoOpt682_1[7]).booleanValue();
        int planCount = ((Integer) __autoOut_autoOpt682_1[8]).intValue();
        int[] __r = __jinHost.autoOpt747_0(data, setCount, autoCount, quickCount, plansRestored ? 1 : 0, planCount, doSettings, doAutomation, doQuickLaunch);
        setCount = __r[0]; plansRestored = __r[1] != 0; planCount = __r[2]; autoCount = __r[3]; quickCount = __r[4];
        if (doFreeze) {
            int[] r = __jinHost.writeBackupFreeze(data.optJSONObject("freeze"));
            listCount = r[0];
            missing = r[1];
            hiddenRestoreSkipped = r.length > 2 ? r[2] : 0;
        }
        // 隐藏段放在冻结列表之后：它会把隐藏应用收回名单，白名单裁剪才能看到它们
        if (doHidden) {
            hiddenCount = __jinHost.writeBackupHidden(data.optJSONObject("hidden"));
        }
        int[] __e = __jinHost.autoOpt747_1(data, whiteCount, pairCount, shortcutTotal, shortcutRequested, doWhitelist, doPairs, doShortcuts);
        whiteCount = __e[0]; pairCount = __e[1]; shortcutTotal = __e[2]; shortcutRequested = __e[3];
        __jinHost.refactorStep588(doSettings, doFreeze, doShortcuts, doWhitelist, doPairs, doHidden, doAutomation, doQuickLaunch, setCount, listCount, missing, hiddenRestoreSkipped, hiddenCount, shortcutTotal, shortcutRequested, whiteCount, pairCount, autoCount, quickCount, plansRestored, planCount);
    }

    static void putString(SharedPreferences.Editor e, JSONObject o, String src, String key) {
        if (o.has(src) && !o.isNull(src)) {
            e.putString(key, o.optString(src, ""));
        }
    }

    static boolean isRuntimeSettingKey(String key) {
        if (key == null) {
            return false;
        }
        return key.startsWith("diag_") || "last_channel".equals(key)
                || "last_auth_word".equals(key) || "lsp_framework_present".equals(key)
                || "purge_task_snapshot".equals(key)
                || "shortcut_sig".equals(key) || key.startsWith("hint_dismiss_")
                || key.startsWith("root_fast_restore_");
    }

    String decodeIfText(String raw) {
        if (raw == null) {
            return null;
        }
        String t = raw.trim();
        if (t.startsWith(__jinHost.BACKUP_TEXT_PREFIX)) {
            return __jinHost.decodeBackupText(t);
        }
        if (t.startsWith("FWB1:") || t.startsWith("DJLB:")) {
            return __jinHost.decodeDeflated(t.substring(5));
        }
        return t;
    }

    File backupDir() {
        // 备份路径固定为下载目录：/storage/emulated/0/Download/凚/备份
        File dir = new File("/storage/emulated/0/Download/凚/备份");
        if (!dir.exists()) dir.mkdirs();
        if (dir.exists()) {
            // 应用无权写入（Android 11+ 分区存储）时，读写都走 root/Shizuku 兜底
            return dir;
        }
        // 兜底：目录建不出来时退回应用内部存储
        File base = __jinHost.getExternalFilesDir(null);
        if (base == null) base = __jinHost.getFilesDir();
        File fallback = new File(base, __jinHost.BACKUP_DIR);
        if (!fallback.exists()) fallback.mkdirs();
        return fallback;
    }

    String decodeDeflated(String b64) {
        try {
            byte[] data = Base64.decode(b64, Base64.NO_WRAP);
            InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(data));
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            in.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    boolean isPackageName(String s) {
        String[] parts = s.split("\\.");
        if (parts.length < 2) {
            return false;
        }
        for (String p : parts) {
            if (p.isEmpty()) {
                return false;
            }
            for (int i = 0; i < p.length(); i++) {
                char c = p.charAt(i);
                boolean ok = Character.isLetterOrDigit(c) || c == '_';
                if (!ok) {
                    return false;
                }
            }
        }
        return Character.isLetter(parts[0].charAt(0));
    }

    int writeBackupWhitelist(JSONObject whitelist) {
        // 名单是唯一依据：备份里有、但当前清单里没有的应用不再恢复
        Set<String> live = __jinHost.pkgs();
        Set<String> next = new HashSet<>();
        JSONArray arr = whitelist == null ? null : whitelist.optJSONArray("keys");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String k = arr.optString(i, "");
                if (!k.isEmpty() && live.contains(k)) {
                    next.add(k);
                }
            }
        }
        __jinHost.prefs().edit().putStringSet(__jinHost.KEY_WHITELIST, next).apply();
        FreezeSync.syncAsync(__jinHost);
        __jinHost.refreshWhitelistEntry();
        __jinHost.rebindCells();
        return next.size();
    }

    void showAllFilesAccessCard() {
        __jinHost.compactCard("读取备份需要授权",
                "Android 11 起，应用默认读不到 Download 里旧版本创建的文件，卸载重装后更明显。"
                        + "开启「所有文件访问」即可直接读取 /storage/emulated/0/Download/凚/备份；"
                        + "也可以点「导入文件」手动选备份。",
                null, new String[]{"返回", "去授权", "导入文件"}, new Runnable[]{null, () -> {
                    __jinHost.restoreAwaitAccess = true;
                    try {
                        __jinHost.startActivity(new Intent(
                                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:" + __jinHost.getPackageName())));
                    } catch (Exception e) {
                        try {
                            __jinHost.startActivity(new Intent(
                                    android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                        } catch (Exception ignored) {
                        }
                    }
                }, () -> __jinHost.backupImportPicker.launch(new String[]{"*/*"})});
    }

    String displayNameOf(Uri uri) {
        try {
            android.database.Cursor c = __jinHost.getContentResolver().query(uri,
                    new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                    null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && !n.isEmpty()) {
                            return n;
                        }
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
        String seg = uri.getLastPathSegment();
        return seg == null ? "导入的备份" : seg;
    }

    String buildBackupJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("format", __jinHost.BACKUP_FORMAT);
            root.put("version", __jinHost.BACKUP_VERSION);
            root.put("app", __jinHost.getPackageName());
            root.put("appVersion", __jinHost.appVersionName());
            root.put("createdAt", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                    .format(new Date()));

            root.put("freeze", __jinHost.buildBackupFreezeSection());
            root.put("whitelist", __jinHost.buildBackupWhitelistSection());
            root.put("pairs", __jinHost.buildBackupPairsSection());
            root.put("shortcuts", __jinHost.buildBackupShortcutsSection());
            root.put("hidden", __jinHost.buildBackupHiddenSection());
            root.put("settings", __jinHost.buildBackupSettingsSection());
            root.put("automation", __jinHost.buildBackupAutomationSection());
            root.put("quicklaunch", __jinHost.buildBackupQuickLaunchSection());
            return root.toString();
        } catch (Exception e) {
            return null;
        }
    }

    JSONObject parseLegacyText(String text) {
        if (text == null) {
            return null;
        }
        JSONArray pkgs = new JSONArray();
        JSONObject settings = new JSONObject();
        boolean hasHeader = false;
        boolean inSettings = false;
        for (String line0 : text.split("\\r?\\n")) {
            String line = line0.trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[")) {
                hasHeader = true;
                inSettings = line.contains("设置");
                continue;
            }
            if (inSettings) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    __jinHost.putLegacySetting(settings, line.substring(0, eq).trim(),
                            line.substring(eq + 1).trim());
                }
                continue;
            }
            if (__jinHost.isPackageName(line)) {
                pkgs.put(line);
            } else if (!hasHeader) {
                return null;
            }
        }
        if (pkgs.length() == 0 && settings.length() == 0) {
            return null;
        }
        return __jinHost.autoOpt748_3(pkgs, settings);
    }

    static boolean ownSettingKey(String key) {
        return SettingsController.ownSettingKey(key);
    }


    void putLegacySetting(JSONObject settings, String key, String value) {
        __jinHost.settingsController.putLegacySetting(settings, key, value);
    }

    void autoOpt728_0(final List<String> locked, final int romLocked) {
        // 记下来：这类应用由系统接管、保持暂停，下次也不再报失败
        FreezeListStore.markRomLocked(__jinHost, locked);
        // 账本跟着真值走：这批停用被拒、已补回暂停。
        // unifyIconMode 切过来时已把账本全改成「冻结」，不回滚就会拿冻结去解冻一个
        // 暂停应用（pm enable 无效），表现就是「切了冻结、再切暂停也切不回来」
        for (String pkg : locked) {
            com.jin.freeze.core.FreezeStyle.set(__jinHost, pkg,
                    com.jin.freeze.core.FreezeStyle.PAUSE);
        }
        __jinHost.recordDiagOp("系统限制", "停用被拒后补暂停 × " + romLocked, null);
    }

    void refactorStep588(boolean doSettings, boolean doFreeze, boolean doShortcuts, boolean doWhitelist, boolean doPairs, boolean doHidden, boolean doAutomation, boolean doQuickLaunch, int setCount, int listCount, int missing, int hiddenRestoreSkipped, int hiddenCount, int shortcutTotal, int shortcutRequested, int whiteCount, int pairCount, int autoCount, int quickCount, boolean plansRestored, int planCount) {
StringBuilder msg = new StringBuilder();
__jinHost.refactorStep541(doSettings, doAutomation, setCount, autoCount, plansRestored, planCount, msg);
__jinHost.refactorStep558(doFreeze, doQuickLaunch, listCount, missing, hiddenRestoreSkipped, quickCount, msg);
__jinHost.refactorStep546(doWhitelist, doHidden, hiddenCount, whiteCount, msg);
if (doPairs) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    if (pairCount < 0) {
        msg.append("备份里没有关联应用记录，当前关联未改动");
    } else {
        msg.append("关联应用 ").append(pairCount).append(" 组");
    }
}
__jinHost.refactorStep574(doSettings, doShortcuts, doAutomation, shortcutTotal, shortcutRequested, plansRestored, msg);
    }

    void refactorStep574(boolean doSettings, boolean doShortcuts, boolean doAutomation, int shortcutTotal, int shortcutRequested, boolean plansRestored, final StringBuilder msg) {
if (doShortcuts) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    if (shortcutTotal == 0) {
        msg.append("备份里没有桌面快捷方式记录");
    } else if (shortcutRequested == 0) {
        msg.append("桌面快捷方式已存在（").append(shortcutTotal).append(" 个），无需重加");
    } else {
        msg.append("桌面快捷方式：已请求添加 ").append(shortcutRequested)
                .append(" 个，请在桌面弹出的确认框里逐个确认");
    }
}
__jinHost.refactorStep551(doSettings, doAutomation, plansRestored, msg);
    }

    void refactorStep551(boolean doSettings, boolean doAutomation, boolean plansRestored, final StringBuilder msg) {
final boolean settingsApplied = doSettings || doAutomation;
if (plansRestored) {
    // 恢复的计划任务要立即生效：同进程 planRearmDone 早已为 true，
    // recreate 后 onResume 会直接跳过，这里主动重排闹钟并刷新计划 UI
    __jinHost.planRearmDone = true;
    __jinHost.onPlanActivityResume();
}
__jinHost.compactCard("恢复完成", msg.toString(), null, new String[]{"完成"}, new Runnable[]{() -> {
    if (settingsApplied) {
        // 布局参数在 onCreate 读取，重建一次让恢复的设置立即生效
        __jinHost.recreate();
    } else {
        __jinHost.reload();
    }
}});
    }

    JSONObject autoOpt748_3(JSONArray pkgs, JSONObject settings) {
        try {
            JSONObject root = new JSONObject();
            root.put("format", __jinHost.BACKUP_FORMAT);
            root.put("version", __jinHost.BACKUP_VERSION);
            root.put("appVersion", "旧版备份");
            JSONObject freeze = new JSONObject();
            freeze.put("pkgs", pkgs);
            freeze.put("count", pkgs.length());
            root.put("freeze", freeze);
            if (settings.length() > 0) {
                root.put("settings", settings);
            }
            return root;
        } catch (Exception e) {
            return null;
        }
    }

    void refactorStep541(boolean doSettings, boolean doAutomation, int setCount, int autoCount, boolean plansRestored, int planCount, final StringBuilder msg) {
if (doSettings) {
    msg.append("配置 ").append(setCount).append(" 项");
    if (plansRestored) {
        msg.append("（计划任务 ").append(planCount).append(" 条，已重新激活）");
    }
}
if (doAutomation) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    if (autoCount < 0) {
        msg.append("备份里没有自动化特权记录，当前自动化特权未改动");
    } else {
        msg.append("自动化特权 ").append(autoCount).append(" 项");
    }
}
    }

    void autoOpt682_1(final Object[] __autoOut_autoOpt682_1) {
        int hiddenCount = -1;
        int shortcutTotal = 0;
        int shortcutRequested = 0;
        int whiteCount = -1;
        int pairCount = -1;
        int autoCount = -1;
        int quickCount = -1;
        boolean plansRestored = false;
        int planCount = 0;
        __autoOut_autoOpt682_1[0] = hiddenCount;
        __autoOut_autoOpt682_1[1] = shortcutTotal;
        __autoOut_autoOpt682_1[2] = shortcutRequested;
        __autoOut_autoOpt682_1[3] = whiteCount;
        __autoOut_autoOpt682_1[4] = pairCount;
        __autoOut_autoOpt682_1[5] = autoCount;
        __autoOut_autoOpt682_1[6] = quickCount;
        __autoOut_autoOpt682_1[7] = plansRestored;
        __autoOut_autoOpt682_1[8] = planCount;
    }

    void autoOpt691_0(final boolean wantEditMode, final boolean wantEditUnfreeze, final boolean wantMoveMode) {
        __jinHost.uiRestoreSelectPkgs = null;
        __jinHost.uiRestoreEditMode = false;
        __jinHost.uiRestoreEditUnfreeze = false;
        __jinHost.uiRestoreMoveMode = false;
        if (wantMoveMode) {
            __jinHost.getWindow().getDecorView().post(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                    __jinHost.setMoveMode(true);
                }
            });
        }
        if (wantEditMode) {
            __jinHost.getWindow().getDecorView().post(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                    __jinHost.setEditMode(true, wantEditUnfreeze);
                }
            });
        }
    }

    void autoOpt707_3(final int autoCount, final LinearLayout content, final int hiddenCount, final String json, final int listCount, final LinearLayout optFile, final int pairCount, final int quickCount, final AlertDialog[] ref, final int settingCount, final int shortcutCount, final int whiteCount) {
        content.addView(optFile);
        LinearLayout optText = __jinHost.optionRowCompact("生成文本",
                "生成一串压缩后的短文本（自动复制），可存到备忘录 / 聊天里；恢复时粘回来即可");
        optText.setOnClickListener(v -> {
            __jinHost.dismiss(ref);
            __jinHost.showBackupText(json, listCount, settingCount, shortcutCount, whiteCount, pairCount,
                    quickCount, autoCount);
        });
        content.addView(optText, __jinHost.topMargin(6));
        ref[0] = __jinHost.compactCard("备份",
                "冻结列表 " + Math.max(0, listCount) + " 个、设置 " + settingCount + " 项、快捷方式配置 "
                        + quickCount + " 项、自动化特权 " + autoCount + " 项、桌面快捷方式 "
                        + shortcutCount + " 个、白名单 " + whiteCount + " 个、关联应用 "
                        + pairCount + " 组"
                        + (hiddenCount > 0 ? "、隐藏应用 " + hiddenCount + " 个" : "")
                        + "，会写进同一份备份"
                        + (hiddenCount > 0 ? "\n隐藏应用单独成段，恢复时可单独勾选" : ""),
                content, new String[]{"返回"}, new Runnable[]{null});
    }

    void autoOpt729_0(final File dir, final List<File> files, final java.util.Set<String> seen) {
        File[] arr = dir.listFiles((d, n) -> {
            // 只认凚自己生成的备份（JIN-yyyyMMdd-HHmmss.json），别把同目录其他 json/txt 列出来
            String low = n.toLowerCase(Locale.US);
            return n.startsWith(__jinHost.BACKUP_FILE_PREFIX)
                    && (low.endsWith(".json") || low.endsWith(".txt"));
        });
        if (arr != null) {
            for (File f : arr) {
                if (f.isFile() && seen.add(f.getAbsolutePath())) {
                    files.add(f);
                }
            }
        }
        if (arr == null || arr.length == 0) {
            // 应用列不出内容：无权时可能是 null，也可能被分区存储过滤成空目录
            // （目录看得见、里面的文件全不显示），两种都要走 root/Shizuku 再列一次
            __jinHost.addRootListedFiles(files, seen, dir);
        }
    }

    int[] autoOpt747_0(JSONObject data, int setCount, int autoCount, int quickCount, int plansRestored, int planCount, boolean doSettings, boolean doAutomation, boolean doQuickLaunch) {
        JSONObject settingsObj = data.optJSONObject("settings");
        if (doSettings) {
            setCount = __jinHost.writeBackupSettings(settingsObj);
            if (settingsObj != null && settingsObj.has("plans_json")) {
                plansRestored = 1;
                try {
                    planCount = new JSONArray(__jinHost.prefs().getString("plans_json", "[]")).length();
                } catch (Exception ignored) {
                }
            }
        }
        if (doAutomation) {
            autoCount = __jinHost.writeBackupAutomation(data.optJSONObject("automation"));
        }
        if (doQuickLaunch) {
            quickCount = __jinHost.writeBackupQuickLaunch(data.optJSONObject("quicklaunch"));
        }
        return new int[]{setCount, plansRestored, planCount, autoCount, quickCount};
    }

    void autoOpt704_3(final EditText input, final android.widget.ScrollView sv, final Object[] __autoOut_autoOpt704_3) {
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(__jinHost, 200)));
        final AlertDialog pasteCard = __jinHost.compactCard("粘贴备份", "整串粘贴，内容不会被改动", sv,
                new String[]{"返回", "解析"}, new Runnable[]{null, () -> {
                    String raw = input.getText().toString().trim();
                    if (raw.isEmpty()) {
                        __jinHost.toast("请先粘贴备份内容");
                        return;
                    }
                    if (__jinHost.parseAnyBackup(__jinHost.decodeIfText(raw)) == null) {
                        __jinHost.compactCard("无法恢复",
                                "这段内容不是凚的备份（新格式 " + __jinHost.BACKUP_TEXT_PREFIX
                                        + " 串、旧版名单或旧 JSON 都能识别），未改动任何配置",
                                null, new String[]{"知道了"}, new Runnable[]{null});
                        return;
                    }
                    __jinHost.startRestore(raw, "粘贴的文本");
                }});
        __autoOut_autoOpt704_3[0] = pasteCard;
    }

    int[] autoOpt747_1(JSONObject data, int whiteCount, int pairCount, int shortcutTotal, int shortcutRequested, boolean doWhitelist, boolean doPairs, boolean doShortcuts) {
        if (doWhitelist) {
            JSONObject obj = data.optJSONObject("whitelist");
            // 旧备份没有独立白名单段时不去动当前白名单
            if (obj != null) {
                whiteCount = __jinHost.writeBackupWhitelist(obj);
            }
        }
        if (doPairs) {
            JSONObject obj = data.optJSONObject("pairs");
            // 旧备份没有独立关联段时不去动当前关联
            if (obj != null) {
                pairCount = __jinHost.writeBackupPairs(obj);
            }
        }
        if (doShortcuts) {
            JSONObject sc = data.optJSONObject("shortcuts");
            JSONArray arr = sc == null ? null : sc.optJSONArray("pkgs");
            shortcutTotal = arr == null ? 0 : arr.length();
            shortcutRequested = __jinHost.restoreShortcutPkgs(arr);
        }
        return new int[]{whiteCount, pairCount, shortcutTotal, shortcutRequested};
    }

    void refactorStep546(boolean doWhitelist, boolean doHidden, int hiddenCount, int whiteCount, final StringBuilder msg) {
if (doWhitelist) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    if (whiteCount < 0) {
        msg.append("备份里没有白名单记录，当前白名单未改动");
    } else {
        msg.append("列表白名单 ").append(whiteCount).append(" 个");
    }
}
if (doHidden) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    if (hiddenCount < 0) {
        msg.append("备份里没有隐藏应用记录，当前隐藏未改动");
    } else {
        msg.append("隐藏应用 ").append(hiddenCount)
                .append(" 个（账本已恢复，正在按当前通道补回隐藏状态）");
    }
}
    }

    void refactorStep558(boolean doFreeze, boolean doQuickLaunch, int listCount, int missing, int hiddenRestoreSkipped, int quickCount, final StringBuilder msg) {
if (doQuickLaunch) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    if (quickCount < 0) {
        msg.append("备份里没有快捷方式配置记录，当前快捷方式配置未改动");
    } else {
        msg.append("快捷方式配置 ").append(quickCount).append(" 项（已覆盖当前配置）");
    }
}
if (doFreeze) {
    if (msg.length() > 0) {
        msg.append('\n');
    }
    msg.append("冻结列表 ").append(listCount).append(" 个");
    if (missing > 0) {
        msg.append("（跳过未安装 ").append(missing).append(" 个）");
    }
    if (hiddenRestoreSkipped > 0) {
        msg.append("（跳过已隐藏 ").append(hiddenRestoreSkipped).append(" 个）");
    }
}
    }

    void autoOpt682_0(final int mode, final Object[] __autoOut_autoOpt682_0) {
        boolean doSettings = (mode & __jinHost.RESTORE_SETTINGS) != 0;
        boolean doFreeze = (mode & __jinHost.RESTORE_FREEZE) != 0;
        boolean doShortcuts = (mode & __jinHost.RESTORE_SHORTCUTS) != 0;
        boolean doWhitelist = (mode & __jinHost.RESTORE_WHITELIST) != 0;
        boolean doPairs = (mode & __jinHost.RESTORE_PAIRS) != 0;
        boolean doHidden = (mode & __jinHost.RESTORE_HIDDEN) != 0;
        boolean doAutomation = (mode & __jinHost.RESTORE_AUTOMATION) != 0;
        boolean doQuickLaunch = (mode & __jinHost.RESTORE_QUICKLAUNCH) != 0;
        int setCount = 0;
        int listCount = 0;
        int missing = 0;
        int hiddenRestoreSkipped = 0;
        __autoOut_autoOpt682_0[0] = doSettings;
        __autoOut_autoOpt682_0[1] = doFreeze;
        __autoOut_autoOpt682_0[2] = doShortcuts;
        __autoOut_autoOpt682_0[3] = doWhitelist;
        __autoOut_autoOpt682_0[4] = doPairs;
        __autoOut_autoOpt682_0[5] = doHidden;
        __autoOut_autoOpt682_0[6] = doAutomation;
        __autoOut_autoOpt682_0[7] = doQuickLaunch;
        __autoOut_autoOpt682_0[8] = setCount;
        __autoOut_autoOpt682_0[9] = listCount;
        __autoOut_autoOpt682_0[10] = missing;
        __autoOut_autoOpt682_0[11] = hiddenRestoreSkipped;
    }

    void autoOpt736_0(final Set<String> added, final List<FreezeListActivity.Item> out) {
        // 最近打开的未冻结应用优先，保持原来的快捷访问顺序
        for (String key : __jinHost.unfrozenRecentKeys()) {
            FreezeListActivity.Item it = null;
            for (FreezeListActivity.Item live : __jinHost.items) {
                if (live.pkg.equals(key)) {
                    it = live;
                    break;
                }
            }
            if (it == null || it.frozen || (it.hidden && it.hiddenOn)) {
                continue;
            }
            if (added.add(it.pkg)) {
                out.add(it);
            }
        }
        // 补齐完整应用列表：名单里其余未冻结/未隐藏的应用按当前列表顺序追加
        for (FreezeListActivity.Item it : __jinHost.items) {
            if (it == null || it.pkg == null || it.frozen || (it.hidden && it.hiddenOn)) {
                continue;
            }
            if (added.add(it.pkg)) {
                out.add(it);
            }
        }
    }

    void autoOpt693_4(final String json, final Object[] __autoOut_autoOpt693_4) {
        final int listCount = __jinHost.items.size() - __jinHost.hiddenKnown.size();
        final int hiddenCount = __jinHost.hiddenKnown.size();
        final int settingCount = __jinHost.backupSettingCount();
        final int shortcutCount = ShortcutPin.pinnedPackages(__jinHost).size();
        final int whiteCount = __jinHost.whitelistSet().size();
        final int pairCount = __jinHost.allPairs().size();
        final int quickCount = __jinHost.backupQuickLaunchCount();
        final int autoCount = __jinHost.backupAutomationCount();
        final AlertDialog[] ref = new AlertDialog[1];
        LinearLayout content = __jinHost.createVerticalBox();
        LinearLayout optFile = __jinHost.optionRowCompact("存成文件",
                "写入 " + __jinHost.backupDir().getAbsolutePath() + "（" + __jinHost.BACKUP_FILE_PREFIX
                        + "时间.json），恢复时从文件列表选择");
        optFile.setOnClickListener(v -> {
            __jinHost.dismiss(ref);
            __jinHost.saveBackupFile(json, listCount, settingCount, shortcutCount, whiteCount, pairCount,
                    quickCount, autoCount);
        });
        __autoOut_autoOpt693_4[0] = listCount;
        __autoOut_autoOpt693_4[1] = hiddenCount;
        __autoOut_autoOpt693_4[2] = settingCount;
        __autoOut_autoOpt693_4[3] = shortcutCount;
        __autoOut_autoOpt693_4[4] = whiteCount;
        __autoOut_autoOpt693_4[5] = pairCount;
        __autoOut_autoOpt693_4[6] = quickCount;
        __autoOut_autoOpt693_4[7] = autoCount;
        __autoOut_autoOpt693_4[8] = ref;
        __autoOut_autoOpt693_4[9] = content;
        __autoOut_autoOpt693_4[10] = optFile;
    }

    String appVersionName() {
        return __jinHost.aboutUpdateController.appVersionName();
    }

    void fixBackupPerms(File dir, File file) {
        try {
            PrivShell.exec("chmod 0775 '" + dir.getAbsolutePath() + "' 2>/dev/null; "
                    + "chmod 0664 '" + file.getAbsolutePath() + "' 2>/dev/null; "
                    + "chown 1023:1023 '" + dir.getAbsolutePath() + "' '" + file.getAbsolutePath()
                    + "' 2>/dev/null", 15);
        } catch (Exception ignored) {
        }
    }

    void startRestore(String raw, String source) {
        JSONObject data = __jinHost.parseAnyBackup(__jinHost.decodeIfText(raw));
        if (data == null) {
            __jinHost.toast("格式不对：需要凚的备份文本（新格式或旧版名单）");
            return;
        }
        FreezeListActivity.BackupRestoreCounts c = __jinHost.countBackupRestore(data);
        StringBuilder desc = __jinHost.buildRestoreSourceDesc(data, source);
        final AlertDialog[] ref = new AlertDialog[1];
        LinearLayout content = __jinHost.createVerticalBox();
        final int[] selected = __jinHost.addRestoreOptionRows(content, data, c);
        ref[0] = __jinHost.compactCardLeftsBack("选择恢复内容（可多选）", desc, content,
                new String[]{"全部恢复"},
                new Runnable[]{() -> __jinHost.applyRestore(data, FreezeListActivity.RESTORE_ALL)},
                10,
                new String[]{"恢复所选"},
                new Runnable[]{() -> {
                    if (selected[0] == 0) {
                        __jinHost.toast("请先选择要恢复的内容");
                        startRestore(raw, source);
                        return;
                    }
                    __jinHost.applyRestore(data, selected[0]);
                }}, null);
    }

    JSONObject buildBackupHiddenSection() throws Exception {
            // 隐藏应用：单独成段（模式开关 + 账本）。恢复时写回账本并尽力补回系统隐藏位，
            // 不再混进配置段，避免出现「账本有、列表没有」的半套状态
            Set<String> hiddenKeys = HideSupport.hiddenIntentKeys(__jinHost);
            List<String> hiddenSorted = new ArrayList<>(hiddenKeys);
            Collections.sort(hiddenSorted);
            JSONArray hiddenArr = new JSONArray();
            for (String k : hiddenSorted) {
                hiddenArr.put(k);
            }
            JSONObject hiddenObj = new JSONObject();
            hiddenObj.put("count", hiddenArr.length());
            hiddenObj.put("mode", HideSupport.modeOn(__jinHost));
            hiddenObj.put("keys", hiddenArr);
        return hiddenObj;
    }

    void showRestoreFiles() {
        JinApp.IO.execute(() -> {
            // Android 11+ 分区存储：非本应用创建的 Download 文件要「所有文件访问」才读得到；
            // root/Shizuku 可用时直接读，不需要该权限（Shizuku 能列能读，只是不能 chown）。
            boolean noAccess = android.os.Build.VERSION.SDK_INT >= 30
                    && !android.os.Environment.isExternalStorageManager()
                    && PrivShell.mode() == PrivShell.Mode.NONE;
            __jinHost.main.post(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                if (noAccess) {
                    __jinHost.showAllFilesAccessCard();
                    return;
                }
                __jinHost.showRestoreFilesNow();
            });
        });
    }

    void finishReadBackup(final String text, final String err, final String name) {
        __jinHost.main.post(() -> {
            if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                return;
            }
            final String raw = text;
            final String msg = err;
            if (raw == null) {
                __jinHost.compactCard("读取失败", "这个备份文件读不出来：" + msg, null,
                        new String[]{"知道了"}, new Runnable[]{null});
                return;
            }
            if (__jinHost.parseAnyBackup(__jinHost.decodeIfText(raw)) == null) {
                __jinHost.compactCard("无法恢复",
                        "这个文件不是凚的备份（新格式 " + __jinHost.BACKUP_TEXT_PREFIX
                                + " 串、旧版名单或旧 JSON 都能识别），未改动任何配置",
                        null, new String[]{"知道了"}, new Runnable[]{null});
                return;
            }
            __jinHost.startRestore(raw, name);
        });
    }

    void showRestore() {
        final AlertDialog[] ref = new AlertDialog[1];
        LinearLayout content = __jinHost.createVerticalBox();
        LinearLayout optFile = __jinHost.optionRowCompact("选择备份文件",
                "从本机保存的备份文件恢复（" + __jinHost.backupDir().getAbsolutePath() + "）");
        optFile.setOnClickListener(v -> {
            __jinHost.dismiss(ref);
            __jinHost.showRestoreFiles();
        });
        content.addView(optFile);
        LinearLayout optText = __jinHost.optionRowCompact("粘贴备份文本",
                "粘贴之前复制的备份串（" + __jinHost.BACKUP_TEXT_PREFIX + " 开头）");
        optText.setOnClickListener(v -> {
            __jinHost.dismiss(ref);
            __jinHost.showRestorePaste();
        });
        content.addView(optText, __jinHost.topMargin(6));
        ref[0] = __jinHost.compactCard("恢复",
                "先选备份来源，再决定恢复配置、冻结列表、白名单、关联应用还是桌面快捷方式",
                content, new String[]{"返回"}, new Runnable[]{null});
        __jinHost.trackInfoDialog(ref[0], "restore");
    }

    void repairOldBackups(PrivShell.Mode mode) {
        if (mode == PrivShell.Mode.ROOT) {
            __jinHost.autoOpt679_2();
            return;
        }
        if (ShizukuBackupFlow.isShizukuMode(mode)) {
            ShizukuBackupFlow.enterShizukuRepair(__jinHost);
            return;
        }
        // Shizuku 装着且在运行：先补一次授权请求，不弹 root 卡
        if (ShizukuGate.available(__jinHost)) {
            ShizukuBackupFlow.requestAndRefresh(__jinHost);
            return;
        }
        // 装了 root 但没授权：弹凚默认的未授权提示
        if (__jinHost.rootInstalled()) {
            __jinHost.privilegeSettingsController.showPrivilegeMissingDialog();
            return;
        }
        __jinHost.autoOpt658_2();
    }

    LinearLayout[] buildBackupSection(LinearLayout box) {
        // 备份与恢复：独立分组，放在「其他」上面
        TextView backupTitle = new TextView(__jinHost);
        backupTitle.setText("备份与恢复");
        backupTitle.setTextSize(12);
        backupTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        backupTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 4));

        // 备份 / 恢复不要行尾 ›（2026-12-13 21:59 用户口径）：不标记 ok_row_arrow，
        // 走普通 ok_row，okDotRowsIn 会把箭头删掉
        LinearLayout backupEntry = __jinHost.okRow(R.drawable.ic_action_folder, "备份",
                "名单、分组与设置导出", null, null, null);
        __jinHost.okRowSpacing98(backupEntry);

        LinearLayout restoreEntry = __jinHost.okRow(R.drawable.ic_pick_done, "恢复",
                "从备份文件恢复名单与设置", null, null, null);
        __jinHost.okRowSpacing98(restoreEntry);

        LinearLayout backupBody = __jinHost.createVerticalBox();
        backupBody.addView(backupEntry);
        backupBody.addView(restoreEntry);
        LinearLayout backupHead = __jinHost.collapsibleHead(backupTitle, backupBody,
                __jinHost.KEY_SETTINGS_BACKUP_COLLAPSED, null, null, R.drawable.ic_action_folder,
                "名单、分组与设置导出导入");
        box.addView(backupHead);
        box.addView(backupBody);
        // 普通模式保留「备份与恢复」

        return new LinearLayout[]{backupEntry, restoreEntry};
    }

    void refreshRestoreFiles() {
        JinApp.IO.execute(() -> {
            List<File> files = __jinHost.collectBackupFiles();
            File dir = __jinHost.backupDir();
            String[] names = dir.list();
            boolean hasBackup = names == null; // 看不到目录：无法确认是空还是旧备份读不到
            if (names != null) {
                for (String n : names) {
                    String low = n.toLowerCase(Locale.US);
                    if (n.startsWith(__jinHost.BACKUP_FILE_PREFIX)
                            && (low.endsWith(".json") || low.endsWith(".txt"))) {
                        hasBackup = true;
                        break;
                    }
                }
            }
            if (!files.isEmpty() || !hasBackup) {
                final boolean ready = !files.isEmpty();
                __jinHost.main.post(() -> {
                    __jinHost.toast(ready ? "无需修复" : "已刷新");
                    __jinHost.showRestoreFilesNow();
                });
                return;
            }
            // 确实有旧备份但读不到：实时探测当前可用通道（不读历史授权标记）
            PrivShell.Mode mode = PrivShell.mode(true);
            __jinHost.main.post(() -> __jinHost.repairOldBackups(mode));
        });
    }

    int writeBackupAutomation(JSONObject automation) {
        if (automation == null) {
            return -1;
        }
        JSONObject items = automation.optJSONObject("items");
        if (items == null) {
            return -1;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        for (String key : __jinHost.BACKUP_AUTOMATION_KEYS) {
            e.remove(key);
        }
        int n = 0;
        Iterator<String> it = items.keys();
        while (it.hasNext()) {
            String key = it.next();
            if (!__jinHost.isAutomationKey(key)) {
                continue;
            }
            JSONObject one = items.optJSONObject(key);
            if (__jinHost.writeTypedPref(e, key, one)) {
                n++;
            }
        }
        e.apply();
        FreezeSync.syncAsync(__jinHost);
        com.jin.freeze.core.auth.root.RootFastLite.syncAsync(__jinHost);
        return n;
    }

    int writeBackupHidden(JSONObject hidden) {
        if (hidden == null) {
            return -1;
        }
        JSONArray arr = hidden.optJSONArray("keys");
        boolean mode = hidden.optBoolean("mode", false);
        Set<String> keys = new HashSet<>();
        Set<String> list = __jinHost.pkgs();
        __jinHost.restoreHiddenKeys(arr, keys, list);
        __jinHost.prefs().edit()
                .putStringSet(HideSupport.KEY_KEYS, keys)
                .putBoolean(HideSupport.KEY_MODE, mode)
                .putStringSet(__jinHost.KEY_PKGS, list)
                .apply();
        if (!keys.isEmpty() && HideSupport.available(__jinHost)) {
            // 账本已恢复；系统隐藏位要重新执行一次（后台按当前通道尽力补回）
            final List<String> todo = new ArrayList<>(keys);
            __jinHost.IO.execute(() -> {
                for (String key : todo) {
                    // 上面已经把账本写成「隐藏」，hiddenOne 会因账本命中而返回已隐藏，
                    // 所以这里不能再拿它判断，直接按当前通道补一次 hide（已隐藏时是幂等的）
                    HideSupport.hide(__jinHost, HideSupport.pkgOf(key), HideSupport.userIdOf(key));
                }
                FreezeSync.syncAsync(__jinHost);
            });
        } else {
            FreezeSync.syncAsync(__jinHost);
        }
        return keys.size();
    }

    void readBackupFile(final File f) {
        JinApp.IO.execute(() -> {
            String text = null;
            String err = null;
            try {
                FileInputStream in = new FileInputStream(f);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                }
                in.close();
                text = new String(bo.toByteArray(), "UTF-8");
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            if (text == null) {
                // 旧备份的属主可能是重装前的 uid，普通读一定失败：先按 media_rw 修一次权限再读
                __jinHost.fixBackupPerms(f.getParentFile(), f);
                try {
                    FileInputStream in2 = new FileInputStream(f);
                    ByteArrayOutputStream bo2 = new ByteArrayOutputStream();
                    byte[] buf2 = new byte[4096];
                    int n2;
                    while ((n2 = in2.read(buf2)) > 0) {
                        bo2.write(buf2, 0, n2);
                    }
                    in2.close();
                    text = new String(bo2.toByteArray(), "UTF-8");
                    err = null;
                } catch (Exception ignored) {
                }
            }
            if (text == null) {
                // 仍未读到：改用 root/Shizuku 直接读（分区存储下应用读不到 Download 时）
                PrivShell.Result r = PrivShell.exec(
                        "cat '" + f.getAbsolutePath() + "' 2>/dev/null", 20);
                if (r != null && r.code == 0 && r.out != null && !r.out.isEmpty()) {
                    text = r.out;
                    err = null;
                }
            }
            __jinHost.finishReadBackup(text, err, f.getName());
        });
    }

    int[] writeBackupFreeze(JSONObject freeze) {
        if (freeze == null) {
            return new int[]{0, 0};
        }
        JSONArray arr = freeze.optJSONArray("pkgs");
        PackageManager pm = __jinHost.getPackageManager();
        Set<String> next = new HashSet<>();
        int missing = 0;
        int hiddenSkipped = 0;
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "");
                if (p.isEmpty()) {
                    continue;
                }
                // 本机当前已隐藏的应用：恢复时跳过，不能把它当成普通冻结项写回列表
                if (__jinHost.hiddenKnown.contains(p) || Boolean.TRUE.equals(
                        HideSupport.hiddenOne(__jinHost, __jinHost.packagePart(p), __jinHost.userIdPart(p)))) {
                    hiddenSkipped++;
                    continue;
                }
                int userId = __jinHost.userIdPart(p);
                if (userId != 0) {
                    // 双开/分身：PackageManager 只认主用户包名，按对应 user 判断是否存在；
                    // 查询不到时宁可直接写入，交给 reload() 的 packagePart 校验兜底
                    if (!Boolean.FALSE.equals(__jinHost.cloneInstalled(__jinHost.packagePart(p), userId))) {
                        next.add(p);
                    }
                    continue;
                }
                try {
                    pm.getApplicationInfo(__jinHost.packagePart(p), 0);
                    next.add(p);
                } catch (Exception e) {
                    missing++;
                }
            }
        }
        String orderText = __jinHost.autoOpt748_1(freeze);
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        e.putStringSet(__jinHost.KEY_PKGS, next);
        e.putString(__jinHost.KEY_ORDER, orderText);
        __jinHost.refactorStep604(freeze, e);
        e.apply();
        return new int[]{next.size(), missing, hiddenSkipped};
    }

    void autoOpt658_2() {
        // 只激活了 LSPosed：说明它代替不了 root / Shizuku，仍给凚默认提示
        __jinHost.lspUiController.detectLsposed(() -> {
            if (Boolean.TRUE.equals(__jinHost.lspUiController.lsposedAlive)) {
                __jinHost.privilegeSettingsController.showPrivilegeMissingDialog("修复旧备份需要 root 或 Shizuku，LSPosed 授权不能代替。");
            } else {
                __jinHost.showAllFilesAccessCard();
            }
        });
    }

    void refactorStep604(JSONObject freeze, SharedPreferences.Editor e) {
e.putBoolean(__jinHost.KEY_CUSTOM, freeze.optBoolean("custom_order", false));
__jinHost.putString(e, freeze, "app_tabs", __jinHost.KEY_APP_TABS);
__jinHost.putString(e, freeze, "tabs", __jinHost.KEY_TABS);
__jinHost.putString(e, freeze, "current_tab", __jinHost.KEY_CURRENT_TAB);
__jinHost.putString(e, freeze, "default_tab", __jinHost.KEY_DEFAULT_TAB);
if (freeze.has("tab_bar_hidden")) {
    e.putBoolean(__jinHost.KEY_HIDE_TAB_ROW, freeze.optBoolean("tab_bar_hidden", false));
}
    }

    void autoOpt736_1() {
        ShizukuBackupFlow.requestAndRefresh(__jinHost);
    }

    String autoOpt748_1(JSONObject freeze) {
        StringBuilder order = new StringBuilder();
        JSONArray orderArr = freeze.optJSONArray("order");
        if (orderArr != null) {
            for (int i = 0; i < orderArr.length(); i++) {
                String p = orderArr.optString(i, "");
                if (p.isEmpty()) {
                    continue;
                }
                if (order.length() > 0) {
                    order.append('\n');
                }
                order.append(p);
            }
        }
        return order.toString();
    }

    void autoOpt679_2() {
        // 有 root：不弹任何提示，静默修属主 + 重扫
        JinApp.IO.execute(() -> {
            String dir = __jinHost.backupDir().getAbsolutePath();
            PrivShell.exec("exec >/dev/null 2>&1; "
                    + "chown -R 1023:1023 '" + dir + "'; "
                    + "chmod 0775 '" + dir + "'; "
                    + "find '" + dir + "' -name '*.json' -exec chmod 0664 {} \\;; "
                    + "exit 0", 30);
            List<File> files = __jinHost.collectBackupFiles();
            __jinHost.main.post(() -> {
                if (!files.isEmpty()) {
                    __jinHost.toast("已修复 " + files.size() + " 个旧备份");
                    __jinHost.showRestoreFilesNow();
                } else {
                    __jinHost.toast("修复未生效，可改用「导入文件」");
                    __jinHost.showAllFilesAccessCard();
                }
            });
        });
    }

    void showRestoreFilesNow() {
        List<File> files = __jinHost.collectBackupFiles();
        files.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        if (files.isEmpty()) {
            __jinHost.compactCard("还没有备份文件",
                    "可以先做一次备份、用「粘贴备份文本」恢复备份串，或「导入文件」选手机里任意位置的备份",
                    null, "刷新", __jinHost::refreshRestoreFiles,
                    new String[]{"返回", "导入文件"}, new Runnable[]{null,
                            () -> __jinHost.backupImportPicker.launch(new String[]{"*/*"})});
            return;
        }
        Object[] __autoOut_autoOpt715_4 = new Object[2];
        __jinHost.autoOpt715_4(files, __autoOut_autoOpt715_4);
        final AlertDialog[] ref = (AlertDialog[]) __autoOut_autoOpt715_4[0];
        android.widget.ScrollView sv = (android.widget.ScrollView) __autoOut_autoOpt715_4[1];
        ref[0] = __jinHost.compactCard("选择备份文件", "共 " + files.size() + " 份，按时间从新到旧",
                sv, "刷新", __jinHost::refreshRestoreFiles,
                new String[]{"返回", "导入文件"}, new Runnable[]{null,
                        () -> {
                            __jinHost.dismiss(ref);
                            __jinHost.backupImportPicker.launch(new String[]{"*/*"});
                        }});
    }

    void autoOpt715_4(final List<File> files, final Object[] __autoOut_autoOpt715_4) {
        final AlertDialog[] ref = new AlertDialog[1];
        LinearLayout list = __jinHost.createVerticalBox();
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        for (int i = 0; i < files.size(); i++) {
            final File f = files.get(i);
            LinearLayout row = __jinHost.optionRowCompact(
                    fmt.format(new Date(f.lastModified())) + "  ·  "
                            + Math.max(1, f.length() / 1024) + " KB", f.getName());
            row.setOnClickListener(v -> {
                __jinHost.dismiss(ref);
                __jinHost.readBackupFile(f);
            });
            list.addView(row, __jinHost.topMargin(i == 0 ? 0 : 6));
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(__jinHost);
        sv.addView(list);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(__jinHost, 260)));
        __autoOut_autoOpt715_4[0] = ref;
        __autoOut_autoOpt715_4[1] = sv;
    }

}