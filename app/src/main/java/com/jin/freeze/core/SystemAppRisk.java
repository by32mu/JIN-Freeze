package com.jin.freeze.core;

import android.content.Context;
import android.content.res.AssetManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;

/**
 * 凚系统应用风险库。
 *
 * <p>数据源为 APK 内置的 {@code assets/system_app_risk.json}：
 * 由凚自己的全量风险表与核心保护覆盖表生成；不联网。
 * 只在「选择应用」列表模式下读取并驻留内存，首次加载放在现有后台线程执行。
 */
public final class SystemAppRisk {

    public static final int UNKNOWN = -1;
    public static final int SAFE = 0;
    public static final int MINOR = 1;
    public static final int CAUTION = 2;
    public static final int DANGER = 3;

    private static final String ASSET = "system_app_risk.json";

    private static volatile boolean sLoaded;
    private static volatile HashMap<String, Integer> sItems;

    private SystemAppRisk() {
    }

    /** 在后台线程调用：读取离线风险表并驻留内存；已加载时直接返回。 */
    public static void load(Context context) {
        if (sLoaded || context == null) {
            return;
        }
        synchronized (SystemAppRisk.class) {
            if (sLoaded) {
                return;
            }
            HashMap<String, Integer> map = new HashMap<>();
            InputStream in = null;
            try {
                AssetManager am = context.getApplicationContext().getAssets();
                in = am.open(ASSET);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                }
                JSONObject root = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
                JSONObject items = root.optJSONObject("items");
                if (items != null) {
                    Iterator<String> it = items.keys();
                    while (it.hasNext()) {
                        String pkg = it.next();
                        int level = items.optInt(pkg, UNKNOWN);
                        if (level >= SAFE && level <= DANGER) {
                            map.put(pkg, level);
                        }
                    }
                }
                sItems = map;
                sLoaded = true;
            } catch (Throwable ignored) {
                // 数据文件异常时退化为空表：系统应用统一按「未知」处理并触发二次确认
                sItems = new HashMap<>();
                sLoaded = true;
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    public static boolean isLoaded() {
        return sLoaded;
    }

    /** 未加载、未收录或包名为空都归为未知。 */
    public static int levelOf(Context context, String pkg) {
        if (!sLoaded || pkg == null || pkg.isEmpty()) {
            return UNKNOWN;
        }
        Integer level = sItems == null ? null : sItems.get(pkg);
        return level == null ? UNKNOWN : level;
    }

    public static String label(int level) {
        switch (level) {
            case SAFE:
                return "安全";
            case MINOR:
                return "次要";
            case CAUTION:
                return "谨慎";
            case DANGER:
                return "危险";
            default:
                return "未知";
        }
    }

    /** 二次确认只拦截「谨慎、危险、未知」三档。 */
    public static boolean needsConfirm(int level) {
        return level == CAUTION || level == DANGER || level == UNKNOWN;
    }

    public static String confirmText(int level) {
        switch (level) {
            case CAUTION:
                return "该应用标记为「谨慎」：压制后可能影响常用或重要功能，是否继续选择？";
            case DANGER:
                return "该应用标记为「危险」：压制后可能破坏系统关键部分，存在卡开机风险，是否仍要选择？";
            default:
                return "该应用标记为「未知」：暂无该组件的风险数据，不代表可以安全压制，是否仍要选择？";
        }
    }

    /** 点击胶囊标签时展示该等级的作用说明。 */
    public static String explainText(int level) {
        switch (level) {
            case SAFE:
                return "安全：非关键组件，压制后基本不影响系统，但也需要小心操作。";
            case MINOR:
                return "去掉一些功能，通常不影响系统稳定性，但也需要小心操作。";
            case CAUTION:
                return "谨慎：压制后可能影响常用或重要功能，选择时会二次确认。";
            case DANGER:
                return "危险：压制后可能破坏系统关键部分，存在卡开机风险，选择时会二次确认。";
            default:
                return "未知：暂无该组件的风险数据，不代表可以安全压制，选择时会二次确认。";
        }
    }
}
