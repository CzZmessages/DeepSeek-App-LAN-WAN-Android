package com.czz.dsh_app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.DshHistoryPage;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * session/page 请求、解析与跨页事件合并。纯 JVM，不需要 token 或 dsh web。
 */
public final class DshHistoryPagingTest {

    @Test
    public void historyPageRequestCarriesCursorAndSession() {
        JsonObject request = DshHostClient.historyPageRequest("s-1", 120L, 41L, 20);

        JsonObject address = request.getAsJsonObject("address");
        assertEquals("session", address.get("kind").getAsString());
        assertEquals("s-1", address.get("sessionId").getAsString());
        assertEquals(120L, request.get("throughSeq").getAsLong());
        assertEquals(41L, request.get("beforeSeq").getAsLong());
        assertEquals(20, request.get("maxMessages").getAsInt());
    }

    @Test
    public void readHistoryPageReadsCursorAndHasMore() throws IOException {
        JsonObject value = new JsonObject();
        value.addProperty("cursor", 80L);
        value.addProperty("hasMore", true);

        DshHistoryPage page = DshHostClient.readHistoryPage(value);

        assertEquals(80L, page.getCursor());
        assertTrue(page.hasMore());
        assertSame(value, page.getRaw());
    }

    @Test
    public void readHistoryPageDefaultsMissingFields() throws IOException {
        DshHistoryPage page = DshHostClient.readHistoryPage(new JsonObject());

        assertEquals(0L, page.getCursor());
        assertFalse(page.hasMore());
    }

    @Test(expected = IOException.class)
    public void readHistoryPageRejectsMissingValue() throws IOException {
        DshHostClient.readHistoryPage(null);
    }

    @Test
    public void extractEventRecordsDropsNonEventAndTypeless() {
        JsonObject raw = new JsonObject();
        JsonArray records = new JsonArray();
        records.add(userEvent(1L, "hi"));
        records.add(record(new JsonObject()));
        JsonObject notice = new JsonObject();
        notice.addProperty("type", "notice");
        records.add(notice);
        raw.add("records", records);

        List<JsonObject> events = DshHostTransport.extractEventRecords(raw);

        assertEquals(1, events.size());
    }

    @Test
    public void mergeRecordsPutsOlderFirstAndDedupesBySeq() {
        JsonObject oldUser = userEvent(1L, "old");
        JsonObject oldReply = assistantEvent(2L, "old-reply");
        JsonObject duplicate = assistantEvent(2L, "old-reply");
        JsonObject newUser = userEvent(3L, "new");

        List<JsonObject> merged = DshHostTransport.mergeRecords(
                Arrays.asList(oldUser, oldReply),
                Arrays.asList(duplicate, newUser));

        assertEquals(3, merged.size());
        assertEquals(1L, DshHostTransport.oldestSeq(merged));
        assertEquals(3L, DshHostTransport.oldestSeq(Collections.singletonList(newUser)));
        assertEquals(-1L, DshHostTransport.oldestSeq(Collections.emptyList()));
    }

    @Test
    public void mergedPagesPairToolCallWithResultAcrossBoundary() {
        JsonObject older = toolCallEvent(5L, "call-1");
        JsonObject newer = toolResultEvent(6L, "call-1");

        List<JsonObject> merged = DshHostTransport.mergeRecords(
                Collections.singletonList(older),
                Collections.singletonList(newer));
        List<ChatMessage> messages = DshHostTransport.historyFromRecords(merged);

        assertEquals(1, messages.size());
        assertTrue(messages.get(0).getContent(),
                messages.get(0).getContent().contains("pwsh · 成功"));
    }

    @Test
    public void historyFromSnapshotStillWorksWithSeqEvents() {
        JsonObject raw = new JsonObject();
        JsonArray records = new JsonArray();
        records.add(userEvent(1L, "看一下时间"));
        records.add(toolCallEvent(2L, "c1"));
        records.add(toolResultEvent(3L, "c1"));
        raw.add("records", records);

        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(raw);

        assertEquals(2, messages.size());
        assertEquals(ChatMessage.Role.USER, messages.get(0).getRole());
        assertEquals(ChatMessage.Role.TOOL, messages.get(1).getRole());
    }

    private static JsonObject event(String type) {
        JsonObject event = new JsonObject();
        event.addProperty("type", type);
        return event;
    }

    private static JsonObject eventWithSeq(String type, long seq) {
        JsonObject event = event(type);
        event.addProperty("seq", seq);
        return event;
    }

    private static JsonObject record(JsonObject event) {
        JsonObject record = new JsonObject();
        record.addProperty("type", "event");
        record.add("event", event);
        return record;
    }

    private static JsonObject userEvent(long seq, String text) {
        JsonObject data = new JsonObject();
        data.addProperty("content", text);
        JsonObject event = eventWithSeq("user/message", seq);
        event.add("data", data);
        return record(event);
    }

    private static JsonObject assistantEvent(long seq, String text) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "assistant");
        JsonArray content = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("type", "text");
        part.addProperty("text", text);
        content.add(part);
        message.add("content", content);
        JsonObject data = new JsonObject();
        data.add("message", message);
        JsonObject event = eventWithSeq("assistant/message", seq);
        event.add("data", data);
        return record(event);
    }

    private static JsonObject toolCallEvent(long seq, String callId) {
        JsonObject data = new JsonObject();
        data.addProperty("turn", 1);
        data.addProperty("step", 1);
        data.addProperty("callId", callId);
        data.addProperty("name", "pwsh");
        data.addProperty("arguments", "{\"command\":\"Get-Date\"}");
        JsonObject event = eventWithSeq("tool/call", seq);
        event.add("data", data);
        return record(event);
    }

    private static JsonObject toolResultEvent(long seq, String callId) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "tool");
        message.addProperty("toolCallId", callId);
        message.addProperty("isError", false);
        JsonArray content = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("type", "text");
        part.addProperty("text", "ok");
        content.add(part);
        message.add("content", content);
        JsonObject data = new JsonObject();
        data.add("message", message);
        JsonObject event = eventWithSeq("tool/result", seq);
        event.add("data", data);
        return record(event);
    }
}
