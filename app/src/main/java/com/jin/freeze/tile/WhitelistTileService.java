package com.jin.freeze.tile;

import com.jin.freeze.core.SwitchActions;
import com.jin.freeze.core.Whitelist;

/**
 * 白名单总开关：关闭后所有冻结通道都不再保护白名单里的应用。
 *
 * <p>开关动作在 {@link SwitchActions#setWhitelist}，与「凚自身快捷方式」里的
 * 开/关白名单共用同一份实现。
 */
public class WhitelistTileService extends JinTileService {

    @Override
    public void onStartListening() {
        refresh();
    }

    @Override
    public void onClick() {
        SwitchActions.setWhitelist(this, !Whitelist.enabled(this));
        refresh();
    }

    private void refresh() {
        boolean on = Whitelist.enabled(this);
        render(on, on ? "已开启" : "已临时关闭");
    }
}
