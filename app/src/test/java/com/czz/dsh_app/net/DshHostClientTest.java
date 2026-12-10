package com.czz.dsh_app.net;

import com.czz.dsh_app.model.DshFollowSnapshot;
import com.czz.dsh_app.model.DshSessionSummary;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Assume;
import org.junit.Test;

import java.util.List;

/**
 * Integration probe for the DSH Host protocol. It is skipped unless DSH_TOKEN is
 * present, so ordinary builds stay offline and no credential is stored here.
 */
public class DshHostClientTest {
    @Test
    public void listsSessionsAndReadsBoundedSnapshot() throws Exception {
        String token = System.getenv("DSH_TOKEN");
        Assume.assumeTrue("DSH_TOKEN not set", token != null && !token.isEmpty());

        DshHostClient client = new DshHostClient("http://127.0.0.1:3080", token);
        try {
            List<DshSessionSummary> sessions = client.listSessions();
            assertFalse("Host should expose at least one session", sessions.isEmpty());

            DshSessionSummary target = null;
            for (DshSessionSummary session : sessions) {
                if (!session.isRunning()) {
                    target = session;
                    break;
                }
            }
            Assume.assumeTrue("no idle session to follow", target != null);
            System.out.println("sessions=" + sessions.size()
                    + " target=" + target.getTitle() + " (" + target.getSessionId() + ")");

            DshFollowSnapshot snapshot = client.followOnce(target.getSessionId(), 1);
            assertNotNull(snapshot);
            assertTrue("cursor should advance past the opening", snapshot.getCursor() > 0);
            assertFalse("snapshot should carry history records", snapshot.getRecordTypes().isEmpty());
            System.out.println("snapshot cursor=" + snapshot.getCursor()
                    + " hasMore=" + snapshot.hasMore()
                    + " recordTypes=" + snapshot.getRecordTypes());
        } finally {
            client.close();
        }
    }
}
