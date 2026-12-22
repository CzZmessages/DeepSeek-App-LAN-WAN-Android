# 13 冷记忆 - 错题本

> 每条四行：触发 / 判据 / 本例核对结果 / 适用范围；新条目插在最前面。
> 状态口径：已上机验证 / 只编译过 / 未验证 / 已废弃。

## 15. 卡在需要用户协助时立即说清（Host token / 重启 / 扫码）

- 触发：排查卡在只有用户能做的事（重启 `dsh web`、更新启动 token、扫码、授权、真机上操作）时还在自己翻源码/找配置绕路。
- 判据：Host 每次重启启动 token 变化；`adb reverse` + 127 档案能通但档案里的旧 token 会 401（`/connect?token=…` 返回 `dsh web authentication required`）；这类凭据无法从源码/运行中进程读到，继续翻只是浪费时间。
- 本例核对结果：2026-12-22 为做 B 历史分页上机验收，Host 仅监听 127.0.0.1，旧 token 401；翻 DSH web 源码好一阵没找到 token 入口，用户问“卡哪儿了”后才说明；用户更新 token 后立即连通。状态：已核对。
- 适用范围：所有需要用户动手的卡点；立即一句话说清“需要你做什么 + 怎么做 + 为什么不贴敏感值”，用户 2026-12-22 明确要求。

## 14. connectedAndroidTest 会卸载重装 App，清空真机数据

- 触发：在用户真机上跑 `connectedDebugAndroidTest`（或 Android Studio Run Instrumented Tests）后，App 数据（SharedPreferences、databases、files）全部消失，像被重新安装。
- 判据：Gradle 的 connected 测试流程会安装测试 APK 并在结束时卸载 App/测试包；重新安装后应用私有数据不保留。`run-as com.czz.dsh_app ls shared_prefs databases files` 可见 shared_prefs 为空、`databases/dsh.db` 新建。
- 本例核对结果：2026-12-15 在 PLR-AL30 跑 `connectedDebugAndroidTest`（`BHostStoreInstrumentedTest` 9 例通过）后，A API Key、A 本地两条会话、原 B 30 天 Cookie 全部丢失，`databases/dsh.db` 16:23 重建；此前未备份。状态：已上机（事故已发生）。
- 适用范围：所有真机 instrumented test；对用户真机跑 androidTest 前先确认可丢数据或先备份；更安全是改用模拟器/独立测试包，或已装测试包后直接 `am instrument`（避免 Gradle 卸载）。设备选定：只对 PLR-AL30 做验证；`dss02` 是开发板不是手机，不要装机/跑测试/动数据（2026-12-15 用户明确）。

## 13. DSH Host 监听地址与扫码 Cookie 的 authority 必须一致

- 触发：手机局域网连 Host 报 401/403；或 `adb reverse`/本机转发到 127.0.0.1 仍被拒；或扫码拿到的 Cookie 可用但换了 Host 地址就 401。
- 判据：`dsh web` 默认只监听 `127.0.0.1:3080`（局域网不可达）；登录 Cookie 的名称由 authority 派生（`cookieName = 'dsh-auth-' + base64url(sha256(authority))`），且 payload 校验 `authority` 与请求 Host 一致；`?login=qr` 的登录票据只能由已登录的 Host UI 生成，不能自行造票。要换地址就重启 Host 绑定目标网卡（如 `--host 192.168.1.110 --port 3080`），并让 App 里配置的 authority 与二维码/Cookie 的 authority 一致。
- 本例核对结果：2026-12-15 `dsh web` 监听 127.0.0.1:3080 时，手机配 192.168.1.110 连不上；改配 127.0.0.1 + `adb reverse tcp:3080` → 401（旧 Cookie 绑定 192.168.1.110:3080，authority 失配）；本机 TCP 转发保留 Host 头 → 403 `forbidden`（Host 准入拒绝）；用户重启 `dsh web` 绑定 192.168.1.110:3080 后旧 30 天 Cookie 直接连通，无需重扫。状态：已上机验证。
- 适用范围：所有 B 模式 Host/扫码/Cookie 配置；排查“扫码成功但仍 401/403”时先核对 Host 监听地址与 authority 是否一致，不要靠改 Host 头/反向代理绕过。

## 12. 工具消息要插在空 assistant 占位之前

- 触发：工具调用卡片出现在最终回答之后，顺序变成“回答 -> 工具”，与真实事件顺序（tool/call -> tool/result -> 最终回答）相反。
- 判据：发送时先插入一条空的 assistant 占位；`onToolCall` 若直接 append，工具消息会排在占位之后，后续 text delta 又追加到占位，最终仍是“回答 -> 工具”。应在最后一条 assistant 内容为空时把工具消息插到它前面，保证“工具 -> 最终回答”；有前置文字时才 append。
- 本例核对结果：2026-12-01 `testOrder` 发 `Get-Date`，修复前 `toolcall-done` 在“工具”卡片上方；改为插到空 assistant 前，修复后顺序为“你 -> 工具（pwsh · 成功）-> DeepSeek（toolcall-done）”。状态：已上机验证。
- 适用范围：所有把 tool call 合并进单一 assistant 气泡的 UI；如果要支持“文字 -> 工具 -> 文字”的多段顺序，需要按 step 拆 assistant 消息。

## 11. 审批卡片同时加 top/bottom 约束会压扁消息列表

- 触发：审批卡片放在 RecyclerView 与输入框之间，显示时消息列表消失/高度为 0，或卡片横跨到标题区。
- 判据：`MaterialCardView` 若 `layout_height=wrap_content` 且同时 `top_toBottomOf` + `bottom_toTopOf`，会被拉伸到整段可用高度；与上方 `tv_streaming.bottom_toTopOf` 形成链后，RecyclerView 被压成 0。只保留 `bottom_toTopOf="@id/input_row"`，让高度由内容决定，顶部约束去掉。
- 本例核对结果：2026-12-01 首次卡片出现在标题下方且消息全空；去掉 `app:layout_constraintTop_toBottomOf` 后卡片贴在输入框上方，历史消息恢复。状态：已上机验证。
- 适用范围：所有“底部固定、内容自适应”的卡片/面板；不要为了定位同时加两端约束。

## 8. 工具审批走 Remote Event waterfall，不是 session/control

- 触发：要实现工具审批、收不到 `approval/request`、`remote.$on` 抛 `interactions=answer`、或把审批当普通 RPC。
- 判据：审批是 Agent-scoped Remote Event **waterfall**；`/connect` 必须 `interactions=answer`；mux 上开 `$events` 逻辑流，首帧 `ready.clientId`；下行 `waterfall.event=approval/request` 带 `eventId/agentId/request`；回传 `POST /api/$events/result`，outcome `{kind:"result",value:"allowed-once"|"rejected"}`。`request` 只有 `toolName/callId/reason/displayReason`，工具参数在 `session/follow` 的 `tool/call` 里。
- 本例核对结果：2026-12-01 用 `DshApprovalLiveTest`（`DSH_TOKEN` 存在才跑）创建隔离会话、切 `workspace-write`、让 pwsh 请求升级；收到 `approval eventId=a421b7e6-eb4d-4c05-b8c2-29d183dea527 toolName=pwsh callId=call_00_JYbQU8oYIb4kWtdlV1yT6588 reason=escalate sandbox to danger-full-access: approval probe`，回 `allowed-once` 被接受；会话 `session-263b4cff-a5c2-4d23-94e6-ba2398a3fd9d`。状态：已上机验证。
- 适用范围：所有 B 审批/冲突/用户问题 waterfall；A 直连不涉及；App B transport 已接入 `interactions=answer` + `$events`，allow/reject 与审批卡片已上机验证。

## 10. 审批 rejected 是工具失败，不一定是 turn 失败

- 触发：点了拒绝后，期待 turn 进入 ERROR/CANCELLED，或想用 `tv_status` 判断审批是否被拒。
- 判据：`rejected` 只让被请求的那次工具调用失败，Host 会把拒绝结果交回模型，turn 仍可能以 `completed` 结束；不能用 `ChatError`/turn 终态反推审批结果。拒绝后的 UI 必须自己记录“已拒绝”，工具是否执行由 Host 保证。
- 本例核对结果：2026-12-01 `DshHostTransportApprovalTest.rejectsThroughApprovalCallback` 对 `approval reject probe` 回 `rejected`，pwsh 的 marker 文件未创建，turn 正常收束；`tests=2 failures=0`。状态：已上机（Host 集成测试）验证。
- 适用范围：所有审批拒绝/取消路径；审批 UI 必须显示决策，不要用 turn 状态代替。

## 9. 审批 displayReason 是本地化对象

- 触发：解析 `approval/request` 时 `getAsString()` 抛 `UnsupportedOperationException: JsonObject`，或状态行显示“解析 mux 帧失败: JsonObject”。
- 判据：`request.reason` 是字符串；`request.displayReason` 是 `{en,zh,ja,es,...}` 对象。不能直接 `getAsString()`，要取 `zh`/`en`，否则整个 mux 帧解析失败、审批被丢弃。
- 本例核对结果：2026-12-01 `DshHostTransport.stringField()` 改为先判 primitive、再取本地化 `zh`/`en`；真机 `approval probe` 收到 `displayReason=允许本次操作使用 danger-full-access 权限：approval probe`，回 `allowed-once`，最终 `approval-ok`。状态：已上机验证。
- 适用范围：所有 Remote Event waterfall 的本地化字段；不要假设 `reason/displayReason` 同构。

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
