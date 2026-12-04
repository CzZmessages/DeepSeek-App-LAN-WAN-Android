package com.czz.dsh_app.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.czz.dsh_app.model.ChatMessage;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import org.junit.Test;

import java.util.List;

/**
 * 历史 snapshot 的工具事件回填。纯 JVM，不需要 token 或 dsh web。
 */
public final class DshHostTransportHistoryTest {

    @Test
    public void toolCallAndResultMergeIntoOneMessage() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                user("看一下时间"),
                toolCall("c1", "pwsh", "{\"command\":\"Get-Date\"}"),
                toolResult("c1", "2026年12月1日 15:21:34", false, false),
                assistant("现在是 15:21")));

        assertEquals(3, messages.size());
        assertEquals(ChatMessage.Role.USER, messages.get(0).getRole());
        assertEquals(ChatMessage.Role.TOOL, messages.get(1).getRole());
        assertEquals(ChatMessage.Role.ASSISTANT, messages.get(2).getRole());

        String tool = messages.get(1).getContent();
        assertTrue(tool, tool.contains("pwsh · 成功"));
        assertTrue(tool, tool.contains("参数：Get-Date"));
        assertTrue(tool, tool.contains("结果：2026年12月1日 15:21:34"));
        assertFalse("result 应原地替换 call，不应残留运行中", tool.contains("运行中"));
        assertEquals("现在是 15:21", messages.get(2).getContent());
    }

    @Test
    public void toolCallWithoutResultStaysRunning() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                user("看一下时间"),
                toolCall("c1", "pwsh", "{\"command\":\"Get-Date\"}")));

        assertEquals(2, messages.size());
        String tool = messages.get(1).getContent();
        assertTrue(tool, tool.contains("pwsh · 运行中"));
        assertTrue(tool, tool.contains("参数：Get-Date"));
    }

    @Test
    public void orphanToolResultStillShowsWithSourceCallId() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                user("看一下时间"),
                toolResult("c9", "ok", false, true)));

        assertEquals(2, messages.size());
        String tool = messages.get(1).getContent();
        assertTrue(tool, tool.contains("tool · 成功"));
        assertTrue(tool, tool.contains("参数：—"));
        assertTrue(tool, tool.contains("结果：ok"));
    }

    @Test
    public void failedToolResultWithoutOutputShowsFailure() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                toolCall("c2", "pwsh", "{\"command\":\"boom\"}"),
                toolResult("c2", "", true, false)));

        assertEquals(1, messages.size());
        String tool = messages.get(0).getContent();
        assertTrue(tool, tool.contains("pwsh · 失败"));
        assertTrue(tool, tool.contains("工具执行失败"));
    }

    @Test
    public void multipleToolCallsKeepTheirOwnResults() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                toolCall("a", "first", "{\"command\":\"a\"}"),
                toolCall("b", "second", "{\"command\":\"b\"}"),
                toolResult("a", "A-done", false, false),
                toolResult("b", "B-done", false, false)));

        assertEquals(2, messages.size());
        assertTrue(messages.get(0).getContent(), messages.get(0).getContent().contains("first · 成功"));
        assertTrue(messages.get(0).getContent(), messages.get(0).getContent().contains("结果：A-done"));
        assertTrue(messages.get(1).getContent(), messages.get(1).getContent().contains("second · 成功"));
        assertTrue(messages.get(1).getContent(), messages.get(1).getContent().contains("结果：B-done"));
    }

    @Test
    public void emptyAssistantTextIsSkipped() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                user("hi"),
                assistant("")));

        assertEquals(1, messages.size());
        assertEquals(ChatMessage.Role.USER, messages.get(0).getRole());
    }

    @Test
    public void injectedTimeContextMessageIsSkipped() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                userWithSource("Time sampled while preparing turn 8, step 1: 2026-12-01T15:20:26+08:00", "time-context"),
                user("看一下时间"),
                assistant("现在 15:21")));

        assertEquals(2, messages.size());
        assertEquals(ChatMessage.Role.USER, messages.get(0).getRole());
        assertEquals("看一下时间", messages.get(0).getContent());
    }

    @Test
    public void injectedRuntimeContextMessageIsSkipped() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                userWithSource("<system-reminder>Current session...</system-reminder>", "runtime-context"),
                user("继续"),
                assistant("好")));

        assertEquals(2, messages.size());
        assertEquals("继续", messages.get(0).getContent());
    }

    @Test
    public void injectedPluginMessageIsSkipped() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                userWithSource("<hindsight_pages>...</hindsight_pages>", "plugin:hindsight"),
                user("继续"),
                assistant("好")));

        assertEquals(2, messages.size());
        assertEquals("继续", messages.get(0).getContent());
    }

    @Test
    public void realUserMessageWithUserSourceIsKept() {
        List<ChatMessage> messages = DshHostTransport.historyFromSnapshot(snapshot(
                userWithSource("这是一个测试指令", "user"),
                assistant("收到")));

        assertEquals(2, messages.size());
        assertEquals("这是一个测试指令", messages.get(0).getContent());
    }

    private static JsonObject snapshot(JsonObject... records) {
        JsonObject raw = new JsonObject();
        JsonArray array = new JsonArray();
        for (JsonObject record : records) {
            array.add(record);
        }
        raw.add("records", array);
        return raw;
    }

    private static JsonObject event(String type, JsonObject data) {
        JsonObject event = new JsonObject();
        event.addProperty("type", type);
        if (data != null) {
            event.add("data", data);
        }
        return event;
    }

    private static JsonObject record(JsonObject event) {
        JsonObject record = new JsonObject();
        record.addProperty("type", "event");
        record.add("event", event);
        return record;
    }

    private static JsonObject user(String text) {
        JsonObject data = new JsonObject();
        data.addProperty("content", text);
        return record(event("user/message", data));
    }

    private static JsonObject userWithSource(String text, String kind) {
        JsonObject part = new JsonObject();
        part.addProperty("type", "text");
        part.addProperty("text", text);
        JsonArray content = new JsonArray();
        content.add(part);
        JsonObject source = new JsonObject();
        source.addProperty("kind", kind);
        JsonObject data = new JsonObject();
        data.add("content", content);
        data.add("source", source);
        return record(event("user/message", data));
    }

    private static JsonObject assistant(String text) {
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
        return record(event("assistant/message", data));
    }

    private static JsonObject toolCall(String callId, String name, String arguments) {
        JsonObject data = new JsonObject();
        data.addProperty("turn", 1);
        data.addProperty("step", 1);
        data.addProperty("callId", callId);
        data.addProperty("name", name);
        data.addProperty("arguments", arguments);
        return record(event("tool/call", data));
    }

    private static JsonObject toolResult(String callId, String text, boolean error, boolean viaSource) {
        JsonObject message = new JsonObject();
        message.addProperty("role", "tool");
        if (viaSource) {
            JsonObject source = new JsonObject();
            source.addProperty("callId", callId);
            message.add("source", source);
        } else {
            message.addProperty("toolCallId", callId);
        }
        message.addProperty("isError", error);
        JsonArray content = new JsonArray();
        JsonObject part = new JsonObject();
        part.addProperty("type", "text");
        part.addProperty("text", text);
        content.add(part);
        message.add("content", content);
        JsonObject data = new JsonObject();
        data.add("message", message);
        return record(event("tool/result", data));
    }
}
