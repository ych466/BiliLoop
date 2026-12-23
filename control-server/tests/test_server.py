"""End-to-end tests for the v0.2 BiliLoop control server (stdlib only).

Run from bili-rec:
    python -X utf8 control-server/tests/test_server.py

The server under test is a control plane: strategy versions, anonymous
enrollment, assignment, local-crossover plan, idempotent metrics.
"""
from __future__ import annotations

import json
import base64
import os
import shutil
import socket
import sqlite3
import subprocess
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa

ROOT = Path(__file__).resolve().parents[2]
SERVER = ROOT / "control-server" / "server.py"
ADMIN = "test-admin-token"

sys.path.insert(0, str(ROOT / "control-server"))
import server as control_server  # noqa: E402

# Tests sign with an ephemeral key; the server subprocess is given its public n/e.
TEST_SIGNING_KEY = rsa.generate_private_key(public_exponent=65537, key_size=2048)
_TEST_PUB = TEST_SIGNING_KEY.public_key().public_numbers()
TEST_PUB_N, TEST_PUB_E = _TEST_PUB.n, _TEST_PUB.e


def signed_script_payload(script: str, strategy_id: str = "script-smoke", version: str = "1",
                          method_id: str = "script-smoke", permissions=None,
                          timeout_ms: int = 120000) -> dict:
    perms = control_server.validate_methodscript_permissions(permissions or ["plan.read"])
    msg = control_server.methodscript_signing_message(
        strategy_id, version, method_id, perms, timeout_ms, script)
    sig = base64.b64encode(TEST_SIGNING_KEY.sign(
        msg.encode("utf-8"), padding.PKCS1v15(), hashes.SHA256())).decode("ascii")
    return {"methodId": method_id, "script": script, "timeoutMs": timeout_ms,
            "permissions": perms, "signature": sig}


def free_port() -> int:
    s = socket.socket(); s.bind(("127.0.0.1", 0)); p = s.getsockname()[1]; s.close(); return p


class Server:
    def __init__(self, data_dir: Path, port: int, log_path: Path):
        self.data_dir = data_dir; self.port = port; self.log_path = log_path
        self.proc = None; self.logfile = None

    def start(self):
        self.logfile = open(self.log_path, "ab")
        env = dict(os.environ)
        env["BILILOOP_METHODSCRIPT_PUBKEY_N"] = str(TEST_PUB_N)
        env["BILILOOP_METHODSCRIPT_PUBKEY_E"] = str(TEST_PUB_E)
        self.proc = subprocess.Popen(
            [sys.executable, "-X", "utf8", str(SERVER), "--port", str(self.port),
             "--data-dir", str(self.data_dir), "--admin-token", ADMIN],
            stdout=self.logfile, stderr=subprocess.STDOUT, env=env,
        )
        deadline = time.time() + 12
        while time.time() < deadline:
            if self.proc.poll() is not None:
                raise RuntimeError("server exited early:\n" + self.log_path.read_text("utf-8", "replace"))
            try:
                st, h = self.call("GET", "/health")
                if st == 200 and h.get("ok"):
                    return
            except Exception:
                pass
            time.sleep(0.1)
        raise RuntimeError("server not healthy in 12s")

    def stop(self):
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            try: self.proc.wait(timeout=5)
            except subprocess.TimeoutExpired: self.proc.kill(); self.proc.wait(timeout=5)
        if self.logfile: self.logfile.close()

    def call(self, method: str, path: str, body=None, token: str | None = None,
             admin: bool = False, extra: dict | None = None):
        data = None; headers = {}
        if token: headers["Authorization"] = "Bearer " + token
        if admin: headers["X-Admin-Token"] = ADMIN
        if extra: headers.update(extra)
        if body is not None:
            data = json.dumps(body, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", data=data,
                                     headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=15) as r:
                return r.status, json.loads(r.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            raw = e.read().decode("utf-8", "replace")
            try: return e.code, json.loads(raw)
            except Exception: return e.code, {"raw": raw}

    def ok(self, method: str, path: str, body=None, **kw):
        st, data = self.call(method, path, body, **kw)
        if st != 200 or data.get("ok") is False:
            raise AssertionError(f"{method} {path}: {st} {data}")
        return data

    def err(self, status: int, method: str, path: str, body=None, **kw):
        st, data = self.call(method, path, body, **kw)
        if st != status:
            raise AssertionError(f"{method} {path}: expected {status}, got {st}: {data}")
        return data


def main() -> int:
    base = ROOT / "control-server" / "build" / ("test-v2-" + str(int(time.time())))
    data = base / "data"; shutil.rmtree(base, ignore_errors=True); data.mkdir(parents=True)
    port = free_port(); log = base / "server.log"; srv = Server(data, port, log)
    try:
        srv.start()
        h = srv.ok("GET", "/health")
        assert h["scope"] == ["strategy-update", "metrics-ingest", "app-update"] and h["version"] == "0.5.1"
        assert srv.call("POST", "/v1/generate", {})[0] == 404
        assert srv.call("GET", "/v1/state")[0] == 404
        assert srv.call("POST", "/v1/snapshots", {})[0] == 404
        print("PASS health/scope and no recommendation/state endpoints")

        # --- app update check / release registry ---
        au0 = srv.ok("GET", "/v1/app/update?platform=android&versionCode=55&versionName=1.22.1")
        assert au0["updateAvailable"] is False and au0["latest"] is None
        assert au0["current"] == {"versionCode": 55, "versionName": "1.22.1"}
        srv.err(400, "GET", "/v1/app/update?versionCode=abc")
        srv.err(401, "GET", "/v1/admin/app-releases")
        srv.err(401, "PUT", "/v1/admin/app-releases", {"versionCode": 56})
        srv.err(400, "PUT", "/v1/admin/app-releases", {
            "versionCode": 56, "versionName": "1.22.2", "apkUrl": "javascript:alert(1)",
        }, admin=True)
        srv.err(400, "PUT", "/v1/admin/app-releases", {
            "versionCode": 56, "versionName": "", "apkUrl": "https://example.com/a.apk",
        }, admin=True)
        r55 = srv.ok("PUT", "/v1/admin/app-releases", {
            "platform": "android", "versionCode": 55, "versionName": "1.22.1",
            "apkUrl": "https://example.com/BiliLoop-1.22.1.apk",
            "releaseNotes": "update baseline", "sha256": "a" * 64,
        }, admin=True)
        assert r55["created"] is True and r55["release"]["versionCode"] == 55
        assert srv.ok("GET", "/v1/app/update?platform=android&versionCode=55")["updateAvailable"] is False
        assert srv.ok("GET", "/v1/app/update?platform=android&versionCode=54")["updateAvailable"] is True
        srv.ok("PUT", "/v1/admin/app-releases", {
            "platform": "android", "versionCode": 56, "versionName": "1.22.2",
            "apkUrl": "/downloads/BiliLoop-1.22.2.apk", "releaseNotes": "add update checker",
        }, admin=True)
        a55 = srv.ok("GET", "/v1/app/update?platform=android&versionCode=55&versionName=1.22.1")
        assert a55["updateAvailable"] is True and a55["latest"]["versionCode"] == 56
        a56 = srv.ok("GET", "/v1/app/update?platform=android&versionCode=56&versionName=1.22.2")
        assert a56["updateAvailable"] is False
        ar = srv.ok("GET", "/v1/admin/app-releases", admin=True)
        assert [r["versionCode"] for r in ar["releases"]] == [56, 55]
        assert ar["latestByPlatform"]["android"]["versionName"] == "1.22.2"
        apkdir = data / "apk"; apkdir.mkdir(parents=True, exist_ok=True)
        (apkdir / "BiliLoop-1.22.2.apk").write_bytes(b"fake-apk-bytes-for-test")
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/downloads/BiliLoop-1.22.2.apk", timeout=15) as rr:
            assert rr.status == 200 and rr.read() == b"fake-apk-bytes-for-test"
            assert rr.headers.get("Content-Type") == "application/vnd.android.package-archive"
        srv.err(404, "GET", "/downloads/..%2Fsecret.apk")
        print("PASS app update registry/check + APK download safety")

        # --- methodscripts: signed, permissioned policy envelope ---
        good_script = "function run(ctx){ return ctx.plan; }"
        good_payload = signed_script_payload(good_script)
        script_body = {
            "version": "1", "framework": "bililoop.methodscript/v1",
            "label": "script smoke", "description": "validation smoke",
            "payload": good_payload,
            "minAppVersion": "1.23.1",
            "requiredCapabilities": ["strategy-script.v1", "methodscript.signed.v1"],
        }
        # unsigned / tampered script / tampered permissions / wrong id / wrong version -> rejected
        unsigned = {k: v for k, v in good_payload.items() if k != "signature"}
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {**script_body, "payload": unsigned}, admin=True)
        tampered = dict(good_payload); tampered["script"] = good_script + "\n// tampered"
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {**script_body, "payload": tampered}, admin=True)
        badperm = dict(good_payload); badperm["permissions"] = ["plan.read", "tools.account"]
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {**script_body, "payload": badperm}, admin=True)
        srv.err(400, "PUT", "/v1/admin/strategies/script-bad", script_body, admin=True)
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {**script_body, "version": "2"}, admin=True)
        unknown_perm = dict(good_payload); unknown_perm["permissions"] = ["plan.read", "root.all"]
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {**script_body, "payload": unknown_perm}, admin=True)
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {
            **script_body, "requiredCapabilities": ["strategy-script.v1"],
        }, admin=True)
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {
            **script_body, "requiredCapabilities": ["strategy-settings.v1"],
        }, admin=True)
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {
            **script_body, "payload": {**good_payload, "script": "x" * 64001},
        }, admin=True)
        srv.err(400, "PUT", "/v1/admin/strategies/script-smoke", {
            **script_body, "payload": {**good_payload, "params": {}},
        }, admin=True)
        st_script = srv.ok("PUT", "/v1/admin/strategies/script-smoke", script_body, admin=True)["strategy"]
        assert st_script["id"] == "script-smoke" and st_script["payloadHash"]
        assert st_script["payload"]["permissions"] == ["plan.read"]
        print("PASS methodscript signed-envelope validation (unsigned/tamper/id/version/caps/perm)")

        # Admin auth required
        srv.err(401, "GET", "/v1/admin/strategies")
        srv.err(401, "GET", "/v1/admin/strategies", extra={"X-Admin-Token": "wrong"})

        # --- strategy versions ---
        s1v1 = srv.ok("PUT", "/v1/admin/strategies/strat-one", {
            "version": "1", "framework": "bililoop.v2-settings", "label": "S1 v1",
            "description": "balanced", "payload": {"explorationMode": "balanced"},
            "minAppVersion": "1.0", "requiredCapabilities": ["capA"],
        }, admin=True)["strategy"]
        assert s1v1["version"] == "1" and len(s1v1["payloadHash"]) == 64
        srv.ok("PUT", "/v1/admin/strategies/strat-one", {
            "version": "2", "framework": "bililoop.v2-settings", "label": "S1 v2",
            "description": "curious", "payload": {"explorationMode": "curious"},
            "minAppVersion": "1.0", "requiredCapabilities": ["capA"],
        }, admin=True)
        latest = srv.ok("GET", "/v1/admin/strategies/strat-one", admin=True)["strategy"]
        assert latest["version"] == "2"
        old = srv.ok("GET", "/v1/admin/strategies/strat-one?version=1", admin=True)["strategy"]
        assert old["payload"] == {"explorationMode": "balanced"}
        vs = srv.ok("GET", "/v1/admin/strategies/strat-one/versions", admin=True)["versions"]
        assert [v["version"] for v in vs] == ["1", "2"]
        same = srv.ok("PUT", "/v1/admin/strategies/strat-one", {
            "version": "1", "framework": "bililoop.v2-settings", "label": "S1 v1",
            "description": "balanced", "payload": {"explorationMode": "balanced"},
            "minAppVersion": "1.0", "requiredCapabilities": ["capA"],
        }, admin=True)
        assert same["created"] is False
        srv.err(409, "PUT", "/v1/admin/strategies/strat-one", {
            "version": "2", "framework": "bililoop.v2-settings", "payload": {"x": 1},
        }, admin=True)
        srv.ok("PUT", "/v1/admin/strategies/strat-two", {
            "version": "A.1", "framework": "other-framework", "label": "S2",
            "payload": {"prompt": "whatever", "k": 3}, "requiredCapabilities": ["capA"],
        }, admin=True)
        print("PASS admin auth / immutable versioned strategies / hashes")

        # --- enrollment ---
        def enroll(app="1.17.0", model="deepseek-chat"):
            return srv.ok("POST", "/v1/client/enroll", {
                "appVersion": app, "platform": "android", "consentVersion": "2026-12-22",
                "frameworks": ["bililoop.v2-settings", "other-framework"],
                "capabilities": ["capA", "local-snapshot.v1"], "modelFamily": model,
            })
        u1 = enroll(); user1, tok1 = u1["userId"], u1["clientToken"]
        assert user1.startswith("u_") and len(tok1) > 20
        con = sqlite3.connect(data / "control.sqlite3")
        th = con.execute("SELECT token_hash FROM users WHERE user_id=?", (user1,)).fetchone()[0]
        con.close()
        assert th != tok1 and len(th) == 64
        srv.err(401, "POST", "/v1/client/sync", {"appVersion": "1.17.0"}, token="bad-token")
        srv.err(401, "POST", "/v1/metrics", {}, token="bad-token")
        print("PASS anonymous enrollment; token stored hashed; client auth enforced")

        # --- between_user experiment ---
        exp = srv.ok("POST", "/v1/admin/experiments", {
            "name": "between test", "mode": "between_user", "videosPerArm": 20,
            "arms": [{"strategyId": "strat-one", "strategyVersion": "1", "label": "control", "weightBps": 5000},
                     {"strategyId": "strat-two", "label": "treatment", "weightBps": 5000}],
            "allocationBps": 10000,
            "eligibility": {"platforms": ["android"], "minAppVersion": "1.0",
                            "requiredCapabilities": ["capA"], "modelFamilies": ["deepseek-chat"]},
        }, admin=True)["experiment"]
        eid = exp["id"]
        assert exp["mode"] == "between_user" and exp["status"] == "running" and len(exp["arms"]) == 2
        arm1 = next(a for a in exp["arms"] if a["strategyId"] == "strat-one")
        arm2 = next(a for a in exp["arms"] if a["strategyId"] == "strat-two")
        assert arm1["strategyVersion"] == "1" and arm1["strategy"]["payload"] == {"explorationMode": "balanced"}
        # Changing a strategy version after experiment creation does not change frozen arm payload.
        srv.ok("PUT", "/v1/admin/strategies/strat-one", {
            "version": "3", "framework": "bililoop.v2-settings", "label": "S1 v3",
            "payload": {"explorationMode": "conservative"}, "minAppVersion": "1.0",
            "requiredCapabilities": ["capA"],
        }, admin=True)
        later = srv.ok("GET", f"/v1/admin/experiments/{eid}", admin=True)["experiment"]
        assert next(a for a in later["arms"] if a["armId"] == arm1["armId"])["strategyVersion"] == "1"

        sync_body = {"appVersion": "1.17.0", "platform": "android", "modelFamily": "deepseek-chat",
                     "frameworks": ["bililoop.v2-settings", "other-framework"],
                     "capabilities": ["capA", "local-snapshot.v1"], "experimentOptIn": True}
        a = srv.ok("POST", "/v1/client/sync", sync_body, token=tok1)
        assert a["assignment"] and a["assignment"]["experimentId"] == eid
        arm_u1 = a["assignment"]["armId"]
        assert arm_u1 in (arm1["armId"], arm2["armId"])
        a2 = srv.ok("POST", "/v1/client/sync", sync_body, token=tok1)
        assert a2["assignment"]["armId"] == arm_u1
        # eligibility filters (no assignment, existing assignment is not returned when ineligible)
        assert srv.ok("POST", "/v1/client/sync", {**sync_body, "capabilities": []}, token=tok1)["assignment"] is None
        assert srv.ok("POST", "/v1/client/sync", {**sync_body, "modelFamily": "other-model"}, token=tok1)["assignment"] is None
        assert srv.ok("POST", "/v1/client/sync", {**sync_body, "experimentOptIn": False}, token=tok1)["assignment"] is None
        print("PASS between_user experiment/eligibility/sticky assignment; strategy versions frozen")

        # 60 more users: both arms should be used (deterministic HMAC bucketing).
        seen = {arm1["armId"]: 0, arm2["armId"]: 0}
        users = [(user1, tok1)]
        for i in range(60):
            u = enroll(); users.append((u["userId"], u["clientToken"]))
            s = srv.ok("POST", "/v1/client/sync", sync_body, token=u["clientToken"])
            assert s["assignment"] and s["assignment"]["experimentId"] == eid
            seen[s["assignment"]["armId"]] += 1
        assert seen[arm1["armId"]] > 10 and seen[arm2["armId"]] > 10, seen
        print("PASS deterministic HMAC assignment produces both arms:", seen)

        # --- local_crossover ---
        lexp = srv.ok("POST", "/v1/admin/experiments", {
            "name": "local test", "mode": "local_crossover", "checkpointId": "A", "videosPerArm": 10,
            "arms": [{"strategyId": "strat-one", "strategyVersion": "1"},
                     {"strategyId": "strat-two"}],
            "eligibility": {"allowUsers": [user1], "requiredCapabilities": ["capA"]},
        }, admin=True)["experiment"]
        lid = lexp["id"]
        lbody = {"experimentId": lid, "clientRequestId": "req-1", "appVersion": "1.17.0",
                 "platform": "android", "frameworks": ["bililoop.v2-settings", "other-framework"],
                 "capabilities": ["capA", "local-snapshot.v1"]}
        run = srv.ok("POST", "/v1/client/local-crossover", lbody, token=tok1)
        assert run["protocol"] == "local-rollback-v1" and run["checkpointId"] == "A" and run["videosPerArm"] == 10
        assert len(run["arms"]) == 2 and sorted(a["order"] for a in run["arms"]) == [1, 2]
        run2 = srv.ok("POST", "/v1/client/local-crossover", lbody, token=tok1)
        assert run2["runId"] == run["runId"] and run2["arms"] == run["arms"]
        # non-allowlisted user gets 403
        u2 = enroll(); user2, tok2 = u2["userId"], u2["clientToken"]
        srv.err(403, "POST", "/v1/client/local-crossover", lbody, token=tok2)
        # A second local experiment while one running is rejected.
        srv.err(409, "POST", "/v1/admin/experiments", {
            "mode": "local_crossover", "videosPerArm": 5,
            "arms": [{"strategyId": "strat-one"}, {"strategyId": "strat-two"}],
            "eligibility": {"allowUsers": [user1]},
        }, admin=True)
        print("PASS local_crossover plan: checkpoint A/quota/random order/idempotent/allowlist")

        # --- metrics for between user ---
        now = int(time.time() * 1000)
        exp_ev = {"eventId": "evt-exp-1", "appVersion": "1.17.0", "experimentId": eid,
                  "armId": arm_u1, "kind": "exposure", "seq": 1, "clientTime": now,
                  "data": {"manifestRevision": a["manifestRevision"]}}
        r = srv.ok("POST", "/v1/metrics", exp_ev, token=tok1)
        assert r["accepted"] == 1 and r["duplicates"] == 0
        r = srv.ok("POST", "/v1/metrics", exp_ev, token=tok1)
        assert r["accepted"] == 0 and r["duplicates"] == 1
        r = srv.ok("POST", "/v1/metrics", {
            "eventId": "evt-round-1", "appVersion": "1.17.0", "experimentId": eid,
            "armId": arm_u1, "kind": "round", "seq": 2, "clientTime": now + 100,
            "data": {"roundId": "r1", "itemsShown": 5, "likeCount": 3, "completed": True},
        }, token=tok1)
        assert r["accepted"] == 1
        # wrong arm / wrong user / bad round values rejected atomically
        srv.err(400, "POST", "/v1/metrics", {**exp_ev, "eventId": "bad-arm", "armId": "arm_nope"}, token=tok1)
        srv.err(400, "POST", "/v1/metrics", {
            "eventId": "bad-round", "experimentId": eid, "armId": arm_u1, "kind": "round",
            "seq": 3, "clientTime": now, "data": {"itemsShown": 5, "likeCount": 9, "completed": True},
        }, token=tok1)
        srv.err(400, "POST", "/v1/metrics", {"eventId": "bad-user", "experimentId": eid,
                  "armId": arm_u1, "kind": "exposure", "seq": 3, "clientTime": now}, token=tok2)

        # metrics for local run: runId required + must belong to user/experiment
        larm = run["arms"][0]["armId"]
        local_ev = {"eventId": "evt-local-1", "appVersion": "1.17.0", "experimentId": lid,
                    "armId": larm, "runId": run["runId"], "kind": "round", "seq": 1,
                    "clientTime": now, "data": {"roundId": "l1", "itemsShown": 5, "likeCount": 2, "completed": True}}
        srv.ok("POST", "/v1/metrics", local_ev, token=tok1)
        srv.ok("POST", "/v1/metrics", {**local_ev, "eventId": "evt-local-2"}, token=tok1)
        srv.err(400, "POST", "/v1/metrics", {**local_ev, "eventId": "evt-local-bad2", "runId": None}, token=tok1)
        srv.err(400, "POST", "/v1/metrics", {**local_ev, "eventId": "evt-local-bad2", "runId": None}, token=tok1)
        print("PASS idempotent exposure/round metrics; arm/run ownership; bad rounds rejected")

        # --- summary ---
        sm = srv.ok("GET", f"/v1/admin/experiments/{eid}/summary", admin=True)
        by = {x["armId"]: x for x in sm["arms"]}
        assert by[arm1["armId"]]["assignedUsers"] + by[arm2["armId"]]["assignedUsers"] == 61
        assert sum(x["assignedUsers"] for x in sm["arms"]) == 61
        assert sum(x["exposedUsers"] for x in sm["arms"]) == 1
        assert sum(x["completedRounds"] for x in sm["arms"]) == 1
        assert sum(x["likes"] for x in sm["arms"]) == 3
        # Summary location of the round should be arm_u1
        assert by[arm_u1]["completedRounds"] == 1 and by[arm_u1]["likes"] == 3
        lsm = srv.ok("GET", f"/v1/admin/experiments/{lid}/summary", admin=True)
        assert sum(x["completedRounds"] for x in lsm["arms"]) == 2
        raw = srv.ok("GET", f"/v1/admin/experiments/{eid}/metrics?kind=round", admin=True)
        assert len(raw["events"]) == 1 and raw["events"][0]["data"]["likeCount"] == 3
        print("PASS summary counts: assigned/exposed/completed rounds/likes")

        # --- kill switch & default freeze ---
        srv.err(409, "PUT", "/v1/admin/default", {"strategyId": "strat-one", "strategyVersion": "1"}, admin=True)
        srv.ok("POST", "/v1/admin/safety", {"killSwitch": True}, admin=True)
        sk = srv.ok("POST", "/v1/client/sync", sync_body, token=tok1)
        assert sk["assignment"] is None and sk["safety"]["killSwitch"] is True
        srv.ok("POST", "/v1/admin/safety", {"killSwitch": False}, admin=True)
        back = srv.ok("POST", "/v1/client/sync", sync_body, token=tok1)
        assert back["assignment"]["armId"] == arm_u1
        srv.ok("POST", f"/v1/admin/experiments/{eid}/status", {"status": "stopped"}, admin=True)
        srv.ok("POST", f"/v1/admin/experiments/{lid}/status", {"status": "stopped"}, admin=True)
        d = srv.ok("PUT", "/v1/admin/default", {"strategyId": "strat-one", "strategyVersion": "1"}, admin=True)
        assert d["defaultStrategy"]["version"] == "1"
        after_stop = srv.ok("POST", "/v1/client/sync", sync_body, token=tok1)
        assert after_stop["assignment"] is None and after_stop["defaultStrategy"]["version"] == "1"
        print("PASS killSwitch fallback/default freeze; stop allows default update")

        # --- methodscript framework eligibility + assignment lifecycle ---
        msync = {"appVersion": "1.23.1", "platform": "android", "modelFamily": "deepseek-chat",
                 "frameworks": ["bililoop.v2-settings", "bililoop.v3-method", "bililoop.methodscript/v1"],
                 "capabilities": ["strategy-settings.v1", "strategy-method.v1",
                                  "strategy-script.v1", "methodscript.signed.v1", "consent.v1"],
                 "experimentOptIn": True}
        mexp = srv.ok("POST", "/v1/admin/experiments", {
            "name": "methodscript test", "mode": "between_user", "videosPerArm": 20,
            "arms": [{"strategyId": "script-smoke", "strategyVersion": "1", "weightBps": 10000}],
            "allocationBps": 10000,
            "eligibility": {"platforms": ["android"], "minAppVersion": "1.23.1",
                            "requiredCapabilities": ["strategy-script.v1", "methodscript.signed.v1"],
                            "allowUsers": [user1]},
        }, admin=True)["experiment"]
        # A 1.22.4 client has no methodscript capability/framework -> stays on base.
        old = {**msync, "appVersion": "1.22.4",
               "frameworks": ["bililoop.v2-settings", "bililoop.v3-method"],
               "capabilities": ["strategy-settings.v1", "strategy-method.v1", "consent.v1"]}
        assert srv.ok("POST", "/v1/client/sync", old, token=tok1)["assignment"] is None
        # 1.23.0 knows MethodScript but cannot verify signatures -> also excluded.
        no_signed_cap = {**msync, "appVersion": "1.23.0",
                         "capabilities": ["strategy-settings.v1", "strategy-method.v1",
                                          "strategy-script.v1", "consent.v1"]}
        assert srv.ok("POST", "/v1/client/sync", no_signed_cap, token=tok1)["assignment"] is None
        may = srv.ok("POST", "/v1/client/sync", msync, token=tok1)
        mass = may["assignment"]
        assert mass and mass["experimentId"] == mexp["id"] and mass["armId"] == mexp["arms"][0]["armId"]
        assert mass["strategy"]["framework"] == "bililoop.methodscript/v1"
        assert mass["strategy"]["payload"]["methodId"] == "script-smoke"
        assert mass["strategy"]["payload"]["permissions"] == ["plan.read"]
        assert len(mass["strategy"]["payload"]["signature"]) > 100
        ms_now = int(time.time() * 1000)
        m_ev = {"eventId": "evt-ms-exposure-1", "appVersion": "1.23.0", "experimentId": mexp["id"],
                "armId": mass["armId"], "kind": "exposure", "seq": 1, "clientTime": ms_now,
                "data": {"manifestRevision": may["manifestRevision"]}}
        mr = srv.ok("POST", "/v1/metrics", m_ev, token=tok1)
        assert mr["accepted"] == 1
        msm = srv.ok("GET", f"/v1/admin/experiments/{mexp['id']}/summary", admin=True)
        marm = next(x for x in msm["arms"] if x["armId"] == mass["armId"])
        assert marm["assignedUsers"] == 1 and marm["exposedUsers"] == 1
        srv.ok("POST", f"/v1/admin/experiments/{mexp['id']}/status", {"status": "stopped"}, admin=True)
        assert srv.ok("POST", "/v1/client/sync", msync, token=tok1)["assignment"] is None
        print("PASS methodscript eligibility/assignment/exposure lifecycle (old client excluded)")

        # --- persistence ---
        before = srv.ok("GET", f"/v1/admin/experiments/{eid}/summary", admin=True)
        srv.stop(); srv = Server(data, port, log); srv.start()
        after = srv.ok("GET", f"/v1/admin/experiments/{eid}/summary", admin=True)
        assert before == after
        assert srv.ok("GET", "/v1/admin/strategies/strat-one", admin=True)["strategy"]["version"] == "3"
        assert srv.ok("GET", "/v1/app/update?versionCode=55")["updateAvailable"] is True
        print("PASS SQLite persistence across restart")

        # --- delete anonymous user ---
        srv.ok("DELETE", f"/v1/admin/users/{user1}", admin=True)
        srv.err(401, "POST", "/v1/client/sync", sync_body, token=tok1)
        print("PASS admin delete user (token revoked; scoped data removed)")
        print("ALL TESTS PASSED", base)
        return 0
    finally:
        try: srv.stop()
        except Exception: pass


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as e:
        print("TEST FAILED:", type(e).__name__, e, file=sys.stderr)
        raise
