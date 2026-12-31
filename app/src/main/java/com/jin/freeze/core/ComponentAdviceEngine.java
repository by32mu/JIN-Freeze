package com.jin.freeze.core;

import android.content.Context;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * 组件建议引擎。
 *
 * <p>数据源为同步下载到应用私有目录的 {@code files/component_advice.json}：
 * <ul>
 *   <li>{@code r}：SDK/规则关键词表（Blocker 内置 SDK 目录 + 离线规则库 + 凚补充的保护规则）</li>
 *   <li>{@code c}：精确组件说明表（仅收录明确建议关闭的组件）</li>
 * </ul>
 * APK 不再内置该文件；未下载规则时返回空建议，下载同步完成后重置缓存并重新加载。
 * 只读本地文件，不联网、不增加常驻线程。
 */
public final class ComponentAdviceEngine {

    private static final String ASSET = "component_advice.json";
    public static final String LOCAL_FILE = "component_advice.json";
    private static final int MAX_ADVICE_BYTES = 8 * 1024 * 1024;

    private static volatile ComponentAdviceEngine sInstance;

    private static final class Rule {
        final String keyword;
        final String name;
        final String category;
        final String purpose;
        final String impact;
        final int level;
        final int tier;
        final int order;

        Rule(String keyword, String name, String category,
             String purpose, String impact, int level, int tier, int order) {
            this.keyword = keyword;
            this.name = name;
            this.category = category;
            this.purpose = purpose;
            this.impact = impact;
            this.level = level;
            this.tier = tier;
            this.order = order;
        }
    }

    private static final class Exact {
        final String desc;
        final String effect;
        final String sdk;

        Exact(String desc, String effect, String sdk) {
            this.desc = desc;
            this.effect = effect;
            this.sdk = sdk;
        }
    }

    private final HashMap<String, Exact> exact = new HashMap<>();
    private final List<Rule> rules = new ArrayList<>();

    private ComponentAdviceEngine(Context context) throws Exception {
        InputStream in = null;
        try {
            File local = localFile(context);
            if (local.isFile() && local.length() > 0) {
                in = new FileInputStream(local);
            } else {
                // 兼容旧结构：仅在 APK 仍带 assets/component_advice.json 时回退读取。
                in = context.getAssets().open(ASSET);
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_ADVICE_BYTES) {
                    throw new IllegalStateException("组件建议文件过大");
                }
                bo.write(buf, 0, n);
            }
            JSONObject root = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            loadRules(root.optJSONArray("r"));
            loadExact(root.optJSONArray("c"));
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
        Collections.sort(rules, (a, b) -> {
            int t = Integer.compare(a.tier, b.tier);
            if (t != 0) {
                return t;
            }
            int c = Integer.compare(b.keyword.length(), a.keyword.length());
            return c != 0 ? c : Integer.compare(a.order, b.order);
        });
    }

    public static File localFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), LOCAL_FILE);
    }

    public static boolean hasLocal(Context context) {
        if (context == null) {
            return false;
        }
        File f = localFile(context);
        return f.isFile() && f.length() > 0;
    }

    public static synchronized void reset() {
        sInstance = null;
    }

    private void loadRules(JSONArray array) {
        if (array == null) {
            return;
        }
        int order = 0;
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) {
                continue;
            }
            JSONArray kws = o.optJSONArray("k");
            if (kws == null || kws.length() == 0) {
                continue;
            }
            String name = o.optString("n", "");
            String category = o.optString("c", "");
            String purpose = o.optString("p", "");
            String impact = o.optString("e", "");
            int level = o.optInt("l", ComponentAdvice.LEVEL_OPTIONAL);
            int tier = o.optInt("t", 1);
            for (int j = 0; j < kws.length(); j++) {
                String kw = kws.optString(j, "");
                if (TextUtils.isEmpty(kw)) {
                    continue;
                }
                rules.add(new Rule(kw.toLowerCase(Locale.US), name, category,
                        purpose, impact, level, tier, order++));
            }
        }
    }

    private void loadExact(JSONArray array) {
        if (array == null) {
            return;
        }
        exact.clear();
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o == null) {
                continue;
            }
            String name = o.optString("n", "");
            if (TextUtils.isEmpty(name)) {
                continue;
            }
            exact.put(name.toLowerCase(Locale.US), new Exact(
                    o.optString("d", ""), o.optString("e", ""), o.optString("s", "")));
        }
    }

    public static ComponentAdviceEngine get(Context context) {
        if (context == null) {
            return null;
        }
        ComponentAdviceEngine e = sInstance;
        if (e != null) {
            return e;
        }
        synchronized (ComponentAdviceEngine.class) {
            if (sInstance == null) {
                try {
                    sInstance = new ComponentAdviceEngine(context.getApplicationContext());
                } catch (Throwable t) {
                    return null;
                }
            }
            return sInstance;
        }
    }

    /**
     * 匹配一个组件的离线建议。
     *
     * @param fullClassName 组件完整类名
     * @param launcherEntry 是否桌面启动入口
     * @param bootReceiver  是否接收开机广播的广播接收器
     * @return 未命中返回 null（界面不额外加说明行）
     */
    public ComponentAdvice match(String fullClassName, boolean launcherEntry, boolean bootReceiver) {
        if (TextUtils.isEmpty(fullClassName)) {
            return null;
        }
        if (launcherEntry) {
            return new ComponentAdvice(ComponentAdvice.LEVEL_KEEP_ENABLED,
                    "桌面入口", "系统", "应用主桌面启动入口",
                    "关闭后桌面图标消失且无法打开", false);
        }
        String key = fullClassName.toLowerCase(Locale.US);
        Rule rule = matchRule(key);
        Exact ex = exact.get(key);
        if (ex != null) {
            String sdk = rule != null && !TextUtils.isEmpty(rule.name)
                    ? rule.name : ex.sdk;
            String category = rule != null ? rule.category : "";
            return new ComponentAdvice(ComponentAdvice.LEVEL_SUGGEST_DISABLE,
                    sdk, category, ex.desc, ex.effect, true);
        }
        if (bootReceiver) {
            return new ComponentAdvice(ComponentAdvice.LEVEL_SUGGEST_DISABLE,
                    "开机自启", "系统", "开机自动启动接收器",
                    "阻止开机自启，不影响手动打开", false);
        }
        if (rule != null) {
            return new ComponentAdvice(rule.level, rule.name, rule.category,
                    rule.purpose, rule.impact, false);
        }
        return null;
    }

    private Rule matchRule(String key) {
        for (int i = 0, size = rules.size(); i < size; i++) {
            Rule r = rules.get(i);
            if (key.contains(r.keyword)) {
                return r;
            }
        }
        return null;
    }
}