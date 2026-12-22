package com.czz.dsh_app.net;

import com.czz.dsh_app.model.DshFollowSnapshot;
import com.czz.dsh_app.model.DshHistoryPage;
import com.czz.dsh_app.model.DshSessionSummary;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Minimal read-only DSH Host client used by the B-spike probe.
 *
 * <p>It deliberately owns no Android or chat state. The one-shot {@link #followOnce}
 * closes its mux socket, so it cannot be mistaken for the long-lived transport.</p>
 */
public final class DshHostClient implements Closeable {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final long FOLLOW_TIMEOUT_SECONDS = 20L;

    private final OkHttpClient http;
    private final HttpUrl baseUrl;
    private final String token;
    private final boolean preAuthenticated;
    private String cookie;
    private String interactions;

    public DshHostClient(String baseUrl, String token) {
        this(baseUrl, token, null, false);
    }

    /** 扫码模式：直接使用浏览器会话 Cookie，不再通过 /connect 换 token。 */
    public static DshHostClient withCookie(String baseUrl, String cookie) {
        return new DshHostClient(baseUrl, "", cookie, true);
    }

    private DshHostClient(String baseUrl, String token, String cookie, boolean preAuthenticated) {
        this.baseUrl = HttpUrl.get(requireTrailingSlash(baseUrl));
        this.token = token;
        this.cookie = cookie;
        this.preAuthenticated = preAuthenticated;
        this.http = new OkHttpClient.Builder()
                .followRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
    }

    /** Ensures an API Cookie exists; does not downgrade an existing {@code answer} peer. */
    public synchronized void connect() throws IOException {
        if (cookie == null) {
            if (preAuthenticated) {
                throw new IOException("DSH 登录 Cookie 已失效，请重新扫码");
            }
            exchange("none");
        }
    }

    /**
     * Exchanges the launch token for the API Cookie with an explicit interaction mode.
     * {@code answer} is required for Remote Event waterfalls such as approval/request.
     */
    public synchronized void connect(String interactions) throws IOException {
        if (preAuthenticated) {
            if (cookie == null) {
                throw new IOException("DSH 登录 Cookie 已失效，请重新扫码");
            }
            this.interactions = interactions;
            return;
        }
        if (cookie != null && interactions.equals(this.interactions)) {
            return;
        }
        if (cookie != null) {
            // A peer's interaction set is fixed at /connect time; re-exchange when it changes.
            cookie = null;
            this.interactions = null;
        }
        exchange(interactions);
    }

    private void exchange(String interactions) throws IOException {
        HttpUrl url = baseUrl.newBuilder()
                .addPathSegment("connect")
                .addQueryParameter("token", token)
                .addQueryParameter("interactions", interactions)
                .build();
        Request request = new Request.Builder().url(url).get().build();
        try (Response response = http.newCall(request).execute()) {
            String setCookie = response.header("Set-Cookie");
            if (response.code() != 302 || setCookie == null || setCookie.isEmpty()) {
                throw new IOException("DSH /connect failed: HTTP " + response.code());
            }
            cookie = setCookie.split(";", 2)[0];
            this.interactions = interactions;
        }
    }

    /** Reads the Host Session list; {@code sessionId} and title are the fields the probe needs. */
    public List<DshSessionSummary> listSessions() throws IOException {
        connect();
        JsonObject payload = new JsonObject();
        JsonObject args = new JsonObject();
        args.add("_request", new JsonObject());
        payload.add("args", args);

        JsonObject message = new JsonObject();
        message.addProperty("type", "client-request");
        message.addProperty("rpcId", UUID.randomUUID().toString());
        message.addProperty("method", "session/list");
        message.add("payload", payload);

        JsonObject root = postApi("session/list", message);
        JsonObject result = root.getAsJsonObject("result");
        if (result == null || !result.get("ok").getAsBoolean()) {
            throw new IOException("DSH session/list rejected: " + root);
        }
        JsonArray items = result.getAsJsonObject("value").getAsJsonArray("items");
        List<DshSessionSummary> sessions = new ArrayList<>();
        for (JsonElement element : items) {
            JsonObject item = element.getAsJsonObject();
            sessions.add(new DshSessionSummary(
                    item.get("sessionId").getAsString(),
                    readTitle(item),
                    item.has("cwd") && !item.get("cwd").isJsonNull() ? item.get("cwd").getAsString() : "",
                    item.has("running") && item.get("running").getAsBoolean(),
                    item.has("updatedAt") && !item.get("updatedAt").isJsonNull()
                            ? item.get("updatedAt").getAsLong() : 0L,
                    item.has("parentSessionId") && !item.get("parentSessionId").isJsonNull()
                            ? item.get("parentSessionId").getAsString() : ""));
        }
        return SessionListOrdering.forDrawer(sessions);
    }

    /** Creates a new Host Session rooted at {@code cwd}. */
    public String createSession(String cwd) throws IOException {
        JsonObject request = new JsonObject();
        request.addProperty("cwd", cwd);
        JsonObject value = okValue(callRemote("session/create", "request", request), "session/create");
        return value.get("sessionId").getAsString();
    }

    /**
     * Submits one user prompt. The caller subscribes with {@code session/follow} first so
     * the stream is already open before this returns.
     */
    public boolean prompt(String sessionId, String text) throws IOException {
        JsonObject request = new JsonObject();
        request.addProperty("requestId", UUID.randomUUID().toString());
        request.addProperty("sessionId", sessionId);
        request.addProperty("mode", "queue");
        JsonArray content = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("type", "text");
        part.addProperty("text", text);
        content.add(part);
        request.add("content", content);
        JsonObject value = okValue(callRemote("session/prompt", "request", request), "session/prompt");
        return value.has("accepted") && value.get("accepted").getAsBoolean();
    }

    /** Requests cancellation of the active turn; the stream still ends with {@code turn/end}. */
    public void cancel(String sessionId) throws IOException {
        JsonObject request = new JsonObject();
        request.addProperty("sessionId", sessionId);
        okValue(callRemote("session/cancel", "request", request), "session/cancel");
    }

    /** Switches one live Session to a permission preset (for example {@code workspace-write}). */
    public String setPermissionPreset(String sessionId, String preset) throws IOException {
        JsonObject request = new JsonObject();
        request.addProperty("sessionId", sessionId);
        request.addProperty("preset", preset);
        JsonObject value = okValue(
                callRemote("permissionPresets/set", "request", request), "permissionPresets/set");
        return value.has("currentValue") ? value.get("currentValue").getAsString() : "";
    }

    /**
     * Answers one forwarded approval waterfall. {@code value} is an approval outcome such as
     * {@code allowed-once} or {@code rejected}.
     */
    public void answerApproval(String clientId, String eventId, String value) throws IOException {
        JsonObject outcome = new JsonObject();
        outcome.addProperty("kind", "result");
        outcome.addProperty("value", value);

        JsonObject args = new JsonObject();
        args.addProperty("clientId", clientId);
        args.addProperty("eventId", eventId);
        args.add("outcome", outcome);

        JsonObject payload = new JsonObject();
        payload.add("args", args);

        JsonObject message = new JsonObject();
        message.addProperty("type", "client-request");
        message.addProperty("rpcId", UUID.randomUUID().toString());
        message.addProperty("method", "$events/result");
        message.add("payload", payload);
        JsonObject root = postApi("$events/result", message);
        JsonObject result = root.getAsJsonObject("result");
        if (result == null || !result.has("ok") || !result.get("ok").getAsBoolean()) {
            throw new IOException("DSH $events/result rejected: " + root);
        }
    }

    /** Opens the long-lived mux socket. One socket is allowed per API Peer. */
    public WebSocket openMux(WebSocketListener listener) throws IOException {
        connect();
        Request request = new Request.Builder()
                .url(muxUrl())
                .header("Cookie", cookie)
                .build();
        return http.newWebSocket(request, listener);
    }

    /** The API Peer (and its Cookie) dies with the mux socket, so a later send must reconnect. */
    public synchronized void invalidateSession() {
        if (!preAuthenticated) {
            cookie = null;
            interactions = null;
        }
    }

    /** Opens one bounded {@code session/follow}, returns its snapshot, then cancels the socket. */
    public DshFollowSnapshot followOnce(String sessionId, int maxMessages) throws IOException {
        connect();
        String streamId = "probe-" + UUID.randomUUID();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<DshFollowSnapshot> snapshot = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        Request request = new Request.Builder()
                .url(muxUrl())
                .header("Cookie", cookie)
                .build();
        WebSocket socket = http.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                JsonObject frame = followOpenFrame(streamId, sessionId, maxMessages);
                if (!webSocket.send(frame.toString())) {
                    failure.compareAndSet(null, new IOException("DSH mux send failed"));
                    done.countDown();
                }
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                try {
                    JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                    String type = root.get("type").getAsString();
                    if ("item".equals(type)) {
                        JsonObject value = root.getAsJsonObject("value");
                        if ("snapshot".equals(value.get("type").getAsString())) {
                            snapshot.set(readSnapshot(value));
                            done.countDown();
                        }
                    } else if ("error".equals(type)) {
                        JsonObject error = root.getAsJsonObject("error");
                        failure.compareAndSet(null, new IOException(
                                "DSH mux error: " + error.get("code").getAsString()
                                        + " " + error.get("message").getAsString()));
                        done.countDown();
                    } else if ("end".equals(type)) {
                        failure.compareAndSet(null, new IOException("DSH mux ended before snapshot"));
                        done.countDown();
                    }
                } catch (RuntimeException error) {
                    failure.compareAndSet(null, error);
                    done.countDown();
                }
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                failure.compareAndSet(null, error);
                done.countDown();
            }
        });

        try {
            if (!done.await(FOLLOW_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IOException("DSH session/follow timed out");
            }
            Throwable error = failure.get();
            if (error != null) {
                throw new IOException("DSH session/follow failed", error);
            }
            DshFollowSnapshot value = snapshot.get();
            if (value == null) {
                throw new IOException("DSH session/follow returned no snapshot");
            }
            return value;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("DSH session/follow interrupted", error);
        } finally {
            socket.cancel();
        }
    }

    /**
     * Reads one page of older Session history.
     *
     * <p>Items before {@code beforeSeq} are appended to the request's initial window, cut at the
     * fixed {@code throughSeq}; {@code maxMessages} counts messages, not raw events.</p>
     */
    public DshHistoryPage pageHistory(String sessionId, long throughSeq, long beforeSeq, int maxMessages)
            throws IOException {
        JsonObject request = historyPageRequest(sessionId, throughSeq, beforeSeq, maxMessages);
        JsonObject value = okValue(callRemote("session/page", "request", request), "session/page");
        return readHistoryPage(value);
    }

    /** Builds the session/page request payload (package-private for unit tests). */
    static JsonObject historyPageRequest(String sessionId, long throughSeq, long beforeSeq,
                                         int maxMessages) {
        JsonObject address = new JsonObject();
        address.addProperty("kind", "session");
        address.addProperty("sessionId", sessionId);

        JsonObject request = new JsonObject();
        request.add("address", address);
        request.addProperty("throughSeq", throughSeq);
        request.addProperty("beforeSeq", beforeSeq);
        request.addProperty("maxMessages", maxMessages);
        return request;
    }

    /** Parses the session/page result value (package-private for unit tests). */
    static DshHistoryPage readHistoryPage(JsonObject value) throws IOException {
        if (value == null) {
            throw new IOException("DSH session/page returned no value");
        }
        long cursor = value.has("cursor") && !value.get("cursor").isJsonNull()
                ? value.get("cursor").getAsLong() : 0L;
        boolean hasMore = value.has("hasMore") && !value.get("hasMore").isJsonNull()
                && value.get("hasMore").getAsBoolean();
        return new DshHistoryPage(cursor, hasMore, value);
    }

    private JsonObject callRemote(String method, String paramName, JsonObject request) throws IOException {
        connect();
        JsonObject args = new JsonObject();
        args.add(paramName, request);
        JsonObject payload = new JsonObject();
        payload.add("args", args);

        JsonObject message = new JsonObject();
        message.addProperty("type", "client-request");
        message.addProperty("rpcId", UUID.randomUUID().toString());
        message.addProperty("method", method);
        message.add("payload", payload);
        return postApi(method, message);
    }

    private static JsonObject okValue(JsonObject root, String method) throws IOException {
        JsonObject result = root.getAsJsonObject("result");
        if (result == null || !result.has("ok") || !result.get("ok").getAsBoolean()) {
            throw new IOException("DSH " + method + " rejected: " + root);
        }
        return result.getAsJsonObject("value");
    }

    private JsonObject postApi(String endpoint, JsonObject message) throws IOException {
        String currentCookie;
        synchronized (this) {
            connect();
            currentCookie = cookie;
        }
        if (currentCookie == null || currentCookie.isEmpty()) {
            throw new IOException("DSH /api/" + endpoint + " has no API Cookie");
        }
        Request request = new Request.Builder()
                .url(apiUrl(endpoint))
                .header("Cookie", currentCookie)
                .post(RequestBody.create(message.toString(), JSON))
                .build();
        try (Response response = http.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("DSH /api/" + endpoint + " failed: HTTP " + response.code());
            }
            return JsonParser.parseString(response.body().string()).getAsJsonObject();
        }
    }

    private HttpUrl apiUrl(String endpoint) {
        return baseUrl.newBuilder()
                .addPathSegments("api")
                .addPathSegments(endpoint)
                .build();
    }

    private String muxUrl() {
        String url = baseUrl.toString();
        String ws = url.startsWith("https://")
                ? "wss://" + url.substring("https://".length())
                : "ws://" + url.substring("http://".length());
        return ws + "api/remote.mux";
    }

    /** Opens the Gateway forwarded-event logical stream on an existing mux socket. */
    public static JsonObject eventStreamOpenFrame(String streamId) {
        JsonObject payload = new JsonObject();
        payload.add("args", new JsonObject());

        JsonObject frame = new JsonObject();
        frame.addProperty("type", "open");
        frame.addProperty("streamId", streamId);
        frame.addProperty("endpoint", "$events");
        frame.add("payload", payload);
        return frame;
    }

    public static JsonObject followOpenFrame(String streamId, String sessionId, int maxMessages) {
        JsonObject address = new JsonObject();
        address.addProperty("kind", "session");
        address.addProperty("sessionId", sessionId);

        JsonObject followRequest = new JsonObject();
        followRequest.add("address", address);
        followRequest.addProperty("maxMessages", maxMessages);
        followRequest.addProperty("assistantStream", true);

        JsonObject args = new JsonObject();
        args.add("request", followRequest);

        JsonObject payload = new JsonObject();
        payload.add("args", args);

        JsonObject frame = new JsonObject();
        frame.addProperty("type", "open");
        frame.addProperty("streamId", streamId);
        frame.addProperty("endpoint", "session/follow");
        frame.add("payload", payload);
        return frame;
    }

    private static DshFollowSnapshot readSnapshot(JsonObject value) {
        long cursor = value.has("cursor") ? value.get("cursor").getAsLong() : 0L;
        boolean hasMore = value.has("hasMore") && value.get("hasMore").getAsBoolean();
        String title = "";
        JsonObject projections = value.getAsJsonObject("projections");
        if (projections != null && projections.has("values")) {
            JsonObject values = projections.getAsJsonObject("values");
            if (values.has("title") && !values.get("title").isJsonNull()) {
                title = values.get("title").getAsString();
            }
        }
        List<String> recordTypes = new ArrayList<>();
        JsonArray records = value.getAsJsonArray("records");
        if (records != null) {
            for (JsonElement element : records) {
                JsonObject event = element.getAsJsonObject().getAsJsonObject("event");
                if (event != null && event.has("type")) {
                    recordTypes.add(event.get("type").getAsString());
                }
            }
        }
        return new DshFollowSnapshot(cursor, hasMore, title, recordTypes, value);
    }

    private static String readTitle(JsonObject item) {
        if (!item.has("projections") || item.get("projections").isJsonNull()) {
            return "";
        }
        JsonObject projections = item.getAsJsonObject("projections");
        if (!projections.has("values")) {
            return "";
        }
        JsonObject values = projections.getAsJsonObject("values");
        return values.has("title") && !values.get("title").isJsonNull()
                ? values.get("title").getAsString()
                : "";
    }

    private static String requireTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
    }

    @Override
    public void close() {
        final OkHttpClient clientToClose = http;
        // Socket eviction may touch the network; keep it off the caller's thread
        // (callers include ViewModel.onCleared, which runs on the main thread).
        new Thread(() -> {
            clientToClose.connectionPool().evictAll();
            clientToClose.dispatcher().executorService().shutdown();
        }, "dsh-host-close").start();
    }
}
