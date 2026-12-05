# AGENTS.md

给接手这个仓库的 AI / 协作者。只写“改代码前必须知道的事”。用户用法看 `doc/01-使用指南.md`，架构细节看 `doc/02-开发指南.md`。

## 0. 快速开始

```bash
JAVA_HOME="/c/Program Files/Java/jdk-22" ./gradlew :app:assembleDebug --offline --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.rabbitc.aicompanion/.MainActivity

JAVA_HOME="/c/Program Files/Java/jdk-22" ./gradlew :app:testDebugUnitTest --offline
```

- 当前版本 1.2.5 / versionCode 23。
- 单测 237 项，0 失败 / 5 跳过（`DeepSeekLiveTest` 无 Key 自动 skip）。
- 看 UI 用真机/模拟器截图，不要靠代码猜。

## 1. 项目是什么

- 包名 `com.rabbitc.aicompanion`，Android AI 伴侣 App：Kotlin + XML/ViewBinding，无 Compose。
- 本地优先：Room + 本机文件；API Key 用 Android Keystore 加密。
- 单聊 + AI 群聊；角色、关系、长期记忆、灵魂画像、主动消息、加密备份、局域网分享。
- 底栏四页：消息 / 角色 / AI 服务 / 设置。

## 2. 硬规则

1. 普通页面用 XML + ViewBinding；Kotlin 只做绑定与逻辑。聊天中的动态图片/WebView 可以代码构建，但颜色尺寸引用资源。
2. 颜色只引用 `colors.xml` / `metro_colors.xml`；主操作 `qq_blue` 白字，次级 `qq_blue_soft` + `qq_blue_dark`，危险 `qq_danger`。
3. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（50% 圆角），不用 `clipToOutline`。
4. 图标按钮统一 `bg_icon_ripple`；图标用 vector，不用 emoji / 文字符号。
5. 滑杆统一 `QqSlider`：4dp 轨道、14dp 圆点、无 tick / halo / stop indicator。
6. 不持久化 `content://` URI；相册/拍照先复制进 `getFilesDir()`，只存本地路径。
7. 全应用锁竖屏：所有 Activity 在清单里写 `screenOrientation="portrait"`。
8. 调试入口用 `BuildConfig.DEBUG` 包住，release 不能出现。
9. 不写 Compose；根脚本里的 compose 插件未使用。
10. 公开类与关键方法写中文 KDoc，说明“为什么”而不只是“做了什么”。

## 3. 单聊上下文（DSH 口径）

**唯一入口**：`core/context/DshContext.assemble()`。不要在 `ChatViewModel` 里另拼消息。

```text
system = PromptAssembler.buildStableSystemPrompt()
history = 完整 user→assistant turns
dynamic = PromptAssembler.buildVolatileContext()  // user-role
current = 当前 user + 当前轮图片
```

- 稳定 system：身份、关系称谓、风格、规范、画图、边界、长文本。
- 动态上下文：好感度、关系标记说明、记忆、画像；放在历史之后、当前消息之前。
- 只发完整轮：半截 user、孤儿 assistant 丢弃。
- 历史图片只留 `[图片]`；只有当前轮带 data-url。
- 压缩按整轮淘汰：默认 20 轮 / 24k 字符，不拆轮。
- `PromptAssembler.buildMessages()` 是旧兼容入口，不是聊天入口。

**回归**：`DshContextRegressionTest` 10 项、`DshPromptAssemblyTest` 4 项。改上下文必须全绿。

## 4. 发送流程

```text
send → 先写 user 消息 → getLatest(160).asReversed() → DshContext.assemble
     → streamChat / completeChat → Completed 后写 assistant
     → afterReply：关系演化 + 记忆提取
```

- 用户消息先落库再请求。
- 助手只在完整生成后落库；停止/异常不写半截。
- 重试：删最后 assistant，用最后 user 重新组装；当前轮图片重新编码。
- `getLatest` 按 `createdAt DESC, id DESC`；不要再用旧的 ASC LIMIT 查询。
- `stop()` 是客户端取消，服务商侧可能仍计费。

## 5. 数据模型

Room 2.6.1，11 张表，schema 6，迁移链 1→6：

- `companions` / `conversations` / `messages` / `group_members`
- `memories` / `soul_insights` / `insight_history`
- `attachments` / `relation_history` / `ai_providers` / `app_settings`

硬约束：

- 关系档案在 `companions.personalityJson`，读写必须走 `RelationCodec`，不要手改 JSON。
- 群聊 `conversations.companionId = 0`，成员在 `group_members`。
- 消息 `senderName` 是快照，改名/踢人不回填历史。
- 附件只存本地路径；`encryptedRef` 预留未用。

## 6. Prompt 与模型

- 温度硬夹 `0.0..1.2`；UI 超过 1.0 提示可能失稳。
- `frequency_penalty=0.3`、`presence_penalty=0.2`。
- 思考模式：跟随服务商 / 关闭 / 开启。
- 视觉：provider 勾了 `supportsVision` 才发图片；否则文字占位。
- 长文本存 2 万字，注入截断 6000 字。
- 关系标记 `<<REL:...>>`：客户端解析并隐藏；锁定后不改；单次 ±5；改类型必须给理由。

## 7. 群聊

- 纯 Kotlin 内核：`GroupOrchestrator` / `GroupPromptAssembler` / `GroupReply` / `GroupBudget`。
- 一轮：解析 @ → 排队 → 预取 → 逐个流式播 → 三道闸。
- 三道闸：轮数（默认 12，3–50）、调用预算（成员数 × 3）、墙钟 90 秒。
- 群 prompt：稳定区（身份 + 群档案）→ 成员立场/作用 → 自己的扮演资料 → 好感度。
- 防互刷：整条 Jaccard ≥0.9 或长公共片段占比过高就换人。
- 群摘要每 10 轮滚动更新。
- 群聊不抽长期记忆、不推进关系。
- 群图片：成员服务不支持视觉时降级为文字占位，不能让整轮 400。

## 8. 测试与构建

```bash
./gradlew :app:assembleDebug --offline
./gradlew :app:testDebugUnitTest --offline
```

- 当前 237 项，0 失败 / 5 跳过。
- DSH：`DshContextRegressionTest`、`DshPromptAssemblyTest`。
- 群聊：`GroupOrchestratorTest`、`GroupBudgetTest`、`GroupPromptAssemblerTest`、`GroupReplyTest`。
- 关系：`RelationProfileTest`、`RelationRulesTest`、`AffinityCurveTest`、`RelationEndToEndTest`。
- 发布：`python tools/release.py --tag vX.Y.Z --notes-file ...`，先 `--dry-run`。

## 9. 已知坑

- 改了聊天上下文但 UI 没变：确认 `ChatViewModel.buildPayload()` 真的走 `DshContext`，没有旧 `PromptAssembler.buildMessages` 残留。
- 回复为空先查 Key 解密；回复慢先关流式；回复啰嗦先查温度和历史乱码。
- 图片消息不是纯文本：别在 `bindBubble` 里只设 `text`。
- 群聊停止只停当前气泡；排队中的预取可能仍落一条。
- `DeepSeekLiveTest` 无 Key 应 skip，不要让它记失败。
- 文档只保留当前用法；历史看 `git log`，旧笔记在 `doc/archive/`。
