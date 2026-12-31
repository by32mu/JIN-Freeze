package com.jin.freeze.ui;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;

/**
 * 悬浮列表的启动与授权桥。
 *
 * <p>列表界面始终使用原来的 {@link FreezePanelActivity}，不做任何重绘。
 * 服务只负责补授 SYSTEM_ALERT_WINDOW，再以无动画 Intent 拉起原页面；
 * 原页面在自己的窗口 attach 后把窗口类型改成 TYPE_APPLICATION_OVERLAY。
 * 这样桌面点击时透明壳立即关闭，随后出现的是真正的悬浮窗口，而不是新 Activity 的启动帧。
 *
 * <p>授权策略：root / Shizuku 可用时静默补授；无特权时才转系统授权页，
 * 且无论如何都会把原半屏打开，绝不出现「点了没反应」。
 */
public class FloatPanelService extends Service {

    public static final String EXTRA_FROM_SHORTCUT = "from_shortcut";
    public static final String ACTION_CLOSE = "com.jin.freeze.action.CLOSE_FLOAT_PANEL";
    private static final String CHANNEL_ID = "jin_float_panel";
    private static final int NOTIF_ID = 0x4A20;

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIF_ID, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_CLOSE.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        new Thread(this::ensurePermissionAndOpen, "jin-float-panel").start();
        return START_NOT_STICKY;
    }

    private void ensurePermissionAndOpen() {
        if (!Settings.canDrawOverlays(this)) {
            try {
                // appops 是 canDrawOverlays 真正读取的执行层；pm grant 补齐权限记录。
                // root / Shizuku 可用时静默生效，普通权限下该命令会失败但被忽略。
                PrivShell.exec("pm grant " + getPackageName()
                        + " android.permission.SYSTEM_ALERT_WINDOW"
                        + " && appops set " + getPackageName() + " SYSTEM_ALERT_WINDOW allow"
                        + " && appops set --uid " + getPackageName()
                        + " SYSTEM_ALERT_WINDOW allow", 8);
            } catch (Throwable ignored) {
            }
        }
        main.post(() -> {
            final boolean overlay = Settings.canDrawOverlays(this);
            if (!overlay) {
                // 没授到悬浮窗时不要跳系统的「显示在其他应用上层」页面：
                // 平板上用户点快捷方式直接落到系统设置，观感就是「凚打开了系统设置」（16:10 反馈）。
                // 只在应用内提示一句，然后照常以普通半屏窗口打开列表，功能不受影响。
                toast("未获得悬浮窗权限，本次以普通半屏打开");
            }
            openOriginalPanel(overlay);
        });
    }

    private void openOriginalPanel(boolean asOverlay) {
        Intent open = new Intent(this, FreezeListActivity.class)
                .putExtra(FreezeListActivity.EXTRA_FORCE_PANEL, true);
        // 只有确实拿到悬浮窗权限才让页面把窗口切成 OVERLAY；
        // 否则按普通半屏窗口打开，避免一次无意义的切换失败。
        if (asOverlay) {
            open.putExtra(FreezeListActivity.EXTRA_FLOAT_PANEL, true);
        }
        open.putExtra(FreezeListActivity.EXTRA_CHECK_PRIV, true);
        // 快捷方式/服务入口与 QuickLaunchActivity、LaunchActivity 的半屏分支一致：
        // 清掉旧任务里残留的全屏列表或设置页，避免面板背后还压着旧页面，返回手势落到旧页面。
        // 悬浮形态才需要「零动画」；退化成普通半屏时保留系统默认过渡，免得窗口凭空出现。
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                | (asOverlay ? Intent.FLAG_ACTIVITY_NO_ANIMATION : 0));
        if (getSharedPreferences(com.jin.freeze.core.PrefKeys.PREFS_FREEZE_LIST, MODE_PRIVATE)
                .getBoolean(com.jin.freeze.core.PrefKeys.HIDE_RECENTS, false)) {
            open.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        }
        try {
            startActivity(open);
        } catch (Throwable t) {
            toast("打开半屏列表失败");
        }
        // 原页面会自行结束服务；这里只做异常兜底，避免授权桥常驻。
        main.postDelayed(this::stopSelf, 3000);
    }

    public static void close(android.content.Context context) {
        try {
            context.startService(new Intent(context, FloatPanelService.class)
                    .setAction(ACTION_CLOSE));
        } catch (Throwable ignored) {
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "悬浮列表", NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification() {
        Intent close = new Intent(this, FloatPanelService.class).setAction(ACTION_CLOSE);
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_sc_fab_freeze)
                .setContentTitle("凚 · 半屏列表")
                .setContentText("使用原本的列表界面")
                .setOngoing(true)
                .addAction(0, "关闭", android.app.PendingIntent.getService(
                        this, 0, close, android.app.PendingIntent.FLAG_IMMUTABLE))
                .build();
    }

    private void toast(String text) {
        try {
            Toast.makeText(getApplicationContext(), text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}