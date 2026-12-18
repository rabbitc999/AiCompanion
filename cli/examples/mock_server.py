"""本地 OpenAI 兼容 mock 服务，仅用于冒烟测试，不依赖真实 API Key。

启动：
    python examples/mock_server.py 127.0.0.1 18080

然后把 config.toml 改成：
    [api]
    base_url = "http://127.0.0.1:18080/v1"
    api_key = "test"
    model = "mock"
    stream = true

行为：
- 用户输入含「几点/时间」→ 返回 current_time 工具调用（走插件工具循环）；
- 用户输入含「记住」→ 返回 note_save 工具调用；
- 其它 → 流式回显一句带前缀的话。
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

        # 最后一条 user 消息就是要回应的输入。
        user_text = ""
        for m in messages:
            if m.get("role") == "user" and m.get("content"):
                user_text = m["content"]
        # 去掉客户端注入块，避免误判。
        head = user_text.split("\n\n<client-context>")[0].strip()

        # 工具结果已回来就作答，不再重复发工具调用（否则会无限循环）。
        tool_msgs = [m for m in messages if m.get("role") == "tool"]
        tools_offered = bool(body.get("tools"))
        tool_calls = None
        if not tool_msgs and tools_offered:
            if "几点" in head or "时间" in head:
                tool_calls = [{
                    "id": "call_time_1", "type": "function",
                    "function": {"name": "current_time", "arguments": "{}"},
                }]
            elif "记住" in head:
                tool_calls = [{
                    "id": "call_note_1", "type": "function",
                    "function": {"name": "note_save", "arguments": json.dumps({"key": "颜色", "value": "靛蓝"}, ensure_ascii=False)},
                }]

        if tool_msgs:
            content = "收到工具结果：" + str(tool_msgs[-1].get("content", ""))[:200]
        elif tool_calls:
            content = ""
        else:
            system_text = next((m.get("content", "") for m in messages if m.get("role") == "system"), "")
            tags = []
            if "用户之前记下的事" in system_text:
                tags.append("记忆注入")
            if "【语言增强】" in system_text:
                tags.append("风格注入")
            if "当前时间" in system_text or "host_now" in system_text:
                tags.append("问候注入")
            tag = (" [system含" + "/".join(tags) + "]") if tags else ""
            content = f"你刚才说：{head[:40]}{tag}"

        if stream:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.end_headers()
            if tool_calls:
                chunks = [{"index": 0, "id": c["id"], "type": "function",
                           "function": {"name": c["function"]["name"], "arguments": c["function"]["arguments"]}}
                          for c in tool_calls]
                self._sse({"choices": [{"delta": {"content": None, "tool_calls": chunks}, "finish_reason": None}]})
                self._sse({"choices": [{"delta": {}, "finish_reason": "tool_calls"}]})
            else:
                for i in range(0, len(content), 4):
                    self._sse({"choices": [{"delta": {"content": content[i:i+4]}, "finish_reason": None}]})
                    time.sleep(0.01)
                self._sse({"choices": [{"delta": {}, "finish_reason": "stop"}]})
            self.wfile.write(b"data: [DONE]\n\n")
            self.wfile.flush()
        else:
            msg = {"role": "assistant", "content": content}
            if tool_calls:
                msg["tool_calls"] = tool_calls
            resp = {"choices": [{"message": msg, "finish_reason": "tool_calls" if tool_calls else "stop"}]}
            data = json.dumps(resp, ensure_ascii=False).encode()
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
    port = int(sys.argv[2]) if len(sys.argv) > 2 else 18080
    print(f"mock server on http://{host}:{port}/v1", flush=True)
    ThreadingHTTPServer((host, port), Handler).serve_forever()
