# 插件 API 参考

面向**直接写插件的人**：照着本文就能从零做出一个能加载、能调用的插件。概念与架构见 [03-插件开发](03-插件开发.md)，用户怎么开关插件见 [01-使用指南](01-使用指南.md) 第 9 节。

本文只讲两件事：

- **入口**：宿主在什么时候、用什么参数调用你的 Lua 函数；
- **出口**：你的 Lua 能调用哪些 `host_*` 能力、参数和返回值是什么。

所有跨边界数据**一律是 JSON 字符串**——JNI 不传 Map / table / 函数，Lua 侧用注入的 `json` 模块自己解包。这是理解下面全部签名的前提。

---

## 0. 三分钟最小插件

一个目录 + 两个文件即可加载。内置插件源码放在项目根 `plugins/<id>/`，改完跑 `python tools/build_plugins.py debug|release` 同步到 `app/src/main/assets/plugins/`（构建产物）；用户插件打包成 zip 后，在插件页点右上角「导入」，填 zip 直链自动下载安装，或选本地文件，重启 App 后在插件列表打开它。

```text
my-plugin/
  manifest.json   必需：声明能力
  main.lua        必需：入口脚本
```

`manifest.json`（提示词增强型）：

```json
{
  "id": "my-plugin",
  "name": "我的插件",
  "authorId": "rabbitc",
  "version": "1.0.0",
  "kind": ["prompt"],
  "hooks": ["on_prompt"],
  "entry": "main.lua",
  "settings": [
    { "key": "enabled", "type": "bool", "default": "true", "label": "启用" }
  ]
}
```

`main.lua`：

```lua
function on_prompt(ctx_json)
  local ctx = json.decode(ctx_json or '{}')
  if host_setting('enabled') ~= 'true' then
    return json.encode({ inject_skill = false, fragment = '' })
  end
  return json.encode({
    inject_skill = true,
    fragment = '用户当前在聊「' .. tostring(ctx.text or '') .. '」，请用简短口吻回应。'
  })
end
```

工具型插件把 `kind` 改成 `["tool"]`，`hooks` 改成 `[]`，并实现 `specs()` + `handle_tool()`（见 §2.2）。

**纯静态规则不必写 `on_prompt`**：manifest 里加 `promptText` 字段写一段文本，宿主拼提示词时直接注入，
`main.lua` 留空即可。适合「你有能力真正完成下面的事」这类固定声明。与 `on_prompt` 并存时声明式在前、
Lua 片段在后；`inject_skill` 只由 `on_prompt` 决定。可下载的完整示例：
`https://github.com/rabbitc999/AiCompanion/releases/download/v1.4.1/capability-guide-1.0.0.zip`
（源码 `examples/capability-guide/`）。

---

## 1. 加载流程（入口是怎么被找到的）

理解顺序，才知道"我写的函数什么时候会被调用"：

```text
App 启动
  → PluginManager.start()
      → 展开 app/src/main/assets/plugins/（构建产物）到 filesDir/builtin_plugins/
      → scan()：读 manifest.json，校验 id / entry / timer 间隔等
      → enable(id)（仅上次开启过的插件）：
          建 LuaState → openSafeLibs() → 设 30s 预算
          → 注入 json 模块 + require 加载器
          → 按权限注册 host_* 函数（HostApi.register）
          → 载入 manifest.entry（debug=main.lua 源码 / release=main.luac 字节码）
          → detectHooks(HOOK_NAMES)：探测 8 个事件钩子是否存在
          → 调 on_load(ctx)
          → refreshTools()：调 spec()/specs() 注册工具
  → 运行期：事件钩子 / 工具函数按需调用
```

关键点：

- **默认只启用 `web-search` 与 `navigation-service`**：其余插件用户不打开就不建 LuaState，你的脚本一行都不会跑。
- **事件钩子要预探测**：只有 `HOOK_NAMES` 里的 8 个函数会被 `getGlobal` 探测并缓存；没导出的钩子不会被调用，也不报错。
- **工具函数不探测**：`spec()` / `specs()` / `handle()` / `handle_tool()` 由框架直接按名调用，不需要写进 `manifest.hooks`，但**必须声明 `kind: ["tool"]`** 才会注册。
- **失败隔离**：单个钩子抛异常 → 记审计 + 连续失败计数，满 5 次自动禁用该插件，不影响聊天主流程。

---

## 2. 入口：宿主调用 Lua 的函数

### 2.1 事件钩子（`HOOK_NAMES`，需写进 `manifest.hooks`）

宿主探测这 8 个全局函数是否存在；存在才在对应时机调用。参数里的 `ctx` 都是 **JSON 字符串**，返回值按表中契约（也是 JSON 字符串）。

| 钩子 | 签名 | 触发时机 | 返回值 |
|:---|:---|:---|:---|
| `on_load` | `on_load(ctx)` | 插件启用完成时（一次） | 忽略 |
| `on_prompt` | `on_prompt(ctx)` | 组装单聊上下文时 | `{inject_skill, fragment}` |
| `on_before_send` | `on_before_send(ctx)` | 用户点发送前 | `{action, text?}` |
| `on_after_receive` | `on_after_receive(ctx)` | AI 回复落库后 | 忽略（仅通知） |
| `on_command` | `on_command(cmd, args)` | 输入框输入 `/xxx` | `{action, ...}` |
| `on_timer` | `on_timer(id)` | 定时器到点 | `{action, ...}` |
| `on_settings_changed` | `on_settings_changed(key, value)` | 用户在设置页改了配置项 | 忽略 |

各钩子的 `ctx` / 入参实际字段（由宿主构造，插件只能读）：

| 钩子 | 入参内容 | 示例 |
|:---|:---|:---|
| `on_load` | `ctx.plugin_id`、`ctx.enabled` | `{"plugin_id":"my-plugin","enabled":true}` |
| `on_prompt` | `ctx.role`（角色名）、`ctx.conversation_id`（会话 id）、`ctx.text`（当前输入，截断 200 字） | `{"role":"小雪","conversation_id":12,"text":"今天去哪"}` |
| `on_before_send` | `ctx.text`（待发送原文） | `{"text":"帮我查一下"}` |
| `on_after_receive` | 宿主透传的 ctx（当前无内置调用点，预留） | — |
| `on_command` | `cmd` 是命令名字符串（不含 `/`）；`args` 是 JSON 字符串 `{"args":"后面的参数"}` | `on_command("当前位置", '{"args":"刷新"}')` |
| `on_timer` | `id` 是 manifest 里声明的 `timer.id` 字符串 | `on_timer("daily")` |
| `on_settings_changed` | `key` 配置项 key；`value` 新值（secret 类型是 `ks:` 密文引用） | `on_settings_changed("style", "傲娇")` |

**`on_prompt` 返回值**（`PluginPromptFragment`，必须是 `{ ... }` 开头的 JSON）：

```json
{ "inject_skill": true, "fragment": "注入到动态区的文字" }
```

- `inject_skill: true` → 同时把 manifest 指定的 `SKILL.md` 全文注入；`false` → 只注入 `fragment`。
- `fragment` 为空字符串表示不追加内容。
- 多个插件的片段按插件 id 排序拼接；**只进动态区，不进稳定 system**（改开关不会打穿缓存前缀）。
- 不注入时直接返回 `{"inject_skill":false,"fragment":""}`。

**`on_before_send` 返回值**（`PluginAction`）：改写/取消本次发送。

```json
{ "action": "cancel" }
{ "action": "send_message", "text": "改写后的文本" }
```

- `action = "cancel"` → 取消发送；
- 其他合法 action → 取 `text` 字段作为实际发送文本，`text` 为空则放行原文。

**`on_command` / `on_timer` 返回值**（`PluginAction`）：

```json
{ "action": "notify", "message": "给用户看的提示" }
```

`action` 白名单（不在名单内的值被忽略并记审计）：

| action | 含义 | 消费字段 |
|:---|:---|:---|
| `send_message` | 发一条消息 | `text` |
| `inject_prompt` | 注入提示词 | — |
| `open_url` | 打开网页（仅 http/https） | `url` |
| `launch_app` | 拉起 App | `package` |
| `notify` | Toast 提示 | `message` |
| `none` | 什么都不做 | — |
| `cancel` | 取消（`on_before_send` 专用） | — |

注意：`on_command` 一旦有插件返回动作，**命令本身不落库、不发给模型**；多个插件按 id 排序，取第一个给出合法动作的。

### 2.2 工具函数（`kind: ["tool"]`）

框架调用顺序（兼容新旧两套协议，均支持）：

```text
声明：优先 specs()（返回数组，一个插件可导出多个工具），否则退回 spec()（单个对象）
执行：优先 handle_tool(name, args_json)，否则退回 handle(args_json)
```

**`specs()`** — 返回工具声明数组 JSON 字符串。每项是一个 `ToolSpec`：

```lua
function specs()
  return json.encode({
    {
      name = 'my_tool',
      brief = '一句话短说明，进稳定区目录',
      description = '给模型看的完整说明：什么时候用、怎么用',
      parameters = { type = 'object', properties = {
        query = { type = 'string', description = '查询内容' }
      }, required = { 'query' } }
    }
  })
end
```

| 字段 | 类型 | 说明 |
|:---|:---|:---|
| `name` | string | 工具名，必填；缺失则该条被跳过 |
| `description` | string | 完整说明，模型在加载 SKILL 时看 |
| `brief` | string | 稳定区短目录用的一句话；空则取 `description` 首句（截 48 字） |
| `parameters` | object | JSON Schema（`type/properties/required`）；缺省按 `{"type":"object"}` |

单工具插件可只写 `spec()` 返回单个对象（不套数组）。

**`handle_tool(name, args_json)`** — 按工具名分发；`args_json` 是模型给的参数 JSON 字符串。返回**结果信封** JSON 字符串：

```lua
function handle_tool(name, args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end
  if name == 'my_tool' then
    return json.encode({
      ok = true,
      tool = name,
      data = { result = '...' },
      content = '给模型读的文本',
      direct_reply = { text = '直接给用户看的正文' }
    })
  end
  return json.encode({ ok = false, error = '未知工具：' .. tostring(name) })
end
```

结果信封字段：

| 字段 | 类型 | 说明 |
|:---|:---|:---|
| `ok` | bool | **决定气泡成功/失败**：`false` 时工具气泡显示失败，且 `direct_reply` 失效 |
| `content` | string | 回填给模型的结果文本；模型基于它生成最终回复 |
| `direct_reply` | object | 可选，直接上屏、不回传 AI（见下） |
| `data` / 其他 | any | 自定义字段，随结果一起回填，方便模型读结构化数据 |

`direct_reply`（`ok=true` 时生效）可任意组合四种内容：

```json
{
  "ok": true,
  "direct_reply": {
    "text": "正文",
    "html": "<section>...</section>",
    "svg": "<svg ...>...</svg>",
    "files": [{ "name": "结果.csv", "content": "..." }]
  }
}
```

- `text` / `html` / `svg` / `files` 至少有一个非空才生效；只认正文的场合会把 html/svg 转成代码块、文件转成占位。
- 总长度上限 64,000 字符。

**`handle(args_json)`** — 老协议单工具入口，`handle_tool` 不存在时回退到它。新插件建议两个都写：内置 `navigation-service` 的 `handle` 保留 `amap_route` 老契约，`handle_tool` 再按工具名分发全部三个工具。

### 2.3 聊天入口启动参数（`ui[].launch`）

manifest 声明 `ui:[{"point":"chat_more","label":"骰子","icon":"icon.svg","launch":{...}}]` 后，插件出现在聊天「+」更多面板。点入口的行为由 `launch` 决定：

- **画布模式**（交互选择页）：`launch` 带 `tool` / `args` / `title`，宿主打开插件画布页并按 `args` dispatch 工具。工具产出 `direct_reply.svg` + `panel.buttons` / `panel.components`，画布页铺成原生按钮 / 表单，点击回传参数给同一工具，不经模型。`panel.buttons` 字段：`id` / `label` / `action`（缺省回传 `{"action":...}`）/ `args`（自定义回传 JSON 字符串）/ `icon`（SVG path 的 `d` 数据）/ `style`（`primary` / `danger` / `normal`）/ `exit`。另有 `panel.record`（bool，缺省 false）：由插件声明终局画布是否落进会话——缺省 false 时画布页与聊天页都不落库（棋盘 / 战况不泄漏到对话，棋类用这个），要保留结果的工具显式声明 `true`。
- **直接执行模式**（无需选择）：`launch` 只带 `tool` / `args`、不带交互面板时，宿主直接 dispatch 一次工具，把 `direct_reply` 作为一条助手消息落库上屏（如每日运势）。**不需要用户先选任何东西**。
- 未声明 `launch` 的入口回退到插件详情页（名称 / 权限 / 卸载）。

声明式 UI 面板（`render_ui` / `on_ui_action` / `PluginUiActivity`）已删除，交互式界面统一走画布页的 `panel` 协议。

---

## 3. 出口：Lua 调用宿主的 `host_*` API

### 3.1 命名与调用约定

- 实际注册到 Lua 全局表的名字是**下划线形式**（如 `host_read_asset`）；文档里写的 `host.xxx` 只是记号。
- 传参只接受**标量 / JSON 字符串**；跨边界不要传 table、函数、userdata。
- **按权限注册**：manifest 没声明的权限，对应函数**根本不存在**，调用即 `attempt to call a nil value`。稳妥写法先判类型：`if type(host_location) == 'function' then ... end`。
- 所有调用都在插件专用后台线程执行，30 秒墙钟预算；宿主函数不做阻塞 UI 的操作。

### 3.2 JSON 模块（`json`，无权限要求）

注入的纯 Lua 模块，处理上下文解包与结果打包。

| 函数 | 说明 |
|:---|:---|
| `json.decode(str)` | JSON 字符串 → Lua table；解析失败抛 Lua error，建议 `pcall` |
| `json.encode(v)` | Lua table / 标量 → JSON 字符串；不支持函数/userdata |
| `json.object()` | 返回空对象标记；用来区分 `{}` 和 `[]`（空表默认编码成 `[]`） |
| `json.null` | null 哨兵值 |

```lua
local ok, args = pcall(json.decode, args_json or '{}')
if not ok or type(args) ~= 'table' then return json.encode({ok=false, error='参数非法'}) end
local empty_obj = json.encode(json.object())  -- '{}' 而不是 '[]'
```

> `host_json_encode` / `host_json_decode` 也存在，但它们是**把 JSON 字符串规范化**（解析后回写字符串），并不会返回 Lua table。要在 Lua 里读字段请用 `json.decode`。

### 3.3 日志与调试（无权限要求）

| 函数 | 说明 |
|:---|:---|
| `host_log(...)` | 多参数空格拼接写审计日志；首参是 `debug/info/warn/error` 时按级别记 |
| `host_debug(...)` / `host_info(...)` / `host_warn(...)` / `host_error(...)` | 直接按级别记 |
| `host_now()` | 当前 UTC 时间 ISO 字符串 |
| `host_millis()` | 毫秒时间戳字符串（限流 / 缓存 TTL 用） |
| `host_today()` | 设备本地日期 `YYYY-MM-DD` |
| `host_time()` | 设备本地时间 `HH:mm:ss` |

```lua
host_info('正在查询', city)          -- [my-plugin][INFO] 正在查询 上海
host_error('接口失败', tostring(code))
```

日志正文截断 320 字、审计页每行上限 400 字、只留最近 300 行。**绝不要把 secret / HTTP body 打进日志**。

### 3.4 设置与存储

| 函数 | 权限 | 参数 | 返回 |
|:---|:---|:---|:---|
| `host_setting(key)` | 无 | 配置项 key | 值字符串（未配置返回空串；secret 项返回 `ks:` 引用，取明文用 `host_secret_get`） |
| `host_kv_get(key)` | `storage` | 插件私有 key | 值字符串 |
| `host_kv_set(key, value)` | `storage` | key / 值 | 无；值截断 8,000 字 |
| `host_secret_get(key)` | `secret` | 配置项 key | 解密后的明文（失败返回空串） |
| `host_secret_set(key, value)` | `secret` | key / 明文 | 无；明文经 Keystore 加密后落库 |
| `host_secret_has(key)` | `secret` | key | boolean |

```lua
local function setting(key, fallback)
  local v = host_setting(key)
  return (v == '' or v == nil) and (fallback or '') or v
end
local api_key = type(host_secret_get) == 'function' and host_secret_get('api_key') or ''
```

secret 明文只存在于 Lua 栈与 Vault 中，落库的是 `ks:` 密文引用；卸载时框架会清理 Keystore 引用。

### 3.5 包内资源与跨插件模块

| 函数 | 权限 | 参数 | 返回 |
|:---|:---|:---|:---|
| `host_read_asset(rel)` | 无（天然限本包） | 相对本插件目录的路径 | 文件 UTF-8 文本；拒绝对返回 nil |
| `host_read_module(provider, rel)` | 需 `moduleDependencies` 声明 | 提供方 id / 模块相对路径 | 模块源码；未声明或越界返回 nil |

`require(name)` 已被覆盖：本包 `a.b` → `a/b.lua` 或 `a/b/init.lua`（带缓存）；跨包 `require('provider:modules.name')` 需要在 manifest 里声明 `moduleDependencies`，且只能读白名单路径。共享代码**不共享数据**：模块运行在调用方 LuaState，读到的是调用方的设置与密钥。

`host_read_asset` 有路径逃逸检查：`..`、绝对路径、盘符、符号链接一律拒绝；单文件上限 256KB。大数据（如城市地铁表）要按文件切分。

### 3.6 网络

| 函数 | 权限 | 说明 |
|:---|:---|:---|
| `host_http(req_json)` | `network:<域名>` | 发起 HTTP 请求，返回信封 JSON 字符串 |
| `host_web_search(req_json)` | `system:web_search`（仅内置插件） | 联网搜索，返回 `{ok, results[], ...}` |

**`host_http` 请求 JSON**：

```lua
local raw = host_http(json.encode({
  url = 'https://api.example.com/v1?q=...',   -- 必需，须 http/https
  method = 'GET',                              -- 可选，默认 GET
  body = '{"a":1}',                            -- 可选，有 body 时按 JSON 提交
  headers = { ['User-Agent'] = 'MyPlugin/1.0' }-- 可选，仅放行 UA/Accept-Language/Accept
}))
local ok, env = pcall(json.decode, raw)
-- env = { ok=true/false, status=200, body="响应文本" }；失败时 {ok=false, error="原因"}
```

限制与门控：

- `network:` 权限按域名白名单匹配，支持精确域名与 `*.example.com` 后缀；未授权域名直接拒绝并记审计。
- 请求头**只放行** `User-Agent` / `Accept-Language` / `Accept`，禁止 `Authorization` / `Host` / `Cookie`。
- 超时 20 秒；响应体 ≤256KB、截断 32,000 字；**每次事件分发最多 3 次 HTTP**。
- 不允许重定向（跟随跳转被关闭）。

**`host_web_search` 请求 JSON**：`{query, backend, api_key, deepseek_key, limit}`；`backend` 取 `deepseek`/`bing`/`tavily`/`auto`，`limit` 1–8。执行层会再校验插件确实来自内置目录——用户插件即使伪造清单声明也拿不到该能力（返回 `{"ok":false,"error":"仅内置插件可用"}`）。内置 web-search 插件就是它的薄封装。

### 3.7 位置与跳转

| 函数 | 权限 | 返回 |
|:---|:---|:---|
| `host_location()` | `location` | 位置描述字符串；未开启/过期返回空串 |
| `host_location_json()` | `location` | 结构化快照 JSON：`{has_location, description, lat, lon, city, ...}` |
| `host_open_url(url)` | `open_url` | boolean；仅 http/https |
| `host_launch_app(pkg)` | `launch_app` | boolean；包名限定 `[a-zA-Z0-9._]+` |
| `host_open_uri(uri)` | `open_uri:<scheme>` | boolean；自定义 scheme（如 `amapuri`）按 manifest 白名单放行 |

位置来自 App 缓存，不是实时定位；需要新位置由宿主侧触发刷新。权限映射：manifest 声明 `location` 后，工具 dispatch 前宿主会弹 Android 定位权限框（后台 Worker 无前台页面时直接判无权限）。

---

## 4. manifest 字段速查

| 字段 | 默认 | 说明 |
|:---|:---|:---|
| `id` | 必填 | `[a-zA-Z0-9._-]+`；同名不同作者用 `authorId.id` 命名空间并存 |
| `name` / `author` / `authorId` | — | 展示名 / 作者 / 命名空间（默认 `rabbitc`） |
| `version` / `minAppVersion` / `apiVersion` | `1.0.0` / `""` / `1` | 版本信息与 API 级别 |
| `kind` | `["tool"]` | `prompt`（提示词增强）/ `tool`（工具调用），可同时声明 |
| `hooks` | `[]` | 声明要探测的事件钩子（§2.1 的 8 个） |
| `commands` / `tools` / `timers` | `[]` | `/` 命令 / 工具名 / 定时器（`interval_minutes >= 15`） |
| `ui` | `[]` | 聊天入口扩展点声明 `[{point,label,icon,launch?}]`（见 §2.3） |
| `moduleDependencies` | `[]` | 跨插件模块白名单 `[{plugin, modules:["modules/x.lua"]}]` |
| `permissions` | `[]` | 见 §5 |
| `settings` | `[]` | 设置项，支持 `section`/`group` 两级分组 |
| `skill` / `readme` | `""` / `README.md` | SKILL.md 路径 / 详情页介绍页 |
| `entry` | `main.lua` | 入口脚本（`.lua` 或 `.luac`） |

**设置项类型**：`bool` / `secret` / `image` / `text` / `number` / `int` / `date` / `dateTime` / `time` / `choice` / `enum`。`choice` 的 `options` 支持 `显示文本|存储值`，`multiple: true` 时多选、值用英文逗号连接。`image` 选图后宿主复制进 filesDir，绝不存 `content://`。

---

## 5. 权限清单

| 权限写法 | 开放的能力 |
|:---|:---|
| `storage` | `host_kv_get` / `host_kv_set` |
| `secret` | `host_secret_get` / `host_secret_set` / `host_secret_has` |
| `network:<域名>` | `host_http`（域名白名单，可写 `*.example.com`） |
| `system:web_search` | `host_web_search`（**仅内置插件生效**） |
| `location` | `host_location` / `host_location_json` |
| `open_url` | `host_open_url` |
| `launch_app` | `host_launch_app` |
| `open_uri:<scheme>` | `host_open_uri`（自定义 scheme 白名单） |

门控分三层：① manifest 声明 + 安装时用户确认 → ② 每次调用复查（域名/路径/scheme）→ ③ Android 运行时权限由宿主统一持有，插件不接触 `Context`。

---

## 6. 限制一览（硬上限）

| 项 | 上限 |
|:---|:---|
| 单插件执行预算 | 30 秒（墙钟 + 指令计数，死循环会被中断） |
| 启用插件数 | 512 |
| 连续失败自动停用 | 5 次 |
| 工具返回结果 | 64,000 字符 |
| KV 单值 | 8,000 字 |
| `host_read_asset` 单文件 | 256KB |
| HTTP | 每轮 3 次、响应 ≤256KB / 截断 32,000 字、超时 20 秒 |
| SKILL.md | 2,000 字 |
| README.md | 12,000 字 |
| UI 节点 | 40 个、文本 200 字、payload 500 字 |
| 日志 | 正文 320 字 / 行、保留 300 行 |

---

## 7. 从内置插件抄模板

以下内置插件都是可运行范例，源码在项目根 `plugins/<id>/`（assets 同名目录是构建产物）：

| 想学什么 | 看哪个 |
|:---|:---|
| `on_prompt` 条件注入 + 读包内文件 + 读设置 | `language-boost/main.lua` |
| 单工具 `spec()` + `handle()` + `direct_reply` 表格 | `table-view/main.lua` |
| 多工具 `specs()` + `handle_tool()` + `require` 模块 + 离线数据 + 图算法 | `navigation-service/main.lua` + `modules/` |
| 薄桥接系统能力 `host_web_search` | `web-search/main.lua` |

每个插件的 manifest.json / SKILL.md 一并对照看：manifest 决定"能做什么"，SKILL.md 决定"模型怎么用"。

---

## 8. 调试

```bash
# lua54 解释器 + 全部内置插件冒烟（无需模拟器，缺解释器自动 cargo build）
python tools/test_lua_stack.py plugins
# 单插件冒烟：用 host_* 桩跑 spec / handle / on_prompt
tools/lua_plugin_smoke.py --sample='{"query":"天气"}'
# 真机探测：debug 包专属，跑一次 on_prompt 把片段打到 logcat
# tools/device_test.py 封装了 adb 跳转 / DEBUG_PLUGIN_PROBE
```

排查顺序建议：① `manifest.json` 是否被 `scan()` 拒绝（审计日志有 `manifest invalid`）→ ② 插件是否真的 enable（`host_log` 是否出现）→ ③ 钩子名是否写进 `hooks` 且全局函数已导出 → ④ `host_*` 调用是否因权限未声明而 nil → ⑤ 返回值是否是合法 JSON 字符串。审计日志在设置 → 插件页可看。

---

## 9. 常见坑

- **跨边界传 table 给宿主函数**：JNI 不支持 Map，Lua table 回 Java 只取数组部分；一律先 `json.encode`。
- **忘了 `pcall(json.decode, ...)`**：非法 JSON 会直接抛错中断钩子，记一次失败，满 5 次自动禁用。
- **把 secret 值写进日志 / 结果正文**：审计页与聊天都会留痕，取明文只能用 `host_secret_get` 且不要外泄。
- **用 `{}` 却期望空对象**：`json.encode({})` 得到 `[]`，空对象要用 `json.object()`。
- **SKILL 写进稳定 system**：必须用 `on_prompt` 的 `fragment` 或工具类 SKILL 通道，用户改开关才不会打穿缓存前缀。
- **工具失败却返回 `ok=true`**：`ok` 字段直接决定气泡成败与 `direct_reply` 是否生效，业务失败务必返回 `ok=false`。
- **伪造 `system:web_search` 声明**：执行层校验内置来源，用户插件拿不到，别在这条路上浪费时间。
