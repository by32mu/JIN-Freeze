package com.jin.freeze.core.dhizuku;

import android.content.Context;
import android.os.Build;

import com.jin.freeze.core.AuthMode;
import com.jin.freeze.core.PrivShell;
import com.jin.freeze.core.shizuku.ShizukuGate;

/** Dhizuku 通道选择策略组件（手动 Dhizuku 与自动兜底判定）。 */
final class DhizukuChannelPolicy {

    private DhizukuChannelPolicy() {
    }

static boolean only(Context c) {
        DhizukuGate.remember(c);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        String pref = AuthMode.get(c);
        if (AuthMode.DHIZUKU.equals(pref)) {
            if (!DhizukuGate.installed(c) || !DhizukuGate.authorized(c)) {
                AuthMode.set(c, AuthMode.AUTO);
                AuthMode.noteFallback();
            } else {
                // 服务临时连不上时保留手动选择，避免开机瞬间误切回其它通道
                return DhizukuGate.ready();
            }
        }
        if (!AuthMode.AUTO.equals(AuthMode.get(c))) {
            return false;
        }
        // AUTO 且 Shizuku 也授权时：只要 Shizuku 服务还活着就不判 Dhizuku-only，
        // 否则 PrivShell 探测瞬时失败（NONE 有缓存 TTL）的瞬间暂停/冻结会被 Dhizuku 劫持
        // （2026-12-06 用户实测：双授权后 Shizuku 的暂停被 Dhizuku 接管）。
        // Shizuku 授权了但服务已死（available=false）仍允许 Dhizuku 兜底，维持原回退语义。
        return PrivShell.mode() == PrivShell.Mode.NONE
                && DhizukuGate.authorized(c)
                && DhizukuGate.ready()
                && !(ShizukuGate.authorized() && ShizukuGate.available(c));
    }

static boolean onlyFast(Context c) {
        DhizukuGate.remember(c);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return false;
        }
        String pref = AuthMode.get(c);
        if (AuthMode.DHIZUKU.equals(pref)) {
            return only(c);
        }
        if (!AuthMode.AUTO.equals(pref)) {
            return false;
        }
        if (!DhizukuGate.installed(c)) {
            return false;
        }
        return only(c);
    }
}
