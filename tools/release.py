# -*- coding: utf-8 -*-
"""把打好的 release APK 发成 GitHub Release。

本机没有 gh CLI，但 Git 凭据管理器里存着能推 origin 的 token，
所以走 `git credential fill` 取凭据 + GitHub REST API，不需要额外配置。

前置：先出包（发版前默认会先跑一遍 CI 门禁，失败直接停止，不建议跳过）
    ./gradlew :app:assembleRelease

用法：
    python tools/release.py --tag v1.0.0 --notes-file tools/out/notes.md --dry-run
    python tools/release.py --tag v1.0.0 --name "v1.0.0 首个正式版" --notes-file tools/out/notes.md

    # 紧急情况才跳过门禁；正常发布不要加
    python tools/release.py --tag v1.0.0 --notes-file tools/out/notes.md --skip-gate

--dry-run 只校验：CI 门禁、凭据能不能用、APK 在不在、versionName 与 tag 对不对，不创建任何东西。
"""

import argparse
import json
import mimetypes
import os
import re
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
API = "https://api.github.com"
UA = "AiCompanion-release/1.0"


def git(*args):
    """在项目根执行一条 git 命令，返回去掉首尾空白的标准输出。"""
    return subprocess.run(["git", "-C", ROOT] + list(args),
                          capture_output=True, text=True, check=True).stdout.strip()


def token():
    """从 Git 凭据管理器取 github.com 的密码（就是能推 origin 的那个 token）。"""
    p = subprocess.run(["git", "credential", "fill"],
                       input="protocol=https\nhost=github.com\n\n",
                       capture_output=True, text=True)
    cred = dict(l.split("=", 1) for l in p.stdout.strip().splitlines() if "=" in l)
    tok = cred.get("password", "")
    if not tok:
        raise SystemExit("拿不到 GitHub 凭据：git push 能用的话这里才有；"
                         "否则请手动在网页上发布。")
    return tok


def repo_slug():
    """从 origin 远程地址解析出 GitHub 的 owner/repo 标识。"""
    url = git("remote", "get-url", "origin")
    m = re.search(r"github\.com[:/]([^/]+)/([^/.]+)", url)
    if not m:
        raise SystemExit("origin 不是 GitHub 仓库：%s" % url)
    return "%s/%s" % (m.group(1), m.group(2))


def apk_path():
    """返回 release APK 路径；文件不存在时退出并提示先构建。"""
    p = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk")
    if not os.path.exists(p):
        raise SystemExit("找不到 %s，先跑 ./gradlew :app:assembleRelease" % p)
    return p


def build_meta():
    """从构建元数据读取版本代号与版本名，供生成 Release 标题/标签使用。"""
    p = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "output-metadata.json")
    with open(p, encoding="utf-8") as fp:
        el = json.load(fp)["elements"][0]
    return el["versionCode"], el["versionName"]


def call(url, tok, method="GET", body=None, ctype="application/json", raw=None):
    """调用 GitHub API，返回 (HTTP 状态码, 解析后的 JSON)；body/raw 为请求体。"""
    headers = {"Authorization": "Bearer " + tok,
               "Accept": "application/vnd.github+json",
               "User-Agent": UA}
    data = None
    if raw is not None:
        data = raw
        headers["Content-Type"] = ctype
    elif body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            return r.status, json.loads(r.read().decode("utf-8") or "{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read().decode("utf-8") or "{}")


def main():
    """创建/更新 GitHub Release 并上传 release APK；--dry-run 时不实际发布。"""
    ap = argparse.ArgumentParser()
    ap.add_argument("--tag", required=True)
    ap.add_argument("--name", default="")
    ap.add_argument("--notes-file", default="")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--skip-gate", action="store_true",
                    help="跳过发布前 CI 门禁（仅紧急情况；正常发布不要用）")
    args = ap.parse_args()

    if not args.skip_gate:
        print("== CI 门禁 ==")
        gate = os.path.join(ROOT, "tools", "ci_gate.py")
        rc = subprocess.run([sys.executable, gate]).returncode
        if rc != 0:
            raise SystemExit("CI 门禁未通过，已停止发布；先在本地修到 python tools/ci_gate.py 全绿")

    slug = repo_slug()
    tok = token()
    apk = apk_path()
    code, name = build_meta()

    notes = ""
    if args.notes_file:
        with open(args.notes_file, encoding="utf-8") as fp:
            notes = fp.read().strip()

    tag_version = args.tag.lstrip("v")
    print("仓库      : %s" % slug)
    print("APK       : %s (%.1f MB)" % (apk, os.path.getsize(apk) / 1048576))
    print("version     : %s" % name)
    print("tag       : %s" % args.tag)
    if tag_version != name:
        raise SystemExit("tag 与 versionName 不一致：%s vs %s（先改 app/build.gradle.kts）" % (tag_version, name))

    status, me = call(API + "/user", tok)
    if status != 200:
        raise SystemExit("凭据无效（HTTP %s）：%s" % (status, me))
    print("凭据      : ok (%s)" % me.get("login"))

    status, rel = call("%s/repos/%s/releases/tags/%s" % (API, slug, args.tag), tok)
    if status == 200:
        print("已存在同名 release：%s（改用 PATCH 或换 tag）" % rel.get("html_url"))
        if args.dry_run:
            return

    if args.dry_run:
        print("dry-run：校验通过，未创建任何东西")
        return

    # 1) 建 release（先不挂资产）
    body = {
        "tag_name": args.tag,
        "name": args.name or args.tag,
        "body": notes,
        "draft": False,
        "prerelease": False,
    }
    if status == 200:
        status, rel = call("%s/repos/%s/releases/%s" % (API, slug, rel["id"]), tok,
                           method="PATCH", body=body)
    else:
        status, rel = call("%s/repos/%s/releases" % (API, slug), tok, method="POST", body=body)
    if status not in (200, 201):
        raise SystemExit("创建 release 失败（HTTP %s）：%s" % (status, rel))
    print("release   : %s" % rel["html_url"])

    # 2) 上传 APK 资产
    upload_url = rel["upload_url"].split("{")[0]
    asset_name = "AiCompanion-%s.apk" % name
    ctype = mimetypes.guess_type(apk)[0] or "application/vnd.android.package-archive"
    with open(apk, "rb") as fp:
        payload = fp.read()
    status, asset = call("%s?name=%s" % (upload_url, urllib.parse.quote(asset_name)), tok,
                         method="POST", ctype=ctype, raw=payload)
    if status not in (200, 201):
        raise SystemExit("上传 APK 失败（HTTP %s）：%s" % (status, asset))
    print("asset     : %s (%.1f MB)" % (asset["browser_download_url"], asset["size"] / 1048576))


if __name__ == "__main__":
    main()
