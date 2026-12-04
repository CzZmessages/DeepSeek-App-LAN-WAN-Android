package com.czz.dsh_app.net;

import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;
import com.czz.dsh_app.chat.ChatTransport;
import com.czz.dsh_app.config.ApiKeyStore;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.sse.EventSource;
import okhttp3.sse.EventSourceListener;
import okhttp3.sse.EventSources;

/**
 * A 验证线：手机直连 DeepSeek /chat/completions，用 SSE 流式返回。
 * 只负责协议与错误分类，不持有 UI 状态。
 */
public final class DeepSeekDirectTransport implements ChatTransport {

    private static final String API_URL = "https://api.deepseek.com/chat/completions";
    private static final String MODEL = "deepseek-chat";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final ApiKeyStore apiKeyStore;
    private final OkHttpClient client;
    private final EventSource.Factory eventSourceFactory;
    private final Object lock = new Object();

    private EventSource activeSource;
    private AtomicBoolean activeCancelled;

    public DeepSeekDirectTransport(ApiKeyStore apiKeyStore) {
        this.apiKeyStore = apiKeyStore;
        this.client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.MINUTES)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build();
        this.eventSourceFactory = EventSources.createFactory(client);
    }

    @Override
    public void send(ChatRequest request, Listener listener) {
        cancel();

        String apiKey = apiKeyStore.getApiKey();
        if (apiKey == null || apiKey.trim().isEmpty()) {
            listener.onError(new ChatError(
                    ChatError.Kind.AUTH, "未设置 API Key", 0, false));
            return;
        }

        Request httpRequest;
        try {
            httpRequest = buildHttpRequest(request, apiKey.trim());
        } catch (RuntimeException e) {
            listener.onError(new ChatError(
                    ChatError.Kind.PROTOCOL, "请求体构造失败", 0, false));
            return;
        }

        AtomicBoolean finished = new AtomicBoolean(false);
        AtomicBoolean requestCancelled = new AtomicBoolean(false);

        EventSource source = eventSourceFactory.newEventSource(httpRequest,
                new EventSourceListener() {
                    @Override
                    public void onOpen(EventSource eventSource, Response response) {
                        if (!requestCancelled.get()) {
                            listener.onStarted(null);
                        }
                    }

                    @Override
                    public void onEvent(EventSource eventSource,
                                        String id,
                                        String type,
                                        String data) {
                        if (finished.get() || requestCancelled.get()) {
                            return;
                        }
                        if ("[DONE]".equals(data)) {
                            if (finished.compareAndSet(false, true)) {
                                listener.onCompleted();
                            }
                            return;
                        }
                        String delta;
                        try {
                            delta = extractDelta(data);
                        } catch (RuntimeException e) {
                            if (finished.compareAndSet(false, true)) {
                                listener.onError(new ChatError(
                                        ChatError.Kind.PROTOCOL,
                                        "SSE 数据格式错误",
                                        0,
                                        false));
                            }
                            return;
                        }
                        if (delta != null && !delta.isEmpty()) {
                            listener.onDelta(delta);
                        }
                    }

                    @Override
                    public void onClosed(EventSource eventSource) {
                        if (!requestCancelled.get() && finished.compareAndSet(false, true)) {
                            listener.onCompleted();
                        }
                    }

                    @Override
                    public void onFailure(EventSource eventSource,
                                          Throwable t,
                                          Response response) {
                        if (finished.get()) {
                            return;
                        }
                        if (requestCancelled.get()) {
                            if (finished.compareAndSet(false, true)) {
                                listener.onError(ChatError.cancelled());
                            }
                            return;
                        }
                        if (finished.compareAndSet(false, true)) {
                            listener.onError(mapFailure(t, response));
                        }
                    }
                });

        synchronized (lock) {
            activeSource = source;
            activeCancelled = requestCancelled;
        }
    }

    @Override
    public void cancel() {
        EventSource source;
        AtomicBoolean cancelled;
        synchronized (lock) {
            source = activeSource;
            cancelled = activeCancelled;
            activeSource = null;
            activeCancelled = null;
        }
        if (cancelled != null) {
            cancelled.set(true);
        }
        if (source != null) {
            source.cancel();
        }
    }

    @Override
    public void close() {
        cancel();
        final OkHttpClient clientToClose = client;
        // evictAll() closes pooled sockets and may write TLS close frames, so it must
        // never run on the main thread (StrictMode NetworkOnMainThreadException).
        new Thread(() -> {
            clientToClose.dispatcher().executorService().shutdown();
            clientToClose.connectionPool().evictAll();
        }, "deepseek-close").start();
    }

    private Request buildHttpRequest(ChatRequest request, String apiKey) {
        JsonObject body = new JsonObject();
        body.addProperty("model", MODEL);
        body.addProperty("stream", true);

        JsonArray messages = new JsonArray();
        for (ChatMessage message : request.getMessages()) {
            JsonObject item = new JsonObject();
            item.addProperty("role",
                    message.getRole() == ChatMessage.Role.USER ? "user" : "assistant");
            item.addProperty("content", message.getContent());
            messages.add(item);
        }
        body.add("messages", messages);

        return new Request.Builder()
                .url(API_URL)
                .header("Authorization", "Bearer " + apiKey)
                .header("Accept", "text/event-stream")
                .post(RequestBody.create(body.toString(), JSON))
                .build();
    }

    private String extractDelta(String data) {
        JsonObject root = JsonParser.parseString(data).getAsJsonObject();
        JsonArray choices = root.getAsJsonArray("choices");
        if (choices == null || choices.size() == 0) {
            return null;
        }
        JsonObject choice = choices.get(0).getAsJsonObject();
        JsonObject delta = choice.getAsJsonObject("delta");
        if (delta == null) {
            return null;
        }
        JsonElement content = delta.get("content");
        return content == null || content.isJsonNull() ? null : content.getAsString();
    }

    private ChatError mapFailure(Throwable t, Response response) {
        if (response != null) {
            int code = response.code();
            if (code == 401 || code == 403) {
                return new ChatError(ChatError.Kind.AUTH,
                        "API Key 无效或无权限", code, false);
            }
            if (code == 429) {
                return new ChatError(ChatError.Kind.RATE_LIMIT,
                        "请求过于频繁，稍后再试", code, true);
            }
            if (code >= 500) {
                return new ChatError(ChatError.Kind.SERVER,
                        "DeepSeek 服务端错误", code, true);
            }
            if (code >= 400) {
                return new ChatError(ChatError.Kind.PROTOCOL,
                        "请求被拒绝（HTTP " + code + "）", code, false);
            }
        }
        if (t instanceof SocketTimeoutException) {
            return new ChatError(ChatError.Kind.NETWORK,
                    "连接超时", 0, true);
        }
        String detail = t == null || t.getMessage() == null ? "网络异常" : t.getMessage();
        return new ChatError(ChatError.Kind.NETWORK, detail, 0, true);
    }
}
