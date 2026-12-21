#!/usr/bin/env python3
"""把 admin-areas-compact.min.json（OSM 行政区划，WGS84）转成 location-weather 插件的紧凑数据表。

输入：admin-areas-compact.min.json —— 全层级行政区划树（国家/省/地/县/乡/村/社区/网格）。
输出：
  plugins/location-weather/data/cities.json    —— 城市/省级中心点（天气用粗坐标）
  plugins/location-weather/data/districts.json —— 县级+乡级反查点（位置描述用）

清洗策略（为了减小体积 + 兼容 geo.lua 的 6 列格式）：
  1. 去掉 name/path 中的少数民族文字（维吾尔/蒙古/藏/朝鲜等），只保留汉字、数字和常见连接符；
  2. 只保留 lat/lon/level/name/path，丢弃 bbox/osm_id/vertices/adcode 等反查用不到的字段；
  3. 城市名去掉「省/市/自治区/特别行政区/壮族/回族/维吾尔..."等行政后缀，便于口语匹配；
  4. 坐标保留 6 位小数（约 0.1m 精度），WGS84 原样（Open-Meteo 同基准，无需 GCJ-02 转换）。

用法：
  python tools/convert_admin_areas.py [输入 JSON 路径]
默认输入：D:/Desktop/Workspace/admin-areas/admin-areas-compact.min.json
"""
from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_INPUT = Path("D:/Desktop/Workspace/admin-areas/admin-areas-compact.min.json")
OUT_DIR = ROOT / "plugins/location-weather/data"

# geo.lua 用的行格式：[名称, 上级地区, lat, lon, 人口(占位0), 别名]
# 城市表：省级(4)+地级(5)+特别行政区(3)；国家(2)不纳入（中国节点质心在南海，会污染反查）。
CITY_LEVELS = {3, 4, 5}
# 反查表：县级(6,7)+乡级(8,9)；村级(10)及更细不纳入（用户选「到乡级」）。
DISTRICT_LEVELS = {6, 7, 8, 9}

# 少数民族文字/外币符号等：只保留 CJK 汉字、数字、拉丁字母（用于香港 Hong Kong 兜底）、常见连接符。
_KEEP = re.compile(r"[\u4e00-\u9fff0-9A-Za-z\u00b7\-—]")

# 行政后缀清洗（从长到短，避免「自治区」先被「区」截断）。
_ADMIN_SUFFIXES = [
    "特别行政区", "维吾尔自治区", "壮族自治区", "回族自治区", "自治区",
    "自治州", "地区", "盟", "省", "市",
]


def clean_text(s: str) -> str:
    """去掉少数民族文字与杂符号，只留汉字/数字/字母/连接符。"""
    if not isinstance(s, str):
        return ""
    kept = "".join(_KEEP.findall(s))
    return kept.strip(" \u00b7-—")


def city_name(name: str) -> str:
    """城市名规范化：去行政后缀，让「北京市」→「北京」、「内蒙古自治区」→「内蒙古」。"""
    n = clean_text(name)
    for suf in _ADMIN_SUFFIXES:
        if n.endswith(suf) and len(n) > len(suf):
            n = n[: -len(suf)]
            break
    return n or clean_text(name)


def region_of(path: list[str]) -> str:
    """上级地区：城市用「中国」，区县用path倒数第二级（父级行政区）。"""
    if not isinstance(path, list) or len(path) < 2:
        return "中国"
    return clean_text(path[-2]) or "中国"


def district_name(name: str, path: list[str]) -> str:
    """区县/乡镇名：乡级用「县名+乡名」，县级用「市名+县名」，避免全国重名。"""
    n = clean_text(name)
    if not isinstance(path, list) or len(path) < 2:
        return n
    parent = clean_text(path[-2])
    # 去掉父级的行政后缀让名字更短（「贵阳市」→「贵阳」，「海淀区」保留区）
    p = city_name(parent) if parent.endswith("市") else parent
    return n if (not p or n.startswith(p)) else p + n


def make_row(x: dict, levels: set[int], kind: str):
    """把原始行政区节点转换为紧凑数据行，不符合条件时返回 None。"""
    if x.get("level") not in levels:
        return None
    lat, lon = x.get("lat"), x.get("lon")
    if lat is None or lon is None:
        return None
    path = x.get("path") or []
    name = city_name(x["name"]) if kind == "city" else district_name(x["name"], path)
    if not name:
        return None
    return [name, region_of(path), round(lat, 6), round(lon, 6), 0, ""]


def main() -> int:
    """读取行政区划 JSON，生成城市表与区县反查表；成功返回 0，输入非法返回 1。"""
    src = Path(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_INPUT
    if not src.exists():
        print(f"输入文件不存在：{src}", file=sys.stderr)
        return 1
    data = json.loads(src.read_text(encoding="utf-8"))
    if not isinstance(data, list):
        print("输入 JSON 顶层应为数组", file=sys.stderr)
        return 1

    cities = [r for r in (make_row(x, CITY_LEVELS, "city") for x in data) if r]
    districts = [r for r in (make_row(x, DISTRICT_LEVELS, "district") for x in data) if r]

    OUT_DIR.mkdir(parents=True, exist_ok=True)
    for fname, rows in (("cities.json", cities), ("districts.json", districts)):
        out = OUT_DIR / fname
        payload = json.dumps(rows, ensure_ascii=False, separators=(",", ":"))
        out.write_text(payload, encoding="utf-8")
        print(f"{fname}: {len(rows)} 条, {len(payload.encode('utf-8')) / 1024:.1f} KB")

    # 抽查：北京/上海必须能命中（测试断言依赖）。
    for keyword in ("北京", "上海"):
        hits = [r for r in cities if r[0] == keyword]
        print(f"城市表命中「{keyword}」: {len(hits)} 条 {hits[:1]}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
