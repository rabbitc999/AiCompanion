-- 提示词增强示例：对齐原项目 on_prompt 返回 {inject_skill, fragment} JSON。
-- 读 host_setting('style')（manifest 里已声明 default），注入一句风格提示。

--- 读取插件设置，空值回落到默认值。
---@param key string 设置键
---@param fallback string|nil 缺省值
---@return string 设置值或默认值
local function setting(key, fallback)
  local value = host_setting(key)
  return value == '' and (fallback or '') or value
end

--- on_prompt hook：注入一句风格提示，不加载 SKILL。
---@param ctx_json string 宿主传入的上下文 JSON
---@return string 含 inject_skill/fragment 的 JSON
function on_prompt(ctx_json)
  local style = setting('style', '自然')
  return json.encode({
    inject_skill = false,
    fragment = '请用' .. style .. '的语气回答，句子短一点。',
  })
end
