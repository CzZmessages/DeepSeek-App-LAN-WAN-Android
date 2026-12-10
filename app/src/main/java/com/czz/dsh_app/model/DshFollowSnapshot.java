package com.czz.dsh_app.model;

import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.List;

/** The bounded opening snapshot from {@code session/follow}. */
public final class DshFollowSnapshot {
    private final long cursor;
    private final boolean hasMore;
    private final String title;
    private final List<String> recordTypes;
    private final JsonObject raw;

    public DshFollowSnapshot(long cursor, boolean hasMore, String title, List<String> recordTypes,
                             JsonObject raw) {
        this.cursor = cursor;
        this.hasMore = hasMore;
        this.title = title;
        this.recordTypes = Collections.unmodifiableList(recordTypes);
        this.raw = raw;
    }

    public long getCursor() {
        return cursor;
    }

    public boolean hasMore() {
        return hasMore;
    }

    public String getTitle() {
        return title;
    }

    public List<String> getRecordTypes() {
        return recordTypes;
    }

    /** Full wire snapshot; used by the B transport to turn records into chat history. */
    public JsonObject getRaw() {
        return raw;
    }
}
