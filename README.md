# 陪伴Ta

一个本地优先的 Android AI 伴侣应用：自己捏角色，接任意 OpenAI 兼容接口，像发微信一样聊天。

聊天记录、长期记忆、灵魂画像都落在本机 Room 数据库；API Key 用 Android Keystore 加密。除了你配置的模型服务商，没有第三方服务器参与。

> 当前版本 **1.2.4**（`versionCode 22`），个人开发中的可侧载版本，尚未上架。

## 能做什么

**单聊**

- 角色：人格标签、6 个强度滑块、补充设定、文字扮演长文本
- 微信式聊天：流式输出、逐字上屏，生成中可停止
- 图片消息：单张按比例、多张网格，点开全屏；当前轮图片会作为多模态输入发给支持视觉的模型
- AI 画图：模型输出 ` ```svg ` / ` ```html ` 直接在聊天里渲染，可全屏缩放；支持动图
- 存图 / 存源文件：渲染结果存相册，SVG/HTML 源文件存 Download
- 消息长按：收藏、复制、重新生成、删除
- 聊天背景：5 套渐变 + 自定义照片

**AI 群聊**

- 2～4 个角色 + 人类在同一个会话里聊天，角色会互相接话、插嘴、拆台
- 建群时可填群名、话题、世界观 / 角色扮演设定
- @ 点名、成员作用（主持人 / 常驻 / 潜水 / 只读）、立场卡
- 一轮默认最多 12 条机器人发言，可调 3～50；有轮数、调用预算、90 秒墙钟三道闸
- 群里可发图片；不支持视觉的成员会收到文字占位，不会让整轮失败
- 离线推进默认关闭，开启后会在后台慢慢聊（消耗额度）

**角色与关系**

- 互动风格、关系动态、情绪特征、对话表达
- 关系档案：关系类型、称谓、好感度、扮演资料
- 好感度变化曲线；关系类型与好感度由 AI 用 `<<REL:...>>` 表态，客户端解析后落库
- 人格矛盾检测；关系可锁定，锁定后 AI 不再改

**记忆与画像**

- 每轮回复后台抽取候选长期记忆，必须你确认并启用后才进上下文
- 灵魂画像：7 个维度、证据消息、置信度、版本历史
- 去重：字符二元组 Jaccard 相似度，避免同一件事存很多遍

**AI 服务**

- 服务商预设 + 自定义：baseUrl、模型、温度、最大输出、流式、视觉、思考模式
- 每个角色可绑定不同服务；未绑定跟随默认
- 温度上限 1.2，超过 1.0 会提示输出可能失稳

**数据与分享**

- 加密导出 `.aibackup`（AES-GCM + PBKDF2），API Key 不包含在备份里
- 导入前预览冲突，合并 / 副本 / 覆盖三种策略
- 局域网分享角色与群设定，不分享聊天记录和 Key
- GitHub 版本检查，可关闭

## 快速开始

### 构建安装

前置：Android Studio、JDK 17、Android SDK 35。

```bash
./gradlew :app:assembleDebug --offline --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.rabbitc.aicompanion/.MainActivity
```

正式包：

```bash
./gradlew :app:assembleRelease
```

没有正式 keystore 时 release 会回落到 debug 签名，方便侧载升级覆盖旧包、聊天数据不丢。

### 第一次使用

1. 底栏「AI 服务」→ 新建服务，填 baseUrl、模型名、API Key。
2. 底栏「角色」→ 新建角色，选头像、人格标签、滑块，可写长文本设定。
3. 底栏「消息」→ 点角色开始聊天。
4. 在「设置」里可以调主动消息、免打扰、聊天背景、数据中心。

## 上下文与发送

单聊按 DSH 的会话约束组织：

```text
稳定 system（身份 / 关系称谓 / 人设 / 规范 / 边界）
→ 完整 user→assistant 轮历史
→ 动态上下文快照（好感度 / 记忆 / 画像）
→ 当前用户消息（仅当前轮带图片 data-url）
```

- 只发送完整轮；半截轮不会污染上下文。
- 历史图片只留 `[图片]` 占位，避免每轮重发整段 base64。
- 超预算按整轮压缩，不会把一轮拆开。
- 用户消息先落库再请求；助手回复只在完整生成后落库；停止/失败不会写入半截回复。
- 重试会带上当前轮图片，不会重复当前用户消息。

更细的实现见 [`doc/02-开发指南.md`](doc/02-开发指南.md)。

## 数据与隐私

```text
databases/ac.db          Room 数据库（11 张表）
files/avatar/            用户头像
files/group_avatars/     群拼合头像
files/attachments/       聊天图片
files/backgrounds/       聊天背景
files/keys/              Keystore 引用（明文 Key 不落库）
```

联网只发生在：

- 调用你配置的 AI 接口
- 局域网分享（同一 Wi-Fi 内）
- GitHub 版本检查（可关闭）

没有云同步、没有账号系统。换机用 `.aibackup` 手动导。

## 目录

```text
app/src/main/java/com/rabbitc/aicompanion/
├── core/
│   ├── ai/         模型客户端、SSE、服务解析
│   ├── context/    DSH 上下文组装与 turn 规划
│   ├── prompt/     稳定 system / 动态上下文
│   ├── group/      群聊编排、群 prompt、摘要、预算
│   ├── relation/   关系档案、好感度、规则
│   ├── memory/     长期记忆抽取
│   ├── soul/       灵魂画像
│   ├── data/db/    Room 实体、DAO、迁移
│   ├── backup/     加密备份
│   ├── security/   Android Keystore
│   └── update/     GitHub 版本检查
├── platform/       主动消息、群聊离线推进
└── ui/             聊天、角色、服务、设置、记忆、画像
tools/              发布、资源生成、局域网调试脚本
doc/                使用与开发文档
```

## 测试

```bash
JAVA_HOME="/c/Program Files/Java/jdk-22" ./gradlew :app:testDebugUnitTest --offline
```

当前 `237` 项单测，0 失败 / 5 跳过（`DeepSeekLiveTest` 无 `DEEPSEEK_API_KEY` 自动跳过）。

DSH 回归重点：

- `DshContextRegressionTest`：前缀稳定、上下文位置、turn enclosure、图片 spill、按轮压缩、重试不重复
- `DshPromptAssemblyTest`：稳定区 / 动态区拆分

## 文档

- [使用指南](doc/01-使用指南.md)：每个功能怎么用、常见问题
- [开发指南](doc/02-开发指南.md)：架构、DSH 上下文、数据模型、群聊、构建与发布
- [文档索引](doc/00-索引.md)
- [归档](doc/archive/)：旧的交接笔记，可能已过时

## 许可证

个人项目，暂未选定开源许可证。引用代码前请联系作者。
