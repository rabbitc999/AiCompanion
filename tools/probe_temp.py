import json, subprocess, sys

KEY = "sk-eb990fe4b1b74d9c89916d424b05f103"
URL = "https://api.deepseek.com/v1/chat/completions"

system = (
    "你是「阿离」，用户的 AI 伴侣角色。请始终以角色身份对话。\n"
    "互动风格：黏人、爱撒娇。\n"
    "对白要求：每次回复 1-4 句，像发微信一样自然。"
)
user = "（抱住你）今天好累啊"


def call(payload):
    p = subprocess.run(
        [
            "curl", "-s", "-m", "90", URL,
            "-H", "Content-Type: application/json",
            "-H", f"Authorization: Bearer {KEY}",
            "-d", json.dumps(payload, ensure_ascii=False).encode("utf-8").decode("utf-8"),
        ],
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


base = {
    "model": "deepseek-chat",
    "max_tokens": 220,
    "stream": False,
    "messages": [
        {"role": "system", "content": system},
        {"role": "user", "content": user},
    ],
}

for temp in (2.0, 1.0):
    payload = dict(base, temperature=temp)
    print(f"===== temperature={temp} =====")
    print(call(payload))
    print()
