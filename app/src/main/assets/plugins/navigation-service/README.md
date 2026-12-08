# 导航服务

- **ID**：`navigation-service`
- **作者**：小兔糖糖_OvO（`rabbitc`）
- **版本**：1.0.0

## 能力

- `amap_route`：高德驾车 / 步行 / 骑行 / 公交路线，返回距离、耗时和路段摘要；可选在地图 App 打开。

## 权限与设置

- 权限：`secret`、`network:restapi.amap.com`、`open_uri:amapuri`。
- 高德 Web 服务 Key 在设置里配置；密钥经 Keystore 加密，只在 Lua 栈内解密。
- 无 Key 时路线工具返回 `ok=false` 和说明（需要配置 Key），AI 会如实转述，不算工具故障。
- `modules/amap.lua`、`modules/fallback.lua` 供 `metro-planner` 跨插件复用（地铁插件的 GPS 最近站与逆地理地址由它自己的宿主位置缓存驱动，不依赖本插件）。
