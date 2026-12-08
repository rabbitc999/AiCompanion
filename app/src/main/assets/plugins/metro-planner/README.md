# 地铁路线规划

- **作者**：小兔糖糖_OvO（`rabbitc`）
- **访问别名**：`rabbitc.metro-planner`
- **版本**：2.2.0

## 能做什么

用「方向键图 + Dijkstra」规划十二城地铁行程：北京、上海、广州、深圳、南京、合肥、天津、徐州、成都、苏州、郑州、重庆。返回换乘分段、方向、站数、距离、估算时间和自然语言指引。

## 数据从哪来

- 每城一个 JSON：`data/beijing.json` … `data/chongqing.json`，共 12 份。
- 从 MetroAndroid 地图抽取方向键图、距离表、换乘规则、停站/发车间隔/拥挤规则与站点坐标。
- 区间运行时间由 `tools/convert_metro_assets.py` 按 MetroAndroid 的功率模型**离线预计算**，运行时只查表。
- 已实现：方向键有向图、反向距离补齐、换乘步行/候车、停站与进站时间、异名虚拟换乘、环线方向显示。

## GPS 最近站

- 开启定位后，`from` 传 `@me` / `当前位置`，或打开「缺省用 GPS 最近站作为起点」。
- 按 App 位置缓存里的实际 GPS 坐标做 Haversine 最近邻，超出半径会拒绝，避免拿城市中心冒充用户位置。
- 共享 `navigation-service` 的高德优先逆地理模块后，可把最近站坐标反查成详细地址：未配置 Key 或高德失败时会自动降级到无 Key 的 Nominatim 备用地址，并在结果里标注 `address_provider`。Key 与网络权限按调用方插件隔离。

## 工具参数

`metro_route(from, to, city, use_my_location, depart_time, detail)`。

## 说明

估算时间不是实时运营时间；查不到站名时工具会返回候选站，不要编造路线。
