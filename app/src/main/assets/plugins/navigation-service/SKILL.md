# 导航服务

一个插件提供两个工具：`amap_route`（驾车 / 步行 / 骑行 / 公交路线）与 `current_location`（当前位置、逆地理地址、最近地铁站）。

## amap_route

用户说「怎么去」「给我规划一下路线」「从这里走路 / 骑车 / 坐公交到某地」时调用。参数：`origin`、`destination`（地名或 `经度,纬度`）、`mode`（`driving` / `walking` / `bicycling` / `transit`）、`city`（公交城市）。返回距离、耗时和路段摘要。需要在设置里配置高德 Web 服务 Key；没配就如实说工具失败，不要编路线。

## current_location

用户问「我在哪」「当前位置」「附近哪站近」时调用。参数：`refresh`（强制刷新逆地理缓存）、`include_nearest`（是否返回最近地铁站）。读 App 位置缓存，高德逆地理优先，高德失败降级到无 Key 的 Nominatim 备用地址；结果带 `provider` / `attribution`。`/当前位置` 或 `/location` 也能手动取一次并给用户气泡提示。

## 设置

- 高德 Web 服务 Key 一处配置，路线与逆地理共用。
- `default_mode` / `default_city`：路线默认值。
- `use_amap` / `use_fallback`：逆地理来源与降级开关。
- `nearest_station` / `nearest_radius_m`：最近地铁站。
- `inject` / `inject_source` / `hint`：是否把当前位置注入对话上下文。

密钥只经宿主 API 在 Lua 栈内使用，不写日志、不进 prompt。
