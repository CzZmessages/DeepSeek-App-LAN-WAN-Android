package com.czz.dsh_app.chat;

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
    }

    void send(ChatRequest request, Listener listener);

    /**
     * 可选的启动历史加载；默认空实现，A 直连不需要历史。
     */
    default void loadHistory(Listener listener) {
    }

    void cancel();

    void close();
}
