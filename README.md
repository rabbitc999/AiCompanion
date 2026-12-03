# 陪伴Ta

陪伴Ta（包名 `com.rabbitc.aicompanion`）是一个**本地优先**的 Android AI 伴侣应用：你自己捏角色（人格标签 + 强度滑块 + 文字扮演长文本），接任意 OpenAI 兼容接口（DeepSeek / OpenAI / 中转站）跟它聊微信式的天。

聊天记录、长期记忆、灵魂画像全部落在本机 Room 数据库；API Key 用 Android Keystore 加密，只存在本机。除了「你选的那家模型服务商」，没有任何第三方服务器参与。

> 当前版本 **1.0.4**（`versionCode 7`），单人开发中的可用版本，尚未上架。

## 功能

### 消息（首页）

- 会话列表以**角色**为单位聚合，显示头像、名字、最后一条消息与时间，右滑搜索，右上角新建
- 点进任意会话进入全屏 `ChatActivity`：标题栏（头像 / 名字 / 关系阶段 / 换背景）+ 消息区 + 输入区
- 流式输出（SSE），逐字上屏；生成中「发送」变「停止」，随时掐断，已生成的部分保留
- 消息长按：收藏 / 复制 / 重新生成 / 删除这条消息
- 图片消息直接显示图片本身：单张按原比例铺满、多张排两列网格（最多 6 张），点开是全屏原图；只发图不打字时不会留一个空气泡
- 气泡区分左右：用户蓝底白字靠右，角色白底黑字靠左，两侧都是**圆形头像**
- 输入区工具条：发送图片（多选）、**表情面板（一行 6 个、整体居中）**、会话管理、记忆、灵魂画像
- 聊天背景可换：5 套内置渐变 + 一张自己的照片（按屏幕宽度降采样后存 JPEG，不会把几 MB 原图读进内存）
- **AI 会画图**：模型可以用 ` ```svg ` / ` ```html ` 直接输出图形，聊天里就地渲染成卡片（不只是代码）；点开全屏可以双指缩放
- **动图**：HTML 里允许 `<script>` 与 CSS 动画，聊天里就是活的（数字在跳、方块在动），不是一张截图
- **存图 / 存源文件**：全屏预览右下角「保存图片」把这张图渲染成 1440px 宽的 PNG 存进相册（`Pictures/陪伴Ta`），左下角「保存源文件」把 `.svg` / `.html` 原样存到 `Download/陪伴Ta`，可以拿去继续改

### AI 群聊

人类 + 多个角色在同一个会话里聊，角色之间会互相接话、插嘴、拆台。**爽点是「围观」**：多数时候你只看不说。

- **建群**：消息页右上角「＋」→「发起群聊」，勾 2～4 个角色、填群名和一句话题（群名不填就用成员名字拼），**建群时就能填「角色扮演 / 世界观」**（可留空）。建好后第一个角色是主持人
- **群聊页**：气泡上方显示是谁说的、各用各的头像；「XX 正在输入…」；顶栏显示「群名 + N 人 + 话题」，右上角进群设置
- **@ 点名**：输入 `@` 弹出成员面板（一行 3 个居中），选中插入 `@名字 `；消息里的 `@名字` 染成主蓝。被 @ 的人这一轮一定会被排到最前面
- **一轮怎么结束**：默认最多 12 条机器人发言（群设置里 3～50 可调），或 90 秒 / 调用次数用完，或大家都不想说话。停下时会落一条灰色系统提示说明原因
- **插话**：群里还在说话时你直接发一句，会自动叫停当前这一轮、从你这句重新开始
- **群聊是客厅，私聊是卧室**：群里的人格自动切成「公开版」，能开玩笑、会互怼、不黏人；每个成员的**立位卡**（「我负责挑刺，不轻易同意别人」）决定他在群里有没有存在感，不填就按人格标签自动生成
- **群设置**：改群名 / 话题 / 轮数、给成员换作用（主持人 / 常驻 / 潜水 / 只读）、改立位卡、踢人、邀请、解散
- **离线推进（默认关）**：设置页「群聊」里打开后，你不在的时候群会慢慢继续聊——每 15 分钟最多检查一次，群安静超过设定时长才让群里再说 1～2 句，然后发通知。**会在后台消耗额度**
- **群聊也能发图**：底部相册按钮选图，发出去直接上图（点开全屏看）。成员能不能「看见」取决于它绑定的 AI 服务有没有勾**「支持视觉」**——没勾的服务只会收到一句「这里有一张图，你这次看不到」的占位，不会让整轮报错
- **群背景**：标题栏调色板按钮，或 ⋮ →「群聊背景」。群聊和单聊各存一份，互不影响
- **角色扮演（世界观设定）**：标题栏 ⋮ →「角色扮演（世界观设定）」。写清楚这是什么场景、大家怎么称呼、有什么规矩（例：「周一早上的办公室，彼此叫外号，谁提加班就自嘲一句」）。这段话每次都会整段注入每个成员的提示，**优先级高于性格标签**；留空就是不启用
- 群聊里不抽长期记忆、不推进关系阶段


### 分享 AI 角色（局域网）

同一个 Wi-Fi 下，把角色和群聊设定直发给另一台设备，不用云、不用账号。

- **入口**：设置页「分享 AI 角色」→「打开分享页」
- **给自己起名**：名字会出现在对方的设备列表里；旁边显示本机分享 ID 与局域网 IP
- **自动发现**：打开这一页就会广播自己，同时收别人的广播，几秒内两台设备互相可见（头像 + 名字）
- **手动连接**：列表里没出现时，手填对方页面显示的 IP 与端口；模拟器之间就是这样连的
- **分享什么**：角色（名称、人格设定、头像）、群聊（群名 / 话题 / 世界观 / 轮数 / 成员与立场卡）
- **不分享什么**：❌ 聊天记录与消息 ❌ API Key 与 AI 服务配置。对方收到后用**自己的**默认服务
- **不会覆盖**：对方收到的是新建条目，重名自动加 `(2)(3)` 后缀
- **电脑端**：`python tools/share_peer.py listen` 可以收手机发来的包（落成 JSON 并做安全自检），
  `discover` 列出设备，`push <ip>` 反向发一个示例包

### 角色（人格系统）

角色编辑是一张长表单，全部字段最终被 `PromptAssembler` 拼成 system prompt：

| 部分 | 内容 |
|:---|:---|
| 形象 | 4 张预设头像 + 1 格**自己上传**（相册裁剪成 256px 方图），圆角 50% 即正圆 |
| 名字 / 关系阶段 | 初识 → 熟悉 → 亲密 → 稳定；也可以留在「初识」让它在聊天中推进 |
| 互动风格 | 傲娇、腹黑、直球、黏人、高冷、慢热、贫嘴、撒娇、毒舌、温柔、活泼、理性、神秘、独立感强 |
| 关系动态 | 主动型、被动型、占有欲、容易吃醋、保护欲、支配型、反差型、朋友式陪伴、恋人式陪伴 |
| 情绪特征 | 情绪稳定、敏感、细腻、乐观、浪漫、容易害羞、安慰型、鼓励型… |
| 对话表达 | 短句、长篇陪伴、频繁提问、使用昵称、使用表情、偶尔暧昧、轻松玩笑、文艺表达、直白表达、口语化、正式克制 |
| 性格强度 | 6 个 0–100 滑块：主动程度 / 黏人程度 / 占有强度 / 毒舌程度 / 支配倾向 / 服从倾向 |
| 补充设定 | 自由文本 |
| 文字扮演资料 | 长文本角色卡（小传 / 世界观 / 说话范例），可从 txt/md 文件导入；存储上限 2 万字，注入上下文时截断到 6000 字 |
| 人格预览 | 实时显示已选标签 + 示例回复，调滑块立刻能看到语气变化 |

- **矛盾检测**：同时勾「直球 + 腹黑」「慢热 + 主动型」这类互斥组合，或「支配倾向 80 + 服从倾向 80」，会提示可能出现人格不一致；提示可忽略（反差型角色是合法的）
- **关系阶段自动推进**：按累计消息数只升不降——30 条到「熟悉」、120 条「亲密」、300 条「稳定」
- **多模型路由**：每个角色可绑定不同的 AI 服务与模型，未绑定则跟随全局默认

### 长期记忆

- 每轮回复落库后，后台用一次独立的模型调用从最近对话里抽候选记忆（分类：基本信息 / 偏好 / 事件 / 关系 / 其他）
- **候选不自动生效**：必须你在「记忆」页逐条确认（或编辑后再确认），确认并启用后才进 prompt
- 去重：字符二元组 Jaccard 相似度 ≥ 0.55 视为同一条，不会把「喜欢猫」存十遍
- 记忆页支持分类筛选、启用开关、手动增删改

### 灵魂画像

- 「画像」页点「分析」触发一次模型分析，产出 7 个维度的洞察：沟通方式 / 情绪表达 / 兴趣主题 / 压力应对 / 关系需求 / 决策倾向 / 近期状态
- 每条洞察带**证据消息 id**、证据条数与置信度，可展开看依据
- 版本历史留在 `insight_history`，同一维度被改写时旧版本不丢
- 进入下一轮对话时，已启用的洞察会作为「概率性理解」注入 prompt，措辞上明确标注仅供参考

### 主动消息

- 用 WorkManager **每 15 分钟**检查一次：最近活跃的角色距上次互动是否超过阈值、是否在免打扰时段
- 阈值 15 分钟起、步进 15 分钟、最长 2880 分钟（两天）；到点让模型现写 1–2 句开场白，**写进最近的会话**再发通知，所以点开通知能看到完整上下文，而不是凭空弹一句
- 免打扰时段两条独立滑块（开始 / 结束小时）
- 调试用「安静 30 秒立即触发」只在 `BuildConfig.DEBUG` 下出现，release 包整行不存在

### AI 服务

- 服务商预设 + 自定义：`baseUrl` / 模型名 / 温度 / 最大输出 token / 是否流式 / 是否支持视觉 / **思考模式**（跟随服务商 / 关闭 / 开启，给 DeepSeek 这类推理模型用）
- 温度滑块 0–1.2，超过 1.0 会提示「输出可能失稳」——这是踩过坑之后加的上限（见下）
- 密钥只以 `ks:<alias>:<iv>:<ciphertext>` 引用形式存库，明文经 Android Keystore 的 AES/GCM/NoPadding 加解密，密钥材料不可导出
- 支持多套服务并存，其中一个标记为默认

### 数据中心

- 加密导出 `.aibackup`：AES-GCM + PBKDF2（15 万次迭代），**API Key 不包含在备份里**
- 导出范围可选：会话与消息（可只导收藏）/ 长期记忆 / 灵魂画像 / AI 服务配置（不含 Key）/ 日期范围
- 导入前先预览：角色、会话、消息、冲突各多少条；策略三选一——合并（默认）/ 生成副本 / 覆盖
- API Key 需要导入后重新填一次，这是设计上的取舍：宁可麻烦，也不把密钥写进可分享的文件

### 更新

- 设置页「更新」卡片：手动「检查」+「自动检查更新」开关
- 向 GitHub 的 `releases/latest` 取一次版本号，与本机 `versionName` 比大小；只发一个 GET，不上传任何内容
- 启动时静默检查，**一天最多一次**；只有「有新版本」且该版本没提示过才弹窗，同一版本不会反复打扰
- 关掉开关后不再发起任何请求，手动点「检查」也会被拦下（按钮置灰）
- 发行版挂了 `.apk` 资产就直接下安装包，没挂就退回发行版页面

### 设置

- 我的头像：照片选择器 → 裁成方图存 `files/avatar/user.png`，可还原为默认
- 主动消息开关、安静阈值滑块、免打扰起止滑块
- 聊天背景入口、数据中心入口、版本号（读 `BuildConfig.VERSION_NAME`）

- **全应用锁定竖屏**：6 个 Activity 都在清单里写了 `screenOrientation="portrait"`，转手机不会转版式

## 界面结构

```
MainActivity（底栏 4 项）
├── 消息   ConversationListFragment     会话列表（单聊 + 群聊混排）
├── 角色   CompanionsFragment           角色卡片列表
├── AI 服务 ProvidersFragment            服务配置列表
└── 设置   SettingsFragment              头像 / 主动消息 / 背景 / 数据中心 / 关于
二级页（无底栏）
├── MemoryFragment     长期记忆（分类筛选 + 确认启用）
├── SoulFragment       灵魂画像（7 维洞察 + 版本历史）
└── DataCenterFragment 加密导出 / 导入预览
全屏 Activity
├── ChatActivity          聊天（单聊 / 群聊两种模式）
├── CompanionEditActivity 角色创建 / 编辑
└── ProviderEditActivity  AI 服务创建 / 编辑
```

## 架构

### 技术栈

| 项目 | 版本 / 技术 |
|:---|:---|
| 语言 | Kotlin 2.0.21（100%，含约 9600 行主代码） |
| 最低 SDK | 26（Android 8.0） |
| 编译 / 目标 SDK | 35（Android 15） |
| 构建工具 | Gradle 8.10.2 + AGP 8.7.3 + KSP |
| 数据库 | Room 2.6.1（10 张表，schema version 4，带 1→2→3→4 迁移） |
| 网络 | OkHttp 4.12.0 + `okhttp-sse`（流式）、kotlinx.serialization 1.7.3 |
| 异步 | coroutines 1.9.0 + Flow / StateFlow |
| 后台任务 | WorkManager 2.9.1（主动消息、群聊离线推进） |
| UI | Material 3（`Theme.Material3.Light.NoActionBar`）+ ViewBinding + Navigation 2.8.4 |
| 密钥 | AndroidKeyStore + AES/GCM/NoPadding |

### 目录结构

```text
app/src/main/java/com/rabbitc/aicompanion/
├── MainActivity.kt        承载 6 个 Fragment 的导航与底栏
├── core/
│   ├── ai/                服务商解析、OpenAI 兼容客户端、SSE 流、异常
│   ├── backup/            .aibackup 信封、加密读写、导入策略
│   ├── data/              服务商预设
│   │   └── db/            10 个 Entity（含群成员）、DAO、AppDatabase（含迁移）
│   ├── group/             群聊内核：回复协议、群档案 prompt、编排循环、摘要、试跑
│   ├── memory/            记忆抽取（候选 → 确认 → 启用）
│   ├── prompt/            PromptAssembler：人格 + 记忆 + 画像 → system prompt
│   ├── security/          ApiKeyVault（AndroidKeyStore AES-GCM）
│   ├── soul/              灵魂画像分析（7 维 + 证据）
│   └── update/            UpdateChecker（GitHub releases 版本检查）
├── platform/              ProactiveWorker（主动消息）、GroupProactiveWorker（群聊离线推进）
└── ui/
    ├── avatar/            预设头像、自定义头像存取、方图裁剪
    ├── chat/              会话列表、聊天页、消息适配器、群聊适配器与拼合群头像
    ├── group/             建群 / 群设置、群聊试跑（debug）、调试数据
    ├── companion/         角色列表、角色编辑、人格预览、矛盾检测
    ├── data/              数据中心
    ├── memory/ soul/      记忆与画像页
    ├── provider/          AI 服务列表与编辑
    ├── settings/          设置
    └── ViewModelFactory.kt / MetroInsets.kt
app/src/main/res/
├── layout/   29 个布局（activity_ / fragment_ / item_ / dialog_ 前缀）
├── drawable/ QQ 风格背景、气泡、图标（vector）
└── values/   colors / dimens / styles / metro_colors
tools/gen_res.py            批量生成 vector 图标与 drawable 的脚本
```

### 数据模型（Room，10 张表）

| 表 | 作用 | 关键字段 |
|:---|:---|:---|
| `companions` | 角色 | `personalityJson`（标签 + 滑块 + 长文本）、`relationshipStage`、`boundProviderId` |
| `conversations` | 会话 | `companionId`（群聊为 0）、`type`（single/group）、`topic`、`maxRounds`、`avatarPath`、`summary`、`updatedAt` |
| `messages` | 消息 | `conversationId`、`role`、`content`、`analyzed`、`favorite`、`attachmentIds`、`senderId`、`senderName`（快照）、`mentions`、`turnIndex` |
| `group_members` | 群成员 | `conversationId`、`companionId`、`role`（host/member/lurker/readonly）、`stance`（立位卡）、`sortOrder` |
| `memories` | 长期记忆 | `category`、`confidence`、`sourceMessageId`、`confirmed`、`enabled` |
| `soul_insights` | 画像洞察 | `dimension`、`evidenceMessageIds`、`evidenceCount`、`confidence`、`version` |
| `insight_history` | 画像版本 | `insightId`、`version`、`description` |
| `attachments` | 附件元数据 | `messageId`、`localPath`、`mimeType`、`sizeBytes` |
| `ai_providers` | AI 服务 | `baseUrl`、`model`、`temperature`、`thinkingMode`、`apiKeyRef`、`isDefault` |
| `app_settings` | 键值设置 | `key` / `value`（主动消息、群聊离线推进、背景、开关都在这里） |

### 上下文组装

只有被挑中的内容才会发给服务商，`PromptAssembler.buildMessages()` 的顺序固定：

```text
system:
  你是「<角色名>」，当前关系阶段：<阶段>
  互动风格 / 关系动态 / 情绪特征 / 对话表达
  性格强度：主动程度较高(75/100)…
  补充设定
  角色设定资料（文字扮演长文本，截断到 6000 字，注明「不要照搬句子」）
  表达规范：1～4 句、括号动作最多一处 ≤20 字、不要重复句式、不要模仿混乱上下文
  边界：不得生成威胁 / 跟踪 / 情感勒索；调侃不攻击外貌与人格
  你长期记得的关于用户的信息：[分类] 内容 …
  对用户的画像理解（概率性，仅供参考）：[维度] 描述 …
history: 最近 N 条消息（user / assistant 原样回放）
user:    当前输入
```

参数侧还有三道保险：`temperature` 硬夹到 **≤1.2**，`frequency_penalty = 0.3`，`presence_penalty = 0.2`。

### 流式与重试

```text
streamChat() → OkHttp SSE → EventSourceListener
   ├─ delta.content          → StreamEvent.Delta（逐字上屏）
   ├─ delta.reasoning_content → StreamEvent.ReasoningDelta（思考模型，单独展示）
   └─ [DONE]                 → StreamEvent.Completed(fullText, finishReason)
失败重试：仅当「已产出文本为空」且未超过 1 次时重试，
         重试前 setLength(0) 清空缓冲——否则两次生成会被首尾拼成一条。
```

### 群聊编排（`core/group/`）

一轮稳定走满 9 条（3 人 × `callsPerMember`），三人严格轮流、会互相点名接话；一次发言只花一次模型调用。

纯 Kotlin、不碰 Android UI，可以在 JVM 单测里跑（`GroupOrchestratorTest`）：

```text
人类发一句 → 解析 @ → 排队列（被 @ 的在先，其余按群角色权重 + 最久没说的）
  → 并行预取前 3 人（只拿全文，不播）
  → 按队列顺序一个人一个人流式播（同一时刻最多一个气泡在刷新）
  → 每个人回 {"speak","text","next"}；speak=false 就是潜水，next 可以抢下一位
  → 三道闸：轮数（默认 12）/ 调用预算（成员数 × 3）/ 墙钟 90 秒
  → 全员沉默时强制主持人说一句；停下时落一条 system 说明原因
```

- 群档案：「你是群里的公开版，不黏人」+ 群名 / 话题 / 每个成员的立位卡与群作用，每轮都注入；
- 历史映射：自己的发言是 `assistant`，其他人（含人类）是 `user` 的「【名字】内容」，并保持 user/assistant 交替；
- 触发句放在最后一条 system，最后再收一句 user —— 直接当 user 发的话模型会把它原样复述出来；
- 防互刷：相邻两条整条相似或**同一句长句子反复出现**，就换人说；
- 每 10 轮把群摘要滚动更新一次，喂回上下文，50 轮也不会爆 token。

## 关键类

- **`OpenAiCompatibleClient`**：`/chat/completions` 的流式与非流式两条路；请求体里统一夹温度、加惩罚项；`normalizeUrl()` 兼容「填 `https://api.x.com`」和「填 `.../v1/chat/completions`」两种写法。
- **`AiServiceResolver`**：解析某角色该用哪个服务——角色绑定优先，否则全局默认；Key 解密失败会抛 `AiException.Auth` 并给出可操作的文案。
- **`PromptAssembler`**：人格 JSON 解析（兼容旧键「占有欲 → 占有强度」）、system prompt 拼装、长文本截断。纯函数，可在 JVM 单测。
- **`MemoryExtractor` / `SoulAnalyzer`**：两者的结构一样——`buildPrompt()` 造消息、`extract()/analyze()` 发请求、`parse()` 解析宽松 JSON（模型偶尔带 ```json 围栏或多余说明）。解析失败返回空列表而不是崩溃。
- **`ChatViewModel`**：会话读写、流式收集、停止生成、重新生成、删除消息、回复落库后触发「关系阶段推进 + 记忆抽取」。
- **`BackupManager`**：`collectEnvelope()` 按选项攒数据 → `writeEncrypted()` 出 `.aibackup`；`readEncrypted()` 校验魔数 `AIBK` 与格式版本；`preview()` 算冲突；`import()` 按策略落库。
- **`ApiKeyVault`**：AndroidKeyStore 里按别名生成不可导出的 AES 密钥，密文与 IV 拼成 `ks:alias:iv:ct` 存库。
- **`ProactiveWorker`**：读设置 → 判闲置与免打扰 → 让模型写开场白 → 追加到最新会话 → 发 `BigTextStyle` 通知；`triggerTest(30)` 是 debug 专用入口。
- **`GroupOrchestrator` / `GroupPromptAssembler` / `GroupReply`**：群聊内核——编排状态机、群档案 prompt、`{"speak","text","next"}` 结构化回复（容错解析：围栏、前后废话、被截断、误写的 @ 与系统托词都会清掉）。
- **`GroupChatEngine` / `GroupEngines` / `GroupSummarizer`**：Room 落库、端点解析、群摘要滚动；引擎按端点挑生成器（debug 包里 `mock://group` 走假模型，release 永远走真实客户端）。
- **`GroupProactiveWorker`**：群聊离线推进（默认关，15 分钟周期，只在群里安静够久时聊 1～2 句并发通知）。
- **`RichContent`**：把一条消息按 ``` 围栏拆成「文字段 + 代码块」，`svg/html/htm/xml` 四种语言标记为可渲染；未闭合的围栏按普通文字处理（流式输出到一半时不能把半张图当图渲染）。
- **`HtmlPreview`**：每个可渲染块塞一个 WebView 渲染（JS 可跑，但不注入任何 `@JavascriptInterface`，脚本拿不到原生能力）；高度：SVG 按 `viewBox` 算比例、HTML 加载后读 `scrollHeight`；上面盖一层透明 View 接点击（不然滑动列表会误触打开全屏）；`showFullScreen()` 是全屏预览 + 双指缩放。
- **`HtmlExport`**：`saveAsPng()` 把离屏 WebView 画到 Canvas 存相册——WebView 必须 attach 到窗口才会绘制（挂进弹窗 root 再 `translationX` 挪走），未 attach 的 View `post{}` 永远不执行（延迟改用 `Handler`），导出后按内容包围盒裁掉空白（`getBoundingClientRect` 给的是 `zoom` 之前的值，要自己乘系数）。
- **`AvatarLoader` / `UserAvatarStore` / `SquareImages`**：预设下标与 `file:` 路径两种 ref、256px 裁剪保存、按屏幕宽度降采样解码，避免 OOM。

## 构建

```bash
./gradlew :app:assembleDebug          # 日常
./gradlew :app:assembleRelease        # 侧载发布
./gradlew :app:testDebugUnitTest      # 单元测试
```

前置条件：Android Studio Hedgehog 以上、JDK 17、Android SDK 35。

本机 `JAVA_HOME` 若指向失效的 JDK，显式覆盖：

```bash
JAVA_HOME="/c/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleRelease
```

**Gradle 根目录就是仓库根目录**（`settings.gradle.kts`、`gradlew` 都在这层），不要在子目录里执行。

### 签名

`app/build.gradle.kts` 里定义了一个 `official` 签名配置，从 `~/.gradle/gradle.properties` 读四个属性：

```properties
COMPANION_STORE_FILE=keystore/companion-release.jks
COMPANION_STORE_PASSWORD=***
COMPANION_KEY_ALIAS=companion
COMPANION_KEY_PASSWORD=***
```

**没有 keystore 时 release 会回落到 debug 签名**——这样侧载升级能覆盖已装的调试包、聊天数据不丢。真发版前务必配好正式 keystore，否则换机/重装会被签名不一致卡住。

### 发版

版本号改 `app/build.gradle.kts` 的 `versionCode`（+1）与 `versionName`，打好包后用仓库里的脚本发布——它从 Git 凭据管理器取能推 `origin` 的 token，走 REST API 建 release 并上传 APK：

```bash
./gradlew :app:assembleRelease
python tools/release.py --tag v1.0.0 --name "v1.0.0 首个正式版" --notes-file tools/out/notes.md --dry-run
python tools/release.py --tag v1.0.0 --name "v1.0.0 首个正式版" --notes-file tools/out/notes.md
```

`--dry-run` 会校验凭据、APK 是否存在、`versionName` 与 tag 是否一致，不创建任何东西。发布后客户端「检查更新」就能读到这个 tag。

## 安装到设备

```bash
adb devices
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n com.rabbitc.aicompanion/.MainActivity
```

## 调试

```bash
# 主动消息 30 秒测试：只在 debug 包出现「测试主动消息」一行
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 看当前设置（主动消息阈值、免打扰、聊天背景下标）
adb shell run-as com.rabbitc.aicompanion cat databases/ac.db   # 需 sqlite3 或拷出后看

# 截图 / 层级
adb exec-out screencap -p > shot.png
adb shell uiautomator dump /sdcard/u.xml && adb shell cat /sdcard/u.xml
```

常见排查顺序：**回复为空 → 先看 AI 服务页的 Key 是否解密失败**（`AiException.Auth` 文案会直接提示）；**回复很慢 → 关掉流式或换模型**；**回复啰嗦／复读 → 看温度是否超过 1.0**。

## 编码约定

- 界面全部 XML + ViewBinding，Kotlin 只做绑定与逻辑；不写 Compose（`compose` 插件在根脚本里声明了但没用）
- 颜色只引用 `values/colors.xml` 与 `values/metro_colors.xml` 的 QQ 色板，不硬编码色值
- 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（`cornerSize 50%` = 正圆），不要用 `clipToOutline`
- 图标按钮统一 `bg_icon_ripple`（10dp 圆角水波纹），避免 Material 默认的大圆圈反馈
- 滑杆统一 `QqSlider` 样式：4dp 轨道 + 14dp 圆点、无 tick、无 halo、无 stop indicator
- 主操作 `qq_blue + 白字`，次级 `qq_blue_soft + qq_blue_dark`，危险 `qq_danger`
- 公开类与关键方法写中文 KDoc，说明「为什么这么写」而不只是「做了什么」
- 不要把 `content://` URI 持久化到库或 SharedPreferences（授权会失效），文件先复制进 `filesDir`
- 调试入口一律用 `BuildConfig.DEBUG` 包起来，release 不能出现

## 扩展指南

**换一家模型服务**：`ProviderPresets` 加预设 → 「AI 服务」页新建时选它 → 填 Key。协议目前只有 OpenAI 兼容一种（`protocol` 字段已预留 `ANTHROPIC`）。

**加一个性格维度**：`CompanionsViewModel.SLIDERS` 加键 → `activity_companion_edit.xml` 加一行滑块 → `PromptAssembler` 的「性格强度」拼装不用改（按 Map 遍历）→ 需要联动矛盾检测就在 `conflicts()` 里补一条规则。

**让记忆自动生效**：目前 `memories.confirmed / enabled` 默认 false，必须在记忆页确认。要改成自动，得同时改 `MemoryExtractor.extract()` 落库时的默认值和记忆页的空态文案——只改一处会出现「页面说没记忆，但 prompt 里有了」。

**加导出字段**：`BackupModels.BackupEnvelope` 加字段（给默认值，旧文件要能读）→ `collectEnvelope()` 填 → `preview()` 算冲突 → `import()` 落库，四处一起改。

**改气泡样式**：`item_message.xml` + `bg_bubble_ai/user`；长按菜单在 `ChatActivity.showMessageActions()`，加一项记得同时处理 `msg.id <= 0`（流式临时消息不参与操作）。

**改群聊行为**：编排在 `GroupOrchestrator`（停止闸在 `gate()` / `budgetGate()`，排队顺序在 `ordered()`，防互刷在 `PromptOverlap.isRepeating()`），语气与规矩在 `GroupPromptAssembler.buildSystemPrompt()`，回复协议在 `GroupReply`。改完先跑 `./gradlew :app:testDebugUnitTest --tests "com.rabbitc.aicompanion.core.group.*"`，再进设置页「群聊试跑」看内容。

## 已知边界

- 图片消息目前只记录张数与本地路径，**没有做多模态上传**（`supportsVision` 字段已预留）
- 流式停止是客户端断开，服务商侧可能仍会计费
- 记忆与画像都是「一次额外模型调用」，网络差时会延迟几秒，失败静默跳过（不阻断聊天）
- 主动消息依赖 WorkManager 的 15 分钟最小周期，系统省电策略下可能被推迟
- 温度上限 1.2 是经验值：DeepSeek 在 2.0 时会明显退化（词表乱拼、自我模仿上下文的乱码），不要为了「更有创意」调回去
- 没有云同步、没有多设备；换机靠 `.aibackup` 手动导
- 更新检查只读 GitHub 的 release 元信息，没有自建服务器；仓库改名或迁移要同步改 `UpdateChecker.REPO`
- AI 画的图是**在 WebView 里现渲染**的：模型输出里带外链图片/字体会因为断网而空着，prompt 里已要求自包含；导出的 PNG 会剥掉 `<script>`（避免定格到随机一帧），动图只在应用里是活的
- 群聊的内容验收（真实模型下连续围观 20 轮不尴尬）还得用真 Key 跑一遍；没通过之前，机制再稳也只是「能跑」
- 群聊暂时只支持文字，不支持发图片；群聊里不抽长期记忆、不推进关系阶段
- 群聊离线推进默认关闭，打开后会持续消耗额度，且同样受 WorkManager 15 分钟周期与免打扰时段限制

## 许可证

个人项目，暂未选定开源许可证。若要引用代码，请先联系作者。
