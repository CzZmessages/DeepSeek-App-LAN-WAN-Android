package com.czz.dsh_app.config;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.czz.dsh_app.model.BHostProfile;

import java.util.ArrayList;
import java.util.List;

/**
 * 本地 SQLite（dsh.db）：主机档案表与元数据表（B/A 开关、当前档案 id）。
 * 只做低层读写；业务规则（回退、迁移、排序）在 {@link BHostStore}。
 */
public final class HostProfileDb extends SQLiteOpenHelper {

    public static final String DB_NAME = "dsh.db";
    private static final int DB_VERSION = 1;

    private static final String TABLE_PROFILES = "host_profiles";
    private static final String TABLE_META = "meta";

    private static final String COL_ID = "id";
    private static final String COL_NAME = "name";
    private static final String COL_HOST = "host";
    private static final String COL_TOKEN = "token";
    private static final String COL_COOKIE = "cookie";
    private static final String COL_SESSION_ID = "session_id";
    private static final String COL_SESSION_TITLE = "session_title";
    private static final String COL_SORT_ORDER = "sort_order";
    private static final String COL_UPDATED_AT = "updated_at";

    private static final String COL_META_KEY = "k";
    private static final String COL_META_VALUE = "v";

    public HostProfileDb(Context context) {
        this(context, DB_NAME);
    }

    /** 测试用：允许指定独立库名，避免动到真实数据。 */
    HostProfileDb(Context context, String dbName) {
        super(context.getApplicationContext(), dbName, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_PROFILES + " ("
                + COL_ID + " TEXT PRIMARY KEY,"
                + COL_NAME + " TEXT NOT NULL DEFAULT '',"
                + COL_HOST + " TEXT NOT NULL DEFAULT '',"
                + COL_TOKEN + " TEXT NOT NULL DEFAULT '',"
                + COL_COOKIE + " TEXT NOT NULL DEFAULT '',"
                + COL_SESSION_ID + " TEXT NOT NULL DEFAULT '',"
                + COL_SESSION_TITLE + " TEXT NOT NULL DEFAULT '',"
                + COL_SORT_ORDER + " INTEGER NOT NULL DEFAULT 0,"
                + COL_UPDATED_AT + " INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE " + TABLE_META + " ("
                + COL_META_KEY + " TEXT PRIMARY KEY,"
                + COL_META_VALUE + " TEXT NOT NULL DEFAULT '')");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 目前只有 v1；以后加字段/表在这里按版本迁移。
    }

    List<BHostProfile> readAllProfiles() {
        List<BHostProfile> profiles = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(TABLE_PROFILES, null, null, null,
                null, null, COL_UPDATED_AT + " DESC, " + COL_ID + " ASC")) {
            while (cursor.moveToNext()) {
                profiles.add(readProfile(cursor));
            }
        }
        return profiles;
    }

    BHostProfile findProfile(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        try (Cursor cursor = getReadableDatabase().query(TABLE_PROFILES, null, COL_ID + " = ?",
                new String[]{id}, null, null, null)) {
            if (cursor.moveToFirst()) {
                return readProfile(cursor);
            }
        }
        return null;
    }

    void upsertProfile(BHostProfile profile) {
        ContentValues values = new ContentValues();
        values.put(COL_ID, profile.getId());
        values.put(COL_NAME, profile.getName());
        values.put(COL_HOST, profile.getHost());
        values.put(COL_TOKEN, profile.getToken());
        values.put(COL_COOKIE, profile.getCookie());
        values.put(COL_SESSION_ID, profile.getSessionId());
        values.put(COL_SESSION_TITLE, profile.getSessionTitle());
        values.put(COL_SORT_ORDER, profile.getSortOrder());
        values.put(COL_UPDATED_AT, profile.getUpdatedAt());
        getWritableDatabase().insertWithOnConflict(TABLE_PROFILES, null, values,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    void deleteProfile(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        getWritableDatabase().delete(TABLE_PROFILES, COL_ID + " = ?", new String[]{id});
    }

    void deleteAllProfiles() {
        getWritableDatabase().execSQL("DELETE FROM " + TABLE_PROFILES);
    }

    String getMeta(String key) {
        try (Cursor cursor = getReadableDatabase().query(TABLE_META, new String[]{COL_META_VALUE},
                COL_META_KEY + " = ?", new String[]{key}, null, null, null)) {
            if (cursor.moveToFirst()) {
                String value = cursor.getString(0);
                return value == null ? "" : value;
            }
        }
        return "";
    }

    void putMeta(String key, String value) {
        ContentValues values = new ContentValues();
        values.put(COL_META_KEY, key);
        values.put(COL_META_VALUE, value == null ? "" : value);
        getWritableDatabase().insertWithOnConflict(TABLE_META, null, values,
                SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** 在同一事务里执行一组读写；action 抛异常时整组回滚。 */
    void transaction(Runnable action) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            action.run();
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static BHostProfile readProfile(Cursor cursor) {
        return new BHostProfile(
                cursor.getString(cursor.getColumnIndexOrThrow(COL_ID)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_NAME)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_HOST)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_TOKEN)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_COOKIE)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_SESSION_ID)),
                cursor.getString(cursor.getColumnIndexOrThrow(COL_SESSION_TITLE)),
                cursor.getInt(cursor.getColumnIndexOrThrow(COL_SORT_ORDER)),
                cursor.getLong(cursor.getColumnIndexOrThrow(COL_UPDATED_AT)));
    }
}
