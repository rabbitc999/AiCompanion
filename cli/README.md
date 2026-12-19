# ai-reply-cli

一个 **Rust 主体 + Lua 插件** 的命令行 **AI 伴侣**。走 OpenAI 兼容协议，单聊功能从手机端 `ai-companion` **完整移植**：人格标签/数值/回复风格、好感度/关系/情绪/聊天记忆，提示词与手机端逐字一致；SVG/HTML 图片直接落到对应聊天的 `images/` 目录。能力靠 Lua 插件扩展，与手机端插件同一份协议。

本目录已合并进 `ai-companion/cli`。**插件默认读项目根 `plugins/`（源码真相源）**，与手机端共用同一份源码。手机端 `app/src/main/assets/plugins/` 是构建产物；CLI 一律读 `plugins/` 源码，不依赖构建产物是否生成。两端引擎同为 mlua vendored Lua 5.4，字节码格式一致。

```
小雪> 你好呀
嗯，我在听。你好呀

小雪> 帮我画只猫
给你画了一只小猫～
[已保存 1 张图片]          ← .data/characters/小雪/images/20261216-204219-0.svg

小雪> 我们在一起吧，我喜欢你
好呀，我也愿意。
  · 关系：关系改为「情侣」；好感度 +20 → 50  ｜  心情：高兴
```

## 特性

- **单聊完整移植**：人格四类标签 + 五个强度滑块、11 种关系（含自定义）、好感度/稳定度、二维情绪（惰性衰减 + 评价 + 沉默）、滚动聊天记忆——全部与手机端同一套 schema 和口径。
- **提示词一致**：`prompts/*.tmpl` 直接从手机端复制，编译期嵌进二进制；稳定区/动态区分离、`<system-reminder>` 快照、时间块、按轮压缩，行为与手机端 `DshContext`（DSH）逐条对齐。
- **图片落盘**：模型 JSON `image` 数组里的 svg/html 自动保存到该角色的 `images/` 目录，正文只留占位，源码不进上下文。
- **JSON Output 协议**：模型按手机端 `{text,silent,image,file,relation,mood}` 格式回复；带容错（围栏/前后解释/截断/非法转义）。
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
plugin_paths = ["plugins"]
```

从别的目录启动时可用环境变量整体覆盖（逗号分隔）：
`AI_REPLY_PLUGIN_PATHS="D:/Desktop/Workspace/ai-companion/plugins"`。

`/plugins` 能看到 `gomoku` / `xiangqi` / `rps`；直接对角色说「想玩石头剪刀布」「下五子棋」「下象棋」，模型会调对应工具开局，棋盘 SVG 保存在 `.data/characters/<角色>/images/`。不玩时说「不玩了 / 停」即可回到 idle，普通聊天里的「石头」不会被误判成出拳。

## 单聊命令（REPL 里输入，`/help` 看全表）

| 命令 | 作用 |
| --- | --- |
| `/new <名字>` / `/use <名字>` / `/list` / `/del <名字>` | 角色管理 |
| `/show` | 查看当前角色的人格/关系/数值 |
| `/tag <类别> +标签` / `-标签` | 增删标签（style/dynamics/emotion/expression），`/tags` 看可选 |
| `/slider <名称> <0-100>` | 设置性格强度（主动程度/黏人程度/毒舌程度…） |
| `/mbti [类型]` | 人格类型：16 型 / `无` / 自定义文字（如 `3w5`、`INTP 5w4`）；无参列出候选与当前值 |
| `/note <文本>` / `/roleplay <文本>` | 补充设定 / 文字扮演资料（空=清除） |
| `/gender self\|other <男\|女\|自定义:…\|秘密>` | 角色/对方性别 |
| `/relation <类型> [自定义文字]` | 关系（LOVER/BESTIE/BRO/…/CUSTOM） |
| `/aff <数值>` / `/stable <数值>` | 直接设好感度(-100..100) / 稳定度(0..100) |
| `/lock on\|off` / `/ai-kind on\|off` | 锁定关系 / 是否允许 AI 改关系类型 |
| `/mood` | 查看当前心情与情绪状态 |
| `/summary [show\|edit]` | 查看/改写聊天记忆 |
| `/images` | 列出已保存的图片 |
| `/set <mood\|silence\|summary\|voice> <on\|off>` | 全局开关 |
| `/plugins` `/model <名字>` `/tokens` `/settings` `/clear` `/exit` | 其它 |

## 数据存哪

`app.data_dir`（默认 `.data`）下，一个角色一个目录：

```
.data/characters/小雪/
├── profile.json           # name + personality（与手机端 CompanionEntity 同 schema）
├── session.json           # 消息 + summary + summary_cursor
├── mood_events.json       # append-only 情绪事件
├── relation_history.json  # 好感度变化曲线
└── images/                # svg/html 图片（按消息落盘）
.data/settings.json        # 昵称/性别/锁定/开关/自定义标签目录
```

角色档案用的是手机端同一套 `personalityJson` schema（`relationKind`/`affinity`/`styles`/`sliders`/`mbti`/…），可以对照手机端备份理解，也方便迁移。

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

### 手机备份同步（`--sync`）

给手机 App「数据中心 → 备份到电脑 / 从电脑加载最新备份」用的局域网 TCP 服务端，已焊进 CLI，不需要再单独跑一个二进制：

```bash
ai-reply-cli --sync                                  # 默认监听 0.0.0.0:28302，备份落在 ./backups
ai-reply-cli --sync --port 28302 --dir D:/backups    # 也可命令行覆盖
```

也可在 `config.toml` 的 `[sync]` 段配置 `bind` / `port` / `dir`（命令行优先）。启动后：

1. 手机和电脑连同一 Wi-Fi；在 App 数据中心填电脑的**局域网 IPv4**（如 `192.168.1.5`，不是 `127.0.0.1`）+ 端口 `28302`。
2. 点「备份到电脑」上传加密 `.bak`，或点「从电脑加载最新备份」拉取目录里修改时间最新的一份。

服务端只经手已加密的 `.bak`，不接触聊天明文、也不需要备份密码（密码只在手机端解密时输入）。协议是一行文本头 + 原始字节：`UPLOAD\t<大小>\t<文件名>\n` / `DOWNLOAD\n`，响应 `OK\t…` 或 `ERR\t<原因>`。上传先写 `.incoming.tmp` 再原子改名，文件名强制 `.bak` 后缀且同名自动加 `_2`，单文件上限 4 GB。**无登录、无 TLS，只适合可信局域网，别把端口暴露到公网**；Windows 首次运行需在防火墙放行该端口。

### 手机端桥接能力的 PC 降级（`[host]`）

手机端由 Android bridge 提供的能力，CLI 用配置替代：

- **位置**：PC 没有 GPS，直接在 `[host]` 填 `latitude` / `longitude` / `location_description`（0/0 = 未配置）。`location-weather`、`navigation-service` 地铁工具的 `@me` 都读它。
- **密钥**：不走 Keystore。在 `[host.secrets]` 写「密钥名 = 环境变量名」，插件 `host_secret_get("amap_key")` 读对应环境变量（如 `AI_REPLY_SECRET_AMAP_KEY`）。未配置时工具返回「尚未配置」提示。
- **联网搜索**：`web-search` 用 Bing 公共 HTML 端点，无需 Key；失败时返回结构化错误交给模型兜底。
- **打开地图 App**：`host_open_uri` 按 manifest 白名单用系统默认程序打开 `amapuri://` 等 scheme。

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

88 项单测覆盖：配置解析与校验、手机备份同步服务（文件名清洗 / 同名去重 / 最新备份选择）、OpenAI 协议序列化、SSE/工具调用解析、**模板引擎（变量/if/for/include）**、**人格/关系编解码、好感度封顶转稳定度、升格降格与冷静期、自定义关系保护**、**情绪衰减/档位/评价兜底/沉默判定**、**JSON 回复解析（围栏/截断/容错/连发拆分）**、**DSH 上下文（完整轮/按轮压缩/动态快照）**、**滚动摘要（shouldRoll/sanitize/transcript）**、**角色/会话/图片持久化**、会话裁剪、manifest 解析、JSON 模块、域名白名单、权限门控、路径逃逸防护、on_prompt 兼容。

端到端冒烟（本地 mock，不联网）：

```bash
python examples/mock_companion.py 127.0.0.1 18081 &
target/debug/ai-reply-cli --config examples/smoke_companion.toml --new 小雪 --character 小雪 "你好"
target/debug/ai-reply-cli --config examples/smoke_companion.toml -c 小雪 "帮我画只猫"   # 图片落盘
target/debug/ai-reply-cli --config examples/smoke_companion.toml -c 小雪 "我们在一起吧"  # 关系/情绪演化
```

## License

MIT
