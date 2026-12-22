package com.jin.freeze.lite;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Root（极速）守护：由凚用 root 身份通过 app_process 拉起，进程 uid=0、名字 jin_fast。
 *
 * 逻辑复用 {@link JinLiteService}（IPackageManager 直接冻结/解冻 + 每秒 tick 计划任务），
 * 配置与状态放在 /data/system/jin_fast：
 * - config.json 由凚用 root 写入，本进程按 mtime 重读；
 * - status.txt 由本进程周期性写入。
 *
 * 即使凚 App 被划掉/杀进程，这个 root 进程仍按计划执行定时冻结与解冻；
 * 重启后由凚打开时重新拉起（和 Shizuku 守护同一套思路）。
 */
public final class RootFastDaemon {

    private static final String DIR = "/data/system/jin_fast";
    private static final String CONFIG = DIR + "/config.json";
    private static final String STATUS = DIR + "/status.txt";

    private static final String WAKE_ACTION = "com.jin.freeze.action.ROOTFAST_PLAN_WAKE";
    private static final int WAKE_REQ = 0x9A23;

    private static String lastStamp = "";
    private static AlarmManager alarmManager;
    private static PendingIntent wakePending;
    /** 只在到点被闹钟唤醒的那十几秒里持有，执行完立刻释放。 */
    private static PowerManager.WakeLock wakeLock;
    /** 当前已排的触发时刻：避免每次 2 秒 tick 都重排闹钟。 */
    private static long scheduledAt = 0L;

    private RootFastDaemon() {
    }

    /** 排下一次计划到点的系统精确闹钟（RTC_WAKEUP，Doze 也会唤醒）。没有计划就取消。 */
    private static void scheduleNextAlarm(Context context, JinLiteService core, long afterMs) {
        try {
            if (alarmManager == null) {
                alarmManager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            }
            if (alarmManager == null) {
                return;
            }
            if (wakePending == null) {
                Intent intent = new Intent(WAKE_ACTION).setPackage(context.getPackageName());
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                wakePending = PendingIntent.getBroadcast(context, WAKE_REQ, intent, flags);
            }
            long next = core.nextPlanFireAt(afterMs);
            if (next <= 0) {
                alarmManager.cancel(wakePending);
                scheduledAt = 0L;
                return;
            }
            if (Math.abs(next - scheduledAt) < 900L) {
                return;
            }
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, wakePending);
            } catch (Throwable t) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, wakePending);
            }
            scheduledAt = next;
        } catch (Throwable t) {
            android.util.Log.w("JinFast", "计划闹钟排程失败: " + t);
        }
    }

    /** 闹钟响：临时拿唤醒锁约 20 秒，跑一次到期计划后释放；随后排下一次。 */
    private static void onWakeAlarm(Context context, JinLiteService core) {
        try {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "JinFast:plan-wake");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null) {
                wakeLock.acquire(20_000L);
            }
        } catch (Throwable ignored) {
        }
        try {
            core.runDuePlansNow();
        } catch (Throwable ignored) {
        }
        // 用未来 2 秒作为起点：跳过刚执行完的这次，排下一次（冻/解冻都包含）
        scheduledAt = 0L;
        scheduleNextAlarm(context, core, System.currentTimeMillis() + 2000L);
    }

    private static void registerWakeReceiver(final Context context, final JinLiteService core) {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                onWakeAlarm(context, core);
            }
        };
        android.content.IntentFilter filter = new android.content.IntentFilter(WAKE_ACTION);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }

    private static void registerPackageUpdateReceiver(final Context context, final JinLiteService core) {
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context c, Intent intent) {
                    if (intent == null) {
                        return;
                    }
                    String pkg = intent.getData() != null ? intent.getData().getSchemeSpecificPart() : null;
                    if (pkg == null || pkg.isEmpty()) {
                        return;
                    }
                    core.onPackageReplaced(context, pkg);
                }
            };
            android.content.IntentFilter filter =
                    new android.content.IntentFilter(Intent.ACTION_PACKAGE_REPLACED);
            filter.addDataScheme("package");
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(receiver, filter);
            }
        } catch (Throwable t) {
            android.util.Log.w("JinFast", "更新广播监听注册失败: " + t);
        }
    }

    public static void main(String[] args) {
        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }
        try {
            Context context = createContext();
            final JinLiteService core = new JinLiteService(context);
            final Handler handler = new Handler(Looper.getMainLooper());
            final File reqFile = new File(context.getFilesDir(), "jin_fast_req");
            final File ackFile = new File(context.getFilesDir(), "jin_fast_ack");
            final int[] tickCount = new int[]{0};
            Runnable tick = new Runnable() {
                @Override
                public void run() {
                    loadConfig(context, core);
                    handleFastRequest(core, reqFile, ackFile);
                    try {
                        core.pollChangedPackages(context);
                    } catch (Throwable ignored) {
                    }
                    writeStatus(core);
                    if (++tickCount[0] % 15 == 0) {
                        try {
                            core.scanRefreezeUpdates(context);
                        } catch (Throwable ignored) {
                        }
                    }
                    handler.postDelayed(this, 2000L);
                }
            };
            registerPackageUpdateReceiver(context, core);
            handler.post(tick);
            // 极速请求监听：凚把请求写到自己的 files 目录（应用可直接写，不用 su），
            // 守护用 FileObserver 立即醒来，在 root 进程内直接调 IPackageManager 解冻并回执。
            try {
                android.os.FileObserver watcher = new android.os.FileObserver(
                        context.getFilesDir().getAbsolutePath(),
                        android.os.FileObserver.CLOSE_WRITE
                                | android.os.FileObserver.MOVED_TO) {
                    @Override
                    public void onEvent(int event, String path) {
                        if (path != null && path.startsWith("jin_fast_req")) {
                            handler.post(() -> handleFastRequest(core, reqFile, ackFile));
                        }
                    }
                };
                watcher.startWatching();
            } catch (Throwable t) {
                android.util.Log.w("JinFast", "请求监听启动失败: " + t);
            }
            Looper.loop();
        } catch (Throwable t) {
            android.util.Log.e("JinFast", "root daemon 启动失败", t);
        }
    }

    /** 处理凚写入的极速请求：u|nonce|pkg|userId → nonce|ok；q|nonce → nonce|前台 JSON。 */
    private static void handleFastRequest(JinLiteService core, File reqFile, File ackFile) {
        try {
            if (!reqFile.exists()) {
                return;
            }
            long len = reqFile.length();
            if (len <= 0 || len > 1024) {
                reqFile.delete();
                return;
            }
            byte[] data = new byte[(int) len];
            FileInputStream in = new FileInputStream(reqFile);
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            in.close();
            String text = new String(data, 0, off, "UTF-8").trim();
            reqFile.delete();
            String[] parts = text.split("\\|");
            if (parts.length >= 2 && "q".equals(parts[0])) {
                String nonce = parts[1];
                String info = core.foregroundInfo();
                byte[] ack = (nonce + "|" + (info == null ? "" : info)).getBytes("UTF-8");
                FileOutputStream out = new FileOutputStream(ackFile);
                out.write(ack);
                out.flush();
                out.close();
                return;
            }
            if (parts.length < 4 || !"u".equals(parts[0])) {
                return;
            }
            String nonce = parts[1];
            int uid = 0;
            try {
                uid = Integer.parseInt(parts[3]);
            } catch (Throwable ignored) {
            }
            String result = core.fastUnfreeze(parts[2], uid);
            byte[] ack = (nonce + "|" + result).getBytes("UTF-8");
            FileOutputStream out = new FileOutputStream(ackFile);
            out.write(ack);
            out.flush();
            out.close();
        } catch (Throwable t) {
            android.util.Log.w("JinFast", "极速请求处理失败: " + t);
        }
    }

    /** 与 Shizuku 守护同一套：systemMain + createPackageContext，绕开 makeApplication。 */
    private static Context createContext() throws Exception {
        Class<?> atCls = Class.forName("android.app.ActivityThread");
        Object at = atCls.getMethod("systemMain").invoke(null);
        Context system = (Context) atCls.getMethod("getSystemContext").invoke(at);
        return system.createPackageContext("com.jin.freeze", 3);
    }

    private static void loadConfig(Context context, JinLiteService core) {
        try {
            File file = new File(CONFIG);
            if (!file.exists()) {
                return;
            }
            String stamp = file.lastModified() + ":" + file.length();
            if (stamp.equals(lastStamp)) {
                return;
            }
            lastStamp = stamp;
            byte[] data = new byte[(int) file.length()];
            FileInputStream in = new FileInputStream(file);
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            in.close();
            JSONObject root = new JSONObject(new String(data, 0, off, "UTF-8"));
            String[] swipe = readArray(root, "swipe");
            String[] lock = readArray(root, "lock");
            String[] bg = readArray(root, "bg");
            String[] white = readArray(root, "white");
            String[] hidden = readArray(root, "hidden");
            String[] unfreeze = readArray(root, "unfreeze");
            core.syncConfig(swipe, lock, bg, white, hidden,
                    root.optBoolean("swipeOn", false),
                    root.optBoolean("lockOn", false),
                    root.optBoolean("bgOn", false),
                    root.optInt("delay", 0),
                    root.optInt("bgDelay", 0),
                    root.optBoolean("suspend", false),
                    root.optBoolean("lockUnfreeze", false),
                    root.optInt("lockUnfreezeDelay", 0), unfreeze);
            core.syncProtect(root.optBoolean("protectCharging", false),
                    root.optBoolean("protectNotify", false),
                    root.optBoolean("protectForeground", false));
            JSONObject pe = root.optJSONObject("protectExtra");
            core.syncProtectExtra(pe == null ? "{}" : pe.toString());
            JSONObject pairs = root.optJSONObject("pairs");
            core.syncPairs(pairs == null ? "{}" : pairs.toString());
            JSONArray plans = root.optJSONArray("plans");
            core.syncPlans(plans == null ? "[]" : plans.toString());
            core.syncJump(root.optBoolean("jumpOn", true));
            core.syncRelay(root.optBoolean("relayOn", false),
                    readArray(root, "relayExceptions"),
                    readArray(root, "frozen"),
                    root.has("relayRefreeze") ? root.optInt("relayRefreeze", 2) : 2);
            core.syncShortcut(root.optBoolean("shortcutOn", false),
                    root.has("shortcutRefreeze")
                            ? root.optInt("shortcutRefreeze", 0) : 0);
            core.syncRefreezeUpdate(root.optBoolean("refreezeOnUpdate", false),
                    root.optJSONObject("refreezeSnapshot"));
        } catch (Throwable t) {
            android.util.Log.w("JinFast", "root daemon 读配置失败: " + t);
        }
    }

    private static String[] readArray(JSONObject root, String key) {
        JSONArray array = root.optJSONArray(key);
        if (array == null) {
            return new String[0];
        }
        String[] values = new String[array.length()];
        for (int i = 0; i < array.length(); i++) {
            values[i] = array.optString(i, "");
        }
        return values;
    }

    private static void writeStatus(JinLiteService core) {
        try {
            File dir = new File(DIR);
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            FileOutputStream out = new FileOutputStream(STATUS, false);
            out.write(core.status().getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
        }
    }
}

