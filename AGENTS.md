每次会话第一件事：① 读 Memory/README.md
② 读 Memory/冷记忆/10_cold_index.md
③ 工程问题按触发词跳读，不整本读。

- 提交前必须跑 `pwsh -File tools/check_memory_lite.ps1`，exit 1 不许提交。
- 记忆文件统一 UTF-8 无 BOM、LF 换行，避免两台机器提交时整文件 diff。
