# -*- coding: utf-8 -*-
"""用 curl 走 GitHub REST API 发 release，规避 urllib 的 SSL EOF。

本机 urllib 连 api.github.com 会 ssl.SSLEOFError，但 curl 正常（见 tools/out 历史脚本）。
复用 tools/release.py 的凭据 / 仓库 / 版本校验，只把 HTTP 调用换成 curl。

用法：
    python tools/release_curl.py --tag v1.6.8 --name "..." --notes-file ... [--dry-run]
"""

import argparse
import json
import mimetypes
import os
import subprocess
import sys
import time
import urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import release  # noqa: E402


def curl_call(url, tok, method="GET", body=None, ctype="application/json", raw_file=None):
    """返回 (status, json)。raw_file 时用 --data-binary @file 上传字节。"""
    cmd = [
        "curl", "-sS", "--fail-with-body", "--ssl-no-revoke", "--max-time", "600",
        "-X", method,
        "-H", "Accept: application/vnd.github+json",
        "-H", "User-Agent: AiCompanion-release/1.0",
        "-H", "Authorization: Bearer " + tok,
        "--write-out", "\n__STATUS__%{http_code}",
    ]
    if body is not None:
        cmd += ["-H", "Content-Type: application/json", "--data-binary", json.dumps(body)]
    elif raw_file is not None:
        cmd += ["-H", "Content-Type: " + ctype, "--data-binary", "@" + raw_file]
    cmd.append(url)

    last = None
    for attempt in range(6):
        p = subprocess.run(cmd, capture_output=True)
        out = p.stdout.decode("utf-8", "replace")
        if "__STATUS__" in out:
            payload, code_text = out.rsplit("\n__STATUS__", 1)
            status = int(code_text.strip())
            try:
                data = json.loads(payload) if payload.strip() else {}
            except json.JSONDecodeError:
                data = {}
            return status, data
        last = p.stderr.decode("utf-8", "replace")[-1000:]
        time.sleep(2 + attempt * 2)
    raise SystemExit("curl 调用失败：%s %s" % (url, last))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tag", required=True)
    ap.add_argument("--name", default="")
    ap.add_argument("--notes-file", default="")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    tok = release.token()
    slug = release.repo_slug()
    apk = release.apk_path()
    code, name = release.build_meta()
    tag_version = args.tag.lstrip("v")
    if tag_version != name:
        raise SystemExit("tag 与 versionName 不一致：%s vs %s" % (tag_version, name))

    notes = ""
    if args.notes_file:
        with open(args.notes_file, encoding="utf-8") as fp:
            notes = fp.read().strip()

    print("仓库      : %s" % slug)
    print("APK       : %s (%.1f MB)" % (apk, os.path.getsize(apk) / 1048576))
    print("version   : %s / %s" % (code, name))
    print("tag       : %s" % args.tag)

    status, me = curl_call(release.API + "/user", tok)
    if status != 200:
        raise SystemExit("凭据无效（HTTP %s）：%s" % (status, me))
    print("凭据      : ok (%s)" % me.get("login"))

    status, rel = curl_call("%s/repos/%s/releases/tags/%s" % (release.API, slug, args.tag), tok)
    exists = status == 200
    if args.dry_run:
        print("已存在同名 release" if exists else "release 不存在")
        print("dry-run：校验通过，未创建任何东西")
        return

    body = {"tag_name": args.tag, "name": args.name or args.tag, "body": notes,
            "draft": False, "prerelease": False}
    if exists:
        status, rel = curl_call("%s/repos/%s/releases/%s" % (release.API, slug, rel["id"]),
                                tok, method="PATCH", body=body)
    else:
        status, rel = curl_call("%s/repos/%s/releases" % (release.API, slug),
                                tok, method="POST", body=body)
    if status not in (200, 201):
        raise SystemExit("创建 release 失败（HTTP %s）：%s" % (status, rel))
    print("release   : %s" % rel["html_url"])

    upload_url = rel["upload_url"].split("{")[0]
    asset_name = "AiCompanion-%s.apk" % name
    ctype = mimetypes.guess_type(apk)[0] or "application/vnd.android.package-archive"
    url = "%s?name=%s" % (upload_url, urllib.parse.quote(asset_name))
    status, asset = curl_call(url, tok, method="POST", ctype=ctype, raw_file=apk)
    if status not in (200, 201):
        raise SystemExit("上传 APK 失败（HTTP %s）：%s" % (status, asset))
    print("asset     : %s (%.1f MB)" % (asset["browser_download_url"], asset["size"] / 1048576))


if __name__ == "__main__":
    main()
