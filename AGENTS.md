每次会话第一件事：① 读 Memory/README.md
② 读 Memory/冷记忆/10_cold_index.md
③ 工程问题按触发词跳读，不整本读。

- 提交前必须跑 `pwsh -File tools/check_memory_lite.ps1`，exit 1 不许提交。
- 记忆文件统一 UTF-8 无 BOM、LF 换行，避免两台机器提交时整文件 diff。

## 新会话启动（续开发）

新会话先读 `Memory/README.md` 和 `Memory/冷记忆/10_cold_index.md`；再按索引读 `11_cold_migration.md` §7/§2/§4 和 `跨天待办.md`，不要整本读 11/12/13。

当前主线：B = DSH Host Client，A = 直连 DeepSeek API fallback；底座、会话列表、流式、停止、旋转、切换会话、杀 App 重开历史已通，不要重做。

下一步顺序：① UI 改版（Step 1 包结构调整、Step 2 侧边栏、Step 3 配置页/连接状态、Step 4 扫码登录已完成 2026-12-08）；② TLS（2026-12-15 讨论后暂搁置：必须可选不强制，待定 A 本机 CA / B App 内 TOFU；明文放行策略已改为 release 可用 2026-12-15）；③ 断网重连（已完成 2026-12-15：同会话点按重建 transport 重连 + 抽屉失败点击重试）；④ 多主机 profile（已完成 2026-12-15：SQLite `host_profiles` + `meta`，设置页档案列表）；⑤ 历史分页。（历史 tool/call 回填已于 2026-12-01 完成）

约束：真实 Key/token 不写仓库、不贴聊天；验证设备只认 PLR-AL30（不对 `dss02` 开发板装机/跑测试/动数据）；B 联调只用测试会话，不动 `阶段1`；每步先给目标/文件/契约/验收点，完成停下等复盘；不擅自提交。

协作节奏：一次一小步，先说明再动手，先侦察再实现，完成停下等复盘，不顺手重构，不提前做后面的功能（详见 `Memory/冷记忆/11_cold_migration.md` §8）。

- 主线闸门：每步先给“当前主线 / 完成标准 / 明确不做”；新问题不阻塞验收就进 `Memory/冷记忆/跨天待办.md` 的“旁支停车场”，阻塞才明确切主线；发现跑偏只提醒，不替用户决定。
- 代码地图：`Memory/冷记忆/14_cold_map.md` 给“要改 X”用（2026-12-10 建，随结构变化更新）。
