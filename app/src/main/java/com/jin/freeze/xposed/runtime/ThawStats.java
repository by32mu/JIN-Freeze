package com.jin.freeze.xposed.runtime;

import com.jin.freeze.xposed.FreezeProbe;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 解冻统计：系统解冻一次、我们随后又把它冻回去，记一次「拉扯」。
 *
 * 数据源与 FreezeProbe 共用：FreezeProbe 挂在 GreezeManagerService 的 thaw 方法上，
 * 解冻回调里调 {@link #onProbeThaw}；我们真正回冻成功时调 {@link #onOurFreeze}。
 * 只有两者在 {@link #PAIR_WINDOW_MS} 内配对上才计数，偶发解冻不会误报，
 * 用户主动打开（{@link #onOurThaw}）会把待配对的解冻清掉。
 *
 * 落盘：/data/system/jin_thaw_stats.json（root 可读），供 App 进入凚时提示。
 * 行格式（每行一个应用）：
 *   key|total|lastAt|reason|t1,t2,t3...
 * key 与名单实例键一致：主用户是纯包名，分身带 @用户；times 是观察窗口内的回冻时刻。
 */
public final class ThawStats {

    public static final String PATH = "/data/system/jin_thaw_stats.json";

    /** 系统解冻后多久内我们把它冻回去，算一次拉扯。看门狗 5 秒一轮，留足余量。 */
    private static final long PAIR_WINDOW_MS = 30_000L;
    /** 同一 uid 的多层解冻回调（thawUids→thawUid→thawProcess）合并窗口。 */
    private static final long DEDUP_MS = 2_000L;
    /** 观察窗口：近 30 分钟。 */
    public static final long WINDOW_MS = 30L * 60L * 1000L;
    /** 每个应用最多保留的配对时刻；音频类实测约 98 次/小时，30 分钟内远小于该值。 */
    private static final int MAX_PER_APP = 120;
    private static final int MAX_APPS = 50;
    /** 与 App 的提示阈值保持一致：首次跨过它时强制立即落盘，保证下次进凚能看到提示。 */
    private static final int ALERT_THRESHOLD = 10;
    /** 普通计数变化的最小落盘间隔；跨阈值不受此限制。 */
    private static final long FLUSH_MIN_INTERVAL_MS = 10_000L;

    private static final Object LOCK = new Object();
    /** uid → 待配对的那次系统解冻。 */
    private static final Map<Integer, Pending> PENDING = new HashMap<>();
    /** 实例键 → 统计。 */
    private static final Map<String, Stats> APPS = new LinkedHashMap<>();
    private static String lastWritten;
    /** 有变化但被节流推迟的落盘。 */
    private static boolean dirty;
    private static long lastFlushAt;

    /** 节流到期后的补写：复用看门狗线程，避免 system_server 再起线程。 */
    private static final Runnable FLUSH_LATER = () -> {
        synchronized (LOCK) {
            flushLocked(true);
        }
    };

    private ThawStats() {
    }

    private static final class Pending {
        final long at;
        final String reason;

        Pending(long at, String reason) {
            this.at = at;
            this.reason = reason;
        }
    }

    private static final class Stats {
        long total;
        long lastAt;
        String reason = "";
        final List<Long> times = new ArrayList<>();
    }

    /**
     * FreezeProbe 的 Greeze 解冻 hook 回调，只处理方法名带 thaw 的调用。
     * 在真实解冻前后都能调：失败的解冻后面不会出现我们的回冻，自然不会配对。
     */
    public static void onProbeThaw(String method, Object[] args) {
        if (method == null || args == null || args.length == 0) {
            return;
        }
        String lower = method.toLowerCase(Locale.ROOT);
        if (!lower.contains("thaw")) {
            return;
        }
        boolean uidNamed = lower.contains("uid");
        boolean pidNamed = lower.contains("pid") || lower.contains("process");
        if (!uidNamed && !pidNamed) {
            return;
        }
        String reason = "";
        for (int i = args.length - 1; i >= 0; i--) {
            if (args[i] instanceof String) {
                reason = (String) args[i];
                break;
            }
        }
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            for (Object arg : args) {
                if (arg instanceof Integer) {
                    int value = (Integer) arg;
                    if (uidNamed && !pidNamed) {
                        noteThaw(value, reason, now);
                    } else if (pidNamed && !uidNamed) {
                        noteThaw(uidOfPid(value), reason, now);
                    }
                } else if (arg instanceof int[]) {
                    for (int value : (int[]) arg) {
                        if (uidNamed && !pidNamed) {
                            noteThaw(value, reason, now);
                        } else if (pidNamed) {
                            noteThaw(uidOfPid(value), reason, now);
                        }
                    }
                }
            }
            prunePending(now);
        }
    }

    /** 我们成功回冻：若该 uid 刚被系统解冻过，记一次拉扯。 */
    public static void onOurFreeze(String pkg, int userId, int uid) {
        if (pkg == null || pkg.isEmpty()) {
            return;
        }
        String key = userId == 0 ? pkg : pkg + "@" + userId;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            Pending pending = PENDING.remove(uid);
            if (pending == null || now - pending.at > PAIR_WINDOW_MS) {
                return;
            }
            Stats stats = APPS.get(key);
            if (stats == null) {
                stats = new Stats();
                APPS.put(key, stats);
                while (APPS.size() > MAX_APPS) {
                    Iterator<String> first = APPS.keySet().iterator();
                    if (!first.hasNext()) {
                        break;
                    }
                    first.next();
                    first.remove();
                }
            }
            stats.total++;
            stats.lastAt = now;
            if (pending.reason != null && !pending.reason.isEmpty()) {
                stats.reason = pending.reason;
            }
            long edge = now - WINDOW_MS;
            while (!stats.times.isEmpty() && stats.times.get(0) < edge) {
                stats.times.remove(0);
            }
            int before = stats.times.size();
            stats.times.add(now);
            while (stats.times.size() > MAX_PER_APP) {
                stats.times.remove(0);
            }
            int after = stats.times.size();
            boolean crossed = before < ALERT_THRESHOLD && after >= ALERT_THRESHOLD;
            dirty = true;
            // 普通变化每次最多 10 秒写一次；首次跨阈值立刻写，保证进凚能及时提示
            flushLocked(crossed);
        }
    }

    /** 用户主动打开应用（我们自己的解冻）：这次解冻不是系统拉扯，清掉待配对。 */
    public static void onOurThaw(int uid) {
        synchronized (LOCK) {
            PENDING.remove(uid);
        }
    }

    /**
     * 用户选择「忽略且重新测算」：清掉该应用的内存计数和落盘记录，从头累计。
     * 同一应用的在途解冻也一并清掉，避免清完立刻又配成一次。
     */
    public static void clear(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            APPS.remove(key);
            int uid = ProcessFreezer.uidOf(pkgOfKey(key), userIdOfKey(key));
            if (uid > 0) {
                PENDING.remove(uid);
            }
            dirty = true;
            flushLocked(true);
        }
    }

    /** 实例键取纯包名。 */
    private static String pkgOfKey(String key) {
        int at = key.lastIndexOf('@');
        return at > 0 ? key.substring(0, at) : key;
    }

    /** 实例键取用户号：没有 @ 视为主用户 0。 */
    private static int userIdOfKey(String key) {
        int at = key.lastIndexOf('@');
        if (at <= 0) {
            return 0;
        }
        try {
            return Integer.parseInt(key.substring(at + 1).trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static void noteThaw(int uid, String reason, long now) {
        if (uid < 10000) {
            return;
        }
        Pending old = PENDING.get(uid);
        if (old != null && now - old.at < DEDUP_MS) {
            return;
        }
        PENDING.put(uid, new Pending(now, reason == null ? "" : reason));
    }

    private static void prunePending(long now) {
        Iterator<Map.Entry<Integer, Pending>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue().at > PAIR_WINDOW_MS * 2) {
                it.remove();
            }
        }
    }

    /** pid → uid：读 /proc/pid/status，避免依赖隐藏 API Process.getUidForPid。 */
    private static int uidOfPid(int pid) {
        if (pid <= 0) {
            return -1;
        }
        try (FileInputStream in = new FileInputStream("/proc/" + pid + "/status")) {
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            if (n <= 0) {
                return -1;
            }
            for (String line : new String(buf, 0, n, StandardCharsets.UTF_8).split("\n")) {
                if (!line.startsWith("Uid:")) {
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                return parts.length >= 2 ? Integer.parseInt(parts[1]) : -1;
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /**
     * 写盘：脏标记 + 10 秒节流，内容未变不写。
     * force=true（计数首次跨阈值）不受节流限制；被节流的更新投递到看门狗线程补写，
     * 保证之后即使没有新事件，最多 10 秒也会落盘。
     */
    private static void flushLocked(boolean force) {
        if (!dirty) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && now - lastFlushAt < FLUSH_MIN_INTERVAL_MS) {
            long delay = FLUSH_MIN_INTERVAL_MS - (now - lastFlushAt);
            ProcessFreezer.postDelayed(FLUSH_LATER, Math.max(delay, 100L));
            return;
        }
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("boot=").append(readBoot()).append('\n');
            long updated = 0;
            for (Stats stats : APPS.values()) {
                updated = Math.max(updated, stats.lastAt);
            }
            // 用最后事件时间而不是当前时间：没有新计数时内容完全一致，可直接跳过写盘
            sb.append("updated=").append(updated).append('\n');
            for (Map.Entry<String, Stats> entry : APPS.entrySet()) {
                Stats stats = entry.getValue();
                if (stats.times.isEmpty()) {
                    continue;
                }
                sb.append(sanitize(entry.getKey())).append('|')
                        .append(stats.total).append('|')
                        .append(stats.lastAt).append('|')
                        .append(sanitize(stats.reason)).append('|');
                for (int i = 0; i < stats.times.size(); i++) {
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append(stats.times.get(i));
                }
                sb.append('\n');
            }
            File file = new File(PATH);
            String content = sb.toString();
            if (content.equals(lastWritten) && file.exists()) {
                dirty = false;
                return;
            }
            try (FileOutputStream out = new FileOutputStream(file, false)) {
                out.write(content.getBytes(StandardCharsets.UTF_8));
            }
            lastWritten = content;
            lastFlushAt = now;
            dirty = false;
            //noinspection ResultOfMethodCallIgnored
            file.setReadable(true, false);
        } catch (Throwable ignored) {
        }
    }

    private static String sanitize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('|', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static String readBoot() {
        try (FileInputStream in = new FileInputStream("/proc/sys/kernel/random/boot_id")) {
            byte[] buf = new byte[64];
            int n = in.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, StandardCharsets.UTF_8).trim();
        } catch (Throwable t) {
            return "";
        }
    }
}