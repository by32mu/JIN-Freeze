package com.jin.freeze.ui;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jin.freeze.R;

/**
 * 通用半屏浮层宿主：透明窗口 + 上方遮罩 + 底部圆角面板。
 *
 * <p>偷电审计 / 创建快捷方式 / 正在运行这类「看一眼前情」的页面都用它承载，
 * 不再另开全屏页——与冻结列表的半屏形态同一套观感：底部圆角、小白条把手、
 * 点面板外关闭、内容区自己滚动。
 *
 * <p>子类只需要在 {@link #buildPanel(LinearLayout)} 里往 body 里塞内容，
 * 标题用 {@link #setPanelTitle(CharSequence)} 设置。
 */
public abstract class JinPanelActivity extends BaseActivity {

    /**
     * 二级页标记：从「应用管理」点进来的页面带上它，
     * 底部「返回」就退回那一层菜单，而不是直接落到首页列表。
     */
    public static final String EXTRA_BACK_TO_MANAGE = "jin_back_to_manage";
    /** 结果码：点了底部「返回」，调用方据此把「应用管理」原样弹回来。 */
    public static final int RESULT_BACK_TO_MANAGE = 0x4A1;

    /** 默认占屏高比例：与冻结列表半屏差不多高，上面留出桌面。 */
    private static final float DEFAULT_HEIGHT_RATIO = 0.72f;

    /** 面板内容容器（竖直）。子类往里加行/卡片。 */
    protected LinearLayout panelBody;
    /** 内容滚动容器：需要自己控制滚动的子类可以拿它。 */
    protected ScrollView panelScroll;

    private LinearLayout panel;

    /**
     * 面板卡片本体。确认类弹窗弹出时把它一起隐掉，屏上只留那一张弹窗
     * （用户 2026-12-11 口径：「那个正在运行的还在，应该一起隐藏」）。
     */
    protected View panelCardView() {
        return panel;
    }
    /** true = 居中卡片（关于凚那套），false = 贴底半屏面板。 */
    private boolean centeredCard;
    private TextView panelTitle;
    private float heightRatio = DEFAULT_HEIGHT_RATIO;
    /** 居中卡片的宽度覆盖（px）；0 = 用默认的 min(86% 屏宽, 340dp)。 */
    private int cardWidthOverride;

    /**
     * 当前居中卡片的左上角（相对本页窗口，不是屏幕）与宽高：详情弹窗要跟它一模一样，
     * 但两个窗口的状态栏 inset、可用宽度口径都不同，自己再算一遍必然差一截，
     * 所以这里直接量布局完成后的真值，让弹窗照着抄。
     *
     * <p>坐标必须用「相对窗口」而不是屏幕绝对坐标：详情 Dialog 是另一个窗口，
     * 它的 {@code lp.y} 是从可用区域（状态栏下沿）算起的，拿屏幕坐标去喂会整张卡片
     * 往下掉一个状态栏的高度，底边溢出主卡片下沿，看起来就是「高度没对齐」。
     */
    private static volatile int cardLeftInWindow = -1;
    private static volatile int cardTopInWindow = -1;
    private static volatile int cardWidthPx;
    private static volatile int cardHeightPx;

    /** 标签：布局监听只挂一次，避免重复测量时叠加。 */
    private static final int TAG_CARD_METRICS_HOOKED = 0x0A1B2C50;

    /** 最近一次挂起的居中卡片左边（相对窗口）；没量到过返回 -1。 */
    public static int lastCardLeft() {
        return cardLeftInWindow;
    }

    /** 最近一次挂起的居中卡片顶边（相对窗口）；没量到过返回 -1。 */
    public static int lastCardTop() {
        return cardTopInWindow;
    }

    /** 最近一次挂起的居中卡片宽度；没量到过返回 0。 */
    public static int lastCardWidth() {
        return cardWidthPx;
    }

    /** 最近一次挂起的居中卡片高度；没量到过返回 0。 */
    public static int lastCardHeight() {
        return cardHeightPx;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 窗口本身全透明，只有底部那块圆角面板有底色
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        setContentView(R.layout.activity_jin_panel);
        // 半屏小白条与快面板把手同色，不拖动时同档淡化
        View panelHandleBar = findViewById(R.id.panel_handle_bar);
        if (panelHandleBar != null) {
            panelHandleBar.setBackgroundResource(R.drawable.bg_sheet_handle);
            panelHandleBar.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(0xFFB4BAC2));
            panelHandleBar.setAlpha(0.28f);
        }

        panel = findViewById(R.id.panel);
        panelTitle = findViewById(R.id.panel_title);
        View scrim = findViewById(R.id.panel_scrim);
        ImageButton close = findViewById(R.id.panel_close);
        // 遮罩与长按图标弹窗同档压暗（2026-12-10 用户口径「所有弹窗一致」）：
        // 卡片外的背景按同一浓度压黑，观感和长按选框压暗后的页面一致（235→206）
        scrim.setBackgroundColor(Ui.SHEET_SCRIM);
        // 布局的留白把 content 压在状态栏下方，遮罩铺不到那一条：
        // 窗口状态栏色调成同一个遮罩色，透出身后页面后叠出来的浓度与卡片外一致，接缝不可见
        getWindow().setStatusBarColor(Ui.SHEET_SCRIM);
        // 登记成「自带压暗的页面」：弹窗在这类页面上再压一层时，状态栏底色要同步加深一档，
        // 否则状态栏那条会比页面浅（2026-12-10 用户反馈「状态栏和下面颜色不一致」）
        Ui.markPanelPage(this);
        scrim.setOnClickListener(v -> finish());
        close.setOnClickListener(v -> finish());

        panelBody = new LinearLayout(this);
        panelBody.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 14);
        panelBody.setPadding(side, 0, side, Ui.dp(this, 8));

        panelScroll = new ScrollView(this);
        panelScroll.setVerticalScrollBarEnabled(false);
        panelScroll.addView(panelBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout container = findViewById(R.id.panel_body_container);
        container.addView(panelScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildPanel(panelBody);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        // 面板高度要等窗口挂上之后再按真实屏高算，避免分屏/旋转时取到旧值
        if (panel != null) {
            int screenH = getResources().getDisplayMetrics().heightPixels;
            ViewGroup.LayoutParams lp = panel.getLayoutParams();
            int target = Math.max(Ui.dp(this, 220), Math.round(screenH * heightRatio));
            if (lp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
                if (centeredCard) {
                    // 与关于凚完全同一套：宽度 min(86% 屏宽, 340dp)；高度固定 = 80% 屏高，
                    // 顶部对齐状态栏下沿（关于页 lp.y = statusTop），内容多少都一样高、内部滚动
                    int screenW = getResources().getDisplayMetrics().widthPixels;
                    int statusTop = Ui.dp(this, 24);
                    if (getWindow() != null
                            && getWindow().getDecorView().getRootWindowInsets() != null) {
                        statusTop = getWindow().getDecorView().getRootWindowInsets()
                                .getInsets(android.view.WindowInsets.Type.statusBars()).top;
                    }
                    flp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                    flp.width = cardWidthOverride > 0
                            ? cardWidthOverride
                            : Math.min(Math.round(screenW * 0.86f), Ui.dp(this, 340));
                    flp.height = Math.round(screenH * 0.8f);
                    // 与关于凚观感对齐：距状态栏再让出 40dp（关于页外层还留了阴影空间），
                    // 否则卡片顶边贴着状态栏，比关于凚高一截
                    flp.setMargins(0, statusTop + Ui.dp(this, 40), 0, 0);
                } else {
                    flp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    flp.height = target;
                }
                panel.setLayoutParams(flp);
                if (centeredCard) {
                    // 兜底值直接用 flp 的边距：面板根容器铺满本页窗口、且从窗口原点开始，
                    // 所以 margins 与布局完成后的实测值同属「相对窗口」这一套坐标
                    cardLeftInWindow = flp.leftMargin;
                    cardTopInWindow = flp.topMargin;
                    cardWidthPx = flp.width;
                    cardHeightPx = flp.height;
                    // 兜底值只是布局完成前的近似：真正排版后以实测的左上角与宽高为准，
                    // 这样「主卡片多大、详情就多大」是同一个数，不靠两边各自推算。
                    // 实测同样换算成相对窗口（减去根容器的屏幕偏移），口径才不会串
                    if (panel.getTag(TAG_CARD_METRICS_HOOKED) == null) {
                        panel.setTag(TAG_CARD_METRICS_HOOKED, Boolean.TRUE);
                        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                            if (!centeredCard) {
                                return;
                            }
                            int vw = v.getWidth();
                            int vh = v.getHeight();
                            if (vw <= 0 || vh <= 0) {
                                return;
                            }
                            int[] loc = new int[2];
                            v.getLocationOnScreen(loc);
                            int rootX = 0;
                            int rootY = 0;
                            View rootView = findViewById(R.id.panel_root);
                            if (rootView != null) {
                                int[] rl = new int[2];
                                rootView.getLocationOnScreen(rl);
                                rootX = rl[0];
                                rootY = rl[1];
                            }
                            cardLeftInWindow = loc[0] - rootX;
                            cardTopInWindow = loc[1] - rootY;
                            cardWidthPx = vw;
                            cardHeightPx = vh;
                        });
                    }
                }
                return;
            }
            if (lp != null) {
                lp.height = target;
                panel.setLayoutParams(lp);
            }
        }
    }

    /** 切成「关于凚」那种居中卡片（不再贴底铺满两边）。子类在 buildPanel 之前调用。 */
    protected void useCenteredCard() {
        centeredCard = true;
        // 卡片形态不要顶部小白条把手（关于凚也没有）
        View handle = findViewById(R.id.panel_handle);
        if (handle != null) {
            handle.setVisibility(View.GONE);
        }
        if (panel != null) {
            // 贴底时的负边距与底部补白只属于半屏面板，居中卡片要清掉，否则圆角被吃掉
            panel.setPadding(panel.getPaddingLeft(), 0,
                    panel.getPaddingRight(), 0);
            // 卡片底板与设置页同款：当前皮肤同色底 + 1dp 边缘高光细描边，
            // 不再是一块突兀的白卡，也不至于和四周混到看不见轮廓
            Ui.applyDialogBg(panel);
            // 底色和页面同色之后，只靠填充分不出边界（实测两处像素完全相等），
            // 这里补一圈 1dp 高光边——设置页那圈就是卡片底自带的，居中式卡片得自己加上
            Ui.applyPanelEdge(panel);
            // 圆角按 promptRadius 裁切（关于凚同款），否则 bg_sheet 的圆角被窗口方角盖住
            final int radius = Ui.promptRadius(this);
            panel.setClipToOutline(true);
            panel.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View v, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
                }
            });
            ViewGroup.LayoutParams lp = panel.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams) {
                ((FrameLayout.LayoutParams) lp).setMargins(0, 0, 0, 0);
                ((FrameLayout.LayoutParams) lp).bottomMargin = 0;
                panel.setLayoutParams(lp);
            }
            // 底部「返回」栏：与关于凚同款（14sp 蓝色加粗、居中、32dp 高）
            ViewGroup host = (ViewGroup) panel;
            if (panel.findViewWithTag("panel_back") == null) {
                TextView back = new TextView(this);
                back.setTag("panel_back");
                back.setText("返回");
                back.setTextSize(14);
                back.setTypeface(null, android.graphics.Typeface.BOLD);
                back.setTextColor(getColor(R.color.blue));
                back.setGravity(Gravity.CENTER);
                back.setFocusable(false);
                back.setOnClickListener(v -> finishOrBack());
                host.addView(back, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 32)));
            }
            // 内容区底部留一点呼吸（关于凚是 8dp 左右）
            if (panelBody != null) {
                panelBody.setPadding(panelBody.getPaddingLeft(), 0,
                        panelBody.getPaddingRight(), Ui.dp(this, 12));
            }
        }
    }

    /**
     * 右上角只留搜索（2026-12-11 用户口径：正在运行 / 耗电审计首页把 X 去掉、放大镜顶到最右）。
     * 关闭仍有底部「返回」、点遮罩、系统返回键三条路，不靠这个叉。
     */
    /**
     * 标题左边缘对齐内容（2026-12-11 用户口径：正在运行 / 耗电审计的标题、统计行都要和
     * 下面的筛选胶囊、列表图标落在同一条竖线上）。布局里标题行默认 18dp，内容区 14dp。
     */
    protected void alignPanelTitleToContent() {
        if (panelTitle == null) {
            return;
        }
        // 标题行容器自带 paddingStart=18dp，标题自己再设 14dp 会叠成 32dp，
        // 比正文的 14dp 偏右 18dp（2026-12-11 用户反馈「标题没对齐下面小灰字」）。
        // 正确做法：容器起始内边距清 0，标题只用 14dp，落在正文那条竖线上。
        if (panelTitle.getParent() instanceof View) {
            View row = (View) panelTitle.getParent();
            row.setPadding(0, row.getPaddingTop(), row.getPaddingRight(), row.getPaddingBottom());
        }
        panelTitle.setPadding(Ui.dp(this, 14), panelTitle.getPaddingTop(),
                panelTitle.getPaddingRight(), panelTitle.getPaddingBottom());
    }

    /** 面板是否真的显示着：被详情卡顶掉（INVISIBLE）时页面不该继续采数据。 */
    protected boolean panelShown() {
        return panel != null && panel.getVisibility() == View.VISIBLE;
    }

    protected void hidePanelClose() {
        View close = findViewById(R.id.panel_close);
        if (close != null) {
            close.setVisibility(View.GONE);
        }
    }

    /** 子类在这里填充面板内容（在 onCreate 末尾调用一次）。 */
    protected abstract void buildPanel(LinearLayout body);

    /**
     * 二级页统一头部：应用图标 + 名称 + 包名（详情 / 目录关联 / 签名 / 组件 一套观感）。
     * 返回下面那行可更新的灰字，调用方需要写说明（如「共 12 个组件」）就往里塞。
     */
    protected TextView addAppHeader(LinearLayout body, String pkg, CharSequence label) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        // 下内边距只留 2dp：头部与第一个分组标题之间（8+14=22dp）比标题到头部（21dp）还松，
        // 看着像多空了一行；收成 2dp 后上下节奏是 21dp / 16dp，和提示图一致
        head.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), 0, Ui.dp(this, 2));

        android.widget.ImageView icon = new android.widget.ImageView(this);
        try {
            android.graphics.drawable.Drawable d = getPackageManager().getApplicationIcon(pkg);
            if (d != null) {
                icon.setImageDrawable(d);
            }
        } catch (Throwable ignored) {
            // 取不到图标就留空位，名称和包名照常显示
        }
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = Ui.dp(this, 10);

        CharSequence name = label == null || label.length() == 0 ? pkg : label;
        TextView title = Ui.text(this, name.toString(), 14, Ui.TEXT_PRIMARY, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);

        TextView sub = Ui.text(this, pkg == null ? "" : pkg, 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(sub);
        head.addView(texts, tl);
        body.addView(head);

        TextView note = Ui.text(this, "", 12, Ui.TEXT_SECONDARY, false);
        // 补 4dp：正文 14dp、标题 18dp，这样灰字开头和上面的黑标题左缘齐
        note.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 2));
        // 没话要说时整行收起：空 TextView 仍占一行高，会把头部和第一个分组标题顶开，
        // 行距看着比其它页松（应用详情 / 签名信息 / 目录关联当初就栽在这）
        note.setVisibility(View.GONE);
        body.addView(note, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return note;
    }

    /**
     * 详情卡头部（2026-12-11）：logo + 名称 + 包名，右侧可带一组圆形操作图标（与 logo 同一水平线）。
     * 左边缘不留额外缩进，和卡片里的内容行对齐（用户口径：以 logo 左边缘为准）。
     */
    protected LinearLayout addDetailHeader(LinearLayout body, String pkg, CharSequence label,
                                           android.graphics.drawable.Drawable logo,
                                           View... cornerActions) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), 0, Ui.dp(this, 2));

        android.widget.ImageView icon = new android.widget.ImageView(this);
        android.graphics.drawable.Drawable d = logo;
        if (d == null && !android.text.TextUtils.isEmpty(pkg)) {
            try {
                d = getPackageManager().getApplicationIcon(pkg);
            } catch (Throwable ignored) {
            }
        }
        if (d != null) {
            icon.setImageDrawable(d);
            // 与列表行同一套真裁切圆角：透明底，不给图标加白卡片
            android.graphics.drawable.GradientDrawable round =
                    new android.graphics.drawable.GradientDrawable();
            round.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            round.setColor(0x00000000);
            round.setCornerRadius(Math.max(Ui.dp(this, 6), Ui.dp(this, 7)));
            icon.setBackground(round);
            icon.setClipToOutline(true);
        }
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = Ui.dp(this, 10);
        CharSequence name = label == null || label.length() == 0 ? pkg : label;
        TextView title = Ui.text(this, name == null ? "" : name.toString(), 14, Ui.TEXT_PRIMARY, true);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(title);
        TextView sub = Ui.text(this, pkg == null ? "" : pkg, 11, Ui.TEXT_SECONDARY, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // 系统共享 uid 没有包名：整行收起，名称垂直居中，不留一行空白
        if (pkg == null || pkg.length() == 0) {
            sub.setVisibility(View.GONE);
        }
        texts.addView(sub);
        head.addView(texts, tl);

        if (cornerActions != null) {
            for (View v : cornerActions) {
                if (v == null) {
                    continue;
                }
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                        Ui.dp(this, 34), Ui.dp(this, 34));
                vlp.leftMargin = Ui.dp(this, 8);
                head.addView(v, vlp);
            }
        }
        body.addView(head);
        return head;
    }

    /** 详情卡右上角的圆形操作图标：与设置页行首图标同款圆底，图标 16dp。 */
    protected View cornerIcon(int iconRes, final Runnable onClick) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackground(Ui.okBadgeBg(this));
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setImageResource(iconRes);
        iv.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.okBadgeIconColor(this)));
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        f.addView(iv, new android.widget.FrameLayout.LayoutParams(
                Ui.dp(this, 16), Ui.dp(this, 16), Gravity.CENTER));
        f.setClickable(true);
        f.setOnClickListener(v -> {
            if (onClick != null) {
                onClick.run();
            }
        });
        return f;
    }

    /** 换掉右上角圆形图标里的图形（加入/移出冻结列表后原地翻 +/−，不重建详情卡）。 */
    protected void swapCornerIcon(View corner, int iconRes) {
        if (!(corner instanceof android.view.ViewGroup)) {
            return;
        }
        android.view.ViewGroup g = (android.view.ViewGroup) corner;
        if (g.getChildCount() == 0) {
            return;
        }
        View c = g.getChildAt(0);
        if (c instanceof android.widget.ImageView) {
            ((android.widget.ImageView) c).setImageResource(iconRes);
        }
    }

    /** 给头部灰字填内容：有字才占位，空串整行收起，行距和没这行时一样。 */
    protected void setHeaderNote(TextView note, CharSequence text) {
        if (note == null) {
            return;
        }
        boolean empty = text == null || text.length() == 0;
        note.setVisibility(empty ? View.GONE : View.VISIBLE);
        note.setText(empty ? "" : text);
    }

    /**
     * 底部「返回」和系统返回键都走这里：从「应用管理」进来的页面先退回那一层菜单
     * （带结果码交给调用方重新弹出），其它情况等同关闭。右上角 X 始终直接关掉回首页。
     */
    protected void finishOrBack() {
        android.content.Intent in = getIntent();
        if (in != null && in.getBooleanExtra(EXTRA_BACK_TO_MANAGE, false)) {
            setResult(RESULT_BACK_TO_MANAGE);
        }
        finish();
    }

    @Override
    public void onBackPressed() {
        finishOrBack();
    }

    protected void setPanelTitle(CharSequence title) {
        if (panelTitle != null) {
            panelTitle.setText(title);
        }
    }

    /**
     * 同页弹出的详情（正在运行 / 耗电审计里点某个应用）：尺寸与位置由
     * {@link JinInfoDialog#showPanelSized} 直接照抄主卡片，这里再把主卡片藏起来，
     * 上下两层不会同时出现两张卡片；详情关掉后主卡片原样显示回来（滚动位置、数据都不动）。
     *
     * <p>用 INVISIBLE 而不是 GONE：卡片仍保留布局与测量结果，详情窗口对齐用的
     * 顶边/宽高不会因为隐藏而变成 0，返回时也不会触发一次重新排版。
     */
    protected Dialog showDetailOverCard(LinearLayout card, JinInfoDialog.Action... actions) {
        final Dialog d = JinInfoDialog.showPanelSized(this, card, actions);
        if (panel == null || d == null) {
            return d;
        }
        panel.setVisibility(View.INVISIBLE);
        d.setOnDismissListener(dialog -> {
            if (panel != null && !isFinishing() && !isDestroyed()) {
                panel.setVisibility(View.VISIBLE);
            }
        });
        return d;
    }

    /**
     * 同页弹窗（非详情卡）显示期间把主面板藏起来：只留弹窗，返回时原样显示。
     *
     * <p>与 {@link #showDetailOverCard} 同一口径：用 INVISIBLE 保留布局与测量结果，
     * 弹窗不会对不上位置，返回也不会触发一次重新排版。调用方在弹窗 dismiss 时传 false 还原。
     */
    protected void setPanelHiddenForDialog(boolean hidden) {
        if (panel == null) {
            return;
        }
        panel.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
    }

    /** 调整面板占屏高比例（0.3 ~ 0.95）。 */
    protected void setPanelHeightRatio(float ratio) {
        this.heightRatio = Math.max(0.3f, Math.min(0.95f, ratio));
    }

    /**
     * 指定居中卡片的宽度（px）。默认是 min(86% 屏宽, 340dp)；
     * 「创建快捷方式」要求与长按图标那一层浮层同宽，所以单独覆盖一次。
     */
    protected void setCardWidthPx(int px) {
        this.cardWidthOverride = Math.max(0, px);
    }

    /** 把内容滚到顶部（切换两级列表时用）。 */
    protected void scrollPanelToTop() {
        if (panelScroll != null) {
            panelScroll.scrollTo(0, 0);
        }
    }
}
