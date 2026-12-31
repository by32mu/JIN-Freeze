package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.xposed.hook.QueryShield;
import com.jin.freeze.xposed.runtime.JinFreeze;
import com.jin.freeze.xposed.runtime.JinHookConfig;

import com.jin.freeze.core.lsp.LspStatus;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.jin.freeze.R;
import com.jin.freeze.JinApp;
import com.jin.freeze.core.AppIconCache;
import com.jin.freeze.core.ChannelGuard;
import com.jin.freeze.core.dhizuku.DhizukuGate;
import com.jin.freeze.core.FreezeListStore;
import com.jin.freeze.core.HideSupport;
import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.shizuku.ShizukuGate;
import com.jin.freeze.core.shizuku.ShizukuLite;
import com.jin.freeze.core.SuspendSupport;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.lsp.tomb.TombCapability;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import com.jin.freeze.core.auth.root.RootFastLite;

final class AboutUpdateController {
    private final FreezeListActivity __jinHost;
    AboutUpdateController(FreezeListActivity __jinHost) {
        this.__jinHost = __jinHost;
    }
    static String diagValueText(String key, Object v) {
        if (v == null) {
            return "null";
        }
        if (FreezeListActivity.KEY_DIAG_HIST.equals(key)) {
            return "（操作流水见 freeze_actions.txt）";
        }
        if (v instanceof Set) {
            return ((Set<?>) v).size() + " 项（内容略）";
        }
        if (!(v instanceof String)) {
            return String.valueOf(v);
        }
        String s = (String) v;
        if (FreezeListActivity.KEY_ORDER.equals(key) || FreezeListActivity.KEY_CUSTOM.equals(key)) {
            return FreezeListActivity.nonEmptyLines(s) + " 行（内容略）";
        }
        if (FreezeListActivity.KEY_SUB_PAIRS.equals(key)) {
            return FreezeListActivity.nonEmptyLines(s) + " 组（内容略）";
        }
        if (FreezeListActivity.KEY_APP_TABS.equals(key) || FreezeListActivity.KEY_TABS.equals(key) || FreezeListActivity.KEY_APP_NAMES.equals(key)) {
            return FreezeListActivity.diagJsonCount(s);
        }
        String masked = FreezeListActivity.maskPackageTokens(s);
        return masked.length() > 400 ? masked.substring(0, 400) + "…（截断）" : masked;
    }

    void diagOneSetting(StringBuilder sb, String ns, String key) {
        String v;
        try {
            if ("system".equals(ns)) {
                v = Settings.System.getString(__jinHost.getContentResolver(), key);
            } else if ("secure".equals(ns)) {
                v = Settings.Secure.getString(__jinHost.getContentResolver(), key);
            } else {
                v = Settings.Global.getString(__jinHost.getContentResolver(), key);
            }
        } catch (Throwable t) {
            v = "读取失败: " + t;
        }
        sb.append(ns).append('.').append(key).append(" = ")
                .append(v == null ? "（未设置）" : v).append('\n');
    }

    void decorateAboutEntries(LinearLayout[] entries) {
        // 关于七行不要行尾 ›（2026-12-13 21:58 用户口径）：撤掉 ok_row_arrow 标记，
        // 走普通 ok_row，okDotRowsIn 会把箭头删掉
        for (LinearLayout r : entries) {
            if (r != null) {
                r.setTag("ok_row");
            }
        }

        // 关于子页行距与个性设置子页一致（2026-12-13 21:33 用户口径 98px）：
        // 这七行原本停在 okRow 的 9dp 上下内边距，这里收成 7dp，行高 111 → 98px
        for (LinearLayout r : entries) {
            __jinHost.okRowSpacing98(r);
        }
    }

    static String diagJsonCount(String s) {
        try {
            if (s.trim().startsWith("[")) {
                return "JSON 数组 " + new JSONArray(s).length() + " 项（内容略）";
            }
            return "JSON 对象 " + new JSONObject(s).length() + " 个键（内容略）";
        } catch (Exception e) {
            return "JSON 解析失败（" + s.length() + " 字符）";
        }
    }

    boolean channelFrozeAsSuspend(String channel) {
        return ChannelGuard.DHIZUKU.equals(channel)
                || (__jinHost.keepLauncherIcon
                && (ChannelGuard.ROOT.equals(channel) || ChannelGuard.SHIZUKU.equals(channel)));
    }

    void updateSelectHint() {
        if (__jinHost.count != null && __jinHost.selectMode) {
            __jinHost.count.setText("多选模式：点图标选择，长按已选图标操作，返回退出");
        }
    }

    static void writeDiagFile(File f, String text) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        out.write((text == null ? "" : text).getBytes("UTF-8"));
        out.close();
    }

    static String cutDiagText(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() > max ? s.substring(0, max) + "\n…（已截断）" : s;
    }

    String appVersionName() {
        try {
            return __jinHost.getPackageManager().getPackageInfo(__jinHost.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    LinearLayout[] buildAboutAndOtherSection(LinearLayout box) {
        TextView backupOtherTitle = __jinHost.buildAboutSectionTitle();
        LinearLayout[] entries = __jinHost.buildAboutEntries();
        __jinHost.decorateAboutEntries(entries);
        __jinHost.addAboutCollapsibleGroup(box, backupOtherTitle, entries);
        return new LinearLayout[]{entries[7], entries[0], entries[4]};
    }

    void retryUpdateDownload(String url, String expectSha, String version) {
        if (url == null || url.isEmpty()) {
            // 连直链都没拿到，只能重新查一次 Release
            __jinHost.checkUpdate();
            return;
        }
        __jinHost.downloadAndInstallUpdate(url, expectSha, version);
    }

    void appendDiagStyleSummary(StringBuilder sb, int[] stats) {
        int same = stats[0], diff = stats[1], unknown = stats[2], gone = stats[3], idle = stats[4];
        sb.append("\n【3. 汇总】\n");
        sb.append("一致 ").append(same).append(" / 不一致 ").append(diff)
                .append(" / 未冻结 ").append(idle).append(" / 读取未知 ").append(unknown)
                .append(" / 未安装 ").append(gone).append('\n');
        sb.append("说明: 「未冻结」是解冻后保留的偏好，不算问题；\n");
        sb.append("      「不一致」若集中在暂停侧，多半是切暂停时 suspend 被 ROM 拒而应用仍是停用态。\n");
    }

    TextView buildAboutSectionTitle() {
        // 「其他」分区里的这一栏改名（2026-12-13 22:01 用户口径）
        TextView backupOtherTitle = new TextView(__jinHost);
        backupOtherTitle.setText("关于与更新");
        backupOtherTitle.setTextSize(12);
        backupOtherTitle.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        backupOtherTitle.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 4));
        return backupOtherTitle;
    }

    String aboutVersionText() {
        try {
            android.content.pm.PackageInfo pi = __jinHost.getPackageManager()
                    .getPackageInfo(__jinHost.getPackageName(), 0);
            long code = android.os.Build.VERSION.SDK_INT >= 28
                    ? pi.getLongVersionCode() : pi.versionCode;
            return "版本 " + pi.versionName + "（vc" + code + "）";
        } catch (PackageManager.NameNotFoundException e) {
            return "版本未知";
        }
    }

    String buildDiagLastPm() {
        String cmd = __jinHost.prefs().getString(__jinHost.KEY_DIAG_CMD, null);
        if (cmd == null || cmd.trim().isEmpty()) {
            return "还没有记录到冻结/解冻操作。\n"
                    + "在凚里冻结或解冻一个应用后，再来长按 logo 导出，就会包含命令与返回原文。\n";
        }
        long at = __jinHost.prefs().getLong(__jinHost.KEY_DIAG_AT, 0);
        return "时间: " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date(at)) + "\n\n命令:\n" + cmd + "\n\n返回:\n"
                + __jinHost.prefs().getString(__jinHost.KEY_DIAG_OUT, "");
    }

    static String authModeForChannel(String channel) {
        if (ChannelGuard.ROOT.equals(channel)) {
            return AuthMode.ROOT;
        }
        if (ChannelGuard.SHIZUKU.equals(channel)) {
            return AuthMode.SHIZUKU;
        }
        if (ChannelGuard.DHIZUKU.equals(channel)) {
            return AuthMode.DHIZUKU;
        }
        return null;
    }

    void updateDockBottomMargin() {
        if (__jinHost.dockHost == null || !(__jinHost.dockHost.getLayoutParams() instanceof FrameLayout.LayoutParams)) {
            return;
        }
        FrameLayout.LayoutParams lp =
                (FrameLayout.LayoutParams) __jinHost.dockHost.getLayoutParams();
        int margin = __jinHost.dockDefaultBottomMarginPx();
        if (lp.bottomMargin != margin) {
            lp.bottomMargin = margin;
            __jinHost.dockHost.setLayoutParams(lp);
        }
    }


    static int compareVersion(String a, String b) {
        String[] x = (a == null ? "" : a).split("[.-]");
        String[] y = (b == null ? "" : b).split("[.-]");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? FreezeListActivity.toInt(x[i]) : 0;
            int yi = i < y.length ? FreezeListActivity.toInt(y[i]) : 0;
            if (xi != yi) {
                return xi - yi;
            }
        }
        return 0;
    }

    void updateDockGestureExclusion() {
        if (__jinHost.dockToggle == null || android.os.Build.VERSION.SDK_INT < 29) {
            return;
        }
        int w = __jinHost.dockToggle.getWidth();
        int h = __jinHost.dockToggle.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        java.util.List<android.graphics.Rect> rects = new java.util.ArrayList<>(1);
        rects.add(new android.graphics.Rect(0, 0, w, h));
        __jinHost.dockToggle.setSystemGestureExclusionRects(rects);
    }

    void updateDockToggleDirectionIcon() {
        if (__jinHost.dockToggle == null) {
            return;
        }
        boolean leftSide = __jinHost.dockBallOnLeftSide(__jinHost.dockRootWidth());
        __jinHost.applyDockToggleStyle(leftSide);
        int arrowState = leftSide ? 1 : 0;
        if (__jinHost.dockToggleArrowState != arrowState) {
            __jinHost.dockToggleArrowState = arrowState;
            __jinHost.dockToggle.setImageResource(leftSide
                    ? R.drawable.ic_dock_arrow_right : R.drawable.ic_dock_arrow_left);
        }
    }

    void updateFabIcon() {
        if (__jinHost.freezeBtn instanceof android.widget.ImageButton) {
            // 解冻开锁动画期间不刷主按钮，避免被列表刷新（updateCount）换回雪花
            if (!__jinHost.unlockAnimActive) {
                ((android.widget.ImageButton) __jinHost.freezeBtn).setImageResource(__jinHost.keepLauncherIcon
                        ? R.drawable.ic_sc_fab_pause : R.drawable.ic_sc_fab_freeze);
            }
        }
        // 长按浮出的一键解冻：开锁里装当前方式的标识（暂停双杠 / 冻结雪花）
        if (__jinHost.unfreezeFab instanceof android.widget.ImageButton) {
            ((android.widget.ImageButton) __jinHost.unfreezeFab).setImageResource(__jinHost.keepLauncherIcon
                    ? R.drawable.ic_sc_unlock_pause : R.drawable.ic_sc_unlock_snow);
        }
    }

    String buildDiagPrefs() {
        StringBuilder sb = new StringBuilder();
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');
        sb.append("偏好文件: ").append(__jinHost.PREFS).append(".xml\n");
        sb.append("说明: 名单/分组/白名单/关联等只记数量；其余字符串里的包名替换为短哈希。\n");
        sb.append("不收集: 账号、IMEI、手机号、完整应用名单原文、通讯录权限。\n\n");
        Map<String, ?> all = __jinHost.prefs().getAll();
        List<String> keys = new ArrayList<>(all.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            sb.append(key).append(" = ").append(__jinHost.diagValueText(key, all.get(key))).append('\n');
        }
        if (keys.isEmpty()) {
            sb.append("（没有任何偏好）\n");
        }
        return sb.toString();
    }

    void updateCount(List<FreezeListActivity.Item> shown) {
        boolean empty = shown.isEmpty();
        if (__jinHost.count != null) {
            Object[] __autoOut_autoOpt721_2 = new Object[1];
            __jinHost.autoOpt721_2(empty, shown, __autoOut_autoOpt721_2);
            String hint = (String) __autoOut_autoOpt721_2[0];
            __jinHost.count.setText(hint == null ? "" : hint);
            __jinHost.count.setVisibility(hint == null ? View.GONE : View.VISIBLE);
        }
        // 只有「进行中」才压到 40%；解冻完成/空列表都保持不透明（用户 2026-12-12：
        // 解冻完成后直接显示不透明的冻结标识，不要先淡一下再亮）
        __jinHost.freezeBtn.setAlpha(__jinHost.working ? 0.4f : 1f);
        // 图标跟随当前方式：暂停 → 双杠，冻结 → 雪花
        __jinHost.updateFabIcon();
        // 空列表也保持可用：长按仍要能触发一键解冻图标，点击在监听里拦掉
        __jinHost.freezeBtn.setEnabled(!__jinHost.working);
        // 典藏副标题跟着列表数据实时刷新
        __jinHost.updateDianzangSubtitle();
    }

    static void zipDiagDir(File dir, File zip) throws IOException {
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip));
        File[] files = dir.listFiles();
        if (files != null) {
            Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
            byte[] buf = new byte[8192];
            for (File f : files) {
                if (!f.isFile()) {
                    continue;
                }
                zos.putNextEntry(new ZipEntry(f.getName()));
                FileInputStream in = new FileInputStream(f);
                int n;
                while ((n = in.read(buf)) > 0) {
                    zos.write(buf, 0, n);
                }
                in.close();
                zos.closeEntry();
            }
        }
        zos.close();
    }

    void appendDiagDefaultHome(StringBuilder sb, PackageManager pm) {
        sb.append("[默认桌面]\n");
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = pm.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null) {
                String lp = ri.activityInfo.packageName;
                sb.append("包名: ").append(lp).append('\n');
                sb.append("入口: ").append(ri.activityInfo.name).append('\n');
                try {
                    PackageInfo pi = pm.getPackageInfo(lp, 0);
                    long code = Build.VERSION.SDK_INT >= 28
                            ? pi.getLongVersionCode() : pi.versionCode;
                    sb.append("版本: ").append(pi.versionName)
                            .append("（vc").append(code).append("）\n");
                } catch (Throwable ignored) {
                    sb.append("版本: 读取失败\n");
                }
            } else {
                sb.append("无法解析默认桌面\n");
            }
        } catch (Throwable t) {
            sb.append("读取失败: ").append(t).append('\n');
        }
    }

    void showChannelChangeTip(String before, String now) {
        if (__jinHost.isFinishing() || __jinHost.isDestroyed()
                || (__jinHost.privDialog != null && __jinHost.privDialog.isShowing())) {
            return;
        }
        // 「授权方式」选择器还开着（切完通道又点回「当前权限」）：先把它收掉再弹提示，
        // 否则会出现两个弹窗叠在一起（用户 15:36「存在两个页面」）。
        if (__jinHost.authModeDialog != null && __jinHost.authModeDialog.isShowing()) {
            __jinHost.authModeDialog.dismiss();
            __jinHost.authModeDialog = null;
            __jinHost.main.postDelayed(() -> __jinHost.showChannelChangeTip(before, now), 180);
            return;
        }
        // 提示自己也不能叠：连续切两次通道时，把上一条先收掉再弹新的
        if (__jinHost.channelTipDialog != null && __jinHost.channelTipDialog.isShowing()) {
            __jinHost.channelTipDialog.dismiss();
            __jinHost.channelTipDialog = null;
        }
        Object[] __autoOut_autoOpt684_0 = new Object[3];
        __jinHost.autoOpt684_0(before, now, __autoOut_autoOpt684_0);
        LinearLayout card = (LinearLayout) __autoOut_autoOpt684_0[0];
        TextView body = (TextView) __autoOut_autoOpt684_0[1];
        boolean oldPause = ((Boolean) __autoOut_autoOpt684_0[2]).booleanValue();
        __jinHost.autoOpt723_1(before, body, card, oldPause);
    }

    static boolean writeDiagIcon(File dir, String name, Drawable d) {
        if (d == null) {
            return false;
        }
        FileOutputStream out = null;
        try {
            Bitmap bmp = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            d.setBounds(0, 0, 192, 192);
            d.draw(canvas);
            out = new FileOutputStream(new File(dir, name));
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            bmp.recycle();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            try {
                if (out != null) {
                    out.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    void addAboutIdentity(LinearLayout card) {
        ImageView icon = new ImageView(__jinHost);
        __jinHost.autoOpt666_2(icon);
        Object[] __autoOut_autoOpt701_4 = new Object[1];
        __jinHost.autoOpt701_4(card, icon, __autoOut_autoOpt701_4);
        TextView version = (TextView) __autoOut_autoOpt701_4[0];
        version.setPadding(0, Ui.dp(__jinHost, 2), 0, 0);
        card.addView(version);

        TextView developer = Ui.text(__jinHost, "酷安@大火", 12, Ui.TEXT_SECONDARY, false);
        developer.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        developer.setGravity(Gravity.CENTER);
        developer.setPadding(0, Ui.dp(__jinHost, 4), 0, 0);
        // 2026-12-08 用户要求：颜色不变，点击跳转酷安个人主页
        developer.setOnClickListener(v -> __jinHost.openExternal(__jinHost.COOLAPK_USER_URL));
        card.addView(developer);

        TextView intro = Ui.text(__jinHost,
                "集百家之长，合凚之美\n做最人性化的应用管控工具",
                13, Ui.TEXT_PRIMARY, true);
        intro.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        intro.setGravity(Gravity.CENTER);
        intro.setLineSpacing(Ui.dp(__jinHost, 4), 1f);
        intro.setPadding(0, Ui.dp(__jinHost, 4), 0, 0);
        card.addView(intro);
    }

    void updateDianzangSubtitle() {
        if (!__jinHost.dianzangStyle()) {
            return;
        }
        TextView sub = __jinHost.findViewById(R.id.dianzang_subtitle);
        if (sub == null) {
            return;
        }
        Object[] __autoOut_autoOpt727_2 = new Object[1];
        __jinHost.autoOpt727_2(sub, __autoOut_autoOpt727_2);
        FreezeListActivity.DianzangSubtitleParts parts = (FreezeListActivity.DianzangSubtitleParts) __autoOut_autoOpt727_2[0];
        if (parts.showPlanIcon) {
            sub.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
            sub.setHighlightColor(android.graphics.Color.TRANSPARENT);
        } else {
            sub.setMovementMethod(null);
        }

        // 副标题不再拼提示文字（用户 19:26 否定了同一行文字形式）：
        // 黄 / 红点改为从状态点下方弹出小胶囊浮层，只写没到位的通道。
        if (parts.plainDot) {
            __jinHost.dismissServiceHintPopupByCode();
        } else {
            __jinHost.maybeShowServiceHint(parts.dotColor, sub, parts.dotAt);
        }
    }

    void checkDiagSuspendedSample(String key, PackageManager pm, List<String[]> rows, StringBuilder sh) {
        String pkg = __jinHost.packagePart(key);
        int uid = __jinHost.userIdPart(key);
        boolean disabled;
        boolean suspended = false;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            disabled = !ai.enabled;
            if (uid == 0) {
                try {
                    suspended = pm.isPackageSuspended(pkg);
                } catch (Throwable ignore) {
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        if (uid != 0) {
            // 分身：主用户里的同名包可能还是启用的，分身自己却已停用。
            // 本地查不到分身状态，一律收进样本，让下面的 --user 查询说话。
            disabled = true;
        }
        if (!disabled && !suspended) {
            return;
        }
        __jinHost.autoOpt709_0(disabled, key, pkg, pm, rows, sh, suspended, uid);
    }

    void appendDiagCommonIcons(StringBuilder sb, File dir, PackageManager pm) {
        // 常见应用抽查：名单里恰好都是冷门包时，用来证明解析链本身没问题
        sb.append("\n[常见应用主题图标抽查]\n");
        sb.append("文件命名: common_<包名>_theme.png / common_<包名>_system.png\n");
        String[][] common = {
                {"com.tencent.mm", "微信"},
                {"com.eg.android.AlipayGphone", "支付宝"},
                {"com.taobao.taobao", "淘宝"},
                {"com.jingdong.app.mall", "京东"},
                {"com.dianping.v1", "大众点评"},
                {"com.sankuai.meituan", "美团"},
                {"com.xingin.xhs", "小红书"}
        };
        int commonHit = 0;
        for (String[] cp : common) {
            String cpkg = cp[0];
            try {
                pm.getPackageInfo(cpkg, 0);
            } catch (Throwable notInstalled) {
                continue;
            }
            commonHit++;
            __jinHost.autoOpt694_3(cp, cpkg, dir, pm, sb);
        }
        if (commonHit == 0) {
            sb.append("（这些常见应用都没有安装）\n");
        }
    }

    String buildDiagThemeIcon(File dir) {
        StringBuilder sb = new StringBuilder();
        PackageManager pm = __jinHost.getPackageManager();
        sb.append("凚 主题图标诊断\n==========\n\n");
        sb.append("用途: 判断其它 ROM 的主题图标能否被 LauncherApps 取到，便于适配。\n");
        sb.append("取图方式:\n");
        sb.append("  主题图标 = ① 系统图标包资源（icon_pack_name 的 appfilter.xml / allApps.xml）→\n");
        sb.append("             ② ColorOS UxIcon 缓存（/data/oplus/uxicons/{pkg}/）→\n");
        sb.append("             ③ 回落 LauncherApps.getActivityList(pkg, user).getIcon(0)\n");
        sb.append("  系统图标 = PackageManager.getApplicationIcon(pkg)\n");
        int mode = AppIconCache.getMode(__jinHost);
        sb.append("当前设置 = ").append(__jinHost.ICON_THEME_MODE_NAMES[
                mode >= 0 && mode < __jinHost.ICON_THEME_MODE_NAMES.length ? mode : 0]).append('\n');
        String sysPack = AppIconCache.systemIconPackName(__jinHost);
        String manualPack = AppIconCache.getIconPackOverride(__jinHost);
        String activePack = AppIconCache.activeIconPack(__jinHost);
        sb.append("系统图标包（icon_pack_name） = ")
                .append(sysPack == null ? "（未设置）" : sysPack).append('\n');
        sb.append("选取安装APK图标包 = ")
                .append(manualPack == null ? "（未指定，跟随系统）" : manualPack).append('\n');
        sb.append("实际生效图标包 = ")
                .append(activePack == null ? "（无，走 LauncherApps / UxIcon）" : activePack).append('\n');
        sb.append("[已装图标包（ADW / GO action 枚举）]\n");
        List<String[]> iconPacks = AppIconCache.listIconPacks(__jinHost);
        __jinHost.autoOpt658_0(iconPacks, pm, sb);
        __jinHost.autoOpt689_0(dir, pm, sb);
        sb.append("\n适配建议: 把本文件与 icon_*.png 一起发回；如方便再附桌面图标截图和主题名称。\n");
        return sb.toString();
    }

    void migrateUpdatedDefaults() {
        // 2.10.48 之前试做过「列表形态」（冻结列表每行一个应用），现已改成
        // 长按菜单自己的宫格/列表开关，旧键清掉避免留下没人读的垃圾
        if (__jinHost.prefs().contains("list_view")) {
            __jinHost.prefs().edit().remove("list_view").apply();
        }
        if (__jinHost.prefs().getBoolean("defaults_migrated_115", false)) {
            return;
        }
        SharedPreferences.Editor e = __jinHost.prefs().edit();
        // 老默认 40dp / 贴底 0dp，由「半屏初始化」从全屏设置抄过来的也算没动过
        if (__jinHost.prefs().getInt("panel_fab_size", -1) == 40) {
            e.putInt("panel_fab_size", __jinHost.PANEL_FAB_SIZE_DEFAULT);
        }
        if (__jinHost.prefs().getInt("panel_fab_dy", -1) == 0) {
            e.putInt("panel_fab_dy", __jinHost.PANEL_FAB_DY_DEFAULT);
        }
        // 「显示已冻结提示」「冻结后收起列表」老默认是关，改为开
        for (String k : new String[]{"show_frozen_toast", "panel_show_frozen_toast"}) {
            if (!__jinHost.prefs().getBoolean(k, true)) {
                e.putBoolean(k, true);
            }
        }
        for (String k : new String[]{"dismiss_after_freeze", "panel_dismiss_after_freeze"}) {
            if (!__jinHost.prefs().getBoolean(k, true)) {
                e.putBoolean(k, true);
            }
        }
        e.putBoolean("defaults_migrated_115", true).apply();
    }

    java.net.HttpURLConnection openUpdateConnection(String url) throws java.io.IOException {
        java.net.URL u = new java.net.URL(url);
        // Release 资产会 302 到 objects.githubusercontent.com，手动跟几跳
        for (int hop = 0; hop < 5; hop++) {
            java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            // 读超时给足：2 MB 在慢网下也别中途断
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "JinFreeze");
            c.setRequestProperty("Accept", "application/octet-stream");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303
                    || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                if (loc == null) {
                    c.disconnect();
                    throw new java.io.IOException("重定向地址为空");
                }
                c.disconnect();
                u = new java.net.URL(u, loc);
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new java.io.IOException("HTTP " + code);
            }
            return c;
        }
        throw new java.io.IOException("重定向次数过多");
    }

    void appendDiagThemePackages(StringBuilder sb, PackageManager pm) {
        sb.append("\n[桌面 / 主题 / 图标包相关应用]\n");
        try {
            List<PackageInfo> all = pm.getInstalledPackages(0);
            int n = 0;
            for (PackageInfo pi : all) {
                if (pi == null || pi.applicationInfo == null) {
                    continue;
                }
                String p = pi.packageName == null
                        ? "" : pi.packageName.toLowerCase(Locale.ROOT);
                if (!(p.contains("launcher") || p.contains("theme") || p.contains("icon")
                        || p.contains("wallpaper") || p.contains("overlay"))) {
                    continue;
                }
                long code = Build.VERSION.SDK_INT >= 28
                        ? pi.getLongVersionCode() : pi.versionCode;
                sb.append(pi.packageName).append(" | ")
                        .append(pi.applicationInfo.loadLabel(pm)).append(" | ")
                        .append(pi.versionName).append("（vc").append(code).append("）\n");
                if (++n >= 40) {
                    sb.append("…（已截断，共 ").append(all.size()).append(" 个安装包）\n");
                    break;
                }
            }
            if (n == 0) {
                sb.append("（没有匹配到桌面 / 主题 / 图标包）\n");
            }
        } catch (Throwable t) {
            sb.append("读取安装包失败: ").append(t).append('\n');
        }
    }

    Drawable diagThemedIcon(String pkg, int userId) {
        try {
            LauncherApps la = (LauncherApps) __jinHost.getSystemService(__jinHost.LAUNCHER_APPS_SERVICE);
            if (la == null) {
                return null;
            }
            android.os.UserHandle user;
            if (userId == 0) {
                user = android.os.Process.myUserHandle();
            } else {
                user = null;
                try {
                    java.lang.reflect.Method m =
                            android.os.UserHandle.class.getMethod("of", int.class);
                    user = (android.os.UserHandle) m.invoke(null, userId);
                } catch (Throwable ignored) {
                }
                if (user == null) {
                    return null;
                }
            }
            List<LauncherActivityInfo> list = la.getActivityList(pkg, user);
            if (list == null) {
                return null;
            }
            for (LauncherActivityInfo info : list) {
                if (info == null) {
                    continue;
                }
                Drawable d = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? info.getIcon(0)
                        : info.getIcon(__jinHost.getResources().getDisplayMetrics().densityDpi);
                if (d != null) {
                    return d;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    StringBuilder appendDiagSampleIcons(StringBuilder sb, File dir, PackageManager pm) {
        Object[] __autoOut_autoOpt683_2 = new Object[3];
        __jinHost.autoOpt683_2(sb, __autoOut_autoOpt683_2);
        List<FreezeListActivity.Item> snapshot = (List<FreezeListActivity.Item>) __autoOut_autoOpt683_2[0];
        int limit = ((Integer) __autoOut_autoOpt683_2[1]).intValue();
        StringBuilder allDiag = (StringBuilder) __autoOut_autoOpt683_2[2];
        for (int i = 0; i < limit; i++) {
            FreezeListActivity.Item it = snapshot.get(i);
            if (it == null || it.pkg == null) {
                continue;
            }
            String pkg = __jinHost.packagePart(it.pkg);
            String safe = it.pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
            // 每个包独立 startDiag / takeDiagLog
            AppIconCache.startDiag();
            Drawable theme = AppIconCache.loadThemed(__jinHost, pkg);
            if (theme == null) {
                theme = __jinHost.diagThemedIcon(pkg, it.userId);
            }
            String one = AppIconCache.takeDiagLog();
            allDiag.append("【").append(pkg).append(" ").append(it.label == null ? "" : it.label).append("】\n");
            if (one == null || one.trim().isEmpty()) {
                allDiag.append("  （本包未产生解析日志）\n");
            } else {
                allDiag.append(one);
            }
            allDiag.append("  UxIcon 缓存目录:\n")
                    .append(AppIconCache.uxIconDirDiag(pkg));
            Drawable system = null;
            try {
                system = pm.getApplicationIcon(pkg);
            } catch (Throwable ignored) {
            }
            boolean wroteTheme = __jinHost.writeDiagIcon(dir, "icon_" + safe + "_theme.png", theme);
            boolean wroteSystem = __jinHost.writeDiagIcon(dir, "icon_" + safe + "_system.png", system);
            sb.append("- ").append(it.pkg).append(" | ")
                    .append(it.label == null ? "" : it.label)
                    .append(" | 主题图标: ").append(wroteTheme ? "已导出" : "取不到")
                    .append(" | 系统图标: ").append(wroteSystem ? "已导出" : "取不到")
                    .append('\n');
        }
        return allDiag;
    }

    String buildDiagLastMigrate() {
        String raw = __jinHost.prefs().getString(__jinHost.KEY_DIAG_LAST_MIGRATE, "");
        StringBuilder sb = new StringBuilder();
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("\n【最近批量迁移（最多 5 次，最新在上）】\n");
        org.json.JSONArray arr = __jinHost.parseMigrateList(raw);
        if (arr.length() == 0) {
            sb.append("尚无记录（本版起每次迁移写一条；历史逐条命令见 freeze_actions.txt）\n");
            return sb.toString();
        }
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            sb.append(i == 0 ? "── #1 最近 ──\n" : "── #" + (i + 1) + " ──\n");
            sb.append("时间: ").append(o.optString("at", "?")).append('\n');
            sb.append("方向: ").append(o.optString("kind", "?")).append('\n');
            sb.append("候选: ").append(o.optInt("total", 0))
                    .append("，成功: ").append(o.optInt("done", 0))
                    .append("，失败: ").append(o.optInt("failed", 0))
                    .append("，系统接管: ").append(o.optInt("rom_locked", 0)).append('\n');
            sb.append("耗时: ").append(o.optLong("cost_ms", 0)).append(" ms\n");
            sb.append("结论: ").append(o.optString("note", "")).append('\n');
        }
        if (arr.length() >= 2) {
            sb.append("\n【简表（便于看趋势）】\n");
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                sb.append("#").append(i + 1).append(' ').append(o.optString("at", "?"))
                        .append(" | ").append(o.optString("kind", "?"))
                        .append(" | 成功 ").append(o.optInt("done", 0))
                        .append(" 失败 ").append(o.optInt("failed", 0))
                        .append(" 接管 ").append(o.optInt("rom_locked", 0))
                        .append(" | ").append(o.optLong("cost_ms", 0)).append(" ms\n");
            }
            sb.append("说明: 同一批应用反复失败=个体问题（禁停/有通知/分身）；\n");
            sb.append("      每次失败对象不同=通道问题（超时、批量 suspend 无返回）；\n");
            sb.append("      接管数逐次上涨=ROM 在逐步学习禁停；耗时逐次上涨=通道劣化。\n");
        }
        return sb.toString();
    }

    Bitmap decodeDonate() {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        return BitmapFactory.decodeResource(__jinHost.getResources(), R.drawable.donate_wx, o);
    }

    LinearLayout newCheckColumn() {
        LinearLayout col = __jinHost.createVerticalBox();
        int side = Ui.dp(__jinHost, 16);
        col.setPadding(side, Ui.dp(__jinHost, 2), side, Ui.dp(__jinHost, 4));
        return col;
    }

    void reopenInfoDialogAfterRecreate() {
        // 独立弹窗（关于凚 / 更新日志 / 致谢 / 备份 / 恢复）：重建后按原入口重开，
        // 等设置页那一帧先落定（这些卡片都挂在设置页之上），再叠回最上层
        if (__jinHost.infoDialogReopenKey != null) {
            final String key = __jinHost.infoDialogReopenKey;
            __jinHost.infoDialogReopenKey = null;
            __jinHost.getWindow().getDecorView().postDelayed(() -> {
                if (!__jinHost.isFinishing() && !__jinHost.isDestroyed() && __jinHost.infoDialog == null) {
                    __jinHost.reopenInfoDialog(key);
                }
            }, 120);
        }
    }

    void addThanksSection(LinearLayout card, String heading, String[][] rows) {
        TextView h = Ui.text(__jinHost, heading, 12, Ui.TEXT_SECONDARY, true);
        h.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        h.setPadding(0, Ui.dp(__jinHost, 20), 0, Ui.dp(__jinHost, 8));
        card.addView(h);
        for (String[] row : rows) {
            LinearLayout line = __jinHost.createHorizontalBox();
            line.setGravity(Gravity.CENTER_VERTICAL);
            __jinHost.autoOpt738_1(line, row);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(__jinHost, 8);
            card.addView(line, lp);
        }
    }

    String buildDiagFreezeState() {
        StringBuilder sb = new StringBuilder();
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');

        __jinHost.appendDiagFreezeSnapshot(sb);

        __jinHost.appendDiagHookConfig(sb);

        __jinHost.lspStatusController.appendDiagLspHeartbeat(sb);

        __jinHost.lspStatusController.appendDiagLspScope(sb);
        return sb.toString();
    }

    void reopenInfoDialog(String key) {
        if ("about".equals(key)) {
            __jinHost.showAboutDialog();
        } else if ("about_confirm".equals(key)) {
            // 首次引导「功能介绍」进来的关于凚：重建后仍是「确认」按钮
            __jinHost.showAboutDialog(true);
        } else if ("changelog".equals(key)) {
            __jinHost.showChangelogDialog();
        } else if ("thanks".equals(key)) {
            __jinHost.showThanksDialog();
        } else if ("backup".equals(key)) {
            __jinHost.showBackup();
        } else if ("restore".equals(key)) {
            __jinHost.showRestore();
        }
    }

    void trackInfoDialog(android.app.Dialog d, String key) {
        __jinHost.infoDialog = d;
        __jinHost.infoDialogKey = key;
        if (d == null) {
            return;
        }
        d.setOnDismissListener(x -> {
            if (__jinHost.infoDialog != d) {
                return;
            }
            // 切深浅色重建时系统会顺带 dismiss 掉这些 Dialog：这一下不算用户关掉了，
            // 记下 key 交给 onResume 按原入口重开
            if (__jinHost.isChangingConfigurations()) {
                __jinHost.infoDialogReopenKey = key;
                return;
            }
            __jinHost.infoDialog = null;
            __jinHost.infoDialogKey = null;
            __jinHost.infoDialogReopenKey = null;
        });
    }

    void showThanksDialog() {
        int pad = Ui.dp(__jinHost, 20);
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(pad, Ui.dp(__jinHost, 22), pad, Ui.dp(__jinHost, 8));

        TextView title = Ui.text(__jinHost, "致谢名单", 19, Ui.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        TextView subtitle = Ui.text(__jinHost, "愿你每一天都如你所愿", 12, Ui.TEXT_SECONDARY, false);
        subtitle.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        __jinHost.autoOpt652_0(card, subtitle);

        Object[] __autoOut_autoOpt716_4 = new Object[4];
        __jinHost.autoOpt716_4(__autoOut_autoOpt716_4);
        TextView close = (TextView) __autoOut_autoOpt716_4[0];
        int screenH = ((Integer) __autoOut_autoOpt716_4[1]).intValue();
        final int radiusPx = ((Integer) __autoOut_autoOpt716_4[2]).intValue();
        LinearLayout shell = (LinearLayout) __autoOut_autoOpt716_4[3];
        __jinHost.autoOpt657_3(radiusPx, shell);

        android.widget.ScrollView scroller = new android.widget.ScrollView(__jinHost);
        scroller.setFillViewport(false);
        scroller.addView(card);
        __jinHost.autoOpt678_1(close, screenH, scroller, shell);
    }

    void showDonateDialog() {
        int screenW = __jinHost.getResources().getDisplayMetrics().widthPixels;
        final int imgW = Math.round(screenW * 0.50f);
        int cardPad = Ui.dp(__jinHost, 14);

        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(cardPad, cardPad, cardPad, Ui.dp(__jinHost, 4));
        Ui.applyDialogBg(card);

        ImageView image = new ImageView(__jinHost);
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        Bitmap code = __jinHost.decodeDonate();
        __jinHost.autoOpt658_3(code, image, imgW);
        Object[] __autoOut_autoOpt727_4 = new Object[2];
        __jinHost.autoOpt727_4(card, image, imgW, __autoOut_autoOpt727_4);
        LinearLayout actions = (LinearLayout) __autoOut_autoOpt727_4[0];
        TextView cancel = (TextView) __autoOut_autoOpt727_4[1];
        Object[] __autoOut_autoOpt684_4 = new Object[2];
        __jinHost.autoOpt684_4(actions, cancel, card, __autoOut_autoOpt684_4);
        TextView save = (TextView) __autoOut_autoOpt684_4[0];
        final android.app.Dialog d = (android.app.Dialog) __autoOut_autoOpt684_4[1];
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(false);
        d.setContentView(card);
        android.view.Window w = d.getWindow();
        __jinHost.autoOpt654_2(cancel, cardPad, d, imgW, save, w);
    }

    String buildDiagActions() {
        StringBuilder sb = new StringBuilder();
        sb.append("最近操作流水（最多 50 条，新 → 旧）\n");
        sb.append("通道: 单次pm=pm disable-user/enable；单次暂停/降级暂停/批量暂停=pm suspend；\n");
        sb.append("      批量脚本=批量冻结/解冻脚本；隐藏:root / 隐藏:shizuku / 隐藏:dhizuku=隐藏通道。\n\n");
        JSONArray arr = null;
        try {
            arr = new JSONArray(__jinHost.prefs().getString(__jinHost.KEY_DIAG_HIST, "[]"));
        } catch (Exception ignored) {
        }
        boolean hasAppOps = arr != null && arr.length() > 0;
        if (!hasAppOps) {
            sb.append("（还没有手动操作记录）\n");
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        for (int i = 0; hasAppOps && i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            sb.append('#').append(i + 1).append("  ")
                    .append(fmt.format(new Date(o.optLong("t", 0))))
                    .append("  通道: ").append(o.optString("ch", "?"))
                    .append("  退出码: ").append(o.optInt("code", -1));
            if (o.optBoolean("to", false)) {
                sb.append("（超时）");
            }
            sb.append('\n').append("命令:\n").append(o.optString("cmd", "")).append('\n');
            String out = o.optString("out", "");
            if (!out.isEmpty()) {
                sb.append("返回:\n").append(out).append('\n');
            }
            sb.append('\n');
        }
        __jinHost.autoOpt685_0(sb);
        return sb.toString();
    }

    static String buildDiagReadme() {
        return "凚 诊断包\n"
                + "==========\n\n"
                + "内容：\n"
                + "1. device_info.txt   设备与 ROM（Build、屏幕、root/Shizuku/Dhizuku 通道、LSPosed、\n"
                + "                     专属 Shizuku 服务、桌面版本、getprop 节选）\n"
                + "2. prefs.txt         凚 版本与设置键值（名单只记数量，其它包名做短哈希）\n"
                + "3. logcat_5min.txt   最近 5 分钟 logcat；含 logcat --help 原文、\n"
                + "                     JinLockFreeze/JinSwipeFreeze/JinLite/JinPm/DoL 等专用 tag 摘要、完整尾部\n"
                + "4. last_pm.txt       最近一次冻结/解冻/隐藏的命令、返回与时间\n"
                + "5. freeze_state.txt  名单应用 enabled/suspended 快照、hook 配置文件真值与修改时间\n"
                + "                     （含 dol/silent_open/suspend/hidden）、\n"
                + "                     LSPosed 心跳、模块作用域是否含 android（系统框架）\n"
                + "6. hide_state.txt    隐藏通道（root/Shizuku-root/Dhizuku）、保护名单、\n"
                + "                     hide_keys 账本逐条：系统隐藏位、用户意图、enabled/suspended\n"
                + "7. freeze_actions.txt 最近 50 条手动冻结/解冻/暂停/隐藏流水（时间、通道、退出码、返回），\n"
                + "                     附 hook 侧自动冻结流水（锁屏/划卡，每次批量 1 行汇总 + 失败明细）\n"
                + "8. theme_icon.txt    主题图标专项：默认桌面、主题/图标包版本、主题相关 Settings 键；\n"
                + "                     名单内最多 6 个应用的 192×192 图标 PNG\n"
                + "                     （icon_<包名>_theme.png / icon_<包名>_system.png）\n"
                + "9. lsp_channel.txt   LSPosed 通道专项（桌面始终显示 / 网页免解链启动）：\n"
                + "                     开关文件真值与 App 值是否一致、hook 是否装载（PMS hook / DoL hook / LauncherApps）、\n"
                + "                     冻结应用能否被系统解析出桌面入口（逐个 resolve-activity，仅 PMS 通道）、\n"
                + "                     ColorOS 桌面保活还要结合 11 的 launcher_oplus 命中计数看，\n"
                + "                     DoL 命中/异常/补入口计数与最近原文\n"
                + "10. proc_stats.txt 正在运行 / 耗电审计 读数专项：权限通道、逐条数据源探测\n"
                + "                    （ps、/proc/<pid>/stat、show_uid_stat、dumpsys alarm/power、\n"
                + "                     CLK_TCK、uptime）、两页实际命令的 @@段非空行数与超时，附结论与建议\n"
                + "11. hook_hits.txt   统一 hook 命中统计（本次开机）：DoL/静默打开/免解链/锁屏/划卡/后台/\n"
                + "                     LauncherApps 过滤/ColorOS 保活/QueryShield/即停 的 命中/跳过/失败/最近包名；\n"
                + "                     装上了但命中=0 表示对应 hook 没被系统/桌面走到\n"
                + "12. hook_events.txt hook 持久事件时间线（跨重启保留最近 200 条，64KB 上限）：\n"
                + "                     时间 | 功能 | 命中/跳过/失败 | 包名 | 说明\n"
                + "13. crash_anr.txt   崩溃/ANR 摘要：凚 App 未捕获异常记录、logcat crash 缓冲区最近记录、\n"
                + "                     最近一份 /data/anr 摘要（截断，读不到会写明）\n\n"
                + "排查顺序建议：\n"
                + "· 「偶发 / 重启后异常」→ 先看 12 的事件时间线，再对照 11 的命中计数；\n"
                + "· 「hook 装了但没反应」→ 看 11 对应项命中是否为 0，区分没走到还是执行失败；\n"
                + "· 「闪退 / 无响应」→ 先看 13 的 App 异常与 crash 缓冲区，再看 3 的 logcat；\n"
                + "· 「正在运行 / 耗电审计读不出」→ 看 10 的通道与逐源探测，定位是没权限、\n"
                + "  ps/stat 受限、show_uid_stat 被 SELinux 拒，还是 Alarm Stats 段被裁剪；\n"
                + "· 「没自动冻结」→ 先看 5 的配置文件/心跳/作用域，再看 3 的 JinLockFreeze/JinLite 命中行；\n"
                + "· 「冻结了但不是暂停」→ 看 5 的 enabled设置/suspended，区分停用与暂停；\n"
                + "· 「置灰图标点不开 / 回后台又被暂停」→ 看 5 的 dol/silent_open 与 3 的 DoL 日志；\n"
                + "· 「桌面不显示冻结图标」→ 看 9 的开关真值、hook 装载、逐应用入口解析结果；\n"
                + "· 「网页唤不起冻结应用」→ 看 9 的 DoL 命中计数与最近 DoL 原文；\n"
                + "· 「隐藏没生效 / 自己冒出来」→ 看 6 的通道可用性与账本真值（系统位 vs 用户意图）；\n"
                + "· 「操作失败」→ 看 7 的通道与退出码，定位是哪个入口失败。\n\n"
                + "不收集：账号、IMEI、手机号、通讯录权限；\n"
                + "只导出名单内应用的状态与最多 6 个图标样例，不含名单外的应用清单。\n"
                + "适配只需要系统行为和报错，与个人隐私无关。\n"
                + "提示：偶发问题请先复现，2 分钟内导出，logcat 5 分钟窗口和事件时间线才对得上。\n";
    }

    void saveDonateImage() {
        final Bitmap bmp = __jinHost.decodeDonate();
        if (bmp == null) {
            __jinHost.toast("图片读取失败");
            return;
        }
        __jinHost.IO.execute(() -> {
            String msg;
            try {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    Object[] __autoOut_autoOpt690_2 = new Object[1];
                    __jinHost.autoOpt690_2(__autoOut_autoOpt690_2);
                    Uri uri = (Uri) __autoOut_autoOpt690_2[0];
                    java.io.OutputStream os = uri == null ? null
                            : __jinHost.getContentResolver().openOutputStream(uri);
                    if (os == null) {
                        throw new java.io.IOException("无法写入相册");
                    }
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                    os.close();
                    msg = "已保存到相册 Pictures/凚";
                } else {
                    java.io.File dir = new java.io.File(Environment
                            .getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "凚");
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new java.io.IOException("无法创建目录");
                    }
                    java.io.File f = new java.io.File(dir,
                            "jin_donate_" + System.currentTimeMillis() + ".png");
                    java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                    fos.close();
                    msg = "已保存到 " + f.getAbsolutePath();
                }
            } catch (Exception e) {
                msg = "保存失败：" + e.getMessage();
            }
            final String out = msg;
            __jinHost.runOnUiThread(() -> __jinHost.toast(out));
        });
    }

    void checkUpdate() {
        checkUpdate(false);
    }

    /** 冷启动自动检查：不提示“正在检查”，无更新或失败时静默。 */
    void checkUpdateAuto() {
        checkUpdate(true);
    }

    private static final long AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;

    /**
     * 冷启动自动检查节流：每天最多检查一次。
     * 请求发出前就记录尝试时间，成功/失败都不重复请求，避免断网时每次冷启动都访问 GitHub。
     */
    void checkUpdateAutoIfDue() {
        long now = System.currentTimeMillis();
        long last = __jinHost.prefs().getLong(
                FreezeListActivity.KEY_AUTO_CHECK_UPDATE_LAST, 0L);
        if (last > 0L && now >= last && now - last < AUTO_CHECK_INTERVAL_MS) {
            return;
        }
        __jinHost.prefs().edit()
                .putLong(FreezeListActivity.KEY_AUTO_CHECK_UPDATE_LAST, now).apply();
        checkUpdateAuto();
    }

    void checkUpdate(boolean silent) {
        if (!silent) {
            __jinHost.showUpdateChecking();
        }
        new Thread(() -> {
            String tag = null;
            String remoteSha = null;
            String body = null;
            String apkUrl = null;
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                        "https://api.github.com/repos/by32mu/JIN-Freeze/releases/latest")
                        .openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "JinFreeze");
                try {
                    if (c.getResponseCode() == 200) {
                        java.io.BufferedReader br = new java.io.BufferedReader(
                                new java.io.InputStreamReader(c.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line);
                        }
                        br.close();
                        org.json.JSONObject o = new org.json.JSONObject(sb.toString());
                        tag = o.optString("tag_name", null);
                        // Release 说明即更新日志，与 tag/digest 在同一次响应里
                        body = o.optString("body", null);
                        // 资产 digest（sha256）用于识别同版本号重新发布的包
                        String[] ai = __jinHost.autoOpt748_0(o.optJSONArray("assets"));
                        remoteSha = ai[0]; apkUrl = ai[1];
                    }
                } finally {
                    c.disconnect();
                }
            } catch (Exception ignored) {
            }
            String localSha = null;
            try {
                // 安装包本体：不需要 root，App 可直接读自己的 base.apk
                localSha = __jinHost.sha256OfFile(__jinHost.getPackageCodePath());
            } catch (Exception ignored) {
            }
            final String t = tag, rs = remoteSha, ls = localSha, bd = body, au = apkUrl;
            __jinHost.runOnUiThread(() -> __jinHost.onUpdateChecked(t, rs, ls, bd, au, silent));
        }, "jin-check-update").start();
    }

    CharSequence buildAboutFeatureText() {
        String featureText = "· 使用先知：需 Root、Shizuku、Dhizuku授权；\n"
                + "· 使用声明：凚不收集任何数据，仅检查更新时访问 GitHub，项目已开源；\n"
                + "【基本操作】\n"
                + "· 执行模式：极客/普通、冻结/暂停、授权模式的切换；\n"
                + "· 分组：可新建、重命名、隐藏、排序；长按列表顶部分组可重命名、排序；\n"
                + "· 默认页：每次打开显示的分组；未设时显示上次分组；\n"
                + "· 手势功能：长按底栏空白处打开快面板，长按空白处滑动可左右切换分组、上滑进全屏、下滑回半屏；\n"
                + "· 半屏调节：开启后拖动顶部小白条调整高度；\n"
                + "· 底部按钮：点击按当前列表冻结、暂停或隐藏，长按弹出解冻选项；默认仅处理当前列表，关闭后处理全部；\n"
                + "· 两种形态：半屏与全屏列表，随时切换；\n"
                + "· 长按桌面图标：快速打开半屏、一键冻结、一键解冻；\n"
                + "【保护与关联】\n"
                + "· 白名单：名单内应用不会被冻结或隐藏；长按桌面图标与快捷方式的一键冻结不受此限；\n"
                + "· 压制保护：充电中、在前台、有通知、正在播放/录音、已开启无障碍、已连接 VPN，或处于分屏 / 小窗 / 画中画时，不压制；\n"
                + "· 关联应用：打开主应用静默解冻副应用，冻结主应用也冻结副应用，可关联多个副应用；\n"
                + "· 隐藏最近任务：不在最近任务卡片中显示凚；\n"
                + "· 隐藏应用：Root、Dhizuku、Shizuku(root) 支持，仍可在列表取消隐藏；\n"
                + "· 隐私保护：进入凚需验证，可设 0-5 分钟免验证，快捷方式免验证；\n"
                + "【自动化】\n"
                + "· 划卡压制：最近任务页面上滑自动压制；\n"
                + "· 后台定时压制：应用进入后台自动冻结；\n"
                + "· 锁屏定时压制：锁屏后自动冻结；\n"
                + "· 即停：只冻结列表内已解冻且处于后台的应用，再次进入不重载；\n"
                + "· 即止：只冻结列表内已解冻且处于后台的应用，再次进入重载；\n"
                + "· 桌面图标常显：冻结后图标不消失、可直接打开；\n"
                + "· 静默打开置灰图标：暂停后点桌面置灰图标直接打开，回后台不再暂停；\n"
                + "· 网页免解与无感跳转：网页、口令、应用间跳转及凚创建的快捷方式/磁贴可唤醒冻结应用；\n"
                + "· 分享免解冻结应用：发送/分享选择中转可免解跳转列表冻结应用；\n"
                + "· 禁止系统唤起冻结通知：压制时，拦截凚列表内系统伪装冻结应用推送代发；\n"
                + "【小工具】\n"
                + "· 快面板：自由添加项目，一眼掌握数据状态；\n"
                + "· 正在运行：查看各应用运存与 CPU 占用；\n"
                + "· 耗电审计：本次开机各应用唤醒次数与唤醒后时长；\n"
                + "· 设备电量数据：可加入快面板，显示温度、电压、功率、当前容量、满充估算，另外，循环次数仅支持 Root；\n"
                + "· 应用管理：长按图标，可创快捷项到桌面/磁贴、查签名、目录关联、提取安装包、组件、管理权限；\n"
                + "· 临时卸载：卸载后可保留数据和安装包，可恢复，需要 Root/Shizuku；\n"
                + "· 安装工具：其他应用打开选凚，可安装 apk1、apks，可降级安装；\n"
                + "· 自身快捷：在设置页-快捷方式管理添加到桌面或磁贴，含一键压制解禁、白名单开关、隐藏开关、压制并锁屏、解禁并锁屏、打开半屏列表；\n"
                + "【个性化】\n"
                + "· 主题皮肤、透明度、图标个数与大小、隐藏半屏状态栏、去掉提示 toast 等；\n"
                + "· 冻结图标样式：全彩、全灰、左灰右彩等八种半灰半彩；\n"
                + "· 列表图标：可选桌面当前图标或 APK 原图标；\n"
                + "【其他】\n"
                + "· 备份恢复：支持多选恢复配置、列表、白名单、关联应用、隐藏应用、自动化特权、快捷方式和快捷方式配置；\n"
                + "· 诊断包：长按关于凚 logo 导出本地，直接可以查看、分享给开发者用于排查与修复；";
        // 每条开头的功能名用主色加粗，后面的说明文字用次要色，两者明显区分
        android.text.SpannableString feats = new android.text.SpannableString(featureText);
        int nameColor = Ui.wpPrimary(__jinHost);
        __jinHost.refactorStep603(featureText, feats, nameColor);
        return feats;
    }

    void showAboutDialog() {
        __jinHost.showAboutDialog(false);
    }

    void showAboutSizedDialog(LinearLayout card, TextView close, String key) {
        __jinHost.showAboutSizedDialog(card, close, key, false);
    }

    void autoOpt658_3(final Bitmap code, final ImageView image, final int imgW) {
        if (code != null) {
            int imgH = Math.round(imgW * code.getHeight() / (float) code.getWidth());
            image.setImageBitmap(Bitmap.createScaledBitmap(code, imgW, imgH, true));
        }
        android.graphics.drawable.GradientDrawable round =
                new android.graphics.drawable.GradientDrawable();
        round.setColor(__jinHost.getColor(R.color.card_bg));
        round.setCornerRadius(Ui.dp(__jinHost, 10));
        image.setBackground(round);
    }

    void autoOpt690_2(final Object[] __autoOut_autoOpt690_2) {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME,
                "jin_donate_" + System.currentTimeMillis() + ".png");
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        v.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/凚");
        Uri uri = __jinHost.getContentResolver()
                .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
        __autoOut_autoOpt690_2[0] = uri;
    }

    void autoOpt654_2(final TextView cancel, final int cardPad, final android.app.Dialog d, final int imgW, final TextView save, final android.view.Window w) {
        __jinHost.autoOpt649_2(cancel, d, save, w);
        Ui.attachLiquidBg(d);
        // 打开期间隐藏设置页；关闭后设置页自动回来
        Ui.autoHideSettings(d);
        __jinHost.applySettingsSurfaceAlpha(d);
        if (w != null) {
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.width = imgW + cardPad * 2;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.gravity = Gravity.CENTER;
            w.setAttributes(lp);
        }
    }

    void autoOpt649_2(final TextView cancel, final android.app.Dialog d, final TextView save, final android.view.Window w) {
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
        }
        cancel.setOnClickListener(v -> d.dismiss());
        // 保存：照常写相册，同时关掉弹窗回到上一页
        save.setOnClickListener(v -> {
            __jinHost.saveDonateImage();
            d.dismiss();
        });
        d.show();
        __jinHost.dimDialogLikeSheet(d);
    }

    void autoOpt723_1(final String before, final TextView body, final LinearLayout card, final boolean oldPause) {
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout btnRow = __jinHost.createHorizontalBox();
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView later = __jinHost.hintButton("稍后处理", false);
        // 暂停式冻结（Dhizuku / 桌面图标模式）撤销应叫「取消暂停」而不是「解冻」
        TextView nowBtn = __jinHost.hintButton(oldPause ? "立即取消暂停" : "立即解冻", true);
        btnRow.addView(new View(__jinHost), new LinearLayout.LayoutParams(0, 1, 1f));
        btnRow.addView(nowBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        __jinHost.refactorStep606(before, card, btnRow, later, nowBtn);
    }

    void autoOpt652_0(final LinearLayout card, final TextView subtitle) {
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, Ui.dp(__jinHost, 6), 0, 0);
        card.addView(subtitle);

        __jinHost.addThanksSection(card, "赞赏名单",
                new String[][]{
                        {"酷安@知岁的里昂", null},
                        {"酷安@时迁刻星眸", null},
                        {"Q群@陳阿三", null},
                        {"Q群@守护向日葵", null},
                        {"Q群@暹罗猫的记忆", null},
                        {"未知@未备注x2", null}});
        __jinHost.addThanksSection(card, "测试专员",
                new String[][]{{"酷安@知岁的里昂", null}});
    }

    void autoOpt727_2(final TextView sub, final Object[] __autoOut_autoOpt727_2) {
        __jinHost.lspStatusController.ensureDianzangServicePing();
        int total = __jinHost.items == null ? 0 : __jinHost.items.size();
        int on = 0;
        if (__jinHost.items != null) {
            for (FreezeListActivity.Item it : __jinHost.items) {
                if (it.frozen || it.suspended) {
                    on++;
                }
            }
        }
        FreezeListActivity.DianzangSubtitleParts parts = __jinHost.buildDianzangSubtitleParts(on, total);
        sub.setText(parts.sp);
        __autoOut_autoOpt727_2[0] = parts;
    }

    void refactorStep606(final String before, LinearLayout card, LinearLayout btnRow, TextView later, TextView nowBtn) {
btnRow.addView(later, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
card.addView(btnRow, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

final AlertDialog d = new AlertDialog.Builder(__jinHost)
        .setView(card)
        .create();
// 通道切换是要用户明确表态的事：点空白处不能让它悄悄消失，
// 只认「立即取消暂停」「稍后处理」两个按钮，或返回手势（用户 15:52 / 15:54）。
d.setCanceledOnTouchOutside(false);
d.show();
__jinHost.refactorStep595(before, later, nowBtn, d);
    }

    void refactorStep595(final String before, TextView later, TextView nowBtn, AlertDialog d) {
__jinHost.channelTipDialog = d;
d.setOnDismissListener(x -> {
    if (__jinHost.channelTipDialog == d) {
        __jinHost.channelTipDialog = null;
    }
});
Ui.roundAlertDialog(d);
__jinHost.applySettingsAlignment(d);
later.setOnClickListener(v -> d.dismiss());
nowBtn.setOnClickListener(v -> {
    d.dismiss();
    __jinHost.unfreezeAllForChannelChange(before);
});
    }

    void autoOpt658_0(final List<String[]> iconPacks, final PackageManager pm, final StringBuilder sb) {
        if (iconPacks.isEmpty()) {
            sb.append("  （未枚举到；若系统已设图标包仍生效，说明该包没声明 THEMES action）\n");
        } else {
            for (String[] ip : iconPacks) {
                sb.append("  ").append(ip[0]).append(" | ").append(ip[1]).append('\n');
            }
        }
        sb.append("样例图标 = 名单内前 6 个应用，每个导出 theme / system 两张 PNG（192×192）\n\n");

        __jinHost.appendDiagDefaultHome(sb, pm);

        __jinHost.appendDiagThemePackages(sb, pm);

        sb.append("\n[主题相关设置键]\n");
    }

    void autoOpt727_4(final LinearLayout card, final ImageView image, final int imgW, final Object[] __autoOut_autoOpt727_4) {
        image.setClipToOutline(true);
        card.addView(image, new LinearLayout.LayoutParams(
                imgW, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout actions = __jinHost.createHorizontalBox();
        actions.setPadding(0, Ui.dp(__jinHost, 4), 0, 0);

        TextView cancel = new TextView(__jinHost);
        cancel.setText("返回");
        cancel.setTextSize(14);
        cancel.setTextColor(Ui.color(__jinHost, R.color.text_primary));
        cancel.setGravity(Gravity.CENTER);
        __autoOut_autoOpt727_4[0] = actions;
        __autoOut_autoOpt727_4[1] = cancel;
    }

    void autoOpt678_1(final TextView close, final int screenH, final android.widget.ScrollView scroller, final LinearLayout shell) {
        shell.addView(scroller, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(close, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final android.app.Dialog d = new android.app.Dialog(__jinHost);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.setCanceledOnTouchOutside(false);
        d.setContentView(shell);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(android.graphics.Color.TRANSPARENT));
        }
        close.setOnClickListener(v -> d.dismiss());
        close.setFocusable(false);
        d.show();
        __jinHost.refactorStep585(close, screenH, shell, scroller, d);
    }

    void refactorStep585(TextView close, int screenH, LinearLayout shell, final android.widget.ScrollView scroller, final android.app.Dialog d) {
__jinHost.dimDialogLikeSheet(d);
__jinHost.trackInfoDialog(d, "thanks");
Ui.attachLiquidBg(d);
__jinHost.applySettingsSurfaceAlpha(d);
// 与设置面板、「（查看说明）」弹窗同宽，并保持居中
__jinHost.applySettingsWidthCentered(d);
// 名单多时收在屏幕 70% 以内，超出部分交给内部滚动
shell.post(() -> {
    int maxH = Math.round(screenH * 0.70f);
    if (shell.getHeight() > maxH && close.getHeight() > 0) {
        LinearLayout.LayoutParams slp =
                (LinearLayout.LayoutParams) scroller.getLayoutParams();
        slp.height = maxH - close.getHeight();
        scroller.setLayoutParams(slp);
    }
});
    }

    void autoOpt683_2(final StringBuilder sb, final Object[] __autoOut_autoOpt683_2) {
        sb.append("\n[示例应用图标]\n");
        sb.append("文件命名: icon_<包名>_theme.png / icon_<包名>_system.png\n");
        List<FreezeListActivity.Item> snapshot;
        try {
            snapshot = new ArrayList<>(__jinHost.items);
        } catch (Throwable t) {
            snapshot = new ArrayList<>();
        }
        int limit = Math.min(6, snapshot.size());
        if (limit == 0) {
            sb.append("（名单为空，未导出图标）\n");
        }
        // 每个样例包单独采集一段解析日志，覆盖全部 6 个包（不再只采 QQ 一个）
        StringBuilder allDiag = new StringBuilder();
        __autoOut_autoOpt683_2[0] = snapshot;
        __autoOut_autoOpt683_2[1] = limit;
        __autoOut_autoOpt683_2[2] = allDiag;
    }

    void autoOpt694_3(final String[] cp, final String cpkg, final File dir, final PackageManager pm, final StringBuilder sb) {
        AppIconCache.startDiag();
        Drawable ctheme = AppIconCache.loadThemed(__jinHost, cpkg);
        String cdiag = AppIconCache.takeDiagLog();
        Drawable csystem = null;
        try {
            csystem = pm.getApplicationIcon(cpkg);
        } catch (Throwable ignored) {
        }
        boolean wt = __jinHost.writeDiagIcon(dir, "common_" + cpkg + "_theme.png", ctheme);
        boolean ws = __jinHost.writeDiagIcon(dir, "common_" + cpkg + "_system.png", csystem);
        sb.append("- ").append(cpkg).append(" | ").append(cp[1])
                .append(" | 主题图标: ").append(wt ? "已导出" : "取不到")
                .append(" | 系统图标: ").append(ws ? "已导出" : "取不到")
                .append('\n');
        if (cdiag != null && !cdiag.trim().isEmpty()) {
            sb.append(cdiag);
        }
    }

    void autoOpt689_0(final File dir, final PackageManager pm, final StringBuilder sb) {
        __jinHost.diagSettingsBlock(sb, "system");
        __jinHost.diagSettingsBlock(sb, "secure");
        __jinHost.diagSettingsBlock(sb, "global");
        sb.append("小米 / HyperOS 常用键:\n");
        __jinHost.diagOneSetting(sb, "system", "customize_icon_init_time");
        __jinHost.diagOneSetting(sb, "secure", "theme_customization_overlay_packages");
        __jinHost.diagOneSetting(sb, "system", "theme_icon_pack");

        StringBuilder allDiag = __jinHost.appendDiagSampleIcons(sb, dir, pm);

        __jinHost.appendDiagCommonIcons(sb, dir, pm);

        sb.append("\n[图标包 / UxIcon 解析日志（逐包）]\n");
        if (allDiag.length() == 0) {
            sb.append("（本版未启用诊断日志 / 名单为空）\n");
        } else {
            sb.append(allDiag);
        }
    }

    void autoOpt738_1(final LinearLayout line, final String[] row) {
        int hpad = Ui.dp(__jinHost, 14);
        int vpad = Ui.dp(__jinHost, 12);
        line.setPadding(hpad, vpad, hpad, vpad);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setColor(__jinHost.getColor(R.color.soft_bg));
        bg.setCornerRadius(Ui.dp(__jinHost, 14));
        line.setBackground(bg);

        TextView name = Ui.text(__jinHost, row[0], 13, Ui.TEXT_PRIMARY, false);
        name.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        line.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (row.length > 1 && row[1] != null) {
            TextView amount = Ui.text(__jinHost, row[1], 12, Ui.primary(__jinHost), true);
            amount.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
            line.addView(amount);
        }
    }

    String[] autoOpt748_0(org.json.JSONArray assets) {
        String remoteSha = null;
        String apkUrl = null;
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                org.json.JSONObject a = assets.optJSONObject(i);
                if (a == null || !a.optString("name", "").endsWith(".apk")) {
                    continue;
                }
                String dg = a.optString("digest", "");
                if (dg.startsWith("sha256:")) {
                    remoteSha = dg.substring(7);
                }
                // 直链：下载更新包用，仍在同一次响应里
                apkUrl = a.optString("browser_download_url", null);
                break;
            }
        }
        return new String[]{remoteSha, apkUrl};
    }

    void refactorStep603(final String featureText, final android.text.SpannableString feats, int nameColor) {
java.util.regex.Matcher fm = java.util.regex.Pattern
        .compile("· ([^：\\n]+)：").matcher(featureText);
while (fm.find()) {
    int ns = fm.start(1), ne = fm.end(1);
    feats.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
            ns, ne, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    feats.setSpan(new android.text.style.ForegroundColorSpan(nameColor),
            ns, ne, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}
// 分组小标题（【基础】/【进阶】…）整行加粗突出
java.util.regex.Matcher gm = java.util.regex.Pattern
        .compile("【[^】\\n]+】").matcher(featureText);
while (gm.find()) {
    feats.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
            gm.start(), gm.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    feats.setSpan(new android.text.style.ForegroundColorSpan(nameColor),
            gm.start(), gm.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}
    }

    void autoOpt701_4(final LinearLayout card, final ImageView icon, final Object[] __autoOut_autoOpt701_4) {
        // 长按 logo：一键导出诊断包（设备/ROM、设置快照、logcat+hook tag、
        // 名单冻结状态、hook 配置真值、LSPosed 作用域、操作流水），不再单独做「日志包」
        icon.setOnLongClickListener(v -> {
            __jinHost.exportDiagnostics();
            return true;
        });
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                Ui.dp(__jinHost, 56), Ui.dp(__jinHost, 56));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(icon, iconLp);

        TextView name = Ui.text(__jinHost, "凚", 20, Ui.TEXT_PRIMARY, true);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, Ui.dp(__jinHost, 8), 0, 0);
        card.addView(name);

        TextView version = Ui.text(__jinHost, __jinHost.aboutVersionText(), 12, Ui.TEXT_SECONDARY, false);
        version.setGravity(Gravity.CENTER);
        __autoOut_autoOpt701_4[0] = version;
    }

    void autoOpt684_4(final LinearLayout actions, final TextView cancel, final LinearLayout card, final Object[] __autoOut_autoOpt684_4) {
        cancel.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 12));

        TextView save = new TextView(__jinHost);
        save.setText("保存");
        save.setTextSize(14);
        save.setTypeface(null, android.graphics.Typeface.BOLD);
        save.setTextColor(Ui.color(__jinHost, R.color.blue));
        save.setGravity(Gravity.CENTER);
        save.setPadding(0, Ui.dp(__jinHost, 12), 0, Ui.dp(__jinHost, 12));

        actions.addView(cancel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(save, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final android.app.Dialog d = new android.app.Dialog(__jinHost);
        __autoOut_autoOpt684_4[0] = save;
        __autoOut_autoOpt684_4[1] = d;
    }

    void autoOpt684_0(final String before, final String now, final Object[] __autoOut_autoOpt684_0) {
        int padH = Ui.dp(__jinHost, 18);
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(padH, Ui.dp(__jinHost, 16), padH, Ui.dp(__jinHost, 6));

        TextView body = new TextView(__jinHost);
        // 旧通道的冻结是暂停时（Dhizuku，或 Root/Shizuku 勾了桌面图标模式），
        // 撤销冻结就是「取消暂停」，正文和按钮统一用这个说法
        boolean oldPause = __jinHost.channelFrozeAsSuspend(before);
        String unfreezeWord = oldPause ? "取消暂停" : "解冻";
        String freezeWord = oldPause ? "重新暂停" : "重新冻结";
        body.setText(__jinHost.boldHintTitle("「权限已切换」\n"
                + "·上次使用：" + ChannelGuard.label(before)
                + "，当前使用：" + ChannelGuard.label(now) + "。\n"
                + "·先全部" + unfreezeWord + "，切换后" + freezeWord
                + "，否则无法" + unfreezeWord + "的应用。"));
        body.setTextSize(12);
        body.setTextColor(Ui.color(__jinHost, R.color.text_secondary));
        body.setLineSpacing(Ui.dp(__jinHost, 2), 1f);
        __autoOut_autoOpt684_0[0] = card;
        __autoOut_autoOpt684_0[1] = body;
        __autoOut_autoOpt684_0[2] = oldPause;
    }

    void autoOpt716_4(final Object[] __autoOut_autoOpt716_4) {
        TextView close = new TextView(__jinHost);
        close.setText("感谢");
        close.setTextSize(14);
        close.setTypeface(null, android.graphics.Typeface.BOLD);
        close.setTextColor(Ui.color(__jinHost, R.color.blue));
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, Ui.dp(__jinHost, 14), 0, Ui.dp(__jinHost, 12));

        int screenH = __jinHost.getResources().getDisplayMetrics().heightPixels;
        // 与「（查看说明）」弹窗同宽：复用设置面板的宽度（屏宽减 104dp、上限 304dp）

        // 裁切圆角必须与底板描边同源（prompt_radius = 16dp）：写死 24dp 会把 16dp 的
        // 描边圆角整段裁掉，四个角就只剩直线、看着像没连上
        final int radiusPx = Ui.promptRadius(__jinHost);
        LinearLayout shell = __jinHost.createVerticalBox();
        __autoOut_autoOpt716_4[0] = close;
        __autoOut_autoOpt716_4[1] = screenH;
        __autoOut_autoOpt716_4[2] = radiusPx;
        __autoOut_autoOpt716_4[3] = shell;
    }

    void autoOpt721_2(final boolean empty, final List<FreezeListActivity.Item> shown, final Object[] __autoOut_autoOpt721_2) {
        String hint;
        if (__jinHost.items.isEmpty()) {
            // 全屏改用居中的空态卡片提示，这行小字不再显示；半屏布局没有 count 视图，保持原样
            hint = __jinHost.panelMode ? "名单为空，点右上角「+」添加应用" : null;
        } else if (empty) {
            hint = __jinHost.panelMode ? "当前筛选下没有应用" : null;
        } else if (__jinHost.editMode) {
            hint = __jinHost.editUnfreeze ? "编辑模式：点图标右上角减号移出名单并解冻"
                    : "编辑模式：点图标右上角减号移出名单";
        } else if (__jinHost.selectMode) {
            hint = "多选模式：点图标选择，长按已选图标操作，返回退出";
        } else if (!__jinHost.panelMode) {
            // 全屏模式不再显示「当前筛选 N 个，点击打开，长按打开菜单」这行提示
            hint = null;
        } else {
            hint = "当前筛选 " + shown.size() + " 个"
                    + (__jinHost.customOrder() ? " · 自定义顺序" : "")
                    + (__jinHost.moveMode ? "，点击选中或长按拖动可换位"
                                : "，点击打开，长按打开菜单");
        }
        __autoOut_autoOpt721_2[0] = hint;
    }

    void refreshShizukuStatus(final TextView status, final View dot) {
        ShizukuDiagnostics.refreshStatus(__jinHost, status, dot);
    }

    String suspendDiagChannel(String normal) {
        return DhizukuGate.only(__jinHost) ? "dhizuku:setPackagesSuspended" : normal;
    }

    void appendDiagHookConfig(StringBuilder sb) {
        sb.append("\n【2. hook 配置文件（system_server 实际读取的真值）】\n");
        __jinHost.rootOpt633(sb);
        __jinHost.rootOpt634(sb);
    }

    static String oneLineDiag(PrivShell.Result r, int max) {
        if (r == null || r.out == null) {
            return "（无输出）";
        }
        String s = r.out.trim().replace('\n', ' ');
        return s.isEmpty() ? "（空）" : FreezeListActivity.cutDiagText(s, max);
    }


    static String diagLogLines(String grepExpr, int tail, int timeout) {
        PrivShell.Result r = PrivShell.exec("logcat -d 2>/dev/null | grep -E " + grepExpr
                + " | tail -" + tail, timeout);
        if (r == null || r.out == null) {
            return "";
        }
        String s = r.out.trim();
        return s.isEmpty() ? "" : s;
    }


    static String indentDiag(PrivShell.Result r) {
        if (r == null || r.out == null) {
            return "  （无输出）";
        }
        String s = r.out.trim();
        if (s.isEmpty()) {
            return "  （空）";
        }
        return "  " + FreezeListActivity.cutDiagText(s, 3000).replace("\n", "\n  ");
    }

    static String indentDiag(String text, int max) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : FreezeListActivity.cutDiagText(text, max).split("\r?\n")) {
            sb.append("  ").append(line).append('\n');
        }
        return sb.toString();
    }

    void recordDiagOp(String channel, String cmd, PrivShell.Result r) {
        String out;
        if (r == null) {
            out = "（没有返回）";
        } else {
            out = "退出码 " + r.code + (r.timeout ? "，执行超时" : "") + "\n"
                    + (r.out == null ? "" : r.out.trim());
        }
        __jinHost.recordDiagOpRaw(channel, cmd, r == null ? -1 : r.code, r != null && r.timeout, out);
    }


    void showShizukuStatusDialog() {
        ShizukuDiagnostics.showStatusDialog(__jinHost);
    }

    void addAboutCollapsibleGroup(LinearLayout box, TextView title, LinearLayout[] entries) {
        // 「其他」标题可点：折叠下面的关于凚、更新日志、开源项目、致谢名单、赞赏开发者；
        // 版本号单独放在折叠区外，始终可见
        LinearLayout otherGroup = __jinHost.createVerticalBox();
        for (LinearLayout child : entries) {
            otherGroup.addView(child);
        }
        box.addView(__jinHost.collapsibleHead(title, otherGroup,
                __jinHost.KEY_SETTINGS_OTHER_COLLAPSED, null, null, R.drawable.ic_qp_info,
                "关于、更新日志、开源与致谢"));
        box.addView(otherGroup);
    }



    String diagDhizukuLine() {
        return DhizukuDiagnostics.line(__jinHost);
    }

    void showUpdateDownloadFailed(String url, String expectSha, String version) {
        __jinHost.compactCardLefts("下载失败",
                "下载失败，请去酷安@大火动态下载最新版，或者使用科学工具后再进行更新。",
                null,
                new String[]{"去 GitHub 更新", "去酷安更新"},
                new Runnable[]{
                        () -> __jinHost.openExternal(__jinHost.RELEASE_PAGE_URL),
                        () -> __jinHost.openExternal(__jinHost.COOLAPK_USER_URL)},
                10,
                new String[]{"重试", "取消"},
                new Runnable[]{
                        () -> __jinHost.retryUpdateDownload(url, expectSha, version),
                        null});
    }

    void appendDiagFreezeSnapshot(StringBuilder sb) {
        sb.append("\n【1. 名单应用 enabled/suspended 快照】\n");
        sb.append("说明: enabled=false 是停用（桌面图标消失）；suspended=true 是暂停；\n");
        sb.append("      enabled设置=DISABLED_USER 就是 pm disable-user 的结果。\n");
        Set<String> raw = __jinHost.prefs().getStringSet(__jinHost.KEY_PKGS, Collections.emptySet());
        List<String> keys = new ArrayList<>(raw);
        Collections.sort(keys);
        sb.append("名单条目: ").append(keys.size()).append('\n');
        PackageManager pm = __jinHost.getPackageManager();
        int[] counts = {0, 0, 0, 0, 0, 0};
        for (String key : keys) {
            __jinHost.rootOpt641_0(key, pm, sb, counts);
        }
        __jinHost.rootOpt641_1(sb, keys, counts);
    }

    void appendDiagProcConclusion(StringBuilder sb, PrivShell.Mode mode, Map<String, Integer> lines) {
        sb.append("四、结论与建议\n");
        int ps = lines.containsKey("PS") ? lines.get("PS") : 0;
        int stat = lines.containsKey("STAT") ? lines.get("STAT") : 0;
        int uidCpu = lines.containsKey("UIDCPU") ? lines.get("UIDCPU") : 0;
        int alarm = lines.containsKey("ALARM") ? lines.get("ALARM") : 0;
        int hz = lines.containsKey("HZ") ? lines.get("HZ") : 0;
        if (mode == null || mode == PrivShell.Mode.NONE) {
            sb.append("  · 根因：没有可用 shell 通道 → 两页都读不出，先激活 Root / Shizuku。\n");
        } else {
            __jinHost.autoOpt734_4(alarm, hz, ps, sb, stat, uidCpu);
        }
        sb.append("  · 整条命令 code!=0 或 timeout=true：看 last_pm.txt / logcat_5min.txt 里的 su / Shizuku 报错。\n");
        sb.append("  · 页面提示「请确认已授权 Root / Shizuku」＝本次命令没拿到任何输出，按上面逐条定位。\n");
    }

    void diagSettingsBlock(StringBuilder sb, String ns) {
        try {
            PrivShell.Result r = PrivShell.exec("settings list " + ns, 12);
            if (r == null || r.out == null) {
                sb.append(ns).append(": 无返回（可能没有 root/Shizuku 权限）\n");
                return;
            }
            Object[] __autoOut_autoOpt722_3 = new Object[1];
            __jinHost.autoOpt722_3(ns, r, sb, __autoOut_autoOpt722_3);
            int n = ((Integer) __autoOut_autoOpt722_3[0]).intValue();
            if (n == 0) {
                sb.append(ns).append(": 没有匹配的主题 / 图标相关键\n");
            }
        } catch (Throwable t) {
            sb.append(ns).append(": 读取失败 ").append(t).append('\n');
        }
    }

    Map<String, Integer> probeDiagProcSources(StringBuilder sb) {
        // show_uid_stat 故意不吞 stderr：要看到 Permission denied 才知道是 SELinux 挡的
        String[][] probes = {
                {"ID", "id 身份", "id", "8"},
                {"PS", "ps -A -o PID,UID,NAME", "ps -A -o PID,UID,NAME", "8"},
                {"STAT", "全进程 /proc/<pid>/stat", "cat /proc/[0-9]*/stat 2>/dev/null", "10"},
                {"CPUSTAT", "/proc/stat cpu 行", "grep '^cpu ' /proc/stat", "8"},
                {"UIDCPU", "/proc/uid_cputime/show_uid_stat", "cat /proc/uid_cputime/show_uid_stat", "8"},
                {"ALARM", "dumpsys alarm (Alarm Stats)", "dumpsys alarm | sed -n '/Alarm Stats:/,$p'", "15"},
                {"POWER", "dumpsys power (Wake Locks)", "dumpsys power | sed -n '/Wake Locks/,/^$/p'", "12"},
                {"HZ", "getconf CLK_TCK", "getconf CLK_TCK", "8"},
                {"UPTIME", "/proc/uptime", "cat /proc/uptime", "8"},
        };
        sb.append("二、逐条数据源探测（走 PrivShell，与页面同一通道）\n");
        Map<String, Integer> lines = new HashMap<>();
        __jinHost.rootOpt636(probes, lines, sb);
        return lines;
    }

    String diagHideChannelLine() {
        boolean shizukuRoot = false;
        try {
            shizukuRoot = rikka.shizuku.Shizuku.pingBinder()
                    && rikka.shizuku.Shizuku.checkSelfPermission()
                    == PackageManager.PERMISSION_GRANTED
                    && rikka.shizuku.Shizuku.getUid() == 0;
        } catch (Throwable ignored) {
        }
        boolean dhizuku = false;
        try {
            dhizuku = DhizukuGate.only(__jinHost);
        } catch (Throwable ignored) {
        }
        return "整体可用=" + HideSupport.available(__jinHost)
                + "（root su=" + !"未发现（su 不存在或不可执行）".equals(__jinHost.diagSuPaths())
                + "，Shizuku(root)=" + shizukuRoot
                + "，Dhizuku=" + dhizuku
                + "，模式开关=" + HideSupport.modeOn(__jinHost) + "）";
    }

    String buildDiagProcStats() {
        StringBuilder sb = new StringBuilder();
        PrivShell.Mode mode;
        try {
            mode = PrivShell.mode();
        } catch (Throwable t) {
            mode = null;
        }
        mode = __jinHost.appendDiagProcChannel(sb);

        Map<String, Integer> lines = __jinHost.probeDiagProcSources(sb);
        sb.append('\n');

        sb.append("三、两页实际命令的段级统计\n");
        __jinHost.appendDiagProcPage(sb, "正在运行 CMD_CPU", RunningAppsActivity.CMD_CPU, 15);
        __jinHost.appendDiagProcPage(sb, "耗电审计 SCRIPT", PowerAuditActivity.SCRIPT, 20);
        sb.append('\n');

        __jinHost.appendDiagProcConclusion(sb, mode, lines);
        return sb.toString();
    }


    void showShizukuStatusDialogUi(String raw) {
        ShizukuDiagnostics.showStatusDialogUi(__jinHost, raw);
    }


    void exportDiagnostics() {
        if (__jinHost.diagExporting) {
            return;
        }
        __jinHost.diagExporting = true;
        __jinHost.showDiagProgress();
        JinApp.IO.execute(() -> {
            File cache = new File(__jinHost.getCacheDir(), "diag");
            String err = null;
            File saved = null;
            String name = "凚诊断_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                    .format(new Date()) + ".zip";
            try {
                saved = __jinHost.rootOpt614(cache, name);
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            __jinHost.deleteRecursively(cache);
            final File f = saved;
            final String msg = err;
            __jinHost.rootOpt615(f, msg);
        });
    }



    PrivShell.Mode appendDiagProcChannel(StringBuilder sb) {
        sb.append("凚 正在运行 / 耗电审计 读数诊断\n");
        sb.append("==========================================\n\n");

        PrivShell.Mode mode;
        try {
            mode = PrivShell.mode();
        } catch (Throwable t) {
            mode = null;
        }
        sb.append("一、权限通道\n");
        sb.append("  AuthMode 偏好: ").append(AuthMode.get(__jinHost)).append('\n');
        sb.append("  PrivShell.mode: ").append(mode == null ? "探测异常" : mode.name()).append('\n');
        sb.append("  PrivShell.label: ").append(PrivShell.label()).append('\n');
        sb.append("  available: ").append(PrivShell.available()).append('\n');
        sb.append("  rootLike(root 或 root 身份的 Shizuku): ").append(PrivShell.rootLike()).append('\n');
        sb.append("  su 可执行: ").append(__jinHost.diagSuPaths()).append('\n');
        sb.append("  Shizuku: ").append(__jinHost.diagShizukuLine()).append('\n');
        sb.append("  Dhizuku: ").append(__jinHost.diagDhizukuLine()).append('\n');
        if (mode == null || mode == PrivShell.Mode.NONE) {
            sb.append("  ※ 当前没有可用 shell 通道，两页必然读不出；先到授权页激活 Root 或 Shizuku。\n");
        }
        sb.append('\n');
        return mode;
    }

    static void appendDiagProcPage(StringBuilder sb, String title, String cmd, int timeout) {
        PrivShell.Result r = null;
        try {
            r = PrivShell.exec(cmd, timeout);
        } catch (Throwable ignored) {
        }
        String out = r == null || r.out == null ? "" : r.out;
        sb.append("  ").append(title).append('\n');
        sb.append("    code=").append(r == null ? "null" : r.code)
                .append(" timeout=").append(r == null ? "null" : r.timeout)
                .append(" 总字符=").append(out.length())
                .append(" 超时上限=").append(timeout).append("s\n");
        Map<String, Integer> counts = new LinkedHashMap<>();
        Object[] __autoOut_autoOpt704_2 = new Object[1];
        FreezeListActivity.autoOpt704_2(counts, out, __autoOut_autoOpt704_2);
        StringBuilder seg = (StringBuilder) __autoOut_autoOpt704_2[0];
        sb.append("    段行数: ").append(seg.toString().trim()).append('\n');
        Integer cpu = counts.get("CPU");
        if (cpu != null && cpu == 0) {
            sb.append("    ※ @@CPU 为空（shell 下常见）→ 耗电审计自动改用 @@PSTAT 按 uid 累加 CPU\n");
        }
        if (out.trim().isEmpty()) {
            sb.append("    ※ 命令完全没返回，先检查第一段的权限通道与 last_pm.txt\n");
        }
    }

    String buildDiagHideState() {
        StringBuilder sb = new StringBuilder();
        __jinHost.refactorStep593(sb);
        sb.append("Shizuku: ").append(__jinHost.diagShizukuLine()).append('\n');
        sb.append("Dhizuku: ").append(__jinHost.diagDhizukuLine()).append('\n');
        __jinHost.refactorStep576(sb);
        sb.append("说明: 系统隐藏位=privateFlags HIDDEN；用户意图=账本；\n");
        sb.append("      打开隐藏应用时会临时取消系统位，所以会出现「意图=是、系统位=否」。\n");
        Set<String> keys = HideSupport.hiddenIntentKeys(__jinHost);
        List<String> sorted = new ArrayList<>(keys);
        Collections.sort(sorted);
        Set<String> listed = new HashSet<>(__jinHost.pkgs());
        sb.append("账本条目: ").append(sorted.size()).append('\n');
        int[] counts = {0, 0, 0};
        for (String key : sorted) {
            __jinHost.rootOpt640_2(key, sb, listed, counts);
        }
        if (sorted.isEmpty()) {
            sb.append("  （没有隐藏记录）\n");
        }
        __jinHost.rootOpt640_3(sb, counts);
        sb.append("判定: 仅账本意图 = 打开过隐藏应用或别处取消了系统隐藏位，点一键冻结会补回隐藏。\n");
        sb.append("最近隐藏/取消隐藏操作见 freeze_actions.txt（通道以「隐藏:」开头）。\n");
        return sb.toString();
    }

    String buildDiagStyleTruth() {
        StringBuilder sb = new StringBuilder();
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');
        sb.append("口径: 账本 = FreezeStyle 记录（没记录跟随全局）；\n");
        sb.append("      真值 = 系统 enabled 设置 + isPackageSuspended；\n");
        sb.append("      不一致 = 账本说一种、系统是另一种（下次冻结/迁移会按错的走）；\n");
        sb.append("      分身（@999 这类）只比停用态——isPackageSuspended 读不到分身，避免误报。\n");

        Set<String> raw = __jinHost.prefs().getStringSet(__jinHost.KEY_PKGS, Collections.emptySet());
        List<String> keys = new ArrayList<>(raw);
        Collections.sort(keys);
        java.util.Map<String, String> styles =
                com.jin.freeze.core.FreezeStyle.all(__jinHost);
        Set<String> romLocked = com.jin.freeze.core.FreezeListStore.romLockedKeys(__jinHost);
        Set<String> susp = SuspendSupport.suspendedTruth(keys);
        boolean suspKnown = susp != null;

        __jinHost.appendDiagStyleGlobal(sb, styles, romLocked, suspKnown);

        int[] stats = __jinHost.appendDiagStyleRows(sb, keys, styles, romLocked, susp, suspKnown);

        __jinHost.appendDiagStyleSummary(sb, stats);
        return sb.toString();
    }


    String buildDiagModeState() {
        StringBuilder sb = new StringBuilder();
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');

        sb.append("\n【1. 通道快照（判定冻结/暂停前先看这里）】\n");
        sb.append("授权方式(偏好): ").append(AuthMode.get(__jinHost)).append('\n');
        sb.append("shell 通道(实时探测): ").append(PrivShell.mode())
                .append("，缓存值(peek): ").append(PrivShell.peek())
                .append("，可用: ").append(PrivShell.available())
                .append("，探测中: ").append(PrivShell.detecting()).append('\n');
        sb.append("ShizukuLite: 已连接=").append(ShizukuLite.ready())
                .append("，开关=").append(ShizukuLite.enabled(__jinHost)).append('\n');
        sb.append("Dhizuku: 已安装=").append(DhizukuGate.installed(__jinHost))
                .append("，已授权=").append(DhizukuGate.authorized(__jinHost))
                .append("，可用=").append(DhizukuGate.available(__jinHost))
                .append("，独占=").append(DhizukuGate.only(__jinHost)).append('\n');
        sb.append("全局保留桌面图标: ").append(__jinHost.keepLauncherIcon)
                .append(" → 当前方式=").append(__jinHost.keepLauncherIcon ? "暂停" : "冻结").append('\n');
        sb.append("说明: NONE 有 2500ms 缓存；缓存窗口内宁可显示 NONE，\n"
                + "      也不会把「读不到」当成「不支持暂停」（2.10.46 的混合态根因）。\n");

        sb.append("\n【2. 始终显示桌面图标（QueryShield）计数】\n");
        sb.append(__jinHost.readHookQueryStats()).append('\n');
        return sb.toString();
    }

    /** 统一 hook 命中统计：本次开机内存计数，诊断导出时由 QueryShield flush 链落盘。 */
    String buildDiagHookHits() {
        StringBuilder sb = new StringBuilder();
        sb.append("凚 Hook 命中统计（本次开机以来；重启清零，事件时间线见 hook_events.txt）\n");
        sb.append("==========================================================\n");
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append("\n\n");
        if (!PrivShell.available()) {
            sb.append("当前没有 shell 通道（Dhizuku 不提供），读不到 /data/system/jin_hook_stats.json。\n");
            return sb.toString();
        }
        PrivShell.Result r = PrivShell.exec("cat /data/system/jin_hook_stats.json 2>&1", 8);
        String raw = r == null || r.out == null ? "" : r.out.trim();
        if (!raw.startsWith("{")) {
            sb.append("暂无统计（hook 未运行 / 模块版本低于 X4 / 本次开机尚未触发）。\n");
            sb.append("原始返回: ").append(__jinHost.oneLineDiag(r, 200)).append('\n');
            return sb.toString();
        }
        try {
            JSONObject o = new JSONObject(raw);
            long bootMs = o.optLong("boot_ms", 0);
            if (bootMs > 0) {
                sb.append("本次开机时间: ").append(new SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(bootMs))).append('\n');
            }
            JSONArray arr = o.optJSONArray("features");
            if (arr == null || arr.length() == 0) {
                sb.append("hook 已运行，但本次开机还没有任何关键命中记录。\n");
            } else {
                sb.append("功能统计（命中 / 跳过 / 失败）:\n");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject f = arr.optJSONObject(i);
                    if (f == null) {
                        continue;
                    }
                    String name = f.optString("name", f.optString("key", "?"));
                    String key = f.optString("key", "");
                    int hit = f.optInt("hit");
                    int skip = f.optInt("skip");
                    int fail = f.optInt("fail");
                    long lastAt = f.optLong("last_at", 0);
                    String pkg = f.optString("last_pkg", "");
                    String note = f.optString("last_note", "");
                    sb.append("· ").append(name).append(" [").append(key).append("]")
                            .append(" 命中=").append(hit)
                            .append(" 跳过=").append(skip)
                            .append(" 失败=").append(fail);
                    if (lastAt > 0) {
                        sb.append(" 最近=").append(new SimpleDateFormat(
                                "HH:mm:ss", Locale.US).format(new Date(lastAt)));
                    }
                    if (!pkg.isEmpty()) {
                        sb.append(" pkg=").append(pkg);
                    }
                    if (!note.isEmpty()) {
                        sb.append(" (").append(note).append(')');
                    }
                    sb.append('\n');
                }
            }
            sb.append("\n说明: 命中=实际执行/返回假可用；跳过=保护/开关/条件不满足；失败=异常或系统拒绝。\n");
            sb.append("QueryShield 补入口明细另见 mode_state.txt【2】；ColorOS 桌面保活看 launcher_oplus 是否命中。\n");
        } catch (Throwable t) {
            sb.append("解析失败（").append(t.getClass().getSimpleName()).append("）:\n")
                    .append(__jinHost.cutDiagText(raw, 3000)).append('\n');
        }
        return sb.toString();
    }

    /** Hook 侧持久事件时间线（最近 200 条，跨重启保留）。 */
    String buildDiagHookEvents() {
        StringBuilder sb = new StringBuilder();
        sb.append("凚 Hook 事件时间线（/data/system/jin_hook_events.log 最近 220 条，跨重启保留）\n");
        sb.append("==========================================================\n");
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append("\n\n");
        if (!PrivShell.available()) {
            sb.append("当前没有 shell 通道，读不到 /data/system/jin_hook_events.log。\n");
            return sb.toString();
        }
        PrivShell.Result r = PrivShell.exec(
                "tail -n 220 /data/system/jin_hook_events.log 2>&1", 10);
        String out = r == null || r.out == null ? "" : r.out.trim();
        if (out.isEmpty()) {
            sb.append("（空：hook 尚未触发关键事件，或模块未运行）\n");
        } else if (out.toLowerCase(Locale.ROOT).contains("no such file")) {
            sb.append("（文件不存在：还没有关键事件记录，或 hook 未写入）\n");
        } else {
            sb.append(out).append('\n');
        }
        return sb.toString();
    }

    /** App 崩溃 + crash 缓冲区 + 最近 ANR 摘要。 */
    String buildDiagCrashAnr() {
        StringBuilder sb = new StringBuilder();
        sb.append("凚 崩溃 / ANR 摘要\n");
        sb.append("==========================================================\n");
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append("\n\n");

        sb.append("【1. 凚 App 未捕获异常（最近记录，最多 16KB）】\n");
        try {
            File cf = new File(__jinHost.getFilesDir(), "crash_last.txt");
            if (!cf.exists() || cf.length() <= 0) {
                sb.append("（无记录）\n");
            } else {
                int len = (int) Math.min(cf.length(), 16384L);
                byte[] buf = new byte[len];
                int off = 0;
                try (FileInputStream in = new FileInputStream(cf)) {
                    while (off < len) {
                        int n = in.read(buf, off, len - off);
                        if (n <= 0) break;
                        off += n;
                    }
                }
                sb.append(new String(buf, 0, off, java.nio.charset.StandardCharsets.UTF_8)).append('\n');
            }
        } catch (Throwable t) {
            sb.append("读取失败: ").append(t).append('\n');
        }

        sb.append("\n【2. logcat crash 缓冲区（最近 120 条，最多 24KB）】\n");
        try {
            PrivShell.Result cr = PrivShell.exec("logcat -b crash -d -t 120 2>&1", 15);
            String out = cr == null || cr.out == null ? "" : cr.out.trim();
            sb.append(out.isEmpty() ? "（无记录或读取不到）" : __jinHost.cutDiagText(out, 24000)).append('\n');
        } catch (Throwable t) {
            sb.append("读取失败: ").append(t).append('\n');
        }

        sb.append("\n【3. 最近 ANR 摘要（/data/anr，最多 24KB）】\n");
        try {
            PrivShell.Result anr = PrivShell.exec(
                    "ls -lt /data/anr 2>&1 | head -6; "
                            + "f=$(ls -t /data/anr 2>/dev/null | head -1); "
                            + "if [ -n \"$f\" ]; then echo \"--- 最新文件: $f ---\"; "
                            + "head -n 160 \"/data/anr/$f\"; fi", 20);
            String out = anr == null || anr.out == null ? "" : anr.out.trim();
            if (out.isEmpty()) {
                sb.append("（没有 ANR 文件，或当前通道无权限读取）\n");
            } else {
                sb.append(__jinHost.cutDiagText(out, 24000)).append('\n');
            }
        } catch (Throwable t) {
            sb.append("读取失败: ").append(t).append('\n');
        }
        return sb.toString();
    }

    String diagShizukuLine() {
        return ShizukuDiagnostics.line(__jinHost);
    }

    String collectDiagLogcat() {
        StringBuilder sb = new StringBuilder();
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        PrivShell.Result help = PrivShell.exec("logcat --help 2>&1 | head -60", 15);
        sb.append("\n[logcat --help]\n").append(__jinHost.oneLineDiag(help, 4000)).append('\n');

        String since = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date(System.currentTimeMillis() - 5 * 60 * 1000L));
        String[] candidates = {
                "logcat -d -v threadtime -T '" + since + "' 2>&1",
                "logcat -d -v threadtime -t 4000 2>&1",
                "logcat -d -b all -t 4000 2>&1"
        };
        Object[] __autoOut_autoOpt699_1 = new Object[2];
        __jinHost.autoOpt699_1(candidates, __autoOut_autoOpt699_1);
        String full = (String) __autoOut_autoOpt699_1[0];
        String used = (String) __autoOut_autoOpt699_1[1];
        if (full == null) {
            sb.append("\n[抓取失败]\n所有候选命令都不可用（见上方 --help 原文），"
                    + "请在凚 里复现一次冻结/解冻后再导出。\n");
            return sb.toString();
        }
        sb.append("\n[使用命令] ").append(used).append('\n');

        __jinHost.rootOpt635(sb, full);
        return sb.toString();
    }

    File saveDiagZip(File zip, String name) throws IOException {
        File dir = new File(__jinHost.DIAG_DIR);
        File target = new File(dir, name);
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IOException("无法创建 " + __jinHost.DIAG_DIR);
            }
            FileInputStream in = new FileInputStream(zip);
            FileOutputStream out = new FileOutputStream(target);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            in.close();
            out.close();
            return target;
        } catch (Exception direct) {
            PrivShell.Result r = PrivShell.exec("mkdir -p '" + __jinHost.DIAG_DIR + "' && cp -f '"
                    + zip.getAbsolutePath() + "' '" + target.getAbsolutePath()
                    + "' && chmod 666 '" + target.getAbsolutePath() + "'", 30);
            if (r != null && r.code == 0) {
                return target;
            }
            throw new IOException("直接写入失败（" + direct.getMessage()
                    + "），root/Shizuku 复制也失败");
        }
    }


    void installUpdateApk(File apk) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                    && !__jinHost.getPackageManager().canRequestPackageInstalls()) {
                __jinHost.compactCard("需要允许安装应用",
                        "系统会打开「安装未知应用」页面，允许来自凚的安装后返回，再点一次「更新」即可",
                        null, "取消", null,
                        new String[]{"去设置"}, new Runnable[]{() -> {
                            try {
                                __jinHost.startActivity(new Intent(
                                        android.provider.Settings
                                                .ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        android.net.Uri.parse("package:" + __jinHost.getPackageName())));
                            } catch (Exception e) {
                                __jinHost.toast("打开设置失败，请手动到系统设置里允许安装");
                            }
                        }});
                return;
            }
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    __jinHost, __jinHost.getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            __jinHost.startActivity(i);
        } catch (Exception e) {
            __jinHost.toast("打开安装界面失败：" + e.getMessage());
        }
    }

    void refreshShizukuStatus(final TextView status, final View dot, final int attempt) {
        ShizukuDiagnostics.refreshStatus(__jinHost, status, dot, attempt);
    }


    String buildDiagDeviceInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("导出时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');

        sb.append('\n').append("[设备]\n");
        sb.append("厂商: ").append(Build.MANUFACTURER).append('\n');
        sb.append("品牌: ").append(Build.BRAND).append('\n');
        sb.append("型号: ").append(Build.MODEL).append('\n');
        sb.append("设备代号: ").append(Build.DEVICE).append('\n');
        sb.append("产品: ").append(Build.PRODUCT).append('\n');
        sb.append("主板/硬件: ").append(Build.BOARD).append(" / ").append(Build.HARDWARE).append('\n');
        sb.append("ABI: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append("（API ").append(Build.VERSION.SDK_INT).append("）\n");
        sb.append("安全补丁: ").append(Build.VERSION.SECURITY_PATCH).append('\n');
        sb.append("ROM 版本: ").append(Build.DISPLAY).append(" / ").append(Build.ID)
                .append(" / ").append(Build.VERSION.INCREMENTAL).append('\n');
        sb.append("Fingerprint: ").append(Build.FINGERPRINT).append('\n');

        android.util.DisplayMetrics dm = __jinHost.getResources().getDisplayMetrics();
        __jinHost.refactorStep589(sb, dm);
        __jinHost.rootOpt637(sb);
        __jinHost.refactorStep599(sb);
        __jinHost.rootOpt638(sb);
        return sb.toString();
    }

    LinearLayout[] buildAboutEntries() {
        // 恢复名单下方：关于凚（简要介绍与功能速览）
        LinearLayout aboutEntry = __jinHost.okRow(R.drawable.ic_launcher, "关于凚",
                "简介与功能速览", null, null, null);
        Object[] __autoOut_autoOpt696_3 = new Object[4];
        __jinHost.autoOpt696_3(aboutEntry, __autoOut_autoOpt696_3);
        LinearLayout updateEntry = (LinearLayout) __autoOut_autoOpt696_3[0];
        LinearLayout changelogEntry = (LinearLayout) __autoOut_autoOpt696_3[1];
        LinearLayout openSourceEntry = (LinearLayout) __autoOut_autoOpt696_3[2];
        LinearLayout thanksEntry = (LinearLayout) __autoOut_autoOpt696_3[3];
        __jinHost.okKeepArrow(thanksEntry);

        // 致谢名单下方、赞赏开发者上方：反馈Q群（打开 QQ 官方加群链接）
        LinearLayout feedbackEntry = __jinHost.okRow(R.drawable.ic_feedback, "反馈Q群",
                "Q群：121219200", null, null, v -> __jinHost.openExternal(__jinHost.FEEDBACK_QQ_URL));
        __jinHost.okKeepArrow(feedbackEntry);

        // 反馈Q群下方：选择语言（跟随系统 / 简体中文 / English）
        LinearLayout languageEntry = __jinHost.okRow(R.drawable.ic_action_app_info, "选择语言",
                null, null, null,
                v -> __jinHost.showLanguagePicker());
        __jinHost.okKeepArrow(languageEntry);

        // 最底部：赞赏开发者（点开显示收款码，可保存到相册）
        LinearLayout donateEntry = __jinHost.okRow(R.drawable.ic_star_outline, "捐赠开发者",
                "点开显示收款码，可保存到相册", null, null, null);
        __jinHost.okKeepArrow(donateEntry);

        return new LinearLayout[]{aboutEntry, updateEntry, changelogEntry,
                openSourceEntry, thanksEntry, feedbackEntry, languageEntry, donateEntry};
    }


    void showAboutDialog(boolean confirmMode) {
        int pad = Ui.dp(__jinHost, 18);
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(pad, pad, pad, 0);

        __jinHost.addAboutIdentity(card);

        TextView featureTitle = Ui.text(__jinHost, "【使用须知】", 12, Ui.TEXT_SECONDARY, true);
        featureTitle.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        featureTitle.setTextColor(Ui.wpPrimary(__jinHost));
        featureTitle.setPadding(0, Ui.dp(__jinHost, 16), 0, 0);
        card.addView(featureTitle);

        CharSequence feats = __jinHost.buildAboutFeatureText();
        TextView features = Ui.text(__jinHost, feats, 12, Ui.TEXT_SECONDARY, false);
        features.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        features.setLineSpacing(Ui.dp(__jinHost, 5), 1f);
        features.setPadding(0, Ui.dp(__jinHost, 8), 0, 0);
        card.addView(features);

        TextView close = new TextView(__jinHost);
        close.setText(confirmMode ? "确认" : "返回");
        close.setTextSize(14);
        close.setTypeface(null, android.graphics.Typeface.BOLD);
        close.setTextColor(Ui.color(__jinHost, R.color.blue));
        close.setGravity(Gravity.CENTER);
        // 底栏高度与设置面板底部（倒三角那一行：28dp 图形 + 上下各 2dp）保持一致
        close.setPadding(0, 0, 0, 0);

        __jinHost.showAboutSizedDialog(card, close, confirmMode ? "about_confirm" : "about", confirmMode);
    }




    void refactorStep593(final StringBuilder sb) {
sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        .format(new Date())).append('\n');
sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');

sb.append("\n【1. 隐藏通道】\n");
sb.append("模式开关(hide_mode)=").append(HideSupport.modeOn(__jinHost)).append('\n');
sb.append("整体可用=").append(HideSupport.available(__jinHost)).append('\n');
sb.append("root su: ").append(__jinHost.diagSuPaths()).append('\n');
    }

    void autoOpt718_3(final int attempt, final View dot, final String raw, final TextView status) {
        ShizukuDiagnostics.retryOrFail(__jinHost, attempt, dot, raw, status);
    }

    void autoOpt685_0(final StringBuilder sb) {
        sb.append("\n【自动冻结流水（hook 侧 /data/system/jin_freeze_ops.log 最近 40 行）】\n");
        sb.append("说明: 锁屏冻结/划卡冻结由 system_server 内的 hook 执行，每次批量只记 1 行；\n");
        sb.append("      格式「时间 | 原因 | 共 N，成功 M，失败: 包名…」，失败明细即被系统拒绝的应用。\n");
        PrivShell.Result ops = PrivShell.exec(
                "tail -40 /data/system/jin_freeze_ops.log 2>&1", 10);
        String opsOut = ops == null || ops.out == null ? "" : ops.out.trim();
        if (opsOut.isEmpty()) {
            sb.append("（没有记录：到目前还没发生过锁屏/划卡自动冻结）\n");
        } else if (opsOut.toLowerCase(Locale.ROOT).contains("no such file")) {
            sb.append("（文件不存在：到目前还没发生过锁屏/划卡自动冻结，或 hook 未写入）\n");
        } else {
            sb.append(opsOut).append('\n');
        }
    }

    void autoOpt709_0(final boolean disabled, final String key, final String pkg, final PackageManager pm, final List<String[]> rows, final StringBuilder sh, final boolean suspended, final int uid) {
        // 带 MATCH_DISABLED_COMPONENTS 才能看到停用包自己的入口，用来区分
        // 「这应用本来就没桌面图标」和「有图标但被停用藏了」。
        boolean hasEntry;
        try {
            Intent probe = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
            hasEntry = !pm.queryIntentActivities(probe,
                    PackageManager.MATCH_DISABLED_COMPONENTS
                            | PackageManager.MATCH_UNINSTALLED_PACKAGES).isEmpty();
        } catch (Throwable t) {
            hasEntry = false;
        }
        __jinHost.rootOpt644_0(key, pkg, uid, disabled, suspended, hasEntry, rows, sh);
    }

    void refactorStep599(final StringBuilder sb) {
sb.append("隐藏通道: ").append(__jinHost.diagHideChannelLine()).append('\n');
sb.append("专属 Shizuku 服务: ")
        .append(ShizukuLite.ready() ? "已连接"
                : (ShizukuLite.anySwitchOn(__jinHost) ? "未连接" : "未启用（三个开关全关）"))
        .append("；划卡开关=").append(ShizukuLite.enabled(__jinHost))
        .append("，锁屏开关=").append(ShizukuLite.lockEnabled(__jinHost))
        .append("，锁屏延时=").append(ShizukuLite.lockDelaySeconds(__jinHost)).append("s\n");
sb.append("LSPosed 模块: ")
        .append(LspStatus.moduleActive() ? "已生效" : "未生效/未检测到").append('\n');

sb.append('\n').append("[桌面]\n");
__jinHost.refactorStep571(sb);

sb.append('\n').append("[系统属性节选]\n");
    }

    void refactorStep589(final StringBuilder sb, final android.util.DisplayMetrics dm) {
Configuration c = __jinHost.getResources().getConfiguration();
sb.append('\n').append("[屏幕与显示]\n");
sb.append("分辨率: ").append(dm.widthPixels).append('x').append(dm.heightPixels)
        .append("，density ").append(dm.density)
        .append("，dpi ").append(dm.densityDpi).append('\n');
sb.append("最小宽度: ").append(c.smallestScreenWidthDp).append("dp")
        .append("，字体缩放 ").append(c.fontScale)
        .append("，深色模式 ")
        .append((c.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
                ? "是" : "否")
        .append('\n');

sb.append('\n').append("[权限通道]\n");
sb.append("shell 模式: ").append(PrivShell.mode())
        .append("（").append(PrivShell.label()).append("）\n");
    }



    void refactorStep571(final StringBuilder sb) {
try {
    Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    android.content.pm.ResolveInfo ri = __jinHost.getPackageManager()
            .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
    if (ri != null && ri.activityInfo != null) {
        String lp = ri.activityInfo.packageName;
        sb.append("桌面包名: ").append(lp).append('\n');
        sb.append("桌面入口: ").append(ri.activityInfo.name).append('\n');
        android.content.pm.PackageInfo pi = __jinHost.getPackageManager().getPackageInfo(lp, 0);
        long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        sb.append("桌面版本: ").append(pi.versionName)
                .append("（vc").append(code).append("）\n");
    } else {
        sb.append("桌面: 无法解析\n");
    }
} catch (Exception e) {
    sb.append("桌面信息读取失败: ").append(e).append('\n');
}
    }

    void refactorStep576(final StringBuilder sb) {
sb.append("说明: root 与 Shizuku(root) 支持主用户+分身；Dhizuku 只支持主用户。\n");

sb.append("\n【2. 保护名单（不允许隐藏）】\n");
sb.append("凚自身: ").append(__jinHost.getPackageName()).append('\n');
sb.append("SystemUI: com.android.systemui\n");
try {
    Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    android.content.pm.ResolveInfo ri = __jinHost.getPackageManager()
            .resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
    sb.append("当前桌面: ")
            .append(ri != null && ri.activityInfo != null
                    ? ri.activityInfo.packageName : "无法解析")
            .append('\n');
} catch (Throwable t) {
    sb.append("当前桌面: 读取失败\n");
}

sb.append("\n【3. hide_keys 账本逐条真值】\n");
    }

    static void autoOpt704_2(final Map<String, Integer> counts, final String out, final Object[] __autoOut_autoOpt704_2) {
        String cur = "HEAD";
        counts.put(cur, 0);
        for (String line : out.split("\r?\n")) {
            String t = line.trim();
            if (t.startsWith("@@")) {
                cur = t.substring(2).trim();
                counts.put(cur, 0);
                continue;
            }
            if (!t.isEmpty()) {
                Integer old = counts.get(cur);
                counts.put(cur, (old == null ? 0 : old) + 1);
            }
        }
        StringBuilder seg = new StringBuilder();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            seg.append("@@").append(e.getKey()).append("=").append(e.getValue()).append("  ");
        }
        __autoOut_autoOpt704_2[0] = seg;
    }

    void autoOpt734_4(final int alarm, final int hz, final int ps, final StringBuilder sb, final int stat, final int uidCpu) {
        if (ps == 0) {
            sb.append("  · ps 无输出 → 正在运行的运存口径、耗电审计的 uid 反查都会空；多为 ROM 限制 shell 读进程。\n");
        }
        if (stat == 0) {
            sb.append("  · /proc/<pid>/stat 无输出 → CPU 口径与耗电审计兜底都不可用；常见于 hidepid=2 或缺 readproc 组。\n");
        }
        if (uidCpu == 0) {
            sb.append("  · show_uid_stat 不可读：root 通道请检查内核是否提供该节点；")
                    .append("Shizuku(shell) 属预期，已由 /proc/<pid>/stat 兜底，不影响耗电审计。\n");
        }
        if (alarm <= 1) {
            sb.append("  · Alarm Stats 段为空 → ROM 裁剪了 dumpsys alarm 输出，唤醒次数 / 共跑时长不可用。\n");
        }
        if (hz == 0) {
            sb.append("  · CLK_TCK 取不到 → 兜底按 100 换算，CPU 时长可能有偏差。\n");
        }
        if (ps > 0 && stat > 0 && alarm > 1) {
            sb.append("  · 主要数据源都可读；若页面仍空白，看第三段两页命令的 code / timeout 与段行数。\n");
        }
    }


    void autoOpt699_1(final String[] candidates, final Object[] __autoOut_autoOpt699_1) {
        String full = null;
        String used = null;
        for (String cmd : candidates) {
            PrivShell.Result r = PrivShell.exec(cmd, 45);
            if (r != null && !r.timeout && __jinHost.usableLogcat(r.out)) {
                full = r.out;
                used = cmd;
                break;
            }
        }
        if (full == null) {
            // 最老也最通用的写法：流式抓 6 秒后由 timeout 结束
            PrivShell.Result s = PrivShell.exec("timeout 6 logcat -v threadtime 2>&1", 20);
            if (s != null && __jinHost.usableLogcat(s.out)) {
                full = s.out;
                used = "timeout 6 logcat -v threadtime（流式兜底）";
            }
        }
        __autoOut_autoOpt699_1[0] = full;
        __autoOut_autoOpt699_1[1] = used;
    }


    void autoOpt696_3(final LinearLayout aboutEntry, final Object[] __autoOut_autoOpt696_3) {
        __jinHost.okKeepArrow(aboutEntry);

        // 关于凚下方：检查更新、更新日志、开源项目，排在致谢名单上面
        LinearLayout updateEntry = __jinHost.okRow(R.drawable.ic_update, "检查更新",
                "从 GitHub 获取最新版本", null, null, v -> __jinHost.checkUpdate());
        __jinHost.okKeepArrow(updateEntry);

        LinearLayout changelogEntry = __jinHost.okRow(R.drawable.ic_qp_info, "更新日志",
                "每个版本做了什么", null, null, v -> __jinHost.showChangelogDialog());
        __jinHost.okKeepArrow(changelogEntry);

        LinearLayout openSourceEntry = __jinHost.okRow(R.drawable.ic_download, "开源仓库",
                null, null, null, v -> __jinHost.openExternal(__jinHost.OPEN_SOURCE_URL));
        __jinHost.okKeepArrow(openSourceEntry);

        // 更新日志 / 开源项目下方：致谢名单（赞赏与测试名单，点开查看）
        LinearLayout thanksEntry = __jinHost.okRow(R.drawable.ic_star_filled, "致谢名单",
                "赞赏与测试名单", null, null, null);
        __autoOut_autoOpt696_3[0] = updateEntry;
        __autoOut_autoOpt696_3[1] = changelogEntry;
        __autoOut_autoOpt696_3[2] = openSourceEntry;
        __autoOut_autoOpt696_3[3] = thanksEntry;
    }

    void autoOpt722_3(final String ns, final PrivShell.Result r, final StringBuilder sb, final Object[] __autoOut_autoOpt722_3) {
        int n = 0;
        for (String line : r.out.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq);
            String k = key.toLowerCase(Locale.ROOT);
            if (!(k.contains("theme") || k.contains("icon") || k.contains("launcher")
                    || k.contains("overlay") || k.contains("style"))) {
                continue;
            }
            String v = line.substring(eq + 1);
            if (v.length() > 200) {
                v = v.substring(0, 200) + "…";
            }
            sb.append(ns).append('.').append(key).append(" = ").append(v).append('\n');
            if (++n >= 40) {
                sb.append("…（该分区已截断）\n");
                break;
            }
        }
        __autoOut_autoOpt722_3[0] = n;
    }


    static String diagSuPaths() {
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su",
                "/su/bin/su", "/debug_ramdisk/su"};
        StringBuilder sb = new StringBuilder();
        for (String p : paths) {
            if (new File(p).canExecute()) {
                if (sb.length() > 0) {
                    sb.append('、');
                }
                sb.append(p);
            }
        }
        return sb.length() == 0 ? "未发现（su 不存在或不可执行）" : sb.toString();
    }

    void updateFabDone() {
        if (__jinHost.moveDoneFab == null) {
            return;
        }
        boolean show = __jinHost.moveMode || __jinHost.editMode || (__jinHost.panelMode && __jinHost.quickRemove) || __jinHost.selectMode;
        // 多选态：所有皮肤统一隐藏原本的底部冻结按钮（及一键解冻），只保留单独的多选「⋮」按钮。
        boolean selecting = __jinHost.selectMode;
        if (__jinHost.fabGroup != null) {
            __jinHost.fabGroup.setVisibility(selecting ? android.view.View.INVISIBLE : android.view.View.VISIBLE);
        }
        if (selecting) {
            __jinHost.fabExpanded = false;
            if (__jinHost.unfreezeFab != null) {
                __jinHost.unfreezeFab.animate().cancel();
                __jinHost.unfreezeFab.setVisibility(android.view.View.GONE);
            }
        }
        __jinHost.moveDoneFab.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            __jinHost.applyMoveDoneFabSkin();
            // 多选态显示「⋮」（点开批量操作单），其余模式仍是「完成」勾选
            if (__jinHost.moveDoneFab instanceof ImageButton) {
                ((ImageButton) __jinHost.moveDoneFab).setImageResource(__jinHost.selectMode
                        ? R.drawable.ic_more_vert_badge : R.drawable.ic_check_badge);
            }
            __jinHost.moveDoneFab.setContentDescription(__jinHost.selectMode ? "多选操作"
                    : __jinHost.editMode ? "完成移除" : "完成移动图标");
            __jinHost.moveDoneFab.post(__jinHost::positionMoveDoneFab);
            if (__jinHost.fabGroup != null) {
                __jinHost.fabGroup.post(__jinHost::positionMoveDoneFab);
            }
        }
    }

    void downloadAndInstallUpdate(String url, String expectSha, String version) {
        if (url == null || url.isEmpty()) {
            // 资产里没有直链：给出口让用户去发布页自己下
            __jinHost.showUpdateDownloadFailed(url, expectSha, version);
            return;
        }
        if (__jinHost.updateDownloadThread != null && __jinHost.updateDownloadThread.isAlive()) {
            __jinHost.toast("正在下载，请稍候");
            return;
        }
        final File dir = new File(__jinHost.getCacheDir(), "update");
        if (!dir.exists() && !dir.mkdirs()) {
            __jinHost.toast("无法创建下载目录");
            return;
        }
        final File out = new File(dir, "Jin-" + version + ".apk");
        if (out.exists()) {
            //noinspection ResultOfMethodCallIgnored
            out.delete();
        }
        __jinHost.updateDownloadCancelled = false;
        // 下载进度 UI：模态卡片（右上角「最小化」）↔ 可拖动悬挂胶囊，共享同一份进度
        final FreezeListActivity.UpdateDownloadUI ui = __jinHost.new UpdateDownloadUI(url, expectSha, version);
        ui.showCard();

        __jinHost.autoOpt675_3(expectSha, out, ui, url, version);
        __jinHost.updateDownloadThread.start();
    }


    void showChangelogDialog() {
        int pad = Ui.dp(__jinHost, 18);
        LinearLayout card = __jinHost.createVerticalBox();
        card.setPadding(pad, pad, pad, 0);

        TextView title = Ui.text(__jinHost, "更新日志", 19, Ui.TEXT_PRIMARY, true);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        StringBuilder raw = new StringBuilder();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(__jinHost.getResources().openRawResource(R.raw.changelog),
                        java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (raw.length() > 0) {
                    raw.append('\n');
                }
                raw.append(line);
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取更新日志失败", e);
        }

        String changelog = raw.toString();
        android.text.SpannableString log = new android.text.SpannableString(changelog);
        __jinHost.autoOpt665_3(changelog, log);
        Object[] __autoOut_autoOpt700_1 = new Object[1];
        __jinHost.autoOpt700_1(card, log, __autoOut_autoOpt700_1);
        TextView close = (TextView) __autoOut_autoOpt700_1[0];
        __jinHost.showAboutSizedDialog(card, close, "changelog");
    }

    void downloadUpdateToFile(String url, File out, FreezeListActivity.UpdateDownloadUI ui) throws Exception {
        java.net.HttpURLConnection c = null;
        java.io.InputStream in = null;
        java.io.OutputStream os = null;
        try {
            c = __jinHost.openUpdateConnection(url);
            final int total = c.getContentLength();
            in = c.getInputStream();
            os = new java.io.FileOutputStream(out);
            byte[] buf = new byte[65536];
            long got = 0;
            int n;
            long lastPush = 0;
            while ((n = in.read(buf)) > 0) {
                if (__jinHost.updateDownloadCancelled) {
                    throw new InterruptedException();
                }
                os.write(buf, 0, n);
                got += n;
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastPush >= 120) {
                    lastPush = now;
                    final long g = got;
                    final int p = total > 0 ? (int) (g * 1000 / total) : -1;
                    final String label = p >= 0 ? (p / 10) + "%" : (g / 1024) + " KB";
                    __jinHost.runOnUiThread(() -> ui.onProgress(p, label));
                }
            }
            os.flush();
        } finally {
            __jinHost.autoOpt688_0(c, in, os);
        }
    }


    void rootOpt640_3(final StringBuilder sb, final int[] counts) {
        sb.append("汇总: 系统位真隐藏 ").append(counts[0])
                .append("，仅账本意图 ").append(counts[1])
                .append("，已卸载 ").append(counts[2]).append('\n');
    }

    void rootOpt637(final StringBuilder sb) {
        PrivShell.Result id = PrivShell.exec("id", 8);
        sb.append("id: ").append(id == null || id.out == null ? "无返回" : id.out.trim()).append('\n');
        sb.append("su 二进制: ").append(__jinHost.diagSuPaths()).append('\n');

        sb.append("Shizuku: ").append(__jinHost.diagShizukuLine()).append('\n');
        sb.append("Dhizuku: ").append(__jinHost.diagDhizukuLine()).append('\n');
    }

    void rootOpt641_1(final StringBuilder sb, final List<String> keys, final int[] counts) {
        if (keys.size() > counts[5]) {
            sb.append("  …（还有 ").append(keys.size() - counts[5]).append(" 条未展开）\n");
        }
        sb.append("汇总: 暂停 ").append(counts[0]).append("，停用 ").append(counts[1])
                .append("，正常 ").append(counts[2]).append("，未安装 ").append(counts[3])
                .append("，分身 ").append(counts[4]).append('\n');
    }

    void rootOpt644_0(final String key, final String pkg, final int uid, final boolean disabled, final boolean suspended, final boolean hasEntry, final List<String[]> rows, final StringBuilder sh) {
        rows.add(new String[]{key, disabled ? "停用" : "暂停", hasEntry ? "有" : "无", ""});
        sh.append("echo '@@").append(key).append("'; ")
                .append("cmd package resolve-activity --brief")
                .append(uid != 0 ? " --user " + uid : "")
                .append(" -a android.intent.action.MAIN ")
                .append("-c android.intent.category.LAUNCHER ").append(pkg)
                .append(" 2>&1 | tail -1; ");
    }

    void autoOpt657_3(final int radiusPx, final LinearLayout shell) {
        Ui.applyDialogBg(shell);
        shell.setClipToOutline(true);
        shell.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        });
    }


    void autoOpt665_3(final String changelog, final android.text.SpannableString log) {
        Matcher versions = Pattern.compile("(?m)^[vV]\\S+\\s*·\\s*\\d{4}-\\d{2}-\\d{2}$")
                .matcher(changelog);
        while (versions.find()) {
            log.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    versions.start(), versions.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            log.setSpan(new android.text.style.ForegroundColorSpan(Ui.wpPrimary(__jinHost)),
                    versions.start(), versions.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            log.setSpan(new android.text.style.RelativeSizeSpan(1.12f),
                    versions.start(), versions.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    void autoOpt666_2(final ImageView icon) {
        icon.setImageResource(R.drawable.ic_launcher);
        // logo 圆角：按圆角矩形裁切，与弹窗卡片的圆角观感一致
        final int logoRadius = Ui.dp(__jinHost, 14);
        icon.setClipToOutline(true);
        icon.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), logoRadius);
            }
        });
    }

    void autoOpt700_1(final LinearLayout card, final android.text.SpannableString log, final Object[] __autoOut_autoOpt700_1) {
        TextView content = Ui.text(__jinHost, log, 12, Ui.TEXT_SECONDARY, false);
        content.setTag(com.jin.freeze.core.LangManager.SKIP_TAG);
        content.setLineSpacing(Ui.dp(__jinHost, 5), 1f);
        content.setPadding(0, Ui.dp(__jinHost, 12), 0, 0);
        card.addView(content);

        TextView close = new TextView(__jinHost);
        close.setText("返回");
        close.setTextSize(14);
        close.setTypeface(null, android.graphics.Typeface.BOLD);
        close.setTextColor(Ui.color(__jinHost, R.color.blue));
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, 0, 0, 0);
        __autoOut_autoOpt700_1[0] = close;
    }

    void autoOpt688_0(final java.net.HttpURLConnection c, final java.io.InputStream in, final java.io.OutputStream os) {
        if (os != null) {
            try {
                os.close();
            } catch (Exception ignored) {
            }
        }
        if (in != null) {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
        if (c != null) {
            c.disconnect();
        }
    }


    void rootOpt634(final StringBuilder sb) {
        sb.append("App 侧偏好: lock_freeze_enabled=")
                .append(String.valueOf(__jinHost.prefs().getAll().get("lock_freeze_enabled")))
                .append("，lock_freeze_delay_seconds=")
                .append(String.valueOf(__jinHost.prefs().getAll().get("lock_freeze_delay_seconds")))
                .append("，swipe_freeze_enabled=")
                .append(String.valueOf(__jinHost.prefs().getAll().get("swipe_freeze_enabled"))).append('\n');
        sb.append("LSPosed 新功能偏好: silent_open_enabled(静默打开)=")
                .append(LspFreezePrefs.silentOpenEnabled(__jinHost))
                .append("，keep_launcher_icon=").append(LspFreezePrefs.keepLauncherIcon(__jinHost)).append('\n');
        sb.append("专属 Shizuku 服务: 已连接=").append(ShizukuLite.ready())
                .append("，sz_swipe_enabled=").append(ShizukuLite.enabled(__jinHost))
                .append("，sz_lock_enabled=").append(ShizukuLite.lockEnabled(__jinHost))
                .append("，sz_lock_delay=").append(ShizukuLite.lockDelaySeconds(__jinHost)).append("s\n");
        sb.append("隐藏应用: hide_mode=").append(HideSupport.modeOn(__jinHost))
                .append("，可用=").append(HideSupport.available(__jinHost))
                .append("，账本条目=").append(HideSupport.hiddenIntentKeys(__jinHost).size())
                .append("（逐条真值见 hide_state.txt）\n");
        sb.append("判定: 两者不一致时以文件为准——system_server 只认文件；开关没写进文件就不会生效。\n");
    }

    void rootOpt635(final StringBuilder sb, final String full) {
        // 专用 tag 摘要：锁屏/划卡 hook、暂停、配置读取，排查时先看这一块
        StringBuilder hits = new StringBuilder();
        int hitCount = 0;
        for (String line : full.split("\r?\n")) {
            if (line.contains("JinLockFreeze") || line.contains("JinSwipeFreeze")
                    || line.contains("JinFreeze") || line.contains("JinHookConfig")
                    || line.contains("JinPm") || line.contains("JinLite")
                    || line.contains("DoL") || line.contains("dhizuku")
                    || line.contains("com.jin.freeze")
                    || line.contains("JinHookDiag")
                    || line.contains("ColorOS 桌面") || line.contains("LauncherApps 候选")
                    || line.contains("suspend") || line.contains("disable-user")) {
                hits.append(line).append('\n');
                hitCount++;
            }
        }
        sb.append("\n[专用 tag 命中 ").append(hitCount).append(" 行]\n");
        sb.append(hitCount == 0
                ? "（没有命中：说明这段时间 hook 没打日志，或复现操作发生在 5 分钟之前）\n"
                : __jinHost.tailLines(hits.toString(), 400));
        sb.append("\n[完整日志尾部]\n").append(__jinHost.tailChars(full, 1500 * 1024)).append('\n');
    }




    void rootOpt638(final StringBuilder sb) {
        try {
            PrivShell.Result props = PrivShell.exec("getprop", 15);
            if (props != null && props.out != null) {
                int n = 0;
                for (String line : props.out.split("\\r?\\n")) {
                    String t = line.trim();
                    if (!(t.contains("ro.build.") || t.contains("ro.product.")
                            || t.contains("ro.miui.") || t.contains("ro.soc")
                            || t.contains("ro.system.") || t.contains("ro.vendor.")
                            || t.contains("ro.boot.") || t.contains("ro.config.")
                            || t.contains("persist.sys."))) {
                        continue;
                    }
                    sb.append(t).append('\n');
                    if (++n >= 240) {
                        sb.append("…（已截断）\n");
                        break;
                    }
                }
            }
        } catch (Exception e) {
            sb.append("读取失败: ").append(e).append('\n');
        }
    }

    File rootOpt614(final File cache, final String name) throws IOException {
        __jinHost.deleteRecursively(cache);
        if (!cache.exists() && !cache.mkdirs()) {
            throw new IOException("无法创建缓存目录");
        }
        __jinHost.writeDiagFile(new File(cache, "device_info.txt"), __jinHost.buildDiagDeviceInfo());
        __jinHost.writeDiagFile(new File(cache, "theme_icon.txt"), __jinHost.buildDiagThemeIcon(cache));
        __jinHost.writeDiagFile(new File(cache, "prefs.txt"), __jinHost.buildDiagPrefs());
        __jinHost.writeDiagFile(new File(cache, "logcat_5min.txt"), __jinHost.collectDiagLogcat());
        __jinHost.writeDiagFile(new File(cache, "last_pm.txt"), __jinHost.buildDiagLastPm());
        __jinHost.writeDiagFile(new File(cache, "freeze_state.txt"), __jinHost.buildDiagFreezeState());
        __jinHost.writeDiagFile(new File(cache, "style_state.txt"), __jinHost.buildDiagStyleTruth());
        __jinHost.writeDiagFile(new File(cache, "mode_state.txt"), __jinHost.buildDiagModeState());
        // mode_state 生成时已触发一次诊断查询，QueryShield/HookDiag 计数均已落盘
        __jinHost.writeDiagFile(new File(cache, "hook_hits.txt"), buildDiagHookHits());
        __jinHost.writeDiagFile(new File(cache, "hook_events.txt"), buildDiagHookEvents());
        __jinHost.writeDiagFile(new File(cache, "crash_anr.txt"), buildDiagCrashAnr());
        __jinHost.writeDiagFile(new File(cache, "migrate_last.txt"), __jinHost.buildDiagLastMigrate());
        __jinHost.writeDiagFile(new File(cache, "tomb_lite.txt"), TombCapability.buildReport(__jinHost));
        __jinHost.writeDiagFile(new File(cache, "hide_state.txt"), __jinHost.buildDiagHideState());
        __jinHost.writeDiagFile(new File(cache, "freeze_actions.txt"), __jinHost.buildDiagActions());
        __jinHost.writeDiagFile(new File(cache, "lsp_channel.txt"), __jinHost.lspStatusController.buildDiagLspChannel());
        __jinHost.writeDiagFile(new File(cache, "proc_stats.txt"), __jinHost.buildDiagProcStats());
        __jinHost.writeDiagFile(new File(cache, "说明.txt"), __jinHost.buildDiagReadme());
        File zip = new File(__jinHost.getCacheDir(), name);
        __jinHost.zipDiagDir(cache, zip);
        File saved = __jinHost.saveDiagZip(zip, name);
        zip.delete();
        return saved;
    }

    void rootOpt633(final StringBuilder sb) {
        String cfgPath = "/data/system/jin_freeze_list.json";
        sb.append("状态: ").append(__jinHost.oneLineDiag(PrivShell.exec(
                "stat -c '大小=%s 字节  修改=%y' " + cfgPath + " 2>&1", 10), 300)).append('\n');
        PrivShell.Result cfg = PrivShell.exec("cat " + cfgPath + " 2>&1", 20);
        String rawCfg = cfg == null || cfg.out == null ? "" : cfg.out.trim();
        if (rawCfg.isEmpty()) {
            sb.append("内容: （空）\n");
        } else if (rawCfg.toLowerCase(Locale.ROOT).contains("no such file")) {
            sb.append("内容: 文件不存在 —— 划卡/锁屏冻结一定不会生效（凚 没能把配置写进 /data/system）。\n");
        } else {
            try {
                JSONObject o = new JSONObject(rawCfg);
                JSONArray pk = o.optJSONArray("packages");
                JSONObject tags = o.optJSONObject("tags");
                JSONArray sel = o.optJSONArray("selected");
                JSONArray lockTags = o.optJSONArray("lock_tags");
                __jinHost.autoOpt717_4(lockTags, o, pk, sb, sel, tags);
                JSONArray hidden = o.optJSONArray("hidden");
                sb.append("hidden(隐藏意图)=")
                        .append(hidden == null ? 0 : hidden.length()).append(" 个\n");
            } catch (Exception e) {
                sb.append("解析失败（").append(e.getClass().getSimpleName())
                        .append("），原文前 2000 字:\n").append(__jinHost.cutDiagText(rawCfg, 2000)).append('\n');
            }
        }
    }

    void autoOpt717_4(final JSONArray lockTags, final JSONObject o, final JSONArray pk, final StringBuilder sb, final JSONArray sel, final JSONObject tags) {
        sb.append("enabled(划卡冻结)=").append(o.optBoolean("enabled")).append('\n');
        sb.append("lock_enabled(锁屏冻结)=").append(o.optBoolean("lock_enabled")).append('\n');
        sb.append("lock_delay(锁屏延时秒)=").append(o.optInt("lock_delay")).append('\n');
        sb.append("packages=").append(pk == null ? 0 : pk.length()).append(" 个\n");
        sb.append("tags=").append(tags == null ? 0 : tags.length()).append(" 个应用有分组\n");
        sb.append("selected(划卡分组)=")
                .append(sel == null ? "未设置（全选）" : sel.length() + " 个").append('\n');
        sb.append("lock_tags(锁屏分组)=")
                .append(lockTags == null ? "未设置（全选）" : lockTags.length() + " 个").append('\n');
        sb.append("silent_open(静默打开置灰图标)=").append(o.optBoolean("silent_open"))
                .append("，suspend(保留桌面图标)=").append(o.optBoolean("suspend")).append('\n');
    }

    void rootOpt641_0(final String key, final PackageManager pm, final StringBuilder sb, final int[] counts) {
        String pkg = __jinHost.packagePart(key);
        int uid = __jinHost.userIdPart(key);
        String label = __jinHost.labelFor(key);
        boolean installed = true;
        boolean enabled = true;
        String setting = "?";
        Boolean suspended = null;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            enabled = ai.enabled;
            try {
                setting = __jinHost.enabledSettingName(pm.getApplicationEnabledSetting(pkg));
            } catch (Throwable ignore) {
            }
            if (uid == 0) {
                try {
                    suspended = pm.isPackageSuspended(pkg);
                } catch (Throwable ignore) {
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            installed = false;
        }
        __jinHost.autoOpt709_2(counts, enabled, installed, key, label, sb, setting, suspended, uid);
    }

    void autoOpt709_2(final int[] counts, final boolean enabled, final boolean installed, final String key, final String label, final StringBuilder sb, final String setting, final Boolean suspended, final int uid) {
        if (!installed) {
            counts[3]++;
        } else if (uid != 0) {
            counts[4]++;
        } else if (Boolean.TRUE.equals(suspended)) {
            counts[0]++;
        } else if (!enabled) {
            counts[1]++;
        } else {
            counts[2]++;
        }
        __jinHost.appendDiagFreezeEntry(sb, counts, key, label, installed, enabled, setting, suspended);
    }

    void rootOpt636(final String[][] probes, final Map<String, Integer> lines, final StringBuilder sb) {
        for (String[] p : probes) {
            Object[] __autoOut_autoOpt704_4 = new Object[5];
            __jinHost.autoOpt704_4(p, __autoOut_autoOpt704_4);
            int timeout = ((Integer) __autoOut_autoOpt704_4[0]).intValue();
            PrivShell.Result r = (PrivShell.Result) __autoOut_autoOpt704_4[1];
            String out = (String) __autoOut_autoOpt704_4[2];
            int n = ((Integer) __autoOut_autoOpt704_4[3]).intValue();
            String first = (String) __autoOut_autoOpt704_4[4];
            lines.put(p[0], n);
            if (first.length() > 68) {
                first = first.substring(0, 68) + "…";
            }
            sb.append("  [").append(p[0]).append("] ").append(p[1]).append('\n');
            sb.append("    code=").append(r == null ? "null" : r.code)
                    .append(" timeout=").append(r == null ? "null" : r.timeout)
                    .append(" 非空行=").append(n)
                    .append(" 超时上限=").append(timeout).append("s\n");
            if (!first.isEmpty()) {
                sb.append("    首行=").append(first).append('\n');
            }
            if (n == 0) {
                String err = out.trim();
                sb.append("    返回=").append(err.isEmpty() ? "(空)"
                        : err.substring(0, Math.min(90, err.length()))).append('\n');
            }
        }
        sb.append('\n');
    }

    void autoOpt704_4(final String[] p, final Object[] __autoOut_autoOpt704_4) {
        int timeout = Integer.parseInt(p[3]);
        PrivShell.Result r = null;
        try {
            r = PrivShell.exec(p[2], timeout);
        } catch (Throwable ignored) {
        }
        String out = r == null || r.out == null ? "" : r.out;
        int n = 0;
        String first = "";
        for (String l : out.split("\r?\n")) {
            if (l.trim().isEmpty()) {
                continue;
            }
            n++;
            if (first.isEmpty()) {
                first = l.trim();
            }
        }
        __autoOut_autoOpt704_4[0] = timeout;
        __autoOut_autoOpt704_4[1] = r;
        __autoOut_autoOpt704_4[2] = out;
        __autoOut_autoOpt704_4[3] = n;
        __autoOut_autoOpt704_4[4] = first;
    }

    void rootOpt615(final File f, final String msg) {
        __jinHost.main.post(() -> {
            __jinHost.dismissDiagProgress();
            __jinHost.diagExporting = false;
            if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                return;
            }
            if (f == null) {
                __jinHost.compactCard("诊断包导出失败",
                        "写入 " + __jinHost.DIAG_DIR + " 失败：" + msg,
                        null, new String[]{"知道了"}, new Runnable[]{null});
                return;
            }
            __jinHost.compactCard("诊断包已导出", f.getAbsolutePath()
                            + "\n\n包含：设备与 ROM 信息、主题图标专项（桌面/主题包、"
                            + "主题设置键、名单内示例图标 PNG）、设置快照、最近 5 分钟 logcat"
                            + "（含 hook 专用 tag）、名单应用冻结状态、hook 配置真值、"
                            + "即停(LSPosed) 专项（四种方式能力探测、cgroup 布局与可写性、"
                            + "hook 加载时间、失败原因）、"
                            + "LSPosed 作用域、隐藏应用真值、Shizuku/Dhizuku 通道、"
                            + "最近 50 条操作流水（含隐藏操作）、"
                            + "LSPosed 通道专项（开关真值、hook 装载、冻结应用入口能否解析、"
                            + "DoL 命中与异常计数）、"
                            + "进程读数专项（正在运行 / 耗电审计逐源探测与段级统计）、"
                            + "执行方式专项（通道快照、桌面补全计数、"
                            + "账本方式对系统真值逐条比对、最近一次迁移批次结论）、"
                            + "hook 命中统计与持久事件时间线、"
                            + "崩溃/ANR 摘要（App 未捕获异常、crash 缓冲区、最近 ANR）。"
                            + "\n不收集：账号、IMEI、手机号、通讯录权限；不含名单外的应用。",
                    null, new String[]{"直接查看", "复制路径", "直接分享", "关闭"},
                    new Runnable[]{() -> DirOpen.open(__jinHost, f.getAbsolutePath()), () -> {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                __jinHost.getSystemService(__jinHost.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("诊断包路径", f.getAbsolutePath()));
                        __jinHost.toast("路径已复制");
                    }, () -> ApkExportDone.shareFile(__jinHost, f.getAbsolutePath(),
                            "application/zip", "分享诊断包", "诊断包已被移走，分享不了"), null});
        });
    }

    void rootOpt640_2(final String key, final StringBuilder sb, final Set<String> listed, final int[] counts) {
        Object[] __autoOut_autoOpt702_1 = new Object[9];
        __jinHost.autoOpt702_1(key, __autoOut_autoOpt702_1);
        String pkg = (String) __autoOut_autoOpt702_1[0];
        int uid = ((Integer) __autoOut_autoOpt702_1[1]).intValue();
        String label = (String) __autoOut_autoOpt702_1[2];
        boolean system = ((Boolean) __autoOut_autoOpt702_1[3]).booleanValue();
        Boolean intent = (Boolean) __autoOut_autoOpt702_1[4];
        boolean installed = ((Boolean) __autoOut_autoOpt702_1[5]).booleanValue();
        boolean enabled = ((Boolean) __autoOut_autoOpt702_1[6]).booleanValue();
        String setting = (String) __autoOut_autoOpt702_1[7];
        Boolean suspended = (Boolean) __autoOut_autoOpt702_1[8];
        try {
            ApplicationInfo ai = __jinHost.getPackageManager().getApplicationInfo(
                    pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            enabled = ai.enabled;
            setting = __jinHost.enabledSettingName(__jinHost.getPackageManager().getApplicationEnabledSetting(pkg));
            if (uid == 0) {
                try {
                    suspended = __jinHost.getPackageManager().isPackageSuspended(pkg);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            installed = false;
            counts[2]++;
        }
        if (system && !Boolean.FALSE.equals(intent)) {
            counts[0]++;
        } else if (!system) {
            counts[1]++;
        }
        __jinHost.appendHiddenDiagEntry(sb, key, label, listed, installed, system, intent, enabled, setting, suspended);
    }

    void autoOpt702_1(final String key, final Object[] __autoOut_autoOpt702_1) {
        String pkg = HideSupport.pkgOf(key);
        int uid = HideSupport.userIdOf(key);
        String label = __jinHost.labelFor(key);
        boolean system;
        try {
            system = HideSupport.systemHiddenOne(__jinHost, pkg, uid);
        } catch (Throwable t) {
            system = false;
        }
        Boolean intent = null;
        try {
            intent = HideSupport.hiddenOne(__jinHost, pkg, uid);
        } catch (Throwable ignored) {
        }
        boolean installed = true;
        boolean enabled = true;
        String setting = "?";
        Boolean suspended = null;
        __autoOut_autoOpt702_1[0] = pkg;
        __autoOut_autoOpt702_1[1] = uid;
        __autoOut_autoOpt702_1[2] = label;
        __autoOut_autoOpt702_1[3] = system;
        __autoOut_autoOpt702_1[4] = intent;
        __autoOut_autoOpt702_1[5] = installed;
        __autoOut_autoOpt702_1[6] = enabled;
        __autoOut_autoOpt702_1[7] = setting;
        __autoOut_autoOpt702_1[8] = suspended;
    }

    void autoOpt675_3(final String expectSha, final File out, final FreezeListActivity.UpdateDownloadUI ui, final String url, final String version) {
        __jinHost.updateDownloadThread = new Thread(() -> {
            try {
                __jinHost.downloadUpdateToFile(url, out, ui);
                if (__jinHost.updateDownloadCancelled) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    __jinHost.runOnUiThread(ui::close);
                    return;
                }
                String sha = __jinHost.sha256OfFile(out.getAbsolutePath());
                if (expectSha != null && !expectSha.isEmpty()
                        && !sha.equalsIgnoreCase(expectSha)) {
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                    __jinHost.runOnUiThread(() -> {
                        ui.close();
                        __jinHost.showUpdateDownloadFailed(url, expectSha, version);
                    });
                    return;
                }
                __jinHost.runOnUiThread(() -> {
                    ui.close();
                    __jinHost.installUpdateApk(out);
                });
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                if (__jinHost.updateDownloadCancelled || e instanceof InterruptedException) {
                    __jinHost.runOnUiThread(ui::close);
                    return;
                }
                __jinHost.runOnUiThread(() -> {
                    ui.close();
                    __jinHost.showUpdateDownloadFailed(url, expectSha, version);
                });
            }
        }, "jin-update-download");
    }
}