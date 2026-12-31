package com.jin.freeze.widget;

import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.TagIndex;
import com.jin.freeze.ui.BaseActivity;
import com.jin.freeze.ui.LiquidBgView;
import com.jin.freeze.ui.PillStyle;
import com.jin.freeze.ui.Skin;
import com.jin.freeze.ui.Ui;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 桌面「大文件夹」小组件的配置页（原生 Java 实现，不依赖 Compose）。
 *
 * <p>字段对齐 Hail：标题（留空隐藏）、显示应用名、背景透明度、图标大小、应用多选。
 * 保存后写 {@link JinFolderWidgetStore} 并刷新所有小组件。
 */
public class JinFolderWidgetConfigureActivity extends BaseActivity {

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    private EditText titleEdit;
    private boolean showNamesOn;
    private FrameLayout namesTrack;
    private SeekBar alphaSeek;
    private SeekBar buttonSeek;
    private SeekBar iconSeek;
    private SeekBar columnsSeek;
    private TextView alphaValue;
    private TextView buttonValue;
    private TextView iconValue;
    private TextView columnsValue;
    private TextView pickAllBtn;
    /** 加载配置到界面时置 true，避免初始化回调误触发保存。 */
    private boolean loadingConfig;
    private final List<String> appKeys = new ArrayList<>();
    /** 选中的应用实例键（跨标签保留，保存时按 appKeys 去重）。 */
    private final Set<String> selectedKeys = new LinkedHashSet<>();
    private final Map<String, List<String>> byTag = new LinkedHashMap<>();
    private final Map<String, TextView> chipViews = new LinkedHashMap<>();
    private LinearLayout tagChips;
    private LinearLayout appListContainer;
    private String currentTagId;
    private JinFolderWidgetStore.Config config;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (intent != null) {
            widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_CANCELED);
            finish();
            return;
        }
        config = JinFolderWidgetStore.load(this, widgetId);
        // 与「选择应用」页同一套页面底（默认/流光/光影等皮肤铺色光底，胶囊和卡片才和选择页一致）
        boolean plainSkin = Skin.get(this) == Skin.DEFAULT || Skin.classic(this);
        if (!plainSkin) {
            ViewGroup decor = (ViewGroup) getWindow().getDecorView();
            if (!(decor.findViewWithTag("liquid_page_bg") instanceof LiquidBgView)) {
                LiquidBgView bg = new LiquidBgView(this);
                bg.setTag("liquid_page_bg");
                decor.addView(bg, 0, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
            View content = findViewById(android.R.id.content);
            if (content != null) {
                content.setBackgroundColor(Color.TRANSPARENT);
            }
        }
        setContentView(buildUi());
        applyConfigToUi();
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        titleEdit.post(() -> {
            titleEdit.clearFocus();
            titleEdit.setCursorVisible(false);
        });
    }

    @Override
    public void onBackPressed() {
        cancel();
    }

    private void cancel() {
        setResult(RESULT_CANCELED);
        finish();
    }

    /** 点右上角「保存」：把当前界面状态写入配置并刷新桌面小组件。 */
    private void save() {
        JinFolderWidgetStore.Config cfg = collectConfigFromUi();
        config = cfg;
        persistConfigAndFinish(cfg);
    }

    private JinFolderWidgetStore.Config collectConfigFromUi() {
        JinFolderWidgetStore.Config cfg = new JinFolderWidgetStore.Config();
        cfg.title = titleEdit.getText() == null ? "" : titleEdit.getText().toString();
        cfg.showNames = showNamesOn;
        cfg.backgroundAlpha = 255 - Math.round(alphaSeek.getProgress() * 255f / 100f);
        cfg.buttonAlpha = 255 - Math.round(buttonSeek.getProgress() * 255f / 100f);
        cfg.iconSize = JinFolderWidgetStore.MIN_ICON_SIZE + iconSeek.getProgress();
        cfg.columns = JinFolderWidgetStore.MIN_COLUMNS + columnsSeek.getProgress();
        cfg.apps = new ArrayList<>();
        for (String key : appKeys) {
            if (selectedKeys.contains(key)) {
                cfg.apps.add(key);
            }
        }
        return cfg;
    }

    private void persistConfigAndFinish(JinFolderWidgetStore.Config cfg) {
        JinFolderWidgetStore.save(this, widgetId, cfg);
        JinFolderWidgetProvider.refreshAll(getApplicationContext());
        Intent result = new Intent();
        result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        setResult(RESULT_OK, result);
        finish();
    }

    private int col(int resId) {
        return getColor(resId);
    }

    private void addHeaderNavigation(LinearLayout header) {
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(col(R.color.text_primary));
        back.setGravity(Gravity.CENTER);
        back.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 10), Ui.dp(this, 4));
        back.setTranslationY(-Ui.dp(this, 2));
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView title = new TextView(this);
        title.setText(R.string.widget_config_title);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(col(R.color.text_primary));
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void addHeaderSaveButton(LinearLayout header) {
        // 右上角「保存」文字按钮
        TextView saveBtn = new TextView(this);
        saveBtn.setText("保存");
        saveBtn.setTextSize(15);
        saveBtn.setTypeface(Typeface.DEFAULT_BOLD);
        saveBtn.setTextColor(col(R.color.blue));
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6));
        saveBtn.setClickable(true);
        saveBtn.setFocusable(true);
        saveBtn.setOnClickListener(v -> save());
        final LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        header.addView(saveBtn, saveLp);
        // 「保存」右边缘与下方「全选」右边缘对齐（同样按四列宫格最后图标右缘计算）
        header.post(() -> {
            int w = header.getWidth();
            if (w > 0) {
                int full = Math.max(0, Math.round(w / 8f - Ui.dp(this, 30)));
                saveLp.rightMargin = Math.max(0, full - Ui.dp(this, 2));
                saveBtn.setLayoutParams(saveLp);
            }
        });
    }

    private void buildConfigHeader(LinearLayout root) {
        // 标题栏
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        addHeaderNavigation(header);
        addHeaderSaveButton(header);
        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void bindTitleEditInteractions(LinearLayout titleCard) {
        titleCard.setOnClickListener(v -> {
            titleEdit.requestFocus();
            titleEdit.setCursorVisible(true);
            titleEdit.setSelection(titleEdit.getText().length());
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                            getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(titleEdit,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
        titleEdit.setOnFocusChangeListener((v, hasFocus) -> {
            titleEdit.setCursorVisible(hasFocus);
        });
    }

    private void watchTitleImeVisibility(LinearLayout root) {
        // 输入法收起时停止光标闪动并恢复未编辑状态
        final boolean[] imeWasVisible = {false};
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            android.graphics.Rect vis = new android.graphics.Rect();
            getWindow().getDecorView().getWindowVisibleDisplayFrame(vis);
            int rootH = v.getRootView().getHeight();
            boolean imeVisible = rootH - vis.bottom > Ui.dp(this, 120);
            if (imeVisible == imeWasVisible[0]) {
                return;
            }
            imeWasVisible[0] = imeVisible;
            if (!imeVisible) {
                if (titleEdit.hasFocus()) {
                    titleEdit.clearFocus();
                }
                titleEdit.setCursorVisible(false);
            } else if (titleEdit.hasFocus()) {
                titleEdit.setCursorVisible(true);
            }
        });
    }

    private void addTitleCard(LinearLayout topRow, LinearLayout root) {
        LinearLayout titleCard = card();
        titleCard.setOrientation(LinearLayout.HORIZONTAL);
        titleCard.setGravity(Gravity.CENTER_VERTICAL);
        titleCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        titleCard.setMinimumHeight(Ui.dp(this, 52));
        titleCard.setClickable(true);
        titleCard.setFocusable(true);
        TextView titleLabel = label(getString(R.string.widget_folder_title_label));
        titleLabel.setTextSize(13);
        titleLabel.setSingleLine(true);
        titleCard.addView(titleLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // 无下横线：点标题卡片任意位置直接进入标题输入
        LinearLayout titleInputCol = new LinearLayout(this);
        titleInputCol.setOrientation(LinearLayout.VERTICAL);
        titleEdit = new EditText(this);
        titleEdit.setSingleLine(true);
        titleEdit.setInputType(InputType.TYPE_CLASS_TEXT);
        titleEdit.setTextSize(13);
        titleEdit.setTextColor(col(R.color.text_primary));
        titleEdit.setHintTextColor(col(R.color.text_secondary));
        titleEdit.setHint(R.string.widget_folder_title_hint);
        titleEdit.setBackground(null);
        titleEdit.setPadding(0, 0, 0, 0);
        titleEdit.setCursorVisible(false);
        titleInputCol.addView(titleEdit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams tcolLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tcolLp.leftMargin = Ui.dp(this, 2);
        titleCard.addView(titleInputCol, tcolLp);
        bindTitleEditInteractions(titleCard);
        watchTitleImeVisibility(root);
        LinearLayout.LayoutParams titleClp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topRow.addView(titleCard, titleClp);
    }

    private void addNamesCard(LinearLayout topRow) {
        LinearLayout namesCard = card();
        namesCard.setOrientation(LinearLayout.HORIZONTAL);
        namesCard.setGravity(Gravity.CENTER_VERTICAL);
        namesCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        namesCard.setMinimumHeight(Ui.dp(this, 52));
        namesCard.setClickable(true);
        namesCard.setFocusable(true);
        TextView namesLabel = label(getString(R.string.widget_show_app_names));
        namesLabel.setTextSize(13);
        namesLabel.setSingleLine(true);
        namesCard.addView(namesLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 「小组件应用名」开关与凚设置页同款：横向圆角轨道 + 白色圆钮（30×14dp，圆钮 10dp）
        namesTrack = buildSettingsSwitch(showNamesOn);
        LinearLayout.LayoutParams ntlp = new LinearLayout.LayoutParams(
                Ui.dp(this, 30), Ui.dp(this, 14));
        ntlp.leftMargin = Ui.dp(this, 6);
        namesCard.addView(namesTrack, ntlp);
        namesCard.setOnClickListener(v -> {
            showNamesOn = !showNamesOn;
            updateSettingsSwitch(namesTrack, showNamesOn);
        });
        LinearLayout.LayoutParams namesClp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        namesClp.leftMargin = Ui.dp(this, 10);
        topRow.addView(namesCard, namesClp);
    }

    private void addTitleAndNamesRow(LinearLayout root) {
        // 小组件标题 + 小组件应用名：同一排、左右各半，各自独立卡片，每张小卡只留一行
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        addTitleCard(topRow, root);

        addNamesCard(topRow);

        root.addView(topRow, cardParams());
    }

    private void addAlphaSliderRow(LinearLayout optsCard) {
        alphaSeek = new SeekBar(this);
        applyPrettySeekBar(alphaSeek);
        alphaSeek.setMax(100);
        alphaValue = sliderValueText();
        optsCard.addView(sliderRow(getString(R.string.widget_background_alpha_title),
                alphaSeek, alphaValue));
        alphaSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                alphaValue.setText(getString(R.string.widget_background_alpha, progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void addButtonAlphaSliderRow(LinearLayout optsCard) {
        buttonSeek = new SeekBar(this);
        applyPrettySeekBar(buttonSeek);
        buttonSeek.setMax(100);
        buttonValue = sliderValueText();
        optsCard.addView(sliderRow(getString(R.string.widget_button_alpha_title),
                buttonSeek, buttonValue));
        buttonSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                buttonValue.setText(getString(R.string.widget_button_alpha, progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void addIconSizeSliderRow(LinearLayout optsCard) {
        iconSeek = new SeekBar(this);
        applyPrettySeekBar(iconSeek);
        iconSeek.setMax(JinFolderWidgetStore.MAX_ICON_SIZE - JinFolderWidgetStore.MIN_ICON_SIZE);
        iconValue = sliderValueText();
        optsCard.addView(sliderRow(getString(R.string.widget_icon_size_title),
                iconSeek, iconValue));
        iconSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                iconValue.setText(getString(R.string.widget_icon_size_value,
                        JinFolderWidgetStore.MIN_ICON_SIZE + progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void addColumnsSliderRow(LinearLayout optsCard) {
        columnsSeek = new SeekBar(this);
        applyPrettySeekBar(columnsSeek);
        columnsSeek.setMax(JinFolderWidgetStore.MAX_COLUMNS - JinFolderWidgetStore.MIN_COLUMNS);
        columnsValue = sliderValueText();
        optsCard.addView(sliderRow(getString(R.string.widget_columns_title),
                columnsSeek, columnsValue));
        columnsSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                columnsValue.setText(getString(R.string.widget_columns_value,
                        JinFolderWidgetStore.MIN_COLUMNS + progress));
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
    }

    private void addWidgetOptionsCard(LinearLayout root) {
        // 透明度 + 图标大小
        LinearLayout optsCard = card();
        addSpace(optsCard, 2);

        addAlphaSliderRow(optsCard);

        addButtonAlphaSliderRow(optsCard);

        addIconSizeSliderRow(optsCard);

        addColumnsSliderRow(optsCard);
        root.addView(optsCard, cardParams());
    }

    private void addAppsPickerCard(LinearLayout root) {
        // 应用多选
        LinearLayout appsCard = card();
        if (!plainSkin()) {
            // 与「选择应用」页一致：胶囊和宫格直接铺在皮肤页底上，不再套白色大卡片；
            // 同时去掉左右内边距，让胶囊/宫格外边缘与上方卡片框左右两边对齐
            appsCard.setBackground(null);
            appsCard.setPadding(0, 0, 0, 0);
        }
        LinearLayout appsHeader = buildAppsPickerHeader();
        appsCard.addView(appsHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        populateAppsPickerBody(appsCard);
        root.addView(appsCard, cardParams());
    }

    private LinearLayout buildAppsPickerHeader() {
        LinearLayout appsHeader = new LinearLayout(this);
        appsHeader.setOrientation(LinearLayout.HORIZONTAL);
        appsHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView appsTitle = label(getString(R.string.widget_folder_apps));
        appsHeader.addView(appsTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 右上角只保留「全选」文字按钮，字号与「点击应用可单/多选」一致
        pickAllBtn = pickTextButton("全选");
        pickAllBtn.setOnClickListener(v -> toggleAll());
        final LinearLayout.LayoutParams pallLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        appsHeader.addView(pickAllBtn, pallLp);
        // 右边缘对齐宫格最后一个图标的右边缘：列宽四分之一，图标居中，距右边 = 行宽/8 - 图标半宽
        appsHeader.post(() -> {
            int rowW = appsHeader.getWidth();
            if (rowW > 0) {
                int mr = Math.max(0, Math.round(rowW / 8f - Ui.dp(this, 30)));
                pallLp.rightMargin = mr;
                pickAllBtn.setLayoutParams(pallLp);
            }
        });
        return appsHeader;
    }

    private void populateAppsPickerBody(LinearLayout appsCard) {
        resetAppsPickerState();
        if (appKeys.isEmpty()) {
            addEmptyAppsPlaceholder(appsCard);
        } else {
            buildTaggedApps(appsCard);
        }
    }

    private void resetAppsPickerState() {
        appKeys.clear();
        selectedKeys.clear();
        byTag.clear();
        chipViews.clear();
        appKeys.addAll(JinFolderWidgetStore.availableApps(this));
    }

    private void addEmptyAppsPlaceholder(LinearLayout appsCard) {
        TextView empty = new TextView(this);
        empty.setText(R.string.widget_folder_no_apps);
        empty.setTextSize(14);
        empty.setTextColor(col(R.color.text_secondary));
        empty.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
        appsCard.addView(empty);
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        if (plainSkin()) {
            scroll.setBackgroundColor(col(R.color.page_bg));
        } else {
            scroll.setBackgroundColor(Color.TRANSPARENT);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 18);
        root.setPadding(pad, Ui.dp(this, 14), pad, Ui.dp(this, 28));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildConfigHeader(root);
        addSpace(root, 12);

        addTitleAndNamesRow(root);

        addWidgetOptionsCard(root);

        addAppsPickerCard(root);

        return scroll;
    }

    private void collectAppsByTag() {
        // 分组沿用凚列表的自定义分组（用户应用 / 自定义标签）；下面固定再提供「全部应用」，
        // 避免名单跨多个分组（尤其 Shizuku 设备上用户应用 + 系统应用）时配置页看不全。
        Map<String, List<String>> tagMap = TagIndex.tagsOfKeys(this, appKeys);
        for (String key : appKeys) {
            List<String> tagIds = tagMap.get(key);
            if (tagIds == null || tagIds.isEmpty()) {
                tagIds = java.util.Collections.singletonList("user");
            }
            for (String tagId : tagIds) {
                List<String> list = byTag.get(tagId);
                if (list == null) {
                    list = new ArrayList<>();
                    byTag.put(tagId, list);
                }
                if (!list.contains(key)) {
                    list.add(key);
                }
            }
        }
    }

    private void buildTagChipBar(LinearLayout parent) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        tagChips = new LinearLayout(this);
        tagChips.setOrientation(LinearLayout.HORIZONTAL);
        tagChips.setGravity(Gravity.CENTER_VERTICAL);
        hsv.addView(tagChips, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Ui.dp(this, 10);
        hlp.bottomMargin = Ui.dp(this, 4);
        parent.addView(hsv, hlp);
    }

    private void buildTagChips(List<String> visibleTags) {
        for (TagIndex.Tag tag : TagIndex.tabs(this)) {
            List<String> keys = byTag.get(tag.id);
            if (keys == null || keys.isEmpty()) {
                continue;
            }
            visibleTags.add(tag.id);
            TextView chip = new TextView(this);
            chip.setText(tag.name);
            chip.setTextSize(13);
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 16), Ui.dp(this, 7),
                    Ui.dp(this, 16), Ui.dp(this, 7));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!chipViews.isEmpty()) {
                clp.leftMargin = Ui.dp(this, 8);
            }
            chip.setOnClickListener(v -> selectTag(tag.id));
            tagChips.addView(chip, clp);
            chipViews.put(tag.id, chip);
        }
    }

    private void addAllAppsChip(List<String> visibleTags) {
        byTag.put("all", new ArrayList<>(appKeys));
        TextView chip = new TextView(this);
        chip.setText("全部应用");
        chip.setTextSize(13);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setSingleLine(true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(Ui.dp(this, 16), Ui.dp(this, 7),
                Ui.dp(this, 16), Ui.dp(this, 7));
        chip.setOnClickListener(v -> selectTag("all"));
        tagChips.addView(chip);
        chipViews.put("all", chip);
        visibleTags.add("all");
    }

    private void buildAppListContainer(LinearLayout parent) {
        appListContainer = new LinearLayout(this);
        appListContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 2);
        parent.addView(appListContainer, llp);
    }

    private void buildTaggedApps(LinearLayout parent) {
        collectAppsByTag();

        buildTagChipBar(parent);

        List<String> visibleTags = new ArrayList<>();
        // 「全部应用」固定排在第一并默认选中：名单跨多个分组时也能一次看全、全选。
        addAllAppsChip(visibleTags);
        buildTagChips(visibleTags);

        buildAppListContainer(parent);
        selectTag(visibleTags.get(0));
    }

    private void selectTag(String tagId) {
        currentTagId = tagId;
        for (Map.Entry<String, TextView> e : chipViews.entrySet()) {
            boolean on = e.getKey().equals(tagId);
            TextView chip = e.getValue();
            // 未选/选中底与文字色完全复用「选择应用」页的胶囊口径（含适配当前皮肤）
            chip.setBackground(PillStyle.bgStrong(this, on));
            chip.setTextColor(PillStyle.textColor(this, on));
        }
        rebuildAppRows();
    }

    private void buildAppGrid(List<String> keys) {
        // 宫格：每行 4 个，列间 8dp 间隔，最左/最右卡片边缘与上方卡片框对齐
        final int cols = 4;
        final int gap = Ui.dp(this, 8);
        LinearLayout row = null;
        for (int i = 0; i < keys.size(); i++) {
            int col = i % cols;
            if (col == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Ui.dp(this, 6);
                appListContainer.addView(row, rlp);
            } else {
                View spacer = new View(this);
                // 纯占位 View 若用 WRAP_CONTENT，会被 ScrollView 量成整屏高，把后续行挤出可见区域
                row.addView(spacer, new LinearLayout.LayoutParams(gap, 1));
            }
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.topMargin = Ui.dp(this, 4);
            clp.bottomMargin = Ui.dp(this, 4);
            row.addView(buildAppCell(keys.get(i)), clp);
        }
        fillEmptyGridTail(row, keys.size(), cols, gap);
    }

    private void fillEmptyGridTail(LinearLayout row, int used, int cols, int gap) {
        // 末行补空位，保持列宽与间隔一致
        if (row == null || used % cols == 0) {
            return;
        }
        for (int i = used % cols; i < cols; i++) {
            if (i > 0) {
                row.addView(new View(this), new LinearLayout.LayoutParams(gap, 1));
            }
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
    }

    private void rebuildAppRows() {
        if (appListContainer == null) {
            return;
        }
        appListContainer.removeAllViews();
        List<String> keys = byTag.get(currentTagId);
        if (keys != null) {
            buildAppGrid(keys);
        }
        updateSelectedCount();
    }

    private List<String> currentKeys() {
        List<String> keys = byTag.get(currentTagId);
        return keys == null ? new ArrayList<>() : keys;
    }

    private void addAppIcon(LinearLayout cell, final String key) {
        final int iconPx = Ui.dp(this, 46);
        ImageView icon = new ImageView(this);
        Drawable placeholder = getPackageManager().getDefaultActivityIcon();
        if (placeholder != null) {
            icon.setImageDrawable(placeholder);
        }
        GradientDrawable round = new GradientDrawable();
        round.setShape(GradientDrawable.RECTANGLE);
        round.setColor(0x00000000);
        round.setCornerRadius(Math.max(Ui.dp(this, 6), (int) (iconPx * 0.18f)));
        icon.setBackground(round);
        icon.setClipToOutline(true);
        cell.addView(icon, new LinearLayout.LayoutParams(iconPx, iconPx));
        loadIconAsync(key, icon);
    }

    private void addAppName(LinearLayout cell, final String key) {
        ApplicationInfo ai = JinFolderWidgetStore.appInfo(this, JinFolderWidgetStore.packagePart(key));
        TextView name = new TextView(this);
        name.setText(JinFolderWidgetStore.appLabel(this, key, ai));
        name.setTextSize(11f);
        name.setTextColor(col(R.color.text_primary));
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameLp.topMargin = Ui.dp(this, 6);
        nameLp.leftMargin = Ui.dp(this, 2);
        nameLp.rightMargin = Ui.dp(this, 2);
        cell.addView(name, nameLp);
    }

    private View buildAppCell(final String key) {
        final boolean on0 = selectedKeys.contains(key);
        // 复刻「选择应用」页 buildCell：外层 4dp 间距，内层 6/12/6/10 内边距、46dp 图标、11sp 名称
        FrameLayout wrap = new FrameLayout(this);
        final LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        cell.setPadding(Ui.dp(this, 6), Ui.dp(this, 12),
                Ui.dp(this, 6), Ui.dp(this, 10));
        cell.setBackground(appCellBg(on0));
        cell.setClickable(true);
        cell.setFocusable(true);

        addAppIcon(cell, key);

        addAppName(cell, key);

        wrap.addView(cell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        cell.setOnClickListener(v -> {
            boolean on;
            if (selectedKeys.contains(key)) {
                selectedKeys.remove(key);
                on = false;
            } else {
                selectedKeys.add(key);
                on = true;
            }
            cell.setBackground(appCellBg(on));
            updateSelectedCount();
        });
        return wrap;
    }

    private boolean plainSkin() {
        return Skin.get(this) == Skin.DEFAULT || Skin.classic(this);
    }

    /** 与凚设置页 okSwitchView 同款：横向圆角轨道 + 白色圆钮。 */
    private FrameLayout buildSettingsSwitch(boolean on) {
        final int h = Ui.dp(this, 14);
        FrameLayout track = buildSwitchTrack(h, on);
        track.addView(buildSwitchKnob(h, on), buildSwitchKnobLayout(h, on));
        return track;
    }

    private FrameLayout buildSwitchTrack(int h, boolean on) {
        FrameLayout track = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(h / 2f);
        bg.setColor(on ? Ui.color(this, R.color.blue) : 0xFFC6C9CE);
        track.setBackground(bg);
        return track;
    }

    private View buildSwitchKnob(int h, boolean on) {
        View knob = new View(this);
        GradientDrawable kb = new GradientDrawable();
        kb.setShape(GradientDrawable.OVAL);
        kb.setColor(0xFFFFFFFF);
        knob.setBackground(kb);
        return knob;
    }

    private FrameLayout.LayoutParams buildSwitchKnobLayout(int h, boolean on) {
        int size = h - Ui.dp(this, 4);
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(size, size);
        klp.gravity = Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START);
        int edge = Ui.dp(this, 2);
        klp.leftMargin = edge;
        klp.rightMargin = edge;
        return klp;
    }

    private void updateSettingsSwitch(FrameLayout track, boolean on) {
        if (track == null) {
            return;
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(this, 14) / 2f);
        bg.setColor(on ? Ui.color(this, R.color.blue) : 0xFFC6C9CE);
        track.setBackground(bg);
        if (track.getChildCount() > 0) {
            View knob = track.getChildAt(0);
            FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) knob.getLayoutParams();
            klp.gravity = Gravity.CENTER_VERTICAL | (on ? Gravity.END : Gravity.START);
            knob.setLayoutParams(klp);
        }
    }

    /** 与凚设置页同款滑块：细圆角槽 + 浅色胶囊把手。 */
    private void applyPrettySeekTrack(SeekBar bar, int trackColor) {
        bar.setProgressDrawable(new SlimSeekTrack(trackColor,
                Ui.dp(this, 2f), 0));
        bar.setSplitTrack(false);
    }

    private void applyPrettySeekThumb(SeekBar bar, int thumbColor, int th) {
        int tw = Ui.dp(this, 8);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.RECTANGLE);
        thumb.setColor(thumbColor);
        thumb.setCornerRadius(th / 2f);
        thumb.setSize(tw, th);
        bar.setThumb(thumb);
        bar.setThumbOffset(0);
    }

    private void applyPrettySeekBarMetrics(SeekBar bar, int th) {
        bar.setPadding(bar.getPaddingLeft(), Ui.dp(this, 4),
                Ui.dp(this, 24), Ui.dp(this, 4));
        int barH = Math.max(th + Ui.dp(this, 4), Ui.dp(this, 10));
        bar.setMinimumHeight(barH);
        bar.setMaxHeight(barH);
    }

    private void applyPrettySeekBar(SeekBar bar) {
        int trackColor = (Ui.color(this, R.color.text_secondary) & 0x00FFFFFF) | 0x3D000000;
        int thumbColor = Ui.color(this, R.color.text_secondary);
        applyPrettySeekTrack(bar, trackColor);
        int th = Ui.dp(this, 3.5f);
        applyPrettySeekThumb(bar, thumbColor, th);
        applyPrettySeekBarMetrics(bar, th);
    }

    /** 圆角槽；与设置页 SlimSeekTrack 同款。 */
    private static class SlimSeekTrack extends Drawable {
        private final android.graphics.Paint fill =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int trackColor;
        private final int trackH;
        private final float arrowSize;

        SlimSeekTrack(int trackColor, int trackH, float arrowSize) {
            this.trackColor = trackColor;
            this.trackH = trackH;
            this.arrowSize = arrowSize;
        }

        @Override
        public int getIntrinsicHeight() {
            return trackH;
        }

        @Override
        public int getIntrinsicWidth() {
            return -1;
        }

        @Override
        public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            if (b.isEmpty()) {
                return;
            }
            float cy = b.exactCenterY();
            float r = trackH / 2f;
            fill.setColor(trackColor);
            c.drawRoundRect(b.left, cy - r, b.right, cy + r, r, r, fill);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter cf) {
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private boolean allChecked(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return false;
        }
        for (String key : keys) {
            if (!selectedKeys.contains(key)) {
                return false;
            }
        }
        return true;
    }

    private TextView pickTextButton(String text) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(col(R.color.blue));
        b.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private void toggleAll() {
        List<String> keys = currentKeys();
        if (keys.isEmpty()) {
            return;
        }
        if (allChecked(keys)) {
            // 反选：把当前分组内已选/未选逐个对调
            for (String key : keys) {
                if (!selectedKeys.remove(key)) {
                    selectedKeys.add(key);
                }
            }
        } else {
            selectedKeys.addAll(keys);
        }
        rebuildAppRows();
    }

    private void loadIconAsync(final String key, final ImageView view) {
        AppIconCache.EXEC.execute(() -> loadIconInBackground(key, view));
    }

    private void loadIconInBackground(String key, ImageView view) {
        final String pkg = JinFolderWidgetStore.packagePart(key);
        final ApplicationInfo ai = JinFolderWidgetStore.appInfo(this, pkg);
        Drawable d = null;
        try {
            d = AppIconCache.load(getApplicationContext(), pkg, ai);
        } catch (Throwable ignored) {
        }
        if (d == null) {
            return;
        }
        final Drawable icon = d;
        runOnUiThread(() -> applyLoadedIcon(view, icon));
    }

    private void applyLoadedIcon(ImageView view, Drawable icon) {
        if (!isFinishing() && !isDestroyed()) {
            view.setImageDrawable(icon);
        }
    }

    private void updateSelectedCount() {
        // 不显示「已选 x 个」；右上角全选点击后变成「反选」，全部取消后恢复「全选」
        if (pickAllBtn != null) {
            pickAllBtn.setText(allChecked(currentKeys()) ? "反选" : "全选");
            pickAllBtn.setVisibility(View.VISIBLE);
        }
    }

    private void applyTitleAndNamesConfig() {
        titleEdit.setText(config.title == null ? "" : config.title);
        showNamesOn = config.showNames;
        if (namesTrack != null) {
            updateSettingsSwitch(namesTrack, showNamesOn);
        }
    }

    private void applyAlphaSlidersConfig() {
        // 透明度语义：0% = 不透明，100% = 全透明，越大越透明
        int alphaProgress = Math.round((255 - config.backgroundAlpha) * 100f / 255f);
        alphaSeek.setProgress(JinFolderWidgetStore.clamp(alphaProgress, 0, 100));
        alphaValue.setText(getString(R.string.widget_background_alpha, alphaSeek.getProgress()));
        int buttonProgress = Math.round((255 - config.buttonAlpha) * 100f / 255f);
        buttonSeek.setProgress(JinFolderWidgetStore.clamp(buttonProgress, 0, 100));
        buttonValue.setText(getString(R.string.widget_button_alpha, buttonSeek.getProgress()));
    }

    private void applySizeSlidersConfig() {
        iconSeek.setProgress(JinFolderWidgetStore.clamp(
                config.iconSize - JinFolderWidgetStore.MIN_ICON_SIZE,
                0, JinFolderWidgetStore.MAX_ICON_SIZE - JinFolderWidgetStore.MIN_ICON_SIZE));
        iconValue.setText(getString(R.string.widget_icon_size_value,
                JinFolderWidgetStore.MIN_ICON_SIZE + iconSeek.getProgress()));
        columnsSeek.setProgress(JinFolderWidgetStore.clamp(
                config.columns - JinFolderWidgetStore.MIN_COLUMNS,
                0, JinFolderWidgetStore.MAX_COLUMNS - JinFolderWidgetStore.MIN_COLUMNS));
        columnsValue.setText(getString(R.string.widget_columns_value,
                JinFolderWidgetStore.MIN_COLUMNS + columnsSeek.getProgress()));
    }

    private void applySelectedKeysConfig() {
        // config.apps 在 load() 里已经处理过「没保存过时默认前 16 个」
        Set<String> checked = new HashSet<>(config.apps);
        selectedKeys.clear();
        for (String key : appKeys) {
            if (checked.contains(key)) {
                selectedKeys.add(key);
            }
        }
    }

    private void applyConfigToUi() {
        loadingConfig = true;
        try {
            applyTitleAndNamesConfig();
            applyAlphaSlidersConfig();
            applySizeSlidersConfig();
            applySelectedKeysConfig();
            rebuildAppRows();
        } finally {
            loadingConfig = false;
        }
    }

    /** 与「选择应用」页 appCardBg 同款：黑白/经典用现成卡片底，其余皮肤走 PillStyle 玻璃卡片。 */
    private android.graphics.drawable.Drawable appCellBg(boolean selected) {
        if (Skin.get(this) == Skin.DEFAULT || Skin.classic(this)) {
            return getDrawable(selected ? R.drawable.bg_card_selected : R.drawable.bg_card);
        }
        return PillStyle.glassBg(this, selected, Ui.dp(this, 16));
    }

    private LinearLayout card() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        if (plainSkin()) {
            v.setBackgroundResource(R.drawable.bg_card);
        } else {
            v.setBackground(PillStyle.glassBg(this, false, Ui.dp(this, 16)));
        }
        v.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        return v;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 12);
        return lp;
    }

    /** 与设置页横向滑块一致：左侧标题 ─ 中间滑块 ─ 右侧数值。 */
    private LinearLayout sliderRow(String title, SeekBar bar, TextView value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextSize(10);
        label.setTextColor(col(R.color.text_secondary));
        row.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bar.setPadding(bar.getPaddingLeft(), bar.getPaddingTop(),
                Ui.dp(this, 10), bar.getPaddingBottom());
        row.addView(bar, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(value, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private TextView sliderValueText() {
        TextView v = new TextView(this);
        v.setTextSize(10);
        v.setTextColor(col(R.color.text_secondary));
        v.setGravity(Gravity.END);
        return v;
    }

    private void addSpace(LinearLayout parent, int dp) {
        View v = new View(this);
        parent.addView(v, new LinearLayout.LayoutParams(1, Ui.dp(this, dp)));
    }

    private TextView label(String text) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(14);
        v.setTextColor(col(R.color.text_primary));
        return v;
    }

}