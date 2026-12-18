"""单聊完整链路的 mock 服务：返回手机端 JSON Output 协议。

启动：
    python examples/mock_companion.py 127.0.0.1 18081

配合 smoke_companion.toml：
- 用户输入含「画」→ 返回 image 数组（svg），客户端应保存到角色 images 目录；
- 用户输入含「表白/在一起」→ 返回 relation + mood，客户端应演化好感度/关系；
- 普通输入 → 返回带关系/情绪档位的 JSON text。

用于验证：提示词组装、JSON 回复解析、情绪/关系演化、图片落盘、会话持久化。
"""
import json
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def do_POST(self):
        if not self.path.endswith("/chat/completions"):
            self.send_error(404)
            return
        length = int(self.headers.get("Content-Length", 0))
        body = json.loads(self.rfile.read(length) or b"{}")
        messages = body.get("messages", [])
        stream = body.get("stream", False)

        user_text = ""
        for m in messages:
            if m.get("role") == "user" and m.get("content"):
                user_text = m["content"]
        head = user_text.split("\n</system-reminder>")[-1].split("<system-reminder>")[0].strip()
        system_text = next((m.get("content", "") for m in messages if m.get("role") == "system"), "")

        # 摘要请求：system 含「滚动摘要」且键名是 summary_roll_system 的措辞
        if "帮用户整理一段单聊的滚动摘要" in system_text:
            content = "当前仍成立：两人是朋友，喜欢猫 过往：聊过天气 核心信息点：朋友、喜欢猫"

        # 工具轮：工具结果已回填就正常作答
        elif any(m.get("role") == "tool" for m in messages):
            content = json.dumps({"text": "查好了，是下午三点。", "silent": False}, ensure_ascii=False)

        # 画图
        elif "画" in head:
            svg = ('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">'
                   '<rect width="200" height="120" rx="12" fill="#E1F4FF"/>'
                   '<text x="100" y="68" font-size="18" text-anchor="middle" fill="#0096D6">给你画的小猫</text></svg>')
            content = json.dumps({
                "text": "给你画了一只小猫～",
                "silent": False,
                "image": [{"type": "svg", "content": svg}],
            }, ensure_ascii=False)

        # 表白/关系变化
        elif "在一起" in head or "表白" in head:
            content = json.dumps({
                "text": "好呀，我也愿意。",
                "silent": False,
                "relation": {"kind": "LOVER", "delta": 20, "reason": "用户明确表白"},
                "mood": {"v": 0.8, "a": 0.6, "cause": "对方", "why": "对方终于说出来了"},
            }, ensure_ascii=False)

        # 伤害输入 → 客户端 appraise 兜底（模型只给普通文本）
        elif "滚开" in head or "讨厌你" in head:
            content = json.dumps({"text": "……", "silent": False}, ensure_ascii=False)

        # 默认回复：把看到的人格要点回显，验证提示词注入
        else:
            tags = []
            if "互动风格：" in system_text:
                for line in system_text.splitlines():
                    if line.startswith("互动风格：") or line.startswith("关系动态：") or line.startswith("性格强度：") or line.startswith("人格类型："):
                        tags.append(line.strip())
            prefix = " [system人格:" + "|".join(tags) + "]" if tags else ""
            content = json.dumps({
                "text": "嗯，我在听。" + head[:20] + prefix,
                "silent": False,
            }, ensure_ascii=False)

        if stream:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.end_headers()
            for i in range(0, len(content), 4):
                self._sse({"choices": [{"delta": {"content": content[i:i+4]}, "finish_reason": None}]})
                time.sleep(0.005)
            self._sse({"choices": [{"delta": {}, "finish_reason": "stop"}]})
            self.wfile.write(b"data: [DONE]\n\n")
            self.wfile.flush()
        else:
            data = json.dumps({"choices": [{"message": {"role": "assistant", "content": content}, "finish_reason": "stop"}]}, ensure_ascii=False).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    def _sse(self, obj):
        payload = ("data: " + json.dumps(obj, ensure_ascii=False) + "\n\n").encode()
        self.wfile.write(payload)
        self.wfile.flush()


if __name__ == "__main__":
    host = sys.argv[1] if len(sys.argv) > 1 else "127.0.0.1"
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 18081
    print(f"mock companion on http://{host}:{port}/v1", flush=True)
    ThreadingHTTPServer((host, port), Handler).serve_forever()
