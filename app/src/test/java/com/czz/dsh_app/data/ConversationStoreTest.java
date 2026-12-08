package com.czz.dsh_app.data;

import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatMessage.Role;
import com.czz.dsh_app.model.Conversation;
import com.czz.dsh_app.model.ConversationSummary;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 纯 JVM 测试 ConversationStore 的落盘/恢复/排序/删除/容错行为。 */
public class ConversationStoreTest {

    @Rule
    public final TemporaryFolder temp = new TemporaryFolder();

    private File dir;
    private ConversationStore store;

    @Before
    public void setUp() throws IOException {
        dir = temp.newFolder("conversations");
        store = new ConversationStore(dir);
    }

    private static Conversation conversation(String id, String title, long updatedAt,
                                             ChatMessage... messages) {
        return new Conversation(id, title, updatedAt, Arrays.asList(messages));
    }

    private static ChatMessage user(String content) {
        return new ChatMessage(Role.USER, content, false);
    }

    private static ChatMessage assistant(String content) {
        return new ChatMessage(Role.ASSISTANT, content, false);
    }

    @Test
    public void saveThenLoadRoundTripsMessagesAndTitle() {
        store.save(conversation("c1", "第一句", 1_000L,
                user("你好"), assistant("你好，有什么可以帮你？")));

        Conversation loaded = store.load("c1");

        assertNotNull(loaded);
        assertEquals("c1", loaded.getId());
        assertEquals("第一句", loaded.getTitle());
        assertEquals(1_000L, loaded.getUpdatedAt());
        assertEquals(2, loaded.getMessages().size());
        assertEquals(Role.USER, loaded.getMessages().get(0).getRole());
        assertEquals("你好", loaded.getMessages().get(0).getContent());
        assertEquals(Role.ASSISTANT, loaded.getMessages().get(1).getRole());
        assertEquals("你好，有什么可以帮你？", loaded.getMessages().get(1).getContent());
        assertFalse(loaded.getMessages().get(1).isStreaming());

        List<ConversationSummary> summaries = store.list();
        assertEquals(1, summaries.size());
        assertEquals("第一句", summaries.get(0).getTitle());
        assertEquals(1_000L, summaries.get(0).getUpdatedAt());
    }

    @Test
    public void listOrdersByUpdatedAtDescending() {
        store.save(conversation("c1", "旧", 100L, user("a")));
        store.save(conversation("c2", "新", 300L, user("b")));
        store.save(conversation("c3", "中", 200L, user("c")));

        List<ConversationSummary> summaries = store.list();

        assertEquals(3, summaries.size());
        assertEquals("c2", summaries.get(0).getId());
        assertEquals("c3", summaries.get(1).getId());
        assertEquals("c1", summaries.get(2).getId());
    }

    @Test
    public void renameKeepsMessagesAndUpdatesSummary() {
        store.save(conversation("c1", "旧标题", 100L, user("你好")));

        store.rename("c1", "新标题");

        Conversation loaded = store.load("c1");
        assertNotNull(loaded);
        assertEquals("新标题", loaded.getTitle());
        assertEquals(1, loaded.getMessages().size());
        assertEquals("新标题", store.list().get(0).getTitle());
    }

    @Test
    public void deleteRemovesFileAndIndexEntry() {
        store.save(conversation("c1", "一", 100L, user("a")));
        store.save(conversation("c2", "二", 200L, user("b")));

        store.delete("c2");

        assertNull(store.load("c2"));
        assertFalse(new File(dir, "c2.json").isFile());
        List<ConversationSummary> summaries = store.list();
        assertEquals(1, summaries.size());
        assertEquals("c1", summaries.get(0).getId());
    }

    @Test
    public void loadLastPrefersLastOpenedEvenIfOlder() {
        store.save(conversation("c1", "旧", 100L, user("a")));
        store.save(conversation("c2", "新", 300L, user("b")));

        // 第一个 save 设置了 lastOpened，之后不再覆盖，所以默认还是 c1
        assertEquals("c1", store.loadLast().getId());

        store.setLastOpened("c2");

        assertEquals("c2", store.loadLast().getId());
    }

    @Test
    public void loadLastFallsBackToNewestWhenLastOpenedDeleted() {
        store.save(conversation("c1", "旧", 100L, user("a")));
        store.save(conversation("c2", "新", 300L, user("b")));
        store.setLastOpened("c1");

        store.delete("c1");

        Conversation last = store.loadLast();
        assertNotNull(last);
        assertEquals("c2", last.getId());
    }

    @Test
    public void corruptConversationFileIsSkippedNotCrashed() throws IOException {
        store.save(conversation("c1", "好会话", 100L, user("a")));
        try (Writer writer = new OutputStreamWriter(
                new FileOutputStream(new File(dir, "c1.json")), StandardCharsets.UTF_8)) {
            writer.write("{ 这不是合法 JSON");
        }

        assertNull(store.load("c1"));
        assertTrue(store.list().isEmpty());
    }

    @Test
    public void indexIsRebuiltWhenMissing() throws IOException {
        store.save(conversation("c1", "一", 100L, user("a")));
        store.save(conversation("c2", "二", 200L, user("b")));
        assertTrue(new File(dir, "index.json").delete());

        List<ConversationSummary> summaries = store.list();

        assertEquals(2, summaries.size());
        assertEquals("c2", summaries.get(0).getId());
        assertEquals("c1", summaries.get(1).getId());
        assertTrue(new File(dir, "index.json").isFile());
    }

    @Test
    public void savingAgainUpdatesTitleAndTimestamp() {
        store.save(conversation("c1", "旧", 100L, user("a")));
        store.save(conversation("c1", "新", 500L, user("a"), assistant("b")));

        List<ConversationSummary> summaries = store.list();
        assertEquals(1, summaries.size());
        assertEquals("新", summaries.get(0).getTitle());
        assertEquals(500L, summaries.get(0).getUpdatedAt());
        assertEquals(2, store.load("c1").getMessages().size());
    }

    @Test
    public void nullAndBlankIdsAreIgnored() {
        store.save(null);
        store.save(conversation("", "空", 1L, user("a")));

        assertTrue(store.list().isEmpty());
        assertNull(store.load(null));
        assertNull(store.load(""));
    }

    @Test
    public void emptyStoreReturnsNullAndEmptyList() {
        assertNull(store.loadLast());
        assertTrue(store.list().isEmpty());
    }
}
