# 导航服务

- **ID**：`navigation-service`
- **作者**：小兔糖糖_OvO（`rabbitc`）
- **版本**：2.0.0（由原 `navigation-service` 与 `metro-planner` 合并而来）

## 能力

1. **`amap_route`**：高德驾车 / 步行 / 骑行 / 公交路线，返回距离、耗时和路段摘要；可选在地图 App 打开。需要在设置里配置高德 Web 服务 Key。
2. **`metro_route`**：用「方向键图 + Dijkstra」规划十六城地铁行程：北京、上海、广州、深圳、南京、合肥、天津、徐州、成都、苏州、郑州、重庆、杭州、武汉、西安、哈尔滨。返回换乘分段、方向、站数、距离、估算时间和自然语言指引。
3. **`metro_info`**：站点经过哪些线 / 是否换乘；线路编组、最高时速、开通年份、运营公司、首末班车、站数、交路、发车间隔、拥挤时段；线网概览。只给文字，**不含网页链接**。

## 数据与实现

- 每城一个 JSON：`data/beijing.json` … `data/haerbin.json`，共 16 份，由 `tools/convert_metro_assets.py` 从 MetroAndroid 地图生成。
- 方向键图、距离表、换乘规则、停站 / 发车间隔 / 拥挤规则与站点坐标从 MetroAndroid 抽取；区间运行时间按 MetroAndroid 功率模型离线预计算，运行时只查表。
- 算法在 `modules/common.lua`（图构建、时间口径、站名解析）与 `modules/routing.lua`（Dijkstra、换乘统计、分段）。
- `modules/amap.lua` 提供高德优先逆地理，未配置 Key 或高德失败时自动降级到 `modules/fallback.lua`（无 Key 的 Nominatim），结果标注 `address_provider`。逆地理只在「反查最近站详细地址」开关打开时调用。
- 广州 13 号线终点站以真实信息为准为**鸦岗**（原数据里的「朝阳」已在 MetroAndroid 源头与本插件数据同步更正）。

## 城市自动识别与 GPS 最近站

- `city` 传 `自动` / `auto` / `自动识别` / `根据位置` / `gps`（或留空）时，按 App 位置缓存的 GPS 坐标逐城算最近站，取全局最近的十六城之一；坐标不可用时用缓存里的城市名兜底。识别不出返回 `ok=false` 并提示开启定位或手动指定。
- 开启定位后，`from` 传 `@me` / `当前位置`，或打开「缺省用 GPS 最近站作为起点」。超出半径会拒绝，避免拿城市中心冒充用户位置。

## 权限与设置

- 权限：`location`、`secret`、`storage`、`network:restapi.amap.com`、`network:nominatim.openstreetmap.org`、`open_uri:amapuri`。
- 设置分四组：高德服务（`amap_key` / `default_mode` / `default_city`）、路线结果（`open_in_amap` / `detail`）、地铁规划偏好（`city` / `prefer` / `depart_time`）、GPS 与地址（`use_current_as_start` / `nearest_radius_m` / `use_amap_address`）。
- 高德 Web 服务 Key 在设置里配置；密钥经 Keystore 加密，只在 Lua 栈内解密，不写日志、不进 prompt。

## 工具参数

- `amap_route(origin, destination, mode, city)`：`mode` = `driving` / `walking` / `bicycling` / `transit`。
- `metro_route(from, to, city, use_my_location, depart_time, detail)`
- `metro_info(city, kind, query)`：`kind` = `station` / `line` / `network` / `auto`（默认）；`query` 传站名或线路名，`network` 可留空。

## 说明

估算时间不是实时运营时间；拥挤时段 / 发车间隔是静态规律，不是实时数据；查不到站名时工具会返回候选站，不要编造路线。
