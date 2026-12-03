# AGENTS.md
> 给接手这个仓库的 AI / 协作者。
>
> - **想「改对东西」→ 读本文件**；想「搞懂这个 App 有什么」→ 读 `README.md`。
> - 本文只写判断依据、硬规则和踩过的坑，不重复 README 里的功能罗列。
> - 当前版本 **1.2.1**（`versionCode 19`），已发布 v1.0.0 ~ v1.2.1（1.1.4 跳过）。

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
- 数据全在本机：Room 11 张表（schema version 6，有 1→2→3→4→5→6 迁移），API Key 走 AndroidKeyStore。
- 主代码约 9600 行 / 71 个 Kotlin 文件 / 29 个布局 —— 体量小，**改动前把相关文件读完是划算的**。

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

**卡片间距**：由 `QqCard` 样式的 `layout_marginBottom = @dimen/card_space`（12dp）统一负责，
**子元素里不要再写 `layout_marginTop`**——两者叠加会让间距翻倍。设置页曾经一半卡片写了 marginTop、
一半没写，结果 22dp 和 10dp 混在一起（用户指出「间距不统一」）。

**配色**（只做浅色，不跟随系统深色）：主色 `#12B7F5` / 深蓝 `#0096D6` / 浅蓝容器 `#E1F4FF` / 页面底 `#F5F6F8` / 卡片 `#FFFFFF` / 主文字 `#1A1A1A` / 次文字 `#8A8A8A` / 分割线 `#ECECEC` / 危险 `#E24B4A` / 水波纹 `#1F12B7F5`。

**结构**：底栏 4 项（消息 / 角色 / AI 服务 / 设置，仅主页面显示）；记忆、画像、数据中心是二级页（无底栏）；聊天、角色编辑、服务编辑是独立全屏 Activity（带 `windowSoftInputMode="adjustResize"`）。

**组件**：`QqHeadBar / QqCard / QqRow / QqSlider / QqHeadIconButton / QqToolIcon / QqLinkText`；共享 drawable `bg_bubble_ai / bg_bubble_user / bg_icon_ripple / bg_gradient_*`。

**导航**：底栏 item id 必须与 `nav_graph.xml` 的 fragment id 完全一致，否则 `setupWithNavController` 只高亮不跳转。
跨 Activity 回主页用 `MainActivity.intentTo(context, destinationId)`——**必须用 `REORDER_TO_FRONT`，不能用 `CLEAR_TOP`**（`CLEAR_TOP` 会把上层的聊天页销毁，用户就退不回去了）。
`MainActivity.isOpenedFromOutside` 记录本次是不是从聊天页跳进来的，二级页的返回按钮据此决定「整层退出回聊天」还是「主页内后退」。注意它在 `consumeNavTarget()`（内部 `removeExtra`）**之前**读。

---

## 4. 口径（最容易改错的地方）

### 4.1 上下文组装只有一处

`PromptAssembler.buildMessages()` 是**唯一**的 prompt 入口（聊天、重新生成、主动消息都走它）。顺序固定：system（人格 → 长文本 → 表达规范 → 边界 → 记忆 → 画像）→ 历史消息 → 当前输入。

- 改语气/风格：改 `buildSystemPrompt()`，不要在各个调用点拼字符串。
- 长文本 `LONG_DOC_CONTEXT_LIMIT = 6000`：存储上限 2 万字（`CompanionsViewModel.LONG_DOC_LIMIT`），只注入前 6000 字。整篇塞进去既贵又容易带偏文风。
- 记忆只在 `enabled && confirmed` 时才注入；画像全部注入但措辞标注「概率性，仅供参考」。

### 4.1.1 system prompt 的段序 = 缓存前缀（省钱的关键）

DeepSeek 按「输入前缀匹配」算缓存，命中价只要未命中的 **1/50**。
所以 `buildSystemPrompt()` 的段序**不是随便排的**：

```
稳定区（同一角色每次请求都一致）
  身份 → 关系称谓/扮演资料 → 风格 → 规范 → 画图 → 边界
可变区（必须排在最后）
  好感度 + 档位语气 → 记忆 → 画像
```

**踩过的坑**：好感度原本排在第 2 段，AI 每改一次分，后面所有段落全部失效，
按未命中价重新计费。真实账单里 3,550 万未命中 tokens 花了全天 **64%** 的钱。

改成「会变的放最后」之后实测：未命中 3,798 → 2,211/次（↓42%），
单次费用 ¥0.0059 → ¥0.0042（↓29%），prompt 前缀重合度 97.4%。

`PromptPrefixStabilityTest` 10 个用例钉死了段序（含「好感度必须出现在全文 60% 之后」）。
**加新内容到 system prompt 时，先想清楚它会不会变——会变就放最后。**

### 4.1.2 单聊的段序（v1.2.1 对齐群聊）

```
稳定区  身份 → 关系档案 → 性格标签 → 滑块 → 补充设定 → 表达规范 → 画图 → 边界
可变区  长文本人设 → 好感度 + 关系标记说明 → 记忆(≤30) → 画像
```

三处从稳定区挪进可变区：**长文本**、**关系标记说明**、以及历史消息**加 40 条上限**。

- `RECENT_MESSAGE_LIMIT = 40`：以前 `recentMessages.forEach` 全量塞，聊 200 轮后每句都在为很早的对话付费
- `MEMORY_CONTEXT_LIMIT = 30`：记忆按 `createdAt` 倒序取前 30 条，防记忆涨到几百条
- 关系标记说明压缩后挪进可变区（锁定开关切换不再让稳定区失效）

**踩过的坑**：`PromptPrefixStabilityTest` 原来断言「好感度变化时前缀重合 ≥85%」，
长文本挪走后稳定区变短，**同样正确的结构从 97% 掉到 82%**——比例阈值会误报。
现在改成断言**分叉点必须正好落在「- 好感度：」之后**，不受稳定区长度影响。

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
- **本机 `GRADLE_USER_HOME` 被设成了 `C:\gradle-8.10.2\bin`（机器级环境变量，误把安装目录的 bin 当成 gradle home）**。
  它指向的目录里其实已经有 caches/wrapper，但 `wrapper/dists/gradle-8.10.2-bin/` 下按**镜像 URL 哈希**分目录，
  腾讯镜像算出来的那个目录只有一个 988 字节的 `.part`（下载失败留下的错误页），于是报
  `NoSuchFileException: …\e0thjr3we83usdufs66z371ne\gradle-8.10.2-bin.zip`。
  修法（不需要管理员）：把任意一个**已解压好**的 `gradle-8.10.2` 目录拷进那个哈希目录，并补一个 `gradle-8.10.2-bin.zip.ok`，
  wrapper 就会跳过下载直接用它；删掉 `.part` / `.lck`。
  根治要管理员权限：`[Environment]::SetEnvironmentVariable("GRADLE_USER_HOME", $null, "Machine")`（本会话没有管理员，只做了前一种）。
- Android Studio 不读 shell 里的 `JAVA_HOME`，它用自己的 Gradle JDK 设置；wrapper 的发行版解析走的是同一个 `GRADLE_USER_HOME`，
  所以上面的修法对 Studio 同样生效。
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
| 主 | `CompanionsFragment` 角色 | 角色卡片、新建/编辑/删除；空态可一键添加 6 个示例角色（`SampleCompanions`） |
| 主 | `ProvidersFragment` AI 服务 | 服务卡片、设为默认、新建/编辑/删除 |
| 主 | `SettingsFragment` 设置 | 我的头像、主动消息（开关/阈值/免打扰/测试）、聊天背景、数据中心、版本号 |
| 二级 | `MemoryFragment` 记忆 | 分类筛选、确认启用、增删改 |
| 二级 | `SoulFragment` 画像 | 7 维洞察、证据、版本历史、手动分析 |
| 二级 | `DataCenterFragment` 数据中心 | 加密导出（范围可选）、导入预览、三策略 |
| 全屏 | `ChatActivity` 聊天 | 流式、停止、重新生成、消息菜单、背景、表情、会话管理、AI 画的 SVG/HTML 图（点开全屏、存 PNG、存源文件） |
| 全屏 | `CompanionEditActivity` 角色编辑 | 形象、标签、滑块、长文本导入、矛盾提示、人格预览、绑定服务 |
| 全屏 | `ProviderEditActivity` 服务编辑 | baseUrl/模型/温度/流式/视觉/思考模式/Key |
| 全屏 | `ShareActivity` 分享 AI 角色 | 起名 + 分享 ID、UDP 自动发现、手动填 IP、勾选角色/群、安全提示与发送确认 |

---

## 10. 待办与已知遗留

- **图片消息没有做多模态**：`MessageEntity.attachmentIds` 只存路径、气泡只显示「🖼️ N 张图片」，`AiProviderEntity.supportsVision` 字段空着。要做就得在 `PromptAssembler` 里改消息结构（`ChatMessage` 目前是纯文本）。
- **停止生成是客户端断开**，服务商侧可能仍计费。
- **主动消息只覆盖单个角色**（见 §4.5），多角色需要改通知 id 与循环。
- **没有云同步 / 多设备**，换机靠 `.aibackup`。
- **AI 群聊已经实现（M0～M4 的代码都在，真实 DeepSeek 验收通过机制层）**：施工图与实现说明见 §11，`core/group/` 是纯 Kotlin 内核，UI 在 `ui/group/` 与 `ChatActivity` 的群聊分支。机制层已达标（一轮 9 条、三人轮流、会互怼点名）；**内容层还差一点**：话题容易原地打转，下一步调立场卡具体度与话题推进，不是排版问题。
- **群聊已支持发图片**：选图 → `GroupChatViewModel.addImage` 拷进 `filesDir/attachments` → 落 `attachments` 表 → `GroupChatEngine.appendHumanMessage(attachmentIds)` 挂到消息上 → `GroupChatAdapter` 显示真图。成员能不能「看见」取决于该成员绑定的服务是否勾了「支持视觉」（`AiEndpointConfig.supportsVision`），不支持时 `degradeImagesForVision` 降级成一句文字占位，不会让整轮 400。
- **群聊的「终止」在同一回合里只停当前那个气泡**：`GroupChatViewModel.stop()` 取消的是 UI 协程，`engine.onRoundEnd`（如果有排队中的预取）可能仍会落一条；完全停住要等下一轮 `startRound`（会自动打断上一个循环）。没有紧急需求先不动。
- **群聊没有「自动继续接话」**：一轮结束就停，用户要自己再发一句；离线推进（`GroupProactiveWorker`）负责「你不在时慢慢聊」。
- **`Attachments` 表 `encryptedRef` 字段预留未用**。
- **`protocol` 支持 `ANTHROPIC` 的注释是假的**：实际只走 OpenAI 格式。
- 单元测试 20 个文件 219 个用例（含关系 `RelationProfile` 18 / `RelationRules` 16 / `AffinityCurve` 11 / `RelationEndToEnd` 8、SSE `SseChunkParsing` 12、性别与头像 `GenderAndAvatar` 15、关系提示词 `RelationPrompt` 7、改类型不动好感度 `RelationKindChange` 4、曲线插值 `CurveInterpolator` 9、画图提示词 `ImageCapabilityPrompt` 5、分享性别兼容 `ShareGenderCompat` 7、缓存前缀 `PromptPrefixStability` 10、群聊预算 `GroupBudget` 14）（`OpenAiCompatibleClient` 14、`DeepSeekLive` 5、`PromptAssembler` 6、`PersonalityConflicts` 5、群聊 `GroupReply` 15 / `GroupPromptAssembler` 8 / `GroupOrchestrator` 18、分享 `ShareProtocol` 15、UI `MessageAlignment` 2）；UI 与 Room 都没有测试（迁移在模拟器上用种子库验证过，见 §11.14）。`DeepSeekLiveTest` 要 `DEEPSEEK_API_KEY`，没有就 skip 但会被 Gradle 记成失败，验证时用 `--tests` 排除它。

---

## 11. AI 群聊（已实现，施工图 + 实现说明）

> 状态：**M0～M4 已落地，并用真实 DeepSeek 跑过多轮内容验收**（2026-12-03 两轮返工）。
> 改群聊之前先读「11.13 不要做的事」和「11.14 实现台账」。
>
> 真实模型验收结论（3 人验收群，同一话题连跑多轮）：
> - ✅ **一轮稳定走满 9 条**（预算 = 成员数 × 3，现在一条发言只花一次调用），不再「3 条就停」；
> - ✅ **三个人严格轮流**（实测 9 条 = 阿砚 3 / 小满 3 / 老周 3），**没有人连说两句**；
> - ✅ 会互相点名、互相拆台（「老周，加个条件呗」「从床到窗户也算出门见世面？」），立场卡明显生效；
> - ⚠️ 还不够「好笑」：三轮下来话题会原地打转（都在抠「算不算出门」），距离「连续围观 20 轮不尴尬」还有差距，
>   下一步该调立场卡的**具体程度**和话题推进（让它自己开新话头），而不是再加机制。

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
每回合（人类发一句之后）：
  选下一位 = ORDERED(在场的人)[0]
      next 抢话的 → 连说太多的人往后 → 被 @ 的（按 @ 顺序）→ 本回合说得少的 → 历史上说得少的
  流式播这一位（同时最多一个气泡）
      ├─ 说了  → 落库 → 本回合开口次数 +1 → 若预算用尽则收线，否则继续
      └─ 沉默 / 被限流 / 在复读 → 换下一位（**不判整轮结束**）
  在场的每位都试过还都没开口 → 强制点名一次（host / 被 @ 的优先）
      强制了还说 → 结束（ALL_SILENT）；说不出内容 → 用兜底文案
```

**一次发言 = 一次模型调用**。早期版本有「并行预取 + 开播」两次调用，3 人 × 3 次预算只够说 3 条，
这是「一轮只走 3 条」的真正原因；预取已整个删掉（少一半调用、少一层状态机，节奏也没变差）。

关键实现要求：

- **轮流发言**：排序用「**本回合**开口次数」，不要用历史消息位置——按历史排会让同一人一直排最前，实测变成 A、B 轮流，第三个人整轮说不上话。
- **群友点名也要能出场**：别人正文里叫了它的名字（`GroupOrchestrator.CALLOUT_LOOKBACK` 内最近几条），
  即使它是 `lurker` 也放进候选，否则会出现「小满喊老周说话，老周永远不接」。
- **流式**：群聊必须复用 `OpenAiCompatibleClient.streamChat()`，**同一时刻只允许一个气泡在流式刷新**。不要开 N 个并发流。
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

### 11.6.2 群聊 prompt 的段序（v1.2.0 重构）

群聊 prompt **不能直接拼 `buildSystemPrompt()` 再追加群档案**——那样好感度会夹在中间、
群聊信息反而排最后，好感度一变整段群聊信息全部作废。

现在的结构（`GroupPromptAssembler.buildSystemPrompt`）：

```
稳定区  ① buildGroupStablePrompt()：身份 + 关系称谓 + 性格标签 + 规范 + 画图 + 边界
        ② 群聊信息：群名 / 世界观 / 成员名单（带标签）/ 立场 / 话题 / 规矩 / 输出格式
③ 消息记录（独立的 message 序列，不在 system 里）
可变区  ⑤ buildGroupVolatilePrompt()：**自己的扮演资料** → 好感度 → 记忆 → 画像
        ④ 本轮任务：冲突提示 / 强制发言（最靠近消息）
```

三个刻意设计：

- **成员列表只给标签不给资料**（`memberTagsOf()`，最多 3 个）。别人的扮演资料每轮都带会挤爆上下文，
  且多半与当前这轮无关；只有当前发言者自己带完整人设。
- **自己的扮演资料放可变区开头**，不放稳定区——它可达上千字，夹在性格标签和表达规范之间会读起来断层。
- **群聊关系档案只留「分寸」**（`RelationCodec.groupStablePartOfPrompt`），
  去掉「温度段」和「关系标记」教学（群聊不推进关系，§11.13）。

**踩过的坑**：拆函数时把**单聊**的 `longDoc` 注入连带删了，`PersonalityConflictsTest` 抓到的。
单聊现在认两个来源：`relation.roleplay`（主）和 `personalityJson.longDoc`（老数据）。

### 11.6.1 群聊的花钱提示（`GroupBudget`）

**群聊发一句话 ≠ 一次调用**：一次发言开一整轮，最多调用 `成员数 × callsPerMember` 次（4 人 = 5 次，
是单聊的 5 倍）。用户按私聊的直觉发一句，实际花 5 句话的钱。

`core/group/GroupBudget.kt` 负责估算，`ChatActivity.sendGroupWithBudgetNotice()` 在**发送前**提示：

- 首次发送提示一次，可勾「不再提示」（SharedPreferences `local_ui.group_budget_asked`）；
- 累计用量 `Usage` 接近上限（默认 300 次）时每次都问，不给「不再提示」。

**踩过的坑**：`speakerCount()` 一开始写成「members ∩ allCompanions」，两张表是独立异步流，
刚进群时交集为 0，弹窗显示「1 位成员」这种一眼假的信息。现在直接数 `group_members` 行数。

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

### 11.14 实现台账（改群聊前先读）

**文件地图**

| 层 | 文件 | 职责 |
|:---|:---|:---|
| 数据 | `core/data/db/Entities.kt` 的 `ConversationEntity` / `MessageEntity` / `GroupMemberEntity` / `GroupRole` | schema 4；`GroupRole.canSpeakSpontaneously / respondsToMention / joinsContext / forcePriority` 是群角色的唯一口径 |
| 迁移 | `AppDatabase.MIGRATION_3_4` | 带默认值的 ADD COLUMN + `group_members`；老数据落 `type='single'` |
| 协议 | `core/group/GroupReply.kt` | 结构化回复解析、流式预览 `streamPreview()`、托词清洗 |
| 装配 | `core/group/GroupPromptAssembler.kt` + `GroupRequest.kt` | 群档案 system、历史映射与配平、触发句 |
| 内核 | `core/group/GroupOrchestrator.kt` + `GroupModels.kt` + `PromptOverlap.kt` | 状态机、三道闸、预取缓存、`GroupEvent`、复读检测 |
| 引擎 | `core/group/GroupChatEngine.kt` + `GroupEngines.kt` + `GroupSummarizer.kt` | Room 落库、端点解析、群摘要滚动、后台窄预算 |
| UI | `ui/group/GroupEditActivity.kt`（建群兼群设置）、`ui/chat/GroupChatViewModel.kt`、`GroupChatAdapter.kt`、`GroupAvatar.kt`；`ChatActivity` 的 `isGroup` 分支 | 列表 / 气泡 / @ 选择器 / 拼合头像 |
| 后台 | `platform/GroupProactiveWorker.kt` | 离线推进（默认关） |

**实现时踩到的坑（都修了，别退回去）**

1. **触发句不能当 user 发**：把「（现在轮到你说话了…）」作为 user 发出去，模型会把它当成「有人在群里说这个」原样复述，聊天记录里会冒出 `（现在轮到你说话了，说完这一句，第 2 …`。现在的做法：触发句是**最后一条 system**，最后再收一句极短的 user `（回我）`；历史里的 system 一律丢掉。
2. **`streamPreview()` 与 `parse(partial=true)` 必须是同一条路径**：流式时只显示 `"text"` 字段里已经生成的部分；否则观众会先看到 `{"speak": true, "text": "…`，播完才「消失」。正文里的托词也要**边流边去**。
3. **模型的托词要在 `GroupReply.cleanBody()` 里兜底删掉**：`（轮到你说话…）`、`（按上面的格式…）`、`（回我）` 这些片段不管怎么来的，落库前都要剥掉（正则 `PROMPT_LEAK` / `PROMPT_RESIDUE`）。
4. **配平顺序要对**：先 `buildHistory`（内部 `balance`，把「我…」「主持…」并成一条 user），再追加触发句 system 和最后一句 user；对**整个**列表再 balance 一次会把最后那句 user 并进上一条，最后一条就变成 system 了。
5. **预算闸按「一次发言一次调用」算**：`budgetLimit = 成员数 × 3`（至少 2），用完就收线并写 system 说明。**别再引入预取**把调用翻倍——那正是「一轮只走 3 条」的原因。
6. **沉默不能判整轮结束**：早期写法是「队列里没人开口 → 直接 ALL_SILENT」，一个沉默就收线，一轮只剩 1～3 句。现在是「换下一位」，只有**在场每位都试过**才判定全员沉默。
7. **防互刷要看「长句共现」而不只是 Jaccard**：复读机常见形态是「大部分不一样，但同一句长句子翻来覆去」，所以 `isRepeating()` = Jaccard ≥ 0.9 **或** 两段 ≥10 字的公共片段合计占较短一条六成以上（`PromptOverlap.kt`）。
8. **`GroupChatViewModel` 里不要用 `companions` 当成员属性名**：它会遮蔽 Activity 的 `companions` 字段（列「0 人」那个 bug 就是这么来的）。现在叫 `allCompanions`，`GroupChatAdapter` 的 DiffUtil 不管头像，换头像后要 `notifyDataSetChanged()`。
9. **`Messages` 要连 `-wal` 一起拷**：adb 拉库时只拷主文件会读到旧数据，`pull` 主文件 + `-wal` 放同目录再用 sqlite3 打开。
10. **迁移必须真的跑一次**：`ui/group/DebugGroupFixture.installSeed()` 会把 `src/testFixtures/assets/seed.db`（v3，`seed_v3.sql` 生成）换成当前库，杀进程重开即触发 3→4；已验证老消息、`type` 默认值、`group_members` 表都在。只有 debug 包打这个 assets（`sourceSets["debug"].assets.srcDirs("src/testFixtures/assets")`），release APK 里没有。

11. **消息左右对齐不要用 `Gravity.END`**：`END = 0x800005`，`LinearLayout` 按位与 `HORIZONTAL_GRAVITY_MASK` 得到 `0x05`（`FILL_HORIZONTAL`），用户消息会一直贴左边（用户实测截图就是这个症状）。统一用 `ui/chat/MessageAlignment`（普通 `LEFT`/`RIGHT`），单测 `MessageAlignmentTest` 钉死了这个坑。
12. **改布局时不要把 View 挪进别的父布局**：`bubbleContainer` 从 `bubbleRow` 挪到根布局后，它的 `layoutParams.viewGroup` 还是旧父类，`addView` 时会被强行转成 `FrameLayout.LayoutParams`，`gravity` 静默失效（表现同样是「用户消息靠左」）。排查手段：`uiautomator dump` 看每个节点的 `bounds`，再和截图对像素。
13. **群聊入口的 `@` 面板不能靠按键事件**：有的输入法/无软键盘环境（如本机模拟器）不弹 IME，`doAfterTextChanged` 处理会被延迟。现在是「文本变化 + 光标前是单独一个 `@` + 标记位只弹一次」。
14. **群成员复用旧角色时要顺手改 `boundProviderId`**：`DebugContentAcceptance` 早期只在「新建」时写绑定，复用旧角色会给它保留旧的假服务绑定，看起来像「切了模型没生效」。
15. **强制兜底那一句也必须进 `history`**：只 `appendChat` 不调 `onSpoke` 的话，下一轮「本回合开口次数」还是 0，同一个人会被反复兜底（单测抓到过 `[A, A]`）。
16. **验收群的三个角色都要 `member`**：验收设施一度把第三人设成 `lurker`，于是它整轮不开口，看起来像「机制不会点名第三个人」——其实是角色配置问题。真实产品里 `lurker` 只适合挂名成员。

17. **群聊分支要自己订阅附件表**：`attachmentPaths` 原来只在单聊的 `observe()` 里喂，群聊走的是 `observeGroup()`，于是图片消息的 `attachmentIds` 拿到了、路径表却是空的，气泡永远画不出图。现在 `observeGroup()` 里单独 collect 一次 `db.attachmentDao().observeAll()`（排查时用 `GroupImage` 日志确认过 `resolved=1`）。
18. **群聊的自动滚底要收敛**：`renderGroupMessages()` 原来每次提交列表都 `scrollToPosition(size - 1)`，于是换背景 / 附件表刷新 / 成员状态变化都会把用户手动滚动的位置打回最底，往上翻图根本翻不动。现在只在「消息变多 / 正在流式 / 尾巴换了」时才滚。
19. **群聊背景要独立一份 key**：`chat_bg` 是单聊的，群聊用 `group_chat_bg`（`ChatActivity.backgroundKey`），否则改群背景会把单聊一起改了。
20. **群聊消息里「头像必须在气泡前面」**：`messageRow` 的固定顺序是 `avatarAi → avatarUser → bubbleContainer`，左右靠 `gravity` 切。
    把头像放到气泡后面，成员发言（gravity=start）时头像就会跑到气泡**右边**，而名字还在左边——真机上就是
    「机器人头像跑到对面去了」。另外 **`bubbleContainer` 不要设 `weight`**：它会占满整行，把头像顶到屏幕最边缘。
21. **窄屏（真机 394dp）和模拟器（411dp）表现不同，改聊天布局必须上真机看**：
    `layout_marginStart/End` 各写 44dp + 36dp 头像，在 394dp 轴上就超宽，`LinearLayout` 分不到空间会把头像
    **压扁成一条竖线**（真机第一版就是这个）。现在的做法：头像宽高主在代码里钉成 36dp 正方形，只在朝向头像那一侧留 8dp。
22. **`ConversationEntity.setting` 是群聊的「角色扮演 / 世界观」**：和 `topic` 分工不同——topic 是「这一轮聊什么」（一句话，标题栏显示），setting 是「这是什么世界」（整段注入 system，优先级高于性格标签）。空着就是不启用，老群聊升级上来行为不变。

23. **群成员数与角色表是两个独立异步流，必须互相触发重算**：`groupVm.members` 先到、`allCompanions` 还没到时，
    在 members 回调里 `mapNotNull` 会把成员全部过滤掉 → 顶栏显示「0 人」、群头像也拼不出来（用户实测截图就是这个）。
    现在两边谁变了都调 `rebindGroupMembers()`。
24. **「N 人」的口径是 N 个 AI + 我**：群聊页 `count + 1`，会话列表 `row.memberCount + 1`，两处必须一致，否则列表「（3）」和进去后「4 人」对不上。
25. **设置页的开关只能用 `MaterialSwitch`**：`SwitchMaterial` 是旧控件，画出来是「大黑圆点 + 无主色轨道」，和别的开关不是一个东西（用户截图指过）。现在全站 5 个开关都是 `materialswitch.MaterialSwitch`。
26. **开关的「配置区」必须显式订阅状态**：`groupProactiveBox` 在 layout 里写的是 `gone`，而 Fragment 忘了 collect `vm.groupProactiveEnabled`，
    于是「开关能打开，但下面的滑块永远不出现」。对照 `proactiveBox` 有一行 `binding.proactiveBox.isVisible = it`，群聊那块漏了。加开关时记得两边都写。
27. **「角色扮演」有两个入口，别只改一个**：建群页（`activity_group_edit.xml` 的 `settingInput`）和群聊 ⋮ 菜单（`ChatActivity.showGroupSettingEditor`）。
    两条都写 `conversations.setting`；建群时通过 `ConversationEntity(setting = …)` 直接落库，改已有群走 `conversationDao.setSetting()`。
    加字段时两边一起改，否则会出现「建群时填了、进群就没了」或反之。

**内容验收用的调试设施（只在 debug 包）**

- `DebugCommandReceiver`（exported，第一行判断 `BuildConfig.DEBUG`）+ `DebugContentAcceptance`：
  ```
  adb shell am broadcast --user 0 -f 0x01000000 -a com.rabbitc.aicompanion.action.DEBUG_INSTALL --es api_key sk-xxx --es topic "…"
  ```
  装 3 个立场互相冲突的角色 + 验收群，服务写 DeepSeek 官方端点（Key 经 AndroidKeyStore 加密落库，
  不接受日志回显）。`-f 0x01000000` 是必须的：应用在前台时广播才不会被「Background execution not allowed」拦掉。
- release 包：两个调试入口都不在；`run-as` 读不到库（`package not debuggable`），所以只能在 UI 层确认。

**调试工具箱（全部只在 debug 包）**

- 设置页「群聊（调试）」：**群聊试跑**（选角色跑 20 轮、导出 txt）、**装入离线联调数据**（`mock://group` 假服务 + 3 个测试角色 + 测试群，不联网不烧钱）、**换入 v3 种子库**、**立刻试一次群聊后台推进**。
- 假模型是 `core/group/GroupMockGenerator.kt`：服务 baseUrl 以 `mock://` 开头才会启用；release 包里永远走真实客户端（已在 release 包上确认：同样配置下没有任何发言，只写入用户那条）。

---

## 12. 关系系统（`core/relation/`）与 SSE 容错

### 12.1 关系 = 类型 + 好感度（两件事分开建模）

用户要的是「能说我们是闺蜜」+「能感觉到今天她有点生气」，这是两件事：

| | 是什么 | 会不会变 | 存在哪 |
|:--|:--|:--|:--|
| **类型** `RelationKind` | 称谓：情侣/闺蜜/死党/基友/朋友/家人/师长/对手/仇人/陌生人 | 用户手动改，AI 也可改 | `personalityJson.relationKind` |
| **好感度** | -100~100 的数值，映射到 7 个档位 | 每轮聊天 AI 可增减，用户可手调 | `personalityJson.affinity` |

**关系不看性别**：基友不一定是男生，闺蜜不一定是女生。类型和角色性别是两条独立的轴，
选类型时不许加任何性别过滤（`RelationProfileTest` 里有断言钉死）。

**为什么不加表列**：`personalityJson` 本来就是「设定」的集合，关系档案也是设定的一部分。
放一起能让分享 / 备份 / 编辑器复用同一条路径，也省一次 schema 迁移。
读写一律走 `RelationCodec.write()`（读->改->写回），**不重写整个 JSON**，否则会把别人的字段弄丢。

### 12.2 AI 改关系的边界（最容易改错）

用户原话：「机器人可以修改自己的关系阶段和关系定义，用户可以设置不能修改」。

落点是一个**用户可控的锁定开关**（`appSettings.relation_locked`），而不是砍掉模型的能力：

| 情况 | 行为 |
|:--|:--|
| 未锁定 | AI 可以改类型、可以调好感度 |
| **已锁定** | **类型和数值都不动**——用户说「不能修改」就是连数值也别改 |
| 改类型 | 必须有 `reason`，且好感度要够得上 `RelationRules.minAffinityFor()` |
| 好感度 | 一次最多 ±5（`Affinity.MAX_STEP`），从 -100 走到 +100 至少要 40 轮 |

**防出戏是关键**：AI 不许一句话从陌生人变情侣。`canJumpTo()` 里，
情侣要 ≥60、闺蜜 ≥40、仇人要好感度已经很低才允许。这条被
`RelationEndToEndTest.ai cannot promote itself to lover too early` 钉死。

### 12.2.1 性别（不参与关系）

`Gender`（男/女/其他）存在 `personalityJson.companionGender` / `userGender`，**不占表列**。

它只做三件事：角色自称、称呼用户时的「他/她/TA」、默认头像推荐哪一组。
**绝不限制关系类型**——`GenderAndAvatarTest.every gender can pick every relation kind` 钉死了这条。

用户自己的性别存在 SharedPreferences `local_ui.user_gender`（描述的是「我」，不属于某个角色）。

### 12.2.2 头像预设

`AvatarPresets` 共 10 张，全是程序化生成的矢量图（`tools/gen_avatars.py`）：
偏男性 `avatar_m*` / 偏女性 `avatar_f*` / 中性 `avatar_n*`，每张不到 1KB。

**原有 4 张插画（`avatar_1..4`）已按用户要求删除**——它们风格和其它图对不上，而且都偏女性向。

- `avatarUri` 存 **key**（`"m2"`）；
- **老数据存的是 `"0".."3"`（插画下标），插画删掉后 `resolve()` 会回落到按 id 取模，
  绝不能返回 0**——否则老角色的头像会变成空白。这条被 `GenderAndAvatarTest` 钉死；
- `forGender()` 只是**推荐**顺序，不是可选范围——滑动能选到全部。

**芯片样式必须统一**：性别 / 关系类型 / 互动风格三组芯片都要走 `newChip()`（`chip_qq` 那套），
不要手工 `Chip(context)` + `setChipBackgroundColorResource` ——那样画出来和其它芯片不一样。

**改关系类型不许动好感度**（v1.1.6 修）：老角色载入时 `profile` 是 `legacyStageFrom(stage)` **推导**出来的，
好感度是映射默认值。用户点一下类型如果把整份推导档案写回去，好感度就被重置成预设值了。
`RelationActivity.changeKind()` 必须**重读库里的真实档案**、只 `copy(kind = ...)`。
`RelationKindChangeTest` 4 个用例钉死了这条。

**踩过的坑**：给角色编辑页加「扮演资料」输入框时，在 `onCreate` 里写了
`binding.docInput.setText(longDoc)`——但那时角色还没加载，`longDoc` 必然是空串，
于是「已导入 201 字」而框里空空。**内容回填必须放在加载完角色之后**。

### 12.3 AI 怎么表态：`<<REL:...>>` 哨兵

模型在回复最后单独一行写：

```
<<REL:kind=BESTIE,delta=2,reason=聊到心里话了>>
```

- 用哨兵而不是 `response_format`：中转站不一定支持 JSON 模式；
- **无论解析成功与否，哨兵都必须从正文里剥掉**（`parseAndStrip`）——它会显示在气泡里；
- 提示词里要让模型知道可以写这行（`RelationCodec.directiveInstruction`），
  不写这段模型永远不会输出，功能等于没做；
- 锁定状态下**不注入这段说明**，模型根本不知道有这个能力。

### 12.4 好感度曲线

`relation_history` 表只记**变化**（value + delta + note），不记每轮快照。

- 起点靠 `value - delta` 反推（`AffinityCurve.from`）——不补起点，曲线会看起来像「天生 33」；
- 抽稀用「保端点 + 保每段极值」，直接按时间等分会把「一次吵架的急跌」采样抹平；
- 纵轴**固定** -100..100，不做自适应：自适应会让「涨 3 分」和「涨 80 分」看起来一样陡。

### 12.5 SSE 容错（v1.1.6 修）

**现场问题**：手机上一聊就「SSE 解析失败」，正文其实已经收了一半。

**根因**：`streamChat` 里对**任意一个** data 行解析失败就 `throw`，整条流中断。

**现在**：坏分片跳过、记日志、流继续；只有「一片都没成功」才报错。`parseChunk` 能吃：
纯文本报错、`{}` 心跳、被截断的 JSON、`error` 字段、以及 `delta` 结构不标准但 `content` 可信的分片
（这条分支在真机的真实对话里被触发过，日志是「分片结构不标准，已按 content 字段兜底解析」）。

`SseChunkParsingTest` 12 个用例钉死了这些形态。**改 `streamChat` 前先读它。**

---

## 13. 局域网分享（`core/share/`）

把角色 / 群聊设定直发给同一 Wi-Fi 下的另一台设备。灵感来自 MetroAndroid 的多端同步，
但**只做单向推送**（不做双向互换），因为分享的语义是「把这份给你」，不是「互相合并」。

### 13.1 协议（`ShareProtocol.kt`）

```
帧 = [4 字节小端长度][payload]，payload[0] 是类型（与 MetroAndroid 的 SyncProtocol 同一套习惯）

0x01 DISCOVERY   UDP   AIC_DISCOVER|<tcp端口>|<设备名>|<分享ID>
0x02 HELLO       发送→接收  [2字节名][2字节ID]
0x03 PUSH        发送→接收  [4字节长][JSON]
0x04 RESULT      接收→发送  [1字节成功][2字节消息]
```

TCP `28300` / UDP `28301`。**每台设备都同时广播自己和接收别人**，所以两端角色对称，
两台手机各自打开分享页就能互相看见，不需要谁先当「服务端」。

### 13.2 安全边界（写死在协议与数据模型里，不是靠调用方自觉）

| 承诺 | 落在哪 |
|:---|:---|
| 不传 API Key | `SharedCompanion` **没有** `boundProviderId` 字段；落库时硬写 `boundProviderId = 0` |
| 不传服务表 | `ai_providers` 整张表不参与序列化 |
| 不传消息 | `SharePacker.pack()` 只读 `companions` / `conversations` / `group_members`，**从不碰 messages** |
| 防畸形包 | `MAX_FRAME = 16MB`；版本号高于本机就拒绝 |
| 防自己发自己 | `shareId` 相同直接拒收 |

这些都有单测钉死（`ShareProtocolTest` 里「shared companion never carries provider binding」
「share package has no message field at all」等），改 `SharePackage` 时会先挂。

### 13.3 踩过的坑

1. **`android.util.Base64` 在 JVM 单测里是空实现**（not mocked），头像编解码测试必挂。换 `java.util.Base64`（API 26 起可用，minSdk 正好 26）。
2. **`apply()` 是 suspend，`handle()` 是普通线程**：要用 `runBlocking` 桥。但别在 `run`/`apply` 的作用域里直接 `runBlocking`，容易把异常吞掉。
3. **群成员兜底创建时漏接 `upsert` 的返回值**：`run { ... upsert(...) }` 返回的是 `Unit` 而不是 id，
   于是 `group_members` 写入整段失败——表现是「角色建出来了、群没建出来」，而且接口还回了成功。
   现在显式 `val newId = upsert(...)` 并写回 `nameToId`。
4. **adb 拉库时 `-wal` 要一起读**：只拷 `.db` 或只拷到一个新名字而不带 `-wal`，sqlite3 会读到「有表结构但没数据」的假象，
   误判成「落库失败」。
5. **模拟器之间广播是隔离的**（各自 10.0.2.x）：用 `adb -s <目标> forward tcp:28300 tcp:28300`，
   另一端手动连 `10.0.2.2:28300` 即可打通。

### 13.4 电脑端（`tools/share_peer.py`）

- `listen`：收手机发来的包，落成 `tools/out/shares/*.json`，并做**安全自检**（包里出现 `provider` / `apikey` / `messages` 字样就报警）；
- `discover`：广播发现局域网设备（会解析 `ipconfig` 算各网卡广播地址）；
- `push <ip>`：反向推一个示例包给手机，用来验协议。

---

## 14. 变更记录（压缩）

| 日期 | 内容 |
|:---|:---|
| 12-03 | **AI 群聊落地（M0～M4）**：schema 4（`conversations.type/topic/maxRounds/avatarPath/summaryCursor`、`messages.senderId/senderName/mentions/turnIndex`、新表 `group_members`，`MIGRATION_3_4` 已在模拟器上用 v3 种子库验证）；`core/group/` 纯 Kotlin 内核（结构化 `{"speak","text","next"}` 解析 + 流式预览同路径、群档案 prompt + 触发句 system、并行预取 + 单气泡流式、轮数/预算/墙钟三道闸、全员沉默强制一人、长句共现防互刷、群摘要每 10 轮滚动）；UI（会话列表群条目、建群兼群设置页、群聊气泡带名字、@ 选择器与蓝色高亮、拼合群头像、暂停/终止）；离线推进 `GroupProactiveWorker`（默认关）；debug 工具箱（群聊试跑 / `mock://group` 假模型 / v3 种子库 / 后台推进触发）；群聊单测 38 个。**真实 DeepSeek 验收**：3 人验收群一轮稳定走满 9 条、三人严格轮流（3/3/3）、会互相点名和拆台；仍待改进的是「话题原地打转」（下一步调立场卡具体度 / 话题推进）。本轮同时修掉：一轮只走 3 条（删掉并行预取，一次发言一次调用）+ 一个沉默就判整轮结束 + 第三人整轮说不上话（排序改用本回合开口次数、群友点名也能出场）+ 强制兜底重复（[A, A]）；另修群里自己的消息一直靠左（Gravity.END 被 LinearLayout 当成 FILL_HORIZONTAL，统一改 LEFT/RIGHT 并单测钉死）；@ 面板不依赖输入法 |
| 12-03 | **群聊支持背景 / 角色扮演 / 图片**：schema 5（`conversations.setting`，`MIGRATION_4_5`，已在模拟器上从 v4 升上来，77 条老消息保留）；群聊 ⋮ 菜单（群设置 / 角色扮演 / 群背景）；`setting` 整段注入 system 且优先于性格标签；群里可发图（`GroupChatViewModel.addImage` → 附件表 → 消息 → `GroupChatAdapter` 真图显示），成员按 `AiEndpointConfig.supportsVision` 决定看图还是看文字占位；群背景独立 key `group_chat_bg`；修 `renderGroupMessages` 每次重绘都把滚动位置打回底部；补 3 个群聊单测（共 71 个）。同时修 Android Studio 的 Gradle 发行版解析失败（`GRADLE_USER_HOME` 被误设成 `C:\gradle-8.10.2\bin`，见 §7） |
| 12-03 | **真机 UI 修复**：群聊消息行改为「头像 → 气泡」固定顺序 + `gravity` 切左右（此前成员发言时头像跑到气泡右边）；去掉气泡容器写死的 44dp 双边 margin（真机 394dp 下会把头像压扁成竖线）；头像宽高在代码里钉成 36dp 正方形。已在真机 2607DRA18C（1280×2772 / 520dpi）上验证：机器人头像 x 39..156、气泡 182..1053、我的气泡 1025..1241 |
| 12-03 | **v1.1.0**：AI 群聊（建群 / 多角色轮流 / 互相点名 / 群设置 / 拼合头像 / 离线推进）、群聊可发图片（按服务「支持视觉」自动看图或降级文字）、群聊背景（独立于单聊）、**建群时即可填写「角色扮演 / 世界观」**（也可在群聊 ⋮ 菜单改）、群聊消息行进真机修错位；同时修好 Android Studio 的 Gradle 发行版解析（见 §7）。单测 71 个 |
| 12-03 | **v1.1.1**：修群聊「0 人」——成员列表与角色表是两个独立异步流，谁先到谁先算，members 先到时会把人全过滤掉（顶栏 0 人、群头像也拼不出）。现在两边都调 `rebindGroupMembers()` 重算；人数口径统一成「N 个 AI + 我」，群聊页与会话列表一致（3 个 AI → 「4 人」）。另修设置页群聊离线推进开关样式（`SwitchMaterial` → `MaterialSwitch`）与其配置区从不显示（Fragment 漏订阅 `groupProactiveEnabled`） |
| 12-03 | **v1.1.2 局域网分享 AI 角色**：`core/share/`（协议 / 数据模型 / UDP 发现 / TCP 收发 / 身份与打包）+ `ui/share/ShareActivity`；设置页入口「分享 AI 角色」。可给自己起名、自动发现同 Wi-Fi 设备（头像+名称）、手动填 IP 兜底；分享角色与群聊设定（含成员与立场卡），**不传聊天记录、不传 API Key**（`boundProviderId` 落库硬置 0），重名自动加后缀不覆盖。`tools/share_peer.py` 提供电脑端 listen / discover / push。两个模拟器经 `adb forward` 实测互通：5554 → 5556 传「阿砚」人格 JSON 完全一致、5556 → 电脑端方向也通；新增 15 个协议与安全边界单测（共 86 个） |
| 12-03 | **v1.1.3 设置页整理**：卡片间距统一（`QqCard` 的 marginBottom 用 `card_space=12dp`，移除各卡片自写的 marginTop，实测 11 张卡片间隙全部一致）；「我的头像」移到设置页第一张卡片 |
| 12-03 | **v1.1.5 示例角色**：`core/companion/SampleCompanions.kt` 提供 6 个风格互不重叠的现成人设（沈砚 / 阿糖 / 老陆 / 白桃 / K / 小满），角色页空态加「添加 6 个示例角色」+「自己创建一个」两个按钮；走正常 DAO 落库，重名自动加序号。真机实测 6 个角色全部建好、标签与长文本正确 |
| 12-03 | **v1.1.6 关系系统 + SSE 修复 + 性别头像**：`core/relation/`（`RelationKind` 10 种关系类型不看性别、`Affinity` -100~100 七档、`RelationRules` AI 改关系的边界、`AffinityCurve` 曲线）；AI 用 `<<REL:kind=...,delta=...,reason=...>>` 表态，**用户锁定后一点都改不动**，单轮最多 ±5，不许一步从陌生人变情侣；schema 6 新增 `relation_history` 表画「从认识到现在」曲线；新增 `RelationActivity`（曲线 / 改类型 / ±5 手调 / 锁定开关 / 变化列表），聊天页顶栏点关系可进；角色编辑页把「关系阶段」换成关系类型芯片 + 好感度滑块 + 锁定开关 + 可直接编辑的扮演资料框。**同时修 SSE 解析失败**：坏分片不再中断整条流，`parseChunk` 兜底非标准 delta；新增 53 个关系单测 + 12 个 SSE 容错单测（共 148 个）。真机实测：沈砚按人设回复「（抬眼看了下）你好。有事？」。另含性别（男/女/其他，不限制关系类型）与 10 张矢量头像预设，并修「扮演资料显示已导入 N 字但框里为空」（输入框在 onCreate 就被置空，加载完角色没回填） |
| 12-03 | **v1.1.7 关系入口 + 平滑曲线 + 返回修复**：关系页新增两个入口（聊天页工具条心形图标、点顶栏头像）；`CurveInterpolator` 用 Catmull-Rom 样条把好感度折线改成平滑连续曲线（经过每个原点、逐点夹回 ±100 不越界、保留急跌）；修「从聊天页进记忆/灵魂画像退不回来」——`navigateUp()` 在空回退栈上什么都不做，现在空了就 finish；关系页顶栏空白区也可返回；强化提示词里的画图能力段（明令禁止说「我不能画图」，给最小 SVG 模板）；新增曲线插值 9 + 画图提示词 5 个单测（共 188 个） |
| 12-03 | **v1.1.8 关系档案收尾 + 返回修复**：关系页新增「Ta 的性别」卡片；分享包新增 `gender` 字段（带默认值，与旧版本双向兼容），落库时写回 personalityJson；**修「从聊天页进记忆/灵魂画像退不回聊天」**——根因三个：① `MainActivity.intentTo()` 用 `CLEAR_TOP` 把上层聊天页销毁了，改 `REORDER_TO_FRONT`；② `consumeNavTarget()` 走 `navigate()` 会压栈，所以「回退栈空」这个判据是错的；③ 来源标记在 `consumeNavTarget()`（内部 removeExtra）之后才读，永远 false。现在用 `MainActivity.isOpenedFromOutside` 判来源，且**先读再删**；新增分享兼容性 7 个单测（共 195 个） |
| 12-03 | **v1.1.9 省钱版**：system prompt 段序重排（好感度从第 2 段挪到末尾），修复缓存前缀每轮被打穿的问题——实测未命中 3,798→2,211/次（↓42%）、单次费用 ↓29%、前缀重合 97.4%；新增 `GroupBudget` 与群聊发送前的预算提示（首次可勾不再提示，接近累计上限必问）；新增 24 个单测（`PromptPrefixStability` 10 + `GroupBudget` 14），共 219 个 |
| 12-03 | **v1.2.0 群聊提示词重构**：段序改成「稳定区（身份+群档案）→ 消息 → 可变区（自己的扮演资料 → 好感度）→ 本轮任务」；成员列表带性格标签（只给标签不给资料）；群聊关系档案只留「分寸」；群聊 prompt 2091→1832 字符；修拆分时误删单聊 longDoc 注入的回归（单测抓到）。219 个单测全绿 |
| 12-03 | **v1.2.1 单聊提示词重构**：历史消息加 40 条上限、记忆加 30 条上限、长文本与关系标记说明挪进可变区；`PromptPrefixStabilityTest` 改为断言分叉点位置（比例阈值会被稳定区长度稀释，误报过）。219 个单测全绿 |
| 11-20 | 骨架：Room 9 表 + 迁移、OkHttp SSE 客户端、Keystore 密钥托管、PromptAssembler、记忆 / 画像 / 备份内核 |
| 11-29~12-02 | Metro(QQ) 风格重做：底栏四页、全屏聊天页、角色编辑、服务编辑、圆形头像、自定义用户头像、聊天背景、表情面板（6/行居中） |
| 12-03 | **设计（未实现）**：AI 群聊施工图写入 §11——多角色同群、结构化 `next` 抢话（正文不含 @）、三道停止闸、成员角色（主持人/常驻/潜水/只读）、拼合群头像、M0~M4 分期；核心判断是「爽点=围观」「群聊=客厅，私聊=卧室」 |
| 12-03 | **v1.0.4**：AI 可以输出 ` ```svg ` / ` ```html ` 直接在聊天里渲染成图（`RichContent` 拆围栏 → `HtmlPreview` WebView 渲染）；点开全屏可双指缩放、居中并自动放大到接近满屏；「保存图片」导出 1440px PNG（按内容包围盒裁掉空白）到相册、「保存源文件」存 `.svg` / `.html` 到 Downloads；允许模型用 CSS/JS 做动图；弹窗内容内边距统一 24dp、标题 17sp（原来文字贴着弹窗边缘、标题过大） |
| 12-03 | **v1.0.3**：图片消息显示真图（`ImageMessages` 降采样解码 + LruCache、单图按比例、多图两列、点开全屏预览）；纯图片消息不再画空气泡；图片长按要显式往上传，否则菜单弹不出来 |
| 12-03 | **v1.0.2**：全应用锁竖屏（4 个 Activity 加 `screenOrientation="portrait"`，转手机不再横过来） |
| 12-03 | **v1.0.1**：「记忆」页改成整页一张卡片——角色筛选、自动学习开关、三个分页、列表与空态提示全部收进卡片内；记忆条目改为卡片内的浅灰次级块（`QqInnerCard`），避免白底叠白底；无角色时不再显示孤立的筛选分割线 |
| 12-03 | **v1.0.0 首个正式版**：内置更新检查（GitHub releases/latest，一天一次、同版本只提示一次、可在设置页关闭）+ 设置页「更新」卡片 + `tools/release.py` 发版脚本；仓库初始化并推到 `rabbitc999/AiCompanion`；补 `.gitignore` / `README.md` / 本文件 |
| 12-03 | 主动消息重写（15 分钟步进、模型生成开场白并写入会话、30 秒调试仅 debug）；release 签名回落保证数据不丢；输出质量修复（温度夹 1.2 + 惩罚项 + 表达规范 + 长文本截断 + 流式重试不拼接）；长按菜单修复（`textIsSelectable` 吃事件）+ 新增「删除这条消息」 |
