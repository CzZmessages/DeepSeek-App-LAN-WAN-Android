package com.czz.dsh_app.net;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Assume;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * Approval-transport probe. It only proves that an {@code interactions=answer} peer can open the
 * Gateway forwarded-event stream; it deliberately does not create approval UI or answer anything.
 */
public final class DshApprovalProbeTest {

    @Test
    public void opensForwardedEventStreamWithAnswerInteraction() throws Exception {
        String token = System.getenv("DSH_TOKEN");
        Assume.assumeTrue("DSH_TOKEN not set", token != null && !token.isEmpty());

        DshHostClient client = new DshHostClient("http://127.0.0.1:3080/", token);
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<String> readyInfo = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();

        try {
            client.connect("answer");
            WebSocket socket = client.openMux(new WebSocketListener() {
                @Override
                public void onOpen(WebSocket webSocket, Response response) {
                    String streamId = "probe-events-" + System.nanoTime();
                    if (!webSocket.send(DshHostClient.eventStreamOpenFrame(streamId).toString())) {
                        failure.compareAndSet(null, new IllegalStateException("mux send failed"));
                        ready.countDown();
                    }
                }

                @Override
                public void onMessage(WebSocket webSocket, String text) {
                    try {
                        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                        if (!"item".equals(root.get("type").getAsString())) {
                            return;
                        }
                        JsonObject value = root.getAsJsonObject("value");
                        if (value != null && "ready".equals(value.get("type").getAsString())) {
                            String clientId = value.get("clientId").getAsString();
                            String home = value.getAsJsonObject("host").get("home").getAsString();
                            readyInfo.set("clientId=" + clientId.length() + " chars home=" + home);
                            ready.countDown();
                        }
                    } catch (RuntimeException error) {
                        failure.compareAndSet(null, error);
                        ready.countDown();
                    }
                }

                @Override
                public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                    failure.compareAndSet(null, error);
                    ready.countDown();
                }
            });

            try {
                assertTrue("forwarded event stream did not become ready",
                        ready.await(20, TimeUnit.SECONDS));
                assertNull("forwarded event stream failed: "
                        + (failure.get() == null ? "" : failure.get().getMessage()), failure.get());
                System.out.println("event-ready " + readyInfo.get());
            } finally {
                socket.cancel();
            }
        } finally {
            client.close();
        }
    }
}
