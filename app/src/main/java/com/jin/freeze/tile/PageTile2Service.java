package com.jin.freeze.tile;

/** 页面磁贴预置槽位 2：绑哪个页面由 TileStore 决定。 */
public class PageTile2Service extends PageTileService {

    @Override
    protected int slot() {
        return 2;
    }
}