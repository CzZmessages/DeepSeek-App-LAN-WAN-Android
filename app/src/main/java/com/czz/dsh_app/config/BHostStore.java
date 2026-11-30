package com.czz.dsh_app.config;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

/**
 * B 模式的 Host 配置。token 只存在应用私有 SharedPreferences，不写入工程文件。
 */
public final class BHostStore {

    private static final String PREFS_NAME = "dsh_prefs";
    private static final String KEY_ENABLED = "b_enabled";
    private static final String KEY_HOST = "b_host";
    private static final String KEY_TOKEN = "b_token";
    private static final String KEY_SESSION = "b_session";
    private static final String KEY_SESSION_TITLE = "b_session_title";

    private final SharedPreferences prefs;

    public BHostStore(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public boolean isEnabled() {
        return prefs.getBoolean(KEY_ENABLED, false);
    }

    public String getHost() {
        String host = prefs.getString(KEY_HOST, "");
        return TextUtils.isEmpty(host) ? "http://127.0.0.1:3080/" : host;
    }

    public String getToken() {
        return prefs.getString(KEY_TOKEN, "");
    }

    public String getSessionId() {
        return prefs.getString(KEY_SESSION, "");
    }

    public String getSessionTitle() {
        return prefs.getString(KEY_SESSION_TITLE, "");
    }

    public boolean isReady() {
        return isEnabled()
                && !TextUtils.isEmpty(getToken())
                && !TextUtils.isEmpty(getSessionId());
    }

    public void save(String host, String token, String sessionId, String sessionTitle) {
        prefs.edit()
                .putBoolean(KEY_ENABLED, true)
                .putString(KEY_HOST, host)
                .putString(KEY_TOKEN, token)
                .putString(KEY_SESSION, sessionId)
                .putString(KEY_SESSION_TITLE, sessionTitle)
                .apply();
    }

    public void clear() {
        prefs.edit()
                .putBoolean(KEY_ENABLED, false)
                .remove(KEY_TOKEN)
                .remove(KEY_SESSION)
                .remove(KEY_SESSION_TITLE)
                .apply();
    }
}
