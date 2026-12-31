package com.jin.freeze.ui;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import com.jin.freeze.core.PrivShell;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 分享进来的安装包信息页：内容照搞机助手的安装页（更新信息 / 文件信息 / 编译信息三组），
 * 但卡片尺寸沿用凚自己的居中弹窗，不铺满整屏。
 * 底部两个动作：左「Root 安装 / Shizuku 安装」按当前权限通道显示，右「系统安装」交给系统安装器。
 * 模块（zip）不接，只做应用安装。
 */
public class ApkInstallActivity extends JinPanelActivity {

    public static final String EXTRA_PATH = "apk_path";
    /** 分享方包名：路由页问到的发起应用，带过来才不会显示成凚自己。 */
    public static final String EXTRA_SOURCE = "apk_source";
    /** 分享方给的原始 URI（content://...），用来在「文件路径」里原样展示来源。 */
    public static final String EXTRA_ORIGIN = "apk_origin";
    /** 拆分包（.apks）的全部包体路径；单个 apk 分享时没有这项。 */
    public static final String EXTRA_SPLITS = "apk_splits";
    /** 拆分包原始 .apks 文件大小，用来显示「应用大小」。 */
    public static final String EXTRA_BUNDLE_SIZE = "apk_bundle_size";

    private File apk;
    /** 待装的全部包体（含主包）；单个 apk 时为空表。 */
    private final List<File> splits = new ArrayList<>();
    /** 系统安装用的回调接收器，装完/取消后注销。 */
    private android.content.BroadcastReceiver pendingReceiver;
    /** 待装包的包名：权限通道安装成功后用它核对 lastUpdateTime 是否真的变了。 */
    private String pkg = "";
    /** 待装包的 versionCode（拆分包取主包），权限通道安装时用来判断是否需要 -d 降级。 */
    private long archiveVersionCode;
    /** 当前实际通道名：Root / Shizuku，用于按钮与提示文案。 */
    private String installChannelName = "";

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("凚·应用安装器");
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));
        // 只要右上角关闭，不要卡片底部那条「返回」
        View card = panelCardView();
        View back = card instanceof ViewGroup
                ? ((ViewGroup) card).findViewWithTag("panel_back") : null;
        if (back != null) {
            back.setVisibility(View.GONE);
        }

        String path = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_PATH);
        apk = TextUtils.isEmpty(path) ? null : new File(path);
        if (apk == null || !apk.exists()) {
            body.addView(hint("安装包已不存在，请重新分享一次"));
            return;
        }
        // .apks 拆分包：路由页已经把每个分片解到缓存里，这里按主包在前排好
        String[] extraSplits = getIntent() == null ? null
                : getIntent().getStringArrayExtra(EXTRA_SPLITS);
        if (extraSplits != null) {
            for (String s : extraSplits) {
                if (TextUtils.isEmpty(s)) {
                    continue;
                }
                File f = new File(s);
                if (f.exists() && !f.getAbsolutePath().equals(apk.getAbsolutePath())) {
                    splits.add(f);
                }
            }
        }
        if (!splits.isEmpty()) {
            splits.add(0, apk);
        }

        PackageManager pm = getPackageManager();
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                PackageManager.GET_ACTIVITIES | PackageManager.GET_META_DATA);
        if (archive == null || archive.applicationInfo == null) {
            body.addView(hint("这不是有效的安装包"));
            return;
        }
        // 未安装的包要读图标/名称，必须先把 sourceDir 指到文件本身
        ApplicationInfo ai = archive.applicationInfo;
        ai.sourceDir = apk.getAbsolutePath();
        ai.publicSourceDir = apk.getAbsolutePath();
        pkg = ai.packageName == null ? "" : ai.packageName;
        archiveVersionCode = PackageInfoCompat.getLongVersionCode(archive);
        String label = String.valueOf(ai.loadLabel(pm));
        Drawable icon = null;
        try {
            icon = ai.loadIcon(pm);
        } catch (Throwable ignored) {
        }
        addDetailHeader(body, pkg, label, icon);

        PackageInfo installed = null;
        try {
            installed = pm.getPackageInfo(pkg, 0);
        } catch (PackageManager.NameNotFoundException ignored) {
        }

        // ===== 更新信息 =====
        body.addView(Ui.sectionTitle(this, "更新信息"));
        body.addView(row("版本代号", arrow(installed, archive, true)));
        body.addView(row("版本名称", arrow(installed, archive, false)));
        List<String> abis = abis(allFiles());
        body.addView(row("支持的 Lib", abis.isEmpty() ? "—" : TextUtils.join(", ", abis), true));
        body.addView(row("应用位数", bitness(abis)));

        // ===== 文件信息 =====
        body.addView(Ui.sectionTitle(this, "文件信息"));
        String source = sourceLabel();
        if (!TextUtils.isEmpty(source)) {
            body.addView(row("来源", source));
        }
        body.addView(row("文件路径", pathText(), true));
        if (!splits.isEmpty()) {
            body.addView(row("拆分包", splits.size() + " 个"));
        }
        body.addView(row("应用大小", Formatter.formatShortFileSize(this, totalSize())));

        // LSPosed 插件 apk：新 API 读 META-INF/xposed/module.prop；
        // 老 API（NoActive 这类）只有清单里的 xposedmodule / xposedscope / xposeddescription，
        // 而且后两个往往是资源引用，要挂上这份 apk 的资源才能解出文字
        java.util.Map<String, String> mod = readProp(apk, "META-INF/xposed/module.prop");
        List<String> scope = readLines(apk, "META-INF/xposed/scope.list");
        ArchiveRes archiveRes = null;
        Object scopeMeta = raw(ai, "xposedscope");
        if (scopeMeta instanceof Integer) {
            archiveRes = ArchiveRes.of(getPackageManager(), ai);
            if (archiveRes != null) {
                scope.addAll(archiveRes.array((Integer) scopeMeta));
            }
        }
        if (!mod.isEmpty() || !scope.isEmpty() || isXposedApk(ai)) {
            xposedSections(body, mod, ai, scope, archiveRes);
        }

        // ===== 编译信息 =====
        body.addView(Ui.sectionTitle(this, "编译信息"));
        body.addView(row("SDK 编译版本", apiText(ai.compileSdkVersion)));
        body.addView(row("SDK 运行版本", apiText(ai.targetSdkVersion)));
        body.addView(row("SDK 最小兼容版本", apiText(ai.minSdkVersion)));

        // 两个动作贴在卡片底边（内容区滚动，按钮不跟着滚）
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        int side = Ui.dp(this, 14);
        actions.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 14));
        View cardView = panelCardView();
        if (cardView instanceof LinearLayout) {
            ((LinearLayout) cardView).addView(actions, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            body.addView(actions, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        // 只有真的拿到 Root / Shizuku 通道才给权限通道安装；按钮按当前实际通道显示；Dhizuku 和未授权时整颗隐藏
        PrivShell.Mode mode = PrivShell.mode();
        if (mode != PrivShell.Mode.NONE) {
            installChannelName = mode == PrivShell.Mode.ROOT ? "Root" : "Shizuku";
            TextView silent = ghostButton(installChannelName + " 安装");
            silent.setOnClickListener(v -> silentInstall());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            slp.rightMargin = Ui.dp(this, 8);
            actions.addView(silent, slp);
        }

        TextView system = primaryButton("系统安装");
        system.setOnClickListener(v -> systemInstall());
        actions.addView(system, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    /** 27→27 这种写法：没有已安装版本时左边给「—」。 */
    private static String arrow(PackageInfo installed, PackageInfo archive, boolean code) {
        String from = "—";
        if (installed != null) {
            from = code ? String.valueOf(PackageInfoCompat.getLongVersionCode(installed))
                    : (TextUtils.isEmpty(installed.versionName) ? "—" : installed.versionName);
        }
        String to = code ? String.valueOf(PackageInfoCompat.getLongVersionCode(archive))
                : (TextUtils.isEmpty(archive.versionName) ? "—" : archive.versionName);
        return from + "→" + to;
    }

    /** 待装的全部包体：单个 apk 就它自己，拆分包是主包 + 分片。 */
    private List<File> allFiles() {
        return splits.isEmpty() ? java.util.Collections.singletonList(apk) : splits;
    }

    /** 应用大小：拆分包用原始 .apks 的体积，单包用文件本身。 */
    private long totalSize() {
        long bundled = getIntent() == null ? 0
                : getIntent().getLongExtra(EXTRA_BUNDLE_SIZE, 0);
        if (bundled > 0) {
            return bundled;
        }
        long sum = 0;
        for (File f : allFiles()) {
            sum += f.length();
        }
        return sum;
    }

    /** 包内 lib/<abi>/ 目录，按常见顺序去重列出。 */
    private static List<String> abis(List<File> apks) {
        Set<String> found = new LinkedHashSet<>();
        for (File apk : apks) {
            try (ZipFile z = new ZipFile(apk)) {
                java.util.Enumeration<? extends ZipEntry> en = z.entries();
                while (en.hasMoreElements()) {
                    String name = en.nextElement().getName();
                    if (!name.startsWith("lib/")) {
                        continue;
                    }
                    int slash = name.indexOf('/', 4);
                    if (slash > 4) {
                        found.add(name.substring(4, slash));
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        // 与搞机助手一致：按 ABI 名升序（arm64-v8a, armeabi-v7a, x86, x86_64）
        List<String> order = new ArrayList<>(found);
        java.util.Collections.sort(order);
        return order;
    }

    /** 由 ABI 反推位数：64/32 都有就都写，没有原生库的纯 Java 包按「未声明」处理。 */
    private static String bitness(List<String> abis) {
        boolean b64 = false;
        boolean b32 = false;
        for (String abi : abis) {
            if ("arm64-v8a".equals(abi) || "x86_64".equals(abi)) {
                b64 = true;
            } else if (abi.startsWith("armeabi") || "x86".equals(abi)) {
                b32 = true;
            }
        }
        if (b64 && b32) {
            return "32 位 / 64 位";
        }
        if (b64) {
            return "64 位";
        }
        if (b32) {
            return "32 位";
        }
        return "未声明（纯 Java）";
    }

    /** 分享方是谁：路由页带过来的包名；认不出来就返回 null，整行不显示。 */
    private String sourceLabel() {
        String from = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_SOURCE);
        if (TextUtils.isEmpty(from)) {
            return null;
        }
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(from, 0)) + "（" + from + "）";
        } catch (Throwable e) {
            return from;
        }
    }

    /** 文件路径：原样显示分享方给的 URI（content://… 会折成多行），拿不到才退回缓存路径。 */
    private String pathText() {
        String origin = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_ORIGIN);
        return TextUtils.isEmpty(origin) ? apk.getAbsolutePath() : origin;
    }

    /** API 级别 → 35（安卓 15）。 */
    private static String apiText(int api) {
        if (api <= 0) {
            return "—";
        }
        String[] names = {"", "1.0", "1.1", "1.5", "1.6", "2.0", "2.0.1", "2.1", "2.2", "2.3",
                "2.3.3", "3.0", "3.1", "3.2", "4.0", "4.0.3", "4.1", "4.2", "4.3", "4.4",
                "4.4W", "5.0", "5.1", "6.0", "7.0", "7.1", "8.0", "8.1", "9", "10",
                "11", "12", "12L", "13", "14", "15", "16"};
        String ver = api < names.length ? names[api] : "";
        return ver.isEmpty() ? String.valueOf(api) : api + "（安卓 " + ver + "）";
    }

    /** 权限通道安装：走 Root / Shizuku 通道执行 pm install；拆分包走 pm install-multiple。 */
    private void silentInstall() {
        List<File> files = allFiles();
        File stageDir = new File(new File(getExternalCacheDir(), "install"),
                "jin_" + System.nanoTime());
        String tmpDir = "/data/local/tmp/jin_" + System.nanoTime();
        List<File> staged = new ArrayList<>();
        List<String> remote = new ArrayList<>();
        try {
            if (!stageDir.exists() && !stageDir.mkdirs()) {
                throw new IllegalStateException("无法创建缓存目录");
            }
            for (int i = 0; i < files.size(); i++) {
                File dst = new File(stageDir, (i == 0 ? "base" : "split" + i) + ".apk");
                copy(files.get(i), dst);
                staged.add(dst);
                remote.add(tmpDir + "/" + dst.getName());
            }
        } catch (Exception e) {
            JinToast.show(this, "准备安装文件失败：" + e.getMessage());
            return;
        }
        // pm 读不了 /sdcard，先整目录落到 /data/local/tmp 再装，装完删干净
        StringBuilder cmd = new StringBuilder("mkdir -p " + quote(tmpDir) + " && ");
        for (int i = 0; i < staged.size(); i++) {
            cmd.append("cp ").append(quote(staged.get(i).getAbsolutePath()))
                    .append(' ').append(quote(remote.get(i))).append(" && ");
        }
        // 只有已安装版本高于待装包时才需要 -d（允许 versionCode 降级）；升级/同版本保持原命令
        boolean downgrade = installedVersionCode() > archiveVersionCode && archiveVersionCode > 0;
        // Android 14 起 install 直接收多个包（install-multiple 已被合并掉），更老的系统仍要 install-multiple
        boolean legacySplits = files.size() > 1
                && android.os.Build.VERSION.SDK_INT < 34;
        String flags = downgrade ? " -r -t -d" : " -r -t";
        cmd.append(legacySplits ? "pm install-multiple" + flags : "pm install" + flags);
        for (String p : remote) {
            cmd.append(' ').append(quote(p));
        }
        cmd.append("; r=$?; rm -rf ").append(quote(tmpDir)).append("; exit $r");
        String shell = cmd.toString();
        String ch = TextUtils.isEmpty(installChannelName) ? "权限通道" : installChannelName;
        JinToast.show(this, "正在 " + ch + (downgrade ? " 降级安装…" : " 安装…"));
        long before = updateTime(pkg);
        String pkgName = pkg;
        new Thread(() -> {
            PrivShell.Result r = PrivShell.exec(shell, 180);
            String out = r.out == null ? "" : r.out.trim();
            // 有的 ROM 把 pm 的输出本地化成「成功」，不认 Success 时再用安装时间兜底
            boolean ok = out.contains("Success") || out.contains("成功")
                    || updateTime(pkgName) > before;
            runOnUiThread(() -> {
                if (ok) {
                    JinToast.show(this, "安装完成");
                    // 立刻 finish 会把提示一起带走，留一会儿再关
                    runOnUiThread(() -> getWindow().getDecorView().postDelayed(
                            this::finish, 1200));
                } else {
                    JinToast.show(this, installFailureMessage(ch, out, downgrade));
                }
            });
        }, "jin-silent-install").start();
    }

    /** 权限通道安装失败时的用户提示：优先识别系统错误码，再按降级场景兜底，不直接展示原始输出。 */
    private static String installFailureMessage(String channel, String out, boolean downgrade) {
        if (!TextUtils.isEmpty(out)) {
            if (out.contains("INSTALL_FAILED_VERSION_DOWNGRADE")) {
                return "当前安卓版本不支持降级安装";
            }
            if (out.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")) {
                return "安装失败：签名不一致，请先卸载旧版本";
            }
        }
        if (downgrade && android.os.Build.VERSION.SDK_INT >= 34) {
            return "当前安卓版本不支持降级安装";
        }
        return channel + " 安装失败，请检查权限或安装包";
    }

    /** 插件包（Xposed zip）：文件信息 + 插件信息 + 插件作用域，只读，不给安装动作。 */
    /** 老 API 插件：清单里带 xposedmodule / xposedminversion / xposeddescription 任一即为插件。 */
    private static boolean isXposedApk(ApplicationInfo ai) {
        return meta(ai, "xposedmodule") != null || meta(ai, "xposedminversion") != null
                || !TextUtils.isEmpty(meta(ai, "xposeddescription"));
    }

    /** 读清单 meta-data 的字符串值，没有返回 null。 */
    private static String meta(ApplicationInfo ai, String key) {
        Object v = raw(ai, key);
        return v == null ? null : String.valueOf(v);
    }

    private static Object raw(ApplicationInfo ai, String key) {
        if (ai == null || ai.metaData == null) {
            return null;
        }
        return ai.metaData.get(key);
    }

    /** 未安装的 apk 没有 Resources：临时挂一个 AssetManager，用来解 meta-data 里的 @string / @array。 */
    private static final class ArchiveRes {
        private final android.content.res.Resources res;

        private ArchiveRes(android.content.res.Resources res) {
            this.res = res;
        }

        static ArchiveRes of(PackageManager pm, ApplicationInfo ai) {
            try {
                // sourceDir 已指向这份 apk，系统会为它单独建一套 Resources
                return new ArchiveRes(pm.getResourcesForApplication(ai));
            } catch (Throwable t) {
                return null;
            }
        }

        String string(int id) {
            try {
                return res.getString(id);
            } catch (Throwable t) {
                return null;
            }
        }

        List<String> array(int id) {
            List<String> out = new ArrayList<>();
            try {
                String[] a = res.getStringArray(id);
                if (a != null) {
                    for (String s : a) {
                        if (!TextUtils.isEmpty(s)) {
                            out.add(s.trim());
                        }
                    }
                }
            } catch (Throwable t) {
                // 少数模块把作用域写成单个字符串而不是数组
                String one = string(id);
                if (!TextUtils.isEmpty(one)) {
                    out.add(one.trim());
                }
            }
            return out;
        }
    }

    /** 「插件信息」+「插件作用域」：新老两套元数据合起来展示，缺的字段留「—」。 */
    private void xposedSections(LinearLayout body, java.util.Map<String, String> mod,
                                ApplicationInfo ai, List<String> scope, ArchiveRes archiveRes) {
        body.addView(Ui.sectionTitle(this, "插件信息"));
        String minXp = value(mod, "minApiVersion");
        if (minXp == null) {
            minXp = meta(ai, "xposedminversion");
        }
        body.addView(row("支持 XP 版本以上", minXp));
        body.addView(row("模块 API", value(mod, "targetApiVersion")));
        String desc = value(mod, "description");
        if (desc == null) {
            // 老 API 的描述是 @string 资源引用，得用这份 apk 的资源解出来
            Object v = raw(ai, "xposeddescription");
            if (v instanceof Integer) {
                desc = archiveRes == null ? null : archiveRes.string((Integer) v);
            } else if (v != null) {
                desc = String.valueOf(v);
            }
        }
        if (desc == null) {
            // 个别插件把说明写在清单的 application android:description 里
            try {
                CharSequence d = ai.loadDescription(getPackageManager());
                if (!TextUtils.isEmpty(d)) {
                    desc = d.toString();
                }
            } catch (Throwable ignored) {
            }
        }
        body.addView(row("模块描述", desc, true));
        String hook = value(mod, "hookLoader");
        if (hook == null) {
            // 新 API 的入口类写在 META-INF/xposed/java_init.list（native_init.list 是 so 版）
            List<String> init = new ArrayList<>(readLines(apk, "META-INF/xposed/java_init.list"));
            init.addAll(readLines(apk, "META-INF/xposed/native_init.list"));
            if (init.isEmpty()) {
                // 更老的一代写在 assets/xposed_init
                init.addAll(readLines(apk, "assets/xposed_init"));
            }
            if (!init.isEmpty()) {
                hook = TextUtils.join("\n", init);
            }
        }
        body.addView(row("Hook 加载器", hook, true));
        body.addView(row("模块设置类", value(mod, "settingsClass"), true));

        body.addView(Ui.sectionTitle(this, "插件作用域"));
        if (scope.isEmpty()) {
            body.addView(hint("未声明作用域"));
        } else {
            Set<String> seen = new LinkedHashSet<>();
            for (String raw : scope) {
                // scope.list 里带 ! 的是必选作用域，# 开头是注释，显示时都处理掉
                String p = raw.trim();
                if (p.isEmpty() || p.startsWith("#")) {
                    continue;
                }
                while (p.endsWith("!")) {
                    p = p.substring(0, p.length() - 1).trim();
                }
                if (p.isEmpty() || !seen.add(p)) {
                    continue;
                }
                body.addView(row(appLabelOf(p), p, true));
            }
        }
    }

    /** module.prop 的 key=value 映射。 */
    private static java.util.Map<String, String> readProp(File zip, String entry) {
        java.util.Map<String, String> map = new java.util.LinkedHashMap<>();
        for (String line : readLines(zip, entry)) {
            if (line.trim().startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        return map;
    }

    private static String value(java.util.Map<String, String> map, String key) {
        String v = map.get(key);
        return TextUtils.isEmpty(v) ? null : v;
    }

    /** 读 zip 里某个文本条目的所有行，读不到返回空表。 */
    private static List<String> readLines(File zip, String entry) {
        List<String> out = new ArrayList<>();
        try (ZipFile z = new ZipFile(zip)) {
            // 少数重打包工具会把分隔符写成反斜杠，按规范化后的名字找
            ZipEntry e = null;
            java.util.Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry cur = en.nextElement();
                if (cur.getName().replace('\\', '/').equals(entry)) {
                    e = cur;
                    break;
                }
            }
            if (e == null) {
                return out;
            }
            try (java.io.InputStream in = z.getInputStream(e);
                 java.io.BufferedReader r = new java.io.BufferedReader(
                         new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    // 有些模块作者用带 BOM 的编辑器保存，首行键名会带出 \uFEFF
                    line = line.replace("\uFEFF", "");
                    if (!line.trim().isEmpty()) {
                        out.add(line);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** 作用域包名 → 已安装应用的名称，没装就只显示包名。 */
    private String appLabelOf(String packageName) {
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)));
        } catch (Throwable e) {
            return packageName;
        }
    }

    /** 已安装包的 versionCode，没装过返回 -1。 */
    private long installedVersionCode() {
        try {
            return PackageInfoCompat.getLongVersionCode(
                    getPackageManager().getPackageInfo(pkg, 0));
        } catch (Throwable e) {
            return -1;
        }
    }

    /** 已安装包的 lastUpdateTime，没装过返回 0。 */
    private long updateTime(String packageName) {
        try {
            return getPackageManager().getPackageInfo(packageName, 0).lastUpdateTime;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** 系统安装：FileProvider 换成 content:// 后交给系统安装器（本身就是确认步骤）。 */
    private void systemInstall() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                    && !getPackageManager().canRequestPackageInstalls()) {
                JinToast.show(this, "先去允许凚安装应用，再回来点系统安装");
                startActivity(new Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            // 拆分包没法用 ACTION_VIEW 一次拉起，改走系统 PackageInstaller 会话（确认界面仍是系统的）
            if (splits.size() > 1) {
                sessionInstall();
                return;
            }
            Uri out = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(out, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
            finish();
        } catch (Exception e) {
            JinToast.show(this, "打开安装界面失败：" + e.getMessage());
        }
    }

    /** 拆分包的系统安装：把每个分片写进同一个 PackageInstaller 会话，再交给系统确认。 */
    private void sessionInstall() {
        final String action = getPackageName() + ".INSTALL_COMMIT";
        JinToast.show(this, "正在准备安装…");
        pendingReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                dropReceiver();
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                        PackageInstaller.STATUS_FAILURE);
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                if (status == PackageInstaller.STATUS_SUCCESS) {
                    JinToast.show(ApkInstallActivity.this, "安装完成");
                    getWindow().getDecorView().postDelayed(ApkInstallActivity.this::finish, 1200);
                } else if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    // 系统要用户点确认时，会把确认界面塞在 EXTRA_INTENT 里
                    Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) {
                        startActivity(confirm);
                    }
                } else if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                    JinToast.show(ApkInstallActivity.this, "安装失败："
                            + (TextUtils.isEmpty(msg) ? status : msg));
                }
            }
        };
        ContextCompat.registerReceiver(this, pendingReceiver,
                new IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED);
        final List<File> files = allFiles();
        new Thread(() -> {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                        PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                id = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(id)) {
                    for (int i = 0; i < files.size(); i++) {
                        File f = files.get(i);
                        try (java.io.OutputStream out = session.openWrite("s" + i + ".apk", 0,
                                f.length());
                             java.io.InputStream in = new java.io.FileInputStream(f)) {
                            byte[] buf = new byte[64 * 1024];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                out.write(buf, 0, n);
                            }
                        }
                    }
                    Intent cb = new Intent(action).setPackage(getPackageName());
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        flags |= PendingIntent.FLAG_MUTABLE;
                    }
                    session.commit(PendingIntent.getBroadcast(this, id, cb, flags)
                            .getIntentSender());
                }
            } catch (Exception e) {
                if (id >= 0) {
                    try {
                        installer.abandonSession(id);
                    } catch (Throwable ignored) {
                    }
                }
                runOnUiThread(() -> {
                    dropReceiver();
                    JinToast.show(this, "打开安装界面失败：" + e.getMessage());
                });
            }
        }, "jin-session-install").start();
    }

    /** 注销安装结果接收器；重复调用无副作用。 */
    private void dropReceiver() {
        if (pendingReceiver == null) {
            return;
        }
        try {
            unregisterReceiver(pendingReceiver);
        } catch (Throwable ignored) {
        }
        pendingReceiver = null;
    }

    @Override
    protected void onDestroy() {
        dropReceiver();
        super.onDestroy();
    }

    private void copy(File from, File to) throws Exception {
        try (java.io.InputStream in = new java.io.FileInputStream(from);
             java.io.OutputStream out = new java.io.FileOutputStream(to)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }

    private static String quote(String path) {
        return "'" + path.replace("'", "'\\''") + "'";
    }

    /** 失败提示只取最后一行，pm 的完整输出太长。 */
    private static String tail(String out) {
        if (TextUtils.isEmpty(out)) {
            return "系统没有返回原因";
        }
        String[] lines = out.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String s = lines[i].trim();
            if (!s.isEmpty()) {
                return s;
            }
        }
        return out;
    }

    private TextView hint(String s) {
        TextView t = Ui.text(this, s, 12, Ui.TEXT_SECONDARY, false);
        t.setLineSpacing(Ui.dp(this, 2), 1f);
        return t;
    }

    private LinearLayout row(String label, String value) {
        return row(label, value, false);
    }

    /** 一行字段；wrap=true 用于路径这种必须完整显示的长文本，其余单行右对齐省略。 */
    private LinearLayout row(String label, String value, boolean wrap) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));
        TextView l = Ui.text(this, label, 12, Ui.TEXT_SECONDARY, false);
        l.setSingleLine(true);
        // 分组列收到 96dp（最长的是「支持 XP 版本以上」与「SDK 最小兼容版本」），
        // 剩下的宽度全给值区，Lib / 路径这类长文本才不会被早早折行
        r.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 96),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, TextUtils.isEmpty(value) ? "—" : value,
                12, Ui.TEXT_PRIMARY, false);
        v.setGravity(Gravity.END);
        v.setTextIsSelectable(true);
        if (wrap) {
            v.setLineSpacing(Ui.dp(this, 2), 1f);
        } else {
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
        }
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vl.leftMargin = Ui.dp(this, 8);
        r.addView(v, vl);
        return r;
    }

    /** 次级动作：浅灰胶囊 + 深色字（用户指定 #EAEDF5 / #1D1D1D）。 */
    private TextView ghostButton(String label) {
        TextView t = Ui.text(this, label, 13, 0xFF1D1D1D, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(this, 10));
        g.setColor(0xFFEAEDF5);
        t.setBackground(g);
        return t;
    }

    /** 主动作：青蓝胶囊 + 白字（用户指定 #00CAFB）。 */
    private TextView primaryButton(String label) {
        TextView t = Ui.text(this, label, 13, 0xFFFFFFFF, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(this, 10));
        g.setColor(0xFF00CAFB);
        t.setBackground(g);
        return t;
    }
}