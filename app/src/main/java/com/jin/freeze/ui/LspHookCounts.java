package com.jin.freeze.ui;

import com.jin.freeze.xposed.hook.QueryShield;

/** LSPosed 运行态/Hook 统计计数。 */
final class LspHookCounts {
    final boolean qsLoaded;
    final boolean dolLoaded;
    final boolean dolHit;
    final int qsN;
    final int dolN;

    LspHookCounts(boolean qsLoaded, boolean dolLoaded, boolean dolHit, int qsN, int dolN) {
        this.qsLoaded = qsLoaded;
        this.dolLoaded = dolLoaded;
        this.dolHit = dolHit;
        this.qsN = qsN;
        this.dolN = dolN;
    }

    static LspHookCounts parse(String hookLines, String liveStat) {
        boolean qsLoaded = hookLines.contains("QueryShield PMS hook");
        boolean dolLoaded = hookLines.contains("DoL Hook");
        int dolN = 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("解冻=(\\d+)").matcher(liveStat);
        if (m.find()) {
            try {
                dolN = Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignore) {
            }
        }
        // 「装载记录」只在开机时打一次，5 分钟内必然被 logcat 冲掉。
        // 所以不能拿它判死，要看当前缓冲区里的命中计数：有命中就证明 hook 在跑。
        int qsN = 0;
        java.util.regex.Matcher mq = java.util.regex.Pattern.compile("补入口=(\\d+)").matcher(liveStat);
        if (mq.find()) {
            try {
                qsN = Integer.parseInt(mq.group(1));
            } catch (NumberFormatException ignore) {
            }
        }
        return new LspHookCounts(qsLoaded, dolLoaded, dolN > 0, qsN, dolN);
    }}