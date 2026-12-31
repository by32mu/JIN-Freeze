package com.jin.freeze.ui;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;


import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.text.SimpleDateFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.CRC32;

/**
 * 签名信息：长按图标 → 应用管理里的「签名查询」。
 *
 * <p>字段与布局照爱玩机工具箱的「签名信息」页：应用签名 / 签名MD5 / SHA1 / SHA256 / CRC32、
 * 签名算法 / OID / 类型 / 版本 / 序列号、公钥算法 / 格式 / RSA 指数 / 模数、
 * 有效期与三段时长、发行人 / 组织 / 单位 / 城市 / 省份 / 国家。
 *
 * <p>弹窗沿用创建快捷方式那一套居中卡片（JinPanelActivity + useCenteredCard），
 * 宽度按外层左右各 26dp 算，和创建快捷方式完全同宽。
 */
public class SignatureInfoActivity extends JinPanelActivity {

    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_LABEL = "label";

    private String pkg = "";
    private String appLabel = "";

    @Override
    protected void buildPanel(LinearLayout body) {
        useCenteredCard();
        setPanelTitle("签名信息");
        setCardWidthPx(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 42));

        pkg = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_PKG);
        appLabel = getIntent() == null ? "" : getIntent().getStringExtra(EXTRA_LABEL);
        if (pkg == null) {
            pkg = "";
        }
        if (TextUtils.isEmpty(appLabel)) {
            appLabel = pkg;
        }

        addAppHeader(body, pkg, appLabel);

        X509Certificate cert = loadCert(pkg);
        byte[] der = cert == null ? null : encoded(cert);
        if (cert == null || der == null) {
            TextView err = Ui.text(this, "读取不到该应用的签名证书", 13, Ui.TEXT_SECONDARY, false);
            err.setLineSpacing(Ui.dp(this, 3), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 14);
            body.addView(err, lp);
            return;
        }

        // ===== 签名信息 =====
        body.addView(Ui.sectionTitle(this, "签名信息"));
        body.addView(row("应用签名", hexNoSep(md5(der))));
        body.addView(row("签名MD5值", hexColon(md5(der))));
        body.addView(row("SHA1", hexColon(sha("SHA-1", der))));
        body.addView(row("SHA256", hexNoSep(sha("SHA-256", der))));
        body.addView(row("CRC32", crc32(der)));

        // ===== 签名算法 =====
        body.addView(Ui.sectionTitle(this, "签名算法"));
        body.addView(row("签名算法", safe(cert.getSigAlgName())));
        body.addView(row("算法OID", safe(cert.getSigAlgOID())));
        body.addView(row("算法类型", safe(cert.getType())));
        body.addView(row("签名版本", String.valueOf(cert.getVersion())));
        body.addView(row("签名序列号", serial(cert.getSerialNumber())));

        // ===== 公钥 =====
        body.addView(Ui.sectionTitle(this, "公钥"));
        PublicKey pub = cert.getPublicKey();
        body.addView(row("算法", pub == null ? "—" : safe(pub.getAlgorithm())));
        body.addView(row("格式", pub == null ? "—" : safe(pub.getFormat())));
        if (pub instanceof RSAPublicKey) {
            RSAPublicKey rsa = (RSAPublicKey) pub;
            body.addView(row("RSA指数", rsa.getPublicExponent().toString()));
            body.addView(row("RSA模数", upper(rsa.getModulus().toString(16))));
        }

        // ===== 日期 =====
        body.addView(Ui.sectionTitle(this, "日期"));
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        long from = cert.getNotBefore().getTime();
        long to = cert.getNotAfter().getTime();
        long now = System.currentTimeMillis();
        body.addView(row("签名时效", sdf.format(from) + " - " + sdf.format(to)));
        body.addView(row("签名有效时长", duration(to - from)));
        body.addView(row("签名已生成时长", duration(now - from)));
        body.addView(row("距离过期时长", duration(to - now)));

        // ===== 发行 =====
        body.addView(Ui.sectionTitle(this, "发行"));
        Map<String, String> dn = x500(cert.getSubjectX500Principal().getName(
                javax.security.auth.x500.X500Principal.RFC2253));
        body.addView(row("发行人/主题", get(dn, "CN")));
        body.addView(row("发行组织", get(dn, "O")));
        body.addView(row("发行单位", get(dn, "OU")));
        body.addView(row("发行城市", get(dn, "L")));
        body.addView(row("发行省份", get(dn, "ST")));
        body.addView(row("签名国家/主题", get(dn, "C")));
    }

    /** 一行「字段：值」，长值自动折行并可长按复制。 */
    private LinearLayout row(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        // 左侧补 6dp，与蓝色分组标题（Ui.sectionTitle 的 leftMargin=6dp）对齐
        r.setPadding(Ui.dp(this, 6), Ui.dp(this, 5), 0, Ui.dp(this, 5));
        TextView l = Ui.text(this, label, 12, Ui.TEXT_SECONDARY, false);
        r.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 96),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, value == null ? "—" : value, 12, Ui.TEXT_PRIMARY, false);
        v.setGravity(Gravity.END);
        v.setTextIsSelectable(true);
        v.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vl.leftMargin = Ui.dp(this, 10);
        r.addView(v, vl);
        return r;
    }

    /** 取该应用的第一张签名证书（P+ 用 signingInfo，低版本回落 signatures）。 */
    private X509Certificate loadCert(String p) {
        if (TextUtils.isEmpty(p)) {
            return null;
        }
        try {
            PackageManager pm = getPackageManager();
            int flags = PackageManager.GET_SIGNATURES;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                flags |= PackageManager.GET_SIGNING_CERTIFICATES;
            }
            PackageInfo pi = pm.getPackageInfo(p, flags);
            byte[] der = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && pi.signingInfo != null) {
                Signature[] arr = pi.signingInfo.getApkContentsSigners();
                if (arr != null && arr.length > 0) {
                    der = arr[0].toByteArray();
                }
            }
            if (der == null && pi.signatures != null && pi.signatures.length > 0) {
                der = pi.signatures[0].toByteArray();
            }
            if (der == null) {
                return null;
            }
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(der));
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] encoded(X509Certificate cert) {
        try {
            return cert.getEncoded();
        } catch (Throwable t) {
            return null;
        }
    }

    private static byte[] md5(byte[] b) {
        return digest("MD5", b);
    }

    private static byte[] sha(String alg, byte[] b) {
        return digest(alg, b);
    }

    private static byte[] digest(String alg, byte[] b) {
        try {
            return MessageDigest.getInstance(alg).digest(b);
        } catch (Throwable t) {
            return new byte[0];
        }
    }

    private static String crc32(byte[] b) {
        CRC32 c = new CRC32();
        c.update(b);
        return String.format(Locale.US, "%08x", c.getValue());
    }

    private static String hexNoSep(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(String.format(Locale.US, "%02x", x & 0xff));
        }
        return s.toString();
    }

    private static String hexColon(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) {
                s.append(':');
            }
            s.append(String.format(Locale.US, "%02X", b[i] & 0xff));
        }
        return s.toString();
    }

    private static String upper(String s) {
        return s == null ? "—" : s.toUpperCase(Locale.US);
    }

    private static String serial(BigInteger n) {
        return n == null ? "—" : n.toString();
    }

    private static String safe(String s) {
        return TextUtils.isEmpty(s) ? "—" : s;
    }

    /** 时长口语化：8 年（3005 天 4 小时 58 分）。 */
    private static String duration(long ms) {
        if (ms < 0) {
            ms = -ms;
        }
        long sec = ms / 1000;
        long years = sec / (365L * 24 * 3600);
        long rem = sec % (365L * 24 * 3600);
        long days = rem / 86400;
        rem %= 86400;
        long hours = rem / 3600;
        rem %= 3600;
        long mins = rem / 60;
        String main = years > 0 ? years + " 年"
                : days > 0 ? days + " 天"
                : hours > 0 ? hours + " 小时" : mins + " 分";
        return main + "（" + days + " 天 " + hours + " 小时 " + mins + " 分）";
    }

    /** 解析 RFC2253 的 DN，取 CN/O/OU/L/ST/C。 */
    private static Map<String, String> x500(String dn) {
        Map<String, String> m = new LinkedHashMap<>();
        if (TextUtils.isEmpty(dn)) {
            return m;
        }
        String[] parts = dn.split(",");
        for (String part : parts) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = part.substring(0, eq).trim().toUpperCase(Locale.US);
            String v = part.substring(eq + 1).trim();
            if (!m.containsKey(k)) {
                m.put(k, v);
            }
        }
        return m;
    }

    private static String get(Map<String, String> m, String k) {
        String v = m.get(k);
        return TextUtils.isEmpty(v) ? "—" : v;
    }
}