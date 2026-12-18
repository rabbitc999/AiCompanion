-- 提示词增强示例：对齐原项目 on_prompt 返回 {inject_skill, fragment} JSON。
-- 读 host_setting('style')（manifest 里已声明 default），注入一句风格提示。

local function setting(key, fallback)
  local value = host_setting(key)
  return value == '' and (fallback or '') or value
end

function on_prompt(ctx_json)
  local style = setting('style', '自然')
  return json.encode({
    inject_skill = false,
    fragment = '请用' .. style .. '的语气回答，句子短一点。',
  })
end
