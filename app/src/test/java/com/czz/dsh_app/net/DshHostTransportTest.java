package com.czz.dsh_app.net;

import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;
import com.czz.dsh_app.chat.ChatTransport;

import org.junit.Assume;
import org.junit.Test;

import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Live B-spike integration test. Skipped unless DSH_TOKEN points at a running dsh web.
 */
public final class DshHostTransportTest {

    @Test
    public void promptStreamsTextChunksAndCompletes() throws Exception {
        String token = System.getenv("DSH_TOKEN");
        Assume.assumeTrue("DSH_TOKEN not set", token != null && !token.isEmpty());

        DshHostClient client = new DshHostClient("http://127.0.0.1:3080/", token);
        String sessionId = client.createSession(System.getProperty("user.dir"));
        DshHostTransport transport = new DshHostTransport(client, sessionId);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<ChatError> error = new AtomicReference<>();
        StringBuilder deltas = new StringBuilder();

        ChatRequest request = new ChatRequest(sessionId, Collections.singletonList(
                new ChatMessage(ChatMessage.Role.USER,
                        "Reply with exactly: transport-ok", false)));

        transport.send(request, new ChatTransport.Listener() {
            @Override
            public void onStarted(String startedSessionId) {
                System.out.println("transport started session=" + startedSessionId);
            }

            @Override
            public void onDelta(String delta) {
                deltas.append(delta);
            }

            @Override
            public void onCompleted() {
                done.countDown();
            }

            @Override
            public void onError(ChatError chatError) {
                error.set(chatError);
                done.countDown();
            }
        });

        assertTrue("transport timed out, deltas=" + deltas,
                done.await(90, TimeUnit.SECONDS));
        transport.close();

        assertNull("transport error: " + (error.get() == null ? "" : error.get().getMessage()),
                error.get());
        System.out.println("session=" + sessionId + " deltas=" + deltas);
        assertTrue("expected transport-ok in deltas: " + deltas,
                deltas.toString().contains("transport-ok"));
    }
}
