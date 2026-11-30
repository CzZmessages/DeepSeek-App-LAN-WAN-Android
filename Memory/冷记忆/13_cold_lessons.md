# 13 冷记忆 - 错题本

> 每条四行：触发 / 判据 / 本例核对结果 / 适用范围；新条目插在最前面。
> 状态口径：已上机验证 / 只编译过 / 未验证 / 已废弃。

## 7. 加载会话缺少方法级重入保护

- 触发：用户快速连点“加载会话”、加载中点击“启用 B”、或代码/无障碍重复触发 `loadSessions()`。
- 判据：`loadSessions()` 只在 `MainActivity.java:329` 做 `loadButton.setEnabled(false)`，成功/失败在 `:336`、`:342` 恢复；没有 `AtomicBoolean`/`isLoading` 方法级闸门，`performClick()` 也不受 `setEnabled(false)` 拦截；对话框 positive 按钮 `:294-311` 在加载期间仍可点，会把旧 `pendingSessionId` 存到新 Host。
- 本例核对结果：2026-11-30 代码审查发现；正常手指连点会被按钮禁用挡住，但方法重入和“加载中启用 B”未处理。状态：未验证（审查发现，未修复）。
- 适用范围：所有“按钮触发后台加载 + 对话框确认”的入口；修复时同时加 `AtomicBoolean` 守卫、加载中禁用确认按钮、UI 回调前判断 `isFinishing()/isDestroyed()`。

## 6. 切换 B 会话必须清 ViewModelStore

- 触发：在 Host 对话框切换会话后，状态行标题已变但消息列表仍是上一个会话。
- 判据：`recreate()` 属于配置变更，默认保留 `ViewModelStore`；`ChatViewModel` 及其 transport 不会重建，所以不会重新 `loadHistory`。
- 本例核对结果：2026-11-30 从 `transport-ok reply` 切到 `技术验证实验室`，标题变了但消息仍是旧会话；加 `MainActivity.resetChatState()`（`getViewModelStore().clear()`）后再 `recreate()`，切换到 `Phone-b-ok confirmation` 并 `force-stop` 重开，历史正确。状态：已上机验证。
- 适用范围：所有需要换 transport/session 的重建入口；普通旋转仍应保留 ViewModel，不能全局 clear。

## 5. B 取消竞态与 loopback 明文（新）

- 触发：B 停止/取消、`FATAL EXCEPTION: dsh-host-transport`、`Request.Builder.header` NPE、`CLEARTEXT communication to 127.0.0.1`、MIUI 自动保存密码弹窗。
- 判据：`cancel()` 与 `finish()/invalidateSession()` 并发时，`cookie` 可能已被置空；`postApi` 必须在 `synchronized` 内取 Cookie 快照并对空值抛 `IOException`，不能在 `header("Cookie", null)`；targetSdk 36 默认禁明文，loopback 需 `network_security_config.xml`；token/host 输入要 `IMPORTANT_FOR_AUTOFILL_NO`。
- 本例核对结果：2026-11-30 首次 B 停止崩溃，栈为 `DshHostClient.postApi(DshHostClient.java:256)` <- `cancel(DshHostClient.java:135)`；已改为快照 + 空值保护，`DshHostTransport.cancel` 捕获 `RuntimeException`；重装后停止显示 `已停止`，2 分钟 crash=0。状态：已上机验证。
- 适用范围：B transport 的所有 `session/*` 调用与后续 Host 长连接；A 的 SSE 不适用。

## 1. 无播放链路（占位）

- 触发：出现“播放、解码、媒体、音频、视频、MediaPlayer、ExoPlayer”等搜索或讨论。
- 判据：全仓库无播放/解码调用与依赖；当前唯一 Java 源是 `app/src/main/java/com/czz/dsh_app/MainActivity.java:1-24`，依赖表 `app/build.gradle:40-47` 无媒体库。
- 本例核对结果：2026-11-30 扫描 `app/src/main` 与依赖表，未发现播放链路；本项目不适用。状态：未验证（尚未构建）。
- 适用范围：本项目当前阶段；若引入媒体功能，本条标记已废弃并新增真实条目。

## 2. 网络与流式（SSE）

- 触发：改 `DeepSeekDirectTransport`、SSE 解析、超时、取消、重连。
- 判据：用 `okhttp-sse` 的 `EventSource` / `EventSourceListener`；禁止 `ResponseBody.string()`；`readTimeout` 长、`connectTimeout` 短；`data: [DONE]` 必须特判；取消用 `EventSource.cancel()` + generation 闸门。
- 本例核对结果：`DeepSeekDirectTransport` 已实现并上机验证（真实 Key 完成态、流式中间态、停止；见 `11_cold_migration.md` §4）。状态：已上机验证。
- 适用范围：期一及以后所有网络/流式代码。

## 3. Java 并发与生命周期

- 触发：`LiveData`、`postValue`、`ExecutorService`、Room 主线程、`onCleared`、回调更新 UI。
- 判据：逐字渲染不用 `postValue`（会合并中间值）；Room DAO 不上主线程；Executor 必须 `shutdown()`；`EventSource` 关闭后回调仍可能到达，需 `AtomicBoolean` 闸门。
- 本例核对结果：`ChatViewModel`（Handler 主线程、generation）与 `MessageAdapter` 已实现并上机验证；旋转测试前先收起输入法，否则 RecyclerView 高度为 0，看起来像消息丢失；工程为 Java 11（`app/build.gradle:31-32`）。状态：已上机验证。
- 适用范围：所有异步、持久化与界面更新代码。

## 4. 构建模板残留（Kotlin/Compose）

- 触发：构建失败、Compose 报错、Kotlin 插件解析失败、`activity-ktx` 相关警告。
- 判据：根 `build.gradle:5` 仍声明 Kotlin Compose 插件；`app/build.gradle:36` 仍 `compose true`；`gradle/libs.versions.toml:8` 仍 `activity-ktx`。
- 本例核对结果：2026-11-30 三处残留已清理（根 `build.gradle` 无 Compose 插件、`app/build.gradle` 仅 viewBinding、移除 `activity-ktx`）；构建成功。状态：已上机验证。
- 适用范围：清理完成前；清理后标记已废弃并保留一行历史。
