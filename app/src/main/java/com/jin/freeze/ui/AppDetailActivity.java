package com.jin.freeze.ui;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 应用详情：长按图标 → 应用管理里的「应用详情」。
 *
 * <p>字段照爱玩机工具箱的「应用详情」页分四组：基本信息 / 安装信息 / 编译信息 / 运行状态。
 *
 * <p>硬约束（2026-12-09 用户要求）：<b>不需要 Root、Shizuku、LSPosed 任何特权</b>，
 * 全部走普通 App 就能用的 {@link PackageManager} 接口 + 直接读该应用的 APK（base.apk
 * 是 0644 可读）。所以爱玩机里靠 shell / dumpsys 才拿得到的几项（SDK 编译版本、
 * Gradle 版本与编译时间、dex2oat 过滤器、最高占用 CPU、Application 类）这里不做假数据，
 * 直接不列；能做的（Lib 列表、Kotlin 引入、加固方式）改成解析 APK 目录得到。
 */
public class AppDetailActivity extends JinPanelActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_LABEL = "label";

    private String pkg = "";
    private String appLabel = "";

    /** APK 里扫出来的信息，扫一次给多行复用。 */
    private final TreeSet<String> apkAbis = new TreeSet<>();
    private int kotlinModules;
    private String packerName = "";

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("应用详情");
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 52));

        pkg = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_PKG);
        appLabel = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_LABEL);
        if (pkg == null) {
            pkg = "";
        }
        if (TextUtils.isEmpty(appLabel)) {
            appLabel = pkg;
        }

        PackageInfo pi = loadPackage();
        if (pi == null || pi.applicationInfo == null) {
            body.addView(Ui.text(this, "读取不到该应用的安装信息", 13, Ui.TEXT_SECONDARY, false));
            return;
        }
        final ApplicationInfo ai = pi.applicationInfo;
        scanApk(ai.sourceDir);

        // 头部与应用管理里其它二级页同一套：图标 + 名称 + 包名
        addAppHeader(body, pkg, label(ai));
        basicSection(body, pi, ai);
        installSection(body, pi, ai);
        buildSection(body, pi, ai);
        runtimeSection(body, pi, ai);
    }

    // ---------------- 四组字段 ----------------

    private void basicSection(LinearLayout body, PackageInfo pi, ApplicationInfo ai) {
        body.addView(Ui.sectionTitle(this, "基本信息"));
        body.addView(row("应用名", label(ai)));
        body.addView(row("包名", pkg));
        body.addView(row("版本名称", safe(pi.versionName)));
        body.addView(row("版本代号", String.valueOf(versionCode(pi))));
    }

    private void installSection(LinearLayout body, PackageInfo pi, ApplicationInfo ai) {
        body.addView(Ui.sectionTitle(this, "安装信息"));
        // ApplicationInfo.installerPackageName 是 @hide 字段（编译期拿不到），
        // 走公开接口：API 30+ 用 getInstallSourceInfo，更早退回 getInstallerPackageName
        String installer = safe(installerOf());
        body.addView(row("安装市场来源", installerLabel(installer)));
        body.addView(row("市场包名", installer));
        body.addView(row("首次安装时间", time(pi.firstInstallTime)));
        body.addView(row("最后更新时间", time(pi.lastUpdateTime)));
        body.addView(row("更新时间差", gap(pi.lastUpdateTime - pi.firstInstallTime)));
        body.addView(row("已存活时间差", gap(System.currentTimeMillis() - pi.firstInstallTime)));
        body.addView(row("安装路径", safe(ai.publicSourceDir != null
                ? ai.publicSourceDir : ai.sourceDir)));
        body.addView(row("移除路径", removePath(ai)));
    }

    private void buildSection(LinearLayout body, PackageInfo pi, ApplicationInfo ai) {
        body.addView(Ui.sectionTitle(this, "编译信息"));
        body.addView(row("应用类型", isDebug(ai) ? "测试版" : "正式版"));
        body.addView(row("支持的Lib", apkAbis.isEmpty() ? "无 native 库" : TextUtils.join("、", apkAbis)));
        body.addView(row("兼容运行版本", apiText(ai.targetSdkVersion)));
        body.addView(row("SDK最小兼容版本", apiText(ai.minSdkVersion)));
        body.addView(row("Kotlin引入库", kotlinModules > 0
                ? "已引入 Kotlin（" + kotlinModules + " 个模块）" : "未引入 Kotlin"));
        body.addView(row("应用加固方式", TextUtils.isEmpty(packerName) ? "未检测到加固" : packerName));
        body.addView(row("桌面启动项", launchComponent(pi)));
        body.addView(row("隐式启动入口", implicitEntry()));
    }

    private void runtimeSection(LinearLayout body, PackageInfo pi, ApplicationInfo ai) {
        body.addView(Ui.sectionTitle(this, "运行状态"));
        body.addView(row("运行环境", runtimeArch(ai)));
        body.addView(row("uid", String.valueOf(ai.uid)));
        body.addView(row("数据目录", safe(ai.dataDir)));
        body.addView(row("安装位置", isExternal(ai) ? "外部存储（SD 卡）" : "内部存储"));
    }

    // ---------------- 数据读取 ----------------

    private PackageInfo loadPackage() {
        if (TextUtils.isEmpty(pkg)) {
            return null;
        }
        try {
            return getPackageManager().getPackageInfo(pkg, 0);
        } catch (Throwable t) {
            return null;
        }
    }

    private String label(ApplicationInfo ai) {
        try {
            CharSequence cs = getPackageManager().getApplicationLabel(ai);
            if (!TextUtils.isEmpty(cs)) {
                return cs.toString();
            }
        } catch (Throwable ignored) {
        }
        return TextUtils.isEmpty(appLabel) ? pkg : appLabel;
    }

    /** 安装来源包名：getInstallSourceInfo（API 30+）优先，取不到再退回旧接口。 */
    private String installerOf() {
        if (TextUtils.isEmpty(pkg)) {
            return "";
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                android.content.pm.InstallSourceInfo info =
                        getPackageManager().getInstallSourceInfo(pkg);
                if (info != null && !TextUtils.isEmpty(info.getInstallingPackageName())) {
                    return info.getInstallingPackageName();
                }
            } catch (Throwable ignored) {
            }
        }
        try {
            String s = getPackageManager().getInstallerPackageName(pkg);
            return s == null ? "" : s;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 安装来源应用的名字；来源是包安装器时显示它的应用名，取不到就退回包名。 */
    private String installerLabel(String installer) {
        if (TextUtils.isEmpty(installer)) {
            return "未知来源";
        }
        try {
            ApplicationInfo src = getPackageManager().getApplicationInfo(installer, 0);
            CharSequence cs = getPackageManager().getApplicationLabel(src);
            if (!TextUtils.isEmpty(cs)) {
                return cs.toString();
            }
        } catch (Throwable ignored) {
        }
        return installer;
    }

    /** 移除路径：APK 所在目录（与爱玩机一致，末尾带 /）。 */
    private String removePath(ApplicationInfo ai) {
        String dir = ai.publicSourceDir != null ? ai.publicSourceDir : ai.sourceDir;
        if (TextUtils.isEmpty(dir)) {
            return "—";
        }
        int cut = dir.lastIndexOf('/');
        return cut > 0 ? dir.substring(0, cut + 1) : dir;
    }

    private String launchComponent(PackageInfo pi) {
        // 停用/暂停的应用 getLaunchIntentForPackage 会返回 null，补一次带停用位的查询
        try {
            Intent it = getPackageManager().getLaunchIntentForPackage(pkg);
            if (it != null && it.getComponent() != null) {
                return it.getComponent().flattenToShortString();
            }
        } catch (Throwable ignored) {
        }
        try {
            Intent probe = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(pkg);
            List<ResolveInfo> list = getPackageManager().queryIntentActivities(
                    probe, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (list != null && !list.isEmpty() && list.get(0).activityInfo != null) {
                return new android.content.ComponentName(pkg, list.get(0).activityInfo.name)
                        .flattenToShortString();
            }
        } catch (Throwable ignored) {
        }
        return "无桌面入口";
    }

    /** 隐式启动入口：不带包名的 LAUNCHER 查询里命中该应用的那一条。 */
    private String implicitEntry() {
        try {
            Intent probe = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> list = getPackageManager().queryIntentActivities(
                    probe, PackageManager.MATCH_DISABLED_COMPONENTS);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo != null && pkg.equals(ri.activityInfo.packageName)) {
                        return new android.content.ComponentName(pkg, ri.activityInfo.name)
                                .flattenToShortString();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "无隐式入口";
    }

    /**
     * 运行环境：ApplicationInfo.primaryCpuAbi 也是 @hide，改看 nativeLibraryDir 的最后一段
     * （/data/app/xxx/lib/arm64 → arm64-v8a）。没有 native 目录就是纯 Java。
     */
    private String runtimeArch(ApplicationInfo ai) {
        String dir = ai.nativeLibraryDir;
        if (!TextUtils.isEmpty(dir)) {
            String seg = dir.substring(dir.lastIndexOf('/') + 1);
            if (!TextUtils.isEmpty(seg)) {
                return abiOf(seg) + (seg.contains("64") ? "（64 位）" : "（32 位）");
            }
        }
        String dev = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "";
        return TextUtils.isEmpty(dev)
                ? "无 native 库（纯 Java）"
                : "无 native 库（纯 Java，设备主 ABI " + dev + "）";
    }

    /** 系统只给 arm/arm64/x86/x86_64 这种短目录名，翻译回 ABI 全名。 */
    private static String abiOf(String seg) {
        switch (seg) {
            case "arm":
                return "armeabi-v7a";
            case "arm64":
                return "arm64-v8a";
            case "x86":
                return "x86";
            case "x86_64":
                return "x86_64";
            case "mips":
                return "mips";
            case "mips64":
                return "mips64";
            default:
                return seg;
        }
    }

    private static boolean isDebug(ApplicationInfo ai) {
        return (ai.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    private static boolean isExternal(ApplicationInfo ai) {
        return (ai.flags & ApplicationInfo.FLAG_EXTERNAL_STORAGE) != 0;
    }

    private static long versionCode(PackageInfo pi) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return pi.getLongVersionCode();
        }
        return pi.versionCode;
    }

    // ---------------- APK 解析：Lib / Kotlin / 加固 ----------------

    /** 扫一遍 APK 目录：native ABI、Kotlin 模块数、加固特征库。读不到就留空，不报错。 */
    private void scanApk(String apkPath) {
        if (TextUtils.isEmpty(apkPath)) {
            return;
        }
        ZipFile zip = null;
        try {
            zip = new ZipFile(new File(apkPath));
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.startsWith("lib/")) {
                    int end = n.indexOf('/', 4);
                    if (end > 4) {
                        apkAbis.add(n.substring(4, end));
                    }
                } else if (n.startsWith("META-INF/") && n.endsWith(".kotlin_module")) {
                    kotlinModules++;
                }
                if (TextUtils.isEmpty(packerName)) {
                    packerName = detectPacker(n);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (zip != null) {
                try {
                    zip.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 加固特征：只认各家的标志性 so / 目录名，命中即归到对应加固厂商。 */
    private static String detectPacker(String entry) {
        String n = entry.toLowerCase(Locale.US);
        if (n.contains("libjiagu") && n.contains("_art")) {
            return "360 加固";
        }
        if (n.contains("libjiagu")) {
            return "梆梆加固";
        }
        if (n.contains("libshella") || n.contains("libshellx") || n.contains("stubshell")) {
            return "腾讯乐固";
        }
        if (n.contains("libexec.so") && n.contains("ijiami")) {
            return "爱加密";
        }
        if (n.contains("libexecmain")) {
            return "爱加密";
        }
        if (n.contains("libbaiduprotect")) {
            return "百度加固";
        }
        if (n.contains("libchaosvmp")) {
            return "娜迦加固";
        }
        if (n.contains("libnesec")) {
            return "网易易盾";
        }
        if (n.contains("libmobisec")) {
            return "阿里聚安全";
        }
        if (n.contains("libapkprotect")) {
            return "APKProtect";
        }
        return "";
    }

    // ---------------- 小工具 ----------------

    /** 一行「字段：值」，长值自动折行并可长按复制。 */
    private LinearLayout row(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        // 左侧补 6dp，与蓝色分组标题（Ui.sectionTitle 的 leftMargin=6dp）对齐
        r.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));
        TextView l = Ui.text(this, label, 12, Ui.TEXT_SECONDARY, false);
        r.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 104),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, TextUtils.isEmpty(value) ? "—" : value,
                12, Ui.TEXT_PRIMARY, false);
        // 短值右对齐（读起来像「字段：值」），长值（路径、组件名）折行后左对齐，
        // 否则每行都从右边断开，左边参差不齐很难读
        v.setGravity(value != null && value.length() > 22 ? Gravity.START : Gravity.END);
        // 路径行与「目录关联」同一套交互：点击用文件管理器打开、长按复制完整路径；
        // 不设 selectable，否则长按会先进入文本选中、弹不出复制。
        if (value != null && value.startsWith("/")) {
            final String path = value;
            v.setOnClickListener(view -> DirOpen.open(this, path));
            v.setOnLongClickListener(view -> {
                DirOpen.copy(this, "已复制路径", path);
                return true;
            });
        } else {
            v.setTextIsSelectable(true);
        }
        v.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vl.leftMargin = Ui.dp(this, 10);
        r.addView(v, vl);
        return r;
    }

    private static String safe(String s) {
        return TextUtils.isEmpty(s) ? "—" : s;
    }

    private static String time(long ms) {
        if (ms <= 0) {
            return "—";
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(new Date(ms));
    }

    /** 与爱玩机一致：0天7小时4分。 */
    private static String gap(long ms) {
        if (ms < 0) {
            ms = -ms;
        }
        long sec = ms / 1000;
        long days = sec / 86400;
        long hours = (sec % 86400) / 3600;
        long mins = (sec % 3600) / 60;
        return days + "天" + hours + "小时" + mins + "分";
    }

    /** API 级别 → 28（安卓 9.0 Pie）。 */
    private static String apiText(int api) {
        String[] names = {"", "1.0", "1.1", "1.5 Cupcake", "1.6 Donut", "2.0 Eclair",
                "2.0.1 Eclair", "2.1 Eclair", "2.2 Froyo", "2.3 Gingerbread",
                "2.3.3 Gingerbread", "3.0 Honeycomb", "3.1 Honeycomb", "3.2 Honeycomb",
                "4.0 IceCreamSandwich", "4.0.3 IceCreamSandwich", "4.1 JellyBean",
                "4.2 JellyBean", "4.3 JellyBean", "4.4 KitKat", "4.4W KitKat",
                "5.0 Lollipop", "5.1 Lollipop", "6.0 Marshmallow", "7.0 Nougat",
                "7.1 Nougat", "8.0 Oreo", "8.1 Oreo", "9.0 Pie", "10.0 Q", "11.0 R",
                "12.0 S", "12.1 S_V2", "13.0 Tiramisu", "14.0 UpsideDownCake",
                "15.0 VanillaIceCream", "16.0 Baklava"};
        if (api <= 0) {
            return "—";
        }
        String name = api < names.length ? names[api] : "";
        return api + "（安卓 " + (TextUtils.isEmpty(name) ? "未知" : name) + "）";
    }
}
