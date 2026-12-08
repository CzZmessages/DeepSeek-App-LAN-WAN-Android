package com.czz.dsh_app.model;

/** 抽屉列表里的一行：只带渲染所需字段，不加载全文。 */
public final class ConversationSummary {

    private final String id;
    private final String title;
    private final long updatedAt;

    public ConversationSummary(String id, String title, long updatedAt) {
        this.id = id == null ? "" : id;
        this.title = title == null ? "" : title;
        this.updatedAt = updatedAt;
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
}
