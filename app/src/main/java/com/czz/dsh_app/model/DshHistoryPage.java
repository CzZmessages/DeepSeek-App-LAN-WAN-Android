package com.czz.dsh_app.model;

import com.google.gson.JsonObject;

/** One older history page from {@code session/page}. */
public final class DshHistoryPage {

    private final long cursor;
    private final boolean hasMore;
    private final JsonObject raw;

    public DshHistoryPage(long cursor, boolean hasMore, JsonObject raw) {
        this.cursor = cursor;
        this.hasMore = hasMore;
        this.raw = raw;
    }

    public long getCursor() {
        return cursor;
    }

    public boolean hasMore() {
        return hasMore;
    }

    /** Full wire page; the B transport merges its records with the already loaded window. */
    public JsonObject getRaw() {
        return raw;
    }
}
