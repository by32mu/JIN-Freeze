package com.jin.freeze.core;

import android.app.Application;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ImageSpan;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 英文界面支持：应用内手动二选一（默认简体中文），切换语言后重建界面。
 * 中文模式不加载词典、不注册任何监听；英文模式只对文本发生变化的节点做翻译。
 */
public final class LangManager {
    public static final String PREFS = "freeze_list";
    public static final String SKIP_TAG = "jin_skip_translate";
    private static final String KEY_LANG = "manual_language";
    private static final String LANG_ZH = "zh";
    private static final String LANG_EN = "en";

    private static final Map<String, String> MAP = new HashMap<>();
    private static final Map<String, String> CACHE = new HashMap<>();
    private static final Map<Character, List<String[]>> FRAGMENTS_BY_CHAR = new HashMap<>();
    private static final List<String[]> FRAGMENTS = new ArrayList<>();
    private static final Map<View, Boolean> WATCHED = new WeakHashMap<>();
    private static final Map<View, Boolean> HOOKED_GROUPS = new WeakHashMap<>();
    private static final Map<View, Boolean> ROOTS = new WeakHashMap<>();
    private static final Map<View, Boolean> IN_TRANSLATE = new WeakHashMap<>();
    private static final Map<View, String> LAST_TEXT = new WeakHashMap<>();

    private static boolean loaded;
    private static boolean initialized;
    private static volatile boolean english;
    private static Application appRef;
    private static Context appCtx;
    private static Application.ActivityLifecycleCallbacks lifecycleCallbacks;
    private static Choreographer.FrameCallback frameCallback;
    private static boolean framePosted;

    private LangManager() {
    }

    public static void init(Application app) {
        if (app == null) {
            return;
        }
        appRef = app;
        appCtx = app.getApplicationContext();
        initialized = true;
        english = readPref(appCtx);
        if (english) {
            activate(app);
        }
    }

    private static boolean readPref(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            return LANG_EN.equals(sp.getString(KEY_LANG, LANG_ZH));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isEnglish(Context c) {
        if (!initialized && c != null) {
            appCtx = c.getApplicationContext();
            english = readPref(appCtx);
        }
        return english;
    }

    public static String currentLabel(Context c) {
        return isEnglish(c) ? "English" : "简体中文";
    }

    /** 手动切换语言：保存偏好并启停翻译机制；调用方随后重建 Activity。 */
    public static void setEnglish(Context c, boolean en) {
        if (c == null) {
            return;
        }
        Context app = c.getApplicationContext();
        if (appCtx == null) {
            appCtx = app;
        }
        if (app instanceof Application) {
            appRef = (Application) app;
        }
        boolean changed = initialized && english != en;
        try {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LANG, en ? LANG_EN : LANG_ZH).apply();
        } catch (Throwable ignored) {
        }
        english = en;
        initialized = true;
        if (!changed) {
            if (en && lifecycleCallbacks == null) {
                if (appRef != null) {
                    activate(appRef);
                }
            }
            return;
        }
        clearHooks();
        if (en) {
            if (appRef != null) {
                activate(appRef);
            }
        } else {
            deactivate();
        }
    }

    private static void activate(Application app) {
        if (app == null || !english) {
            return;
        }
        appRef = app;
        appCtx = app.getApplicationContext();
        ensureLoaded(appCtx);
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions("L");
        } catch (Throwable ignored) {
        }
        if (lifecycleCallbacks == null) {
            lifecycleCallbacks = new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                }

                @Override
                public void onActivityStarted(Activity activity) {
                }

                @Override
                public void onActivityResumed(Activity activity) {
                    if (!english) {
                        return;
                    }
                    try {
                        View d = activity.getWindow().getDecorView();
                        ROOTS.put(d, Boolean.TRUE);
                        translateTree(d);
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void onActivityPaused(Activity activity) {
                }

                @Override
                public void onActivityStopped(Activity activity) {
                }

                @Override
                public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
                }

                @Override
                public void onActivityDestroyed(Activity activity) {
                }
            };
            try {
                app.registerActivityLifecycleCallbacks(lifecycleCallbacks);
            } catch (Throwable t) {
                lifecycleCallbacks = null;
            }
        }
        startFrameWatch();
    }

    private static void deactivate() {
        try {
            if (appRef != null && lifecycleCallbacks != null) {
                appRef.unregisterActivityLifecycleCallbacks(lifecycleCallbacks);
            }
        } catch (Throwable ignored) {
        }
        lifecycleCallbacks = null;
        stopFrameWatch();
        clearHooks();
        loaded = false;
        MAP.clear();
        FRAGMENTS.clear();
        FRAGMENTS_BY_CHAR.clear();
    }

    private static void clearHooks() {
        LAST_TEXT.clear();
        CACHE.clear();
        WATCHED.clear();
        HOOKED_GROUPS.clear();
        ROOTS.clear();
        IN_TRANSLATE.clear();
    }

    public static void onChanged() {
        LAST_TEXT.clear();
    }

    private static synchronized void ensureLoaded(Context c) {
        if (loaded) {
            return;
        }
        loaded = true;
        try {
            AssetManager am = c.getAssets();
            InputStream in = am.open("lang_en.json");
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            in.close();
            JSONObject obj = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            java.util.Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                String v = obj.optString(k, "");
                if (k != null && !k.isEmpty() && v != null && !v.isEmpty() && !k.equals(v)) {
                    MAP.put(k, v);
                    FRAGMENTS.add(new String[]{k, v});
                    char fc = k.charAt(0);
                    List<String[]> bucket = FRAGMENTS_BY_CHAR.get(fc);
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        FRAGMENTS_BY_CHAR.put(fc, bucket);
                    }
                    bucket.add(new String[]{k, v});
                }
            }
            Comparator<String[]> cmp = new Comparator<String[]>() {
                @Override
                public int compare(String[] a, String[] b) {
                    return Integer.compare(b[0].length(), a[0].length());
                }
            };
            Collections.sort(FRAGMENTS, cmp);
            for (List<String[]> bucket : FRAGMENTS_BY_CHAR.values()) {
                Collections.sort(bucket, cmp);
            }
        } catch (Throwable ignored) {
            // 翻译表读取失败时保持中文，不影响功能
        }
    }

    private static boolean hasCjk(String s) {
        if (s == null) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '\u4e00' && ch <= '\u9fff') {
                return true;
            }
        }
        return false;
    }

    public static synchronized String tr(String s) {
        if (s == null || s.isEmpty() || !hasCjk(s)) {
            return s;
        }
        String exact = MAP.get(s);
        if (exact != null && !exact.isEmpty()) {
            return exact;
        }
        String cached = CACHE.get(s);
        if (cached != null) {
            return cached;
        }
        // 拼接出来的动态文案：按最长词组片段替换，尽量让剩余中文也有英文
        String out = s;
        // 只检查首字符出现在文本里的片段，避免每次遍历全部词条
        List<String[]> cand = new ArrayList<>();
        char[] seen = new char[out.length()];
        int seenCount = 0;
        for (int ci = 0; ci < out.length(); ci++) {
            char ch = out.charAt(ci);
            boolean dup = false;
            for (int si = 0; si < seenCount; si++) {
                if (seen[si] == ch) {
                    dup = true;
                    break;
                }
            }
            if (dup) {
                continue;
            }
            seen[seenCount++] = ch;
            List<String[]> bucket = FRAGMENTS_BY_CHAR.get(ch);
            if (bucket != null) {
                cand.addAll(bucket);
            }
        }
        Collections.sort(cand, new Comparator<String[]>() {
            @Override
            public int compare(String[] a, String[] b) {
                return Integer.compare(b[0].length(), a[0].length());
            }
        });
        for (int i = 0; i < cand.size(); i++) {
            String[] pair = cand.get(i);
            String key = pair[0];
            if (key.length() == 0 || !out.contains(key)) {
                continue;
            }
            String val = pair[1];
            StringBuffer sb = new StringBuffer();
            int from = 0;
            while (true) {
                int idx = out.indexOf(key, from);
                if (idx < 0) {
                    sb.append(out, from, out.length());
                    break;
                }
                sb.append(out, from, idx);
                char prev = idx > 0 ? out.charAt(idx - 1) : 0;
                int after = idx + key.length();
                char next = after < out.length() ? out.charAt(after) : 0;
                String v = val;
                if (!v.isEmpty() && isWordChar(v.charAt(0)) && isWordChar(prev)) {
                    v = " " + v;
                }
                if (!v.isEmpty() && isWordChar(v.charAt(v.length() - 1)) && isWordChar(next)) {
                    v = v + " ";
                }
                sb.append(v);
                from = after;
            }
            out = sb.toString();
            if (!hasCjk(out)) {
                break;
            }
        }
        if (CACHE.size() > 3000) {
            CACHE.clear();
        }
        CACHE.put(s, out);
        return out;
    }

    private static boolean isWordChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private static void startFrameWatch() {
        if (!english || framePosted) {
            return;
        }
        framePosted = true;
        try {
            frameCallback = new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (!english) {
                        framePosted = false;
                        frameCallback = null;
                        return;
                    }
                    try {
                        hookNewWindows();
                    } catch (Throwable ignored) {
                    }
                    if (english) {
                        Choreographer.getInstance().postFrameCallback(this);
                    } else {
                        framePosted = false;
                        frameCallback = null;
                    }
                }
            };
            Choreographer.getInstance().postFrameCallback(frameCallback);
        } catch (Throwable t) {
            framePosted = false;
            frameCallback = null;
        }
    }

    private static void stopFrameWatch() {
        if (frameCallback != null) {
            try {
                Choreographer.getInstance().removeFrameCallback(frameCallback);
            } catch (Throwable ignored) {
            }
        }
        frameCallback = null;
        framePosted = false;
    }

    /** 每帧只检查有没有新窗口（弹窗 / Toast）；已有窗口的文本变化由 TextWatcher 驱动。 */
    private static java.lang.reflect.Method sGetWmg;
    private static Field sViewsField;

    @SuppressWarnings("unchecked")
    private static List<View> windowViewsReflective() throws Exception {
        if (sGetWmg == null || sViewsField == null) {
            Class<?> cls = Class.forName("android.view.WindowManagerGlobal");
            sGetWmg = cls.getMethod("getInstance");
            sViewsField = cls.getDeclaredField("mViews");
            sViewsField.setAccessible(true);
        }
        Object inst = sGetWmg.invoke(null);
        return (List<View>) sViewsField.get(inst);
    }

    private static void hookNewWindows() {
        if (!english) {
            return;
        }
        try {
            List<View> views = windowViewsReflective();
            if (views == null) {
                return;
            }
            View[] snapshot;
            synchronized (views) {
                snapshot = views.toArray(new View[0]);
            }
            for (View v : snapshot) {
                if (v != null && !ROOTS.containsKey(v)) {
                    ROOTS.put(v, Boolean.TRUE);
                    translateTree(v);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static CharSequence translateCharSequence(CharSequence cs) {
        if (cs == null) {
            return null;
        }
        String src = cs.toString();
        if (!hasCjk(src)) {
            return cs;
        }
        if (!(cs instanceof Spanned)) {
            return tr(src);
        }
        Spanned sp = (Spanned) cs;
        ImageSpan[] imgs = sp.getSpans(0, src.length(), ImageSpan.class);
        if (imgs == null || imgs.length == 0) {
            String dst = tr(src);
            if (TextUtils.equals(dst, src)) {
                return cs;
            }
            SpannableStringBuilder b = new SpannableStringBuilder(dst);
            Object[] spans = sp.getSpans(0, src.length(), Object.class);
            for (Object span : spans) {
                int s = sp.getSpanStart(span);
                int e = sp.getSpanEnd(span);
                int fl = sp.getSpanFlags(span);
                if (s < 0 || e < 0) {
                    continue;
                }
                int[] range = mapSpanRange(src, dst, s, e);
                try {
                    b.setSpan(span, range[0], range[1], fl);
                } catch (Throwable ignored) {
                }
            }
            return b;
        }
        // 含图片/图标 Span：用私有字符占位保住图标，翻译后再把原图标 Span 放回对应位置
        StringBuilder work = new StringBuilder(src);
        List<int[]> pos = new ArrayList<>();
        for (ImageSpan img : imgs) {
            int s = sp.getSpanStart(img);
            int e = sp.getSpanEnd(img);
            if (s >= 0 && s < work.length() && e > s) {
                work.setCharAt(s, '\uE000');
                for (int k = Math.min(work.length() - 1, e - 1); k > s; k--) {
                    work.deleteCharAt(k);
                }
                pos.add(new int[]{s, pos.size(), sp.getSpanFlags(img)});
            }
        }
        String dst = tr(work.toString());
        if (TextUtils.equals(dst, work.toString())) {
            return cs;
        }
        SpannableStringBuilder b = new SpannableStringBuilder(dst);
        int from = 0;
        for (ImageSpan img : imgs) {
            int s = sp.getSpanStart(img);
            int e = sp.getSpanEnd(img);
            if (s < 0 || s >= src.length() || e <= s) {
                continue;
            }
            int idx = dst.indexOf('\uE000', from);
            if (idx < 0) {
                continue;
            }
            b.replace(idx, idx + 1, String.valueOf(src.charAt(s)));
            try {
                b.setSpan(img, idx, idx + 1, sp.getSpanFlags(img));
            } catch (Throwable ignored) {
            }
            from = idx + 1;
        }
        Object[] spans = sp.getSpans(0, src.length(), Object.class);
        for (Object span : spans) {
            if (span instanceof ImageSpan) {
                continue;
            }
            int s = sp.getSpanStart(span);
            int e = sp.getSpanEnd(span);
            int fl = sp.getSpanFlags(span);
            if (s < 0 || e < 0) {
                continue;
            }
            int[] range = mapSpanRange(src, dst, s, e);
            try {
                b.setSpan(span, range[0], range[1], fl);
            } catch (Throwable ignored) {
            }
        }
        return b;
    }

    /** 英文译文与原中文长度不同：数字/Root/Shizuku 等未翻译片段按原文匹配，其余按比例映射。 */
    private static int[] mapSpanRange(String src, String dst, int s, int e) {
        if (s >= 0 && e > s && e <= src.length()) {
            String token = src.substring(s, e);
            if (!token.isEmpty() && !hasCjk(token)) {
                int idx = dst.indexOf(token);
                if (idx >= 0) {
                    return new int[]{idx, idx + token.length()};
                }
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    idx = dst.indexOf(trimmed);
                    if (idx >= 0) {
                        return new int[]{idx, idx + trimmed.length()};
                    }
                }
            }
        }
        int ns = (int) ((long) Math.max(0, s) * dst.length() / Math.max(1, src.length()));
        int ne = (int) ((long) Math.max(0, e) * dst.length() / Math.max(1, src.length()));
        if (ns > dst.length()) ns = dst.length();
        if (ne > dst.length()) ne = dst.length();
        if (ne < ns) ne = ns;
        return new int[]{ns, ne};
    }

    private static final class LangTextWatcher implements TextWatcher {
        private final WeakReference<TextView> tvRef;

        LangTextWatcher(TextView tv) {
            tvRef = new WeakReference<>(tv);
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            TextView tv = tvRef.get();
            if (tv == null || !english || SKIP_TAG.equals(tv.getTag())) {
                return;
            }
            applyTextViewTranslation(tv, s);
        }
    }

    private static final ViewGroup.OnHierarchyChangeListener HIERARCHY_LISTENER =
            new ViewGroup.OnHierarchyChangeListener() {
                @Override
                public void onChildViewAdded(View parent, View child) {
                    if (english && child != null) {
                        try {
                            translateTree(child);
                        } catch (Throwable ignored) {
                        }
                    }
                }

                @Override
                public void onChildViewRemoved(View parent, View child) {
                }
            };

    private static void applyTextViewTranslation(TextView tv, CharSequence cs) {
        if (tv == null || cs == null || !english || SKIP_TAG.equals(tv.getTag())) {
            return;
        }
        if (Boolean.TRUE.equals(IN_TRANSLATE.get(tv))) {
            return;
        }
        String src = cs.toString();
        if (!hasCjk(src) || src.equals(LAST_TEXT.get(tv))) {
            return;
        }
        CharSequence dst = translateCharSequence(cs);
        if (dst == null) {
            return;
        }
        String out = dst.toString();
        if (TextUtils.equals(src, out)) {
            LAST_TEXT.put(tv, src);
            return;
        }
        LAST_TEXT.put(tv, out);
        IN_TRANSLATE.put(tv, Boolean.TRUE);
        try {
            tv.setText(dst);
        } catch (Throwable ignored) {
        } finally {
            IN_TRANSLATE.remove(tv);
        }
    }

    private static void translateAux(TextView tv) {
        try {
            CharSequence hint = tv.getHint();
            if (hint != null && hasCjk(hint.toString())) {
                String src = hint.toString();
                String dst = tr(src);
                if (!TextUtils.equals(src, dst)) {
                    tv.setHint(dst);
                }
            }
            CharSequence cd = tv.getContentDescription();
            if (cd != null && hasCjk(cd.toString())) {
                String src = cd.toString();
                String dst = tr(src);
                if (!TextUtils.equals(src, dst)) {
                    tv.setContentDescription(dst);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void translateTree(View v) {
        if (v == null || !english || SKIP_TAG.equals(v.getTag())) {
            return;
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            if (!WATCHED.containsKey(tv)) {
                WATCHED.put(tv, Boolean.TRUE);
                try {
                    tv.addTextChangedListener(new LangTextWatcher(tv));
                } catch (Throwable ignored) {
                }
            }
            applyTextViewTranslation(tv, tv.getText());
            translateAux(tv);
        } else if (v.getContentDescription() != null && hasCjk(v.getContentDescription().toString())) {
            try {
                v.setContentDescription(tr(v.getContentDescription().toString()));
            } catch (Throwable ignored) {
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            if (!HOOKED_GROUPS.containsKey(g)) {
                HOOKED_GROUPS.put(g, Boolean.TRUE);
                try {
                    g.setOnHierarchyChangeListener(HIERARCHY_LISTENER);
                } catch (Throwable ignored) {
                }
            }
            for (int i = 0; i < g.getChildCount(); i++) {
                translateTree(g.getChildAt(i));
            }
        }
    }
}