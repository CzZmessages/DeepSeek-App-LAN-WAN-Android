package com.czz.dsh_app.net;

import android.util.Log;

import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;
import com.czz.dsh_app.chat.ChatTransport;
import com.czz.dsh_app.chat.ToolMessageFormat;
import com.czz.dsh_app.model.DshFollowSnapshot;
import com.czz.dsh_app.model.DshHistoryPage;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * B 主线：把 DSH Host 的 session/follow 流映射成 ChatTransport。
 *
 * <p>一轮 = 打开 follow 订阅 -> 收到 snapshot 后 prompt -> 消费 assistant-stream 的
 * text-chunks -> turn/end 结束。一轮结束后 mux 关闭，API Peer 失效，下一轮重新 /connect。</p>
 */
public final class DshHostTransport implements ChatTransport {

    private static final int HISTORY_PAGE_SIZE = 20;
    /** 单次上拉最多追加的页数，避免全注入窗口时无限翻页。 */
    private static final int MAX_OLDER_PAGE_LOOPS = 5;

    private final DshHostClient client;
    private final String defaultSessionId;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "dsh-host-transport");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final AtomicBoolean finished = new AtomicBoolean();
    private final AtomicBoolean historyLoading = new AtomicBoolean();
    private final AtomicBoolean olderLoading = new AtomicBoolean();

    /** 已加载在内存里的 B 历史记录（按时间升序），分页时在头部续接。 */
    private volatile List<JsonObject> historyRecords = Collections.emptyList();
    private volatile long historyThroughSeq;
    private volatile long historyOldestSeq = -1L;
    private volatile boolean historyHasMore;

    private volatile Listener listener;
    private volatile WebSocket socket;
    private volatile String activeSessionId;
    private volatile String promptText;
    private volatile String streamId;
    private volatile String eventStreamId;
    private volatile String eventClientId;
    private volatile ApprovalRequest pendingApproval;
    private volatile ApprovalDecision pendingDecision;
    private volatile boolean approvalNotified;
    private volatile boolean prompted;
    private volatile boolean hasDelta;
    private volatile String finalText = "";

    public DshHostTransport(DshHostClient client, String defaultSessionId) {
        this.client = client;
        this.defaultSessionId = defaultSessionId;
    }

    @Override
    public void loadHistory(Listener historyListener) {
        if (historyListener == null || defaultSessionId == null || defaultSessionId.isEmpty()) {
            return;
        }
        if (listener != null || !historyLoading.compareAndSet(false, true)) {
            return;
        }
        io.execute(() -> {
            try {
                DshFollowSnapshot snapshot = client.followOnce(defaultSessionId, 20);
                List<JsonObject> records = extractEventRecords(snapshot.getRaw());
                historyRecords = records;
                historyThroughSeq = snapshot.getCursor();
                historyOldestSeq = oldestSeq(records);
                historyHasMore = snapshot.hasMore() && historyOldestSeq > 0;
                historyListener.onHistory(historyFromRecords(records), historyHasMore);
            } catch (IOException | RuntimeException error) {
                historyListener.onHistoryFailed(isAuthError(error));
            } finally {
                client.invalidateSession();
                historyLoading.set(false);
            }
        });
    }

    /**
     * 上拉更早历史：从当前窗口最老 event.seq 之前再取一页，合并后回调完整可见消息窗口。
     * 单次最多翻 {@link #MAX_OLDER_PAGE_LOOPS} 页，遇到全是注入消息的页时继续往前翻。
     */
    @Override
    public void loadOlderHistory(Listener olderListener) {
        if (olderListener == null) {
            return;
        }
        if (defaultSessionId == null || defaultSessionId.isEmpty()) {
            olderListener.onOlderHistoryFailed(false, "没有选中的 DSH 会话");
            return;
        }
        if (!olderLoading.compareAndSet(false, true)) {
            olderListener.onOlderHistoryFailed(false, "正在加载更早消息");
            return;
        }
        io.execute(() -> {
            boolean authFailed = false;
            String failure = null;
            List<ChatMessage> messages = null;
            boolean hasMore = false;
            try {
                if (listener != null) {
                    failure = "当前正在生成，稍后再加载";
                } else {
                    List<JsonObject> records = historyRecords;
                    long throughSeq = historyThroughSeq;
                    long beforeSeq = historyOldestSeq;
                    boolean more = historyHasMore;
                    if (!records.isEmpty() && beforeSeq > 0 && more) {
                        int visibleBefore = historyFromRecords(records).size();
                        for (int i = 0; i < MAX_OLDER_PAGE_LOOPS && more && beforeSeq > 0; i++) {
                            DshHistoryPage page = client.pageHistory(
                                    defaultSessionId, throughSeq, beforeSeq, HISTORY_PAGE_SIZE);
                            List<JsonObject> pageRecords = extractEventRecords(page.getRaw());
                            if (pageRecords.isEmpty()) {
                                more = false;
                                break;
                            }
                            records = mergeRecords(pageRecords, records);
                            beforeSeq = oldestSeq(records);
                            more = page.hasMore() && beforeSeq > 0;
                            if (historyFromRecords(records).size() > visibleBefore) {
                                break;
                            }
                        }
                    } else {
                        more = false;
                    }
                    messages = historyFromRecords(records);
                    hasMore = more;
                    historyRecords = records;
                    historyOldestSeq = beforeSeq;
                    historyHasMore = more;
                }
            } catch (IOException | RuntimeException error) {
                authFailed = isAuthError(error);
                failure = error.getMessage() == null ? "加载更早消息失败" : error.getMessage();
            } finally {
                client.invalidateSession();
                olderLoading.set(false);
            }
            if (failure != null) {
                olderListener.onOlderHistoryFailed(authFailed, failure);
            } else {
                olderListener.onOlderHistory(messages, hasMore);
            }
        });
    }

    /** 只保留 snapshot/page 里的 event 记录（忽略非 event 与控制记录）。 */
    static List<JsonObject> extractEventRecords(JsonObject raw) {
        List<JsonObject> records = new ArrayList<>();
        if (raw == null) {
            return records;
        }
        JsonArray array = raw.getAsJsonArray("records");
        if (array == null) {
            return records;
        }
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject record = element.getAsJsonObject();
            if (!record.has("type") || !record.get("type").isJsonPrimitive()
                    || !"event".equals(record.get("type").getAsString())) {
                continue;
            }
            JsonObject event = record.has("event") && record.get("event").isJsonObject()
                    ? record.getAsJsonObject("event") : null;
            if (event == null || !event.has("type")) {
                continue;
            }
            records.add(record);
        }
        return records;
    }

    /** 合并两段按时间升序的记录：older 在前，newer 在后，按 event.seq 去重。 */
    static List<JsonObject> mergeRecords(List<JsonObject> older, List<JsonObject> newer) {
        List<JsonObject> merged = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        appendRecords(merged, older, seen);
        appendRecords(merged, newer, seen);
        return merged;
    }

    private static void appendRecords(List<JsonObject> target, List<JsonObject> source,
                                      Set<Long> seen) {
        if (source == null) {
            return;
        }
        for (JsonObject record : source) {
            long seq = recordSeq(record);
            if (seq >= 0 && !seen.add(seq)) {
                continue;
            }
            target.add(record);
        }
    }

    /** 历史窗口里最老的 event.seq；没有 seq 时返回 -1。 */
    static long oldestSeq(List<JsonObject> records) {
        long oldest = Long.MAX_VALUE;
        if (records == null) {
            return -1L;
        }
        for (JsonObject record : records) {
            long seq = recordSeq(record);
            if (seq >= 0 && seq < oldest) {
                oldest = seq;
            }
        }
        return oldest == Long.MAX_VALUE ? -1L : oldest;
    }

    private static long recordSeq(JsonObject record) {
        if (record == null || !record.has("event") || !record.get("event").isJsonObject()) {
            return -1L;
        }
        JsonObject event = record.getAsJsonObject("event");
        if (!event.has("seq") || !event.get("seq").isJsonPrimitive()) {
            return -1L;
        }
        try {
            return event.get("seq").getAsLong();
        } catch (RuntimeException error) {
            return -1L;
        }
    }

    static List<ChatMessage> historyFromSnapshot(JsonObject raw) {
        return historyFromRecords(extractEventRecords(raw));
    }

    static List<ChatMessage> historyFromRecords(List<JsonObject> records) {
        List<ChatMessage> messages = new ArrayList<>();
        if (records == null) {
            return messages;
        }
        Map<String, Integer> toolIndexById = new HashMap<>();
        Map<String, HistoryToolCall> toolCallsById = new HashMap<>();
        for (JsonObject record : records) {
            if (record == null) {
                continue;
            }
            JsonObject event = record.has("event") && record.get("event").isJsonObject()
                    ? record.getAsJsonObject("event") : null;
            if (event == null || !event.has("type")) {
                continue;
            }
            String eventType = event.get("type").getAsString();
            if ("user/message".equals(eventType)) {
                if (isInjectedUserMessage(event)) {
                    continue;
                }
                String text = userMessageText(event);
                if (!text.isEmpty()) {
                    messages.add(new ChatMessage(ChatMessage.Role.USER, text, false));
                }
            } else if ("assistant/message".equals(eventType)) {
                String text = messageText(event);
                if (!text.isEmpty()) {
                    messages.add(new ChatMessage(ChatMessage.Role.ASSISTANT, text, false));
                }
            } else if ("tool/call".equals(eventType)) {
                JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
                if (data == null) {
                    continue;
                }
                String callId = stringField(data, "callId");
                String name = stringField(data, "name");
                if (name.isEmpty()) {
                    name = "tool";
                }
                String arguments = stringField(data, "arguments");
                messages.add(new ChatMessage(ChatMessage.Role.TOOL,
                        ToolMessageFormat.call(name, arguments), false));
                if (!callId.isEmpty()) {
                    toolIndexById.put(callId, messages.size() - 1);
                    toolCallsById.put(callId, new HistoryToolCall(name, arguments));
                }
            } else if ("tool/result".equals(eventType)) {
                JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
                if (data == null || !data.has("message")) {
                    continue;
                }
                JsonObject resultMessage = data.getAsJsonObject("message");
                String callId = stringField(resultMessage, "toolCallId");
                if (callId.isEmpty() && resultMessage.has("source")) {
                    JsonElement source = resultMessage.get("source");
                    if (source != null && source.isJsonObject()) {
                        callId = stringField(source.getAsJsonObject(), "callId");
                    }
                }
                boolean error = resultMessage.has("isError")
                        && !resultMessage.get("isError").isJsonNull()
                        && resultMessage.get("isError").getAsBoolean();
                String text = messageText(event);
                HistoryToolCall call = callId.isEmpty() ? null : toolCallsById.remove(callId);
                Integer index = callId.isEmpty() ? null : toolIndexById.remove(callId);
                ChatMessage formatted = new ChatMessage(ChatMessage.Role.TOOL,
                        ToolMessageFormat.result(call == null ? "tool" : call.name,
                                call == null ? "" : call.arguments, text, error), false);
                if (index != null && index >= 0 && index < messages.size()) {
                    messages.set(index, formatted);
                } else {
                    messages.add(formatted);
                }
            }
        }
        return messages;
    }

    private static final class HistoryToolCall {
        final String name;
        final String arguments;

        HistoryToolCall(String name, String arguments) {
            this.name = name;
            this.arguments = arguments;
        }
    }

    /**
     * Host 注入的上下文消息（time-context、runtime-context、skill 目录、插件提示等）不是用户输入，
     * 历史里不应当渲染成“你”。真实用户消息的 source.kind 固定为 "user"；老格式没有 source 时按用户消息处理。
     */
    private static boolean isInjectedUserMessage(JsonObject event) {
        JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
        if (data == null || !data.has("source")) {
            return false;
        }
        JsonElement source = data.get("source");
        if (source == null || !source.isJsonObject()) {
            return false;
        }
        JsonObject sourceObject = source.getAsJsonObject();
        if (!sourceObject.has("kind") || sourceObject.get("kind").isJsonNull()) {
            return false;
        }
        return !"user".equals(sourceObject.get("kind").getAsString());
    }

    private static String userMessageText(JsonObject event) {
        JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
        if (data == null || !data.has("content")) {
            return "";
        }
        JsonElement content = data.get("content");
        if (content == null || content.isJsonNull()) {
            return "";
        }
        if (content.isJsonPrimitive()) {
            return content.getAsString();
        }
        if (!content.isJsonArray()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (JsonElement element : content.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject part = element.getAsJsonObject();
            if (part.has("type") && "text".equals(part.get("type").getAsString())
                    && part.has("text") && !part.get("text").isJsonNull()) {
                builder.append(part.get("text").getAsString());
            }
        }
        return builder.toString();
    }

    @Override
    public void send(ChatRequest request, Listener listener) {
        if (this.listener != null) {
            listener.onError(new ChatError(ChatError.Kind.PROTOCOL, "上一条消息还没结束", 0, false));
            return;
        }
        String sessionId = request.getSessionId();
        if (sessionId == null || sessionId.isEmpty()) {
            sessionId = defaultSessionId;
        }
        if (sessionId == null || sessionId.isEmpty()) {
            listener.onError(new ChatError(ChatError.Kind.PROTOCOL, "没有选中的 DSH 会话", 0, false));
            return;
        }
        String text = lastUserText(request.getMessages());
        if (text.isEmpty()) {
            listener.onError(new ChatError(ChatError.Kind.PROTOCOL, "没有可发送的用户消息", 0, false));
            return;
        }

        this.listener = listener;
        this.activeSessionId = sessionId;
        this.promptText = text;
        this.streamId = "transport-" + UUID.randomUUID();
        this.eventStreamId = "transport-events-" + UUID.randomUUID();
        this.eventClientId = null;
        this.prompted = false;
        this.hasDelta = false;
        this.finalText = "";
        this.finished.set(false);
        this.cancelled.set(false);

        listener.onStarted(sessionId);
        io.execute(this::openSubscription);
    }

    private void openSubscription() {
        if (isDone()) {
            return;
        }
        try {
            // Approval is a forwarded Remote Event waterfall; the peer must opt into answers.
            client.connect("answer");
            socket = client.openMux(new MuxListener());
        } catch (IOException error) {
            fail(toChatError(error));
        }
    }

    private final class MuxListener extends WebSocketListener {

        @Override
        public void onOpen(WebSocket webSocket, Response response) {
            if (isDone()) {
                webSocket.close(1000, "cancelled");
                return;
            }
            JsonObject frame = DshHostClient.followOpenFrame(
                    streamId, activeSessionId, 1);
            if (!webSocket.send(frame.toString())) {
                fail(new ChatError(ChatError.Kind.NETWORK, "mux 发送 follow 失败", 0, true));
                return;
            }
            JsonObject events = DshHostClient.eventStreamOpenFrame(eventStreamId);
            if (!webSocket.send(events.toString())) {
                fail(new ChatError(ChatError.Kind.NETWORK, "mux 发送 $events 失败", 0, true));
            }
        }

        @Override
        public void onMessage(WebSocket webSocket, String text) {
            handleFrame(text);
        }

        @Override
        public void onFailure(WebSocket webSocket, Throwable error, Response response) {
            if (cancelled.get()) {
                return;
            }
            fail(new ChatError(ChatError.Kind.NETWORK,
                    error == null ? "mux 连接失败" : error.getMessage(), 0, true));
        }

        @Override
        public void onClosed(WebSocket webSocket, int code, String reason) {
            if (isDone()) {
                return;
            }
            fail(new ChatError(ChatError.Kind.NETWORK, "mux 已关闭: " + reason, 0, true));
        }
    }

    private void handleFrame(String text) {
        if (isDone()) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            String type = root.get("type").getAsString();
            String frameStreamId = root.has("streamId") && !root.get("streamId").isJsonNull()
                    ? root.get("streamId").getAsString()
                    : "";
            if ("item".equals(type)) {
                JsonObject value = root.getAsJsonObject("value");
                if (value == null || !value.has("type")) {
                    return;
                }
                String valueType = value.get("type").getAsString();
                if (eventStreamId != null && eventStreamId.equals(frameStreamId)) {
                    handleEventStreamValue(value);
                    return;
                }
                if ("ready".equals(valueType) || "waterfall".equals(valueType)) {
                    handleEventStreamValue(value);
                    return;
                }
                if ("snapshot".equals(valueType)) {
                    sendPromptOnce();
                } else if ("assistant-stream".equals(valueType)) {
                    handleAssistantStream(value);
                } else if ("event".equals(valueType)) {
                    handleEvent(value);
                }
            } else if ("error".equals(type)) {
                JsonObject error = root.getAsJsonObject("error");
                String code = error != null && error.has("code") ? error.get("code").getAsString() : "unknown";
                String message = error != null && error.has("message") ? error.get("message").getAsString() : "";
                if (eventStreamId != null && eventStreamId.equals(frameStreamId)) {
                    debug("$events error " + code + " " + message);
                    return;
                }
                fail(new ChatError(ChatError.Kind.PROTOCOL, code + " " + message, 0, false));
            } else if ("end".equals(type)) {
                if (eventStreamId != null && eventStreamId.equals(frameStreamId)) {
                    debug("$events ended");
                    return;
                }
                fail(new ChatError(ChatError.Kind.NETWORK, "mux 在完成前结束", 0, true));
            }
        } catch (RuntimeException error) {
            debug("frame parse failed: " + error + " text="
                    + (text.length() > 600 ? text.substring(0, 600) : text));
            fail(new ChatError(ChatError.Kind.PROTOCOL,
                    "解析 mux 帧失败: " + error.getMessage(), 0, false));
        }
    }

    private void handleEventStreamValue(JsonObject value) {
        String type = value.has("type") ? value.get("type").getAsString() : "";
        if ("ready".equals(type)) {
            synchronized (this) {
                eventClientId = value.has("clientId") ? value.get("clientId").getAsString() : null;
                debug("$events ready clientId=" + shortId(eventClientId));
                if (pendingApproval != null) {
                    if (pendingDecision != null) {
                        flushApprovalLocked();
                    } else {
                        notifyApprovalLocked();
                    }
                }
            }
            return;
        }
        if ("waterfall".equals(type)) {
            handleApprovalWaterfall(value);
            return;
        }
        if ("cancel".equals(type)) {
            debug("$events cancelled");
            synchronized (this) {
                pendingApproval = null;
                pendingDecision = null;
                approvalNotified = false;
            }
            return;
        }
        debug("$events value type=" + type);
    }

    private void handleApprovalWaterfall(JsonObject value) {
        String event = value.has("event") ? value.get("event").getAsString() : "";
        if (!"approval/request".equals(event)) {
            debug("waterfall " + event + " ignored");
            return;
        }
        String eventId = value.has("eventId") ? value.get("eventId").getAsString() : "";
        String agentId = value.has("agentId") ? value.get("agentId").getAsString() : "";
        JsonObject request = value.has("request") ? value.getAsJsonObject("request") : null;
        String toolName = stringField(request, "toolName");
        String callId = stringField(request, "callId");
        String reason = stringField(request, "reason");
        String displayReason = stringField(request, "displayReason");
        debug("approval eventId=" + shortId(eventId)
                + " agentId=" + shortId(agentId)
                + " toolName=" + toolName
                + " callId=" + callId
                + " reason=" + (displayReason.isEmpty() ? reason : displayReason));

        synchronized (this) {
            if (pendingApproval != null) {
                debug("approval rejected: another approval is still pending");
                fail(new ChatError(ChatError.Kind.PROTOCOL,
                        "同时收到多个审批请求，当前只支持一个", 0, false));
                return;
            }
            pendingApproval = new ApprovalRequest(eventId, toolName, callId, reason, displayReason);
            pendingDecision = null;
            approvalNotified = false;
            if (eventClientId == null) {
                debug("approval waiting for $events ready");
                return;
            }
            notifyApprovalLocked();
        }
    }

    @Override
    public void answerApproval(String eventId, ApprovalDecision decision) {
        synchronized (this) {
            if (isDone() || pendingApproval == null
                    || !pendingApproval.getEventId().equals(eventId)) {
                return;
            }
            pendingDecision = decision == null ? ApprovalDecision.REJECT : decision;
            flushApprovalLocked();
        }
    }

    private void notifyApprovalLocked() {
        if (pendingApproval == null || approvalNotified) {
            return;
        }
        approvalNotified = true;
        Listener current = listener;
        if (current != null) {
            current.onApproval(pendingApproval);
        }
    }

    private void flushApprovalLocked() {
        if (pendingApproval == null || pendingDecision == null || eventClientId == null) {
            return;
        }
        ApprovalRequest request = pendingApproval;
        ApprovalDecision decision = pendingDecision;
        pendingApproval = null;
        pendingDecision = null;
        approvalNotified = false;
        String clientId = eventClientId;
        io.execute(() -> {
            if (isDone()) {
                return;
            }
            try {
                client.answerApproval(clientId, request.getEventId(), decision.wireValue());
                debug("approval answered " + decision.wireValue()
                        + " eventId=" + shortId(request.getEventId()));
            } catch (IOException error) {
                debug("approval answer failed: " + error.getMessage());
                fail(new ChatError(ChatError.Kind.PROTOCOL,
                        "审批回传失败: " + error.getMessage(), 0, false));
            }
        });
    }

    private static String stringField(JsonObject object, String name) {
        if (object == null || !object.has(name) || object.get(name).isJsonNull()) {
            return "";
        }
        JsonElement value = object.get(name);
        if (value.isJsonPrimitive()) {
            return value.getAsString();
        }
        if (value.isJsonObject()) {
            JsonObject localized = value.getAsJsonObject();
            for (String key : new String[]{"zh", "en"}) {
                if (localized.has(key) && !localized.get(key).isJsonNull()) {
                    return localized.get(key).getAsString();
                }
            }
        }
        return "";
    }

    private static String shortId(String value) {
        if (value == null) {
            return "null";
        }
        return value.length() <= 8 ? value : value.substring(0, 8);
    }

    private static void debug(String message) {
        System.out.println("DshApproval " + message);
        try {
            Log.i("DshApproval", message);
        } catch (RuntimeException ignored) {
            // Local JVM tests do not provide android.util.Log.
        }
    }

    private void sendPromptOnce() {
        if (prompted || isDone()) {
            return;
        }
        prompted = true;
        io.execute(() -> {
            if (isDone()) {
                return;
            }
            try {
                if (!client.prompt(activeSessionId, promptText)) {
                    fail(new ChatError(ChatError.Kind.PROTOCOL, "DSH 没有接受这条消息", 0, false));
                }
            } catch (IOException error) {
                fail(toChatError(error));
            }
        });
    }

    private void handleAssistantStream(JsonObject value) {
        JsonObject frame = value.has("frame") ? value.getAsJsonObject("frame") : null;
        if (frame == null || !frame.has("type")) {
            return;
        }
        if (!"chunk".equals(frame.get("type").getAsString())) {
            return;
        }
        JsonObject chunk = frame.has("chunk") ? frame.getAsJsonObject("chunk") : null;
        String delta = textFromChunk(chunk);
        if (delta.isEmpty()) {
            return;
        }
        hasDelta = true;
        Listener current = listener;
        if (current != null) {
            current.onDelta(delta);
        }
    }

    private static String textFromChunk(JsonObject chunk) {
        if (chunk == null || !chunk.has("type")) {
            return "";
        }
        String type = chunk.get("type").getAsString();
        if ("text-chunks".equals(type)) {
            StringBuilder builder = new StringBuilder();
            JsonArray texts = chunk.getAsJsonArray("texts");
            if (texts != null) {
                for (JsonElement element : texts) {
                    if (!element.isJsonNull()) {
                        builder.append(element.getAsString());
                    }
                }
            }
            return builder.toString();
        }
        if ("text".equals(type) && chunk.has("text")) {
            return chunk.get("text").getAsString();
        }
        return "";
    }

    private void handleEvent(JsonObject value) {
        JsonObject event = value.has("event") ? value.getAsJsonObject("event") : null;
        if (event == null || !event.has("type")) {
            return;
        }
        String eventType = event.get("type").getAsString();
        if ("tool/call".equals(eventType)) {
            handleToolCall(event);
            return;
        }
        if ("tool/result".equals(eventType)) {
            handleToolResult(event);
            return;
        }
        if ("assistant/message".equals(eventType)) {
            String text = messageText(event);
            if (!text.isEmpty()) {
                finalText = text;
            }
            return;
        }
        if (!"turn/end".equals(eventType)) {
            return;
        }
        String reason = reasonKind(event);
        if ("completed".equals(reason)) {
            if (!hasDelta && !finalText.isEmpty()) {
                hasDelta = true;
                Listener current = listener;
                if (current != null) {
                    current.onDelta(finalText);
                }
            }
            complete();
        } else if ("cancelled".equals(reason) || "canceled".equals(reason)) {
            cancelled.set(true);
            fail(ChatError.cancelled());
        } else {
            fail(new ChatError(ChatError.Kind.SERVER,
                    "turn 结束原因: " + (reason.isEmpty() ? "unknown" : reason), 0, false));
        }
    }

    private void handleToolCall(JsonObject event) {
        JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
        if (data == null) {
            return;
        }
        String callId = stringField(data, "callId");
        String name = stringField(data, "name");
        String arguments = data.has("arguments") && !data.get("arguments").isJsonNull()
                ? data.get("arguments").getAsString()
                : "";
        Listener current = listener;
        if (current != null) {
            current.onToolCall(callId, name, arguments);
        }
    }

    private void handleToolResult(JsonObject event) {
        JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
        if (data == null || !data.has("message")) {
            return;
        }
        JsonObject message = data.getAsJsonObject("message");
        String callId = stringField(message, "toolCallId");
        if (callId.isEmpty() && message.has("source")) {
            callId = stringField(message.getAsJsonObject("source"), "callId");
        }
        boolean error = message.has("isError")
                && !message.get("isError").isJsonNull()
                && message.get("isError").getAsBoolean();
        String text = messageText(event);
        Listener current = listener;
        if (current != null) {
            current.onToolResult(callId, text, error);
        }
    }

    private static String messageText(JsonObject event) {
        JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
        if (data == null || !data.has("message")) {
            return "";
        }
        JsonObject message = data.getAsJsonObject("message");
        JsonArray content = message.has("content") ? message.getAsJsonArray("content") : null;
        if (content == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (JsonElement element : content) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject part = element.getAsJsonObject();
            if (part.has("type") && "text".equals(part.get("type").getAsString())
                    && part.has("text") && !part.get("text").isJsonNull()) {
                builder.append(part.get("text").getAsString());
            }
        }
        return builder.toString();
    }

    private static String reasonKind(JsonObject event) {
        JsonObject data = event.has("data") ? event.getAsJsonObject("data") : null;
        if (data == null || !data.has("reason")) {
            return "";
        }
        JsonObject reason = data.getAsJsonObject("reason");
        return reason != null && reason.has("kind") ? reason.get("kind").getAsString() : "";
    }

    private static String lastUserText(List<ChatMessage> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            ChatMessage message = messages.get(i);
            if (message.getRole() == ChatMessage.Role.USER && !message.getContent().isEmpty()) {
                return message.getContent();
            }
        }
        return "";
    }

    @Override
    public void cancel() {
        if (finished.get()) {
            return;
        }
        cancelled.set(true);
        String sessionId = activeSessionId;
        closeSocket();
        io.execute(() -> {
            if (sessionId == null) {
                return;
            }
            try {
                client.cancel(sessionId);
            } catch (IOException | RuntimeException ignored) {
                // The local stop is authoritative for this spike.
            }
        });
        fail(ChatError.cancelled());
    }

    @Override
    public void close() {
        cancel();
        io.shutdownNow();
        client.close();
    }

    private void complete() {
        finish(null);
    }

    private void fail(ChatError error) {
        finish(error);
    }

    private void finish(ChatError error) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        Listener current = listener;
        closeSocket();
        reset();
        client.invalidateSession();
        if (current == null) {
            return;
        }
        if (error == null) {
            current.onCompleted();
        } else {
            current.onError(error);
        }
    }

    private void reset() {
        listener = null;
        activeSessionId = null;
        promptText = null;
        streamId = null;
        eventStreamId = null;
        eventClientId = null;
        pendingApproval = null;
        pendingDecision = null;
        approvalNotified = false;
        socket = null;
        prompted = false;
        hasDelta = false;
        finalText = "";
    }

    private void closeSocket() {
        WebSocket current = socket;
        socket = null;
        if (current != null) {
            current.close(1000, "done");
        }
    }

    private boolean isDone() {
        return finished.get() || cancelled.get();
    }

    private static ChatError toChatError(IOException error) {
        String message = error.getMessage() == null ? "DSH 连接失败" : error.getMessage();
        if (message.contains("HTTP 401") || message.contains("HTTP 403")) {
            return new ChatError(ChatError.Kind.AUTH, message, 401, false);
        }
        return new ChatError(ChatError.Kind.NETWORK, message, 0, true);
    }

    private static boolean isAuthError(Throwable error) {
        String message = error.getMessage() == null ? "" : error.getMessage();
        return message.contains("HTTP 401") || message.contains("HTTP 403");
    }
}
