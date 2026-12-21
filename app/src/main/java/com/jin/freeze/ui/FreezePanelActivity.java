package com.jin.freeze.ui;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;

/**
 * 半屏浮层形态的冻结列表：与全屏页共用名单、标签、布局设置与冻结状态，
 * 只换承载方式（透明窗口 + 底部圆角面板）。
 *
 * <p>从自身快捷方式「半屏打开」进入时，在窗口 attach 后尝试切换为系统悬浮窗类型，
 * 让列表像悬浮层一样直接出现。Activity 及其内部所有视图、交互和数据完全不改，
 * 因此显示的就是原本的半屏列表。
 *
 * <p>加固：
 * 1) 只在 {@link #EXTRA_FLOAT_PANEL} 为真时才切换，正常入口（长按图标「打开列表」）完全不受影响；
 * 2) 切换失败自动保持普通 Activity 窗口，功能不受影响；
 * 3) 销毁时把窗口类型还原，避免悬浮残留导致下次半屏打不开。
 */
public class FreezePanelActivity extends FreezeListActivity {

    public static final String EXTRA_FLOAT_PANEL = "jin_float_panel";

    /** 当前存活的半屏实例：借鉴冰箱单实例复用，桌面再次进入时直接拉起旧窗口，不重建任务。 */
    private static volatile java.lang.ref.WeakReference<FreezePanelActivity> sAlive;

    public static boolean isAliveFor(Class<?> target) {
        FreezePanelActivity a = sAlive == null ? null : sAlive.get();
        return a != null && !a.isFinishing() && !a.isDestroyed()
                && (target == null || target == a.getClass());
    }

    private boolean floatPanelRequested;
    private boolean floatPanelApplied;
    private int originalWindowType = WindowManager.LayoutParams.TYPE_APPLICATION;

    @Override
    protected boolean isPanelMode() {
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        floatPanelRequested = getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_FLOAT_PANEL, false);
        if (floatPanelRequested) {
            // 在窗口 attach 前钉死进出动画，避免任何启动帧。
            getWindow().setWindowAnimations(0);
            originalWindowType = getWindow().getAttributes().type;
        }
        super.onCreate(savedInstanceState);
        sAlive = new java.lang.ref.WeakReference<>(this);
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (floatPanelRequested && !floatPanelApplied) {
            // ActivityThread 在 onResume 返回后才 addView，等一帧确保 decor 已挂到 WindowManager。
            getWindow().getDecorView().post(this::applyFloatingWindowType);
        }
    }

    private void applyFloatingWindowType() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            return;
        }
        try {
            View decor = getWindow().getDecorView();
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            lp.windowAnimations = 0;
            lp.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            // setAttributes 内部会同步到 decor 并调用 updateViewLayout，无需重复调用。
            getWindow().setAttributes(lp);
            floatPanelApplied = true;
        } catch (Throwable ignored) {
            // 个别 ROM 禁止 Activity 窗口换类型：保留原本 Activity 页面，不影响列表功能。
            floatPanelApplied = false;
        }
    }

    /**
     * singleTask 复用：手势再次触发时不会重建窗口，只把已有面板拉到前台并刷新状态。
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        reload();
    }

    @Override
    protected void onDestroy() {
        FreezePanelActivity a = sAlive == null ? null : sAlive.get();
        if (a == this) {
            sAlive = null;
        }
        if (floatPanelApplied) {
            try {
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                lp.type = originalWindowType;
                getWindow().setAttributes(lp);
            } catch (Throwable ignored) {
            }
            floatPanelApplied = false;
        }
        if (floatPanelRequested) {
            FloatPanelService.close(this);
        }
        super.onDestroy();
    }
}
