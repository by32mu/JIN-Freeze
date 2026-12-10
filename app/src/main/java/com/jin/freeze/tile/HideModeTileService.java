package com.jin.freeze.tile;

import com.jin.freeze.JinApp;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.SwitchActions;
import com.jin.freeze.ui.JinToast;

/**
 * 隐藏应用模式开关（临时）：
 * 关闭时只临时取消隐藏并保留「要隐藏」的账本，列表里的 × 变灰；
 * 再次点击恢复隐藏。与设置页的「取消隐藏应用模式」不同，后者会彻底放弃隐藏。
 *
 * <p>真正的开关动作在 {@link SwitchActions#setHideMode}：与「凚自身快捷方式」里的
 * 开/关隐藏共用同一份实现，两个入口不会跑出两种结果。
 */
public class HideModeTileService extends JinTileService {

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        final boolean next = !HideSupport.modeOn(this);
        if (next && !HideSupport.available(this)) {
            JinToast.showAlways(this, "当前权限不支持隐藏应用");
            refresh();
            return;
        }
        // 先把磁贴图标切过去，逐应用隐藏/取消隐藏丢后台（要跑 pm，不能占主线程）
        HideSupport.setModeOn(this, next);
        refresh();
        JinApp.IO.execute(() -> SwitchActions.setHideMode(this, next));
    }

    private void refresh() {
        boolean on = HideSupport.modeOn(this);
        render(on, on ? "已开启" : "已临时关闭");
    }
}
