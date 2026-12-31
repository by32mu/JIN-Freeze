package com.jin.freeze.ui;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 色光动画的全局时钟，只管一件事：屏幕灭了就停表，亮了再起步。
 *
 * <p>页面级的前后台由 {@link BaseActivity} 在 onResume / onPause 里直接通知
 * {@link LiquidBgView#setPageActive(boolean)}，粒度更准（被别的页面盖住时也能停）。
 * 这里补的是「Activity 还在 resumed 但屏幕灭了」这一档——息屏后还按 10fps 重绘毫无意义。
 *
 * <p>弹窗 / 按钮用的 {@link LiquidBgDrawable} 只画一帧静态底色，本来就不跑表，无需接入。
 */
public final class LiquidClock {

    /** 还挂在窗口上的页面色光层；弱引用，View 被回收后自动消失。 */
    private static final Set<LiquidBgView> VIEWS =
            Collections.newSetFromMap(new WeakHashMap<LiquidBgView, Boolean>());

    private static volatile boolean screenOn = true;

    private LiquidClock() {
    }

    /** 应用入口调一次：取当前亮屏状态，并监听之后的亮灭屏。 */
    public static void init(Application app) {
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        screenOn = pm == null || pm.isInteractive();

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        app.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                setScreenOn(!Intent.ACTION_SCREEN_OFF.equals(i.getAction()));
            }
        }, f);
    }

    public static boolean screenOn() {
        return screenOn;
    }

    static synchronized void register(LiquidBgView v) {
        VIEWS.add(v);
    }

    static synchronized void unregister(LiquidBgView v) {
        VIEWS.remove(v);
    }

    private static void setScreenOn(boolean on) {
        if (screenOn == on) {
            return;
        }
        screenOn = on;
        LiquidBgView[] snapshot;
        synchronized (LiquidClock.class) {
            snapshot = VIEWS.toArray(new LiquidBgView[0]);
        }
        for (LiquidBgView v : snapshot) {
            if (v != null) {
                v.onClockChanged();
            }
        }
    }
}