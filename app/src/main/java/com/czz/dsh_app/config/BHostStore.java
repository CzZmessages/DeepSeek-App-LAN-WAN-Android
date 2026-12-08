package com.czz.dsh_app.config;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

/**
 * B 模式的 Host 配置。token/cookie 只存在应用私有 SharedPreferences，不写入工程文件。
 *
 * <p>两种凭据二选一：手填的启动 token（每次 Host 重启会变），或扫码兑换的浏览器会话 Cookie
 * （30 天有效，与二维码里的 authority 绑定）。</p>
 */
public final class BHostStore {

    private static final String PREFS_NAME = "dsh_prefs";
    private static final String KEY_ENABLED = "b_enabled";
    private static final String KEY_HOST = "b_host";
    private static final String KEY_TOKEN = "b_token";
    private static final String KEY_COOKIE = "b_cookie";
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

    public String getCookie() {
        return prefs.getString(KEY_COOKIE, "");
    }

    public String getSessionId() {
        return prefs.getString(KEY_SESSION, "");
    }

    public String getSessionTitle() {
        return prefs.getString(KEY_SESSION_TITLE, "");
    }

    public boolean isReady() {
        return isEnabled()
                && hasCredentials()
                && !TextUtils.isEmpty(getSessionId());
    }

    /** 是否已经有可用凭据（token 或 cookie），不代表已会话就绪。 */
    public boolean hasCredentials() {
        return !TextUtils.isEmpty(getToken()) || !TextUtils.isEmpty(getCookie());
    }

    /** 切换当前生效模式：true=B Host，false=A 直连；不清除任何配置。 */
    public void setMode(boolean bMode) {
        prefs.edit().putBoolean(KEY_ENABLED, bMode).apply();
    }

    public void save(String host, String token, String sessionId, String sessionTitle) {
        prefs.edit()
                .putBoolean(KEY_ENABLED, true)
                .putString(KEY_HOST, host)
                .putString(KEY_TOKEN, token)
                .remove(KEY_COOKIE)
                .putString(KEY_SESSION, sessionId)
                .putString(KEY_SESSION_TITLE, sessionTitle)
                .apply();
    }

    public void saveCookie(String host, String cookie, String sessionId, String sessionTitle) {
        prefs.edit()
                .putBoolean(KEY_ENABLED, true)
                .putString(KEY_HOST, host)
                .remove(KEY_TOKEN)
                .putString(KEY_COOKIE, cookie)
                .putString(KEY_SESSION, sessionId)
                .putString(KEY_SESSION_TITLE, sessionTitle)
                .apply();
    }

    public void clear() {
        prefs.edit()
                .putBoolean(KEY_ENABLED, false)
                .remove(KEY_TOKEN)
                .remove(KEY_COOKIE)
                .remove(KEY_SESSION)
                .remove(KEY_SESSION_TITLE)
                .apply();
    }
}
