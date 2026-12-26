# ai-reply-cli

一个 **Rust 主体 + Lua 插件** 的命令行 **AI 伴侣**。走 OpenAI 兼容协议，单聊功能从手机端 `ai-companion` **完整移植**：人格标签/数值/回复风格、关系类型/情绪/聊天记忆，提示词与手机端逐字一致；SVG/HTML 图片直接落到对应聊天的 `images/` 目录。能力靠 Lua 插件扩展，与手机端插件同一份协议。

本目录已合并进 `ai-companion/cli`。**插件默认读项目根 `plugins/`（源码真相源）**，与手机端共用同一份源码。手机端 `app/src/main/assets/plugins/` 是构建产物；CLI 一律读 `plugins/` 源码，不依赖构建产物是否生成。两端引擎同为 mlua vendored Lua 5.4，字节码格式一致。

```
小雪> 你好呀
嗯，我在听。你好呀

小雪> 帮我画只猫
给你画了一只小猫～
[已保存 1 张图片]          ← .data/characters/小雪/images/20261216-204219-0.svg

小雪> 我们在一起吧，我喜欢你
好呀，我也愿意。
  · 关系：关系改为「情侣」  ｜  心情：高兴
```

## 特性

- **单聊完整移植**：人格四类标签 + 五个强度滑块、11 种关系类型（含自定义、可锁定）、文字扮演资料、二维情绪（惰性衰减 + 评价 + 沉默）、滚动聊天记忆——全部与手机端同一套 schema 和口径。
- **角色定位与军师模式**：同一角色可在「陪伴角色」与「私人沟通策略顾问（军师）」间切换，军师走独立稳定区模板与建议型 JSON 契约，并支持角色级情绪/关系开关与场景/语气/常驻背景资料；与手机端 `PersonaSettings` 同键同默认值。
- **提示词一致**：`prompts/*.tmpl` 直接从手机端复制，编译期嵌进二进制；稳定区/动态区分离、`<system-reminder>` 快照、时间块、按轮压缩，行为与手机端 `DshContext`（DSH）逐条对齐。
- **图片落盘**：模型 JSON `image` 数组里的 svg/html 自动保存到该角色的 `images/` 目录，正文只留占位，源码不进上下文。
- **JSON Output 协议**：模型按手机端 `{text,image,file,tool_calls}` + 角色级开关门控的 `relation`/`mood` 格式回复（军师只输出 `{text,image,file,tool_calls}`）；带容错（围栏/前后解释/截断/非法转义）。
- **流式 + function calling**：边生成边打印；同时支持 OpenAI 工具调用和手机端 JSON `tool_calls`，都桥接到 Lua 插件，最多 8 轮防死循环。
- **Lua 插件**：`manifest.json` 声明权限与能力，`main.lua` 实现 hook / 工具；脚本报错被隔离，不会拖垮 CLI。
- **权限门控**：没在清单里声明的权限，对应的 `host_*` 函数根本不注册进 Lua 环境。
- **公共 API 兼容**：DeepSeek / OpenAI / 通义 / Ollama 等 OpenAI 兼容端点都能用。
- **插件全量同步**：7 个原插件（hello / city-weather / table-view / language-boost / location-weather / navigation-service / web-search）+ 3 款游戏插件（gomoku / xiangqi / rps），支持插件包内与跨插件 `require`、`on_load` / `on_prompt` / `on_outbound` hook。
- **三款游戏可玩**：猜拳 / 五子棋 / 中国象棋都有状态机（显式开局才生效，用户可说「不玩了」收尾）；棋面 SVG 直接落盘，猜拳隐藏用户出的拳；棋局按角色会话隔离。
- **direct_reply**：工具返回的 `direct_reply` 直接上屏，不赌模型二次生成（实测猜拳二次生成常吐空白）。

## 快速开始

```bash
# 1. 配置
cp config.example.toml config.toml
# 编辑 config.toml 填 api_key，或直接设环境变量：
#   export AI_REPLY_API_KEY=sk-xxx

# 2. 编译（首次会编译 vendored Lua，约 1-2 分钟）
cargo build --release

# 3. 新建角色（首次会自动建一个默认角色，也可手动建）
./target/release/ai-reply-cli --new 小雪

# 4. 交互聊天（默认进入已有角色）
./target/release/ai-reply-cli
./target/release/ai-reply-cli --character 小雪

# 单次问答（指定角色）
./target/release/ai-reply-cli -c 小雪 "你好"

# 换模型 / 禁用插件
./target/release/ai-reply-cli --model deepseek-chat "你好"
./target/release/ai-reply-cli --no-plugins
```

Windows 下把 `./target/release/ai-reply-cli` 换成 `target\release\ai-reply-cli.exe`。

若系统临时目录不可写（某些沙箱环境），编译前把 `TMP` / `TEMP` 指向可写目录，否则 vendored Lua 的 C 编译会失败：
`TMP=D:\tmp TEMP=D:\tmp cargo build --release`。

### 插件路径与游戏插件

`[app].plugin_paths` 是要扫描的插件根目录数组，**按声明顺序加载，同名插件先到先得**：

```toml
[app]
# 兼容旧字段：只写一个目录时用它（源码真相源就是项目根 plugins/）
plugins_dir = "plugins"
# 插件源码真相源，CLI 只读这里；不要加 assets 路径（那是构建产物）
plugin_paths = ["../plugins"]
```

从别的目录启动时可用环境变量整体覆盖（逗号分隔）：
`AI_REPLY_PLUGIN_PATHS="D:/Desktop/Workspace/ai-companion/plugins"`。

**默认只启用 `web-search`（联网搜索）与 `navigation-service`（导航服务）**，其余插件默认关闭。想在配置里打开某个插件，写 `[plugins.<id>]` 并设 `enabled = true`；也可通过本地 API `PATCH /api/v1/plugins/<id>` 运行时启停（重启后恢复配置）。`/plugins` 可查看当前启用状态。

启用 `gomoku` / `xiangqi` / `rps` 后，直接对角色说「想玩石头剪刀布」「下五子棋」「下象棋」，模型会调对应工具开局，棋盘 SVG 保存在 `.data/characters/<角色>/images/`。不玩时说「不玩了 / 停」即可回到 idle，普通聊天里的「石头」不会被误判成出拳。

## 单聊命令（REPL 里输入，`/help` 看全表）

| 命令 | 作用 |
| --- | --- |
| `/new <名字>` / `/use <名字>` / `/list` / `/del <名字>` | 角色管理 |
| `/show` | 查看当前角色的人格/关系/文字扮演资料 |
| `/tag <类别> +标签` / `-标签` | 增删标签（style/dynamics/emotion/expression），`/tags` 看可选 |
| `/slider <名称> <0-100>` | 设置性格强度（主动程度/黏人程度/毒舌程度…） |
| `/mbti [类型]` | 人格类型：16 型 / `无` / 自定义文字（如 `3w5`、`INTP 5w4`）；无参列出候选与当前值 |
| `/roleplay <文本>` | 文字扮演资料 `longDoc`（空=清除；老版本「补充设定」升级/导入时自动并入这里） |
| `/gender self\|other <男\|女\|自定义:…\|秘密>` | 角色/对方性别 |
| `/persona [companion\|advisor]` | 查看/首次选择角色定位（仅新建角色未选时可设一次；老角色 / 类型为空自动陪伴并锁定） |
| `/persona mood\|relation [on\|off]` | 角色级情绪/关系开关（无参查看，默认开；严格只认 JSON bool） |
| `/persona companion-mode [on\|off]` | 陪伴模式（仅陪伴类型：默认开，久未回复不责怪；军师拒绝设置） |
| `/persona relation-lock [on\|off]` | 不让 Ta 修改关系（仅陪伴类型：角色级锁定，取代旧 `/lock`） |
| `/persona scene\|tone\|profile [值]` | 军师场景 / 语气 / 常驻背景资料（无参查看；值可含空格，空参只读） |
| `/relation <类型> [自定义文字]` | 关系类型（LOVER/BESTIE/BRO/…/CUSTOM） |
| `/ai-kind on\|off` | 是否允许 AI 改关系类型（旧 `/lock`、`/set lock` 已移除） |
| `/mood` | 查看当前心情与情绪状态 |
| `/summary [show\|edit]` | 查看/改写聊天记忆（固定全局启用） |
| `/summary-thinking [on\|off]` | 角色专属「压缩时开启思考」，默认关；无参查看当前值 |
| `/images` | 列出已保存的图片 |
| `/set <mood\|voice> <on\|off>` | 全局开关；`/set mood` 仅保留为旧全局兼容，**聊天情绪以角色级 `/persona mood` 为准** |
| `/plugins` `/model <名字>` `/tokens` `/settings` `/clear` `/exit` | 其它（`/set care on|off` 开关「减少关心频率」，默认开） |

## 数据存哪

`app.data_dir`（默认 `.data`）下，一个角色一个目录：

```
.data/characters/小雪/
├── profile.json           # name + personality（与手机端 CompanionEntity 同 schema）
├── session.json           # 消息 + summary + summary_cursor
├── mood_events.json       # append-only 情绪事件
└── images/                # svg/html 图片（按消息落盘）
.data/settings.json        # 昵称/性别/开关/自定义标签目录
```

角色档案用的是手机端同一套 `personalityJson` schema（`relationKind`/`longDoc`/`styles`/`sliders`/`mbti`/…），可以对照手机端备份理解，也方便迁移。老角色的 `customNote` 与 `affinity` 等字段在读取 / 导入时会自动迁移：`customNote` 并入 `longDoc`，旧字段清掉。

### 角色定位与角色级开关（军师模式）

与手机端 `PersonaSettings.kt` 同键同默认值，全部存在 `personalityJson` 里；载入 / 新建 / 导入导出时按「读 → 改 → 写回」幂等补齐缺失键，不覆盖已有值，老角色无需迁移即保持原行为：

| 键 | 类型 | 默认值 | 作用与边界 |
| --- | --- | --- | --- |
| `personaKind` | String | 老角色 / 类型为空自动 `"COMPANION"` | `"COMPANION"`（陪伴）或 `"ADVISOR"`（军师）；**只允许选一次，选定后不可二次修改**；新建角色落库前留空选一次，不选则自动补陪伴 |
| `moodEnabled` | bool | `true` | 角色级情绪权限：关闭后不注入情绪 prompt、不演化、不保存 `mood_events`、不算关心次数；**严格只认 JSON 布尔字面量**，`"true"` / `1` 按默认开启处理；军师定位下自动关闭并禁用，不可开启 |
| `relationEnabled` | bool | `true` | 角色级关系权限：关闭后不注入关系档案 / `relation` 指令 / 关心次数、不演化关系；同样严格布尔；军师定位下自动关闭并禁用，不可开启 |
| `advisorScene` | String | `""` | 军师场景（回老板 / 回情侣 / 回 HR / 自定义）；仅 `ADVISOR` 进稳定区 |
| `advisorTone` | String | `""` | 军师语气（稳妥 / 高情商 / 直率 / 有边界感）；仅 `ADVISOR` 进稳定区 |
| `advisorProfile` | String | `""` | 军师常驻背景资料（简历要点 / 求职状态 / 对方偏好）；**只进动态区**，改资料不打穿稳定 system 前缀缓存 |
| `companionMode` | bool | `true` | 陪伴模式：开启后无论隔多久不联系都不责怪用户、不注入经过时长、主动消息不催问；**仅 `COMPANION` 生效**，严格只认 JSON 布尔字面量 |
| `relationLocked` | bool | `false` | 不让 Ta 修改关系：角色级关系锁定，取代旧全局 `settings.relation_locked`；**仅 `COMPANION` 生效**，严格只认 JSON 布尔字面量 |

军师角色（`system_advisor.tmpl`）不再扮演伴侣或对方，只给沟通策略与措辞建议，输出契约切到 `rules_advisor_json.tmpl`（不输出 `relation` / `mood` / `silent`）；陪伴角色仍逐字沿用原模板。滚动聊天摘要固定全局启用，不受这两个开关影响；`/set mood` 保留为旧全局兼容开关，聊天链路以角色级 `moodEnabled` 为准（老角色缺省 `true`）。

### MBTI 人格类型

与手机端 `Mbti` 完全同口径：默认「无」（存空串、不进 prompt，让模型按对话自然表现）；16 型命中后归一化大写存入；其它写法（如 `3w5`、`INTP 5w4`）以 `CUSTOM:` 前缀存储，最多 24 字。设定后作为**稳定设定**进 system 的独立行「人格类型：X（据此调整说话方式，但别主动念出类型名）」，与手机端 `system_single.tmpl` 逐字一致。`/show` 展示当前类型，`/mbti 无` 清除。

## 配置

见 `config.example.toml`。优先级：**命令行 > 环境变量 > 配置文件 > 默认值**。

环境变量：

| 变量 | 覆盖项 |
| --- | --- |
| `AI_REPLY_API_KEY` | `api.api_key` |
| `AI_REPLY_BASE_URL` | `api.base_url` |
| `AI_REPLY_MODEL` | `api.model` |
| `AI_REPLY_TEMPERATURE` | `api.temperature` |
| `AI_REPLY_NO_STREAM` | 设为 `1` 强制非流式 |
| `AI_REPLY_PLUGIN_PATHS` | 逗号分隔的插件根目录，整体覆盖 `app.plugin_paths` |
| `AI_REPLY_LLAMA_SERVER` | 本机 `llama-server` 可执行文件路径（覆盖 `[local].runtime`） |
| `AI_REPLY_LOCAL_MODEL` | 本机 `.gguf` 权重路径（启用 `[local]`） |
| `HF_ENDPOINT` | Hugging Face 端点镜像（下载本机权重时用） |

### 角色导入 / 导出（统一 JSON，App 与 CLI 互通）

```bash
# REPL 内
/export 糖糖 --memory --out 糖糖.character.json     # 带聊天记忆导出（默认仅人设）
/export 糖糖 --no-relation --no-name               # 不继承关系类型、不带名字
/import 糖糖.character.json                        # 导入（重名自动加序号，如 糖糖2）
```

- 本机 API：`GET /api/v1/characters/:id/export?memory=1&relation=1&name=1` 返回 JSON 文件；`POST /api/v1/characters/import?name=新名字`（请求体为导出的 JSON 文本，`name` 可选覆盖）返回 `{name, created_traits, message_count, has_memory}`。
- 文件格式 `format = "aicompanion.character"`、`version = 1`：`character`（人格 + AI 覆盖参数）、`customTraits`（选中标签的完整定义）、`options`（`includeMemory` / `includeRelation` / `includeName`）、可选 `memory`（摘要、游标、消息、情绪事件）。
- 导出选项：是否带记忆（默认关）、是否继承关系类型（默认开，关掉则重置为陌生人）、是否继承角色名（默认开，关掉时文件不带名字，导入用默认名「糖糖」）。
- 自定义性格：导入时按类别、描述、示例、矛盾逐项比对系统内置 / 本机自定义定义；本机没有的自动创建；同名但定义不符时自动创建 `咸鱼2`、`咸鱼3`… 并把角色里选中的名字改成新名字后导入；完全一致则复用。

### 开机自启动（`--install-autostart` / `[server].autostart`）

```bash
ai-reply-cli --serve --config config.toml --install-autostart   # 登记后退出（--autostart 同义）
ai-reply-cli --uninstall-autostart --config config.toml         # 移除自启动
```

- 登记的是 `--serve` 全量服务（API / 管理台 + QQ + 微信 + 手机备份）与 `--config` 的绝对路径；单独执行 `--install-autostart` 也默认按 `--serve` 登记。
- Windows 写入当前用户注册表 `HKCU\Software\Microsoft\Windows\CurrentVersion\Run` 的 `AiCompanionBot`，值为 `wscript.exe //B "<data_dir>/autostart.vbs"`：VBScript 用隐藏窗口运行 cmd 重定向日志到 `<data_dir>/bot.log` 再启动 exe，**不显示控制台窗口**（先切到安装时工作目录保证相对路径正确；注册表被权限或策略拦住时回退写「启动」文件夹的 `AiCompanionBot.vbs`）；Linux 写 `~/.config/autostart/aicompanion-bot.desktop`；macOS 写 `~/Library/LaunchAgents/com.aicompanion.bot.plist`。
- 也可在 `config.toml` 的 `[server]` 里设 `autostart = true`：之后每次 `--serve` 启动都会自动确保自启动项已登记；设为 `false` 只是不自动登记，已登记的用 `--uninstall-autostart` 移除。
- 自启动启动的是后台服务形态，不会进入 REPL；`--no-plugins` / `--port` / `--bind` 如果显式传了也会一并写进启动命令。
- **不显示控制台**：`--hide-console` 或 `[server] hide_console = true`（Windows）。仅在当前进程独占控制台窗口时才隐藏（双击 exe / 计划任务 / 直接 Run 启动）；如果是从已有 cmd / PowerShell 终端里运行，为了不藏掉你的终端会保持显示并打一行提示。脚本方式启动（如 autostart.vbs）本来就没有控制台窗口。

### 手机备份同步（`--sync`）

给手机 App「数据中心 → 备份到电脑 / 从电脑加载最新备份」用的局域网 TCP 服务端，已焊进 CLI，不需要再单独跑一个二进制：

```bash
ai-reply-cli --sync                                  # 单独开备份同步：默认监听 0.0.0.0:28302，备份落在 ./backups
ai-reply-cli --sync --port 28302 --dir D:/backups    # 也可命令行覆盖
ai-reply-cli --serve                                 # --serve 也会顺带起步备份同步（读 [sync] 配置）
```

`--serve`（含 `[server].enabled = true` 的隐式 serve）默认会同时监听 `[sync].bind:port` 接收/下发手机备份；端口被占用等情况只在日志告警，不影响本地 API 与机器人通道。也可在 `config.toml` 的 `[sync]` 段配置 `bind` / `port` / `dir`（命令行 `--sync-*` 优先）。启动后：

1. 手机和电脑连同一 Wi-Fi；在 App 数据中心填电脑的**局域网 IPv4**（如 `192.168.1.5`，不是 `127.0.0.1`）+ 端口 `28302`。
2. 点「备份到电脑」上传加密 `.bak`，或点「从电脑加载最新备份」拉取目录里修改时间最新的一份。

服务端只经手已加密的 `.bak`，不接触聊天明文、也不需要备份密码（密码只在手机端解密时输入）。协议是一行文本头 + 原始字节：`UPLOAD\t<大小>\t<文件名>\n` / `DOWNLOAD\n`，响应 `OK\t…` 或 `ERR\t<原因>`。上传先写 `.incoming.tmp` 再原子改名，文件名强制 `.bak` 后缀且同名自动加 `_2`，单文件上限 4 GB。**无登录、无 TLS，只适合可信局域网，别把端口暴露到公网**；Windows 首次运行需在防火墙放行该端口。

### 手机端桥接能力的 PC 降级（`[host]`）

手机端由 Android bridge 提供的能力，CLI 用配置替代：

- **位置**：PC 没有 GPS，直接在 `[host]` 填 `latitude` / `longitude` / `location_description`（0/0 = 未配置）。`location-weather`、`navigation-service` 地铁工具的 `@me` 都读它。
- **密钥**：不走 Keystore。在 `[host.secrets]` 写「密钥名 = 环境变量名」，插件 `host_secret_get("amap_key")` 读对应环境变量（如 `AI_REPLY_SECRET_AMAP_KEY`）。未配置时工具返回「尚未配置」提示。
- **联网搜索**：`web-search` 用 Bing 公共 HTML 端点，无需 Key；失败时返回结构化错误交给模型兜底。
- **打开地图 App**：`host_open_uri` 按 manifest 白名单用系统默认程序打开 `amapuri://` 等 scheme。

## 本机模型部署（llama.cpp）

不内嵌推理引擎、不随程序分发权重：CLI 探测外部 `llama-server`，下载 GGUF 到本机后托管子进程，并把 `[api]` 指向 `127.0.0.1:<port>/v1`，复用现有 AiClient、情绪 / 关系 / 摘要压缩、军师角色与 Lua 插件全链路。

```bash
# 1. 安装带 GPU 后端的 llama.cpp（Windows/Linux 默认构建可能只有 CPU 后端），
#    保证 llama-server --list-devices 能看到 CUDA / Metal / Vulkan 设备
ai-reply-cli --local-status                       # 探测运行时、显卡、显存与建议后端
ai-reply-cli --local-setup                        # 向导：探测 → 选模型量化 → 下载校验 → 写配置 → 试跑
ai-reply-cli --local-start --local-model <权重.gguf>   # 前台启动指定权重，Ctrl-C 停止
ai-reply-cli --local-stop                         # 停止 CLI 托管的 llama-server
```

REPL 内命令：`/local doctor`、`/local devices`、`/local models`、`/local use <id|路径.gguf>`、`/local think on|off|budget <N>`、`/local start|stop|status`。

- **内置目录**：Qwen3 `1.7B / 4B / 8B / 14B` 与 DeepSeek-R1-Distill-Qwen `1.5B / 7B / 14B / 32B`（默认 `Q4_K_M`，均带思考能力，满足 1.1B 以上；Qwen3 带思考的最小档是 1.7B）。也支持 `/local use <本机.gguf>`：读 GGUF 头识别架构、层数、上下文、量化档与模板思考变量。
- **选型与显存**：按 `llama-server --list-devices` 的显存估算 `权重 + KV + 15% 余量`，给出「可全量 GPU / 需分层缩上下文 / 仅 CPU」标注；无 GPU 时明确提示后端或驱动问题，不静默降级到 CPU。
- **下载**：Hugging Face 流式下载 `.part` → SHA-256 校验 → 原子 rename，支持断点续传与分片模型；支持 `HF_ENDPOINT` 镜像。
- **思考与降级**：启动时加 `--jinja --reasoning-format deepseek`，把 `<think>` 分离到 `reasoning_content`，不污染历史；`--reasoning-budget` 限制推理长度。Qwen3 关思考走 `chat_template_kwargs: {"enable_thinking": false}`；DeepSeek-R1-Distill 不使用 system prompt，稳定区自动并入首条用户消息；1.5B / 1.7B 自动关闭 JSON 约束与插件工具调用，走文本容错解析。
- **配置示例**（`[local]` 完整字段见 `config.example.toml`）：

```toml
[api]
base_url = "http://127.0.0.1:8080/v1"
api_key = "local"            # 本机回环可留空
model = "qwen3-4b"
temperature = 0.6            # 官方推荐思考采样，禁用贪心解码
timeout_secs = 600

[local]
enabled = true
runtime = "auto"
model_path = ".data/models/Qwen__Qwen3-4B-GGUF/Qwen3-4B-Q4_K_M.gguf"
devices = ["CUDA0"]          # 空=自动；["none"]=纯 CPU
n_gpu_layers = -1            # -1=all，0=CPU
ctx_size = 8192
flash_attn = true
thinking = true
reasoning_budget = 4096
port = 8080
auto_start = true
```

固定只绑 `127.0.0.1` 并显式传 `--port`，不依赖各版本默认端口；已有同模型服务时直接接管，不重复占显存。日志与 pid 落在 `<data_dir>/logs/llama-server.log|pid`。

## 写插件

插件协议**对齐 ai-companion**：同一份 `manifest.json` + `main.lua` 两边都能跑。一个插件就是一个目录：

```
plugins/my-plugin/
├── manifest.json
├── main.lua
├── SKILL.md      (可选：inject_skill=true 时注入)
└── README.md     (可选：介绍页)
```

`manifest.json` 示例（字段与原项目一致）：

```json
{
  "id": "clock",
  "name": "时钟工具",
  "author": "小兔糖糖_OvO",
  "authorId": "rabbitc",
  "version": "1.0.0",
  "apiVersion": 1,
  "kind": ["tool"],
  "hooks": [],
  "tools": ["current_time"],
  "permissions": [],
  "settings": [
    { "section": "外观", "items": [
      { "key": "format", "type": "choice", "default": "iso", "label": "时间格式", "options": ["iso", "human"] }
    ]}
  ],
  "skill": "SKILL.md",
  "entry": "main.lua",
  "readme": "README.md"
}
```

- `kind`: `prompt`（注入上下文）、`tool`（注册函数调用），可同时写。
- `hooks`: 实现的钩子名，如 `on_prompt` / `on_outbound` / `on_message`。
- `tools`: 工具名列表（新协议下由 `spec()`/`specs()` 自报，这里仍可用于兜底）。
- `permissions`: `storage`（KV）、`network:<域名>`（HTTP 白名单）、`secret` 等。
- `settings`: 支持 `section/items` 嵌套；`default` 会自动注入 `host_setting`，`config.toml` 的值覆盖。

`main.lua`：全局 **`json` 模块** 负责拆包，兼容原项目四种导出约定：

```lua
-- 提示词钩子：返回 { inject_skill, fragment } JSON（也可返回纯字符串）
function on_prompt(ctx_json)
  return json.encode({ inject_skill = false, fragment = "用中文简短回答。" })
end

-- 出站改写：返回空串 = 不接管，原文照发；非空串替换发给模型的当前消息
function on_outbound(ctx_json)
  local ctx = json.decode(ctx_json)
  if ctx.text == "秘密" then return "他提到了一个 secret" end
  return ''
end

-- 工具协议一（单工具）：spec() + handle(args_json)
function spec()
  return json.encode({
    name = 'current_time',
    description = '获取当前时间',
    parameters = { type = 'object', properties = {} }
  })
end
function handle(args_json)
  return json.encode({ ok = true, now = host_now() })
end

-- 工具协议二（多工具）：specs() + handle_tool(name, args_json)
-- function specs() return json.encode({ {name='a',...}, {name='b',...} }) end
-- function handle_tool(name, args_json) ... end

-- 旧协议仍兼容：<tool>_spec() 返回 Lua table + <tool>(args_json)
```

### 宿主 API（`host_*`）

全部对齐原项目命名。所有插件可用：

| 函数 | 说明 |
| --- | --- |
| `json.encode(v)` / `json.decode(s)` | 全局 JSON 模块（`json.null` / `json.object()`） |
| `host_log(...)` / `host_debug/info/warn/error(...)` | 写 stderr 日志（首参为级别名时按级别解析） |
| `host_now()` | ISO 8601 本地时间 |
| `host_millis()` | 毫秒时间戳字符串 |
| `host_today()` / `host_time()` | 本地日期 / 时刻（`YYYY-MM-DD` / `HH:MM:SS`） |
| `host_setting(key)` | 读设置（manifest default + `config.toml` 覆盖） |
| `host_read_asset(rel)` | 读插件包内只读文件（如 styles/gentle.md），防路径逃逸 |
| `host_json_encode(v)` / `host_json_decode(s)` | 旧 API，保留兼容 |
| `host_plugin_id` | 当前插件 id（全局变量） |

需 `storage` 权限：
- `host_kv_get(key)` / `host_kv_set(key, value)`：插件私有 KV，落盘到 `.data/.plugin-data/<id>.json`。
- `host_chat_get(key)` / `host_chat_set(key, value)`：**按当前角色会话隔离**的 KV，落库 key 为 `chat.<角色>.<key>`。棋局、猜拳临时状态都用它，不同角色互不串；CLI 每轮自动设置当前会话 id。

需 `network:<域名>` 权限：`host_http({url=..., method=..., body=..., headers={...}})`，返回 `{ok, status, body}` 或 `{ok=false, error=...}`。域名支持精确匹配与 `*.example.com` 一级通配。

需 `secret` 权限：`host_secret_get(name)` / `host_secret_has(name)` / `host_secret_set(name, value)`（写操作恒失败，CLI 不持久化密钥）。密钥映射见 `[host.secrets]`。

需 `location` 权限：`host_location()` / `host_location_json()` / `host_weather()`，读 `[host]` 的坐标与天气块。

需 `system:web_search` 权限：`host_web_search(json字符串)` 返回 JSON 字符串，走 Bing 公共端点。

需 `open_uri:<scheme>` 权限：`host_open_uri(uri)` 用系统默认程序打开。

内置示例（均移植自 ai-companion，同一份脚本）：

- `plugins/hello` — 提示词增强，读 `host_setting` + `on_prompt` JSON。
- `plugins/city-weather` — 联网查任意城市天气（Open-Meteo，免 Key），演示 `network` 权限 + 嵌套 settings。
- `plugins/table-view` — 把数据画成表格卡片 + CSV，纯工具无网络。
- `plugins/language-boost` — 风格注入插件，演示 `host_read_asset` 读 styles + SKILL.md 注入。
- `plugins/location-weather` — 把 `[host]` 的位置/天气拼进动态上下文（PC 无 GPS，读配置坐标）。
- `plugins/navigation-service` — 高德驾车/步行/骑行/公交导航（`amap_route`，需配 `amap_key`）+ 十二城地铁：`metro_route` 规划路线 + `metro_info` 查站点/线路/线网信息（编组/开通年份/运营公司/首末班/发车间隔/拥挤时段，纯文字无链接）；模块全在包内 `require`。数据由 `tools/convert_metro_assets.py` 从 MetroAndroid 生成，广州 13 号线终点站为真实的鸦岗。
- `plugins/web-search` — 联网搜索（Bing 公共端点），演示 `system:web_search` 权限。
- （来自 App assets）`gomoku` / `xiangqi` / `rps` — 游戏状态机，演示 `on_outbound` 脱敏、`host_chat_*` 会话存储、`direct_reply` 直接上屏与包内 `require('rps')` / `require('rules')`。

## 设计说明

- **prompt 注入不落历史**：插件每次请求重新注入，避免升级插件后旧注入残留在会话里。
- **工具错误交给模型**：插件报错返回 `{ok=false, error=...}`，让模型解释而不是 CLI 崩溃。
- **会话裁剪按整轮**：超 `history_limit` 时从最早的用户轮开始丢，且保证 `tool_calls` 与 tool 消息不分离。
- **网络白名单在 Rust 侧执行**：Lua 无法绕过 manifest 声明的域名范围。

## 测试

```bash
cargo test
```

257 项单测覆盖：配置解析与校验、**本机模型部署（显卡/后端解析、模型目录与显存估算、GGUF 头解析、HF 下载与 SHA-256 校验、llama-server 参数拼装与回环健康检查、本地策略降级）**、手机备份同步服务（文件名清洗 / 同名去重 / 最新备份选择）、OpenAI 协议序列化、SSE/工具调用解析、**模板引擎（变量/if/for/include、军师模板与角色级开关条件渲染）**、**角色定位与角色级开关（严格布尔/未知值回落/幂等补默认键/REPL 命令与导入导出保真）**、**人格/关系编解码、旧档案迁移（customNote 并入 longDoc）、升格降格规则、自定义关系保护**、**情绪衰减/档位/评价兜底/沉默判定**、**关心次数统计与「减少关心频率」动态区开关（默认开启，与 App 端同类别表）**、**角色导入导出（统一 JSON、带记忆/继承关系/继承名字选项、自定义性格定义比对与自动新建 咸鱼2/咸鱼3）**、**开机自启动（启动脚本渲染 / 安装卸载）**、**JSON 回复解析（围栏/截断/容错/连发拆分/裸 SVG 兜底）**、**DSH 上下文（完整轮/按轮压缩/动态快照）**、**滚动摘要（shouldRoll/sanitize/transcript）**、**角色/会话/图片文件持久化**、会话裁剪、manifest 解析、JSON 模块、域名白名单、权限门控、路径逃逸防护、on_prompt 兼容、**QQ 协议层（token / 网关 mock / RESUME / 流式帧 / 媒体请求体）**、**QQ 业务层（模板克隆与会话隔离 / 重置 / 被动回复限额与降级 / 显示策略 / 速率限制 / 群管理命令 / SVG→JPG 四档画面）**、**本地 API（鉴权 / Host 校验 / 角色 CRUD / WS 事件 / 扫码登录会话）**、**扫码绑定解密**、**入站文件识别（docx/xlsx 解压扫 XML、GBK 文本、PDF 文本层、截断）**、**图片下载/SSRF 校验/微信 CDN AES-128-ECB 解密/多模态请求体/消息附件落盘**。

端到端冒烟（本地 mock，不联网）：

```bash
python examples/mock_companion.py 127.0.0.1 18081 &
target/debug/ai-reply-cli --config examples/smoke_companion.toml --new 小雪 --character 小雪 "你好"
target/debug/ai-reply-cli --config examples/smoke_companion.toml -c 小雪 "帮我画只猫"   # 图片落盘
target/debug/ai-reply-cli --config examples/smoke_companion.toml -c 小雪 "我们在一起吧"  # 关系/情绪演化
```

## QQ 机器人 / 本地 API / 部署

一个二进制多种运行方式：

```bash
cargo build --release
./target/release/ai-reply-cli                       # REPL（原行为）
./target/release/ai-reply-cli --qq-bind             # 扫码绑定 QQ 机器人（终端二维码/链接，凭据写入 data_dir/qq_credentials.json，0600）
./target/release/ai-reply-cli --wx-bind             # 扫码登录微信 ClawBot（iLink；凭据写入 data_dir/weixin/credentials.json，0600）
./target/release/ai-reply-cli --serve --config config.toml   # 全量服务：本地 API / 管理台 + QQ + 微信 + 手机备份
./target/release/ai-reply-cli --bridge              # stdio JSON 帧桥（给其它语言宿主）
```

- **凭证**：优先环境变量 `QQBOT_APP_ID` / `QQBOT_APP_SECRET`，其次 `data_dir/qq_credentials.json`（扫码绑定生成）。**密钥不要写进仓库 / 文档 / 日志**；`config.toml` 只放非敏感项（白名单、端口、显示策略等），见 `config.example.toml` 的 `[qq]` / `[server]` 段。
- **本地 API**（默认 `http://127.0.0.1:8893`，端口在 `[server].port`）：除 `/api/v1/health` 外都要 `Authorization: Bearer <token>`；token 在配置的 `token`，留空时首次启动生成到 `<data_dir>/server_token`（0600）。WS 用 `?token=` 订阅事件。接口表与事件见根目录 `doc/05-聊天机器人配置.md` 的「本地 HTTP / WebSocket API」一节。
- **私聊白名单**：`[qq].c2c_mode = "allowlist"`（默认，空名单拒绝所有人）时需把对方 openid 填进 `c2c_allow`；首次联调可临时 `c2c_mode = "open"`，收到消息后日志会打印被拒 sender 的前 8 位，或让对方发 `/whoami`。
- **群管理**：默认 `group_mode = "open"` + 必须 @bot；`group_admins = { "GROUP_OPENID" = ["MEMBER_OPENID"] }` 配管理员，管理员可用 `/mute` `/unmute` `/rule [群规]` `/new`，公开命令 `/help` `/status` `/whoami` `/bot-ping`。群聊与私聊都各自克隆模板角色（`qqBot` / `qqGroup`），会话 / 情绪 / 关系 / 记忆互相隔离。
- **图片 / 文件**：模型产出的 SVG 在发送前栅格化成 **JPG**（`image_resolution = "720p" | "1080p" | "2K" | "4K"`，默认 1080p；档位指**宽度** 720/1080/2560/3840，高度按 SVG 原比例换算，不补白边不裁剪；透明底压平白底；4K JPG 超过 5MB 自动降档）；模型把 SVG/HTML 源码误写进正文或 ```svg 围栏/JSON `text` 时也会被自动摘出来当图片发；`image[type=html]` 与 `file[]` 以文件形式发送（清名 + 扩展名白名单 + 大小上限）。
- **出站显示策略**：`strip_trailing_punctuation`（默认 true，去每条气泡末尾标点）与 `split_double_newline`（默认 true，双换行拆多条气泡）、`max_bubbles`（默认 4）；本地 API `GET/PATCH /api/v1/qq/config` 可热改，下一轮生效，不改库里的原文。
- **C2C 回复与输入态**：默认**完全生成后一次性发送**（`[qq].streaming = false`），同时先发 `msg_type=6`「正在输入」提示，QQ 移动端对流式中间帧存在静默丢帧且 `replace` 模式要求严格前缀续写，攒发更稳妥；可选 `[qq].streaming = true` 开启私聊流式（节流 ≥300ms、DONE 帧发全文、失败回退静态文本，群聊始终分片）。
- **网关会话**：`data_dir/qqbot_session.json` 保存 `session_id + last_seq`，重启后先 RESUME；收到 4006/4007 / op9 自动清空。
- **限流 / 风控暂存补发**：服务端限流时不丢回复，写入 `<data_dir>/outbox_qq.json` / `outbox_weixin.json` 后指数退避补发，重启自动续发；QQ 复用 `msg_id + msg_seq` 幂等，微信收到新入站消息自动刷新 `context_token` 并唤醒补发；永久错误（参数 / 鉴权 / 用户拒收 / 每日上限）不暂存。参数见 `config.example.toml` 的 `[outbox]`，状态查询看 `outbox_pending`。
### 微信 ClawBot（iLink）通道

- **登录**：手机微信需先开通 ClawBot（「设置 → 插件 → ClawBot」，iOS ≥ 8.0.70，安卓灰度中）。运行 `ai-reply-cli --wx-bind`，终端打印二维码，手机扫码；若手机显示数字验证码按提示输入；成功后凭据落 `data_dir/weixin/credentials.json`（0600），游标落 `data_dir/weixin/updates-buf.json`。
- **启动**：`--serve` 全量服务会自动启动微信通道，也可在管理台「机器人管理」扫码登录；环境变量 `WEIXIN_BOT_TOKEN` / `WEIXIN_BASE_URL` 可临时覆盖凭据与地址。
- **角色**：每个微信用户首次发消息时克隆模板角色 `wxBot` 为 `wxBot@<hash8>`，会话 / 记忆 / 关系 / 情绪隔离（与 QQ 克隆同理）。想让微信用户默认用某个已有角色的人格：`[weixin] default_character = "角色名"`（克隆源改为该角色，目录仍是 `wxBot@<hash8>`）；改模板/源角色只影响之后的新克隆。
- **协议**：纯 HTTP 长轮询（`getupdates` 35s）收消息，`sendmessage` 带入站 `context_token` 回发；文本按 `max_chunk`（默认 1500 字）分块，两次发送间隔 ≥ `send_interval_ms`（默认 2s）；`ret=-2` 限流与 `ret=0` 无 `message_id` 的下行静默丢弃都不原地硬重试，改由 `[outbox]` 暂存、等新入站刷新 token / 风控解除后补发。只支持单聊；语音用腾讯服务端转写（`voice_item.text`）；入站图片走 CDN 下载 + AES-128-ECB 解密（`image_item.aeskey` / `media.aes_key`）后交给视觉模型；回复图片/文件发送暂不支持（会在回复里明确说明已生成在本地）。

### 入站图片与文件识别（对齐手机端）

- **图片**：QQ / 微信用户发来的图片都会下载 → 落盘到实例 `attachments/` → 以 `data:image/...;base64,...` 作为当前轮 `image_url` 多模态内容发给模型（历史轮只保留 `[图片]` 占位，不重发图片）。
  - 当前模型服务不支持图片输入（带图请求返回 400）时自动**去掉图片重试一次**，并在用户文字后补一句「当前模型服务不支持图片输入，未能看到图片内容」，不会整轮报错。
  - 用户发来的图片路径记录在该条用户消息的 `attachments` 字段里（`session.json` / 本地 API `/conversations/{id}/messages` 可读到），消息记录里能看到用户发过的图。
  - 下载安全：仅 HTTPS（回环调试除外）、DNS 解析后拒绝内网/回环地址（SSRF 防护）、图片 ≤10MB、单轮最多 4 张。
- **文件（QQ 通道）**：入站文件 / 文档附件下载后按手机端 `FileTextExtractor` 口径本地抽取正文，追加到**当前轮**用户消息末尾（不落库、不进后续历史）：
  - 文本 / 代码（txt md csv json 代码等）：UTF-8 严格解，失败回退 GBK；`【文件: 名（大小）】…【文件到此结束】`；
  - docx：解 zip 读 `word/document.xml` 取 `<w:t>` 文本、段落换行；xlsx：共享字符串表 + 第一张工作表（列用 tab、行用换行、缺列补位）；
  - PDF：CLI 桌面端没有 Android `PdfRenderer`，改为抽 PDF 文本层（扫描件/加密文档会给出「没有可抽取文字层」说明）；
  - 单文件 ≤6000 字（超出截断并标注），单轮最多 3 个文件；格式不支持 / 下载失败会写一段说明给模型。
  - 微信通道 iLink 目前只接文字/图片/语音，文件消息暂按「格式暂不支持」回复。
- **命令**：`/new` `/stop` `/status` `/whoami` `/help`；白名单 `[weixin].allow_users`（空=不限制）。
- **本地 API**：`GET /api/v1/weixin/status`（连接状态、遮罩后的 bot_id、用户数、最近错误）；`/api/v1/health` 增加 `weixin_connected`。


### 浏览器管理台（含 QQ / 微信扫码登录）

`--serve` 起本地 API 后直接用浏览器打开 **`http://127.0.0.1:8893/`**（唯一入口，不再有单独登录页；旧地址 `/admin`、`/login`、`/qq`、`/weixin` 回落同一页面）。面向普通用户，左侧分组导航：总览、机器人管理、消息记录、角色与会话、限流待补发、插件管理、备份同步、服务设置、连接说明。页面只展示名称、状态、数量、时间与开关，不显示接口地址、后台标识、文件路径或错误码。

- **扫码登录直接做在「机器人管理」里**：切换 QQ 机器人 / 微信 ClawBot，点「扫码登录」生成二维码 → 手机扫码（微信需要时输入数字验证码）→ 自动轮询绑定并热启动通道；扫码完成后只显示「登录完成」，可「退出登录」或重新扫码。已有凭据时不会自动弹二维码。
- 相关接口：`POST /api/v1/qq/login/start[?force=1]`、`GET /api/v1/qq/login/status`、`POST /api/v1/qq/logout`；`POST /api/v1/weixin/login/start[?force=1]`、`GET /api/v1/weixin/login/status`、`POST /api/v1/weixin/login/verifycode`（`{"code":"123456"}`）、`POST /api/v1/weixin/logout`。
- 安全：默认回环绑定（`bind = 127.0.0.1`）时页面可直接打开，服务端把本机 token 以转义后的 JSON 注入 HTML（`window.__ADMIN_TOKEN__`），前端 TS 以 `Authorization: Bearer` 调 API；Host/Origin 同源校验照旧（防 DNS rebinding），API 本身仍要求 token。页面不显示 AppSecret / bot_token。
- 源码在 `cli/web/`（`admin.html` / `admin.css` / `admin.ts`），构建产物 `cli/web/dist/admin.js` / `admin.css` 入库，Rust `cli/src/api/admin_pages.rs` 编译期嵌入；改完前端后运行：
  ```bash
  python tools/build_cli.py --web-only   # 只重建 web 资源（TS→JS 用 Node 内置 stripTypeScriptTypes，无需 npm 包）
  python tools/build_cli.py --release    # 重建 web 资源并 cargo build --release --offline
  ```
- 管理台接口：`GET /api/v1/admin/overview`、`GET /api/v1/outbox`、`POST /api/v1/outbox/retry`、`POST /api/v1/outbox/{id}/retry`、`DELETE /api/v1/outbox`、`GET/PATCH /api/v1/server/settings`。
- 插件开关覆盖写 `data_dir/plugin_ui_overrides.json`，隐藏控制台偏好写 `data_dir/server_ui.json`，都不改 `config.toml`、重启保留。
- 终端方式仍保留：`--qq-bind` / `--wx-bind` 适合无浏览器环境或服务器 SSH；页面与终端写的是同一份凭据文件。

### OpenAI 兼容本地对话接口

OpenAI 兼容端点使用**独立端口**，默认 `http://<PC-IP>:8894`（`[openai].enabled` / `bind` / `port`，默认 `bind = "0.0.0.0"`、`port = 8894`），和管理 API / 管理台 `8893`（`[server].port`）互斥；手机端「AI 服务」的 Base URL 直接填 `http://<PC-IP>:8894`，客户端会自动补 `/chat/completions`，**不要加 `/v1`**，Bearer token 填 `[server].token` 或 `<data_dir>/server_token`。该端口只暴露 `POST /chat/completions`，不暴露管理台、角色、WebSocket 等管理路由；启动时会校验与管理 API 端口不相同。

管理 API 侧仍保留 `POST /api/v1/chat/completions`（别名 `/v1/chat/completions`），与独立端口共用同一个 `CompanionService` 和鉴权 / Host 校验：

- 只取 `messages` 中最后一条 `user` 的文本或 `data:image/...;base64,...` 图片作为当前轮，忽略调用方传入的 `system` 与历史 `assistant`，避免污染本地人格和记忆；可选 `character` 指定本地角色。
- `stream = false` 返回标准 `chat.completion`；`stream = true` 返回 SSE `chat.completion.chunk` 增量与 `[DONE]`；思维链放在 `choices[0].message.reasoning_content`，`content` 只保留干净正文。
- 错误文本会过滤密钥，不回显上游 API Key；调用方仍需 `Authorization: Bearer <token>`。

### Linux 常驻（systemd）

```ini
# /etc/systemd/system/ai-companion.service
[Unit]
Description=AiCompanion (QQ bot + local API)
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
WorkingDirectory=/opt/ai-companion
# 文件内容：QQBOT_APP_ID=... / QQBOT_APP_SECRET=...（chmod 600，不进仓库）
EnvironmentFile=/etc/ai-companion/qqbot.env
ExecStart=/opt/ai-companion/ai-reply-cli --serve --config /opt/ai-companion/config.toml
Restart=always
RestartSec=3

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload && sudo systemctl enable --now ai-companion
journalctl -u ai-companion -f
```

Windows 可用「任务计划程序」开机启动（触发器：系统启动；操作：`target\release\ai-reply-cli.exe --serve --config config.toml`，勾选「不管用户是否登录都运行」）或 NSSM 注册为服务。系统环境变量 `QQBOT_APP_ID` / `QQBOT_APP_SECRET` 在服务/计划任务里同样生效。

## 适用边界与免责条款

用户协议、禁止用途与免责条款统一见根目录 [LEGAL.md](../LEGAL.md)，同样适用于 CLI（含 QQ 机器人、微信 ClawBot、本地 API、手机备份接收与导出文件）及其修改版 / 衍生版本。

## License

MIT
