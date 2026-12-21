# -*- coding: utf-8 -*-
"""本地假 AI 服务器：不连外网、不花 token 也能把聊天、记忆、画像、群聊跑通。

为什么不用 `mock://group`：那个假模型只替换了群聊生成器内部，测不到真东西——
真的 HTTP、真的 SSE 分片、真的 prompt 组装、真的超时和取消。这个服务器全都走真的。

只用标准库（http.server + json），不装任何依赖。Python 3.8+。

用法：
    python tools/mock_ai_server.py                     # 监听 0.0.0.0:8000
    python tools/mock_ai_server.py --port 9000
    python tools/mock_ai_server.py --delay 60 --chunk 2
    python tools/mock_ai_server.py --reverse           # 顺手 adb reverse，USB 连着最省事
    python tools/mock_ai_server.py --dump tools/out/prompts   # 把每次请求存成 json 便于查 prompt

App 里怎么配（设置 → AI 服务 → 新增，协议选「OpenAI 兼容」）：
    baseUrl: http://127.0.0.1:8000/v1      ← 用了 --reverse，或 `adb reverse tcp:8000 tcp:8000`
             http://<电脑局域网 IP>:8000/v1  ← 同一个 Wi-Fi
    model:   随便填（mock-chat）
    apiKey:  随便填（服务器不校验，只记录「带没带」）

触发词：写在发出去的那句话里，服务器会按词切换行为
    #error  → 返回 500（测错误提示）
    #auth   → 返回 401（测 Key 错误）
    #busy   → 返回 429（测限流与重试）
    #slow   → 每个分片间隔 1 秒（测加载态、取消）
    #long   → 回 800 字长文（测长消息滚动）
    #think  → 先吐思维链再吐正文（测「思考中」）
    #dirty  → 流里插一条坏分片（测客户端的 SSE 容错）
    #img    → 报告这次收到几张图（测 vision 请求）
    #file   → 报告这次收到几份文件、各多少字（测文件注入）
    #mood   → 回一句带 <<MOOD:...>> 哨兵的话（测情绪解析与剥离）

自动判定：
    群聊 prompt（含 {"speak"）→ 回合法 JSON，群聊才走得下去
    其他要求 JSON 的调用（记忆抽取 / 画像分析）→ 回 "[]"，表示「没什么新东西」
"""

import argparse
import json
import os
import random
import re
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ID_PREFIX = "chatcmpl-mock-"
STARTED_AT = time.time()

# 统计
STATS = {"requests": 0, "streams": 0, "chunks": 0, "errors": 0}
LOCK = threading.Lock()
# dump 文件名的序号：独立计数器，用请求数当序号会在并发时撞名
DUMP_SEQ = 0

# 通用的「像个人」的短回复。故意短：长回复会掩盖 UI 的排版问题
REPLIES = [
    "在呢，你刚说的「{q}」我听着呢。",
    "嗯，「{q}」……我记住了。",
    "你这么说，我有点想笑。{q} 是吧？",
    "好呀，那我们就按你说的来。",
    "等一下，让我想想你说的「{q}」。",
    "我懂你意思了，不用解释那么多。",
    "听你这么讲，我心情都好了点。",
    "嗯哼，继续说，我在。",
]

THINKING_SCRIPT = [
    "先看看对方这句话的情绪。",
    "好像是有点累了，别急着讲道理。",
    "回得短一点，别像客服。",
]


# ---------------------------------------------------------------- 工具函数


def flatten(content):
    """OpenAI 的 content 既可能是字符串，也可能是分段数组（带图片）。"""
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts = []
        for seg in content:
            if isinstance(seg, dict) and seg.get("type") == "text":
                parts.append(seg.get("text") or "")
        return "\n".join(parts)
    return ""


def count_images(messages):
    """统计所有消息 content 分段里 image_url 图片块的总数。"""
    n = 0
    for m in messages:
        c = m.get("content")
        if isinstance(c, list):
            n += sum(1 for seg in c if isinstance(seg, dict) and seg.get("type") == "image_url")
    return n


def last_user_text(messages):
    """返回最后一条 user 消息的正文；没有则空串。"""
    for m in reversed(messages):
        if m.get("role") == "user":
            return flatten(m.get("content"))
    return ""


def system_text(messages):
    """把所有 system 消息正文用换行拼接返回。"""
    return "\n".join(flatten(m.get("content")) for m in messages if m.get("role") == "system")


def wants_group_json(text):
    """群聊 prompt 里必须带输出格式 `{"speak": ...}`，用这个当指纹。"""
    return '"speak"' in text or "speak\":" in text


def quote_of(text, limit=18):
    """把文本压成单行并截到 limit 字作引用，空文本返回「你」。"""
    one = " ".join(text.split())
    if not one:
        return "你"
    return one[:limit] + ("…" if len(one) > limit else "")


def file_report(messages):
    """数一数请求里带了几个文件块，报名字、体量和正文总字数。

    这是「文件能力」的验收工具：App 里发一份 txt/docx/xlsx，服务端日志和这条回复
    都能立刻告诉你「文件到底有没有进 prompt、进去多少字」。
    """
    text = "\n".join(flatten(m.get("content")) for m in messages)
    heads = re.findall(r"【文件: ([^（】]+)（([^）]*)）】", text)
    if not heads:
        return "这次没收到文件块，只有文字和/或图片。"
    parts = []
    for i, (name, size) in enumerate(heads):
        # 正文夹在【文件: ...】和【文件到此结束】之间
        m = re.search(r"【文件: " + re.escape(name) + r".*?】\n(.*?)【文件到此结束】", text, re.S)
        body = m.group(1) if m else ""
        parts.append("第 %d 份「%s」(%s)，正文 %d 字" % (i + 1, name, size, len(body)))
    total = sum(len(x) for x in re.findall(r"】\n(.*?)【文件到此结束】", text, re.S))
    return "收到 %d 个文件：%s。文件正文合计 %d 字。" % (len(heads), "；".join(parts), total)


def build_reply(messages):
    """返回 (思维链文本, 正文)。正文永远非空，否则客户端会以为「回复为空」。"""
    user = last_user_text(messages)
    sys_text = system_text(messages)
    imgs = count_images(messages)

    if "#file" in user:
        return "", file_report(messages)

    if "#mood" in user:
        return "", "嗯，我听见了。<<MOOD:v=-0.4,a=0.6,cause=对方,why=我觉得她根本不在乎我>>"

    if "#img" in user:
        body = "这次一共收到 %d 张图。" % imgs if imgs else "你这条没带图，我这边只看到文字。"
        return "", body

    # 「转发摘要任务」：返回一份固定的第三人称要点，让 App 的摘要→注入链路能端到端跑通
    if "【转发摘要任务】" in sys_text or "【转发摘要任务】" in user:
        return "", json.dumps({
            "people": "用户和另一位角色",
            "relationship": "普通朋友，关系还算轻松",
            "events": "他们聊了周末安排，用户提到最近工作很累，想早点休息。",
            "groupContext": "群里有三个人，气氛比较随意。" if "群聊" in sys_text else "",
        }, ensure_ascii=False)

    # 群聊：必须回合法 JSON，否则 GroupReply 解析失败整轮就停了
    if wants_group_json(sys_text) or wants_group_json(user):
        text = random.choice(["（mock）我先说一句。", "嗯，我同意。", "这事我不太想聊。"])
        return "", json.dumps({"speak": True, "text": text, "next": ""}, ensure_ascii=False)

    # 记忆抽取 / 画像分析这类「要 JSON 的后台任务」：回空数组 = 没有新内容
    if "JSON" in sys_text and not any(k in sys_text for k in ("扮演", "对话", "伴侣")):
        return "", "[]"

    body = random.choice(REPLIES).format(q=quote_of(user))
    if "#long" in user:
        body = body + "\n\n" + ("这是一段用来测试长消息排版与滚动的内容。" * 30)
    return "".join(THINKING_SCRIPT), body


def apply_keyword_overrides(user_text, delay_ms):
    """触发词换行为。返回 (状态码, 每片延迟毫秒, 是否插坏分片)。"""
    status, delay, dirty = 200, delay_ms, False
    if "#error" in user_text:
        status = 500
    elif "#auth" in user_text:
        status = 401
    elif "#busy" in user_text:
        status = 429
    if "#slow" in user_text:
        delay = 1000
    if "#dirty" in user_text:
        dirty = True
    return status, delay, dirty


def chunk_text(text, size):
    """把文本按 size 切片；空文本返回单元素空串列表。"""
    return [text[i:i + size] for i in range(0, len(text), size)] or [""]


def make_chunks(reasoning, body, size, thinking):
    """拼成 SSE 分片序列：思维链在前，正文在后。"""
    chunks = []
    if thinking and reasoning:
        for piece in chunk_text(reasoning, size):
            chunks.append({"reasoning_content": piece})
    for piece in chunk_text(body, size):
        chunks.append({"content": piece})
    return chunks


# ---------------------------------------------------------------- 服务器


class Handler(BaseHTTPRequestHandler):
    """模拟 OpenAI 兼容接口的请求处理器：按关键字返回不同回复并支持 SSE 流式。"""
    protocol_version = "HTTP/1.1"
    server_version = "MockAiServer/1.0"

    # 关掉默认的访问日志：BaseHTTPRequestHandler 的 log_request(code,size) 名字
    # 已经被 http.server 内部占用了，所以自定义的日志方法叫 log_call，别重名。
    def log_message(self, fmt, *args):
        """禁用默认访问日志（自定义日志走 log_call，避免与内部方法重名）。"""
        pass

    def handle(self):
        """客户端提前断开是正常现象（App 点「停止」、测试跑完就关连接），
        不该打一屏 traceback 吓人。"""
        try:
            super().handle()
        except (ConnectionResetError, BrokenPipeError):
            pass

    # ---------- 写响应 ----------

    def _json(self, code, obj):
        """以 JSON 一次性响应请求（说完即关连接，避免 keep-alive 空转）。"""
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        # 一次性响应，说完就关：省得 keep-alive 连接空转，导致上面的 ConnectionReset
        self.send_header("Connection", "close")
        self.close_connection = True
        self.end_headers()
        self.wfile.write(body)

    def _error(self, code, message, etype="invalid_request_error"):
        """累计错误数并回一个 OpenAI 风格的错误 JSON。"""
        with LOCK:
            STATS["errors"] += 1
        self._json(code, {"error": {"message": message, "type": etype, "code": str(code)}})

    def _start_sse(self):
        """发起 SSE 流式响应：返回 200 并设置 chunked 传输头。"""
        # HTTP/1.1 下没有 Content-Length 就必须 chunked，否则客户端会一直等
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Transfer-Encoding", "chunked")
        self.send_header("Connection", "keep-alive")
        self.end_headers()

    def _write_chunk(self, text):
        """写入一个 chunked 编码的 SSE 数据块并立即刷新。"""
        data = text.encode("utf-8")
        self.wfile.write(b"%x\r\n" % len(data) + data + b"\r\n")
        self.wfile.flush()

    def _end_chunks(self):
        """写入 chunked 终止块（0 长度），结束 SSE 流。"""
        self.wfile.write(b"0\r\n\r\n")
        self.wfile.flush()

    # ---------- 路由 ----------

    def do_GET(self):
        """处理 GET：/v1/models 返回模型列表，/healthz 返回运行状态，其余 404。"""
        path = self.path.split("?")[0].rstrip("/") or "/"
        if path in ("/v1/models", "/models"):
            now = int(time.time())
            self._json(200, {
                "object": "list",
                "data": [{
                    "id": "mock-chat",
                    "object": "model",
                    "created": now,
                    "owned_by": "mock",
                }],
            })
            return
        if path in ("/healthz", "/health", "/"):
            self._json(200, {
                "ok": True,
                "uptime_s": int(time.time() - STARTED_AT),
                "stats": STATS,
                "hint": "把 App 的 baseUrl 指向 http://<本机IP>:<端口>/v1",
            })
            return
        self._error(404, "没有这个路径：%s" % self.path)

    def do_POST(self):
        """处理 POST chat/completions：解析 JSON 请求体并交给 _handle_chat。"""
        path = self.path.split("?")[0].rstrip("/")
        if path not in ("/v1/chat/completions", "/chat/completions", "/v1/completions"):
            self._error(404, "没有这个路径：%s（应该 POST /v1/chat/completions）" % self.path)
            return

        try:
            length = int(self.headers.get("Content-Length") or 0)
            raw = self.rfile.read(length) if length else b"{}"
            req = json.loads(raw.decode("utf-8"))
        except Exception as e:  # noqa: BLE001 请求体坏了就直接告诉他，别抛栈
            self._error(400, "请求体不是合法 JSON：%s" % e)
            return

        self._handle_chat(req, raw)

    # ---------- 核心 ----------

    def _handle_chat(self, req, raw):
        """核心处理：按关键字决定状态/延迟，生成回复并按流式或非流式返回。"""
        messages = req.get("messages") or []
        model = req.get("model") or "mock-chat"
        stream = bool(req.get("stream"))
        user = last_user_text(messages)
        imgs = count_images(messages)

        status, delay_ms, dirty = apply_keyword_overrides(user, self.server.delay_ms)
        # 先记一笔：报错也是「收到过请求」，不然统计会少一截
        with LOCK:
            STATS["requests"] += 1
        if status != 200:
            self.log_call(req, extra="→ %d（触发词）" % status)
            self._error(status, "mock 故意返回 %d（消息里写了 #关键字）" % status, "mock_error")
            return

        body_text = flatten(" ".join(str(m.get("content")) for m in messages))
        dump_path = self.dump_request(raw, req) if self.server.dump_dir else None
        self.log_call(req, extra=("→ dump %s" % dump_path) if dump_path else "")

        reasoning, reply = build_reply(messages)
        thinking = bool(req.get("thinking") and req.get("thinking", {}).get("type") == "enabled")
        has_key = bool(self.headers.get("Authorization"))

        if stream:
            with LOCK:
                STATS["streams"] += 1

        started = time.time()
        if not stream:
            # JSON 类回复（群聊 / 记忆抽取）不能加任何前缀，否则调用方解析失败
            # 协议行不能被加前缀：群聊 JSON、关系/情绪哨兵都要原样送达客户端
            protocol = reply[:1] in ("{", "[") or "<<MOOD:" in reply or "<<REL:" in reply
            content = reply if protocol else ("（mock / %s）" % model) + reply
            self._json(200, {
                "id": ID_PREFIX + str(int(started * 1000)),
                "object": "chat.completion",
                "created": int(started),
                "model": model,
                "choices": [{
                    "index": 0,
                    "message": {
                        "role": "assistant",
                        "content": content,
                        **({"reasoning_content": reasoning} if thinking else {}),
                    },
                    "finish_reason": "stop",
                }],
                "usage": {
                    "prompt_tokens": max(1, len(body_text) // 2),
                    "completion_tokens": max(1, len(content) // 2),
                    "total_tokens": max(2, (len(body_text) + len(content)) // 2),
                },
            })
            self._log_done(len(content), 0, time.time() - started, stream=False, key=has_key)
            return

        self._start_sse()
        rid = ID_PREFIX + str(int(started * 1000))
        chunks = make_chunks(reasoning, reply, self.server.chunk_size, thinking)
        sent = 0
        try:
            for i, piece in enumerate(chunks):
                if dirty and i == 2:
                    # 故意塞一条非 JSON 的脏分片：中转站真会这么干，客户端必须能跳过。
                    # 注意是「插一条」而不是「替换一条」，否则测的就不是容错而是丢字了。
                    self._write_chunk("data: 系统繁忙，请稍后重试\n\n")
                delta = {}
                if "reasoning_content" in piece:
                    delta = {"reasoning_content": piece["reasoning_content"]}
                else:
                    delta = {"content": piece["content"]}
                    sent += len(piece["content"])
                payload = {
                    "id": rid,
                    "object": "chat.completion.chunk",
                    "created": int(started),
                    "model": model,
                    "choices": [{"index": 0, "delta": delta, "finish_reason": None}],
                }
                self._write_chunk("data: " + json.dumps(payload, ensure_ascii=False) + "\n\n")
                with LOCK:
                    STATS["chunks"] += 1
                if delay_ms:
                    time.sleep(delay_ms / 1000.0)
            final = {
                "id": rid,
                "object": "chat.completion.chunk",
                "created": int(started),
                "model": model,
                "choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}],
            }
            self._write_chunk("data: " + json.dumps(final, ensure_ascii=False) + "\n\n")
            self._write_chunk("data: [DONE]\n\n")
            self._end_chunks()
        except (BrokenPipeError, ConnectionResetError):
            # 用户在手机上按了「停止」：正常现象，不算错误
            print("     ↳ 客户端断开（取消生成）")
            return
        except Exception as e:  # noqa: BLE001
            print("     ↳ 推送分片失败：%s" % e)
            return
        self._log_done(sent, len(chunks), time.time() - started, stream=True, key=has_key)

    # ---------- 日志 ----------

    def log_call(self, req, extra=""):
        """打印一行请求摘要日志；Key 只记录是否携带与长度，绝不打印内容。"""
        messages = req.get("messages") or []
        user = last_user_text(messages)
        roles = [m.get("role", "?") for m in messages]
        chars = sum(len(flatten(m.get("content"))) for m in messages)
        auth = self.headers.get("Authorization")
        print("[%s] POST %s  model=%s  msgs=%d(%s)  chars=%d  stream=%s  think=%s  img=%d  key=%s %s" % (
            time.strftime("%H:%M:%S"),
            self.path,
            req.get("model") or "-",
            len(messages),
            ",".join(roles[:6]) + ("…" if len(roles) > 6 else ""),
            chars,
            req.get("stream"),
            (req.get("thinking") or {}).get("type", "-"),
            count_images(messages),
            # Key 只记录「带没带」，绝不打印内容
            ("有(%d 字符)" % len(auth)) if auth else "无",
            extra,
        ))
        if user.strip():
            print("     ↳ 用户: %s" % quote_of(" ".join(user.split()), 60))

    def _log_done(self, chars, chunks, elapsed, stream, key):
        """打印一行回复完成日志：字数/耗时/分片数，并提示是否缺 Authorization 头。"""
        print("     ↳ 回复: %s / %d 字 / %.2fs%s" % (
            ("%d 片" % chunks) if stream else "整体",
            chars,
            elapsed,
            "" if key else "  ⚠ 这次没带 Authorization 头",
        ))

    def dump_request(self, raw, req):
        """把请求原文存成带序号的 json：查「可变区到底注入了什么」全靠它。"""
        global DUMP_SEQ
        try:
            os.makedirs(self.server.dump_dir, exist_ok=True)
            with LOCK:
                DUMP_SEQ += 1
                n = DUMP_SEQ
            name = "%04d-%s.json" % (n, time.strftime("%H%M%S"))
            path = os.path.join(self.server.dump_dir, name)
            with open(path, "w", encoding="utf-8") as f:
                json.dump(req, f, ensure_ascii=False, indent=2)
            return name
        except Exception as e:  # noqa: BLE001
            print("     ↳ dump 失败：%s" % e)
            return None


class Server(ThreadingHTTPServer):
    """多线程 HTTP 服务器，保存分片延迟/大小与请求落盘目录供 Handler 读取。"""
    daemon_threads = True
    allow_reuse_address = True

    def __init__(self, addr, handler, delay_ms, chunk_size, dump_dir):
        """以监听地址、处理器与分片/落盘参数构造服务器。"""
        super().__init__(addr, handler)
        self.delay_ms = delay_ms
        self.chunk_size = chunk_size
        self.dump_dir = dump_dir


def adb_reverse(port, serial=None):
    """手机用 127.0.0.1 就能连到电脑。USB 连着时比走局域网稳定。"""
    cmd = ["adb"] + (["-s", serial] if serial else []) + [
        "reverse", "tcp:%d" % port, "tcp:%d" % port,
    ]
    try:
        out = subprocess.run(cmd, capture_output=True, text=True,
                             env={**os.environ, "MSYS_NO_PATHCONV": "1"})
        if out.returncode == 0:
            print("adb reverse 已建立：手机上的 127.0.0.1:%d → 电脑的 %d" % (port, port))
            return True
        print("adb reverse 失败：%s" % (out.stderr or out.stdout).strip())
    except FileNotFoundError:
        print("找不到 adb，跳过 --reverse（手动执行：adb reverse tcp:%d tcp:%d）" % (port, port))
    return False


def local_ips():
    """猜几个局域网地址，方便在手机上填 baseUrl。

    只认 RFC1918 的私有段：这台机器装了虚拟网卡 / VPN（会冒出来 28.x.x.x 这种
    公网段的出口地址），直接取「出口网卡」会给手机一个连不上的地址。
    """
    import socket
    found = set()
    try:
        # 让内核选出口网卡（不会真的发包）
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        found.add(s.getsockname()[0])
        s.close()
    except Exception:  # noqa: BLE001
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            found.add(info[4][0])
    except Exception:  # noqa: BLE001
        pass

    def is_private(ip):
        """判断 IP 是否属于 RFC1918 私有网段（排除回环与链路本地）。"""
        if ip.startswith("127.") or ip.startswith("169.254."):
            return False
        if ip.startswith("10.") or ip.startswith("192.168."):
            return True
        parts = ip.split(".")
        return len(parts) == 4 and parts[0] == "172" and 16 <= int(parts[1]) <= 31

    private = sorted(ip for ip in found if is_private(ip))
    return private or sorted(found)


def main():
    """解析参数、启动 mock 服务器并打印统计，Ctrl-C 优雅退出。"""
    ap = argparse.ArgumentParser(
        description="本地假 AI 服务器（OpenAI 兼容，支持 SSE 流式）",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="触发词见文件顶部注释；Ctrl-C 退出并打印统计。",
    )
    ap.add_argument("--host", default="0.0.0.0", help="监听地址，默认 0.0.0.0")
    ap.add_argument("--port", type=int, default=8000, help="端口，默认 8000")
    ap.add_argument("--delay", type=int, default=25, help="每个分片之间的毫秒数，默认 25")
    ap.add_argument("--chunk", type=int, default=3, help="每个分片的字符数，默认 3")
    ap.add_argument("--dump", default="", help="把每次请求存成 json（目录，自动创建）")
    ap.add_argument("--reverse", action="store_true", help="启动后执行 adb reverse，手机用 127.0.0.1")
    ap.add_argument("--serial", default="", help="配合 --reverse 指定设备号")
    ap.add_argument("--seed", type=int, default=0, help="随机种子（固定回复便于对照）")
    args = ap.parse_args()

    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:  # noqa: BLE001
        pass
    if args.seed:
        random.seed(args.seed)

    srv = Server((args.host, args.port), Handler, args.delay, args.chunk, args.dump)
    print("mock AI 服务器已启动：")
    print("  本机:      http://127.0.0.1:%d/v1" % args.port)
    for ip in local_ips():
        print("  局域网:    http://%s:%d/v1" % (ip, args.port))
    print("  模型名:    mock-chat（填别的也行，原样回显）")
    print("  Key:       随便填，不校验")
    print("  分片:      %d 字/片，间隔 %dms" % (args.chunk, args.delay))
    if args.dump:
        print("  请求落盘:  %s" % os.path.abspath(args.dump))
    print("  Ctrl-C 退出。触发词：#error #auth #busy #slow #long #think #dirty #img")
    print("-" * 72)

    if args.reverse:
        adb_reverse(args.port, args.serial or None)

    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        srv.shutdown()
        print("-" * 72)
        print("共 %(requests)d 次请求，其中 %(streams)d 次流式、%(chunks)d 个分片、%(errors)d 次故意报错。" % STATS)


if __name__ == "__main__":
    main()
