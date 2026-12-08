package com.czz.dsh_app.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 一次本地会话：A 模式下持久化到应用私有目录。 */
public final class Conversation {

    private final String id;
    private final String title;
    private final long updatedAt;
    private final List<ChatMessage> messages;

    public Conversation(String id, String title, long updatedAt, List<ChatMessage> messages) {
        this.id = id == null ? "" : id;
        this.title = title == null ? "" : title;
        this.updatedAt = updatedAt;
        this.messages = Collections.unmodifiableList(new ArrayList<>(
                messages == null ? Collections.emptyList() : messages));
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public List<ChatMessage> getMessages() {
        return messages;
    }

    /**
     * 从消息里派生会话标题：第一条非空 user 消息，折叠空白，最多 24 个字符。
     *
     * @return 派生标题；没有可用的 user 消息时返回空串，由调用方决定默认标题
     */
    public static String deriveTitle(List<ChatMessage> messages) {
        if (messages == null) {
            return "";
        }
        for (ChatMessage message : messages) {
            if (message.getRole() != ChatMessage.Role.USER) {
                continue;
            }
            String content = message.getContent().replaceAll("\\s+", " ").trim();
            if (content.isEmpty()) {
                continue;
            }
            if (content.length() > 24) {
                content = content.substring(0, 24).trim() + "…";
            }
            return content;
        }
        return "";
    }
}
