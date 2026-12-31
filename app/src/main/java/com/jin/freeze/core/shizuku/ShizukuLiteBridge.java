package com.jin.freeze.core.shizuku;

import android.content.Context;

/** ShizukuLite 文件通道兜底组件（UserService 不可用时通过外部 files 目录请求/应答）。 */
final class ShizukuLiteBridge {

    private ShizukuLiteBridge() {
    }

    static boolean fastUnfreeze(Context context, String pkg, int userId) {
        if (context == null) {
            return false;
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return false;
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("u|" + nonce + "|" + pkg + "|" + userId).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 120L;
            byte[] buf = new byte[128];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            return str.contains("|ok");
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static String thawInstant(Context context, String pkg, int userId) {
        if (context == null || pkg == null || pkg.isEmpty()) {
            return "";
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return "";
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("i|" + nonce + "|" + pkg + "|" + userId).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 180L;
            byte[] buf = new byte[256];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            String r = str.substring(nonce.length() + 1).trim();
                            if (r.startsWith("ok")) {
                                return "ok";
                            }
                            if (r.startsWith("skip")) {
                                return "skip";
                            }
                            return "err";
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 让守护进程释放所有被即停冻住的应用（关闭即停且没有其它 Shizuku 开关、准备停守护前调用）。 */
    static boolean releaseInstant(Context context) {
        if (context == null) {
            return false;
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return false;
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("r|" + nonce).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 260L;
            byte[] buf = new byte[64];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            return str.contains("|ok");
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static boolean clearInstantStats(Context context, String key) {
        if (context == null || key == null || key.isEmpty()) {
            return false;
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return false;
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("c|" + nonce + "|" + key).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 180L;
            byte[] buf = new byte[64];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            return str.contains("|ok");
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static String foregroundInfo(Context context) {
        if (context == null) {
            return "";
        }
        try {
            Context app = context.getApplicationContext();
            java.io.File dir = app.getExternalFilesDir(null);
            if (dir == null || !dir.exists()) {
                return "";
            }
            java.io.File req = new java.io.File(dir, "jin_lite_req");
            java.io.File ack = new java.io.File(dir, "jin_lite_ack");
            String nonce = Long.toString(System.nanoTime());
            java.io.FileOutputStream out = new java.io.FileOutputStream(req, false);
            out.write(("q|" + nonce).getBytes("UTF-8"));
            out.flush();
            out.close();
            long deadline = System.currentTimeMillis() + 160L;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < deadline) {
                if (ack.exists() && ack.length() > 0) {
                    java.io.FileInputStream in = new java.io.FileInputStream(ack);
                    int n = in.read(buf);
                    in.close();
                    if (n > 0) {
                        String str = new String(buf, 0, n, "UTF-8");
                        if (str.startsWith(nonce + "|")) {
                            return str.substring(nonce.length() + 1);
                        }
                    }
                }
                Thread.sleep(3L);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }
}
