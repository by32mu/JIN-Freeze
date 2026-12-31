package com.jin.freeze.ui;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.ShortcutStore;

import java.util.List;
import java.util.Set;

/**
 * 设置 → 特殊功能 →「快捷方式管理」→「创建快捷方式列表」：创建过的页面快捷方式都在这。
 *
 * <p>创建入口在长按图标 → 应用管理 → 创建快捷方式；这里只管查看、启动、加桌面/磁贴、
 * 暂时停用与删除记录。系统只保留「此刻被桌面固定着」的记录，所以另外存了一份台账
 * （ShortcutStore），桌面上被停用的图标在这里显示成「已停用」，可以一键加回去。
 *
 * <p>卡片尺寸沿用居中卡片默认值：与「正在运行」同宽同高。
 */
public class ShortcutListActivity extends JinPanelActivity {

    private LinearLayout listBox;
    /** 添加到桌面 / 磁贴时的命名 + 图标卡片。 */
    private final ShortcutPrompt prompt = new ShortcutPrompt(this);
    private TextView summaryView;
    /** 当前展开动作区的记录 id；空串表示都收起。 */
    private String openId = "";
    /** 搜索关键词（小写）：匹配快捷方式名、包名或组件名。 */
    private String query = "";
    /** 标题栏搜索入口（放大镜 ↔ 输入框）；没有标题栏时为 null。 */
    private PanelSearchBar searchBar;

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        // 卡片宽度与首页搜索框齐平（屏宽 - 42dp），与正在运行/应用详情等页面统一
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        setPanelTitle("创建快捷方式列表");
        alignPanelTitleToContent();
        // 与耗电审计 / 正在运行共用同一套标题栏搜索：放大镜点开就地换输入框
        hidePanelClose();
        searchBar = PanelSearchBar.install(this, q -> {
            query = q == null ? "" : q.toLowerCase(java.util.Locale.US);
            render();
        });

        summaryView = Ui.text(this, "正在读取…", 12, Ui.TEXT_SECONDARY, false);
        summaryView.setLineSpacing(Ui.dp(this, 2), 1f);
        body.addView(summaryView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 4);
        body.addView(listBox, llp);

        render();
    }

    /** 搜索框开着时，返回键先收搜索，不关页面。 */
    @Override
    public void onBackPressed() {
        if (searchBar != null && searchBar.onBack()) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        prompt.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 每次进列表让磁贴重跑一遍 onStartListening：改过默认图标 / 换过自定义图之后，
        // 系统不会自己重建磁贴，进来一次就把图标和台账对齐
        com.jin.freeze.tile.PageTileService.refreshSlots(this);
        // 从桌面回来（可能刚在桌面上删了图标）：状态重新对一遍
        render();
    }

    private void render() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        List<ShortcutStore.Rec> list = ShortcutStore.list(this);
        Set<String> pinned = ShortcutStore.pinnedIds(this);
        int alive = 0;
        for (ShortcutStore.Rec r : list) {
            if (pinned.contains(r.id)) {
                alive++;
            }
        }
        if (summaryView != null) {
            summaryView.setText(list.isEmpty()
                    ? "还没有创建过快捷方式"
                    : String.format(java.util.Locale.US,
                    "共 %d 个 · 桌面上 %d 个", list.size(), alive));
        }
        if (list.isEmpty()) {
            TextView empty = Ui.text(this,
                    "长按应用图标 → 应用管理 → 创建快捷方式，就能给这个应用的任意页面建一个桌面快捷方式。",
                    12, Ui.TEXT_SECONDARY, false);
            empty.setLineSpacing(Ui.dp(this, 3), 1f);
            empty.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 18));
            listBox.addView(empty);
            return;
        }
        int shown = 0;
        for (ShortcutStore.Rec r : list) {
            if (!matchesQuery(r)) {
                continue;
            }
            shown++;
            boolean onDesktop = pinned.contains(r.id);
            listBox.addView(row(r, onDesktop));
            if (r.id.equals(openId)) {
                listBox.addView(actionBox(r, onDesktop));
            }
        }
        if (shown == 0) {
            TextView empty = Ui.text(this, "没有匹配的快捷方式",
                    12, Ui.TEXT_SECONDARY, false);
            empty.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 18));
            listBox.addView(empty);
        }
    }

    /** 搜索匹配：名称、包名、完整/短组件名任一命中即可。 */
    private boolean matchesQuery(ShortcutStore.Rec r) {
        if (query.isEmpty()) {
            return true;
        }
        String name = r.name == null ? "" : r.name;
        String pkg = r.pkg == null ? "" : r.pkg.toLowerCase(java.util.Locale.US);
        String cls = r.cls == null ? "" : r.cls.toLowerCase(java.util.Locale.US);
        String shortCls = shortCls(r.cls).toLowerCase(java.util.Locale.US);
        return com.jin.freeze.core.SearchMatch.matchesText(name, query)
                || pkg.contains(query) || cls.contains(query) || shortCls.contains(query);
    }

    /** 主行：图标 + 名称 + 组件名，右侧是状态和展开箭头，点一行展开动作。 */
    private View row(final ShortcutStore.Rec r, boolean onDesktop) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);

        ImageView icon = new ImageView(this);
        Drawable d = LaunchTarget.icon(this, r.pkg, r.cls);
        if (d != null) {
            icon.setImageDrawable(d);
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Ui.dp(this, 32), Ui.dp(this, 32));
        ilp.rightMargin = Ui.dp(this, 12);
        row.addView(icon, ilp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView name = Ui.text(this, r.name, 14, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);

        boolean exists = LaunchTarget.exists(this, r.pkg, r.cls, r.user);
        String detail = r.pkg + "/" + shortCls(r.cls) + (r.user == 0 ? "" : "（双开）");
        TextView sub = Ui.text(this, exists ? detail : detail + "（目标已不存在）",
                11, exists ? Ui.TEXT_SECONDARY : 0xFFD64545, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 3), 0, 0);
        left.addView(sub);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView state = Ui.text(this, onDesktop ? "已在桌面" : "已停用", 12,
                onDesktop ? Ui.BLUE : Ui.TEXT_SECONDARY, onDesktop);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(this, 8);
        row.addView(state, slp);

        boolean open = r.id.equals(openId);
        TextView arrow = Ui.text(this, open ? "▾" : "▸", 12, Ui.TEXT_SECONDARY, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.dp(this, 6);
        row.addView(arrow, alp);

        row.setOnClickListener(v -> {
            openId = open ? "" : r.id;
            render();
        });
        return row;
    }

    /** 展开在行下方的动作：启动 / 添加到磁贴 / 添加到桌面 / 暂时停用 / 删除记录。 */
    private View actionBox(final ShortcutStore.Rec r, boolean onDesktop) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 44), 0, 0, Ui.dp(this, 4));

        final boolean alive = LaunchTarget.exists(this, r.pkg, r.cls, r.user);
        final int neutral = alive ? Ui.TEXT_PRIMARY : Ui.TEXT_SECONDARY;

        box.addView(actionRow("启动", alive, neutral, () -> launch(r)));
        // 五条动作每行都给齐，只是按状态换文案 / 灰掉：不然同样点开一栏，
        // 有的有「添加到桌面」、有的没有，看着像漏了功能。
        box.addView(actionRow(onDesktop ? "已在桌面" : "添加到桌面",
                alive && !onDesktop, neutral, () -> promptDesktop(r)));
        int tileSlot = com.jin.freeze.core.TileStore.slotOf(this, r.pkg, r.cls);
        box.addView(actionRow(tileSlot > 0
                                ? "更换磁贴（当前 " + tileSlot + "）" : "添加到磁贴",
                alive, neutral, () -> promptTile(r)));
        if (onDesktop) {
            box.addView(actionRow("暂时停用", true, 0xFFD64545, () -> hide(r)));
        } else {
            box.addView(actionRow("恢复", alive, Ui.BLUE, () -> restore(r)));
        }
        box.addView(actionRow("删除记录", true, 0xFFD64545, () -> delete(r)));
        return box;
    }

    /** 添加到磁贴：先弹命名/换图标/挑槽位的卡片，确定后再绑。 */
    private void promptTile(final ShortcutStore.Rec r) {
        // 磁贴默认用槽位数字（一/二/三…），不把这条记录的桌面图标带过去：
        // 截图之类的非方图缩到磁贴大小就是一块白方块，看起来像「默认正方形图标」。
        prompt.showTile("添加到磁贴", r.name, "", tileSlotIcon(r), r.pkg, r.cls,
                com.jin.freeze.core.TileStore.slotOf(this, r.pkg, r.cls),
                (name, iconPath, slot) -> addTile(r, name, iconPath, slot));
    }

    /** 磁贴弹窗的预览底图：这个页面将要占的槽位数字（没槽位就退回页面图标）。 */
    private android.graphics.drawable.Drawable tileSlotIcon(final ShortcutStore.Rec r) {
        int slot = com.jin.freeze.core.TileStore.slotOf(this, r.pkg, r.cls);
        if (slot <= 0) {
            slot = com.jin.freeze.core.TileStore.firstFree(this);
        }
        android.graphics.drawable.Drawable d = slot > 0
                ? androidx.core.content.ContextCompat.getDrawable(this,
                com.jin.freeze.tile.PageTileService.slotIconRes(slot))
                : null;
        return d != null ? d : LaunchTarget.icon(this, r.pkg, r.cls);
    }

    /** 添加到桌面：同样先命名/换图标，再按新信息固定到桌面。 */
    private void promptDesktop(final ShortcutStore.Rec r) {
        prompt.show("添加到桌面", r.name, r.iconPath,
                LaunchTarget.icon(this, r.pkg, r.cls),
                (name, iconPath) -> addDesktop(r, name, iconPath));
    }

    /** 启动：走中转壳，冻结中的主应用/副应用会先解冻再拉起这个页面。 */
    private void launch(final ShortcutStore.Rec r) {
        if (!LaunchTarget.exists(this, r.pkg, r.cls, r.user)) {
            JinToast.show(this, "目标页面已不存在");
            return;
        }
        String key = r.key == null ? "" : r.key;
        if (key.isEmpty()) {
            key = LaunchTarget.stableLaunchKey(this,
                    LaunchTarget.Target.page(r.pkg, r.cls, "", r.user));
        }
        if (key.isEmpty()) {
            JinToast.show(this, "目标已不存在");
            return;
        }
        startActivity(new Intent(this, QuickLaunchActivity.class)
                .setAction(ShortcutPin.ACTION_LAUNCH_PAGE)
                .putExtra(QuickLaunchActivity.EXTRA_KEY, key));
        finish();
    }

    /** 添加到磁贴：名字和图标沿用这条记录（可在弹窗里改），绑到用户挑的槽位。 */
    private void addTile(final ShortcutStore.Rec r, String name, String iconPath, int wantedSlot) {
        String tileName = name == null || name.isEmpty() ? r.name : name;
        String key = r.key;
        if (key == null || key.isEmpty()) {
            key = LaunchTarget.newLaunchKey(this,
                    LaunchTarget.Target.page(r.pkg, r.cls, "", r.user));
        }
        int slot = wantedSlot > 0
                ? com.jin.freeze.core.TileStore.bindForce(
                        this, wantedSlot, key, tileName, r.pkg, r.cls, iconPath)
                : com.jin.freeze.core.TileStore.alloc(
                        this, key, tileName, r.pkg, r.cls, iconPath);
        if (slot == 0) {
            JinToast.show(this, "这个磁贴位置不可用，换一个试试");
            return;
        }
        com.jin.freeze.tile.PageTileService.refreshSlots(this);
        // 图标：用户上传的 > 页面自己的 > 槽位数字
        android.graphics.Bitmap bmp = com.jin.freeze.tile.PageTileService.boundBitmap(
                this, com.jin.freeze.core.TileStore.slot(this, slot));
        com.jin.freeze.tile.PageTileService.requestAdd(this, slot, tileName, bmp);
        JinToast.show(this, "已绑定到磁贴 " + slot + "，确认后生效");
        render();
    }

    /**
     * 添加到桌面：名字 / 图标改过的话，先把台账改掉，再让桌面上的图标跟着变——
     * 图标还留着（只是置灰）就用系统的 updateShortcuts 原地改名换图，再启用；
     * 已经被用户从桌面删掉了，就按新信息重新固定一次。
     */
    private void addDesktop(final ShortcutStore.Rec r, String name, String iconPath) {
        if (!LaunchTarget.exists(this, r.pkg, r.cls, r.user)) {
            JinToast.show(this, "目标页面已不存在");
            return;
        }
        String newName = name == null || name.isEmpty() ? r.name : name;
        String newIcon = iconPath == null ? "" : iconPath;
        final String oldIcon = r.iconPath == null ? "" : r.iconPath;
        boolean changed = !newName.equals(r.name) || !newIcon.equals(oldIcon);
        ShortcutStore.Rec rec = new ShortcutStore.Rec(
                r.id, r.key, newName, r.pkg, r.cls, r.createdAt, newIcon, r.user);
        if (changed) {
            ShortcutStore.add(this, rec);
        }
        if (changed && ShortcutPin.updatePinned(this, r.id, r.pkg, newName, newIcon)) {
            ShortcutPin.restorePinned(this, r.id);
            JinToast.show(this, "已添加到桌面");
            listBox.postDelayed(this::render, 600);
            return;
        }
        restore(rec);
    }

    /** 展开区的一行：只有动作名，底下/右侧不再带说明小字。 */
    private View actionRow(String title, boolean enabled, int color, final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 9), Ui.dp(this, 6), Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        TextView label = Ui.text(this, title, 13, enabled ? color : Ui.TEXT_SECONDARY, false);
        row.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (enabled) {
            row.setClickable(true);
            row.setOnClickListener(v -> action.run());
        }
        return row;
    }

    /** 删除记录：清单里不再出现。桌面图标若还在，顺手停用，免得留下点不开也没法管的图标。 */
    private void delete(final ShortcutStore.Rec r) {
        ShortcutPin.removePinned(this, r.id);
        ShortcutStore.remove(this, r.id);
        // 记录没了，它专用上传的那张图也一起清掉，不留孤儿文件
        com.jin.freeze.core.IconPick.delete(r.iconPath);
        JinToast.show(this, "已从列表删除；桌面图标如有会变灰，长按可删");
        render();
    }

    /**
     * 停用：只置灰停用，不删本地记录。
     * MIUI / HyperOS 的启动器不会把图标从桌面删掉，只是让它变灰点不开，
     * 记录一并删掉的话用户就再也没法把这个图标恢复回来了。
     */
    private void hide(final ShortcutStore.Rec r) {
        ShortcutPin.removePinned(this, r.id);
        JinToast.show(this, "已停用，桌面图标会变灰；长按桌面图标可以删除");
        listBox.postDelayed(this::render, 600);
    }

    /** 恢复：ID 还在系统里就原地启用（图标复原），已经被用户删掉则重新发一次固定请求。 */
    private void restore(final ShortcutStore.Rec r) {
        if (!LaunchTarget.exists(this, r.pkg, r.cls, r.user)) {
            JinToast.show(this, "目标页面已不存在，无法恢复");
            return;
        }
        boolean enabled = ShortcutPin.restorePinned(this, r.id);
        if (enabled && ShortcutStore.pinnedIds(this).contains(r.id)) {
            JinToast.show(this, "已恢复到桌面");
            listBox.postDelayed(this::render, 600);
            return;
        }
        repin(r);
    }

    /** 桌面上已经没有这个图标了：按登记过的 key 再发一次固定请求。 */
    private void repin(ShortcutStore.Rec r) {
        if (!LaunchTarget.exists(this, r.pkg, r.cls, r.user)) {
            JinToast.show(this, "目标页面已不存在，无法重新添加");
            return;
        }
        Drawable icon = LaunchTarget.icon(this, r.pkg, r.cls);
        ShortcutPin.pinTarget(this, r.pkg, r.key, r.id, r.name, icon, r.iconPath);
        JinToast.show(this, "已重新添加到桌面");
        listBox.postDelayed(this::render, 1200);
    }

    private static String shortCls(String cls) {
        if (cls == null) {
            return "";
        }
        int dot = cls.lastIndexOf('.');
        return dot >= 0 ? cls.substring(dot + 1) : cls;
    }
}