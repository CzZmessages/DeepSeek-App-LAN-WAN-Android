package com.czz.dsh_app.chat;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.List;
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
            });
        } catch (RuntimeException ignored) {
            // 历史加载是增强项，失败不能阻塞输入。
        }
    }

    public LiveData<ChatUiState> getState() {
        return state;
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
        List<ChatMessage> requestMessages = new ArrayList<>(current.getMessages());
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
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        state.setValue(new ChatUiState(
                                ChatUiState.Status.STREAMING,
                                s.getMessages(),
                                s.getActiveRequestId(),
                                sessionId,
                                null));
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
                        int last = next.size() - 1;
                        if (last < 0 || next.get(last).getRole() != ChatMessage.Role.ASSISTANT) {
                            return;
                        }
                        next.set(last, next.get(last).append(delta));
                        state.setValue(new ChatUiState(
                                ChatUiState.Status.STREAMING,
                                next,
                                s.getActiveRequestId(),
                                s.getSessionId(),
                                null));
                    });
                }

                @Override
                public void onCompleted() {
                    runIfCurrent(requestGeneration,
                            () -> finish(ChatUiState.Status.COMPLETED, null));
                }

                @Override
                public void onError(ChatError error) {
                    ChatError safe = error == null
                            ? new ChatError(ChatError.Kind.UNKNOWN, "未知错误", 0, false)
                            : error;
                    ChatUiState.Status status = safe.getKind() == ChatError.Kind.CANCELLED
                            ? ChatUiState.Status.CANCELLED
                            : ChatUiState.Status.ERROR;
                    runIfCurrent(requestGeneration,
                            () -> finish(status, status == ChatUiState.Status.ERROR ? safe : null));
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

    private void finish(ChatUiState.Status status, ChatError error) {
        ChatUiState current = state.getValue();
        if (current == null) {
            return;
        }
        List<ChatMessage> messages = new ArrayList<>(current.getMessages());
        int last = messages.size() - 1;
        if (last >= 0 && messages.get(last).getRole() == ChatMessage.Role.ASSISTANT) {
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
