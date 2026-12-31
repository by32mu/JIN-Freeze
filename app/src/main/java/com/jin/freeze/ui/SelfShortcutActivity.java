package com.jin.freeze.ui;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.IconPick;
import com.jin.freeze.core.SelfShortcutStore;
import com.jin.freeze.core.ShortcutStore;
import com.jin.freeze.core.ShortcutSync;
import com.jin.freeze.core.TagIndex;
import com.jin.freeze.core.TileStore;
import com.jin.freeze.tile.PageTileService;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 设置 → 快捷方式管理 →「添加凚自身快捷方式」。
 *
 * <p>八个动作：一键压制 / 一键解禁（可按分组）、开/关隐藏应用、开/关白名单、
 * 压制并锁屏 / 解禁并锁屏（后四个都是整机动作，不看分组）。
 * 建出来的桌面图标点一下就执行，执行时弹带凚图标的自绘提示（{@link FrozenTip}）。
 *
 * <p>名字和图标复用现成的 {@link ShortcutPrompt} 卡片（与「添加到桌面」同一个弹窗）；
 * 不选图就用默认图：冻结 / 解冻沿用长按凚图标里那两条的雪花与解冻图，隐藏用眼睛、
 * 白名单用盾牌、锁屏用锁头。
 *
 * <p>执行不在这里做：图标点开走 {@link QuickLaunchActivity}，冻结/解冻带分组 extra 复用整批通道，
 * 两个开关复用 {@link com.jin.freeze.core.SwitchActions}（与快捷设置磁贴同一份实现），
 * 压制并锁屏 / 解禁并锁屏都走 {@link com.jin.freeze.core.LockScreen}（与 Hail 一样注入电源键）。
 */
public class SelfShortcutActivity extends JinPanelActivity {

    /** 动作 + 按钮文案，按两列四行摆。锁屏两条照 Hail 的 LOCK / LOCK_FREEZE。 */
    private static final String[][] ACTIONS = {
            {SelfShortcutStore.ACT_FREEZE, "一键压制"},
            {SelfShortcutStore.ACT_UNFREEZE, "一键解禁"},
            {SelfShortcutStore.ACT_HIDE_ON, "开启隐藏应用"},
            {SelfShortcutStore.ACT_HIDE_OFF, "关闭隐藏应用"},
            {SelfShortcutStore.ACT_WL_ON, "开启白名单"},
            {SelfShortcutStore.ACT_WL_OFF, "关闭白名单"},
            {SelfShortcutStore.ACT_LOCK_FREEZE, "压制并锁屏"},
            {SelfShortcutStore.ACT_LOCK, "解禁并锁屏"},
            {SelfShortcutStore.ACT_OPEN_PANEL, "打开半屏列表"},
    };

    /** 当前选中的动作。 */
    private String action = SelfShortcutStore.ACT_FREEZE;
    /** 勾选的分组 id；空集 = 全部应用。 */
    private final Set<String> checked = new HashSet<>();

    /** 动作按钮：action → 按钮。 */
    private final Map<String, TextView> cells = new LinkedHashMap<>();
    /** 分组区（标题 / 复选列表 / 说明）：两个总开关不看分组，整块收起。 */
    private TextView tagTitle;
    /** 分组整条（横向滚动，分组多了左右划）。 */
    private android.widget.HorizontalScrollView tagScroll;
    /** 分组胶囊：tagId → 胶囊，点一下切选中态。 */
    private final Map<String, TextView> tagPills = new LinkedHashMap<>();
    private TextView tagNote;
    private LinearLayout listBox;
    private TextView tileTitle;
    private LinearLayout tileBox;

    /** 命名 + 换图标：与设置页「创建快捷方式列表 / 添加到桌面」共用同一个弹窗。 */
    private final ShortcutPrompt prompt = new ShortcutPrompt(this);

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        setPanelTitle("添加凚自身快捷方式");

        TextView note = Ui.text(this,
                "选一个动作，建到桌面或磁贴。压制 / 解禁可按分组挑应用；隐藏、白名单、锁屏是整机动作。打开半屏列表会以无动画悬浮窗弹出。",
                12, Ui.TEXT_SECONDARY, false);
        note.setLineSpacing(Ui.dp(this, 2), 1f);
        note.setPadding(Ui.dp(this, 4), 0, 0, 0);
        body.addView(note, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 1. 动作：两列三行
        body.addView(section("动作"));
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < ACTIONS.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(cell(ACTIONS[i][0], ACTIONS[i][1]), cellLp(4, 3));
            if (i + 1 < ACTIONS.length) {
                row.addView(cell(ACTIONS[i + 1][0], ACTIONS[i + 1][1]), cellLp(3, 4));
            } else {
                // 动作数量为奇数时，最后一颗仍占半行，右侧留空保持两列网格对齐
                android.view.View spacer = new android.view.View(this);
                row.addView(spacer, cellLp(3, 4));
            }
            grid.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        body.addView(grid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        paintCells();

        // 2. 分组（只对冻结 / 解冻有效）
        tagTitle = section("分组");
        body.addView(tagTitle);
        // 分组横着排：一行胶囊，多了左右划（与设置页 / 选择应用同一套胶囊底）
        LinearLayout tagRow = new LinearLayout(this);
        tagRow.setOrientation(LinearLayout.HORIZONTAL);
        tagRow.setGravity(Gravity.CENTER_VERTICAL);
        List<TagIndex.Tag> tabs = TagIndex.tabs(this);
        boolean first = true;
        for (TagIndex.Tag tag : tabs) {
            TextView pill = tagPill(tag);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!first) {
                plp.leftMargin = Ui.dp(this, 6);
            }
            first = false;
            tagRow.addView(pill, plp);
        }
        // 收尾留一格，最右那颗胶囊不会贴边被切
        tagRow.setPadding(0, 0, Ui.dp(this, 4), 0);

        tagScroll = new android.widget.HorizontalScrollView(this);
        tagScroll.setHorizontalScrollBarEnabled(false);
        // 不裁切：胶囊的圆头在滚动边缘不会被削平
        tagScroll.setClipToPadding(false);
        tagScroll.addView(tagRow, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 2);
        body.addView(tagScroll, slp);

        tagNote = Ui.text(this, "一个都不勾 = 整机生效；勾了只处理这些分组下的应用", 10,
                Ui.TEXT_SECONDARY, false);
        tagNote.setPadding(Ui.dp(this, 4), 0, 0, 0);
        // 与上面分组格拉开一点距离，不然贴着像分组的附属文字
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        noteLp.topMargin = Ui.dp(this, 10);
        body.addView(tagNote, noteLp);

        // 3. 创建：桌面 / 磁贴两个按钮并排一行（用户 2026-12-13 要求一行）
        LinearLayout createRow = new LinearLayout(this);
        createRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView create = Ui.text(this, "创建到桌面", 14, 0xFFFFFFFF, true);
        create.setGravity(Gravity.CENTER);
        create.setMinHeight(Ui.dp(this, 44));
        create.setBackgroundResource(R.drawable.bg_btn_blue);
        create.setOnClickListener(v -> promptCreate());
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        createRow.addView(create, lp1);

        // 3.5 创建到磁贴：默认磁贴去掉之后，开关/一键冻结这些从这里占一个快捷设置槽位
        TextView createTile = Ui.text(this, "创建到磁贴", 14, Ui.BLUE, true);
        createTile.setGravity(Gravity.CENTER);
        createTile.setMinHeight(Ui.dp(this, 44));
        createTile.setBackgroundResource(R.drawable.bg_btn_blue_soft);
        createTile.setOnClickListener(v -> promptTile());
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = Ui.dp(this, 8);
        createRow.addView(createTile, lp2);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 18);
        body.addView(createRow, rlp);

        // 3.6 已绑定磁贴：解除自身快捷方式所占的 QS 槽位，避免只能覆盖不能清理
        tileTitle = section("已绑定磁贴");
        body.addView(tileTitle);
        tileBox = new LinearLayout(this);
        tileBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(tileBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 4. 已创建
        body.addView(section("已创建"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(listBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        renderList();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // 选图片的结果交给弹窗自己消费（它会换掉预览图）
        prompt.onActivityResult(requestCode, resultCode, data);
    }

    /** 一颗分组胶囊：多选，选中的换浅蓝底深蓝字；一个都不选 = 全部应用。 */
    private TextView tagPill(final TagIndex.Tag tag) {
        final TextView pill = new TextView(this);
        pill.setText(tag.name);
        pill.setTextSize(12);
        pill.setTypeface(null, android.graphics.Typeface.BOLD);
        pill.setGravity(Gravity.CENTER);
        pill.setMinHeight(Ui.dp(this, 32));
        pill.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6));
        pill.setBackground(PillStyle.bgStrong(this, false));
        pill.setTextColor(PillStyle.textColor(this, false));
        pill.setOnClickListener(v -> {
            boolean on = !checked.contains(tag.id);
            if (on) {
                checked.add(tag.id);
            } else {
                checked.remove(tag.id);
            }
            v.setBackground(PillStyle.bgStrong(this, on));
            ((TextView) v).setTextColor(PillStyle.textColor(this, on));
        });
        tagPills.put(tag.id, pill);
        return pill;
    }

    private TextView section(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), 0, Ui.dp(this, 4));
        return t;
    }

    private LinearLayout.LayoutParams cellLp(int left, int right) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(this, left);
        lp.rightMargin = Ui.dp(this, right);
        lp.bottomMargin = Ui.dp(this, 6);
        return lp;
    }

    /**
     * 一个动作按钮：胶囊底与文字色直接取「选择应用」页那排分组胶囊的同一套口径
     * （{@link PillStyle}），未选中也是蓝字加粗，点下去换选中态那股浅蓝。
     */
    private TextView cell(final String act, String text) {
        TextView t = Ui.text(this, text, 13, Ui.BLUE, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(Ui.dp(this, 40));
        t.setBackground(PillStyle.bgStrong(this, false));
        t.setOnClickListener(v -> {
            if (!act.equals(action)) {
                action = act;
                paintCells();
            }
        });
        cells.put(act, t);
        return t;
    }

    private void paintCells() {
        for (Map.Entry<String, TextView> e : cells.entrySet()) {
            boolean on = e.getKey().equals(action);
            TextView t = e.getValue();
            t.setBackground(PillStyle.bgStrong(this, on));
            t.setTextColor(PillStyle.textColor(this, on));
        }
        // 隐藏 / 白名单 / 锁屏都是整机动作，分组区整块收起，免得让人以为能按分组挑
        boolean usesTags = SelfShortcutStore.usesTags(action);
        int vis = usesTags ? View.VISIBLE : View.GONE;
        if (tagTitle != null) {
            tagTitle.setVisibility(vis);
        }
        if (tagScroll != null) {
            tagScroll.setVisibility(vis);
        }
        if (tagNote != null) {
            tagNote.setVisibility(vis);
        }
    }

    /** 默认图标：冻结/解冻沿用长按凚图标里那两条的雪花与解冻图，其余按动作各给一张。 */
    private int defaultIconRes() {
        return iconResOf(action);
    }

    private Drawable defaultIconDrawable() {
        return androidx.core.content.ContextCompat.getDrawable(this, defaultIconRes());
    }

    private boolean usesTags() {
        return SelfShortcutStore.usesTags(action);
    }

    /** 默认名：动作名；冻结 / 解冻再加第一个分组（多于一个写「等」）。 */
    private String defaultName() {
        String base = SelfShortcutStore.actionLabel(action);
        if (!usesTags() || checked.isEmpty()) {
            return base;
        }
        String first = null;
        for (TagIndex.Tag t : TagIndex.tabs(this)) {
            if (!checked.contains(t.id)) {
                continue;
            }
            if (first == null) {
                first = t.name;
            } else {
                return base + " · " + first + "等";
            }
        }
        return first == null ? base : base + " · " + first;
    }

    /**
     * 打开现成的命名/换图卡片：不选图就用默认图标，名字留空回落到默认名。
     *
     * <p>这层弹窗把动作选择页整块盖住（用户口径「隐藏上一页的窗口，返回时再显示」）：
     * 面板用 INVISIBLE 藏起来，只留弹窗；点「返回」或「确定」收起时由 onDismiss 原样恢复。
     * 左侧按钮文案也按这层流程改成「返回」，与别的「添加到桌面」入口无关。
     */
    private void promptCreate() {
        setPanelHiddenForDialog(true);
        prompt.show("添加到桌面", defaultName(), "", defaultIconDrawable(),
                (name, iconPath) -> create(name, iconPath),
                "返回", () -> setPanelHiddenForDialog(false));
    }

    /** 创建到磁贴：复用「创建快捷方式」的槽位弹窗，默认图用动作自带的图标（不再用槽位数字）。 */
    private void promptTile() {
        setPanelHiddenForDialog(true);
        final String act = action;
        int cur = TileStore.slotOf(this, TileStore.SELF_PKG, act);
        prompt.showTile("创建到磁贴", defaultName(), "", defaultIconDrawable(),
                TileStore.SELF_PKG, act, cur,
                (name, iconPath, slot) -> bindTile(name, iconPath, slot),
                "返回", () -> setPanelHiddenForDialog(false));
    }

    /**
     * 绑到磁贴槽位：同一动作再绑一次是原地更新（名字 / 图标 / 分组跟着走）。
     *
     * <p>槽位里存 key = 分组表（逗号分隔，空 = 全部）、cls = 动作名，
     * 点磁贴时 {@link PageTileService} 按这两个字段走 QuickLaunchActivity 的同一条执行链。
     */
    private void bindTile(String name, String iconPath, int wantedSlot) {
        final String act = action;
        final java.util.TreeSet<String> picked = new java.util.TreeSet<>();
        if (SelfShortcutStore.usesTags(act)) {
            picked.addAll(checked);
        }
        final String key = android.text.TextUtils.join(",", picked);
        final String finalName = name == null || name.trim().isEmpty() ? defaultName() : name.trim();
        final String finalIcon = iconPath == null ? "" : iconPath;
        int slot = wantedSlot > 0
                ? TileStore.bindForce(this, wantedSlot, key, finalName,
                TileStore.SELF_PKG, act, finalIcon)
                : TileStore.alloc(this, key, finalName, TileStore.SELF_PKG, act, finalIcon);
        if (slot == 0) {
            JinToast.show(this, "这个磁贴位置不可用，换一个试试");
            return;
        }
        PageTileService.refreshSlots(this);
        Bitmap bmp = PageTileService.boundBitmap(this, TileStore.slot(this, slot));
        PageTileService.requestAdd(this, slot, finalName, bmp);
        JinToast.show(this, "已绑定到磁贴 " + slot + "，确认后生效");
        renderTiles();
    }

    /**
     * 建桌面图标。
     *
     * <p>ID 由「动作 + 分组组合」稳定生成：同一个组合再建一次是原地更新名字/图标，
     * 不会在桌面上多出第二个一模一样的图标；换了分组就是另一个 ID、另一个图标。
     */
    private void create(String name, String iconPath) {
        final String act = action;
        final boolean tags = SelfShortcutStore.usesTags(act);
        final Set<String> picked = tags ? new HashSet<>(checked) : new HashSet<String>();
        final String id = SelfShortcutStore.newId(act, picked);
        final String finalName = name == null || name.trim().isEmpty() ? defaultName() : name.trim();
        final String finalIcon = iconPath == null ? "" : iconPath;

        // 只带 action 的隐式 Intent（Hail 同款，口径见 SelfShortcutStore.buildIntent）。
        // 不 setComponent、不 setPackage、不加 FLAG_ACTIVITY_NEW_TASK —— 这三样任一存在，
        // 桌面就会按「打开凚的一个页面」处理，点下去先播应用打开动画 / 启动画面。
        Intent in = SelfShortcutStore.buildIntent(act, picked);

        // 与动态快捷方式同源渲染（144px 位图），桌面上的图标看起来一致
        Bitmap def = ShortcutSync.renderIcon(this, defaultIconRes());
        SelfShortcutStore.add(this, new SelfShortcutStore.Rec(
                id, act, picked, finalName, finalIcon, System.currentTimeMillis()));

        if (ShortcutPin.hasPinned(this, id)) {
            // 同组合的图标已经在桌面：直接刷新名字和图标，桌面位置不动
            Bitmap custom = IconPick.load(finalIcon);
            Bitmap bmp = custom != null ? custom : def;
            // 连 Intent 一起刷：老图标记的是「显式指向中转页」，这里换成隐式才会静默启动
            boolean ok = ShortcutPin.updatePinnedBitmap(this, id, finalName, bmp, in);
            JinToast.show(this, ok ? "已更新桌面图标" : "桌面图标已存在");
        } else {
            ShortcutPin.pinSelf(this, id, finalName, def, finalIcon, in);
            JinToast.show(this, "已创建「" + finalName + "」");
        }
        if (listBox != null) {
            listBox.postDelayed(this::renderList, 900);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从桌面回来（可能刚删了图标）：状态重对一遍
        renderList();
    }

    private void renderList() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        renderTiles();
        List<SelfShortcutStore.Rec> all = SelfShortcutStore.list(this);
        if (all.isEmpty()) {
            TextView empty = Ui.text(this, "还没有创建过。上面选好动作，点「创建到桌面」或「创建到磁贴」就行。",
                    12, Ui.TEXT_SECONDARY, false);
            empty.setLineSpacing(Ui.dp(this, 2), 1f);
            empty.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), 0, Ui.dp(this, 6));
            listBox.addView(empty);
            return;
        }
        Set<String> pinned = ShortcutStore.pinnedIds(this);
        for (SelfShortcutStore.Rec r : all) {
            listBox.addView(recRow(r, pinned.contains(r.id)));
        }
    }

    /** 已绑定磁贴：只列「凚自身快捷方式」占用的槽位，并提供解绑入口。 */
    private void renderTiles() {
        if (tileBox == null) {
            return;
        }
        tileBox.removeAllViews();
        List<TileStore.Slot> bound = new java.util.ArrayList<>();
        for (int i = 1; i <= TileStore.SLOTS; i++) {
            TileStore.Slot s = TileStore.slot(this, i);
            if (s != null && TileStore.SELF_PKG.equals(s.pkg)) {
                bound.add(s);
            }
        }
        boolean has = !bound.isEmpty();
        if (tileTitle != null) {
            tileTitle.setVisibility(has ? View.VISIBLE : View.GONE);
        }
        tileBox.setVisibility(has ? View.VISIBLE : View.GONE);
        for (TileStore.Slot s : bound) {
            tileBox.addView(tileRow(s));
        }
    }

    private View tileRow(final TileStore.Slot s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        TextView slot = Ui.text(this, "磁贴 " + s.slot, 12, Ui.BLUE, true);
        row.addView(slot);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        String title = s.name == null || s.name.trim().isEmpty()
                ? SelfShortcutStore.actionLabel(s.cls) : s.name;
        TextView name = Ui.text(this, title, 14, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        String subText = SelfShortcutStore.actionLabel(s.cls);
        if (SelfShortcutStore.usesTags(s.cls)) {
            Set<String> tags = new HashSet<>();
            if (s.key != null && !s.key.isEmpty()) {
                for (String id : s.key.split(",")) {
                    if (!id.isEmpty()) {
                        tags.add(id);
                    }
                }
            }
            subText = subText + " · " + SelfShortcutStore.tagsText(this, tags);
        }
        TextView sub = Ui.text(this, subText, 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 3), 0, 0);
        texts.addView(sub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(this, 10);
        row.addView(texts, tlp);

        TextView unbind = Ui.text(this, "解绑", 12, 0xFFD64545, false);
        unbind.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        unbind.setBackgroundResource(tv.resourceId);
        unbind.setOnClickListener(v -> unbindTile(s.slot));
        row.addView(unbind, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void unbindTile(int slot) {
        TileStore.free(this, slot);
        PageTileService.refreshSlots(this);
        JinToast.show(this, "已解绑磁贴 " + slot + "，快捷设置里可长按移除");
        renderTiles();
    }

    /** 已创建的一行：图标 + 名称 + 动作（+ 分组）+ 桌面状态 + 删除。 */
    private View recRow(final SelfShortcutStore.Rec r, boolean onDesktop) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 9), 0, Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Bitmap custom = IconPick.load(r.iconPath);
        if (custom != null) {
            icon.setImageBitmap(custom);
        } else {
            icon.setImageResource(iconResOf(r.action));
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Ui.dp(this, 32), Ui.dp(this, 32));
        ilp.rightMargin = Ui.dp(this, 12);
        row.addView(icon, ilp);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.text(this, r.name, 14, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        String subText = SelfShortcutStore.actionLabel(r.action);
        if (r.usesTags()) {
            subText = subText + " · " + SelfShortcutStore.tagsText(this, r.tags);
        }
        TextView sub = Ui.text(this, subText, 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 3), 0, 0);
        texts.addView(sub);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView state = Ui.text(this, onDesktop ? "已在桌面" : "已停用", 12,
                onDesktop ? Ui.BLUE : Ui.TEXT_SECONDARY, onDesktop);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(this, 8);
        row.addView(state, slp);

        TextView del = Ui.text(this, "删除", 12, 0xFFD64545, false);
        del.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        android.util.TypedValue tv = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        del.setBackgroundResource(tv.resourceId);
        del.setOnClickListener(v -> remove(r));
        row.addView(del, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private int iconResOf(String act) {
        // 与台账同一份映射（迁移旧图标时也用这张表挑图）
        return SelfShortcutStore.iconResOf(act);
    }

    /** 删除：桌面图标停用（变灰、长按可删）+ 台账移除 + 专用图片一起清掉。 */
    private void remove(SelfShortcutStore.Rec r) {
        ShortcutPin.removePinned(this, r.id);
        SelfShortcutStore.remove(this, r.id);
        // 同一个动作 + 分组对应的磁贴槽位一并解绑，避免残留无法清理的槽位
        String key = "";
        if (SelfShortcutStore.usesTags(r.action)) {
            key = android.text.TextUtils.join(",", new java.util.TreeSet<>(r.tags));
        }
        boolean tileFreed = false;
        for (int i = 1; i <= TileStore.SLOTS; i++) {
            TileStore.Slot s = TileStore.slot(this, i);
            if (s != null && TileStore.SELF_PKG.equals(s.pkg)
                    && r.action.equals(s.cls) && key.equals(s.key)) {
                TileStore.free(this, i);
                tileFreed = true;
            }
        }
        if (tileFreed) {
            PageTileService.refreshSlots(this);
        }
        IconPick.delete(r.iconPath);
        JinToast.show(this, "已删除；桌面图标如有会变灰，长按可删");
        renderList();
    }
}