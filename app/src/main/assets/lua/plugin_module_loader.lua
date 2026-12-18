-- 插件模块加载器：只在本插件包内查找 Lua 文件，带缓存。
local __modules = {}
local function __plugin_require(name)
  if type(name) ~= 'string' or name == '' then
    error('require: module name must be a non-empty string')
  end
  if __modules[name] ~= nil then return __modules[name] end
  if type(host_read_asset) ~= 'function' then
    error('require: host_read_asset unavailable')
  end
  local provider, module_name = name:match('^([^:]+):(.+)$')
  if not provider then module_name = name end
  local rel = module_name:gsub('%.', '/')
  local paths = { rel .. '.lua', rel .. '/init.lua' }
  local source = nil
  for _, path in ipairs(paths) do
    if provider then
      if type(host_read_module) ~= 'function' then
        error("require: module dependency '" .. provider .. "' is not declared")
      end
      source = host_read_module(provider, path)
    else
      source = host_read_asset(path)
    end
    if source then break end
  end
  if not source then
    error("require: module '" .. name .. "' not found in plugin package")
  end
  local chunk, err = load(source, '@' .. rel)
  if not chunk then
    error("require: failed to compile module '" .. name .. "': " .. tostring(err))
  end
  local module = chunk(name)
  if module == nil then module = true end
  __modules[name] = module
  return module
end
_G.require = __plugin_require
