-- 语言增强包：on_prompt 读配置后才决定是否注入 SKILL。
-- 五档风格文案放在 styles/ 下，强度只影响痕迹轻重，不覆盖安全边界与角色设定。

local STYLE_FILES = {
  ['温柔'] = 'styles/gentle.md',
  ['傲娇'] = 'styles/tsundere.md',
  ['文艺'] = 'styles/literary.md',
  ['简洁'] = 'styles/concise.md',
  ['毒舌'] = 'styles/sarcastic.md',
}
local STYLE_NAMES = { '温柔', '傲娇', '文艺', '简洁', '毒舌' }
local asset_cache = {}

--- 读取插件设置，空值回落到默认值
---@param key string 键名
---@param fallback any 缺省值
---@return string 设置值或默认值
local function setting(key, fallback)
  local value = host_setting(key)
  return value == '' and (fallback or '') or value
end

--- 读取并缓存指定风格的文案
---@param style string 风格名
---@return any 处理结果
local function style_text(style)
  local path = STYLE_FILES[style]
  if not path then return '' end
  if asset_cache[path] == nil then
    asset_cache[path] = host_read_asset(path) or ''
  end
  return asset_cache[path]
end

--- 按中英文逗号/分号/顿号拆分列表并去空白
---@param raw string 原始字符串
---@return string[] 词列表
local function split_words(raw)
  local words = {}
  for token in tostring(raw or ''):gmatch('[^,，;；、]+') do
    local word = token:gsub('^%s+', ''):gsub('%s+$', '')
    if word ~= '' then words[#words + 1] = word end
  end
  return words
end

--- on_prompt hook：按上下文决定注入的提示词片段
---@param ctx_json string 上下文 JSON 字符串
---@return string 含 inject_skill/fragment 的 JSON
function on_prompt(ctx_json)
  if setting('enabled', 'true') ~= 'true' then
    return json.encode({ inject_skill = false, fragment = '' })
  end
  local level = math.floor(tonumber(setting('intensity', '3')) or 0)
  if level < 1 then
    return json.encode({ inject_skill = false, fragment = '' })
  end
  if level > 5 then level = 5 end
  local style = setting('style', '温柔')
  if not STYLE_FILES[style] then
    local fallback = STYLE_NAMES[1]
    for _, name in ipairs(STYLE_NAMES) do
      if style == name then fallback = name end
    end
    style = STYLE_FILES[style] and style or fallback
  end
  local guide = style_text(style)
  if guide == '' then
    return json.encode({ inject_skill = false, fragment = '' })
  end

  local scope = setting('scope', '仅助手回复')
  local strict = setting('strict', '软性偏好')
  local language = setting('language', '中文')
  local extra = setting('extra')
  local banned = split_words(setting('banned'))

  local parts = {}
  parts[#parts + 1] = '【语言增强】风格：' .. style .. '；强度：' .. level .. '/5；' ..
    '适用范围：' .. scope .. '；约束级别：' .. strict .. '；语言：' .. language .. '。'
  parts[#parts + 1] = '【风格规范 · ' .. style .. '】\n' .. guide
  if strict == '硬性要求' then
    parts[#parts + 1] = '【约束】本风格为硬性要求：除用户当轮明确换语气或出现安全边界外，必须遵守。'
  else
    parts[#parts + 1] = '【约束】本风格为软性偏好：用户当轮明确要求换语气时立即让位，事实准确性永远优先。'
  end
  if extra ~= '' then
    parts[#parts + 1] = '【用户自定义要求】优先于默认风格，但不得覆盖安全边界、角色设定和事实：\n' .. extra
  end
  if #banned > 0 then
    parts[#parts + 1] = '【禁用词】以下词或句式不要出现：' .. table.concat(banned, '、')
  end
  if setting('show_hint', 'false') == 'true' then
    parts[#parts + 1] = '【结尾标记】回复末尾附一句「（' .. style .. '模式）」。'
  end
  parts[#parts + 1] = '【优先级】安全与事实 > 用户当轮要求 > 角色设定 > 自定义要求 > 本风格偏好。'

  return json.encode({ inject_skill = true, fragment = table.concat(parts, '\n\n') })
end

--- on_settings_changed hook：设置变更后清理缓存
---@param key string 键名
---@param value any 值
---@return string 动作指令 JSON
function on_settings_changed(key, value)
  asset_cache = {}
  return json.encode({ action = 'none' })
end
