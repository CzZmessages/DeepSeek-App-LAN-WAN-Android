package com.czz.dsh_app.model;

/**
 * Host 请求用户批准一次工具调用的只读快照。
 *
 * <p>审批请求刻意不包含工具参数；参数在 {@code session/follow} 的 {@code tool/call} 事件里，
 * 通过 {@link #getCallId()} 关联。</p>
 */
public final class ApprovalRequest {

    private final String eventId;
    private final String toolName;
    private final String callId;
    private final String reason;
    private final String displayReason;

    public ApprovalRequest(String eventId,
                           String toolName,
                           String callId,
                           String reason,
                           String displayReason) {
        this.eventId = safe(eventId);
        this.toolName = safe(toolName);
        this.callId = safe(callId);
        this.reason = safe(reason);
        this.displayReason = safe(displayReason);
    }

    public String getEventId() {
        return eventId;
    }

    public String getToolName() {
        return toolName;
    }

    public String getCallId() {
        return callId;
    }

    public String getReason() {
        return reason;
    }

    public String getDisplayReason() {
        return displayReason;
    }

    /**
     * 卡片优先展示 Host 给的本地化 displayReason，没有时退回 reason。
     */
    public String displayText() {
        return displayReason.isEmpty() ? reason : displayReason;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
