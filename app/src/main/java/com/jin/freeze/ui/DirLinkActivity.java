package com.jin.freeze.ui;

import android.app.AppOpsManager;
import android.app.usage.StorageStats;
import android.app.usage.StorageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Process;
import android.os.storage.StorageManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;

import java.io.File;
import java.util.List;
import java.util.Locale;

/**
 * 目录关联：长按图标 → 应用管理里的「目录关联」。
 *
 * <p>字段与布局照爱玩机工具箱的「目录关联」页：存储占用详情（缓存 / 数据 / 应用 / 总）、
 * 安装目录（arm/lib 执行库 / 安装前 / 安装后）、私有目录（缓存 / 代码缓存 / Sp / Sql / 文件 / 总数据）、
 * 私有目录-设备保护、内存目录（缓存 / 文件 / 总数据）、扩展目录（OBB / 媒体）。
 *
 * <p>路径用 ApplicationInfo 的真实字段拼，不臆造；大小走 shell du 异步取，取不到显示「—」
 * 不影响路径展示。弹窗沿用创建快捷方式那套居中卡片。
 */
public class DirLinkActivity extends JinPanelActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_LABEL = "label";

    private String pkg = "";
    private String appLabel = "";
    private final LinearLayout[] sizeSlots = new LinearLayout[4];
    /** 路径行点击/长按的防抖：连点连按只认第一次，避免重复弹选择器/重复提示。 */
    private long lastTapAt = 0L;
    private static final long TAP_GAP_MS = 800L;

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("目录关联");
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));

        pkg = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_PKG);
        appLabel = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_LABEL);
        if (pkg == null) {
            pkg = "";
        }
        if (TextUtils.isEmpty(appLabel)) {
            appLabel = pkg;
        }

        addAppHeader(body, pkg, appLabel);

        ApplicationInfo ai = appInfo(pkg);
        if (ai == null) {
            TextView err = Ui.text(this, "读取不到该应用的信息", 13, Ui.TEXT_SECONDARY, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 14);
            body.addView(err, lp);
            return;
        }

        String dataDir = safe(ai.dataDir);
        String sourceDir = safe(ai.sourceDir);
        String nativeLib = safe(ai.nativeLibraryDir);
        String deviceProtected = safe(ai.deviceProtectedDataDir);
        if ("—".equals(deviceProtected) && !"—".equals(dataDir)) {
            deviceProtected = "/data/user_de/0/" + pkg;
        }
        String externalBase = "/storage/emulated/0/Android/data/" + pkg;
        String obbDir = "/storage/emulated/0/Android/obb/" + pkg;
        String mediaDir = "/storage/emulated/0/Android/media/" + pkg;
        String installPath = pmPath(pkg);
        if ("—".equals(installPath)) {
            installPath = sourceDir;
        }

        // ===== 存储占用详情 =====
        body.addView(Ui.sectionTitle(this, "存储占用详情"));
        sizeSlots[0] = row(body, "缓存大小", "读取中…");
        sizeSlots[1] = row(body, "数据大小", "读取中…");
        sizeSlots[2] = row(body, "应用大小", "读取中…");
        sizeSlots[3] = row(body, "总大小", "读取中…");

        // ===== 安装目录 =====
        body.addView(Ui.sectionTitle(this, "安装目录"));
        row(body, "arm/lib执行库", nativeLib);
        row(body, "应用（安装前）", installPath);
        row(body, "应用（安装后）", sourceDir);

        // ===== 私有目录 =====
        body.addView(Ui.sectionTitle(this, "私有目录"));
        row(body, "缓存", path(dataDir, "cache"));
        row(body, "代码缓存", path(dataDir, "code_cache"));
        row(body, "Sp数据库", path(dataDir, "shared_prefs"));
        row(body, "Sql数据库", path(dataDir, "databases"));
        row(body, "文件", path(dataDir, "files"));
        row(body, "总数据（含文件、缓存等）", dataDir);

        // ===== 私有目录-设备保护 =====
        body.addView(Ui.sectionTitle(this, "私有目录-设备保护"));
        row(body, "总数据（含文件、缓存等）", deviceProtected);

        // ===== 内存目录 =====
        body.addView(Ui.sectionTitle(this, "内存目录"));
        row(body, "缓存", path(externalBase, "cache"));
        row(body, "文件", path(externalBase, "files"));
        row(body, "总数据（含缓存、文件等）", externalBase);

        // ===== 扩展目录 =====
        body.addView(Ui.sectionTitle(this, "扩展目录"));
        row(body, "OBB数据扩展", obbDir);
        row(body, "文件媒体", mediaDir);

        new SizeTask(pkg, dataDir, sourceDir).execute();
    }

    /** 加一行「字段：值」，返回承载值的 TextView 供异步回填。 */
    private LinearLayout row(LinearLayout parent, String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        // 左侧补 6dp，与蓝色分组标题（Ui.sectionTitle 的 leftMargin=6dp）对齐
        r.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));
        TextView l = Ui.text(this, label, 12, Ui.TEXT_SECONDARY, false);
        r.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 100),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, value, 12, Ui.TEXT_PRIMARY, false);
        v.setTag("value");
        // 路径行：点击用其他应用打开、长按复制；不设 selectable，否则长按需先选中文本
        if (value != null && value.startsWith("/")) {
            final String path = value;
            v.setOnClickListener(view -> {
                if (!acceptTap()) {
                    return;
                }
                openDir(path);
            });
            v.setOnLongClickListener(view -> {
                if (!acceptTap()) {
                    return true;
                }
                copyPath(path);
                return true;
            });
        } else {
            // 大小 / 状态行保持可选中复制
            v.setTextIsSelectable(true);
        }
        v.setLineSpacing(Ui.dp(this, 2), 1f);
        // 路径一律右对齐（用户口径 2026-12-11），与其它二级页的值在同一右侧竖线上
        v.setGravity(Gravity.END);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vl.leftMargin = Ui.dp(this, 8);
        r.addView(v, vl);
        parent.addView(r);
        return r;
    }

    /** 回填某行的值。 */
    private void setRowValue(LinearLayout row, String value) {
        if (row == null) {
            return;
        }
        TextView v = row.findViewWithTag("value");
        if (v != null) {
            v.setText(value);
        }
    }

    private ApplicationInfo appInfo(String p) {
        try {
            return getPackageManager().getApplicationInfo(p, 0);
        } catch (Throwable t) {
            return null;
        }
    }

    private String pmPath(String p) {
        try {
            PrivShell.Result r = PrivShell.exec("pm path " + p, 10);
            if (r != null && r.out != null) {
                for (String line : r.out.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("package:")) {
                        return t.substring("package:".length()).trim();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "—";
    }

    private static String path(String base, String child) {
        return "—".equals(base) ? "—" : base + File.separator + child;
    }

    private static String safe(String s) {
        return TextUtils.isEmpty(s) ? "—" : s;
    }

    /** 后台取四个大小：缓存 / 数据 / 应用 / 总。优先 StorageStatsManager（无需任何特权）。 */
    private class SizeTask extends AsyncTask<Void, Void, String[]> {
        private final String targetPkg;
        private final String dataDir;
        private final String sourceDir;
        private boolean needGrant;

        SizeTask(String pkg, String dataDir, String sourceDir) {
            this.targetPkg = pkg;
            this.dataDir = dataDir;
            this.sourceDir = sourceDir;
        }

        @Override
        protected String[] doInBackground(Void... voids) {
            // 主路径：系统「设置-存储」数据源，纯 Java、无 root/Shizuku
            String[] s = storageStats(targetPkg);
            if (s != null) {
                return s;
            }
            // 没读到：判断是否只是缺「使用情况访问」授权（普通系统权限，非 root/Shizuku）
            needGrant = !usageAccessGranted();
            // 兜底：应用大小用 world-readable 的 base.apk；其余仍尝试 du（有特权时可读）
            String app = fileSize(sourceDir);
            String cache = du(path(dataDir, "cache"));
            String data = du(dataDir);
            String total = sum(cache, data, app);
            return new String[]{cache, data, app, total};
        }

        @Override
        protected void onPostExecute(String[] r) {
            if (isFinishing() || isDestroyed() || r == null) {
                return;
            }
            for (int i = 0; i < sizeSlots.length && i < r.length; i++) {
                setRowValue(sizeSlots[i], r[i]);
            }
            // 缺授权时，缓存/数据两行给出可点击的授权入口（点一下直达系统设置）
            if (needGrant) {
                grantHint(sizeSlots[0]);
                grantHint(sizeSlots[1]);
            }
        }
    }

    /** 把行的值换成可点击的「点此授权查看」，点击打开系统「使用情况访问」设置。 */
    private void grantHint(LinearLayout row) {
        if (row == null) {
            return;
        }
        TextView v = row.findViewWithTag("value");
        if (v == null) {
            return;
        }
        v.setText("点此授权查看");
        v.setTextColor(Ui.resolve(this, Ui.BLUE));
        v.setOnClickListener(view -> {
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Throwable t) {
                try {
                    Intent i = new Intent(android.provider.Settings.ACTION_SETTINGS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 点击目录：弹出系统「打开方式」，只交给真正的文件管理器打开该路径。
     *  具体实现在 {@link DirOpen}，与「应用详情」页共用同一套逻辑。 */
    private void openDir(String path) {
        DirOpen.open(this, path);
    }

    /** 路径行点击/长按防抖：距上次触发不足 TAP_GAP_MS 则忽略，连点连按只响应一次。 */
    private boolean acceptTap() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastTapAt < TAP_GAP_MS) {
            return false;
        }
        lastTapAt = now;
        return true;
    }

    /** 长按目录：复制完整路径到剪贴板（与「应用详情」页同一套逻辑）。 */
    private void copyPath(String path) {
        DirOpen.copy(this, "已复制目录路径", path);
    }

    /** 是否已授予「使用情况访问」（StorageStatsManager 读其他应用的前提）。 */
    private boolean usageAccessGranted() {
        try {
            AppOpsManager aom = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            if (aom == null) {
                return false;
            }
            int mode = aom.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    android.os.Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 用 StorageStatsManager 读取目标应用的 code/data/cache 大小（字节）。
     * 与系统「设置 → 应用 → 存储」同口径，授权「使用情况访问」后普通权限即可读，无需 root/Shizuku。
     * 返回顺序：缓存 / 数据 / 应用 / 总。
     */
    private String[] storageStats(String p) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return null;
        }
        try {
            StorageStatsManager mgr = (StorageStatsManager) getSystemService(Context.STORAGE_STATS_SERVICE);
            StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
            if (mgr == null || sm == null) {
                return null;
            }
            java.util.UUID uuid = sm.getUuidForPath(getFilesDir());
            StorageStats st = mgr.queryStatsForPackage(uuid, p, Process.myUserHandle());
            if (st == null) {
                return null;
            }
            long app = st.getAppBytes();
            long data = st.getDataBytes();
            long cache = st.getCacheBytes();
            return new String[]{humanBytes(cache), humanBytes(data), humanBytes(app),
                    humanBytes(app + data + cache)};
        } catch (Throwable t) {
            return null;
        }
    }

    /** base.apk 是 world-readable，普通权限也能 File.length() 拿到应用大小。 */
    private static String fileSize(String path) {
        if ("—".equals(path)) {
            return "—";
        }
        try {
            java.io.File f = new java.io.File(path);
            return f.exists() ? humanBytes(f.length()) : "—";
        } catch (Throwable t) {
            return "—";
        }
    }

    /** 字节数转人类可读大小（入参 byte）。 */
    private static String humanBytes(long bytes) {
        if (bytes <= 0) {
            return "0 KB";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.0f KB", kb);
        }
        if (kb < 1024 * 1024) {
            return String.format(Locale.US, "%.2f MB", kb / 1024);
        }
        return String.format(Locale.US, "%.2f GB", kb / 1024 / 1024);
    }

    private static String du(String p) {
        if ("—".equals(p)) {
            return "—";
        }
        try {
            PrivShell.Result r = PrivShell.exec("du -sk " + p + " 2>/dev/null", 15);
            if (r != null && r.out != null) {
                String first = r.out.trim().split("\\s+")[0];
                long kb = Long.parseLong(first);
                return human(kb);
            }
        } catch (Throwable ignored) {
        }
        return "—";
    }

    private static String sum(String... parts) {
        long kb = 0;
        boolean any = false;
        for (String p : parts) {
            Long v = parseKb(p);
            if (v != null) {
                kb += v;
                any = true;
            }
        }
        return any ? human(kb) : "—";
    }

    private static Long parseKb(String s) {
        if (s == null || "—".equals(s) || "读取中…".equals(s)) {
            return null;
        }
        try {
            String[] tok = s.trim().split("\\s+");
            double n = Double.parseDouble(tok[0]);
            String unit = tok.length > 1 ? tok[1] : "KB";
            if ("MB".equals(unit)) {
                n *= 1024;
            } else if ("GB".equals(unit)) {
                n *= 1024 * 1024;
            }
            return (long) n;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String human(long kb) {
        if (kb < 1024) {
            return kb + " KB";
        }
        if (kb < 1024 * 1024) {
            return String.format(Locale.US, "%.2f MB", kb / 1024.0);
        }
        return String.format(Locale.US, "%.2f GB", kb / (1024.0 * 1024.0));
    }
}
