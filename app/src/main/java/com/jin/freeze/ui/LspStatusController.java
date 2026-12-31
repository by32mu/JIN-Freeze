package com.jin.freeze.ui;

import com.jin.freeze.core.lsp.LspFreezePrefs;

import com.jin.freeze.xposed.hook.DoLHook;
import com.jin.freeze.xposed.hook.QueryShield;

import com.jin.freeze.core.lsp.LspStatus;

import android.content.pm.PackageManager;
import android.util.Base64;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.jin.freeze.JinApp;
import com.jin.freeze.R;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** LSPosed Hook 状态弹窗、诊断导出与作用域解析。 */
final class LspStatusController {
    private final FreezeListActivity __jinHost;

    boolean serviceDotPingSent;

    LspStatusController(FreezeListActivity host) {
        this.__jinHost = host;
    }

    void appendDiagLspScope(StringBuilder sb) {
        sb.append("\n【4. LSPosed 作用域（锁屏/划卡冻结的前置条件）】\n");
        sb.append("说明: 作用域必须勾「系统框架（android）」，否则锁屏/划卡冻结不会触发。\n");
        sb.append("目录:\n").append(__jinHost.indentDiag(PrivShell.exec(
                "ls -ld /data/adb/lspd /data/adb/lspd/config /data/adb/modules/zygisk_lsposed 2>&1", 10)))
                .append('\n');
        sb.append("真实作用域（读取 LSPosed 数据库 scope 表）:\n  ")
                .append(__jinHost.lspStatusController.buildLsposedScopeDiag().trim().replace("\n", "\n  ")).append('\n');
    }



    void appendDiagLspHeartbeat(StringBuilder sb) {
        sb.append("\n【3. LSPosed 心跳（证明 hook 进了 system_server）】\n");
        String hb = "/data/system/jin_freeze_hb";
        sb.append("状态: ").append(__jinHost.oneLineDiag(PrivShell.exec(
                "stat -c '大小=%s 字节  修改=%y' " + hb + " 2>&1", 10), 300)).append('\n');
        sb.append("内容: ").append(__jinHost.oneLineDiag(
                PrivShell.exec("cat " + hb + " 2>&1 | head -c 500", 10), 500)).append('\n');
        sb.append("说明: 心跳只证明模块本体进了 system_server；\n"
                + "      锁屏冻结是否注册成功要看 logcat 里的 JinLockFreeze（已注册 / 等待 AMS 就绪超时）。\n");
    }



    static String diagLspStat() {
        String awk = "/DoL 解冻并重新解析/{a++} /DoL resolveActivity 完成/{b++} "
                + "/DoL 清除 suspend 标记/{e++} /DoL 异常/{c++} /QueryShield restore/{d++} "
                + "END{printf \"解冻=%d 重新解析=%d 清suspend=%d 异常=%d 补入口=%d\", a, b, e, c, d}";
        PrivShell.Result r = PrivShell.exec("logcat -d 2>/dev/null | grep -E 'DoL |QueryShield ' | awk '"
                + awk + "'", 45);
        if (r == null || r.out == null || r.out.trim().isEmpty()) {
            return "（无记录）";
        }
        return r.out.trim();
    }



    void appendDiagLspEntryVerification(StringBuilder sb, boolean fileLauncher) {
        // ---- 4. 桌面始终显示：逐应用验证 ----
        sb.append("\n【4. 桌面始终显示：逐应用验证】\n");
        sb.append("判据: 被停用/暂停的名单应用，用系统命令能否解析出 LAUNCHER 入口。\n");
        sb.append("      能解析 = PMS 查询通道（QueryShield）正常；ColorOS 等桌面还会另查 LauncherApps\n");
        sb.append("      isPackageEnabled/isActivityEnabled/getApplicationInfo，需看 hook_hits.txt 的\n");
        sb.append("      『ColorOS 桌面保活』命中计数，不能只看这里的 resolve-activity。\n");
        Set<String> rawKeys = __jinHost.prefs().getStringSet(__jinHost.KEY_PKGS, Collections.emptySet());
        List<String> keys = new ArrayList<>(rawKeys);
        Collections.sort(keys);
        PackageManager pm = __jinHost.getPackageManager();
        List<String[]> rows = new ArrayList<>();
        StringBuilder sh = new StringBuilder();
        rootOpt611(keys, pm, rows, sh);
        if (rows.isEmpty()) {
            sb.append("名单里没有被停用/暂停的应用，无需验证（先冻结一个再看）。\n");
        } else {
            rootOpt610(sh, rows);
            rootOpt609(sb, rows);
            if (!fileLauncher) {
                sb.append("注: 开关当前是关的，上面失败属正常；只有「开」的时候才要求能解析到入口。\n");
            }
        }
    }



    void appendDiagLspConclusion(StringBuilder sb, String hookLines, String liveStat, boolean fileLink) {
        // ---- 6. 结论与建议 ----
        sb.append("\n【6. 结论】\n");
        Object[] __autoOut_autoOpt728_4 = new Object[5];
        autoOpt728_4(hookLines, liveStat, sb, __autoOut_autoOpt728_4);
        boolean qsLoaded = ((Boolean) __autoOut_autoOpt728_4[0]).booleanValue();
        boolean dolLoaded = ((Boolean) __autoOut_autoOpt728_4[1]).booleanValue();
        boolean dolHit = ((Boolean) __autoOut_autoOpt728_4[2]).booleanValue();
        int qsN = ((Integer) __autoOut_autoOpt728_4[3]).intValue();
        int dolN = ((Integer) __autoOut_autoOpt728_4[4]).intValue();
        if (!qsLoaded && qsN == 0 || !dolLoaded && dolN == 0) {
            sb.append("  先确认 LSPosed 作用域勾了「系统框架」，再重启；重启后 1 分钟内复现并导出诊断包。\n");
        }
        if (qsN > 0) {
            sb.append("· 补入口有记录但仍看不到图标 → 不是 PMS 层的问题：先看 hook_hits.txt 的\n"
                    + "  『ColorOS 桌面保活』是否命中；命中=0 说明桌面走的是别的接口，\n"
                    + "  有命中再看桌面是否刷新（重启桌面或重启手机等 1 分钟）。\n");
        }
        if (dolHit && !fileLink) {
            sb.append("· 有解冻记录但 link_thaw 是关的 → 那是「桌面始终显示」或静默打开触发的解冻，不算免解链。\n");
        }
        sb.append("· 判定顺序: 1 开关真值 → 2 hook 装载 → 4 逐应用入口 → 5 DoL 命中。\n");
        sb.append("· 复现动作要在导出前 5 分钟内完成，否则 logcat 缓冲区可能已经滚掉。\n");
    }



    boolean[] appendDiagLspSwitchFacts(StringBuilder sb) {
        // ---- 1. 开关真值 ----
        boolean fileLauncher = false, fileLink = false, fileSuspend = false, fileSilent = false;
        String tombMode = "";
        int pkgCount = 0;
        boolean cfgOk = false;
        String rawCfg = "";
        PrivShell.Result cfg = PrivShell.exec("cat /data/system/jin_freeze_list.json 2>&1", 20);
        rawCfg = cfg == null || cfg.out == null ? "" : cfg.out.trim();
        if (!rawCfg.isEmpty() && !rawCfg.toLowerCase(Locale.ROOT).contains("no such file")) {
            try {
                JSONObject o = new JSONObject(rawCfg);
                fileLauncher = o.optBoolean("launcher_show", false);
                fileLink = o.optBoolean("link_thaw", false);
                fileSuspend = o.optBoolean("suspend", false);
                fileSilent = o.optBoolean("silent_open", false);
                tombMode = o.optString("tomb_mode", "");
                JSONArray pk = o.optJSONArray("packages");
                pkgCount = pk == null ? 0 : pk.length();
                cfgOk = true;
            } catch (Exception e) {
                sb.append("配置解析失败: ").append(e).append('\n');
            }
        }
        autoOpt693_3(cfgOk, fileLauncher, fileLink, fileSilent, fileSuspend, pkgCount, sb, tombMode);
        return new boolean[]{fileLauncher, fileLink};
    }



    String buildDiagLspChannel() {
        StringBuilder sb = new StringBuilder();
        sb.append("凚 LSPosed 通道专项：桌面始终显示冻结图标 / 网页免解链启动\n");
        sb.append("==========================================================\n");
        sb.append("生成时间: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new Date())).append('\n');
        sb.append("凚版本: ").append(__jinHost.aboutVersionText()).append('\n');
        sb.append("原理: 「桌面始终显示」= system_server 里 QueryShield 给 PMS 查询补冻结包入口；\n");
        sb.append("      「网页免解链」= DoLHook 在 ActivityStarter.executeRequest 上先解冻再放行。\n");
        sb.append("      两者都要求 LSPosed 作用域包含「系统框架」，且开机时注入成功。\n");

        boolean[] lspFacts = appendDiagLspSwitchFacts(sb);
        boolean fileLauncher = lspFacts[0];
        boolean fileLink = lspFacts[1];

        // ---- 2. hook 装载 ----
        sb.append("\n【2. hook 装载状态】\n");
        sb.append("LSPosed 模块: ").append(LspStatus.moduleActive() ? "已生效" : "未生效/未检测到").append('\n');
        PrivShell.Result st = PrivShell.exec("cat /data/system/jin_hook_status 2>&1", 10);
        String status = st == null || st.out == null ? "" : st.out.trim();
        sb.append("jin_hook_status: ").append(status.isEmpty() ? "（空/不存在）" : status).append('\n');
        Object[] __autoOut_autoOpt696_4 = new Object[2];
        autoOpt696_4(fileLauncher, sb, __autoOut_autoOpt696_4);
        String hookLines = (String) __autoOut_autoOpt696_4[0];
        String liveStat = (String) __autoOut_autoOpt696_4[1];

        appendDiagLspConclusion(sb, hookLines, liveStat, fileLink);
        return sb.toString();
    }



    String buildLsposedScopeDiag() {
        String src = "/data/adb/lspd/config/modules_config.db";
        String dest = new File(__jinHost.getCacheDir(), "lspd_scope.db").getAbsolutePath();
        StringBuilder sb = new StringBuilder();
        try {
            // 经 root 通道把主库 base64 取回，避免直接 cp 到应用目录时的 SELinux/属主问题
            PrivShell.Result r = PrivShell.exec("base64 " + src + " 2>/dev/null", 30);
            String b64 = r == null || r.out == null ? "" : r.out.replaceAll("\\s+", "");
            if (b64.isEmpty()) {
                return "无法读取 modules_config.db（root 通道不可用或文件不存在），请在 LSPosed 里手动确认作用域。";
            }
            try (FileOutputStream out = new FileOutputStream(dest)) {
                out.write(Base64.decode(b64, Base64.DEFAULT));
            }
            boolean[] lspFlags = {false, false};
            List<String> apps = new ArrayList<>();
            rootOpt641_2(dest, lspFlags, apps);
            rootOpt612(sb, apps, lspFlags[0], lspFlags[1]);
        } catch (Throwable t) {
            sb.append("读取失败: ").append(t.getClass().getSimpleName()).append('\n');
            sb.append("判定: 无法解析，请在 LSPosed 里手动确认作用域。\n");
        } finally {
            //noinspection ResultOfMethodCallIgnored
            new File(dest).delete();
            //noinspection ResultOfMethodCallIgnored
            new File(dest + "-wal").delete();
            //noinspection ResultOfMethodCallIgnored
            new File(dest + "-shm").delete();
        }
        return sb.toString();
    }



    void showLspHookStatusDialog() {
        JinApp.IO.execute(() -> {
            PrivShell.Result r = PrivShell.exec("cat /data/system/jin_hook_status 2>/dev/null", 8);
            String raw = r.out == null ? "" : r.out.trim();
            boolean active = LspStatus.moduleActive();
            __jinHost.runOnUiThread(() -> {
                if (__jinHost.isFinishing() || __jinHost.isDestroyed()) {
                    return;
                }
                showLspHookStatusDialogUi(raw, active);
            });
        });
    }



    void addLspHookFeatureRow(LinearLayout col, String item) {
        if (item == null || item.trim().isEmpty()) {
            return;
        }
        String[] p = item.split("~", 5);
        if (p.length < 4) {
            return;
        }
        String name = p.length > 1 ? p[1] : p[0];
        int dok;
        int dfail;
        try {
            dok = Integer.parseInt(p[2].trim());
            dfail = Integer.parseInt(p[3].trim());
        } catch (Throwable t) {
            dok = 0;
            dfail = 0;
        }
        Object[] __autoOut_autoOpt702_3 = new Object[4];
        __jinHost.lspStatusController.autoOpt702_3(dfail, dok, p, __autoOut_autoOpt702_3);
        String note = (String) __autoOut_autoOpt702_3[0];
        boolean isRefreeze = ((Boolean) __autoOut_autoOpt702_3[1]).booleanValue();
        int state = ((Integer) __autoOut_autoOpt702_3[2]).intValue();
        String value = (String) __autoOut_autoOpt702_3[3];
        // 失败/部分成功时保留安装函数最后一条日志（找不到方法、异常等），成功时去掉“DoL Hook: xx”这类噪音
        if (state == __jinHost.CHECK_OK && !isRefreeze) {
            note = "";
        }
        __jinHost.addCheckRow(col, state, name, value, note);
    }



    void showLspHookStatusDialogUi(String raw, boolean active) {
        LinearLayout col = __jinHost.newCheckColumn();
        java.util.Map<String, String> kv = new java.util.HashMap<>();
        refactorStep592(raw, kv);
        String okStr = kv.containsKey("ok") ? kv.get("ok") : "0";
        String failStr = kv.containsKey("fail") ? kv.get("fail") : "0";
        String detail = kv.containsKey("detail") ? kv.get("detail") : "";
        String feats = kv.containsKey("features") ? kv.get("features") : "";

        __jinHost.addDialogSectionText(col, active
                ? "system_server 模块已在线：Hook 成功 " + okStr + " 项，失败 " + failStr + " 项"
                : "服务未运行（需在 LSPosed 里启用凚并重启）", active
                ? Ui.color(__jinHost, R.color.text_primary) : 0xFFFF453A, 12);

        if (feats == null || feats.isEmpty()) {
            __jinHost.addDialogSectionText(col,
                    "当前 system_server 里运行的还是旧版模块，状态文件没有逐项记录。\n"
                            + "更新凚后重启手机，再点这里就能看到每个功能 Hook 的注入结果。",
                    Ui.color(__jinHost, R.color.text_secondary), 12);
            if (detail != null && !detail.isEmpty()) {
                __jinHost.addDialogSectionText(col, "错误信息：" + detail, 0xFFFF453A, 11);
            }
            __jinHost.showStatusCheckDialog("LSPosed特权 · Hook 注入状态", col);
            return;
        }

        rootOpt613(feats, col);
        __jinHost.showStatusCheckDialog("LSPosed特权 · Hook 注入状态", col);
    }



    void autoOpt702_3(final int dfail, final int dok, final String[] p, final Object[] __autoOut_autoOpt702_3) {
        String note = p.length > 4 ? p[4] : "";
        boolean isRefreeze = "refreeze".equals(p[0]);
        int state;
        String value;
        if (dok > 0 && dfail == 0) {
            state = __jinHost.CHECK_OK;
            value = isRefreeze ? "已注入" : "已注入 " + dok + " 个";
        } else if (dok > 0) {
            state = __jinHost.CHECK_WARN;
            value = "部分成功 " + dok + "/" + (dok + dfail);
        } else if (note != null && note.startsWith("等待")) {
            state = __jinHost.CHECK_WARN;
            value = "等待注册";
        } else {
            state = __jinHost.CHECK_FAIL;
            value = "未注入";
        }
        __autoOut_autoOpt702_3[0] = note;
        __autoOut_autoOpt702_3[1] = isRefreeze;
        __autoOut_autoOpt702_3[2] = state;
        __autoOut_autoOpt702_3[3] = value;
    }



    void autoOpt728_4(final String hookLines, final String liveStat, final StringBuilder sb, final Object[] __autoOut_autoOpt728_4) {
        LspHookCounts c = LspHookCounts.parse(hookLines, liveStat);
        boolean qsLoaded = c.qsLoaded;
        boolean dolLoaded = c.dolLoaded;
        boolean dolHit = c.dolHit;
        int qsN = c.qsN;
        int dolN = c.dolN;
        if (!qsLoaded) {
            sb.append(qsN > 0
                    ? "· QueryShield: 装载日志已滚出缓冲区，但当前有 " + qsN
                    + " 次补入口记录 → hook 在工作，不是没装上。\n"
                    : "· QueryShield: 既无装载记录也无补入口记录 → 可能没装进 system_server。\n");
        }
        if (!dolLoaded) {
            sb.append(dolHit
                    ? "· DoLHook: 装载日志已滚出缓冲区，但当前有 " + dolN
                    + " 次解冻记录 → hook 在工作。\n"
                    : "· DoLHook: 既无装载记录也无解冻记录 → 免解链拿不到启动事件。\n");
        }
        __autoOut_autoOpt728_4[0] = qsLoaded;
        __autoOut_autoOpt728_4[1] = dolLoaded;
        __autoOut_autoOpt728_4[2] = dolHit;
        __autoOut_autoOpt728_4[3] = qsN;
        __autoOut_autoOpt728_4[4] = dolN;
    }



    void autoOpt693_3(final boolean cfgOk, final boolean fileLauncher, final boolean fileLink, final boolean fileSilent, final boolean fileSuspend, final int pkgCount, final StringBuilder sb, final String tombMode) {
        boolean appLauncher = LspFreezePrefs.launcherShowEnabled(__jinHost);
        boolean appLink = LspFreezePrefs.linkThawEnabled(__jinHost);

        sb.append("\n【1. 开关真值】\n");
        if (!cfgOk) {
            sb.append("配置文件读不到（/data/system/jin_freeze_list.json）—— LSPosed 侧开关全部不会生效。\n");
        } else {
            sb.append("桌面始终显示 launcher_show: 文件=").append(fileLauncher ? "开" : "关")
                    .append("，App=").append(appLauncher ? "开" : "关")
                    .append(fileLauncher == appLauncher ? "" : "   ← 不一致").append('\n');
            sb.append("网页免解链 link_thaw:      文件=").append(fileLink ? "开" : "关")
                    .append("，App=").append(appLink ? "开" : "关")
                    .append(fileLink == appLink ? "" : "   ← 不一致").append('\n');
        }
        sb.append("相关开关: suspend(保留图标)=").append(fileSuspend)
                .append("，silent_open(静默打开)=").append(fileSilent)
                .append("，tomb_mode(即停)=").append(tombMode.isEmpty() ? "关" : tombMode)
                .append("，名单=").append(pkgCount).append(" 个\n");
    }



    void autoOpt696_4(final boolean fileLauncher, final StringBuilder sb, final Object[] __autoOut_autoOpt696_4) {
        PrivShell.Result hb = PrivShell.exec("stat -c '修改=%y 大小=%s' /data/system/jin_freeze_hb 2>&1", 10);
        sb.append("心跳文件: ").append(__jinHost.oneLineDiag(hb, 200)).append('\n');

        sb.append("\n【3. hook 装载与命中日志（LSPosedFramework）】\n");
        String hookLines = __jinHost.diagLogLines("'QueryShield PMS hook|QueryShield share-restore hook|DoL Hook|LauncherApps 候选 Hook|ColorOS 桌面可见性 Hook'", 8, 45);
        sb.append("装载记录:\n").append(hookLines.isEmpty() ? "  （未见；可能 logcat 已滚动，或 hook 根本没装）\n"
                : __jinHost.indentDiag(hookLines, 3000)).append('\n');
        String liveStat = diagLspStat();
        sb.append("计数（当前 logcat 缓冲区）: ").append(liveStat).append('\n');

        appendDiagLspEntryVerification(sb, fileLauncher);

        // ---- 5. 网页免解链证据 ----
        sb.append("\n【5. 网页免解链：DoL 启动路径证据】\n");
        sb.append("只看「点了一次」之后的记录：解冻并重新解析 = 命中；resolveActivity 完成 = 放行成功。\n");
        String dolLines = __jinHost.diagLogLines("'DoL '", 15, 45);
        sb.append(dolLines.isEmpty() ? "  （当前 logcat 里没有 DoL 记录：可能开关没开，或这次启动没走 hook）\n"
                : __jinHost.indentDiag(dolLines, 3000)).append('\n');
        __autoOut_autoOpt696_4[0] = hookLines;
        __autoOut_autoOpt696_4[1] = liveStat;
    }



    void rootOpt611(final List<String> keys, final PackageManager pm, final List<String[]> rows, final StringBuilder sh) {
        for (String key : keys) {
            // 之前上限只给 12 条，按包名排序取的又全是 a/c 开头的少数应用，
            // 「12/12 正常」根本代表不了微信/淘宝这类真正在用的包，会给出假阴性。
            if (rows.size() >= 80) {
                break;
            }
            __jinHost.checkDiagSuspendedSample(key, pm, rows, sh);
        }
    }



    void rootOpt610(final StringBuilder sh, final List<String[]> rows) {
        if (sh.length() > 0) {
            PrivShell.Result rr = PrivShell.exec(sh.toString(), 45);
            String out = rr == null || rr.out == null ? "" : rr.out;
            int idx = -1;
            for (String line : out.split("\r?\n")) {
                String t = line.trim();
                if (t.startsWith("@@")) {
                    idx++;
                    if (idx < rows.size()) {
                        rows.get(idx)[3] = "";
                    }
                } else if (idx >= 0 && idx < rows.size() && !t.isEmpty()
                        && rows.get(idx)[3].isEmpty()) {
                    rows.get(idx)[3] = t;
                }
            }
        }
    }



    void rootOpt609(final StringBuilder sb, final List<String[]> rows) {
        int real = 0, good = 0, bad = 0;
        for (String[] row : rows) {
            boolean hasEntry = "有".equals(row[2]);
            String resolved = row[3];
            boolean ok = resolved != null && resolved.contains("/");
            String verdict = !hasEntry ? "本身无桌面入口（不算问题）"
                    : ok ? "正常：系统能解析到入口" : "异常：QueryShield 没补上入口";
            if (hasEntry) {
                real++;
                if (ok) {
                    good++;
                } else {
                    bad++;
                }
            }
            sb.append("  ").append(row[0]).append(" | ").append(row[1])
                    .append(" | 原有入口=").append(row[2])
                    .append(" | 系统查询=").append(resolved == null || resolved.isEmpty() ? "空" : resolved)
                    .append(" | ").append(verdict).append('\n');
        }
        sb.append("汇总: 有桌面入口的冻结应用 ").append(real)
                .append(" 个，补入口成功 ").append(good)
                .append("，失败 ").append(bad).append('\n');
    }



    void rootOpt641_2(final String dest, final boolean[] flags, final List<String> apps) {
                    android.database.sqlite.SQLiteDatabase db =
                android.database.sqlite.SQLiteDatabase.openDatabase(
                        dest, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
        try {
            try (android.database.Cursor c = db.rawQuery(
                    "select enabled from modules_state where module_pkg_name=?",
                    new String[]{"com.jin.freeze"})) {
                if (c.moveToFirst()) {
                    flags[0] = true;
                    flags[1] = c.getInt(0) == 1;
                }
            }
            try (android.database.Cursor c = db.rawQuery(
                    "select app_pkg_name from scope where module_pkg_name=? order by app_pkg_name",
                    new String[]{"com.jin.freeze"})) {
                while (c.moveToNext()) {
                    apps.add(c.getString(0));
                }
            }
        } finally {
            db.close();
        }
    }



    void rootOpt612(final StringBuilder sb, final List<String> apps, final boolean registered, final boolean enabled) {
        boolean hasAndroid = apps.contains("android");
        boolean hasSystem = apps.contains("system");
        sb.append("模块启用: ").append(registered ? (enabled ? "是" : "否") : "未登记").append('\n');
        sb.append("已勾选作用域 ").append(apps.size()).append(" 项");
        if (!apps.isEmpty()) {
            sb.append(": ").append(android.text.TextUtils.join(", ", apps));
        }
        sb.append('\n');
        if (!registered) {
            sb.append("判定: LSPosed 数据库里没有本模块记录——模块没被 LSPosed 识别。\n");
        } else if (!enabled) {
            sb.append("判定: 模块未启用，hook 不会加载，锁屏/划卡冻结与即停都不会触发。\n");
        } else if (hasAndroid || hasSystem) {
            sb.append("判定: 已勾选系统框架（")
                    .append(hasAndroid ? "android" : "")
                    .append(hasAndroid && hasSystem ? "、" : "")
                    .append(hasSystem ? "system" : "")
                    .append("），hook 具备进 system_server 的前提。\n");
        } else {
            sb.append("判定: 作用域里没有系统框架（android/system），锁屏/划卡冻结不会触发。\n");
        }
    }



    void rootOpt613(final String feats, final LinearLayout col) {
        for (String item : feats.split(";")) {
            addLspHookFeatureRow(col, item);
        }
    }



    void refactorStep592(final String raw, final java.util.Map<String, String> kv) {
if (raw != null && !raw.isEmpty()) {
    for (String seg : raw.split("\\|")) {
        int eq = seg.indexOf('=');
        if (eq > 0) {
            kv.put(seg.substring(0, eq), seg.substring(eq + 1));
        }
    }
}
    }


    private volatile boolean hookActiveCached;
    private volatile long hookActiveCheckedAt;
    private volatile boolean hookActiveRefreshing;

    boolean hookActiveCached() {
        return hookActiveCached && hookActiveCheckedAt > 0L;
    }

    /** 后台刷新模块心跳（最多 15 秒一次），列表点击时直接读缓存不阻塞主线程。 */
    void refreshHookActive() {
        if (hookActiveRefreshing) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (hookActiveCheckedAt > 0L && now - hookActiveCheckedAt < 15000L) {
            return;
        }
        hookActiveRefreshing = true;
        JinApp.OPEN.execute(() -> {
            try {
                hookActiveCached = LspStatus.moduleActive()
                        && LspStatus.dolSelfActive();
                hookActiveCheckedAt = android.os.SystemClock.uptimeMillis();
            } catch (Throwable ignored) {
                hookActiveCached = false;
            } finally {
                hookActiveRefreshing = false;
            }
        });
    }

    void ensureDianzangServicePing() {
        // 列表页没打开过设置页时 lsposedAlive 可能还没探测：补发一次 ping，
        // 收到 pong 后 statusReceiver 会再刷一次副标题，服务点就能亮起来。
        if (__jinHost.lspUiController.lsposedAlive == null && !__jinHost.lspStatusController.serviceDotPingSent) {
            __jinHost.lspStatusController.serviceDotPingSent = true;
            __jinHost.sendBroadcast(new android.content.Intent(LspStatus.ACTION_STATUS_PING).setPackage("android"));
            // 兜底：1.5s 还没等到 pong 就按离线收口并重刷，否则 LSPosed 真离线时
            // 探测中状态会永远压住胶囊（用户 21:55「冷启动会误弹未激活胶囊」的补集）。
            __jinHost.main.postDelayed(() -> {
                if (__jinHost.lspUiController.lsposedAlive == null) {
                    __jinHost.lspUiController.lsposedAlive = false;
                    __jinHost.updateDianzangSubtitle();
                }
            }, 1500);
        }
    }
}
