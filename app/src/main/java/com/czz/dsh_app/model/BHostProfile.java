package com.czz.dsh_app.model;

/**
 * 一套 B 模式 Host 档案：地址、凭证与上次会话都跟着档案走。
 * 持久化在本地 SQLite 的 host_profiles 表。
 */
public final class BHostProfile {

    private final String id;
    private final String name;
    private final String host;
    private final String token;
    private final String cookie;
    private final String sessionId;
    private final String sessionTitle;
    private final int sortOrder;
    private final long updatedAt;

    public BHostProfile(String id, String name, String host, String token, String cookie,
                        String sessionId, String sessionTitle, int sortOrder, long updatedAt) {
        this.id = nonNull(id);
        this.name = nonNull(name);
        this.host = nonNull(host);
        this.token = nonNull(token);
        this.cookie = nonNull(cookie);
        this.sessionId = nonNull(sessionId);
        this.sessionTitle = nonNull(sessionTitle);
        this.sortOrder = sortOrder;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getHost() {
        return host;
    }

    public String getToken() {
        return token;
    }

    public String getCookie() {
        return cookie;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getSessionTitle() {
        return sessionTitle;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    /** 是否有可用凭据（token 或 cookie 二选一）。 */
    public boolean hasCredentials() {
        return !token.isEmpty() || !cookie.isEmpty();
    }

    /** 是否已选过会话。 */
    public boolean hasSession() {
        return !sessionId.isEmpty();
    }

    /** 列表显示名：档案名留空时退回 Host。 */
    public String displayName() {
        return name.isEmpty() ? host : name;
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }
}
