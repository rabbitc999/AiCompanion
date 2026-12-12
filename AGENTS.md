# AGENTS.md

给接手这个仓库的 AI / 协作者。只写「改代码前必须知道的事」——硬规则、口径、踩过的坑。
用户用法看 `doc/01-使用指南.md`，架构细节看 `doc/02-开发指南.md`，插件开发看 `doc/03-插件开发.md`。

## 0. 快速开始

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleDebug --offline --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
```

- 版本 1.5.10 / versionCode 70；单测 810+ 项，0 失败 / 5 跳过（`DeepSeekLiveTest` 无 Key 自动 skip）。
- **AI 不操作手机**：只允许 `adb install`，禁止点击 / 滑动 / 输入 / UI dump / `am start` / 截图替用户验收。UI 行为由用户反馈。

## 1. 项目是什么

包名 `com.rabbitc.aicompanion`，Android AI 伴侣 App：Kotlin + XML/ViewBinding，无 Compose、无 Fragment、无导航图。本地优先：Room + 本机文件，API Key 用 Keystore 加密。单聊 + AI 群聊，角色 / 关系 / 长期记忆 / 灵魂画像 / 主动消息 / 加密备份 / 局域网分享。

**分发口径**：不打算上架任何应用商店（Google Play / 国内应用市场 / App Store 均不上），只通过 GitHub Releases 发布 APK 供下载侧载。release 无正式 keystore 时回落 debug 签名，覆盖安装保数据。

**页面结构**（改动前必读）：每个页面是独立 Activity，返回就是系统返回栈。三个根页平级：信息 `MainActivity`（launcher）/ 联系人 `ContactsActivity`（原「角色」）/ 设置 `SettingsActivity`，共用 `view_bottom_nav.xml` + `BottomNav.bind()` 切换（startActivity + finish + 无动画，栈里始终只有一个根页）。收藏 `FavoritesActivity` 改为二级页：入口在消息页标题栏「＋」左侧的收藏图标，不再占底部 tab，页面本身也不显示底部导航。**别引入 Fragment / 多 Screen 容器，别给根页加返回箭头。** 层级最多两层：根页 → 设置 → 二级页；聊天页 → 聊天设置 → 记忆 / 画像。加页面就新建 Activity 并在清单注册（`screenOrientation="portrait"`），别引 navigation。

- 通讯录：顶部固定「群聊」入口（独立 `GroupContactsActivity`，不参与 A-Z），角色按拼音首字母 A-Z / #，右侧 27 格索引拖动跳转；拼音走 `core/common/PinyinIndex`（GB2312 码位边界，纯 JVM，别用 Android `Collator`）。
- 角色入口两个：消息页「＋」新建 / 起群；聊天的「≡ / ⋮」进**聊天设置**（角色、关系、记忆、画像、背景、导出、置顶、隐藏、删记录、删角色）。独立「角色」页已删除。
- 「聊天背景」「改写记忆」「扮演资料」「附件预览」都是独立页。背景由 `ChatBackgrounds` 管：**单聊 / 群聊全局共用一份下标**（键 `chat_bg`，读取时回落老键 `group_chat_bg`），自定义图也共用；入口在设置主页、聊天设置页，以及配色样式页（该页直接选，不跳二级页）。聊天页 `onResume` 重读。长文本编辑统一「编辑框吃掉剩余高度 + 保存按钮固定底部」。
- 「关于」独立页三张卡（作者 / 链接 / 故事）；故事全文读页 `AboutStoryActivity` 正文来自 `assets/about/story.md`，`core/about/AboutStory` 按块解析，字数 / 节数现算，改 md 不动布局。

## 2. 硬规则

1. 普通页面 XML + ViewBinding；Kotlin 只做绑定与逻辑。聊天中的动态图片 / WebView 可代码构建，但颜色尺寸引用资源。
2. 强调色**只引用语义属性** `?attr/mcAccent` / `mcAccentDeep` / `mcAccentSoft` / `mcBubble` / `mcBubbleDeep` / `mcHead` / `mcPageBg` / `mcRipple`（`values/attrs.xml`）。五套配色在 `values/theme_palettes.xml`，`ThemeStyle.applyTo(this)` 在 super.onCreate() 前调用。写死 `@color/qq_blue` 会换色失效；危险色、文字灰阶、白卡片不参与换色。
3. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（50% 圆角），不用 `clipToOutline`。选中环**不要**写成 stroke（会啃掉边缘、叠出粗圆角方框）：外套一层框（编辑页 56dp），框背景用 `bg_avatar_ring`（oval + 2dp 描边），头像 48dp 居中。
4. 上传头像用 `ui/avatar/AvatarSlotView`（自绘 View），**不要**塞 ImageView：ImageView 会按位图密度二次缩放并缓存 bounds，刚选完图会画成小点，退出重进才正常。
5. 图标按钮统一 `bg_icon_ripple`；图标用 vector，不用 emoji / 文字符号。
6. 滑杆统一 `QqSlider`：4dp 轨道、14dp 圆点、无 tick / halo / stop indicator。
7. 不持久化 `content://` URI；相册 / 拍照先复制进 `getFilesDir()`，只存本地路径。
8. 全应用锁竖屏：所有 Activity 在清单里写 `screenOrientation="portrait"`。
9. 调试入口用 `BuildConfig.DEBUG` 包住，release 不能出现。
10. 不写 Compose（根脚本的 compose 插件未使用）。
11. 公开类与关键方法写中文 KDoc，说明「为什么」而不只是「做了什么」。
12. **AI 不操作手机**（见 §0）。
13. **不加没必要的说明性文字**：卡片标题、行名已经说清的，不再补 tagline / 副标题 / 引导句。默认先删，不要先加；只有操作后果不明显或有风险时才配一行，且只写后果，不写功能介绍。

### 2.1 页面风格（用户定稿，AI 照做）

这是用户手改页面后的版式口径。先按这套做，别自己发明入口层级，也别补说明文字。

**骨架**

- 二级页统一：`headBar`（返回按钮 + 标题）→ `ScrollView`（`paddingStart/End=page_margin`、`paddingTop=gap_8`、`paddingBottom=page_margin`、`scrollbars=none`、`clipToPadding=false`）→ 纵向 `LinearLayout` → 若干 `QqCard`。
- 每张 `QqCard` 第一项必须是 `QqSectionTitle`，标题写「这件事是什么」，不要写「点击这里进入什么」。
- 卡片间距由 `QqCard.layout_marginBottom` 统一给；新写页面不要再给卡片加 `layout_marginTop`（会翻倍）。历史页已有的 `marginTop` 不是样板，别照抄。
- 白卡里不叠白卡：列表项行若复用带 `@drawable/bg_card` 的行布局，代码里必须把 `row.root.background = null` 再塞进卡片。需要次级层次用 `QqInnerCard`（浅灰 + 圆角），不要加描边。

**行类型只有四种，别混着造**

1. **入口行**（仅设置主页这类根页用）：左 40dp 图标（8dp padding、`?attr/mcAccentDeep`）+ 中间粗体 `QqBody` 标题 + `QqMuted` 12sp 一句说明 + 右 16/18dp `ic_chevron_right`（`qq_muted`）；行间 `QqRowDivider`。整卡可点。
2. **选择行**（配色 / 背景这类「点一下就生效」的页）：左视觉凭据（三个 14dp 色点，或 64×48 预览图）+ 中间粗体 `QqBody` 名称 + 右选中勾（`✓` 或 `ic_check`，`?attr/mcAccentDeep`）。**没有图标、没有副标题、没有箭头、没有 tagline。**
3. **开关行**：`QqRow` + `QqBody` 标签 + `MaterialSwitch`；默认不写说明文字，只有后果不明显时才配一行。
4. **动作行**（记忆页那种）：50dp 居中 `TextView` + `QqRowDivider`；危险操作用 `@color/qq_danger`。

**配色样式页（`ThemeStyleActivity`）当前定稿**

- **只有两张平级卡**：`主题配色`（`styleList`）和 `聊天背景`（`bgList`）。两者都是「标题 + 行列表」，在本页直接选；互不联动（粉色主题配浅灰聊天背景时，启动页仍按约定显示蓝色渐变）。
- 不要再给聊天背景加「图标 + 标题 + 箭头」的入口行，也不要跳进独立选择器再选一遍；独立 `ChatBackgroundActivity` 只保留给设置主页 / 聊天设置页。
- 主题行只保留三个色点 + 名称 + 勾。**tagline 已删，别加回来。**
- 背景行复用 `item_chat_background.xml` 但去掉它自己的卡片底；行间 1dp `qq_line` 分隔线由代码插入，左边距 30dp。
- 选择即时生效：配色切完 `restartHome`，背景写完 `app_settings` 后 `onResume` 重读；**不要加「保存」按钮**。

**判断口诀**：能在一张卡里用勾选解决的，就别开二级页；标题和行名已经说清的，一行说明也别加；白卡内部靠留白和 1dp 分割线分层，不靠嵌套卡片。

## 3. 性别与头像

- 只有四个选项：男 / 女 / 自定义 / 秘密，**默认「秘密」**，定义在 `ui/avatar/AvatarPresets.kt` 的 `Gender`。
- 只存**一个字符串** `MALE` / `FEMALE` / `SECRET` / `CUSTOM:≤10字`：角色在 `companions.personalityJson.companionGender`，「我」在 `app_settings.user_gender`。空串和旧 `OTHER` 一律读成 `SECRET`，无迁移，**不要加第二个字段**。
- 「秘密」≠「未设定」：prompt 写「不必交代、不要猜测；第三人称用 TA」。这一行只由 `Gender.describeSelf()` / `describeOther()`（`RelationCodec` 调）生成，别在别处拼。
- 三处芯片（设置-我的性别 / 角色编辑 / 关系页）都走 `GenderPicker.bind()`。性别只是一条设定，**不参与关系类型**（基友不一定是男生）。

## 4. 单聊上下文（DSH 口径）

**唯一入口** `core/context/DshContext.assemble()`，不要在 `ChatViewModel` 里另拼消息。

```text
system  = PromptAssembler.buildStableSystemPrompt()
history = 完整 user→assistant turns
dynamic = PromptAssembler.buildVolatileContext()  // user-role，<system-reminder> 包住
time    = RuntimeTimeContext.render()             // 当前消息前的时钟块
forward = 一次性背景（extraContext），独立 user 消息，只在转发轮出现
current = 当前 user + 当前轮图片
```

- 稳定 system：身份、称谓、风格、规范、画图、边界。动态区顺序：**扮演长文本（第一个）→ 补充设定 → 称呼 → 好感度 → relation 字段说明 → 情绪 → 记忆 → 画像**，放历史之后、当前消息之前，整体 `<system-reminder>` 包住。长文本和补充设定易被频繁修改，绝不进稳定区。
- 时间块：当前时间（ISO + 偏移 + IANA 时区 + 星期）、距上一条模型可见消息的时长；独立 user 消息紧挨当前消息。不用 DeepSeek 专有 `latest_reminder`（要兼容任意 OpenAI 服务商）。
- 情绪只进动态区（进稳定 system 会打穿缓存前缀），状态描述只给档位和原因不给数字。
- 只发完整轮：半截 user / 孤儿 assistant 丢弃；历史图片只留 `[图片]`，只有当前轮带 data-url；压缩按整轮（默认 20 轮 / 24k 字符）。`PromptAssembler.buildMessages()` 是旧兼容入口，不是聊天入口。
- 转发背景一次性 user 消息，不落库 / 不进 system / 不进动态快照；字数计入预算；不传时完全不出现。
- **发送失败重生成**（`core/ai/AiFailurePolicy`）：网络 / 服务端 / 限流 / 解析 / 空输出可恢复，自动重生成一次（增强提示词只追加请求尾部，不打穿稳定前缀）；认证 / 余额 / 参数错误 / 用户取消不重试（重试只会再扣一次请求、拿到同一个错）。单聊在 `requestWithRegenerate` 包 `requestReplyWithTools`；群聊在 `Round.ask()` 里追加增强 hint 重打，成功必须清 `lastDeliveryFailure` 否则残留会误报成故障。重生成仍失败：单聊发 `role=system` 临时气泡、群聊发 `GroupEvent.DeliveryFailed` → `role=system` 居中灰字，**都不落库 / 不进 prompt / 不进摘要**，失败当沉默照旧换人、不中断回合。

**滚动摘要**（`core/summary/SingleChatSummarizer`）：`conversations.summary` 存「最近 20 轮窗口之外」的旧对话（≤1200 Token），每溢出 8 轮在回复落库后或回聊天页时更新。
- **重复轮折叠**（`core/summary/RepeatFolder`）：用户反复转发/重提同一段，`transcript()` 输入侧与 `sanitize()` 输出侧各折叠一次——字符 bigram Jaccard ≥ 0.68、长度比 ≥ 0.6 才并，留最全那条；排比短句（带伞/吃热的）与短句受保护不误并。`summary_shape.tmpl` 也要求模型「同一桥段只写一次」。目的是掐断「摘要堆重复 → 角色照着重演」的循环。改动需 `RepeatFolderTest` 全绿。
- 工具失败轮会污染摘要：`sanitizeHistorySummary()` 注入前剥掉含「插件 + 失败/无法获取」的句子，`completeTurns()` 过滤历史兜底句（含「工具出错了」口径）；别当模型能力问题。
- 达 800 字（`COMPRESS_TRIGGER`）下一次 `buildMessages` 要求压到 60%（`compressTarget`：800→480、1000→600），保留关系 / 约定 / 关键事件。自动滚动、手动压缩、手动改写都带最近 20 轮原文作判据（`recentTranscript`）：多处出现且最近还在聊的合并即可，零星旧事改写成抽象画像。
- 输出格式：一段有情感起伏的叙述 + `核心信息点：` 顿号列表，写在同一行；别退回事实清单。摘要页显示字符级信息熵（`SummaryEntropy`），`observeById` 实时跟随落库。
- 开关 `chat_summary_enabled` 默认开；「聊天摘要」独立页 `ChatSummaryActivity`（单聊可开关 + 预览，群聊只预览）。群聊摘要 `GroupSummarizer` 200 字 / 6 轮。摘要**只进动态区**。
- **用户添加 / 改写 / 删除摘要＝添加 / 改写 / 失去记忆**（`UserSummaryEdit`）：不调模型不读消息只落库，危险色 + 确认。「聊天记忆」页 `ChatSummaryActivity` 的「添加 / 改写记忆」都进独立页 `MemoryEditActivity`（全屏输入框，`isNew` 区分文案；没摘要也能从零写一条，没会话行时先建空会话），「删除记忆」页内确认弹窗。**关键**：三者都保留 `summaryCursor` 原值——清零会让下一次滚动把旧对话重新摘要、刚写的记忆立刻被盖掉。改写保留用户换行 / 列表（只 trim + 限 1000 字），进动态区不打穿缓存前缀。
- 压缩思考开关 `chat_summary_thinking` 默认关，只影响摘要调用。`rewriteNow` / `rewriteTarget` 无 UI 入口，别把「改写得更短」加回来。

**情绪 / 好感 / 关系三系统**（`core/mood`、`core/relation`）：
- 情绪事件不只靠模型 `mood` 协议（实测 246 轮只中 1 次）：`MoodDynamics.appraiseInput()` 在用户明确伤害/道歉时由客户端直接记一条，`afterReply` 里命中就跳过模型 directive 免双重计入。`why` 按 2τ 过期、`tension` 按 3τ 缓慢回落（`MoodDynamics.at()`）。气泡下只显示档位短句 `after.label`，不显示 +0.1 数字。
- 好感度满 100 后正数 delta 转存 `RelationProfile.stability`（稳定度，45 起在 prompt 显示）；闺蜜/死党/基友满档显示「至交」，只有情侣叫「挚爱」（`displayTierLabel`）。手动滑杆改好感度要写 `relation_history`（note「手动设置」），否则曲线一直空。
- 升格要有用户近期表态（`RelationEscalation.hasUserCommitment`）；闺蜜/死党/基友/情侣是亲近组，稳定度 ≥30 可组内互转、不要求表态。AI 情绪上头降格走**隐藏冷静期**：`RelationProfile.cooldown` 存 personalityJson，第一轮不改类型只注入冷淡语气（UI 不显示、只可意会），连续 2 轮仍负向才真降；用户明说分手绕过冷静期。相关测试 `RelationRulesTest`、`RelationPromptTest`、`MoodDynamicsTest`。
- 回归：`DshContextRegressionTest`、`DshPromptAssemblyTest`、`RuntimeTimeContextTest`、`UserSummaryEditTest`。改上下文必须全绿。

## 5. 发送流程

```text
send → 先写 user → getLatest(160).asReversed() → DshContext.assemble
     → streamChat / completeChat → Completed 后写 assistant → afterReply：关系演化 + 记忆提取
```

用户消息先落库；助手只在完整生成后落库，停止 / 异常不写半截。重试删最后 assistant、用最后 user 重组装、当前轮图片重新编码。`getLatest` 按 `createdAt DESC, id DESC`。`stop()` 是客户端取消，服务商侧可能仍计费。

## 6. 数据模型

Room 2.6.1，13 张表（+ 插件表见 `doc/03-插件开发.md`）：`companions` / `conversations` / `messages` / `group_members` / `memories` / `soul_insights` / `insight_history` / `attachments` / `relation_history` / `ai_providers` / `app_settings` / `mood_events` / `favorites`。

- 关系档案在 `companions.personalityJson`，读写必须走 `RelationCodec`，不要手改 JSON。
- 群聊 `conversations.companionId = 0`，成员在 `group_members`；`senderName` 是快照，改名 / 踢人不回填历史。附件只存本地路径。
- 长期记忆：候选 `confidence < 0.60` 连库都不进；0.60～0.85 的候选落库但列表隐藏，同一件事换个说法再抽到时 `REPEAT_BOOST=0.05` 累计，达到 0.85 才进待确认 / 注入。冷启动只清 `<0.60` 的遗留候选，别把正在累计的条目删掉。`auto_memory_learn` 默认开。
- **上下文筛选**（`core/memory/ContextSelector`）：进 prompt 前按当前输入 / 最近两轮做二元组相关性筛选；「基本信息 / 关系」常驻，「事件」超过 30 天不注入；记忆 900 Token、画像 300 Token，总上限 1200。灵魂画像另外走 `SoulFreshness`：置信度 ≥0.85 且「近期状态」不超过 24h。`volatile_single.tmpl` / `volatile_group.tmpl` 明确要求不要把记忆 / 画像内容当面说出口。
- **Token 预览**：扮演资料编辑页（`RoleplayDocActivity`）与角色编辑页的 `docHint` 用 `TokenEstimator` 显示约多少 Token；单聊输入框上方 `attachedTokenHint` 用 `PreviewTokenCounter` 显示本条消息附加的记忆 / 画像 / 摘要 Token，纯函数复用 `ContextSelector.select` 保证与真实筛选同口径，输入变化与 `onResume` 都会刷新，群聊不显示。新增「随消息注入的上下文」时必须同步进预览，别让 UI 少报。
- **启动页与首屏缓存**：LAUNCHER 是 `SplashActivity`（白底 + 手机聊天页面 `ic_splash_phone_frame`：矢量手机框和气泡，屏幕中央叠 AI 超分后的原始兔子 PNG `ic_launcher_art`；手写体 `ic_splash_title`，应用名深灰），停留 = max(5 秒, `RecentMessageCache.preload` 完成)，结束进 `OnboardingActivity`（内部按 seen 标记决定引导 / 首页）。启动页装饰色**跟聊天背景走、不跟主题配色走**：蓝 / 粉 / 绿 / 紫渐变用对应色，浅灰 / 自定义 / 异常值统一回落蓝色渐变；映射在 `ChatBackgrounds.splashOverlay()`，`SplashActivity` 必须在 `super.onCreate()` 前套上，否则首帧配色不会生效。`RecentMessageCache`（`core/data`）进程级 Map：每个会话预载最近 40 条（`getLatest` 倒序取再翻正序），**只读不写**——聊天页 `ChatViewModel.messages` 和查找页 `ChatHistorySearchActivity` 用它做首帧预设，随后 Room 真值（Flow / 全量查询）立刻覆盖，所以不必在任何写操作点同步缓存，绝不会出现已删消息残留。新增会话读取入口要接首帧就调 `seed(conversationId)`，别把它当数据源真相。
- **聊天记录懒加载**：聊天页首屏只显示最近 20 条，上滑到顶再往前翻 30 条（`MessagePaging`：INITIAL=20 / STEP=30）。DAO `observeWindow` 用子查询「倒序取最近 N 条再正序」，`observeCount` 判断是否到头；两个 ViewModel 各有 `_visibleLimit` + `loadOlder()`，切会话重置窗口。翻页只影响展示——上下文 / 摘要 / 记忆抽取仍走 `getLatest` 全量口径。界面用锚点（第一条可见消息 id + 偏移）在 `submitList` 回调里恢复视线，新消息照旧滚到底；`ChatActivity.setupLoadOlder()` 只在 dy<0 且首项到顶时触发。
- **历史连发迁移**：只在 Room v15→v16 迁移那一刻执行（`AssistantBubbleMigrator.migrate(SupportSQLiteDatabase)`），把老版本「几段话挤在一条 AI 气泡」的回复按空行拆成多条；schema 无变化。**冷启动不再扫描、也没有 `assistant_bubble_split_v1` bool 标记**——老库升级只发生一次，标记机制已删。新回复仍由 `BubbleSplitter` 实时拆；`\n\n\n` 等连续空行只切一次、不产生空气泡（有单测）。群聊（`senderId != 0`）不碰。
- AI 服务能力：`supportsVision` / `supportsWebSearch` / `supportsFileParsing`。联网搜索已改为内置插件 `web-search`（工具 `web_search`）：DeepSeek 服务端联网与 JSON Output 互斥，已彻底移除；命中 `WebSearchTrigger`（「帮我搜索 / 联网」等，「查」不触发）只加提示引导模型调插件。后端 `WebSearchClient` 默认按服务商选路（DeepSeek 官方 Search → Bing RSS → Tavily 降级），`host_web_search` 是系统能力（须声明 `system:web_search` + 执行层 `isBuiltin` 二次校验）。模型文件解析走 `/files` 拿 `file_id` 存 `remoteFileId`，关闭时回落本地抽取。

**单聊只有一个会话**：一个角色一段会话，想从头聊就复制角色——走独立页 `CompanionDuplicateActivity`（聊天设置「复制这个角色」进入）：名字 / 关系类型 / 好感度默认继承原角色、都可改；「复制记忆」总开关决定要不要整包带走摘要 / 长期记忆 / 灵魂画像 / 关系历史（关掉就是「从头认识」）。核心在 `CompanionDuplicator.buildCopy()` + `copyMemoryTo()`：**聊天消息永远不带**；摘要连 `summaryCursor` 一起带走（游标归零会把旧对话摘要回来盖掉新记忆），memories 的取代链按 old→new id 重映射；人设 / 服务 / 头像照搬，列表状态清零。聊天页没有会话管理，别加回来。`ensureConversation()` 永远按角色取最新一段。老版本多段由 `ConversationConsolidator.merge()` 冷启动并成一段（幂等）。

## 7. Prompt 与模型

- 温度硬夹 `0.0..1.2`（>1.0 提示失稳），`frequency_penalty=0.3`、`presence_penalty=0.2`。HTTP 错误统一 `classifyHttpError`（402 = `AiException.Balance` 不重试）。`ProviderCatalog` 统一维护预设的充值 / 余额 / 联网 / Files 地址，没公开余额 API 的不猜接口。
- **提示词全是资源文件**：`app/src/main/resources/prompts/*.tmpl`（40 个），`TemplateEngine` 渲染（`{{var}}` / `{%if%}` / `{%for%}` / `{%include%}`），随 APK 打包从 classpath 读。`PromptAssembler` / `GroupPromptAssembler` 只塞数据，**不要把成段提示词写回 Kotlin**。`{% if %}` 独占行会多换行，相邻条件块写成 `{% endif %}{% if x %}`。改模板后跑 `PromptAssemblerTest` / `TemplateEngineTest` / `GroupPromptAssemblerTest`。
- **主聊天永远带 `response_format=json_object`**（不按服务商特判），后台任务不带。返回空内容时保持 JSON 模式重试一次；再不行三级降级：JSON → 尾部注入「直接输出 text」→ 关 `response_format` 用 `ChatReply.parseLegacy`（工具意图轮不降级）。
- 单聊输出 JSON `{text, silent, image[], file[], second, relation, mood}`；`text` 只放正文不要 Markdown。裸 `{"type":"svg|html","content":...}` 由 `BareImageJson` 当图；裸 `{"name","content":...}` 由 `BareFileJson` 当附件（手工提取时未知转义必须保留反斜杠，`repairEscapes` 同理）；解析不出字段返回空让重试，绝不把字段名当正文。老库脏消息由 `RichContent.parse` 显示层还原（新回复走附件卡片，两条路径别混）。
- 关系锁定后不改；AI 单次好感度 ±25；**改类型无好感度门槛、降格同样自由**（用户说分手 / 绝交要能改成 STRANGER / RIVAL / ENEMY，AI 被伤到也能主动降格），`canJumpTo` 不拦任何方向，软约束交给 `relation_directive.tmpl`。关系页滑杆 -100~100 松手才落库并写 `relation_history`，旧 ±5 按钮已删。
- **语音播报**：默认关、只读之后新到的回复、不补读历史。判定收在 `SpeechBaseline`（别在 Activity 比 id，空帧当基线会念历史）；朗读前过 `SpeechText.clean()` 剥 svg/html 源码；用系统 TTS（`SystemSpeechOutput`），不调服务商。`tts_default_synth` 为空要 `queryIntentServices` 显式重绑（清单加 `<queries>` 的 `TTS_SERVICE`），没引擎 / 没中文包弹窗给「去设置」。播报开着时动态区注入【语音】提示。**语音通话功能已整体删除**（页 / 表 / ASR / 服务商 TTS，schema 12 丢表），别建回来。
- **位置与天气**：已插件化——内置 `location-weather`（kind=prompt，`on_prompt` 调 `host_location()` / `host_weather()`），不注册工具、不进主程序 `userLocation/weatherContext`（`ChatViewModel` 传空，别再直读缓存注入，会重复）。设置页开关已移除，改由插件开关驱动：`PluginListActivity` 里**任何含 location 权限的插件**（位置天气 / 地铁 GPS）启用都申请权限 + `LocationRepository.setEnabled(true)` + 刷新；最后一个关掉才清缓存。`CompanionApp.start()` 里做一次性迁移：老用户 `isEnabled=true` 但插件没开就补启用，幂等。新 host API `host_weather()` 复用 `location` 权限门控，返回 `WeatherRepository.cachedPrompt()`（位置关时为空）。前台单次定位（10 分钟缓存、8 秒超时），`OfflineGeocoder` 离线反查到区县（80km 内），只把区县名进提示词，精确 GPS 不出本机。详细地址功能已撤销（`DetailedAddressClient` 代码保留但无调用方）。天气无单独开关跟位置走，用城市中心坐标查 Open-Meteo（实况 + 3 天），失败注入 `WeatherPrompt.unknown()` 让模型说不知道，天气码 / 风向由 `WeatherText` 转中文别让模型换算。
- **任意城市天气**：内置 `city-weather`（kind=tool，工具 `city_weather`）单独走 Open-Meteo 地理编码 + 预报，解决 `location-weather` 只能读当前位置缓存、不能回答「上海明天天气」的问题。它不申请 location，只声明 `network:geocoding-api.open-meteo.com` / `network:api.open-meteo.com`，别把两条路径合并。
- **空设置插件**：`PluginListActivity.addRow` 里 `manifest.settings` 为空时齿轮置灰（`isEnabled=false` + alpha 0.35）且点击无效，别点进去一片空白。位置天气、城市天气都是这种插件。
- **电脑备份**：数据中心「备份到电脑 / 从电脑加载」走 `core/backup/PcBackupClient.kt` + `tools/backup_server`（Rust TCP，默认 28302）。协议是行头 `UPLOAD\t<size>\t<name>\n` / `DOWNLOAD\n` + 原始加密字节，不是 ShareProtocol 的 JSON 帧；改任一端必须同步另一端和 `PcBackupClientTest`。上传前用 `DataCenterViewModel.exportAllToFile()` 生成全部数据的 `.aibackup`，密码只本地加密、不上网；电脑备份卡内的 `pcPasswordInput` 是独立密码，别复用本地导出的 `passwordInput`。下载后仍走密码 → 预览 → 合并 / 副本 / 覆盖。服务端只适合可信局域网，不做认证与 TLS。
- **聊天页相机 / 相册**：`btnTakePhoto` 走 `TakePicture` + `FileProvider`（`${applicationId}.fileprovider`，`res/xml/file_paths.xml` 只放 `files-path/camera/`），不申请 CAMERA 权限（权限归系统相机 App）。照片落在 `filesDir/camera/`，再交给 `vm.addImageAttachment` / `groupVm.addImage` 复用相册链路。相册用 `PickMultipleVisualMedia` 多选：单聊逐张进待发栏，群聊合并成一条消息只触发一轮；落盘文件名带 UUID，防止多选撞名。新增相机图标或落点记得同步这四处。
- 视觉：provider 勾 `supportsVision` 才发图，否则文字占位。长文本最多 10 万字整段发送不截断。
- **表达口径**：不主动报百分比 / 概率数字（「很可能 / 说不准」代替，用户问才说）；括号只放客观可见动作，不写心理；生气可 `silent=true` 完全不回复，别加「必须回复」兜底；公式走 `.md` 文件通道（`rules_json.tmpl` 仅单聊加载），正文不放 Markdown。

## 8. 群聊

纯 Kotlin 内核 `GroupOrchestrator` / `GroupPromptAssembler` / `GroupReply` / `GroupBudget`。一轮：解析 @ → 排队 → 逐个流式播 → 三道闸（轮数 3–50 默认 12、预算成员数 × 3、墙钟 90 秒）。防互刷：整条 Jaccard ≥0.9、或整轮被同一对 A↔B 交替垄断（`alternatingPair`）就换第三人 / 提前收线，详见 `PromptOverlap` + `GroupOrchestrator.Round`。群摘要每 6 轮更新。

- **群聊画图 + JSON 输出协议**：`system_group_stable.tmpl` include 群聊专用 `rules_drawing_group.tmpl` + `rules_json_group.tmpl`（别用单聊的 `rules_drawing` / `rules_json`——群聊没有 silent/file/relation/mood，协议是 `speak/text/next/image/tool_calls`）。模型在 `image` 数组画 svg/html → `GroupReply` 解析成 `images` → `GroupOrchestrator.speak()` 转成 ```svg 围栏拼进 content，走 `RichContent` 既有渲染；纯图也算开口、不当沉默。群聊输出上限 `DEFAULT_OUTPUT_TOKENS=1024`（200 会把 SVG 截断导致整条 JSON 解析失败）；复读检测只用纯 text，图片 / 文件不参与。**群聊文件和公式**：`GroupReply` 解析 `file` 数组（`ReplyFile`，和单聊同口径），`GroupOrchestrator.speak()` 经 `GroupStore.saveFiles` 落盘成附件卡片（真实实现 `RoomGroupStore`，从 `GroupChatEngine.filesDir` 注入；单测无 filesDir 时不落），正文里只说「写好了发大家」，公式 / 推导写成 .md 由客户端渲染（`GroupReply` 手工抠字段时保留 LaTeX 反斜杠）。正文回显 `[图片]` / `[文件]` / `[xx.md]` 占位判无效：`GroupReply.isPlaceholderEcho` 命中后在 `ask()` 里带 `placeholder_retry_group.tmpl` 重发一次，仍回显就当沉默，绝不落气泡。**群聊不抽长期记忆、不推进关系。** 不支持视觉的成员降级文字占位，不能让整轮 400。建群 / 群设置同一个 `GroupEditActivity`（`conversationId=0` 新建），轮数滑块和成员作用建群时就能设。成员编辑统一走 `GroupMemberActionActivity`（原居中 Dialog 和旧的 `GroupRolePickActivity` 都已撤，文案只在 `GroupRoleOptions` 一处，别退回单选 Dialog）：作用四档内联成设置卡、点选即改；立位卡直接内联在成员页编辑、文本改动停手 400ms 自动落库（退出前 onPause 补写，不留保存按钮）；踢出群是底部独立红字按钮（参照聊天设置危险操作，少于 2 人置灰）。**建群草稿模式**：成员还没落库，点成员角色标签进同一页的草稿模式（`intentDraft`），role / stance 从 intent 带入、改动只回传不写库、踢出卡隐藏；建群页收到后存进 `picked` / `pickedStance`，保存时才一并落库（立位卡空白才回退人格标签默认）。**群成员人数不设上限**（原 `MAX_MEMBERS=4` 已删，别再加回来；群头像仍只拼前 4 张脸，够用了）。成群底线仍是至少 2 个 AI 角色——内核 `GroupTrialRunner` 少于 2 个跑不起来。整页任何改动都回传 RESULT_OK，群设置页只刷新不写库。

## 9. 文件 / 转发 / 情绪 / 其它

- **文件**：用户发文件只「读」不「写」，模型不产出 docx/pdf。文本 / docx / xlsx 抽文本（`FileTextExtractor` 纯 JVM），PDF 渲染成图（`PdfRasterizer` 最多 10 页）。正文只进当前轮，历史留 `[文件]` 占位（不带文件名，提示词明确它是客户端标记、不可原样输出），6000 字截断（预览传 `Int.MAX_VALUE` 不截断）。文档走 `FileCards`，代码用 `</>` 图标。点附件进 `FilePreviewActivity`：PDF 单页全屏 + 翻页（`ZoomableImageView` 双指缩放），md 用 Markwon 4.6.2 渲染、公式先过 `LatexInlineNormalizer.normalize()`，另存写原始字节（SAF）。
- **占位回显防护**：模型偶尔照抄历史里的 `[图片]` / `[文件]` / `[xx.md]` 吐一个方括号气泡。`core/reply/PlaceholderEcho`（`isEcho` / `isEchoOrPending`）纯判定；`requestReply` 命中后用 `placeholder_retry.tmpl` 增强提示词强制重生成一次，仍无效关 `response_format` 再来，都失败抛 `AiException.EmptyOutput` 不落库。`ChatReply.streamPreview` 同步隐藏半截占位，别让它闪一帧。规则常驻 `rules_json.tmpl` 硬禁令；改这里要 `PlaceholderEchoTest` + `PromptTemplatePackagingTest` 全绿。
- **转发**：只做摘要引入（`ForwardSummarizer` 压成第三人称要点 → `DshContext.assemble(extraContext=...)`），注入块写「你不在场 / 这不是你的经历 / 不要模仿」，解析失败 fail-closed。走 `sendWithBackground()`：`analyzed=true`、`afterReply(skipBackgroundLearning=true)`，背景不落库。原入口（会话管理弹窗）已删。
- **情绪**：append-only `mood_events`（v/a/tension/why/cause），按角色参数惰性衰减不跑后台。只有 `|Δv| ≥ 0.15` 落记录，同评价 6h 内重复第二次起减半，tension 哄好才清零。沉默默认关（24h 冷却）、已读从 tension 推导、哄 +2 好感、连发两条（群聊禁用）；沉默期间 UI 只显示「已读」不显示「正在输入」。**心情 UI（2026-12-12 定）**：档位三档「好 / 平静 / 差」由纯函数 `MoodBadge.of(state)` 算，UI 和提示词读同一份；**无状态也算「平静」、一定要显示**（`MoodFaceView` 圆脸 + `bg_mood_badge` 胶囊，聊天设置顶部单聊卡 `cardMood` 常显；卡片只展示、不响应点击，独立成卡、不在设置行里混排，下面才是各项设置）。进心情页走卡片下方单独一行「此刻心情」入口 `rowMood`，点行进独立 `MoodActivity`（`ui/mood/`）：档位 + 当前数值 v/a/tension/intensity（**如实显示小数**）+ 状态 why/cause/沉默 + 24h 曲线。**关系与好感度页不再放心情**（曲线卡、情绪开关全删，只留关系锁定 + 显示开关）；所有情绪/沉默/显示开关统一在全局设置页 `ProactiveSettingsActivity`。`mood_volatile.tmpl` 开头无条件写「此刻心情：{{badge}}」，没有今天状态也要填「平静」，别让 AI 不知道此刻心情。两处「此刻心情：XXX」展示（聊天设置心情卡 `cardMood` + 心情页 `MoodActivity`）读同一份 label、格式一致；心情页不再显示 moodDetail 细描述。
- **老版本本机模型**：整体下线（无 llama.cpp / JNI / `LOCAL_LLAMA`、无模型管理页），`LegacyLocalModelCleanup` 冷启动清理（按协议值删服务 / 清绑定 / 删 `files/models/`，幂等）。别把本机协议加回 `AiProtocol`。

## 10. 工具调用与插件

详细开发文档见 `doc/03-插件开发.md`。要点：
- 引擎是 vendored LUA-HAL（`third_party/LUA-HAL/` 整目录入库，构建产物 `build-jni/` 排除），上游在 `D:/Desktop/Workspace/LUA-HAL`，**不要改上游**。JNI Java 桥接类在 `app/src/main/java/com/luamcu/jni/`，包名**必须保持 `com.luamcu.jni`**（native 函数名硬编码）。
- 插件默认全关，一插件一 LuaState，全部调用串行到 `plugin-lua` 单线程；异常只禁用自己，连续 5 次失败自动停用。**禁止在 UI 线程直接调 LuaState**，`close()` 排到线程队尾。
- 工具调用：SKILL 短目录进稳定区、完整说明按需追加历史尾部（保 DeepSeek 前缀缓存）；模型 JSON 里 `tool_calls` 一次可调多个；`direct_reply` 结果直接上屏不回传 AI；执行过的工具显示临时气泡（不落库）。单聊群聊都支持，参数 / 失败校验在 `ToolRegistry.validateArgs()`。
- 系统插件不可卸载（`uninstallAllowed()` 在执行层守卫）；插件上限 512，列表每 10 个一页；审计日志独立页 `PluginAuditActivity`。

## 11. 消息列表 / 灵魂画像 / 查找

- **消息列表**：会话行侧滑「置顶 / 隐藏」（无「标为已读」），菜单走 `ConversationActionPopup`（深色横条 + 小三角，非居中 Dialog）。隐藏 / 取消隐藏都不再二次确认，即点即生效。隐藏会话进 `HiddenConversationsActivity` 聚合页：**点一条直接进聊天但不恢复**（微信行为）——进去聊完仍留在隐藏列表、不主动移回桌面，且本页不 finish 留在返回栈，聊完按返回回到隐藏页；只有长按「恢复并打开」或「…」→「全部恢复」才主动恢复并关掉本页返回主页。未读 / 通知走 `ConversationNotifier`，用户正停在对应聊天页时不打扰。气泡正文走 `RichContent.normalize()` 压连续空行。
- **消息长按**：复制 / 引用 / 收藏 / 多选 / 重新生成 / 删除；菜单 `MessageActionPopup`（贴气泡的 PopupWindow，非 Dialog），列宽固定 64dp。收藏走 `favorites` 表快照（不是消息 `favorite` 列）。引用存快照（含图片 / 文件占位），当前消息引用块进 prompt（`QuoteNote`），历史不重复注入；量宽用 `doOnNextLayout`（`doOnLayout` 会拿复用旧宽度）。
- **多选**：勾选框是 `messageArea` 里的浮层，不放回 `messageRow`（否则用户消息 `gravity=END` 会把勾选框推到气泡左侧）；给 messageRow 让出左内边距。
- **灵魂画像**（旧称"记忆画像"，UI 已统一改名，内部 `Soul*` 类名不动）：总开关 `soul_enabled` 默认关；自动更新是增量（12 条 + 启用维度 + 新记忆，≤600 token、10 分钟冷却、每天 20 次），走 `SoulStore.apply()`，群聊不触发。`SoulStore.apply()` 在描述 / 证据 / 置信度任一变化时落库，历史版本只在描述变化时写；跨维度重复事实只留置信度最高的一条；手动分析也**不重新启用用户标记不准确的维度**。改描述 → `SoulDescEditActivity`，看证据 → `SoulEvidenceActivity`。
- **查找 / 记忆页**：查找页 `ChatHistorySearchActivity` 三页签（记录 / 图片 / 文件），结果只在搜索页显示，图片 / 文件按日期倒序。聊天记录页复用单聊 `MessageAdapter` 渲染，群聊必须把 `senderId → 头像引用` 表（从 `group_members` + `companions` 读）塞进 `senderAvatarRefs`，否则所有 AI 消息会被画成同一个头像；已退群成员按 senderId 自动分配，和 `GroupChatAdapter` 同口径。长期记忆页内容搜索 + 可信度筛选（≥90%）+ 分页 20 条 + 管理批量，筛选纯函数在 `MemoryViewModel.filter`；画像页同样筛选 + 分页 10 条。

## 12. 测试与构建

```bash
python tools/test_lua_stack.py --no-configure       # LUA-HAL native/JNI + 内置插件 Lua 冒烟，无需模拟器
python tools/test_lua_stack.py all --with-gradle    # 上面 + Gradle 单测
./gradlew :app:assembleDebug --offline
./gradlew :app:testDebugUnitTest --offline
python tools/mock_ai_server.py --reverse            # 本地假 AI：不联网、不花 token
python tools/release.py --tag vX.Y.Z --notes-file ...   # 先 --dry-run
```

- Lua 栈总入口 `tools/test_lua_stack.py`：自动修正 JAVA_HOME、从 local.properties 找 CMake、Ninja + GCC 跑 8 项 ctest + 插件冒烟。改 native / JNI / `LuaJsonLib` / `LuaModuleLoader` / 插件脚本后先跑这个。
- 端到端验证：先起 mock 服务器，再 `MOCK_AI_PORT=8123 ./gradlew :app:testDebugUnitTest --tests "*MockServer*Test*" --rerun-tasks`（不设端口自动 skip，CI 不依赖端口）。

## 13. 已知坑

- 改了上下文 UI 没变：查 `ChatViewModel.buildPayload()` 是否真走 `DshContext`，有无 `PromptAssembler.buildMessages` 残留。
- 空回复先查 Key 解密；回复慢先关流式；啰嗦 / 乱码先查温度和历史脏消息。
- 缓存前缀突然失效：查 `MoodPrompt` 有没有误加进 `buildStableSystemPrompt()`（只能在动态区）。
- 情绪哨兵漏进气泡：所有展示入口走 `RelationDirective.parseAndStrip()`。
- 转发背景误进记忆 / 关系：查 `analyzed=true` 和 `afterReply(skipBackgroundLearning=true)`。
- Windows / Git Bash：`JAVA_HOME` 指 JDK **根目录**（不带 `/bin`）；`adb` 要 `MSYS_NO_PATHCONV=1`、路径用 `C:/...` 正斜杠（`tools/install.sh` 已全包）。
- 群聊停止只停当前气泡，排队中的预取可能仍落一条。`DeepSeekLiveTest` 无 Key 应 skip，不要记失败。
- 文档只保留当前用法；历史看 `git log`，旧笔记在 `doc/archive/`。
