package com.jin.freeze.core.lsp.tomb;

import com.jin.freeze.core.lsp.LspFreezePrefs;


import com.jin.freeze.core.lsp.tomb.TombConfig;
import android.content.Context;


import com.jin.freeze.core.AppKey;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.lsp.SwipeFreeze;
import com.jin.freeze.core.Whitelist;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 当前「被即停住」的应用：读取模块写下的 /data/system/jin_tomb_status，
 * 再按记录里的 pid 回读真实状态（cgroup.freeze / 进程 T 状态）后才算数。
 *
 * 模块文件格式：
 *   boot=&lt;本次开机 id&gt;
 *   pkg|mode|pid,pid,...
 *
 * boot id 不一致（重启过）或 pid 已解冻/消失的记录会被过滤，避免显示过期数据。
 */
public final class TombApps {

    public static final class Entry {
        public final String pkg;
        public final String mode;

        Entry(String pkg, String mode) {
            this.pkg = pkg;
            this.mode = mode;
        }
    }

    private static final String STATUS_PATH = "/data/system/jin_tomb_status";
    private static final long CACHE_MS = 5000L;
    private static volatile List<Entry> cache;
    private static volatile long cacheAt;

    private TombApps() {
    }

    /** 上一次探测结果；未探测过返回空列表。 */
    public static List<Entry> last() {
        List<Entry> hit = cache;
        return hit == null ? Collections.emptyList() : hit;
    }

    public static boolean fresh() {
        return cache != null
                && android.os.SystemClock.elapsedRealtime() - cacheAt < CACHE_MS;
    }

    /** 带缓存探测；force = true 时强制重新回读。 */
    public static List<Entry> probe(Context context, boolean force) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!force && fresh()) {
            return last();
        }
        List<Entry> result = probeNow(context);
        cache = result;
        cacheAt = now;
        return result;
    }

    private static List<Entry> probeNow(Context context) {
        List<Entry> empty = new ArrayList<>();
        if (TombConfig.tombMode(context).isEmpty()) {
            return empty;
        }
        if (PrivShell.mode() == PrivShell.Mode.NONE) {
            return empty;
        }
        String raw = run("cat /proc/sys/kernel/random/boot_id; echo '#--#'; cat "
                + STATUS_PATH + " 2>/dev/null");
        int split = raw.indexOf("#--#");
        if (split < 0) {
            return empty;
        }
        String bootId = raw.substring(0, split).trim();
        // 标记后面紧跟换行，先 trim 掉，否则第一行是空串会把 boot 校验直接判失败
        String body = raw.substring(split + 4).trim();
        String[] lines = body.split("\n");
        if (lines.length == 0 || !lines[0].trim().equals("boot=" + bootId)) {
            return empty;
        }

        Set<String> listed = listedPackages(context);
        List<String[]> candidates = new ArrayList<>();
        StringBuilder script = new StringBuilder();
        script.append("check() {\n")
                .append("  pkg=\"$1\"; pids=\"$2\"; mode=\"$3\"; alive=0\n")
                .append("  for pid in $(echo \"$pids\" | tr ',' ' '); do\n")
                .append("    case \"$pid\" in ''|*[!0-9]*) continue;; esac\n")
                .append("    if [ \"$mode\" = \"kill\" ]; then\n")
                .append("      st=$(ps -p $pid -o STAT 2>/dev/null | tail -1)\n")
                .append("      case \"$st\" in T*) alive=$((alive+1));; esac\n")
                .append("    else\n")
                .append("      [ -d /proc/$pid ] || continue\n")
                .append("      cg=$(grep '^0::' /proc/$pid/cgroup 2>/dev/null | cut -d: -f3)\n")
                .append("      [ -n \"$cg\" ] || continue\n")
                .append("      v=\"\"; IFS= read -r v < \"/sys/fs/cgroup$cg/cgroup.freeze\" 2>/dev/null || true\n")
                .append("      [ \"$v\" = \"1\" ] && alive=$((alive+1))\n")
                .append("    fi\n")
                .append("  done\n")
                .append("  [ $alive -gt 0 ] && echo \"A|$pkg\"\n")
                .append("}\n");
        boolean any = false;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) {
                continue;
            }
            String[] parts = line.split("\\|", 3);
            if (parts.length < 3 || !isPackage(parts[0])) {
                continue;
            }
            String pkg = parts[0];
            String mode = parts[1].trim();
            String pids = parts[2].trim();
            if (mode.isEmpty() || pids.isEmpty()) {
                continue;
            }
            if (!listed.isEmpty() && !listed.contains(pkg)) {
                continue;
            }
            candidates.add(new String[]{pkg, mode});
            script.append("check '").append(pkg).append("' '").append(pids)
                    .append("' '").append(mode).append("'\n");
            any = true;
        }
        if (!any) {
            return empty;
        }

        String out = run(script.toString());
        Set<String> alive = new HashSet<>();
        for (String line : out.split("\n")) {
            if (line.startsWith("A|")) {
                alive.add(line.substring(2).trim());
            }
        }
        List<Entry> result = new ArrayList<>();
        for (String[] candidate : candidates) {
            if (alive.contains(candidate[0])) {
                result.add(new Entry(candidate[0], candidate[1]));
            }
        }
        return result;
    }

    private static boolean isPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        for (int i = 0; i < pkg.length(); i++) {
            char c = pkg.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static String run(String script) {
        PrivShell.Result result = PrivShell.exec(script, 15);
        if (result == null) {
            return "";
        }
        return result.out == null ? "" : result.out;
    }

    /** 名单里的实例键 → 纯包名（去 @用户），剔除白名单。 */
    private static Set<String> listedPackages(Context context) {
        Set<String> out = new HashSet<>();
        Set<String> raw = context.getSharedPreferences(
                LspFreezePrefs.PREFS, Context.MODE_PRIVATE).getStringSet(LspFreezePrefs.KEY_PKGS, null);
        if (raw == null) {
            return out;
        }
        Set<String> white = null;
        if (Whitelist.enabled(context)) {
            white = context.getSharedPreferences(
                    LspFreezePrefs.PREFS, Context.MODE_PRIVATE).getStringSet("freeze_whitelist", null);
        }
        for (String key : raw) {
            if (key == null || key.isEmpty()) {
                continue;
            }
            if (white != null && (white.contains(key) || white.contains(packagePart(key)))) {
                continue;
            }
            out.add(packagePart(key));
        }
        return out;
    }

    private static String packagePart(String key) {
        return AppKey.packagePart(key);
    }
}