package com.jin.freeze.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 外部入口：文件管理器 / 聊天应用里「用其他应用打开」或「分享」一个安装包给凚。
 * 只做一次性的转发——把外部 content:// 落到 cache/incoming，再交给系统安装器，
 * 不常驻、不起服务、不留中间界面（确认步骤由系统安装器本身承担）。
 * 清单口径与搞机助手 OpenApkActivity 一致：VIEW 收 content/file 两种 scheme，
 * SEND 收同四个 MIME，因为微信/QQ 分享 apk 时常报 octet-stream 或 zip。
 */
public class OpenApkActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        List<Uri> uris = incoming(getIntent());
        if (uris.isEmpty()) {
            toast("没有收到可安装的文件");
            finish();
            return;
        }
        new Thread(() -> deliver(uris.get(0)), "jin-open-apk").start();
    }

    /** 复制 → 校验是不是安装包 → 交给系统安装器；任何一步失败都只提示并退出。 */
    private void deliver(Uri uri) {
        File apk = new File(new File(getCacheDir(), "incoming"),
                "open_" + System.nanoTime() + ".apk");
        try {
            File dir = apk.getParentFile();
            if (dir != null && !dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("无法创建缓存目录");
            }
            copy(uri, apk);
            PackageInfo info = getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (info != null) {
                runOnUiThread(() -> openPage(apk, uri.toString(), null, 0));
                return;
            }
            // 单个 apk 解不出来：可能是 .apks（App Bundle 拆分包），也可能是改了后缀的 .apk.1
            SplitBundle bundle = unpack(apk);
            long size = apk.length();
            if (bundle == null) {
                String why = rejectReason(apk);
                apk.delete();
                ui(() -> toast(why));
                return;
            }
            // 拆分包已解到自己的目录，原始 .apks 不再需要
            apk.delete();
            runOnUiThread(() -> openPage(bundle.base, uri.toString(), bundle.paths, size));
        } catch (Exception e) {
            apk.delete();
            ui(() -> toast("读取文件失败：" + e.getMessage()));
        }
    }

    /** 解包结果：base 是主包（信息页读它），paths 是全部待装包（含 base）。 */
    private static final class SplitBundle {
        final File base;
        final String[] paths;

        SplitBundle(File base, String[] paths) {
            this.base = base;
            this.paths = paths;
        }
    }

    /**
     * .apks 解包：把 zip 里所有 *.apk 落到 cache/incoming/bundle_x/，再按
     * 「applicationInfo.splitNames 为空」认主包。zip 里没有 apk 条目就返回 null。
     */
    private SplitBundle unpack(File apks) {
        java.util.List<File> out = new java.util.ArrayList<>();
        File dir = new File(new File(getCacheDir(), "incoming"), "bundle_" + System.nanoTime());
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(apks)) {
            java.util.List<String> names = new java.util.ArrayList<>();
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String n = e.getName().replace('\\', '/');
                if (!e.isDirectory() && n.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                    names.add(n);
                }
            }
            if (names.isEmpty()) {
                return null;
            }
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                // 不同子目录可能有同名包，统一按序号重命名，避免互相覆盖
                File f = new File(dir, i + "_" + new File(n).getName());
                try (InputStream in = z.getInputStream(z.getEntry(n));
                     OutputStream os = new FileOutputStream(f)) {
                    byte[] buf = new byte[64 * 1024];
                    int len;
                    while ((len = in.read(buf)) > 0) {
                        os.write(buf, 0, len);
                    }
                }
                out.add(f);
            }
        } catch (Exception e) {
            return null;
        }
        PackageManager pm = getPackageManager();
        File base = null;
        java.util.List<String> paths = new java.util.ArrayList<>();
        for (File f : out) {
            paths.add(f.getAbsolutePath());
            if (base != null) {
                continue;
            }
            PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (pi == null || pi.applicationInfo == null) {
                continue;
            }
            String[] split = pi.applicationInfo.splitNames;
            if (split == null || split.length == 0) {
                base = f;
            }
        }
        if (base == null) {
            // 少数包所有分片都解不出来，退回名字带 base 的；再不行就用第一个
            for (File f : out) {
                if (f.getName().toLowerCase(java.util.Locale.ROOT).contains("base")) {
                    base = f;
                    break;
                }
            }
            if (base == null) {
                base = out.get(0);
            }
        }
        return new SplitBundle(base, paths.toArray(new String[0]));
    }

    /** 不是安装包时说清是哪一类：坏包 / 普通压缩包。 */
    private static String rejectReason(File file) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(file)) {
            boolean manifest = false;
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String name = en.nextElement().getName();
                if ("AndroidManifest.xml".equals(name)) {
                    manifest = true;
                }
            }
            if (manifest) {
                return "这份安装包已损坏，读不出应用信息";
            }
        } catch (Exception ignored) {
            // 不是 zip 就落到下面这句
        }
        return "这不是安装包";
    }

    /** 进凚自己的信息页：单个 apk 或拆分包（splits 为 null 表示单包）。 */
    private void openPage(File apk, String origin, String[] splits, long size) {
        try {
            String from = null;
            try {
                // API 34 起能问到发起分享的包名，低版本留空
                from = getLaunchedFromPackage();
            } catch (Throwable ignored) {
            }
            Intent i = new Intent(this, ApkInstallActivity.class)
                    .putExtra(ApkInstallActivity.EXTRA_PATH, apk.getAbsolutePath())
                    .putExtra(ApkInstallActivity.EXTRA_ORIGIN, origin)
                    .putExtra(ApkInstallActivity.EXTRA_SOURCE, from);
            if (splits != null && splits.length > 1) {
                i.putExtra(ApkInstallActivity.EXTRA_SPLITS, splits)
                        .putExtra(ApkInstallActivity.EXTRA_BUNDLE_SIZE, size);
            }
            startActivity(i);
        } catch (Exception e) {
            toast("打开安装页失败：" + e.getMessage());
        }
        finish();
    }

    /** ACTION_VIEW 取 data；ACTION_SEND 取 EXTRA_STREAM 与 ClipData，多选时收全部（只处理第一个）。 */
    private static List<Uri> incoming(Intent intent) {
        LinkedHashSet<Uri> set = new LinkedHashSet<>();
        if (intent == null) {
            return new ArrayList<>();
        }
        Uri data = intent.getData();
        if (data != null) {
            set.add(data);
        }
        Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (stream != null) {
            set.add(stream);
        }
        ClipData clip = intent.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) {
                Uri u = clip.getItemAt(i).getUri();
                if (u != null) {
                    set.add(u);
                }
            }
        }
        return new ArrayList<>(set);
    }

    private void copy(Uri uri, File target) throws Exception {
        InputStream in = null;
        try {
            in = getContentResolver().openInputStream(uri);
        } catch (Exception ignored) {
        }
        if (in == null && "file".equals(uri.getScheme()) && uri.getPath() != null) {
            in = new FileInputStream(uri.getPath());
        }
        if (in == null) {
            throw new IllegalStateException("无法打开文件");
        }
        try (InputStream src = in; OutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = src.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
        if (target.length() == 0) {
            throw new IllegalStateException("文件为空");
        }
    }

    private void ui(Runnable r) {
        runOnUiThread(r);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
