# 12 冷记忆 - 旧逻辑对照

> 读法：只在怀疑“以前不是这样”时读；按 § 标题跳读，不整本读。
> 说明：本工程没有前身 Android 工程；下面的“老行为”指模板默认或计划文档旧假设。

## 1. 对照总表

| 场景 | 老行为（旧假设） | 新行为 | 差异是否有意 | 证据 |
|---|---|---|---|---|
| 开发语言 | 计划文档按 Kotlin/协程/Flow 描述 | 工程用 Java 11、回调 + Executor + LiveData | 有意 | `app/build.gradle:31-32`、`app/src/main/java/com/czz/dsh_app/MainActivity.java:1` |
| Compose | 模板 `compose true` | 目标关闭（纯 Java） | 有意 | `app/build.gradle:36`、`build.gradle:5` |
| Activity 依赖 | `activity-ktx` | 计划换 `androidx.activity:activity` | 有意 | `gradle/libs.versions.toml:8`、`gradle/libs.versions.toml:17` |
| Room | 计划已列 Room | 工程尚未引入 | 待消除（非有意） | `app/build.gradle:40-47` |
| 旧客户端行为 | 无（新工程） | 无对照对象 | 不适用 | `git log --oneline` 仅模板初始化提交 |

状态：未验证（以上均为静态扫描，未构建）。

## 2. 不适用项（防止误找）

- 播放/解码/媒体：本项目没有播放链路；证据：唯一 Java 源 `app/src/main/java/com/czz/dsh_app/MainActivity.java:1-24`，依赖表 `app/build.gradle:40-47` 无媒体库。状态：未验证。
- 老工程迁移：无前身工程；证据：`git log --oneline` 只有模板初始化提交（`72dc14a`、`d0a8811`）。状态：未验证。
