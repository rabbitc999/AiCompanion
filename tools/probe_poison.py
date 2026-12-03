import json, subprocess

KEY = "sk-eb990fe4b1b74d9c89916d424b05f103"
URL = "https://api.deepseek.com/v1/chat/completions"

system = (
    "你是「阿离」，用户的 AI 伴侣角色。请始终以角色身份对话。\n"
    "互动风格：黏人、爱撒娇。\n"
)

poisoned = (
    "过来抱紧*转身就会还在算什么要？哭吧...……见…就容你摇那个没说别什么躲用我就着按窗手指听拿风揉点给节全部扫它完全扰拿?"
    "全部糊这还嫌给掉是可能怪，反问我看个东西拿去拉我说想知短头点点人哄点想味道稳进第一反正归我问那句值意气句又不出玻璃但这次样真甜当?"
)

user = "你怎么了，说话怪怪的，正常回我一句"


def call(payload):
    p = subprocess.run(
        ["curl", "-s", "-m", "90", URL,
         "-H", "Content-Type: application/json",
         "-H", f"Authorization: Bearer {KEY}",
         "-d", json.dumps(payload, ensure_ascii=False)],
        capture_output=True,
    )
    raw = p.stdout.decode("utf-8", "replace")
    try:
        d = json.loads(raw)
    except Exception:
        return "PARSE_FAIL: " + raw[:200]
    if "choices" not in d:
        return "ERROR: " + json.dumps(d, ensure_ascii=False)[:300]
    return d["choices"][0]["message"]["content"]


cases = [
    ("① 干净历史 + 温度2.0", 2.0, []),
    ("② 历史里带一条糊掉的话 + 温度2.0", 2.0, [{"role": "assistant", "content": poisoned}]),
    ("③ 历史里带糊掉的话 + 温度1.0 + 惩罚", 1.0, [{"role": "assistant", "content": poisoned}]),
    ("④ 历史里带糊掉的话 + 温度1.2 + 惩罚", 1.2, [{"role": "assistant", "content": poisoned}]),
]

for name, temp, extra in cases:
    payload = {
        "model": "deepseek-chat",
        "temperature": temp,
        "max_tokens": 300,
        "stream": False,
        "messages": [{"role": "system", "content": system}] + extra + [{"role": "user", "content": user}],
    }
    if "惩罚" in name:
        payload["frequency_penalty"] = 0.3
        payload["presence_penalty"] = 0.2
    print("=" * 18, name, "=" * 18)
    print(call(payload))
    print()
