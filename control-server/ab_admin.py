#!/usr/bin/env python3
"""BiliLoop A/B control-plane operator CLI (stdlib only, admin token required).

Example (PowerShell):
  $env:BILILOOP_ADMIN_TOKEN = '<admin token>'
  python control-server/ab_admin.py list-experiments
  python control-server/ab_admin.py protocol control-server/protocols/example-v3-method.json
  python control-server/ab_admin.py analysis exp_... --bootstrap 2000 --permutations 5000

`protocol FILE` is the paper-to-experiment handoff format:
  {
    "strategies": [ {"id": "paper-a", <PUT body>}, ... ],
    "experiment": { <POST /v1/admin/experiments body> }
  }
It publishes every strategy version (idempotent for identical content), then creates
one experiment. It deliberately does NOT stop a running experiment for you: a 409
response means an experiment of that mode is still running.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

DEFAULT_BASE = "https://bili.tcraft.xyz:33106"


def call(base: str, token: str, method: str, path: str, body=None):
    data = None
    headers = {"X-Admin-Token": token, "Accept": "application/json"}
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(base.rstrip("/") + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=40) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8", "replace")
        try: payload = json.loads(raw)
        except Exception: payload = {"error": raw[:2000]}
        raise SystemExit(json.dumps({"httpStatus": e.code, **payload}, ensure_ascii=False))


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description="BiliLoop A/B admin operator")
    ap.add_argument("--base", default=os.environ.get("BILILOOP_CONTROL_URL", DEFAULT_BASE))
    ap.add_argument("--token", default=os.environ.get("BILILOOP_ADMIN_TOKEN", ""),
                    help="admin token (or set BILILOOP_ADMIN_TOKEN)")
    sub = ap.add_subparsers(dest="cmd", required=True)

    sub.add_parser("list-strategies")
    sub.add_parser("list-experiments")
    sub.add_parser("health")
    p = sub.add_parser("app-update", help="public: check the latest app release")
    p.add_argument("--platform", default="android")
    p.add_argument("--version-code", type=int, default=None)
    p.add_argument("--version-name", default="")
    sub.add_parser("app-releases", help="list registered app releases (admin)")
    p = sub.add_parser("publish-app-release", help="register an app release (admin, idempotent)")
    p.add_argument("--platform", default="android")
    p.add_argument("--version-code", type=int, required=True)
    p.add_argument("--version-name", required=True)
    p.add_argument("--apk-url", required=True)
    p.add_argument("--release-notes", default="")
    p.add_argument("--sha256", default="")
    p = sub.add_parser("protocol", help="publish strategies + create experiment from a JSON protocol")
    p.add_argument("file")

    for name in ("pause", "resume", "stop"):
        p = sub.add_parser(name); p.add_argument("experiment_id")
    for name in ("summary", "analysis"):
        p = sub.add_parser(name); p.add_argument("experiment_id")
    p = sub.choices["analysis"]
    p.add_argument("--control", default=None, help="control armId (default: first arm by order)")
    p.add_argument("--bootstrap", type=int, default=2000)
    p.add_argument("--permutations", type=int, default=5000)
    p = sub.add_parser("kill"); p.add_argument("state", choices=["on", "off"])

    args = ap.parse_args(argv)
    token = getattr(args, "token", "") or args.token
    if args.cmd == "health":
        with urllib.request.urlopen(args.base.rstrip("/") + "/health", timeout=20) as r:
            print(json.dumps(json.loads(r.read()), ensure_ascii=False, indent=2)); return 0
    if args.cmd == "app-update":
        q = {"platform": args.platform}
        if args.version_code is not None:
            q["versionCode"] = args.version_code
        if args.version_name:
            q["versionName"] = args.version_name
        url = args.base.rstrip("/") + "/v1/app/update?" + urllib.parse.urlencode(q)
        with urllib.request.urlopen(url, timeout=20) as r:
            print(json.dumps(json.loads(r.read()), ensure_ascii=False, indent=2)); return 0
    if not args.token:
        raise SystemExit("set BILILOOP_ADMIN_TOKEN (or pass --token); token is never printed")
    tok = args.token; base = args.base

    if args.cmd == "list-strategies":
        out = call(base, tok, "GET", "/v1/admin/strategies")
    elif args.cmd == "list-experiments":
        out = call(base, tok, "GET", "/v1/admin/experiments")
    elif args.cmd == "app-releases":
        out = call(base, tok, "GET", "/v1/admin/app-releases")
    elif args.cmd == "publish-app-release":
        out = call(base, tok, "PUT", "/v1/admin/app-releases", {
            "platform": args.platform,
            "versionCode": args.version_code,
            "versionName": args.version_name,
            "apkUrl": args.apk_url,
            "releaseNotes": args.release_notes,
            "sha256": args.sha256,
        })
    elif args.cmd == "protocol":
        spec = json.loads(Path(args.file).read_text("utf-8"))
        strategies = spec.get("strategies", [])
        if not isinstance(strategies, list):
            raise SystemExit("protocol.strategies must be a list")
        published = []
        for s in strategies:
            if not isinstance(s, dict) or "id" not in s:
                raise SystemExit("each strategies[] item needs id and PUT fields")
            sid = str(s["id"]); body = {k: v for k, v in s.items() if k != "id"}
            r = call(base, tok, "PUT", "/v1/admin/strategies/" + urllib.parse.quote(sid, safe=""), body)
            published.append({"id": sid, "version": r["strategy"]["version"], "created": r.get("created")})
        exp_body = spec.get("experiment")
        if not isinstance(exp_body, dict):
            raise SystemExit("protocol.experiment is required")
        e = call(base, tok, "POST", "/v1/admin/experiments", exp_body)
        out = {"ok": True, "published": published, "experiment": e.get("experiment")}
    elif args.cmd in ("pause", "resume", "stop"):
        eid = urllib.parse.quote(args.experiment_id, safe="")
        target = {"pause": "paused", "resume": "running", "stop": "stopped"}[args.cmd]
        out = call(base, tok, "POST", f"/v1/admin/experiments/{eid}/status", {"status": target})
    elif args.cmd == "summary":
        out = call(base, tok, "GET", f"/v1/admin/experiments/{urllib.parse.quote(args.experiment_id, safe='')}/summary")
    elif args.cmd == "analysis":
        qs = urllib.parse.urlencode({"bootstrap": args.bootstrap, "permutations": args.permutations})
        if args.control: qs += "&control=" + urllib.parse.quote(args.control, safe="")
        out = call(base, tok, "GET", f"/v1/admin/experiments/{urllib.parse.quote(args.experiment_id, safe='')}/analysis?{qs}")
    elif args.cmd == "kill":
        out = call(base, tok, "POST", "/v1/admin/safety", {"killSwitch": args.state == "on"})
    else:
        raise SystemExit("unknown command")
    print(json.dumps(out, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass
    raise SystemExit(main())
