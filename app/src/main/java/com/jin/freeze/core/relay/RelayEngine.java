package com.jin.freeze.core.relay;


import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.LaunchTarget;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.SuspendSupport;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 免解中继核心：按收到的隐式 Intent，在凚的冻结名单里找能接的应用，
 * 解冻后把原 Intent 转发过去。
 *
 * <p>被 disable-user 冻结的应用在普通 PackageManager 查询里完全不可见，
 * 所以这里跟 AppGate 中继器同思路：用 AssetManager 直接加载目标 APK 的
 * AndroidManifest.xml，解析 activity / intent-filter 后按系统规则匹配。
 */
public final class RelayEngine {

    private RelayEngine() {
    }

    public static final class Target {
        public final String pkg;
        public final String activityLabel;
        public final String appLabel;
        public final Drawable icon;
        public final int userId;
        public final boolean hidden;

        Target(String pkg, String activityLabel, String appLabel, Drawable icon,
               int userId, boolean hidden) {
            this.pkg = pkg;
            this.activityLabel = activityLabel;
            this.appLabel = appLabel;
            this.icon = icon;
            this.userId = userId;
            this.hidden = hidden;
        }
    }

    /** 隐藏 API 豁免只做一次。 */
    private static volatile boolean hiddenExempted;

    private static void exemptHiddenApi() {
        if (hiddenExempted) return;
        synchronized (RelayEngine.class) {
            if (hiddenExempted) return;
            try {
                HiddenApiBypass.setHiddenApiExemptions("L");
                hiddenExempted = true;
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 在冻结名单里匹配当前 Intent 能被谁处理。
     * 只查主用户（0）；分身键先跳过，避免把 Intent 误投到主用户或丢 extras。
     */
    public static List<Target> findTargets(Context c, Intent incoming) {
        List<Target> out = new ArrayList<>();
        if (c == null || incoming == null || incoming.getAction() == null) {
            return out;
        }
        Set<String> keys = new HashSet<>();
        try {
            Set<String> stored = FreezeListStore.keys(c);
            if (stored != null) keys.addAll(stored);
        } catch (Throwable ignored) {
            return out;
        }
        Set<String> pkgs = new HashSet<>();
        try {
            for (String k : FreezeListStore.keys(c)) {
                addMainUserPkg(k, pkgs);
            }
        } catch (Throwable ignored) {
            // 冻结名单读不到时，仍允许继续合并隐藏台账
        }
        try {
            for (String k : HideSupport.hiddenIntentKeys(c)) {
                addMainUserPkg(k, pkgs);
            }
        } catch (Throwable ignored) {
            // 隐藏台账读不到时退回只按冻结名单匹配
        }
        pkgs.remove(c.getPackageName());
        if (pkgs.isEmpty()) {
            return out;
        }

        PackageManager pm = c.getPackageManager();
        String action = incoming.getAction();
        String type = incoming.getType();
        if (type == null) {
            try {
                type = incoming.resolveType(c.getContentResolver());
            } catch (Throwable ignored) {
            }
        }
        Uri data = incoming.getData();
        String scheme = data != null ? data.getScheme() : null;
        Set<String> categories = incoming.getCategories();

        for (String pkg : pkgs) {
            try {
                boolean hidden;
                try {
                    hidden = Boolean.TRUE.equals(HideSupport.hiddenOne(c, pkg, 0));
                } catch (Throwable ignored) {
                    hidden = false;
                }
                boolean suspendedCached = SuspendSupport.cached(c).contains(pkg);
                if (LaunchTarget.enabled(c, pkg) && !hidden && !suspendedCached) {
                    continue;
                }
                ApplicationInfo ai = pm.getApplicationInfo(pkg,
                        PackageManager.MATCH_DISABLED_COMPONENTS
                                | PackageManager.MATCH_UNINSTALLED_PACKAGES);
                String sourceDir = ai.sourceDir;
                if (sourceDir == null || sourceDir.isEmpty()) continue;
                String actLabel = matchApk(c, sourceDir, action, type, scheme, data, categories);
                if (actLabel == null) continue;
                String appLabel = pkg;
                try {
                    CharSequence l = ai.loadLabel(pm);
                    if (l != null && l.toString().trim().length() > 0) appLabel = l.toString().trim();
                } catch (Throwable ignored) {
                }
                Drawable icon = null;
                try {
                    icon = pm.getApplicationIcon(ai);
                } catch (Throwable ignored) {
                }
                out.add(new Target(pkg, actLabel, appLabel, icon, 0, hidden));
            } catch (Throwable t) {
                // 单个应用解析失败不影响其他候选
            }
        }
        out.sort((a, b) -> {
            int cmp = a.appLabel.compareToIgnoreCase(b.appLabel);
            return cmp != 0 ? cmp : a.pkg.compareToIgnoreCase(b.pkg);
        });
        return out;
    }

    private static void addMainUserPkg(String key, Set<String> pkgs) {
        if (key == null || key.isEmpty()) return;
        int at = key.indexOf('@');
        if (at < 0) {
            pkgs.add(key);
        } else if ("0".equals(key.substring(at + 1))) {
            pkgs.add(key.substring(0, at));
        }
    }

    /**
     * 解析 APK 里的 AndroidManifest.xml，返回第一条能接该 Intent 的 activity/alias 名称；
     * 没有匹配返回 null。匹配逻辑走系统 {@link IntentFilter#match}，避免自己重写规则。
     */
    private static String matchApk(Context c, String sourceDir, String action, String type,
            String scheme, Uri data, Set<String> categories) {
        XmlResourceParser parser = null;
        AssetManager am = null;
        try {
            exemptHiddenApi();
            am = AssetManager.class.getDeclaredConstructor().newInstance();
            Method addAssetPath = AssetManager.class.getDeclaredMethod("addAssetPath", String.class);
            addAssetPath.setAccessible(true);
            Object cookieObj = addAssetPath.invoke(am, sourceDir);
            int cookie = cookieObj instanceof Integer ? (Integer) cookieObj : 0;
            if (cookie == 0) return null;
            parser = am.openXmlResourceParser(cookie, "AndroidManifest.xml");

            String pendingLabel = null;
            boolean inActivity = false;
            boolean actExported = true;
            boolean actEnabled = true;
            String actPermission = null;
            boolean actHasFilter = false;
            IntentFilter curFilter = null;
            List<String> dataSchemes = new ArrayList<>();
            List<String> dataHosts = new ArrayList<>();
            List<String> dataPorts = new ArrayList<>();
            List<String> dataPaths = new ArrayList<>();
            List<String> dataPathPrefixes = new ArrayList<>();
            List<String> dataPathPatterns = new ArrayList<>();
            List<String> dataMimeTypes = new ArrayList<>();
            List<IntentFilter> activityFilters = null;

            int event = parser.getEventType();
            while (event != XmlResourceParser.END_DOCUMENT) {
                if (event == XmlResourceParser.START_TAG) {
                    String tag = parser.getName();
                    if ("activity".equals(tag) || "activity-alias".equals(tag)) {
                        inActivity = true;
                        actHasFilter = false;
                        actPermission = attr(parser, "permission");
                        String exp = attr(parser, "exported");
                        // 旧目标（targetSdk<31）省略 exported 且带 intent-filter 时默认可导出；
                        // 新目标必须显式写，未写按旧规则处理不会误伤。
                        actExported = exp != null ? parseBool(exp) : true;
                        String en = attr(parser, "enabled");
                        actEnabled = en == null || parseBool(en);
                        String label = attr(parser, "label");
                        pendingLabel = label != null && !label.startsWith("@") ? label : null;
                        activityFilters = new ArrayList<>();
                    } else if (inActivity && "intent-filter".equals(tag)) {
                        actHasFilter = true;
                        curFilter = new IntentFilter();
                        dataSchemes.clear();
                        dataHosts.clear();
                        dataPorts.clear();
                        dataPaths.clear();
                        dataPathPrefixes.clear();
                        dataPathPatterns.clear();
                        dataMimeTypes.clear();
                    } else if (curFilter != null && "action".equals(tag)) {
                        String n = attr(parser, "name");
                        if (n != null) curFilter.addAction(n);
                    } else if (curFilter != null && "category".equals(tag)) {
                        String n = attr(parser, "name");
                        if (n != null) curFilter.addCategory(n);
                    } else if (curFilter != null && "data".equals(tag)) {
                        String s = attr(parser, "scheme");
                        if (s != null) dataSchemes.add(s);
                        String h = attr(parser, "host");
                        if (h != null) dataHosts.add(h);
                        String port = attr(parser, "port");
                        if (port != null) dataPorts.add(port);
                        String p = attr(parser, "path");
                        if (p != null) dataPaths.add(p);
                        String pp = attr(parser, "pathPrefix");
                        if (pp != null) dataPathPrefixes.add(pp);
                        String pg = attr(parser, "pathPattern");
                        if (pg != null) dataPathPatterns.add(pg);
                        String m = attr(parser, "mimeType");
                        if (m != null) dataMimeTypes.add(m);
                    }
                } else if (event == XmlResourceParser.END_TAG) {
                    String tag = parser.getName();
                    if ("intent-filter".equals(tag) && curFilter != null) {
                        for (String s : dataSchemes) {
                            try { curFilter.addDataScheme(s); } catch (Throwable ignored) {}
                        }
                        for (int i = 0; i < dataHosts.size(); i++) {
                            String port = i < dataPorts.size() ? dataPorts.get(i) : null;
                            try { curFilter.addDataAuthority(dataHosts.get(i), port); } catch (Throwable ignored) {}
                        }
                        for (String p : dataPaths) {
                            try { curFilter.addDataPath(p, 0); } catch (Throwable ignored) {}
                        }
                        for (String p : dataPathPrefixes) {
                            try { curFilter.addDataPath(p, 1); } catch (Throwable ignored) {}
                        }
                        for (String p : dataPathPatterns) {
                            try { curFilter.addDataPath(p, 2); } catch (Throwable ignored) {}
                        }
                        for (String m : dataMimeTypes) {
                            try { curFilter.addDataType(m); } catch (Throwable ignored) {}
                        }
                        if (activityFilters != null) activityFilters.add(curFilter);
                        curFilter = null;
                    } else if ("activity".equals(tag) || "activity-alias".equals(tag)) {
                        if (inActivity && actEnabled && actExported
                                && actHasFilter
                                && permissionOk(c, actPermission)
                                && activityFilters != null) {
                            if (matchesAny(activityFilters, action, type, scheme, data, categories)) {
                                return pendingLabel != null ? pendingLabel : "";
                            }
                        }
                        inActivity = false;
                        actHasFilter = false;
                        activityFilters = null;
                        pendingLabel = null;
                    }
                }
                event = parser.next();
            }
        } catch (Throwable t) {
            // 单个 APK 解析失败按不匹配处理
        } finally {
            if (parser != null) {
                try { parser.close(); } catch (Throwable ignored) {}
            }
            if (am != null) {
                try {
                    Method close = AssetManager.class.getMethod("close");
                    close.invoke(am);
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static boolean permissionOk(Context c, String permission) {
        if (permission == null || permission.isEmpty()) return true;
        try {
            return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean matchesAny(List<IntentFilter> filters, String action, String type,
            String scheme, Uri data, Set<String> categories) {
        if (filters == null) return false;
        for (IntentFilter f : filters) {
            try {
                if (!f.hasCategory(Intent.CATEGORY_DEFAULT)) continue;
                // 系统隐式启动时若 Intent 没带 category，会以 DEFAULT 匹配；这里沿用同样口径。
                if (f.match(action, type, scheme, data, categories, "JinRelay") >= 0) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static String attr(XmlResourceParser p, String wanted) {
        try {
            int n = p.getAttributeCount();
            for (int i = 0; i < n; i++) {
                String name = p.getAttributeName(i);
                if (name == null) continue;
                int colon = name.indexOf(':');
                if (colon >= 0) name = name.substring(colon + 1);
                if (wanted.equals(name)) {
                    return p.getAttributeValue(i);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean parseBool(String s) {
        if (s == null) return false;
        String v = s.trim();
        return "true".equalsIgnoreCase(v) || "1".equals(v) || "0xffffffff".equals(v);
    }

    public static boolean needsThaw(Context c, Target t) {
        if (t == null) return false;
        try {
            if (!LaunchTarget.enabled(c, t.pkg)) return true;
        } catch (Throwable ignored) {
        }
        try {
            return SuspendSupport.cached(c).contains(t.pkg);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * 解冻目标应用，等待它重新可启动。
     * 返回 null 表示成功，否则返回给用户看的错误文案。
     */
    public static String thaw(Context c, Target t) {
        if (t == null) return "目标应用不存在";
        if (DhizukuGate.only(c)) {
            SuspendSupport.unsuspend(t.pkg, t.userId);
        } else {
            SuspendSupport.unsuspend(t.pkg, t.userId);
            PrivShell.Result r = PrivShell.exec(
                    "pm enable --user " + t.userId + " " + t.pkg, 30);
            if (r != null && r.timeout) {
                return "解冻超时，请检查 Shizuku 是否在运行";
            }
            if (r != null && r.code != 0 && !LaunchTarget.enabled(c, t.pkg)) {
                String out = r.out == null ? "" : r.out.trim();
                return "解冻失败" + (out.isEmpty() ? "" : "：" + out);
            }
        }
        for (int i = 0; i < 15 && !LaunchTarget.enabled(c, t.pkg); i++) {
            SystemClock.sleep(120);
        }
        if (!LaunchTarget.enabled(c, t.pkg)) {
            return "解冻超时，请稍后重试";
        }
        if (t.hidden) {
            try {
                HideSupport.unhideForLaunch(c, t.pkg, t.userId);
            } catch (Throwable ignored) {
                // 临时取消隐藏失败不阻断转发：目标仍可能被系统按包名拉起
            }
        }
        return null;
    }

    /** 按原 Intent 造一份转发给目标包的 Intent：清组件/选择器，保留 action/data/type/extras。 */
    public static Intent buildForwardIntent(Intent incoming, Target t) {
        Intent out = new Intent(incoming);
        out.setComponent(null);
        out.setSelector(null);
        out.setPackage(t.pkg);
        out.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return out;
    }

    /** 把分享进来的 content:// 等 URI 授权转给目标包，避免对方打不开附件。 */
    public static void grantUriPermissions(Context c, Intent out, String targetPkg) {
        if (c == null || out == null || targetPkg == null) return;
        int grant = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        try {
            Uri data = out.getData();
            if (data != null) c.grantUriPermission(targetPkg, data, grant);
            ClipData clip = out.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null) c.grantUriPermission(targetPkg, u, grant);
                }
            }
            Bundle extras = out.getExtras();
            Object stream = extras == null ? null : extras.get(Intent.EXTRA_STREAM);
            if (stream instanceof Uri) {
                c.grantUriPermission(targetPkg, (Uri) stream, grant);
            } else if (stream instanceof ArrayList) {
                for (Object o : (ArrayList<?>) stream) {
                    if (o instanceof Uri) c.grantUriPermission(targetPkg, (Uri) o, grant);
                }
            }
        } catch (Throwable ignored) {
        }
        out.addFlags(grant);
    }
}