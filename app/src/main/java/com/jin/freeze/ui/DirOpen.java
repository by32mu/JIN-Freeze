package com.jin.freeze.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.SystemClock;
import android.text.TextUtils;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 路径行的统一交互：<b>点击</b>交给真正的文件管理器打开该目录，<b>长按</b>复制完整路径。
 *
 * <p>「目录关联」与「应用详情」两页共用这一份实现，避免两处行为漂移。
 *
 * <p>为什么不能直接按 MIME 让系统挑：<br>
 * 以前用的 {@code resource/folder} 是非标准类型，实测只有夸克浏览器/网盘、微信输入法
 * 「隔空传送」、装包工具会注册它，MT、系统文件管理器、系统「文件」（DocumentsUI）
 * 一个都不注册。于是点路径会落进这些网盘/传送类应用；设备上只剩微信输入法一个候选时，
 * 系统连选择器都不弹、直接跳过去。所以这里改成<b>白名单式</b>：
 * 只收集已知文件管理器的「浏览目录」入口，再统一走系统「打开方式」让用户自己选。
 */
final class DirOpen {

    private DirOpen() {
    }

    /** 官方目录 MIME：系统文件管理器 / 系统「文件」/ 各文件管理器都认。 */
    private static final String MIME_DIR = "vnd.android.document/directory";

    /** 常见文件管理器包名：只列这些，网盘 / 隔空传送 / 装包工具不进「打开目录」选择项。 */
    private static final String[] FILE_MANAGER_PKGS = {
            "bin.mt.plus",                       // MT 管理器
            "com.android.fileexplorer",          // 系统文件管理器
            "com.google.android.documentsui",    // 系统「文件」
            "com.android.documentsui",
            "com.mi.android.globalFileexplorer", // 小米「文件管理」
            "com.estrongs.android.pop",          // ES 文件浏览器
            "com.mixplorer",                     // MiXplorer
            "com.solid.lab.fileexplorer",        // Solid Explorer
            "com.sec.android.app.myfiles",       // 三星「我的文件」
            "com.oplus.filemanager",             // OPPO / 一加
            "com.coloros.filemanager",
            "com.huawei.hidisk",                 // 华为「文件管理」
    };

    /** 点击/长按防抖：距上次触发不足 TAP_GAP_MS 则忽略，连点连按只响应一次。 */
    private static final long TAP_GAP_MS = 800L;
    private static long lastTapAt = 0L;

    /**
     * 点击路径：弹出系统「打开方式」，只交给真正的文件管理器打开该目录。
     *
     * <p>路径指向文件（如 {@code .../base.apk}）时打开它所在的目录——用户点安装路径
     * 想看的就是那个目录，而不是让某个应用去「打开」这个 apk。
     */
    static void open(Context ctx, String path) {
        if (ctx == null || TextUtils.isEmpty(path) || "—".equals(path)) {
            return;
        }
        if (!acceptTap()) {
            return;
        }
        // targetSdk>=24：把 file:// 交给其他应用会触发 FileUriExposedException，
        // startActivity 直接失败，连「打开方式」选择器都弹不出来。反射关掉该检查（隐藏 API，失败忽略）。
        disableFileUriExposure();

        final Uri uri = Uri.parse("file://" + dirOf(path));
        final PackageManager pm = ctx.getPackageManager();

        List<Intent> fits = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String pkg : FILE_MANAGER_PKGS) {
            if (!seen.add(pkg)) {
                continue;
            }
            Intent i = dirOpener(pm, uri, pkg);
            if (i != null) {
                fits.add(i);
            }
        }
        if (!fits.isEmpty()) {
            startDirChooser(ctx, fits);
            return;
        }

        // 一个已知文件管理器都没装：退回系统「打开方式」，至少不写死到某个具体应用。
        Intent dir = new Intent(Intent.ACTION_VIEW);
        dir.setDataAndType(uri, MIME_DIR);
        dir.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (pm.queryIntentActivities(dir, 0).isEmpty()) {
            toast(ctx, "没有可打开该目录的应用");
            return;
        }
        try {
            ctx.startActivity(Intent.createChooser(dir, "打开目录"));
        } catch (Throwable t) {
            toast(ctx, "没有可打开该目录的应用");
        }
    }

    /** 长按路径：复制完整路径到剪贴板，tip 为提示语（两页文案不同）。 */
    static void copy(Context ctx, String tip, String path) {
        if (ctx == null || TextUtils.isEmpty(path) || "—".equals(path)) {
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("路径", path));
                toast(ctx, TextUtils.isEmpty(tip) ? "已复制路径" : tip);
            }
        } catch (Throwable t) {
            toast(ctx, "复制失败");
        }
    }

    /** 路径指向 apk 文件时，取它所在的目录。 */
    private static String dirOf(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".apk") || lower.endsWith(".apks") || lower.endsWith(".xapk")
                || lower.endsWith(".zip")) {
            int cut = path.lastIndexOf('/');
            if (cut > 0) {
                return path.substring(0, cut);
            }
        }
        return path;
    }

    /** 统一走系统「打开方式」：让用户看到可选项，而不是被某个应用直接接管。 */
    private static void startDirChooser(Context ctx, List<Intent> fits) {
        try {
            Intent chooser = Intent.createChooser(fits.get(0), "打开目录");
            if (fits.size() > 1) {
                chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS,
                        fits.subList(1, fits.size()).toArray(new android.os.Parcelable[0]));
            }
            ctx.startActivity(chooser);
        } catch (Throwable t) {
            toast(ctx, "没有可打开该目录的应用");
        }
    }

    /**
     * 为一个白名单文件管理器找到「浏览该目录」的入口：
     * 先按官方目录 MIME 查，查不到再用通配 *&#47;* 查（MT 只认通配），
     * 并排除解压 / 移动 / 选文件 / 装包这类非浏览 Activity。
     * 系统文件管理器（com.android.fileexplorer）主界面不声明 VIEW 过滤器，
     * 但显式拉起 MainActivity 并带上 file:// 能定位到目录，单独兜底。
     */
    private static Intent dirOpener(PackageManager pm, Uri uri, String pkg) {
        Intent dir = new Intent(Intent.ACTION_VIEW);
        dir.setDataAndType(uri, MIME_DIR);
        dir.setPackage(pkg);
        Intent found = pickBrowser(pm, dir);
        if (found != null) {
            return found;
        }
        Intent any = new Intent(Intent.ACTION_VIEW);
        any.setDataAndType(uri, "*/*");
        any.setPackage(pkg);
        found = pickBrowser(pm, any);
        if (found != null) {
            return found;
        }
        if ("com.android.fileexplorer".equals(pkg)) {
            Intent main = new Intent(Intent.ACTION_VIEW);
            main.setDataAndType(uri, MIME_DIR);
            main.setClassName(pkg, "com.android.fileexplorer.MainActivity");
            main.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            return main;
        }
        return null;
    }

    /** 从查询结果里挑一个「浏览目录」入口，优先浏览类、排除解压 / 移动 / 选文件 / 装包 / 播放器这类歪路。 */
    private static Intent pickBrowser(PackageManager pm, Intent probe) {
        List<ResolveInfo> list = pm.queryIntentActivities(probe, 0);
        // 先按「浏览类」名字挑（openfile / files / main / browser / explore / home），
        // 挑不到再用第一个非歪路项，避免 MT 这类多 Activity 的包误选文本编辑器。
        String[] browseHints = {"openfile", "files", "main", "browser", "explore", "home"};
        for (String hint : browseHints) {
            for (ResolveInfo ri : list) {
                if (ri.activityInfo == null) {
                    continue;
                }
                String lower = ri.activityInfo.name.toLowerCase(Locale.ROOT);
                if (!lower.contains(hint) || isSkewed(lower)) {
                    continue;
                }
                return explicit(probe, ri);
            }
        }
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) {
                continue;
            }
            String lower = ri.activityInfo.name.toLowerCase(Locale.ROOT);
            if (isSkewed(lower)) {
                continue;
            }
            return explicit(probe, ri);
        }
        return null;
    }

    /** 解压 / 移动 / 选文件 / 装包 / 播放这类不是「浏览目录」的入口。 */
    private static boolean isSkewed(String lowerName) {
        return lowerName.contains("extract") || lowerName.contains("move") || lowerName.contains("pick")
                || lowerName.contains("installer") || lowerName.contains("transfer")
                || lowerName.contains("send") || lowerName.contains("player") || lowerName.contains("viewer");
    }

    private static Intent explicit(Intent probe, ResolveInfo ri) {
        Intent out = new Intent(probe);
        out.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
        out.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return out;
    }

    private static boolean acceptTap() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastTapAt < TAP_GAP_MS) {
            return false;
        }
        lastTapAt = now;
        return true;
    }

    /** 反射关闭 StrictMode 的 file:// URI 暴露检查，让 file:// 能正常交给其他应用打开。 */
    private static void disableFileUriExposure() {
        try {
            android.os.StrictMode.class.getMethod("disableDeathOnFileUriExposure").invoke(null);
        } catch (Throwable ignored) {
            // 新系统屏蔽该隐藏 API 时忽略：即便不关，也不该因它崩掉整个点击
        }
    }

    private static void toast(Context ctx, String msg) {
        try {
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}