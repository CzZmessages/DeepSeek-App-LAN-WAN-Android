package com.czz.dsh_app.model;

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
    private final ApprovalRequest pendingApproval;
    private final boolean hasOlder;
    private final boolean loadingOlder;
    private final String olderError;

    public ChatUiState(Status status,
                       List<ChatMessage> messages,
                       String activeRequestId,
                       String sessionId,
                       ChatError error) {
        this(status, messages, activeRequestId, sessionId, error, null);
    }

    public ChatUiState(Status status,
                       List<ChatMessage> messages,
                       String activeRequestId,
                       String sessionId,
                       ChatError error,
                       ApprovalRequest pendingApproval) {
        this(status, messages, activeRequestId, sessionId, error, pendingApproval,
                false, false, null);
    }

    public ChatUiState(Status status,
                       List<ChatMessage> messages,
                       String activeRequestId,
                       String sessionId,
                       ChatError error,
                       ApprovalRequest pendingApproval,
                       boolean hasOlder,
                       boolean loadingOlder,
                       String olderError) {
        this.status = status;
        this.messages = Collections.unmodifiableList(
                new ArrayList<>(messages == null ? Collections.emptyList() : messages));
        this.activeRequestId = activeRequestId;
        this.sessionId = sessionId;
        this.error = error;
        this.pendingApproval = pendingApproval;
        this.hasOlder = hasOlder;
        this.loadingOlder = loadingOlder;
        this.olderError = olderError;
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

    public ApprovalRequest getPendingApproval() {
        return pendingApproval;
    }

    /** 是否还有更早的 B 会话历史可分页加载。 */
    public boolean hasOlder() {
        return hasOlder;
    }

    public boolean isLoadingOlder() {
        return loadingOlder;
    }

    /** 上一次分页失败的原因；为空表示没有错误。 */
    public String getOlderError() {
        return olderError;
    }

    public boolean hasPendingApproval() {
        return pendingApproval != null;
    }

    public boolean canAnswerApproval() {
        return pendingApproval != null;
    }

    public boolean isBusy() {
        return status == Status.CONNECTING || status == Status.STREAMING;
    }

    public boolean canSend() {
        return !isBusy() && pendingApproval == null;
    }

    public boolean canCancel() {
        return isBusy();
    }

    public ChatUiState withStatus(Status nextStatus) {
        return new ChatUiState(nextStatus, messages, activeRequestId, sessionId, error,
                pendingApproval, hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withMessages(List<ChatMessage> nextMessages) {
        return new ChatUiState(status, nextMessages, activeRequestId, sessionId, error,
                pendingApproval, hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withActiveRequestId(String nextRequestId) {
        return new ChatUiState(status, messages, nextRequestId, sessionId, error,
                pendingApproval, hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withSessionId(String nextSessionId) {
        return new ChatUiState(status, messages, activeRequestId, nextSessionId, error,
                pendingApproval, hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withError(ChatError nextError) {
        return new ChatUiState(Status.ERROR, messages, activeRequestId, sessionId, nextError,
                null, hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withApproval(ApprovalRequest request) {
        return new ChatUiState(status, messages, activeRequestId, sessionId, error, request,
                hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withoutApproval() {
        return new ChatUiState(status, messages, activeRequestId, sessionId, error, null,
                hasOlder, loadingOlder, olderError);
    }

    public ChatUiState withOlder(boolean nextHasOlder, boolean nextLoadingOlder,
                                 String nextOlderError) {
        return new ChatUiState(status, messages, activeRequestId, sessionId, error,
                pendingApproval, nextHasOlder, nextLoadingOlder, nextOlderError);
    }
}
