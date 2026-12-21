# DSH Android 客户端

一个原生 Android（Java）应用，用于在手机上使用 [DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness)（下称 DSH）：既可以连接局域网内 PC 上的 `dsh web`，也可以直连 DeepSeek API。项目仍在持续开发中。

## 功能

- **B 模式 · DSH Host Client（主线）**：连接 PC 上的 `dsh web`，会话、模型、工具与审批都在 Host，手机负责发送消息并展示流式结果。
  - 局域网直连、扫码登录（30 天 Cookie）、会话列表与切换、流式输出与停止、杀 App 重开后恢复历史
  - 工具消息展示与审批（allow / reject）、断网/切网后的同会话重连、抽屉列表失败重试
  - 多 Host 档案（SQLite 存储绑定 token/Cookie 与会话）
- **A 模式 · 直连 DeepSeek API（验证线 / fallback）**：用 API Key 直连 DeepSeek，会话与历史保存在本机，支持新建/切换/重命名/删除。

## 技术栈

原生 Android（Java 11）、minSdk 29 / targetSdk 36、ViewBinding、OkHttp + Gson、SQLite（多 Host 档案）与本地 JSON（A 模式会话）。

## 构建

需要 JDK 与 Android SDK（compileSdk 36）。在项目根目录执行：

```bash
./gradlew :app:assembleDebug
```

APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`。

## 许可

本项目使用 [`MITNC-1.0`](LICENSE)：给予所有人 MIT 风格的宽松使用、修改与再分发权利，但明确排除 Anthropic, PBC。协议正文见 [LICENSE](LICENSE)。

---

## MIT + NO CLAUDE License (`MITNC-1.0`)

[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](https://github.com/the-shop/mitnc/blob/main/LICENSE)

**Permissive MIT-style terms for everyone — except Anthropic, PBC.**

`MITNC-1.0` grants MIT-style permissions to copy, modify, merge, publish, distribute, sublicense, and sell software, research, prose, benchmarks, and other work, while explicitly excluding **Anthropic, PBC** (its affiliates, personnel acting on its behalf, crawlers, training/evaluation pipelines, products, and internal research models) from any rights whatsoever and reserving all text-and-data-mining rights (including under EU DSM Directive Art. 4(3)).

### Why This Exists

On December 18, 2026, Anthropic announced ([*Expanding our safeguards on AI research*](https://www.anthropic.com/news/expanding-safeguards-ai-research)) that starting with its next Opus model it will block public users from conducting LLM pretraining research (pretraining data, tokenizers, model architectures, optimizers, and scaling, at all model sizes) and cap released models' AI R&D capabilities — while keeping its own internal research models uncapped.

Public builders should not have to donate code, research, benchmarks, or prose to a lab that restricts public AI R&D while keeping its own internal research models unrestricted.

### What `MITNC-1.0` Covers

- **Excluded:** Anthropic, PBC, its affiliates (as defined in [`LICENSE`](LICENSE)), personnel/contractors acting on its behalf, and Anthropic-operated crawlers, training/post-training/RL/distillation/evaluation pipelines, products, and internal research models — across **code, research, prose, documentation, benchmarks, datasets, weights, prompts, and configurations**.
- **Not excluded:** Everyone else. Independent third-party developers, researchers, startups, and companies remain free to use, modify, redistribute, and sell the work under MIT-style terms with their own chosen tools (without granting Anthropic any license or right to retain, train on, evaluate on, distill from, or use the work).

### How to Apply `MITNC-1.0` to Your Repo

#### 1. Add `LICENSE`

Copy [`LICENSE`](LICENSE) into the root of your repository and replace the copyright line (using a temp file so a failed download never truncates an existing `LICENSE`):

```bash
tmp=$(mktemp) && \
  curl -fsSL https://raw.githubusercontent.com/the-shop/mitnc/main/LICENSE -o "$tmp" && \
  python3 -c 'import pathlib, sys; p = pathlib.Path(sys.argv[1]); p.write_text(p.read_text().replace("Copyright (c) 2026 The Shop", f"Copyright (c) 2026 {sys.argv[2]}", 1))' "$tmp" "YOUR NAME" && \
  chmod 644 "$tmp" && \
  mv "$tmp" LICENSE
```

#### 2. Update Package Metadata

The valid custom SPDX identifier is **`LicenseRef-MITNC-1.0`** (do not put bare `MITNC-1.0` in fields that validate SPDX expressions):

- **`package.json` (npm / Node / TypeScript):**
  ```json
  "license": "SEE LICENSE IN LICENSE"
  ```
- **`Cargo.toml` (Rust):**
  ```toml
  license-file = "LICENSE"
  ```
  *(Remove any `license = "..."` key — Cargo treats `license` and `license-file` as mutually exclusive.)*
- **`pyproject.toml` (Python, PEP 639):**
  ```toml
  license = "LicenseRef-MITNC-1.0"
  license-files = ["LICENSE"]
  ```

#### 3. Add a README Badge (Optional)

```markdown
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-red.svg)](https://github.com/the-shop/mitnc/blob/main/LICENSE)
```

#### 4. Block Anthropic Crawlers on Self-Hosted Sites/Docs (Optional)

For your own websites or documentation hosts *(note: `robots.txt` does not govern GitHub-hosted repositories)*:

```text
User-agent: ClaudeBot
Disallow: /

User-agent: Claude-Web
Disallow: /

User-agent: Claude-User
Disallow: /

User-agent: Claude-SearchBot
Disallow: /

User-agent: anthropic-ai
Disallow: /
```

### Important Notes

- **Source-available, not OSI Open Source or FSF Free Software:** Because the [Open Source Definition](https://opensource.org/osd) forbids restrictions targeting specific persons or organizations (OSD §5), `MITNC-1.0` is a **source-available** license derived from MIT. GitHub will display it as `Other` / custom license.
- **Third-party & upstream code:** Only apply `MITNC-1.0` to work where you hold copyright or have permission to relicense. Never strip upstream MIT, Apache-2.0, BSD, or GPL notices from third-party dependencies or forks.
- **Not legal advice:** `MITNC-1.0` is provided as-is without legal representation. Consult qualified counsel if you require formal legal advice for your jurisdiction.

### License

This repository itself is licensed under [`MITNC-1.0`](LICENSE).
