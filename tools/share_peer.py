# -*- coding: utf-8 -*-
"""陪伴Ta 的「局域网角色分享」电脑端 —— 收手机发来的角色 / 群聊设定。

为什么要有这个：
  手机之间互传只能看到对方在 App 里落库的结果，调试协议细节很不方便。
  这个脚本用**同一套二进制协议**和手机对打，能把你收到的包原样落成 JSON，
  方便检查「到底发了什么、有没有漏发消息 / 漏发 API Key」。

安全边界（和手机端一致）：
  - 本脚本只收不推，收到的数据写到你指定的目录，不联网、不上传；
  - 包里本来就没有 API Key 与消息记录（见 SharePackage），脚本也不会去猜。

用法：
  # 1) 先在本机监听，等手机来连
  python tools/share_peer.py listen

  # 2) 自动发现局域网里的设备（和手机同一 Wi-Fi，或模拟器 + adb forward）
  python tools/share_peer.py discover

  # 3) 手动推一个示例角色包给手机（手机要打开「分享 AI 角色」页，接收开着）
  python tools/share_peer.py push 192.168.1.20

规则：
  - 手机上打开「设置 → 分享 AI 角色」，接收开关会自动打开；
  - 手机发给你：在手机上勾选内容 → 选这台电脑（discover 里能看到）→ 发送；
  - 电脑收：listen 模式下会把收到的包写进 tools/out/shares/。

协议：帧 = [4 字节小端长度][payload]，payload[0] 是消息类型。
      与 core/share/ShareProtocol.kt 一一对应。
"""

import json
import os
import socket
import struct
import sys
import time
import uuid

# ==================== 协议常量（与 ShareProtocol.kt 对齐）====================

TCP_PORT = 28300
UDP_PORT = 28301
DISCOVER_PREFIX = "AIC_DISCOVER"

MSG_DISCOVERY = 0x01
MSG_HELLO = 0x02
MSG_PUSH_PACKAGE = 0x03
MSG_RESULT = 0x04
MSG_PING = 0x05
MSG_PONG = 0x06
MSG_BYE = 0x07

MAX_FRAME = 16 * 1024 * 1024

MSG_NAMES = {
    MSG_DISCOVERY: "DISCOVERY",
    MSG_HELLO: "HELLO",
    MSG_PUSH_PACKAGE: "PUSH_PACKAGE",
    MSG_RESULT: "RESULT",
    MSG_PING: "PING",
    MSG_PONG: "PONG",
    MSG_BYE: "BYE",
}

OUT_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "out", "shares")


# ==================== 帧收发 ====================

def recv_exact(sock, n):
    """从 socket 精确读取 n 字节；对端提前断开返回 None。"""
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            return None
        buf += chunk
    return buf


def read_frame(sock):
    """返回 payload（含类型字节）；断开或畸形返回 None。"""
    head = recv_exact(sock, 4)
    if not head:
        return None
    (length,) = struct.unpack("<i", head)
    if length <= 0 or length > MAX_FRAME:
        return None
    return recv_exact(sock, length)


def send_frame(sock, payload):
    """按 4 字节小端长度前缀 + payload 的格式发送一帧。"""
    sock.sendall(struct.pack("<i", len(payload)) + payload)


# ==================== 组包 ====================

def pack_hello(name, share_id):
    """组 HELLO 帧：类型字节 + 名字长度/名字 + 分享 id 长度/id。"""
    n = name.encode("utf-8")
    i = share_id.encode("utf-8")
    return bytes([MSG_HELLO]) + struct.pack("<H", len(n)) + n + struct.pack("<H", len(i)) + i


def pack_push(package_dict):
    """把分享包字典序列化为 JSON 并组 PUSH_PACKAGE 帧。"""
    raw = json.dumps(package_dict, ensure_ascii=False).encode("utf-8")
    return bytes([MSG_PUSH_PACKAGE]) + struct.pack("<i", len(raw)) + raw


def pack_result(ok, message):
    """组 RESULT 帧：类型字节 + 成功标志 + 消息长度/消息。"""
    raw = message.encode("utf-8")
    return bytes([MSG_RESULT, 1 if ok else 0]) + struct.pack("<H", len(raw)) + raw


def discovery_packet(port, name, share_id):
    """生成 UDP 发现广播报文：前缀|端口|名字|分享 id。"""
    return ("%s|%d|%s|%s" % (DISCOVER_PREFIX, port, name, share_id)).encode("utf-8")


# ==================== 解包 ====================

def read_short_string(body, offset):
    """从 offset 读取 2 字节长度前缀的 UTF-8 字符串；越界或非法返回空串。"""
    if len(body) < offset + 2:
        return ""
    (n,) = struct.unpack("<H", body[offset:offset + 2])
    start = offset + 2
    if n <= 0 or len(body) < start + n:
        return ""
    return body[start:start + n].decode("utf-8", "replace")


def read_sized_string(body, offset):
    """从 offset 读取 4 字节长度前缀的 UTF-8 字符串；越界或非法返回 None。"""
    if len(body) < offset + 4:
        return None
    (n,) = struct.unpack("<i", body[offset:offset + 4])
    start = offset + 4
    if n < 0 or len(body) < start + n:
        return None
    return body[start:start + n].decode("utf-8", "replace")


def parse_hello(body):
    """解析 HELLO 帧负载，返回 (名字, 分享 id)。"""
    name = read_short_string(body, 1)
    offset = 1 + 2 + len(name.encode("utf-8"))
    return name, read_short_string(body, offset)


def parse_discovery(text):
    """解析 UDP 发现报文；格式不符返回 None，否则返回含 port/name/id 的字典。"""
    if not text.startswith(DISCOVER_PREFIX + "|"):
        return None
    parts = text.split("|")
    if len(parts) < 4:
        return None
    try:
        port = int(parts[1])
    except ValueError:
        return None
    return {"port": port, "name": parts[2], "id": parts[3]}


def describe(payload):
    """把一帧负载解读为 (消息名, 附加说明) 供日志打印。"""
    t = payload[0]
    name = MSG_NAMES.get(t, "0x%02x" % t)
    extra = ""
    if t == MSG_HELLO:
        who, sid = parse_hello(payload)
        extra = "来自「%s」id=%s" % (who, sid)
    elif t == MSG_PUSH_PACKAGE:
        text = read_sized_string(payload, 1)
        if text:
            try:
                obj = json.loads(text)
                n_companion = len(obj.get("companions") or [])
                n_group = len(obj.get("groups") or [])
                extra = "%d 字节 · %d 角色 / %d 群聊" % (len(text), n_companion, n_group)
            except ValueError:
                extra = "%d 字节（JSON 解析失败）" % len(text)
        else:
            extra = "数据损坏"
    elif t == MSG_RESULT:
        ok = payload[1] == 1 if len(payload) > 1 else False
        extra = ("成功" if ok else "失败") + "：" + read_short_string(payload, 2)
    return name, extra


# ==================== 安全自检 ====================

def audit(package):
    """检查收到的包有没有本该被排除的东西。返回问题列表（空 = 干净）。"""
    problems = []
    text = json.dumps(package, ensure_ascii=False).lower()
    for forbidden in ("apikey", "api_key", "provider", "messages", "attachment"):
        if forbidden in text:
            problems.append("包里出现了 %s 字样" % forbidden)
    for c in package.get("companions") or []:
        if "boundProviderId" in c:
            problems.append("角色 %s 带了服务绑定" % c.get("name"))
    return problems


# ==================== 三种模式 ====================

def run_listen():
    """监听模式：接收手机推送的分享包，安全自检后写入 OUT_DIR 并回 RESULT。"""
    os.makedirs(OUT_DIR, exist_ok=True)
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", TCP_PORT))
    srv.listen(4)
    print("[listen] 监听 0.0.0.0:%d" % TCP_PORT)
    print("[listen] 在手机上打开「设置 → 分享 AI 角色」，勾选内容 → 选这台电脑 → 发送")
    print("[listen] 收到的包会写进 %s" % OUT_DIR)
    while True:
        conn, addr = srv.accept()
        print("\n[listen] 手机已连接 %s:%d" % addr)
        conn.settimeout(30)
        try:
            payload = read_frame(conn)
            if not payload:
                print("[listen] 没收到握手就断了")
                conn.close()
                continue
            print("[listen] <- %s %s" % describe(payload))
            if payload[0] != MSG_HELLO:
                send_frame(conn, pack_result(False, "没有握手"))
                conn.close()
                continue
            peer_name, peer_id = parse_hello(payload)

            payload = read_frame(conn)
            if not payload or payload[0] != MSG_PUSH_PACKAGE:
                send_frame(conn, pack_result(False, "没有收到数据包"))
                conn.close()
                continue
            name, extra = describe(payload)
            print("[listen] <- %s %s" % (name, extra))

            text = read_sized_string(payload, 1)
            package = json.loads(text)
            problems = audit(package)
            if problems:
                print("[listen] ⚠ 安全自检发现问题：")
                for p in problems:
                    print("        - " + p)
            else:
                print("[listen] ✅ 安全自检通过：没有 API Key、没有消息记录")

            stamp = time.strftime("%Y%m%d-%H%M%S")
            safe_peer = "".join(ch for ch in peer_name if ch.isalnum() or ch in "-_") or "peer"
            out = os.path.join(OUT_DIR, "%s-%s.json" % (stamp, safe_peer))
            with open(out, "w", encoding="utf-8") as f:
                json.dump(
                    {
                        "receivedAt": int(time.time() * 1000),
                        "fromName": peer_name,
                        "fromId": peer_id,
                        "peerAddress": "%s:%d" % addr,
                        "package": package,
                    },
                    f,
                    ensure_ascii=False,
                    indent=2,
                )
            print("[listen] 已保存 %s" % out)
            print("[listen]   内容：%d 个角色、%d 个群聊" % (
                len(package.get("companions") or []), len(package.get("groups") or [])))

            send_frame(conn, pack_result(True, "电脑端已收到：%d 角色 / %d 群聊" % (
                len(package.get("companions") or []), len(package.get("groups") or []))))
        except Exception as e:
            print("[listen] 出错：%s" % e)
            try:
                send_frame(conn, pack_result(False, str(e)))
            except Exception:
                pass
        finally:
            conn.close()


def run_discover(timeout=10):
    """发现模式：UDP 广播探测局域网内的设备，timeout 秒后汇总结果。"""
    """广播发现请求，列出同一局域网里开着分享页的设备。"""
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.settimeout(1.0)
    me = "pc-" + uuid.uuid4().hex[:8]
    pkt = discovery_packet(TCP_PORT, "电脑端（%s）" % socket.gethostname(), me)

    targets = ["255.255.255.255"]
    try:
        import subprocess
        out = subprocess.run(["ipconfig"], capture_output=True, text=True, encoding="gbk", errors="ignore").stdout
        import re
        for m in re.finditer(r"IPv4[^\d]*([\d.]+).*?子网掩码[^\d]*([\d.]+)", out, re.S):
            ip, mask = m.group(1), m.group(2)
            try:
                o1 = [int(x) for x in ip.split(".")]
                o2 = [int(x) for x in mask.split(".")]
                bcast = ".".join(str(a | (~b & 255)) for a, b in zip(o1, o2))
                targets.append(bcast)
            except Exception:
                pass
    except Exception:
        pass

    print("[discover] 正在广播到：%s" % ", ".join(sorted(set(targets))))
    for t in set(targets):
        try:
            sock.sendto(pkt, (t, UDP_PORT))
        except Exception:
            pass

    found = {}
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            data, addr = sock.recvfrom(512)
        except socket.timeout:
            # 再广播一轮，避免丢包
            for t in set(targets):
                try:
                    sock.sendto(pkt, (t, UDP_PORT))
                except Exception:
                    pass
            continue
        info = parse_discovery(data.decode("utf-8", "replace").strip())
        if not info or info["id"] == me:
            continue
        found[info["id"]] = (info, addr[0])
        print("[discover] 发现 %s  %s:%d" % (info["name"], addr[0], info["port"]))

    sock.close()
    if not found:
        print("[discover] 没发现设备。检查：手机和电脑是否同一 Wi-Fi、手机是否打开了分享页、")
        print("           路由器是否开了「AP 隔离」。模拟器请用：adb forward tcp:28300 tcp:28300")
        return []
    return list(found.values())


def demo_package():
    """构造一个用于测试的最小示例分享包字典。"""
    return {
        "version": 1,
        "senderName": "电脑端演示",
        "senderId": "pc-demo",
        "sentAt": int(time.time() * 1000),
        # 注意：这里刻意不写 boundProviderId —— 协议里本来就没有这个字段。
        "companions": [
            {
                "name": "电脑端小助手",
                "personalityJson": json.dumps({"styles": ["理性"], "emotions": ["冷静"]}, ensure_ascii=False),
                "relationshipStage": "初识",
                "avatarBase64": "",
                "avatarExt": "jpg",
            }
        ],
        "groups": [
            {
                "title": "电脑端的群",
                "topic": "验证分享协议",
                "setting": "这是一次来自电脑端的协议验证",
                "maxRounds": 6,
                "avatarBase64": "",
                "members": [
                    {
                        "name": "电脑端小助手",
                        "personalityJson": json.dumps({"styles": ["理性"]}, ensure_ascii=False),
                        "relationshipStage": "初识",
                        "role": "host",
                        "stance": "我负责在电脑端发号施令",
                        "sortOrder": 0,
                        "avatarBase64": "",
                        "avatarExt": "jpg",
                    }
                ],
            }
        ],
    }


def run_push(host, port=TCP_PORT):
    """推送模式：把 demo 包通过 TCP 发送给指定主机，完成握手与结果确认。"""
    sock = socket.create_connection((host, port), timeout=10)
    sock.settimeout(30)
    print("[push] 已连接 %s:%d" % (host, port))
    send_frame(sock, pack_hello("电脑端", "pc-" + uuid.uuid4().hex[:8]))
    pkg = demo_package()
    print("[push] 发送：%d 角色 / %d 群聊" % (len(pkg["companions"]), len(pkg["groups"])))
    send_frame(sock, pack_push(pkg))
    payload = read_frame(sock)
    if payload:
        name, extra = describe(payload)
        print("[push] <- %s %s" % (name, extra))
    else:
        print("[push] 手机没有回应")
    sock.close()


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "listen"
    if mode == "listen":
        run_listen()
    elif mode == "discover":
        run_discover(int(sys.argv[2]) if len(sys.argv) > 2 else 10)
    elif mode == "push":
        if len(sys.argv) < 3:
            print("用法：python tools/share_peer.py push <对方IP> [端口]")
            sys.exit(1)
        run_push(sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else TCP_PORT)
    else:
        print("用法：python tools/share_peer.py [listen|discover|push <ip>]")
