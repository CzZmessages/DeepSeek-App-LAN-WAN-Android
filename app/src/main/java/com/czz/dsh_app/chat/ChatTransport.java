package com.czz.dsh_app.chat;

import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.model.ChatRequest;

import java.util.List;

/**
 * A（DeepSeek 直连）与 B（DSH Host）共用的传输契约。
 * 实现类可以在任意线程回调，ViewModel 负责切回主线程。
 */
public interface ChatTransport {

    interface Listener {

        void onStarted(String sessionId);

        void onDelta(String delta);

        void onCompleted();

        void onError(ChatError error);

        /**
         * 一次性历史加载结果；A 不实现时不会回调。
         */
        default void onHistory(List<ChatMessage> messages) {
        }

        /**
         * 历史加载失败；authFailed 表示 Host 返回 401（token 失效/未授权）。
         * A 直连不会回调。
         */
        default void onHistoryFailed(boolean authFailed) {
        }

        /**
         * Host 请求批准一次工具调用；A 直连不会回调。
         * 实现类可以在任意线程回调，ViewModel 负责切回主线程。
         */
        default void onApproval(ApprovalRequest request) {
        }

        /**
         * Host 开始一次工具调用；A 直连不会回调。参数是 Host 原始 JSON 字符串。
         */
        default void onToolCall(String callId, String name, String arguments) {
        }

        /**
         * Host 返回一次工具调用的结果；A 直连不会回调。
         */
        default void onToolResult(String callId, String text, boolean error) {
        }
    }

    void send(ChatRequest request, Listener listener);

    /**
     * 可选的启动历史加载；默认空实现，A 直连不需要历史。
     */
    default void loadHistory(Listener listener) {
    }

    /**
     * 回传一次审批决定；默认空实现，A 直连没有审批。
     */
    default void answerApproval(String eventId, ApprovalDecision decision) {
    }

    void cancel();

    void close();
}
