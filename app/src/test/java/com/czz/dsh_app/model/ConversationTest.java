package com.czz.dsh_app.model;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class ConversationTest {

    private static ChatMessage user(String content) {
        return new ChatMessage(ChatMessage.Role.USER, content, false);
    }

    private static ChatMessage assistant(String content) {
        return new ChatMessage(ChatMessage.Role.ASSISTANT, content, false);
    }

    @Test
    public void derivesTitleFromFirstUserMessageCollapsingWhitespace() {
        assertEquals("你好 世界", Conversation.deriveTitle(
                Arrays.asList(assistant("开场白"), user("  你好\n\n世界  "))));
    }

    @Test
    public void skipsBlankUserMessages() {
        assertEquals("第二句", Conversation.deriveTitle(
                Arrays.asList(user("   "), user("第二句"))));
    }

    @Test
    public void truncatesLongTitleTo24CharsAndEllipsis() {
        String content = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十";
        assertEquals(content.substring(0, 24) + "…",
                Conversation.deriveTitle(Collections.singletonList(user(content))));
    }

    @Test
    public void returnsEmptyWhenNoUserMessage() {
        assertEquals("", Conversation.deriveTitle(
                Collections.singletonList(assistant("只有回复"))));
        assertEquals("", Conversation.deriveTitle(Collections.emptyList()));
        assertEquals("", Conversation.deriveTitle(null));
    }
}
