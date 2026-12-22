package com.czz.dsh_app.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

/**
 * ChatUiState 的历史分页字段：默认值、更新与状态转换时保留。
 */
public final class ChatUiStateOlderTest {

    @Test
    public void legacyConstructorsDefaultOlderFlags() {
        ChatUiState state = new ChatUiState(ChatUiState.Status.COMPLETED,
                Collections.emptyList(), null, null, null);

        assertFalse(state.hasOlder());
        assertFalse(state.isLoadingOlder());
        assertNull(state.getOlderError());
    }

    @Test
    public void withOlderUpdatesOnlyPagingFields() {
        ChatMessage message = new ChatMessage(ChatMessage.Role.USER, "hi", false);
        ChatUiState state = new ChatUiState(ChatUiState.Status.COMPLETED,
                Collections.singletonList(message), "req", "sess", null,
                null, true, false, null);

        ChatUiState loading = state.withOlder(true, true, null);

        assertTrue(loading.hasOlder());
        assertTrue(loading.isLoadingOlder());
        assertNull(loading.getOlderError());
        assertEquals(ChatUiState.Status.COMPLETED, loading.getStatus());
        assertEquals("req", loading.getActiveRequestId());
        assertEquals("sess", loading.getSessionId());
        assertEquals(1, loading.getMessages().size());
    }

    @Test
    public void failureKeepsHasOlderAndSetsError() {
        ChatUiState state = new ChatUiState(ChatUiState.Status.COMPLETED,
                Collections.emptyList(), null, "sess", null,
                null, true, true, null).withOlder(true, false, "加载更早消息失败");

        assertTrue(state.hasOlder());
        assertFalse(state.isLoadingOlder());
        assertEquals("加载更早消息失败", state.getOlderError());
        assertFalse(state.isBusy());
    }

    @Test
    public void withMessagesAndStatusPreservePagingFields() {
        ChatUiState state = new ChatUiState(ChatUiState.Status.COMPLETED,
                Collections.emptyList(), null, "sess", null,
                null, true, false, "err");

        ChatUiState updated = state.withStatus(ChatUiState.Status.STREAMING)
                .withMessages(Collections.singletonList(
                        new ChatMessage(ChatMessage.Role.ASSISTANT, "a", true)));

        assertTrue(updated.hasOlder());
        assertEquals("err", updated.getOlderError());
        assertEquals(ChatUiState.Status.STREAMING, updated.getStatus());
        assertEquals(1, updated.getMessages().size());
    }

    @Test
    public void withErrorKeepsOlderFlags() {
        ChatUiState state = new ChatUiState(ChatUiState.Status.COMPLETED,
                Collections.emptyList(), null, "sess", null,
                null, true, false, null).withError(
                new ChatError(ChatError.Kind.NETWORK, "boom", 0, true));

        assertEquals(ChatUiState.Status.ERROR, state.getStatus());
        assertTrue(state.hasOlder());
        assertEquals("boom", state.getError().getMessage());
    }
}
