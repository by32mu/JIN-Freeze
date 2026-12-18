package com.jin.freeze.core;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ImageSpan;
import android.view.Choreographer;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 英文界面支持：跟随系统语言，非中文统一显示英文，不再提供应用内语言设置入口。
 * 现有界面文案都硬编码在 Java/XML 里，这里用一份离线映射在运行时翻译已显示的 TextView。
 */
public final class LangManager {
    public static final String PREFS = "freeze_list";
    public static final String SKIP_TAG = "jin_skip_translate";

    private static final Map<String, String> MAP = new HashMap<>();
    private static final Map<String, String> CACHE = new HashMap<>();
    private static final Map<Character, List<String[]>> FRAGMENTS_BY_CHAR = new HashMap<>();
    private static final List<String[]> FRAGMENTS = new ArrayList<>();
    private static final Map<View, String> LAST_TEXT = new WeakHashMap<>();
    private static final Map<View, Boolean> HOOKED = new WeakHashMap<>();
    private static boolean loaded;
    private static boolean polling;
    private static boolean framePosted;
    private static Handler handler;
    private static Context appCtx;

    private LangManager() {
    }

    public static void init(Application app) {
        appCtx = app.getApplicationContext();
        ensureLoaded(app);
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions("L");
        } catch (Throwable ignored) {
        }
        handler = new Handler(Looper.getMainLooper());
        try {
            app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                @Override
                public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                }

                @Override
                public void onActivityStarted(Activity activity) {
                }

                @Override
                public void onActivityResumed(Activity activity) {
                    try {
                        View d = activity.getWindow().getDecorView();
                        hookRoot(d);
                        if (isEnglish(appCtx)) {
                            translateTree(d);
                        }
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
            });
        } catch (Throwable ignored) {
        }
        startFrameWatch();
        startPolling();
    }

    public static boolean isEnglish(Context c) {
        // 完全跟随系统语言：中文（含各中文地区）用中文，其他语言统一英文。
        // 旧版临时设置里残留的 app_language 偏好不再生效。
        String lang = Locale.getDefault().getLanguage();
        return lang != null && !lang.toLowerCase(Locale.ROOT).startsWith("zh");
    }

    public static void onChanged() {
        LAST_TEXT.clear();
        startPolling();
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

    private static void startPolling() {
        if (polling || handler == null) {
            return;
        }
        polling = true;
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (appCtx != null && isEnglish(appCtx)) {
                        translateAllWindows();
                    }
                } catch (Throwable ignored) {
                }
                handler.postDelayed(this, 300);
            }
        }, 300);
    }

    private static void startFrameWatch() {
        if (framePosted) {
            return;
        }
        framePosted = true;
        try {
            Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    try {
                        if (appCtx != null && isEnglish(appCtx)) {
                            hookNewWindows();
                        }
                    } catch (Throwable ignored) {
                    }
                    Choreographer.getInstance().postFrameCallback(this);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 每帧绘制前检查新窗口（弹窗 / Toast 根视图），赶在第一帧出来前挂上翻译。 */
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
                if (v != null && !HOOKED.containsKey(v)) {
                    hookRoot(v);
                    translateTree(v);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void translateAllWindows() {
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
                hookRoot(v);
                translateTree(v);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 在每帧绘制前同步翻译，避免动态创建的文案先闪一帧中文。 */
    private static void hookRoot(final View root) {
        if (root == null || HOOKED.containsKey(root)) {
            return;
        }
        try {
            HOOKED.put(root, Boolean.TRUE);
            root.getViewTreeObserver().addOnPreDrawListener(
                    new ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            try {
                                if (appCtx != null && isEnglish(appCtx)) {
                                    translateTree(root);
                                }
                            } catch (Throwable ignored) {
                            }
                            return true;
                        }
                    });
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

    private static void translateTree(View v) {
        if (v == null || SKIP_TAG.equals(v.getTag())) {
            return;
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            CharSequence text = tv.getText();
            if (text != null) {
                String src = text.toString();
                if (!src.equals(LAST_TEXT.get(tv))) {
                    if (hasCjk(src)) {
                        CharSequence dst = translateCharSequence(text);
                        String out = dst == null ? src : dst.toString();
                        LAST_TEXT.put(tv, out);
                        if (!TextUtils.equals(src, out)) {
                            tv.setText(dst);
                        }
                    } else {
                        LAST_TEXT.put(tv, src);
                    }
                }
            }
            if (tv instanceof EditText) {
                CharSequence hint = ((EditText) tv).getHint();
                if (hint != null && hasCjk(hint.toString())) {
                    String src = hint.toString();
                    String dst = tr(src);
                    if (!TextUtils.equals(src, dst)) {
                        ((EditText) tv).setHint(dst);
                    }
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
        } else if (v.getContentDescription() != null && hasCjk(v.getContentDescription().toString())) {
            v.setContentDescription(tr(v.getContentDescription().toString()));
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                translateTree(g.getChildAt(i));
            }
        }
    }
}