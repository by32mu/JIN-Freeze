package com.jin.freeze.core;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.text.TextUtils;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 完整组件描述库（活动 / 服务 / 广播接收器 / 内容提供者 / SDK 子项共用）。
 *
 * <p>下载全部应用规则时下载压缩的 SQLite 库并解压到应用私有目录；未同步时保持离线基础描述，
 * 不影响组件页现有建议。查询按类名忽略大小写。
 */
public final class ComponentDescriptionStore {

    public static final String DB_FILE = "component_descriptions.db";
    private static SQLiteDatabase sDb;
    private static boolean sOpenFailed;

    public static final class Entry {
        public final String description;
        public final String effect;

        Entry(String description, String effect) {
            this.description = description == null ? "" : description;
            this.effect = effect == null ? "" : effect;
        }
    }

    private ComponentDescriptionStore() {
    }

    public static File dbFile(Context context) {
        return new File(context.getApplicationContext().getFilesDir(), DB_FILE);
    }

    public static boolean hasLocal(Context context) {
        File f = dbFile(context);
        return f.isFile() && f.length() > 0;
    }

    public static synchronized void reset() {
        if (sDb != null) {
            try {
                sDb.close();
            } catch (Throwable ignored) {
            }
            sDb = null;
        }
        sOpenFailed = false;
    }

    private static SQLiteDatabase open(Context context) {
        if (sDb != null) {
            return sDb;
        }
        if (sOpenFailed) {
            return null;
        }
        File f = dbFile(context);
        if (!f.isFile() || f.length() == 0) {
            return null;
        }
        try {
            sDb = SQLiteDatabase.openDatabase(f.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
            return sDb;
        } catch (Throwable t) {
            sOpenFailed = true;
            sDb = null;
            return null;
        }
    }

    /** 按完整类名查询；没有同步库或查不到时返回 null。 */
    public static Entry get(Context context, String className) {
        if (context == null || TextUtils.isEmpty(className)) {
            return null;
        }
        synchronized (ComponentDescriptionStore.class) {
            SQLiteDatabase db = open(context.getApplicationContext());
            if (db == null) {
                return null;
            }
            Cursor c = null;
            try {
                c = db.rawQuery(
                        "SELECT description, effect FROM components WHERE name = ? LIMIT 1",
                        new String[]{className});
                if (c.moveToFirst()) {
                    return new Entry(c.getString(0), c.getString(1));
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) {
                    try {
                        c.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            return null;
        }
    }

    /** 后台线程批量读取当前应用的组件描述，渲染阶段只读内存 Map。 */
    public static Map<String, Entry> loadFor(Context context, List<String> classNames) {
        if (context == null || classNames == null || classNames.isEmpty() || !hasLocal(context)) {
            return Collections.emptyMap();
        }
        Map<String, Entry> out = new HashMap<>();
        for (String name : classNames) {
            if (TextUtils.isEmpty(name) || out.containsKey(name)) {
                continue;
            }
            Entry e = get(context, name);
            if (e != null) {
                out.put(name, e);
            }
        }
        return out;
    }
}