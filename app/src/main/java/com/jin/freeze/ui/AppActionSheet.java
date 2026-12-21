package com.jin.freeze.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jin.freeze.R;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * 长按图标弹出的底部操作单：冻结列表与「选择应用」页共用同一套选项与顺序，
 * 避免两处各写一份导致行为漂移。
 */
public final class AppActionSheet {

    /** 调用方把自身能力映射成这组动作；顺序与界面上的行一一对应。 */
    public interface Actions {
        void run();

        void toggleFreeze();

        void moveTab();

        void appSettings();

        void pinHome();

        /** 是否在冻结名单里：决定「从列表移除 / 移除列表并解冻」是否出现。 */
        boolean inList();

        /** 仅从名单移除：不解冻、不卸载，应用本身保持原样。 */
        void removeFromList();

        void removeAndUnfreeze();

        /** 是否显示「更改标签页」：选择应用页不需要这个入口。 */
        default boolean tagMoveEnabled() {
            return true;
        }

        /** 是否显示「添加到桌面」（一级菜单，紧跟「应用管理」）：选择应用页不需要这个入口。 */
        default boolean pinHomeEnabled() {
            return true;
        }

        /** 是否显示「从列表移除 / 移除列表并解冻」：选择应用页只保留运行、冻结/解冻、应用配置。 */
        default boolean listRemoveEnabled() {
            return true;
        }

        /** 是否显示多选按钮：只有真正支持多选批量操作的页面才 override 返回 true。 */
        default boolean multiSelectEnabled() {
            return false;
        }

        /** 是否显示「移动图标」入口：只有支持拖动排序的冻结列表才 override 返回 true。 */
        default boolean moveIconEnabled() {
            return false;
        }

        /** 是否显示冻结白名单入口：只有冻结列表需要。 */
        default boolean whitelistEnabled() {
            return false;
        }

        /** 当前应用是否已在冻结白名单里：决定显示「添加白名单」还是「移出白名单」。 */
        default boolean whitelisted() {
            return false;
        }

        /** 加入或移出冻结白名单（按当前状态取反）。 */
        default void toggleWhitelist() {
            // 默认空实现：不涉及白名单的页面不用 override
        }

        /** 是否显示即停豁免入口：只有冻结列表且即停Lite已开启时 override 返回 true。 */
        default boolean tombExemptEnabled() {
            return false;
        }

        /** 当前应用是否在不执行即停名单里：决定显示「执行即停机制」还是「不执行即停机制」。 */
        default boolean tombExempt() {
            return false;
        }

        /** 加入或移出即停豁免名单（按当前状态取反）。 */
        default void toggleTombExempt() {
            // 默认空实现：未开启即停Lite的页面不用 override
        }

        /** 是否显示「快捷移除图标」：只有半屏面板需要。 */
        default boolean quickRemoveEnabled() {
            return false;
        }

        /** 当前是否已打开快捷移除：决定显示「快捷移除图标」还是「退出快捷移除」。 */
        default boolean quickRemoveOn() {
            return false;
        }

        /** 打开 / 关闭快捷移除（按当前状态取反）。 */
        default void toggleQuickRemove() {
            // 默认空实现
        }

        /** 进入移动图标模式（点一下选中、再点目标位置放置）。 */
        default void startMoveMode() {
            // 默认空实现：不支持排序的页面不用 override
        }

        /** 是否显示「重命名」：只有冻结列表支持给应用改显示名。 */
        default boolean renameEnabled() {
            return false;
        }

        /** 隐藏应用模式：冻结入口显示成「隐藏 / 取消隐藏」。 */
        default boolean hideMode() {
            return false;
        }

        /** 当前是否真的处于系统隐藏态（区别于普通冻结）。 */
        default boolean hidden() {
            return false;
        }

        /** 当前应用是否处于系统暂停态（suspend）：决定显示「解冻」还是「取消暂停」。 */
        default boolean suspended() {
            return false;
        }

        /** 冻结这个应用时是否走暂停通道：决定未冻结时显示「冻结」还是「暂停」。 */
        default boolean pauseFreeze() {
            return false;
        }

        /** 隐藏 / 取消隐藏：与冻结、解冻相互独立。 */
        default void toggleHide() {
        }

        /** 重命名列表中的应用（只改显示名，不动包名与系统设置）。 */
        default void renameApp() {
            // 默认空实现：不支持重命名的页面不用 override
        }

        /** 从本次长按进入多选态（ActionSheet 自己 dismiss，调用方负责进入 selectMode）。 */
        default void startMultiSelect() {
            // 默认空实现：不支持多选的页面不用 override
        }

        /**
         * 冻结/暂停互换入口的文案；返回 null 表示不显示（Dhizuku 只能暂停，不参与互换）。
         * 文案由调用方按「该应用当前冻结方式」给出，点击后只改这一个应用，不改全局默认。
         */
        default String freezeStyleSwapLabel() {
            return null;
        }

        /** 是否显示隐藏 / 取消隐藏入口：普通模式整行隐藏（已隐藏的应用仍保持隐藏态）。 */
        default boolean allowHideAction() {
            return true;
        }

        /** 就地切换当前应用的冻结方式：暂停 ↔ 停用冻结。 */
        default void swapFreezeStyle() {
            // 默认空实现
        }

        /** 宫格模式点「应用管理」：开二级面板（列表模式是就地折叠展开，不走这里）。 */
        default void openAppManage() {
            // 默认空实现
        }

        /** 是否显示「创快捷方式 / 组件」这类进阶入口：普通模式下隐藏。 */
        default boolean shortcutAndComponentsEnabled() {
            return true;
        }

        /** 是否显示「提取安装包」：需要 root / Shizuku 才能从 /data/app 里读出来。 */
        default boolean extractApkEnabled() {
            return false;
        }

        /** 把这个应用的 base.apk 复制到公共下载目录。 */
        default void extractApk() {
            // 默认空实现
        }

        /** 应用管理 → 创建快捷方式：列出这个应用的页面，给选中的页面建桌面快捷方式。 */
        default void createShortcut() {
            // 默认空实现
        }

        /** 应用管理 → 签名查询：展示该应用的签名证书详情。 */
        default void signatureQuery() {
            // 默认空实现
        }

        /** 应用管理 → 目录关联：展示安装/私有/内存/扩展目录与占用。 */
        default void dirLink() {
            // 默认空实现
        }

        /** 应用管理 → 应用详情：基本信息/安装信息/编译信息/运行状态（不需 root / Shizuku）。 */
        default void appDetail() {
            // 默认空实现
        }

        /** 应用管理 → 组件：活动 / 服务 / 广播接收器 / 内容提供者 四组清单（不需 root / Shizuku）。 */
        default void components() {
            // 默认空实现
        }

        /** 应用管理 → 权限管理：后台权限与电池优化白名单（Root / Shizuku shell 可写）。 */
        default void permissionManage() {
            // 默认空实现
        }

        /** 选择应用页：不要「应用管理」入口，把提取安装包 / 暂停 / 系统信息直接放主菜单。 */
        default boolean flatAppManage() {
            return false;
        }

        /** 平铺模式下是否还要「系统信息」（跳系统应用信息页）：选择应用页要给，其余平铺入口可关。 */
        default boolean flatAppInfoEnabled() {
            return true;
        }

        /** 是否显示「暂停 / 取消暂停」这一项（选择应用页用）。 */
        default boolean pauseActionEnabled() {
            return false;
        }

        /** 暂停或取消暂停（按当前 suspended 状态取反）。 */
        default void togglePauseAction() {
            // 默认空实现
        }

        /** 选项框关闭（含点空白、返回键、切深浅重建导致的销毁）。 */
        default void onSheetDismissed() {
            // 默认空实现：不关心关闭时机的页面不用 override
        }
    }

    private AppActionSheet() {
    }

    /** 长按菜单的排布形态存在 UI 同一份偏好里，跟壁纸/皮肤一起备份。 */
    private static final String PREF = "freeze_list";
    private static final String KEY_MENU_GRID = "menu_grid";

    /** 半屏宿主：卡片贴着面板底边。 */
    static final int PAD_BOTTOM_PANEL_DP = 2;
    /** 全屏宿主：底部 54dp 底栏 + 2dp，与多选批量单同一条下沿基准线。 */
    static final int PAD_BOTTOM_FULL_DP = 56;

    /** 长按菜单是否用宫格（小方块：图标在上、名称在下）。默认宫格。 */
    public static boolean gridOn(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .getBoolean(KEY_MENU_GRID, true);
    }

    public static void setGridOn(Context c, boolean on) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_MENU_GRID, on).apply();
    }

    /**
     * 列表形态的行容器：一边把行加进来，一边把条目记进 rows，
     * 这样点右上角切宫格时不用重建菜单，直接拿 rows 排方块。
     */
    private static final class MenuStack extends LinearLayout {
        /** 每条：{iconRes, text, trail, trailOff, Runnable}。 */
        final java.util.List<Object[]> rows = new java.util.ArrayList<>();

        MenuStack(Context c) {
            super(c);
            setOrientation(VERTICAL);
        }
    }

    public static void show(Context c, String label, Drawable icon, boolean frozen, Actions actions) {
        show(c, label, icon, frozen, WallpaperSource.MODE_PANEL, 100, actions);
    }

    public static void show(Context c, String label, Drawable icon, boolean frozen,
                            String note, Actions actions) {
        show(c, label, icon, frozen, note, WallpaperSource.MODE_PANEL, 100, actions);
    }

    /** 同上，但指定卡片下沿离屏幕底边的距离（全屏宿主传 {@link #PAD_BOTTOM_FULL_DP}）。 */
    public static void show(Context c, String label, Drawable icon, boolean frozen,
                            String note, int bottomDp, Actions actions) {
        show(c, label, icon, frozen, note, WallpaperSource.MODE_PANEL, 100, bottomDp, actions);
    }

    public static void show(Context c, String label, Drawable icon, boolean frozen,
                            int bgAlphaPct, Actions actions) {
        show(c, label, icon, frozen, WallpaperSource.MODE_PANEL, bgAlphaPct, actions);
    }

    /**
     * @param wallpaperMode 宿主形态：半屏取半屏那张壁纸+模糊度，全屏取全屏那张，两套缓存互不串用
     * @param bgAlphaPct    选项框背景透明度：直接沿用宿主页当前那条背景滑块的值
     *                      （半屏用 panel_surface，全屏用 full_surface），不另算一份。
     */
    public static void show(Context c, String label, Drawable icon, boolean frozen,
                            int wallpaperMode, int bgAlphaPct, Actions actions) {
        show(c, label, icon, frozen, null, wallpaperMode, bgAlphaPct, actions);
    }

    /**
     * @param note 标题下的一行小字：只写「这个应用为什么转不动」
     *             （系统停用 / 只能暂停）。没有限制就传 null，不占高度。
     */
    public static void show(Context c, String label, Drawable icon, boolean frozen, String note,
                            int wallpaperMode, int bgAlphaPct, Actions actions) {
        show(c, label, icon, frozen, note, wallpaperMode, bgAlphaPct, PAD_BOTTOM_PANEL_DP, actions);
    }

    /**
     * @param bottomDp 卡片下沿离屏幕底边的距离。全屏宿主传 {@link #PAD_BOTTOM_FULL_DP}：
     *                 全屏列表底部有一条 54dp 底栏，卡片抬到它上沿再留 2dp，与多选批量单同一条基准线；
     *                 半屏宿主没有这条底栏，传 {@link #PAD_BOTTOM_PANEL_DP} 贴着面板底边。
     */
    public static void show(Context c, String label, Drawable icon, boolean frozen, String note,
                            int wallpaperMode, int bgAlphaPct, int bottomDp, Actions actions) {
        // 用自带样式：窗口与 BottomSheet 底板都是透明，否则系统默认的方角白底会盖住卡片圆角
        final BottomSheetDialog sheet = new BottomSheetDialog(c, R.style.Theme_Jin_Sheet);
        // 规矩（用户 15:54）：点空白处不关操作单，只认按钮 / 返回手势
        sheet.setCanceledOnTouchOutside(false);
        // 勾了「同步长按选项框」时用本形态那张壁纸做底（含它自己的模糊度），上面压一层深色 scrim 保证字和图可读
        final android.graphics.Bitmap wallpaper =
                WallpaperSource.sheetBgOn(c)
                        ? WallpaperSource.sheetBitmap(c, wallpaperMode) : null;
        final boolean onWallpaper = wallpaper != null;
        final int wpDim = WallpaperSource.brightnessPct(c, wallpaperMode);
        final int fg = onWallpaper ? Ui.wallpaperFg(wallpaper, wpDim) : Ui.TEXT_PRIMARY;
        final int iconFg = onWallpaper ? Ui.wallpaperFg(wallpaper, wpDim) : Ui.primary(c);
        final int lineColor = onWallpaper ? Ui.wallpaperDivider(wallpaper, wpDim) : Ui.color(c, R.color.divider);
        // 外层留边、内层圆角：左右 26dp；底部按宿主形态取 2dp / 56dp，
        // 全屏下与多选批量单同一条下沿（底栏上沿再留 2dp）
        android.widget.FrameLayout outer = new android.widget.FrameLayout(c);
        outer.setPadding(Ui.dp(c, 26), 0, Ui.dp(c, 26), Ui.dp(c, bottomDp));

        // 底色/壁纸按宿主页的背景透明度一起淡出：0 = 全透明，100 = 实心
        final int bgAlpha = Math.round(255f * Math.max(0, Math.min(100, bgAlphaPct)) / 100f);
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        // 宫格列数：默认 4（选择应用页会改成 5），提前声明供标题栏切换按钮回调使用
        final int[] colsRef = {4};
        // 两种排布同时备好，右上角按钮只切显隐，菜单不会关也不会重建
        final MenuStack rowBox = new MenuStack(c);
        final LinearLayout tileBox = new LinearLayout(c);
        tileBox.setOrientation(LinearLayout.VERTICAL);
        Drawable cardBg;
        if (onWallpaper) {
            cardBg = Ui.wallpaperWithScrim(wallpaper, wpDim);
        } else {
            cardBg = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_dialog).mutate();
        }
        cardBg.setAlpha(bgAlpha);
        // 边缘光：和设置页那圈 1dp 细边保持一致（半屏时两者同屏出现，缺了很明显）
        cardBg = Ui.withPanelEdge(c, cardBg, Ui.promptRadius(c));
        content.setBackground(cardBg);
        // 液态皮肤：选项卡片垫上流动色光再盖玻璃（只盖玻璃 = 透明但没渲染）
        if (Skin.flowing(c)) {
            int family = Skin.glassFamily(c);
            if (family >= 0) {
                // 玻璃家族（默认/光影/冰霜/深海）：与设置页、快面板同一套画法——
                // 页面同色渐变 + 1dp 边缘光描边。不能走自绘玻璃层：这台机器弹窗里
                // 自绘填充不上屏，卡片会变成一块平白底、没有轮廓（2026-12-10 用户反馈
                // 「半屏弹窗要有设置页的边缘光」）。
                boolean night = Skin.night(c);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.RECTANGLE);
                g.setCornerRadius(Ui.promptRadius(c));
                int top = GlassPalettes.bgTop(family, night);
                int bottom = GlassPalettes.bgBottom(family, night);
                if (top == bottom) {
                    g.setColor(top);
                } else {
                    g.setColors(new int[]{top, bottom});
                    g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                }
                g.setStroke(Math.max(1, Math.round(
                                c.getResources().getDisplayMetrics().density)),
                        GlassPalettes.paneStroke(family, night));
                g.setAlpha(bgAlpha);
                content.setBackground(g);
            } else {
                content.setBackground(Ui.withPanelEdge(c, Ui.liquidLayerBg(c, Skin.night(c),
                        Ui.liquidGlassPct(c, Skin.night(c)), Ui.promptRadius(c)),
                        Ui.promptRadius(c)));
            }
        }
        final int radius = Ui.promptRadius(c);
        content.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        content.setClipToOutline(true);
        content.setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 6));
        outer.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(c, 15), Ui.dp(c, 9), Ui.dp(c, 15), Ui.dp(c, 7));
        ImageView headIcon = new ImageView(c);
        if (icon != null) {
            headIcon.setImageDrawable(icon);
        } else {
            headIcon.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        header.addView(headIcon, new LinearLayout.LayoutParams(Ui.dp(c, 28), Ui.dp(c, 28)));
        TextView headName = Ui.text(c, label, 14, fg, true);
        heavyTitle(headName);
        headName.setSingleLine(true);
        headName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout nameBox = new LinearLayout(c);
        nameBox.setOrientation(LinearLayout.VERTICAL);
        nameBox.addView(headName, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (note != null && !note.isEmpty()) {
            // 限制说明：告诉用户「不是凚偷懒，是系统不让」，避免把转不动当成 bug
            TextView headNote = Ui.text(c, note, 10, onWallpaper ? fg : Ui.TEXT_SECONDARY, false);
            headNote.setSingleLine(true);
            headNote.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            noteLp.topMargin = Ui.dp(c, 1);
            nameBox.addView(headNote, noteLp);
        }
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        // 图标与标题间距：15:19 用户「离太远了」12→8dp；15:21 试过 4dp，
        // 15:22 用户要「恢复上一次修改的距离」，仍用 8dp。
        nameLp.leftMargin = Ui.dp(c, 8);
        header.addView(nameBox, nameLp);
        // 右上角：重命名 / 添加到桌面（只留图标）/ 宫格列表切换。
        // 重命名、添加到桌面从「应用管理」二级面板提上来，只在这两个动作可用的页面显示
        // （冻结/暂停列表 renameEnabled、pinHomeEnabled 为 true；选择应用页均为 false）。
        // 三个按钮同一套尺寸，右端仍对齐下方最后一列方块（见 alignToggleToLastColumn）。
        if (actions.renameEnabled()) {
            ImageButton rename = headerIconButton(c, R.drawable.ic_action_edit,
                    "重命名", iconFg);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    Ui.dp(c, 28), Ui.dp(c, 28));
            rlp.leftMargin = Ui.dp(c, 2);
            header.addView(rename, rlp);
            rename.setOnClickListener(v -> {
                sheet.dismiss();
                actions.renameApp();
            });
        }
        if (actions.pinHomeEnabled()) {
            ImageButton pinHome = headerIconButton(c, R.drawable.ic_action_home,
                    "添加到桌面", iconFg);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    Ui.dp(c, 28), Ui.dp(c, 28));
            plp.leftMargin = Ui.dp(c, 2);
            header.addView(pinHome, plp);
            pinHome.setOnClickListener(v -> {
                sheet.dismiss();
                actions.pinHome();
            });
        }
        // 宫格 / 列表切换。点一下就地换排布，菜单保持打开
        final ImageButton toggle = gridToggle(c, iconFg);
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                Ui.dp(c, 28), Ui.dp(c, 28));
        toggleLp.leftMargin = Ui.dp(c, 2);
        header.addView(toggle, toggleLp);
        content.addView(header);
        divider(c, content, 18, lineColor);
        content.addView(rowBox);
        content.addView(tileBox);
        toggle.setOnClickListener(v -> {
            boolean next = !gridOn(c);
            setGridOn(c, next);
            applyMenuLayout(c, content, rowBox, tileBox, sheet, next, fg, iconFg, colsRef[0]);
            toggle.setImageResource(next
                    ? R.drawable.ic_view_list : R.drawable.ic_qp_grid_compact);
        });

        // 顺序（按用户要求）：运行 → 冻结 → 暂停 → 添加白名单 → 隐藏
        //                → 多选 → 更改标签页 → 移动图标 → 从列表移除 → 应用管理（第二排最后一格）
        addItem(c, rowBox, sheet, R.drawable.ic_action_run, "启动", actions::run, fg, iconFg);
        boolean hidden = actions.hidden();
        boolean suspended = actions.suspended();
        // 文案跟着这个应用实际走的方式：暂停通道用「暂停 / 取消暂停」，停用通道用「冻结 / 解冻」
        int freezeIcon;
        String freezeText;
        if (frozen) {
            // 2026-12-12 用户口径：解冻与取消暂停各用各的开锁标 —— 解冻是开锁里装雪花，
            // 取消暂停是开锁里装暂停双杠，与底部按钮长按浮出的那枚是同一套图
            freezeIcon = suspended
                    ? R.drawable.ic_sc_unlock_pause : R.drawable.ic_sc_unlock_snow;
            freezeText = suspended ? "取消暂停" : "解冻";
        } else if (actions.pauseFreeze()) {
            freezeIcon = R.drawable.ic_action_pause;
            freezeText = "暂停";
        } else {
            freezeIcon = R.drawable.ic_sc_fab_freeze;
            freezeText = "冻结";
        }
        addItem(c, rowBox, sheet, freezeIcon, freezeText, actions::toggleFreeze, fg, iconFg);
        // 「暂停」这一项：冻结/暂停方式互换，紧跟冻结/解冻；文案由调用方按该应用当前冻结方式给出，
        // 只改这一个应用，不动全局默认（一键冻结/底部冻结仍走设置里选的方式）
        String swapLabel = actions.freezeStyleSwapLabel();
        if (swapLabel != null) {
            addItem(c, rowBox, sheet,
                    "暂停".equals(swapLabel) ? R.drawable.ic_action_pause : R.drawable.ic_sc_fab_freeze,
                    swapLabel, actions::swapFreezeStyle, fg, iconFg);
        }
        // 冻结白名单：紧跟「暂停/冻结互换」，放在「隐藏」上面（用户 21:41：隐藏和添加白名单对调位置）
        if (actions.whitelistEnabled()) {
            boolean inWhite = actions.whitelisted();
            addItem(c, rowBox, sheet,
                    inWhite ? R.drawable.ic_action_whitelist_off : R.drawable.ic_action_whitelist,
                    inWhite ? "移出白名单" : "添加白名单",
                    actions::toggleWhitelist, fg, iconFg);
        }
        // 隐藏与冻结/解冻相互独立：开了隐藏模式，或当前就是隐藏态时，额外给一行；
        // 普通模式整行不给（已隐藏的保持隐藏，但不能从这里取消）
        if (actions.allowHideAction() && (actions.hideMode() || hidden)) {
            // 与标签设定的显示/隐藏眼睛同款：隐藏带斜杠、取消隐藏为两段开口弧
            addItem(c, rowBox, sheet,
                    hidden ? R.drawable.ic_tag_eye : R.drawable.ic_qp_eye_off,
                    hidden ? "取消隐藏" : "隐藏", actions::toggleHide, fg, iconFg);
        }
        final boolean flat = actions.flatAppManage();
        // 一律 5 列：选择应用页与长按列表图标都一行五个，行距/间距同一套公式（renderTiles），视觉完全一致
        colsRef[0] = 5;
        final int cols = colsRef[0];
        // 右上角切换按钮与下方最后一列图标同心：按宫格同一套列宽算右内边距（见 alignToggleToLastColumn）
        alignToggleToLastColumn(c, header, cols, Ui.dp(c, 9), Ui.dp(c, 7), content);
        if (flat) {
            // 选择应用页：不套「应用管理」那一层，顺序固定为
            // 运行 → 冻结 → 暂停 → 提取安装包 → 创建快捷方式（前两项已在上面加好）
            if (actions.pauseActionEnabled()) {
                // 暂停 / 取消暂停 按该应用当前是否暂停出文案，只这一项
                boolean paused = actions.suspended();
                addItem(c, rowBox, sheet,
                        paused ? R.drawable.ic_sc_unlock_pause : R.drawable.ic_action_pause,
                        paused ? "取消暂停" : "暂停",
                        actions::togglePauseAction, fg, iconFg);
            }
            if (actions.extractApkEnabled()) {
                addItem(c, rowBox, sheet, R.drawable.ic_android_robot, "提取安装包",
                        actions::extractApk, fg, iconFg);
            }
            if (actions.shortcutAndComponentsEnabled()) {
                addItem(c, rowBox, sheet, R.drawable.ic_shortcut_entry, "创快捷方式",
                        actions::createShortcut, fg, iconFg);
            }
            // 签名查询 / 目录关联：选择应用页长按图标也要能查
            addItem(c, rowBox, sheet, R.drawable.ic_signature_query, "签名查询",
                    actions::signatureQuery, fg, iconFg);
            addItem(c, rowBox, sheet, R.drawable.ic_dir_link, "目录关联",
                    actions::dirLink, fg, iconFg);
            addItem(c, rowBox, sheet, R.drawable.ic_app_detail, "应用详情",
                    actions::appDetail, fg, iconFg);
            // 权限管理：选择应用页没有「应用管理」那一层，按用户口径把同一入口平铺到这里
            addItem(c, rowBox, sheet, R.drawable.ic_perm_shield, "权限管理",
                    actions::permissionManage, fg, iconFg);
            // 系统管理（原系统信息，2026-12-10 用户定名 + 换问号圆圈标识）：跳系统「应用信息」页，
            // 与 列表长按 → 应用管理 → 系统管理 同一动作、同一图标，
            // 只是位置和分类不同（这里平铺在主菜单，列表那边收在「应用管理」里）
            if (actions.flatAppInfoEnabled()) {
                addItem(c, rowBox, sheet, R.drawable.ic_action_sys_manage, "系统管理",
                        actions::appSettings, fg, iconFg);
            }
        } else {
            // 列表模式点一下就地折叠展开，宫格模式点进去开二级面板。
            // 「应用管理」本身放到所有一级项之后（用户要求：第二排最后一格），见本段末尾
        }
        // 多选入口：紧跟「应用管理」下方
        if (actions.multiSelectEnabled()) {
            addItem(c, rowBox, sheet, R.drawable.ic_multi_select, "多选",
                    actions::startMultiSelect, fg, iconFg);
        }
        // 更改标签页：紧跟「多选」下方
        if (actions.tagMoveEnabled()) {
            addItem(c, rowBox, sheet, R.drawable.ic_action_tag, "更改标签页", actions::moveTab, fg, iconFg);
        }
        // 移动图标：紧跟在「更改标签页」下方
        if (actions.moveIconEnabled()) {
            addItem(c, rowBox, sheet, R.drawable.ic_move_arrows, "移动图标",
                    actions::startMoveMode, fg, iconFg);
        }
        // 即停Lite：未豁免时给「不执行即停机制」，已豁免时给「执行即停机制」，只显示适用的一项
        if (actions.tombExemptEnabled()) {
            boolean exempt = actions.tombExempt();
            addItem(c, rowBox, sheet,
                    exempt ? R.drawable.ic_tomb_action_on : R.drawable.ic_tomb_action_off,
                    exempt ? "执行即停机制" : "不执行即停机制",
                    actions::toggleTombExempt, fg, iconFg);
        }
        // 「批量移除应用」已按需求从半屏长按弹窗去掉（2026-12-10），
        // 原入口：quickRemoveEnabled() 时插入 ic_action_batch_remove 一项。
        if (actions.listRemoveEnabled() && actions.inList()) {
            addItem(c, rowBox, sheet, R.drawable.ic_list_remove, "从列表移除",
                    actions::removeFromList, fg, iconFg);
            // 「移除并解冻 / 移除并取消暂停」已按用户要求收进「应用管理」二级面板
            // （入口在 FreezeListActivity.showAppManageSheet 里）
        }
        // 应用管理：固定排在所有一级项之后 = 一行五个里的第二排最后一格
        if (!flat) {
            addManageEntry(c, rowBox, sheet, actions, fg, iconFg);
        }
        // 上面的 addItem 已经把行和条目都备好了，这里只决定先露哪一种
        applyMenuLayout(c, content, rowBox, tileBox, sheet, gridOn(c), fg, iconFg, cols);
        toggle.setImageResource(gridOn(c)
                ? R.drawable.ic_view_list : R.drawable.ic_qp_grid_compact);
        ScrollView sv = new ScrollView(c);
        // 去掉右侧滚动条：菜单内容变长时那条竖线既突兀又多出一条「尾巴」
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(outer);
        sheet.setContentView(sv);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        // show 之后 BottomSheet 还会再套一层，用 onShow 再兜一次底，确保容器不留方角白底
        sheet.setOnShowListener(d -> makeSheetTransparent(sheet));
        // 关闭回调：调用方靠它清「当前开着哪个弹层」（切深浅重建前要记住入口）
        sheet.setOnDismissListener(d -> actions.onSheetDismissed());

        // 选项框固定位置：标题行与内容区都不接受拖动，按住空白处也不会整块平移
        sheet.show();
        makeSheetTransparent(sheet);
    }

    /** 纯文字菜单项：iconRes 为 0 时不显示图标；trail 非空时在右侧显示状态（如「已开启」）。 */
    /**
     * 菜单标题下的限制说明：只讲「为什么转不动」，没有限制返回 null。
     * 系统停用只认 enabled 设置 = DISABLED（ROM 预置，凚改不动）；
     * 凚自己 pm disable-user 出来的是 DISABLED_USER，不算系统停用（这是防误判的关键一条）。
     */
    public static String limitNote(Context c, String pkg, boolean frozen, boolean paused) {
        if (pkg == null || pkg.isEmpty()) return null;
        // 分身的状态按主用户读，说明容易说错，宁可不写
        if (pkg.indexOf('@') > 0) return null;
        if (frozen) {
            try {
                if (c.getPackageManager().getApplicationEnabledSetting(pkg)
                        == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    return "系统停用，无法转冻结/暂停";
                }
            } catch (Throwable ignored) {
            }
        }
        if (paused && com.jin.freeze.core.FreezeListStore.romLockedKeys(c).contains(pkg)) {
            return "只能暂停，系统不允许停用";
        }
        return null;
    }

    public static final class TextItem {
        final int iconRes;
        final String text;
        final String trail;
        /** 状态为「关闭」时用次要色显示 trail，避免和已开启一样抢眼。 */
        final boolean trailOff;
        final Runnable action;
        /** 图标染色覆盖：非 0 时用它替代统一 iconFg（如「设为默认」星标要跟设置页同色）。 */
        final int iconTint;

        public TextItem(String text, String trail, Runnable action) {
            this(0, text, trail, false, action);
        }

        public TextItem(int iconRes, String text, String trail, Runnable action) {
            this(iconRes, text, trail, false, action, 0);
        }

        public TextItem(int iconRes, String text, String trail, boolean trailOff, Runnable action) {
            this(iconRes, text, trail, trailOff, action, 0);
        }

        /** iconTint 传具体颜色值（已 resolve），用于需要单独配色的图标。 */
        public TextItem(int iconRes, String text, String trail, boolean trailOff,
                        Runnable action, int iconTint) {
            this.iconRes = iconRes;
            this.text = text;
            this.trail = trail;
            this.trailOff = trailOff;
            this.action = action;
            this.iconTint = iconTint;
        }
    }

    /**
     * 纯文字选项单：宽度、圆角、壁纸与背景透明度沿用长按图标那张选项框，位置固定不可拖动，
     * 宿主形态（半屏 / 全屏）各自取自己的壁纸与透明度。
     */
    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items) {
        showTextMenu(c, title, wallpaperMode, bgAlphaPct, items, true);
    }

    /** 指定列数的文字菜单（当前各处都是 4 列，与长按图标弹窗统一）。 */
    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items,
                                    int cols) {
        showTextMenu(c, title, wallpaperMode, bgAlphaPct, items, true, cols, null);
    }

    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items,
                                    boolean showLayoutToggle) {
        showTextMenu(c, title, wallpaperMode, bgAlphaPct, items, showLayoutToggle, 4, null);
    }

    /**
     * 带「上一页」的二级菜单（应用管理）：标题栏右上角给返回箭头，
     * 系统返回手势/返回键也走同一个动作，不会一按就把整个浮层关掉。
     *
     * @param onBack 返回上一级要做什么（重弹上一层菜单）；null 表示普通菜单
     */
    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items,
                                    Runnable onBack) {
        showTextMenu(c, title, wallpaperMode, bgAlphaPct, items, false, 4, onBack);
    }

    /**
     * @param showLayoutToggle 标题栏是否给宫格/列表切换按钮；「应用管理」二级面板不需要
     * @param cols 宫格列数；长按图标、长按标签页、选择应用页统一一行 5 个（行距/间距共用同一套公式）
     * @param onBack 非空时标题栏加返回箭头，返回键也回上一级
     * @param bottomDp 卡片下沿离屏幕底边的距离，口径同 {@link #show} 那一版
     */
    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items,
                                    boolean showLayoutToggle, int cols,
                                    final Runnable onBack) {
        showTextMenu(c, title, wallpaperMode, bgAlphaPct, items, showLayoutToggle, cols, onBack,
                PAD_BOTTOM_PANEL_DP);
    }

    /** 全屏宿主用这一版：卡片下沿与多选批量单、长按图标菜单同一条基线（底栏上沿 2dp）。 */
    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items,
                                    boolean showLayoutToggle, int cols,
                                    final Runnable onBack, int bottomDp) {
        showTextMenu(c, title, wallpaperMode, bgAlphaPct, items, showLayoutToggle, cols,
                onBack, bottomDp, null);
    }

    /**
     * 带标题栏右上角动作图标的文字菜单：动作按钮排在宫格/列表切换按钮左边，按传入顺序从左到右。
     * 长按标签页菜单用：新建标签、重命名 → 列表和宫格。
     */
    public static void showTextMenu(Context c, String title, int wallpaperMode,
                                    int bgAlphaPct, java.util.List<TextItem> items,
                                    boolean showLayoutToggle, int cols,
                                    final Runnable onBack, int bottomDp,
                                    java.util.List<TextItem> headerActions) {
        showTextMenuImpl(c, title, wallpaperMode, bgAlphaPct, items, showLayoutToggle, cols,
                onBack, bottomDp, headerActions);
    }

    private static void showTextMenuImpl(Context c, String title, int wallpaperMode,
                                         int bgAlphaPct, java.util.List<TextItem> items,
                                         boolean showLayoutToggle, int cols,
                                         final Runnable onBack, int bottomDp,
                                         java.util.List<TextItem> headerActions) {
        // 二级菜单（应用管理）：返回键/返回手势先回上一级，而不是直接把整个浮层关掉。
        // 只覆盖 onBackPressed 拦不住（新系统的预测性返回绕过了它），必须从按键分发这一层拦，
        // Dialog.setOnKeyListener 在 dispatchKeyEvent 里优先于窗口与 decor 的处理
        final BottomSheetDialog sheet = new BottomSheetDialog(c, R.style.Theme_Jin_Sheet) {
            @Override
            public void onBackPressed() {
                if (onBack != null) {
                    dismiss();
                    onBack.run();
                    return;
                }
                super.onBackPressed();
            }
        };
        // 规矩（用户 15:54）：点空白处不关二级菜单，只认按钮 / 返回手势
        sheet.setCanceledOnTouchOutside(false);
        if (onBack != null) {
            sheet.setOnKeyListener((dialog, keyCode, event) -> {
                if (keyCode != android.view.KeyEvent.KEYCODE_BACK) {
                    return false;
                }
                if (event.getAction() == android.view.KeyEvent.ACTION_UP) {
                    sheet.dismiss();
                    onBack.run();
                }
                // DOWN/UP 都吃掉，别再交给底下的默认处理把整个浮层关掉
                return true;
            });
        }
        final android.graphics.Bitmap wallpaper =
                WallpaperSource.sheetBgOn(c)
                        ? WallpaperSource.sheetBitmap(c, wallpaperMode) : null;
        final boolean onWallpaper = wallpaper != null;
        final int wpDim = WallpaperSource.brightnessPct(c, wallpaperMode);
        final int fg = onWallpaper ? Ui.wallpaperFg(wallpaper, wpDim) : Ui.TEXT_PRIMARY;
        final int trailFg = onWallpaper ? Ui.wallpaperFg(wallpaper, wpDim) : Ui.primary(c);
        final int trailOffFg = onWallpaper ? Ui.wallpaperFgSecondary(wallpaper, wpDim) : Ui.TEXT_SECONDARY;
        final int iconFg = onWallpaper ? Ui.wallpaperFg(wallpaper, wpDim) : Ui.primary(c);
        final int lineColor = onWallpaper ? Ui.wallpaperDivider(wallpaper, wpDim) : Ui.color(c, R.color.divider);

        android.widget.FrameLayout outer = new android.widget.FrameLayout(c);
        outer.setPadding(Ui.dp(c, 26), 0, Ui.dp(c, 26), Ui.dp(c, bottomDp));

        final int bgAlpha = Math.round(255f * Math.max(0, Math.min(100, bgAlphaPct)) / 100f);
        LinearLayout content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        final MenuStack rowBox = new MenuStack(c);
        final LinearLayout tileBox = new LinearLayout(c);
        tileBox.setOrientation(LinearLayout.VERTICAL);
        Drawable cardBg;
        if (onWallpaper) {
            cardBg = Ui.wallpaperWithScrim(wallpaper, wpDim);
        } else {
            cardBg = androidx.core.content.ContextCompat.getDrawable(c, R.drawable.bg_dialog).mutate();
        }
        cardBg.setAlpha(bgAlpha);
        // 边缘光：和设置页那圈 1dp 细边保持一致（半屏时两者同屏出现，缺了很明显）
        cardBg = Ui.withPanelEdge(c, cardBg, Ui.promptRadius(c));
        content.setBackground(cardBg);
        // 液态皮肤：选项卡片垫上流动色光再盖玻璃（只盖玻璃 = 透明但没渲染）
        if (Skin.flowing(c)) {
            int family = Skin.glassFamily(c);
            if (family >= 0) {
                // 玻璃家族（默认/光影/冰霜/深海）：与设置页、快面板同一套画法——
                // 页面同色渐变 + 1dp 边缘光描边。不能走自绘玻璃层：这台机器弹窗里
                // 自绘填充不上屏，卡片会变成一块平白底、没有轮廓（2026-12-10 用户反馈
                // 「半屏弹窗要有设置页的边缘光」）。
                boolean night = Skin.night(c);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.RECTANGLE);
                g.setCornerRadius(Ui.promptRadius(c));
                int top = GlassPalettes.bgTop(family, night);
                int bottom = GlassPalettes.bgBottom(family, night);
                if (top == bottom) {
                    g.setColor(top);
                } else {
                    g.setColors(new int[]{top, bottom});
                    g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                }
                g.setStroke(Math.max(1, Math.round(
                                c.getResources().getDisplayMetrics().density)),
                        GlassPalettes.paneStroke(family, night));
                g.setAlpha(bgAlpha);
                content.setBackground(g);
            } else {
                content.setBackground(Ui.withPanelEdge(c, Ui.liquidLayerBg(c, Skin.night(c),
                        Ui.liquidGlassPct(c, Skin.night(c)), Ui.promptRadius(c)),
                        Ui.promptRadius(c)));
            }
        }
        final int radius = Ui.promptRadius(c);
        content.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        content.setClipToOutline(true);
        content.setPadding(0, Ui.dp(c, 2), 0, Ui.dp(c, 6));
        outer.addView(content, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout header = new LinearLayout(c);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(c, 15), Ui.dp(c, 12), Ui.dp(c, 15), Ui.dp(c, 8));
        TextView headName = Ui.text(c, title, 14, fg, true);
        // 标题统一加重（长按图标 / 长按标签 / 应用管理三处同一字重）
        heavyTitle(headName);
        headName.setSingleLine(true);
        headName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(headName, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (onBack != null) {
            // 标题栏右上角的返回箭头：与关闭叉同一套细线风格（ic_back，2px 描边）
            ImageButton back = new ImageButton(c);
            back.setImageResource(R.drawable.ic_back);
            back.setImageTintList(ColorStateList.valueOf(iconFg));
            back.setBackground(null);
            back.setScaleType(ImageView.ScaleType.FIT_CENTER);
            back.setPadding(Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5));
            back.setContentDescription("返回上一页");
            LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                    Ui.dp(c, 24), Ui.dp(c, 24));
            backLp.leftMargin = Ui.dp(c, 6);
            header.addView(back, backLp);
            back.setOnClickListener(v -> {
                sheet.dismiss();
                onBack.run();
            });
        }
        if (showLayoutToggle) {
            // 与下方最后一列方块同心（列数可能是 4 或 5，按同一套列宽算）
            alignToggleToLastColumn(c, header, cols, Ui.dp(c, 12), Ui.dp(c, 8), content);
            // 右上角动作按钮排在切换按钮左边，顺序按传入列表从左到右
            if (headerActions != null) {
                for (TextItem ha : headerActions) {
                    if (ha == null) {
                        continue;
                    }
                    ImageButton act = headerIconButton(c, ha.iconRes, ha.text, iconFg);
                    LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                            Ui.dp(c, 28), Ui.dp(c, 28));
                    alp.leftMargin = Ui.dp(c, 2);
                    header.addView(act, alp);
                    act.setOnClickListener(v -> {
                        sheet.dismiss();
                        if (ha.action != null) {
                            ha.action.run();
                        }
                    });
                }
            }
            final ImageButton toggle = gridToggle(c, iconFg);
            LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                    Ui.dp(c, 28), Ui.dp(c, 28));
            // 与长按图标菜单右上角（重命名 / 添加到桌面 / 切换）同款间距：统一 2dp
            toggleLp.leftMargin = Ui.dp(c, 2);
            header.addView(toggle, toggleLp);
            content.addView(header);
            divider(c, content, 18, lineColor);
            content.addView(rowBox);
            content.addView(tileBox);
            toggle.setOnClickListener(v -> {
                boolean next = !gridOn(c);
                setGridOn(c, next);
                applyMenuLayout(c, content, rowBox, tileBox, sheet, next, fg, iconFg, cols);
                toggle.setImageResource(next
                        ? R.drawable.ic_view_list : R.drawable.ic_qp_grid_compact);
            });
        } else {
            // 不显示切换按钮，但排布仍跟随长按图标菜单当前形态（应用管理二级面板）
            if (onBack != null) {
                // 用户 15:04「右上角的标识对齐下面第一排最后一个」：返回箭头 24dp，
                // 按宫格同一套列宽把它中心压到最后一列方块中心线上。
                alignButtonToLastColumn(c, header, cols, 24, Ui.dp(c, 12), Ui.dp(c, 8), content);
            }
            content.addView(header);
            divider(c, content, 18, lineColor);
            content.addView(rowBox);
            content.addView(tileBox);
        }

        for (TextItem it : items) {
            addTextItem(c, rowBox, sheet, it.iconRes, it.text, it.trail, it.action,
                    fg, iconFg, it.trailOff ? trailOffFg : trailFg, it.trailOff, it.iconTint);
        }
        applyMenuLayout(c, content, rowBox, tileBox, sheet, gridOn(c), fg, iconFg, cols);

        ScrollView sv = new ScrollView(c);
        // 纯文字菜单同样去掉滚动条，避免右侧多出一条竖线
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(outer);
        sheet.setContentView(sv);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.setOnShowListener(d -> makeSheetTransparent(sheet));

        sheet.show();
        makeSheetTransparent(sheet);
    }

    private static void addTextItem(Context c, LinearLayout parent, final BottomSheetDialog sheet,
                                    int iconRes, String text, String trail, final Runnable action,
                                    int fg, int iconFg, int trailFg, boolean trailOff, int iconTint) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 14), 0, Ui.dp(c, 14), 0);
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);
        if (iconRes != 0) {
            ImageView ic = new ImageView(c);
            ic.setImageResource(iconRes);
            // 星标等需单独配色的图标用 iconTint，其余沿用统一 iconFg
            ic.setImageTintList(ColorStateList.valueOf(iconTint != 0 ? iconTint : iconFg));
            row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)));
        }
        TextView label = Ui.text(c, text, 13, fg, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (iconRes != 0) {
            lp.leftMargin = Ui.dp(c, 10);
        }
        row.addView(label, lp);
        if (trail != null) {
            // 尾文字按文案固定配色：已开启/已选蓝，未开启/已关闭灰，调用方传错也兜回来
            // 与 FreezeListActivity.okValueColor 同一口径（列表模式沿用上版本）
            String t = trail.trim();
            int tf = trailFg;
            if (t.startsWith("已开启") || t.startsWith("已选") || t.equals("开启")) {
                tf = Ui.BLUE;
            } else if (t.startsWith("未开启") || t.startsWith("已关闭") || t.equals("关闭")) {
                tf = Ui.TEXT_SECONDARY;
            }
            TextView trailView = Ui.text(c, trail, 11, tf, false);
            // 状态值配色只认本行口径，全局壁纸 tint 不能改它
            trailView.setTag("ok_val");
            row.addView(trailView);
        }
        row.setOnClickListener(v -> {
            sheet.dismiss();
            action.run();
        });
        parent.addView(row, rowLp(c));
        if (parent instanceof MenuStack) {
            // 关态标记要原样带进宫格，否则切到宫格后「设为默认」会被当成开态染成蓝色；
            // 第 6 位带图标染色（星标默认态要跟设置页同色）
            ((MenuStack) parent).rows.add(
                    new Object[]{iconRes, text, trail, trailOff, action, iconTint});
        }
    }

    /** 把 BottomSheet 的窗口、decor、底板全部清成透明，圆角只由内部卡片负责。 */
    public static void makeSheetTransparent(BottomSheetDialog sheet) {        boolean liquid = Skin.flowing(sheet.getContext());
        final android.graphics.drawable.ColorDrawable clear =
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT);
        if (sheet.getWindow() != null) {
            // 窗口底/decor 恒透明：液态色光由卡片自己的背景承担，四周不会露出一圈
            sheet.getWindow().setBackgroundDrawable(clear);
            View decor0 = sheet.getWindow().getDecorView();
            if (decor0 != null) decor0.setBackground(clear);
            // 压暗统一走页面 scrim：窗口 dim 会把状态栏那条一起压下去，HyperOS 随即把图标
            // 刷成白色；半屏形态下这条尤其明显（状态栏透壁纸，dim 后变成一条黑带，与下方
            // 压暗后的壁纸对不上，2026-12-10 用户反馈「状态栏是黑色的，和下面颜色不一致」）。
            Ui.dimDialogSafe(sheet);
        }
        View designSheet = sheet.findViewById(
                com.google.android.material.R.id.design_bottom_sheet);
        if (designSheet != null) {
            designSheet.setBackground(clear);
            androidx.core.view.ViewCompat.setBackgroundTintList(
                    designSheet, ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
        }
    }

    /**
     * 「应用管理」入口：提取安装包 / 创建快捷方式 / 签名查询 / 目录关联 / 应用详情 / 系统信息。
     * 列表模式点一下就地展开、再点收起（菜单不关）；宫格模式点进去开二级面板。
     * 注意：「重命名」「添加到桌面」已提到标题栏右上角（只留图标），不要加回这一层。
     */
    private static void addManageEntry(Context c, LinearLayout parent,
                                       final BottomSheetDialog sheet, final Actions actions,
                                       int fg, int iconFg) {
        // 折叠区只在列表模式用，宫格走二级面板，所以不记进 rows
        final LinearLayout sub = new LinearLayout(c);
        sub.setOrientation(LinearLayout.VERTICAL);
        sub.setVisibility(View.GONE);
        // 创建快捷方式：给这个应用的任意页面建桌面快捷方式（列表模式下就地展开）
        if (actions.shortcutAndComponentsEnabled()) {
            sub.addView(subRow(c, sheet, R.drawable.ic_shortcut_entry, "创快捷方式",
                    actions::createShortcut, fg, iconFg));
        }
        // 签名查询 / 目录关联：查看该应用的证书与各个目录
        sub.addView(subRow(c, sheet, R.drawable.ic_signature_query, "签名查询",
                actions::signatureQuery, fg, iconFg));
        sub.addView(subRow(c, sheet, R.drawable.ic_dir_link, "目录关联",
                actions::dirLink, fg, iconFg));
        // 应用详情：四组只读字段，全部来自 PackageManager，不需要特权
        sub.addView(subRow(c, sheet, R.drawable.ic_app_detail, "应用详情",
                actions::appDetail, fg, iconFg));
        // 组件：活动 / 服务 / 广播接收器 / 内容提供者 四组清单，同样不需要特权
        if (actions.shortcutAndComponentsEnabled()) {
            sub.addView(subRow(c, sheet, R.drawable.ic_components, "组件",
                    actions::components, fg, iconFg));
        }
        // 权限管理：后台权限 + 电池优化白名单，走 Root / Shizuku shell
        sub.addView(subRow(c, sheet, R.drawable.ic_perm_shield, "权限管理",
                actions::permissionManage, fg, iconFg));
        if (actions.extractApkEnabled()) {
            sub.addView(subRow(c, sheet, R.drawable.ic_android_robot, "提取安装包",
                    actions::extractApk, fg, iconFg));
        }
        // 重命名已提到标题栏右上角（纯图标），应用管理里不再重复出现
        sub.addView(subRow(c, sheet, R.drawable.ic_action_sys_manage, "系统管理",
                actions::appSettings, fg, iconFg));

        final boolean grid = gridOn(c);
        LinearLayout row = rowView(c, R.drawable.ic_app_manage, "应用管理", fg, iconFg);
        row.setOnClickListener(v -> {
            // 列表 / 宫格都进二级面板（showTextMenu 本身就是列表样式，列表进去仍是列表）
            sheet.dismiss();
            actions.openAppManage();
        });
        parent.addView(row, rowLp(c));
        parent.addView(sub);
        if (parent instanceof MenuStack) {
            // 宫格里这一项 = 进二级面板
            ((MenuStack) parent).rows.add(new Object[]{
                    R.drawable.ic_app_manage, "应用管理", null, false,
                    (Runnable) actions::openAppManage});
        }
    }

    /** 折叠区里的子项：缩进一格，点一下关菜单并执行。 */
    private static View subRow(Context c, final BottomSheetDialog sheet, int iconRes, String text,
                               final Runnable action, int fg, int iconFg) {
        LinearLayout row = rowView(c, iconRes, text, fg, iconFg);
        row.setPadding(Ui.dp(c, 26), 0, Ui.dp(c, 10), 0);
        row.setOnClickListener(v -> {
            sheet.dismiss();
            action.run();
        });
        return row;
    }

    /** 一行：图标 + 文字；点击行为由调用方挂（宫格入口、折叠入口各不一样）。 */
    private static LinearLayout rowView(Context c, int iconRes, String text, int fg, int iconFg) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);
        ImageView ic = new ImageView(c);
        ic.setImageResource(iconRes);
        ic.setImageTintList(ColorStateList.valueOf(iconFg));
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)));
        TextView label = Ui.text(c, text, 13, fg, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(c, 10);
        row.addView(label, lp);
        return row;
    }

    private static void addItem(Context c, LinearLayout parent, final BottomSheetDialog sheet,
                                int iconRes, String text, final Runnable action,
                                int fg, int iconFg) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), 0);
        // 条目按压高亮也走圆角，避免方角盖住卡片圆角
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);
        ImageView ic = new ImageView(c);
        ic.setImageResource(iconRes);
        ic.setImageTintList(ColorStateList.valueOf(iconFg));
        row.addView(ic, new LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)));
        TextView label = Ui.text(c, text, 13, fg, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(c, 10);
        row.addView(label, lp);
        row.setOnClickListener(v -> {
            sheet.dismiss();
            action.run();
        });
        parent.addView(row, rowLp(c));
        if (parent instanceof MenuStack) {
            ((MenuStack) parent).rows.add(new Object[]{iconRes, text, null, false, action});
        }
    }

    private static LinearLayout.LayoutParams rowLp(Context c) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 40));
        lp.leftMargin = Ui.dp(c, 4);
        lp.rightMargin = Ui.dp(c, 4);
        return lp;
    }

    /**
     * BottomSheet 实际宽度：大屏（如平板）上 BottomSheetDialog 默认限宽 640dp，
     * 不再等于屏幕宽。宫格列宽与右上角图标对齐都必须按这个宽度算，
     * 否则平板上最后一列被挤压、右上角三个图标偏左，与手机不一致。
     */
    private static int sheetWidth(Context c) {
        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        return Math.min(screenW, Ui.dp(c, 640));
    }

    /**
     * 标题行右内边距：让右上角宫格/列表按钮与下方最后一列方块**同心**。
     *
     * <p>宫格方块按 {@code renderTiles} 同一套口径排：卡片宽 cardW、左右各 padH、方块间距 gap，
     * 最后一列方块中心距卡片左边 = padH + (cols-1)*(tile+gap) + tile/2。
     * 按钮宽 28dp，要让它的中心落在这条线上，右边距 = cardW - 该中心 - 14dp。
     */
    private static void alignToggleToLastColumn(Context c, LinearLayout header, int cols,
                                                int padTopPx, int padBottomPx, View gridHost) {
        // 2.10.56 原版算法（2026-12-13 23:25 用户指定「按那个改」）
        int cardW = sheetWidth(c) - Ui.dp(c, 52);
        int padH = Ui.dp(c, 8);
        int gap = Ui.dp(c, 4);
        int tile = Math.max(Ui.dp(c, 52), (cardW - padH * 2 - gap * (cols - 1)) / cols);
        int lastCenter = padH + (cols - 1) * (tile + gap) + tile / 2;
        int right = Math.max(Ui.dp(c, 8), cardW - lastCenter - Ui.dp(c, 14));
        header.setPadding(Ui.dp(c, 15), padTopPx, right, padBottomPx);
    }

    /** 应用管理二级面板右上角 24dp 返回箭头：同一套公式，半宽按 24dp 算。 */
    private static void alignButtonToLastColumn(Context c, LinearLayout header, int cols,
                                                int btnWidthDp, int padTopPx, int padBottomPx,
                                                View gridHost) {
        int cardW = sheetWidth(c) - Ui.dp(c, 52);
        int padH = Ui.dp(c, 8);
        int gap = Ui.dp(c, 4);
        int tile = Math.max(Ui.dp(c, 52), (cardW - padH * 2 - gap * (cols - 1)) / cols);
        int lastCenter = padH + (cols - 1) * (tile + gap) + tile / 2;
        int right = Math.max(Ui.dp(c, 8),
                cardW - lastCenter - Ui.dp(c, btnWidthDp / 2));
        header.setPadding(Ui.dp(c, 15), padTopPx, right, padBottomPx);
    }

    /** 标题栏右上角的纯图标动作按钮（重命名 / 添加到桌面）：与宫格切换同一套尺寸与配色。 */
    private static ImageButton headerIconButton(Context c, int iconRes, String desc, int iconFg) {
        ImageButton btn = new ImageButton(c);
        btn.setImageResource(iconRes);
        btn.setImageTintList(ColorStateList.valueOf(iconFg));
        btn.setBackgroundResource(R.drawable.bg_menu_item);
        btn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        btn.setPadding(Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5));
        btn.setContentDescription(desc);
        return btn;
    }

    /** 右上角的宫格 / 列表按钮：图标画的是「点了会变成什么」。 */
    private static ImageButton gridToggle(Context c, int iconFg) {
        ImageButton btn = new ImageButton(c);
        btn.setImageResource(gridOn(c)
                ? R.drawable.ic_view_list : R.drawable.ic_qp_grid_compact);
        btn.setImageTintList(ColorStateList.valueOf(iconFg));
        btn.setBackgroundResource(R.drawable.bg_menu_item);
        btn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        btn.setPadding(Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5), Ui.dp(c, 5));
        btn.setContentDescription("切换宫格或列表");
        return btn;
    }

    /** 弹窗标题字重：只用系统 DEFAULT_BOLD，不再叠 fake bold 与描边。
     *  只改字重，字号 / 行高 / 边距 / 位置一律不动。
     *  2026-12-13 迭代：FILL_AND_STROKE 描边 1.0px / 0.5px 都「太粗」→ 回退到
     *  DEFAULT_BOLD + fake bold → 用户仍觉「那么粗」，这次去掉 fake bold，只留系统粗体。 */
    private static void heavyTitle(TextView t) {
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.getPaint().setFakeBoldText(false);
        t.invalidate();
    }

    /** 切显隐即可：两种排布都已在卡片里，菜单不会关也不会重建。 */
    private static void applyMenuLayout(Context c, LinearLayout card, MenuStack rows,
                                        LinearLayout tileBox, BottomSheetDialog sheet,
                                        boolean grid, int fg, int iconFg, int cols) {
        if (grid && tileBox.getChildCount() == 0) {
            renderTiles(c, rows, tileBox, sheet, fg, iconFg, cols);
        }
        rows.setVisibility(grid ? View.GONE : View.VISIBLE);
        tileBox.setVisibility(grid ? View.VISIBLE : View.GONE);
    }

    /**
     * 把攒下的条目排成宫格：一行 4 个正方形，图标居中在上、名称在下。
     * 宽度按卡片实际可用宽度算（外层左右各留 26dp），方块尺寸写死，
     * 这样最后一行不满 4 个时方块大小仍然一致。
     */
    private static void renderTiles(Context c, MenuStack rows, LinearLayout parent,
                                    final BottomSheetDialog sheet, int fg, int iconFg, int cols) {
        if (rows == null || rows.rows.isEmpty()) {
            return;
        }
        java.util.List<Object[]> list = rows.rows;
        // 2.10.56 原版列宽算法
        int cardW = sheetWidth(c) - Ui.dp(c, 52);
        int padH = Ui.dp(c, 8);
        int gap = Ui.dp(c, 4);
        int tile = Math.max(Ui.dp(c, 52),
                (cardW - padH * 2 - gap * (cols - 1)) / cols);
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(padH, Ui.dp(c, 2), padH, Ui.dp(c, 4));
        LinearLayout line = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % cols == 0) {
                line = new LinearLayout(c);
                line.setOrientation(LinearLayout.HORIZONTAL);
                wrap.addView(line, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            Object[] r = list.get(i);
            int rowIconTint = r.length > 5 && r[5] instanceof Integer ? (Integer) r[5] : 0;
            View tileView = buildTile(c, sheet, tile, (Integer) r[0], (String) r[1],
                    (String) r[2], (Boolean) r[3], (Runnable) r[4], fg, iconFg,
                    i % cols == 0 ? 0 : gap, rowIconTint);
            line.addView(tileView);
        }
        parent.addView(wrap);
    }

    /** 单个方块：图标 22dp 在上、名称 10sp 在下（有状态时再补一行小字），整块可点。 */
    private static View buildTile(Context c, final BottomSheetDialog sheet, int size,
                                  int iconRes, String text, String trail, boolean trailOff,
                                  final Runnable action, int fg, int iconFg, int leftMargin,
                                  int iconTint) {
        LinearLayout tile = new LinearLayout(c);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackgroundResource(R.drawable.bg_menu_item);
        tile.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.leftMargin = leftMargin;
        tile.setLayoutParams(lp);

        // 长按标签菜单的「默认标签」：宫格只留一行大标题，去掉下面那行「设为默认」小字。
        // 列表模式仍是「已开启 / 未开启」；宫格按同一状态显示蓝色「当前默认」（文字+图标都蓝）
        // 或正常色「设为默认」（文字+图标都是正常色）
        String tileText = text;
        int tileFg = fg;
        int tileIconFg = iconFg;
        String tileTrail = trail;
        if ("已开启".equals(trail) || "未开启".equals(trail)) {
            boolean on = "已开启".equals(trail);
            tileText = on ? "当前默认" : "设为默认";
            tileFg = on ? Ui.BLUE : fg;
            // Ui.BLUE / TEXT_PRIMARY 是主题占位标记（alpha 只有 0x01），Ui.text 内部会 resolve，
            // 但 ImageView 的 tint 不会——直接喂进去图标会变成全透明「不见了」
            // 「设为默认」星标走调用方传入的 iconTint（默认态 star_default 黄 / 非默认次要色），
            // 与设置页「标签设定」那枚同款同色，不再统一染成蓝色
            tileIconFg = iconTint != 0 ? iconTint
                    : (on ? Ui.resolve(c, Ui.BLUE) : Ui.resolve(c, fg));
            tileTrail = null;
        }

        ImageView ic = new ImageView(c);
        ic.setImageResource(iconRes);
        ic.setImageTintList(ColorStateList.valueOf(iconTint != 0 ? iconTint : tileIconFg));
        tile.addView(ic, new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)));
        TextView label = Ui.text(c, tileText, 11, tileFg, false);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(c, 5);
        tlp.leftMargin = Ui.dp(c, 2);
        tlp.rightMargin = Ui.dp(c, 2);
        tile.addView(label, tlp);
        if (tileTrail != null && !tileTrail.trim().isEmpty()) {
            // 方块里放不下尾随文字，压成一行 9sp 小字：开启态蓝、关闭态灰
            String t = tileTrail.trim();
            int color = t.startsWith("已开启") || t.startsWith("已选") ? Ui.BLUE
                    : (trailOff ? Ui.TEXT_SECONDARY : iconFg);
            TextView sub = Ui.text(c, t, 9, color, false);
            sub.setSingleLine(true);
            sub.setGravity(Gravity.CENTER);
            tile.addView(sub);
        }
        tile.setOnClickListener(v -> {
            sheet.dismiss();
            action.run();
        });
        return tile;
    }

    private static void divider(Context c, LinearLayout parent, int insetDp, int color) {
        View line = new View(c);
        line.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 0.5f)));
        lp.leftMargin = Ui.dp(c, insetDp);
        parent.addView(line, lp);
    }
}
