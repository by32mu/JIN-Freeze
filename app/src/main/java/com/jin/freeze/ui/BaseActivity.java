package com.jin.freeze.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * 统一处理系统栏：让状态栏/导航栏背景跟随页面深浅色，并实时反色图标。
 * 凚只有半屏面板这一套界面，不再承载主体页面的任务隐藏逻辑；
 * 半屏是否留在最近任务由布局设置里的「隐藏半屏后台」开关决定。
 */
public class BaseActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Activity 实际语境已应用系统 / AppCompat 语言：校准一次兜底翻译开关（事件驱动，不轮询）
        com.jin.freeze.core.LangManager.syncFromContext(this);
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        View content = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            // 键盘弹出时按 ime 高度让位，页面内输入框不会被遮挡
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottom = Math.max(bars.bottom, ime.bottom);
            // 默认把系统栏高度让给 content；全屏页会改成让给内层内容，
            // 这样页面背景可以一直铺到状态栏/导航栏底下
            View target = statusBarInsetTarget();
            if (target == null) {
                target = v;
            }
            target.setPadding(bars.left, bars.top, bars.right, bottom);
            applyImeState(insets.isVisible(WindowInsetsCompat.Type.ime()));
            return insets;
        });
        applyBarIconAppearance(window);
        // onCreate 阶段视图还没挂到窗口上，此时设置的图标明暗可能不生效；
        // 等 content 挂载后补一次，保证浅色/深色图标真的按当前模式落地
        content.post(() -> {
            if (!isBarIconAppearanceForced()) {
                applyBarIconAppearance(window);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        setLiquidPageActive(true);
        // 隐私模式（照冰箱 L.n）：回前台时加 FLAG_SECURE、判 10 秒宽限盖锁罩 + 弹验证。
        // 所有页面都继承 BaseActivity，统一在这里挂，白名单由 AppLock 内部判断。
        com.jin.freeze.core.AppLock.onActivityResumed(this);
    }

    @Override
    protected void onPause() {
        setLiquidPageActive(false);
        // 隐私模式（照冰箱 L.n.onPause -> m0.k）：离开页面记一次时，宽限期从这里算。
        com.jin.freeze.core.AppLock.onActivityPaused(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        com.jin.freeze.core.AppLock.onActivityDestroyed(this);
        super.onDestroy();
    }

    /**
     * 页面退到后台 / 被别的页面盖住时停掉色光的 10fps 重绘，回前台重画一帧重新起步。
     * 息屏那一档由 {@link LiquidClock} 的亮灭屏广播统一处理。
     */
    private void setLiquidPageActive(boolean active) {
        View bg = getWindow().getDecorView().findViewWithTag("liquid_page_bg");
        if (bg instanceof LiquidBgView) {
            ((LiquidBgView) bg).setPageActive(active);
        }
    }

    /** 键盘当前是否可见（由上面的 insets 监听随时更新）。 */
    private boolean imeVisible;
    /** 需要「只在键盘弹出时显示光标」的输入框。 */
    private android.widget.EditText imeCursorTarget;

    /**
     * 输入框光标跟随输入法：键盘没拉起时隐藏光标，拉起后且输入框有焦点才显示。
     * 全屏冻结列表与选择应用页的搜索框共用这一份实现。
     */
    protected void bindCursorToIme(final android.widget.EditText field) {
        if (field == null) {
            return;
        }
        imeCursorTarget = field;
        field.setCursorVisible(false);
        field.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                field.setCursorVisible(false);
            }
        });
        applyImeCursor();
    }

    protected boolean isImeVisible() {
        return imeVisible;
    }

    /** 子类如果自己接管了 insets 监听（如全屏冻结列表），要在里面回调这里同步键盘状态。 */
    protected void applyImeState(boolean imeShown) {
        imeVisible = imeShown;
        // 键盘收起后让搜索框退出聚焦态，描边恢复成刚进入页面时的样子
        if (!imeShown && imeCursorTarget != null && imeCursorTarget.hasFocus()) {
            imeCursorTarget.clearFocus();
        }
        applyImeCursor();
    }

    private void applyImeCursor() {
        if (imeCursorTarget != null) {
            imeCursorTarget.setCursorVisible(imeVisible && imeCursorTarget.hasFocus());
        }
    }

    /** 过渡期间子类会临时把状态栏图标切成白色，此时不要再被上面的补挂覆盖。 */
    protected boolean isBarIconAppearanceForced() {
        return false;
    }

    /**
     * 系统栏留白加在哪个 View 上。
     * 全屏冻结页会让 page_root 的背景铺满整块窗口，只把留白加到内层内容上；
     * 其它页面保持默认（留白加在 content 上）。
     */
    protected View statusBarInsetTarget() {
        return findViewById(android.R.id.content);
    }

    private void applyBarIconAppearance(Window window) {
        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(window, window.getDecorView());
        controller.setAppearanceLightStatusBars(!night);
        controller.setAppearanceLightNavigationBars(!night);
    }

    /** 供子类快速取应用上下文。 */
    protected Context ctx() {
        return getApplicationContext();
    }
}
