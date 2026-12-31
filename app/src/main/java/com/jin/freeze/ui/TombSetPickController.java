package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;

import android.app.AlertDialog;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.lsp.SwipeFreeze;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 即停 Lite 名单选择器：不执行即停 / 执行即停的系统应用。 */
final class TombSetPickController {
    private final FreezeListActivity __jinHost;

    TombSetPickController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    /** 不执行即停的应用选择器：设置页与快面板共用。 */
    void showTombExemptDialog() {
        showTombSetPickDialog(false, () -> {
            if (__jinHost.tombLiteController.exemptManagerRefresh != null) {
                __jinHost.tombLiteController.exemptManagerRefresh.run();
            }
        });
    }


    void showTombSetPickDialog(final boolean systemMode, final Runnable onSaved) {
        showTombSetPickDialog(systemMode, onSaved, null);
    }



    void showTombSetPickDialog(final boolean systemMode, final Runnable onSaved,
                                       final Runnable onCancel) {
        final List<FreezeListActivity.Item> source = new ArrayList<>();
        for (FreezeListActivity.Item it : __jinHost.items) {
            if (!systemMode || it.system) {
                source.add(it);
            }
        }
        if (source.isEmpty()) {
            __jinHost.toast(systemMode ? "冻结列表里没有系统应用" : "冻结列表里没有应用");
            if (onCancel != null) {
                onCancel.run();
            }
            return;
        }
        final String pickTitle = systemMode ? "执行即停的系统应用" : "不执行即停的应用";
        final String[] labels = new String[source.size()];
        final String[] keys = new String[source.size()];
        final Set<String> checked = new HashSet<>();
        Set<String> current = __jinHost.tombLiteController.tombSetKeys(systemMode);
        for (int i = 0; i < source.size(); i++) {
            FreezeListActivity.Item it = source.get(i);
            labels[i] = it.label;
            keys[i] = FreezeListActivity.instanceKey(FreezeListActivity.packagePart(it.pkg), it.userId);
            if (current.contains(keys[i])
                    || current.contains(FreezeListActivity.packagePart(it.pkg))
                    || current.contains(it.pkg)) {
                checked.add(keys[i]);
            }
        }

        LinearLayout root = __jinHost.createVerticalBox();
        final int side = Ui.dp(__jinHost, 16);
        root.setPadding(side, Ui.dp(__jinHost, 6), side, Ui.dp(__jinHost, 2));

        // 标题行：左侧标题，右上角打勾确认
        LinearLayout header = __jinHost.createHorizontalBox();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Ui.text(__jinHost, pickTitle, 15, Ui.TEXT_PRIMARY, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final android.widget.ImageButton okBtn =
                __jinHost.whitelistHeaderBtn(R.drawable.ic_check_badge, "确认");
        header.addView(okBtn);
        root.addView(header);

        // 每一行：左图标、右名称、最右勾选
        final int iconPx = Ui.dp(__jinHost, 28);
        final android.util.TypedValue tv = new android.util.TypedValue();
        __jinHost.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        final android.widget.BaseAdapter[] adapterRef = new android.widget.BaseAdapter[1];
        final Runnable[] syncNeutral = new Runnable[1];
        final AlertDialog[] holder = new AlertDialog[1];
        final int[] multi = {0};
        final List<Integer> filtered = new ArrayList<>();
        for (int i = 0; i < source.size(); i++) {
            filtered.add(i);
        }
        android.widget.BaseAdapter adapter = new android.widget.BaseAdapter() {
            @Override
            public int getCount() {
                return filtered.size();
            }

            @Override
            public Object getItem(int position) {
                return source.get(filtered.get(position));
            }

            @Override
            public long getItemId(int position) {
                return position;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                final int srcPos = filtered.get(position);
                LinearLayout row;
                if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView) {
                    row = (LinearLayout) convertView;
                } else {
                    row = new LinearLayout(__jinHost);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 8),
                            Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 8));
                    row.setMinimumHeight(Ui.dp(__jinHost, 48));
                    row.setBackgroundResource(tv.resourceId);
                    ImageView icon = new ImageView(__jinHost);
                    row.addView(icon, new LinearLayout.LayoutParams(iconPx, iconPx));
                    TextView name = Ui.text(__jinHost, "", 14, Ui.TEXT_PRIMARY, false);
        name.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
                    name.setSingleLine(true);
                    name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    nameLp.leftMargin = Ui.dp(__jinHost, 14);
                    row.addView(name, nameLp);
                    TextView check = new TextView(__jinHost);
                    check.setTextSize(9);
                    check.setTextColor(0xFFFFFFFF);
                    check.setGravity(Gravity.CENTER);
                    check.setBackgroundResource(R.drawable.bg_check_off);
                    LinearLayout.LayoutParams checkLp = new LinearLayout.LayoutParams(
                            Ui.dp(__jinHost, 18), Ui.dp(__jinHost, 18));
                    checkLp.leftMargin = Ui.dp(__jinHost, 12);
                    row.addView(check, checkLp);
                    row.setTag(check);
                }
                FreezeListActivity.Item it = source.get(srcPos);
                ImageView icon = (ImageView) row.getChildAt(0);
                Drawable d = null;
                if (it.icon != null && it.icon.getConstantState() != null) {
                    d = it.icon.getConstantState().newDrawable(__jinHost.getResources()).mutate();
                }
                icon.setImageDrawable(Ui.iconOrFallback(__jinHost, d));
                ((TextView) row.getChildAt(1)).setText(labels[srcPos]);
                TextView check = (TextView) row.getTag();
                boolean checkedNow = checked.contains(keys[srcPos]);
                check.setText(checkedNow ? "✓" : "");
                check.setBackgroundResource(checkedNow
                        ? R.drawable.bg_check_on : R.drawable.bg_check_off);
                row.setOnClickListener(v -> {
                    String key = keys[srcPos];
                    FreezeListActivity.toggleChecked(checked, key);
                    if (adapterRef[0] != null) {
                        adapterRef[0].notifyDataSetChanged();
                    }
                    if (syncNeutral[0] != null) {
                        syncNeutral[0].run();
                    }
                });
                return row;
            }
        };
        adapterRef[0] = adapter;

        android.widget.ListView lv = new android.widget.ListView(__jinHost);
        lv.setDivider(null);
        lv.setDividerHeight(0);
        lv.setAdapter(adapter);
        final int maxH = Math.round(__jinHost.getResources().getDisplayMetrics().heightPixels * 0.58f);
        final int rowH = Ui.dp(__jinHost, 48);
        int h = Math.min(rowH * Math.max(1, source.size()), maxH);
        lv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        root.addView(lv);
        DialogSearchBar searchBar = DialogSearchBar.attach(__jinHost, header, okBtn,
                query -> {
                    String q = query == null ? ""
                            : query.trim().toLowerCase(java.util.Locale.US);
                    filtered.clear();
                    for (int i = 0; i < source.size(); i++) {
                        if (q.isEmpty()) {
                            filtered.add(i);
                            continue;
                        }
                        String label = labels[i] == null ? "" : labels[i];
                        String key = keys[i] == null ? "" : keys[i];
                        String pkg = source.get(i).pkg == null ? "" : source.get(i).pkg;
                        if (com.jin.freeze.core.SearchMatch.matchesApp(label, key, 0, q)
                                || com.jin.freeze.core.SearchMatch.matchesApp(label, pkg, 0, q)) {
                            filtered.add(i);
                        }
                    }
                    if (adapterRef[0] != null) {
                        adapterRef[0].notifyDataSetChanged();
                    }
                    LinearLayout.LayoutParams lp =
                            (LinearLayout.LayoutParams) lv.getLayoutParams();
                    lp.height = Math.min(rowH * Math.max(1, filtered.size()), maxH);
                    lv.setLayoutParams(lp);
                });

        syncNeutral[0] = () -> {
            if (holder[0] == null) {
                return;
            }
            android.widget.Button nb = holder[0].getButton(AlertDialog.BUTTON_NEUTRAL);
            if (nb == null) {
                return;
            }
            nb.setText(FreezeListActivity.multiButtonLabel(multi[0], checked, source.size()));
        };

        final AlertDialog dialog = new AlertDialog.Builder(__jinHost)
                .setView(root)
                .setNeutralButton("多选", null)
                .setNegativeButton("取消", null)
                .create();
        holder[0] = dialog;
        final boolean[] saved = {false};
        okBtn.setOnClickListener(v -> {
            Set<String> next = new HashSet<>();
            for (int i = 0; i < keys.length; i++) {
                if (checked.contains(keys[i])) {
                    next.add(keys[i]);
                }
            }
            __jinHost.tombLiteController.setTombSetKeys(systemMode, next);
            FreezeSync.syncAsync(__jinHost);
            __jinHost.rebindCells();
            __jinHost.tombLiteController.refreshTombSetSummary(systemMode);
            if (systemMode) {
                __jinHost.toast(next.isEmpty() ? "已清空执行即停的系统应用"
                        : "已保存 " + next.size() + " 个执行即停的系统应用");
            } else {
                __jinHost.toast(next.isEmpty() ? "已清空不执行即停的应用"
                        : "已保存 " + next.size() + " 个不执行即停的应用");
            }
            saved[0] = true;
            dialog.dismiss();
            if (onSaved != null) {
                onSaved.run();
            }
        });
        dialog.show();
        searchBar.bindDialog(dialog);
        Ui.roundAlertDialog(dialog);
        __jinHost.applySettingsAlignment(dialog);
        dialog.setOnDismissListener(d -> {
            if (!saved[0] && onCancel != null && !__jinHost.isFinishing() && !__jinHost.isDestroyed()) {
                onCancel.run();
            }
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (multi[0] == 0) {
                multi[0] = 1;
            } else {
                FreezeListActivity.toggleAllOrInvert(checked, keys, source.size());
            }
            adapter.notifyDataSetChanged();
            syncNeutral[0].run();
        });
    }


}
