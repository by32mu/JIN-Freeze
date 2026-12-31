package com.jin.freeze.core;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.AssetManager;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 组件页 SDK 离线扫描引擎。
 *
 * <p>数据源为同步下载到应用私有目录的 {@code files/sdk_rules.json}（由云端规则包提供）。
 * APK 不再内置基础规则；未下载规则时跳过 SDK 识别，由组件页提示用户先下载全部应用规则。
 * 扫描只读目标应用 APK 中的 {@code classes*.dex} 类名，按规则里的 {@code classes} 子句匹配；
 * 如果 DEX 被混淆或无法读取到类名，则用独占组件归属兜底。不执行 SDK 代码，不联网，不新增权限。
 */
public final class SdkScanEngine {

    private static final String ASSET = "sdk_rules.json";
    /** 同步到应用私有目录的完整规则库文件名。 */
    public static final String LOCAL_RULES_FILE = "sdk_rules.json";
    /** 单个 DEX 读取上限，避免异常 APK 占用过多内存。 */
    private static final int MAX_DEX_BYTES = 64 * 1024 * 1024;
    /** 规则库读取上限，防止损坏/异常文件耗尽内存。 */
    private static final int MAX_RULES_BYTES = 12 * 1024 * 1024;

    private static volatile SdkScanEngine sInstance;

    private static final class Rule {
        final String id;
        final String name;
        final String category;
        final String company;
        final String description;
        /** 原始能力细分标识，如 ad-serving / ad-mediation。 */
        final String[] capabilities;
        /** 每个子句里的类描述符（Lfoo/Bar;）都要同时命中。 */
        final String[][] clauses;
        /** 旧通用规则的组件类名关键词（包含匹配，忽略大小写）。 */
        final String[] keywords;
        /** 独占组件类名，可作为 DEX 混淆时的兜底。 */
        final Set<String> components;
        /** 共享组件类名，只在 SDK 已识别后用于归属，不单独触发识别。 */
        final Set<String> sharedComponents;
        /** 从规则类名/已知组件提炼出的包名空间，用于补齐同包但未收录的清单组件。 */
        final String namespace;

        Rule(String id, String name, String category, String company, String description,
             String[] capabilities, String[][] clauses, String[] keywords,
             Set<String> components, Set<String> sharedComponents, String namespace) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.company = company;
            this.description = description;
            this.capabilities = capabilities;
            this.clauses = clauses;
            this.keywords = keywords;
            this.components = components;
            this.sharedComponents = sharedComponents;
            this.namespace = namespace;
        }
    }

    /** 扫描过程中的临时命中项，便于统一补齐同包组件。 */
    private static final class Hit {
        final Rule rule;
        final Set<String> owned = new HashSet<>();
        boolean codeHit;
        boolean manifestHit;
        boolean keywordHit;
        boolean fuzzy;

        Hit(Rule rule) {
            this.rule = rule;
        }
    }

    /** 一次扫描的结果；失败时也返回空列表和对应状态，界面不崩溃。 */
    public static final class Result {
        public final List<SdkInfo> sdks;
        public final boolean rulesLoaded;
        public final boolean apkReadable;
        public final boolean partial;

        public Result(List<SdkInfo> sdks, boolean rulesLoaded, boolean apkReadable, boolean partial) {
            this.sdks = sdks == null
                    ? Collections.<SdkInfo>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(sdks));
            this.rulesLoaded = rulesLoaded;
            this.apkReadable = apkReadable;
            this.partial = partial;
        }
    }

    private final Context app;
    private final List<Rule> rules = new ArrayList<>();
    /** 组件完整类名 -> [中文描述, 禁用影响]。来自 Blocker components.jsonl。 */
    private final Map<String, String[]> componentDescriptions = new HashMap<>();
    private final Set<String> targetDescriptors = new HashSet<>();
    /** 被 SDK 目录独占或共享声明的组件，不再参与旧规则关键词归属。 */
    private final Set<String> reservedComponents = new HashSet<>();

    private SdkScanEngine(Context context) throws Exception {
        app = context.getApplicationContext();
        File local = localRulesFile(app);
        JSONObject root = null;
        if (local.isFile() && local.length() > 0) {
            try {
                root = new JSONObject(readUtf8(new FileInputStream(local)));
            } catch (Throwable t) {
                // 本地同步文件损坏时删掉，等待下次重新下载全部规则。
                //noinspection ResultOfMethodCallIgnored
                local.delete();
                root = null;
            }
        }
        if (root == null) {
            // 兼容旧结构：仅在 APK 仍带 assets/sdk_rules.json 时回退读取；新版已不再内置。
            InputStream in = null;
            try {
                in = app.getAssets().open(ASSET);
                root = new JSONObject(readUtf8(in));
            } catch (Throwable ignored) {
                root = null;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        if (root != null) {
            loadRules(root.optJSONArray("sdks"));
            loadComponentDescriptions(root.optJSONObject("componentDescriptions"));
        }
    }

    public static File localRulesFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), LOCAL_RULES_FILE);
    }

    /** 当前是否已经同步下载了本地规则库。 */
    public static boolean hasLocalRules(Context context) {
        File f = localRulesFile(context);
        return f.isFile() && f.length() > 0;
    }

    public static boolean deleteLocalRules(Context context) {
        return localRulesFile(context).delete();
    }

    private static String readUtf8(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_RULES_BYTES) {
                    throw new IllegalStateException("规则文件过大");
                }
                bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void loadRules(JSONArray array) {
        if (array == null) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) {
                continue;
            }
            String id = o.optString("id", "").trim();
            if (id.isEmpty()) {
                continue;
            }
            String name = o.optString("name", "").trim();
            if (name.isEmpty()) {
                name = id;
            }
            String category = o.optString("category", "").trim();
            String company = o.optString("company", "").trim();
            String description = o.optString("description", "").trim();

            List<String[]> clauseList = new ArrayList<>();
            JSONArray classes = o.optJSONArray("classes");
            if (classes != null) {
                for (int j = 0; j < classes.length(); j++) {
                    JSONArray clauseJson = classes.optJSONArray(j);
                    if (clauseJson == null || clauseJson.length() == 0) {
                        continue;
                    }
                    String[] clause = new String[clauseJson.length()];
                    boolean valid = true;
                    for (int k = 0; k < clauseJson.length(); k++) {
                        String descriptor = classNameToDescriptor(clauseJson.optString(k, ""));
                        if (descriptor.isEmpty()) {
                            valid = false;
                            break;
                        }
                        clause[k] = descriptor;
                    }
                    if (valid) {
                        clauseList.add(clause);
                        for (String descriptor : clause) {
                            targetDescriptors.add(descriptor);
                        }
                    }
                }
            }

            Set<String> components = readClassList(o.optJSONArray("components"));
            Set<String> sharedComponents = readClassList(o.optJSONArray("sharedComponents"));
            String[] keywords = readStringArray(o.optJSONArray("keywords"));
            if (clauseList.isEmpty() && components.isEmpty() && keywords.length == 0) {
                continue;
            }
            String[] capabilities = readStringArray(o.optJSONArray("capabilities"));
            reservedComponents.addAll(components);
            reservedComponents.addAll(sharedComponents);
            String namespace = buildNamespace(clauseList, components, sharedComponents);
            rules.add(new Rule(id, name, category, company, description,
                    capabilities, clauseList.toArray(new String[0][]), keywords,
                    components, sharedComponents, namespace));
        }
    }

    private void loadComponentDescriptions(JSONObject obj) {
        if (obj == null) {
            return;
        }
        Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String name = it.next();
            JSONArray pair = obj.optJSONArray(name);
            if (TextUtils.isEmpty(name) || pair == null) {
                continue;
            }
            String desc = pair.optString(0, "").trim();
            String effect = pair.optString(1, "").trim();
            if (!desc.isEmpty() || !effect.isEmpty()) {
                componentDescriptions.put(name.toLowerCase(Locale.ROOT), new String[]{desc, effect});
            }
        }
    }

    /** 计算 SDK 的公共包名空间；太宽（只有 com/org 等）或落入大厂公共前缀时放弃。 */
    private static String buildNamespace(List<String[]> clauses, Set<String> components,
                                         Set<String> sharedComponents) {
        List<String> packages = new ArrayList<>();
        for (String[] clause : clauses) {
            for (String descriptor : clause) {
                String name = descriptor;
                if (name.length() > 2 && name.charAt(0) == 'L'
                        && name.charAt(name.length() - 1) == ';') {
                    name = name.substring(1, name.length() - 1).replace('/', '.');
                }
                addPackage(packages, name);
            }
        }
        for (String c : components) {
            addPackage(packages, c);
        }
        for (String c : sharedComponents) {
            addPackage(packages, c);
        }
        if (packages.isEmpty()) {
            return "";
        }
        String[] first = packages.get(0).split("\\.");
        int commonLen = first.length;
        for (int i = 1; i < packages.size(); i++) {
            String[] segs = packages.get(i).split("\\.");
            int n = Math.min(commonLen, segs.length);
            int k = 0;
            while (k < n && first[k].equals(segs[k])) {
                k++;
            }
            commonLen = k;
        }
        if (commonLen < 2) {
            return "";
        }
        if (commonLen == 2 && isBroadCompanySegment(first[1])) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < commonLen; i++) {
            if (i > 0) {
                sb.append('.');
            }
            sb.append(first[i]);
        }
        return sb.toString();
    }

    private static void addPackage(List<String> out, String className) {
        if (className == null || className.isEmpty()) {
            return;
        }
        int dot = className.lastIndexOf('.');
        if (dot <= 0) {
            return;
        }
        String pkg = className.substring(0, dot);
        if (!out.contains(pkg)) {
            out.add(pkg);
        }
    }

    private static boolean isBroadCompanySegment(String s) {
        return "google".equals(s) || "facebook".equals(s) || "tencent".equals(s)
                || "alibaba".equals(s) || "bytedance".equals(s) || "baidu".equals(s)
                || "android".equals(s) || "androidx".equals(s) || "java".equals(s);
    }

    private static String[] readStringArray(JSONArray array) {
        if (array == null || array.length() == 0) {
            return new String[0];
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            String s = array.optString(i, "").trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out.toArray(new String[0]);
    }

    private static Set<String> readClassList(JSONArray array) {
        if (array == null || array.length() == 0) {
            return Collections.emptySet();
        }
        Set<String> out = new LinkedHashSet<>();
        for (int i = 0; i < array.length(); i++) {
            String name = array.optString(i, "").trim();
            if (!name.isEmpty()) {
                out.add(name);
            }
        }
        return out;
    }

    private static String classNameToDescriptor(String className) {
        if (className == null) {
            return "";
        }
        String c = className.trim();
        if (c.isEmpty()) {
            return "";
        }
        if (c.charAt(0) == 'L' && c.charAt(c.length() - 1) == ';') {
            return c;
        }
        return "L" + c.replace('.', '/') + ";";
    }

    public static SdkScanEngine get(Context context) {
        if (context == null) {
            return null;
        }
        SdkScanEngine e = sInstance;
        if (e != null) {
            return e;
        }
        synchronized (SdkScanEngine.class) {
            if (sInstance == null) {
                try {
                    sInstance = new SdkScanEngine(context.getApplicationContext());
                } catch (Throwable t) {
                    return null;
                }
            }
            return sInstance;
        }
    }

    /** 同步新规则后丢弃旧内存缓存，下一次扫描重新读取本地文件。 */
    public static synchronized void reset() {
        sInstance = null;
    }

    /**
     * 扫描目标应用 APK 里的类名，返回命中的 SDK 列表。
     *
     * @param pkg                目标包名
     * @param declaredComponents 组件页已读取到的当前组件完整类名
     */
    public Result scan(String pkg, List<String> declaredComponents) {
        if (rules.isEmpty()) {
            return new Result(Collections.<SdkInfo>emptyList(), false, false, false);
        }
        List<File> apks = findApkFiles(pkg);
        if (apks.isEmpty()) {
            return new Result(Collections.<SdkInfo>emptyList(), true, false, false);
        }

        Set<String> declared = new HashSet<>();
        if (declaredComponents != null) {
            for (String c : declaredComponents) {
                if (!TextUtils.isEmpty(c)) {
                    declared.add(c);
                }
            }
        }

        Set<String> present = new HashSet<>();
        boolean anyDex = false;
        boolean partial = false;
        for (File apk : apks) {
            if (apk == null || !apk.isFile() || !apk.canRead()) {
                partial = true;
                continue;
            }
            ZipFile zf = null;
            try {
                zf = new ZipFile(apk);
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry == null || entry.isDirectory() || !isDexEntry(entry.getName())) {
                        continue;
                    }
                    anyDex = true;
                    byte[] data = readEntry(zf, entry);
                    if (data == null) {
                        partial = true;
                        continue;
                    }
                    if (!scanDex(data, present)) {
                        partial = true;
                    }
                }
            } catch (Throwable t) {
                partial = true;
            } finally {
                if (zf != null) {
                    try {
                        zf.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        if (!anyDex) {
            return new Result(Collections.<SdkInfo>emptyList(), true, true, true);
        }

        List<Hit> hits = new ArrayList<>();
        for (Rule r : rules) {
            boolean codeHit = matchCode(r, present);
            boolean manifestHit = false;
            for (String c : r.components) {
                if (declared.contains(c)) {
                    manifestHit = true;
                    break;
                }
            }
            boolean keywordHit = false;
            if (r.keywords.length > 0) {
                for (String c : declared) {
                    if (!reservedComponents.contains(c) && matchesKeyword(c, r.keywords)) {
                        keywordHit = true;
                        break;
                    }
                }
            }
            if (!codeHit && !manifestHit && !keywordHit) {
                continue;
            }
            Hit h = new Hit(r);
            h.codeHit = codeHit;
            h.manifestHit = manifestHit;
            h.keywordHit = keywordHit;
            for (String c : r.components) {
                if (declared.contains(c)) {
                    h.owned.add(c);
                }
            }
            for (String c : r.sharedComponents) {
                if (declared.contains(c)) {
                    h.owned.add(c);
                }
            }
            if (keywordHit) {
                for (String c : declared) {
                    if (!reservedComponents.contains(c) && matchesKeyword(c, r.keywords)) {
                        h.owned.add(c);
                    }
                }
            }
            hits.add(h);
        }

        // 补齐同一包名空间下、清单里有声明但规则目录未逐条列出的组件（例如 Sigmob 的 th.zy 子包）。
        // 只在已识别 SDK 中选最长包名前缀归属，目录里已声明的组件不参与，避免跨 SDK 误归。
        for (String comp : declared) {
            if (reservedComponents.contains(comp)) {
                continue;
            }
            int bestLen = 0;
            List<Hit> best = new ArrayList<>();
            for (Hit h : hits) {
                String ns = h.rule.namespace;
                if (ns == null || ns.isEmpty() || !comp.startsWith(ns + ".")) {
                    continue;
                }
                int len = ns.length();
                if (len > bestLen) {
                    bestLen = len;
                    best.clear();
                    best.add(h);
                } else if (len == bestLen) {
                    best.add(h);
                }
            }
            for (Hit h : best) {
                h.owned.add(comp);
                h.fuzzy = true;
            }
        }

        List<SdkInfo> matches = new ArrayList<>();
        for (Hit h : hits) {
            Rule r = h.rule;
            List<String> ev = new ArrayList<>();
            if (h.codeHit) {
                ev.add("类名命中");
            }
            if (h.manifestHit) {
                ev.add("组件归属");
            }
            if (h.keywordHit) {
                ev.add("组件关键词");
            }
            if (h.fuzzy) {
                ev.add("同包组件");
            }
            List<String> capLabels = new ArrayList<>();
            for (String cap : r.capabilities) {
                String label = capabilityLabel(cap);
                if (!label.isEmpty() && !capLabels.contains(label)) {
                    capLabels.add(label);
                }
            }
            Map<String, String> childDescs = new HashMap<>();
            Map<String, String> childEffects = new HashMap<>();
            for (String c : h.owned) {
                String[] meta = componentDescriptions.get(c.toLowerCase(Locale.ROOT));
                if (meta == null) {
                    continue;
                }
                if (!meta[0].isEmpty()) {
                    childDescs.put(c, meta[0]);
                }
                if (!meta[1].isEmpty()) {
                    childEffects.put(c, meta[1]);
                }
            }
            matches.add(new SdkInfo(r.id, r.name, categoryLabel(r.category), capLabels,
                    r.company, r.description, TextUtils.join(" + ", ev), h.owned,
                    childDescs, childEffects));
        }

        Collections.sort(matches, new Comparator<SdkInfo>() {
            @Override
            public int compare(SdkInfo a, SdkInfo b) {
                int c = Integer.compare(categoryRank(a.category), categoryRank(b.category));
                if (c != 0) {
                    return c;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return new Result(matches, true, true, partial);
    }

    private List<File> findApkFiles(String pkg) {
        if (TextUtils.isEmpty(pkg)) {
            return Collections.emptyList();
        }
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(pkg, 0);
            if (pi == null || pi.applicationInfo == null) {
                return Collections.emptyList();
            }
            ApplicationInfo ai = pi.applicationInfo;
            LinkedHashSet<File> set = new LinkedHashSet<>();
            addApkPath(set, ai.sourceDir);
            addApkPath(set, ai.publicSourceDir);
            if (ai.splitSourceDirs != null) {
                for (String path : ai.splitSourceDirs) {
                    addApkPath(set, path);
                }
            }
            if (ai.splitPublicSourceDirs != null) {
                for (String path : ai.splitPublicSourceDirs) {
                    addApkPath(set, path);
                }
            }
            return new ArrayList<>(set);
        } catch (Throwable t) {
            return Collections.emptyList();
        }
    }

    private static void addApkPath(Set<File> set, String path) {
        if (TextUtils.isEmpty(path)) {
            return;
        }
        try {
            File f = new File(path);
            if (f.isFile()) {
                set.add(f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isDexEntry(String name) {
        if (name == null || name.indexOf('/') >= 0) {
            return false;
        }
        if (!name.endsWith(".dex") || !name.startsWith("classes")) {
            return false;
        }
        String middle = name.substring("classes".length(), name.length() - ".dex".length());
        if (middle.isEmpty()) {
            return true;
        }
        for (int i = 0; i < middle.length(); i++) {
            char c = middle.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static byte[] readEntry(ZipFile zf, ZipEntry entry) {
        InputStream in = null;
        try {
            long size = entry.getSize();
            if (size > MAX_DEX_BYTES) {
                return null;
            }
            in = zf.getInputStream(entry);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(
                    size > 0 && size < 1024 * 1024 ? (int) size : 8192);
            byte[] buf = new byte[16384];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_DEX_BYTES) {
                    return null;
                }
                bo.write(buf, 0, n);
            }
            return bo.toByteArray();
        } catch (Throwable t) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 解析一个标准 DEX 的 class_defs，只保留规则需要的类描述符。 */
    private boolean scanDex(byte[] data, Set<String> present) {
        if (data == null || data.length < 112) {
            return false;
        }
        if (targetDescriptors.isEmpty()) {
            return true;
        }
        if (data[0] != 'd' || data[1] != 'e' || data[2] != 'x' || data[3] != '\n') {
            return false;
        }
        try {
            ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            if (bb.getInt(40) != 0x12345678) {
                return false;
            }
            int stringIdsSize = bb.getInt(56);
            int stringIdsOff = bb.getInt(60);
            int typeIdsSize = bb.getInt(64);
            int typeIdsOff = bb.getInt(68);
            int classDefsSize = bb.getInt(96);
            int classDefsOff = bb.getInt(100);
            if (stringIdsSize <= 0 || typeIdsSize <= 0 || classDefsSize < 0
                    || stringIdsOff < 0 || typeIdsOff < 0 || classDefsOff < 0) {
                return false;
            }
            if ((long) stringIdsOff + (long) stringIdsSize * 4L > data.length
                    || (long) typeIdsOff + (long) typeIdsSize * 4L > data.length
                    || (long) classDefsOff + (long) classDefsSize * 32L > data.length) {
                return false;
            }
            for (int i = 0; i < classDefsSize; i++) {
                int classDefOff = classDefsOff + i * 32;
                int classIdx = bb.getInt(classDefOff);
                if (classIdx < 0 || classIdx >= typeIdsSize) {
                    return false;
                }
                int descIdx = bb.getInt(typeIdsOff + classIdx * 4);
                if (descIdx < 0 || descIdx >= stringIdsSize) {
                    return false;
                }
                int stringOff = bb.getInt(stringIdsOff + descIdx * 4);
                String desc = readString(data, stringOff);
                if (desc != null && desc.length() > 2
                        && desc.charAt(0) == 'L' && desc.charAt(desc.length() - 1) == ';'
                        && targetDescriptors.contains(desc)) {
                    present.add(desc);
                }
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 读取 DEX string_data_item：先跳过 uleb128 长度，再解码 MUTF-8 到 0 结尾。 */
    private static String readString(byte[] data, int offset) {
        if (data == null || offset < 0 || offset >= data.length) {
            return null;
        }
        int i = offset;
        int shift = 0;
        while (i < data.length) {
            int b = data[i++] & 0xFF;
            if ((b & 0x80) == 0) {
                break;
            }
            shift += 7;
            if (shift > 28) {
                return null;
            }
        }
        StringBuilder sb = new StringBuilder();
        while (i < data.length) {
            int a = data[i++] & 0xFF;
            if (a == 0) {
                return sb.toString();
            }
            if (a < 0x80) {
                sb.append((char) a);
            } else if ((a & 0xE0) == 0xC0) {
                if (i >= data.length) {
                    return null;
                }
                int b = data[i++] & 0xFF;
                if ((b & 0xC0) != 0x80) {
                    return null;
                }
                sb.append((char) (((a & 0x1F) << 6) | (b & 0x3F)));
            } else if ((a & 0xF0) == 0xE0) {
                if (i + 1 >= data.length) {
                    return null;
                }
                int b = data[i++] & 0xFF;
                int c = data[i++] & 0xFF;
                if ((b & 0xC0) != 0x80 || (c & 0xC0) != 0x80) {
                    return null;
                }
                sb.append((char) (((a & 0x0F) << 12) | ((b & 0x3F) << 6) | (c & 0x3F)));
            } else if ((a & 0xF8) == 0xF0) {
                if (i + 2 >= data.length) {
                    return null;
                }
                int b = data[i++] & 0xFF;
                int c = data[i++] & 0xFF;
                int d = data[i++] & 0xFF;
                if ((b & 0xC0) != 0x80 || (c & 0xC0) != 0x80 || (d & 0xC0) != 0x80) {
                    return null;
                }
                int cp = ((a & 0x07) << 18) | ((b & 0x3F) << 12)
                        | ((c & 0x3F) << 6) | (d & 0x3F);
                if (cp > 0x10FFFF) {
                    return null;
                }
                if (cp >= 0x10000) {
                    cp -= 0x10000;
                    sb.append((char) (0xD800 + (cp >> 10)));
                    sb.append((char) (0xDC00 + (cp & 0x3FF)));
                } else {
                    sb.append((char) cp);
                }
            } else {
                return null;
            }
        }
        return null;
    }

    private static boolean matchesKeyword(String className, String[] keywords) {
        if (className == null || keywords == null || keywords.length == 0) {
            return false;
        }
        String lower = className.toLowerCase(Locale.US);
        for (String kw : keywords) {
            if (kw != null && !kw.isEmpty() && lower.contains(kw.toLowerCase(Locale.US))) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchCode(Rule r, Set<String> present) {
        if (r.clauses == null || r.clauses.length == 0) {
            return false;
        }
        for (String[] clause : r.clauses) {
            if (clause == null || clause.length == 0) {
                continue;
            }
            boolean all = true;
            for (String c : clause) {
                if (!present.contains(c)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    private static String categoryLabel(String raw) {
        String c = raw == null ? "" : raw.trim().toLowerCase(Locale.US);
        if ("advertising".equals(c)) {
            return "广告";
        }
        if ("analytics".equals(c)) {
            return "分析追踪";
        }
        if ("push".equals(c)) {
            return "推送";
        }
        if ("crash".equals(c)) {
            return "崩溃上报";
        }
        if ("privacy".equals(c)) {
            return "风控与隐私";
        }
        if ("location".equals(c)) {
            return "定位与围栏";
        }
        return "其他";
    }

    private static String capabilityLabel(String raw) {
        String c = raw == null ? "" : raw.trim().toLowerCase(Locale.US);
        if ("ad-serving".equals(c)) {
            return "广告投放";
        }
        if ("ad-mediation".equals(c)) {
            return "广告聚合";
        }
        if ("ad-measurement".equals(c)) {
            return "广告监测";
        }
        if ("behavior-analytics".equals(c)) {
            return "行为分析";
        }
        if ("attribution".equals(c)) {
            return "归因追踪";
        }
        if ("session-replay".equals(c)) {
            return "会话回放";
        }
        if ("device-fingerprinting".equals(c)) {
            return "设备指纹";
        }
        if ("audience-profiling".equals(c)) {
            return "人群画像";
        }
        if ("push-messaging".equals(c)) {
            return "消息推送";
        }
        if ("crash-reporting".equals(c)) {
            return "崩溃上报";
        }
        if ("geofencing-proximity".equals(c)) {
            return "地理围栏";
        }
        return "";
    }

    private static int categoryRank(String label) {
        if ("广告".equals(label)) {
            return 0;
        }
        if ("分析追踪".equals(label)) {
            return 1;
        }
        if ("推送".equals(label)) {
            return 2;
        }
        if ("崩溃上报".equals(label)) {
            return 3;
        }
        if ("定位与围栏".equals(label)) {
            return 4;
        }
        if ("风控与隐私".equals(label)) {
            return 5;
        }
        return 6;
    }
}