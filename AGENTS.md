# AGENTS.md

给接手仓库的 AI / 协作者：只写「改代码前必须知道的事」。用户用法看 `doc/01-使用指南.md`，架构细节看 `doc/02-开发指南.md`，插件开发看 `doc/03-插件开发.md`。

## 0. 基本盘

- 当前版本 **1.8.1**；单测 751 项，0 失败 / 0 跳过。
- Kotlin + XML / ViewBinding，无 Compose / Fragment / 导航图；Room + 本机文件，API Key 用 Keystore 加密。
- 不上架任何商店，只通过 GitHub Releases 发 APK；release 无正式 keystore 时回落 debug 签名，覆盖安装保数据。
- **AI 不操作手机**：只允许 `adb install`，禁止点击 / 滑动 / 输入 / UI dump / `am start` / 截图替用户验收。
- Windows / Git Bash：`JAVA_HOME` 指 JDK 根目录；`adb` 加 `MSYS_NO_PATHCONV=1`，路径用 `D:/...` 正斜杠（`tools/install.sh` 已封装）。
- 插件源码真相源是项目根 `plugins/`（入库）；`app/src/main/assets/plugins/` 是 `tools/build_plugins.py` 生成的构建产物（已 git 排除）：debug 复制源码，release 用 `android-lua/target/release/luac54`（Lua 5.4，与 native 引擎同一 crate）把入口 `main.lua` 编译成 `main.luac` 并改写 manifest.entry。**只编译入口**：require 模块走文本通道，字节码经 UTF-8 字符串传递会损坏；模块与 SKILL/README/icon/data 保持源码。**绝不能用 `third_party/LUA-HAL/build-jni/luac.exe`（Lua 5.5.1）**，其字节码会被 5.4 引擎以 `bad binary format (version mismatch)` 拒绝；`build_plugins.py` 已校验版本字节 `0x54`。
- 即时编译：`LuaState.compile(source)`（JNI `nativeCompile`）把源码编成 Lua 5.4 字节码，`LuaBytecodeCache` 按源码+chunk 名的 SHA-256 进程级缓存。公共库与 debug/用户源码入口首次编译后复用，省去每个 state 的重复解析。native 编译的字节码与 release 的 luac54 产物同格式，都由 `evalBytes()` 装载；模块仍不编译（文本通道会损坏二进制）。用户 zip 导入时 `PluginInstaller` 用临时 state 把入口编成 `.luac` 并改写 manifest.entry，失败则降级保留源码。改了 `android-lua/src/lib.rs` 须重编并重装 `.so`（`bash android-lua/build.sh`，两个 ABI）；JNI 桥验收跑 `bash android-lua/host-test/run.sh`（宿主 JVM + DLL，61 项）。只有一份 `LuaState.java`（app 内），不用再同步 LUA-HAL 副本。
- `cli/` 是 Rust + mlua（Lua 5.4）的桌面复刻（自 `ai-reply-cli` 合并），读源码真相源 `plugins/`，不读 assets 字节码；`[app].plugin_paths` 控制扫描目录，环境变量 `AI_REPLY_PLUGIN_PATHS` 可覆盖。CLI 实现 `host_chat_*` / `on_outbound` / `direct_reply`，与手机端插件同协议。**只对齐引擎版本，不共享运行时**：Android 与 CLI 各自独立编译一份 mlua vendored Lua 5.4（`android-lua/` 与 `cli/` 是两个无关联的 Cargo 工程，宿主 API、插件管理、事件总线各写各的），版本一致只是让字节码格式互通；不要把插件运行时抽成两端共用的 crate。Gradle 直接打包 `app/src/main/jniLibs/<abi>/liblua_hal_jni.so`，不再走 CMake 编 LUA-HAL C 源。Windows 沙箱里 vendored Lua 编译若因临时目录不可写失败，给 `cargo` 设 `TMP`/`TEMP` 到工作区内目录。

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleDebug --offline --console=plain
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
```

## 1. 页面与风格

- 三个根页平级：`MainActivity` / `ContactsActivity` / `SettingsActivity`，共用 `view_bottom_nav.xml` + `BottomNav.bind()`；二级页是独立 Activity，系统返回栈，层级最多两层。**别引 Fragment / Navigation，别给根页加返回箭头。**
- 所有 Activity 清单里写 `screenOrientation="portrait"`；加页面就新建 Activity 并注册。
- 通讯录按角色名拼音 A-Z / # 分组；拼音用 `core/common/PinyinIndex`，别用 Android `Collator`。
- 聊天设置入口在聊天页「≡ / ⋮」：角色 / 关系 / 聊天记忆 / 心情 / 背景 / 导出 / 置顶 / 隐藏 / 删记录 / 删角色。「锁定关系」只在关系页和全局设置页，角色编辑页不放。
- 二级页骨架：`headBar` → `ScrollView` → 纵向 `LinearLayout` → `QqCard`；每张卡第一项是 `QqSectionTitle`，标题写「这件事是什么」，不写入口说明。卡片间距只由 `QqCard.layout_marginBottom` 给，别再加 `marginTop`。
- 行类型只有四种：入口行（设置主页）、选择行（勾选直接生效，无图标 / 副标题 / 箭头 / tagline）、开关行（标签 + `MaterialSwitch`）、动作行（50dp 居中文字，危险操作红字）。白卡不叠白卡，复用卡片底的行要 `background = null`，次级层次用 `QqInnerCard`。
- 配色样式页只有两张平级卡：主题配色 / 聊天背景，本页直接选；主题行只保留色点 + 名称 + 勾，**没有 tagline / 保存按钮**。聊天背景全局共用一份 `chat_bg`，入口在设置主页 / 聊天设置页。
- 长文本编辑统一「编辑框吃掉剩余高度 + 保存按钮固定底部」。

## 2. 硬规则（不可违反）

1. 强调色只引用 `?attr/mcAccent` / `mcAccentDeep` / `mcAccentSoft` / `mcBubble` / `mcBubbleDeep` / `mcHead` / `mcPageBg` / `mcRipple`；别写死 `@color/qq_blue`。危险色 / 灰阶 / 白卡不参与换色。
2. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（50%）；选中环用外层 `bg_avatar_ring`，不要 stroke。上传头像用 `AvatarSlotView`，不要 ImageView。
3. 图标按钮用 `bg_icon_ripple`，图标用 vector，不用 emoji / 文字符号；滑杆统一 `QqSlider`。
4. 不持久化 `content://` URI；相册 / 拍照先复制进 `getFilesDir()`。
5. 调试入口用 `BuildConfig.DEBUG` 包住，release 不能出现。
6. 公开类与关键方法写中文 KDoc，说明「为什么」。
7. **不加没必要的说明性文字**：标题 / 行名已说清就不再补 tagline；只有操作后果不明显或高风险时才写一行后果。
8. 性别四档：男 / 女 / 自定义 / 秘密，默认秘密；只存一个字符串到 `companions.personalityJson.companionGender` 或 `app_settings.user_gender`。空串 / 旧 `OTHER` 读成 `SECRET`，三处芯片都走 `GenderPicker.bind()`。
9. MBTI 可选：无 / 16 型 / 自定义（支持 `3w5`、`INTP 5w4` 这类写法），默认无；一个字符串存 `companions.personalityJson.mbti`（空 = 无，标准型存 `INTJ`，自定义存 `CUSTOM:xxx`）。角色编辑页走 `MbtiPicker.bind()`；无则不进 prompt，有则进稳定区（模板 `system_single.tmpl` 的 `mbti` 条件行）。

## 3. 数据与已删除功能

- Room 2.6.1，12 张表（+ 插件表）；关系档案只走 `RelationCodec` 读写，别手改 JSON。`conversations` 只存单聊，`senderName` 是每次回复的发送者快照、不回填旧消息。群聊功能已整体删除（v19 迁移丢掉 `group_members` 表和群会话），别加回。
- **长期记忆功能已删除**：入口 / 页面 / 自动抽取 / Prompt 注入 / 消息标记全移除；`memories` 表和 `core/memory` 只留旧备份 / 复制兼容，不再产生新条目。别加回自动学习开关。
- **灵魂画像功能已删除**：页面 / 开关 / 自动分析 / Prompt 注入 / 上下文筛选全移除；`soul_insights` / `insight_history` 只留旧数据兼容。别加回画像开关或分析器。
- 单聊只有一个会话；想从头聊就复制角色（`CompanionDuplicateActivity`）。复制带走摘要时必须连 `summaryCursor` 一起带走，清零会把旧对话摘要回来盖掉新记忆；聊天消息永不复制；人设 / 服务 / 头像照搬，列表状态清零。
- Token 预览：角色编辑 / 扮演资料用 `TokenEstimator`；单聊输入框上方 `attachedTokenHint` 用 `PreviewTokenCounter` 只统计聊天摘要。新增随消息注入的上下文必须同步进预览。
- 首屏缓存 `RecentMessageCache` 只读不写，进程级 Map 预载每个会话最近 40 条；新读取入口要首帧就调 `seed()`，别当数据源真相。
- 聊天页分页：首屏 20 条，上滑加载 30 条；翻页只影响展示，上下文 / 摘要仍走 `getLatest` 全量。
- 老版本连发气泡只在 Room v15→v16 迁移时拆一次，冷启动不再扫描；新回复由 `BubbleSplitter` 实时拆，连续空行只切一次。
- 启动页装饰色跟聊天背景走（`ChatBackgrounds.splashOverlay()`），不跟主题配色；`SplashActivity` 在 `super.onCreate()` 前套 overlay。

## 4. 单聊上下文（DSH）

唯一入口 `core/context/DshContext.assemble()`，不要在 `ChatViewModel` 里另拼消息。

```text
system  = PromptAssembler.buildStableSystemPrompt()
history = 完整 user→assistant turns
dynamic = PromptAssembler.buildVolatileContext()  // <system-reminder>，放历史后、当前前
time    = RuntimeTimeContext.render()             // 独立 user 消息，紧挨当前消息
forward = 一次性背景（extraContext），只在转发轮出现
current = 当前 user + 当前图片
```

- 稳定 system 放身份 / 称谓 / 风格 / 规范 / 画图 / 边界；动态区顺序：扮演长文本 → 补充设定 → 称呼 → 好感度 → relation 说明 → 情绪 → 聊天摘要 → 语音。长文本和补充设定绝不进稳定区；情绪 / 心情 / 天气 / 画像都不进稳定区，避免打穿缓存前缀。
- 只发完整轮；半截 user / 孤儿 assistant 丢弃；历史图片只留 `[图片]`，只有当前轮带 data-url；压缩按整轮（默认 20 轮 / 24k 字符）。`buildMessages()` 是旧兼容入口，不是聊天入口。
- 滚动摘要 `SingleChatSummarizer`：`conversations.summary` 存最近 20 轮之外旧对话（≤1200 Token），每溢出 8 轮更新。输出同一行 `当前仍成立：… 过往：… 核心信息点：…`；`SummarySections` 负责 UI 三段显示 / 分段改写，保存时 `compose()` 拼回一行，库格式和 prompt 口径不变。
- 手动添加 / 改写 / 删除摘要＝改写 Ta 的记忆：不调模型不读消息，只落库，危险色 + 确认；三者都保留 `summaryCursor`。`ChatSummaryActivity.guardMemoryEdit()` 拦入口，弹窗带「不再提示」，开关键 `memory_edit_warning_hidden_single`。
- 工具失败轮别当模型问题：`sanitizeHistorySummary()` 剥掉插件失败句，`completeTurns()` 过滤兜底句。重复轮 `RepeatFolder` 在输入 / 输出各折叠一次，改动要跑 `RepeatFolderTest`。
- 工具调用灰字按工具名去重（`recordToolBubble()`）：同一工具先失败后重试成功，成功覆盖失败，聊天里只留一条「调用了插件」；别用 `工具名|fail`/`|ok` 当 key，否则两条并存。改动跑 `ToolBubbleTest`。
- 发送流程：先写 user → `getLatest(160).asReversed()` → DSH → stream/complete → Completed 后写 assistant → `afterReply()` 关系演化。`stop()` 只客户端取消，服务端可能仍计费。
- 失败重生成（`AiFailurePolicy`）：网络 / 服务端 / 限流 / 解析 / 空输出可恢复，自动重打一次；认证 / 余额 / 参数错误不重试。重生成仍失败：发临时 `role=system` 气泡，**不落库 / 不进 prompt / 不进摘要**。

## 5. 情绪、关系、心情

- 情绪 / 好感 / 关系三套独立：情绪 append-only `mood_events`，按角色参数惰性衰减；`MoodDynamics.appraiseInput()` 在用户明确伤害 / 道歉时直接记事件，命中后跳过模型 directive 免双计。气泡下只显示档位短句，不显示 +0.1 数字。
- 好感满 100 后正数 delta 转 `stability`（45 起显示）；AI 单次好感 ±25，改类型无门槛可自由升降；手动滑杆要写 `relation_history`。升格要有用户近期表态，亲近组稳定度 ≥30 可组内互转；AI 降格走隐藏冷静期，用户明说分手绕过。
- 手动改类型 / 拖好感度：`RelationActivity.guardManualChange()` 先弹提醒（改的是现在设定，记忆和关系记录还在，跨度太大会前后矛盾），带「不再提示」全局键 `relation_manual_change_warning_hidden`；取消要回滚视觉。
- 自定义关系：`RelationKind.CUSTOM` 用 `CUSTOM:文字` 存进 `KEY_KIND`（≤10 字），`RelationProfile.customLabel` + `displayKindLabel` 负责展示与 prompt。AI 不许改自定义类型（也不许把别的改成 CUSTOM），但好感度照常浮动——区别于全局 `locked`（那个连数值都冻结）；`kinds` 候选列表排除 CUSTOM。入口在关系页 + 角色编辑页（新建），复制页沿用原文字。
- 心情 UI 在聊天设置：`cardMood` 常显，默认 / 无状态都算「平静」，点下方 `rowMood` 进 `MoodActivity` 看 v/a/tension/intensity 和 24h 曲线。关系页不再放心情。`mood_volatile.tmpl` 开头无条件写「此刻心情：{{badge}}」。
- 自定义性格标签：全局目录在 `core/companion/CustomTraitsStore`，SharedPreferences 存 JSON（`custom_traits` / `catalog_v1`）；内置标签常量与只读配置在 `SystemTraits`（`BUILTIN_CONFIGS`，id=标签名不带 `sys-`），自定义项 id 用 UUID。设置页入口 → `CustomTraitsActivity` 五组卡片：内置项挂「系统」徽标、点开进 `CustomTraitEditActivity` 只读详情（复用编辑页输入框、设为不可编辑，保存/删除/增删矛盾全隐藏），自定义项挂「自定义」徽标、点一下进编辑页、chip 内 closeIcon 删除；全程无弹框。角色里只存标签名，改/删定义不影响已选角色。
- 矛盾编辑拆成独立 `TraitConflictsActivity`：详情页把 `List<CustomConflict>` 渲染成可点击列表，点某条编辑那一条、底部按钮新增；编辑页只让「单选一个对方标签（ChipGroup，候选排除自己和已被占用的）+ 写原因」，不手动输入标签名，因为是单向关系。列表以 JSON 随 Intent 往返（新标签未落库、没有 id），返回整份后详情页重铺；只读内置页不挂点击、不显示新增入口。
- 自定义标签可写「性格解释 / 示例输出 / 多条矛盾」，矛盾是列表 `List<CustomConflict>`（每条单向目标 + 原因，独立页单选目标，不在详情页直接编辑）。prompt 组装时 `CustomTraits.guide()` 按角色已选标签把解释/示例折成 `trait_guide` 注入稳定区（`system_single.tmpl` include `custom_traits.tmpl`；内置标签的解释不注入，避免和现有规范重复）。矛盾规则经 `CustomTraits.conflictRules()` 并入 `personalityConflicts()` 的 `customRules`，只有两个标签同时被选中才报警告。`CompanionApp.onCreate` 灌一次进程内缓存给纯 PromptAssembler 读。

## 6. Prompt、文件、插件、其它

- 提示词全是资源文件 `app/src/main/resources/prompts/*.tmpl`，`TemplateEngine` 渲染；`PromptAssembler` 只塞数据，**别把成段提示词写回 Kotlin**。`{% if %}` 独占行会多换行，相邻条件块写成 `{% endif %}{% if x %}`。
- 温度硬夹 `0.0..1.2`，`frequency_penalty=0.3`、`presence_penalty=0.2`；402 = `AiException.Balance` 不重试。
- 角色级 AI 属性覆盖：`CompanionEntity.aiOverrideEnabled` 打开后，`aiTemperature` / `aiThinkingMode` / `aiFileParsingOverride` 覆盖服务配置（-1=跟随）；统一在 `AiServiceResolver.resolve()` 里应用。Room v18 迁移，纯计算见 `AiPropertyOverride`。角色编辑页「绑定 AI 服务」卡里设置。
- AI 服务最大输出上限 400000（`ProviderEditActivity.TOKENS_MAX`）；显示 >1000 用 k 单位（`format()`：2048→2k、400000→400k）。
- 主聊天永远带 `response_format=json_object`（后台任务不带）；空内容重试一次，再降级 JSON→直接 text→关 response_format。JSON `{text,silent,image[],file[],second,relation,mood}`；裸 SVG/HTML 由 `BareImageJson` 识别，裸 `{name,content}` 由 `BareFileJson` 识别。解析不出字段返回空让重试，绝不把字段名当正文。
- 表达口径：不主动报百分比 / 概率数字；括号只放客观可见动作；生气可 `silent=true`；公式走 `.md` 文件通道，正文不放 Markdown。
- 占位回显防护：`PlaceholderEcho.isEcho()` 命中后重生成，仍无效关 response_format 再来，都失败抛 `AiException.EmptyOutput` 不落库。`ChatReply.streamPreview` 同步隐藏半截占位。
- 文件只读不写：docx/xlsx/txt/md 抽文本，PDF 转图最多 10 页；正文只进当前轮，历史留 `[图片]` / `[文件]` 占位，6000 字截断。附件走 `FileCards`，PDF 预览用 `ZoomableImageView`，md 用 Markwon + `LatexInlineNormalizer`。
- 转发走 `sendWithBackground()`：摘要背景一次性 user 消息，不落库，`analyzed=true`、`afterReply(skipBackgroundLearning=true)`；解析失败 fail-closed。
- 语音播报默认关，只读之后新回复，用系统 TTS；`SpeechBaseline` 判基线，`SpeechText.clean()` 剥 svg/html 源码。`tts_default_synth` 为空要显式重绑 TTS 服务。语音通话功能已整体删除。
- 位置天气已插件化：内置 `location-weather`（kind=prompt）和 `city-weather`（kind=tool）。任何含 location 权限的插件启用都走权限申请 + `LocationRepository.setEnabled(true)`。详细地址功能撤销。
- **位置/天气每 2 小时更新一次**，不在 prompt 组装时刷新：`LocationCachePolicy` / `WeatherCachePolicy` 的 `REFRESH_MS=2h`（两处相等，改动要同步），失败退避 5 分钟；数据可用期位置 24h / 天气 2h。真正刷新只在活跃时刻（进聊天页走 Repository 默认节流；刚打开插件 / 授予权限传 `force=true` 绕过），prompt 只同步读缓存。
- 备份 `.bak`（手机与电脑两端统一后缀，不兼容旧 `.aibackup`）：`BackupEnvelope` v2 固定全量——全部角色 + 全部会话/消息，外加好感度记录、心情事件、收藏、附件、设置、自定义性格标签；**AI 服务配置不导出**（Key 永不落盘，覆盖导入也不删本机服务）。数据中心不再有角色/天数/会话/AI 配置开关，导出文件后缀 `.bak`。导入按 `ImportStrategy` 做 id 重映射，MERGE 不覆盖本机同名设置/标签/收藏。旧 v1 备份照常可读（旧备份里的 `groupMembers` 字段被忽略）。`CustomTraitsStore` 的目录由 ViewModel 在导出/导入时读写，BackupManager 保持无 Context。
- 电脑备份走 `PcBackupClient` + `tools/backup_server`（Rust TCP 28302），协议是 `UPLOAD\t<size>\t<name>\n` / `DOWNLOAD\n` + 原始加密字节；改任一端必须同步另一端和 `PcBackupClientTest`。手机与电脑两端都只认 `.bak` 后缀（不兼容旧 `.aibackup`），内部临时文件、上传命名、重名编号、下载筛选一律 `.bak`。
- 聊天页相机走 `TakePicture` + `FileProvider`，照片落 `filesDir/camera/`，不申请 CAMERA 权限；相册多选落盘文件名带 UUID。
- 插件引擎是 `android-lua/`（Rust + mlua vendored Lua 5.4），交叉编译出 `liblua_hal_jni.so` 放 `app/src/main/jniLibs/<abi>/`；JNI 包名必须保持 `com.luamcu.jni`，11 个 native 方法与值转换契约见 `android-lua/src/lib.rs`。`third_party/LUA-HAL/` 只留旧数据兼容，不再参与构建。一插件一 LuaState，串行到 `plugin-lua` 单线程，**禁止 UI 线程直接调 LuaState**；异常只禁用自己，连续 5 次失败自动停用。Java 回调不得在回调里重入同一个 LuaState（Rust `Mutex` 不可重入，桥会抛 `LuaException` 而非死锁）；事件总线只入队不回调。系统插件不可卸载，插件上限 512。
- 游戏插件（gomoku / xiangqi / rps）统一状态机：未开局 `idle` 时 `on_outbound` 返回空串、`on_prompt` 返回空 fragment，原文照发（「我今天被石头绊倒了」不脱敏）；AI 显式调开局工具后才生效；用户说「不玩了 / 停 / 结束」或调 stop 工具回 idle。会话状态走 `host_chat_*`。**猜拳隐藏用户拳名，棋类棋面 / 坐标对 AI 可见**，别把两者混淆。
- 画布页是否落库由插件 `panel.record` 声明（缺省 false），宿主不硬编码：棋类棋盘 / 战况不进对话——画布页终局不写消息，聊天里 `ToolDirectReply.parse` 见 `panel` 且 `record!=true` 直接丢 `direct_reply`（结果走工具文字转述），中途退出也不落；聊天里只有 AI 复盘点评（`sendReview`）进会话。要留结果的画布工具显式 `record=true`。
- 地铁工具已并入 `navigation-service`（原 `metro-planner` 已删除）：同一插件导出 `amap_route` / `metro_route` / `metro_info`，`metro_info` 查站点 / 线路 / 线网信息（编组 / 开通年份 / 运营公司 / 首末班 / 发车间隔 / 拥挤时段），**只输出文字、不含网页链接**。数据源是 `tools/convert_metro_assets.py` 从 MetroAndroid 十二城地图生成的紧凑 JSON（真相源 `plugins/navigation-service/data/`；CLI 也读根 `plugins/`，改地图后重跑脚本即可）；广州 13 号线终点站为真实的**鸦岗**，MetroAndroid 源地图也已同步更正。
- 消息列表：会话行侧滑置顶 / 隐藏，「隐藏会话」聚合页点开不恢复（微信行为），长按恢复；菜单走 `ConversationActionPopup`。消息长按复制 / 引用 / 收藏 / 多选 / 重新生成 / 删除，菜单 `MessageActionPopup`。查找页三页签。

## 7. 构建、发布、已知坑

```bash
python tools/test_lua_stack.py --no-configure       # native/JNI + Lua 冒烟
python tools/test_lua_stack.py all --with-gradle    # 上面 + Gradle 单测
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleRelease --offline --console=plain
python tools/release.py --tag vX.Y.Z --notes-file ... --dry-run   # 先 dry-run
```

- 改 native / JNI / 插件脚本先跑 `tools/test_lua_stack.py`；改模板跑 `PromptAssemblerTest` / `TemplateEngineTest`；改上下文跑 `DshContextRegressionTest` / `DshPromptAssemblyTest` / `RuntimeTimeContextTest` / `UserSummaryEditTest`。
- 已知坑：改了上下文 UI 没变，查是否真走 `DshContext`；空回复先查 Key 解密；回复慢先关流式；缓存前缀失效查 `MoodPrompt` 是否误进稳定 system；情绪哨兵漏进气泡走 `RelationDirective.parseAndStrip()`；转发背景误进记忆查 `analyzed=true`。
- 文档只保留当前用法；历史看 `git log`，旧笔记在 `doc/archive/`。
