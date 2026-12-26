# AGENTS.md

给接手仓库的 AI / 协作者：只写「改代码前必须知道的事」。用法看 `doc/01-使用指南.md`，架构看 `doc/02-开发指南.md`，插件开发看 `doc/03-插件开发.md`。

## 0. 基本盘

- 版本 **1.9.8**；App 单测 745 项、CLI 257 项全过。Kotlin + XML / ViewBinding（无 Compose / Fragment / Navigation），Room + 本机文件，API Key 用 Keystore 加密。不上架商店，只发 GitHub Releases APK；release 无 keystore 回落 debug 签名，覆盖安装保数据。
- **AI 不操作手机**：只允许 `adb install`，禁止点击 / 滑动 / 输入 / UI dump / `am start` / 截图验收。
- Windows / Git Bash：`JAVA_HOME` 指 JDK 根目录，adb 加 `MSYS_NO_PATHCONV=1`，路径用 `D:/...`；cargo 临时目录不可写时设 `TMP` / `TEMP` 到工作区。
- 插件真相源根 `plugins/`；`app/src/main/assets/plugins/` 是 `tools/build_plugins.py` 产物（git 排除）：debug 复制源码，release 用 `android-lua/target/release/luac54` **只编入口** `main.lua` → `main.luac` 并改 manifest.entry（require 模块走文本，字节码过 UTF-8 会损坏；校验字节 `0x54`）。即时编译 `LuaState.compile()` → `LuaBytecodeCache` 按源码+chunk 名 SHA-256 缓存，与 luac54 同格式走 `evalBytes()`；zip 导入失败降级源码。改 `android-lua/src/lib.rs` 须 `bash android-lua/build.sh` 重编两 ABI `.so`，JNI 验收 `bash android-lua/host-test/run.sh`（61 项）；只有一份 `LuaState.java`。
- `cli/` 是 Rust + mlua（Lua 5.4）桌面复刻，读根 `plugins/`；`[app].plugin_paths` / `AI_REPLY_PLUGIN_PATHS` 控制扫描。**只对齐引擎版本、不共享运行时**：`android-lua/` 与 `cli/` 无关联 Cargo 工程，别抽公共 crate。
- 文档与提交规范（参考 https://github.com/rabbitc999/Haresay/blob/master/AGENTS.md）：README 与文档的段落、介绍类文字不要用「标签：说明」式写法（`LABEL：XXX`），直接写成自然完整的句子；项目符号条目（`- **功能**：说明`）不在此限。提交信息用简短中文直接说清改了什么，不加 emoji，不写 `feat:` / `chore:` 之类无意义前缀。

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleDebug --offline --console=plain
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
```

## 1. 页面与风格

- 三个根页平级 `MainActivity` / `ContactsActivity` / `SettingsActivity`，共用 `view_bottom_nav.xml` + `BottomNav.bind()`；二级页独立 Activity、系统返回栈、最多两层。**别引 Fragment / Navigation，别给根页加返回箭头。**
- 所有 Activity 清单 `screenOrientation="portrait"`；拼音 A-Z / # 用 `PinyinIndex`，不用 `Collator`。
- 聊天设置入口在聊天页「≡ / ⋮」：角色与关系设置 / 聊天记忆 / 背景 / 导出 / 置顶 / 隐藏 / 删记录 / 删角色；关系类型、自定义称谓与「不让 Ta 修改关系」都在 `CompanionEditActivity`（角色级 `personalityJson.relationLocked`，聊天全局设置页不再提供），不单独建关系页。
- 二级页骨架 `headBar` → `ScrollView` → 纵向 `LinearLayout` → `QqCard`，每张卡首项 `QqSectionTitle`，卡间距只靠 `QqCard.layout_marginBottom`。行类型四种：入口行 / 选择行（勾选即生效，无图标副标题箭头 tagline）/ 开关行（`MaterialSwitch`）/ 动作行（50dp 居中，危险红字）。白卡不叠白卡，复用卡底行 `background = null`，次级用 `QqInnerCard`。
- 配色样式页两张平级卡（主题配色 / 聊天背景）本页直接选；主题行只留色点 + 名称 + 勾，无 tagline / 保存；聊天背景全局共用 `chat_bg`。长文本编辑框吃剩余高度；表单改动即自动保存、退出补写，不设「保存」按钮（另存 / 复制 / 导出 / 导入保留）；**新建角色例外**：`CompanionEditActivity` 只在 `finish()` 退出时一次性创建，填完名字或临时切子页都不提前建库，名字为空直接退出不创建。

## 2. 硬规则（不可违反）

1. 强调色只引用 `?attr/mcAccent` / `mcAccentDeep` / `mcAccentSoft` / `mcBubble` / `mcBubbleDeep` / `mcHead` / `mcPageBg` / `mcRipple`；别写死 `@color/qq_blue`。危险色 / 灰阶 / 白卡不参与换色。
2. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（50%），选中环用外层 `bg_avatar_ring` 不要 stroke；上传用 `AvatarSlotView`。
3. 图标按钮用 `bg_icon_ripple` + vector 图标，不用 emoji / 文字符号；滑杆用 `QqSlider`。
4. 不持久化 `content://` URI；相册 / 拍照先复制进 `getFilesDir()`。
5. 调试入口用 `BuildConfig.DEBUG` 包住，release 不能出现。
6. **必须写注释**：新增或改动代码都要补中文 API 注释（`///` / KDoc / JSDoc）与 `// ---- 段落 ----` 注释，说明「为什么」和边界；公开类、关键方法、API 路由、复杂流程不可省。纯注释改动不夹带行为变更，改完跑对应测试。
7. 不加没必要的说明性文字：标题 / 行名说清就不补 tagline；只有后果不明显或高风险才写一行。
8. 性别四档男 / 女 / 自定义 / 秘密（默认秘密），存 `personalityJson.companionGender` 或 `user_gender`；空串 / 旧 `OTHER` 读 `SECRET`；两处芯片（全局设置 / 角色编辑）走 `GenderPicker.bind()`。
9. MBTI 无 / 16 型 / 自定义（支持 `3w5`），默认无；存 `personalityJson.mbti`（空=无，标准=`INTJ`，自定义=`CUSTOM:xxx`）；角色编辑页走 `MbtiPicker.bind()`；有则进稳定区（`system_single.tmpl` mbti 条件行）。
10. 删除 / 危险操作统一 `MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)` 二次确认，文案写清后果。**例外**：聊天单条消息删除（长按即时删）、隐藏会话 / 清搜索日期这类可逆轻操作。
11. **绝不泄露 API Key / 密钥**：真实 Key、token、密码不得写进源码、脚本、测试、注释、文档、日志或任何 git 提交（含历史）。测试只用 `sk-test` / `sk-mock` / `sk-xxx`；密钥只经 Keystore（App）/ 环境变量（CLI）/ `host_secret_get`（插件）获取，不落盘、不进 prompt。提交前 `git log --all -p -S 'sk-'` 自查；一旦误提交，先吊销 Key，再 `git filter-repo --invert-paths` 清历史强推并通知所有克隆者重克隆。

## 3. 数据

- Room 2.6.1，11 张表（+ 2 张插件表）；关系档案只走 `RelationCodec`，别手改 JSON；`conversations` 只存单聊，`senderName` 是回复快照、不回填。
- 单聊只有一个会话，从头聊靠复制角色（`CompanionDuplicateActivity`）：带走摘要必须带 `summaryCursor`（清零会盖新记忆），消息永不复制，人设 / 服务 / 头像照搬，列表状态清零。
- Token 预览：角色编辑 / 扮演用 `TokenEstimator`，单聊 `attachedTokenHint` 用 `PreviewTokenCounter` 只统计摘要；新增随消息注入的上下文同步进预览。
- `RecentMessageCache` 只读不写，进程级预载每会话最近 40 条，新入口首帧 `seed()`，别当真相源。聊天分页首屏 20、上滑 30，翻页只影响展示，上下文 / 摘要走 `getLatest` 全量。
- 连发气泡只在 v15→v16 迁移拆一次，新回复由 `BubbleSplitter` 实时拆，连续空行只切一次。启动页装饰色跟聊天背景（`ChatBackgrounds.splashOverlay()`），`SplashActivity` 在 `super.onCreate()` 前套 overlay。

## 4. 单聊上下文（DSH）

唯一入口 `core/context/DshContext.assemble()`，别在 `ChatViewModel` 另拼。

```text
system  = PromptAssembler.buildStableSystemPrompt()
history = 完整 user→assistant turns
dynamic = PromptAssembler.buildVolatileContext()  // <system-reminder>，历史后、当前前
time    = RuntimeTimeContext.render()             // 独立 user 消息，紧挨当前
forward = 一次性背景（extraContext），只在转发轮出现
current = 当前 user + 当前图片
```

- 稳定 system 放身份 / 关系称谓 / 性别 / 风格 / 规范 / 画图 / 边界（军师走 `system_advisor.tmpl`）；动态区顺序：军师背景资料（`advisorProfile`）→ 扮演长文本（`longDoc`）→ 称呼 → relation 字段说明 → 情绪 → 聊天摘要 → 语音。军师背景资料、长文本与情绪 / 心情 / 天气 / 画像绝不进稳定区（防打穿缓存前缀）。
- 只发完整轮，半截 user / 孤儿 assistant 丢弃；历史图片只留 `[图片]`，当前轮带 data-url；按整轮压缩（20 轮 / 24k 字符）。`buildMessages()` 为旧兼容入口。
- 滚动摘要 `SingleChatSummarizer`：**固定全局启用、不可关闭**（「启用聊天摘要」开关已删除，旧键 `chat_summary_enabled` 不再读取）；「压缩时开启思考」是**角色级专属设置**，存 `personalityJson.summaryThinking`（`ChatSummarySettings`），入口在 `CompanionEditActivity`「聊天记忆」卡，手动压缩与自动滚动都按 `companion.personalityJson` 推导 `thinkingMode`（1=关 / 2=开），旧全局键 `chat_summary_thinking` 不再读取；CLI 同步（`summary.rs` + `/summary-thinking`，摘要固定全局启用），`conversations.summary` 存 20 轮外旧对话（≤1200 Token），每溢出 8 轮更新，输出「当前仍成立…过往…核心信息点…」一行；`SummarySections` 负责 UI 三段、`compose()` 拼回。手动改 / 删摘要＝改写记忆：不调模型、只落库、危险色 + 确认、保留 `summaryCursor`；`guardMemoryEdit()` 键 `memory_edit_warning_hidden_single`。
- 工具失败轮 `sanitizeHistorySummary()` 剥失败句、`completeTurns()` 过滤兜底句，`RepeatFolder` 输入输出各折叠一次；工具灰字按工具名去重（`recordToolBubble()`），成功覆盖失败，别用 `工具名|fail`/`|ok` 当 key。
- 发送：写 user → `getLatest(160).asReversed()` → DSH → stream/complete → Completed 后写 assistant → `afterReply()` 关系演化。`stop()` 只客户端取消，服务端可能仍计费。
- 失败重生成 `AiFailurePolicy`：网络 / 服务端 / 限流 / 解析 / 空输出可重试一次，认证 / 余额 / 参数不重试；仍失败发临时 `role=system` 气泡，不落库 / 不进 prompt / 不进摘要。

## 5. 情绪、关系、心情

- 情绪与关系两套独立、均为**角色级能力开关**（`personalityJson.moodEnabled` / `relationEnabled`，见 `core/companion/PersonaSettings.kt` 与 CLI `cli/src/persona.rs`；老角色缺省 `true`，严格只认 JSON 布尔字面量，旧全局键 `mood_enabled` 不再读取）：任一关闭则不注入对应 prompt / 契约字段、不写 `mood_events`、不演化关系，主动消息也不发；`mood_events` 历史不删，重新打开后状态仍可恢复。append-only `mood_events` 惰性衰减，`MoodDynamics.appraiseInput()` 对明确伤害 / 道歉直接记事件并跳过模型 directive；情绪照常算并写进 `messages.moodHint`，但**气泡下方固定隐藏心情变化提示、不提供开关**（原「隐藏心情变化」开关已删除，全局隐藏、不可设置）。**无好感度 / 稳定度 / 冷静期 / `relation_history`**；`relation` JSON 协议只有 `kind` 与 `reason`，AI 改类型必须给理由，未锁定时生效，锁定后一律忽略。
- 角色定位 `personaKind`（`COMPANION` 陪伴 / `ADVISOR` 军师，存 `personalityJson`；**只允许选一次，选定后不可二次修改**；老角色 / 类型为空时自动选 `COMPANION` 并锁定，新建角色落库前可首次选一次、不选则退出自动补陪伴；`PersonaSettings.selectedKindOf` / CLI `persona::selected_kind_of` 区分「已选」与「未选」）：军师走 `system_advisor.tmpl` + `rules_advisor_json.tmpl`，复用 `ChatReply` 的 `text`/`image`/`file`/`tool_calls`，不输出 `relation` / `mood` / `silent`；正文给「判断 → 2~3 个回法（适用场景与风险）→ 推荐」，纯文本编号与空行分段便于长按单条复制；include 插件工具目录，可调用导航 / 天气 / 联网搜索估算通勤；合规边界见 `rules_advisor_boundary.tmpl`（禁欺骗 / 冒充 / 诱导转账，敏感场景注明「仅供参考，非法律意见」）。三个军师参数 `advisorScene`（回老板 / 回情侣 / 回 HR / 谈判 / 自定义）、`advisorTone`（稳妥 / 高情商 / 直率 / 有边界感）、`advisorProfile`（简历要点 / 求职状态 / 对方偏好）存 `personalityJson`；前两者进稳定区，`advisorProfile` 只进动态区并同步计入 `PreviewTokenCounter`。角色编辑页首次选军师自动关情绪 / 关系并**禁用三项开关**（情绪 / 关系 / 陪伴模式，置灰不可点，CLI `/persona mood|relation` 与 `patch_character` 同样拒绝开启），Toast 提示一次，选定后芯片置灰；军师定位下整张隐藏「性格」「文字扮演资料」「你们的关系」「人格预览」四张陪伴专属卡（数据保留）；`ChatActivity.renderHeader()` 军师显示场景替代关系称谓；`ProactiveWorker` 对军师或 `relationEnabled=false` 早退；CLI 对应 `/persona` 与 `patch_character` 同样拒绝二次修改。
- **陪伴模式与关系锁定（仅陪伴类型有效）**：`personalityJson.companionMode`（默认 `true`）与 `relationLocked`（默认 `false`），严格只认 JSON 布尔字面量；军师角色一律不生效（`PersonaSettings.companionModeAppliesOf` / `relationLockAppliesOf`，CLI `persona::companion_mode_applies_of` / `relation_lock_applies_of`）。陪伴模式开启时 `RuntimeTimeContext.render()` 不注入经过时长，`volatile_single.tmpl` 的「【陪伴模式】」禁止提起隔了多久 / 责怪 / 追问，`ProactiveWorker` 主动消息也不报空闲时长；关闭后恢复原行为。「不让 Ta 修改关系」取代旧聊天全局锁（`app_settings.relationLocked` 不再写入/读取），由 `ChatViewModel` / CLI `chat.rs` 按角色读 `relationLocked` 喂给 `RelationPolicy(locked=...)`。角色编辑页「能力」区提供「陪伴模式」开关（军师置灰），「你们的关系」卡提供「不让 Ta 修改关系」开关（军师随卡隐藏）；CLI 对应 `/persona companion-mode` 与 `/persona relation-lock`，旧 `/lock`、`/set lock` 已移除并提示改用角色级命令。
- 关系类型升降级：升格要用户近期明确表态，降格要用户明确分手 / 绝交，亲近组（情侣 / 闺蜜 / 死党 / 基友）有理由即可互转；角色设置页改已有角色的类型先二次确认，取消回滚选中态。
- 减少关心频率 `CareFrequency.note()` 固定全局启用、不可关闭（「减少关心频率」开关已删除，旧键 `reduce_care_frequency` 不再读取），统计最近 160 条助手消息里的关心类别；`DshContext.assemble()` 仅在 `moodEnabled && relationEnabled` 时注入动态区。
- 自定义关系 `RelationKind.CUSTOM` 用 `CUSTOM:文字`（≤10 字）存 `KEY_KIND`，`customLabel` / `displayKindLabel` 展示；AI 不许改类型（区别于角色级 `relationLocked`）；`kinds` 候选排除 CUSTOM。
- 心情 UI 只在聊天设置：`cardMood` 档位与 24h 曲线不另设详情页；显隐由「设置 → 聊天设置」页（`ProactiveSettingsActivity`）「聊天全局开关」卡的 `UserPrefs.KEY_SHOW_CHAT_MOOD` 开关控制（**默认 false**，用户主动打开才显示，只影响界面不影响情绪系统），**用户打开该开关时**弹与主动消息同款的确认框（标题「打开心情显示前请确认」+「此刻的心情只是天气，不是给你的评分。」+ 确定 / 取消，取消回滚开关，不带「不再提示」），进本页或恢复勾选状态都不弹；角色设置页不放心情；`mood_volatile.tmpl` 无条件写「此刻心情：{{badge}}」。点「聊天记忆」入口前弹「你知道得有点太多了，偶尔装作不知道也是一种温柔。」确认框，「同意」或「不再提示」才跳转 `ChatSummaryActivity`，「不看了」留在本页；「不再提示」写 `MindReadingHint.KEY_MEMORY`，页内不再重复提示。
- 老角色设定迁移（Room v19→v20、`.bak` 导入、角色文件导入、复制共用 `LegacyPersonalityMigration.migrate()`）：`customNote`（补充设定）与更早的 `roleplay` 依次并入 `longDoc` 文字扮演资料，清掉 `affinity` / `relationStability` / `relationCooldown*`；极老角色按旧 `relationshipStage` 补 `relationKind`。
- 关系与情绪判定统一走意图评价层（`core/intent/IntentAppraisal.kt` / `cli/src/intent.rs`，纯函数、不额外调 API）：`BREAKUP` 只认指向当前对话关系的明确表态，「我和前女友分手了」等第三人称 / 引用不误判；单轮张力回落系数由 FNV-1a 确定性种子扰动（`IntentAppraisal.jitter`，与 CLI 同算法）按角色 `variability` 调制，夹在 0.78..0.96，同种子可复现而用户摸不出配方；近期表态窗口最多 5 条 / 10 分钟。已读不回功能已整体移除：不再有沉默事件、修复证据、`[INTENT:]` 前缀、已读占位与开关；旧库残留的 `[INTENT:]` 前缀与 `[[SILENCE]]` 消息只读兼容剥离，不生成新的。
- 自定义性格：`CustomTraitsStore` 存 SharedPreferences JSON（`custom_traits` / `catalog_v1`）；内置在 `SystemTraits`（`BUILTIN_CONFIGS`，id 不带 `sys-`），自定义 id 用 UUID；五组卡已由原 `CustomTraitsActivity` 并入「设置 → 聊天设置」页（`ProactiveSettingsActivity`），内置只读、自定义可编辑 / 删除（规则 10），角色只存标签名。`TraitConflictsActivity` 列表点条编辑、底部新增，只单选对方标签（排除自己和已占用）+ 原因，JSON 随 Intent 往返，只读内置页不挂点击。解释 / 示例 / 矛盾经 `CustomTraits.guide()` → `trait_guide` 注入稳定区（内置解释不注入）、`conflictRules()` → `personalityConflicts()`（两标签同时选中才报警）；`CompanionApp.onCreate` 灌缓存。

## 6. Prompt、文件、插件、其它

- 提示词全在 `app/src/main/resources/prompts/*.tmpl`，`TemplateEngine` 渲染；`PromptAssembler` 只塞数据，别把成段提示词写回 Kotlin。`{% if %}` 独占行多换行，相邻条件块写 `{% endif %}{% if x %}`。温度夹 `0.0..2.0`（`OpenAiCompatibleClient.MAX_TEMPERATURE`，与 CLI 一致），`frequency_penalty=0.3`、`presence_penalty=0.2`；402＝`AiException.Balance` 不重试。角色级 AI 覆盖（`aiOverrideEnabled` 打开后 3 项覆盖服务，-1=跟随）统一在 `AiServiceResolver.resolve()` 应用（Room v18，纯计算 `AiPropertyOverride`）；最大输出 400000（`TOKENS_MAX`），显示 >1000 用 k。
- 主聊天永远带 `response_format=json_object`（后台不带）；空内容重试一次，再降级 JSON→text→关 response_format。JSON `{text,image[],file[],tool_calls}` + 按角色级开关门控的 `relation?` / `mood?`（`rules_json.tmpl` 按 `relationEnabled` / `moodEnabled` 条件输出，军师走 `rules_advisor_json.tmpl` 完全不含两者）；裸 SVG/HTML 由 `BareImageJson`、裸 `{name,content}` 由 `BareFileJson` 识别；解析不出返回空让重试。不主动报百分比 / 概率数字；括号只放客观可见动作；AI 每轮都正常回复，不再有 `silent` 字段与已读占位；公式走 `.md` 文件通道，正文不放 Markdown。`PlaceholderEcho.isEcho()` 命中重生成，仍无效关 response_format，都失败抛 `AiException.EmptyOutput` 不落库。
- 文件只读不写：docx/xlsx/txt/md 抽文本，PDF 转图 ≤10 页；正文只进当前轮，历史留占位，6000 字截断；附件走 `FileCards`，PDF 用 `ZoomableImageView`，md 用 Markwon + `LatexInlineNormalizer`。转发 `sendWithBackground()`：摘要背景一次性 user 消息、不落库，`analyzed=true`、`afterReply(skipBackgroundLearning=true)`，解析失败 fail-closed。语音播报默认关、只读之后新回复、系统 TTS；`SpeechBaseline` 判基线，`SpeechText.clean()` 剥源码；`tts_default_synth` 为空要重绑服务。
- 位置天气插件化：内置 `location-weather`（`city_weather` 工具），权限插件启用走权限申请 + `LocationRepository.setEnabled(true)`。Kotlin 侧**只采集缓存 GPS**（`LocationRepository.refresh()`，失败退避 5 分钟、数据 24h），坐标→城市/区县由插件离线近邻反查（`modules/geo.lua`）；天气由 `on_timer`（30 分钟）按位移>5km 或 TTL 2h 拉 Open-Meteo 写 `host_kv`（`modules/weather.lua`），`on_prompt` 只读 KV 零网络，`host_weather()` 恒空。
- 备份 `.bak`（两端统一，不兼容旧 `.aibackup`）：`BackupEnvelope` v2 全量角色 / 会话 / 消息 + 心情 / 收藏 / 附件 / 设置 / 自定义标签；**AI 服务配置不导出**（Key 不落盘）。导入按 `ImportStrategy` 重映射 id，MERGE 不覆盖本机同名；「覆盖全部」需规则 10 确认；旧 v1 可读（`groupMembers` 忽略）。`CustomTraitsStore` 目录由 ViewModel 读写，`BackupManager` 无 Context。电脑备份 `PcBackupClient` + CLI `--sync`（`cli/src/backup.rs`，TCP 28302），`UPLOAD\t<size>\t<name>\n` / `DOWNLOAD\n` + 加密字节；改一端同步另一端和 `PcBackupClientTest`。相机 `TakePicture` + `FileProvider`，照片落 `filesDir/camera/`，不申请 CAMERA 权限；相册多选带 UUID。
- 插件引擎 `android-lua/`（Rust + mlua vendored Lua 5.4）→ `liblua_hal_jni.so` 放 `jniLibs/<abi>/`，JNI 包名 `com.luamcu.jni`，11 个 native 方法见 `android-lua/src/lib.rs`。一插件一 LuaState 串行到 `plugin-lua` 单线程，**禁止 UI 线程直接调**；异常只禁用自己，连续 5 次失败自动停用；Java 回调不得重入同一 LuaState（`Mutex` 不可重入）；事件总线只入队不回调。系统插件不可卸载，上限 512。默认插件开关：App 与 CLI 默认都只启用 `web-search`（联网搜索）与 `navigation-service`（导航服务），其余默认关闭；App 在 `PluginManager.start()` 按白名单补齐 `plugin_state` 显式开关、不覆盖已有选择，CLI 以 `DEFAULT_ENABLED_PLUGINS` 兜底 `Option<bool>`。
- 更新检查 `core/update/UpdateChecker.kt`：`update_check.enabled` 打开时 `MainActivity.onCreate()` **每个应用进程只检查一次**并提醒新版本（进程级 `AtomicBoolean`，系统杀掉进程后重开才再查；底部导航切回信息页会重建 Activity，不能重复弹窗），仅 `update_check.skipped_version` 记下的那一版不提醒（弹窗「去 GitHub 下载 / 跳过此版本 / 关闭」，关闭只关本次）；`AboutActivity` 只放「自动更新」开关、不设手动检查入口（更新页已并入关于页）；**不在应用内下载或安装 APK**，点「去 GitHub 下载」直接打开 `html_url` 发行页由用户自行下载，因此不申请 `REQUEST_INSTALL_PACKAGES`，`file_paths.xml` 只留 `camera/`。仓库改名同步 `UpdateChecker.REPO`。
- CLI 限流补发 `cli/src/outbox.rs`：按通道落盘 `outbox_qq.json` / `outbox_weixin.json`、指数退避、重启续发；QQ 复用 `msg_id + msg_seq`，微信新入站刷新 `context_token` 唤醒补发；永久错误不入队。
- CLI 入口与服务：`--serve` 一律启动全量服务（本地 API / 管理台 + QQ + 微信 + 手机备份），自启动统一登记 `--serve`。浏览器管理台在 `/`（`/admin` `/login` `/qq` `/weixin` 回落，扫码登录集成「机器人管理」；源码 `cli/web/admin.*`，产物 `cli/web/dist/admin.*` 由 `python tools/build_cli.py` 构建，`cli/src/api/admin_pages.rs` 编译期嵌入）；页面只展示用户视角，不出现接口地址、路径、错误码或标识；接口 `/api/v1/outbox*`、`/api/v1/admin/overview`、`/api/v1/server/settings`；插件开关覆盖写 `data_dir/plugin_ui_overrides.json`，隐藏控制台偏好写 `data_dir/server_ui.json`。`--serve` 另提供 OpenAI 兼容接口 `POST /api/v1/chat/completions`（别名 `/v1/chat/completions`），与 QQ/微信共用 `CompanionService`，只取最后一条 user 文本/图片作为当前轮，错误文本脱敏密钥。
- 游戏插件（gomoku / xiangqi / rps）：idle 时 `on_outbound` / `on_prompt` 返空、原文照发，AI 显式调开局工具才生效，「不玩了 / 停 / 结束」或 stop 工具回 idle，状态走 `host_chat_*`；猜拳隐藏用户拳名，棋类棋面对 AI 可见。画布落库由插件 `panel.record` 声明（缺省 false），宿主不硬编码：棋类棋盘 / 战况不进对话（终局不写、`ToolDirectReply.parse` 见 panel 且 `record!=true` 丢 `direct_reply`、中途退出不落），只有 AI 复盘 `sendReview` 进会话。地铁在 `navigation-service` 中：导出 `amap_route` / `metro_route` / `metro_info`，`metro_info` 只输出文字不带链接；数据源 `plugins/navigation-service/data/`（`tools/convert_metro_assets.py` 生成），改地图重跑脚本。
- 消息列表：会话行侧滑置顶 / 隐藏，「隐藏会话」页点开不恢复、长按恢复，菜单 `ConversationActionPopup`；消息长按复制 / 引用 / 收藏 / 多选 / 重新生成 / 删除，菜单 `MessageActionPopup`；查找页三页签。

## 7. 构建、发布、已知坑

```bash
python tools/ci_gate.py                             # CI 门禁：发布前必过（与 .github/workflows/ci.yml 同一脚本）
python tools/test_lua_stack.py plugins              # lua54 + 插件脚本冒烟（缺解释器自动 cargo build）
python tools/test_lua_stack.py all --with-gradle    # 上面 + Gradle 单测
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleRelease --offline --console=plain
python tools/release.py --tag vX.Y.Z --notes-file ... --dry-run   # 先 dry-run
```

- **发布前必须过一遍 CI 门禁**：本地跑 `python tools/ci_gate.py` 全绿（GitHub Actions `.github/workflows/ci.yml` 用 `--online` 跑同一脚本：密钥扫描、版本文档一致、CLI 单测、Lua JNI 冒烟、插件测试与 release 字节码编译、App 单测）；`tools/release.py` 默认会先自动跑一遍，失败直接停止，只有紧急情况才允许 `--skip-gate`。别跳过门禁直接发版。
- 改 JNI / 插件脚本先跑 `tools/test_lua_stack.py`；改模板 / 上下文跑 `PromptAssemblerTest`、`TemplateEngineTest`、`DshContextRegressionTest`。
- 已知坑：上下文 UI 没变查 `DshContext`；空回复查 Key 解密；回复慢换更快的模型 / 服务；缓存前缀失效查 `MoodPrompt` 误进稳定 system；情绪哨兵漏进气泡走 `RelationDirective.parseAndStrip()`；转发背景误进记忆查 `analyzed=true`；分手误判查 `IntentAppraisal`（改一端须同步 `cli/src/intent.rs`）。
- 文档只留当前用法；历史看 `git log`。

## 文档与提交规范

- **文档描述**：README 与文档的段落、介绍类文字不要用「标签：说明」式写法（`LABEL：XXX`），直接写成自然完整的句子；项目符号条目（`- **功能**：说明`）不在此限。
- **提交信息**：用简短的中文直接说清改了什么，例如 `更新README.md`、`补充 AGENTS.md 文档规范`；不加 emoji，不写无意义的前缀（如 `feat:` / `chore:`）。
