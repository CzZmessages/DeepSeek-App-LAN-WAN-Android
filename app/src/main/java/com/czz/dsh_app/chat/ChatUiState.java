package com.czz.dsh_app.chat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 手机端唯一 UI 状态。Activity 只渲染它，不关心底层是 SSE 还是 DSH mux。
 */
public final class ChatUiState {

    public enum Status {
        IDLE,
        CONNECTING,
        STREAMING,
        COMPLETED,
        CANCELLED,
        ERROR
    }

    private final Status status;
    private final List<ChatMessage> messages;
    private final String activeRequestId;
    private final String sessionId;
    private final ChatError error;

    public ChatUiState(Status status,
                       List<ChatMessage> messages,
                       String activeRequestId,
                       String sessionId,
                       ChatError error) {
        this.status = status;
        this.messages = Collections.unmodifiableList(
                new ArrayList<>(messages == null ? Collections.emptyList() : messages));
        this.activeRequestId = activeRequestId;
        this.sessionId = sessionId;
        this.error = error;
    }

    public static ChatUiState idle() {
        return new ChatUiState(Status.IDLE, Collections.emptyList(), null, null, null);
    }

    public Status getStatus() {
        return status;
    }

    public List<ChatMessage> getMessages() {
        return messages;
    }

    public String getActiveRequestId() {
        return activeRequestId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public ChatError getError() {
        return error;
    }

    public boolean isBusy() {
        return status == Status.CONNECTING || status == Status.STREAMING;
    }

    public boolean canSend() {
        return !isBusy();
    }

    public boolean canCancel() {
        return isBusy();
    }

    public ChatUiState withStatus(Status nextStatus) {
        return new ChatUiState(nextStatus, messages, activeRequestId, sessionId, error);
    }

    public ChatUiState withMessages(List<ChatMessage> nextMessages) {
        return new ChatUiState(status, nextMessages, activeRequestId, sessionId, error);
    }

    public ChatUiState withActiveRequestId(String nextRequestId) {
        return new ChatUiState(status, messages, nextRequestId, sessionId, error);
    }

    public ChatUiState withSessionId(String nextSessionId) {
        return new ChatUiState(status, messages, activeRequestId, nextSessionId, error);
    }

    public ChatUiState withError(ChatError nextError) {
        return new ChatUiState(Status.ERROR, messages, activeRequestId, sessionId, nextError);
    }
}
