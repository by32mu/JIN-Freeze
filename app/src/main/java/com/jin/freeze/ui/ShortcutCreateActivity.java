package com.jin.freeze.ui;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.IconPick;
import com.jin.freeze.core.ShortcutStore;
import com.jin.freeze.core.TileStore;
import com.jin.freeze.tile.PageTileService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 长按图标 → 应用管理 →「创建快捷方式」。
 *
 * <p>只列这一个应用的页面（Activity），点一行就为它建一个桌面快捷方式；
 * 目标存进 LaunchTarget 的 key，点开时由 QuickLaunchActivity 解冻后再启动，
 * 所以冻结 / 暂停中的应用也能直接打开。
 *
 * <p>卡片宽度覆盖成长按菜单浮层的宽度（外层左右各 26dp），高度沿用居中卡片的
 * 默认比例 —— 与「正在运行」同高，两页并排看是同一个框。
 */
public class ShortcutCreateActivity extends JinPanelActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_LABEL = "label";
    public static final String EXTRA_USER = "user";

    /** 一个可建快捷方式的页面。 */
    private static final class Page {
        String pkg;
        String cls;
        String label;
        boolean exported;
        Drawable icon;
        int user;
    }

    private String pkg = "";
    private String appLabel = "";
    /** 0=主应用，999 等=双开/分身；决定快捷方式登记与启动的用户。 */
    private int userId;
    private LinearLayout listBox;
    private boolean loading;
    /** 当前展开动作区的那一行（keyOf）；空串表示都收起。 */
    private String openKey = "";
    /** 标题下方那行「应用名 · 选一个页面建快捷方式」。 */
    private TextView headView;
    /** 标题栏里的放大镜与输入框：两者同位置互相切换。 */
    private ImageView searchItem;
    private EditText searchInput;
    private String query = "";

    /** 搜索框是否处于展开状态（返回键、失焦收起都以它为准）。 */
    private boolean searching;
    /** 键盘是否刚刚是展开的：用来区分「返回关了键盘」和「本来就没开键盘」。 */
    private boolean imeWasOpen;
    /** 最近一次「键盘收起顺带收了搜索框」的时间，用来吞掉同一次返回。 */
    private long imeCollapseAt;

    /** 命名 + 换图标的卡片：和设置页的快捷方式列表共用同一套弹窗。 */
    private final ShortcutPrompt prompt = new ShortcutPrompt(this);

    private final List<Page> pages = new ArrayList<>();

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("创建快捷方式");
        // 与长按图标那层浮层同宽：菜单外层左右各 26dp
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));

        pkg = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_PKG);
        appLabel = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_LABEL);
        userId = getIntent() == null ? 0 : Math.max(0, getIntent().getIntExtra(EXTRA_USER, 0));
        if (pkg == null) {
            pkg = "";
        }
        int at = pkg.lastIndexOf('@');
        if (at > 0) {
            try {
                userId = Integer.parseInt(pkg.substring(at + 1));
            } catch (Exception ignored) {
            }
            pkg = pkg.substring(0, at);
        }
        if (appLabel == null || appLabel.trim().isEmpty()) {
            appLabel = LaunchTarget.appName(this, pkg);
        }

        // 副标题按当前拿到的权限说话：有 Root 就说 Root 能加哪些，用 Shizuku 就说 Shizuku
        String priv = privLabel();
        headView = Ui.text(this,
                appLabel + " · " + (priv.isEmpty()
                        ? "选一个页面建快捷方式"
                        : priv + " 可添加的页面"),
                12, Ui.TEXT_SECONDARY, false);
        headView.setLineSpacing(Ui.dp(this, 2), 1f);
        // 标题在布局里 paddingStart=18dp，正文左右各 14dp，补 4dp 让灰字开头对齐黑色标题
        headView.setPadding(Ui.dp(this, 4), 0, 0, 0);
        body.addView(headView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 搜索框不放正文里：和标题栏的放大镜共用同一个位置（点一下按钮换成输入框），
        // 正文从头到尾就只有列表，不因为开搜索而上下跳
        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setHint("搜索");
        searchInput.setTextSize(12);
        searchInput.setMaxLines(1);
        searchInput.setTextColor(Ui.resolve(this, Ui.TEXT_PRIMARY));
        searchInput.setHintTextColor(Ui.color(this, R.color.text_secondary));
        searchInput.setBackgroundResource(R.drawable.bg_field_list);
        searchInput.setBackgroundTintList(null);
        // 底板压到 80% 不透明，和首页壁纸下卡片的口径一致（同一套 mutate().setAlpha）
        applyFieldAlpha();
        searchInput.setCompoundDrawablesRelativeWithIntrinsicBounds(
                R.drawable.ic_sc_search, 0, 0, 0);
        searchInput.setCompoundDrawablePadding(Ui.dp(this, 6));
        searchInput.setCompoundDrawableTintList(
                ColorStateList.valueOf(Ui.color(this, R.color.text_secondary)));
        searchInput.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        searchInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.setVisibility(View.GONE);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString();
                render();
            }
        });

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 6);
        body.addView(listBox, llp);

        addSearchButton();
        load();
    }

    /** 标题栏右上角（关闭按钮左边）挂一个放大镜：点开就在标题下方展开搜索框。 */
    private void addSearchButton() {
        View title = findViewById(R.id.panel_title);
        if (title == null || !(title.getParent() instanceof ViewGroup)) {
            return;
        }
        final ViewGroup bar = (ViewGroup) title.getParent();
        ImageView search = new ImageView(this);
        search.setImageResource(R.drawable.ic_search);
        search.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // 和右边的关闭 × 完全对齐：同 40dp 方框、同 11dp 内边距（图形 18dp）、同 text_secondary 色
        search.setImageTintList(ColorStateList.valueOf(Ui.resolve(this, Ui.TEXT_SECONDARY)));
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            search.setBackgroundResource(tv.resourceId);
        }
        int box = Ui.dp(this, 40);
        int pad = Ui.dp(this, 11);
        search.setPadding(pad, pad, pad, pad);
        final LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(box, box);
        // 关掉按钮是这一行的最后一个，插在它前面
        final int index = Math.max(0, bar.getChildCount() - 1);
        bar.addView(search, index, buttonLp);

        // 输入框和放大镜占同一个位置：宽 132dp、高 28dp（和放大镜同高会显得笨），点放大镜就换成它
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 132), Ui.dp(this, 28));
        inputLp.gravity = android.view.Gravity.CENTER_VERTICAL;
        inputLp.rightMargin = Ui.dp(this, 3);
        bar.addView(searchInput, index + 1, inputLp);

        searchItem = search;
        search.setOnClickListener(v -> toggleSearch());

        // 搜索时按返回，系统先把键盘收掉、这一次不会走到 onBackPressed。
        // 监听窗口高度变化：键盘一收起，就把搜索框一起收回去，用户按一次就回到列表。
        final View root = getWindow() == null ? null : getWindow().getDecorView();
        if (root != null) {
            root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                if (!searching) {
                    return;
                }
                android.graphics.Rect r = new android.graphics.Rect();
                root.getWindowVisibleDisplayFrame(r);
                int hidden = root.getRootView().getHeight() - r.bottom;
                boolean imeOpen = hidden > root.getRootView().getHeight() * 0.15f;
                if (imeOpen) {
                    imeWasOpen = true;
                } else if (imeWasOpen) {
                    imeWasOpen = false;
                    imeCollapseAt = android.os.SystemClock.elapsedRealtime();
                    collapseSearch();
                }
            });
        }
        // 失焦且没输内容时自动收回去，省得一直占着标题栏。
        // 只在「已经在搜索」之后才认这个事件：输入框刚显示时的那次失焦不能算。
        searchInput.setOnFocusChangeListener((v, hasFocus) -> {
            applyFieldAlpha();
            if (!hasFocus && searching && (searchInput.getText() == null
                    || searchInput.getText().toString().trim().isEmpty())) {
                collapseSearch();
            }
        });
    }

    /** 搜索框底板按 80% 不透明：和首页壁纸下半透明底板同一口径（255 * 80 / 100）。 */
    private void applyFieldAlpha() {
        if (searchInput == null) {
            return;
        }
        android.graphics.drawable.Drawable bg = searchInput.getBackground();
        if (bg == null) {
            return;
        }
        bg = bg.mutate();
        bg.setAlpha(Math.round(255f * 80f / 100f));
        searchInput.setBackground(bg);
    }

    /** 放大镜 ↔ 输入框就地切换（参考「创作」页的搜索：两者同位置，不额外占一行）。 */
    private void toggleSearch() {
        if (searchInput == null || searchItem == null) {
            return;
        }
        if (searchInput.getVisibility() == View.VISIBLE) {
            collapseSearch();
            return;
        }
        searching = true;
        imeWasOpen = false;
        searchItem.setVisibility(View.GONE);
        searchInput.setVisibility(View.VISIBLE);
        applyFieldAlpha();
        // 等这一帧布局完成再抢焦点，否则刚变 VISIBLE 的子 View 拿不到焦点
        searchInput.postDelayed(() -> {
            searchInput.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
            }
        }, 80);
    }

    /** 返回键：搜索框开着就先收起来，而不是直接把整个面板关掉。 */
    @Override
    public void onBackPressed() {
        // 同一次返回：键盘刚收起时已经顺手把搜索框收了，不要再关一层页面
        if (android.os.SystemClock.elapsedRealtime() - imeCollapseAt < 500) {
            return;
        }
        if (searchInput != null && searchInput.getVisibility() == View.VISIBLE) {
            collapseSearch();
            return;
        }
        super.onBackPressed();
    }

    private void collapseSearch() {
        if (searchInput == null || searchItem == null) {
            return;
        }
        searching = false;
        searchInput.setVisibility(View.GONE);
        searchItem.setVisibility(View.VISIBLE);
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
        if (!query.isEmpty()) {
            query = "";
            searchInput.setText("");
            render();
        }
    }

    private void load() {
        loading = true;
        render();
        new Thread(() -> {
            List<Page> list = scan();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                loading = false;
                pages.clear();
                pages.addAll(list);
                render();
            });
        }, "jin-shortcut-pages").start();
    }

    /** 枚举该应用的页面：导出的一律列出；未导出的只有拿到 root 通道才列（启动要靠 Root 强启）。 */
    private List<Page> scan() {
        List<Page> out = new ArrayList<>();
        if (pkg.isEmpty()) {
            return out;
        }
        PackageManager pm = getPackageManager();
        PackageInfo pi;
        try {
            pi = pm.getPackageInfo(pkg,
                    PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DISABLED_COMPONENTS
                            | PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (Exception e) {
            return out;
        }
        if (pi == null || pi.activities == null) {
            return out;
        }
        boolean canRoot = PrivShell.available();
        for (ActivityInfo ai : pi.activities) {
            if (ai == null || ai.name == null || ai.name.isEmpty() || !ai.enabled) {
                continue;
            }
            if (!ai.exported && !canRoot) {
                continue;
            }
            Page p = new Page();
            p.pkg = pkg;
            p.cls = ai.name;
            p.exported = ai.exported;
            p.user = userId;
            CharSequence l = null;
            try {
                l = ai.loadLabel(pm);
            } catch (Throwable ignored) {
            }
            String page = l == null ? "" : l.toString().trim();
            if (page.isEmpty()) {
                page = LaunchTarget.activityLabel(this, pkg, ai.name);
            }
            p.label = page;
            p.icon = LaunchTarget.icon(this, pkg, ai.name);
            out.add(p);
        }
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private void render() {
        if (listBox == null) {
            return;
        }
        listBox.removeAllViews();
        if (loading) {
            listBox.addView(hint("正在读取页面…"));
            return;
        }
        if (pages.isEmpty()) {
            listBox.addView(hint(pkg.isEmpty() ? "没有拿到应用信息" : "这个应用没有可创建快捷方式的页面"));
            return;
        }
        java.util.Set<String> pinned = ShortcutStore.pinnedIds(this);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        int shown = 0;
        for (Page p : pages) {
            if (!q.isEmpty() && !matches(p, q)) {
                continue;
            }
            shown++;
            listBox.addView(pageRow(p, pinned));
            if (keyOf(p).equals(openKey)) {
                listBox.addView(actionBox(p, pinned));
            }
        }
        if (shown == 0) {
            listBox.addView(hint("没有匹配的页面"));
        }
    }

    /** 搜索命中：页面名、Activity 短名、完整组件名都算。 */
    private boolean matches(Page p, String q) {
        String title = p.label == null ? "" : p.label.toLowerCase(Locale.US);
        String cls = p.cls == null ? "" : p.cls.toLowerCase(Locale.US);
        return title.contains(q) || cls.contains(q) || shortCls(p.cls).toLowerCase(Locale.US).contains(q);
    }

    /** 当前特权通道叫法（Root / Shizuku / Dhizuku）；没有通道返回空串。 */
    private String privLabel() {
        if (!PrivShell.available()) {
            return "";
        }
        String l = PrivShell.label();
        return l == null ? "" : l.trim();
    }

    private TextView hint(String text) {
        TextView t = Ui.text(this, text, 12, Ui.TEXT_SECONDARY, false);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        return t;
    }

    /** 展开状态用「包名 + 类名」当键，列表重排也不会串行。 */
    private static String keyOf(Page p) {
        return p.pkg + "/" + p.cls + (p.user == 0 ? "" : "@" + p.user);
    }

    private View pageRow(final Page p, java.util.Set<String> pinned) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 9), 0, Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);
        row.setClickable(true);

        ImageView icon = new ImageView(this);
        if (p.icon != null) {
            icon.setImageDrawable(p.icon);
        }
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Ui.dp(this, 32), Ui.dp(this, 32));
        ilp.rightMargin = Ui.dp(this, 12);
        row.addView(icon, ilp);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        // 页面自己没单独起名时（loadLabel 直接回应用名），退回 Activity 短名：
        // 否则整个列表每行都叫「一言」，根本分不清是哪个页面
        String title = p.label;
        boolean sameAsApp = title == null || title.trim().isEmpty()
                || title.equalsIgnoreCase(appLabel);
        if (sameAsApp) {
            title = shortCls(p.cls);
        }
        TextView name = Ui.text(this, title, 14, Ui.TEXT_PRIMARY, false);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(name);
        row.addView(left, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ShortcutStore.Rec rec = ShortcutStore.find(this, p.pkg, p.cls, p.user);
        boolean onDesktop = rec != null && pinned.contains(rec.id);
        int tileSlot = TileStore.slotOf(this, p.pkg, p.cls);
        String tailText = "";
        if (onDesktop) {
            tailText = "已在桌面";
        }
        if (tileSlot > 0) {
            tailText = tailText.isEmpty() ? ("磁贴 " + tileSlot) : tailText + " · 磁贴" + tileSlot;
        }
        // 没添加过的行不写「已移除」：空着最干净，有添加才有状态
        boolean marked = onDesktop || tileSlot > 0;
        TextView tail = Ui.text(this, tailText, 12,
                marked ? Ui.BLUE : Ui.TEXT_SECONDARY, marked);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(this, 8);
        row.addView(tail, tlp);

        boolean open = keyOf(p).equals(openKey);
        TextView arrow = Ui.text(this, open ? "▾" : "▸", 12, Ui.TEXT_SECONDARY, false);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.leftMargin = Ui.dp(this, 6);
        row.addView(arrow, alp);

        // 点一行展开/收起它下面的动作，不再直接建快捷方式
        row.setOnClickListener(v -> {
            openKey = open ? "" : keyOf(p);
            render();
        });
        return row;
    }

    /** 展开在行下方的四个动作：加/减桌面图标、加/减磁贴。每次展开都重新读一遍状态。 */
    private View actionBox(final Page p, java.util.Set<String> pinned) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 44), 0, 0, Ui.dp(this, 4));

        ShortcutStore.Rec rec = ShortcutStore.find(this, p.pkg, p.cls, p.user);
        boolean onDesktop = rec != null && pinned.contains(rec.id);
        int tileSlot = TileStore.slotOf(this, p.pkg, p.cls);

        box.addView(actionRow("打开", true, false, () -> openPage(p)));
        box.addView(actionRow("添加到桌面", !onDesktop, false, () -> promptCreate(p, true)));
        box.addView(actionRow("添加到磁贴", tileSlot == 0, false, () -> promptCreate(p, false)));
        box.addView(actionRow("移除桌面方式", onDesktop, true, () -> removeDesktop(p)));
        box.addView(actionRow("移除磁贴", tileSlot > 0, true, () -> removeTile(p)));
        return box;
    }

    /**
     * 展开区的一行：只有动作名，不加状态小字（当前状态在主行右侧已经写着了）。
     *
     * @param enabled 不可用的动作压灰但仍显示，用户能看清现在哪几项可点
     * @param danger  移除类动作用红色
     */
    private View actionRow(String title, boolean enabled, boolean danger,
                           final Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 6), Ui.dp(this, 9), Ui.dp(this, 6), Ui.dp(this, 9));
        row.setBackgroundResource(R.drawable.bg_menu_item);

        int fg = !enabled ? Ui.TEXT_SECONDARY : (danger ? 0xFFD64545 : Ui.TEXT_PRIMARY);
        TextView label = Ui.text(this, title, 13, fg, false);
        row.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (enabled) {
            row.setClickable(true);
            row.setOnClickListener(v -> action.run());
        }
        return row;
    }

    /**
     * 打开：和桌面图标、磁贴走同一条中转，冻结/暂停中的包会先解冻再启动。
     * 直接 startActivity 的话，冻结的应用会被系统拦掉。
     */
    private void openPage(Page p) {
        if (!p.exported) {
            LaunchTarget.setRootForce(this, true);
        }
        String key = LaunchTarget.stableLaunchKey(this,
                LaunchTarget.Target.page(p.pkg, p.cls, "", p.user));
        if (key.isEmpty()) {
            JinToast.show(this, "目标已不存在");
            return;
        }
        startActivity(new Intent(this, QuickLaunchActivity.class)
                .setAction(ShortcutPin.ACTION_LAUNCH_PAGE)
                .putExtra(QuickLaunchActivity.EXTRA_KEY, key));
        finish();
    }

    /** 加磁贴：名字与图标都用弹窗里选的，绑到用户挑的槽位后再让系统把它摆进快捷设置。 */
    private void addTile(Page p, String name, String iconPath, int wantedSlot) {
        String tileName = name == null || name.isEmpty()
                ? LaunchTarget.displayName(this, p.pkg, p.cls) : name;
        String key = LaunchTarget.newLaunchKey(this, LaunchTarget.Target.page(p.pkg, p.cls, "", p.user));
        // 用户挑了第几格就绑第几格（那格上有别的东西就替换掉）；没挑（0）退回「第一个空位」
        int slot = wantedSlot > 0
                ? TileStore.bindForce(this, wantedSlot, key, tileName, p.pkg, p.cls, iconPath)
                : TileStore.alloc(this, key, tileName, p.pkg, p.cls, iconPath);
        if (slot == 0) {
            JinToast.show(this, "这个磁贴位置不可用，换一个试试");
            return;
        }
        PageTileService.refreshSlots(this);
        // 图标：用户上传的 > 槽位数字（磁贴默认就是一二三四五六，不拿应用图标顶）
        android.graphics.Bitmap bmp = PageTileService.boundBitmap(
                this, TileStore.slot(this, slot));
        PageTileService.requestAdd(this, slot, tileName, bmp);
        JinToast.show(this, "已绑定到磁贴 " + slot + "，确认后生效");
        render();
    }

    /**
     * 「添加到桌面 / 添加到磁贴」共用的一张卡片：名字 + 图标。
     * 图标默认用页面自己的，点「选择图片」可以从相册换一张；不选就用默认的。
     */
    private void promptCreate(final Page p, final boolean toDesktop) {
        final String defaultName = LaunchTarget.displayName(this, p.pkg, p.cls);
        // 与「添加凚自身快捷方式」同一口径：命名/换图弹窗盖住上一页，返回时原样显示；
        // 左侧按钮由「取消」改成「返回」。桌面与磁贴两条都走这里。
        setPanelHiddenForDialog(true);
        Runnable restore = () -> setPanelHiddenForDialog(false);
        if (toDesktop) {
            prompt.show("添加到桌面", defaultName, "", p.icon,
                    (name, iconPath) -> create(p, name, iconPath), "返回", restore);
            return;
        }
        // 磁贴预览给槽位数字：磁贴没上传图时显示的就是一/二/三…，预览和实际一致
        int slotNow = TileStore.slotOf(this, p.pkg, p.cls);
        if (slotNow <= 0) {
            slotNow = TileStore.firstFree(this);
        }
        android.graphics.drawable.Drawable tileIcon = slotNow > 0
                ? androidx.core.content.ContextCompat.getDrawable(this,
                PageTileService.slotIconRes(slotNow))
                : p.icon;
        prompt.showTile("添加到磁贴", defaultName, "", tileIcon, p.pkg, p.cls,
                TileStore.slotOf(this, p.pkg, p.cls),
                (name, iconPath, slot) -> addTile(p, name, iconPath, slot),
                "返回", restore);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        prompt.onActivityResult(requestCode, resultCode, data);
    }

    private void hideIme(View v) {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
    }

    /** 减磁贴：只解绑槽位，磁贴本身留给用户在快捷设置里删（系统不给应用删别人的磁贴）。 */
    private void removeTile(Page p) {
        int slot = TileStore.slotOf(this, p.pkg, p.cls);
        if (slot == 0) {
            return;
        }
        TileStore.free(this, slot);
        PageTileService.refreshSlots(this);
        JinToast.show(this, "已解绑磁贴 " + slot + "，可在快捷设置里删掉它");
        render();
    }

    /** 减桌面图标：置灰停用，记录留着 —— 之后点「添加到桌面」能原地复原。 */
    private void removeDesktop(Page p) {
        ShortcutStore.Rec rec = ShortcutStore.find(this, p.pkg, p.cls, p.user);
        if (rec == null) {
            return;
        }
        ShortcutPin.removePinned(this, rec.id);
        JinToast.show(this, "桌面图标已停用（会变灰），长按桌面图标可删除");
        listBox.postDelayed(this::render, 600);
    }

    /** 组件名只留最后一段，和列表里其它副标题的长度观感一致。 */
    private static String shortCls(String cls) {
        if (cls == null) {
            return "";
        }
        int dot = cls.lastIndexOf('.');
        return dot >= 0 ? cls.substring(dot + 1) : cls;
    }

    /** 真正创建：key 描述目标，shortcutId 按页面稳定生成，重复创建覆盖同一个图标。 */
    private void create(Page p, String name, String iconPath) {
        ShortcutStore.Rec old = ShortcutStore.find(this, p.pkg, p.cls, p.user);
        String key = old == null || old.key.isEmpty()
                ? LaunchTarget.newLaunchKey(this,
                LaunchTarget.Target.page(p.pkg, p.cls, "", p.user))
                : old.key;
        String id = shortcutId(p.pkg, p.cls, p.user);
        // 这个 ID 可能还留在系统里（在「快捷方式列表」停用过、或旧版本把记录删了但图标
        // 还灰在桌面上）：enableShortcuts 能原地复原，直接再发固定请求会撞上同一个 ID
        if (ShortcutPin.restorePinned(this, id)
                && ShortcutStore.pinnedIds(this).contains(id)) {
            ShortcutStore.add(this, new ShortcutStore.Rec(id, key, name,
                    p.pkg, p.cls, System.currentTimeMillis(), iconPath, p.user));
            JinToast.show(this, "已恢复到桌面");
            listBox.postDelayed(this::render, 600);
            return;
        }
        if (!p.exported) {
            // 未导出页面只能靠 am start，先把「Root 启动」打开，否则点开时会被判成没有权限
            LaunchTarget.setRootForce(this, true);
        }
        ShortcutPin.pinTarget(this, p.pkg, key, id, name, p.icon, iconPath);
        ShortcutStore.add(this, new ShortcutStore.Rec(id, key, name,
                p.pkg, p.cls, System.currentTimeMillis(), iconPath, p.user));
        JinToast.show(this, "已创建「" + name + "」的快捷方式");
        listBox.postDelayed(this::render, 1200);
    }

    /** 同一用户下的同一页面永远是同一个 ID（主用户沿用旧 ID，分身加 _u 后缀避免互相覆盖）。 */
    private static String shortcutId(String pkg, String cls, int userId) {
        String base = "pg_" + Integer.toHexString((pkg + "/" + cls).hashCode());
        return userId == 0 ? base : base + "_u" + userId;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从桌面回来（可能刚删掉图标）：重画一遍让「已在桌面 / 已移除」跟上
        if (listBox != null) {
            render();
        }
    }

    @SuppressWarnings("unused")
    private static String fmt(String s, Object... args) {
        return String.format(Locale.US, s, args);
    }
}
