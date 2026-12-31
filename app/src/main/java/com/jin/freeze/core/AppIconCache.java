package com.jin.freeze.core;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.util.LruCache;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用图标缓存：内存 Bitmap + 磁盘 PNG 两级，外加并行解码线程池。
 *
 * 进程被划掉后内存缓存会清空，但磁盘缓存还在：冷启动时直接从 cacheDir 读小图，
 * 比每次从 APK 里解析自适应图标（5~20ms/个）快一个数量级。
 */
public final class AppIconCache {

    /**
     * 内存缓存上限（单位 KB，与 sizeOf 的口径一致）。
     * 之前直接拿 192 当上限，实际只够存 1 个 72dp 图标，冷启动第二次渲染时
     * 图标全部落空、只能先显示占位图，看起来就是列表「先空一片、再慢慢补全」。
     */
    private static final int MAX_KB = (int) Math.min(12L * 1024L,
            Math.max(8L * 1024L, Runtime.getRuntime().maxMemory() / 1024L / 8L));
    /** 磁盘缓存上限：超过后按最后使用时间淘汰，避免长期堆积到十几 MB。 */
    private static final long MAX_DISK_BYTES = 5L * 1024L * 1024L;
    // v3：图标改为优先取启动器（含 MIUI/HyperOS 主题图标），旧缓存里的默认图标不再适用
    private static final String DIR_NAME = "jin_icons3";
    /** 主题特征：主题图标包一换就作废两级缓存，避免一直显示旧图标。 */
    private static final String PREFS_THEME = "jin_icon_theme";
    private static final String KEY_THEME_SIG = "signature";
    private static final String KEY_MODE = "mode";
    /** 用户手动指定的图标包；空串 = 跟随系统 icon_pack_name（对齐冰箱的「手动选图标包」）。 */
    private static final String KEY_ICON_PACK = "icon_pack_override";
    /** 取图来源：0 = 系统默认（APK 自带图标），1 = 当前主题图标（启动器实际显示的图标）。 */
    public static final int MODE_SYSTEM = 0;
    public static final int MODE_THEME = 1;
    private static boolean themeChecked;
    /** 首次取图时清一次历史磁盘缓存，保证老用户升级后也能收到 5MB 上限。 */
    private static boolean trimScheduled;

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(MAX_KB) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return Math.max(1, value.getByteCount() / 1024);
                }
            };

    /** 图标解码线程池：单个图标解码约 5~20ms，多个并发能明显缩短首屏等待。 */
    public static final ExecutorService EXEC = Executors.newFixedThreadPool(
            Math.max(2, Math.min(5, Runtime.getRuntime().availableProcessors())), r -> {
                Thread t = new Thread(r, "jin-icon");
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            });

    /**
     * 磁盘写入单独一条线程：图标解码是纯内存操作，PNG 压缩写文件却会占满 CPU。
     * 两者混在一个池里时，首屏的后几十个图标会被前面的压缩写拖慢。
     */
    private static final ExecutorService DISK_WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "jin-icon-disk");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        return t;
    });

    private AppIconCache() {
    }

    /** 统一缓存尺寸：按 72dp 存一份，各页面按自己需要的尺寸缩放显示。 */
    private static int cachePx(Context c) {
        int dp = 72;
        return Math.max(48, Math.round(dp * c.getResources().getDisplayMetrics().density));
    }

    private static String key(String pkg, int px, int mode) {
        return mode + "|" + pkg + "@" + px;
    }

    private static File diskFile(Context c, String pkg, int px) {
        File dir = new File(c.getCacheDir(), DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        // 包名里的 / 等非法字符统一换掉，避免当成子目录；两种取图来源分开存，互不覆盖
        String name = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
        String prefix = getMode(c) == MODE_THEME ? "t_" : "s_";
        return new File(dir, prefix + name + "_" + px + ".png");
    }

    /** 当前取图来源：系统默认 / 当前主题图标。
     *  出厂默认改成「系统默认」（跟随启动器/主题实际显示的图标），更贴近用户桌面看到的样子。 */
    public static int getMode(Context c) {
        if (c == null) {
            return MODE_THEME;
        }
        try {
            int m = c.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
                    .getInt(KEY_MODE, MODE_THEME);
            return m == MODE_THEME ? MODE_THEME : MODE_SYSTEM;
        } catch (Throwable ignored) {
            return MODE_THEME;
        }
    }

    /** 切换取图来源：立即作废两级缓存，下一次取图就按新来源重新解码。 */
    public static void setMode(Context c, int mode) {
        if (c == null) {
            return;
        }
        int m = mode == MODE_THEME ? MODE_THEME : MODE_SYSTEM;
        c.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
                .edit().putInt(KEY_MODE, m).apply();
        themeChecked = false;
        clear(c);
    }

    /** 只查内存缓存，不读磁盘也不解码；没有就返回 null。 */
    public static Drawable peek(Context c, String pkg) {
        if (c == null || pkg == null) {
            return null;
        }
        ensureThemeSignature(c);
        Bitmap bmp = CACHE.get(key(pkg, cachePx(c), getMode(c)));
        return bmp == null ? null : new BitmapDrawable(c.getResources(), bmp);
    }

    /** 内存 → 磁盘，不做 APK 解码；用于首帧快速出图。 */
    public static Drawable peekAny(Context c, String pkg) {
        Drawable hit = peek(c, pkg);
        if (hit != null) {
            return hit;
        }
        if (c == null || pkg == null) {
            return null;
        }
        ensureThemeSignature(c);
        scheduleTrim(c);
        int px = cachePx(c);
        Bitmap bmp = readDisk(c, pkg, px);
        if (bmp == null) {
            return null;
        }
        CACHE.put(key(pkg, px, getMode(c)), bmp);
        return new BitmapDrawable(c.getResources(), bmp);
    }

    /** 内存 → 磁盘 → 启动器/APK 资源，命中后回写两级缓存；失败返回 null。 */
    public static Drawable load(Context c, String pkg, ApplicationInfo ai) {
        if (c == null || pkg == null) {
            return null;
        }
        ensureThemeSignature(c);
        scheduleTrim(c);
        int px = cachePx(c);
        final int mode = getMode(c);
        String k = key(pkg, px, mode);
        Bitmap hit = CACHE.get(k);
        if (hit != null) {
            return new BitmapDrawable(c.getResources(), hit);
        }
        Bitmap fromDisk = readDisk(c, pkg, px);
        if (fromDisk != null) {
            CACHE.put(k, fromDisk);
            return new BitmapDrawable(c.getResources(), fromDisk);
        }
        if (ai == null) {
            return null;
        }
        try {
            // 主题模式：只有 LauncherApps 这条通道带主题图标，取不到再退回应用自身图标；
            // 系统默认模式：直接从 APK 资源取图，绕开 loadIcon（ColorOS 血统的 ROM 会在
            // loadIcon 链路上挂 OplusUXIconLoader，把返回值换成桌面图标包的主题图标，
            // 那样「系统默认」和「跟随系统」就完全一样了）
            Drawable d = mode == MODE_THEME ? themedIcon(c, pkg) : apkOwnIcon(c, ai);
            if (d == null) {
                d = ai.loadIcon(c.getPackageManager());
            }
            if (d == null) {
                return null;
            }
            Bitmap bmp = toBitmap(d, px);
            if (bmp != null) {
                CACHE.put(k, bmp);
                final Bitmap store = bmp;
                // 磁盘缓存放到独立写线程：首次授权后一次要落几百个图标，
                // 同步压缩写文件会把列表拖慢好几秒
                DISK_WRITER.execute(() -> writeDisk(c, pkg, px, store));
                // 统一返回已经渲染好的 BitmapDrawable（与缓存命中路径一致）：
                // 直接返回原始 Drawable 时，MIUI 主题图标（异步加载的 MiuiIconDrawable）
                // 在小组件里按 bounds 同步 draw 会拿到错图（多个应用显示成同一个图标）
                return new BitmapDrawable(c.getResources(), bmp);
            }
            // toBitmap 失败（极端内存情况）不返回原始 Drawable：调用方约定拿到的是已渲染位图
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 供诊断导出：与列表同一套主题图标逻辑（图标包优先，其次启动器）。 */
    public static Drawable loadThemed(Context c, String pkg) {
        if (c == null || pkg == null) {
            return null;
        }
        ensureThemeSignature(c);
        return themedIcon(c, pkg);
    }

    /**
     * APK 自带图标：直接从应用自己的资源里解码，绕开 PackageManager.loadIcon。
     * ColorOS / Oplus 在 loadIcon 链路上挂了 OplusUXIconLoader，返回值会被替换成
     * 桌面图标包的主题图标；只有走资源才拿得到 APK 里真正打包的那张图。
     * 取不到返回 null，由调用方回落 loadIcon。
     */
    private static Drawable apkOwnIcon(Context c, ApplicationInfo ai) {
        if (c == null || ai == null) {
            return null;
        }
        int id = ai.icon != 0 ? ai.icon : ai.logo;
        if (id == 0) {
            return null;
        }
        try {
            android.content.res.Resources res =
                    c.getPackageManager().getResourcesForApplication(ai);
            return res.getDrawable(id, null);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 主题图标：先读系统当前图标包（ColorOS / 一加的 icon_pack_name），
     * 直接从图标包资源里取图；取不到再走 LauncherApps。
     */
    private static Drawable themedIcon(Context c, String pkg) {
        Drawable pack = iconPackIcon(c, pkg);
        if (pack != null) {
            return pack;
        }
        // 图标包 appfilter 未命中：再试 ColorOS / Oplus UxIcon 落盘缓存
        Drawable ux = uxIconDrawable(c, pkg);
        if (ux != null) {
            return ux;
        }
        return launcherThemedIcon(c, pkg);
    }

    /**
     * ColorOS / Oplus UxIcon：桌面会把「渲染过的主题图标」落盘到
     * /data/oplus/uxicons/{pkg}/，该目录 0777 且 SELinux 对 appdomain 全开，
     * 普通 App 可直接读。用来补齐图标包 appfilter 未收录的应用。
     * 取不到返回 null，由调用方继续回落 LauncherApps / 系统图标。
     */
    private static Drawable uxIconDrawable(Context c, String pkg) {
        if (pkg == null) {
            return null;
        }
        String[] roots = {"/data/oplus/uxicons", "/data/oppo/uxicons"};
        for (String root : roots) {
            File dir = new File(root, pkg);
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) {
                continue;
            }
            // 用户自定义图标（choose/ 子目录）优先
            File pick = pickFullIcon(new File(dir, "choose").listFiles());
            if (pick == null) {
                pick = pickFullIcon(files);
            }
            if (pick != null) {
                try {
                    Bitmap bmp = android.graphics.BitmapFactory.decodeFile(pick.getAbsolutePath());
                    if (bmp != null) {
                        diag("  → UxIcon 命中: " + pick.getAbsolutePath());
                        return new BitmapDrawable(c.getResources(), bmp);
                    }
                } catch (Throwable t) {
                    diag("  → UxIcon 读取失败: " + t);
                }
            }
            // 没有完整图标：尝试 recfg(前景) + recbg(背景) 合成
            Drawable layered = composeUxLayers(c, files);
            if (layered != null) {
                return layered;
            }
        }
        return null;
    }

    /** 从文件列表挑一张「完整彩色图标」：排除分层/遮罩文件，取体积最大者。 */
    private static File pickFullIcon(File[] files) {
        File best = null;
        if (files == null) {
            return null;
        }
        for (File f : files) {
            if (f == null || !f.isFile()) {
                continue;
            }
            String n = f.getName().toLowerCase(java.util.Locale.ROOT);
            if (!n.endsWith(".png")) {
                continue;
            }
            // 这些是分层 / 遮罩 / 多尺寸变体，不是可直接显示的完整图标
            if (n.contains("monochrome") || n.startsWith("recfg")
                    || n.startsWith("recbg") || n.startsWith("rec_night")
                    || n.startsWith("dialer_") || n.contains("game_app")
                    || n.contains("_1x2") || n.contains("_2x1") || n.contains("_2x2")) {
                continue;
            }
            if (best == null || f.length() > best.length()) {
                best = f;
            }
        }
        return best;
    }

    /** recfg(前景) + recbg(背景) 合成成一张图标。 */
    private static Drawable composeUxLayers(Context c, File[] files) {
        File fg = null, bg = null;
        if (files != null) {
            for (File f : files) {
                if (f == null || !f.isFile()) {
                    continue;
                }
                String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                if (n.startsWith("recfg") && n.endsWith(".png") && fg == null) {
                    fg = f;
                } else if (n.startsWith("recbg") && n.endsWith(".png") && bg == null) {
                    bg = f;
                }
            }
        }
        if (fg == null) {
            return null;
        }
        try {
            Bitmap back = bg == null ? null
                    : android.graphics.BitmapFactory.decodeFile(bg.getAbsolutePath());
            Bitmap front = android.graphics.BitmapFactory.decodeFile(fg.getAbsolutePath());
            if (front == null) {
                return null;
            }
            int size = Math.max(back == null ? 0 : back.getWidth(), front.getWidth());
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(out);
            if (back != null) {
                cv.drawBitmap(back, 0, 0, null);
            }
            cv.drawBitmap(front, 0, 0, null);
            diag("  → UxIcon 分层合成: " + fg.getAbsolutePath()
                    + (bg == null ? "" : " + " + bg.getAbsolutePath()));
            return new BitmapDrawable(c.getResources(), out);
        } catch (Throwable t) {
            diag("  → UxIcon 分层合成失败: " + t);
            return null;
        }
    }

    /** 诊断用：列出某包在 ColorOS UxIcon 缓存目录里的全部文件（文件名 + 大小）。 */
    public static String uxIconDirDiag(String pkg) {
        StringBuilder sb = new StringBuilder();
        if (pkg == null) {
            return "（包名空）\n";
        }
        String[] roots = {"/data/oplus/uxicons", "/data/oppo/uxicons"};
        boolean any = false;
        for (String root : roots) {
            File dir = new File(root, pkg);
            File[] files = dir.listFiles();
            if (files == null || files.length == 0) {
                continue;
            }
            any = true;
            sb.append("  ").append(dir.getAbsolutePath()).append(" :\n");
            for (File f : files) {
                if (f == null) {
                    continue;
                }
                sb.append("    ").append(f.isDirectory() ? "[D] " : "    ")
                        .append(f.getName()).append("  ").append(f.length()).append("B\n");
            }
        }
        if (!any) {
            sb.append("  （UxIcon 缓存目录不存在或不可读）\n");
        }
        return sb.toString();
    }

    /** ColorOS / Oplus：系统设置里当前选中的第三方图标包包名（进程内缓存，换主题时清空）。 */
    private static volatile String sysPackCached;
    private static volatile boolean sysPackLoaded;

    private static String systemIconPack(Context c) {
        if (sysPackLoaded) {
            return sysPackCached;
        }
        String value = null;
        try {
            String p = Settings.System.getString(c.getContentResolver(), "icon_pack_name");
            if (p != null) {
                p = p.trim();
                value = p.isEmpty() ? null : p;
            }
        } catch (Throwable ignored) {
        }
        sysPackCached = value;
        sysPackLoaded = true;
        return value;
    }

    /** 用户手动指定的图标包；null 表示跟随系统 icon_pack_name。 */
    public static String getIconPackOverride(Context c) {
        if (c == null) {
            return null;
        }
        try {
            String p = c.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
                    .getString(KEY_ICON_PACK, null);
            if (p == null) {
                return null;
            }
            p = p.trim();
            return p.isEmpty() ? null : p;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 手动指定图标包（传 null 恢复跟随系统）：重置 appfilter 解析结果并作废图标缓存。 */
    public static void setIconPackOverride(Context c, String pack) {
        if (c == null) {
            return;
        }
        String v = pack == null ? "" : pack.trim();
        c.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
                .edit().putString(KEY_ICON_PACK, v).apply();
        packMapPkg = null;
        packMap = null;
        themeChecked = false;
        clear(c);
    }

    /** 当前生效的图标包：手动指定优先，否则读系统 icon_pack_name。 */
    public static String activeIconPack(Context c) {
        String o = getIconPackOverride(c);
        return o != null ? o : systemIconPack(c);
    }

    /** 系统设置里的图标包（不受手动指定影响），供设置页与诊断展示。 */
    public static String systemIconPackName(Context c) {
        return systemIconPack(c);
    }

    /**
     * 枚举已安装图标包（ADW / GO 两种标准 action，与冰箱 B0/v 的做法一致），
     * 返回 {包名, 显示名}。仅用于给用户手选，取不到不影响跟随系统。
     */
    public static List<String[]> listIconPacks(Context c) {
        List<String[]> out = new java.util.ArrayList<>();
        if (c == null) {
            return out;
        }
        java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
        android.content.pm.PackageManager pm = c.getPackageManager();
        String[] actions = {"org.adw.launcher.THEMES", "com.gau.go.launcherex.theme"};
        for (String action : actions) {
            try {
                List<android.content.pm.ResolveInfo> list =
                        pm.queryIntentActivities(new android.content.Intent(action), 0);
                if (list == null) {
                    continue;
                }
                for (android.content.pm.ResolveInfo ri : list) {
                    if (ri == null || ri.activityInfo == null) {
                        continue;
                    }
                    String p = ri.activityInfo.packageName;
                    if (p == null || p.equals(c.getPackageName()) || !seen.add(p)) {
                        continue;
                    }
                    String label;
                    try {
                        label = String.valueOf(ri.loadLabel(pm));
                    } catch (Throwable t) {
                        label = p;
                    }
                    out.add(new String[]{p, label});
                }
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static Drawable iconPackIcon(Context c, String pkg) {
        String pack = activeIconPack(c);
        final boolean dbg = diagActive;
        if (dbg) {
            diag("iconPackIcon pkg=" + pkg + " icon_pack_name=" + pack);
        }
        if (pack == null || pack.equals(c.getPackageName())) {
            if (dbg) {
                diag("  → 跳过（图标包未设置或自身）");
            }
            return null;
        }
        try {
            Context pc = packContext(c, pack);
            if (dbg) {
                diag("  → createPackageContext OK: " + pc);
            }
            ensurePackMap(pc, pack);
            Map<String, String> map = packMap;
            String name = map == null ? null : map.get(pkg);
            if (name == null) {
                // 兜底：图标包里常用「包名把点换成下划线」命名
                name = pkg.replace('.', '_');
                if (dbg) {
                    diag("  → map 未命中，兜底 name=" + name);
                }
            } else if (dbg) {
                diag("  → map 命中 name=" + name);
            }
            Resources r = pc.getResources();
            int id = packDrawableId(r, pack, name);
            if (dbg) {
                diag("  → drawableId=" + id);
            }
            if (id == 0) {
                return null;
            }
            return r.getDrawable(id, c.getTheme());
        } catch (Throwable t) {
            if (dbg) {
                diag("  → createPackageContext 失败: " + t);
            }
            return null;
        }
    }

    private static volatile String packMapPkg;
    private static volatile Map<String, String> packMap;
    /** 图标包 Context 缓存：createPackageContext 每次要解析一遍对方包，逐个图标调用非常慢。 */
    private static volatile Context packCtx;
    private static volatile String packCtxPkg;
    /** 诊断日志：diagnostics 调用时重置，图标包解析关键步骤往里 append。 */
    private static volatile StringBuilder diagLog = new StringBuilder();
    /** 只有正在导出诊断包时才收集日志；平时逐图标拼字符串会明显拖慢解码。 */
    private static volatile boolean diagActive;

    /** 诊断包导出前先调这个，再跑 loadThemed / systemDrawable，完事后用 {@link #takeDiagLog} 取。 */
    public static void startDiag() {
        diagLog = new StringBuilder();
        diagActive = true;
    }

    public static String takeDiagLog() {
        diagActive = false;
        StringBuilder sb = diagLog;
        diagLog = new StringBuilder();
        return sb == null ? "" : sb.toString();
    }

    private static void diag(String msg) {
        if (!diagActive) {
            return;
        }
        StringBuilder sb = diagLog;
        if (sb == null) {
            return;
        }
        sb.append(msg).append('\n');
    }

    /** 复用图标包的 Context/Resources，避免每取一张图都重新 createPackageContext。 */
    private static Context packContext(Context c, String pack) throws Exception {
        Context cached = packCtx;
        if (cached != null && pack.equals(packCtxPkg)) {
            return cached;
        }
        Context base = c.getApplicationContext();
        Context pc = (base == null ? c : base)
                .createPackageContext(pack, Context.CONTEXT_IGNORE_SECURITY);
        packCtx = pc;
        packCtxPkg = pack;
        return pc;
    }

    /** 解析图标包的 appfilter.xml（标准图标包）与 allApps.xml（OPPO 图标包）。 */
    private static synchronized void ensurePackMap(Context pc, String pack) {
        if (pack.equals(packMapPkg) && packMap != null) {
            diag("ensurePackMap skip (cached) pack=" + pack + " size=" + packMap.size());
            return;
        }
        diag("ensurePackMap begin pack=" + pack);
        Map<String, String> map = new HashMap<>();
        Resources r = pc.getResources();
        loadAppFilter(r, pack, map);
        loadOppoAllApps(pc, r, pack, map);
        diag("ensurePackMap done size=" + map.size());
        packMap = map;
        packMapPkg = pack;
    }

    private static void loadAppFilter(Resources r, String pack, Map<String, String> map) {
        try {
            int xml = r.getIdentifier("appfilter", "xml", pack);
            diag("  appfilter.xml id=" + xml);
            if (xml == 0) {
                return;
            }
            android.content.res.XmlResourceParser xp = r.getXml(xml);
            int ev;
            int n = 0;
            while ((ev = xp.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev != XmlPullParser.START_TAG || !"item".equals(xp.getName())) {
                    continue;
                }
                String comp = xp.getAttributeValue(null, "component");
                String drawable = xp.getAttributeValue(null, "drawable");
                String p = componentPackage(comp);
                if (p != null && drawable != null && !map.containsKey(p)) {
                    map.put(p, drawable);
                    n++;
                }
            }
            xp.close();
            diag("  appfilter.xml 解析 " + n + " 条");
        } catch (Throwable t) {
            diag("  appfilter.xml 异常: " + t);
        }
    }

    /** ComponentInfo{com.foo/com.foo.Main} → com.foo */
    private static String componentPackage(String comp) {
        if (comp == null) {
            return null;
        }
        int open = comp.indexOf('{');
        int slash = comp.indexOf('/', open + 1);
        if (open < 0 || slash <= open) {
            return null;
        }
        String p = comp.substring(open + 1, slash).trim();
        return p.isEmpty() ? null : p;
    }

    private static void loadOppoAllApps(Context pc, Resources r, String pack,
                                        Map<String, String> map) {
        InputStream in = null;
        String source = null;
        try {
            int raw = r.getIdentifier("allApps", "raw", pack);
            if (raw != 0) {
                in = r.openRawResource(raw);
                source = "res/raw/allApps.xml";
            } else {
                in = pc.getAssets().open("allApps.xml");
                source = "assets/allApps.xml";
            }
            diag("  allApps.xml 来源=" + source);
            XmlPullParser xp = XmlPullParserFactory.newInstance().newPullParser();
            xp.setInput(in, "UTF-8");
            int ev;
            int n = 0;
            while ((ev = xp.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev != XmlPullParser.START_TAG || !"icon".equals(xp.getName())) {
                    continue;
                }
                String name = xp.getAttributeValue(null, "name");
                String p = xp.getAttributeValue(null, "package");
                if (name == null || p == null) {
                    continue;
                }
                if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".png")) {
                    name = name.substring(0, name.length() - 4);
                }
                if (!map.containsKey(p)) {
                    map.put(p, name);
                    n++;
                }
            }
            diag("  allApps.xml 解析 " + n + " 条");
        } catch (Throwable t) {
            diag("  allApps.xml 异常 (" + source + "): " + t);
        } finally {
            try {
                if (in != null) {
                    in.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static int packDrawableId(Resources r, String pack, String name) {
        int id = r.getIdentifier(name, "drawable", pack);
        if (id == 0) {
            id = r.getIdentifier(name, "mipmap", pack);
        }
        if (id == 0) {
            String safe = name.replaceAll("[^a-zA-Z0-9_]", "_");
            id = r.getIdentifier(safe, "drawable", pack);
            if (id == 0) {
                id = r.getIdentifier(safe, "mipmap", pack);
            }
        }
        return id;
    }

    /**
     * 从 LauncherApps 取「启动器实际显示的图标」。
     * 关键点：密度必须传 0。MIUI/HyperOS 的主题图标是按固定密度打包的，
     * 指定了具体 dpi 时系统会走普通资源、把主题图标丢掉；传 0 才回落到主题图标。
     */
    private static Drawable launcherThemedIcon(Context c, String pkg) {
        try {
            LauncherApps la = (LauncherApps) c.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la == null) {
                return null;
            }
            List<LauncherActivityInfo> list = la.getActivityList(pkg, Process.myUserHandle());
            if (list == null || list.isEmpty()) {
                return null;
            }
            for (LauncherActivityInfo info : list) {
                if (info == null) {
                    continue;
                }
                Drawable d;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    d = info.getIcon(0);
                } else {
                    d = info.getIcon(c.getResources().getDisplayMetrics().densityDpi);
                }
                if (d != null) {
                    return d;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 主题图标包变化时清空缓存：图标是按包名缓存的，不主动作废就会一直显示旧主题。
     * 只在本进程第一次取图标时比对一次，后续零开销。
     */
    private static void ensureThemeSignature(Context c) {
        if (themeChecked) {
            return;
        }
        themeChecked = true;
        try {
            String sig = themeSignature(c);
            android.content.SharedPreferences sp =
                    c.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE);
            String old = sp.getString(KEY_THEME_SIG, null);
            if (old != null && !old.equals(sig)) {
                clear(c);
            }
            if (!sig.equals(old)) {
                sp.edit().putString(KEY_THEME_SIG, sig).apply();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 当前主题图标包的特征值：换主题/换图标包后这些值会变。
     * 小米取主题相关三键；ColorOS / Oplus 取图标包、图标形状与 UxIcon 版本。
     * 读不到就返回空串，不影响其它 ROM。
     */
    private static String themeSignature(Context c) {
        try {
            android.content.ContentResolver cr = c.getContentResolver();
            String a = Settings.System.getString(cr, "customize_icon_init_time");
            String b = Settings.Secure.getString(
                    cr, "theme_customization_overlay_packages");
            String d = Settings.System.getString(cr, "theme_icon_pack");
            String e = Settings.System.getString(cr, "icon_pack_name");
            String f = Settings.Secure.getString(cr, "com.oplus.icons.icon_config");
            String g = Settings.Global.getString(cr, "uxicon.config_version");
            // 手动指定的图标包也算进签名：换包后必须作废旧缓存
            String ov = getIconPackOverride(c);
            return String.valueOf(a) + "|" + String.valueOf(b) + "|" + String.valueOf(d)
                    + "|" + String.valueOf(e) + "|" + String.valueOf(ov) + "|"
                    + String.valueOf(f) + "|" + String.valueOf(g);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static Bitmap toBitmap(Drawable d, int px) {
        try {
            Bitmap raw = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(raw);
            d.setBounds(0, 0, px, px);
            d.draw(canvas);
            return normalize(raw, px);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 统一图标观感尺寸：先裁掉四周透明留白，再等比放大到固定画布。
     * 部分设备/ROM 的主题图标、老式矩形图标自带不同大小的留白，直接铺满方框会显得忽大忽小；
     * 裁白边后按同一留边比例重新排布，所有图标的实际占位就一致了。
     */
    private static Bitmap normalize(Bitmap src, int px) {
        int w = src.getWidth();
        int h = src.getHeight();
        int left = w, top = h, right = -1, bottom = -1;
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            src.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                if ((row[x] >>> 24) > 10) {
                    if (x < left) {
                        left = x;
                    }
                    if (x > right) {
                        right = x;
                    }
                    if (y < top) {
                        top = y;
                    }
                    if (y > bottom) {
                        bottom = y;
                    }
                }
            }
        }
        // 全透明（或取不到内容边界）时保持原图，避免把异常图标画成空白
        if (right < left || bottom < top) {
            return src;
        }
        int cw = right - left + 1;
        int ch = bottom - top + 1;
        int margin = Math.max(2, Math.round(px * 0.06f));
        int box = px - margin * 2;
        float scale = Math.min((float) box / cw, (float) box / ch);
        int dw = Math.max(1, Math.round(cw * scale));
        int dh = Math.max(1, Math.round(ch * scale));
        Bitmap out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.FILTER_BITMAP_FLAG
                        | android.graphics.Paint.ANTI_ALIAS_FLAG);
        int ox = (px - dw) / 2;
        int oy = (px - dh) / 2;
        canvas.drawBitmap(src,
                new android.graphics.Rect(left, top, right + 1, bottom + 1),
                new android.graphics.Rect(ox, oy, ox + dw, oy + dh), paint);
        src.recycle();
        return out;
    }

    private static Bitmap readDisk(Context c, String pkg, int px) {
        File f = diskFile(c, pkg, px);
        if (f == null || !f.exists()) {
            return null;
        }
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Exception e) {
            return null;
        }
    }

    private static void writeDisk(Context c, String pkg, int px, Bitmap bmp) {
        File f = diskFile(c, pkg, px);
        if (f == null) {
            return;
        }
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (Exception ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
        }
        trimDisk(c);
    }

    private static synchronized void scheduleTrim(Context c) {
        if (trimScheduled) {
            return;
        }
        trimScheduled = true;
        DISK_WRITER.execute(() -> trimDisk(c));
    }

    /** 磁盘缓存超过 5MB 时，按最后修改时间从旧到新删到 90% 以下。 */
    private static void trimDisk(Context c) {
        File dir = new File(c.getCacheDir(), DIR_NAME);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) {
            return;
        }
        long total = 0;
        for (File f : files) {
            total += f.length();
        }
        if (total <= MAX_DISK_BYTES) {
            return;
        }
        java.util.Arrays.sort(files, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        long target = MAX_DISK_BYTES * 9L / 10L;
        for (File f : files) {
            if (total <= target) {
                break;
            }
            long len = f.length();
            if (f.delete()) {
                total -= len;
            }
        }
    }

    /** 安装/卸载应用后清一遍，避免拿到旧图标。 */
    public static void clear(Context c) {
        CACHE.evictAll();
        // 系统图标包/图标包 Context 跟着主题一起失效，下次取图重新解析
        sysPackLoaded = false;
        sysPackCached = null;
        packCtx = null;
        packCtxPkg = null;
        File dir = new File(c.getCacheDir(), DIR_NAME);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }
}