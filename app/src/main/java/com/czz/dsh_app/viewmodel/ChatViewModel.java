package com.czz.dsh_app.viewmodel;

import com.czz.dsh_app.chat.ChatTransport;
import com.czz.dsh_app.chat.ToolMessageFormat;
import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;
import com.czz.dsh_app.model.ChatUiState;
import com.czz.dsh_app.model.ConnectionState;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 把 transport 的任意线程回调收敛成一个主线程状态机。
 * send/cancel 由 UI 在主线程调用；旧请求的回调靠 generation 丢弃。
 */
public final class ChatViewModel extends ViewModel {

    private final ChatTransport transport;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger();
    private final MutableLiveData<ChatUiState> state =
            new MutableLiveData<>(ChatUiState.idle());
    private final MutableLiveData<ConnectionState> connection =
            new MutableLiveData<>(ConnectionState.NOT_CONFIGURED);
    private final Map<String, ToolInfo> toolCalls = new HashMap<>();

    public ChatViewModel(ChatTransport transport) {
        this.transport = transport;
        loadHistory();
    }

    private void loadHistory() {
        int historyGeneration = generation.get();
        try {
            transport.loadHistory(new ChatTransport.Listener() {
                @Override
                public void onStarted(String sessionId) {
                }

                @Override
                public void onDelta(String delta) {
                }

                @Override
                public void onCompleted() {
                }

                @Override
                public void onError(ChatError error) {
                }

                @Override
                public void onHistory(List<ChatMessage> messages) {
                    mainHandler.post(() -> connection.setValue(ConnectionState.READY));
                    if (messages == null || messages.isEmpty()) {
                        return;
                    }
                    mainHandler.post(() -> {
                        if (generation.get() != historyGeneration) {
                            return;
                        }
                        ChatUiState current = state.getValue();
                        if (current == null || current.isBusy()
                                || !current.getMessages().isEmpty()) {
                            return;
                        }
                        state.setValue(new ChatUiState(
                                ChatUiState.Status.COMPLETED,
                                messages,
                                null,
                                current.getSessionId(),
                                null));
                    });
                }

                @Override
                public void onHistoryFailed(boolean authFailed) {
                    mainHandler.post(() -> connection.setValue(
                            authFailed
                                    ? ConnectionState.AUTH_FAILED
                                    : ConnectionState.DISCONNECTED));
                }
            });
        } catch (RuntimeException ignored) {
            // 历史加载是增强项，失败不能阻塞输入。
        }
    }

    public LiveData<ChatUiState> getState() {
        return state;
    }

    public LiveData<ConnectionState> getConnection() {
        return connection;
    }

    /**
     * 由 Activity 在构造后给出初始状态（是否已配置、是否 B 模式）。
     */
    public void setConnection(ConnectionState next) {
        if (next == null) {
            return;
        }
        mainHandler.post(() -> connection.setValue(next));
    }

    public void send(String text) {
        String content = text == null ? "" : text.trim();
        if (content.isEmpty()) {
            return;
        }
        ChatUiState current = state.getValue();
        if (current == null || current.isBusy()) {
            return;
        }

        int requestGeneration = generation.incrementAndGet();
        String requestId = UUID.randomUUID().toString();
        List<ChatMessage> requestMessages = new ArrayList<>();
        for (ChatMessage message : current.getMessages()) {
            if (message.getRole() != ChatMessage.Role.TOOL) {
                requestMessages.add(message);
            }
        }
        requestMessages.add(new ChatMessage(ChatMessage.Role.USER, content, false));
        List<ChatMessage> messages = new ArrayList<>(requestMessages);
        messages.add(new ChatMessage(ChatMessage.Role.ASSISTANT, "", true));

        state.setValue(new ChatUiState(
                ChatUiState.Status.CONNECTING,
                messages,
                requestId,
                current.getSessionId(),
                null));

        ChatRequest request = new ChatRequest(current.getSessionId(), requestMessages);
        try {
            transport.send(request, new ChatTransport.Listener() {
                @Override
                public void onStarted(String sessionId) {
                    runIfCurrent(requestGeneration, () -> {
                        connection.setValue(ConnectionState.READY);
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        state.setValue(s.withStatus(ChatUiState.Status.STREAMING)
                                .withSessionId(sessionId));
                    });
                }

                @Override
                public void onDelta(String delta) {
                    if (delta == null || delta.isEmpty()) {
                        return;
                    }
                    runIfCurrent(requestGeneration, () -> {
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        List<ChatMessage> next = new ArrayList<>(s.getMessages());
                        int last = -1;
                        for (int i = next.size() - 1; i >= 0; i--) {
                            if (next.get(i).getRole() == ChatMessage.Role.ASSISTANT) {
                                last = i;
                                break;
                            }
                        }
                        if (last < 0) {
                            return;
                        }
                        next.set(last, next.get(last).append(delta));
                        state.setValue(s.withMessages(next)
                                .withStatus(ChatUiState.Status.STREAMING));
                    });
                }

                @Override
                public void onApproval(ApprovalRequest request) {
                    if (request == null) {
                        return;
                    }
                    runIfCurrent(requestGeneration, () -> {
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        state.setValue(s.withApproval(request));
                    });
                }

                @Override
                public void onToolCall(String callId, String name, String arguments) {
                    runIfCurrent(requestGeneration, () -> {
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        String id = callId == null || callId.isEmpty()
                                ? UUID.randomUUID().toString()
                                : callId;
                        String toolName = name == null || name.isEmpty() ? "tool" : name;
                        toolCalls.put(id, new ToolInfo(toolName, arguments));
                        List<ChatMessage> next = new ArrayList<>(s.getMessages());
                        int insertAt = next.size();
                        if (!next.isEmpty()) {
                            ChatMessage last = next.get(next.size() - 1);
                            if (last.getRole() == ChatMessage.Role.ASSISTANT
                                    && last.getContent().isEmpty()) {
                                insertAt = next.size() - 1;
                            }
                        }
                        next.add(insertAt, new ChatMessage(id, ChatMessage.Role.TOOL,
                                ToolMessageFormat.call(toolName, arguments), false));
                        state.setValue(s.withMessages(next)
                                .withStatus(ChatUiState.Status.STREAMING));
                    });
                }

                @Override
                public void onToolResult(String callId, String text, boolean error) {
                    runIfCurrent(requestGeneration, () -> {
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        String id = callId == null ? "" : callId;
                        ToolInfo info = toolCalls.remove(id);
                        String toolName = info == null ? "tool" : info.name;
                        String arguments = info == null ? "" : info.arguments;
                        List<ChatMessage> next = new ArrayList<>(s.getMessages());
                        int index = -1;
                        for (int i = next.size() - 1; i >= 0; i--) {
                            ChatMessage message = next.get(i);
                            if (message.getRole() == ChatMessage.Role.TOOL
                                    && message.getId().equals(id)) {
                                index = i;
                                break;
                            }
                        }
                        ChatMessage result = new ChatMessage(id, ChatMessage.Role.TOOL,
                                ToolMessageFormat.result(toolName, arguments, text, error), false);
                        if (index >= 0) {
                            next.set(index, result);
                        } else {
                            next.add(result);
                        }
                        state.setValue(s.withMessages(next));
                    });
                }

                @Override
                public void onCompleted() {
                    runIfCurrent(requestGeneration, () -> {
                        connection.setValue(ConnectionState.READY);
                        finish(ChatUiState.Status.COMPLETED, null);
                    });
                }

                @Override
                public void onError(ChatError error) {
                    ChatError safe = error == null
                            ? new ChatError(ChatError.Kind.UNKNOWN, "未知错误", 0, false)
                            : error;
                    ChatUiState.Status status = safe.getKind() == ChatError.Kind.CANCELLED
                            ? ChatUiState.Status.CANCELLED
                            : ChatUiState.Status.ERROR;
                    runIfCurrent(requestGeneration, () -> {
                        if (status == ChatUiState.Status.ERROR) {
                            connection.setValue(connectionFor(safe));
                        }
                        finish(status, status == ChatUiState.Status.ERROR ? safe : null);
                    });
                }
            });
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? "发送失败" : e.getMessage();
            ChatError error = new ChatError(ChatError.Kind.UNKNOWN, message, 0, false);
            runIfCurrent(requestGeneration,
                    () -> finish(ChatUiState.Status.ERROR, error));
        }
    }

    public void cancel() {
        ChatUiState current = state.getValue();
        if (current == null || !current.isBusy()) {
            return;
        }
        generation.incrementAndGet();
        transport.cancel();
        finish(ChatUiState.Status.CANCELLED, null);
    }

    /**
     * 回传当前待审批决定；UI 只在 {@link ChatUiState#canAnswerApproval()} 时调用。
     */
    public void answerApproval(ApprovalDecision decision) {
        ChatUiState current = state.getValue();
        if (current == null) {
            return;
        }
        ApprovalRequest pending = current.getPendingApproval();
        if (pending == null) {
            return;
        }
        ApprovalDecision safe = decision == null ? ApprovalDecision.REJECT : decision;
        state.setValue(current.withoutApproval());
        try {
            transport.answerApproval(pending.getEventId(), safe);
        } catch (RuntimeException error) {
            String message = error.getMessage() == null ? "审批回传失败" : error.getMessage();
            finish(ChatUiState.Status.ERROR,
                    new ChatError(ChatError.Kind.PROTOCOL, message, 0, false));
        }
    }

    private static ConnectionState connectionFor(ChatError error) {
        switch (error.getKind()) {
            case AUTH:
                return ConnectionState.AUTH_FAILED;
            case NETWORK:
            case SERVER:
            case RATE_LIMIT:
                return ConnectionState.DISCONNECTED;
            case CANCELLED:
                return ConnectionState.READY;
            default:
                return ConnectionState.ERROR;
        }
    }

    private static final class ToolInfo {        final String name;
        final String arguments;

        ToolInfo(String name, String arguments) {
            this.name = name;
            this.arguments = arguments;
        }
    }

    private void finish(ChatUiState.Status status, ChatError error) {
        ChatUiState current = state.getValue();
        if (current == null) {
            return;
        }
        List<ChatMessage> messages = new ArrayList<>(current.getMessages());
        int last = -1;
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).getRole() == ChatMessage.Role.ASSISTANT) {
                last = i;
                break;
            }
        }
        if (last >= 0) {
            ChatMessage lastMessage = messages.get(last);
            boolean failedWithoutContent = (status == ChatUiState.Status.ERROR
                    || status == ChatUiState.Status.CANCELLED)
                    && lastMessage.getContent().isEmpty();
            if (failedWithoutContent) {
                messages.remove(last);
            } else {
                messages.set(last, lastMessage.finish());
            }
        }
        state.setValue(new ChatUiState(
                status,
                messages,
                null,
                current.getSessionId(),
                error));
    }

    private void runIfCurrent(int requestGeneration, Runnable action) {
        mainHandler.post(() -> {
            if (generation.get() != requestGeneration) {
                return;
            }
            action.run();
        });
    }

    @Override
    protected void onCleared() {
        generation.incrementAndGet();
        transport.close();
    }

    public static final class Factory implements ViewModelProvider.Factory {

        private final Supplier<ChatTransport> transportSupplier;

        public Factory(Supplier<ChatTransport> transportSupplier) {
            this.transportSupplier = transportSupplier;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends ViewModel> T create(Class<T> modelClass) {
            if (modelClass.isAssignableFrom(ChatViewModel.class)) {
                return (T) new ChatViewModel(transportSupplier.get());
            }
            throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
        }
    }
}
