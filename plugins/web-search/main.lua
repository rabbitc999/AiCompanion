-- 联网搜索：Lua 只做薄桥接，真正的 RSS/API 请求与解析在 Kotlin（WebSearchClient）里。
-- host_web_search 是系统能力：manifest 声明 system:web_search，且宿主执行层只放行内置插件。

--- 读取插件设置，空值回落到默认值
---@param key string 键名
---@param fallback any 缺省值
---@return string 设置值或默认值
local function setting(key, fallback)
  local value = host_setting(key)
  return value == '' and (fallback or '') or value
end

--- 读取插件密钥，宿主不支持时返回空串
---@param key string 键名
---@return string 密钥或空串
local function secret(key)
  if type(host_secret_get) == 'function' then
    return host_secret_get(key) or ''
  end
  return ''
end

--- 声明工具规格
---@return string 工具规格 JSON
function spec()
  return json.encode({
    name = 'web_search',
    description = '联网搜索外部世界的最新信息与事实查证：是否发布、新闻、天气、股价、赛事、政策、近期动态。用户问「查询/查一下/搜一下某个外部事实」且你不确定或涉及最新情况时，必须调用本工具，不要只说「我去查一下」。本地导航/位置/已知常识不要用。',
    parameters = { type = 'object', properties = {
      query = { type = 'string', description = '搜索关键词，简洁明确' },
      backend = { type = 'string', description = '可选：auto/deepseek/bing/tavily，默认用设置里的后端' },
      limit = { type = 'number', description = '可选：返回条数 1-8，默认 5' }
    }, required = { 'query' } }
  })
end

--- 处理工具调用
---@param args_json string 参数 JSON 字符串
---@return string 结果 JSON
function handle(args_json)
  local ok, args = pcall(json.decode, args_json or '{}')
  if not ok or type(args) ~= 'table' then
    return json.encode({ ok = false, error = '参数不是合法 JSON' })
  end

  local query = tostring(args.query or ''):gsub('^%s+', ''):gsub('%s+$', '')
  if query == '' then
    return json.encode({ ok = false, error = '缺少搜索词 query' })
  end

  if type(host_web_search) ~= 'function' then
    return json.encode({ ok = false, error = '当前宿主未提供联网搜索能力' })
  end

  local backend = tostring(args.backend or setting('backend', 'auto'))
  local limit = tonumber(args.limit) or tonumber(setting('max_results', '5')) or 5
  local api_key = secret('tavily_key')
  local deepseek_key = secret('deepseek_key')

  local raw = host_web_search(json.encode({
    query = query,
    backend = backend,
    api_key = api_key,
    deepseek_key = deepseek_key,
    limit = limit,
  }))

  local pok, result = pcall(json.decode, raw)
  if not pok or type(result) ~= 'table' then
    return json.encode({ ok = false, error = '搜索返回无法解析' })
  end
  if not result.ok then
    return json.encode({ ok = false, error = tostring(result.error or '搜索失败') })
  end

  -- 把结果格式化成便于模型阅读的文本，回填后由模型生成最终自然语言回复。
  local lines = { '联网搜索「' .. query .. '」的结果（来源：' .. tostring(result.backend or 'bing') .. '）：' }
  local hits = result.results or {}
  for i = 1, math.min(#hits, 8) do
    local hit = hits[i]
    lines[#lines + 1] = string.format('%d. %s\n   链接：%s\n   摘要：%s',
      i, tostring(hit.title or ''), tostring(hit.url or ''), tostring(hit.snippet or ''))
  end
  if #hits == 0 then lines[#lines + 1] = '（没有找到相关结果）' end

  return json.encode({
    ok = true,
    query = query,
    backend = result.backend or 'bing',
    results = hits,
    content = table.concat(lines, '\n'),
  })
end
