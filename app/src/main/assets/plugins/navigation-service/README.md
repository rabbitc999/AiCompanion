# 导航服务

- **ID**：`navigation-service`
- **作者**：小兔糖糖_OvO（`rabbitc`）
- **版本**：1.0.0
- **由**：`amap-route` + `location-now` 合并而来

## 能力

- `amap_route`：高德驾车 / 步行 / 骑行 / 公交路线，返回距离、耗时和路段摘要；可选在地图 App 打开。
- `current_location`：读 App 位置缓存，高德逆地理优先、失败降级 Nominatim，附带最近地铁站；`/当前位置`、`/location` 命令可手动刷新。
- `on_prompt`：可选把当前位置注入对话上下文（默认关闭）。

## 权限与设置

- 权限：`location`、`storage`、`secret`、`network:restapi.amap.com`、`network:nominatim.openstreetmap.org`、`open_uri:amapuri`。
- 高德 Web 服务 Key 一处配置，路线与逆地理共用；密钥经 Keystore 加密，只在 Lua 栈内解密。
- 无 Key 时路线工具会明确失败；当前位置会降级到无 Key 备用地址并标注来源。
- 十二城地铁站数据 `data/stations_<城市>.json` 由 `tools/convert_metro_assets.py` 从 MetroAndroid 生成，按城市切分以避开 256KB 单文件上限；`modules/amap.lua`、`modules/fallback.lua`、`modules/geo.lua` 同时供 `metro-planner` 跨插件复用。
