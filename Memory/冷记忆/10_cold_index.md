# 10 冷记忆索引（唯一入口）

> 用法：先在本表按触发词找到「文件 + 节」，只读命中那一节；禁止整本读 11/12/13。
> 状态口径：已上机验证 / 只编译过 / 未验证 / 已废弃。最近更新：2026-12-22。

## 0. 触发词总表

| 触发词 | 读哪个文件 | 哪一节 | 一句话说明 |
|---|---|---|---|
| 历史分页、加载更早消息、session/page、beforeSeq、cursor、loadOlderHistory | `工作摘要.md` / `14_cold_map.md` | 2026-12-22 / §3 历史 / §4 | B 历史分页：`followOnce(20)` 初始快照（带 cursor/hasMore）+ `session/page` 向前翻页（`beforeSeq`/`throughSeq`/`maxMessages=20`），顶栏按钮/滚顶自动加载/失败重试/位置保持；真机 testOrder 验收通过（2026-12-22） |
| 需要用户协助、卡住、重启 dsh web、token 过期、adb reverse、127、扫码、授权 | `AGENTS.md` / `13_cold_lessons.md` | 协作节奏 / §15 | Host 默认仅 127.0.0.1；adb reverse + 127 档案需当前启动 token（重启即变，旧 token 401）；卡在用户协助时立即一句话说清需要什么（2026-12-22 用户明确） |
| 设备、PLR-AL30、dss02、开发板、adb 选设备 | `AGENTS.md` / `13_cold_lessons.md` | 约束 / §14 | 只对 PLR-AL30 装机/跑测试；`dss02` 是开发板不是手机，别碰（2026-12-15 用户明确） |
| 多主机、档案、profile、切换 Host、BHostStore、SQLite、HostProfileDb | `工作摘要.md` / `14_cold_map.md` | 2026-12-15 / §2-§4 | B 配置改 SQLite：`host_profiles` + `meta`（b_mode/active_profile_id），设置页档案列表可新建/切换/改名/删除；A Key 仍在 SP（2026-12-15 已上机） |
| connectedDebugAndroidTest、instrumented test、androidTest、数据被清、卸载重装 | `13_cold_lessons.md` | §14 | 对真机跑 connected 测试会卸载重装 App 清空数据（2026-12-15 发生在 PLR-AL30） |
| 断网、切网、重连、同会话、刷新、重试、加载会话失败、抽屉 | `工作摘要.md` / `14_cold_map.md` | 2026-12-15 / §4-§5 | 2026-12-15 已实现同会话点按 `resetChatState()+recreate()` 重连、抽屉失败点击重试；真机断网/回网/离线发送验收通过 |
| Host 127.0.0.1、局域网连不上、Cookie、authority、401、403、扫码失效 | `13_cold_lessons.md` / `工作摘要.md` | §13 / 2026-12-15 | `dsh web` 监听地址与扫码 Cookie 的 authority 必须一致；局域网需 `--host 192.168.1.110`/`0.0.0.0`；127 + adb reverse 需当前启动 token（重启会变，旧 token 401） |
| 工具审批、审批卡片、approval、$events、waterfall、interactions=answer、allowed-once、拒绝 | `11_cold_migration.md` / `13_cold_lessons.md` | §9 工具审批协议侦察 / §8 / §11 | 审批是 Remote Event waterfall；`$events` + `interactions=answer` + `$events/result`，`request` 不带工具参数；卡片只保留 bottom 约束；2026-12-03 LAN 下 allow/reject 已复测 |
| 工具调用、tool/call、tool/result、工具消息、pwsh 卡片、参数、结果 | `11_cold_migration.md` / `13_cold_lessons.md` | §10 工具调用展示 / §12 | B 把 tool/call/tool/result 显示为“工具”消息；空 assistant 占位前插入，保证工具在最终回答前 |
| 两种模式、A/B 并存、B 优先、没有切换开关、清除 B、换主机、换电脑、家里/公司 | `11_cold_migration.md` | §7 架构语义与换主机边界 | B 以 Host 为主、A 是裸 API；运行时 B 配置优先，换主机走清/填/加载/启用 |
| 协作、节奏、一步步、分阶段、不要急、验收点、先说明再动手、隐瞒、模棱两可、伙伴、共同攻坚、提问题 | `11_cold_migration.md` | §8 协作节奏 | 一次一小步、先说明/侦察再实现、完成停下等复盘；鼓励提问题/共同攻坚，不隐瞒、不模棱两可 |
| 跑偏、旁支、主线闸门、被带偏、新 bug、先记下、主线切换 | `11_cold_migration.md` / `跨天待办.md` | §8 协作节奏 / 旁支停车场 | 每步先定主线与验收；不阻塞验收的新问题进旁支停车场，阻塞才明确切主线 |
| 重启 dsh web、重启服务、重启 Host、敏感操作、先问、手动执行 | `11_cold_migration.md` | §8 协作节奏 | `dsh web` 重启由用户手动执行；敏感操作先问用户、明确同意再做 |
| 三次、重复错误、死亡螺旋、卡住、一起排查、停下来 | `11_cold_migration.md` | §8 协作节奏 | 同一错误连续 3 次即停下上报（报错/已试改法/假设），不继续试 |
| 审查、重入、重复点击、加载会话、isLoading、并发守卫 | `13_cold_lessons.md` / `工作摘要.md` | §7 / 2026-12-04 Step 3a | 旧对话框已删；`SettingsActivity.loadSessions()` 用 `AtomicBoolean` + 按钮 loading 态（2026-12-04 已处理） |
| 侧边栏、抽屉、DrawerLayout、Toolbar、会话列表、会话切换、汉堡、导航 | `工作摘要.md` / `跨天待办.md` | 2026-12-04 侧边栏 Step 2 / UI 改版（进行中） | DrawerLayout+Toolbar+抽屉会话列表已上机；Step 3/4 已完成 2026-12-08（配置页、扫码登录） |
| 连接状态、ConnectionState、空态、两张卡片、重试、401、认证失败、未配置 | `工作摘要.md` / `跨天待办.md` | 2026-12-04 Step 3b / UI 改版 | 双空两卡 + 6 态状态机 + 重试/重新配置；`ERROR` 与 A 模式抽屉提示未上机 |
| 旋转、重建、连接中、抽屉清空、config change、insets | `工作摘要.md` | 2026-12-04 旋转状态修复 / 侧边栏踩坑 | 重建后抽屉列表要重取；初始连接态只在全新 VM 时设置 |
| A 模式、直连、上下文、持久化、会话、记忆、system prompt | `跨天待办.md` / `工作摘要.md` | A 模式会话化（P0 完成 2026-12-08）/ 2026-12-08 | P0 已做：Conversation/ConversationStore 落盘、A 抽屉新建/切换/重命名/删除、杀 App 恢复；P1 上下文预算、P2 记忆文档待排期；同进程内原本就带历史 |
| 包结构、移动、model、viewmodel、import、Step 1 | `工作摘要.md` | 2026-12-04 包结构调整 Step 1 | 8 文件从 `chat/`、`net/` 移到 `model/`/`viewmodel/`；构建+单测通过 |
| 扫码、二维码、qr、ScanActivity、login=qr、配对 | `跨天待办.md` / `工作摘要.md` | UI 改版（进行中） / 2026-12-04 | 官方二维码是一次性 `?login=qr#<43位 base64url>`，扫码后 POST 兑换 cookie；Step 4 已完成 2026-12-08（扫码登录 + 设置页重排）；登录页地址+配对是另一条通道 |
| 结构、优化、MainActivity、dialog、拆分、阅读 | `跨天待办.md` | UI 改版（进行中） | Step 1–4 已完成 2026-12-08；MainActivity 493 行、SettingsActivity 300 行 |
| 局域网、Wi-Fi、TLS、明文、network_security_config、跨设备、回家、release 明文 | `11_cold_migration.md` / `工作摘要.md` | §4 网络与传输层 / §7 / 2026-12-15 | 局域网明文已通（2026-12-03，`4e604e2`）；2026-12-15 放行改为 `base-config cleartextTrafficPermitted=true`（任意 Host IP，debug/release 共用、删 debug 白名单）；TLS 暂搁置 |
| 构建、签名、装机、minSdk、Gradle、AGP、JDK | `11_cold_migration.md` | §1 工程基线 | 包名/模块/SDK/Gradle/JDK 与构建、安装命令的当前事实 |
| 依赖、版本、库、Compose、Kotlin 残留、activity-ktx | `11_cold_migration.md` | §2 改动台账 / §3 依赖与构建配置 | 每次改构建脚本或依赖的回退方法 |
| Key、API Key、SharedPreferences、首次启动、设置、真实 Key、联调 | `11_cold_migration.md` | §2 改动台账 / §4 网络与传输层 | Key 首次启动输入、存取、测试值清理与真实 Key 联调结果 |
| 播放、解码、媒体、音频、视频、MediaPlayer | `13_cold_lessons.md` | §1 无播放链路（占位） | 本项目当前没有播放/解码代码，先按此排除误判 |
| 网络、协议、SSE、流式、帧、心跳、重连 | `11_cold_migration.md` | §4 网络与传输层 | A 直连 SSE、超时、错误分类与取消的上机结果 |
| A/B、DSH Host、Remote、协同、两端、主线 | `11_cold_migration.md` | §7 A/B 路线与 A 验证线 | A 直连验证线与 B DSH Host 主线的分工、协议形状、证据与未验证项 |
| B、DshHostTransport、transport-ok、CLEARTEXT、明文、autofill、自动填充 | `11_cold_migration.md` | §4 网络与传输层 / §7 | B 首次读写/停止、Cookie 竞态修复、loopback 明文与 autofill 处理 |
| 切换会话、历史、session/follow snapshot、杀 App 重开、ViewModelStore | `11_cold_migration.md` | §4 网络与传输层 / §7 | B 历史加载、切换会话与重开接回的已验证行为 |
| 对话、聊天、RecyclerView、401、停止、取消、旋转、真实 Key、流式 | `11_cold_migration.md` | §4 网络与传输层 / §5 数据库与资源 | A 直连对话 UI、错误/取消、真实 Key 流式与旋转的上机结果 |
| 数据库、Room、DAO、资源、持久化 | `11_cold_migration.md` | §5 数据库与资源 | Room 引入前后的配置与迁移记录 |
| 老工程、旧行为、差异、迁移、换语言 | `12_cold_legacy.md` | §1 对照总表 | 旧假设与新行为的差异是否有意 |
| 已知坑、踩坑、回归、报错、取消、线程 | `13_cold_lessons.md` | §1-§4 | 触发条件 + 判据，先核对再改 |
| 待办、进度、今天做什么、昨天做了什么 | `跨天待办.md` / `工作摘要.md` | 全文 | 未完成项与按天记录（最新在最上） |
| 提交、git、首次提交、提交前检查 | `跨天待办.md` | §提交前 | 本次提交范围与提交前闸门 |
| 文档、计划、开发计划修订 | `11_cold_migration.md` | §6 文档修订 | `dsh-mobile-开发计划.md` 入库与 A/B 重排记录 |
| 代码地图、architecture、要改哪里、导航、14 | `14_cold_map.md` | §1–§5 | 给“要改 X”用的导航页；2026-12-10 已建 |
| dsh-Go、dsh-mobile-plugin、借鉴、Flutter、AGENTS.md、architecture.md | `跨天待办.md` / `工作摘要.md` | 借鉴 dsh-Go / 2026-12-10 | 借鉴工程组织，不抄 AGPL 代码 |
| 插件、Host 插件、出站桥、relay、远程访问、桌面客户端、engines.dsh | `跨天待办.md` / `工作摘要.md` | 移动访问方向 / 2026-12-15 | 讨论中未拍板：轻量 Host 插件 + 出站桥（保留原生协议），插件跨 web/桌面共用同一 Host 机制、桌面版可能滞后 |

## 1. 状态与证据规则

- 每条结论必须带以下之一：文件路径 + 行号、日志原文、一个数据。
- 每条结论必须带状态：已上机验证 / 只编译过 / 未验证 / 已废弃。
- 新增内容插在最前面；带序号的文件序号只增不减。

## 2. 文件地图

| 文件 | 用途 |
|---|---|
| `README.md`（Memory 根） | 六本各写什么、什么时候读 |
| `冷记忆/10_cold_index.md` | 检索索引（唯一入口） |
| `冷记忆/11_cold_migration.md` | 重构/改动台账 |
| `冷记忆/12_cold_legacy.md` | 旧逻辑对照 |
| `冷记忆/13_cold_lessons.md` | 错题本 |
| `冷记忆/14_cold_map.md` | 代码地图（2026-12-10 建） |
| `冷记忆/工作摘要.md` | 按天记事 |
| `冷记忆/跨天待办.md` | 未完成项 |
