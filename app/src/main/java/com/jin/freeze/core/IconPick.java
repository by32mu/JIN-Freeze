package com.jin.freeze.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 自定义图标：把用户从图库选的图存成应用私有文件，之后只认这个路径。
 *
 * <p>不长期持有 content:// 的读取权限 —— 权限一撤图标就变空白，
 * 而且桌面快捷方式固定后是系统进程去读图标，它没有我们的 Uri 授权。
 * 所以选完立刻复制一份到 filesDir/shortcut_icons/ 里。
 */
public final class IconPick {

    private static final String DIR = "shortcut_icons";

    private IconPick() {
    }

    /** 把一个 Uri 复制成 PNG，返回文件绝对路径；失败返回空串。 */
    public static String save(Context c, Uri uri, String key) {
        if (c == null || uri == null) {
            return "";
        }
        String safe = key == null || key.isEmpty()
                ? String.valueOf(System.currentTimeMillis())
                : key.replaceAll("[^A-Za-z0-9_]", "_");
        File dir = new File(c.getFilesDir(), DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            return "";
        }
        File out = new File(dir, safe + ".png");
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            in = c.getContentResolver().openInputStream(uri);
            if (in == null) {
                return "";
            }
            Bitmap src = BitmapFactory.decodeStream(in);
            if (src == null) {
                return "";
            }
            // 磁贴/桌面图标最大也就 192px，先压到这个尺寸，省得几 MB 的原图进 prefs 和系统
            int side = Math.max(src.getWidth(), src.getHeight());
            if (side > 192) {
                float k = 192f / side;
                Bitmap small = Bitmap.createScaledBitmap(src,
                        Math.max(1, Math.round(src.getWidth() * k)),
                        Math.max(1, Math.round(src.getHeight() * k)), true);
                if (small != src) {
                    src.recycle();
                }
                src = small;
            }
            fos = new FileOutputStream(out);
            src.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            src.recycle();
            return out.getAbsolutePath();
        } catch (Throwable t) {
            return "";
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (fos != null) {
                    fos.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 读回自定义图标；路径空或文件没了返回 null。 */
    public static Bitmap load(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        try {
            File f = new File(path);
            if (!f.exists()) {
                return null;
            }
            return BitmapFactory.decodeFile(path);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 删除一个自定义图标文件（记录被删时顺手清掉）。 */
    public static void delete(String path) {
        if (path == null || path.isEmpty()) {
            return;
        }
        try {
            File f = new File(path);
            if (f.exists()) {
                f.delete();
            }
        } catch (Throwable ignored) {
        }
    }
}