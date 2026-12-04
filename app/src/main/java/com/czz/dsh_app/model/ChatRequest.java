package com.czz.dsh_app.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 一次发送请求。sessionId 为空时由 transport 新建会话。
 */
public final class ChatRequest {

    private final String sessionId;
    private final List<ChatMessage> messages;

    public ChatRequest(String sessionId, List<ChatMessage> messages) {
        this.sessionId = sessionId;
        this.messages = Collections.unmodifiableList(
                new ArrayList<>(messages == null ? Collections.emptyList() : messages));
    }

    public String getSessionId() {
        return sessionId;
    }

    public List<ChatMessage> getMessages() {
        return messages;
    }
}
