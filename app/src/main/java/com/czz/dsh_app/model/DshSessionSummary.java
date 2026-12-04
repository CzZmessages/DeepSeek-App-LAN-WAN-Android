package com.czz.dsh_app.model;

/** One Session row returned by the DSH Host {@code session/list} endpoint. */
public final class DshSessionSummary {
    private final String sessionId;
    private final String title;
    private final String cwd;
    private final boolean running;

    public DshSessionSummary(String sessionId, String title, String cwd, boolean running) {
        this.sessionId = sessionId;
        this.title = title;
        this.cwd = cwd;
        this.running = running;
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
}
