#!/usr/bin/env python3
"""把 MetroAndroid 的十二城地图转成插件包内的紧凑 JSON。

与直接复制原地图相比，这里做了四件事：
1. 只保留路径规划需要的字段（方向键图、距离表、换乘/运营规则、站点坐标）。
2. 按 MetroAndroid 的功率模型**预计算每个区间的运行秒数**，Lua 运行时只查表。
3. 未来线路只留 2026 年开通的；广州 12/13 号线只留贯穿全段的方向，短区间删除（见下方常量）。
4. 未开通站（pending）不进站点索引，只挂在未来线上的站点一并剔除。
5. 每城输出一个 JSON 供 navigation-service 用。

用法：
  python tools/convert_metro_assets.py
"""
from __future__ import annotations

import json
import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SRC = Path("D:/Desktop/Workspace/MetroAndroid/app/src/main/assets/map")
METRO_DATA = ROOT / "plugins/navigation-service/data"

CITY_FILES = {
    "beijing": "北京地铁.json",
    "shanghai": "上海地铁.json",
    "guangzhou": "广州地铁.json",
    "shenzhen": "深圳地铁.json",
    "nanjing": "南京地铁.json",
    "hefei": "合肥地铁.json",
    "tianjin": "天津地铁.json",
    "xuzhou": "徐州地铁.json",
    "chengdu": "成都地铁.json",
    "suzhou": "苏州地铁.json",
    "zhengzhou": "郑州地铁.json",
    "chongqing": "重庆地铁.json",
    "hangzhou": "杭州地铁.json",
    "wuhan": "武汉地铁.json",
    "xian": "西安地铁.json",
    "haerbin": "哈尔滨地铁.json",
}

# 插件只面向「现在能看到的线网」：未来线路只留 2026 年开通的那些。
# 广州 12/13 号线例外——保留贯穿全段的延伸方向（G12 25 站 / G13 34 站），
# 现状那几段 9 / 15 站的短区间（is_future_removed）不要，避免同一条线出现半截交路。
KEEP_FUTURE_OPEN_YEAR = 2026
FULL_LINE_ONLY = {
    ("guangzhou", "G12"),
    ("guangzhou", "G13"),
}

# ---------- MetroAndroid TrainTimeCalculator 的 Python 移植 ----------
MASS_PER_CAR = {"A": 36.5, "B": 33.3, "L": 30.0, "C": 34.0, "D": 37.5}
DAVIS = {
    "A": (2.0895, 0.0098, 0.006),
    "B": (1.65, 0.0247, 0.00128),
    "L": (1.87, 0.0196, 0.00102),
    "C": (1.80, 0.0200, 0.0015),
    "D": (2.3, 0.012, 0.007),
}
DAVIS_SCALE = 1.2
GRAVITY = 9.81
DEFAULT_BRAKE = 0.85

_DELTA_CACHE: dict[tuple, float] = {}
_SHORT_CACHE: dict[tuple, float] = {}
_R_CACHE: dict[tuple, float] = {}


def formation_text(value) -> str:
    """把编组信息（可能是列表或字符串）规整为展示文本，缺省为 6B。"""
    if isinstance(value, list):
        return " / ".join(str(v) for v in value) or "6B"
    return str(value) if value else "6B"


def parse_consist(consist: str | None) -> tuple[str, int]:
    """从编组串解析车型字母与车厢数；车型未知回落 B，车厢数超过 12 回落 6。"""
    if not consist:
        return "B", 6
    if isinstance(consist, list):
        consist = " / ".join(str(v) for v in consist)
    nums = [int(n) for n in re.findall(r"\d+", consist)]
    cars = max(nums) if nums else 6
    if cars > 12:
        cars = 6
    letters = re.findall(r"[A-Za-z]", consist)
    raw = letters[0].upper() if letters else "B"
    return (raw if raw in MASS_PER_CAR else "B"), cars


def resistance(car: str, mass_ton: float):
    """返回该车型给定质量下的 Davis 阻力函数 R(v)；闭包函数按 (车型,质量) 缓存复用。"""
    a, b, c = DAVIS[car]
    a *= DAVIS_SCALE
    b *= DAVIS_SCALE
    c *= DAVIS_SCALE
    weight_kn = mass_ton * GRAVITY
    key = (car, mass_ton)
    cached = _R_CACHE.get(key)
    if cached is None:
        # 用闭包保存阻力系数；缓存的是函数本身，避免每条区间重复构造。
        def fn(v: float, a=a, b=b, c=c, w=weight_kn) -> float:
            """按缓存的阻力系数计算速度 v 对应的阻力（千牛）。"""
            return (a + b * v + c * v * v) * w
        _R_CACHE[key] = fn  # type: ignore[assignment]
        return fn
    return cached


def find_power_limit_speed(power_w: float, R) -> float:
    """扫描求功率与阻力平衡的速度上限（v·R(v) 首次超过功率），找不到回落 50。"""
    v = 0.1
    while v <= 100.0:
        if v * R(v) > power_w:
            return v
        v += 0.05
    return 50.0


def adaptive_simpson(f, a: float, b: float, eps: float, max_depth: int) -> float:
    """自适应辛普森积分：按误差 eps 递归二分，max_depth 限制递归深度。"""
    if a > b:
        a, b = b, a
    if a == b:
        return 0.0
    mid = (a + b) / 2
    fa, fm, fb = f(a), f(mid), f(b)
    whole = (b - a) * (fa + 4 * fm + fb) / 6.0

    def rec(aa, bb, faa, fmm, fbb, w, depth, local_eps):
        """递归求一段的积分细分值，误差不达标则继续二分左右半区。"""
        m = (aa + bb) / 2
        lm, rm = (aa + m) / 2, (m + bb) / 2
        flm, frm = f(lm), f(rm)
        left = (m - aa) * (faa + 4 * flm + fmm) / 6.0
        right = (bb - m) * (fmm + 4 * frm + fbb) / 6.0
        diff = left + right - w
        if depth >= max_depth or abs(diff) < 15 * local_eps:
            return left + right + diff / 15.0
        half = local_eps / 2.0
        return (rec(aa, m, faa, flm, fmm, left, depth + 1, half)
                + rec(m, bb, fmm, frm, fbb, right, depth + 1, half))

    return rec(a, b, fa, fm, fb, whole, 0, eps)


def calc_acceleration(v_target: float, mass_kg: float, power_w: float, R):
    """数值积分求加速到目标速度的时间与距离，返回 (时间秒, 距离米)。"""
    if v_target <= 0:
        return 0.0, 0.0
    v_eff = v_target * 0.99

    def denom(v: float) -> float:
        """剩余可用功率：总功率减去克服阻力的功率。"""
        return power_w - v * R(v)

    def ft(v: float) -> float:
        """加速时间的被积函数 dv 项：质量·速度/剩余功率。"""
        d = denom(v)
        return mass_kg * v / d if d > 1e-6 else 0.0

    def fs(v: float) -> float:
        """加速距离的被积函数 dv 项：质量·速度²/剩余功率。"""
        d = denom(v)
        return mass_kg * v * v / d if d > 1e-6 else 0.0

    return (adaptive_simpson(ft, 0, v_eff, 1e-6, 60),
            adaptive_simpson(fs, 0, v_eff, 1e-6, 60))


def run_time_exact(distance_m: float, consist: str, v_max_kmh: float,
                   power_kw: float, brake: float) -> float:
    """精确计算站间运行时间（秒）：牵引加速 + 匀速 + 制动，距离不足时用二分求峰值速度。"""
    car, cars = parse_consist(consist)
    mass_ton = MASS_PER_CAR[car] * cars
    mass_kg = mass_ton * 1000.0
    power_w = power_kw * 1000.0
    if brake <= 0:
        brake = DEFAULT_BRAKE
    v_max = max(v_max_kmh, 1.0) / 3.6
    R = resistance(car, mass_ton)
    v_limit = find_power_limit_speed(power_w, R)
    v_reach = min(v_max, v_limit * 0.99)
    if v_reach <= 0:
        return 0.0

    t_acc, s_acc = calc_acceleration(v_reach, mass_kg, power_w, R)
    t_brake = v_reach / brake
    s_brake = v_reach * v_reach / (2 * brake)
    if s_acc + s_brake <= distance_m:
        return t_acc + (distance_m - s_acc - s_brake) / v_reach + t_brake

    lo, hi = 0.0, v_reach
    for _ in range(50):
        mid = (lo + hi) / 2
        _, s_mid = calc_acceleration(mid, mass_kg, power_w, R)
        if s_mid + mid * mid / (2 * brake) < distance_m:
            lo = mid
        else:
            hi = mid
    v_peak = (lo + hi) / 2
    t_peak, _ = calc_acceleration(v_peak, mass_kg, power_w, R)
    return t_peak + v_peak / brake


def segment_time(distance_km: float, consist: str, v_max_kmh: float,
                 power_kw: float, brake: float) -> float:
    """计算区间运行时间（秒）：短区间用精确解，长区间用匀速+固定时间差近似并缓存。"""
    if distance_km <= 0:
        return 0.0
    if brake <= 0:
        brake = DEFAULT_BRAKE
    rounded = round(distance_km, 5)
    key = (rounded, consist, power_kw, v_max_kmh, brake)
    if key in _SHORT_CACHE:
        return _SHORT_CACHE[key]

    if distance_km <= 1.5:
        result = run_time_exact(distance_km * 1000.0, consist, v_max_kmh, power_kw, brake)
        _SHORT_CACHE[key] = result
        return result

    delta_key = (consist, power_kw, v_max_kmh, brake)
    if delta_key not in _DELTA_CACHE:
        ref = run_time_exact(10000.0, consist, v_max_kmh, power_kw, brake)
        _DELTA_CACHE[delta_key] = ref - 10000.0 / (max(v_max_kmh, 1.0) / 3.6)
    return distance_km * 1000.0 / (max(v_max_kmh, 1.0) / 3.6) + _DELTA_CACHE[delta_key]


# ---------- 地图转换 ----------
def num(value, default=0.0) -> float:
    """把值安全转成浮点数，None/异常时返回 default。"""
    try:
        if value is None:
            return default
        return float(value)
    except (TypeError, ValueError):
        return default


def flatten_periods(rules, id_fields, dir_ids=None):
    """把班次规则里的 periods 展开成扁平列表；无 periods 的规则本身作为一项。"""
    out = []
    for rule in rules or []:
        periods = rule.get("periods")
        if periods:
            for period in periods:
                out.append(period)
        else:
            out.append(rule)
    return out


def convert_city(foreign_id: str, source_name: str) -> tuple[dict, dict]:
    """把单个城市的原始地铁数据转换为插件用的紧凑结构，返回 (线路数据, 站点数据)。"""
    raw = json.loads((SRC / source_name).read_text(encoding="utf-8"))
    city = raw.get("key_city") or foreign_id

    op = raw.get("operation_params") or {}
    operation = {
        "inner": int(num(op.get("inner_transfer_time"), 120)),
        "out": int(num(op.get("out_station_transfer_time"), 300)),
        "dwell": int(num(op.get("dwell_time"), 45)),
        "entry": int(num(op.get("entry_time"), 120)),
        "board": int(num(op.get("avg_board_time"), 3)),
    }

    # 运营公司：Company.Lines 反查 line_id -> 公司简称（给信息查询工具用，不进路径规划）。
    operator_of: dict[str, str] = {}
    for company in raw.get("operator_companies") or []:
        if not isinstance(company, dict):
            continue
        op_name = company.get("ShortName") or company.get("Name") or ""
        for lid in company.get("Lines") or []:
            if lid and op_name:
                operator_of[lid] = op_name
    # 运营时间：line_id -> [首班, 末班]（各线路全天口径，细节由 headway 给）。
    open_of: dict[str, list[str]] = {}
    for row in raw.get("open_times") or []:
        if isinstance(row, dict) and row.get("line_id"):
            open_of[row["line_id"]] = [
                row.get("start_time") or "", row.get("end_time") or "",
            ]

    # direction id -> direction key（拥挤规则用 id 引用方向）
    dir_ids: dict[str, str] = {}
    lines: dict[str, list] = {}
    line_info: dict[str, dict] = {}
    dirs: dict[str, dict] = {}
    speed_limits: dict[tuple[str, str, str], float] = {}
    for sl in raw.get("speed_limits") or []:
        key = (sl.get("direction_key", ""), sl.get("from_station", ""), sl.get("to_station", ""))
        speed_limits[key] = num(sl.get("speed_kmh"), 80)

    for line_id, line in (raw.get("lines") or {}).items():
        formation = formation_text(line.get("formation"))
        speed = int(num(line.get("maxspeed"), 80)) or 80
        power = int(num(line.get("power_kw"), 0)) or 2000
        brake = num(line.get("brake"), 0)
        if brake <= 0:
            brake = 0.85
        lines[line_id] = [
            line.get("name") or line_id,
            speed,
            formation,
            power,
            round(brake, 3),
            1 if line.get("special") else 0,
        ]
        # 线路详情供 metro_info 查询：编组 / 最高速度 / 开通年份 / 运营公司 / 运营时间。
        # 刻意不含 link / image / resource_links —— 纯文本，不给 AI 塞外链。
        line_info[line_id] = {
            "name": line.get("name") or line_id,
            "formation": formation,
            "speed": speed,
            "year": int(num(line.get("open_year"), 0)),
            "op": operator_of.get(line_id, ""),
            "open": open_of.get(line_id, ["", ""]),
            "color": line.get("color") or "",
        }
        for direction in line.get("direction") or []:
            if direction.get("is_fast"):
                continue
            if ((foreign_id, line_id) in FULL_LINE_ONLY
                    and direction.get("is_future_removed")):
                # 广州 12/13 的现状短区间：已被全段方向覆盖，不再单独留一条交路。
                continue
            if (direction.get("is_future")
                    and (foreign_id, line_id) not in FULL_LINE_ONLY
                    and int(num(line.get("open_year"), 0)) != KEEP_FUTURE_OPEN_YEAR):
                continue
            start, end = direction.get("start"), direction.get("end")
            if not start or not end:
                continue
            dir_key = f"{line_id}|{start}|{end}"
            if direction.get("id"):
                dir_ids[direction["id"]] = dir_key
            # 功率/制动沿用上面的缺省修正，0 不能进功率模型，否则会算出几小时的区间时间。

            # 在建站不进图，其 next 距离并入跨站区间（MetroAndroid parseLines 口径）。
            open_stations = []
            pending_acc = 0.0
            for ds in direction.get("station") or []:
                if not ds.get("name"):
                    continue
                if ds.get("status") == "pending":
                    pending_acc += num(ds.get("next"))
                    continue
                open_stations.append((ds, pending_acc))
                pending_acc = 0.0

            converted = []
            for idx, (ds, bridged) in enumerate(open_stations):
                nxt = num(ds.get("next")) if idx < len(open_stations) - 1 else 0.0
                dist = nxt + bridged
                measured = num(ds.get("run_time_seconds"), -1)
                if bridged <= 0 and measured > 0:
                    run = measured
                elif dist > 0:
                    limit = speed_limits.get((dir_key, ds["name"],
                                              open_stations[idx + 1][0]["name"])) if idx < len(open_stations) - 1 else None
                    run = segment_time(dist, formation, limit or speed, power, brake)
                else:
                    run = 0.0
                dwell = num(ds.get("dwell_time"), -1)
                status = ds.get("status") or ""
                converted.append([
                    ds["name"],
                    round(dist, 4),
                    round(dwell, 1) if dwell > 0 else 0,
                    round(run, 1),
                    status if status and status != "operating" else "",
                ])

            close = None
            if direction.get("is_loop") and len(open_stations) > 1:
                last_ds, bridged = open_stations[-1]
                dist = num(last_ds.get("next")) + bridged
                if dist > 0:
                    close = [round(dist, 4),
                             round(segment_time(dist, formation, speed, power, brake), 1)]

            entry = {
                "line": line_id,
                "start": start,
                "end": end,
                "loop": 1 if direction.get("is_loop") else 0,
                "future": 1 if direction.get("is_future") else 0,
                "removed": 1 if direction.get("is_future_removed") else 0,
                "type": direction.get("direction_type") or "",
                "stations": converted,
            }
            if close:
                entry["close"] = close
            dirs[dir_key] = entry

        # 一条线若只剩被删掉的未来方向，就别在插件里留这条空线。
        if not any(key.startswith(line_id + "|") for key in dirs):
            lines.pop(line_id, None)
            line_info.pop(line_id, None)

    stations: dict[str, list] = {}
    for st in raw.get("stations") or []:
        name = st.get("name")
        if not name:
            continue
        aliases = [a for a in (st.get("otherNames") or []) if a and a != name]
        lines_of = []
        for entry in st.get("lines") or []:
            if not entry.get("id") or entry.get("status") == "pending":
                continue
            start = entry.get("start", "")
            end = entry.get("end", "")
            # 被过滤掉的未来方向不要留在站点索引里，免得 stationLines 出现幽灵线。
            if f"{entry['id']}|{start}|{end}" in dirs:
                lines_of.append([entry["id"], start, end])
        if not lines_of:
            # 没有一条已开通线路经过的站点就是未开通站（或只挂在未来线上），
            # 不进插件：既不参与建图，也不参与 GPS 城市识别的凸包。
            continue
        row = [round(num(st.get("lon")), 6), round(num(st.get("lat")), 6), lines_of]
        if aliases:
            row.append(aliases[:4])
        stations[name] = row

    transfer_types = {t.get("id"): t for t in (raw.get("transfer_types") or []) if t.get("id")}
    transfers: dict[str, dict[str, str]] = {}
    transfer_times: dict[str, int] = {}
    for tr in raw.get("transfers") or []:
        station = tr.get("station")
        frm, to = tr.get("from"), tr.get("to")
        if not station or station not in stations or not frm or not to:
            continue
        ttype = transfer_types.get(tr.get("type")) or {}
        status = (ttype.get("status") or tr.get("type") or "OPERATING").lower()
        transfers.setdefault(station, {})[f"{frm}|{to}"] = status
        transfers[station][f"{to}|{frm}"] = status
        seconds = int(num(tr.get("time"), num(ttype.get("time"), 0)))
        if seconds > 0:
            transfer_times[f"{station}|{frm}|{to}"] = seconds
            transfer_times[f"{station}|{to}|{frm}"] = seconds

    virtual = []
    for vt in raw.get("virtual_transfers") or []:
        a, b = vt.get("station_a"), vt.get("station_b")
        if a and b and a in stations and b in stations:
            virtual.append([a, b, int(num(vt.get("time_minutes")) * 60)])

    headway = []
    for rule in raw.get("headway_rules") or []:
        line_id = rule.get("id") or rule.get("line_id") or rule.get("lineId")
        for period in flatten_periods([rule], None):
            days = period.get("days") or []
            headway.append([
                line_id,
                period.get("from") or period.get("start_time", "00:00"),
                period.get("to") or period.get("end_time", "23:59"),
                ",".join(days) if isinstance(days, list) else str(days),
                int(num(period.get("seconds") or period.get("interval_seconds"), 120)),
            ])

    crowd = []
    for rule in raw.get("crowd_rules") or []:
        dir_key = dir_ids.get(rule.get("id"), rule.get("direction_key") or "")
        for period in flatten_periods([rule], None):
            days = period.get("days") or []
            crowd.append([
                dir_key,
                period.get("from") or period.get("start_time", "00:00"),
                period.get("to") or period.get("end_time", "23:59"),
                ",".join(days) if isinstance(days, list) else str(days),
                num(period.get("factor"), 1.0),
            ])

    # 跟着被删的方向一起收掉规则，避免插件里留下引用不存在方向的脏数据。
    headway = [row for row in headway if row[0] in lines]
    crowd = [row for row in crowd if row[0] in dirs or row[0] == ""]

    # 站点坐标凸包，供插件按 GPS 坐标自动识别城市。
    hull = convex_hull([row for row in stations.values()])

    compact = {
        "city": city,
        "op": operation,
        "lines": lines,
        "info": line_info,
        "dirs": dirs,
        "stations": stations,
        "transfers": transfers,
        "transfer_times": transfer_times,
        "virtual": virtual,
        "headway": headway,
        "crowd": crowd,
        "hull": hull,
    }

    return compact


def convex_hull(points: list[list[float]]) -> list[list[float]]:
    """Andrew's monotone chain：返回站点坐标的凸包顶点（逆时针，[lon, lat]）。

    插件按坐标自动识别城市时只需求「点是否落在凸包内 / 到凸包多远」，
    存凸包顶点（几十个）而不是全部站点，识别更快、json 更小。
    """
    pts = sorted({(float(p[0]), float(p[1])) for p in points})
    if len(pts) <= 2:
        return [[x, y] for x, y in pts]

    def cross(o, a, b):
        """向量 OA×OB 的叉积符号，用于判断转向（凸包构造）。"""
        return (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])

    lower = []
    for p in pts:
        while len(lower) >= 2 and cross(lower[-2], lower[-1], p) <= 0:
            lower.pop()
        lower.append(p)
    upper = []
    for p in reversed(pts):
        while len(upper) >= 2 and cross(upper[-2], upper[-1], p) <= 0:
            upper.pop()
        upper.append(p)
    hull = lower[:-1] + upper[:-1]
    return [[x, y] for x, y in hull]


def main() -> None:
    """遍历所有城市源文件，逐个转换并写出紧凑 JSON，最后打印统计。"""
    METRO_DATA.mkdir(parents=True, exist_ok=True)
    for foreign_id, source in CITY_FILES.items():
        compact = convert_city(foreign_id, source)
        payload = json.dumps(compact, ensure_ascii=False, separators=(",", ":"))
        path = METRO_DATA / f"{foreign_id}.json"
        path.write_text(payload, encoding="utf-8")
        print(f"{source} -> {path.name} {len(payload.encode('utf-8'))} bytes, "
              f"{len(compact['dirs'])} directions, {len(compact['stations'])} stations")
        if len(payload.encode("utf-8")) > 240 * 1024:
            raise SystemExit(f"{path.name} 超过 host_read_asset 的 256KB 限制，请进一步瘦身")


if __name__ == "__main__":
    main()
