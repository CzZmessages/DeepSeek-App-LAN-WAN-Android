package com.czz.dsh_app.data;

import android.content.Context;

import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.Conversation;
import com.czz.dsh_app.model.ConversationSummary;
import com.google.gson.Gson;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A 模式本地会话存储：index.json + 每个会话一个 &lt;id&gt;.json，应用私有目录，明文。
 *
 * <p>所有方法线程安全；损坏的会话文件跳过，index 丢失时按会话文件重建。写盘失败不抛异常，
 * 避免聊天链路被存储问题打断。本类不依赖 Android 运行时（{@link #forContext} 除外），可直接 JVM 单测。</p>
 */
public final class ConversationStore {

    private static final int VERSION = 1;
    private static final String INDEX_NAME = "index.json";
    private static final String SUFFIX = ".json";

    private final File dir;
    private final File indexFile;
    private final Gson gson = new Gson();

    public ConversationStore(File dir) {
        this.dir = dir;
        this.indexFile = new File(dir, INDEX_NAME);
    }

    public static ConversationStore forContext(Context context) {
        return new ConversationStore(new File(context.getFilesDir(), "conversations"));
    }

    /** 会话摘要，按 updatedAt 倒序；损坏或文件缺失的条目自动跳过。 */
    public synchronized List<ConversationSummary> list() {
        Index index = readIndex();
        List<ConversationSummary> result = new ArrayList<>();
        for (Entry entry : index.items) {
            if (load(entry.id) == null) {
                continue;
            }
            result.add(new ConversationSummary(entry.id, entry.title, entry.updatedAt));
        }
        Collections.sort(result,
                (left, right) -> Long.compare(right.getUpdatedAt(), left.getUpdatedAt()));
        return result;
    }

    /** 启动恢复：优先 lastOpened，失效时回退到最近更新的会话；没有会话返回 null。 */
    public synchronized Conversation loadLast() {
        String lastOpenedId = readIndex().lastOpenedId;
        if (lastOpenedId != null) {
            Conversation last = load(lastOpenedId);
            if (last != null) {
                return last;
            }
        }
        for (ConversationSummary summary : list()) {
            Conversation conversation = load(summary.getId());
            if (conversation != null) {
                return conversation;
            }
        }
        return null;
    }

    public synchronized Conversation load(String id) {
        if (id == null || id.isEmpty()) {
            return null;
        }
        File file = fileOf(id);
        if (!file.isFile()) {
            return null;
        }
        try (Reader reader = new InputStreamReader(
                new FileInputStream(file), StandardCharsets.UTF_8)) {
            Stored stored = gson.fromJson(reader, Stored.class);
            if (stored == null || !id.equals(stored.id)) {
                return null;
            }
            List<ChatMessage> messages = stored.messages == null
                    ? new ArrayList<>() : stored.messages;
            return new Conversation(stored.id, stored.title, stored.updatedAt, messages);
        } catch (IOException | RuntimeException exception) {
            return null;
        }
    }

    /** 新增或覆盖会话；index 里没有时新增条目，lastOpened 为空时设为该会话。 */
    public synchronized void save(Conversation conversation) {
        if (conversation == null || conversation.getId().isEmpty()) {
            return;
        }
        Index index = readIndex();
        Entry entry = index.find(conversation.getId());
        if (entry == null) {
            entry = new Entry();
            entry.id = conversation.getId();
            index.items.add(entry);
        }
        entry.title = conversation.getTitle();
        entry.updatedAt = conversation.getUpdatedAt();
        if (index.lastOpenedId == null) {
            index.lastOpenedId = conversation.getId();
        }
        try {
            writeConversation(conversation);
            writeIndex(index);
        } catch (IOException ignored) {
            // 落盘失败不阻断聊天；下一次保存会重试
        }
    }

    public synchronized void rename(String id, String title) {
        Conversation conversation = load(id);
        if (conversation == null) {
            return;
        }
        save(new Conversation(conversation.getId(), title,
                conversation.getUpdatedAt(), conversation.getMessages()));
    }

    public synchronized void delete(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        //noinspection ResultOfMethodCallIgnored
        fileOf(id).delete();
        Index index = readIndex();
        index.items.removeIf(entry -> id.equals(entry.id));
        if (id.equals(index.lastOpenedId)) {
            index.lastOpenedId = null;
        }
        try {
            writeIndex(index);
        } catch (IOException ignored) {
        }
    }

    public synchronized void setLastOpened(String id) {
        Index index = readIndex();
        index.lastOpenedId = id;
        try {
            writeIndex(index);
        } catch (IOException ignored) {
        }
    }

    private File fileOf(String id) {
        return new File(dir, id + SUFFIX);
    }

    private Index readIndex() {
        if (indexFile.isFile()) {
            try (Reader reader = new InputStreamReader(
                    new FileInputStream(indexFile), StandardCharsets.UTF_8)) {
                Index index = gson.fromJson(reader, Index.class);
                if (index != null) {
                    index.normalize();
                    return index;
                }
            } catch (IOException | RuntimeException ignored) {
                // 损坏则重建
            }
        }
        Index rebuilt = rebuild();
        try {
            writeIndex(rebuilt);
        } catch (IOException ignored) {
        }
        return rebuilt;
    }

    private Index rebuild() {
        Index index = new Index();
        File[] files = dir.listFiles();
        if (files == null) {
            return index;
        }
        for (File file : files) {
            if (!file.isFile()) {
                continue;
            }
            String name = file.getName();
            if (!name.endsWith(SUFFIX) || INDEX_NAME.equals(name)
                    || name.endsWith(SUFFIX + ".tmp")) {
                continue;
            }
            String id = name.substring(0, name.length() - SUFFIX.length());
            Conversation conversation = load(id);
            if (conversation == null) {
                continue;
            }
            Entry entry = new Entry();
            entry.id = id;
            entry.title = conversation.getTitle();
            entry.updatedAt = conversation.getUpdatedAt();
            index.items.add(entry);
        }
        return index;
    }

    private void writeConversation(Conversation conversation) throws IOException {
        Stored stored = new Stored();
        stored.version = VERSION;
        stored.id = conversation.getId();
        stored.title = conversation.getTitle();
        stored.updatedAt = conversation.getUpdatedAt();
        stored.messages = new ArrayList<>(conversation.getMessages());
        writeJson(fileOf(conversation.getId()), stored);
    }

    private void writeIndex(Index index) throws IOException {
        index.normalize();
        writeJson(indexFile, index);
    }

    private void writeJson(File target, Object value) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建目录: " + dir);
        }
        File tmp = new File(target.getPath() + ".tmp");
        try (Writer writer = new OutputStreamWriter(
                new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            gson.toJson(value, writer);
        }
        if (!tmp.renameTo(target)) {
            try (Writer writer = new OutputStreamWriter(
                    new FileOutputStream(target), StandardCharsets.UTF_8)) {
                gson.toJson(value, writer);
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static final class Index {
        int version = VERSION;
        String lastOpenedId;
        List<Entry> items = new ArrayList<>();

        void normalize() {
            if (items == null) {
                items = new ArrayList<>();
            }
            items.removeIf(entry -> entry == null || entry.id == null || entry.id.isEmpty());
        }

        Entry find(String id) {
            for (Entry entry : items) {
                if (id.equals(entry.id)) {
                    return entry;
                }
            }
            return null;
        }
    }

    private static final class Entry {
        String id;
        String title;
        long updatedAt;
    }

    private static final class Stored {
        int version;
        String id;
        String title;
        long updatedAt;
        List<ChatMessage> messages;
    }
}
