package com.czz.dsh_app.net;

import com.czz.dsh_app.model.DshSessionSummary;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class SessionListOrderingTest {

    private static DshSessionSummary session(String id, long updatedAt, String parentId) {
        return new DshSessionSummary(id, id, "/work", false, updatedAt, parentId);
    }

    @Test
    public void hidesSubagentSessions() {
        List<DshSessionSummary> ordered = SessionListOrdering.forDrawer(Arrays.asList(
                session("parent", 1000L, ""),
                session("child", 2000L, "parent")));

        assertEquals(1, ordered.size());
        assertEquals("parent", ordered.get(0).getSessionId());
    }

    @Test
    public void ordersByUpdatedAtDescending() {
        List<DshSessionSummary> ordered = SessionListOrdering.forDrawer(Arrays.asList(
                session("old", 100L, ""),
                session("new", 300L, ""),
                session("mid", 200L, "")));

        assertEquals(Arrays.asList("new", "mid", "old"),
                Arrays.asList(ordered.get(0).getSessionId(),
                        ordered.get(1).getSessionId(),
                        ordered.get(2).getSessionId()));
    }

    @Test
    public void unknownTimestampsKeepHostOrder() {
        List<DshSessionSummary> ordered = SessionListOrdering.forDrawer(Arrays.asList(
                session("first", 0L, ""),
                session("second", 0L, "")));

        assertEquals("first", ordered.get(0).getSessionId());
        assertEquals("second", ordered.get(1).getSessionId());
    }
}
