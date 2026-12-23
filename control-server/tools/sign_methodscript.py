#!/usr/bin/env python3
"""Sign a BiliLoop MethodScript strategy with the offline private key.

The private key must NEVER be uploaded to the control server or committed.
Only the corresponding public key is compiled into the Android client and
configured on the server.

Example:
  python -X utf8 control-server/tools/sign_methodscript.py \
    --key ../methodscript_signing/production_private_key.pem \
    --strategy-id ms-smoke-v1 --version 2 --method-id ms-smoke-v1 \
    --permissions plan.read,state.read,settings.read,favorites.read,tools.bili \
    --script-file smoke.js > signed-strategy.json

The output JSON is the body for PUT /v1/admin/strategies/{strategy-id}.
"""
from __future__ import annotations

import argparse
import base64
import json
import sys
from pathlib import Path

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

# Import the shared message builder from the server module (stdlib only).
HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import server as control_server  # noqa: E402


def sign(strategy_id: str, version: str, method_id: str, permissions: list[str],
         timeout_ms: int, script: str, private_key_pem: bytes) -> str:
    key = serialization.load_pem_private_key(private_key_pem, password=None)
    msg = control_server.methodscript_signing_message(
        strategy_id, version, method_id, permissions, timeout_ms, script)
    sig = key.sign(msg.encode("utf-8"), padding.PKCS1v15(), hashes.SHA256())
    return base64.b64encode(sig).decode("ascii")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Sign a BiliLoop MethodScript strategy")
    ap.add_argument("--key", required=True, help="offline RSA private key PEM (never upload)")
    ap.add_argument("--strategy-id", required=True)
    ap.add_argument("--version", required=True)
    ap.add_argument("--method-id", required=True)
    ap.add_argument("--script-file", required=True)
    ap.add_argument("--permissions", required=True,
                    help="comma separated: " + ",".join(sorted(control_server.METHODSCRIPT_PERMISSIONS)))
    ap.add_argument("--timeout-ms", type=int, default=120000)
    ap.add_argument("--min-app-version", default="1.23.1")
    ap.add_argument("--label", default="")
    ap.add_argument("--description", default="")
    ap.add_argument("--status", default="published", choices=["published", "draft"])
    ap.add_argument("--out", default="")
    args = ap.parse_args(argv)

    script = Path(args.script_file).read_text("utf-8")
    perms = [p.strip() for p in args.permissions.split(",") if p.strip()]
    perms = control_server.validate_methodscript_permissions(perms)  # dedupe/unknown/limits
    key_bytes = Path(args.key).read_bytes()
    sig = sign(args.strategy_id, args.version, args.method_id, perms,
               args.timeout_ms, script, key_bytes)
    body = {
        "version": args.version,
        "framework": control_server.METHODSCRIPT_FRAMEWORK,
        "label": args.label or args.strategy_id,
        "description": args.description,
        "minAppVersion": args.min_app_version,
        "requiredCapabilities": ["strategy-script.v1", control_server.METHODSCRIPT_SIGNED_CAPABILITY],
        "status": args.status,
        "payload": {
            "methodId": args.method_id,
            "script": script,
            "timeoutMs": args.timeout_ms,
            "permissions": perms,
            "signature": sig,
        },
    }
    text = json.dumps(body, ensure_ascii=False, indent=2)
    if args.out:
        Path(args.out).write_text(text + "\n", "utf-8")
    else:
        print(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
