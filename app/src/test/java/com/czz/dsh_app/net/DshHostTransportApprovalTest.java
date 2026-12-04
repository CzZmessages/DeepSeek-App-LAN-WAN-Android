package com.czz.dsh_app.net;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;
import com.czz.dsh_app.chat.ChatTransport;

import org.junit.Assume;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * End-to-end approval transport probe. The test plays the role of the approval card:
 * it receives {@link ChatTransport.Listener#onApproval(ApprovalRequest)} and answers through
 * {@link ChatTransport#answerApproval(String, ApprovalDecision)}. It creates a real Host session
 * and runs pwsh, so it is not a CI test.
 */
public final class DshHostTransportApprovalTest {

    @Test
    public void allowsThroughApprovalCallback() throws Exception {
        String token = System.getenv("DSH_TOKEN");
        Assume.assumeTrue("DSH_TOKEN not set", token != null && !token.isEmpty());

        DshHostClient client = new DshHostClient("http://127.0.0.1:3080/", token);
        DshHostTransport transport = null;
        try {
            String sessionId = client.createSession(System.getProperty("user.dir"));
            client.setPermissionPreset(sessionId, "workspace-write");
            client.invalidateSession();

            transport = new DshHostTransport(client, sessionId);
            AtomicReference<DshHostTransport> transportRef = new AtomicReference<>(transport);
            AtomicBoolean sawApproval = new AtomicBoolean();
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<ChatError> failure = new AtomicReference<>();
            StringBuilder deltas = new StringBuilder();

            ChatMessage user = new ChatMessage(
                    ChatMessage.Role.USER,
                    "Use the pwsh tool with sandbox_permissions=danger-full-access and "
                            + "justification='approval probe' to run: Get-Content C:\\Windows\\win.ini. "
                            + "Then reply with exactly: approval-ok",
                    false);
            transport.send(new ChatRequest(sessionId, Collections.singletonList(user)),
                    new ChatTransport.Listener() {
                        @Override
                        public void onStarted(String startedSessionId) {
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
                        public void onError(ChatError error) {
                            failure.compareAndSet(null, error);
                            done.countDown();
                        }

                        @Override
                        public void onApproval(ApprovalRequest request) {
                            sawApproval.set(true);
                            transportRef.get().answerApproval(
                                    request.getEventId(), ApprovalDecision.ALLOW_ONCE);
                        }
                    });

            assertTrue("approval transport did not finish", done.await(120, TimeUnit.SECONDS));
            assertNull("approval transport failed: "
                    + (failure.get() == null ? "" : failure.get().getMessage()), failure.get());
            assertTrue("approval callback never fired", sawApproval.get());
            assertTrue("assistant did not complete the approval probe: " + deltas,
                    deltas.toString().contains("approval-ok"));
            System.out.println("approval transport completed session=" + sessionId);
        } finally {
            if (transport != null) {
                transport.close();
            } else {
                client.close();
            }
        }
    }

    @Test
    public void rejectsThroughApprovalCallback() throws Exception {
        String token = System.getenv("DSH_TOKEN");
        Assume.assumeTrue("DSH_TOKEN not set", token != null && !token.isEmpty());

        Path marker = Paths.get(System.getProperty("java.io.tmpdir"), "dsh-approval-rejected.txt");
        Files.deleteIfExists(marker);

        DshHostClient client = new DshHostClient("http://127.0.0.1:3080/", token);
        DshHostTransport transport = null;
        try {
            String sessionId = client.createSession(System.getProperty("user.dir"));
            client.setPermissionPreset(sessionId, "workspace-write");
            client.invalidateSession();

            transport = new DshHostTransport(client, sessionId);
            AtomicReference<DshHostTransport> transportRef = new AtomicReference<>(transport);
            AtomicBoolean sawApproval = new AtomicBoolean();
            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<ChatError> failure = new AtomicReference<>();

            ChatMessage user = new ChatMessage(
                    ChatMessage.Role.USER,
                    "Use the pwsh tool with sandbox_permissions=danger-full-access and "
                            + "justification='approval reject probe' to run: Set-Content -Path '"
                            + marker + "' -Value rejected. "
                            + "Then reply with exactly: rejected-ok",
                    false);
            transport.send(new ChatRequest(sessionId, Collections.singletonList(user)),
                    new ChatTransport.Listener() {
                        @Override
                        public void onStarted(String startedSessionId) {
                        }

                        @Override
                        public void onDelta(String delta) {
                        }

                        @Override
                        public void onCompleted() {
                            done.countDown();
                        }

                        @Override
                        public void onError(ChatError error) {
                            failure.compareAndSet(null, error);
                            done.countDown();
                        }

                        @Override
                        public void onApproval(ApprovalRequest request) {
                            sawApproval.set(true);
                            transportRef.get().answerApproval(
                                    request.getEventId(), ApprovalDecision.REJECT);
                        }
                    });

            assertTrue("reject transport did not finish", done.await(120, TimeUnit.SECONDS));
            if (failure.get() != null) {
                System.out.println("reject transport ended with: " + failure.get().getMessage());
            }
            assertTrue("approval callback never fired", sawApproval.get());
            assertFalse("tool executed despite rejected approval", Files.exists(marker));
            System.out.println("reject transport completed session=" + sessionId);
        } finally {
            Files.deleteIfExists(marker);
            if (transport != null) {
                transport.close();
            } else {
                client.close();
            }
        }
    }
}
