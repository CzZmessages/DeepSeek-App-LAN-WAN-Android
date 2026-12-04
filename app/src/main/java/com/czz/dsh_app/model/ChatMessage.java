package com.czz.dsh_app.model;

import java.util.UUID;

/**
 * 一条消息。assistant 的 streaming 表示这条消息还在增量写入。
 */
public final class ChatMessage {

    public enum Role {
        USER,
        ASSISTANT,
        TOOL
    }

    private final String id;
    private final Role role;
    private final String content;
    private final boolean streaming;

    public ChatMessage(Role role, String content, boolean streaming) {
        this(UUID.randomUUID().toString(), role, content, streaming);
    }

    public ChatMessage(String id, Role role, String content, boolean streaming) {
        this.id = id;
        this.role = role;
        this.content = content == null ? "" : content;
        this.streaming = streaming;
    }

    public String getId() {
        return id;
    }

    public Role getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }

    public boolean isStreaming() {
        return streaming;
    }

    public ChatMessage append(String delta) {
        return new ChatMessage(id, role, content + (delta == null ? "" : delta), streaming);
    }

    public ChatMessage finish() {
        return streaming ? new ChatMessage(id, role, content, false) : this;
    }
}
