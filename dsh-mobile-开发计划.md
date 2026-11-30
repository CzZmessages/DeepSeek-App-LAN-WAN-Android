# DSH Mobile 个人客户端 — 开发计划

> 定位：**给自己用的个人工具**，不是产品。目标是把自己擅长的传输层做进去，替换掉社区客户端只能依赖第三方隧道的那一环。
> 记录时间：2026-11-25　｜　修订：2026-11-30（语言锁定 **Java**，移除 Kotlin / 协程 / Flow / Compose 相关表述）　｜　约束：不改动任何既有项目；新代码独立目录。
> 路线（2026-11-30）：**A 直连 DeepSeek = 验证线；B DSH Host Client = 验收主线**。A 只验证手机端底座，不作为最终形态。

---

## 0. 技术栈与工程基线（与现有工程一致）

- 工程：`D:\DeepSeek-App-LAN-WAN-Android`（独立目录，空工程已建）
- 包名 / 模块：`com.czz.dsh_app` / `:app`
- 当前模板：Groovy Gradle + `MainActivity`（`EdgeToEdge` + `findViewById`）+ Material3 主题 + ViewBinding 开关

| 项 | 选择 | 说明 |
|---|---|---|
| 语言 | **Java 11** | `sourceCompatibility/targetCompatibility = VERSION_11`；不用 Kotlin，无协程、无 Flow、无 kapt/ksp |
| 构建 | Gradle 9.5.0（wrapper）+ AGP 9.2.1，Groovy DSL | `compileSdk { version = release(36) { minorApiLevel = 1 } }` 新 DSL |
| SDK | minSdk 29 / targetSdk 36 / compileSdk 36.1 | 覆盖 Android 10+ |
| UI | XML + ViewBinding + Material3（`Theme.Material3.DayNight.NoActionBar`） | 不引入 Compose |
| 架构 | Activity/Fragment → ViewModel + LiveData → Repository → Transport | UI 只 observe `UiState` |
| 异步 | `ExecutorService` + `Handler(Looper.getMainLooper())` + `LiveData` | 网络/DB 在后台，UI 更新回主线程 |
| 网络 | OkHttp 4.12 + okhttp-sse | SSE 用 `EventSource` + `EventSourceListener` |
| JSON | Gson 2.10+ | 协议 payload 第一版用 JSON |
| 持久化 | Room 2.6+，`annotationProcessor` | 不使用 kapt/ksp |
| 测试 | JUnit4 + Espresso | 沿用模板 |

### 0.1 模板残留清理（动手前第一件事）

1. 根 `build.gradle` 的 `org.jetbrains.kotlin.plugin.compose` 插件 → 删除（纯 Java 工程不需要 Kotlin 插件）
2. `app/build.gradle` 的 `buildFeatures { compose true }` → 改为 `compose false`（或直接删除该行）
3. `gradle/libs.versions.toml` 的 `activity-ktx` → 换成 `androidx.activity:activity`（Java 不需要 ktx 扩展）
4. 按第 15 节补齐 `okhttp`、`okhttp-sse`、`lifecycle-viewmodel`、`lifecycle-livedata`、`room`、`gson`

---

## 1. 目标与硬验收线

### 1.1 唯一硬验收线（达到即停止扩张，进入使用期）

> 手机上：打开某个工作区的会话 → 发一句话 → 看到逐字流式输出 → 同意一次工具调用 → 断网重连后能接着看。

> 这条验收只由 **B（DSH Host Client）** 满足；A 直连 DeepSeek 只验证手机端底座，不改变验收线。

达到这一条即为「可用工具」。**在此之前所有打磨都是逃避。**

### 1.2 明确不做的事

- 不做产品化：不上架、不做多用户、不做权限体系
- 不做 iOS / 桌面端
- 不做主题、动画、精细交互打磨
- 不做插件市场、在线升级、崩溃上报
- 不做多 host 管理

---

## 2. 范围三分（现在就写死，防止项目膨胀）

### 第一层：一次性成本（做完就有）

- 传输协议帧格式、版本化
- 局域网发现（NSD/mDNS）+ 配对（二维码/token）
- TLS 自签 + pinning
- 事件流 + seq/ack + replay 窗口
- KV/DB 持久化、UI 骨架

### 第二层：移动端长尾（遇到一个补一个，不提前做）

- 切网（WiFi ↔ 蜂窝）恢复
- 后台被杀、锁屏回来、息屏断流
- 通知 / 前台服务保活
- 电量与流量（心跳与长连接的代价）
- 多设备同时连一个 host
- host 重启后会话的「空洞」

### 第三层：永不主动做

- 公网穿透 / UDP 打洞 / 自建中继（除非穿墙成为刚需）
- 多租户、账号体系、设备管理面板
- 主题系统、动效、无障碍全量适配
- 自研 UI 框架

---

## 3. 总体架构

```
┌─────────────────────────────────────────┐
│  UI (Activity/Fragment + ViewBinding)   │
│  只订阅 UiState，不认识流与连接           │
├─────────────────────────────────────────┤
│  ViewModel（LiveData<UiState> / 状态机） │
├─────────────────────────────────────────┤
│  Repository（会话、裁剪、重试、replay）    │
├─────────────────────────────────────────┤
│  Transport（NSD + TCP + TLS + 帧编解码）  │
├─────────────────────────────────────────┤
│  DSH Host API（session / workspace）      │
└─────────────────────────────────────────┘
```

原则：**Transport 对 Repository 只暴露回调接口，Repository 对 ViewModel 只暴露 `LiveData` / 状态回调**；断流、replay、重连全部封装在 Repository 之下，UI 层无感知。

Java 下没有 Flow / 协程，所有异步边界统一用「回调 + `ExecutorService` + `Handler`」表达，取消语义显式：`Call.cancel()`、`Future.cancel(true)`、`AtomicBoolean` 闸门。

### 3.1 双路线与底座契约（2026-11-30 定稿）

- **A 验证线**：`DeepSeekDirectTransport` → DeepSeek API，只验证手机端 UI、流式、取消、旋转、生命周期；不接 DSH 会话，不参与硬验收。
- **B 主线**：`DshHostTransport` → DSH Host 的 `/connect` + `/api/remote.mux` + `session.*`；手机不保存 DeepSeek Key，复用 Host 的会话与工作区。
- 两者都实现同一个 `ChatTransport`；ViewModel 只依赖 `ChatUiState`，不认识 SSE、mux、session 事件。
- 底座契约先于 A/B 实现：`ChatTransport`、`ChatRequest`、`ChatMessage`、`ChatError`、`ChatUiState`、`ChatViewModel`。
- A 可以先用假 Key 做 UI 验证；真实 Key 只在 A 的真流式联调时手工输入，不写代码、不提交。

---

## 4. 传输层设计

### 4.1 局域网发现与配对

1. Host 端注册 NSD 服务（`_dsh-mobile._tcp`），TXT 带 `proto=1`、`hostId`
2. 手机扫描到服务 → 显示配对卡片
3. 配对：Host 生成一次性 token（有效期 120s，一次性），二维码编码 `host:port#token` 或加密的 JSON
4. 交换会话密钥：TLS 自签 + 首次连接 pin 证书指纹（TOFU），之后指纹不符直接拒绝

> 不改 DSH 本体：Host 侧可用独立 sidecar / 启动脚本注册 NSD；客户端同时保留「手动输入 IP:port」兜底，避免发现环节卡住主流程。

### 4.2 帧格式（二进制，长度前缀）

```
[4B magic][1B version][1B type][8B seq][4B len][payload]
```

- `version` 不匹配 → 直接拒绝，不做兼容猜测
- `type`：HELLO / AUTH / SESSION_EVENT / TOOL_APPROVAL / HEARTBEAT / ACK / ERROR
- payload 第一版用 Gson + JSON（帧头已带 `type` / `len`，后期可无痛替换为 protobuf-javalite 或 flatbuffers）
- 编解码用 `ByteBuffer`（大端）；`len` 上限 1 MB，超限直接断开（防畸形包）

### 4.3 心跳与断流

- 心跳由 `ScheduledExecutorService` 每 15s 发一帧（可配置），3 次无 ACK 判定断链
- 断链后指数退避重连：1s → 2s → 4s → 8s，上限 30s，带随机抖动
- 重连时发送 `lastSeq`（`AtomicLong`），Host 侧校验后从窗口内 replay

### 4.4 Replay 窗口

- Host 为每个会话保留最近 N 条事件（建议 500 条 或 5 分钟，取小者）
- `lastSeq` 落在窗口内 → 增量 replay；落在窗口外 → 通知客户端拉全量快照
- **这条决定了移动端体验是「能用」还是「要能用」**

### 4.5 公网（第二版，暂不做）

预留：rendezvous + NAT 类型探测 + 中继兜底。第一版完全不做，否则项目从「练手」变「运维」。

---

## 5. 与 DSH 对接

- **接官方 Host API**：`api/session-controller`、`api/workspace-controller`、`api/gateway`
- **不要逆向 Web 前端协议**，否则 DSH 一升级客户端就崩
- Host 端（DSH 本体）不改动：本工程只写 Android 客户端；REST 与 SSE 都走 OkHttp（普通请求与长连接可分两个 `OkHttpClient`，超时策略不同）
- 握手第一帧带 `protocolVersion` + 客户端版本 + 能力位（capabilities）
- 云端/本地不需要额外账号体系；认证只认配对 token + 证书 pinning

### 5.1 B 主线：DSH Host API 接入（2026-11-30 查证）

- 认证：`GET /connect?token=...&interactions=answer|none` 校验启动 token，返回 302 + 签名 API Cookie；之后 HTTP 与 WebSocket 都带该 Cookie。
- 调用：一元调用走 `POST /api`；流走 `/api/remote.mux` WebSocket；会话用 `session/list`、`session/create`、`session/prompt`、`session/events`、`session/follow`、`session/control`。
- 协同：网页端与手机连同一 Host、同一 `sessionId`，即可看到同一会话与同一条流；双端同时操作要有主控/只读区分。
- 约束：这是 DSH 内部的 Typert 生成协议，不是稳定公开 SDK，升级要适配；每个 API Peer 只允许一条 mux socket，重复连接 409；`dsh web --host 0.0.0.0` 不支持，局域网需 `trustedHosts`/TLS。
- 开发期先用 `adb reverse tcp:3080 tcp:3080` 让手机访问 `127.0.0.1:3080`，不改 Host 监听、防火墙或路由器。
- B 模式手机端不保存 DeepSeek Key；Key 留在 Host。A 的 Key 界面保留为“直连调试模式”。

---

## 6. 客户端分层要点

| 层 | 职责 | 关键约束 |
|---|---|---|
| `DeepSeekApi` | OkHttp + `okhttp-sse` → 回调 `ChatCallback` | 禁止 `ResponseBody.string()`；readTimeout 长、connectTimeout 短；返回 `Call` 供取消 |
| `ChatRepository` | 会话管理 / 上下文裁剪 / 前缀稳定 / 重试 | 只在此层做退避与幂等判断；`Call.cancel()` 贯穿 |
| `Room` | 会话与消息持久化、`usage` 落库 | `annotationProcessor` 生成 DAO；写入走单线程 `ExecutorService` |
| `ViewModel` | 暴露 `LiveData<UiState>`：partial / reasoning / done / error | 不持有连接；`onCleared()` 统一取消 |
| `ExecutorService` / `Handler` | 网络回调、DB 写入、心跳定时 | 不在 UI 线程做 IO；UI 更新回主线程 |

### 6.1 线程与取消约定（Java 版）

1. **网络**：OkHttp 自带 dispatcher；SSE 的 `EventSourceListener` 回调在 OkHttp 线程，统一 `Handler.post` 回主线程。
2. **DB**：`Executors.newSingleThreadExecutor()`，所有 DAO 调用串行；Room 默认禁止主线程查询。
3. **定时**：心跳 / 退避重连用 `ScheduledExecutorService`，随 Repository 生命周期 `shutdownNow()`。
4. **取消**：`Call.cancel()` + `Future.cancel(true)` + `AtomicBoolean closed` 三重闸门；`close()` 必须幂等。
5. **生命周期**：ViewModel 持有 Repository；Activity 只 `observe`，不直接持有 `Call` / `Socket`。
6. **逐字渲染**：不要用 `LiveData.postValue()`（会合并中间值），用主线程 `Handler` 逐条投递或直接 `setValue`；落库与计费在回调线程完成，不依赖 UI。

**UI 风格决定**：外壳用 XML + `BaseActivity<VB extends ViewBinding>`（Java 泛型），ViewBinding 生成 `ActivityMainBinding`；动态部件（预览、扫描、图表）抽自定义 View。不引入 Compose，`buildFeatures.compose` 保持关闭。

---

## 7. 分期计划

### 7.0 执行顺序（2026-11-30 修正）

1. 期一：底座 + A 验证线
2. 期二：B 主线打通 DSH Host（优先）
3. 期三：工具调用与审批（B）
4. 期四：持久化与上下文（Room，B 之后）
5. 期五：工作区、委派与传输增强

> 原“期五：手机作为 DSH 客户端”提前到期一之后；原“期二/三/四”顺延为 B 主线的增强。A 验证线不改变硬验收。

### 期一：底座 + A 验证线（当前）

- 交付：手机端可输入、流式显示、停止、旋转不崩的 A 验证 App；`ChatTransport` 契约与状态模型完成。
- 内容：`ChatTransport` / `ChatRequest` / `ChatMessage` / `ChatError` / `ChatUiState` / `ChatViewModel`；`DeepSeekDirectTransport` 用 `okhttp-sse`；错误分类；取消。
- 学习点：流式协议、线程与生命周期、取消语义。
- 完成标准：编译安装；流式逐段出现；停止后 1s 内无新文字；旋转不重复不崩。**不作为最终验收。**

### 期二：B 主线打通 DSH Host

- 交付：手机连自己电脑上的 DSH，打开工作区会话、发一句话、看到流式输出、断线后能接着看。
- 内容：`/connect` 换 Cookie；`/api/remote.mux` 建连；`session/list`、`session/follow`、`session/prompt`；`DshHostTransport`；事件映射到 `ChatUiState`；复用 Host 的 Key 与会话。
- 约束：先用 `adb reverse`；内部 Typert 协议要留版本适配层；双端同时操作先做只读/主控区分。
- 学习点：Remote 协议、Cookie/Peer、会话事件流、重连。

### 期三：工具调用与审批（B）

- 交付：能看到工具调用、同意/拒绝、结果回填。
- 内容：DSH `session` 事件里的 tool 事件；审批通道；循环上限；错误回喂。
- 学习点：agent loop 是带状态机的 while 循环。

### 期四：持久化与上下文（Room）

- 交付：本地缓存、多轮上下文、成本面板（可选）。
- 内容：Room `annotationProcessor`；会话/消息/usage 落库；上下文裁剪；A/B 共用。
- 学习点：上下文不是越长越好，命中率是真实变量。

### 期五：工作区、委派与传输增强

- 交付：工作区/子任务/审批卡片；必要时再上 NSD/TLS/replay 自研传输。
- 内容：工作区与冷记忆文件；子任务分发；B 的会话同步；自研传输只在 DSH Remote 不满足时启用。
- 学习点：编排难在上下文隔离与验收，不在并发。

---

## 8. 已知坑清单

### 流式（OkHttp / Java）

1. `ResponseBody.string()` 会把整个流缓存住 → 用 `BufferedSource.readUtf8Line()` 或 `okhttp-sse`
2. SSE 行格式 `data: {...}`，结束标记 `data: [DONE]`（非法 JSON，必须先特判）
3. `readTimeout` 按「整个回答最长多久」设，`connectTimeout` 设短
4. 取消必须贯穿：离开会话 / Activity 销毁即 `Call.cancel()`，否则漏电 + 计费；ViewModel `onCleared()` 兜底
5. 移动网络会掐长连接（NAT/网关几十秒无数据）→ 必须做续接
6. `ResponseBody` 必须 close（try-with-resources）；`EventSource` 关闭后回调仍可能到达 → 闸门挡掉

### 并发与生命周期（Java）

1. `LiveData.postValue()` 会合并连续值 → 逐字渲染用主线程 `setValue` / `Handler`；落库与 usage 不依赖 UI 回调
2. Room DAO 默认禁止主线程调用 → 单线程 Executor 串行写
3. `ExecutorService` 忘记 `shutdown()` → 线程泄漏；`ScheduledExecutorService` 同理
4. 回调里直接操作 View 要判 `isFinishing()` / `isDestroyed()`；优先通过 LiveData 更新
5. OkHttp 4.x 会传递 `kotlin-stdlib`（库依赖，不是源码语言）；不要因此启用 Kotlin 插件

### 错误分类

| 状态码 | 处置 |
|---|---|
| 400 | 不重试，直接暴露 |
| 401/403 | 提示配置 |
| 429 | 指数退避 + 读 `Retry-After` |
| 500/502/503 | 退避重试 2~3 次 |
| 网络异常 | 区分「未发出」和「已发出」，后者重试有重复风险 |

### 模型侧

- `deepseek-reasoner` 返回 `reasoning_content`，**不能原样回传 messages**（会 400）
- 多轮时固定前缀可命中上下文缓存，命中价约为未命中的 1/10
- 计费以响应里的 `usage` 为准，不本地估算

### 安全

- 密钥不要硬编码进 APK（可反编译提取）；自用可接受，长期用中转
- 第三方客户端项目里注意数据面（key、工作区路径、会话内容）

---

## 9. DeepSeek API 速查

- Base：`https://api.deepseek.com`（`/v1` 仅为 OpenAI SDK 兼容）
- 对话：`POST /chat/completions`，鉴权 `Authorization: Bearer <key>`
- 模型：`deepseek-chat`（通用）、`deepseek-reasoner`（推理）
- 其他：`POST /beta/chat/completions`（prefix 续写）、`POST /beta/completions`（FIM 代码补全）、`GET /user/balance`
- 流式：`stream: true` → `text/event-stream`，逐行 `data:`
- SSE 解析：`data: {...}` 逐行；`data: [DONE]` 结束（非 JSON，先特判）

---

## 10. 参考源码（只读三块，不读 UI）

| 项目 | 读什么 |
|---|---|
| [dsh-mobile (npm)](https://www.npmjs.com/package/dsh-mobile) | 配对流程、通道配置、SSE 限制 |
| [dsh-android-app](https://dshbase.com/zh/plugins/dsh-android-app/) | 会话同步、工作区/文件访问、审批交互 |
| [kelai141 / YOYOFeelings 安卓壳](https://github.com/YOYOFeelings/DeepSeek-Harness-Android) | 引擎保活、运行时封装 |
| [kai6666666/deepseek-harness](https://github.com/kai6666666/deepseek-harness) | 手机内跑完整引擎的取舍 |
| [woaiys3 的 APK](https://github.com/woaiys3/deepseek-harness-android-app) | 设备操作能力的接口设计 |
| [dsh-Go](https://github.com/ccch1mneyeyy/dsh-Go) | 移动端会话 UI 与远程插件配合 |

> 这些项目多为 Kotlin / TypeScript 实现：只读协议与重连逻辑，语言不照搬。

**重点读三处**：

1. 配对与信任（token 生命周期、TLS pinning、重放防护）
2. 事件与重连（有无 seq、断流补数据、UI 状态机）
3. 会话同步（host 重启后的空洞处理）

---

## 11. 待办分栏（随做随勾）

### 第一层（做）

- [x] 工程基线：清理 Kotlin/Compose 残留 + 补齐 Java 依赖
- [ ] 底座契约：`ChatTransport` / `ChatRequest` / `ChatMessage` / `ChatError` / `ChatUiState` / `ChatViewModel`
- [ ] A 验证线：`DeepSeekDirectTransport`（okhttp-sse）+ 最小流式 UI
- [ ] B spike：`/connect` Cookie + `/api/remote.mux` + `session.list`
- [ ] B 主线：session 列表 / 打开 / 发消息 / 流式 / 断线续看
- [ ] 工具调用与审批（B）
- [ ] Room 持久化 + usage 成本面板
- [ ] 自研传输增强（NSD / TLS / replay，仅在 B 不够时）

### 第二层（遇到再补）

- [ ] 切网恢复
- [ ] 后台保活与锁屏恢复
- [ ] host 重启空洞
- [ ] 多设备连接

### 永不做（除非需求改变）

- 公网隧穿 / 打洞 / 中继
- 多 host / 多用户
- iOS / 桌面
- 上架与运营

---

## 12. 第一晚动手清单（30 分钟内可完成）

> 这是 **A 验证线** 的旧清单，只用于快速验证「模型能流式」；底座契约与 B spike 以第 7 节为准。

1. 工程已建（AGP 9.2.1 / Gradle 9.5 / Java 11 / minSdk 29 / ViewBinding）：按第 0.1 节清掉 3 处模板残留，按第 15 节补依赖
2. 写 `DeepSeekApi.chat(List<Message> messages, ChatCallback cb): Call`，先只支持 `stream: true`；`ChatCallback` 定义 `onChunk` / `onDone` / `onError`，回调切主线程
3. 最小界面：`activity_main.xml` 已有 ConstraintLayout 骨架 → 输入框 + 输出 TextView + 发送按钮，ViewBinding 绑定，验证「逐字出现」
4. 造三个错误验证：`[DONE]` 特判、中途取消（`Call.cancel()` + 闸门）、429 退避（读 `Retry-After`）
5. 到此为止，不碰传输层——先把「模型能流式」这件事跑通

---

## 13. 决策记录

| 决策 | 理由 |
|---|---|
| 语言锁定 Java 11，不引入 Kotlin / 协程 | 与工程模板一致、个人维护成本低；异步用 `ExecutorService` + `Handler` + `LiveData` 替代 |
| 流式用回调而非 Flow | Java 没有 Flow / 协程；回调 + 主线程 `Handler` 足够，取消语义更显式 |
| 协议 payload 先用 JSON（Gson） | 先跑通闭环；帧头 `type` / `len` 已为 protobuf-lite 预留 |
| Room 用 `annotationProcessor` | 不引入 kapt/ksp，保持纯 Java 构建 |
| 先局域网，不做公网 | 公网隧穿是完整服务器工程，会把练手变运维 |
| 协议第一帧带版本 | 省下的事三个月后变调试噩梦 |
| 接官方 Host API，不逆向前端 | DSH 升级不炸 |
| UI 用 XML + ViewBinding，不引入 Compose | 与既有习惯一致，动态部件抽自定义 View 即可 |
| 传输层对上层只暴露回调 / LiveData | 断流/重连/replay 不外泄到 UI |
| 参考社区项目只读协议与重连，不读 UI | UI 风格无借鉴价值，协议决策才是关键 |
| A 只做验证、B 才是验收主线 | 直连 API 不共享 DSH 会话/工作区，满足不了硬验收；B 才是目标形态 |
| A/B 共用 `ChatTransport` + `ChatUiState` | 让手机端 UI/状态机不被某一家协议绑死，接 B 时不重写 |
| B 首版复用 DSH Remote（`/connect` + mux） | 最快到达“两端同会话”；内部 Typert 有升级风险，故留版本适配层，不先自研帧 |
| 手机端 Key 只用于 A 调试 | B 的 Key 留在 Host，手机不落第二份密钥 |

---

## 14. 验收与停止

- 达到第 1.1 节的硬验收线 → 停止新增功能，进入日常使用
- 使用期只做「遇到一次记录一次」的长尾修复，不开新模块
- 若业余投入超出预期（约 1~2 周），允许直接退回使用现成客户端——这是正常判断，不是失败

---

## 15. 附录：依赖与版本（`gradle/libs.versions.toml`）

```toml
[versions]
okhttp = "4.12.0"
gson = "2.10.1"
lifecycle = "2.6.2"
activity = "1.8.0"
recyclerview = "1.3.2"
room = "2.6.1" # 期四再启用，当前未加入

[libraries]
okhttp = { group = "com.squareup.okhttp3", name = "okhttp", version.ref = "okhttp" }
okhttp-sse = { group = "com.squareup.okhttp3", name = "okhttp-sse", version.ref = "okhttp" }
gson = { group = "com.google.code.gson", name = "gson", version.ref = "gson" }
lifecycle-viewmodel = { group = "androidx.lifecycle", name = "lifecycle-viewmodel", version.ref = "lifecycle" }
lifecycle-livedata = { group = "androidx.lifecycle", name = "lifecycle-livedata", version.ref = "lifecycle" }
activity = { group = "androidx.activity", name = "activity", version.ref = "activity" }
recyclerview = { group = "androidx.recyclerview", name = "recyclerview", version.ref = "recyclerview" }
room-runtime = { group = "androidx.room", name = "room-runtime", version.ref = "room" }
room-compiler = { group = "androidx.room", name = "room-compiler", version.ref = "room" }
```

`app/build.gradle` 用法：

```groovy
dependencies {
    implementation libs.activity
    implementation libs.okhttp
    implementation libs.okhttp.sse
    implementation libs.gson
    implementation libs.lifecycle.viewmodel
    implementation libs.lifecycle.livedata
    implementation libs.recyclerview
    // 期四：implementation libs.room.runtime + annotationProcessor libs.room.compiler
}
```

> 版本以构建时实际可解析为准；`activity-ktx` 已换成 `androidx.activity:activity:1.8.0`。Room 2.6.1 期四再启用，当前不引入。
