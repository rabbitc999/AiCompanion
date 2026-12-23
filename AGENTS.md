# AGENTS.md

给接手仓库的 AI / 协作者：只写「改代码前必须知道的事」。用户用法看 `doc/01-使用指南.md`，架构细节看 `doc/02-开发指南.md`，插件开发看 `doc/03-插件开发.md`。

## 0. 基本盘

- 版本 **1.8.9**；单测 742 项全过。Kotlin + XML / ViewBinding（无 Compose / Fragment / Navigation），Room + 本机文件，API Key 用 Keystore 加密。不上架商店，只走 GitHub Releases 发 APK；release 无 keystore 时回落 debug 签名，覆盖安装保数据。
- **AI 不操作手机**：只允许 `adb install`，禁止点击 / 滑动 / 输入 / UI dump / `am start` / 截图替用户验收。
- Windows / Git Bash：`JAVA_HOME` 指 JDK 根目录，adb 加 `MSYS_NO_PATHCONV=1`，路径用 `D:/...` 正斜杠（`tools/install.sh` 已封装）。
- 插件真相源是根 `plugins/`（入库）；`app/src/main/assets/plugins/` 是 `tools/build_plugins.py` 产物（git 排除）：debug 复制源码，release 用 `android-lua/target/release/luac54`（Lua 5.4）把入口 `main.lua` 编成 `main.luac` 并改写 manifest.entry。**只编入口**：require 模块走文本通道，字节码过 UTF-8 字符串会损坏；模块 / SKILL / README / icon / data 保持源码。脚本校验字节码版本字节 `0x54`，与引擎同为 mlua 5.4。
- 即时编译：`LuaState.compile()`（JNI `nativeCompile`）编源码，`LuaBytecodeCache` 按源码 + chunk 名 SHA-256 进程级缓存，与 luac54 产物同格式、都走 `evalBytes()`；zip 导入时 `PluginInstaller` 也编入口，失败降级保留源码。改 `android-lua/src/lib.rs` 须重编 `.so`（`bash android-lua/build.sh`，两个 ABI）；JNI 验收 `bash android-lua/host-test/run.sh`（61 项）。只有一份 `LuaState.java`（app 内）。
- `cli/` 是 Rust + mlua（Lua 5.4）桌面复刻，读根 `plugins/` 不读 assets 字节码；`[app].plugin_paths` / `AI_REPLY_PLUGIN_PATHS` 控制扫描目录。**只对齐引擎版本、不共享运行时**：`android-lua/` 与 `cli/` 是两个无关联 Cargo 工程，别抽公共 crate。Windows 临时目录不可写时给 cargo 设 `TMP` / `TEMP` 到工作区。

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleDebug --offline --console=plain
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
```

## 1. 页面与风格

- 三个根页平级：`MainActivity` / `ContactsActivity` / `SettingsActivity`，共用 `view_bottom_nav.xml` + `BottomNav.bind()`；二级页独立 Activity、系统返回栈、最多两层。**别引 Fragment / Navigation，别给根页加返回箭头。**
- 所有 Activity 清单写 `screenOrientation="portrait"`。通讯录拼音 A-Z / # 分组用 `PinyinIndex`，不用 `Collator`。
- 聊天设置入口在聊天页「≡ / ⋮」：角色 / 关系 / 聊天记忆 / 心情 / 背景 / 导出 / 置顶 / 隐藏 / 删记录 / 删角色；「锁定关系」只在关系页和全局设置页。
- 二级页骨架 `headBar` → `ScrollView` → 纵向 `LinearLayout` → `QqCard`，每张卡首项 `QqSectionTitle`，卡片间距只靠 `QqCard.layout_marginBottom`。
- 行类型四种：入口行 / 选择行（勾选即生效，无图标副标题箭头 tagline）/ 开关行（`MaterialSwitch`）/ 动作行（50dp 居中，危险红字）。白卡不叠白卡，复用卡底行 `background = null`，次级用 `QqInnerCard`。
- 配色样式页两张平级卡（主题配色 / 聊天背景）本页直接选；主题行只留色点 + 名称 + 勾，无 tagline / 保存。聊天背景全局共用 `chat_bg`。长文本编辑：编辑框吃剩余高度；表单改动即自动保存、退出页面补写，不设「保存」按钮（动作按钮如另存为 / 复制 / 导出 / 导入保留）。

## 2. 硬规则（不可违反）

1. 强调色只引用 `?attr/mcAccent` / `mcAccentDeep` / `mcAccentSoft` / `mcBubble` / `mcBubbleDeep` / `mcHead` / `mcPageBg` / `mcRipple`；别写死 `@color/qq_blue`。危险色 / 灰阶 / 白卡不参与换色。
2. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（50%），选中环用外层 `bg_avatar_ring` 不要 stroke；上传用 `AvatarSlotView`。
3. 图标按钮用 `bg_icon_ripple` + vector 图标，不用 emoji / 文字符号；滑杆用 `QqSlider`。
4. 不持久化 `content://` URI；相册 / 拍照先复制进 `getFilesDir()`。
5. 调试入口用 `BuildConfig.DEBUG` 包住，release 不能出现。
6. 公开类与关键方法写中文 KDoc，说明「为什么」。
7. 不加没必要的说明性文字：标题 / 行名说清就不补 tagline；只有后果不明显或高风险才写一行。
8. 性别四档男 / 女 / 自定义 / 秘密（默认秘密），一个字符串存 `personalityJson.companionGender` 或 `user_gender`；空串 / 旧 `OTHER` 读 `SECRET`；三处芯片走 `GenderPicker.bind()`。
9. MBTI 无 / 16 型 / 自定义（支持 `3w5` 这类），默认无；存 `personalityJson.mbti`（空=无，标准=`INTJ`，自定义=`CUSTOM:xxx`）；角色编辑页走 `MbtiPicker.bind()`；有则进稳定区（`system_single.tmpl` 的 mbti 条件行）。
10. 删除 / 危险操作统一用 `MaterialAlertDialogBuilder(this, R.style.Theme_Companion_Dialog)` 二次确认，文案写清后果。**例外**：聊天单条消息删除（长按即时删，用户明确要求不确认）、隐藏会话 / 清搜索日期这类可逆轻操作。
11. **绝不泄露 API Key / 密钥**：真实 Key、token、密码不得写进源码、脚本、测试、注释、文档、日志或任何 git 提交（含历史）。测试只用 `sk-test` / `sk-mock` / `sk-xxx` 占位；调试脚本从环境变量读。密钥只经 Keystore（App）/ 环境变量（CLI）/ `host_secret_get`（插件）获取，不落盘、不进 prompt。提交前用 `git log --all -p -S 'sk-'` 自查；一旦误提交，先去服务商吊销 Key，再用 `git filter-repo --invert-paths` 清掉历史并强推，通知所有克隆者重新克隆——只删当前文件没用，旧提交仍能被翻出来。

## 3. 数据与已删除功能

- **已整体删除、别加回**：群聊（v19 丢 `group_members` 表和群会话）、长期记忆（`memories` / `core/memory` 只留兼容）、灵魂画像（`soul_insights` / `insight_history` 只留兼容）、语音通话、详细地址。
- Room 2.6.1，12 张表（+ 插件表）；关系档案只走 `RelationCodec`，别手改 JSON；`conversations` 只存单聊，`senderName` 是每次回复快照、不回填。
- 单聊只有一个会话，从头聊靠复制角色（`CompanionDuplicateActivity`）：带走摘要必须带 `summaryCursor`（清零会盖掉新记忆），消息永不复制，人设 / 服务 / 头像照搬，列表状态清零。
- Token 预览：角色编辑 / 扮演用 `TokenEstimator`，单聊 `attachedTokenHint` 用 `PreviewTokenCounter` 只统计摘要；新增随消息注入的上下文要同步进预览。
- `RecentMessageCache` 只读不写，进程级预载每会话最近 40 条，新入口首帧 `seed()`，别当真相源。聊天分页首屏 20、上滑加载 30，翻页只影响展示，上下文 / 摘要仍走 `getLatest` 全量。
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

- 稳定 system 放身份 / 称谓 / 风格 / 规范 / 画图 / 边界；动态区顺序：扮演长文本 → 补充设定 → 称呼 → 好感度 → relation → 情绪 → 聊天摘要 → 语音。长文本和补充设定绝不进稳定区；情绪 / 心情 / 天气 / 画像不进稳定区（避免打穿缓存前缀）。
- 只发完整轮，半截 user / 孤儿 assistant 丢弃；历史图片只留 `[图片]`，只有当前轮带 data-url；按整轮压缩（20 轮 / 24k 字符）。`buildMessages()` 是旧兼容入口。
- 滚动摘要 `SingleChatSummarizer`：`conversations.summary` 存 20 轮外旧对话（≤1200 Token），每溢出 8 轮更新，输出「当前仍成立…过往…核心信息点…」一行；`SummarySections` 负责 UI 三段，保存 `compose()` 拼回。
- 手动改 / 删摘要＝改写记忆：不调模型、只落库、危险色 + 确认，保留 `summaryCursor`；`guardMemoryEdit()` 拦入口带「不再提示」键 `memory_edit_warning_hidden_single`。
- 工具失败轮：`sanitizeHistorySummary()` 剥失败句，`completeTurns()` 过滤兜底句；`RepeatFolder` 输入输出各折叠一次。工具灰字按工具名去重（`recordToolBubble()`），成功覆盖失败，别用 `工具名|fail`/`|ok` 当 key。
- 发送流程：写 user → `getLatest(160).asReversed()` → DSH → stream/complete → Completed 后写 assistant → `afterReply()` 关系演化。`stop()` 只客户端取消，服务端可能仍计费。
- 失败重生成 `AiFailurePolicy`：网络 / 服务端 / 限流 / 解析 / 空输出可重试一次，认证 / 余额 / 参数不重试；仍失败发临时 `role=system` 气泡，不落库 / 不进 prompt / 不进摘要。

## 5. 情绪、关系、心情

- 情绪 / 好感 / 关系三套独立：情绪 append-only `mood_events` 惰性衰减，`MoodDynamics.appraiseInput()` 明确伤害 / 道歉直接记事件并跳过模型 directive；气泡下只显示档位短句、不显示数字。
- 好感满 100 正数 delta 转 `stability`（45 起）；AI 单次 ±25，改类型无门槛；手动滑杆写 `relation_history`；升格要用户近期表态、亲近组稳定度 ≥30 组内互转，AI 降格走隐藏冷静期（明说分手绕过）。
- 手动改类型 / 拖好感 `guardManualChange()` 弹提醒带「不再提示」键 `relation_manual_change_warning_hidden`，取消回滚视觉。
- 自定义关系 `RelationKind.CUSTOM` 用 `CUSTOM:文字`（≤10 字）存 `KEY_KIND`，`customLabel` / `displayKindLabel` 展示；AI 不许改类型但好感照常浮动（区别于全局 `locked` 冻结数值）；`kinds` 候选排除 CUSTOM。
- 心情 UI 在聊天设置：`cardMood` 常显（默认 / 无状态＝平静），`rowMood` 进 `MoodActivity` 看 v/a/tension/intensity 与 24h 曲线；关系页不放心情；`mood_volatile.tmpl` 无条件写「此刻心情：{{badge}}」。
- 自定义性格标签：`CustomTraitsStore` 存 SharedPreferences JSON（`custom_traits` / `catalog_v1`）；内置常量在 `SystemTraits`（`BUILTIN_CONFIGS`，id＝标签名不带 `sys-`），自定义 id 用 UUID。设置页 → `CustomTraitsActivity` 五组卡：内置挂「系统」只读，自定义挂「自定义」可编辑 / 删除（删除走硬规则 10 确认）；角色只存标签名，改 / 删定义不影响已选角色。
- 矛盾独立页 `TraitConflictsActivity`：`List<CustomConflict>` 渲染成列表，点条编辑、底部新增；编辑页只单选对方标签（候选排除自己和已占用）+ 写原因；JSON 随 Intent 往返，返回整份后重铺；只读内置页不挂点击。
- 自定义标签可写解释 / 示例 / 多条矛盾；`CustomTraits.guide()` 折成 `trait_guide` 注入稳定区（`system_single.tmpl` include `custom_traits.tmpl`，内置解释不注入）；矛盾经 `conflictRules()` 并入 `personalityConflicts()`，两标签同时选中才报警；`CompanionApp.onCreate` 灌进程内缓存。

## 6. Prompt、文件、插件、其它

- 提示词全是资源 `app/src/main/resources/prompts/*.tmpl`，`TemplateEngine` 渲染；`PromptAssembler` 只塞数据，别把成段提示词写回 Kotlin。`{% if %}` 独占行多换行，相邻条件块写 `{% endif %}{% if x %}`。
- 温度夹 `0.0..1.2`，`frequency_penalty=0.3`、`presence_penalty=0.2`；402＝`AiException.Balance` 不重试。
- 角色级 AI 覆盖：`aiOverrideEnabled` 打开后 `aiTemperature` / `aiThinkingMode` / `aiFileParsingOverride` 覆盖服务（-1=跟随），统一在 `AiServiceResolver.resolve()` 应用（Room v18，纯计算见 `AiPropertyOverride`）。服务最大输出 400000（`TOKENS_MAX`），显示 >1000 用 k 单位。
- 主聊天永远带 `response_format=json_object`（后台不带）；空内容重试一次，再降级 JSON→text→关 response_format。JSON `{text,silent,image[],file[],second,relation,mood}`；裸 SVG/HTML 由 `BareImageJson` 识别，裸 `{name,content}` 由 `BareFileJson` 识别；解析不出返回空让重试。
- 表达口径：不主动报百分比 / 概率数字；括号只放客观可见动作；生气可 `silent=true`；公式走 `.md` 文件通道，正文不放 Markdown。占位防护 `PlaceholderEcho.isEcho()` 命中重生成，仍无效关 response_format，都失败抛 `AiException.EmptyOutput` 不落库。
- 文件只读不写：docx/xlsx/txt/md 抽文本，PDF 转图最多 10 页；正文只进当前轮，历史留占位，6000 字截断；附件走 `FileCards`，PDF 用 `ZoomableImageView`，md 用 Markwon + `LatexInlineNormalizer`。
- 转发 `sendWithBackground()`：摘要背景一次性 user 消息、不落库，`analyzed=true`、`afterReply(skipBackgroundLearning=true)`，解析失败 fail-closed。
- 语音播报默认关、只读之后新回复、用系统 TTS；`SpeechBaseline` 判基线，`SpeechText.clean()` 剥源码；`tts_default_synth` 为空要重绑服务。
- 位置天气插件化：内置 `location-weather`（kind=prompt+tool，已合并原 `city-weather` 的 `city_weather` 工具）；含 location 权限的插件启用走权限申请 + `LocationRepository.setEnabled(true)`；详细地址已撤销。Kotlin 侧**只采集缓存 GPS**（`LocationRepository.refresh()`，失败退避 5 分钟、定位数据 24h），坐标→城市/区县由插件用 `data/cities.json` + `data/districts.json` 离线 json 解析 + 最近邻反查（`modules/geo.lua`）；天气由插件 `on_timer`（WorkManager 30 分钟）按位移>5km 或 TTL 2h 拉 Open-Meteo 写 `host_kv`（`modules/weather.lua`），`on_prompt` 只读 KV 现算位置、零网络。App 侧 weather 包 / OfflineGeocoder / `locations` assets 已删除，`host_weather()` 恒空。
- 备份 `.bak`（两端统一，不兼容旧 `.aibackup`）：`BackupEnvelope` v2 全量——全部角色 / 会话 / 消息 + 好感度 / 心情 / 收藏 / 附件 / 设置 / 自定义标签；**AI 服务配置不导出**（Key 不落盘）。导入按 `ImportStrategy` 做 id 重映射，MERGE 不覆盖本机同名；「覆盖全部」需二次确认（硬规则 10、`ImportStrategy.requiresConfirm`）；旧 v1 可读（`groupMembers` 忽略）。`CustomTraitsStore` 目录由 ViewModel 读写，`BackupManager` 无 Context。
- 电脑备份 `PcBackupClient` + CLI 的 `reply-cli --sync`（`cli/src/backup.rs`，Rust TCP 28302），协议 `UPLOAD\t<size>\t<name>\n` / `DOWNLOAD\n` + 加密字节；改一端同步另一端和 `PcBackupClientTest`。
- 相机 `TakePicture` + `FileProvider`，照片落 `filesDir/camera/`，不申请 CAMERA 权限；相册多选文件名带 UUID。
- 插件引擎 `android-lua/`（Rust + mlua vendored Lua 5.4）→ `liblua_hal_jni.so` 放 `jniLibs/<abi>/`；JNI 包名 `com.luamcu.jni`，11 个 native 方法契约见 `android-lua/src/lib.rs`。一插件一 LuaState 串行到 `plugin-lua` 单线程，**禁止 UI 线程直接调**；异常只禁用自己，连续 5 次失败自动停用；Java 回调不得重入同一 LuaState（`Mutex` 不可重入）；事件总线只入队不回调。系统插件不可卸载，上限 512。App 与 CLI 默认都只启用 `web-search`（联网搜索）与 `navigation-service`（导航服务），其余默认关闭；App 在 `PluginManager.start()` 按白名单给无记录插件补齐 `plugin_state` 显式开关、不覆盖已有用户选择，CLI 以 `DEFAULT_ENABLED_PLUGINS` 兜底 `Option<bool>`。QQ/微信出站遇到平台限流或风控时走 `cli/src/outbox.rs`：按通道落盘 `outbox_qq.json` / `outbox_weixin.json`、指数退避补发、重启续发；QQ 重试复用 `msg_id + msg_seq`，微信新入站刷新 `context_token` 唤醒补发；永久错误不入队。CLI 取消 `--qq` / `--robot` / `--weixin` 参数，`--serve` 一律启动全量服务（本地 API / 管理台 + QQ + 微信 + 手机备份），自启动统一登记 `--serve`；浏览器管理台在 `/`（`/admin` `/login` `/qq` `/weixin` 兼容回落，扫码登录集成在「机器人管理」，无独立登录页；源码 `cli/web/admin.html` / `admin.css` / `admin.ts`，产物 `cli/web/dist/admin.*`，由 `python tools/build_cli.py` 构建，Rust `cli/src/api/admin_pages.rs` 编译期嵌入）；页面只展示用户视角信息，不出现接口地址、路径、错误码或标识，管理端接口补 `/api/v1/outbox*`、`/api/v1/admin/overview`、`/api/v1/server/settings`；管理台改插件开关持久化到 `data_dir/plugin_ui_overrides.json`，隐藏控制台偏好到 `data_dir/server_ui.json`。`--serve` 内另提供 OpenAI 兼容接口 `POST /api/v1/chat/completions`（与 `/v1/chat/completions`），与 QQ/微信共用 `CompanionService`，只取最后一条 user 文本/图片作为当前轮，错误文本脱敏密钥。
- 游戏插件（gomoku / xiangqi / rps）状态机：idle 时 `on_outbound` 返空、`on_prompt` 返空、原文照发；AI 显式调开局工具才生效；说「不玩了 / 停 / 结束」或 stop 工具回 idle；会话状态走 `host_chat_*`。猜拳隐藏用户拳名，棋类棋面对 AI 可见。
- 画布落库由插件 `panel.record` 声明（缺省 false），宿主不硬编码：棋类棋盘 / 战况不进对话（画布终局不写、聊天 `ToolDirectReply.parse` 见 panel 且 `record!=true` 丢 `direct_reply`、中途退出不落），只有 AI 复盘 `sendReview` 进会话；要留结果显式 `record=true`。
- 地铁并入 `navigation-service`（`metro-planner` 已删）：导出 `amap_route` / `metro_route` / `metro_info`，`metro_info` 只输出文字不带链接；数据源 `plugins/navigation-service/data/`（由 `tools/convert_metro_assets.py` 生成），改地图重跑脚本。
- 消息列表：会话行侧滑置顶 / 隐藏，「隐藏会话」页点开不恢复、长按恢复，菜单 `ConversationActionPopup`；消息长按复制 / 引用 / 收藏 / 多选 / 重新生成 / 删除，菜单 `MessageActionPopup`；查找页三页签。

## 7. 构建、发布、已知坑

```bash
python tools/test_lua_stack.py plugins              # lua54 解释器 + 插件脚本冒烟（缺解释器自动 cargo build）
python tools/test_lua_stack.py all --with-gradle    # 上面 + Gradle 单测
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:assembleRelease --offline --console=plain
python tools/release.py --tag vX.Y.Z --notes-file ... --dry-run   # 先 dry-run
```

- 改 JNI / 插件脚本先跑 `tools/test_lua_stack.py`；改模板跑 `PromptAssemblerTest` / `TemplateEngineTest`；改上下文跑 `DshContextRegressionTest` / `DshPromptAssemblyTest` / `RuntimeTimeContextTest` / `UserSummaryEditTest`。
- 已知坑：上下文 UI 没变查是否真走 `DshContext`；空回复查 Key 解密；回复慢关流式；缓存前缀失效查 `MoodPrompt` 误进稳定 system；情绪哨兵漏进气泡走 `RelationDirective.parseAndStrip()`；转发背景误进记忆查 `analyzed=true`。
- 文档只留当前用法；历史看 `git log`，旧笔记在 `doc/archive/`。
