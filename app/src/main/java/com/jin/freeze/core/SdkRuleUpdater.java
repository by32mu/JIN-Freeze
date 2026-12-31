package com.jin.freeze.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.zip.GZIPInputStream;

/**
 * 规则同步：用户点「下载全部应用规则」时主动拉取 SDK 规则、组件建议和完整组件描述库。
 *
 * <p>只在用户点击时联网，不常驻、不轮询。规则包、组件建议与描述库三路并行下载；规则包和组件建议用 gzip 传输，
 * 文件下载以 jsDelivr 为主、GitHub raw 为备用；清单走 GitHub raw（带时间戳避开缓存），失败改用
 * GitHub Contents API 取最新清单。下载后校验大小和 SHA-256，全部通过才替换本地文件；失败保留原有数据。
 * 组件建议覆盖活动 / 服务 / 广播接收器 / 内容提供者 / SDK 子项，描述库覆盖五类组件完整描述。
 */
public final class SdkRuleUpdater {

    public static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/by32mu/JIN-Freeze/main/sdk/sdk_manifest.json";
    private static final String MANIFEST_API_URL =
            "https://api.github.com/repos/by32mu/JIN-Freeze/contents/sdk/sdk_manifest.json?ref=main";
    private static final String PREFS = "jin_sdk_rules_sync";
    private static final int MAX_MANIFEST_BYTES = 256 * 1024;
    private static final int MAX_RULES_BYTES = 16 * 1024 * 1024;
    private static final int MAX_RULES_GZ_BYTES = 8 * 1024 * 1024;
    private static final int MAX_ADVICE_GZ_BYTES = 4 * 1024 * 1024;
    private static final int MAX_ADVICE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_DESC_GZ_BYTES = 12 * 1024 * 1024;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 25000;

    public interface ProgressListener {
        void onProgress(int percent, String label);
    }

    public static final class Result {
        public final boolean ok;
        public final boolean upToDate;
        public final String message;
        public final String version;

        Result(boolean ok, boolean upToDate, String message, String version) {
            this.ok = ok;
            this.upToDate = upToDate;
            this.message = message == null ? "" : message;
            this.version = version == null ? "" : version;
        }
    }

    /** 只检查清单、不下载文件的结果；hasUpdate=true 表示云端版本与本地不一致。 */
    public static final class CheckResult {
        public final boolean ok;
        public final boolean hasUpdate;
        public final String version;
        public final String message;

        CheckResult(boolean ok, boolean hasUpdate, String version, String message) {
            this.ok = ok;
            this.hasUpdate = hasUpdate;
            this.version = version == null ? "" : version;
            this.message = message == null ? "" : message;
        }
    }

    private static final class Manifest {
        String version = "";
        int sequence = 0;
        String rulesUrl = "";
        String rulesCdnUrl = "";
        long rulesSize = 0;
        String rulesSha = "";
        boolean rulesGzip = false;
        String descUrl = "";
        String descCdnUrl = "";
        long descSize = 0;
        String descSha = "";
        String adviceUrl = "";
        String adviceCdnUrl = "";
        long adviceSize = 0;
        String adviceSha = "";
    }

    private SdkRuleUpdater() {
    }

    public static Result sync(Context context, ProgressListener listener) {
        if (context == null) {
            return new Result(false, false, "同步失败：上下文为空", "");
        }
        Context app = context.getApplicationContext();
        ExecutorService pool = null;
        try {
            report(listener, 2, "连接规则服务器…");
            byte[] manifestBytes = fetchManifest();
            Manifest m = parseManifest(new String(manifestBytes, "UTF-8"));

            if (isUpToDate(app, m)) {
                report(listener, 100, "规则描述：已是最新");
                return new Result(true, true, "规则描述：已是最新", "");
            }

            SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            File rulesFile = SdkScanEngine.localRulesFile(app);
            File descFile = ComponentDescriptionStore.dbFile(app);
            File adviceFile = ComponentAdviceEngine.localFile(app);

            DownloadProgress progress = new DownloadProgress(m.rulesSize, m.adviceSize, m.descSize, listener);
            report(listener, 5, "并行下载规则、组件建议与描述…");
            pool = Executors.newFixedThreadPool(3, new ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "jin-rules-dl");
                    t.setDaemon(true);
                    return t;
                }
            });
            final Manifest fm = m;
            final DownloadProgress fp = progress;
            Future<byte[]> rulesFuture = pool.submit(() -> fetchVerified(
                    "规则包", fm.rulesUrl, fm.rulesCdnUrl, fm.rulesSize, fm.rulesSha,
                    fm.rulesGzip ? MAX_RULES_GZ_BYTES : MAX_RULES_BYTES, fp, DownloadProgress.KIND_RULES));
            Future<byte[]> adviceFuture = pool.submit(() -> fetchVerified(
                    "组件建议", fm.adviceUrl, fm.adviceCdnUrl, fm.adviceSize, fm.adviceSha,
                    MAX_ADVICE_GZ_BYTES, fp, DownloadProgress.KIND_ADVICE));
            Future<byte[]> descFuture = pool.submit(() -> fetchVerified(
                    "组件描述", fm.descUrl, fm.descCdnUrl, fm.descSize, fm.descSha,
                    MAX_DESC_GZ_BYTES, fp, DownloadProgress.KIND_DESC));

            byte[] rulesPayload;
            byte[] adviceGz;
            byte[] descGz;
            try {
                rulesPayload = rulesFuture.get();
                adviceGz = adviceFuture.get();
                descGz = descFuture.get();
            } catch (ExecutionException e) {
                rulesFuture.cancel(true);
                adviceFuture.cancel(true);
                descFuture.cancel(true);
                Throwable cause = e.getCause();
                if (cause instanceof Exception) {
                    throw (Exception) cause;
                }
                throw new IOException(cause == null ? "下载失败" : String.valueOf(cause.getMessage()));
            } finally {
                pool.shutdownNow();
            }
            progress.complete();

            report(listener, 91, m.rulesGzip ? "解压规则包…" : "校验规则包…");
            byte[] rulesBytes = m.rulesGzip ? gunzipBytes(rulesPayload, MAX_RULES_BYTES) : rulesPayload;
            validateRules(rulesBytes);

            report(listener, 93, "解压组件建议与描述…");
            byte[] adviceBytes = gunzipBytes(adviceGz, MAX_ADVICE_BYTES);
            validateAdvice(adviceBytes);
            File filesDir = app.getFilesDir();
            File rulesTmp = new File(filesDir, "sdk_rules.json.tmp");
            File adviceTmp = new File(filesDir, ComponentAdviceEngine.LOCAL_FILE + ".tmp");
            File descTmp = new File(filesDir, ComponentDescriptionStore.DB_FILE + ".tmp");
            try {
                writeBytes(rulesTmp, rulesBytes);
                writeBytes(adviceTmp, adviceBytes);
                gunzipAndValidate(descGz, descTmp);

                report(listener, 96, "应用新规则…");
                SdkScanEngine.reset();
                ComponentAdviceEngine.reset();
                ComponentDescriptionStore.reset();
                replaceFile(rulesTmp, rulesFile);
                replaceFile(adviceTmp, adviceFile);
                replaceFile(descTmp, descFile);

                sp.edit()
                        .putString("rules_sha", m.rulesSha.toLowerCase(Locale.ROOT))
                        .putString("advice_sha", m.adviceSha.toLowerCase(Locale.ROOT))
                        .putString("desc_sha", m.descSha.toLowerCase(Locale.ROOT))
                        .putString("version", m.version)
                        .putInt("sequence", m.sequence)
                        .apply();
            } finally {
                //noinspection ResultOfMethodCallIgnored
                rulesTmp.delete();
                //noinspection ResultOfMethodCallIgnored
                adviceTmp.delete();
                //noinspection ResultOfMethodCallIgnored
                descTmp.delete();
            }
            report(listener, 100, "同步完成");
            return new Result(true, false, "规则描述：已是最新", m.version);
        } catch (Throwable t) {
            if (pool != null) {
                pool.shutdownNow();
            }
            String msg = friendlyError(t);
            return new Result(false, false, "同步失败：" + msg, "");
        }
    }

    /** 只拉取云端清单并和本地哈希比较，不下载三个大文件；由用户点「检查规则」时在后台线程调用。 */
    public static CheckResult check(Context context) {
        if (context == null) {
            return new CheckResult(false, false, "", "检查失败：上下文为空");
        }
        try {
            byte[] manifestBytes = fetchManifest();
            Manifest m = parseManifest(new String(manifestBytes, "UTF-8"));
            boolean upToDate = isUpToDate(context.getApplicationContext(), m);
            if (upToDate) {
                return new CheckResult(true, false, m.version,
                        "规则描述：已是最新");
            }
            return new CheckResult(true, true, m.version,
                    "发现新规则版本 " + m.version);
        } catch (Throwable t) {
            return new CheckResult(false, false, "", "检查失败：" + friendlyError(t));
        }
    }

    private static boolean isUpToDate(Context app, Manifest m) {
        SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String oldRulesSha = sp.getString("rules_sha", "");
        String oldDescSha = sp.getString("desc_sha", "");
        String oldAdviceSha = sp.getString("advice_sha", "");
        File rulesFile = SdkScanEngine.localRulesFile(app);
        File descFile = ComponentDescriptionStore.dbFile(app);
        File adviceFile = ComponentAdviceEngine.localFile(app);
        return m.rulesSha.equalsIgnoreCase(oldRulesSha)
                && m.descSha.equalsIgnoreCase(oldDescSha)
                && m.adviceSha.equalsIgnoreCase(oldAdviceSha)
                && rulesFile.isFile() && rulesFile.length() > 0
                && descFile.isFile() && descFile.length() > 0
                && adviceFile.isFile() && adviceFile.length() > 0;
    }

    /** 供界面显示当前规则版本；没有同步记录时返回空串。 */
    public static String localVersion(Context context) {
        if (context == null) {
            return "";
        }
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString("version", "");
    }

    private static byte[] fetchManifest() throws Exception {
        Exception last = null;
        try {
            // GitHub Contents API 实测比 raw 快很多，优先使用；不受 raw/CDN 旧清单缓存影响。
            String url = MANIFEST_API_URL + "&t=" + System.currentTimeMillis();
            byte[] body = downloadBytes(url, 0L, MAX_MANIFEST_BYTES, null, DownloadProgress.KIND_RULES);
            JSONObject obj = new JSONObject(new String(body, "UTF-8"));
            String content = obj.optString("content", "");
            if (TextUtils.isEmpty(content)) {
                throw new IOException("规则清单下载失败");
            }
            byte[] data;
            if ("base64".equalsIgnoreCase(obj.optString("encoding", "base64"))) {
                data = android.util.Base64.decode(content, android.util.Base64.DEFAULT);
            } else {
                data = content.getBytes("UTF-8");
            }
            parseManifest(new String(data, "UTF-8"));
            return data;
        } catch (Exception e) {
            last = e;
        }
        try {
            // API 失败再回退 raw，带时间戳避开 CDN / 代理对旧清单的缓存。
            String url = MANIFEST_URL + "?t=" + System.currentTimeMillis();
            byte[] data = downloadBytes(url, 0L, MAX_MANIFEST_BYTES, null, DownloadProgress.KIND_RULES);
            parseManifest(new String(data, "UTF-8"));
            return data;
        } catch (Exception e) {
            last = e;
        }
        if (last != null) {
            throw last;
        }
        throw new IOException("规则清单下载失败");
    }

    private static Manifest parseManifest(String text) throws Exception {
        JSONObject root = new JSONObject(text);
        Manifest m = new Manifest();
        m.version = root.optString("version", "").trim();
        m.sequence = root.optInt("sequence", 0);
        JSONObject rules = root.optJSONObject("rules");
        JSONObject desc = root.optJSONObject("descriptions");
        JSONObject advice = root.optJSONObject("advice");
        if (rules == null || desc == null || advice == null) {
            throw new IOException("规则清单格式不正确");
        }

        String plainUrl = rules.optString("url", "").trim();
        String plainSha = rules.optString("sha256", "").trim();
        long plainSize = rules.optLong("size", 0);
        String gzUrl = rules.optString("gz_url", "").trim();
        String gzCdnUrl = rules.optString("gz_cdn_url", "").trim();
        String gzSha = rules.optString("gz_sha256", "").trim();
        long gzSize = rules.optLong("gz_size", 0);
        if (!TextUtils.isEmpty(gzUrl) && gzSha.length() == 64 && gzSize > 0) {
            m.rulesGzip = true;
            m.rulesUrl = gzUrl;
            m.rulesCdnUrl = gzCdnUrl;
            m.rulesSize = gzSize;
            m.rulesSha = gzSha;
        } else {
            m.rulesGzip = false;
            m.rulesUrl = plainUrl;
            m.rulesCdnUrl = rules.optString("cdn_url", "").trim();
            m.rulesSize = plainSize;
            m.rulesSha = plainSha;
        }

        m.descUrl = desc.optString("url", "").trim();
        m.descCdnUrl = desc.optString("cdn_url", "").trim();
        m.descSize = desc.optLong("size", 0);
        m.descSha = desc.optString("sha256", "").trim();
        m.adviceUrl = advice.optString("url", "").trim();
        m.adviceCdnUrl = advice.optString("cdn_url", "").trim();
        m.adviceSize = advice.optLong("size", 0);
        m.adviceSha = advice.optString("sha256", "").trim();

        if (TextUtils.isEmpty(m.rulesUrl) || TextUtils.isEmpty(m.descUrl) || TextUtils.isEmpty(m.adviceUrl)
                || m.rulesSha.length() != 64 || m.descSha.length() != 64 || m.adviceSha.length() != 64) {
            throw new IOException("规则清单缺少下载信息");
        }
        if (!isHttps(m.rulesUrl) || !isHttps(m.descUrl) || !isHttps(m.adviceUrl)) {
            throw new IOException("规则下载地址不安全");
        }
        if (!TextUtils.isEmpty(m.rulesCdnUrl) && !isHttps(m.rulesCdnUrl)) {
            throw new IOException("规则下载地址不安全");
        }
        if (!TextUtils.isEmpty(m.descCdnUrl) && !isHttps(m.descCdnUrl)) {
            throw new IOException("规则下载地址不安全");
        }
        if (!TextUtils.isEmpty(m.adviceCdnUrl) && !isHttps(m.adviceCdnUrl)) {
            throw new IOException("规则下载地址不安全");
        }
        if (TextUtils.isEmpty(m.version)) {
            m.version = String.valueOf(m.sequence);
        }
        return m;
    }

    private static boolean isHttps(String url) {
        return url != null && url.startsWith("https://");
    }

    private static void validateRules(byte[] bytes) throws Exception {
        JSONObject root = new JSONObject(new String(bytes, "UTF-8"));
        if (root.optJSONArray("sdks") == null || root.optJSONArray("sdks").length() == 0) {
            throw new IOException("规则包为空");
        }
    }

    private static void validateAdvice(byte[] bytes) throws Exception {
        JSONObject root = new JSONObject(new String(bytes, "UTF-8"));
        JSONArray rules = root.optJSONArray("r");
        JSONArray exact = root.optJSONArray("c");
        if ((rules == null || rules.length() == 0) && (exact == null || exact.length() == 0)) {
            throw new IOException("组件建议为空");
        }
    }

    private static byte[] gunzipBytes(byte[] gz, int maxBytes) throws Exception {
        InputStream in = null;
        try {
            in = new GZIPInputStream(new ByteArrayInputStream(gz));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > maxBytes) {
                    throw new IOException("规则包解压过大");
                }
                bo.write(buf, 0, n);
            }
            return bo.toByteArray();
        } finally {
            closeQuietly(in);
        }
    }

    private static void gunzipAndValidate(byte[] gz, File out) throws Exception {
        InputStream in = null;
        OutputStream os = null;
        try {
            in = new GZIPInputStream(new ByteArrayInputStream(gz));
            os = new FileOutputStream(out);
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 64L * 1024 * 1024) {
                    throw new IOException("描述库解压过大");
                }
                os.write(buf, 0, n);
            }
            os.flush();
        } finally {
            closeQuietly(in);
            closeQuietly(os);
        }
        SQLiteDatabase db = null;
        try {
            db = SQLiteDatabase.openDatabase(out.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            android.database.Cursor c = db.rawQuery("SELECT count(*) FROM components", null);
            try {
                if (!c.moveToFirst() || c.getLong(0) < 1000) {
                    throw new IOException("描述库内容不完整");
                }
            } finally {
                c.close();
            }
        } finally {
            if (db != null) {
                try {
                    db.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * 下载并校验单个文件；优先 CDN，失败或校验不过自动换备用线路重新下载。
     */
    private static byte[] fetchVerified(String label, String primaryUrl, String cdnUrl,
                                        long expectedSize, String expectedSha, int maxBytes,
                                        DownloadProgress progress, int kind) throws Exception {
        String[] candidates = buildUrls(cdnUrl, primaryUrl);
        Exception last = null;
        for (int i = 0; i < candidates.length; i++) {
            String url = candidates[i];
            try {
                if (i > 0) {
                    progress.note("切换备用线路，重新下载" + label + "…");
                }
                byte[] data = downloadBytes(url, expectedSize, maxBytes, progress, kind);
                if (expectedSize > 0 && data.length != expectedSize) {
                    throw new IOException(label + "大小不符");
                }
                if (!sha256(data).equalsIgnoreCase(expectedSha)) {
                    throw new IOException(label + "校验失败");
                }
                return data;
            } catch (Exception e) {
                last = e;
            }
        }
        if (last != null) {
            throw last;
        }
        throw new IOException(label + "下载失败");
    }

    private static String[] buildUrls(String preferredUrl, String fallbackUrl) {
        String first = preferredUrl == null ? "" : preferredUrl.trim();
        String second = fallbackUrl == null ? "" : fallbackUrl.trim();
        if (TextUtils.isEmpty(first)) {
            return TextUtils.isEmpty(second) ? new String[0] : new String[]{second};
        }
        if (TextUtils.isEmpty(second) || first.equals(second)) {
            return new String[]{first};
        }
        return new String[]{first, second};
    }

    private static byte[] downloadBytes(String urlText, long expectedSize, int max,
                                        DownloadProgress progress, int kind) throws Exception {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            URL url = new URL(urlText);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent", "JinRulesSync");
            conn.setRequestProperty("Accept", "application/json,*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            in = conn.getInputStream();
            String encoding = conn.getContentEncoding();
            if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip")
                    && !urlText.endsWith(".gz")) {
                in = new GZIPInputStream(in);
            }
            int initial = expectedSize > 0 && expectedSize < max ? (int) expectedSize : 16384;
            ByteArrayOutputStream bo = new ByteArrayOutputStream(Math.max(1024, initial));
            byte[] buf = new byte[32768];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > max) {
                    throw new IOException("文件过大");
                }
                bo.write(buf, 0, n);
                if (progress != null) {
                    progress.setBytes(kind, total);
                }
            }
            return bo.toByteArray();
        } finally {
            closeQuietly(in);
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void writeBytes(File f, byte[] data) throws Exception {
        FileOutputStream os = null;
        try {
            os = new FileOutputStream(f);
            os.write(data);
            os.flush();
        } finally {
            closeQuietly(os);
        }
    }

    private static void replaceFile(File tmp, File target) throws Exception {
        if (tmp.renameTo(target)) {
            return;
        }
        // 某些文件系统不允许 rename 覆盖现有文件：先删旧文件再重命名。
        if (target.exists() && !target.delete()) {
            throw new IOException("无法替换旧文件");
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("写入失败");
        }
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(data);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    private static void report(ProgressListener listener, int percent, String label) {
        if (listener == null) {
            return;
        }
        try {
            listener.onProgress(Math.max(0, Math.min(100, percent)), label == null ? "" : label);
        } catch (Throwable ignored) {
        }
    }

    private static String friendlyError(Throwable t) {
        String s = t == null ? "" : (t.getMessage() == null ? "" : t.getMessage());
        String low = s.toLowerCase(Locale.ROOT);
        if (low.contains("timeout") || low.contains("timed out")) {
            return "连接超时";
        }
        if (low.contains("http ")) {
            return "服务器返回 " + s.substring(low.indexOf("http ") + 5).trim();
        }
        if (low.contains("unable to resolve host") || low.contains("unknownhost")) {
            return "网络不可用";
        }
        if (s.contains("校验") || s.contains("大小") || s.contains("格式")
                || s.contains("为空") || s.contains("损坏") || s.contains("不完整")
                || s.contains("过大") || s.contains("写入") || s.contains("替换")) {
            return s;
        }
        return TextUtils.isEmpty(s) ? "网络异常" : "网络异常";
    }

    private static void closeQuietly(InputStream in) {
        if (in != null) {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void closeQuietly(OutputStream out) {
        if (out != null) {
            try {
                out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 三路并行下载共用的进度：按三份文件的总字节汇总到 5%–90%。 */
    private static final class DownloadProgress {
        static final int KIND_RULES = 0;
        static final int KIND_ADVICE = 1;
        static final int KIND_DESC = 2;
        private final long rulesTotal;
        private final long adviceTotal;
        private final long descTotal;
        private final ProgressListener listener;
        private long rulesDone;
        private long adviceDone;
        private long descDone;
        private int lastPercent = -1;

        DownloadProgress(long rulesTotal, long adviceTotal, long descTotal, ProgressListener listener) {
            this.rulesTotal = Math.max(0L, rulesTotal);
            this.adviceTotal = Math.max(0L, adviceTotal);
            this.descTotal = Math.max(0L, descTotal);
            this.listener = listener;
        }

        synchronized void setBytes(int kind, long bytes) {
            if (kind == KIND_DESC) {
                if (bytes > descDone) {
                    descDone = bytes;
                }
            } else if (kind == KIND_ADVICE) {
                if (bytes > adviceDone) {
                    adviceDone = bytes;
                }
            } else {
                if (bytes > rulesDone) {
                    rulesDone = bytes;
                }
            }
            emit();
        }

        synchronized void emit() {
            long total = rulesTotal + adviceTotal + descTotal;
            int percent = 5;
            if (total > 0) {
                long p = 5 + Math.min(85L, (rulesDone + adviceDone + descDone) * 85L / total);
                percent = (int) Math.max(5, Math.min(90, p));
            } else if (lastPercent >= 0) {
                percent = lastPercent;
            }
            if (percent != lastPercent) {
                lastPercent = percent;
                report(listener, percent, "下载规则与组件数据 " + percent + "%");
            }
        }

        synchronized void note(String label) {
            report(listener, lastPercent < 0 ? 5 : lastPercent, label);
        }

        synchronized void complete() {
            lastPercent = 90;
        }
    }
}