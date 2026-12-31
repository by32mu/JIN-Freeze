package com.jin.freeze.ui;

import com.jin.freeze.core.sync.FreezeSync;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.Pinyin;
import com.jin.freeze.core.PrivRequest;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.SystemAppRisk;
import com.jin.freeze.core.UninstallManager;
import com.jin.freeze.core.lsp.SwipeFreeze;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.jin.freeze.core.auth.root.RootFreeze;

/**
 * 应用冻结：pm disable-user / pm enable 冻结与解冻。
 * 列表为纯图标网格（不显示应用名/包名）：点击打开应用，长按冻结/解冻；
 * 顶栏「批量」进入多选，底部按钮批量冻结或解冻。
 */
public class AppFreezeActivity extends BaseActivity {

    private static final String PREFS = "app_freeze";
    private static final String KEY_SKIP_CONFIRM = "skip_confirm";
    /** 系统应用提示是否已被「不再提醒」关掉。 */
    private static final String KEY_SYS_HINT_HIDDEN = "hide_sys_hint";
    /** 选择页「点击应用后右上角确定」提示是否已被「不再提醒」关掉。 */
    private static final String KEY_PICK_HINT_HIDDEN = "hide_pick_hint";
    /** 选择模式：作为「冻结列表」的选应用页，勾选后回传包名，不执行冻结操作。 */
    public static final String EXTRA_PICK = "pick_mode";
    public static final String EXTRA_PICKED = "picked";
    /** 选择页默认停在哪个分组：false=用户应用、true=系统应用，跟发起页当前分组一致。 */
    public static final String EXTRA_PICK_SYSTEM = "pick_system";
    /** 每行图标数。 */
    private static final int COLUMNS = 4;
    /** 显示方式：0 网格（默认）、1 一行一条；切换后记住，下次进入沿用。 */
    private static final String KEY_LIST_VIEW = "app_list_view";
    /** 上次完整列表快照：下次进入选择应用页先铺出来，再后台拉新列表/校准。 */
    private static final String KEY_APPS_CACHE = "picker_apps_cache_v1";

    private static final class App {
        String label;
        String pkg;
        int userId;
        /** 名称的拼音首字母（懒计算，供搜索用）。 */
        String py;
        Drawable icon;
        boolean system;
        boolean frozen;
        /** 走降级通道（pm suspend）冻结。 */
        boolean suspended;
        /** 系统隐藏位 / 隐藏账本（与冻结相互独立）。 */
        boolean hidden;
    }

    /** 可落盘的应用列表条目：只存文字和状态，图标仍走 AppIconCache。 */
    private static final class CachedApp {
        String pkg;
        String label;
        int userId;
        boolean system;
        boolean frozen;
        boolean suspended;
        boolean hidden;
    }

    private static final Object APPS_CACHE_LOCK = new Object();
    private static List<CachedApp> MEMORY_APPS_CACHE;

    /** 一个格子的视图引用：状态变化时原地更新，过滤/搜索时重建。 */
    private static final class Cell {
        LinearLayout root;
        ImageView icon;
        TextView name;
        /** 网格模式：名称行与左侧冻结雪花（整行居中，雪花贴着文字）。 */
        LinearLayout nameRow;
        ImageView snow;
        /** 选择应用页：应用信息下方独立一行的风险胶囊。 */
        TextView riskBadge;
    }

    // 进程内共用一个后台线程：不再每开一次页面就新建一个永不回收的线程
    private final ExecutorService IO = com.jin.freeze.JinApp.IO;
    /** 选择应用页后台校准专用：首屏不等它，避免堵住列表刷新/点击。 */
    private static final ExecutorService CALIBRATE = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-picker-calibrate");
        t.setDaemon(true);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private int loadGeneration;
    /** 系统应用风险离线表是否已在后台请求加载，避免重复提交。 */
    private boolean riskLoading;

    private final List<App> all = new ArrayList<>();
    private final Map<String, Cell> cells = new HashMap<>();
    private final Set<String> selected = new java.util.LinkedHashSet<>();
    /** 当前实际显示的列表（已按分组/状态/搜索过滤并排序）：图标只给这些应用解码。 */
    private final List<App> displayed = new ArrayList<>();
    /** 视图复用：同一应用、同一形态（列表/宫格）复用整块视图，搜索和切换筛选不再全量重建。 */
    private final Map<String, View> cellViews = new HashMap<>();
    private boolean cellViewsListMode;
    /** 正在后台解码图标的实例键，避免同一张图重复提交。 */
    private final Set<String> iconLoading = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** 搜索防抖：连续输入时只渲染最后一次，避免每个按键都重建整页。 */
    private final Runnable searchRenderTask = this::renderCurrentQuery;

    /** 按搜索框当前内容重绘（search 可能尚未初始化，统一在这里判空）。 */
    private void renderCurrentQuery() {
        render(search == null ? "" : search.getText().toString().trim());
    }

    private LinearLayout grid;
    /** 应用列表外层 ScrollView：滚动到底部附近时分批补后面的格子，避免一次量完全部。 */
    private ScrollView gridScroll;
    /** 当前已经建好并挂到 grid 上的 displayed 条目数（分批渲染进度）。 */
    private int renderedCount;
    private EditText search;
    private TextView filterAll;
    private TextView filterUser;
    private TextView filterSystem;
    private TextView stateAll;
    private TextView stateFrozen;
    private TextView stateUnfrozen;
    private TextView stateInList;
    private TextView stateNotInList;
    /** 冻结状态筛选：0=全部、1=已冻结、2=未冻结、3=已添加、4=未添加；只在本次页面内有效，重进回到全部。 */
    private int stateFilter;
    /** 冻结列表里的键（主用户纯包名，分身 pkg@uid）：选择页的「已添加 / 未添加」筛选用。 */
    private Set<String> listKeys = new HashSet<>();
    private TextView sysHint;
    private View sysHintRow;
    private TextView rootState;
    private View rootStateRow;
    private TextView rootStateDismiss;
    private ImageView viewModeBtn;
    /** 状态分段那一行（列表/宫格标识与它同一行、靠右端）。 */
    private FrameLayout viewModeRow;
    private TextView batchBtn;
    private TextView pickAllBtn;
    private View pickFinishBar;
    private TextView pickFinishBtn;
    private LinearLayout batchBar;
    /** 选择应用页顶部的已选图标条：按行铺满，可折行显示全部已选应用。 */
    private LinearLayout pickStrip;
    private View pickStripHost;
    private TextView freezeBtn;
    private TextView unfreezeBtn;

    /** 当前应用筛选：0=全部应用、1=用户应用、2=系统应用。 */
    private int filterMode = 1;
    private boolean root;
    private boolean loaded;
    private boolean loading;
    /** 上次加载时系统实际可见的包数：授权后这个数会变大，用来触发刷新提示。 */
    private int visibleCount;
    /** 只有可见包数不足、确实可能在等授权时才允许轮询。 */
    private boolean permissionWatchNeeded;
    /** 授权观察轮询是否已在跑。 */
    private boolean watchScheduled;
    private int watchTicks;
    /** 本次进入页面是否已经弹过刷新提示，避免反复弹。 */
    private boolean refreshPromptShown;
    private boolean batchMode;
    private boolean working;
    private boolean uninstallBusy;
    private String pendingUninstallPkg;
    private String pendingUninstallLabel;
    private boolean refreshing;
    private boolean pickMode;
    /** 自定义壁纸铺满整页底（含状态栏/导航栏后面），此时标题等文字跟随壁纸反色。 */
    private View wallpaperRootView;
    private boolean wallpaperBackdrop;

    /** 已冻结图标的灰度滤镜：整体变灰 + 降低不透明度，一眼区分。 */
    private static final android.graphics.ColorMatrixColorFilter GRAY;

    static {
        android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
        cm.setSaturation(0f);
        GRAY = new android.graphics.ColorMatrixColorFilter(cm);
    }

    @Override
    public void finish() {
        super.finish();
        // 与打开时一致：不做系统缩放转场，避免透明任务后面的桌面在返回时再闪一下
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_freeze);

        // 「同步全局」打开时，选择应用页也用同一套壁纸底，列表文字跟着壁纸明暗切换
        View pageContent = findViewById(android.R.id.content);
        if (pageContent instanceof ViewGroup && ((ViewGroup) pageContent).getChildCount() > 0) {
            pageContent = ((ViewGroup) pageContent).getChildAt(0);
        }
        wallpaperRootView = pageContent;
        if (Skin.flowing(this)) {
            // 流光皮肤：铺一层色光在窗口最底层，页面底板让出来，色光才能透出来
            installLiquidPageBg();
            if (pageContent != null) {
                pageContent.setBackground(null);
            }
        } else {
            android.graphics.drawable.Drawable wpBg = Ui.globalWallpaperBg(this);
            View contentRoot = findViewById(android.R.id.content);
            if (wpBg != null && pageContent != null && contentRoot != null) {
                // 壁纸铺在 content 整块窗口底（含状态栏、导航栏后面），页面根保持透明、
                // 只把系统栏留白加在根上，这样状态栏才是真沉浸而不是露一条白。
                wallpaperBackdrop = true;
                contentRoot.setBackground(wpBg);
                pageContent.setBackground(null);
            } else if (wpBg != null && pageContent != null) {
                wallpaperBackdrop = true;
                pageContent.setBackground(wpBg);
            }
            if (wallpaperBackdrop) {
                applyWallpaperPageTone();
                if (pageContent != null) {
                    final View tintRoot = pageContent;
                    tintRoot.post(() -> {
                        if (wallpaperBackdrop) {
                            Ui.tintPage(tintRoot);
                            applyWallpaperPageTone();
                        }
                    });
                }
            }
        }

        pickMode = getIntent().getBooleanExtra(EXTRA_PICK, false);
        ((TextView) findViewById(R.id.title)).setText(pickMode ? "选择应用" : "应用冻结");
        findViewById(R.id.back).setOnClickListener(v -> {
            if (!goBack()) {
                finish();
            }
        });
        grid = findViewById(R.id.grid);
        if (grid != null && grid.getParent() instanceof ScrollView) {
            gridScroll = (ScrollView) grid.getParent();
            gridScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) ->
                    maybeAppendGridChunk());
        }
        search = findViewById(R.id.search);
        // 光标只在键盘弹出时显示
        bindCursorToIme(search);
        filterAll = findViewById(R.id.filter_all);
        filterUser = findViewById(R.id.filter_user);
        filterSystem = findViewById(R.id.filter_system);
        stateAll = findViewById(R.id.state_all);
        stateFrozen = findViewById(R.id.state_frozen);
        stateUnfrozen = findViewById(R.id.state_unfrozen);
        stateInList = findViewById(R.id.state_in_list);
        stateNotInList = findViewById(R.id.state_not_in_list);
        sysHint = findViewById(R.id.sys_hint);
        sysHintRow = findViewById(R.id.sys_hint_row);
        View sysHintDismiss = findViewById(R.id.sys_hint_dismiss);
        if (sysHintDismiss != null) {
            sysHintDismiss.setOnClickListener(v -> {
                prefs().edit().putBoolean(KEY_SYS_HINT_HIDDEN, true).apply();
                applySysHintVisibility();
            });
        }
        rootState = findViewById(R.id.root_state);
        rootStateRow = findViewById(R.id.root_state_row);
        rootStateDismiss = findViewById(R.id.root_state_dismiss);
        if (rootStateDismiss != null) {
            rootStateDismiss.setOnClickListener(v -> {
                prefs().edit().putBoolean(KEY_PICK_HINT_HIDDEN, true).apply();
                applyPickHintVisibility();
            });
        }
        batchBtn = findViewById(R.id.batch);
        batchBar = findViewById(R.id.batch_bar);
        pickStrip = findViewById(R.id.pick_strip);
        pickStripHost = findViewById(R.id.pick_strip_host);
        if (pickStrip != null) {
            pickStrip.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if ((r - l) != (or - ol) && pickMode) {
                    pickStrip.post(this::refreshPickStrip);
                }
            });
        }
        freezeBtn = findViewById(R.id.btn_freeze);
        unfreezeBtn = findViewById(R.id.btn_unfreeze);

        filterAll.setOnClickListener(v -> switchFilter(0));
        filterUser.setOnClickListener(v -> switchFilter(1));
        filterSystem.setOnClickListener(v -> switchFilter(2));
        // 选择应用页默认进入「全部应用」（不再是用户应用/系统应用二分）
        switchFilter(pickMode ? 0 : 1);
        stateAll.setOnClickListener(v -> switchStateFilter(0));
        stateFrozen.setOnClickListener(v -> switchStateFilter(1));
        stateUnfrozen.setOnClickListener(v -> switchStateFilter(2));
        stateInList.setOnClickListener(v -> switchStateFilter(3));
        stateNotInList.setOnClickListener(v -> switchStateFilter(4));
        // 「已添加 / 未添加」只在选择应用（加名单）时才有意义
        if (!pickMode) {
            stateInList.setVisibility(View.GONE);
            stateNotInList.setVisibility(View.GONE);
        }
        loadFreezeListKeys();
        applyStateFilterStyle();

        viewModeRow = findViewById(R.id.view_mode_row);
        viewModeBtn = findViewById(R.id.view_mode);
        // 状态分段那一行始终显示；列表/宫格标识等名单和图标读完再出现（由 render 控制），
        // 勾选应用后也不收起
        viewModeBtn.setVisibility(View.GONE);
        // 列表/宫格切换用标识代替文字：当前是列表就显示宫格标识（点了切宫格），反之亦然
        applyViewModeIcon();
        viewModeBtn.setOnClickListener(v -> {
            prefs().edit().putBoolean(KEY_LIST_VIEW, !listView()).apply();
            applyViewModeIcon();
            render(search.getText().toString().trim());
        });

        // 选择应用页：右上角只保留一个会变的文字按钮（全选 / 反选 / 取消全选），
        // 确认放到页面底部右侧的「完成（已选 N）」，避免全选后想取消却点到确认
        pickAllBtn = findViewById(R.id.pick_all);
        if (pickAllBtn != null) {
            pickAllBtn.setOnClickListener(v -> togglePickAllDisplayed());
        }
        pickFinishBar = findViewById(R.id.pick_finish_bar);
        pickFinishBtn = findViewById(R.id.pick_finish);
        if (pickFinishBtn != null) {
            pickFinishBtn.setOnClickListener(v -> finishWithPicked());
            android.graphics.drawable.GradientDrawable capsule =
                    new android.graphics.drawable.GradientDrawable();
            capsule.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            capsule.setCornerRadius(Ui.dp(this, 22));
            boolean goat = Skin.get(this) == Skin.GOAT;
            capsule.setColor(goat ? GoatBg.accent(Skin.night(this))
                    : Ui.color(this, R.color.blue));
            pickFinishBtn.setBackground(capsule);
            pickFinishBtn.setTextColor(goat
                    ? (Skin.night(this) ? 0xFF2E1E18 : 0xFFFFF8EE) : 0xFFFFFFFF);
        }
        if (pickMode) {
            View pickActions = findViewById(R.id.pick_actions);
            if (pickActions != null) {
                pickActions.setPadding(0, 0, Ui.dp(this, 14), 0);
            }
        }

        batchBtn.setText("批量");
        batchBtn.setVisibility(pickMode ? View.GONE : View.VISIBLE);
        batchBar.setVisibility(View.GONE);
        batchBtn.setOnClickListener(v -> setBatchMode(!batchMode));
        applyPickSurfaces();
        if (pickMode) {
            updateBatchBar();
        }
        freezeBtn.setOnClickListener(v -> {
            if (selected.isEmpty() || working) {
                return;
            }
            runBatch(true);
        });
        unfreezeBtn.setOnClickListener(v -> {
            if (selected.isEmpty() || working) {
                return;
            }
            runBatch(false);
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                // 连续输入时合并成最后一次渲染，减少滚动容器整页重建的次数
                main.removeCallbacks(searchRenderTask);
                main.postDelayed(searchRenderTask, 80);
                // 过滤后状态仍以系统真值重新读一次（防抖，避免每敲一个字都跑 su）
                main.removeCallbacks(refreshTask);
                main.postDelayed(refreshTask, 400);
            }
        });

        loadApps();
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private boolean listView() {
        return prefs().getBoolean(KEY_LIST_VIEW, false);
    }

    /** 列表/宫格切换按钮：显示的是「点一下会切到的那种视图」的标识。 */
    private void applyViewModeIcon() {
        if (viewModeBtn == null) {
            return;
        }
        boolean list = listView();
        viewModeBtn.setImageResource(list ? R.drawable.ic_qp_grid_compact : R.drawable.ic_view_list);
        // 矢量图里写死的是黑色，深色模式下会看不见：这里按主题/壁纸前景色上 tint
        viewModeBtn.setImageTintList(
                android.content.res.ColorStateList.valueOf(Ui.wpPrimary(this)));
        viewModeBtn.setContentDescription(list ? "切换到宫格" : "切换到列表");
        alignViewModeBtn(list);
    }

    /**
     * 列表/宫格标识的右缘对齐列表模式应用卡片的右边缘（grid 右侧内边距 27dp）。
     * 按钮 32dp、内边距 8dp，图形有效区 16dp；再扣掉矢量图自带的右侧留白。
     */
    private void alignViewModeBtn(boolean list) {
        if (viewModeRow == null || viewModeBtn == null) {
            return;
        }
        // 当前显示的是「点一下会切过去的那种视图」的标识：列表模式显示宫格标识，反之显示列表标识
        // 新宫格是 2×2 圆环，右缘 x=20.25（原方块是 22.0）
        float inkRight = list ? 20.25f : 21.3f;
        int glyphInset = Math.round(Ui.dp(this, 16) * (24f - inkRight) / 24f);
        int pad = Ui.dp(this, 27) - Ui.dp(this, 14) - Ui.dp(this, 8) - glyphInset
                + Ui.dp(this, 8);   // 在右缘对齐的基础上整体内收（2dp + 再 6dp）
        viewModeRow.setPadding(0, 0, Math.max(0, pad), 0);
    }

    /** 选择应用页：横幅与搜索框跟随全屏页的透明度档位（freeze_list 偏好里同一套键）。 */
    private void applyPickSurfaces() {
        if (!pickMode) {
            return;
        }
        android.content.SharedPreferences fl =
                getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE);
        // 横幅：0 = 全透明，与全屏列表默认档一致
        int headerPct = Math.max(0, Math.min(100, fl.getInt("header_surface", 0)));
        View header = findViewById(R.id.pick_header);
        if (header != null && header.getBackground() != null) {
            header.getBackground().mutate().setAlpha(Math.round(255f * headerPct / 100f));
        }
        // 搜索框：填充与描边一起按「搜索框颜色」档位缩放，和全屏列表同一算法
        if (search != null) {
            int pct = Math.max(0, Math.min(100, fl.getInt("search_surface", 20)));
            int radius = Ui.dp(this, 16);
            int fill = scaleAlpha(getColor(R.color.accent_surface_bg), pct);

            GradientDrawable normal = new GradientDrawable();
            normal.setCornerRadius(radius);
            normal.setColor(fill);
            normal.setStroke(Ui.dp(this, 1),
                    scaleAlpha(getColor(R.color.accent_surface_stroke_soft), pct));

            GradientDrawable focused = new GradientDrawable();
            focused.setCornerRadius(radius);
            focused.setColor(fill);
            focused.setStroke(Ui.dp(this, 2),
                    scaleAlpha(getColor(R.color.accent_surface_stroke), pct));

            StateListDrawable sld = new StateListDrawable();
            sld.addState(new int[]{android.R.attr.state_focused}, focused);
            sld.addState(new int[0], normal);
            search.setBackground(sld);
        }
    }

    /** 按百分比缩放颜色自身的 alpha，保留色相。 */
    private static int scaleAlpha(int color, int pct) {
        int a = Math.round(android.graphics.Color.alpha(color) * pct / 100f);
        return android.graphics.Color.argb(a,
                android.graphics.Color.red(color),
                android.graphics.Color.green(color),
                android.graphics.Color.blue(color));
    }

    @Override
    public void onBackPressed() {
        if (!goBack()) {
            super.onBackPressed();
        }
    }

    /** 逐层返回：先退出搜索结果，再退出多选，最后才关闭页面。 */
    private boolean goBack() {
        if (search != null && search.getText().length() > 0) {
            search.setText("");
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
            }
            search.clearFocus();
            return true;
        }
        if (batchMode) {
            setBatchMode(false);
            return true;
        }
        // 选择应用：有勾选时先清空勾选，回到刚进入选择页的初始界面；再返回才退出页面
        if (pickMode && !selected.isEmpty()) {
            selected.clear();
            rebindAllCells();
            return true;
        }
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 设置页可能刚调过横幅/搜索框透明度，小窗/选择页回来时重新铺一遍
        applyPickSurfaces();
        checkPendingUninstall();
        if (loaded) {
            startPermissionWatch();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && loaded) {
            startPermissionWatch();
        } else if (!hasFocus) {
            stopPermissionWatch();
        }
        if (hasFocus && wallpaperBackdrop) {
            applyWallpaperPageTone();
            if (wallpaperRootView != null) {
                Ui.tintPage(wallpaperRootView);
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // 页面被覆盖或进入多窗口非活动状态后，不再周期性读取完整应用列表。
        stopPermissionWatch();
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopPermissionWatch();
        // 下次回到页面时允许再提示一次
        refreshPromptShown = false;
    }

    /**
     * 授权观察：前台聚焦时定期数一次系统可见包数，比加载时多就说明「获取应用列表」刚放行，
     * 这时弹一次刷新提示，由用户点「刷新」再重读，不自动刷新。
     * 授权弹窗不改变焦点时原地观察；改变焦点时回到页面后继续观察。
     */
    private void startPermissionWatch() {
        if (!permissionWatchNeeded || refreshPromptShown || watchScheduled
                || !hasWindowFocus()) {
            return;
        }
        watchScheduled = true;
        watchTicks = 0;
        main.postDelayed(permissionWatchTask, 400L);
    }

    private void stopPermissionWatch() {
        watchScheduled = false;
        main.removeCallbacks(permissionWatchTask);
    }

    private final Runnable permissionWatchTask = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()
                    || !permissionWatchNeeded || refreshPromptShown) {
                watchScheduled = false;
                return;
            }
            if (!loading && !refreshPromptShown) {
                checkPermissionGrowth();
            }
            watchTicks++;
            if (watchTicks < 60) {
                main.postDelayed(this, watchTicks <= 20 ? 500L : 1000L);
            } else {
                watchScheduled = false;
            }
        }
    };

    /** 后台数一下当前可见包；比加载时多就提示刷新。 */
    private void checkPermissionGrowth() {
        IO.execute(() -> {
            int now = queryInstalledPackages(getPackageManager()).size();
            main.post(() -> {
                if (isFinishing() || isDestroyed() || refreshPromptShown
                        || !hasWindowFocus()) {
                    return;
                }
                if (now > visibleCount) {
                    refreshPromptShown = true;
                    showRefreshPrompt();
                }
            });
        });
    }

    /** 授权后的刷新提示：点「刷新」才重新读取列表。 */
    private void showRefreshPrompt() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("刷新应用列表")
                .setMessage("已获得「获取应用列表」权限，点「刷新」重新读取应用列表。")
                .setPositiveButton("刷新", (d, w) -> loadApps())
                .setNegativeButton("稍后", null)
                .create();
        dialog.show();
        // 缩小并裁成圆角
        Ui.roundAlertDialog(dialog);
        // 标题 / 正文 / 按钮统一缩小一档，默认字号在这张窄卡里太挤
        int titleId = getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = titleId != 0 ? dialog.findViewById(titleId) : null;
        if (title == null) {
            title = dialog.findViewById(android.R.id.title);
        }
        if (title != null) {
            title.setTextSize(15);
        }
        TextView message = dialog.findViewById(android.R.id.message);
        if (message != null) {
            message.setTextSize(12.5f);
        }
        android.widget.Button okBtn = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
        android.widget.Button laterBtn = dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
        if (okBtn != null) {
            okBtn.setTextSize(13);
        }
        if (laterBtn != null) {
            laterBtn.setTextSize(13);
        }
        if (dialog.getWindow() != null) {
            int width = Math.min(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 96),
                    Ui.dp(this, 270));
            dialog.getWindow().setLayout(Math.max(width, Ui.dp(this, 220)),
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private static String instanceKey(String pkg, int userId) {
        return com.jin.freeze.core.AppKey.instanceKey(pkg, userId);
    }

    /** 白名单与冻结列表共用 freeze_list 里的 freeze_whitelist，白名单应用不会被冻结。 */
    private boolean isWhitelisted(String pkg, int userId) {
        if (!com.jin.freeze.core.Whitelist.enabled(this)) {
            return false;
        }
        Set<String> raw = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getStringSet("freeze_whitelist", null);
        if (raw == null || raw.isEmpty()) {
            return false;
        }
        return raw.contains(pkg) || raw.contains(instanceKey(pkg, userId));
    }

    /** 名单存储键：主用户用纯包名（兼容旧数据），分身才带「@用户」。 */
    private static String storageKey(String pkg, int userId) {
        return com.jin.freeze.core.AppKey.storageKey(pkg, userId);
    }

    /** 多用户实例的名称后缀：999 是双开，其余（如 10）是分身。括号用半角（2026-12-10 用户口径）。 */
    private static String cloneTag(int userId) {
        return com.jin.freeze.core.AppKey.cloneTag(userId);
    }

    /** 判断名单/顺序里的一条记录是否就是当前这个应用实例。 */
    private static boolean sameInstance(String stored, String pkg, int userId) {
        return packagePart(stored).equals(pkg) && parseUserId(stored) == userId;
    }

    /** 取用户号：同时兼容「pkg@10」与「pkg (10)」两种分身写法。 */
    private static int parseUserId(String key) {
        int at = key.lastIndexOf('@');
        if (at >= 0) {
            try {
                return Integer.parseInt(key.substring(at + 1).trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\(\\s*(\\d+)\\s*\\)\\s*$").matcher(key);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /**
     * 取纯包名：兼容本应用的「pkg@10」写法，以及系统/其他工具常见的
     * 「com.android.settings (10)」写法（用户号放在包名后的括号里）。
     */
    private static String packagePart(String key) {
        int at = key.lastIndexOf('@');
        if (at > 0) {
            return key.substring(0, at);
        }
        return key.replaceFirst("\\s*\\(\\s*\\d+\\s*\\)$", "").trim();
    }



    /** 指定用户下的系统应用包名：分身里只装着的系统组件也能归到「系统应用」分组。 */

    /** 一次取回多用户包信息的快照：把原来七八次 su 合并成两条 shell 命令。 */
    private static final class ShellSnapshot {
        boolean root;
        final List<Integer> users = new ArrayList<>();
        final Map<Integer, Set<String>> packages = new HashMap<>();
        final Map<Integer, Set<String>> disabled = new HashMap<>();
        final Map<Integer, Set<String>> system = new HashMap<>();
    }

    /**
     * 启动时只跑两条 su：
     * 1) id + pm list users；
     * 2) 对每个用户一次读出「全部包 / 停用包 / 系统包」。
     * 输出用 @@P:用户号 这类标记分节，回到 Java 再解析。
     */
    private ShellSnapshot loadShellSnapshot() {
        ShellSnapshot snap = new ShellSnapshot();
        PrivShell.Result head = PrivShell.exec("id; echo @@USERS; pm list users", 20);
        snap.root = head.out != null && head.out.contains("uid=0")
                || PrivShell.mode() != PrivShell.Mode.NONE;
        if (head.out != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("UserInfo\\{(\\d+):").matcher(head.out);
            while (m.find()) {
                try {
                    int id = Integer.parseInt(m.group(1));
                    if (!snap.users.contains(id)) {
                        snap.users.add(id);
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (!snap.users.contains(0)) {
            snap.users.add(0);
        }
        Collections.sort(snap.users);
        if (!snap.root) {
            snap.users.clear();
            snap.users.add(0);
            return snap;
        }
        StringBuilder cmd = new StringBuilder();
        for (int u : snap.users) {
            // -u 只对主用户(0)生效：MATCH_UNINSTALLED_PACKAGES 会让 --user N
            // 连「系统里存在、但没安装给该用户」的包也一并返回，非主用户会
            // 膨胀成主用户全集（实测双开 999：常规 20 → 加 -u 340），导致列表里
            // 每个应用都多出一条「（双开）」副本。分身/双开只要真实装在该用户下的包。
            cmd.append("echo \"@@P:").append(u).append("\"; pm list packages ")
                    .append(u == 0 ? "-u " : "").append("--user ").append(u).append("; ");
            cmd.append("echo \"@@D:").append(u).append("\"; pm list packages -d --user ").append(u).append("; ");
            cmd.append("echo \"@@S:").append(u).append("\"; pm list packages -s --user ").append(u).append("; ");
        }
        PrivShell.Result r = PrivShell.exec(cmd.toString(), 40);
        if (r.out == null) {
            return snap;
        }
        int user = -1;
        char kind = 0;
        for (String line : r.out.split("\\n")) {
            String t = line.trim();
            if (t.startsWith("@@")) {
                int colon = t.indexOf(':');
                if (colon > 2) {
                    kind = t.charAt(2);
                    try {
                        user = Integer.parseInt(t.substring(colon + 1).trim());
                    } catch (NumberFormatException e) {
                        user = -1;
                    }
                }
                continue;
            }
            if (user < 0 || kind == 0 || !t.startsWith("package:")) {
                continue;
            }
            String pkg = t.substring("package:".length()).trim()
                    .replaceFirst("\\s*\\(\\s*\\d+\\s*\\)$", "").trim();
            if (pkg.isEmpty()) {
                continue;
            }
            Map<Integer, Set<String>> target = kind == 'P' ? snap.packages
                    : kind == 'D' ? snap.disabled : snap.system;
            Set<String> set = target.get(user);
            if (set == null) {
                set = new HashSet<>();
                target.put(user, set);
            }
            set.add(pkg);
        }
        return snap;
    }

    /**
     * 取包口径与「雹」一致：带 MATCH_UNINSTALLED_PACKAGES，
     * 停用 / 隐藏 / 已卸载但保留数据的包都能列出来（LSPosed 模块常见这些状态）。
     * API 33+ 用 typed flags，低版本退回 int 重载。
     */
    private static final int QUERY_FLAGS = PackageManager.MATCH_UNINSTALLED_PACKAGES;

    private static List<PackageInfo> queryInstalledPackages(PackageManager pm) {
        if (Build.VERSION.SDK_INT >= 33) {
            return new ArrayList<>(pm.getInstalledPackages(
                    PackageManager.PackageInfoFlags.of(QUERY_FLAGS)));
        }
        return new ArrayList<>(pm.getInstalledPackages(QUERY_FLAGS));
    }

    private static List<ApplicationInfo> queryInstalledApplications(PackageManager pm) {
        if (Build.VERSION.SDK_INT >= 33) {
            return pm.getInstalledApplications(
                    PackageManager.ApplicationInfoFlags.of(QUERY_FLAGS));
        }
        return pm.getInstalledApplications(QUERY_FLAGS);
    }

    /** 单个包补详情；拿不到返回 null，由调用方按包名录出。 */
    private static PackageInfo queryPackageInfo(PackageManager pm, String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                return pm.getPackageInfo(pkg,
                        PackageManager.PackageInfoFlags.of(QUERY_FLAGS));
            }
            return pm.getPackageInfo(pkg, QUERY_FLAGS);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static final java.util.Comparator<App> APP_SORT = (x, y) -> {
        int cmp = String.CASE_INSENSITIVE_ORDER.compare(x.label, y.label);
        return cmp != 0 ? cmp : String.CASE_INSENSITIVE_ORDER.compare(x.pkg, y.pkg);
    };

    private void applyRootStateText(boolean hasPriv, boolean dhizuku) {
        if (rootState == null) {
            return;
        }
        // 说明文字统一左对齐
        rootState.setGravity(android.view.Gravity.START);
        rootState.setText(pickMode
                ? "点击应用可单/多选"
                : hasPriv
                ? "已通过 " + PrivShell.label() + " 执行：点击图标打开应用，长按冻结/解冻"
                : dhizuku
                ? "已通过 Dhizuku 执行（仅暂停）：点击图标打开应用，长按冻结/解冻"
                : "未获得 root、Shizuku 或 Dhizuku 权限：冻结/解冻不可用，请在半屏布局设置里授权");
        // 选择页：说明文字左缘与分组「全部」的「全」字对齐（胶囊左内边距约 11dp），
        // 只在这一页加缩进；主列表仍按 12dp 与其他内容齐左。
        if (rootStateRow != null) {
            int hintStart = pickMode ? 23 : 12;
            rootStateRow.setPaddingRelative(Ui.dp(this, hintStart),
                    rootStateRow.getPaddingTop(),
                    rootStateRow.getPaddingEnd(),
                    rootStateRow.getPaddingBottom());
        }
        applySysHintVisibility();
    }

    /** 首屏快速构建：只读一次 PackageManager，冻结状态先用 ApplicationInfo 标志位判断。 */
    private static List<CachedApp> snapshotAppsCache(List<App> apps) {
        List<CachedApp> out = new ArrayList<>(apps.size());
        for (App a : apps) {
            if (a == null || a.pkg == null) {
                continue;
            }
            CachedApp c = new CachedApp();
            c.pkg = a.pkg;
            c.label = a.label == null ? a.pkg : a.label;
            c.userId = a.userId;
            c.system = a.system;
            c.frozen = a.frozen;
            c.suspended = a.suspended;
            c.hidden = a.hidden;
            out.add(c);
        }
        return out;
    }

    private static String encodeAppsCache(List<CachedApp> apps) {
        try {
            JSONArray arr = new JSONArray();
            for (CachedApp c : apps) {
                JSONObject o = new JSONObject();
                o.put("p", c.pkg);
                o.put("l", c.label);
                o.put("u", c.userId);
                o.put("s", c.system);
                o.put("f", c.frozen);
                o.put("q", c.suspended);
                o.put("h", c.hidden);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("v", 1);
            root.put("a", arr);
            return root.toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static List<CachedApp> decodeAppsCache(String json) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(json);
            if (root.optInt("v", 0) != 1) {
                return null;
            }
            JSONArray arr = root.optJSONArray("a");
            if (arr == null) {
                return null;
            }
            List<CachedApp> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String pkg = o.optString("p", "");
                if (pkg.isEmpty()) {
                    continue;
                }
                CachedApp c = new CachedApp();
                c.pkg = pkg;
                c.label = o.optString("l", pkg);
                c.userId = o.optInt("u", 0);
                c.system = o.optBoolean("s", false);
                c.frozen = o.optBoolean("f", false);
                c.suspended = o.optBoolean("q", false);
                c.hidden = o.optBoolean("h", false);
                out.add(c);
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 仅内存缓存命中时直接铺旧列表（不读磁盘、不解码图标）。 */
    private List<App> loadCachedApps() {
        List<CachedApp> snap;
        synchronized (APPS_CACHE_LOCK) {
            snap = MEMORY_APPS_CACHE;
        }
        if (snap == null) {
            String json = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_APPS_CACHE, null);
            if (json == null) {
                return new ArrayList<>();
            }
            snap = decodeAppsCache(json);
            if (snap == null || snap.isEmpty()) {
                return new ArrayList<>();
            }
            synchronized (APPS_CACHE_LOCK) {
                if (MEMORY_APPS_CACHE == null) {
                    MEMORY_APPS_CACHE = snap;
                }
            }
        }
        List<App> out = new ArrayList<>(snap.size());
        for (CachedApp c : snap) {
            App a = new App();
            a.label = c.label == null ? c.pkg : c.label;
            a.pkg = c.pkg;
            a.userId = c.userId;
            a.system = c.system;
            a.frozen = c.frozen;
            a.suspended = c.suspended;
            a.hidden = c.hidden;
            try {
                a.icon = AppIconCache.peek(this, a.pkg);
            } catch (Throwable ignored) {
            }
            out.add(a);
        }
        return out;
    }

    /** 写缓存放到后台：编码和 SharedPreferences 落盘都不占首屏/主线程。 */
    private void storeCacheSnapshot(List<CachedApp> snap) {
        synchronized (APPS_CACHE_LOCK) {
            MEMORY_APPS_CACHE = snap;
        }
        String json = encodeAppsCache(snap);
        if (json != null) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_APPS_CACHE, json).apply();
        }
    }

    private void cacheAppsAsync(List<App> apps) {
        final List<CachedApp> snap = snapshotAppsCache(apps);
        IO.execute(() -> storeCacheSnapshot(snap));
    }

    /** 只给首屏可见范围同步查内存/磁盘图标缓存，文件不存在时 peekAny 会立刻返回 null。 */
    private void preloadVisibleIcons(List<App> apps, int max) {
        int n = 0;
        for (App a : apps) {
            if (n >= max) {
                break;
            }
            n++;
            if (a == null || a.icon != null) {
                continue;
            }
            try {
                a.icon = AppIconCache.peekAny(this, a.pkg);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 首屏快速构建：只读一次 PackageManager，冻结状态先用 ApplicationInfo 标志位判断。 */
    /** 选择应用底表：排除已为当前用户临时卸载的系统预装应用；隐藏应用仍保留。 */
    private boolean listableInPicker(ApplicationInfo ai) {
        if (ai == null) {
            return false;
        }
        if ((ai.flags & ApplicationInfo.FLAG_INSTALLED) != 0) {
            return true;
        }
        return Boolean.TRUE.equals(HideSupport.hiddenOne(this, ai.packageName, 0));
    }

    private List<App> buildPmApps(List<ApplicationInfo> installed, PackageManager pm) {
        List<App> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ApplicationInfo ai : installed) {
            if (ai == null || ai.packageName == null || !seen.add(ai.packageName)) {
                continue;
            }
            if (!listableInPicker(ai)) {
                continue;
            }
            App a = new App();
            a.label = pm.getApplicationLabel(ai).toString();
            a.pkg = ai.packageName;
            a.userId = 0;
            a.system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                    | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            a.suspended = (ai.flags & ApplicationInfo.FLAG_SUSPENDED) != 0;
            a.frozen = !ai.enabled || a.suspended;
            try {
                a.icon = AppIconCache.peek(this, a.pkg);
            } catch (Exception ignored) {
            }
            apps.add(a);
        }
        return apps;
    }

    private void loadApps() {
        if (loading) {
            return;
        }
        // 先铺上次的列表：同一进程直接用内存快照，冷进程才解析一次磁盘快照；
        // 不再先给「正在读取应用列表…」，也不用等 PackageManager 扫描。
        if (!loaded && all.isEmpty()) {
            List<App> cached = loadCachedApps();
            if (!cached.isEmpty()) {
                all.addAll(cached);
                loaded = true;
                visibleCount = all.size();
                // 首屏可见的几十个图标同步从磁盘缓存取出来，避免先闪一排灰色默认图标
                preloadVisibleIcons(all, 32);
            }
        }
        loading = true;
        final int gen = ++loadGeneration;
        // 有旧列表就立即显示，只有首次没有缓存才回到加载态
        render(search.getText().toString().trim());
        IO.execute(() -> {
            final PackageManager pm = getPackageManager();
            // 首屏只走一次轻量 PackageManager（Hail 同款）：不跑 su、不跑 dumpsys，
            // 冻结状态先用 ApplicationInfo 的标志位判断，后台再校准系统真值。
            final PrivShell.Mode pmCached = PrivShell.peek();
            final boolean hasPriv = pmCached == PrivShell.Mode.ROOT
                    || pmCached == PrivShell.Mode.SHIZUKU;
            final boolean dhizuku = DhizukuGate.only(this);
            final List<ApplicationInfo> installed = new ArrayList<>();
            try {
                List<ApplicationInfo> got = queryInstalledApplications(pm);
                if (got != null) {
                    installed.addAll(got);
                }
            } catch (Throwable ignored) {
            }
            final int visibleNow = installed.size();
            final List<App> apps = buildPmApps(installed, pm);
            Collections.sort(apps, APP_SORT);

            main.post(() -> {
                if (gen != loadGeneration) {
                    return;
                }
                loading = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                root = hasPriv || dhizuku;
                applyRootStateText(hasPriv, dhizuku);
                applyPickHintVisibility();
                // 旧列表先出时，冻结状态以旧快照为准：快速扫描里的 ApplicationInfo 标志位
// 只是首次无缓存时的猜测，不能拿来覆盖已经校准过的彩色/灰度状态；
// 真正的冻结真值交给后面的后台特权校准来改。
                Map<String, App> oldByKey = new HashMap<>();
                for (App cur : all) {
                    oldByKey.put(instanceKey(cur.pkg, cur.userId), cur);
                }
                Map<String, App> fresh = new HashMap<>();
                List<App> merged = new ArrayList<>(apps.size());
                for (App a : apps) {
                    String k = instanceKey(a.pkg, a.userId);
                    App old = oldByKey.get(k);
                    if (old != null) {
                        a.frozen = old.frozen;
                        a.suspended = old.suspended;
                        a.hidden = old.hidden;
                    }
                    fresh.put(k, a);
                    merged.add(a);
                }
                // 旧缓存里可能有双开/分身的条目：这次快速扫描只覆盖主用户，
                // 先把旧分身保留住，等后台特权校准再纠正，避免旧列表里的分身先消失再回来。
                for (App cur : all) {
                    if (cur.userId != 0) {
                        String k = instanceKey(cur.pkg, cur.userId);
                        if (!fresh.containsKey(k)) {
                            fresh.put(k, cur);
                            merged.add(cur);
                        }
                    }
                }
                Collections.sort(merged, APP_SORT);
                Set<String> curKeys = new HashSet<>();
                for (App cur : all) {
                    curKeys.add(instanceKey(cur.pkg, cur.userId));
                }
                boolean sameKeys = loaded && !all.isEmpty() && curKeys.equals(fresh.keySet());
                if (sameKeys) {
                    // 旧列表与本次扫描是同一批应用：只更新名称/系统归属，不整页重建，
                    // 保留当前滚动位置、勾选和冻结颜色，真值等后台校准回来再改。
                    boolean reFilter = false;
                    boolean labelChanged = false;
                    for (App cur : all) {
                        App nw = fresh.get(instanceKey(cur.pkg, cur.userId));
                        if (nw == null || nw == cur) {
                            continue;
                        }
                        boolean systemChanged = cur.system != nw.system;
                        boolean nameChanged = !cur.label.equals(nw.label);
                        if (!systemChanged && !nameChanged) {
                            continue;
                        }
                        cur.system = nw.system;
                        cur.label = nw.label;
                        if (systemChanged && filterMode != 0) {
                            reFilter = true;
                        }
                        if (nameChanged) {
                            labelChanged = true;
                            if (stateFilter != 0 || !search.getText().toString().trim().isEmpty()) {
                                reFilter = true;
                            }
                        }
                        Cell cell = cells.get(instanceKey(cur.pkg, cur.userId));
                        if (cell != null) {
                            bindCell(cur, cell);
                        }
                    }
                    if (labelChanged || reFilter) {
                        render(search.getText().toString().trim());
                    }
                } else {
                    all.clear();
                    all.addAll(merged);
                    rememberClonePackages();
                    loaded = true;
                    render(search.getText().toString().trim());
                }
                // 把这次成功读到的列表写回快照：下次进入先显示这一份
                cacheAppsAsync(all);
                // 记下本次可见包数，后续轮询一旦发现变多就提示刷新
                visibleCount = visibleNow;
                boolean permissionMissing = !hasPriv && !dhizuku && visibleNow <= 1;
                permissionWatchNeeded = permissionMissing;
                if (permissionMissing) {
                    startPermissionWatch();
                } else {
                    stopPermissionWatch();
                }
                // 首屏已落地，再让特权通道做原来的准确校准（隐藏包/双开/暂停真值）
                if (gen == loadGeneration) {
                    calibrateInBackground(gen, installed);
                }
            });
        });
    }

    /**
     * 后台校准：保留原来的特权快照 + 暂停真值查询，只把结果回填到已经显示出来的列表里。
     * 同包集合时只改字段/局部重绑，不重建页面、不丢勾选、不跳滚动位置。
     */
    private void calibrateInBackground(final int gen, final List<ApplicationInfo> installed) {
        CALIBRATE.execute(() -> {
            if (gen != loadGeneration || isFinishing() || isDestroyed()) {
                return;
            }
            final ShellSnapshot snap = loadShellSnapshot();
            final boolean dhizuku = DhizukuGate.only(this);
            if (!snap.root && !dhizuku) {
                return;
            }
            final boolean hasPriv = snap.root;
            Set<String> disabled = hasPriv ? snap.disabled.get(0) : null;
            if (disabled == null) {
                disabled = new HashSet<>();
            }
            final Set<String> suspended = SuspendSupport.suspendedAmong(SuspendSupport.cached(this));
            if (!suspended.isEmpty()) {
                // 只在实际读到暂停项时回写缓存：一次读失败不把已暂停的清空
                SuspendSupport.replace(this, suspended);
            }
            final PackageManager pm = getPackageManager();
            final List<App> calibrated = new ArrayList<>();
            final Set<String> seen0 = new HashSet<>();
            final Set<String> sys0 = snap.system.get(0);
            for (ApplicationInfo ai : installed) {
                if (ai == null || ai.packageName == null || !seen0.add(ai.packageName)) {
                    continue;
                }
                if (!listableInPicker(ai)) {
                    continue;
                }
                App a = new App();
                a.label = pm.getApplicationLabel(ai).toString();
                a.pkg = ai.packageName;
                a.userId = 0;
                a.system = ai != null
                        ? (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                        | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                        : sys0 != null && sys0.contains(a.pkg);
                a.suspended = suspended.contains(a.pkg);
                a.frozen = disabled.contains(a.pkg) || a.suspended;
                try {
                    a.icon = AppIconCache.peek(this, a.pkg);
                } catch (Exception ignored) {
                }
                calibrated.add(a);
            }
            if (hasPriv) {
                Set<String> shellPkgs0 = snap.packages.get(0);
                if (shellPkgs0 != null) {
                    for (String pkg : shellPkgs0) {
                        if (pkg == null || pkg.isEmpty() || !seen0.add(pkg)) {
                            continue;
                        }
                        PackageInfo pi = queryPackageInfo(pm, pkg);
                        ApplicationInfo ai = pi != null ? pi.applicationInfo : null;
                        if (ai != null && !listableInPicker(ai)) {
                            continue;
                        }
                        App a = new App();
                        a.pkg = pkg;
                        a.userId = 0;
                        a.label = ai != null ? pm.getApplicationLabel(ai).toString() : pkg;
                        a.system = ai != null
                                ? (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                                : sys0 != null && sys0.contains(pkg);
                        a.suspended = suspended.contains(pkg);
                        a.frozen = disabled.contains(pkg) || a.suspended;
                        try {
                            a.icon = AppIconCache.peek(this, pkg);
                        } catch (Exception ignored) {
                        }
                        calibrated.add(a);
                    }
                }
            }
            for (int userId : snap.users) {
                if (userId == 0) {
                    continue;
                }
                Set<String> packages = snap.packages.get(userId);
                if (packages == null) {
                    continue;
                }
                Set<String> disU = snap.disabled.get(userId);
                Set<String> sysU = snap.system.get(userId);
                for (String pkg : packages) {
                    if (pkg == null || pkg.isEmpty()) {
                        continue;
                    }
                    PackageInfo pi = queryPackageInfo(pm, pkg);
                    ApplicationInfo ai = pi != null ? pi.applicationInfo : null;
                    App a = new App();
                    a.pkg = pkg;
                    a.userId = userId;
                    if (ai != null) {
                        a.label = pm.getApplicationLabel(ai).toString() + cloneTag(userId);
                        a.system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM
                                | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                    } else {
                        // 只装在分身/工作空间里的应用：主用户的 PackageManager 查不到详情，
                        // 仍按包名录出来（名称暂用包名），保证能冻结/解冻。
                        a.label = pkg + cloneTag(userId);
                        a.system = sysU != null && sysU.contains(pkg);
                    }
                    a.frozen = disU != null && disU.contains(pkg);
                    calibrated.add(a);
                }
            }
            Collections.sort(calibrated, APP_SORT);
            // 校准后的隐藏包/双开/暂停真值才是最终列表，覆盖快速扫描那一版快照
            storeCacheSnapshot(snapshotAppsCache(calibrated));
            final Set<String> shellPkgs0Final = hasPriv && snap.packages.get(0) != null
                    ? snap.packages.get(0) : null;
            final boolean finalHasPriv = hasPriv;
            final boolean finalDhizuku = dhizuku;
            main.post(() -> {
                if (gen != loadGeneration || isFinishing() || isDestroyed()) {
                    return;
                }
                // 校准时才知道真实通道/权限（首屏没有阻塞探测 root）
                root = finalHasPriv || finalDhizuku;
                applyRootStateText(finalHasPriv, finalDhizuku);
                if (finalHasPriv && shellPkgs0Final != null && !shellPkgs0Final.isEmpty()
                        && visibleCount < shellPkgs0Final.size() - 3) {
                    permissionWatchNeeded = true;
                    startPermissionWatch();
                }
                Map<String, App> fresh = new HashMap<>();
                for (App a : calibrated) {
                    fresh.put(instanceKey(a.pkg, a.userId), a);
                }
                Set<String> curKeys = new HashSet<>();
                for (App a : all) {
                    curKeys.add(instanceKey(a.pkg, a.userId));
                }
                Set<String> newKeys = new HashSet<>(fresh.keySet());
                String q = search.getText().toString().trim();
                if (curKeys.equals(newKeys)) {
                    boolean reFilter = false;
                    for (App cur : all) {
                        App cal = fresh.get(instanceKey(cur.pkg, cur.userId));
                        if (cal == null) {
                            continue;
                        }
                        boolean stateChanged = cur.frozen != cal.frozen || cur.suspended != cal.suspended;
                        boolean systemChanged = cur.system != cal.system;
                        boolean labelChanged = !cur.label.equals(cal.label);
                        if (!stateChanged && !systemChanged && !labelChanged) {
                            continue;
                        }
                        cur.frozen = cal.frozen;
                        cur.suspended = cal.suspended;
                        cur.system = cal.system;
                        cur.label = cal.label;
                        if (stateChanged && (stateFilter == 1 || stateFilter == 2)) {
                            reFilter = true;
                        }
                        if (systemChanged && filterMode != 0) {
                            reFilter = true;
                        }
                        if (labelChanged && !q.isEmpty()) {
                            reFilter = true;
                        }
                        Cell cell = cells.get(instanceKey(cur.pkg, cur.userId));
                        if (cell != null) {
                            bindCell(cur, cell);
                        }
                    }
                    if (reFilter) {
                        render(q);
                    }
                } else {
                    all.clear();
                    all.addAll(calibrated);
                    rememberClonePackages();
                    loaded = true;
                    render(q);
                }
            });
        });
    }

    private final Runnable refreshTask = this::refreshFrozen;

    /**
     * 列表先出、图标后补：只给当前显示的这些应用并发解码图标，按显示顺序排队，
     * 首屏可见的格子先拿到图；已解码完的图标回填到对应格子，不整页重建。
     */
    private void fillIconsAsync(int from, int to) {
        final List<App> snapshot = new ArrayList<>(displayed);
        final int start = Math.max(0, from);
        final int end = Math.min(snapshot.size(), to);
        for (int idx = start; idx < end; idx++) {
            final App a = snapshot.get(idx);
            if (a.icon != null) {
                continue;
            }
            final String key = instanceKey(a.pkg, a.userId);
            if (!iconLoading.add(key)) {
                continue;
            }
            AppIconCache.EXEC.execute(() -> {
                android.graphics.drawable.Drawable icon = null;
                try {
                    // 先查内存/磁盘图标缓存；命中就不同再走 PackageManager，
                    // 旧列表首帧补图时省掉几百次 getPackageInfo。
                    icon = AppIconCache.peekAny(AppFreezeActivity.this, a.pkg);
                    if (icon == null) {
                        PackageInfo pi = getPackageManager().getPackageInfo(
                                a.pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                        if (pi != null && pi.applicationInfo != null) {
                            icon = AppIconCache.load(AppFreezeActivity.this, a.pkg, pi.applicationInfo);
                        }
                    }
                } catch (Exception ignored) {
                }
                final android.graphics.drawable.Drawable loaded = icon;
                main.post(() -> {
                    iconLoading.remove(key);
                    if (isFinishing() || isDestroyed() || loaded == null) {
                        return;
                    }
                    a.icon = loaded;
                    Cell cell = cells.get(key);
                    if (cell != null) {
                        cell.icon.setImageDrawable(loaded);
                    }
                });
            });
        }
    }

    /**
     * 应用卡片底：黑白 / 经典沿用原来的纯白（深色 #1C1F24）卡片，这两款页面本身
     * 就是浅灰白，白卡片不突兀；流光 / 柔光组 / 默认整页是彩色渐变，一块块纯白卡片
     * 会像贴纸一样突兀，这里换成与页面同色的玻璃卡片（页面同色渐变 + 1dp 细描边），
     * 只靠描边勾轮廓——和设置页、快面板、首次引导卡片是同一套语言。
     */
    private Drawable appCardBg(boolean selected) {
        // 自定义壁纸时即使是黑白/经典皮肤，也不能再铺不透明白卡片（会变成一块块白底），
        // 统一改用半透明玻璃卡片，让壁纸透出来。
        if (plainPickerCard() && !wallpaperBackdrop) {
            return getDrawable(selected ? R.drawable.bg_card_selected : R.drawable.bg_card);
        }
        return glassCardBg(selected, Ui.dp(this, 16));
    }

    /** 自定义壁纸整页底：状态栏/导航栏按壁纸明暗反色，标题等文字由 {@link Ui#tintPage} 处理。 */
    private void applyWallpaperPageTone() {
        if (!wallpaperBackdrop) {
            return;
        }
        android.graphics.Bitmap bmp = WallpaperSource.globalBitmap(this);
        if (bmp == null) {
            return;
        }
        boolean light = !Ui.wallpaperDark(bmp, WallpaperSource.globalBrightness(this));
        android.view.Window w = getWindow();
        if (w == null) {
            return;
        }
        android.view.View dv = w.getDecorView();
        if (dv == null) {
            return;
        }
        androidx.core.view.WindowInsetsControllerCompat controller =
                androidx.core.view.WindowCompat.getInsetsController(w, dv);
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);
        int vis = dv.getSystemUiVisibility();
        int lightFlags = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        dv.setSystemUiVisibility(light ? (vis | lightFlags) : (vis & ~lightFlags));
        try {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            if (w.getStatusBarColor() != android.graphics.Color.TRANSPARENT) {
                w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
            }
            if (w.getNavigationBarColor() != android.graphics.Color.TRANSPARENT) {
                w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected View statusBarInsetTarget() {
        return wallpaperBackdrop && wallpaperRootView != null
                ? wallpaperRootView : super.statusBarInsetTarget();
    }

    @Override
    protected boolean isBarIconAppearanceForced() {
        return wallpaperBackdrop || super.isBarIconAppearanceForced();
    }

    /**
     * 顶部筛选胶囊：同一套玻璃底，只是圆角更大、选中态偏蓝。
     * 实现挪到 {@link PillStyle}（自身快捷方式的动作胶囊也取这一份，两边不会再走散）。
     */
    private Drawable filterPillBg(boolean selected) {
        // 选中态加深一档：淡蓝压在渐变页上和白胶囊分不出来（与自身快捷方式页同一档）
        return PillStyle.bgStrong(this, selected);
    }

    /** 只有「黑白」「经典」保留纯白卡片；其余皮肤的选择应用页都走玻璃/同色卡片。 */
    private boolean plainPickerCard() {
        return Skin.get(this) == Skin.DEFAULT || Skin.classic(this);
    }

    /** 玻璃家族底色：与胶囊同一份实现（{@link PillStyle#glassBg}），半径按用途给。 */
    private Drawable glassCardBg(boolean selected, float radiusPx) {
        return PillStyle.glassBg(this, selected, Math.round(radiusPx));
    }

    private void switchFilter(int mode) {
        filterMode = mode;
        TextView[] views = {filterAll, filterUser, filterSystem};
        for (int i = 0; i < views.length; i++) {
            if (views[i] == null) {
                continue;
            }
            boolean on = i == filterMode;
            views[i].setBackground(filterPillBg(on));
            views[i].setTextColor(pillTextColor(on));
        }
        applySysHintVisibility();
        // 只切换分组 + 重绘：冻结状态不会因为换分组而变，没必要再跑一次 pm 真值查询
        //（之前这里每次都 refreshFrozen → 一次 shell 查询 + 二次重绘，切分组明显卡顿）
        render(search.getText().toString().trim());
    }

    private void applySysHintVisibility() {
        if (sysHintRow == null) {
            return;
        }
        // 选择应用页与下方「点击应用可单/多选…」提示保持同一左缩进；主列表仍按 12dp。
        int hintStart = pickMode ? 23 : 12;
        sysHintRow.setPaddingRelative(Ui.dp(this, hintStart),
                sysHintRow.getPaddingTop(),
                sysHintRow.getPaddingEnd(),
                sysHintRow.getPaddingBottom());
        sysHintRow.setVisibility(filterMode == 2
                && !prefs().getBoolean(KEY_SYS_HINT_HIDDEN, false)
                ? View.VISIBLE : View.GONE);
    }

    /** 选择页的「点击应用后右上角确定」提示：可点「不再提醒」永久收起。 */
    private void applyPickHintVisibility() {
        if (rootStateRow == null) {
            return;
        }
        boolean hidden = prefs().getBoolean(KEY_PICK_HINT_HIDDEN, false);
        boolean picking = pickMode && !selected.isEmpty();
        rootStateRow.setVisibility(pickMode && (hidden || picking) ? View.GONE : View.VISIBLE);
        if (rootStateDismiss != null) {
            rootStateDismiss.setVisibility(pickMode && !picking ? View.VISIBLE : View.GONE);
        }
    }

    /** 冻结状态分段选择：只重排当前内存里的列表，不重新拉全量数据。 */
    private void switchStateFilter(int filter) {
        stateFilter = filter;
        applyStateFilterStyle();
        render(search.getText().toString().trim());
    }

    private void applyStateFilterStyle() {
        TextView[] views = {stateAll, stateFrozen, stateUnfrozen, stateInList, stateNotInList};
        for (int i = 0; i < views.length; i++) {
            boolean on = i == stateFilter;
            views[i].setBackground(filterPillBg(on));
            views[i].setTextColor(pillTextColor(on));
        }
    }

    /** 分组文字色：全部皮肤统一蓝/白口径（深灰与默认深色同款，用户指定）。 */
    private int pillTextColor(boolean selected) {
        return PillStyle.textColor(this, selected);
    }

    /** 冻结列表里的键：主用户是纯包名，分身是 pkg@uid（与冻结列表落盘格式一致）。 */
    private void loadFreezeListKeys() {
        Set<String> raw = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getStringSet("pkgs", new HashSet<>());
        listKeys = new HashSet<>(raw);
    }


    /** 名称、包名、多用户后缀命中；名称再按拼音首字母/连续全拼命中（如 wx / weixin → 微信）。 */
    private static boolean matchesQuery(App a, String q) {
        return com.jin.freeze.core.SearchMatch.matchesApp(a.label, a.pkg, a.userId, q);
    }

    /** 搜索、分组（用户/系统）与冻结状态三者取交集；状态一律从 App.frozen 读，不另记一份。 */
    private void render(String query) {
        if (grid == null) {
            return;
        }
        if (wallpaperBackdrop && wallpaperRootView != null) {
            final View tintRoot = wallpaperRootView;
            tintRoot.post(() -> {
                if (wallpaperBackdrop) {
                    Ui.tintPage(tintRoot);
                }
            });
        }
        // 列表卡与宫格卡都跟搜索框左右对齐：搜索框在 26dp / 27dp 处。
        // 列表行铺满容器；宫格每格自带 4dp 外边距，容器两侧各少 4dp，卡片边才落回同一条线。
        // 选择应用页把顶部间距收窄（提示语与图标的距离和设计稿一致），其余页面保持 10dp。
        boolean list = listView();
        // 列表模式补 4dp：宫格第一排卡片上沿 = 容器上内边距 + 行间距 + 格子外边距，
        // 列表卡片上沿只有容器上内边距 + 行间距，补上这 4dp 让第一个应用最上沿对齐。
        int topPad = (pickMode ? 4 : 10) + (list ? 4 : 0);
        grid.setPadding(Ui.dp(this, list ? 26 : 22), Ui.dp(this, topPad),
                Ui.dp(this, list ? 27 : 23), Ui.dp(this, 16));
        // 列表/宫格标识：右缘对齐列表模式应用卡片的右边缘（不随列表/宫格切换移动）
        alignViewModeBtn(list);
        // 名单与图标还没读完时先不显示切换标识，加载完成后再出现
        if (viewModeBtn != null) {
            viewModeBtn.setVisibility(pickMode && loaded ? View.VISIBLE : View.GONE);
        }
        // 形态切换时两种格子结构不同，缓存作废；同形态下复用上次建好的视图
        if (list != cellViewsListMode) {
            cellViews.clear();
            cellViewsListMode = list;
        } else {
            detachCachedViews();
        }
        if (pickMode) {
            ensureRiskLoaded();
        }
        grid.removeAllViews();
        displayed.clear();
        renderedCount = 0;
        if (!loaded || (loading && all.isEmpty())) {
            grid.addView(emptyText("正在读取应用列表…"));
            updateBatchBar();
            return;
        }
        String q = query.toLowerCase(Locale.ROOT);
        List<App> shown = new ArrayList<>();
        for (App a : all) {
            if (filterMode == 1 && a.system) {
                continue;
            }
            if (filterMode == 2 && !a.system) {
                continue;
            }
            // 冻结状态筛选与当前分组叠加：全部=当前分组下的全部，不跨分组合并
            if (stateFilter == 1 && !a.frozen) {
                continue;
            }
            if (stateFilter == 2 && a.frozen) {
                continue;
            }
            if (stateFilter == 3 && !inFreezeList(a)) {
                continue;
            }
            if (stateFilter == 4 && inFreezeList(a)) {
                continue;
            }
            if (!q.isEmpty() && !matchesQuery(a, q)) {
                continue;
            }
            shown.add(a);
        }
        if (shown.isEmpty()) {
            if (all.isEmpty()) {
                grid.addView(emptyText("没有读取到应用：请允许「获取应用列表」权限，返回后会自动刷新"));
            } else if (!q.isEmpty()) {
                grid.addView(emptyText("没有匹配的应用"));
            } else if (stateFilter == 1) {
                grid.addView(emptyText("当前分组下没有已冻结的应用"));
            } else if (stateFilter == 2) {
                grid.addView(emptyText("当前分组下没有未冻结的应用"));
            } else if (stateFilter == 3) {
                grid.addView(emptyText("当前分组下没有已添加的应用"));
            } else if (stateFilter == 4) {
                grid.addView(emptyText("当前分组下没有未添加的应用"));
            } else {
                grid.addView(emptyText(pickMode && filterMode == 1
                        ? "名单里的应用也会显示，长按可移除列表并解冻"
                        : "没有匹配的应用"));
            }
            updateBatchBar();
            return;
        }
        // 固定按名称排序：同名时再按包名定序，保证任何情况下顺序稳定、不随冻结状态跳动
        Collections.sort(shown, (x, y) -> {
            int cmp = String.CASE_INSENSITIVE_ORDER.compare(x.label, y.label);
            return cmp != 0 ? cmp : String.CASE_INSENSITIVE_ORDER.compare(x.pkg, y.pkg);
        });
        // 切换分组、切换状态筛选都保留已选应用：不再按当前可见范围收缩 selected，
        // 顶部已选图标条始终展示全部勾选项。
        displayed.addAll(shown);
        updateBatchBar();
        // 只先建首屏这一批：第一次只排 7 行（宫格）或 16 条（列表），
        // 后面的滚动到附近再补，避免一次把几百个格子全部 measure/layout。
        appendDisplayedChunk(list ? 16 : 28);
    }

    /** 仅在「选择应用」列表模式加载风险表；加载完成后只刷新现有行，不重建/跳滚动。 */
    private void ensureRiskLoaded() {
        if (!pickMode || SystemAppRisk.isLoaded() || riskLoading) {
            return;
        }
        riskLoading = true;
        IO.execute(() -> {
            SystemAppRisk.load(this);
            main.post(() -> {
                riskLoading = false;
                if (isFinishing() || isDestroyed() || !pickMode) {
                    return;
                }
                rebindRiskBadges();
            });
        });
    }

    private void rebindRiskBadges() {
        for (App a : all) {
            Cell cell = cells.get(instanceKey(a.pkg, a.userId));
            if (cell != null && cell.riskBadge != null) {
                bindCell(a, cell);
            }
        }
    }

    /** 把 displayed 中接下来的未渲染条目挂到 grid（宫格按整行补，最后一行补齐空位）。 */
    private void appendDisplayedChunk(int chunkSize) {
        if (grid == null || displayed.isEmpty() || renderedCount >= displayed.size()) {
            return;
        }
        boolean list = cellViewsListMode;
        int start = renderedCount;
        int end = Math.min(displayed.size(), start + Math.max(1, chunkSize));
        if (!list) {
            // 宫格始终从整行开头续，避免分批时把一行拆散
            end = Math.min(displayed.size(), start
                    + Math.max(COLUMNS, ((chunkSize + COLUMNS - 1) / COLUMNS) * COLUMNS));
        }
        final int iconEnd = Math.min(displayed.size(), end + (list ? 16 : 28));
        if (list) {
            for (int i = start; i < end; i++) {
                View r = cellViewFor(displayed.get(i));
                if (pickMode && i == 0 && r.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    ((LinearLayout.LayoutParams) r.getLayoutParams()).topMargin = 0;
                }
                grid.addView(r);
            }
        } else {
            LinearLayout row = null;
            for (int i = start; i < end; i++) {
                if (i % COLUMNS == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    // 选择应用页第一排不留额外间距：提示语到卡片上沿的距离按设计稿收紧
                    if (!(pickMode && i == 0)) {
                        rlp.topMargin = Ui.dp(this, 6);
                    }
                    row.setLayoutParams(rlp);
                    grid.addView(row);
                }
                row.addView(cellViewFor(displayed.get(i)));
            }
            // 最后一行补空位，保证每格宽度一致
            if (end == displayed.size() && row != null) {
                int left = COLUMNS - displayed.size() % COLUMNS;
                if (left < COLUMNS) {
                    for (int i = 0; i < left; i++) {
                        View gap = new View(this);
                        row.addView(gap, new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    }
                }
            }
        }
        renderedCount = end;
        // 当前这一批 + 预取下一批图标；更后面的等滚动到附近再补，避免一上来排几百个解码任务
        fillIconsAsync(start, iconEnd);
    }

    /** 滚动到接近底部时补下一批；每批只加几行，主线程不会长时间卡住。 */
    private void maybeAppendGridChunk() {
        if (grid == null || gridScroll == null || displayed.isEmpty()
                || renderedCount >= displayed.size()) {
            return;
        }
        int viewport = gridScroll.getHeight();
        int content = grid.getHeight();
        if (viewport <= 0 || content <= 0) {
            return;
        }
        if (gridScroll.getScrollY() + viewport >= content - Ui.dp(this, 320)) {
            appendDisplayedChunk(cellViewsListMode ? 16 : 28);
        }
    }

    /** 表单里的视图缓存：脱离旧父容器，稍后按新顺序重新挂上。 */
    private void detachCachedViews() {
        for (View v : cellViews.values()) {
            android.view.ViewParent p = v.getParent();
            if (p instanceof ViewGroup) {
                ((ViewGroup) p).removeView(v);
            }
        }
    }

    /** 名称显示：直接用应用名（普通模式的系统保护后缀已取消）。 */
    private String protectedLabel(App a) {
        return a.label;
    }

    /** 取某应用的格子视图：同形态下复用已建好的，避免搜索时整页重建。 */
    private View cellViewFor(App a) {
        String key = instanceKey(a.pkg, a.userId);
        View cached = cellViews.get(key);
        if (cached != null) {
            Cell cell = cells.get(key);
            if (cell != null) {
                // 刷新时 App 对象会重建，名称、选中态和点击回调都要按最新对象重绑
                cell.name.setText(protectedLabel(a));
                cell.root.setContentDescription(protectedLabel(a));
                bindCell(a, cell);
                bindActions(a, cell, cell.root);
            }
            return cached;
        }
        View built = cellViewsListMode ? buildRow(a) : buildCell(a);
        cellViews.put(key, built);
        return built;
    }

    private TextView emptyText(String s) {
        TextView t = Ui.text(this, s, 13, Ui.TEXT_SECONDARY, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 24), 0, Ui.dp(this, 24));
        return t;
    }

    private View buildCell(App a) {
        FrameLayout wrap = new FrameLayout(this);
        LinearLayout.LayoutParams wrapLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wrapLp.setMargins(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        wrap.setLayoutParams(wrapLp);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 10));
        box.setBackground(appCardBg(false));
        // 选择应用页点一下只留选中高亮，不再叠按压水波纹（避免看起来像一层阴影）
        if (!pickMode) {
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            box.setForeground(getDrawable(tv.resourceId));
        }
        box.setClickable(true);
        box.setLongClickable(true);

        ImageView icon = new ImageView(this);
        if (a.icon != null) {
            icon.setImageDrawable(a.icon);
        } else {
            // 取不到图标的应用（如只在分身里存在的系统组件）用系统默认应用图标，不冒充凚自己的图标
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        box.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        // 真裁切圆角（随尺寸自适应），不加白色卡片底
        int iconPx = Ui.dp(this, 46);
        android.graphics.drawable.GradientDrawable round =
                new android.graphics.drawable.GradientDrawable();
        round.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(Math.max(Ui.dp(this, 6), (int) (iconPx * 0.18f)));
        icon.setBackground(round);
        icon.setClipToOutline(true);

        // 图标下方一行应用名：居中、单行、超长省略；雪花与名称同一行居中，短名称时也贴着文字
        TextView name = Ui.text(this, protectedLabel(a), 11, Ui.TEXT_PRIMARY, false);
        name.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER);
        ImageView snow = new ImageView(this);
        snow.setImageResource(R.drawable.ic_sc_fab_freeze);
        snow.setVisibility(View.GONE);
        nameRow.addView(snow, new LinearLayout.LayoutParams(Ui.dp(this, 10), Ui.dp(this, 10)));
        nameRow.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams nameRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameRowLp.topMargin = Ui.dp(this, 6);
        nameRowLp.leftMargin = Ui.dp(this, 2);
        nameRowLp.rightMargin = Ui.dp(this, 2);
        box.addView(nameRow, nameRowLp);

        // 选择应用宫格：风险胶囊放在应用名下方独立一行，居中显示。
        TextView riskBadge = null;
        if (pickMode) {
            riskBadge = new TextView(this);
            riskBadge.setVisibility(View.GONE);
            riskBadge.setClickable(true);
            riskBadge.setFocusable(false);
            riskBadge.setGravity(Gravity.CENTER);
            bindRiskBadgeClick(riskBadge);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.topMargin = Ui.dp(this, 4);
            badgeLp.gravity = Gravity.CENTER_HORIZONTAL;
            box.addView(riskBadge, badgeLp);
        }

        wrap.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Cell cell = new Cell();
        cell.root = box;
        cell.icon = icon;
        cell.name = name;
        cell.nameRow = nameRow;
        cell.snow = snow;
        cell.riskBadge = riskBadge;
        cells.put(instanceKey(a.pkg, a.userId), cell);
        applyCellNameWidth(cell);
        cell.root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol)) {
                applyCellNameWidth(cell);
            }
        });
        bindCell(a, cell);

        box.setContentDescription(protectedLabel(a));
        bindActions(a, cell, box);
        return wrap;
    }

    /** 一行一条：左图标 + 右名称，点击/长按行为与网格格子完全一致。 */
    private View buildRow(App a) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 6);
        row.setLayoutParams(rlp);
        row.setBackground(appCardBg(false));
        // 选择应用页只保留选中高亮，不叠按压水波纹
        if (!pickMode) {
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
            row.setForeground(getDrawable(tv.resourceId));
        }
        row.setClickable(true);
        row.setLongClickable(true);

        ImageView icon = new ImageView(this);
        if (a.icon != null) {
            icon.setImageDrawable(a.icon);
        } else {
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        int iconPx = Ui.dp(this, 36);
        android.graphics.drawable.GradientDrawable round =
                new android.graphics.drawable.GradientDrawable();
        round.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(Math.max(Ui.dp(this, 5), (int) (iconPx * 0.18f)));
        icon.setBackground(round);
        icon.setClipToOutline(true);
        row.addView(icon, new LinearLayout.LayoutParams(iconPx, iconPx));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Ui.dp(this, 12);

        TextView name = Ui.text(this, protectedLabel(a), 14, Ui.TEXT_PRIMARY, false);
        name.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 添加应用（选择模式）的列表形态：名称下方补一行包名，便于区分同名或名称被截断的应用；
        // 分身把用户号拼在包名后面（与系统应用列表一致），应用名称本身不加后缀
        TextView riskBadge = null;
        if (pickMode) {
            String pkgText = a.userId == 0 ? a.pkg : a.pkg + " (" + a.userId + ")";
            TextView pkg = Ui.text(this, pkgText, 11, Ui.TEXT_SECONDARY, false);
            pkg.setSingleLine(true);
            pkg.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            LinearLayout.LayoutParams pkgLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pkgLp.topMargin = Ui.dp(this, 2);
            texts.addView(pkg, pkgLp);

            // 风险胶囊放在包名下方独立一行，不与应用名/包名同排。
            riskBadge = new TextView(this);
            riskBadge.setVisibility(View.GONE);
            riskBadge.setClickable(true);
            riskBadge.setFocusable(false);
            bindRiskBadgeClick(riskBadge);
            LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeLp.topMargin = Ui.dp(this, 5);
            texts.addView(riskBadge, badgeLp);
        }
        row.addView(texts, textsLp);

        Cell cell = new Cell();
        cell.root = row;
        cell.icon = icon;
        cell.name = name;
        cell.riskBadge = riskBadge;
        cells.put(instanceKey(a.pkg, a.userId), cell);
        bindCell(a, cell);

        row.setContentDescription(protectedLabel(a));
        bindActions(a, cell, row);
        return row;
    }

    /** 网格/列表共用的点击与长按行为。 */
    private void bindActions(App a, Cell cell, View target) {
        // View 自身的长按判定（CheckForLongPress）会补一次 LONG_PRESS 震动，
        // 只在监听里不调用是拦不住的，这里把整个控件的震动反馈关掉
        target.setHapticFeedbackEnabled(false);
        target.setOnClickListener(v -> {
            if (pickMode || batchMode) {
                // 选择页保持 v2.9 的交互：点一下选中，右上角「确定」再加入列表
                String key = instanceKey(a.pkg, a.userId);
                if (selected.contains(key)) {
                    selected.remove(key);
                    bindCell(a, cell);
                    updateBatchBar();
                    return;
                }
                if (pickMode && a.system) {
                    int risk = SystemAppRisk.isLoaded()
                            ? SystemAppRisk.levelOf(this, a.pkg) : SystemAppRisk.UNKNOWN;
                    if (SystemAppRisk.needsConfirm(risk)) {
                        confirmPickRiskApp(a, cell, risk);
                        return;
                    }
                }
                selected.add(key);
                bindCell(a, cell);
                updateBatchBar();
                return;
            }
            // 单击一律打开；已冻结的这一次点击内部先解冻再启动
            if (a.frozen) {
                unfreezeAndOpen(a);
            } else {
                launch(a);
            }
        });
        target.setOnLongClickListener(v -> {
            if (pickMode) {
                // 多选态长按已选中的图标：弹批量操作单；单个或未选中仍弹应用操作单
                String key = instanceKey(a.pkg, a.userId);
                if (selected.size() > 1 && selected.contains(key)) {
                    showPickBatchSheet();
                } else {
                    // 长按只弹操作单，不震动：这一处震动不在需求里，去掉
                    // 与半屏列表共用同一套操作单，不再单独维护一份「解冻确认」
                    showAppSheet(a);
                }
                return true;
            }
            if (batchMode) {
                return false;
            }
            toggle(a);
            return true;
        });
    }

    /** 选择「谨慎 / 危险 / 未知」系统应用前的二次确认：写明应用名与该标签含义。 */
    private void confirmPickRiskApp(App a, Cell cell, int risk) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        String message = a.label + "\n" + SystemAppRisk.confirmText(risk);
        showRiskConfirmDialog("确认选择「" + SystemAppRisk.label(risk) + "」应用", message, () -> {
            String key = instanceKey(a.pkg, a.userId);
            if (selected.contains(key)) {
                return;
            }
            selected.add(key);
            Cell c = cell != null ? cell : cells.get(key);
            if (c != null) {
                bindCell(a, c);
            }
            updateBatchBar();
        });
    }

    /** 点击风险胶囊：只展示该等级的作用说明，不触发应用选择。 */
    private void bindRiskBadgeClick(TextView badge) {
        badge.setOnClickListener(v -> {
            Object tag = badge.getTag();
            int level = tag instanceof Integer ? (Integer) tag : SystemAppRisk.UNKNOWN;
            showRiskInfoDialog(level);
        });
    }

    private void showRiskInfoDialog(int level) {
        showRiskCardDialog("「" + SystemAppRisk.label(level) + "」标识",
                SystemAppRisk.explainText(level), null, "知道了", null);
    }

    /** 风险确认弹窗：沿用分组设定弹窗的紧凑卡片、字号与宽度。 */
    private void showRiskConfirmDialog(String titleText, String message, Runnable onConfirm) {
        showRiskCardDialog(titleText, message, "取消", "仍要选择", onConfirm);
    }

    private void showRiskCardDialog(String titleText, String message,
                                    String cancelLabel, String okLabel, Runnable onConfirm) {
        int padH = Ui.dp(this, 18);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(padH, Ui.dp(this, 16), padH, Ui.dp(this, 6));

        android.text.SpannableStringBuilder bodyText = new android.text.SpannableStringBuilder();
        bodyText.append(titleText).append("\n");
        int titleEnd = bodyText.length() - 1;
        bodyText.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, titleEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        bodyText.setSpan(new android.text.style.ForegroundColorSpan(Ui.color(this, R.color.text_primary)),
                0, titleEnd, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        bodyText.append(message);

        TextView body = new TextView(this);
        body.setText(bodyText);
        body.setTextSize(12);
        body.setTextColor(Ui.color(this, R.color.text_secondary));
        body.setLineSpacing(Ui.dp(this, 2), 1f);
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        final AlertDialog[] holder = new AlertDialog[1];
        String[] labels = cancelLabel == null
                ? new String[]{okLabel} : new String[]{cancelLabel, okLabel};
        final int positiveIdx = labels.length - 1;
        for (int i = 0; i < labels.length; i++) {
            TextView b = new TextView(this);
            b.setText(labels[i]);
            b.setTextSize(13);
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(Ui.dp(this, 44));
            b.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
            b.setTextColor(Ui.color(this, R.color.blue));
            if (i == positiveIdx) {
                b.setTypeface(null, android.graphics.Typeface.BOLD);
            }
            TypedValue tv = new TypedValue();
            getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
            b.setBackgroundResource(tv.resourceId);
            final boolean confirm = i == positiveIdx;
            b.setOnClickListener(v -> {
                AlertDialog d = holder[0];
                if (d != null) {
                    d.dismiss();
                }
                if (confirm && onConfirm != null) {
                    onConfirm.run();
                }
            });
            btnRow.addView(b, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        card.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setView(card)
                .create();
        holder[0] = dlg;
        dlg.show();
        Ui.roundAlertDialog(dlg);
        android.view.Window w = dlg.getWindow();
        if (w != null) {
            int screenW = getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(screenW - Ui.dp(this, 104), Ui.dp(this, 304));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 底部操作单：选项与顺序由 AppActionSheet 统一，行为映射到本页已有逻辑。 */
    private void showAppSheet(App a) {
        // 限制说明与半屏列表同源：系统停用 / 只能暂停，都在标题下说清楚
        // 选择应用页没有底部那条 54dp 底栏，操作单要贴着屏幕底边（2026-12-10 用户口径
        // 「选择应用界面的长按图标要靠近底部，和以前一样」）；只有本页用这个口径，
        // 冻结列表页仍按它自己的底栏基准走 PAD_BOTTOM_FULL_DP
        AppActionSheet.show(this, a.label, a.icon, a.frozen,
                a.userId == 0 ? AppActionSheet.limitNote(this, a.pkg, a.frozen, a.suspended) : null,
                AppActionSheet.PAD_BOTTOM_PANEL_DP, new AppActionSheet.Actions() {
            @Override
            public boolean shortcutAndComponentsEnabled() {
                // 普通模式隐藏长按菜单里的「创快捷方式」
                return listPrefs().getBoolean("geek_mode", true);
            }

            @Override
            public boolean geekModeEnabled() {
                return listPrefs().getBoolean("geek_mode", true);
            }

            @Override
            public void run() {
                if (a.frozen) {
                    unfreezeAndOpen(a);
                } else {
                    launch(a);
                }
            }

            @Override
            public void toggleFreeze() {
                if (a.hidden) {
                    JinToast.show(AppFreezeActivity.this, "「" + a.label + "」是隐藏状态，请用「取消隐藏」");
                    return;
                }
                if (a.frozen) {
                    doPickUnfreeze(a, cells.get(instanceKey(a.pkg, a.userId)));
                } else {
                    toggle(a);
                }
            }

            @Override
            public boolean suspended() {
                return a.suspended;
            }

            @Override
            public boolean hideMode() {
                // 与列表长按同一口径：只有 root / root 身份 Shizuku / Dhizuku 等有隐藏能力时才给入口
                return HideSupport.modeOn(AppFreezeActivity.this)
                        && HideSupport.available(AppFreezeActivity.this);
            }

            @Override
            public boolean hidden() {
                Boolean h = HideSupport.hiddenOne(AppFreezeActivity.this, a.pkg, a.userId);
                if (h != null) {
                    a.hidden = h;
                }
                return a.hidden;
            }

            @Override
            public void toggleHide() {
                if (a.hidden) {
                    unhideInPicker(a);
                } else {
                    hideInPicker(a);
                }
            }

            @Override
            public boolean pauseFreeze() {
                return a.userId == 0 && (DhizukuGate.only(AppFreezeActivity.this)
                        || AuthMode.isDhizuku(AppFreezeActivity.this));
            }

            @Override
            public void moveTab() {
                moveToTab(a);
            }

            @Override
            public void appSettings() {
                openAppSettings(a.pkg);
            }

            @Override
            public void pinHome() {
                AppFreezeActivity.this.pinToHome(a);
            }

            @Override
            public boolean inList() {
                return inFreezeList(a);
            }

            @Override
            public void removeFromList() {
                removeOnlyFromList(a);
            }


            @Override
            public boolean tagMoveEnabled() {
                return false;
            }

            @Override
            public boolean pinHomeEnabled() {
                return false;
            }

            @Override
            public boolean listRemoveEnabled() {
                return false;
            }

            @Override
            public boolean flatAppManage() {
                // 选择应用页仍是一级菜单直接展示，但管理项收进「应用管理」二级面板（与列表长按一致）
                return true;
            }

            @Override
            public void openAppManage() {
                showAppManageSheet(a);
            }

            @Override
            public boolean pauseActionEnabled() {
                return listPrefs().getBoolean("geek_mode", true);
            }


            @Override
            public void togglePauseAction() {
                AppFreezeActivity.this.togglePause(a);
            }

            @Override
            public boolean extractApkEnabled() {
                return PrivShell.mode() != PrivShell.Mode.NONE;
            }

            @Override
            public void extractApk() {
                AppFreezeActivity.this.extractApk(a);
            }

            @Override
            public void createShortcut() {
                openShortcutCreate(a);
            }

            @Override
            public void signatureQuery() {
                startActivity(new Intent(AppFreezeActivity.this, SignatureInfoActivity.class)
                        .putExtra(SignatureInfoActivity.EXTRA_PKG, a.pkg)
                        .putExtra(SignatureInfoActivity.EXTRA_LABEL, a.label));
            }

            @Override
            public void dirLink() {
                startActivity(new Intent(AppFreezeActivity.this, DirLinkActivity.class)
                        .putExtra(DirLinkActivity.EXTRA_PKG, a.pkg)
                        .putExtra(DirLinkActivity.EXTRA_LABEL, a.label));
            }

            @Override
            public void appDetail() {
                startActivity(new Intent(AppFreezeActivity.this, AppDetailActivity.class)
                        .putExtra(AppDetailActivity.EXTRA_PKG, a.pkg)
                        .putExtra(AppDetailActivity.EXTRA_LABEL, a.label));
            }

            @Override
            public void components() {
                startActivity(new Intent(AppFreezeActivity.this, ComponentListActivity.class)
                        .putExtra(ComponentListActivity.EXTRA_PKG, a.pkg)
                        .putExtra(ComponentListActivity.EXTRA_USER, a.userId)
                        .putExtra(ComponentListActivity.EXTRA_LABEL, a.label));
            }

            @Override
            public void permissionManage() {
                startActivity(new Intent(AppFreezeActivity.this, PermissionManageActivity.class)
                        .putExtra(PermissionManageActivity.EXTRA_PKG, a.pkg)
                        .putExtra(PermissionManageActivity.EXTRA_LABEL, a.label));
            }

        });
    }

    /** 选择应用页的隐藏：与冻结列表长按的隐藏同口径；隐藏前未冻结的不把它变成冻结。 */
    private void hideInPicker(App a) {
        if (working) {
            return;
        }
        working = true;
        final boolean wasFrozen = a.frozen && !a.hidden;
        IO.execute(() -> {
            HideSupport.Result r = HideSupport.hide(this, a.pkg, a.userId);
            if (r.ok && !wasFrozen && a.userId == 0) {
                // pm hide 的副作用窗口后恢复启用，保持「只隐藏、不冻结」
                android.os.SystemClock.sleep(600);
                PrivShell.exec("pm enable --user 0 " + a.pkg + " >/dev/null 2>&1", 10);
            }
            postHideResult(r, "隐藏失败", "已隐藏：", a, () -> {
                a.hidden = true;
                if (!wasFrozen) {
                    a.frozen = true;
                }
            }, null);
        });
    }

    /** 选择应用页取消隐藏；成功后按系统真值刷新冻结状态。 */
    private void unhideInPicker(App a) {
        if (working) {
            return;
        }
        working = true;
        IO.execute(() -> {
            HideSupport.Result r = HideSupport.unhide(this, a.pkg, a.userId);
            postHideResult(r, "取消隐藏失败", "已取消隐藏：", a, () -> {
                a.hidden = false;
                a.frozen = false;
                a.suspended = false;
            }, () -> refreshFrozen());
        });
    }

    private void postHideResult(final HideSupport.Result result, final String errorTitle,
                                final String successText, final App a,
                                final Runnable applyState, final Runnable afterSuccess) {
        main.post(() -> {
            working = false;
            if (isFinishing() || isDestroyed()) {
                return;
            }
            if (!result.ok) {
                Ui.smallDialog(this, errorTitle, a.label + "：" + result.message, "知道了");
                return;
            }
            applyState.run();
            Cell cell = cells.get(instanceKey(a.pkg, a.userId));
            if (cell != null) {
                bindCell(a, cell);
            }
            FreezeSync.syncAsync(this);
            JinToast.show(this, successText + a.label);
            if (afterSuccess != null) {
                afterSuccess.run();
            }
        });
    }

    /** 选择应用页的「应用管理」二级面板：项目与顺序和主列表长按保持一致。 */
    private void showAppManageSheet(final App a) {
        java.util.List<AppActionSheet.TextItem> list = new java.util.ArrayList<>();
        final boolean geek = listPrefs().getBoolean("geek_mode", true);
        if (!geek) {
            return;
        }
        if (geek) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_shortcut_entry, "创快捷方式", null,
                    () -> openShortcutCreate(a)));
        }
        list.add(new AppActionSheet.TextItem(R.drawable.ic_signature_query, "签名查询", null,
                () -> startActivity(new Intent(AppFreezeActivity.this, SignatureInfoActivity.class)
                        .putExtra(SignatureInfoActivity.EXTRA_PKG, a.pkg)
                        .putExtra(SignatureInfoActivity.EXTRA_LABEL, a.label))));
        list.add(new AppActionSheet.TextItem(R.drawable.ic_dir_link, "目录关联", null,
                () -> startActivity(new Intent(AppFreezeActivity.this, DirLinkActivity.class)
                        .putExtra(DirLinkActivity.EXTRA_PKG, a.pkg)
                        .putExtra(DirLinkActivity.EXTRA_LABEL, a.label))));
        list.add(new AppActionSheet.TextItem(R.drawable.ic_app_detail, "应用详情", null,
                () -> startActivity(new Intent(AppFreezeActivity.this, AppDetailActivity.class)
                        .putExtra(AppDetailActivity.EXTRA_PKG, a.pkg)
                        .putExtra(AppDetailActivity.EXTRA_LABEL, a.label))));
        if (geek) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_components, "组件", null,
                    () -> startActivity(new Intent(AppFreezeActivity.this, ComponentListActivity.class)
                            .putExtra(ComponentListActivity.EXTRA_PKG, a.pkg)
                            .putExtra(ComponentListActivity.EXTRA_USER, a.userId)
                            .putExtra(ComponentListActivity.EXTRA_LABEL, a.label))));
        }
        list.add(new AppActionSheet.TextItem(R.drawable.ic_perm_shield, "权限管理", null,
                () -> startActivity(new Intent(AppFreezeActivity.this, PermissionManageActivity.class)
                        .putExtra(PermissionManageActivity.EXTRA_PKG, a.pkg)
                        .putExtra(PermissionManageActivity.EXTRA_LABEL, a.label))));
        final String uninstallLabel = uninstallLabelFor(a);
        if (uninstallLabel != null) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_action_delete, uninstallLabel, null,
                    () -> startUninstallFlow(a)));
        }
        if (PrivShell.mode() != PrivShell.Mode.NONE) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_android_robot, "提取安装包", null,
                    () -> AppFreezeActivity.this.extractApk(a)));
        }
        list.add(new AppActionSheet.TextItem(R.drawable.ic_action_sys_manage, "系统管理", null,
                () -> openAppSettings(a.pkg)));
        AppActionSheet.showTextMenu(this, "应用管理 · " + a.label,
                WallpaperSource.MODE_PANEL, 100, list,
                false, 5, () -> showAppSheet(a), AppActionSheet.PAD_BOTTOM_PANEL_DP);
    }

    /** 是否走仅 Dhizuku 通道（不探针，供卸载入口文案用；真正执行前会再按实际通道确认）。 */
    private boolean dhizukuOnlyForUninstallEntry() {
        PrivShell.Mode m = PrivShell.peek();
        if (m == PrivShell.Mode.ROOT || m == PrivShell.Mode.SHIZUKU) {
            return false;
        }
        if (AuthMode.DHIZUKU.equals(AuthMode.get(this))) {
            return true;
        }
        try {
            return DhizukuGate.authorized(this);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 选择应用 → 应用管理里的卸载入口文案：
     * 系统预装 =「临时卸载」；用户安装 =「永久卸载」。
     * 仅主用户、非凚自身、非异常包名显示；仅 Dhizuku 时系统预装不显示。
     */
    private String uninstallLabelFor(App a) {
        if (a == null || a.userId != 0) {
            return null;
        }
        String pkg = packagePart(a.pkg);
        if (pkg.isEmpty() || pkg.indexOf('@') >= 0 || "com.jin.freeze".equals(pkg)
                || !pkg.matches("[A-Za-z0-9_.]+")) {
            return null;
        }
        boolean systemApp = a.system || UninstallManager.isSystemApp(this, pkg);
        if (dhizukuOnlyForUninstallEntry()) {
            return systemApp ? null : "永久卸载";
        }
        return systemApp ? "临时卸载" : "永久卸载";
    }

    private java.util.List<App> selectedAppList() {
        java.util.List<App> out = new java.util.ArrayList<>();
        for (App a : all) {
            if (a != null && selected.contains(instanceKey(a.pkg, a.userId))) {
                out.add(a);
            }
        }
        return out;
    }

    private boolean validBatchUninstallApp(App a) {
        if (a == null || a.userId != 0) {
            return false;
        }
        String pkg = packagePart(a.pkg);
        return !pkg.isEmpty() && pkg.indexOf('@') < 0
                && !"com.jin.freeze".equals(pkg) && pkg.matches("[A-Za-z0-9_.]+");
    }

    /** 选择应用页多选态长按已选项：批量操作单（临时卸载 / 永久卸载）。 */
    private void showPickBatchSheet() {
        if (!pickMode || selected.isEmpty()) {
            return;
        }
        final java.util.List<App> picked = selectedAppList();
        final java.util.List<App> sysList = new java.util.ArrayList<>();
        final java.util.List<App> userList = new java.util.ArrayList<>();
        for (App a : picked) {
            if (!validBatchUninstallApp(a)) {
                continue;
            }
            String pkg = packagePart(a.pkg);
            if (a.system || UninstallManager.isSystemApp(this, pkg)) {
                sysList.add(a);
            } else {
                userList.add(a);
            }
        }
        if (picked.isEmpty()) {
            return;
        }
        final int skipped = Math.max(0, picked.size() - sysList.size() - userList.size());
        final boolean geek = listPrefs().getBoolean("geek_mode", true);
        final List<App> freezeTargets = new java.util.ArrayList<>();
        final List<App> pauseTargets = new java.util.ArrayList<>();
        final List<App> unfreezeTargets = new java.util.ArrayList<>();
        final List<App> hideTargets = new java.util.ArrayList<>();
        final List<App> unhideTargets = new java.util.ArrayList<>();
        for (App a : picked) {
            if (a.hidden) {
                unhideTargets.add(a);
                continue;
            }
            boolean realFrozen = a.frozen && !a.suspended;
            if (a.frozen) {
                unfreezeTargets.add(a);
            }
            if (!realFrozen) {
                freezeTargets.add(a);
            }
            if (!a.suspended) {
                pauseTargets.add(a);
            }
            hideTargets.add(a);
        }
        final boolean hideMode = HideSupport.modeOn(this) && HideSupport.available(this);
        java.util.List<AppActionSheet.TextItem> list = new java.util.ArrayList<>();
        list.add(new AppActionSheet.TextItem(R.drawable.ic_group_settings, "添加分组", null,
                () -> pickBatchAddGroup(picked)));
        if (!freezeTargets.isEmpty()) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_sc_fab_freeze,
                    "冻结（" + freezeTargets.size() + "）", null,
                    () -> pickBatchFreeze(freezeTargets)));
        }
        if (!pauseTargets.isEmpty()) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_action_pause,
                    "暂停（" + pauseTargets.size() + "）", null,
                    () -> pickBatchPause(pauseTargets)));
        }
        if (!unfreezeTargets.isEmpty()) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_sc_unfreeze,
                    "解冻（" + unfreezeTargets.size() + "）", null,
                    () -> pickBatchUnfreeze(unfreezeTargets)));
        }
        if (hideMode && !hideTargets.isEmpty()) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_qp_eye_hidden,
                    "隐藏（" + hideTargets.size() + "）", null,
                    () -> pickBatchHide(hideTargets, true)));
        }
        if (!unhideTargets.isEmpty()) {
            list.add(new AppActionSheet.TextItem(R.drawable.ic_qp_eye,
                    "取消隐藏（" + unhideTargets.size() + "）", null,
                    () -> pickBatchHide(unhideTargets, false)));
        }
        if (geek) {
            if (!sysList.isEmpty() && !userList.isEmpty()) {
                final java.util.List<App> mixed = new java.util.ArrayList<>();
                mixed.addAll(sysList);
                mixed.addAll(userList);
                list.add(new AppActionSheet.TextItem(R.drawable.ic_action_delete,
                        "永久/临时卸载（" + mixed.size() + "）", null,
                        () -> pickBatchMixedUninstall(mixed, skipped)));
            } else if (!sysList.isEmpty()) {
                list.add(new AppActionSheet.TextItem(R.drawable.ic_action_delete,
                        "临时卸载（" + sysList.size() + "）", null,
                        () -> pickBatchTempUninstall(sysList, skipped)));
            } else {
                list.add(new AppActionSheet.TextItem(R.drawable.ic_action_delete,
                        "永久卸载（" + userList.size() + "）", null,
                        () -> pickBatchPermanentUninstall(userList, skipped)));
            }
        }
        AppActionSheet.showTextMenu(this, "已选 " + picked.size() + " 个应用",
                WallpaperSource.MODE_PANEL, 100, list,
                false, 5, null, AppActionSheet.PAD_BOTTOM_PANEL_DP);
    }

    private void finishPickBatchOp(String actionName, int okCount, int total,
                                   java.util.List<String> fails) {
        working = false;
        if (isFinishing() || isDestroyed()) {
            return;
        }
        selected.clear();
        updateBatchBar();
        refreshPickStrip();
        render(search == null ? "" : search.getText().toString().trim());
        FreezeSync.syncAsync(this);
        refreshFrozen();
        String msg = "已" + actionName + " " + okCount + " 个";
        if (okCount < total) {
            msg += "，失败 " + (total - okCount) + " 个";
        }
        JinToast.show(this, msg);
        if (fails.isEmpty()) {
            return;
        }
        requestPrivAfterFail();
        StringBuilder sb = new StringBuilder();
        sb.append("成功 ").append(okCount).append(" 个，失败 ")
                .append(fails.size()).append(" 个");
        for (String f : fails) {
            sb.append("\n\n").append(f);
        }
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("批量" + actionName)
                .setMessage(sb.toString())
                .setPositiveButton("知道了", null)
                .create();
        dlg.show();
        Ui.roundAlertDialog(dlg);
    }

    /** 选择应用页多选批量冻结：按当前执行方式走（暂停方式/降级规则与单应用一致）。 */
    private void pickBatchFreeze(final java.util.List<App> targets) {
        if (!root) {
            JinToast.show(this, "需要 root、Shizuku 或 Dhizuku 权限才能冻结");
            requestPrivAfterFail();
            return;
        }
        if (working) {
            JinToast.show(this, "正在执行其他操作，请稍后再试");
            return;
        }
        final java.util.List<App> todo = new java.util.ArrayList<>();
        int whiteSkipped = 0;
        for (App a : targets) {
            if (a.hidden) {
                continue;
            }
            boolean realFrozen = a.frozen && !a.suspended;
            if (realFrozen) {
                continue;
            }
            if (isWhitelisted(a.pkg, a.userId)) {
                whiteSkipped++;
                continue;
            }
            todo.add(a);
        }
        if (todo.isEmpty()) {
            JinToast.show(this, whiteSkipped > 0
                    ? "选中项都在冻结白名单中，不会冻结"
                    : "选中项都已经是冻结或隐藏状态");
            return;
        }
        working = true;
        JinToast.show(this, "正在冻结 " + todo.size() + " 个应用…");
        IO.execute(() -> {
            final boolean dhizuku = DhizukuGate.only(this);
            Map<String, PrivShell.Result> results = new HashMap<>();
            Set<String> degraded = new HashSet<>();
            Set<String> pausedKeys = new HashSet<>();
            for (App app : todo) {
                String pkg = packagePart(app.pkg);
                String key = instanceKey(pkg, app.userId);
                boolean pause = dhizuku || AuthMode.isDhizuku(this)
                        || (app.userId == 0 && com.jin.freeze.core.FreezeStyle.usePause(
                                this, key, pkg, keepLauncherIcon()));
                PrivShell.Result r;
                if (pause && app.userId == 0) {
                    PrivShell.exec("pm enable --user 0 " + pkg + " >/dev/null 2>&1", 15);
                    r = SuspendSupport.suspend(this, pkg, app.label);
                    if (r != null && r.code == 0) {
                        com.jin.freeze.core.FreezeStyle.set(this, key,
                                com.jin.freeze.core.FreezeStyle.PAUSE);
                        pausedKeys.add(key);
                    }
                } else {
                    r = execPm(pkg, app.userId, true);
                    if (app.userId == 0 && r != null && r.code == 0) {
                        com.jin.freeze.core.FreezeStyle.set(this, key,
                                com.jin.freeze.core.FreezeStyle.FREEZE);
                    }
                }
                results.put(key, r);
                if (!pause && app.userId == 0
                        && SuspendSupport.romBlocked(r == null ? null : r.out)) {
                    degraded.add(pkg);
                    PrivShell.Result sr = SuspendSupport.suspend(this, pkg, app.label);
                    results.put(key, sr);
                    if (sr != null && sr.code == 0) {
                        pausedKeys.add(key);
                    }
                }
            }
            Set<String> truth = disabledPackages();
            Set<String> suspendCandidates = new HashSet<>();
            for (App app : todo) {
                if (app.userId == 0) {
                    suspendCandidates.add(packagePart(app.pkg));
                }
            }
            if (truth != null) {
                suspendCandidates.removeIf(pkg -> truth.contains(pkg));
            }
            Set<String> suspendedTruth = SuspendSupport.suspendedAmong(suspendCandidates);
            SuspendSupport.remember(this, suspendedTruth);
            final List<App> okApps = new java.util.ArrayList<>();
            final List<String> fails = new java.util.ArrayList<>();
            for (App app : todo) {
                String pkg = packagePart(app.pkg);
                String key = instanceKey(pkg, app.userId);
                PrivShell.Result r = results.get(key);
                boolean ok;
                if (app.userId != 0) {
                    ok = isPmOk(r);
                } else if (truth != null || dhizuku) {
                    boolean dis = truth != null && truth.contains(pkg);
                    ok = dis || suspendedTruth.contains(pkg);
                } else {
                    ok = isPmOk(r);
                }
                if (ok) {
                    okApps.add(app);
                } else {
                    fails.add(app.label + "：" + (degraded.contains(pkg) && !dhizuku
                            ? Ui.NO_FREEZE_CHANNEL : Ui.pmReason(r, true)));
                }
            }
            if (!pausedKeys.isEmpty()) {
                Set<String> next = SuspendSupport.cached(this);
                for (String key : pausedKeys) {
                    next.add(packagePart(key));
                }
                SuspendSupport.replace(this, next);
            }
            final Set<String> pausedFinal = new HashSet<>(pausedKeys);
            final List<String> failsFinal = fails;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (App app : okApps) {
                    String pkg = packagePart(app.pkg);
                    app.frozen = true;
                    app.suspended = pausedFinal.contains(instanceKey(pkg, app.userId));
                }
                finishPickBatchOp("冻结", okApps.size(), todo.size(), failsFinal);
            });
        });
    }

    /** 选择应用页多选批量暂停：一律走 suspend 通道，冻结/停用的先恢复启用态再暂停。 */
    private void pickBatchPause(final java.util.List<App> targets) {
        if (!root) {
            JinToast.show(this, "需要 root、Shizuku 或 Dhizuku 权限才能暂停");
            requestPrivAfterFail();
            return;
        }
        if (working) {
            JinToast.show(this, "正在执行其他操作，请稍后再试");
            return;
        }
        final java.util.List<App> todo = new java.util.ArrayList<>();
        int whiteSkipped = 0;
        for (App a : targets) {
            if (a.hidden || a.suspended) {
                continue;
            }
            if (isWhitelisted(a.pkg, a.userId)) {
                whiteSkipped++;
                continue;
            }
            todo.add(a);
        }
        if (todo.isEmpty()) {
            JinToast.show(this, whiteSkipped > 0
                    ? "选中项都在冻结白名单中，不会暂停"
                    : "选中项都已经是暂停状态");
            return;
        }
        working = true;
        JinToast.show(this, "正在暂停 " + todo.size() + " 个应用…");
        IO.execute(() -> {
            final List<App> okApps = new java.util.ArrayList<>();
            final List<String> fails = new java.util.ArrayList<>();
            final Set<String> okUserPkgs = new HashSet<>();
            for (App app : todo) {
                String pkg = packagePart(app.pkg);
                PrivShell.exec("pm enable --user " + app.userId + " " + pkg
                        + " >/dev/null 2>&1", 15);
                PrivShell.Result r = SuspendSupport.suspend(this, pkg, app.label, app.userId);
                Boolean truth = SuspendSupport.suspendedOne(pkg, app.userId);
                boolean ok = truth != null ? truth : (r != null && r.code == 0);
                if (ok) {
                    okApps.add(app);
                    if (app.userId == 0) {
                        com.jin.freeze.core.FreezeStyle.set(this,
                                instanceKey(pkg, app.userId),
                                com.jin.freeze.core.FreezeStyle.PAUSE);
                        okUserPkgs.add(pkg);
                    }
                } else {
                    fails.add(app.label + "：暂停失败");
                }
            }
            if (!okUserPkgs.isEmpty()) {
                Set<String> next = SuspendSupport.cached(this);
                next.addAll(okUserPkgs);
                SuspendSupport.replace(this, next);
            }
            final List<String> failsFinal = fails;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (App app : okApps) {
                    app.suspended = true;
                    app.frozen = true;
                }
                finishPickBatchOp("暂停", okApps.size(), todo.size(), failsFinal);
            });
        });
    }

    /** 选择应用页多选批量解冻：隐藏项保持不动；失败项汇总展示。 */
    private void pickBatchUnfreeze(final java.util.List<App> targets) {
        if (!root) {
            JinToast.show(this, "需要 root、Shizuku 或 Dhizuku 权限才能解冻");
            requestPrivAfterFail();
            return;
        }
        if (working) {
            JinToast.show(this, "正在执行其他操作，请稍后再试");
            return;
        }
        final java.util.List<App> todo = new java.util.ArrayList<>();
        for (App a : targets) {
            if (a.hidden || !a.frozen) {
                continue;
            }
            todo.add(a);
        }
        if (todo.isEmpty()) {
            JinToast.show(this, "选中项都不是冻结状态");
            return;
        }
        working = true;
        JinToast.show(this, "正在解冻 " + todo.size() + " 个应用…");
        IO.execute(() -> {
            final List<App> okApps = new java.util.ArrayList<>();
            final List<String> fails = new java.util.ArrayList<>();
            for (App app : todo) {
                String pkg = packagePart(app.pkg);
                PrivShell.Result r = execPm(pkg, app.userId, false);
                boolean ok = applied(app, false, r);
                if (ok) {
                    okApps.add(app);
                } else {
                    fails.add(app.label + "：" + Ui.pmReason(r, false));
                }
            }
            final List<String> failsFinal = fails;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (App app : okApps) {
                    app.frozen = false;
                    app.suspended = false;
                }
                finishPickBatchOp("解冻", okApps.size(), todo.size(), failsFinal);
            });
        });
    }

    /** 选择应用页多选批量隐藏 / 取消隐藏；隐藏前未冻结的不把它变成冻结。 */
    private void pickBatchHide(final java.util.List<App> targets, final boolean hide) {
        if (working || uninstallBusy) {
            JinToast.show(this, "正在执行其他操作，请稍后再试");
            return;
        }
        if (hide && (!HideSupport.modeOn(this) || !HideSupport.available(this))) {
            JinToast.show(this, "当前通道不支持隐藏应用");
            return;
        }
        final java.util.List<App> todo = new java.util.ArrayList<>();
        for (App a : targets) {
            if (hide ? !a.hidden : a.hidden) {
                todo.add(a);
            }
        }
        if (todo.isEmpty()) {
            JinToast.show(this, hide ? "选中项都已经是隐藏状态" : "选中项都不是隐藏状态");
            return;
        }
        working = true;
        JinToast.show(this, (hide ? "正在隐藏 " : "正在取消隐藏 ") + todo.size() + " 个应用…");
        IO.execute(() -> {
            final List<App> okApps = new java.util.ArrayList<>();
            final List<String> fails = new java.util.ArrayList<>();
            final List<String> enableTargets = new java.util.ArrayList<>();
            for (App app : todo) {
                String pkg = packagePart(app.pkg);
                boolean wasFrozen = app.frozen && !app.hidden;
                HideSupport.Result r = hide
                        ? HideSupport.hide(this, pkg, app.userId)
                        : HideSupport.unhide(this, pkg, app.userId);
                if (r != null && r.ok) {
                    okApps.add(app);
                    if (hide && !wasFrozen && app.userId == 0) {
                        enableTargets.add(pkg);
                    }
                } else {
                    fails.add(app.label + "：" + (r == null ? "操作失败" : r.message));
                }
            }
            if (!enableTargets.isEmpty()) {
                // pm hide 的副作用窗口后恢复启用，保持「只隐藏、不冻结」
                android.os.SystemClock.sleep(600);
                for (String pkg : enableTargets) {
                    PrivShell.exec("pm enable --user 0 " + pkg + " >/dev/null 2>&1", 10);
                }
            }
            final List<String> failsFinal = fails;
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (App app : okApps) {
                    if (hide) {
                        app.hidden = true;
                    } else {
                        app.hidden = false;
                        app.frozen = false;
                        app.suspended = false;
                    }
                }
                finishPickBatchOp(hide ? "隐藏" : "取消隐藏",
                        okApps.size(), todo.size(), failsFinal);
            });
        });
    }

    /** 选择应用页多选「添加分组」：复用长按图标更改分组的弹窗，但保留原分组并追加。 */
    private void pickBatchAddGroup(final java.util.List<App> apps) {
        if (apps == null || apps.isEmpty()) {
            return;
        }
        SharedPreferences fp = listPrefs();
        java.util.List<String> ids = new java.util.ArrayList<>();
        java.util.List<String> names = new java.util.ArrayList<>();
        java.util.List<Boolean> visibles = new java.util.ArrayList<>();
        try {
            JSONArray arr = new JSONArray(fp.getString(com.jin.freeze.core.PrefKeys.TABS, ""));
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
                    visibles.add(o.optBoolean("visible", true));
                }
            }
        } catch (Exception ignored) {
        }
        if (ids.isEmpty()) {
            ids.add("user");
            names.add("用户应用");
            visibles.add(true);
            ids.add("system");
            names.add("系统应用");
            visibles.add(true);
        } else {
            if (!ids.contains("user")) {
                ids.add(0, "user");
                names.add(0, "用户应用");
                visibles.add(0, true);
            }
            if (!ids.contains("system")) {
                int at = Math.min(1, ids.size());
                ids.add(at, "system");
                names.add(at, "系统应用");
                visibles.add(at, true);
            }
        }
        JSONObject appTabs;
        try {
            appTabs = new JSONObject(fp.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}"));
        } catch (Exception e) {
            appTabs = new JSONObject();
        }
        java.util.List<MoveTabDialog.Tab> entries = new java.util.ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            boolean allHave = !apps.isEmpty();
            for (App a : apps) {
                if (!readAppGroupSet(appTabs, a).contains(ids.get(i))) {
                    allHave = false;
                    break;
                }
            }
            entries.add(new MoveTabDialog.Tab(ids.get(i), names.get(i), visibles.get(i), allHave));
        }
        App first = apps.get(0);
        String title = apps.size() == 1 ? first.label : "已选 " + apps.size() + " 个应用";
        Drawable icon = first.icon;
        MoveTabDialog.show(this, title, icon, entries, "添加到分组", target -> {
            if ("system".equals(target.id)) {
                for (App a : apps) {
                    if (!a.system) {
                        JinToast.show(this, "用户应用禁止移入系统应用分组");
                        return false;
                    }
                }
            }
            try {
                SharedPreferences cur = listPrefs();
                java.util.Set<String> pkgs = new java.util.HashSet<>(
                        cur.getStringSet("pkgs", new java.util.HashSet<>()));
                JSONObject o = new JSONObject(
                        cur.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}"));
                int added = 0;
                for (App a : apps) {
                    String key = storageKey(a.pkg, a.userId);
                    pkgs.add(key);
                    java.util.LinkedHashSet<String> mine = readAppGroupSet(o, a);
                    if (mine.add(target.id)) {
                        added++;
                    }
                    JSONArray arr = new JSONArray();
                    for (String id : mine) {
                        arr.put(id);
                    }
                    o.put(key, arr);
                }
                cur.edit()
                        .putStringSet("pkgs", pkgs)
                        .putString(com.jin.freeze.core.PrefKeys.APP_TABS, o.toString())
                        .apply();
                loadFreezeListKeys();
                com.jin.freeze.core.sync.FreezeSync.syncAsync(this);
                selected.clear();
                render(search == null ? "" : search.getText().toString().trim());
                updateBatchBar();
                refreshPickStrip();
                JinToast.show(this, added > 0
                        ? "已添加到「" + target.name + "」分组 " + added + " 个"
                        : "选中项已全部在「" + target.name + "」分组");
            } catch (Exception ignored) {
            }
            return true;
        });
    }

    private java.util.LinkedHashSet<String> readAppGroupSet(JSONObject appTabs, App a) {
        java.util.LinkedHashSet<String> mine = new java.util.LinkedHashSet<>();
        String key = storageKey(a.pkg, a.userId);
        try {
            Object v = appTabs.opt(key);
            if (v instanceof JSONArray) {
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) {
                    String id = arr.optString(i, "");
                    if (!id.isEmpty()) {
                        mine.add(id);
                    }
                }
            } else if (v instanceof String && !((String) v).isEmpty()) {
                mine.add((String) v);
            }
        } catch (Exception ignored) {
        }
        if (mine.isEmpty()) {
            mine.add(a.system ? "system" : "user");
        }
        return mine;
    }

    private boolean pickAppIsSystem(App a) {
        return a.system || UninstallManager.isSystemApp(this, packagePart(a.pkg));
    }

    private void pickBatchTempUninstall(final java.util.List<App> targets, final int skipped) {
        if (working || uninstallBusy || targets.isEmpty()) {
            return;
        }
        uninstallBusy = true;
        java.util.List<Drawable> icons = new java.util.ArrayList<>();
        for (App a : targets) {
            icons.add(a.icon);
        }
        UninstallDialog.confirmBatch(this, icons,
                "临时卸载", "已选 " + targets.size() + " 个应用",
                "仅为当前用户临时移除，APK 与数据保留在手机；\n可在「设置-特殊功能-临时卸载恢复」恢复；",
                "这是系统预装应用，移除可能导致异常，请谨慎操作。",
                "临时卸载",
                () -> executePickBatchUninstall(targets, skipped),
                () -> uninstallBusy = false);
    }

    private void pickBatchPermanentUninstall(final java.util.List<App> targets, final int skipped) {
        if (working || uninstallBusy || targets.isEmpty()) {
            return;
        }
        uninstallBusy = true;
        java.util.List<Drawable> icons = new java.util.ArrayList<>();
        for (App a : targets) {
            icons.add(a.icon);
        }
        UninstallDialog.confirmBatch(this, icons,
                "永久卸载", "已选 " + targets.size() + " 个应用",
                "将彻底删除 APK 与数据，卸载后无法恢复。",
                null, "永久卸载",
                () -> executePickBatchUninstall(targets, skipped),
                () -> uninstallBusy = false);
    }

    /** 系统/用户混合选择：合并为单个「永久/临时卸载」入口，各走对应卸载通道。 */
    private void pickBatchMixedUninstall(final java.util.List<App> targets, final int skipped) {
        if (working || uninstallBusy || targets.isEmpty()) {
            return;
        }
        boolean hasSystem = false;
        boolean hasUser = false;
        for (App a : targets) {
            if (pickAppIsSystem(a)) {
                hasSystem = true;
            } else {
                hasUser = true;
            }
        }
        if (!hasSystem || !hasUser) {
            return;
        }
        uninstallBusy = true;
        java.util.List<Drawable> permanentIcons = new java.util.ArrayList<>();
        java.util.List<Drawable> tempIcons = new java.util.ArrayList<>();
        for (App a : targets) {
            if (pickAppIsSystem(a)) {
                tempIcons.add(a.icon);
            } else {
                permanentIcons.add(a.icon);
            }
        }
        UninstallDialog.confirmBatchGrouped(this, permanentIcons, tempIcons,
                "永久/临时卸载", "已选 " + targets.size() + " 个应用",
                "",
                "系统预装应用移除可能导致异常，请谨慎操作。",
                "卸载",
                () -> executePickBatchUninstall(targets, skipped),
                () -> uninstallBusy = false);
    }

    private void executePickBatchUninstall(final java.util.List<App> targets, final int skipped) {
        boolean hasSystem = false;
        boolean hasUser = false;
        for (App a : targets) {
            if (pickAppIsSystem(a)) {
                hasSystem = true;
            } else {
                hasUser = true;
            }
        }
        final boolean mixed = hasSystem && hasUser;
        final String action = mixed ? "卸载" : (hasSystem ? "临时卸载" : "永久卸载");
        working = true;
        uninstallBusy = true;
        IO.execute(() -> {
            PrivShell.Mode mode = PrivShell.mode();
            final boolean shell = mode == PrivShell.Mode.ROOT || mode == PrivShell.Mode.SHIZUKU;
            if (!shell) {
                main.post(() -> {
                    working = false;
                    uninstallBusy = false;
                    if (!isFinishing() && !isDestroyed()) {
                        UninstallDialog.message(this, "批量" + action,
                                "共 " + targets.size() + " 个应用", action,
                                "需要 Root 或 Shizuku 通道才能静默批量卸载。", null);
                    }
                });
                return;
            }
            final java.util.List<App> okSystem = new java.util.ArrayList<>();
            final java.util.List<App> okUser = new java.util.ArrayList<>();
            final java.util.List<String> fails = new java.util.ArrayList<>();
            for (App a : targets) {
                String pkg = packagePart(a.pkg);
                boolean isSystem = pickAppIsSystem(a);
                if (a.hidden) {
                    HideSupport.Result hr = HideSupport.unhide(AppFreezeActivity.this, pkg, 0);
                    if (hr == null || !hr.ok) {
                        fails.add(a.label + "：取消隐藏失败");
                        continue;
                    }
                }
                if (a.frozen || a.hidden || a.suspended) {
                    PrivShell.Result ur = execPm(pkg, 0, false);
                    if (!applied(pkg, false, ur)) {
                        fails.add(a.label + "：解冻失败");
                        continue;
                    }
                }
                UninstallManager.Result r = isSystem
                        ? UninstallManager.tempUninstall(AppFreezeActivity.this, pkg)
                        : UninstallManager.permanentUninstall(AppFreezeActivity.this, pkg);
                if (r.ok) {
                    if (isSystem) {
                        okSystem.add(a);
                    } else {
                        okUser.add(a);
                    }
                } else {
                    fails.add(a.label + "：" + r.message);
                }
            }
            main.post(() -> {
                working = false;
                uninstallBusy = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (App a : okSystem) {
                    cleanupAfterUninstall(packagePart(a.pkg), a.label);
                }
                for (App a : okUser) {
                    cleanupAfterUninstall(packagePart(a.pkg), a.label);
                }
                String msg;
                if (!okSystem.isEmpty() && !okUser.isEmpty()) {
                    msg = "已临时卸载 " + okSystem.size() + " 个，永久卸载 " + okUser.size() + " 个";
                } else if (!okSystem.isEmpty()) {
                    msg = "已临时卸载 " + okSystem.size() + " 个应用";
                } else if (!okUser.isEmpty()) {
                    msg = "已永久卸载 " + okUser.size() + " 个应用";
                } else {
                    msg = "没有卸载任何应用";
                }
                if (skipped > 0) {
                    msg += "，跳过 " + skipped + " 个";
                }
                if (!fails.isEmpty()) {
                    msg += "，失败 " + fails.size() + " 个";
                }
                JinToast.show(AppFreezeActivity.this, msg);
                if (!fails.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < fails.size(); i++) {
                        if (i > 0) sb.append('\n');
                        sb.append(fails.get(i));
                    }
                    UninstallDialog.message(this, "批量" + action,
                            "共 " + targets.size() + " 个应用", action + "失败",
                            sb.toString(), null);
                }
            });
        });
    }

    private void startUninstallFlow(final App a) {
        if (uninstallBusy || a == null || a.userId != 0) {
            return;
        }
        final String pkg = packagePart(a.pkg);
        if (pkg.isEmpty() || "com.jin.freeze".equals(pkg) || pkg.indexOf('@') >= 0
                || !pkg.matches("[A-Za-z0-9_.]+")) {
            JinToast.show(this, "无效的应用包名");
            return;
        }
        if (working) {
            JinToast.show(this, "正在处理其他操作，请稍候");
            return;
        }
        uninstallBusy = true;
        final boolean systemApp = a.system || UninstallManager.isSystemApp(this, pkg);
        // 用户应用永久卸载统一走系统卸载通道：系统处理数据、分包与保护项
        if (!systemApp) {
            launchSystemUninstall(a);
            return;
        }
        IO.execute(() -> {
            PrivShell.Mode m = PrivShell.mode();
            final boolean shell = m == PrivShell.Mode.ROOT || m == PrivShell.Mode.SHIZUKU;
            final boolean dhOnly = !shell && DhizukuGate.only(AppFreezeActivity.this);
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    uninstallBusy = false;
                    return;
                }
                if (shell) {
                    showUninstallFirst(a, systemApp);
                } else if (dhOnly) {
                    uninstallBusy = false;
                    if (systemApp) {
                        JinToast.show(this, "当前只有 Dhizuku 通道，不能临时卸载或恢复系统预装应用");
                    } else {
                        uninstallBusy = true;
                        launchSystemUninstall(a);
                    }
                } else {
                    uninstallBusy = false;
                    JinToast.show(this, "需要 Root、Shizuku 或已授权 Dhizuku");
                }
            });
        });
    }

    private void showUninstallFirst(final App a, final boolean systemApp) {
        if (isFinishing() || isDestroyed()) {
            uninstallBusy = false;
            return;
        }
        final String pkg = packagePart(a.pkg);
        if (systemApp) {
            UninstallDialog.confirm(this, pkg, a.label, "临时卸载",
                    "仅为当前用户临时移除，APK 与数据保留在手机；\n可在「设置-特殊功能-临时卸载恢复」恢复；",
                    "这是系统预装应用，移除可能导致异常，请谨慎操作。",
                    "临时卸载",
                    () -> executeUninstall(a, true),
                    () -> uninstallBusy = false);
        } else {
            UninstallDialog.confirm(this, pkg, a.label, "永久卸载",
                    "将彻底删除 APK 与数据，卸载后无法恢复。",
                    null, "永久卸载",
                    () -> executeUninstall(a, false),
                    () -> uninstallBusy = false);
        }
    }

    private void executeUninstall(final App a, final boolean systemApp) {
        final String pkg = packagePart(a.pkg);
        final String label = a.label;
        IO.execute(() -> {
            // 先解冻 / 取消隐藏：不能跳过造成卸载失败后仍留本地冻结引用
            if (a.hidden) {
                HideSupport.Result hr = HideSupport.unhide(AppFreezeActivity.this, pkg, 0);
                if (hr == null || !hr.ok) {
                    final String m = hr == null || hr.message == null ? "" : hr.message.trim();
                    main.post(() -> {
                        uninstallBusy = false;
                        if (!isFinishing() && !isDestroyed()) {
                            showUninstallError(pkg, label, "临时卸载失败", "取消隐藏失败：" + m);
                        }
                    });
                    return;
                }
            }
            if (a.frozen || a.hidden || a.suspended) {
                PrivShell.Result ur = execPm(pkg, 0, false);
                if (!applied(pkg, false, ur)) {
                    final String out = ur == null || ur.out == null ? "" : ur.out.trim();
                    main.post(() -> {
                        uninstallBusy = false;
                        if (!isFinishing() && !isDestroyed()) {
                            showUninstallError(pkg, label,
                                    systemApp ? "临时卸载失败" : "永久卸载失败",
                                    "解冻失败：" + out);
                        }
                    });
                    return;
                }
            }
            UninstallManager.Result r = systemApp
                    ? UninstallManager.tempUninstall(AppFreezeActivity.this, pkg)
                    : UninstallManager.permanentUninstall(AppFreezeActivity.this, pkg);
            main.post(() -> {
                uninstallBusy = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (r.ok) {
                    cleanupAfterUninstall(pkg, label);
                    JinToast.show(AppFreezeActivity.this,
                            (systemApp ? "已临时卸载「" : "已永久卸载「") + label + "」");
                } else {
                    showUninstallError(pkg, label,
                            systemApp ? "临时卸载失败" : "永久卸载失败", r.message);
                }
            });
        });
    }

    private void showUninstallError(String pkg, String label, String title, String msg) {
        String m = msg == null ? "" : msg.trim();
        if (m.length() > 200) {
            m = m.substring(0, 200) + "…";
        }
        UninstallDialog.message(this, pkg, label, title, m.isEmpty() ? "操作失败" : m, null);
    }

    /** 系统卸载框（用户应用永久卸载，或仅 Dhizuku 通道下可用的非系统应用）。 */
    private void launchSystemUninstall(App a) {
        final String pkg = packagePart(a.pkg);
        try {
            Intent i = UninstallManager.systemUninstallIntent(pkg);
            pendingUninstallPkg = pkg;
            pendingUninstallLabel = a.label;
            startActivity(i);
            uninstallBusy = false;
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            pendingUninstallPkg = null;
            pendingUninstallLabel = null;
            uninstallBusy = false;
            UninstallDialog.message(this, pkg, a.label, "无法打开系统卸载界面",
                    e.getClass().getSimpleName() + (e.getMessage() == null ? "" : "：" + e.getMessage()),
                    null);
        }
    }

    /** 系统卸载框返回：复核当前用户是否已确实卸载，再清凚端引用并刷新选择应用底表。 */
    private void checkPendingUninstall() {
        final String pkg = pendingUninstallPkg;
        final String label = pendingUninstallLabel;
        if (pkg == null) {
            return;
        }
        pendingUninstallPkg = null;
        pendingUninstallLabel = null;
        IO.execute(() -> {
            final boolean installed = UninstallManager.isInstalledForCurrentUser(this, pkg);
            if (installed) {
                return;
            }
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                cleanupAfterUninstall(pkg, label);
                JinToast.show(this, "已永久卸载「"
                        + (label == null || label.isEmpty() ? pkg : label) + "」");
            });
        });
    }

    /** 卸载成功后清凚端本地引用并刷新页面：名单、分组、顺序、自定义名、暂停记录。 */
    private void cleanupAfterUninstall(String pkg, String label) {
        SharedPreferences fp = listPrefs();
        SharedPreferences.Editor ed = fp.edit();
        Set<String> cur = new HashSet<>(fp.getStringSet("pkgs", new HashSet<>()));
        cur.remove(pkg);
        ed.putStringSet("pkgs", cur);
        String raw = fp.getString(com.jin.freeze.core.PrefKeys.ORDER, "");
        if (!raw.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String line : raw.split("\n")) {
                String p = line.trim();
                if (p.isEmpty() || sameInstance(p, pkg, 0)) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(p);
            }
            ed.putString(com.jin.freeze.core.PrefKeys.ORDER, sb.toString());
        }
        try {
            JSONObject o = new JSONObject(fp.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}"));
            if (o.has(pkg)) {
                o.remove(pkg);
                ed.putString(com.jin.freeze.core.PrefKeys.APP_TABS, o.toString());
            }
        } catch (Exception ignored) {
        }
        try {
            JSONObject o = new JSONObject(fp.getString("app_names", "{}"));
            if (o.has(pkg)) {
                o.remove(pkg);
                ed.putString("app_names", o.toString());
            }
        } catch (Exception ignored) {
        }
        Set<String> white = new HashSet<>(fp.getStringSet("freeze_whitelist", new HashSet<>()));
        if (white.remove(pkg)) {
            ed.putStringSet("freeze_whitelist", white);
        }
        ed.apply();
        SuspendSupport.forget(this, pkg);
        selected.remove(instanceKey(pkg, 0));
        for (int i = all.size() - 1; i >= 0; i--) {
            App x = all.get(i);
            if (x != null && x.userId == 0 && pkg.equals(packagePart(x.pkg))) {
                all.remove(i);
            }
        }
        loadFreezeListKeys();
        FreezeSync.syncAsync(this);
        // 立即剔除并写回快照；同时作废旧的后台扫描，避免旧结果把刚卸载的应用加回来
        cacheAppsAsync(new ArrayList<>(all));
        render(search == null ? "" : search.getText().toString().trim());
        loading = false;
        loadGeneration++;
        loadApps();
    }

    private SharedPreferences listPrefs() {
        return getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE);
    }

    private boolean inFreezeList(App a) {
        // 用 onCreate 时缓存的名单键，避免每次判断都拷贝一遍 prefs 里的 StringSet
        return listKeys.contains(storageKey(a.pkg, a.userId));
    }

    /** 流光皮肤铺底：与主界面同款 LiquidBgView，挂在窗口最底层。 */
    private void installLiquidPageBg() {
        ViewGroup decor = (ViewGroup) getWindow().getDecorView();
        View existing = decor.findViewWithTag("liquid_page_bg");
        if (existing instanceof LiquidBgView) {
            ((LiquidBgView) existing).applyTheme();
            return;
        }
        if (existing != null) {
            return;
        }
        LiquidBgView bg = new LiquidBgView(this);
        bg.setTag("liquid_page_bg");
        decor.addView(bg, 0, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 与「冻结列表」里的移除入口同一语义：先摘名单与分组归属，再解冻；解冻失败单独报错。 */
    /** 仅从名单移除：不解冻、不卸载；分组归属与自定义顺序里的这一项一并清掉。 */
    private void removeOnlyFromList(App a) {
        SharedPreferences fp = listPrefs();
        Set<String> cur = new HashSet<>(fp.getStringSet("pkgs", new HashSet<>()));
        if (!cur.remove(storageKey(a.pkg, a.userId))) {
            return;
        }
        SharedPreferences.Editor ed = fp.edit().putStringSet("pkgs", cur);
        String raw = fp.getString(com.jin.freeze.core.PrefKeys.ORDER, "");
        if (!raw.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String line : raw.split("\n")) {
                String p = line.trim();
                if (p.isEmpty() || sameInstance(p, a.pkg, a.userId)) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(p);
            }
            ed.putString(com.jin.freeze.core.PrefKeys.ORDER, sb.toString());
        }
        try {
            JSONObject o = new JSONObject(fp.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}"));
            String listKey = storageKey(a.pkg, a.userId);
            if (o.has(listKey)) {
                o.remove(listKey);
                ed.putString(com.jin.freeze.core.PrefKeys.APP_TABS, o.toString());
            }
        } catch (Exception ignored) {
        }
        ed.apply();
        loadFreezeListKeys();
        FreezeSync.syncAsync(this);
        JinToast.show(this, "已从列表移除");
    }


    /** 更改分组页：读取冻结列表的分组配置，写回 app_tabs，与列表页共用同一份数据。 */
    private void moveToTab(App a) {
        SharedPreferences fp = listPrefs();
        List<String> ids = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<Boolean> visibles = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(fp.getString(com.jin.freeze.core.PrefKeys.TABS, ""));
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
                    visibles.add(o.optBoolean("visible", true));
                }
            }
        } catch (Exception ignored) {
        }
        if (ids.isEmpty()) {
            ids.add("user");
            names.add("用户应用");
            visibles.add(true);
            ids.add("system");
            names.add("系统应用");
            visibles.add(true);
        } else {
            // 内置分组必须始终可选：旧数据里只存了自定义分组时，补上「用户应用 / 系统应用」，
            // 否则非系统应用会被一直挡在系统应用分组之外。
            if (!ids.contains("user")) {
                ids.add(0, "user");
                names.add(0, "用户应用");
                visibles.add(0, true);
            }
            if (!ids.contains("system")) {
                int at = Math.min(1, ids.size());
                ids.add(at, "system");
                names.add(at, "系统应用");
                visibles.add(at, true);
            }
        }
        final String key = storageKey(a.pkg, a.userId);
        // 旧数据是单个分组字符串，新数据是数组；一个应用可以同时加入多个分组
        java.util.Set<String> mine = new java.util.LinkedHashSet<>();
        try {
            Object v = new JSONObject(fp.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}")).opt(key);
            if (v instanceof JSONArray) {
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) {
                    String id = arr.optString(i, "");
                    if (!id.isEmpty()) {
                        mine.add(id);
                    }
                }
            } else if (v instanceof String && !((String) v).isEmpty()) {
                mine.add((String) v);
            }
        } catch (Exception ignored) {
        }
        // 没有显式归属时按系统标记落回内置分组，当前项才不会标错
        if (mine.isEmpty()) {
            mine.add(a.system ? "system" : "user");
        }
        List<MoveTabDialog.Tab> entries = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            entries.add(new MoveTabDialog.Tab(ids.get(i), names.get(i), visibles.get(i),
                    mine.contains(ids.get(i))));
        }
        MoveTabDialog.show(this, a.label, a.icon, entries, target -> {
            // 用户应用不允许进入内置的「系统应用」分组
            if (!a.system && "system".equals(target.id)) {
                JinToast.show(this, "用户应用禁止移入系统应用分组");
                return false;
            }
            try {
                // 移动语义：覆盖原有归属，只留目标分组
                JSONObject o = new JSONObject(fp.getString(com.jin.freeze.core.PrefKeys.APP_TABS, "{}"));
                JSONArray arr = new JSONArray();
                arr.put(target.id);
                o.put(key, arr);
                fp.edit().putString(com.jin.freeze.core.PrefKeys.APP_TABS, o.toString()).apply();
                com.jin.freeze.core.sync.FreezeSync.syncAsync(this);
                JinToast.show(this, "已移动到「" + target.name + "」");
            } catch (Exception ignored) {
            }
            return true;
        });
    }

    /** 创建快捷方式：列出这个应用的页面，挑一个建桌面快捷方式 / 磁贴。 */
    private void openShortcutCreate(final App a) {
        if (a.userId != 0 || hasCloneFor(a.pkg)) {
            LaunchTarget.rememberClone(this, a.pkg, true);
        }
        startActivity(new Intent(this, ShortcutCreateActivity.class)
                .putExtra(ShortcutCreateActivity.EXTRA_PKG, a.pkg)
                .putExtra(ShortcutCreateActivity.EXTRA_USER, a.userId)
                .putExtra(ShortcutCreateActivity.EXTRA_LABEL, a.label));
    }

    /** 当前选择页里是否出现过这个包的双开实例。 */
    private boolean hasCloneFor(String pkg) {
        for (App x : all) {
            if (x.userId != 0 && pkg.equals(x.pkg)) {
                return true;
            }
        }
        return false;
    }

    private void rememberClonePackages() {
        Set<String> pkgs = new HashSet<>();
        try {
            Set<String> old = getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                    .getStringSet("clone_pkgs", null);
            if (old != null) {
                pkgs.addAll(old);
            }
        } catch (Throwable ignored) {
        }
        for (App x : all) {
            if (x.userId != 0) {
                pkgs.add(x.pkg);
            }
        }
        LaunchTarget.setClonePackages(this, pkgs);
    }

    /** 提取安装包：pm path 取 base.apk，shell 侧复制到公共下载目录。 */
    private void extractApk(final App a) {
        final String pkg = a.pkg;
        JinToast.show(this, "正在提取「" + a.label + "」的安装包…");
        new Thread(() -> {
            PrivShell.Result r = PrivShell.exec("pm path " + pkg, 15);
            String src = null;
            if (r != null && r.out != null) {
                for (String line : r.out.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("package:") && t.endsWith("/base.apk")) {
                        src = t.substring("package:".length()).trim();
                        break;
                    }
                }
            }
            if (src == null) {
                runOnUiThread(() -> JinToast.show(this, "提取失败：取不到安装包路径"));
                return;
            }
            String safe = a.label.replaceAll("[\\/:*?\"<>|]", "_");
            // 提取的安装包统一放 Download/凚/提取安装包
            java.io.File dir = new java.io.File(new java.io.File(
                    android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_DOWNLOADS), "凚"), "提取安装包");
            final String dst = new java.io.File(dir, safe + ".apk").getAbsolutePath();
            PrivShell.Result cp = PrivShell.exec(
                    "mkdir -p '" + dir.getAbsolutePath() + "' && cp '" + src + "' '" + dst + "'", 30);
            final boolean ok = cp != null && cp.code == 0;
            runOnUiThread(() -> {
                if (ok) {
                    ApkExportDone.show(this, pkg, dst, a.label);
                } else {
                    JinToast.show(this, "提取失败，请检查授权");
                }
            });
        }, "jin-extract-apk").start();
    }

    /** 选择应用页的「暂停 / 取消暂停」：走系统 suspend，成功后原地刷新格子。 */
    private void togglePause(final App a) {
        if (!root) {
            JinToast.show(this, "需要 root、Shizuku 或 Dhizuku 权限才能暂停/取消暂停");
            requestPrivAfterFail();
            return;
        }
        if (working) {
            JinToast.show(this, "正在执行其他操作，请稍后再试");
            return;
        }
        final boolean wantPause = !a.suspended;
        JinToast.show(this, wantPause ? "正在暂停「" + a.label + "」…" : "正在取消暂停…");
        new Thread(() -> {
            boolean ok;
            // 按该实例所在用户执行：分身和主应用各读各的状态，
            // 否则在分身那一格点暂停会暂停到主应用上
            if (wantPause) {
                PrivShell.Result r = SuspendSupport.suspend(this, a.pkg, a.label, a.userId);
                Boolean truth = SuspendSupport.suspendedOne(a.pkg, a.userId);
                ok = truth != null ? truth : (r != null && r.code == 0);
            } else {
                PrivShell.Result r = SuspendSupport.unsuspend(a.pkg, a.userId);
                Boolean truth = SuspendSupport.suspendedOne(a.pkg, a.userId);
                ok = truth != null ? !truth : (r != null && r.code == 0);
            }
            final boolean success = ok;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (success) {
                    a.suspended = wantPause;
                    a.frozen = wantPause;
                    render(search == null ? "" : search.getText().toString().trim());
                }
                JinToast.show(this, success
                        ? (wantPause ? "已暂停" : "已取消暂停") : "操作失败，请检查授权");
            });
        }, "jin-toggle-pause").start();
    }

    private void openAppSettings(String pkg) {
        Intent detail = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + pkg));
        detail.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(detail);
        } catch (Exception e) {
            JinToast.show(this, "无法打开系统设置");
        }
    }

    private int windowContentWidthPx() {
        View content = findViewById(android.R.id.content);
        if (content != null && content.getWidth() > 0) {
            return content.getWidth();
        }
        return getResources().getDisplayMetrics().widthPixels;
    }

    /** 名称宽度上限：宫格按格子实际宽度算（平板分屏/横竖屏后跟随），列表行保持原比例但用当前窗口宽度。 */
    private void applyCellNameWidth(Cell cell) {
        if (cell == null || cell.name == null) {
            return;
        }
        int cellSpan = cell.nameRow != null && cell.root.getWidth() > 0
                ? cell.root.getWidth() + Ui.dp(this, 8)
                : windowContentWidthPx() / COLUMNS;
        int maxW = Math.max(Ui.dp(this, 24),
                cellSpan - Ui.dp(this, 28) - Ui.dp(this, 10));
        if (cell.name.getMaxWidth() != maxW) {
            cell.name.setMaxWidth(maxW);
        }
    }

    private void pinToHome(App a) {
        // 实例键：分身和主应用各占一个快捷方式 ID
        ShortcutPin.pin(this, instanceKey(a.pkg, a.userId), a.label, a.icon);
    }

    private void bindCell(App a, Cell cell) {
        // 选择应用页固定用灰度表示已冻结，不跟随「冻结应用显示灰度图标」开关，
        // 也不显示名称左侧的雪花（那个开关只作用于冻结列表）
        if (a.frozen) {
            cell.icon.setColorFilter(GRAY);
            cell.icon.setAlpha(0.45f);
        } else {
            cell.icon.clearColorFilter();
            cell.icon.setAlpha(1f);
        }
        if (cell.snow != null) {
            cell.snow.setVisibility(View.GONE);
        }
        if (cell.name != null) {
            cell.name.setCompoundDrawables(null, null, null, null);
            // 名称过长时省略，避免撑出格子
            applyCellNameWidth(cell);
        }
        if (cell.riskBadge != null) {
            if (pickMode && a.system && SystemAppRisk.isLoaded()) {
                styleRiskBadge(cell.riskBadge, SystemAppRisk.levelOf(this, a.pkg));
                cell.riskBadge.setVisibility(View.VISIBLE);
            } else {
                cell.riskBadge.setVisibility(View.GONE);
            }
        }
        boolean sel = (batchMode || pickMode) && selected.contains(instanceKey(a.pkg, a.userId));
        cell.root.setBackground(appCardBg(sel));
    }

    /** 参考截图样式的圆角胶囊：纯色底 + 两字风险档，紧凑无前置图标。 */
    private void styleRiskBadge(TextView badge, int level) {
        Object old = badge.getTag();
        if (old instanceof Integer && (Integer) old == level) {
            return;
        }
        badge.setTag(level);
        int bgColor;
        int fgColor = 0xFFFFFFFF;
        switch (level) {
            case SystemAppRisk.SAFE:
                bgColor = 0xFF2E9E5B;
                break;
            case SystemAppRisk.MINOR:
                bgColor = 0xFFF2C94C;
                fgColor = 0xFF4A3A00;
                break;
            case SystemAppRisk.CAUTION:
                bgColor = 0xFF4FA9E8;
                break;
            case SystemAppRisk.DANGER:
                bgColor = 0xFFE5484D;
                break;
            default:
                bgColor = 0xFF8C8C8C;
                break;
        }
        badge.setText(SystemAppRisk.label(level));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        badge.setTextColor(fgColor);
        badge.setIncludeFontPadding(false);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setSingleLine(true);
        badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        GradientDrawable pill = new GradientDrawable();
        pill.setShape(GradientDrawable.RECTANGLE);
        pill.setColor(bgColor);
        pill.setCornerRadius(Ui.dp(this, 99));
        badge.setBackground(pill);
        int padH = Ui.dp(this, 6);
        int padV = Ui.dp(this, 2);
        badge.setPadding(padH, padV, padH, padV);
        badge.setCompoundDrawables(null, null, null, null);
    }

    /** 添加页内解冻：成功后恢复彩色并给出「已解冻」，失败展示 pm 真实输出。 */
    private void doPickUnfreeze(App a, Cell cell) {
        IO.execute(() -> {
            PrivShell.Result r = execPm(a.pkg, a.userId, false);
            boolean ok = applied(a, false, r);
            main.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (ok) {
                    a.frozen = false;
                    a.suspended = false;
                    bindCell(a, cell);
                    JinToast.show(this, "已解冻");
                } else {
                    Ui.smallDialog(this, "解冻失败",
                            a.label + "：" + Ui.pmReason(r, false), "知道了");
                }
            });
        });
    }

    /** 选择模式确认：把勾选的包名回传给「冻结列表」。 */
    private void finishWithPicked() {
        Intent data = new Intent();
        ArrayList<String> picked = new ArrayList<>();
        for (String key : selected) {
            picked.add(key);
        }
        data.putStringArrayListExtra(EXTRA_PICKED, picked);
        setResult(RESULT_OK, data);
        finish();
    }

    /** 用 pm 的系统真值刷新所有应用状态（别的工具冻结的也能显示成已冻结）。 */
    private void refreshFrozen() {
        if (refreshing || !root || !loaded) {
            return;
        }
        refreshing = true;
        IO.execute(() -> {
            Set<String> disabledRaw = disabledPackages();
            // Dhizuku-only 读不到 pm 停用列表：按「没有停用项」处理，冻结态看暂停真值
            if (disabledRaw == null && DhizukuGate.only(this)) {
                disabledRaw = new HashSet<>();
            }
            final Set<String> disabled = disabledRaw;
            boolean ok = disabled != null;
            // 暂停态同样算冻结：只对缓存里本机暂停过的包批量查一次
            Set<String> suspended = SuspendSupport.suspendedAmong(SuspendSupport.cached(this));
            if (!suspended.isEmpty()) {
                // 只在实际读到暂停项时回写缓存：一次读失败不把已暂停的清空
                SuspendSupport.replace(this, suspended);
            }
            Map<Integer, Set<String>> userDisabled = new HashMap<>();
            for (App a : all) {
                if (a.userId != 0 && !userDisabled.containsKey(a.userId)) {
                    userDisabled.put(a.userId, disabledPackages(a.userId));
                }
            }
            main.post(() -> {
                refreshing = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                for (App a : all) {
                    if (a.userId == 0) {
                        if (!ok) continue;
                        a.suspended = suspended.contains(a.pkg);
                        a.frozen = disabled.contains(a.pkg) || a.suspended;
                    } else {
                        Set<String> truth = userDisabled.get(a.userId);
                        if (truth != null) {
                            a.frozen = truth.contains(a.pkg);
                        }
                    }
                }
                // 状态变化后按「已冻结在前」的规则重排，避免状态变了位置不动
                render(search.getText().toString().trim());
            });
        });
    }

    private void setBatchMode(boolean on) {
        batchMode = on;
        selected.clear();
        batchBtn.setText(on ? "完成" : "批量");
        batchBar.setVisibility(on ? View.VISIBLE : View.GONE);
        rebindAllCells();
    }

    private void rebindAllCells() {
        for (App a : all) {
            Cell cell = cells.get(instanceKey(a.pkg, a.userId));
            if (cell != null) {
                bindCell(a, cell);
            }
        }
        updateBatchBar();
    }

    /** 选择应用页右上角「全选 / 反选」：只作用于当前页面显示的应用。 */
    private void togglePickAllDisplayed() {
        if (!pickMode || displayed.isEmpty()) {
            return;
        }
        int caution = 0;
        int danger = 0;
        int unknown = 0;
        List<String> sample = new ArrayList<>();
        int riskyTotal = 0;
        for (App a : displayed) {
            String key = instanceKey(a.pkg, a.userId);
            if (!selected.isEmpty() && selected.contains(key)) {
                continue;
            }
            if (!a.system) {
                continue;
            }
            int risk = SystemAppRisk.isLoaded()
                    ? SystemAppRisk.levelOf(this, a.pkg) : SystemAppRisk.UNKNOWN;
            if (!SystemAppRisk.needsConfirm(risk)) {
                continue;
            }
            if (risk == SystemAppRisk.CAUTION) {
                caution++;
            } else if (risk == SystemAppRisk.DANGER) {
                danger++;
            } else {
                unknown++;
            }
            riskyTotal++;
            if (sample.size() < 4) {
                sample.add(a.label + "（" + SystemAppRisk.label(risk) + "）");
            }
        }
        if (riskyTotal > 0) {
            StringBuilder sb = new StringBuilder();
            sb.append("本次将选择 ").append(riskyTotal).append(" 个风险应用：\n");
            if (caution > 0) {
                sb.append("· 谨慎 ").append(caution)
                        .append(" 个：压制后可能影响常用或重要功能\n");
            }
            if (danger > 0) {
                sb.append("· 危险 ").append(danger)
                        .append(" 个：压制后可能破坏系统关键部分，存在卡开机风险\n");
            }
            if (unknown > 0) {
                sb.append("· 未知 ").append(unknown)
                        .append(" 个：暂无风险数据，不代表可以安全压制\n");
            }
            sb.append("包含：").append(android.text.TextUtils.join("、", sample));
            if (riskyTotal > sample.size()) {
                sb.append(" 等");
            }
            sb.append("\n\n是否继续选择？");
            showRiskConfirmDialog("确认选择风险应用", sb.toString(), this::performTogglePickAll);
            return;
        }
        performTogglePickAll();
    }

    private void performTogglePickAll() {
        String label = pickAllDisplayedLabel();
        if ("取消全选".equals(label)) {
            // 全部取消时清空全部已选，包含切换分组/筛选前已选中的其他应用
            selected.clear();
        } else if ("全选".equals(label)) {
            for (App a : displayed) {
                selected.add(instanceKey(a.pkg, a.userId));
            }
        } else {
            for (App a : displayed) {
                String key = instanceKey(a.pkg, a.userId);
                if (!selected.remove(key)) {
                    selected.add(key);
                }
            }
        }
        for (App a : displayed) {
            Cell cell = cells.get(instanceKey(a.pkg, a.userId));
            if (cell != null) {
                bindCell(a, cell);
            }
        }
        updateBatchBar();
        refreshPickStrip();
    }

    private String pickAllDisplayedLabel() {
        if (!pickMode || displayed.isEmpty()) {
            return "全选";
        }
        int count = 0;
        for (App a : displayed) {
            if (selected.contains(instanceKey(a.pkg, a.userId))) {
                count++;
            }
        }
        if (count == 0) {
            return "全选";
        }
        if (count == displayed.size()) {
            return "取消全选";
        }
        return "反选";
    }

    private void updateBatchBar() {
        if (pickMode) {
            // 勾选到应用后：右上角全选/反选/取消全选原地切换，底部右侧出现「完成（已选 N）」
            boolean has = !selected.isEmpty();
            applyPickHintVisibility();
            boolean showPickAll = loaded && !displayed.isEmpty();
            if (pickAllBtn != null) {
                pickAllBtn.setVisibility(showPickAll ? View.VISIBLE : View.GONE);
                pickAllBtn.setText(pickAllDisplayedLabel());
            }
            if (pickFinishBar != null) {
                pickFinishBar.setVisibility(has ? View.VISIBLE : View.GONE);
            }
            if (pickFinishBtn != null) {
                pickFinishBtn.setText("添加(" + selected.size() + ")");
            }
            refreshPickStrip();
            return;
        }
        boolean has = !selected.isEmpty() && !working;
        freezeBtn.setEnabled(has);
        freezeBtn.setAlpha(has ? 1f : 0.4f);
        unfreezeBtn.setEnabled(has);
        unfreezeBtn.setAlpha(has ? 1f : 0.4f);
    }

    /**
     * 选择应用页顶部的已选图标条：与全屏列表多选时的图标条同一套密度（30dp 图标 + 6dp 间距），
     * 左缘对齐下方大图标/搜索框的 26dp；一行放不下自动折行，显示全部已选。
     */
    private void refreshPickStrip() {
        if (pickStrip == null) {
            return;
        }
        pickStrip.removeAllViews();
        if (pickStripHost != null) {
            pickStripHost.setVisibility(View.GONE);
        }
        if (!pickMode) {
            pickStrip.setVisibility(View.GONE);
            return;
        }
        List<App> picked = new ArrayList<>();
        for (App a : all) {
            if (selected.contains(instanceKey(a.pkg, a.userId))) {
                picked.add(a);
            }
        }
        if (picked.isEmpty()) {
            pickStrip.setVisibility(View.GONE);
            return;
        }
        int padStart = Ui.dp(this, 26);
        int padEnd = Ui.dp(this, 27);
        int sz = Ui.dp(this, 30);
        int gap = Ui.dp(this, 6);
        int hostW = pickStrip.getWidth();
        if (hostW <= 0 && pickStrip.getParent() instanceof View
                && ((View) pickStrip.getParent()).getWidth() > 0) {
            hostW = ((View) pickStrip.getParent()).getWidth();
        }
        if (hostW <= 0) {
            hostW = windowContentWidthPx();
        }
        int avail = Math.max(1, hostW - padStart - padEnd);
        int perRow = Math.max(1, (avail + gap) / (sz + gap));
        // 右上角「添加(N)」胶囊占位：第一行小图标避开该区域，第二行起恢复整行宽度
        int capsuleReserve = 0;
        if (pickFinishBtn != null) {
            pickFinishBtn.setText("添加(" + picked.size() + ")");
            int spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            pickFinishBtn.measure(spec, spec);
            capsuleReserve = pickFinishBtn.getMeasuredWidth() + Ui.dp(this, 12);
        }
        int firstAvail = Math.max(1, avail - capsuleReserve);
        int firstPerRow = Math.max(1, (firstAvail + gap) / (sz + gap));
        // 满行用等宽弹簧撑开：第一个贴左边缘、最后一个贴右边缘，与下方大图标两侧对齐
        int fullGap = perRow > 1 ? Math.max(gap, (avail - perRow * sz) / (perRow - 1)) : gap;
        int firstGap = firstPerRow > 1
                ? Math.max(gap, (firstAvail - firstPerRow * sz) / (firstPerRow - 1)) : gap;
        int idx = 0;
        boolean firstRow = true;
        while (idx < picked.size()) {
            int cap = firstRow ? firstPerRow : perRow;
            int end = Math.min(idx + cap, picked.size());
            boolean full = end - idx == cap;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(padStart, 0, padEnd, 0);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = Ui.dp(this, 6);
            row.setLayoutParams(rlp);
            int rowGap = full ? (firstRow ? firstGap : fullGap) : gap;
            for (int k = idx; k < end; k++) {
                App a = picked.get(k);
                if (k > idx && full && !firstRow) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                }
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(a.icon != null ? a.icon
                        : androidx.core.content.ContextCompat.getDrawable(this,
                        android.R.drawable.sym_def_app_icon));
                iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                iv.setContentDescription(a.label);
                // 跟随当前页面的图标状态：已冻结灰化压暗，未冻结保持彩色
                if (a.frozen) {
                    iv.setColorFilter(GRAY);
                    iv.setAlpha(0.45f);
                } else {
                    iv.clearColorFilter();
                    iv.setAlpha(1f);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
                if (k < end - 1) {
                    lp.rightMargin = rowGap;
                }
                row.addView(iv, lp);
            }
            pickStrip.addView(row);
            idx = end;
            firstRow = false;
        }
        if (pickStripHost != null) {
            pickStripHost.setVisibility(View.VISIBLE);
        }
        pickStrip.setVisibility(View.VISIBLE);
    }

    /** 冻结/解冻失败时按 root → Shizuku → Dhizuku 补申请一次权限；已有通道时静默跳过。 */
    private void requestPrivAfterFail() {
        PrivRequest.ensure(this, got -> {
            if (got && !isFinishing() && !isDestroyed()) {
                root = true;
                refreshFrozen();
            }
        });
    }

    private void toggle(App a) {
        if (!root) {
            JinToast.show(this, "需要 root、Shizuku 或 Dhizuku 权限才能冻结/解冻");
            requestPrivAfterFail();
            return;
        }
        if (working) {
            JinToast.show(this, "正在执行其他操作，请稍后再试");
            return;
        }
        if (!a.frozen && isWhitelisted(a.pkg, a.userId)) {
            JinToast.show(this, a.label + " 在白名单里，不会被冻结");
            return;
        }
        boolean toFreeze = !a.frozen;
        if (prefs().getBoolean(KEY_SKIP_CONFIRM, false)) {
            runToggle(a);
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        CheckBox never = new CheckBox(this);
        never.setText("以后不再提示");
        never.setTextSize(12);
        never.setTextColor(Ui.secondary(this));
        box.addView(never);
        AlertDialog confirmDlg = new AlertDialog.Builder(this)
                .setTitle((toFreeze ? "冻结 " : "解冻 ") + a.label)
                .setMessage(a.pkg + (toFreeze
                        ? "\n\n冻结后应用将无法运行，桌面入口也会消失。"
                        : "\n\n解冻后应用恢复正常使用。"))
                .setView(box)
                .setPositiveButton("确定", (d, w) -> {
                    if (never.isChecked()) {
                        prefs().edit().putBoolean(KEY_SKIP_CONFIRM, true).apply();
                    }
                    runToggle(a);
                })
                .setNegativeButton("取消", null)
                .create();
        confirmDlg.show();
        Ui.roundAlertDialog(confirmDlg);
    }

    /** 单条切换：成功后原地更新该格状态，失败把 pm 的真实输出原样展示。 */
    private void runToggle(App a) {
        final boolean toFreeze = !a.frozen;
        working = true;
        IO.execute(() -> {
            PrivShell.Result r = execPm(a.pkg, a.userId, toFreeze);
            boolean ok = applied(a, toFreeze, r);
            // 系统应用被 ROM 拦住停用时，自动降级为暂停（命令带该实例的用户）；
            // Dhizuku-only 没有 shell，冻结直接走暂停通道，但它的暂停只作用主用户
            boolean blocked = toFreeze && !ok
                    && (SuspendSupport.romBlocked(r.out)
                    || ((DhizukuGate.only(this) || AuthMode.isDhizuku(this)) && a.userId == 0));
            PrivShell.Result failShow = r;
            if (blocked) {
                PrivShell.Result s = SuspendSupport.suspend(this, a.pkg, a.label, a.userId);
                if (suspendApplied(a.pkg, a.userId, s)) {
                    ok = true;
                    if (a.userId == 0) {
                        SuspendSupport.remember(this, Collections.singleton(a.pkg));
                    }
                } else {
                    failShow = s;
                    android.util.Log.w("JinPm", "suspend fallback failed: code=" + s.code
                            + " timeout=" + s.timeout + "\n"
                            + (s.out == null ? "" : s.out.trim()));
                }
            }
            final boolean done = ok;
            final boolean suspendedNow = blocked && ok;
            final PrivShell.Result failR = failShow;
            main.post(() -> {
                working = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!done) {
                    Ui.smallDialog(this, toFreeze ? "冻结失败" : "解冻失败",
                            a.label + "：" + (blocked && !DhizukuGate.only(this)
                                    && !AuthMode.isDhizuku(this)
                                    ? Ui.NO_FREEZE_CHANNEL : Ui.pmReason(failR, toFreeze)), "知道了");
                    // 失败多半是没权限：顺手补一次可申请的授权
                    requestPrivAfterFail();
                    return;
                }
                a.frozen = toFreeze;
                a.suspended = suspendedNow;
                render(search.getText().toString().trim());
                updateBatchBar();
                refreshFrozen();
                // 长按图标菜单触发的提示走系统默认 Toast
                JinToast.show(this, toFreeze ? "已冻结" : "已解冻");
            });
        });
    }

    /**
     * 已冻结（含暂停）应用单击：撤销暂停 + 启用（需要时）后直接启动，一次点击完成，
     * 不弹二次确认；失败只给一句短原因。
     */
    private void unfreezeAndOpen(App a) {
        if (!root) {
            JinToast.show(this, "需要 root、Shizuku 或 Dhizuku 权限才能解冻并打开");
            requestPrivAfterFail();
            return;
        }
        if (working) {
            return;
        }
        working = true;
        IO.execute(() -> {
            PrivShell.Result r = null;
            boolean ok;
            // 仅 Shizuku、主用户且非暂停态：按 Hail 方式走 binder 直接启用并回读校验；
            // 失败或暂停态仍走原来的完整 pm 解冻路径，Root / Dhizuku 不受影响。
            if (a.userId == 0 && !a.suspended
                    && !SuspendSupport.cached(this).contains(a.pkg)
                    && SuspendSupport.enableFastShizuku(this, a.pkg, a.userId)) {
                ok = true;
                SuspendSupport.forget(this, a.pkg);
            } else {
                r = execPm(a.pkg, a.userId, false);
                ok = applied(a, false, r);
            }
            // 撤销暂停失败时单独给一句，不落到通用的「启用未生效」
            final boolean okFinal = ok;
            final PrivShell.Result rFinal = r;
            final String failReason = !okFinal && a.userId == 0
                    && SuspendSupport.cached(this).contains(a.pkg)
                    && Boolean.TRUE.equals(SuspendSupport.suspendedOne(a.pkg))
                    ? "本机不允许取消暂停，无法打开" : null;
            main.post(() -> {
                working = false;
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (!okFinal) {
                    Ui.smallDialog(this, "解冻失败，无法打开",
                            a.label + "：" + (failReason != null
                                    ? failReason : Ui.pmReason(rFinal, false)), "知道了");
                    requestPrivAfterFail();
                    refreshFrozen();
                    return;
                }
                a.frozen = false;
                a.suspended = false;
                render(search.getText().toString().trim());
                refreshFrozen();
                launch(a);
            });
        });
    }

    /** 批量冻结/解冻选中的应用：逐条执行并汇总成功/失败，失败项带 pm 原始报错。 */
    /** 全局「保留桌面图标」开关：没设置过偏好时用它兜底。 */
    private boolean keepLauncherIcon() {
        return getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.KEEP_LAUNCHER_ICON, false);
    }

    private void runBatch(boolean freeze) {
        final List<App> targetApps = new ArrayList<>();
        for (App a : all) {
            if (selected.contains(instanceKey(a.pkg, a.userId))) {
                targetApps.add(a);
            }
        }
        if (freeze) {
            // 白名单应用任何通道都不冻，批量冻结时直接跳过
            int before = targetApps.size();
            targetApps.removeIf(a -> isWhitelisted(a.pkg, a.userId));
            int skipped = before - targetApps.size();
            if (skipped > 0) {
                JinToast.show(this, "已跳过白名单应用 " + skipped + " 个");
            }
        }
        if (targetApps.isEmpty()) {
            return;
        }
        working = true;
        updateBatchBar();
        freezeBtn.setText(freeze ? "冻结中…" : "一键冻结");
        unfreezeBtn.setText(freeze ? "一键解冻" : "解冻中…");
        IO.execute(() -> {
            final boolean dhizuku = DhizukuGate.only(this);
            Map<String, PrivShell.Result> results = new HashMap<>();
            Set<String> degraded = new HashSet<>();
            for (App app : targetApps) {
                String pkg = app.pkg;
                // 冻结方式跟随每应用偏好：暂停组走 suspend，冻结组走 disable-user；Dhizuku 只能暂停
                boolean pause = freeze && (dhizuku || AuthMode.isDhizuku(this)
                        || (app.userId == 0 && com.jin.freeze.core.FreezeStyle.usePause(
                                this, instanceKey(pkg, app.userId), pkg, keepLauncherIcon())));
                PrivShell.Result r;
                if (pause && app.userId == 0) {
                    PrivShell.exec("pm enable --user 0 " + pkg + " >/dev/null 2>&1", 15);
                    r = SuspendSupport.suspend(this, pkg, app.label);
                    if (r != null && r.code == 0) {
                        com.jin.freeze.core.FreezeStyle.set(this, instanceKey(pkg, app.userId),
                                com.jin.freeze.core.FreezeStyle.PAUSE);
                    }
                } else {
                    r = execPm(pkg, app.userId, freeze);
                    if (freeze && app.userId == 0 && r != null && r.code == 0) {
                        com.jin.freeze.core.FreezeStyle.set(this, instanceKey(pkg, app.userId),
                                com.jin.freeze.core.FreezeStyle.FREEZE);
                    }
                }
                results.put(instanceKey(pkg, app.userId), r);
                // 分身实例使用带用户 ID 的 pm 命令；暂停降级暂只保留主用户路径。
                // Dhizuku-only 没有 shell，冻结直接走暂停通道。
                if (!pause && freeze && app.userId == 0
                        && (SuspendSupport.romBlocked(r.out)
                        || dhizuku || AuthMode.isDhizuku(this))) {
                    degraded.add(pkg);
                    results.put(instanceKey(pkg, app.userId),
                            SuspendSupport.suspend(this, pkg, app.label));
                }
            }
            // 批量只回读一次真值，逐包按「是否已在目标状态」判成败
            Set<String> truth = disabledPackages();
            // 降级通道真值同样只批量读一次：冻结查「停用没成功的」，解冻查本机暂停过的
            Set<String> suspendCandidates = new HashSet<>();
            for (App app : targetApps) {
                if (app.userId == 0) {
                    suspendCandidates.add(app.pkg);
                }
            }
            if (freeze) {
                if (truth != null) {
                    suspendCandidates.removeIf(pkg -> truth.contains(pkg));
                }
            } else {
                suspendCandidates.retainAll(SuspendSupport.cached(this));
            }
            Set<String> suspendedTruth = SuspendSupport.suspendedAmong(suspendCandidates);
            if (freeze) {
                SuspendSupport.remember(this, suspendedTruth);
                // 本轮写入的冻结方式偏好同步给 Xposed 层
                com.jin.freeze.core.sync.FreezeSync.syncAsync(this);
            } else {
                Set<String> next = SuspendSupport.cached(this);
                next.removeAll(suspendCandidates);
                next.addAll(suspendedTruth);
                SuspendSupport.replace(this, next);
            }
            int okCount = 0;
            List<String> fails = new ArrayList<>();
            for (App app : targetApps) {
                String pkg = app.pkg;
                String key = instanceKey(pkg, app.userId);
                PrivShell.Result r = results.get(key);
                boolean ok;
                if (app.userId != 0) {
                    ok = isPmOk(r);
                } else if (truth != null || dhizuku) {
                    boolean dis = truth != null && truth.contains(pkg);
                    ok = freeze ? (dis || suspendedTruth.contains(pkg))
                            : (!dis && !suspendedTruth.contains(pkg));
                } else {
                    ok = isPmOk(r);
                }
                if (ok) {
                    okCount++;
                } else {
                    fails.add(app.label + "：" + (degraded.contains(pkg) && !dhizuku
                            ? Ui.NO_FREEZE_CHANNEL : Ui.pmReason(r, freeze)));
                }
            }
            final int okFinal = okCount;
            main.post(() -> {
                working = false;
                freezeBtn.setText("一键冻结");
                unfreezeBtn.setText("一键解冻");
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setBatchMode(false);
                // 批量结束后按系统真值重新读一次状态，避免显示与实际不一致
                refreshFrozen();
                if (!fails.isEmpty()) {
                    // 有失败项：顺手补一次可申请的授权
                    requestPrivAfterFail();
                }
                StringBuilder sb = new StringBuilder();
                sb.append("成功 ").append(okFinal).append(" 个，失败 ")
                        .append(fails.size()).append(" 个");
                for (String f : fails) {
                    sb.append("\n\n").append(f);
                }
                AlertDialog doneDlg = new AlertDialog.Builder(this)
                        .setTitle(freeze ? "批量冻结完成" : "批量解冻完成")
                        .setMessage(sb.toString())
                        .setPositiveButton("知道了", null)
                        .create();
                doneDlg.show();
                Ui.roundAlertDialog(doneDlg);
            });
        });
    }


    private PrivShell.Result execPm(String pkg, int userId, boolean freeze) {
        // Dhizuku-only 没有 shell：解冻走取消暂停通道（冻结走 runToggle/runBatch 的降级暂停）
        if (!freeze && userId == 0 && DhizukuGate.only(this)) {
            return SuspendSupport.unsuspend(pkg);
        }
        String cmd = freeze
                ? "pm disable-user --user " + userId + " " + pkg
                : "pm unsuspend --user " + userId + " " + pkg
                + "; pm enable --user " + userId + " " + pkg;
        PrivShell.Result r = RootFreeze.execPm(this, pkg, userId, freeze, cmd, 30).result;
        // pm 只能撤销 pm 自己建的暂停：凚的 root 通道/锁屏/划卡建的是 suspender=com.android.shell，
        // 遇到这种暂停 pm 会打印 true 却不生效，这里按候选 suspender 用 CLI 再撤一次
        if (!freeze && userId == 0 && r.out != null
                && r.out.contains("new suspended state: true")
                && SuspendSupport.clearForeignSuspension(pkg)) {
            r = PrivShell.exec("pm enable --user 0 " + pkg, 30);
        }
        return r;
    }

    /**
     * 系统真值：pm list packages -d。
     * null = 没读到（超时 / 命令失败）；空集合 = 读到且确实没有冻结项，
     * 两者必须分开，否则「一个都没冻结」会被当成读取失败。
     */
    private Set<String> disabledPackages() {
        return disabledPackages(0);
    }

    /** 读指定用户下的停用包：分身必须按自己的用户查。 */
    private Set<String> disabledPackages(int userId) {
        PrivShell.Result r = PrivShell.exec("pm list packages -d --user " + userId, 30);
        if (r.timeout) {
            return null;
        }
        Set<String> set = new HashSet<>();
        boolean any = false;
        if (r.out != null) {
            for (String line : r.out.split("\n")) {
                String t = line.trim();
                if (t.startsWith("package:")) {
                    set.add(t.substring("package:".length()).trim());
                    any = true;
                }
            }
        }
        if (!any && r.code != 0) {
            return null;
        }
        return set;
    }

    /**
     * 以系统真值判定这一步是否已生效：
     * 冻结 = 在禁用列表里，或（降级通道）处于暂停态；
     * 解冻 = 既不在禁用列表，也确实退出了暂停。
     */
    /** 按应用实例判定：分身查不到主用户禁用列表，只能按命令输出判断。 */
    private boolean applied(App a, boolean freeze, PrivShell.Result r) {
        if (a.userId != 0) {
            // 分身的停用名单按该用户读；冻结还额外认一次该用户的暂停真值
            Set<String> cloneTruth = disabledPackages(a.userId);
            if (cloneTruth != null && freeze == cloneTruth.contains(a.pkg)) {
                return true;
            }
            if (freeze && Boolean.TRUE.equals(
                    SuspendSupport.suspendedOne(a.pkg, a.userId))) {
                return true;
            }
            return isPmOk(r);
        }
        return applied(a.pkg, freeze, r);
    }

    private boolean applied(String pkg, boolean freeze, PrivShell.Result r) {
        Set<String> truth = disabledPackages();
        if (truth == null) {
            // Dhizuku-only 读不到停用列表：按暂停真值判，读不到才看命令结果
            if (DhizukuGate.only(this)) {
                Boolean s = SuspendSupport.suspendedOne(pkg);
                return s == null ? isPmOk(r) : (freeze ? s : !s);
            }
            return isPmOk(r);
        }
        if (freeze) {
            if (truth.contains(pkg)) {
                return true;
            }
            return Boolean.TRUE.equals(SuspendSupport.suspendedOne(pkg));
        }
        if (truth.contains(pkg)) {
            return false;
        }
        // 只对本机暂停过的包额外确认一次「确实退出暂停」
        if (SuspendSupport.cached(this).contains(pkg)) {
            Boolean s = SuspendSupport.suspendedOne(pkg);
            if (Boolean.TRUE.equals(s)) {
                return false;
            }
            if (s == null && !isPmOk(r)) {
                return false;
            }
            SuspendSupport.forget(this, pkg);
        }
        return true;
    }


    private boolean suspendApplied(String pkg, int userId, PrivShell.Result r) {
        if (Boolean.TRUE.equals(SuspendSupport.suspendedOne(pkg, userId))) {
            return true;
        }
        return isPmOk(r) && !SuspendSupport.romBlocked(r == null ? null : r.out);
    }

    /** 真值读不到时的兜底：退出码为 0 且输出里没有报错关键字才算成功。 */
    private boolean isPmOk(PrivShell.Result r) {
        if (r == null || r.timeout || r.code != 0) {
            return false;
        }
        String low = r.out == null ? "" : r.out.toLowerCase(Locale.ROOT);
        return !low.contains("error") && !low.contains("exception")
                && !low.contains("failure") && !low.contains("denied");
    }


    private void launch(App a) {
        // 分身要在它自己的用户下解析启动组件：主应用被冻结时 PackageManager 会返回 null，
        // 直接判定「没有可启动的界面」，而桌面仍能打开双开
        if (a.userId != 0) {
            String comp = resolveCloneLauncher(a.pkg, a.userId);
            if (comp == null) {
                JinToast.show(this, "该应用没有可启动的界面");
                return;
            }
            PrivShell.Result r = PrivShell.exec(
                    "am start --user " + a.userId + " -n " + comp
                            + " --ez com.jin.freeze.extra.JIN_OPEN true", 15);
            if (r == null || r.timeout || (r.out != null && r.out.contains("Error"))) {
                PrivShell.exec("am start --user " + a.userId
                        + " -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "
                        + a.pkg + " --ez com.jin.freeze.extra.JIN_OPEN true", 15);
            }
            return;
        }
        Intent i = LaunchTarget.appLaunchIntent(this, a.pkg);
        if (i == null) {
            JinToast.show(this, "该应用没有可启动的界面");
            return;
        }
        // 有双开时直接用 startActivity 会弹「主应用还是双开」：在后台线程明确 --user 0 启动
        final Intent launch = i;
        launch.putExtra(com.jin.freeze.core.LaunchTarget.EXTRA_JIN_OPEN, true);
        IO.execute(() -> {
            String comp = launch.getComponent() == null ? null
                    : launch.getComponent().flattenToShortString();
            boolean done = false;
            if (comp != null && PrivShell.available()) {
                PrivShell.Result r = PrivShell.exec("am start --user 0 -n " + comp
                        + " --ez com.jin.freeze.extra.JIN_OPEN true", 15);
                done = r != null && !r.timeout && r.out != null && !r.out.contains("Error");
            }
            if (!done) {
                main.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    try {
                        startActivity(launch);
                    } catch (Exception e) {
                        JinToast.show(this, "打开失败：" + e.getClass().getSimpleName());
                    }
                });
            }
        });
    }

    /** 在分身用户下解析启动组件（「包/类」）；解析不到返回 null。 */
    private String resolveCloneLauncher(String pkg, int userId) {
        // 注意必须带 -a/-c/-p：resolve-activity 的位置参数是 URI，不是包名
        PrivShell.Result r = PrivShell.exec("cmd package resolve-activity --brief --user "
                + userId + " -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p "
                + pkg + " | tail -n 1", 10);
        String out = r.out == null ? "" : r.out.trim();
        if (out.contains("/")) {
            return out;
        }
        Intent i = LaunchTarget.appLaunchIntent(this, pkg);
        if (i != null && i.getComponent() != null) {
            return i.getComponent().flattenToShortString();
        }
        return null;
    }
}
