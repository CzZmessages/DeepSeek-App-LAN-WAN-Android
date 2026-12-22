package com.czz.dsh_app.viewmodel;

import com.czz.dsh_app.chat.ChatTransport;
import com.czz.dsh_app.chat.ToolMessageFormat;
import com.czz.dsh_app.data.ConversationStore;
import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;
import com.czz.dsh_app.model.ChatUiState;
import com.czz.dsh_app.model.ConnectionState;
import com.czz.dsh_app.model.Conversation;
import com.czz.dsh_app.model.ConversationSummary;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 把 transport 的任意线程回调收敛成一个主线程状态机。
 * send/cancel 由 UI 在主线程调用；旧请求的回调靠 generation 丢弃。
 */
public final class ChatViewModel extends ViewModel {

    public static final String UNTITLED_CONVERSATION = "新会话";

    private final ChatTransport transport;
    private final ConversationStore conversationStore;
    private final ExecutorService ioExecutor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger generation = new AtomicInteger();
    private final MutableLiveData<ChatUiState> state =
            new MutableLiveData<>(ChatUiState.idle());
    private final MutableLiveData<ConnectionState> connection =
            new MutableLiveData<>(ConnectionState.NOT_CONFIGURED);
    private final MutableLiveData<List<ConversationSummary>> conversations =
            new MutableLiveData<>(Collections.emptyList());
    private final Map<String, ToolInfo> toolCalls = new HashMap<>();
    private String conversationId = "";
    private String conversationTitle = "";
    /** 当前 messages 前缀里有多少条来自 B 历史窗口（用于分页时只追加 live tail）。 */
    private int historyMessageCount;

    public ChatViewModel(ChatTransport transport) {
        this(transport, null);
    }

    /**
     * @param conversationStore A 模式传本地存储；B 模式传 null，抽屉仍用 Host 会话列表
     */
    public ChatViewModel(ChatTransport transport, ConversationStore conversationStore) {
        this.transport = transport;
        this.conversationStore = conversationStore;
        this.ioExecutor = conversationStore == null
                ? null
                : Executors.newSingleThreadExecutor();
        loadHistory();
        if (conversationStore != null) {
            restoreLastConversation();
            refreshConversations();
        }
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
                public void onHistory(List<ChatMessage> messages, boolean hasMore) {
                    mainHandler.post(() -> connection.setValue(ConnectionState.READY));
                    List<ChatMessage> historyMessages = messages == null
                            ? Collections.emptyList() : messages;
                    if (historyMessages.isEmpty() && !hasMore) {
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
                        historyMessageCount = historyMessages.size();
                        state.setValue(new ChatUiState(
                                ChatUiState.Status.COMPLETED,
                                historyMessages,
                                null,
                                current.getSessionId(),
                                null,
                                null,
                                hasMore,
                                false,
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

    // ---- A 模式本地会话 ----

    private void restoreLastConversation() {
        int loadGeneration = generation.get();
        ioExecutor.execute(() -> {
            Conversation last = conversationStore.loadLast();
            if (last == null) {
                return;
            }
            mainHandler.post(() -> {
                if (generation.get() != loadGeneration) {
                    return;
                }
                ChatUiState current = state.getValue();
                if (current == null || current.isBusy()
                        || !current.getMessages().isEmpty()) {
                    return;
                }
                applyConversation(last);
            });
        });
    }

    private void applyConversation(Conversation conversation) {
        conversationId = conversation.getId();
        conversationTitle = conversation.getTitle().isEmpty()
                ? UNTITLED_CONVERSATION : conversation.getTitle();
        historyMessageCount = 0;
        state.setValue(new ChatUiState(
                ChatUiState.Status.COMPLETED,
                conversation.getMessages(),
                null,
                null,
                null));
    }

    /** 抽屉数据：后台读，主线程提交。 */
    public void refreshConversations() {
        if (conversationStore == null) {
            return;
        }
        ioExecutor.execute(() -> {
            List<ConversationSummary> summaries = conversationStore.list();
            mainHandler.post(() -> conversations.setValue(summaries));
        });
    }

    public LiveData<List<ConversationSummary>> getConversations() {
        return conversations;
    }

    public String getCurrentConversationId() {
        return conversationId;
    }

    public String getCurrentConversationTitle() {
        return conversationTitle;
    }

    /** 新建空会话：清空界面，不落盘（发第一条消息时才写文件）。 */
    public void newConversation() {
        if (conversationStore == null) {
            return;
        }
        ChatUiState current = state.getValue();
        if (current != null && current.isBusy()) {
            cancel();
        }
        generation.incrementAndGet();
        toolCalls.clear();
        conversationId = UUID.randomUUID().toString();
        conversationTitle = UNTITLED_CONVERSATION;
        historyMessageCount = 0;
        state.setValue(ChatUiState.idle());
        String openedId = conversationId;
        ioExecutor.execute(() -> conversationStore.setLastOpened(openedId));
    }

    public void openConversation(String id) {
        if (conversationStore == null || id == null || id.isEmpty()
                || id.equals(conversationId)) {
            return;
        }
        ChatUiState current = state.getValue();
        if (current != null && current.isBusy()) {
            cancel();
        }
        int loadGeneration = generation.incrementAndGet();
        toolCalls.clear();
        ioExecutor.execute(() -> {
            Conversation conversation = conversationStore.load(id);
            if (conversation == null) {
                return;
            }
            conversationStore.setLastOpened(id);
            mainHandler.post(() -> {
                if (generation.get() != loadGeneration) {
                    return;
                }
                applyConversation(conversation);
            });
        });
    }

    public void renameConversation(String id, String title) {
        if (conversationStore == null || id == null) {
            return;
        }
        String safeTitle = title == null ? "" : title.trim();
        if (safeTitle.isEmpty()) {
            return;
        }
        ioExecutor.execute(() -> {
            conversationStore.rename(id, safeTitle);
            List<ConversationSummary> summaries = conversationStore.list();
            mainHandler.post(() -> {
                conversations.setValue(summaries);
                if (id.equals(conversationId)) {
                    conversationTitle = safeTitle;
                    // 触发一次观察，让工具栏标题立即刷新
                    ChatUiState currentState = state.getValue();
                    if (currentState != null) {
                        state.setValue(currentState.withMessages(currentState.getMessages()));
                    }
                }
            });
        });
    }

    public void deleteConversation(String id) {
        if (conversationStore == null || id == null) {
            return;
        }
        if (id.equals(conversationId)) {
            ChatUiState currentState = state.getValue();
            if (currentState != null && currentState.isBusy()) {
                // 先停掉在途请求，避免它 finish 时把已删会话重新写回
                cancel();
            }
        }
        boolean deletingCurrent = id.equals(conversationId);
        int deleteGeneration = generation.get();
        ioExecutor.execute(() -> {
            conversationStore.delete(id);
            Conversation fallback = conversationStore.loadLast();
            List<ConversationSummary> summaries = conversationStore.list();
            mainHandler.post(() -> {
                conversations.setValue(summaries);
                if (!deletingCurrent || generation.get() != deleteGeneration) {
                    return;
                }
                if (fallback != null) {
                    applyConversation(fallback);
                } else {
                    newConversation();
                }
            });
        });
    }

    private void persistMessages(List<ChatMessage> messages) {
        if (conversationStore == null || ioExecutor == null) {
            return;
        }
        List<ChatMessage> filtered = new ArrayList<>();
        for (ChatMessage message : messages) {
            if (message.getRole() == ChatMessage.Role.TOOL) {
                continue;
            }
            filtered.add(message.finish());
        }
        if (filtered.isEmpty()) {
            return;
        }
        ensureConversation();
        if (conversationTitle.isEmpty()
                || UNTITLED_CONVERSATION.equals(conversationTitle)) {
            String derived = Conversation.deriveTitle(filtered);
            if (!derived.isEmpty()) {
                conversationTitle = derived;
            }
        }
        final Conversation conversation = new Conversation(
                conversationId, conversationTitle, System.currentTimeMillis(), filtered);
        ioExecutor.execute(() -> {
            conversationStore.save(conversation);
            List<ConversationSummary> summaries = conversationStore.list();
            mainHandler.post(() -> conversations.setValue(summaries));
        });
    }

    private void ensureConversation() {
        if (conversationId.isEmpty()) {
            conversationId = UUID.randomUUID().toString();
        }
        if (conversationTitle.isEmpty()) {
            conversationTitle = UNTITLED_CONVERSATION;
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
                null,
                null,
                current.hasOlder(),
                false,
                null));

        // 先落盘本轮 prompt：即使发送后立即被杀进程，上下文也不丢
        persistMessages(requestMessages);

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
                error,
                null,
                current.hasOlder(),
                false,
                null));
        persistMessages(messages);
    }

    /**
     * B 模式上拉加载更早历史：只在非生成中、还有更早页时触发；
     * 返回的合并窗口与前缀计数拼回当前 live tail。
     */
    public void loadOlderHistory() {
        if (conversationStore != null) {
            return;
        }
        ChatUiState current = state.getValue();
        if (current == null || current.isBusy()
                || !current.hasOlder() || current.isLoadingOlder()) {
            return;
        }
        int olderGeneration = generation.get();
        ChatUiState loadingState = current.withOlder(true, true, null);
        state.setValue(loadingState);
        try {
            transport.loadOlderHistory(new ChatTransport.Listener() {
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
                public void onOlderHistory(List<ChatMessage> messages, boolean hasMore) {
                    mainHandler.post(() -> {
                        if (generation.get() != olderGeneration) {
                            return;
                        }
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        List<ChatMessage> merged = mergeOlderHistory(
                                s.getMessages(), historyMessageCount, messages);
                        historyMessageCount = messages == null ? 0 : messages.size();
                        state.setValue(s.withMessages(merged).withOlder(hasMore, false, null));
                    });
                }

                @Override
                public void onOlderHistoryFailed(boolean authFailed, String message) {
                    mainHandler.post(() -> {
                        if (generation.get() != olderGeneration) {
                            return;
                        }
                        ChatUiState s = state.getValue();
                        if (s == null) {
                            return;
                        }
                        String text = message == null || message.isEmpty()
                                ? "加载更早消息失败" : message;
                        state.setValue(s.withOlder(s.hasOlder(), false, text));
                        if (authFailed) {
                            connection.setValue(ConnectionState.AUTH_FAILED);
                        }
                    });
                }
            });
        } catch (RuntimeException e) {
            String text = e.getMessage() == null ? "加载更早消息失败" : e.getMessage();
            state.setValue(loadingState.withOlder(true, false, text));
        }
    }

    /**
     * 合并分页返回的更早历史和当前 live tail。
     *
     * @param currentMessages   当前 state 里的消息
     * @param historyPrefixCount 旧历史消息条数（当前消息列表前缀）
     * @param mergedHistory     分页后合并的完整历史窗口
     */
    static List<ChatMessage> mergeOlderHistory(List<ChatMessage> currentMessages,
                                               int historyPrefixCount,
                                               List<ChatMessage> mergedHistory) {
        if (mergedHistory == null) {
            return new ArrayList<>(
                    currentMessages == null ? Collections.emptyList() : currentMessages);
        }
        List<ChatMessage> merged = new ArrayList<>(mergedHistory);
        int currentSize = currentMessages == null ? 0 : currentMessages.size();
        int start = Math.max(0, Math.min(historyPrefixCount, currentSize));
        if (currentMessages != null) {
            for (int i = start; i < currentSize; i++) {
                merged.add(currentMessages.get(i));
            }
        }
        return merged;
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
        if (ioExecutor != null) {
            ioExecutor.shutdown();
        }
    }

    public static final class Factory implements ViewModelProvider.Factory {

        private final Supplier<ChatTransport> transportSupplier;
        private final ConversationStore conversationStore;

        public Factory(Supplier<ChatTransport> transportSupplier) {
            this(transportSupplier, null);
        }

        public Factory(Supplier<ChatTransport> transportSupplier,
                       ConversationStore conversationStore) {
            this.transportSupplier = transportSupplier;
            this.conversationStore = conversationStore;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T extends ViewModel> T create(Class<T> modelClass) {
            if (modelClass.isAssignableFrom(ChatViewModel.class)) {
                return (T) new ChatViewModel(transportSupplier.get(), conversationStore);
            }
            throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
        }
    }
}
