package com.czz.dsh_app.viewmodel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

import com.czz.dsh_app.model.ChatMessage;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 历史分页合并：只替换历史前缀，保留当前 live tail（纯逻辑）。
 */
public final class ChatViewModelHistoryTest {

    @Test
    public void mergeOlderHistoryKeepsLiveTail() {
        List<ChatMessage> current = Arrays.asList(
                msg(ChatMessage.Role.USER, "u1"),
                msg(ChatMessage.Role.ASSISTANT, "a1"),
                msg(ChatMessage.Role.USER, "u2"),
                msg(ChatMessage.Role.ASSISTANT, "a2"));
        List<ChatMessage> mergedHistory = Arrays.asList(
                msg(ChatMessage.Role.USER, "u0"),
                msg(ChatMessage.Role.ASSISTANT, "a0"),
                msg(ChatMessage.Role.USER, "u1"),
                msg(ChatMessage.Role.ASSISTANT, "a1"));

        List<ChatMessage> merged = ChatViewModel.mergeOlderHistory(current, 2, mergedHistory);

        assertEquals(6, merged.size());
        assertEquals("u0", merged.get(0).getContent());
        assertEquals("a1", merged.get(3).getContent());
        assertEquals("u2", merged.get(4).getContent());
        assertEquals("a2", merged.get(5).getContent());
    }

    @Test
    public void mergeOlderHistoryClampsPrefixWhenCurrentIsShorter() {
        List<ChatMessage> current = Collections.singletonList(
                msg(ChatMessage.Role.USER, "live"));

        List<ChatMessage> merged = ChatViewModel.mergeOlderHistory(
                current, 5, Collections.singletonList(
                        msg(ChatMessage.Role.ASSISTANT, "old")));

        assertEquals(1, merged.size());
        assertEquals("old", merged.get(0).getContent());
    }

    @Test
    public void mergeOlderHistoryHandlesNoPreviousHistory() {
        List<ChatMessage> current = Arrays.asList(
                msg(ChatMessage.Role.USER, "live"),
                msg(ChatMessage.Role.ASSISTANT, "answer"));

        List<ChatMessage> merged = ChatViewModel.mergeOlderHistory(
                current, 0, Collections.emptyList());

        assertEquals(2, merged.size());
        assertEquals("live", merged.get(0).getContent());
        assertEquals("answer", merged.get(1).getContent());
    }

    @Test
    public void mergeOlderHistoryNullHistoryReturnsCurrentCopy() {
        List<ChatMessage> current = Collections.singletonList(
                msg(ChatMessage.Role.USER, "live"));

        List<ChatMessage> merged = ChatViewModel.mergeOlderHistory(current, 1, null);

        assertEquals(1, merged.size());
        assertEquals("live", merged.get(0).getContent());
        assertNotSame(current, merged);
    }

    private static ChatMessage msg(ChatMessage.Role role, String content) {
        return new ChatMessage(role, content, false);
    }
}
