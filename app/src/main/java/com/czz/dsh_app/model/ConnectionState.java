package com.czz.dsh_app.model;

/**
 * 聊天区的连接状态：决定空态卡片、状态行文案和重试入口。
 * 由 ChatViewModel 根据 transport 回调维护，MainActivity 只负责渲染。
 */
public enum ConnectionState {
    /** 既没有 A 的 Key，也没有可用的 B 配置。 */
    NOT_CONFIGURED,
    /** 正在建立连接或加载历史。 */
    CONNECTING,
    /** 已连通（或 A 模式已配置 Key，尚未发过请求）。 */
    READY,
    /** 网络不可达、Host 未启动、超时等。 */
    DISCONNECTED,
    /** Host 返回 401：token 失效或未授权。 */
    AUTH_FAILED,
    /** 已扫码/已填 token，但还没有选择会话（等用户在抽屉里点一个）。 */
    NEED_SESSION,
    /** 其它错误（协议、服务端异常等）。 */
    ERROR
}
