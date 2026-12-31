package com.jin.freeze.ui;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.StatsStore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统计事件：最近 7 天与今日的冻结/解冻流水聚合、趣味周报、趋势图、解冻次数排行、
 * 每个应用的冻结收益。卡片样式与「正在运行列表」一致，走 JinPanelActivity 居中面板。
 */
public class StatsActivity extends JinPanelActivity {

    private LinearLayout content;
    private TextView loadingView;
    private StatsStore.Snapshot snapshot;
    private boolean loading;
    private boolean rankToday = true;
    private boolean freezeRankToday = true;
    private boolean benefitToday = true;
    private LinearLayout rankBody;
    private LinearLayout freezeRankBody;
    private LinearLayout benefitBody;

    private final Map<String, String> labelCache = new HashMap<>();

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        setPanelTitle("压解记录");
        alignPanelTitleToContent();
        hidePanelClose();
        // 与「正在运行」保持同一标题行高：那边右上角有 40dp 搜索按钮，补 40dp 透明占位。
        View statsTitle = findViewById(R.id.panel_title);
        if (statsTitle != null && statsTitle.getParent() instanceof android.view.ViewGroup) {
            android.view.ViewGroup titleBar = (android.view.ViewGroup) statsTitle.getParent();
            View spacer = new View(this);
            titleBar.addView(spacer, new LinearLayout.LayoutParams(
                    Ui.dp(this, 40), Ui.dp(this, 40)));
        }

        loadingView = Ui.text(this, "正在汇总最近 7 天冻结事件…", 12, Ui.TEXT_SECONDARY, false);
        loadingView.setLineSpacing(Ui.dp(this, 2), 1f);
        body.addView(loadingView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        body.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        load();
    }

    private void load() {
        if (loading) {
            return;
        }
        loading = true;
        new Thread(() -> {
            StatsStore.Snapshot snap = null;
            try {
                snap = StatsStore.load(getApplicationContext());
            } catch (Throwable ignored) {
            }
            final StatsStore.Snapshot result = snap;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loading = false;
                snapshot = result;
                if (loadingView != null) {
                    loadingView.setVisibility(View.GONE);
                }
                render(result);
            });
        }, "jin-stats").start();
    }

    private void render(StatsStore.Snapshot snap) {
        content.removeAllViews();
        if (snap == null || snap.week == null || snap.today == null) {
            TextView empty = Ui.text(this, "读取统计失败，请稍后重试", 12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 20));
            content.addView(empty);
            return;
        }
        content.addView(periodSectionTitle("压制次数", freezeRankToday, today -> {
            freezeRankToday = today;
            updateFreezeRankSection();
        }));
        freezeRankBody = new LinearLayout(this);
        freezeRankBody.setOrientation(LinearLayout.VERTICAL);
        content.addView(freezeRankBody);
        updateFreezeRankSection();
        content.addView(space(12));
        content.addView(periodSectionTitle("解禁次数", rankToday, today -> {
            rankToday = today;
            updateRankSection();
        }));
        rankBody = new LinearLayout(this);
        rankBody.setOrientation(LinearLayout.VERTICAL);
        content.addView(rankBody);
        updateRankSection();
        content.addView(space(12));
        content.addView(periodSectionTitle("统计数据", benefitToday, today -> {
            benefitToday = today;
            updateBenefitSection();
        }));
        benefitBody = new LinearLayout(this);
        benefitBody.setOrientation(LinearLayout.VERTICAL);
        content.addView(benefitBody);
        updateBenefitSection();
    }

    private View space(int dp) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, Ui.dp(this, dp)));
        return v;
    }


    /** 栏目标题 + 「· 今日 ▾」切换，标题与排行数字「1」左缘对齐；每个栏目独立切换。 */
    private View periodSectionTitle(String title, boolean today, PeriodListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), 0, Ui.dp(this, 6));

        row.addView(Ui.text(this, title, 12, Ui.TEXT_SECONDARY, false));
        row.addView(Ui.text(this, " · ", 12, Ui.TEXT_SECONDARY, false));

        final String[] labels = {"今日", "近7日"};
        final boolean[] cur = {today};
        TextView chip = Ui.text(this, (cur[0] ? labels[0] : labels[1]) + " ▾",
                10, Ui.TEXT_SECONDARY, false);
        chip.setOnClickListener(v -> Ui.showChipMenu(chip, labels,
                cur[0] ? 0 : 1, i -> {
                    boolean newToday = i == 0;
                    if (newToday == cur[0]) {
                        return;
                    }
                    cur[0] = newToday;
                    chip.setText(labels[i] + " ▾");
                    listener.onChanged(newToday);
                }));
        row.addView(chip);
        return row;
    }

    private interface PeriodListener {
        void onChanged(boolean today);
    }

    /** 栏目标题 + 右侧「今日 ▾ / 近7日 ▾」胶囊，交互与「正在运行」的全部/系统/用户筛选一致。 */

    private void updateRankSection() {
        if (rankBody == null || snapshot == null || snapshot.week == null || snapshot.today == null) {
            return;
        }
        rankBody.removeAllViews();
        StatsStore.Summary s = rankToday ? snapshot.today : snapshot.week;
        rankBody.addView(buildRankList(s.unfreezeTop, rankToday, false));
    }

    private void updateFreezeRankSection() {
        if (freezeRankBody == null || snapshot == null || snapshot.week == null || snapshot.today == null) {
            return;
        }
        freezeRankBody.removeAllViews();
        StatsStore.Summary s = freezeRankToday ? snapshot.today : snapshot.week;
        freezeRankBody.addView(buildRankList(s.stubbornTop, freezeRankToday, true));
    }

    private void updateBenefitSection() {
        if (benefitBody == null || snapshot == null || snapshot.week == null || snapshot.today == null) {
            return;
        }
        benefitBody.removeAllViews();
        StatsStore.Summary s = benefitToday ? snapshot.today : snapshot.week;
        benefitBody.addView(buildBenefitList(s, benefitToday));
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackgroundResource(R.drawable.bg_menu_item);
        int px = 0;
        int py = Ui.dp(this, 12);
        c.setPadding(px, py, px, py);
        return c;
    }

    private TextView line(String text, float size, int color, boolean bold) {
        TextView t = Ui.text(this, text, size, color, bold);
        t.setLineSpacing(Ui.dp(this, 2), 1f);
        return t;
    }





    private View buildRankList(List<StatsStore.AppStat> list, boolean today, boolean freezeMode) {
        if (list == null || list.isEmpty()) {
            String msg;
            if (freezeMode) {
                msg = today ? "今日还没有压制记录" : "近 7 天还没有压制记录";
            } else {
                msg = today ? "今日还没有解冻记录" : "近 7 天还没有解冻记录";
            }
            TextView empty = line(msg, 11.5f, Ui.TEXT_SECONDARY, false);
            empty.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
            return empty;
        }
        int max = 1;
        for (StatsStore.AppStat st : list) {
            max = Math.max(max, rankCount(st, freezeMode));
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int rowH = Ui.dp(this, 42);
        int rank = 1;
        for (StatsStore.AppStat st : list) {
            box.addView(rankRow(rank++, st, max, freezeMode),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH));
        }
        return capFive(box, rowH * 4, list.size());
    }

    /** 列表最多露出 4 行，多出来的在列表区域内用手指滑动查看。 */
    private View capFive(View content, int maxHeightPx, int count) {
        if (count <= 4) {
            return content;
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setFillViewport(false);
        sv.setNestedScrollingEnabled(true);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, maxHeightPx));
        sv.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    private int rankCount(StatsStore.AppStat st, boolean freezeMode) {
        return freezeMode ? st.freezeCount + st.refreezeCount : st.unfreezeCount;
    }

    private View rankRow(int rank, StatsStore.AppStat st, int max, boolean freezeMode) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42)));

        TextView num = line(String.valueOf(rank), 12, rank <= 3 ? Ui.BLUE : Ui.TEXT_SECONDARY, true);
        num.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(Ui.dp(this, 20),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(num, nlp);

        ImageView icon = appIconView(st.key);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28));
        ilp.rightMargin = Ui.dp(this, 9);
        row.addView(icon, ilp);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        TextView name = line(labelFor(st.key), 12.5f, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(name);
        int countVal = rankCount(st, freezeMode);
        row.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView count = line(countVal + " 次", 12, Ui.BLUE, true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(this, 8);
        row.addView(count, clp);
        return row;
    }

    private View buildBenefitList(StatsStore.Summary range, boolean today) {
        if (range.benefitTop.isEmpty()) {
            LinearLayout c = card();
            TextView empty = line((today ? "今日" : "近 7 天")
                            + "还没有冻结事件。\n开启 LSPosed / RootFlash / Shizuku 特权并冻结应用后，这里会出现每个应用的冻结收益。",
                    11.5f, Ui.TEXT_SECONDARY, false);
            c.addView(empty);
            return c;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int rank = 1;
        for (StatsStore.AppStat st : range.benefitTop) {
            box.addView(benefitRow(rank++, st));
        }
        int slotPx = Ui.dp(this, 48 + 4);
        return capFive(box, slotPx * 4, range.benefitTop.size());
    }

    private View benefitRow(int rank, StatsStore.AppStat st) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        rlp.topMargin = rank == 1 ? 0 : Ui.dp(this, 4);
        row.setLayoutParams(rlp);

        TextView num = line(String.valueOf(rank), 12,
                rank <= 3 ? Ui.BLUE : Ui.TEXT_SECONDARY, true);
        num.setGravity(Gravity.CENTER);
        row.addView(num, new LinearLayout.LayoutParams(Ui.dp(this, 20),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView icon = appIconView(st.key);
        int iconPx = Ui.dp(this, 32);
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(Math.max(Ui.dp(this, 6), (int) (iconPx * 0.18f)));
        icon.setBackground(round);
        icon.setClipToOutline(true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconPx, iconPx);
        ilp.rightMargin = Ui.dp(this, 10);
        row.addView(icon, ilp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView name = line(labelFor(st.key), 13.5f, Ui.TEXT_PRIMARY, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        int freezes = st.freezeCount + st.refreezeCount;
        String detail = "压 " + StatsStore.formatDuration(st.frozenMs)
                + " · 解 " + StatsStore.formatDuration(st.unfrozenMs);
        if (st.refreezeCount > 0) {
            detail += " · 回冻 " + st.refreezeCount + " 次";
        }
        TextView sub = line(detail, 10.5f, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 2), 0, 0);
        left.addView(sub);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView count = line("压" + freezes + "/解" + st.unfreezeCount + "次",
                12, Ui.BLUE, true);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(this, 8);
        row.addView(count, clp);
        return row;
    }



    private ImageView appIconView(String key) {
        ImageView iv = new ImageView(this);
        String pkg = StatsStore.packagePart(key);
        Drawable d = null;
        try {
            d = AppIconCache.peek(this, pkg);
            if (d == null) {
                ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
                d = AppIconCache.load(this, pkg, ai);
            }
        } catch (Throwable ignored) {
        }
        if (d == null) {
            try {
                d = getPackageManager().getDefaultActivityIcon();
            } catch (Throwable ignored) {
            }
        }
        if (d != null) {
            iv.setImageDrawable(d);
        }
        return iv;
    }

    private String labelFor(String key) {
        if (key == null || key.isEmpty()) {
            return "未知应用";
        }
        String cached = labelCache.get(key);
        if (cached != null) {
            return cached;
        }
        String pkg = StatsStore.packagePart(key);
        String label = pkg;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = ai.loadLabel(pm);
            if (cs != null && cs.length() > 0) {
                label = cs.toString();
            }
        } catch (Throwable ignored) {
        }
        if (key.contains("@")) {
            label = label + " · 分身";
        }
        labelCache.put(key, label);
        return label;
    }

}