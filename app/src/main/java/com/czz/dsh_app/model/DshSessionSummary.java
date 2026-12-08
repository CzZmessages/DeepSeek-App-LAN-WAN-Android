package com.czz.dsh_app.model;

/** One Session row returned by the DSH Host {@code session/list} endpoint. */
public final class DshSessionSummary {
    private final String sessionId;
    private final String title;
    private final String cwd;
    private final boolean running;
    /** Host-side last activity (epoch ms); 0 when the Host build does not report it. */
    private final long updatedAt;
    /** Set for sub-agent child Sessions; empty for ordinary conversations. */
    private final String parentSessionId;

    public DshSessionSummary(String sessionId, String title, String cwd, boolean running) {
        this(sessionId, title, cwd, running, 0L, "");
    }

    public DshSessionSummary(String sessionId, String title, String cwd, boolean running,
                             long updatedAt, String parentSessionId) {
        this.sessionId = sessionId;
        this.title = title;
        this.cwd = cwd;
        this.running = running;
        this.updatedAt = updatedAt;
        this.parentSessionId = parentSessionId == null ? "" : parentSessionId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public String getTitle() {
        return title;
    }

    public String getCwd() {
        return cwd;
    }

    public boolean isRunning() {
        return running;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public String getParentSessionId() {
        return parentSessionId;
    }
}
