-- 我的位置和当地天气：纯提示词增强插件，不注册任何工具。
--
-- 设计要点：
-- 1. 只把宿主已缓存的位置 / 天气读出来拼进动态上下文，绝不在 on_prompt 里等定位或联网——
--    发消息时卡 8 秒等 GPS 是不可接受的。采集由宿主在进聊天页时后台完成。
-- 2. 位置、天气各自独立判断：有哪份就注入哪份，都没有就不注入，让模型照常回答，
--    而不是拿到空壳后凭常识编一个天气。
-- 3. 文案沿用宿主原来的口径（用户当前所在位置 / WeatherPrompt 渲染块），换插件后模型侧零感知，
--    不会因措辞突变产生幻觉。

--- 把可能为 nil 的宿主返回值转成字符串。
---@param value any 待转换值
---@return string 字符串形式，nil 返回空串
local function text(value)
  if value == nil then return '' end
  return tostring(value)
end

--- on_prompt hook：把宿主缓存的位置与天气块注入动态上下文，不联网。
---@param ctx_json string 宿主上下文 JSON
---@return string 含 inject_skill/fragment 的 JSON
function on_prompt(ctx_json)
  local parts = {}

  -- host_location()：位置开关开启且缓存新鲜时返回「省市区」描述，否则返回空串。
  local where = text(host_location())
  if where ~= '' then
    parts[#parts + 1] = '用户当前所在位置：' .. where
  end

  -- host_weather()：实况 + 3 天预报渲染块，或「这次没取到实时天气」的兜底块；位置关闭时为空。
  local weather = text(host_weather())
  if weather ~= '' then
    parts[#parts + 1] = weather
  end

  if #parts == 0 then
    -- 没有缓存就什么都不注入：不注入「未知」空壳，避免模型当成有效上下文。
    return json.encode({ inject_skill = false, fragment = '' })
  end

  return json.encode({ inject_skill = false, fragment = table.concat(parts, '\n') })
end
