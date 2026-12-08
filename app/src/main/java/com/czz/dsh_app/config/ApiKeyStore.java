package com.czz.dsh_app.config;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

/**
 * API Key 只保存在应用私有 SharedPreferences 中，不写入代码、不提交仓库。
 */
public final class ApiKeyStore {

    private static final String PREFS_NAME = "dsh_prefs";
    private static final String KEY_API_KEY = "deepseek_api_key";

    private final SharedPreferences prefs;

    public ApiKeyStore(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getApiKey() {
        return prefs.getString(KEY_API_KEY, "");
    }

    public boolean hasApiKey() {
        return !TextUtils.isEmpty(getApiKey());
    }

    public void saveApiKey(String apiKey) {
        String normalized = apiKey == null ? "" : apiKey.trim();
        prefs.edit().putString(KEY_API_KEY, normalized).apply();
    }

    public void clear() {
        prefs.edit().remove(KEY_API_KEY).apply();
    }
}
