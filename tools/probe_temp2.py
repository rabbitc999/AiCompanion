import json, subprocess

KEY = "sk-eb990fe4b1b74d9c89916d424b05f103"
URL = "https://api.deepseek.com/v1/chat/completions"

system = (
    "你是「阿离」，用户的 AI 伴侣角色。请始终以角色身份对话。\n"
    "互动风格：黏人、爱撒娇、爱闹小脾气。\n"
    "性格强度：主动程度很高(90/100)，黏人程度很高(95/100)，毒舌程度中等(55/100)。\n"
    "对话表达：多用括号写动作，语气亲昵。\n"
)

user = "（抱住你）今天好累啊，抱着我说会话吧，别停"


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
    c = d["choices"][0]
    return c["message"]["content"] + f"\n[finish={c.get('finish_reason')}]"


base = {
    "model": "deepseek-chat",
    "max_tokens": 700,
    "stream": False,
    "messages": [
        {"role": "system", "content": system},
        {"role": "user", "content": user},
    ],
}

cases = [
    ("温度 2.0（当前设置）", dict(base, temperature=2.0)),
    ("温度 1.0 + 频率惩罚 0.3", dict(base, temperature=1.0, frequency_penalty=0.3, presence_penalty=0.2)),
]

for name, payload in cases:
    print("=" * 20, name, "=" * 20)
    print(call(payload))
    print()
