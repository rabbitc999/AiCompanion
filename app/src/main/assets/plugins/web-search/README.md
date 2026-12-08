# 联网搜索（web-search）

让 AI 在需要最新信息时自己调用联网搜索，结果回填后再生成回复。

## 为什么做成插件

DeepSeek 的服务端联网工具 `deepseek_web_search` 与 `response_format: json_object` **互斥**（服务端只支持其一），一旦开启就会关掉 JSON Output，导致插件工具调用协议失效——表现为 AI 只回一句「我帮你查一下…」却不调用任何工具。

做成插件后，主聊天请求始终带 JSON Output，联网搜索变成一个普通 `tool_calls` 工具，在工具轮里执行，彻底消除冲突。

## 后端

- **自动（默认）**：当前服务是 DeepSeek 时走官方 Search API（`POST /v1/tools/search`，复用聊天 Key）；其他服务商没有统一的搜索协议，走必应 RSS，避免把 DeepSeek 的 Key / 接口硬套到别的模型上。任一路失败或无结果都会继续回退。
- **DeepSeek Search API**：按成功请求计费，无 Key / 报错 / 无结果会自动回退，不会让搜索失败。
- **必应 RSS**：`cn.bing.com/search?format=rss`，免费、无需 Key、国内可访问。
- **Tavily**（可选）：在设置里填 API Key 可获得更高质量结果；`auto` 模式下前面都无结果时降级到 Tavily。

## 权限与隔离

- manifest 声明 `system:web_search`；宿主在 Lua 注册时按此门控。
- Kotlin 执行层再校验插件确实来自内置目录，用户导入的插件即使伪造声明也拿不到能力。
- 搜索 Key 存 Keystore，不进日志、不进 prompt。

## 使用

开启插件后，AI 会在需要实时信息时自动调用 `web_search`。也可以直接说「帮我搜一下 XXX」。
