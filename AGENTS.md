# AGENTS.md

给接手这个仓库的 AI / 协作者。只写“改代码前必须知道的事”。用户用法看 `doc/01-使用指南.md`，架构细节看 `doc/02-开发指南.md`。

## 0. 快速开始

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleDebug --offline --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk

JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
```

- 当前版本 1.3.25 / versionCode 49。
- 单测 533 项，0 失败 / 5 跳过（`DeepSeekLiveTest` 无 Key 自动 skip）。
- **AI 不操作手机**：只允许 `adb install` 把包装到设备上，交给用户自己点；禁止用 adb 点击 / 滑动 / 输入 /
  `uiautomator dump` / `am start` 启动页面，也不要靠截图替用户验收。UI 行为由用户测试反馈。

## 1. 项目是什么

- 包名 `com.rabbitc.aicompanion`，Android AI 伴侣 App：Kotlin + XML/ViewBinding，无 Compose。
- 本地优先：Room + 本机文件；API Key 用 Android Keystore 加密。
- 单聊 + AI 群聊；角色、关系、长期记忆、记忆画像、主动消息、加密备份、局域网分享。
- **全应用没有一个 Fragment，也没有导航图**：每个页面都是独立 Activity，返回就是系统的返回栈。
  四个根页面平级：消息 `MainActivity`（launcher）/ 通讯录 `ContactsActivity` /
  收藏 `FavoritesActivity` / 设置 `SettingsActivity`，由共用 `view_bottom_nav.xml` + `BottomNav.bind()` 切换：
  点 tab 直接 startActivity 再 finish 当前页、`overridePendingTransition(0,0)` 无动画，
  返回栈里始终只有一个根页。**别引入 Fragment / 多 Screen 容器，也别给根页加返回箭头。**
  消息页顶部原来的「收藏 / 设置」图标已删除，只留右上角「＋」气泡菜单。
- 通讯录 `ContactsActivity`：顶部固定「群聊」入口（独立 `GroupContactsActivity`，不参与 A-Z），
  角色按名字拼音首字母分 A-Z / #，右侧 27 格字母索引拖动跳转；
  拼音首字母走 `core/common/PinyinIndex`（GB2312 一级汉字码位边界，纯 JVM 可单测，别用 Android `Collator`）。
- 层级最多两层深：根页 → 设置 → AI 服务 / 数据中心 / 分享 / 配色 / 主动消息 / 更新 / 关于；
  聊天页 → 聊天设置 → 长期记忆 / 记忆画像。
  要加页面就新建 Activity 并在清单里注册（记得 screenOrientation="portrait"），别再引 navigation。
- 「关于」是独立页（`ui/about/AboutActivity`）：三张卡——作者 / 相关链接（GitHub、B站）/ 作者的故事。
  其中「作者的故事」是全文阅读页（`AboutStoryActivity`），正文来自 `assets/about/story.md`，
  由 `core/about/AboutStory` 按块解析，不在布局里写死段落；卡片上的「约 N 字 · M 节」也是现算的，
  改 md 不用动布局。
- 角色入口有两个：消息页右上角「＋」新建 / 起群；聊天的「≡ / ⋮」进入**聊天设置**
  （角色设置、关系、长期记忆、记忆画像、背景、导出、置顶、隐藏、删记录、删角色 / 解散群）。
  独立的「角色」页已经删除，别再建回来。
- 「聊天背景」「改写记忆」「扮演资料」「附件预览」都是独立页：聊天设置点背景进 `ChatBackgroundActivity`
  （预设 + 自定义，点选即存、即时生效，不在设置页弹 picker）；摘要页点改写记忆进 `MemoryEditActivity`。
  背景仍由 `ChatBackgrounds` 管：单聊 / 群聊各存一份下标，自定义图共用；聊天页 `onResume` 重读生效。
  角色编辑页的「文字扮演资料」是入口行（`rowOpenDoc`），点进去 `RoleplayDocActivity` 合成一页编辑
  （看全文 + 改 + 从文件导入 + 另存 txt），**文字通过 `EXTRA_TEXT` 回传**，角色没落库前不写库；
  长文本编辑页统一「编辑框吃掉剩余高度 + 保存按钮固定底部」，别再用固定 lines 让下面留白。
  点聊天附件（含查找页文件行）进 `FilePreviewActivity`：PDF 走 `PdfRasterizer.renderAllPages` 渲染全部页
  （专供预览的入口：直出 Bitmap、低分辨率 [PREVIEW_EDGE]、上限 [PREVIEW_MAX_PAGES]，
  和给 prompt 用的 `rasterize`(base64/10 页) 分开，别混用），但**显示是单页全屏 + 上一页/下一页翻页**
  （`pdfBox` 全屏舞台占满剩余高度、单张 `ImageView` fitCenter，底部翻页栏，端点按钮置灰；
  翻页只换位图不重渲染），舞台去掉 padding 让整页尽量铺满、不显示文件名条，
  页面用 `ZoomableImageView`（`ScaleGestureDetector` + `Matrix`，双指缩放 / 单指拖动 / 双击放大，
  1x~5x 边界钳制；换页 `setImageBitmap` 自动回 1x，别用 WebView 那套——那是给 SVG/HTML 的）；
  位图在 `onDestroy` 统一 recycle；文档走 `FileTextExtractor` 抽文字
  （预览传 `textLimit=Int.MAX_VALUE` **不截断**，6000 字上限只给 prompt 注入用），判断 md 靠后缀 + 内容特征
  （标题/围栏/表格/粗体/公式，`LatexInlineNormalizer.hasFormula` 统一认四种定界符），
  **md 用 Markwon 4.6.2 渲染**（`core` + `ext-tables` + `inline-parser` + `ext-latex`，LaTeX 块/行内公式
  由 jlatexmath-android 真渲染，`inlinesEnabled(true)`；别再自己写 markdown 解析器——试过，表格/公式吃力不讨好，
  零依赖只约束 `FileTextExtractor` 那条抽取路径）；**公式要在喂给 Markwon 前先过
  `LatexInlineNormalizer.normalize()`**：Markwon 只认同一行的一对 `$$` 与独占行的 `$$` 块，
  通用文档的 `$...$`、`\(...\)`、`\[...\]` 直接给它会原样显示；归一化把行内两种补成 `$$...$$`、
  把 `\[...\]` 转成独占行块级，独占行 `$$` 与代码围栏内的定界符不动（回归 `LatexInlineNormalizerTest`）；
  「另存」写**原始文件字节**（SAF，不申请权限），归一化只影响显示。

## 2. 硬规则

1. 普通页面用 XML + ViewBinding；Kotlin 只做绑定与逻辑。聊天中的动态图片/WebView 可以代码构建，但颜色尺寸引用资源。
2. 强调色**只引用语义属性** `?attr/mcAccent` / `mcAccentDeep` / `mcAccentSoft` / `mcBubble` /
   `mcBubbleDeep` / `mcHead` / `mcPageBg` / `mcRipple`（见 `values/attrs.xml`）。
   五套人群配色在 `values/theme_palettes.xml`，`ThemeStyle.applyTo(this)` 在 super.onCreate() 前套上。
   写死 `@color/qq_blue` 会让「换完配色这一块还是蓝的」。危险色、文字灰阶、白卡片不参与换色。
3. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（50% 圆角），不用 `clipToOutline`。
   「选中」的环**不要**写成 ShapeableImageView 的 stroke：stroke 是压在图上画的，会啃掉头像边缘、
   叠出粗圆角方框的观感。正确做法是外套一层框（角色编辑页 56dp），框的 `background` 用
   `bg_avatar_ring`（oval + 2dp 描边，主色），头像 48dp 居中，中间自然留出空隙。
4. 上传的自定义头像用 `ui/avatar/AvatarSlotView`（自绘 View），**不要**塞进 ImageView：
   ImageView 会按位图自身密度再缩放一次，并且把 drawable 的 bounds 缓存住——刚选完图时
   view 尺寸没变、布局没重跑，照片会按上一张图（24dp 加号）的大小画出来，只剩环中间一个小点，
   退出重进才正常。自绘 view 在 onDraw 里按实时尺寸算圆与矩形，没有这些历史包袱。
5. 图标按钮统一 `bg_icon_ripple`；图标用 vector，不用 emoji / 文字符号。
6. 滑杆统一 `QqSlider`：4dp 轨道、14dp 圆点、无 tick / halo / stop indicator。
7. 不持久化 `content://` URI；相册/拍照先复制进 `getFilesDir()`，只存本地路径。
8. 全应用锁竖屏：所有 Activity 在清单里写 `screenOrientation="portrait"`。
9. 调试入口用 `BuildConfig.DEBUG` 包住，release 不能出现。
10. 不写 Compose；根脚本里的 compose 插件未使用。
11. 公开类与关键方法写中文 KDoc，说明“为什么”而不只是“做了什么”。
12. **AI 不操作手机**：只能 `adb install` 装包让用户自己测；不要用 adb 点击 / 滑动 / 输入 / UI dump / `am start`，也不要截图替用户验收。

## 2.5 性别与头像

- 只有四个选项：男 / 女 / 自定义 / 秘密，**默认「秘密」**，定义在 `ui/avatar/AvatarPresets.kt` 的 `Gender`。
- 存的只有**一个字符串**：`MALE` / `FEMALE` / `SECRET` / `CUSTOM:最多10个字`。
  角色性别在 `companions.personalityJson` 的 `companionGender`，「我」的性别在 `app_settings` 的 `user_gender`。
  空串和旧版本的 `OTHER` 一律读成 `SECRET`，所以没有迁移；**不要再加第二个字段**。
- 「秘密」不等于「未设定」：prompt 里要写成「不必交代、不要猜测；需要第三人称时用 TA」。
  生成那一行的只有 `Gender.describeSelf()` / `Gender.describeOther()`（`RelationCodec` 调用），别在别处拼。
- 三处芯片（设置-我的性别、角色编辑、关系页）都走 `GenderPicker.bind()`：行为只有一份，外观由调用方给。
- 性别只是一条设定，**不参与关系类型**：基友不一定是男生，闺蜜不一定是女生，别在文案里替用户假定。
- 角色编辑页的形象行是「按性别筛出的一组预设 + 一格上传」，上传格是 `AvatarSlotView`，选中环见硬规则 3。

## 3. 单聊上下文（DSH 口径）

**唯一入口**：`core/context/DshContext.assemble()`。不要在 `ChatViewModel` 里另拼消息。

```text
system = PromptAssembler.buildStableSystemPrompt()
history = 完整 user→assistant turns
dynamic = PromptAssembler.buildVolatileContext()  // user-role，<system-reminder> 包住
time = RuntimeTimeContext.render()                // 当前消息前的时钟块
forward = 一次性背景（extraContext），独立 user 消息，只在转发轮出现
current = 当前 user + 当前轮图片
```

- 稳定 system：身份、关系称谓、风格、规范、画图、边界。
- 动态上下文：**扮演长文本（第一个）→ 补充设定 → 称呼 → 好感度 → relation 字段说明 → 情绪 → 记忆 → 画像**；放在历史之后、当前消息之前，整体用 `<system-reminder>` 包住。长文本和补充设定都容易被频繁修改，绝不能进稳定区。
- 时间块：当前时间（ISO + 偏移 + IANA 时区 + 星期）、距上一条模型可见消息的时长；独立 user 消息，紧挨当前消息。
  不用 DeepSeek 专有的 `latest_reminder` 角色——本应用要兼容任意 OpenAI 服务商。
- 情绪只进动态区，进稳定 system 会打穿缓存前缀；状态描述不给数字，只给档位和原因。
- 单聊滚动摘要：`conversations.summary` 存「最近 20 轮窗口之外」的旧对话（≤1000 字，`core/summary/SingleChatSummarizer`），
  由 `DshContext` 作为动态上下文注入；每溢出 `RECOMMENDED_STEP`（推荐 8）轮，在回复落库后或回到聊天页时更新。
  摘要达到 800 字（`COMPRESS_TRIGGER`）后，下一次 `buildMessages` 会明确要求模型压缩到原文的
  60% 左右（`compressTarget`：800→480、1000→600），保留关系、约定和关键事件；不要只靠 `sanitize` 硬截。
  自动滚动、手动压缩和手动改写都会带窗口内最近 20 轮原文作压缩判据（`SingleChatSummarizer.recentTranscript`）：
  相关信息在摘要里多处出现、最近还在聊的，简单压缩合并即可；只有零星一两条且最近没再提的事件，
  改写成抽象画像（性格 / 整体印象），不要继续堆事件细节。
  「聊天摘要」页的「压缩记忆」按钮（单聊专属，群聊不给）：只有达到 800 字才真正调模型，低于 800 字
  点击只提示不用压缩；手动压缩不并入新消息、不推进游标，目标同样是原文的 60%（`compressTarget`），失败不改库。
  `rewriteNow` / `rewriteTarget`（目标 `min(500, 原文 60%)`）保留在 `SingleChatSummarizer` 但已无 UI 入口——
  用户要改短走下面的「改写记忆」自己编辑，别把「改写得更短」按钮加回来。
  摘要页展示字符级信息熵（`SummaryEntropy`，忽略空白/标点，bit/字 + 不同字数），并 `observeById` 实时跟随
  `conversations.summary`：AI 压缩或手动改写落库后，熵值自动刷新。
  摘要输出格式（`appendShapeRule`）：**一段有情感起伏的叙述 + `核心信息点：` 顿号列表**，两段写在同一行。
  别退回干巴巴的事实清单——那样模型照着这个口吻回复会很生硬。核心信息点只是叙述里已有内容的提炼，不引入新内容。
  开关 `chat_summary_enabled` 默认开（`ChatSummarySettings`），关闭后不更新、不注入；聊天设置的「聊天摘要」
  打开独立页 `ChatSummaryActivity`（单聊可开关 + 全文预览，群聊只预览）。群聊摘要（`GroupSummarizer`，200 字 / 每 10 轮）
  也在这页看。摘要**只进动态区**，不进稳定 system。
  **用户亲手改写 / 删除摘要＝改写 / 失去记忆**（`core/summary/UserSummaryEdit`）：不调模型、不读消息，
  只把用户写的文字落库，单聊群聊都在摘要页给「改写记忆」/「删除记忆」（危险色 + 确认）两个入口。
  「改写记忆」已拆成独立页 `MemoryEditActivity`（全屏大输入框，保存后 finish 回摘要页），不是弹窗——
  长文本在弹窗里难改；「删除记忆」仍是页内确认弹窗。
  关键约束：**改写和删除都保留 `summaryCursor` 原值**——游标记的是「已摘要到第几条发言」，清零会让下一次滚动
  把窗口外的旧对话重新摘要一遍，刚删掉的记忆立刻回来，就不是失忆。群聊游标是当前发言数，同理不清。
  用户改写时保留他写的换行 / 列表结构（只 trim + 限 1000 字），因为注入的是动态区，换行不打穿缓存前缀。
  回归见 `UserSummaryEditTest`。
  **压缩思考开关** `chat_summary_thinking` 默认关（`ChatSummarySettings.thinkingMode`：1=关 / 2=开）：
  摘要页单独一个开关，只影响摘要调用（滚动 / 压缩 / 改写），不动聊天的思考设置；默认关是因为摘要不需要思维链、更慢更贵。
- 只发完整轮：半截 user、孤儿 assistant 丢弃。
- 历史图片只留 `[图片]`；只有当前轮带 data-url。
- 转发背景是一次性 user 消息，不落库、不进 system、不进动态快照；字数计入预算；不传时完全不出现。
- 压缩按整轮淘汰：默认 20 轮 / 24k 字符，不拆轮。
- `PromptAssembler.buildMessages()` 是旧兼容入口，不是聊天入口。

**回归**：`DshContextRegressionTest`、`DshPromptAssemblyTest`、`RuntimeTimeContextTest`。改上下文必须全绿。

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

Room 2.6.1，13 张表，schema 13，迁移链 1→13：

- `companions` / `conversations` / `messages` / `group_members`
- `memories` / `soul_insights` / `insight_history`
- `attachments` / `relation_history` / `ai_providers` / `app_settings` / `mood_events`
- `favorites`（schema 13，消息收藏快照；消息删了收藏还在）

硬约束：

- 关系档案在 `companions.personalityJson`，读写必须走 `RelationCodec`，不要手改 JSON。
- 群聊 `conversations.companionId = 0`，成员在 `group_members`。
- 消息 `senderName` 是快照，改名/踢人不回填历史。
- 附件只存本地路径；`encryptedRef` 预留未用。
- 长期记忆：抽取候选 `confidence < 0.85` 直接丢弃，不入库；注入 prompt 也只取 ≥0.85；
  冷启动清掉历史遗留的低可信度待确认（`confirmed = 0`），用户确认过的不动。
  **自动学习记忆 `auto_memory_learn` 默认关闭**，用户在长期记忆页打开后才在回复后抽取。
- AI 服务能力：`supportsVision` / `supportsWebSearch` / `supportsFileParsing`。
  联网搜索勾选只是允许；只有消息命中 `WebSearchTrigger`（帮我搜索 / 搜一下 / 查一下等）才声明 `deepseek_web_search` + `deepseek_read_url`；
  模型文件解析走 `/files` 拿 `file_id`，附件表存 `remoteFileId`，**不再走本地抽取**；
  关闭时保持原来的本地文本 / PDF 路径。

**单聊只有一个会话**：

- 产品口径：一个角色一段会话，不做多会话；想从头再聊就**复制角色**（聊天设置页的「复制这个角色」）。
- 复制走 `CompanionDuplicator.freshCopy()`：人设 / 服务 / 头像照搬，好感度回默认、关系阶段回「初识」，
  聊天记录、长期记忆、记忆画像、情绪、好感度曲线都不带。
- 聊天页**没有会话管理**：不显示会话列表、不能新建 / 切换 / 删除会话。别再加回来。
- `ChatViewModel.ensureConversation()` 永远按角色取最新一段，不许按传入的会话 id 新建第二段。
- 老版本 / 旧备份带进来的多段单聊，由 `ConversationConsolidator.merge()` 在冷启动时并成一段：
  消息全部改挂到最新那段，旧摘要作废重算，其余会话行删除。幂等，可反复跑。

## 6. Prompt 与模型

- 温度硬夹 `0.0..1.2`；UI 超过 1.0 提示可能失稳。
- `frequency_penalty=0.3`、`presence_penalty=0.2`。
- 思考模式：跟随服务商 / 关闭 / 开启。
- HTTP 错误统一走 `classifyHttpError`（聊天 / 群聊 / 记忆 / 画像 / 文件解析共用）：
  400 格式、401 认证、402 余额、408 超时、413 过大、422 参数、429 限流、500/503/504 服务端；
  402 是 `AiException.Balance`，不重试。
- 服务商目录：`ProviderApiClient` 调 `GET /models`（模型元数据）与余额接口（DeepSeek 风格 `/user/balance`，
  Kimi 为 `/v1/users/me/balance`，由 `ProviderCatalog.balanceUrl` 注入；两家响应格式都支持）；
  编辑页选中模型会回填模型名 / 输出上限 / 视觉开关。
- `ProviderCatalog` 统一维护 10 个预设的官方充值页 / 余额接口 / 联网搜索与 Files API 地址；
  卡片「充值」按钮只按目录里的 https 地址开浏览器，自定义服务不显示。没有公开余额 API 的服务商不强行猜接口。
- 提示词模板：`app/src/main/resources/prompts/` 下的 `.tmpl` 文件，由 `core/prompt/template/TemplateEngine`
  渲染（`{{ var }}` / `{% if %}` / `{% for %}` / `{% include %}` / `{# 注释 #}`）；模板随 APK 打包，
  运行时从 classpath 读，不依赖外部文件。`PromptAssembler` / `GroupPromptAssembler` 只负责把数据塞进模板，
  **不要**再把成段提示词写回 Kotlin。改模板后跑 `PromptAssemblerTest` / `TemplateEngineTest` /
  `GroupPromptAssemblerTest`。
  **全部提示词都已是资源文件**（40 个 `.tmpl`）：除了主 system/volatile，时间块 `runtime_time`、
  天气 `weather_block`/`weather_unknown`、情绪 `mood_volatile`、关系 `relation_*`、摘要
  `summary_*`、转发 `forward_*`、群摘要 `group_summary_*`、群聊临时块 `group_*_block` 都在模板里。
  Kotlin 侧只做三件事：算布尔标志 / 拼数据变量 / `render(...).trim()`。
  `{% if %}` 独占一行会多带一个换行：相邻条件块要写成 `{% endif %}{% if x %}` 紧挨着，
  否则注入文本会多空行（见 `summary_roll_user.tmpl`）。
- 语音：聊天页声音图标控制 TTS，默认关闭，**只读之后新到的 AI 回复**；打开/重开只打开开关，
  **不补读任何已有消息**（进聊天页、翻历史、关掉再打开都不会把旧消息念出来）。
  「读不读」的判定收在 `core/voice/SpeechBaseline`，**不要**在 Activity 里自己比 id：
  `messages` 是 StateFlow，初值空列表，拿空帧当基线会让历史消息一到就被当成新回复念出来
  （表现：点进聊天 / 点角色列表就自动播报）；关着播报期间到的回复也照常推进基线，
  重新打开时不会被当成新回复补读。回归见 `SpeechBaselineTest`。
  「读什么」收在 `core/voice/SpeechText`：`content` 里混着 `image` 还原出来的 ```svg / ```html
  源码，直接念会把 `<path d="...">` 逐字符读出来；朗读前必须过 `SpeechText.clean()`。
  纯画图没有文字时洗出来是空串，就不播报。回归见 `SpeechTextTest`。
  播报固定用系统合成（`SystemSpeechOutput`），不调用服务商语音接口、不产生语音服务费；
  `VoiceSettings` 里只剩 `tts_enabled` 一个开关，不要再加「服务商引擎」这一档。
  播报开着时，动态区会注入【语音】提示（`voiceEnabled` → volatile 模板），让模型知道用户真能听到它说话；
  只进可变区，别写进稳定 system，也别让模型每句都强调。
- TTS 绑引擎的两个坑（都踩过）：`tts_default_synth` 为空时 `TextToSpeech(context, listener)` 绑不上，
  日志是 `stop failed: not bound to TTS engine`，一句都念不出来——所以初始化失败会
  `queryIntentServices(TTS_SERVICE)` 取第一个引擎包名显式重绑一次；清单里必须有
  `<queries><intent><action android:name="android.intent.action.TTS_SERVICE"/></intent></queries>`，
  否则 Android 11+ 查不到。引擎确实不可用（没引擎 / 没中文语音包）时弹窗说明并给「去设置」，
  不能静默失败。
- 语音通话功能已**整体删除**：通话页、通话记录页、通话设置页、`call_sessions` 表、
  `[[CALL:id]]` 卡片、ASR（`SpeechInput`/`SystemSpeechInput`/`ProviderSpeechInput`）、
  服务商 TTS（`WavSpeechOutput`/`DeepSeekVoiceClient`）以及「你帮我看看」拍照触发都不在了。
  数据库 schema 12 用 `MIGRATION_11_12` 丢表并清掉遗留卡片消息。别再建回来。
- 位置：设置页默认关闭；开启才请求前台定位（`ACCESS_FINE/COARSE_LOCATION`，不申请后台权限），
  `LocationProvider` 先取 10 分钟内缓存、没有再单次请求并 8 秒超时；`OfflineGeocoder` 用
  `assets/locations/*.json` 做 Haversine 最近邻，城市必取、区县 80km 内才取。只把
  `区县`（没有区县就退回城市）写进 `buildVolatileContext` 的动态区；缓存 24 小时过期。
  **AI 只拿到区县名，街道地址和 GPS 经纬度都不进 prompt**（用户已撤销详细地址功能），天气仍走城市中心点、不读这份描述。
- 天气：**没有单独开关，跟着位置走**（`WeatherRepository.isEnabled` = 位置开启）；用
  `LocationRepository.cachedCityCenter` 的城市中心坐标，不读 GPS。`WeatherClient` 拉 Open-Meteo
  实况 + 3 天预报，`WeatherRepository` 负责缓存（30 分钟刷新、2 小时过期、失败 5 分钟重试）。
  天气块只进 `buildVolatileContext` 动态区，**不进稳定 system**；位置开启但没数据时注入
  `WeatherPrompt.unknown()`，明确让模型说「不知道，别猜」。天气码 / 风向 / 风级由 `WeatherText`
  转中文，**别让模型换算**。位置关掉时 `WeatherRepository.clear()` 清缓存。回归见 `WeatherTextTest` /
  `WeatherParserTest` / `WeatherPromptTest` / `WeatherCachePolicyTest` / `WeatherClientTest`。
- 视觉：provider 勾了 `supportsVision` 才发图片；否则文字占位。
- 长文本最多存 10 万字，注入时整段发送、不再截断；过长时可能触发服务商上下文上限，这是用户明确选择的取舍。
- 单聊输出 JSON：`ChatReply` 解析 `{text, silent, image[], file[], second, relation, mood}`；`silent=true` 表示沉默已读。
  `text` 只放正文，不要 Markdown（星号加粗 / 标题 / 列表 / 表格 / 代码围栏）；图片放 `image`（`type` 为 svg/html，`content` 放源码），文件放 `file`（`name/content`）。
- 主聊天请求统一带 `response_format={"type":"json_object"}`，不按服务商 / 模型名特判；开启联网工具时不带（DeepSeek 只支持 text），后台任务也不带。返回空内容时关闭 JSON 模式重试一次。
- 模型偶尔只回裸的 `{"type":"svg|html","content":"..."}`（不带 `text` / `image` 外壳）：`BareImageJson` 会把它当图，
  `ChatReply` 解析时转成 image、`RichContent` 渲染老消息时转成代码块、`SpeechText` 预览显示 `[图片]` 且不朗读。
  别让这种 JSON 落成正文。
- 模型也会只回裸的 `{"name":"xx.md","content":"..."}`（不带 `text` / `file` 外壳）：`BareFileJson` 把它当附件，
  `ChatReply` 转成 file、`SpeechText` 不朗读。它除了标准解析还有一条宽容路径——模型写 LaTeX 常漏转义
  （`"\int..."` 里的 `\i` 非法），手工提取时**未知转义必须保留反斜杠**，否则公式会被吃掉；
  `ChatReply.repairEscapes` 同理，把结构完整但被 LaTeX 弄坏的 JSON 修好再解析。
  解析不出任何字段的 JSON 对象返回空回复让上层重试，绝不把字段名当正文摊出来（回归 `ChatReplyTest`）。
  **历史消息也要兜底**：解析只发生在回复生成时，修复前已落库的脏消息 `content` 就是整段 JSON，
  装新包不会重刷数据库。`RichContent.parse` 同样识别裸文件 JSON 并把 `content` 还原成正文显示，
  `SpeechText.clean/preview` 读文件内容而非字段名；`BareFileJson.parse` 容忍前后夹解释文字。
  新回复走附件卡片、老消息走显示层还原，两条路径别混（回归 `RichContentTest` / `SpeechTextTest`）。
- 旧 `<<REL:>>` / `<<MOOD:>>` / `<<SPLIT>>` 只保留兼容解析，不再写进 prompt；
  `messages.relationDelta` 保存本轮好感度增量，`moodHint` 保存情绪变化提示，都显示在气泡下方。
- 关系锁定后不改；AI 单次 ±[Affinity.AI_MAX_STEP]（25，允许突然升温 / 急转直下，手动滑杆另算）；
  **改类型没有好感度门槛**，只要给了理由就生效——用户说「不想只做闺蜜、在一起吧」时必须能改成情侣。
  「够不够成熟、是不是用户真的承诺」交给 prompt 软约束（见 `relation_directive.tmpl`），别再用数字卡用户。
  **降格同样自由**：用户说分手 / 绝交 / 闺蜜做不下去时要改成 STRANGER / RIVAL / ENEMY；
  AI 自己情绪上头、真被伤到也能主动降格，不必等用户开口。规则层 `canJumpTo` 不拦任何方向。关系页用滑杆（-100~100）改好感度，松手才落库并写一条 `relation_history`；
  旧的 ±5 按钮已删除，别加回来。

## 7. 群聊

- 纯 Kotlin 内核：`GroupOrchestrator` / `GroupPromptAssembler` / `GroupReply` / `GroupBudget`。
- 一轮：解析 @ → 排队 → 预取 → 逐个流式播 → 三道闸。
- 三道闸：轮数（默认 12，3–50）、调用预算（成员数 × 3）、墙钟 90 秒。
- 群 prompt：稳定区（身份 + 群档案）→ 成员立场/作用 → 自己的扮演资料 → 好感度。
- 防互刷：整条 Jaccard ≥0.9 或长公共片段占比过高就换人。
- 群摘要每 10 轮滚动更新。
- 群聊不抽长期记忆、不推进关系。
- 群图片：成员服务不支持视觉时降级为文字占位，不能让整轮 400。
- **建群 / 群设置同一个 `GroupEditActivity`**（`conversationId=0` 是新建）：两项设定**建群时就能设，不必建完再进设置**——① 机器人连续发言轮数滑块（`roundsGroup`：创建 / 编辑都 `isVisible=true`，默认 12、3–50）；② 每个成员的作用（主持人 / 常驻 / 潜水 / 只读）：创建时勾上成员即显示角色 chip（默认第一个主持人、其余常驻），点 chip 走 `pickCreateRole()` 只改内存 `picked`，保存时按 `picked[id]` 落 `group_members.role`；编辑时走 `showMemberActions` / `pickRole` 直接改库。`picked` 是 `LinkedHashMap<id, role>`，不是布尔勾选。选作用统一走独立页 `GroupRolePickActivity`（四个选项 + 圆点，点一项回传 role；返回键取消），文案只在 `GroupRoleOptions` 里维护一份，别再退回单选 Dialog。

## 7.5 文件能力

- 用户发文件给角色，**只做「读」不做「写」**：模型永远不产出 docx/pdf，要留档就走导出。
- 路线按格式分：文本 / docx / xlsx **抽文本**（`zip` + SAX，零依赖）；PDF **渲染成图**
  （`PdfRenderer`，最多 10 页，长边 1600、JPEG 80）。
- 抽取在 `core/files/FileTextExtractor`，纯 JVM，可单测；PDF 在 `PdfRasterizer`（Android 专有）。
- 硬约束：**文件正文只进当前轮**，历史留 `[文件: 名字]` 占位；6000 字截断；字数计入上下文预算。
- 附件仍是同一套：`attachments` 表 + `attachmentIds`，文件落在 `files/attachments/doc_<时间戳>/原名`。
- 展示分两类：图片继续走 `ImageMessages` 图片网格；文档走 `FileCards` 卡片，按扩展名区分代码 / PDF / Word / Excel / 文本，卡片显示文件名、大小和「已发送 / 已收到」。
- `.py` / `.kt` / `.js` 等代码文件用 `</>` 图标和蓝色系；目前点卡片只提示文件已保存在本机，没有外部打开器。
- 导出：能力在 `ConversationExporter`（纯 JVM、有单测）；会话管理弹窗已随「一个角色一段会话」下线，目前没有 UI 入口。

## 7.6 转发系统

- 只做摘要引入，不做原文转发：先 `core/forward/ForwardSummarizer` 用廉价调用压成第三人称要点，再交给 `DshContext.assemble(extraContext = ...)`。
- 注入块必须写「你不在场」「这不是你的经历」「不要模仿」；解析失败 fail-closed，不把原文带进 prompt。
- 转发轮走 `ChatViewModel.sendWithBackground()`：`MessageEntity.analyzed = true`，`afterReply(skipBackgroundLearning = true)`，跳过关系演化与记忆提取。
- 背景不落库，只在当前请求出现；群聊摘要带 `groupContext`。
- 能力保留在 `ChatViewModel.sendWithBackground()` + `ForwardSummarizer`；原入口（会话管理弹窗）已删除，当前没有 UI 入口。

## 7.7 情绪系统

- 纯 append 的 `mood_events`（schema 7）：v / a / tension / why / cause，按角色参数惰性衰减，不写回、不跑后台衰减任务。
- 角色参数从 `personalityJson` 推：冷淡 / 中性 / 敏感三档 τ 与 variability，依恋风格控制「抗议 / 回避」表达方式。
- 模型在 JSON 的 mood 字段里写 v/a/cause/why；客户端解析、落表。`why` 必须是评价不是事件原文。
- 只有 `|Δv| ≥ 0.15` 才落记录；同一评价 6 小时内重复，第二次起减半；tension 平时只增，只有哄好才清零。
- AI 主动性成套：沉默默认关（24h 冷却、3–15 分钟封顶、只能由伤害性事件触发）、已读状态位（不落库，从 tension + 最后用户消息推导）、哄（复用评价层，小额 +2 好感度）、连发两条（一次调用拆两个气泡，群聊禁用）。
- 沉默期间 UI 只显示「已读」：不显示「正在输入」、不显示占位文字、不做一次性说明、不做推送。
- 情绪 UI 只在关系页展示最近 24 小时，不给小数；开关在关系页，不允许手调情绪。

## 7.7.1 表达口径（2026-12 调整）

- **不主动报概率 / 百分比数字**（如「下雨概率 96%」）：`rules_expression.tmpl` + `WeatherPrompt` 都写了，用「很可能 / 可能会 / 说不准」代替，用户明确问才说数字。
- **括号尽量不用**：`rules_expression.tmpl` 要求括号里只放客观可见的说明性动作，禁止写情绪 / 心理 / 想法（「眼眶发热」「心里又酸又佩服」「想了一下」）。情绪用正文平实表达或干脆不说。
- **生气可以完全不回复**：`rules_json.tmpl` + `MoodPrompt` 明确告诉模型 `silent=true` 是合法选择，不必勉强开口、不必解释。`ChatReply.silent` → `afterReply` 只落已读占位，链路已通，别再加「必须回复」的兜底。
- **公式走文件通道**：正文不许 Markdown，模型却爱把 `$$...$$` 塞进气泡显示成乱码。`rules_json.tmpl`（**仅单聊** `json=true` 加载，群聊不解析 `file`，别挪进共用模板）要求需要公式 / 推导时写成 `.md` 放进 `file` 数组，正文只用自然语言说明。`ChatViewModel.saveReplyFiles` 落库 → 点附件走 `FilePreviewActivity` 渲染公式。回归 `FormulaFilePromptTest`。

## 7.7.2 位置（详细地址功能已撤销，代码留作后续预览）

- 总开关 `LocationRepository`（设置页「让 AI 知道我的位置和当地天气」，默认关）：离线 `OfflineGeocoder` 只给「城市 · 区县」，`cachedDescription()` 只把这一个区县名注入 prompt（如 `深圳市宝安区`）。**设置页不再有「用坐标获取详细地址」开关，`cachedDescription()` 不拼街道地址、不拼经纬度，AI 拿不到具体地址和 GPS**（用户明确撤销，做到这个状态即可，其他功能保留）。
- 精确 GPS 从不出本机、不进 prompt；天气走 `cachedCityCenter` 的城市中心坐标，不读这份描述。
- `core/location/DetailedAddressClient.kt` + `DetailedAddress.kt` + `DetailedAddressTest.kt` **代码保留**（Nominatim 反查街道地址、纯函数解析 display_name），但**当前无调用方、不接入设置页和 prompt**——留作后续「预览功能」用。要恢复时再接回 `refresh()` 与开关；Nominatim 约 1 req/s，别轮询。

## 7.7.3 工具调用桥接层（预留）

- `core/tool/` 是 function calling 的骨架：`ToolRegistry` 负责声明 / 解析 / 分发，`ReservedTools` 列了逆地理 / 附近公交地铁 / 换乘三个**默认 disabled + 未实现**的规格，`ChatToolGate.ENABLED=false` 写死。
- 现在聊天请求**不带**这些工具，也不执行；将来要接能力时：实现 `ToolHandler` → `register(spec.copy(enabled=true))` → 打开 gate，别再改 prompt / 解析链路。
- 和 DeepSeek 服务端工具 `deepseek_web_search` 是两条独立路径，别混。

## 7.8 老版本本机模型清理

- 本机模型功能整体下线：没有 JNI / llama.cpp / `LOCAL_LLAMA` 协议，也没有模型管理页和 AI 服务页入口；只保留 OpenAI 兼容 HTTP 一条路径。
- 升级上来的老设备由 `LegacyLocalModelCleanup` 在冷启动清理：按协议值删 `ai_providers` 里的 `LOCAL_LLAMA` 服务、清 `companions.boundProviderId` 绑定、默认服务被删则补一个（表空则清零），并删掉 `files/models/` 整个目录。幂等，可每次启动都跑。
- 清理只认协议值，云端服务同名不动；`nextDefault()` 是纯函数，回归见 `LegacyLocalModelCleanupTest`。别再把本机协议加回 `AiProtocol` 或数据库。

## 7.9 消息列表交互

- 会话行侧滑露出「置顶 / 隐藏会话」（**没有「标为已读」**：未读在打开聊天时自动清零，不做手动入口）；置顶后第一个按钮变为「取消置顶」，置顶行带浅灰底色；长按弹同一组菜单。
- 长按菜单走 `ConversationActionPopup`（QQ 那种贴着会话行的深色横条 + 小三角，**不是居中 Dialog**）：优先弹在行上方、上方不够才翻到下方，三角尖端对准行中心；列表一滚就 dismiss；和消息气泡的 `MessageActionPopup` 是两套，一个浅色图标宫格、一个深色纯文字横条，别混用。
- 置顶与未读存在 DB：单聊挂 `companions`，群聊挂 `conversations`（schema 12）；列表先按置顶再按更新时间排。
- 「隐藏会话」不是删除：角色 / 群和聊天记录都保留，只从主列表收起，底部出现一个「隐藏会话」聚合入口，未读数是所有隐藏会话之和。
- 点聚合入口进独立页 `HiddenConversationsActivity`（QQ「群助手」那种聚合页），一屏列全被收起的会话，带头像 / 摘要 / 未读，点一条恢复并打开；右上角「…」与长按都给「全部恢复」。别退回列名字的居中 Dialog。
- 新消息未读 + 系统通知统一走 `ConversationNotifier`：单聊点通知直达角色会话，群聊直达群会话；`ConversationPresence` 判断用户是否正停在对应聊天页，正在看就不打扰。
- 首次进主页申请 `POST_NOTIFICATIONS`；用户已在你正在看的会话里时，Worker 和聊天回复都不加未读、不发通知。
- 气泡正文显示前统一走 `RichContent.normalize()`：连续 3 个以上换行压成一个空行。
  关系 / 情绪哨兵和 SVG 围栏被剥离后会在原位置留下空行，不归一化就会在气泡中间出现一大段空白。
- 消息长按菜单：`复制 / 引用 / 收藏 / 多选 /（重新生成）/（标记记忆）/ 删除`。
  重新生成只给单聊 assistant，标记记忆只给单聊 user，system 提示只留删除。`favorite` 列仍是历史遗留，
  收藏走 `favorites` 表（快照），**不要**再用消息上的 `favorite` 列。菜单列宽固定 64dp，
  最后一行不足四个时靠左对齐；**不要**用裸 `View` + `WRAP_CONTENT` 高度补占位——裸 View 在
  AT_MOST 下会量成整个可用高度，把菜单拉成一整屏。
- 引用：`messages.quoteId / quoteSender / quoteTime / quoteContent` 存发送时的快照，气泡里画引用块、
  点它滚到原消息；**当前消息的引用块会进 prompt**（`core/context/QuoteNote`：发送者 / 时间 / 内容 /
  `[图片]`、`[文件]` 占位），历史消息不重复注入，避免同一段原文在上下文里出现两次。
  引用的快照内容在引用时就把图片 / 文件信息拼进去，所以界面引用块和模型看到的是一致的。
  引用块不另铺底色，背景跟气泡一致；左侧 3dp 竖线由 `bg_quote_block` 画在引文列上，竖线贴着正文
  内边距（气泡 paddingStart），引文再缩进 12dp；`stretchQuoteBlock()` 把块宽回填成气泡内容宽
  （`bubble.width - paddingStart - paddingEnd`），右侧箭头也停在正文内边距上。
  **必须用 `doOnNextLayout`**：`doOnLayout` 在 holder 复用时若气泡已经 layout 过会立刻拿上一条消息的宽度，
  新正文撑宽气泡后引用块就停在旧宽度（表现：右边比气泡短一截）。
- 多选：输入区换成 `selectBar`（取消 / 已选 N 项 / 全选 / 复制 / 删除），勾选状态由 Activity 维护、
  适配器只负责画；批量复制只拼正文，批量删除走 `deleteByIds`。返回键先退出多选。
- 收藏夹：消息页标题栏右侧一个「爱心文件夹」小图标（不占列表行），点进 `FavoritesActivity`；
  每页 20 条，页码统一走 `Paging`。支持内容搜索 + 时间筛选（全部 / 今天 / 近 7 天 / 近 30 天，
  按收藏时间的本地自然日算，纯函数在 `FavoritesFilter`）；点一条复制、长按可选复制 / 删除，
  「管理」模式可多选删除（只删收藏，不动聊天记录）。
- 文字气泡本体和 `bubbleContainer` 都要挂长按：只挂容器时 TextView 可能先吃掉事件；图片走 `ImageMessages.render(onLongPress)`，别重复触发。
- 长按菜单走 `MessageActionPopup`（贴着气泡的 PopupWindow + 小三角，下方放不下才翻到上方，菜单不压住被长按的气泡），**不要用 Dialog**：
  回调要把被长按的 View 一起传进来当锚点，列表一滚就 dismiss；三角位置按 popup left 算，不是屏幕坐标。

## 7.10 记忆画像

- **画像分析总开关 `soul_enabled` 默认关闭**；关闭时不注入画像、不自动更新、手动「立即分析」也会提示已关闭。
- 自动更新是增量：最近 12 条 + 当前启用维度 + 本轮新记忆，`maxOutputTokens ≤ 600`，只输出变化的维度，没变化返回 `[]`。
- 触发信号（任一）：本轮新增长期记忆 / 关系变化 / 情绪事件（|Δv| ≥ 0.15）/ 连续 6 轮未更新。
- 开关 `soul_auto_update` 默认关；同一角色 10 分钟冷却、每天最多 20 次；失败静默，不影响聊天。
- 入库统一走 `SoulStore.apply()`；自动更新 `respectDisabled = true`，用户停用的维度不会被偷偷打开。
- 「记忆」页顶部展示「记忆画像」概览（启用维度前 4 条），点整块进画像页看证据与版本历史。
- 群聊不抽记忆、不推进关系，因此不触发自动画像更新。
- 回归：`SoulUpdatePolicyTest` 6 项。

## 7.11 查找聊天记录

- 入口在聊天设置「查找聊天记录」，页面 `ChatHistorySearchActivity`；单聊 / 群聊共用，**结果只在搜索页显示**，不回到聊天主界面。
- 三个页签：聊天记录 / 图片 / 文件。聊天记录复用 `MessageAdapter` 的气泡样式（时间分隔、图片网格、文件卡片），按时间正序；图片 / 文件走 `HistoryMediaAdapter`，**按日期倒序**（最新的一天在最上面）并分组。
- 页签下方的搜索框只对「聊天记录」生效，按正文过滤；日期筛选对所有页签生效，`HistoryDates` 统一「今天 / 昨天 / 月日 / 跨年」口径。
- 数据一次读进内存（`messageDao.getByConversation` + `attachmentDao.getAll`），换页签 / 关键词不反复查库；不新增表。
- 附件分类只看 `FileCards.isImage`：图片进网格，其余进文件行。
- 图片页签还包含 **AI 画图**：assistant 正文里的 ```svg / ```html 围栏用 `RichContent.parse` 抽出来，交给 `HtmlPreview` 渲染；点开走 `HtmlPreview.showFullScreen`，和聊天页完全一致（可保存图片 / 源文件）。

## 7.12 长期记忆页

- 长期记忆页支持**内容搜索 + 可信度筛选**（全部 / 高可信 ≥90% / 低可信 <90%，阈值在 `MemoryConfidence.THRESHOLD`），筛选叠加在当前分页上。
- 分页：每页 20 条，底部「上一页 / 第 x/y 页 · 共 n 条 / 下一页」；页码 / 切片 / 文案统一走 `core/common/Paging`。
- 右上角「管理」进入批量模式：可全选（当前筛选结果全部页）、批量启用、批量停用、批量删除；批量操作走 `MemoryDao.setEnabledByIds` / `deleteByIds`，不逐条刷列表。
- 筛选规则抽在纯函数 `MemoryViewModel.filter(all, tab, query, confidence)`，单测 `MemoryFilterTest`；UI 不要在页面里另写一套。
- 点记忆条目的「编辑」进独立页 `MemoryEntryEditActivity`（带 `memoryId`，用 `MemoryDao.getById` 读）：内容 + 分类标签，保存只改 `content` / `category`，置信度 / 确认 / 启用状态不动。**原先是小弹窗，已拆页**；`dialog_memory_edit.xml` 删除。

## 7.13 记忆画像页

- 画像洞察同样支持可信度筛选（全部 / ≥90% / <90%）与分页（每页 10 条），和记忆页共用 `MemoryConfidence` / `Paging`。
- 「立即分析」/ 自动更新后的列表刷新要走筛选 + 分页的同一个 `renderInsights()`，不要直接 `adapter.submitList(insights)`。
- 两个弹窗已拆成独立页：**修改描述** → `SoulDescEditActivity`（带 `insightId`），保存口径同原 `SoulViewModel.editDescription`：先写一条 `InsightHistoryEntity` 历史版本再 `version + 1`；**查看证据** → `SoulEvidenceActivity`（带 `insightId`），按 `evidenceMessageIds` 读消息、**用聊天气泡样式**（`bg_bubble_user/ai` + 头像，用户靠右 / 角色靠左，内容走 `SpeechText.preview`）展示，不再是纯文本弹窗。`dialog_text_edit.xml` 删除；历史版本弹窗保留。
- 证据消息页的头像必须和聊天页同源：从 insight 的 `companionId` 取 `CompanionEntity.avatarUri` 走 `AvatarLoader.bind`，「我」走 `UserAvatarStore.bind`；**不要用布局里的静态 `@drawable/avatar_f1/user`**（那是没有角色上下文时的兜底，这里上下文齐全）。

## 7.14 多选勾选框（单聊 / 群聊）

- 多选模式的圆形勾选框是 **`messageArea` 里的浮层**（`layout_gravity="start|top"`），**不要放回 `messageRow`**：用户消息 `gravity=END` 会把整行推到右边，行内勾选框会跟着跑到气泡左侧；浮层才能像微信那样把勾选列钉在屏幕最左。
- 多选时给 `messageRow` 让出左内边距（单聊 `updatePadding(left=40dp)`，群聊 `setPadding(40dp,…)`），避免气泡压住勾选框；非多选 / 复用时清回 0。
- 整行、气泡本体、勾选框都可点选（`onToggleSelect`）：勾选框不在 `messageRow` 内，点击不会冒泡，必须单独 `setOnClickListener`；每条 bind 开头先 `setOnClickListener(null)` 清掉复用残留。群聊 `removeAllViews()` 重建行时**不要**再 `addView(selectionCheck)`（它已不在 `messageRow` 里）。

## 8. 测试与构建

```bash
./gradlew :app:assembleDebug --offline
./gradlew :app:testDebugUnitTest --offline
tools/install.sh            # 编译 + 装到真机 + 拉起（多设备时真机优先，-s 指定）
python tools/mock_ai_server.py --reverse   # 本地假 AI 服务器：不联网、不花 token
```

- 现在 533 项，0 失败 / 5 跳过（含「一个角色一段会话」的 `CompanionDuplicatorTest`）。新增 `NicknamePromptTest`（称呼只进可变区）、
  `FileTextExtractorTest` / `FilePromptTest` / `ConversationExporterTest` / `MockServerFileTest`、
  转发链路的 `ForwardSummarizerTest` / `ForwardContextTest` / `ForwardMockServerTest`、
  情绪系统的 `MoodDirectiveTest` / `MoodDynamicsTest` / `MoodPromptTest` /
  `MoodCurveTest` / `AppraisalTest` / `MoodMockServerTest` / `SilenceContextTest`，
  老版本本机模型清理的 `LegacyLocalModelCleanupTest`，消息列表的 `ConversationListUiTest`，
  文件卡片的 `FileCardsTest`，以及关于页的 `AboutStoryTest`（解析 / 摘要 / 字数 / 节数）、
  性别的 `GenderAndAvatarTest`（四种取值编码与回落）和 `RelationPromptTest`（性别进 prompt 的口径），
  以及服务商能力目录的 `ProviderCatalogTest`（充值 / 余额 / 联网 / Files 地址）和
  `ProviderApiClientTest` 新增的显式余额 URL、Kimi 余额格式解析，
  以及位置链路的 `OfflineGeocoderTest`（Haversine 最近邻 / 城市区县文案），
  以及天气链路的 `WeatherTextTest` / `WeatherParserTest` / `WeatherPromptTest` /
  `WeatherCachePolicyTest` / `WeatherClientTest`，
  以及单聊滚动摘要的 `SingleChatSummarizerTest` / `SummaryPromptTest`、信息熵的 `SummaryEntropyTest`、
  记忆筛选的 `MemoryFilterTest`、分页的 `PagingTest`、查找聊天记录的 `HistoryDatesTest`、
  裸图片兜底的 `RichContentTest`，以及引用进 prompt 的 `QuoteNoteTest` 和 `DshContextRegressionTest`
  里「引用块只注入当前消息」的用例、收藏筛选的 `FavoritesFilterTest`、模板引擎的 `TemplateEngineTest`。
- 假 AI 服务器：`tools/mock_ai_server.py`，OpenAI 兼容 + SSE，端口默认 8000；
  触发词见文件头（`#error` `#slow` `#think` `#dirty` `#long` `#img` `#file` `#mood`），
  见到 `【转发摘要任务】` 会回固定第三人称 JSON，`--dump <dir>` 把每次请求落盘，
  用来核对「可变区到底注入了什么」。
- 端到端验证：先起 mock 服务器，再
  `MOCK_AI_PORT=8123 ./gradlew :app:testDebugUnitTest --tests "*MockServer*Test*" --rerun-tasks`
  （不设 `MOCK_AI_PORT` 时这两条测试自动跳过，CI 不依赖端口）。
- DSH：`DshContextRegressionTest`、`DshPromptAssemblyTest`。
- 群聊：`GroupOrchestratorTest`、`GroupBudgetTest`、`GroupPromptAssemblerTest`、`GroupReplyTest`。
- 关系：`RelationProfileTest`、`RelationRulesTest`、`AffinityCurveTest`、`RelationEndToEndTest`。
- 发布：`python tools/release.py --tag vX.Y.Z --notes-file ...`，先 `--dry-run`。

## 9. 已知坑

- 改了聊天上下文但 UI 没变：确认 `ChatViewModel.buildPayload()` 真的走 `DshContext`，没有旧 `PromptAssembler.buildMessages` 残留。
- 回复为空先查 Key 解密；回复慢先关流式；回复啰嗦先查温度和历史乱码。
- 图片消息不是纯文本：别在 `bindBubble` 里只设 `text`。
- Windows/Git Bash：Gradle 必须用 Android Studio 的 `jbr`（系统 JDK 22 会直接失败）；`adb` 要 `MSYS_NO_PATHCONV=1`，`adb push/install` 只认 `C:/...` 或 `D:/...` 这种正斜杠盘符路径，`/c/...` 会报 cannot stat。`tools/install.sh` 已经全包了。
- 群聊停止只停当前气泡；排队中的预取可能仍落一条。
- `DeepSeekLiveTest` 无 Key 应 skip，不要让它记失败。
- 转发背景误进记忆 / 关系演化时，先查 `sendWithBackground()` 是否置 `analyzed = true`，且 `afterReply()` 是否传了 `skipBackgroundLearning = true`。
- 情绪哨兵漏进气泡：所有展示/历史入口都走 `RelationDirective.parseAndStrip()`，它内部会顺手剥 MOOD / SPLIT / SILENCE；新入口别直接读 `msg.content`。
- 缓存前缀突然全失效：查 `MoodPrompt` 有没有被误加进 `buildStableSystemPrompt()`，它只能进动态区。
- 文档只保留当前用法；历史看 `git log`，旧笔记在 `doc/archive/`。
