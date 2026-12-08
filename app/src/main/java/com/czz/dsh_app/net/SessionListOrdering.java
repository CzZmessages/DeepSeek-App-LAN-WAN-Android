package com.czz.dsh_app.net;

import com.czz.dsh_app.model.DshSessionSummary;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 抽屉列表的纯逻辑：隐藏子会话，并按 Host 的 {@code updatedAt} 倒序。
 * 单独成类是为了不依赖网络即可单元测试。
 */
public final class SessionListOrdering {

    private SessionListOrdering() {
    }

    /**
     * @param sessions Host 原样返回的列表（可含 subagent 子会话）
     * @return 只保留顶层会话，最近活动的在前；{@code updatedAt == 0}（旧 Host）时保持原顺序
     */
    public static List<DshSessionSummary> forDrawer(List<DshSessionSummary> sessions) {
        List<DshSessionSummary> visible = new ArrayList<>();
        if (sessions == null) {
            return visible;
        }
        for (DshSessionSummary session : sessions) {
            if (session != null && session.getParentSessionId().isEmpty()) {
                visible.add(session);
            }
        }
        Collections.sort(visible, (left, right) ->
                Long.compare(right.getUpdatedAt(), left.getUpdatedAt()));
        return visible;
    }
}
