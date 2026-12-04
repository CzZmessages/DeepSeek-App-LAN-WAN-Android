package com.czz.dsh_app.model;

/**
 * 统一错误模型。A/B 两条 transport 都只抛这一种错误，UI 不解析 HTTP 细节。
 */
public final class ChatError {

    public enum Kind {
        AUTH,
        NETWORK,
        RATE_LIMIT,
        SERVER,
        PROTOCOL,
        CANCELLED,
        UNKNOWN
    }

    private final Kind kind;
    private final String message;
    private final int httpCode;
    private final boolean retryable;

    public ChatError(Kind kind, String message, int httpCode, boolean retryable) {
        this.kind = kind;
        this.message = message == null ? "" : message;
        this.httpCode = httpCode;
        this.retryable = retryable;
    }

    public static ChatError cancelled() {
        return new ChatError(Kind.CANCELLED, "已取消", 0, false);
    }

    public Kind getKind() {
        return kind;
    }

    public String getMessage() {
        return message;
    }

    public int getHttpCode() {
        return httpCode;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
