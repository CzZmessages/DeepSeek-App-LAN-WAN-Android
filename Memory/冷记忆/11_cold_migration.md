# 11 冷记忆 - 重构与改动台账

> 读法：先看 §0 分节目录，按需跳节；本文件不整本读。
> 状态口径：已上机验证 / 只编译过 / 未验证 / 已废弃。最近更新：2026-12-01。

## 0. 分节目录

| § | 标题 | 起始行 |
|---|---|---|
| §1 | 工程基线 | 21 |
| §2 | 改动台账 | 37 |
| §3 | 依赖与构建配置 | 57 |
| §4 | 网络与传输层（预留） | 67 |
| §5 | 数据库与资源 | 83 |
| §6 | 文档修订 | 92 |
| §7 | A/B 路线与 A 验证线 | 101 |
| §8 | 协作节奏 | 124 |
| §9 | 工具审批协议侦察 | 142 |
| §10 | 工具调用展示（tool/call） | 163 |

## 1. 工程基线

状态：已上机验证（2026-12-01 构建、装机；验收设备固定为 PLR-AL30 / Android 12 / API 31，用户主力机；工作机 M2010J19SC 暂不使用；A 真实 Key 联调通过；B 已打通首次会话读写、停止、入口按钮、旋转、切换会话、杀 App 重开历史接回、工具审批 allow/reject 与 tool/call 展示；局域网/TLS、断网重连未开始）

| 项 | 值 | 证据 |
|---|---|---|
| 包名 / applicationId | `com.czz.dsh_app` | `app/build.gradle:6`、`app/build.gradle:14` |
| 模块 | `:app` | `settings.gradle:36` |
| minSdk / targetSdk / compileSdk | 29 / 36 / 36.1 | `app/build.gradle:15-16`、`app/build.gradle:7-11` |
| Gradle | 9.5.0（wrapper） | `gradle/wrapper/gradle-wrapper.properties:4` |
| AGP | 9.2.1 | `gradle/libs.versions.toml:2` |
| JDK / Java | Java 11 | `app/build.gradle:31-32` |
| 语言 | Java（无 Kotlin 源码） | `app/src/main/java/com/czz/dsh_app/activity/MainActivity.java:1` |
| 构建命令 | `.\gradlew.bat :app:assembleDebug` | 已上机验证（BUILD SUCCESSFUL，35 tasks，2026-11-30） |
| 装机命令 | `adb install -r app\build\outputs\apk\debug\app-debug.apk` | 已上机验证（PLR-AL30，Success） |

## 2. 改动台账

| 日期 | 文件 | 行数变化 | 改了什么（为什么） | 回退方法 |
|---|---|---|---|---|
| 2026-12-01 | `chat/ApprovalRequest.java`、`chat/ApprovalDecision.java`、`chat/ChatTransport.java`、`chat/ChatUiState.java`、`chat/ChatViewModel.java`、`net/DshHostClient.java`、`net/DshHostTransport.java`、`activity/MainActivity.java`、`res/layout/activity_main.xml`、`res/values/strings.xml`、`test/net/DshApprovalProbeTest.java`、`test/net/DshHostTransportApprovalTest.java` | 新增约 600 行 | B 工具审批：`interactions=answer` + `$events` waterfall、单 pending 审批、`ChatTransport.onApproval/answerApproval`、审批卡片与允许/拒绝；A 无审批回调；真机 allow/reject/旋转通过（Why：硬验收要求工具审批） | 删除新增审批类与卡片布局/文案；`git checkout --` 上述已跟踪文件；回退到无审批 transport |
| 2026-12-01 | `chat/ChatMessage.java`、`chat/ChatTransport.java`、`chat/ChatViewModel.java`、`net/DshHostTransport.java`、`ui/MessageAdapter.java`、`res/values/strings.xml` | 约 +180 行 | B `tool/call`/`tool/result` 展示：`Role.TOOL`、`onToolCall/onToolResult`、`callId -> ToolInfo`、工具消息插在空 assistant 占位前、`MessageAdapter` 显示“工具”与参数/结果；`testOrder` 真机验证（Why：审批卡片之外，工具调用需要可见） | `git checkout --` 上述已跟踪文件；删除新增 `Role.TOOL` 使用点，恢复审批前版本 |
| 2026-11-30 | `net/DshFollowSnapshot.java`、`net/DshHostTransport.java`、`chat/ChatTransport.java`、`chat/ChatViewModel.java`、`activity/MainActivity.java` | 约 +140 行 | B 历史接回：`DshFollowSnapshot` 暴露 `raw`，`DshHostTransport.loadHistory()` 用 `followOnce(maxMessages=20)` 解析 `records[]` 的 `user/message`/`assistant/message` 文本；`ChatTransport.loadHistory()` 默认空实现（A 不受影响）；`ChatViewModel` 构造时加载；切换 B 会话前 `resetChatState()` 清 `ViewModelStore`，避免 `recreate()` 复用旧 ViewModel/transport（Why：切换会话、杀 App 重开要看到该会话历史） | `git checkout --` 上述已跟踪文件；新增的两个 B 文件回退即删；整体回退可恢复 B spike 前版本 |
| 2026-11-30 | `net/DshHostClient.java`（361 行）、`DshSessionSummary.java`（32）、`DshFollowSnapshot.java`（35）、`net/DshHostTransport.java`（397）、`config/BHostStore.java`（70）、`res/xml/network_security_config.xml`（8）、`res/layout/activity_main.xml`（137）、`activity/MainActivity.java`（392）、`values/strings.xml`、`test/net/DshHostClientTest.java`（49）、`test/net/DshHostTransportTest.java`（74） | 新增约 1,200 行；`MainActivity` 210 -> 392 | B spike：`/connect` 换 Cookie -> `/api/remote.mux` -> `session/list/follow/create/prompt/cancel`；消费 DSH `text-chunks`/`turn/end`；手机 B 配置（Host/Token/会话选择）与 `B · <title>` 状态；只放行 `127.0.0.1`/`localhost` 明文（Why：B 是验收主线，A 只做验证线） | 删除新增 B 类、`config/BHostStore.java`、`res/xml/network_security_config.xml`；`git checkout -- MainActivity.java activity_main.xml strings.xml AndroidManifest.xml` |
| 2026-11-30 | `net/DshHostClient.java:253-265`、`net/DshHostTransport.java:313-331` | +9/-2 | 修复 B 停止竞态：`postApi` 在 `synchronized` 内取 Cookie 快照，缺 Cookie 抛 `IOException`；`cancel` 捕获 `RuntimeException`；避免 `Request.Builder.header(null)` NPE（Why：cancel 与 finish/invalidateSession 并发，2026-11-30 实测 `FATAL EXCEPTION: dsh-host-transport`） | `git checkout --` 两个文件（会回到崩溃版本，不建议） |
| 2026-11-30 | `chat/` 六类、`net/DeepSeekDirectTransport.java`、`ui/MessageAdapter.java`、`layout/item_message.xml`、`layout/activity_main.xml`、`activity/MainActivity.java`、`values/strings.xml` | 新增 `chat/` 6 文件 450 行、`net/` 241 行、`ui/` 62 行、`item_message.xml` 27 行；`activity_main.xml` 127 行；`MainActivity` 210 行 | 期一底座契约 + A 直连验证线：六个 transport/state 类、SSE 解析、401/429/5xx/网络分类、EventSource 取消、纯文本消息列表与流式 TextView（Why：先验证手机端底座，B 只换 transport） | `git checkout --` 已跟踪文件；删除新增 `chat/`、`net/`、`ui/MessageAdapter.java`、`item_message.xml` |
| 2026-11-30 | `app/src/main/java/com/czz/dsh_app/chat/ChatViewModel.java` | 191 -> 199 行 | ERROR/CANCELLED 且 assistant 内容为空时移除占位消息，避免错误后残留空 "DeepSeek" 气泡 | `git checkout -- app/src/main/java/com/czz/dsh_app/chat/ChatViewModel.java` |
| 2026-11-30 | `dsh-mobile-开发计划.md` | 0 -> 23064 bytes（移入仓库根） | 开发计划从原工程外位置移入工程，A/B 路线与五期重排（Why：后续修改不再申请工作区外权限） | 删除该文件；若已提交则 `git rm` |
| 2026-11-30 | `app/build.gradle`、`gradle/libs.versions.toml`、`AndroidManifest.xml`、`config/ApiKeyStore.java`、`activity/MainActivity.java`、`layout/activity_main.xml`、`values/strings.xml` | `ApiKeyStore` +34；其余 +130/-30（`git diff --numstat`） | 期一第 1 步：补 okhttp/gson/lifecycle/recyclerview 依赖、INTERNET 权限、Key 首次启动输入与 SharedPreferences 存取（Why：流式对话前置；Key 不落代码/仓库） | `git checkout --` 已跟踪文件；删除 `config/ApiKeyStore.java` |
| 2026-11-30 | `activity/BaseActivity.java`、`activity/MainActivity.java`、`build.gradle`、`app/build.gradle` | `BaseActivity` +111/-1；`MainActivity` +82/-18；根 `build.gradle` 0/-2；`app/build.gradle` +8/-3 | Java 基线收口：钩子 `initView -> initData -> initListener -> loadData`、`getBinding()` 改 `inflateBinding()`、edge-to-edge helper、清理 Kotlin Compose 残留（Why：统一 Java 回调与生命周期顺序） | `git restore --staged --worktree` 上述文件；`BaseActivity` 为本次新增，回退即删除 |
| 2026-11-30 | `Memory/README.md` + `Memory/冷记忆/` 6 本 | 0 -> 223 行 / 7 文件 | 建立随 git 的冷记忆（长期项目，换机可续；7 个文件见 `Memory/`） | 删除 `Memory/` 整个目录 |
| 2026-11-30 | `tools/check_memory_lite.ps1` | 0 -> 132 行 | 链接/章节号/目录行号一致性检查，提交前闸门（自测见 `工作摘要.md` 2026-11-30） | 删除该脚本 |
| 2026-11-30 | `.gitignore` | +46/-18（当前行数 52） | 覆盖 Android 构建产物、签名、日志、IDE；Memory/ 不忽略（`git check-ignore -v` 可复核） | `git checkout -- .gitignore` |
| 2026-11-30 | `AGENTS.md` | 0 -> 6 行 | 会话入口与两条硬线（先读记忆、提交前跑检查；原文见 `AGENTS.md`） | 删除该文件 |
| 2026-11-30 | `local.properties` | 内容不变（仅取消跟踪） | 从 git 索引移除（本机 SDK 路径不入库；`git ls-files` 曾显示其被跟踪） | `git add local.properties` 恢复跟踪（不建议） |

## 3. 依赖与构建配置

状态：已上机验证（2026-11-30 构建成功）

- 当前依赖（`app/build.gradle:40-49`）：`activity 1.8.0`、`appcompat 1.6.1`、`constraintlayout 2.1.4`、`material 1.10.0`、`okhttp 4.12.0`（`okhttp-core` / `okhttp-sse`）、`gson 2.10.1`、`lifecycle 2.6.2`（`viewmodel` / `livedata`）、`recyclerview 1.3.2`；测试 `junit` / `espresso`。
- 版本声明：`gradle/libs.versions.toml:2-13`、`gradle/libs.versions.toml:16-28`。
- 已移除：`activity-ktx`；根 `build.gradle` 无 Kotlin Compose 插件；`app/build.gradle:34-36` 仅 `viewBinding`。
- 待补：Room 2.6+（`annotationProcessor`）留到期四/会话持久化。
- 状态：已上机验证。

## 4. 网络与传输层

状态：A 已上机验证（真实 Key 完成/流式/停止/旋转，2026-11-30）；B 已打通首次会话读写、停止、入口按钮、旋转、切换会话与杀 App 重开历史接回（同日晚）；工具审批、断网重连未开始；B 仍仅 loopback + `adb reverse`，跨网络需局域网/TLS/明文白名单

- A 直连：`app/src/main/java/com/czz/dsh_app/net/DeepSeekDirectTransport.java:1-241`，`https://api.deepseek.com/chat/completions`，`model=deepseek-chat`，`stream=true`；OkHttp connect 10s / read 5min / write 30s；SSE `choices[0].delta.content`，`[DONE]` 完成；401/403 AUTH、429 RATE_LIMIT、5xx SERVER、其余 4xx PROTOCOL、IO/超时 NETWORK；`EventSource.cancel()`。
- 上机：假 Key `sk-test-a` -> `tv_status` 显示 `API Key 无效或无权限`；系统代理指向黑洞 `10.255.255.1:8080` 时请求停在 `连接中`，点“停止” -> `已停止`；恢复网络后再次 401；横竖屏旋转消息不重复、不崩。
- 错误状态曾残留空 assistant 行，已在 `ChatViewModel.finish()` 对 ERROR/CANCELLED 且内容为空时删除，见 `app/src/main/java/com/czz/dsh_app/chat/ChatViewModel.java`。
- 真实 Key 联调（2026-11-30）：`你好`/`hello` 完成；`List ... 2000` 抓 `生成中…` + `tv_streaming` 部分 1..70；`List ... 5000` 在 4411 字符时点停止 -> `已停止`，保留部分内容 6261 字符，1s 后无增长；横竖屏 `hello` 会话 2 行不重复、不崩。Key 由用户输入，未记录/未提交。
- B（DSH Host）已实现：`net/DshHostClient.java:1-361` 负责 `/connect` 换 Cookie、`/api/session/list` unary、`/api/remote.mux` + `session/follow`；`net/DshHostTransport.java:1-486` 消费 `assistant-stream` 的 `text-chunks` 与 `turn/end`，并用 `followOnce` 回填历史；`config/BHostStore.java:1-70` 存 Host/Token/会话；不落 DeepSeek Key。协议证据见 §7。
- B 上机（2026-11-30）：`/connect` 302、`session/list` 48 条、测试会话 `transport-ok reply`（`session-539115ee-eb72-4375-9155-95b685a01b41`）；发 `hello` 收到完整回复并 `tv_status=完成`；长文请求点停止 -> `已停止`，无新文字。期间发现并修复取消竞态 NPE（见 §2 第二行）。
- 已配 `network_security_config.xml` 仅放行 `127.0.0.1`/`localhost` 明文；`MainActivity.showHostDialog()` 对 Host/Token 字段关闭 autofill（MIUI 自动保存弹窗会顶掉对话框）。
- B 入口复测：打开 Host 对话框点“启用 B”（`android:id/button1`）-> Toast `B 模式已启用`，状态行仍 `B · transport-ok reply`；横竖屏各 3 条 `tv_content`、pid 15358 不变、`tv_status=已停止`，无重复/崩。
- B 历史接回（2026-11-30）：切换 `技术验证实验室`/`Phone-b-ok confirmation` 后，状态行 `B · <title>` 与消息列表同步切换；`adb shell am force-stop` 后重开 `Phone-b-ok confirmation`，历史消息仍在，`tv_status=完成`。实现：`DshFollowSnapshot.raw` -> `records[]` 的 `user/message`/`assistant/message` 文本；`MainActivity.resetChatState()` 在 `recreate()` 前清 `ViewModelStore`（否则复用旧 ViewModel/transport）。历史加载后会 `invalidateSession`，下一轮重新 `/connect`；实测重开后发 `Reply with exactly: history-ok` 返回精确 `history-ok`，`tv_status=完成`。证据：`adb shell uiautomator dump` 的 `tv_api_key_status`/`tv_status`/`tv_content`。
- 未验证：工具审批/控制通道。
- 状态：A 的 401/停止/旋转/真实 Key 完成态/流式中间态已上机验证；B 首次读写/停止/入口按钮/旋转已验证，其余未验证。

## 5. 数据库与资源

状态：部分实现（无 DB；对话 UI 已上机验证）

- 当前无 Room 依赖与实体：`app/build.gradle:40-49`。
- 对话 UI：`app/src/main/res/layout/activity_main.xml:1-127`（标题/Key 状态/状态行/RecyclerView/流式 TextView/输入行）、`app/src/main/res/layout/item_message.xml:1-27`、`app/src/main/java/com/czz/dsh_app/ui/MessageAdapter.java:1-62`；Key 状态在 `activity_main.xml:22-41`，文案在 `values/strings.xml`。
- 计划：Room 2.6+，`annotationProcessor` 生成 DAO；DB 写入走单线程 Executor。证据：`dsh-mobile-开发计划.md` §6/§7。
- 状态：UI 已上机验证；Room 未引入。

## 6. 文档修订

状态：已入库（内容未单独验证）

- 2026-11-30：开发计划从原工程外位置移入工程根 `dsh-mobile-开发计划.md`（23064 bytes），后续改动不再申请工作区外路径。
- 2026-11-30：文档按 A/B 双路线重排：A 直连为验证线/fallback，B DSH Host Client 为验收主线；期一底座+A，期二 B，期三工具审批，期四 Room，期五工作区/传输增强。
- 证据：`dsh-mobile-开发计划.md` 顶部声明、§1.1、§3.1、§5.1、§7、§11-§13。
- 状态：文档已入库；具体条款未单独验证。

## 7. A/B 路线与 A 验证线

状态：A 已上机验证（假 Key 401、真实 Key 完成/停止/旋转）；B 首次读写/停止/入口按钮/旋转/切换会话/杀 App 重开历史接回已验证，工具审批已接入；局域网/TLS、断网重连未开始

- 主线：B = DSH Host Client（共享网页端会话/工作区/工具审批）；A = 直连 DeepSeek 的调试与验证线。
- 共用底座：`ChatTransport` / `ChatUiState` / `ChatViewModel`；A/B 只换 transport，UI 与状态机不写死 DeepSeek 字段。
- A：`DeepSeekDirectTransport`，见 §4；真实 Key 的完成态、流式中间态、停止、旋转已验证。
- B：`/connect?token=...` 换签名 Cookie -> `/api/remote.mux` WebSocket -> `session/list/follow/create/prompt/cancel`；不落 DeepSeek Key；开发期 `adb reverse tcp:3080 tcp:3080`。手机入口：`BHostStore` + `showHostDialog()`，状态行 `B · <title>`。
- B 协议实测：`session/list` 用 `args._request`，`session/create/prompt/follow` 用 `args.request`；`session/follow` 帧 `snapshot`/`event`/`assistant-stream`；`assistant-stream.frame.type=chunk` 的 `text-chunks.texts[]` 拼增量，`turn/end` 且 `reason.kind=completed` 完成；`maxMessages=1` 仍可能 3 条 message-aligned record。
- 证据：`app/src/main/java/com/czz/dsh_app/net/DeepSeekDirectTransport.java:1-241`、`app/src/main/java/com/czz/dsh_app/net/DshHostClient.java:1-361`、`app/src/main/java/com/czz/dsh_app/net/DshHostTransport.java:1-486`、`app/src/main/java/com/czz/dsh_app/chat/ChatTransport.java:1-39`、`dsh-mobile-开发计划.md` §3.1/§5.1/§7。
- 状态：A 的假 Key 401、真实 Key 完成态、流式中途停止、旋转已验证；B 首次 `hello` 完成、停止、入口按钮、旋转、切换会话、杀 App 重开历史接回已验证；工具审批协议已侦察，transport allow/reject 与正式审批卡片已接入并在真机验证 allow/reject/旋转（2026-12-01）；B 的 `tool/call`/`tool/result` 已在真机显示为“工具”消息（2026-12-01）；局域网/TLS、断网重连未做。

### 架构语义与换主机边界（2026-11-30 确认）

- B = Host 为主：手机会话、模型选择、agent preset、工作目录、工具/插件、权限都在 Host；手机只发 `session/prompt`、收 `session/follow` 事件并渲染，不做本地工具调用。证据：`app/src/main/java/com/czz/dsh_app/net/DshHostTransport.java:25-28`、`:272`。
- A = 裸 API 客户端：只发 `model=deepseek-chat` + `stream=true` + `messages`，没有 Host 会话/工具/插件/工作区；不是 DeepSeek 网页版。证据：`app/src/main/java/com/czz/dsh_app/net/DeepSeekDirectTransport.java:176-195`。
- 缓存/插件：会话上下文、工具结果、工作区状态在 Host；是否命中模型侧 prompt cache 由 Host 请求决定；手机本地消息只是显示副本。
- 运行时选择：`MainActivity.initData()` 用 `hostMode = hostStore.isReady()`；`createTransport()` 在 `hostMode` 为 true 时返回 `DshHostTransport`，否则返回 `DeepSeekDirectTransport`；没有显式 A/B 开关，B 配置存在即优先，且 B 连不上不会自动回退 A。证据：`app/src/main/java/com/czz/dsh_app/activity/MainActivity.java:70`、`:81-88`。
- 换主机流程（当前可用，单套配置）：`DSH Host` -> 清除 B 配置 -> 填新 Host/Token -> 加载会话 -> 选会话 -> 启用 B。清除后 `hostMode=false`，保存后 `hostMode=true` 并 `recreate()`。证据：`MainActivity.java:294-318`。
- 换主机注意：只改 Host/Token 不重新加载并选会话，会把旧 `pendingSessionId` 存到新 Host；Token 是 `dsh web` 进程级，重启即失效。
- 当前跨机限制：`network_security_config.xml` 只放行 `127.0.0.1`/`localhost` 明文；B 仍依赖 `adb reverse`，换到家里/公司网络前需局域网可达 + 明文白名单或 TLS。
- 当前未做：工具调用参数/结果展示（待做）、网络中断续接、多主机 profile 一键切换、完整历史分页（当前 `loadHistory()` 只取 `maxMessages=20`）。

## 8. 协作节奏

状态：已确认（用户 2026-11-30 明确要求；未冻结开发权限，只约定推进方式；2026-12-01 补充敏感操作先问、防死亡螺旋、工作方式偏好）

- 工作方式偏好（用户 2026-12-01）：鼓励我主动提出问题、一起攻坚；不接受隐瞒问题或模棱两可。卡住/不确定/犯错要第一时间上报，宁可停下说清楚也不硬撑；拿不到证据就直说拿不到，不凭“应该没问题”下结论。
- 敏感操作先问：`dsh web` 重启由用户手动执行，我不得代办；重启服务、改监听地址/防火墙、清 App 数据、轮换 token、动工作区外文件、push/改历史等，一律先问用户、得到明确同意再做。
- 防死亡螺旋：写功能或排查问题时，同一错误连续出现 3 次（含换写法仍报同一处错误），立即停下，向用户报原始报错、已试过的改法与结果、当前假设；可请用户一起排查，不继续试。改思路后重新计数。
- 一次只做一个小步；每步单独验收，不一口气铺开。
- 先说明再动手：改哪些文件、不改哪些、验收标准是什么，用户确认后再写。
- 先侦察再实现：协议、事件形状没弄清之前，不猜着写 UI。
- 每步完成就停，等用户验证或回话，不自动接着做下一步。
- 不顺手重构，不提前做后面的功能；发现依赖或坑先停下来讲清楚。
- 主线闸门与旁支停车场（2026-12-01 用户确认，交由我主动执行）：
  - 每步开始先说一行：`当前主线：____ / 完成标准：____ / 明确不做：____`。
  - 遇到新问题或 bug，先判断“是否阻塞当前验收”：不阻塞就记入“旁支停车场”（现象与证据、影响、为什么现在不修、回来条件），继续主线；阻塞就明确宣布“主线切换”，记录原主线，处理完再回来。
  - 15 分钟内无法定位、且不影响验收的旁支，不顺手修；发现被带偏时，我只提醒一句“这看起来是旁支，先记下？”，由用户决定，不抢方向盘。
  - 旁支停车场位置：`Memory/冷记忆/跨天待办.md` 的“旁支停车场”节。

## 9. 工具审批协议侦察

状态：协议已打通；正式审批卡片已接入，A 无审批回调，B 收到 `approval/request` 显示卡片，允许/拒绝都真机验证（2026-12-01）；无持久授权。

- 审批是 Agent-scoped Remote Event **waterfall**，不是 `session/control` 的普通 RPC。`ctx.approval.request` 必须在 open turn 内调用；结果闭集 `allowed-once|rejected|cancelled|unavailable`，只有 `allowed-once` 放行，其余 fail closed。证据：`docs/subsystems/approval.md:21-29`。
- 客户端必须用 `/connect?token=...&interactions=answer` 换 Cookie；`interactions=none` 收不到 `approval/request`（`remote.$on` 会抛 `interactions=answer`）。证据：`packages/api/gateway/tests/authenticated-node.client.spec.ts:41`。
- 审批走 mux 上的独立逻辑流 `$events`：`{"type":"open","streamId":"...","endpoint":"$events","payload":{"args":{}}}`；首帧 `ready` 带 `clientId` 与 `host.home`。
- 下行审批帧：`{"type":"item","streamId":"...","value":{"type":"waterfall","event":"approval/request","eventId":"...","agentId":"...","request":{...}}}`；`request` 不含 `agent`/`signal`，只带 `toolName`、可选 `callId`、`reason`、`displayReason`，**不含工具参数**。
- 回传：`POST /api/$events/result`，body `{"type":"client-request","rpcId":"...","method":"$events/result","payload":{"args":{"clientId":"...","eventId":"...","outcome":{"kind":"result","value":"allowed-once"}}}}`；拒绝用 `value:"rejected"`，委托 Host 原链用 `{kind:"next"}`。
- 工具参数从 `session/follow` 的 `tool/call` 事件取，按 `callId` 关联；不要把 `approval/request` 当 tool call。
- 只有一次性授权，没有 always allow；pending 是进程内状态，重连不重放；`ask` 无 answerer 即 `unavailable`，`never` 在 waterfall 之前直接 `rejected`。
- 触发路径：`workspace-write` 预设 + 工具升级；`pwsh` 的 `sandbox_permissions` + `justification` 会走 `ctx.approval`（`packages/shell/tool-pwsh/src/index.ts:274-293`、`:551-552`）。`permissionPresets/set` 的请求是 `{sessionId,preset}`；`workspace-write` 通常 `ask`，`danger-full-access` 为 `never`。
- 2026-12-01 live 探针：`DshHostClient` 新增 `setPermissionPreset()`/`answerApproval()`；临时 `app/src/test/java/com/czz/dsh_app/net/DshApprovalLiveTest.java` 在 `DSH_TOKEN` 存在时创建隔离会话、切 `workspace-write`、让 pwsh 请求升级；收到 `approval eventId=a421b7e6-eb4d-4c05-b8c2-29d183dea527 toolName=pwsh callId=call_00_JYbQU8oYIb4kWtdlV1yT6588 reason=escalate sandbox to danger-full-access: approval probe`，回 `allowed-once` 被接受。会话 `session-263b4cff-a5c2-4d23-94e6-ba2398a3fd9d`。第二次跑在 `answerApproval()` 校验 `$events/result.result.ok` 后仍 `tests=1 skipped=0 failures=0`（会话 `session-afad566f-00cc-4951-841c-a040ae661a98`），确认回传 HTTP 成功且 RPC 成功。
- 2026-12-01 App B transport 接入：`DshHostTransport` 每轮 `connect("answer")`，在同一 mux 上同时开 `session/follow` 与 `$events`；`$events ready` 存 `clientId`；`waterfall` 解析为 `ApprovalRequest` 后回调 `Listener.onApproval`，不再自动放行。`answerApproval(eventId, decision)` 回 `allowed-once`/`rejected`；同一时刻只接受一个 pending approval。
- 2026-12-01 审批卡片：`ChatTransport` 增加 `Listener.onApproval` 与 `answerApproval` 默认方法；`ApprovalRequest`/`ApprovalDecision` 新模型；`ChatUiState.pendingApproval`/`canAnswerApproval`；`ChatViewModel.answerApproval` 清卡并回传；`MainActivity` 在消息列表与输入框之间显示“工具 + displayReason + 拒绝/允许一次”，A 直连不显示。布局踩坑：卡片同时加 top/bottom 约束且 wrap_content 会横跨整个可用高度并把 RecyclerView 压成 0；只保留 bottom_toTopOf(input_row) 后正常。
- 2026-12-01 真机验收：allow 卡片 -> `approval-ok`、`tv_status=完成`；reject 卡片 -> 工具未执行（目标文件未创建）、turn 正常收束；卡片显示时旋转不丢。集成测试 `DshHostTransportApprovalTest` 改为由 Listener 回传 `ALLOW_ONCE`/`REJECT`（不再依赖临时闸门），`tests=2 skipped=0 failures=0`。
- 踩坑：`displayReason` 是本地化对象（`{"en":...,"zh":...}`），不是字符串；直接 `getAsString()` 抛 `UnsupportedOperationException: JsonObject`。解析时要取 `zh`/`en`。证据：`DshHostTransport.stringField()`。
- 本地 JVM 测试不能直接调 `android.util.Log`；`debug()` 先 `System.out.println`，再 try/catch `Log.i`，否则单测报 `Method i in android.util.Log not mocked`。
- 未做：审批历史、always allow、多审批队列；这些不是本次最小卡片范围。
- 证据：`packages/api/gateway/src/stream-protocol.ts:7-16`、`:33-71`、`:234-315`；`packages/api/gateway/src/client/remote-events.ts:132-136`、`:265-314`；`packages/client/ui-approval/src/client/index.ts:107-109`；`packages/api/remotes/src/remote-events.ts:29`。

## 10. 工具调用展示（tool/call）

状态：2026-12-01 已在 `testOrder` 真机验证；B 显示“工具”消息，A 不显示；历史消息里的工具调用尚未回填。

- 事件顺序：`assistant/message`（content 含 `tool-call`）-> `tool/call` -> `job/registered` -> `job/settled` -> `tool/result` -> `step/end` -> 下一步 `assistant/message` -> `turn/end`。
- `tool/call.data`：`callId`、`name`、`arguments`（JSON 字符串，如 `{"command":"Get-Date","description":"..."}`）。
- `tool/result.data.message`：`toolCallId`、`source.callId`、`content[].text`、`isError`；`data.meta.cwd`、`sourceEventSeqs` 可留作调试。
- 实现：`ChatMessage.Role.TOOL`；`ChatTransport.Listener.onToolCall/onToolResult` 默认空实现；`ChatViewModel` 维护 `callId -> ToolInfo(name,arguments)`，工具消息以 `streaming=false` 插入；若最后一条 assistant 还是空占位，工具消息插在它前面，保证“工具 -> 最终回答”的顺序；`onDelta` 从后往前找最后一条 ASSISTANT，不假设最后一条是 assistant；`finish` 只收尾最后一条 ASSISTANT。
- 展示：`MessageAdapter` 对 TOOL 显示 `message_tool`（“工具”）；内容形如 `pwsh · 成功\n参数：Get-Date\n结果：...`；运行中为 `pwsh · 运行中`。
- 未做：历史 snapshot 里的 `tool/call` 回填、失败/多工具并发状态、`job/settled` 细状态、工具参数完整查看。
- 证据：`app/src/main/java/com/czz/dsh_app/chat/ChatMessage.java`、`ChatTransport.java`、`ChatViewModel.java`、`app/src/main/java/com/czz/dsh_app/net/DshHostTransport.java`、`app/src/main/java/com/czz/dsh_app/ui/MessageAdapter.java`。
