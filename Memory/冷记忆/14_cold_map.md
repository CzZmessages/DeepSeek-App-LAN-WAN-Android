# 14 代码地图

> 给“要改 X”用的导航：先用本页定位，再读代码。代码是事实源；本页只记位置、入口、链路与验证方式，不贴代码、不记行号、不记流水账。带证据与状态的结论归 `工作摘要.md`，踩坑归 `13_cold_lessons.md`。

## 1. 一页全貌图（ASCII）

```
┌─ 手机：com.czz.dsh_app ───────────────────────────────────────────────────┐
│                                                                           │
│  activity/MainActivity ──observe LiveData──▶ viewmodel/ChatViewModel      │
│        ▲                                         │ send / loadHistory /    │
│        └──────── state / connection ─────────────┤ cancel / answerApproval│
│                                                  ▼                        │
│                                   chat/ChatTransport（A/B 共用契约）       │
│                       ┌──────────────────────────┴───────────────────┐    │
│                       ▼                                              ▼    │
│           net/DshHostTransport（B）                   net/DeepSeekDirectTransport（A）
│                       │                                              │    │
│                       ▼                                              ▼    │
│           net/DshHostClient（HTTP + mux 帧）              SSE /chat/completions
│                       │                                                   │
└───────────────────────┼───────────────────────────────────────────────────┘
                        ▼
             dsh web（PC，Host 地址在设置页配置）：会话 / 事件 / 审批

侧栏（都在本机，跨进程不共享）：
  config/BHostStore       多主机档案与当前会话（档案与 meta 在 SQLite `dsh.db`）
  config/HostProfileDb    SQLiteOpenHelper：`host_profiles` + `meta`
  config/ApiKeyStore      A 的 API Key
  data/ConversationStore  A 会话落盘（filesDir/conversations：index.json + <id>.json）
  ui/                     MessageAdapter（已完成消息）、DrawerSessionAdapter（B）、
                          ConversationAdapter（A）、RelativeTime
文档层：Memory/冷记忆/*.md —— 不进运行时，只给人和新会话读
```

## 2. 模块职责与入口

- `activity/`：聊天页 `MainActivity`（顶部 `btn_load_older` + 滚动自动加载 + prepend 位置保持）、设置页 `SettingsActivity`、扫码页 `ScanActivity`；`BaseActivity` 提供 `inflateBinding/initView/initData/initListener` 模板。
- `viewmodel/`：`ChatViewModel` 是唯一聊天状态 owner——状态机、generation 守卫、A 会话持久化编排、B 历史分页（`loadOlderHistory`）、`Factory` 装配。
- `model/`：纯数据、无 Android 逻辑；入口 `ChatMessage`、`ChatUiState`、`ConnectionState`、`ChatError`、`ApprovalRequest`/`ApprovalDecision`、`ChatRequest`、`DshSessionSummary`、`DshFollowSnapshot`、`DshHistoryPage`、`Conversation`/`ConversationSummary`、`BHostProfile`。
- `chat/`：A/B 共用契约 `ChatTransport`（含 `Listener` 回调，含 `onHistory(messages,hasMore)`/`onOlderHistory`/`onOlderHistoryFailed`/`loadOlderHistory`），`ToolMessageFormat` 统一工具消息文案。
- `net/`：`DshHostClient`（HTTP 调用 + mux 帧构造 + `pageHistory`）、`DshHostTransport`（B 一轮生命周期 + 历史分页合并/去重/跨页工具配对）、`DeepSeekDirectTransport`（A SSE）、`QrLogin`（扫码兑换）、`SessionListOrdering`（B 列表过滤/排序）。
- `ui/`：`MessageAdapter`（消息气泡）、`DrawerSessionAdapter`（B 会话列表）、`ConversationAdapter`（A 会话列表）、`RelativeTime`（相对时间）。
- `config/`：`BHostStore`（B 多档案 + 当前会话，底层 `HostProfileDb`；旧 SP 键构造时一次性迁移）、`HostProfileDb`（SQLite `dsh.db`：`host_profiles` 存 id/name/host/token/cookie/session_id/session_title/sort_order/updated_at，`meta` 存 `b_mode`/`active_profile_id`）、`ApiKeyStore`（A Key，SP）。
- `data/`：`ConversationStore` 负责 A 会话 JSON 读写、原子替换、索引重建与 `lastOpened`。
- `memory/`：`Memory/冷记忆/` 文档层；与运行时无依赖，随仓库提交。

## 3. 协议与数据流

### B（DSH Host）

- 认证：填 token 时 `GET /connect?token=…&interactions=answer`，必须 302 + `Set-Cookie`；`interactions=answer` 是审批 waterfall 的前置条件。扫码模式 `DshHostClient.withCookie(host, cookie)` 直接带 Cookie，不再换 token；Cookie 空时报“请重新扫码”。
- mux：`ws(s)://<host>/api/remote.mux`，请求头 `Cookie`；一个 API Peer 只允许一条 mux；一轮结束即关 socket，token 模式的 Cookie 随之失效，下一轮重新 `/connect`。
- 列表：`POST /api/session/list`（client-request + rpcId）→ `result.value.items[]`，解析 `sessionId/title/cwd/running/updatedAt/parentSessionId`；App 侧过滤子会话、按 `updatedAt` 倒序。
- 一轮：`session/follow`（maxMessages=20、assistantStream）→ `snapshot` → `session/prompt`（mode=queue）→ `assistant-stream` 的 `text-chunks` 增量 → 同一 socket 开 `$events`（`ready` 拿 clientId）→ `approval/request` waterfall → 卡片 → `$events/result`（allowed-once/rejected）→ `tool/call`/`tool/result` → `turn/end`（`reason.kind=completed|cancelled`）。
- 历史：初始 `loadHistory()` 用一次 `followOnce(20)` 取 snapshot（带 cursor/hasMore）；更早消息走 `session/page`（`POST /api/session/page`，`request={address,throughSeq,beforeSeq,maxMessages:20}` → `{cursor,records,hasMore}`），App 按 `event.seq` 合并去重、跨页按 `callId` 回填 tool 消息，跳过 Host 注入的 `user/message`（`source.kind` ≠ user）与全注入页（一次最多 5 页，`pageHistory` 失败抛 `IOException`）。
- 取消：`session/cancel` + 本地关闭 socket，`turn/end` 仍会来；本地停止是权威。

### A（DeepSeek 直连）

- `POST https://api.deepseek.com/chat/completions`，`stream=true`；messages 只映射 user/assistant（TOOL 不进 A）。
- SSE：`choices[0].delta.content` 逐段回调，`[DONE]` 完成；无历史、无工具、无审批。
- 错误映射：401/403→AUTH；429→RATE_LIMIT（可重试）；≥500→SERVER；SocketTimeout→NETWORK。

### 扫码与设置页

- `ScanActivity`（zxing-lite）扫到第一个码即回传文本。
- `QrLogin.exchange`：二维码须是 `http(s)://<authority>/?login=qr#<43 位 base64url>`；请求 `POST <origin><path>?login=qr`，`Origin` = 二维码自身 origin，body 为那 43 位（`text/plain`）；403=无效/过期，204 取 `Set-Cookie`，返回 `Ticket(origin, cookie)`。
- `SettingsActivity`：档案列表（点行切换当前档案、编辑改名、删除二次确认、新建档案）；表单 `连接` 保存当前编辑/新建档案并启用（凭证 cookie 与 token 二选一，未改 Host/凭证时保留原值）；扫码兑换后若手改 Host，自动丢弃 cookie 退回手填；B 启用后无会话时 `RESULT_OK + EXTRA_NEED_SESSION`，主界面自动开一次抽屉；删除当前档案回退剩余第一个、删最后一个停用 B；A 卡保存 Key 并 `setMode(false)`；A/B 切换、清除全部都有确认框。

## 4. 改动导航表

| 要改什么 | 先读 | 改哪层 | 验证 |
|---|---|---|---|
| 聊天渲染 / 流式显示 / 状态行 | `MainActivity.render`、`ui/MessageAdapter`、`item_message`、`ChatUiState` | activity + ui | `assembleDebug`；真机发一轮、停止、旋转（流式那条在 Activity 的单独 TextView） |
| 审批卡片 | `MainActivity.renderApproval`、`ChatViewModel.answerApproval`、`DshHostTransport` 审批段、`ApprovalRequest` | activity + transport | 真机用 testOrder 触发审批，allow/reject 各一次；无 UI 单测 |
| 连接与状态机 | `ChatViewModel` 的 `send/finish/loadHistory/connectionFor`、`ConnectionState`、`MainActivity.applyConnectionUi` | viewmodel（少量 activity） | 真机 401、断网、NEED_SESSION；状态机无直接单测 |
| B 断网/切网恢复、同会话刷新 | `MainActivity.onSessionSelected`/`refreshSessions`、`ChatViewModel.resetChatState`、`DshHostTransport` 一轮生命周期 | activity + viewmodel | 真机：同会话点按重建历史、断网→回网→点当前会话、离线发送报错→恢复、抽屉失败点击重试（2026-12-15 已验） |
| B 列表与排序 | `DshHostClient.listSessions`、`SessionListOrdering`、`DrawerSessionAdapter`、`RelativeTime` | net + ui | `SessionListOrderingTest`、`RelativeTimeTest`；真机抽屉顺序与相对时间 |
| B 历史分页 / 加载更早消息 | `ChatViewModel.loadOlderHistory`、`DshHostTransport.loadOlderHistory`、`DshHostClient.pageHistory`、`DshHistoryPage`、`ChatUiState` 的 `hasOlder/loadingOlder/olderError`、`MainActivity` 顶栏按钮/滚动监听、`activity_main.xml` 的 `btn_load_older` | viewmodel + net + activity | `DshHistoryPagingTest`、`ChatViewModelHistoryTest`、`ChatUiStateOlderTest`；真机 testOrder 滚顶自动加载、按钮、失败重试、位置保持（2026-12-22 已验） |
| 设置页 | `SettingsActivity`、`BHostStore`、`activity_settings`、`strings` | activity + config | 真机扫码、手填 token、A/B 切换、清除；注意 `onScanned` 先 setText 再写 pendingCookie |
| 多主机 profile | `BHostStore`、`HostProfileDb`、`BHostProfile`、`SettingsActivity` 档案段、`item_profile` | config + activity + model | `BHostProfileTest`、`androidTest/.../BHostStoreInstrumentedTest`；真机新建/切换/改名/删除当前/删除非当前/删最后/杀进程重开 |
| 扫码 | `ScanActivity`、`QrLogin`、CameraScan/zxing-lite 依赖 | activity + net | 真机 PC 生成二维码（约 2 分钟有效）；失败看 403 与 204 |
| A 会话持久化 | `ConversationStore`、`Conversation`/`ConversationSummary`、`ChatViewModel` A 段、`MainActivity` A 抽屉段、`ConversationAdapter` | data + viewmodel + activity | `ConversationStoreTest`、`ConversationTest`；真机 force-stop 重开、新建/切换/重命名/删除 |

## 5. 边界

- 代码是事实源：本页只指路；包/类/方法/协议帧变化时同步更新第 2–4 节，不记流水账。
- 不记行号、不贴大段代码、不写 token/密钥/Host 内网地址；需要证据的结论写 `工作摘要.md`，踩坑写 `13_cold_lessons.md`。
- 借鉴 dsh-Go 的 `docs/architecture.md` 只限结构（要改什么 → 先读 → 验证），不抄代码/文案/品牌素材（AGPL-3.0）。
- 地图与代码冲突：先停下指出冲突，确认是代码回归还是地图过期，再改对应一侧。
- 一轮 B = 一次 follow 订阅；一轮结束 mux 关闭、Cookie 失效（token 模式）。断网/切网后点当前会话会 `resetChatState()+recreate()` 重建 transport 重连（2026-12-15 已实现），不要在本页假设长连接。
- B 历史分页：初始窗口仍是 Host `maxMessages=20` 口径（注入消息计入）；更早消息靠 `session/page` 向前翻（2026-12-22 已实现），不要与 `follow` 快照混为一谈。
- B 档案在 SQLite（`dsh.db` v1），A 会话仍 JSON 文件（等 ⑤/Room）；`connectedDebugAndroidTest` 会卸载重装 App 清空真机数据，别对用户真机原包跑（`13_cold_lessons.md` §14）。
