# AGENTS.md

> 给接手这个仓库的 AI / 协作者。
>
> - **想「改对东西」→ 读本文件**；想「搞懂这个 App 有什么」→ 读 `README.md`。
> - 本文只写判断依据、硬规则和踩过的坑，不重复 README 里的功能罗列。
> - 当前版本 **1.0.4**（`versionCode 7`），远端 `main` 与本地一致；已发布 v1.0.0 ~ v1.0.4。

---

## 0. 接手第一天（照做）

```bash
cd <仓库根目录>                                        # 就是有 settings.gradle.kts 的那一层
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # 本机 JAVA_HOME 指向了失效目录
./gradlew :app:assembleDebug --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.rabbitc.aicompanion/.MainActivity
```

三件事先确认，否则后面全是白工：

1. **Gradle 根目录是仓库根目录**，不是 `android/`。仓库里的 `android/` 是历史遗留的空壳（只剩 `app/build/` 中间产物），已在 `.gitignore` 里排除。`cd android && ./gradlew` 这种写法会让人误以为构建成功但产物在别处。
2. **必须先配 AI 服务**才能聊天：「AI 服务」页 → 新建 → 填 `baseUrl`（`https://api.deepseek.com` 或任意 OpenAI 兼容地址）、模型名、Key → 设为默认。没有默认服务时聊天会直接抛 `AiException.BadRequest("尚未配置 AI 服务…")`，这不是 bug。
3. **主动消息的 30 秒测试只在 debug 包出现**（`BuildConfig.DEBUG`）。测完要验证 release 没这行：装 release 后进设置页 `uiautomator dump`，grep 不到「测试主动消息」才算过。

---

## 1. 项目是什么

- 包名 `com.rabbitc.aicompanion`，应用名「陪伴Ta」。本地优先的 AI 伴侣 App：捏角色 → 接 OpenAI 兼容接口 → 聊微信式的天。
- `minSdk 26 / compileSdk 35 / AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.10.2`（wrapper 走腾讯镜像），单模块 `:app`，**没有 flavor**。
- 全部 Kotlin + XML 布局 + ViewBinding，无 Compose（根脚本声明了 compose 插件但没用）。
- 数据全在本机：Room 9 张表（schema version 3，有 1→2→3 迁移），API Key 走 AndroidKeyStore。
- 主代码约 1757 行 / 46 个 Kotlin 文件 / 25 个布局 —— 体量小，**改动前把相关文件读完是划算的**。

---

## 2. 硬规则（违反会返工）

1. 界面只用 XML + ViewBinding，Kotlin 只做绑定与逻辑；**不新增 Compose**。
2. 颜色只引用 `values/colors.xml` / `values/metro_colors.xml`，不硬编码色值。
3. **全应用锁竖屏**：每个 `<activity>` 都必须写 `android:screenOrientation="portrait"`（`<application>` 不支持该属性）。新增 Activity 漏了就会出现横屏版面，而所有布局都是按竖屏写的。
4. 头像一律 `ShapeableImageView` + `ShapeAppearance.Metro.Avatar`（`cornerSize 50%`）；**不要**用 `ImageView` + `clipToOutline`。
5. 图标按钮背景统一 `@drawable/bg_icon_ripple`（10dp 圆角水波纹）。Material 默认的大圆圈 ripple 用户明确反对过。
6. 滑杆统一 `QqSlider`：4dp 轨道 + 14dp 圆点，`tickVisible=false`、`haloRadius=0`、`trackStopIndicatorSize=0`、`labelBehavior=gone`。**别把底部那条横杠/白色大圆点加回来**（用户嫌它丑，曾两次要求去掉）。
7. 聊天里的文字气泡 `TextView` **必须 `textIsSelectable="false"`**。设成 true 会吃掉长按事件，应用自己的「收藏 / 复制 / 重新生成 / 删除这条消息」菜单弹不出来，只会弹系统的复制翻译条。
8. 调试入口一律 `BuildConfig.DEBUG` 包起来；release 包不能出现任何测试按钮。
9. 不要把 `content://` URI 存进数据库或 SharedPreferences，文件先复制进 `filesDir`。
10. 房间数据库改表必须写 `Migration` 并升 `version`，同时保留 `fallbackToDestructiveMigrationOnDowngrade()`。降级可以毁数据，升级不行。
11. `UpdateChecker.REPO` 必须与 `git remote get-url origin` 一致（现在是 `rabbitc999/AiCompanion`）。仓库迁移、改名要一起改，否则检查更新永远 404、界面显示「还没有发布过发行版」。
12. 请求体里的 `temperature` 必须在客户端夹到 `≤ 1.2`（`OpenAiCompatibleClient.MAX_TEMPERATURE`）。UI 滑块上限也是 1.2，**不要为了「更有创意」放开**，理由见 §4.2。

---

## 3. UI 规范

**配色**（只做浅色，不跟随系统深色）：主色 `#12B7F5` / 深蓝 `#0096D6` / 浅蓝容器 `#E1F4FF` / 页面底 `#F5F6F8` / 卡片 `#FFFFFF` / 主文字 `#1A1A1A` / 次文字 `#8A8A8A` / 分割线 `#ECECEC` / 危险 `#E24B4A` / 水波纹 `#1F12B7F5`。

**结构**：底栏 4 项（消息 / 角色 / AI 服务 / 设置，仅主页面显示）；记忆、画像、数据中心是二级页（无底栏）；聊天、角色编辑、服务编辑是独立全屏 Activity（带 `windowSoftInputMode="adjustResize"`）。

**组件**：`QqHeadBar / QqCard / QqRow / QqSlider / QqHeadIconButton / QqToolIcon / QqLinkText`；共享 drawable `bg_bubble_ai / bg_bubble_user / bg_icon_ripple / bg_gradient_*`。

**导航**：底栏 item id 必须与 `nav_graph.xml` 的 fragment id 完全一致，否则 `setupWithNavController` 只高亮不跳转。跨 Activity 回主页用 `MainActivity.intentTo(context, destinationId)`（`CLEAR_TOP|SINGLE_TOP` + `nav_target` extra）。

---

## 4. 口径（最容易改错的地方）

### 4.1 上下文组装只有一处

`PromptAssembler.buildMessages()` 是**唯一**的 prompt 入口（聊天、重新生成、主动消息都走它）。顺序固定：system（人格 → 长文本 → 表达规范 → 边界 → 记忆 → 画像）→ 历史消息 → 当前输入。

- 改语气/风格：改 `buildSystemPrompt()`，不要在各个调用点拼字符串。
- 长文本 `LONG_DOC_CONTEXT_LIMIT = 6000`：存储上限 2 万字（`CompanionsViewModel.LONG_DOC_LIMIT`），只注入前 6000 字。整篇塞进去既贵又容易带偏文风。
- 记忆只在 `enabled && confirmed` 时才注入；画像全部注入但措辞标注「概率性，仅供参考」。

### 4.2 输出质量：这是个已经踩过的坑，别退回去

现象：用户贴过一整段「词表乱拼」的回复（「…见…就容你摇那个没说别什么躲用我就着按窗手指…」）。

根因两条，缺一不可：
1. 温度滑块上限曾是 **2.0**，DeepSeek 在 2.0 时分布严重失真，开始随机拼词；
2. 乱码回复作为 assistant 消息进了上下文，下一轮模型把它当「我的风格」继续模仿 → **自我强化螺旋**，越聊越离谱。

现在的四道保险：
- `temperature` 客户端硬夹 `coerceIn(0.0, 1.2)`，UI 上限 1.2，超过 1.0 显示提示；
- `frequency_penalty = 0.3`、`presence_penalty = 0.2`；
- 表达规范写进 system prompt（1～4 句、括号动作最多一处 ≤20 字、不许重复句式、**上下文有混乱内容时不许模仿**）；
- 长文本截断到 6000 字。

**还有一条运营侧的办法**：历史里已经存在的乱码消息必须删掉（长按 → 删除这条消息），否则模型会一直学它。修代码不修历史，症状不会消失。

### 4.3 流式重试不能拼接

`streamChat()` 的 `sb` 在重试时**必须** `setLength(0)`，且只在 `sb.isEmpty()` 时才允许重试。反过来写（不清空就重试）会把两次生成首尾拼成一条，表现是「回复读起来像两个人接话」。

### 4.4 关系阶段与记忆都是「回复落库后」的副作用

`ChatViewModel` 在 assistant 消息写库后跑 `afterReply()`：
- 关系阶段按累计消息数只升不降：`>=30` 熟悉、`>=120` 亲密、`>=300` 稳定；
- 记忆抽取（`MemoryExtractor`）产出**候选**，`confirmed=false / enabled=false`，必须用户在记忆页确认。**不要改成自动启用**——用户明确要的是「可审阅的记忆」；
- 失败静默跳过，不阻断聊天、不弹错。

灵魂画像是**手动触发**（画像页「分析」），不是每轮都跑；`SoulAnalyzer` 输出 7 个固定维度，`parse()` 要能吃下模型带 ```json 围栏或前后废话的输出。

### 4.5 主动消息

- `ProactiveWorker.schedule()` 用 15 分钟周期（WorkManager 的最小周期），阈值 `proactive_idle_minutes` 15–2880、步进 15；旧的 `proactive_idle_hours` 仍读作 fallback。
- 判定顺序：开关 → 免打扰（跨零点要按 `hour >= start || hour < end` 判）→ 闲置时长 → 生成 → 写进**最新会话** → 通知。
- **当前只对 `getAll().firstOrNull()`（最近更新的那个角色）生效**，不是全角色轮询。要改多角色，得一起改通知 id（现在写死 `NOTIFICATION_ID = 1001`，多角色会被覆盖）。
- 生成失败用兜底文案「想你了，回来聊聊天吧」，不弹错误。

### 4.6 更新检查

`core/update/UpdateChecker.kt`，与 Metro View 同一套策略，边界刻意保持窄：

- 只 GET `https://api.github.com/repos/rabbitc999/AiCompanion/releases/latest`，读 `tag_name` / `html_url` / `assets[].browser_download_url`，**不上传任何内容**；
- 启动检查的节流在 SharedPreferences `update_check`：`last_check_at`（一天一次）、`prompted_version`（同一版本只弹一次）、`enabled`（开关）；
- 开关关掉后 `checkOnLaunch()` 直接返回，设置页的「检查」按钮也置灰，**不能出现「关了还在偷偷请求」**；
- 版本比较只取数字段（`v1.0.0` → `[1,0,0]`），解析不出数字一律当「不新」，宁可漏报不误报；
- 404 统一显示「还没有发布过发行版」——仓库不存在时 GitHub 也返回 404，文案上不区分，别在这里加「仓库不存在」的提示。

### 4.7 备份格式

`.aibackup` = 魔数 `AIBK` + 格式版本 + salt + IV + AES-GCM 密文，密钥 PBKDF2 15 万次。**API Key 永远不进备份**，导入后必须重填——这是刻意的取舍，别为了「方便」把 Key 塞进去。导入策略三种：合并（默认）/ 副本 / 覆盖，`preview()` 必须先算冲突数给用户看。

---

## 5. 常见任务 SOP

**加一个性格标签**：`CompanionsViewModel.STYLE_OPTIONS`（或 DYNAMICS/EMOTION/EXPRESSION）加词 → 检查 `CONFLICT_PAIRS` 要不要补矛盾规则 → `CompanionPreview` 补一句示例语气（可选）→ 进角色编辑页确认芯片能选中、能保存。

**加一个滑块**：`SLIDERS` 加键 → `activity_companion_edit.xml` 加 `item_slider.xml` → `PromptAssembler` 的「性格强度」是按 Map 遍历，不用改 → 想联动矛盾检测就在 `conflicts()` 补规则。

**换模型 / 加服务商预设**：`ProviderPresets` 加条目 → 「AI 服务」页新建时可选。协议目前只实现 OpenAI 兼容一种；`thinkingMode` 走 `reasoning_content` 分支（`StreamEvent.ReasoningDelta`），新模型不返回这个字段就当没有。

**改聊天页交互**：布局 `activity_chat.xml`（标题栏 / `chatArea` / `attachmentRow` / `generatingBar` / `inputBar` / 工具条），逻辑 `ChatActivity.kt`，消息渲染 `MessageAdapter.kt`（`bindAvatar()` 处理双头像，`payload` 只刷新头像）。加长按菜单项：`showMessageActions()` 里加 label 和分支，注意 `msg.id <= 0` 的流式临时消息不参与。

**改备份字段**：`BackupModels.BackupEnvelope` 加字段（必须给默认值，旧文件要能读）→ `collectEnvelope()` 填 → `preview()` 算冲突 → `import()` 落库。四处漏一处就会出现「导出了但导不回来」。

**加数据库表/字段**：`Entities.kt` → `Daos.kt` → `AppDatabase` 的 entities 与 `version+1` + 新 `Migration`。

---

## 6. 发版

版本号改 `app/build.gradle.kts` 的 `versionCode`（+1）与 `versionName` → 出包 → 用 `tools/release.py` 发 GitHub Release：

```bash
./gradlew :app:assembleRelease
python tools/release.py --tag v1.0.0 --name "v1.0.0 首个正式版" --notes-file tools/out/notes.md --dry-run
python tools/release.py --tag v1.0.0 --name "v1.0.0 首个正式版" --notes-file tools/out/notes.md
```

- 脚本从 `git credential fill` 取 token（本机没有 gh CLI），不需要额外配置；
- `--dry-run` 会校验凭据、APK、`versionName` 与 tag 是否对得上，**先跑它**；
- 资产名固定 `AiCompanion-<versionName>.apk`，`pickApk()` 取第一个 `.apk`，所以一个 release 只挂一个包就行（现在没有 flavor）；
- 发完让客户端「检查更新」验证：版本号相同应显示「已是最新版本 vX.Y.Z」。

## 7. 构建、装包、调试

### 构建
```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew :app:assembleDebug  --console=plain
./gradlew :app:assembleRelease
./gradlew :app:testDebugUnitTest
```
- 本机 `JAVA_HOME` 指向 `C:\Program Files\Java\jdk-22\bin`（多了一层 `bin`）会直接报 invalid directory，必须覆盖。
- release 在没有 keystore 时**回落到 debug 签名**（`build.gradle.kts` 里有判断）。这样侧载升级能覆盖调试包、聊天数据不丢；真发版前要把 `keystore/companion-release.jks` 放好并在 `~/.gradle/gradle.properties` 写四个 `COMPANION_*` 属性。

### 装包
```bash
adb devices
adb -s <serial> install -r app/build/outputs/apk/release/app-release.apk
adb -s <serial> shell am start -n com.rabbitc.aicompanion/.MainActivity
```
本机常连两台：模拟器 `emulator-5554` 和真机 `998f7aff`（2607DRA18C / Android 16 / 1280×2772）。**指定 `-s`**，否则 adb 会报 more than one device。

### 界面验证
```bash
adb -s <serial> exec-out screencap -p > shot.png
adb -s <serial> shell uiautomator dump //sdcard/u.xml
adb -s <serial> shell cat //sdcard/u.xml
```
- Git Bash 下 `/sdcard/...` 会被 MSYS 转成 Windows 路径，**必须写 `//sdcard/...`**。
- 控件坐标从 dump 的 `bounds` 取；截图看的是缩放图，**别按截图比例直接算坐标**（1280 宽的真机按 500 宽看要 ×2.56）。
- `adb shell input text` **只支持 ASCII**，中文打不进去；`cmd clipboard` 在这台 ROM 上不存在。要测中文对话，要么用真实键盘输入，要么用英文短句触发（模型仍会用中文回）。

---

## 8. 已知坑位（都踩过）

- **`textIsSelectable="true"` 吃长按**：气泡 TextView 设了它，长按只弹系统「复制/翻译」，应用菜单永远出不来。已改 false（复制改由菜单提供）。
- **`adb push/pull` 路径被改写**：`/sdcard/x` → `C:/Program Files/Git/sdcard/x`。一律 `//sdcard/x`。
- **`uiautomator dump /sdcard/u.xml` 失败**：同上，用 `//sdcard/u.xml`。
- **release 没有调试行但 debug 有**：靠 `BuildConfig.DEBUG`；`buildFeatures { buildConfig = true }` 必须开着，否则 `BuildConfig.DEBUG` 编译不过。
- **版本号两处**：`app/build.gradle.kts` 的 `versionName` 与设置页显示。设置页已改成读 `BuildConfig.VERSION_NAME`，别再硬编码（曾经硬编码 `v0.2.0` 而 gradle 里是 0.1.0，对不上）。
- **温度滑块 `valueTo` 必须与客户端夹取上限一致**，否则用户能拖到 2.0，界面显示 2.0、请求实际被夹到 1.2，看起来「调了没用」。
- **表情面板居中**：用嵌套 `LinearLayout` + 透明占位格实现 `EMOJI_PER_ROW = 6` 居中；用 GridLayout 会左对齐（改过一次被用户打回）。
- **免打扰跨零点**：`22 → 8` 这种区间不能写成 `hour in 22..8`（恒 false），要 `hour >= 22 || hour < 8`。
- **`app_settings` 存布尔**：用 `getBool/setBool` 扩展（`true/false` 字符串），别直接 `get()` 后自己解析。
- **多设备 adb 混用**：`adb install` 不带 `-s` 会失败或装错机器。
- **WebView 吃掉触摸**：把 click 挂在包 WebView 的父容器上永远收不到；而「ACTION_DOWN 就 performClick」又会让滑动列表直接弹全屏。正解是盖一层透明 View 专门接点击（`HtmlPreview.bind`）。
- **未 attach 的 WebView 画出来是全白**：导出 PNG 必须把离屏 WebView 挂进弹窗 root，再 `translationX = -20000` 挪出屏幕；顺带一个坑——未 attach 的 View `post{}` 只是排队等 attach，永远不跑，延迟要用 `Handler(Looper.getMainLooper())`。
- **CSS `zoom` 之后 `getBoundingClientRect()` 还是旧值**：导出裁图要自己乘 zoom 系数，否则只截到左上角一块。
- **WebView 里 `body{display:flex; align-items:center}` 配 `min-height:100vh`** 才是真的垂直居中；只写 `height:100%` 而 `html` 没高度会失效。
- **`tools/gen_res.py` 的 BASE 是绝对路径**：脚本按「生成 vector 图标」用，路径写的是本机 `D:/Desktop/Workspace/Project/ai-companion/app/src/main/res`；换机器或改目录结构要同步改。

---

## 9. 页面清单

| 分组 | 页面 | 内容要点 |
|:---|:---|:---|
| 主 | `ConversationListFragment` 消息 | 会话列表（`ChatListRow` 投影）、搜索、新建、点进聊天 |
| 主 | `CompanionsFragment` 角色 | 角色卡片、新建/编辑/删除 |
| 主 | `ProvidersFragment` AI 服务 | 服务卡片、设为默认、新建/编辑/删除 |
| 主 | `SettingsFragment` 设置 | 我的头像、主动消息（开关/阈值/免打扰/测试）、聊天背景、数据中心、版本号 |
| 二级 | `MemoryFragment` 记忆 | 分类筛选、确认启用、增删改 |
| 二级 | `SoulFragment` 画像 | 7 维洞察、证据、版本历史、手动分析 |
| 二级 | `DataCenterFragment` 数据中心 | 加密导出（范围可选）、导入预览、三策略 |
| 全屏 | `ChatActivity` 聊天 | 流式、停止、重新生成、消息菜单、背景、表情、会话管理、AI 画的 SVG/HTML 图（点开全屏、存 PNG、存源文件） |
| 全屏 | `CompanionEditActivity` 角色编辑 | 形象、标签、滑块、长文本导入、矛盾提示、人格预览、绑定服务 |
| 全屏 | `ProviderEditActivity` 服务编辑 | baseUrl/模型/温度/流式/视觉/思考模式/Key |

---

## 10. 待办与已知遗留

- **图片消息没有做多模态**：`MessageEntity.attachmentIds` 只存路径、气泡只显示「🖼️ N 张图片」，`AiProviderEntity.supportsVision` 字段空着。要做就得在 `PromptAssembler` 里改消息结构（`ChatMessage` 目前是纯文本）。
- **停止生成是客户端断开**，服务商侧可能仍计费。
- **主动消息只覆盖单个角色**（见 §4.5），多角色需要改通知 id 与循环。
- **没有云同步 / 多设备**，换机靠 `.aibackup`。
- **AI 群聊只有设计、没有代码**：完整施工图见 §11，先做 M0 验证内容，再动 UI。
- **`Attachments` 表 `encryptedRef` 字段预留未用**。
- **`protocol` 支持 `ANTHROPIC` 的注释是假的**：实际只走 OpenAI 格式。
- 单元测试只有 4 个文件 30 个用例（`OpenAiCompatibleClient` 14、`DeepSeekLive` 5、`PromptAssembler` 6、`PersonalityConflicts` 5）；UI 与 Room 都没有测试。

---

## 11. 已设计未实现：AI 群聊（施工图）

> 状态：**只有设计，没有代码**。用户明确说「先不实现」，等排期。
> 这一段就是给下一个 AI 的施工图：照做即可，别重新发明；有疑问先看「11.13 不要做的事」。

### 11.1 它到底是个什么功能（先对齐，再动手）

人类 + 多个角色在同一个会话里聊天，角色之间会互相接话、插嘴、拆台。

三条已经定过的产品判断，实现时不许推翻：

1. **爽点是「围观」，不是「参与」**。用户多数时候只看不说。所以自动滚动、交错上屏、正在输入、暂停/终止，比「支持 @ 多个机器人」重要。
2. **群聊是客厅，私聊是卧室**。群里的人格是「公开版」：能开玩笑、会互怼、不黏人；私聊才是专属亲密。不要在群里复用私聊那套黏人语气。
3. **验收指标只有一个**：自己能不能连续围观 20 轮。做不到就说明内容不行，别靠加功能救。

### 11.2 失败模式（先记住，否则会做出一个没人看的群）

| 失败模式 | 表现 | 对策 |
|:---|:---|:---|
| 三个模型互相客气 | 「这个想法不错」→「是的我也觉得」→「哈哈确实」 | **立场卡**：每个成员入群必须填一句「我在群里坚持什么、我跟谁不对付」，注入 system |
| 等待把节奏拖死 | 串行调 3 个模型，10 秒才冒一段 | 并行预生成 + 按 600～1200ms 错峰上屏 + 「XX 正在输入…」 |
| 烧钱 | 50 轮 × 3 人 | 默认 12 轮，50 是手动上限；预算闸见 11.7 |
| 卡死在「正在输入…」 | 某轮超时/切后台被杀 | 每条请求独立超时 + 收尾必写一条 system 消息 |

### 11.3 数据模型（schema 3 → 4，必须写 Migration）

三处改动，**全部用 `ALTER TABLE ADD COLUMN` 带默认值**，不动老列（老数据 `type='single'`）：

```sql
-- conversations
ALTER TABLE conversations ADD COLUMN type TEXT NOT NULL DEFAULT 'single';      -- single | group
ALTER TABLE conversations ADD COLUMN topic TEXT NOT NULL DEFAULT '';           -- 群话题/开场
ALTER TABLE conversations ADD COLUMN maxRounds INTEGER NOT NULL DEFAULT 12;    -- 机器人连续发言上限
ALTER TABLE conversations ADD COLUMN avatarPath TEXT NOT NULL DEFAULT '';      -- 拼合头像缓存路径

-- messages
ALTER TABLE messages ADD COLUMN senderId INTEGER NOT NULL DEFAULT 0;           -- 0 = 人类，其余是 companions.id
ALTER TABLE messages ADD COLUMN senderName TEXT NOT NULL DEFAULT '';           -- 快照：成员被踢后老消息仍有名字
ALTER TABLE messages ADD COLUMN mentions TEXT NOT NULL DEFAULT '';             -- JSON 数组，本轮点到的 id
ALTER TABLE messages ADD COLUMN turnIndex INTEGER NOT NULL DEFAULT 0;          -- 属于人类发言后的第几轮

-- 新表
CREATE TABLE IF NOT EXISTS group_members (
  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  conversationId INTEGER NOT NULL,
  companionId INTEGER NOT NULL,
  role TEXT NOT NULL DEFAULT 'member',   -- host | member | lurker | readonly
  stance TEXT NOT NULL DEFAULT '',       -- 立场卡：一句话「我在群里坚持什么、跟谁不对付」
  sortOrder INTEGER NOT NULL DEFAULT 0,
  joinedAt INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS index_group_members_conversationId ON group_members (conversationId);
```

约束（写进 DAO 或 Repository，别指望数据库）：

- 群聊的 `conversations.companionId` 存 **0**；单聊逻辑里所有 `companionId != 0` 的分支不要误伤群聊。
- `senderName` 是**快照**，踢人/改名都不回填历史。
- `mentions` 存 id 不存名字（名字会改）；渲染 `@名字` 时用当前名字，找不到就走 `senderName` 兜底。

`ConversationSummary` 那类列表投影要加 `type` 与 `memberCount`，否则会话列表画不出「N 人」。

### 11.4 编排循环（整个功能的心脏）

新建 `core/group/GroupOrchestrator.kt`，**纯 Kotlin、不碰 Android UI**，输入是「会话 id + 本轮人类消息」，输出是一个 `Flow<GroupEvent>`。这样能在 JVM 单测里跑，也能在 debug 里跑命令行试跑（见 11.11）。

状态机（只有一个循环在跑，用 `Mutex` 保证同一会话不并发）：

```
IDLE
 └─ 人类发言 → COLLECTING      解析 mentions；空 = 全体候选
      └─ 排队列 ORDERED        被 @ 的在先（按 @ 顺序），其余按 role 权重 + 最近发言间隔
           └─ SPEAKING(i)      对队列第 i 人发请求（并行预取后面几位）
                ├─ 说了 → 落库 → turnIndex++ → 判断停止条件 → 回到队列下一位
                └─ 没说 → 下一位
                     └─ 全队沉默 → FORCE_ONE（强制指定一人）→ 落库 → 判断停止
                          └─ DONE / STOPPED（写一条 system 消息说明原因）
```

关键实现要求：

- **并行预取**：一次把队列前 3 人用 `async` 同时请求，结果进 `Channel`，UI 按顺序消费；只有前一位"说了"才播下一位（否则会三个人同时刷屏）。
- **流式**：群聊必须复用 `OpenAiCompatibleClient.streamChat()`，但**同一时刻只允许一个气泡在流式刷新**，其余排队。不要开 N 个并发流。
- **超时**：单次请求 25 秒硬超时，超时视作"沉默"，不重试整轮。
- **人类插话**：循环中收到新的用户消息 → 立刻 `STOPPED(reason=USER_INTERRUPT)`，把回合计数清零，重新 COLLECTING。
- **落库串行**：所有 `insert message` 走同一个 `Mutex`（Room 并发写在群聊里一定会踩到）。

`GroupEvent` 至少要有：`Thinking(companionId)` / `Delta(companionId, text)` / `Message(id)` / `RoundEnd(reason)` / `Stopped(reason)`。

### 11.5 结构化输出：AI 不许打 @

**不要**让模型写 `@名字` 再由客户端删——它会写 `＠`、`@小兔`、`@小兔糖糖_OvO（`，删不干净。

协议（`GroupReply.parse()` 要能容错）：

```json
{"speak": true, "text": "Workbuddy 你这方案太保守了", "next": "小兔糖糖_OvO"}
```

- `speak=false` → 这个角色这轮潜水，什么都不落库
- `text` 只放正文，**明确要求不得出现 @ 符号、不得写「我是XX：」前缀**
- `next` 只用于抢下一位说话权；为空就走队列顺序；对不上名字就当空（**绝不因为解析失败中断整轮**）

兼容退路（中转站不支持 `response_format`）：正文之后允许一行哨兵 `<<NEXT:名字>>`，落库前用正则剥掉。别的格式一律当纯文本处理。

解析器要能吃：带 ```json 围栏、前后有废话、字段错类型（`speak` 给字符串 `"true"`）、回答被截断（此时当 `speak=true`，正文取已生成部分）。

### 11.6 Prompt 组装（`GroupPromptAssembler`）

**不要**改 `PromptAssembler.buildMessages()` 的语义，它是单聊的唯一入口。群聊新建一个装配器，内部复用 `buildSystemPrompt(companion)`，再追加群档案：

```
你的身份：{名字}（在群里）
群名：{群名}
群成员：{名字} —— {一句话人设}（{群角色}）
群话题：{topic}
本群规矩：
- 你只代表你自己，不替别人说话；不要复述别人刚说过的话
- 回复里禁止出现 @ 符号、禁止写「XX说：」这种前缀
- 想接谁的话，用结构字段 next 指定，不要写进正文
- 你可以在这一轮选择不说话（speak=false），不要为了说话而说话
```

历史消息映射（**这是最容易写错的一步**）：

| 消息来源 | OpenAI role | content |
|:---|:---|:---|
| 当前发言者自己（历史） | `assistant` | 原文 |
| 其他人（含人类） | `user` | `【名字】原文` |
| system（群提示） | `system` | 原文 |

配平：**必须保持 user/assistant 交替**，连续多条 `user` 要合并或插空 assistant（部分中转站会 400）。

上下文预算：最近 **30 条**原文 + 一段群摘要（`conversations.summary`，每 10 轮增量更新一次，复用现有摘要逻辑）。50 轮全塞进去必然爆 token。

### 11.7 停止条件（三道闸，缺一不可）

1. **轮数闸**：`turnIndex >= conversations.maxRounds` → 停。口径定死为**机器人发言条数**（默认 12，配置上限 50）。人类发言后清零。
2. **预算闸**：本轮 `调用的模型次数 > 成员数 × 3` 或累计 token 超阈值 → 停。
3. **防互刷闸**：同一对机器人连续互相对话 ≥ 6 次，或相邻两条回复字符二元组 Jaccard ≥ 0.9 → 换人说，换不出来就停。

另外：整轮墙钟超过 **90 秒**也收线。

停的那一刻必须做两件事：

- 落一条 `role='system'`、`senderName='系统'` 的消息说明原因（「已达到本群 12 轮上限」/「大家都不太想说话」），别让用户以为卡住了；
- 把 `GroupOrchestrator` 状态复位成 IDLE。

**全员沉默的兜底**：挑人优先级 `host > 被 @ 的 > 最近最少发言的`，给它追加一条 system：「这一轮你必须回复，且正文里不得出现 @ 符号」。只强制一次，还沉默就停并说明。

### 11.8 成员管理与群角色

| role | 主动参与 | 被 @ 时 | 进上下文 |
|:---|:---|:---|:---|
| `host` 主持人 | 是，且优先被强制回复 | 是 | 是 |
| `member` 常驻 | 是 | 是 | 是 |
| `lurker` 潜水 | 否 | 是 | 是（只读历史） |
| `readonly` 只读 | 否 | 否 | 否（纯挂名） |

- 踢出 = 删 `group_members` 行 + 重建群头像；**历史消息不动**（靠 `senderName` 快照）。
- 至少保留 2 名成员（含人类），否则不允许踢。
- 「设置作用」就是改 `role` 字段，不需要单独的权限系统。
- **`stance`（立场卡）是防「互相客气」的唯一手段**，不是可选项：建群时每个成员填一句（例：「我负责挑刺，不轻易同意别人」）；用户不填就由 `CompanionEntity.personalityJson` 的标签自动生成一句，并允许进群后再改。它每轮都注入 system，和 `role` 一起决定这个人在群里有没有存在感。

### 11.9 群头像拼合

`ui/chat/GroupAvatar.kt`：Canvas 拼 1～4 张（第 0 张是用户头像），>4 取前 4。

- 2 张对角切、3 张上一下二、4 张四宫格；
- 输出 **256×256** PNG，存 `filesDir/group_avatars/{conversationId}.png`，路径写回 `conversations.avatarPath`；
- 成员变动 / 成员换头像时重算；
- **列表里不要在 `onBindViewHolder` 里现场拼**，一律读缓存文件（走 `AvatarLoader` 的同一套降采样 + LruCache）。

### 11.10 UI 清单

| 位置 | 改动 |
|:---|:---|
| 会话列表 | 群条目：群头像 + 群名 + 「N 人」+ 最后一条消息（带 `名字：` 前缀）；新建按钮里加「发起群聊」 |
| 新建群 | `dialog_group_create.xml`：多选成员（复用角色列表项）+ 群名输入，**默认名 = 成员名用「、」连接**（`Workbuddy、DeepSeek、小兔糖糖_OvO`），超 12 字省略中间 |
| 聊天页 | `ChatActivity` 加 `isGroup` 分支：气泡上方 12sp 灰色显示 `senderName`（自己那条不显示）；顶栏标题显示「群名（N）」；system 消息居中灰字小气泡 |
| @ 选择器 | 输入框输入 `@` 弹出成员面板（复用表情面板的居中做法），选中插入 `@名字 ` 并把 id 塞进 `mentions`；渲染时用 `Spannable` 把 `@名字` 染成主蓝 |
| 群设置 | `GroupSettingsActivity`：成员列表（改 role / 踢出 / 邀请）、轮数滑块（默认 12、上限 50）、群话题、解散群 |

布局命名沿用 `dialog_*` / `activity_*`；**弹窗内容视图的左右内边距写 24dp**（M3 不会自动加，见 §8 坑位）。

### 11.11 分期与验收

| 阶段 | 内容 | 验收 |
|:---|:---|:---|
| **M0** | 只写 `GroupOrchestrator` + `GroupPromptAssembler`，做一个 **debug-only** 的「群聊试跑」入口：选 3 个角色 + 一句开场，跑 20 轮，结果打 logcat / 存 txt | 20 轮读下来**不尴尬**。做不到就停在这里，别做 UI——这套机制多漂亮都救不了内容 |
| M1 | 建群、成员、拼合头像、群聊页多说话人气泡 + 名字、@ 选择器 | 能建群、能看见头像、能 @ 到人；AI 还不会互相接话 |
| M2 | 编排循环（顺序 + `next` 抢话）、强制回复、三道闸 | 人类说一句，群里能自然接 5～12 轮后自己停 |
| M3 | 成员管理、群角色、暂停/继续/终止、预算闸 | 踢人能生效、终止不卡死 |
| M4 | 群摘要滚动、防互刷检测、离线推进（复用 `ProactiveWorker`，见 11.12） | 隔天回来能看到群里继续聊过 |

### 11.12 一个增值点（不是必须，但很值）

群聊 + 现有 `ProactiveWorker`：让群里在你不在的时候**缓慢推进**（15 分钟一次，只允许 1～2 条，且带「不打扰」时段判断）。这样「打开 app 才存在」会变成「它们一直在那儿」，是这个功能真正区别于市面的地方。

做之前先想清楚：这会持续消耗 token，**默认关闭**，开关文案要写明「会在后台消耗额度」。

### 11.13 不要做的事（反面清单）

- ❌ 不要给机器人做 `@名字` 的文本解析（见 11.5）。
- ❌ 不要复用私聊的黏人/暧昧语气当群聊默认人格（见 11.1 客厅 vs 卧室）。
- ❌ 不要在群聊里自动抽长期记忆：3 个成员就 3 次调用，默认关；要做就走「群档案」单独存。
- ❌ 不要让群聊推进 `关系阶段`（私聊的亲密度不该被群聊灌水推高）。
- ❌ 不要把 `maxRounds` 默认值设成 50（默认 12，50 是手动上限）。
- ❌ 不要开多个并发流式气泡（同一时刻只许一个在刷新）。
- ❌ 不要在群聊里复用 `ChatViewModel` 的单轮 `send()` 逻辑硬改——它的状态假设是「一问一答」，群聊请另起 `GroupChatViewModel`，共用 Repository 即可。

---

## 12. 变更记录（压缩）

| 日期 | 内容 |
|:---|:---|
| 11-20 | 骨架：Room 9 表 + 迁移、OkHttp SSE 客户端、Keystore 密钥托管、PromptAssembler、记忆 / 画像 / 备份内核 |
| 11-29~12-02 | Metro(QQ) 风格重做：底栏四页、全屏聊天页、角色编辑、服务编辑、圆形头像、自定义用户头像、聊天背景、表情面板（6/行居中） |
| 12-03 | **设计（未实现）**：AI 群聊施工图写入 §11——多角色同群、结构化 `next` 抢话（正文不含 @）、三道停止闸、成员角色（主持人/常驻/潜水/只读）、拼合群头像、M0~M4 分期；核心判断是「爽点=围观」「群聊=客厅，私聊=卧室」 |
| 12-03 | **v1.0.4**：AI 可以输出 ` ```svg ` / ` ```html ` 直接在聊天里渲染成图（`RichContent` 拆围栏 → `HtmlPreview` WebView 渲染）；点开全屏可双指缩放、居中并自动放大到接近满屏；「保存图片」导出 1440px PNG（按内容包围盒裁掉空白）到相册、「保存源文件」存 `.svg` / `.html` 到 Downloads；允许模型用 CSS/JS 做动图；弹窗内容内边距统一 24dp、标题 17sp（原来文字贴着弹窗边缘、标题过大） |
| 12-03 | **v1.0.3**：图片消息显示真图（`ImageMessages` 降采样解码 + LruCache、单图按比例、多图两列、点开全屏预览）；纯图片消息不再画空气泡；图片长按要显式往上传，否则菜单弹不出来 |
| 12-03 | **v1.0.2**：全应用锁竖屏（4 个 Activity 加 `screenOrientation="portrait"`，转手机不再横过来） |
| 12-03 | **v1.0.1**：「记忆」页改成整页一张卡片——角色筛选、自动学习开关、三个分页、列表与空态提示全部收进卡片内；记忆条目改为卡片内的浅灰次级块（`QqInnerCard`），避免白底叠白底；无角色时不再显示孤立的筛选分割线 |
| 12-03 | **v1.0.0 首个正式版**：内置更新检查（GitHub releases/latest，一天一次、同版本只提示一次、可在设置页关闭）+ 设置页「更新」卡片 + `tools/release.py` 发版脚本；仓库初始化并推到 `rabbitc999/AiCompanion`；补 `.gitignore` / `README.md` / 本文件 |
| 12-03 | 主动消息重写（15 分钟步进、模型生成开场白并写入会话、30 秒调试仅 debug）；release 签名回落保证数据不丢；输出质量修复（温度夹 1.2 + 惩罚项 + 表达规范 + 长文本截断 + 流式重试不拼接）；长按菜单修复（`textIsSelectable` 吃事件）+ 新增「删除这条消息」 |
