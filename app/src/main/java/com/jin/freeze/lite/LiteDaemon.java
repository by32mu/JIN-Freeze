package com.jin.freeze.lite;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;

/**
 * Shizuku UserService 起不来时的载体：由凚通过 Shizuku.newProcess 拉起 app_process，
 * 进程 uid=shell、名字 jin_lite，常驻；服务内逻辑直接复用 {@link JinLiteService}
 * （TaskStackListener 划卡映射 + 每秒 isInteractive 锁屏 + IPackageManager 冻结）。
 *
 * 配置与状态走 /data/local/tmp/jin_lite：
 * - config.json 由凚用 shell 写入，本进程按 mtime 重读；
 * - status.txt 由本进程周期性写入，凚读取用于设置页状态。
 */
public final class LiteDaemon {

    private static final String DIR = "/data/local/tmp/jin_lite";
    private static final String CONFIG = DIR + "/config.json";
    private static final String STATUS = DIR + "/status.txt";
    private static final String EXT_DIR = "/storage/emulated/0/Android/data/com.jin.freeze/files";
    private static final String FAST_REQ = "jin_lite_req";
    private static final String FAST_ACK = "jin_lite_ack";

    private static String lastStamp = "";
    private LiteDaemon() {
    }

    public static void main(String[] args) {
        // 与 RootFastDaemon 同一套单实例保护：拿不到锁立即退出，避免重复守护累积占用内存。
        if (!DaemonGuard.acquire(DIR, "daemon.lock", "jin_lite")) {
            return;
        }
        if (Looper.getMainLooper() == null) {
            Looper.prepareMainLooper();
        }
        try {
            Context context = createContext();
            final JinLiteService core = new JinLiteService(context);
            final Handler handler = new Handler(Looper.getMainLooper());
            final File fastDir = resolveFastDir(context);
            final File fastReq = new File(fastDir, FAST_REQ);
            final File fastAck = new File(fastDir, FAST_ACK);
            if (fastDir.exists()) {
                try {
                    android.os.FileObserver observer = new android.os.FileObserver(fastDir.getAbsolutePath(),
                            android.os.FileObserver.CLOSE_WRITE | android.os.FileObserver.MOVED_TO) {
                        @Override
                        public void onEvent(int event, String path) {
                            if (path == null || FAST_REQ.equals(path)) {
                                handleFastRequest(core, fastReq, fastAck);
                            }
                        }
                    };
                    observer.startWatching();
                } catch (Throwable ignored) {
                }
            }
            Runnable tick = new Runnable() {
                @Override
                public void run() {
                    loadConfig(core);
                    handleFastRequest(core, fastReq, fastAck);
                    writeStatus(core);
                    handler.postDelayed(this, 2000L);
                }
            };
            handler.post(tick);
            Looper.loop();
        } catch (Throwable t) {
            android.util.Log.e("JinLite", "daemon 启动失败", t);
        }
    }

    /** systemMain + createPackageContext：不调用 makeApplication，绕开小米那处 NPE。 */
    private static Context createContext() throws Exception {
        Class<?> atCls = Class.forName("android.app.ActivityThread");
        Object at = atCls.getMethod("systemMain").invoke(null);
        Context system = (Context) atCls.getMethod("getSystemContext").invoke(at);
        return system.createPackageContext("com.jin.freeze", 3);
    }

    private static void loadConfig(JinLiteService core) {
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
            core.syncInstantStop(root.optBoolean("instantOn", false),
                    readArray(root, "instantTargets"));
        } catch (Throwable t) {
            android.util.Log.w("JinLite", "daemon 读配置失败: " + t);
        }
    }

    private static File resolveFastDir(Context context) {
        try {
            File dir = context.getExternalFilesDir(null);
            if (dir != null) {
                return dir;
            }
        } catch (Throwable ignored) {
        }
        return new File(EXT_DIR);
    }

    /** 凚主进程的极速解冻请求：shell 守护不能读 app 私有 files，走双方都能访问的外部目录。 */
    private static void handleFastRequest(JinLiteService core, File req, File ack) {
        try {
            if (!req.exists() || req.length() <= 0) {
                return;
            }
            byte[] data = new byte[(int) req.length()];
            FileInputStream in = new FileInputStream(req);
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n <= 0) {
                    break;
                }
                off += n;
            }
            in.close();
            //noinspection ResultOfMethodCallIgnored
            req.delete();
            String[] parts = new String(data, 0, off, "UTF-8").trim().split("\\|", -1);
            if (parts.length >= 2 && "q".equals(parts[0])) {
                String nonce = parts[1];
                String info = core.foregroundInfo();
                byte[] outBytes = (nonce + "|" + (info == null ? "" : info)).getBytes("UTF-8");
                writeAck(ack, outBytes);
                return;
            }
            if (parts.length >= 2 && "r".equals(parts[0])) {
                String nonce = parts[1];
                core.releaseAllInstantStopped();
                writeAck(ack, (nonce + "|ok").getBytes("UTF-8"));
                return;
            }
            if (parts.length >= 3 && "c".equals(parts[0])) {
                String nonce = parts[1];
                core.clearInstantThawStats(parts[2]);
                writeAck(ack, (nonce + "|ok").getBytes("UTF-8"));
                return;
            }
            if (parts.length >= 4 && "i".equals(parts[0])) {
                String nonce = parts[1];
                String pkg = parts[2];
                int userId;
                try {
                    userId = Integer.parseInt(parts[3]);
                } catch (Throwable t) {
                    userId = 0;
                }
                String res = core.thawInstant(pkg, userId);
                writeAck(ack, (nonce + "|" + (res == null ? "" : res)).getBytes("UTF-8"));
                return;
            }
            if (parts.length < 4 || !"u".equals(parts[0])) {
                return;
            }
            String nonce = parts[1];
            String pkg = parts[2];
            int userId;
            try {
                userId = Integer.parseInt(parts[3]);
            } catch (Throwable t) {
                userId = 0;
            }
            String res = core.fastUnfreeze(pkg, userId);
            byte[] outBytes = (nonce + "|" + res).getBytes("UTF-8");
            writeAck(ack, outBytes);
        } catch (Throwable t) {
            android.util.Log.w("JinLite", "fast request failed: " + t);
        }
    }

    private static void writeAck(File ack, byte[] outBytes) throws Exception {
        File tmp = new File(ack.getParentFile(), FAST_ACK + ".tmp");
        FileOutputStream out = new FileOutputStream(tmp, false);
        out.write(outBytes);
        out.close();
        if (!tmp.renameTo(ack)) {
            FileOutputStream direct = new FileOutputStream(ack, false);
            direct.write(outBytes);
            direct.close();
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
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