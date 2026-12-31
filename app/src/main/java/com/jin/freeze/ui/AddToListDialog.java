package com.jin.freeze.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.core.FreezeListStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 「加入冻结列表」的选择卡：只问落在哪个分组，不问使用模式（用户 2026-12-11 口径）。
 *
 * <p>样式走 {@link JinCompactDialog}（与首次安装那三张引导卡同款：窄卡、居中、
 * 右下角蓝色文字按钮），「正在运行」与「耗电审计」共用，避免两处各写一份。
 */
public final class AddToListDialog {

    private AddToListDialog() {
    }


    /**
     * 从「应用详情卡」里点加号弹出的版本：详情卡暂时隐掉，选完 / 取消后回到那张详情卡，
     * 并且把右上角的 + 原地翻成 −（不重建卡片，滚动位置也不动）。
     *
     * @param detail  已弹出的详情卡，可为 null
     * @param onAdded 真正加入成功后回调（用于翻转图标），可为 null
     */
    public static void show(Activity c, android.app.Dialog detail, String pkg, String label,
                            Runnable onAdded) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        SharedPreferences sp = c.getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, Context.MODE_PRIVATE);
        final List<String> ids = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(com.jin.freeze.core.PrefKeys.TABS, ""));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String id = o.optString("id", "");
                String name = o.optString("name", "");
                if (!id.isEmpty() && !name.isEmpty() && !ids.contains(id)) {
                    ids.add(id);
                    names.add(name);
                }
            }
        } catch (Exception ignored) {
        }
        if (ids.isEmpty()) {
            ids.add("user");
            names.add("用户应用");
            ids.add("system");
            names.add("系统应用");
        } else {
            if (!ids.contains("user")) {
                ids.add(0, "user");
                names.add(0, "用户应用");
            }
            if (!ids.contains("system")) {
                int at = Math.min(1, ids.size());
                ids.add(at, "system");
                names.add(at, "系统应用");
            }
        }
        // 已经在某个分组里的应用：默认勾住它上次所在的分组
        String current = null;
        try {
            Object v = new JSONObject(sp.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}")).opt(pkg);
            if (v instanceof JSONArray && ((JSONArray) v).length() > 0) {
                current = ((JSONArray) v).optString(0, "");
            } else if (v instanceof String) {
                current = (String) v;
            }
        } catch (Exception ignored) {
        }
        final boolean systemApp = isSystemApp(c, pkg);
        if (current == null || !ids.contains(current)) {
            current = ids.contains(systemApp ? "system" : "user")
                    ? (systemApp ? "system" : "user") : ids.get(0);
        }
        final String[] tab = {current};

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        final List<TextView> checks = new ArrayList<>();
        final List<View> rows = new ArrayList<>();
        int padV = Ui.dp(c, 7);
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Ui.dp(c, 2), padV, Ui.dp(c, 2), padV);
            android.util.TypedValue bg = new android.util.TypedValue();
            if (c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, bg, true)) {
                row.setBackgroundResource(bg.resourceId);
            }
            TextView name = Ui.text(c, names.get(i), 12, Ui.TEXT_PRIMARY, false);
            row.addView(name, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView check = Ui.text(c, "", 12, Ui.BLUE, true);
            row.addView(check);
            row.setOnClickListener(v -> {
                tab[0] = id;
                refresh(ids, rows, checks, tab[0]);
            });
            rows.add(row);
            checks.add(check);
            box.addView(row);
        }
        refresh(ids, rows, checks, tab[0]);

        JinCompactDialog.show(c, detail, pkg, label, "加入冻结列表",
                "选一个分组，加入后可在冻结列表里看到它。",
                box,
                new String[]{"返回", "确定"},
                new Runnable[]{null, () -> {
                    boolean added = FreezeListStore.add(c, pkg, tab[0]);
                    JinToast.show(c, added ? "已加入冻结列表" : "已经在列表里了");
                    if (added && onAdded != null) {
                        onAdded.run();
                    }
                }});
    }

    private static void refresh(List<String> ids, List<View> rows,
                                List<TextView> checks, String selected) {
        for (int i = 0; i < rows.size(); i++) {
            boolean on = ids.get(i).equals(selected);
            checks.get(i).setText(on ? "✓" : "");
            rows.get(i).setSelected(on);
        }
    }

    private static boolean isSystemApp(Context c, String pkg) {
        try {
            android.content.pm.ApplicationInfo ai = c.getPackageManager()
                    .getApplicationInfo(pkg,
                            android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (ai.flags & (android.content.pm.ApplicationInfo.FLAG_SYSTEM
                    | android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (Exception e) {
            return false;
        }
    }
}