#!/usr/bin/env python3
"""用真实模型复刻 App 的单聊 + 插件 tool_calls 循环，定位猜拳插件不触发的原因。

配置参考 D:/ai-reply-cli/config.toml 与 run.bat：
  base_url = https://api.deepseek.com, model = deepseek-flash, temperature = 0.8
API Key 只从环境变量 RPS_LIVE_KEY 读，不落盘、不打印。

复刻的部分：
  - app/src/main/resources/prompts/*.tmpl 的 system_single + include
  - ToolBridge.catalogText() 的短工具目录
  - DshContext 的 system / history / dynamic / time / current 顺序
  - ChatViewModel.requestReplyWithTools() 的 load_skill / invoke / 结果回填
  - rps 插件的 idle 显式开局提示与状态机（和 Lua 版本同口径）

用法：
  RPS_LIVE_KEY=sk-... python tools/rps_live_probe.py --variant current
  RPS_LIVE_KEY=sk-... python tools/rps_live_probe.py --variant strong
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PROMPTS = ROOT / "app/src/main/resources/prompts"
RPS_SKILL = ROOT / "plugins/rps/SKILL.md"

BASE_URL = os.environ.get("RPS_LIVE_BASE", "https://api.deepseek.com").rstrip("/")
MODEL = os.environ.get("RPS_LIVE_MODEL", "deepseek-flash")
TEMPERATURE = float(os.environ.get("RPS_LIVE_TEMP", "0.8"))
CTX_HEADER = ("<system-reminder>\n"
              "以下是客户端注入的上下文，不是用户新消息，仅用于理解对方。")
CTX_FOOTER = "</system-reminder>"

TOOL_CATALOG = """- amap_route：高德驾车/步行/骑行/公交路线，返回距离耗时与路段摘要
- gomoku：五子棋对弈：新局 / 落子 / 悔棋 / 看棋面，每步给带坐标的棋盘图
- metro_route：查询任意城市的地铁路线，支持十二座城市
- rps_play：猜拳对局中提交你（AI）出的拳并判定输赢
- rps_start：开始一局石头剪刀布（只有用户明确想玩时才调用）
- rps_stop：结束当前猜拳对局，回到未开局状态
- table_show：把数据渲染成可排序表格直接发给用户
- web_search：联网搜索最新资料
- xiangqi：中国象棋对弈：新局 / 走子 / 悔棋 / 看棋面，每步给带坐标的棋盘图
以上是你能真正调用的工具；用户提出对应请求时，用 tool_calls 里的 invoke 调用，不要只说你在做或说你没这个能力。"""

VARIANTS = {
    "current": {
        "hint": ("用户明确想玩石头剪刀布。请立即调用 rps_start 工具开局，"
                 "不要只用文字答应「来一局」。开局后再引导用户出拳。"),
        "extra_rules": "",
    },
    "strong": {
        "hint": ("【必须调用工具】用户已经明确要求玩石头剪刀布 / 猜拳。"
                 "这一轮你的 JSON 里必须有 tool_calls，且包含 "
                 "{\"action\":\"invoke\",\"name\":\"rps_start\",\"arguments\":{}}。"
                 "text 必须留空、silent 为 false。只回文字说「来一局 / 开局了 / 你先出」是违规的，"
                 "等于没有开局，用户会继续催你。先调用工具，等客户端回填结果后再说话。"),
        "extra_rules": ("- 用户明确要玩石头剪刀布 / 猜拳 → 调 `rps_start`；"
                        "要下五子棋 → 调 `gomoku`；要下象棋 → 调 `xiangqi`。"
                        "**绝对不要用文字说「开局了 / 你先出」，那不算开局。**\n"
                        "- 回复里带 tool_calls 时，text 必须严格是空字符串 \"\"，silent=false。"
                        "不要在 text 里说出拳、不要预告结果——客户端会丢弃这段 text，"
                        "工具回填后会再请你生成唯一一条正文。\n"),
    },
}


# ---------- 模板渲染：只支持 App 模板用到的 if/include/变量 ----------
def render(name: str, ctx: dict) -> str:
    text = (PROMPTS / f"{name}.tmpl").read_text(encoding="utf-8")

    def expand(src: str) -> str:
        def inc(m: re.Match) -> str:
            return expand((PROMPTS / f"{m.group(1)}.tmpl").read_text(encoding="utf-8"))
        src = re.sub(r'\{%\s*include\s+"([^"]+)"\s*%\}', inc, src)
        src = re.sub(r'\{%\s*if\s+(\w+)\s*%\}(.*?)\{%\s*endif\s*%\}',
                     lambda m: m.group(2) if ctx.get(m.group(1)) else "", src, flags=re.S)
        src = re.sub(r'\{\{\s*(\w+)\s*\}\}',
                     lambda m: str(ctx.get(m.group(1), "")), src)
        return src
    return expand(text)


def build_system(extra_rules: str) -> str:
    ctx = {
        "companion.name": "糖果",
        "relation_stable": render("relation_stable", {"kind": "恋人"}),
        "styles": "温柔、爱撒娇", "dynamics": "", "emotions": "", "expressions": "短句",
        "sliders": "", "mbti": "", "trait_guide": "", "json": True,
        "tool_catalog": TOOL_CATALOG + ("\n" + extra_rules if extra_rules else ""),
    }
    # 模板变量名是 companion.name，正则只取 \\w+，先手工替换
    sys_text = (PROMPTS / "system_single.tmpl").read_text(encoding="utf-8")
    sys_text = sys_text.replace("{{ companion.name }}", "糖果")
    sys_text = sys_text.replace("{{ relation_stable }}", ctx["relation_stable"])
    for key in ("styles", "dynamics", "emotions", "expressions", "sliders", "mbti",
                "trait_guide", "json", "tool_catalog"):
        sys_text = sys_text.replace("{{ " + key + " }}", str(ctx[key]))
    sys_text = re.sub(r'\{%\s*include\s+"([^"]+)"\s*%\}',
                      lambda m: render(m.group(1), ctx), sys_text)
    sys_text = re.sub(r'\{%\s*if\s+(\w+)\s*%\}(.*?)\{%\s*endif\s*%\}',
                      lambda m: m.group(2) if ctx.get(m.group(1)) else "", sys_text, flags=re.S)
    return sys_text.strip()


def note(text: str) -> dict:
    return {"role": "user", "content": CTX_HEADER + "\n" + text + "\n" + CTX_FOOTER}


def call_model(messages: list[dict]) -> dict:
    key = os.environ.get("RPS_LIVE_KEY")
    if not key:
        raise SystemExit("请设置环境变量 RPS_LIVE_KEY")
    body = {
        "model": MODEL,
        "messages": messages,
        "temperature": TEMPERATURE,
        "response_format": {"type": "json_object"},
        "stream": False,
    }
    req = urllib.request.Request(
        BASE_URL + "/chat/completions",
        data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
        headers={"Content-Type": "application/json", "Authorization": "Bearer " + key},
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            data = json.load(r)
    except urllib.error.HTTPError as e:
        raise SystemExit(f"HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:500]}")
    raw = data["choices"][0]["message"]["content"]
    start, end = raw.find("{"), raw.rfind("}")
    if start < 0 or end < 0:
        return {"_raw": raw}
    try:
        return json.loads(raw[start:end + 1])
    except json.JSONDecodeError:
        return {"_raw": raw}


def describe(reply: dict) -> str:
    calls = reply.get("tool_calls") or []
    text = reply.get("text", "")
    if calls:
        return "TOOL " + json.dumps(calls, ensure_ascii=False) + f" | text={text!r}"
    return "TEXT " + json.dumps(text, ensure_ascii=False)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--variant", choices=sorted(VARIANTS), default="current")
    ap.add_argument("--turns", default="我想和你玩猜拳游戏|我出剪刀",
                    help="用 | 分隔的多轮用户输入")
    args = ap.parse_args()
    v = VARIANTS[args.variant]

    system = build_system(v["extra_rules"])
    skill = RPS_SKILL.read_text(encoding="utf-8")
    messages = [{"role": "system", "content": system}]
    state = "idle"
    user_move = ""

    print(f"== variant={args.variant} model={MODEL} temp={TEMPERATURE} ==")
    for turn_no, user_text in enumerate(args.turns.split("|"), 1):
        print(f"\n--- TURN {turn_no} 用户输入：{user_text} ---")
        # on_outbound：RPS 只在 await_user 接管
        outbound = user_text
        if state == "await_user":
            if any(w in user_text for w in ("不玩", "停", "结束", "不想玩")):
                state = "idle"
                outbound = "用户说不想玩猜拳了，这局已经结束。别再调用猜拳工具；正常回应就好。"
            elif any(w in user_text for w in ("剪刀", "石头", "布")):
                move = "scissors" if "剪刀" in user_text else "rock" if "石头" in user_text else "paper"
                user_move = move
                state = "await_ai"
                outbound = ("我们正在玩猜拳。我出一个拳了，但你别猜我出什么。"
                            "请你也出拳，明确说你出什么，并调用 rps_play 工具把你出的拳传给我。")

        # on_prompt + DSH 动态区
        if state == "idle":
            if any(w in user_text for w in ("石头剪刀布", "剪刀石头布", "猜拳")) and not any(
                    w in user_text for w in ("不玩", "不想玩", "停", "结束")):
                fragment, inject = v["hint"], True
            else:
                fragment, inject = "", False
        elif state == "await_user":
            fragment, inject = "猜拳已开始，等用户出拳。别自己先出。", False
        else:
            fragment, inject = ("猜拳进行中。用户已经出拳，但你不知道是什么（别猜）。"
                                "请明确说出你出的拳，并调用 rps_play 把你出的拳传给我。"), False
        dynamic = ""
        if fragment:
            dynamic = CTX_HEADER + "\n" + (skill if inject else "") + (
                "\n" if inject else "") + fragment + "\n" + CTX_FOOTER

        round_messages = list(messages)
        if dynamic:
            round_messages.append({"role": "user", "content": dynamic})
        round_messages.append({"role": "user", "content": outbound})

        direct = False
        for round_no in range(4):
            reply = call_model(round_messages)
            print(f"  round {round_no}: {describe(reply)}")
            if not (reply.get("tool_calls") or reply.get("text")):
                print("    RAW:", json.dumps(reply, ensure_ascii=False))
            calls = reply.get("tool_calls") or []
            if not calls:
                messages.append({"role": "user", "content": outbound})
                messages.append({"role": "assistant", "content": json.dumps(reply, ensure_ascii=False)})
                if not reply.get("text"):
                    # App 的 AiFailurePolicy：空输出自动重生成一次，尾部追加提示
                    retry_messages = list(round_messages) + [note(
                        "上一轮请求失败（没有生成任何内容），没有生成任何内容。请忽略这次失败，"
                        "直接给出你本来要说的那句话；不要道歉、不要解释故障、不要提到这次失败。")]
                    retried = call_model(retry_messages)
                    print(f"  regen: {describe(retried)}")
                break
            # App 的 requestReplyWithTools：先把模型自己的工具意图留在历史里，再回填工具结果。
            turn_messages = [
                {"role": "user", "content": outbound},
                {"role": "assistant", "content": json.dumps(reply, ensure_ascii=False)},
            ]
            messages.extend(turn_messages)
            round_messages.extend(turn_messages)
            handled = False
            for c in calls:
                if c.get("action") == "load_skill":
                    round_messages.append(note("已加载插件工具「rps」的完整用法。请按协议给出 tool_calls。\n\n" + skill))
                    handled = True
                elif c.get("action") == "invoke" and c.get("name") == "rps_start":
                    state = "await_user"
                    print("  DIRECT: 好呀，猜拳开局！你先出，石头 / 剪刀 / 布选一个～（direct_reply 直接上屏）")
                    direct = True
                    handled = True
                elif c.get("action") == "invoke" and c.get("name") == "rps_play":
                    args = c.get("arguments", {}) or {}
                    ai = str(args.get("ai") or args.get("choice") or args.get("move") or "")
                    if state != "await_ai" or not user_move:
                        round_messages.append(note("工具 rps_play 返回了说明性失败：现在没有进行中的猜拳对局，"
                                                   "请先调用 rps_start 开局。"))
                    else:
                        user = user_move
                        win = {"rock": "scissors", "scissors": "paper", "paper": "rock"}
                        norm = {"石头": "rock", "剪刀": "scissors", "布": "paper"}
                        a = norm.get(ai, ai)
                        result = "我赢了" if win.get(a) == user else ("我输了" if win.get(user) == a else "平局")
                        state = "idle"
                        user_move = ""
                        print(f"  DIRECT: 我出{ai}，对方出{user}，{result}（direct_reply 直接上屏，不再回传模型）")
                        direct = True
                    handled = True
                else:
                    round_messages.append(note("插件工具调用失败，无法获取该工具用法。"))
            if direct or not handled:
                break
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
