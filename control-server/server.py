#!/usr/bin/env python3
"""BiliLoop control server: strategy/experiment distribution + like metrics.

Stdlib only (Python 3.10+), SQLite WAL. This is the control plane only:
- strategy versions and experiment arms;
- anonymous enrollment + client tokens + deterministic assignment;
- local crossover run plans (client owns snapshots/rollback);
- idempotent exposure/round metrics and simple counts.

It does NOT run a recommender, call an LLM, store user history/API keys/cookies,
or store/restore recommendation state snapshots.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import hmac
import json
import math
import os
import re
import random
import secrets
import sqlite3
import sys
import threading
import urllib.parse
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

METHODSCRIPT_FRAMEWORK = "bililoop.methodscript/v1"
METHODSCRIPT_SIGNED_CAPABILITY = "methodscript.signed.v1"
METHODSCRIPT_SIGNING_HEADER = "bililoop.methodscript.signing.v1"
METHODSCRIPT_PERMISSIONS = {
    "plan.read", "state.read", "settings.read", "favorites.read",
    "llm.chat", "tools.bili", "tools.web", "tools.memory", "tools.account",
}
METHODSCRIPT_MAX_PERMISSIONS = 24
METHODSCRIPT_PUBKEY_E = int(os.environ.get("BILILOOP_METHODSCRIPT_PUBKEY_E", "65537"))
METHODSCRIPT_PUBKEY_N = int(os.environ.get(
    "BILILOOP_METHODSCRIPT_PUBKEY_N",
    "4058163279361371344880641858304339146987043207291361033687172449639218970109376631770322399830218451847987869313882946562293587475214554368786992331056926899454673385441199345106085750922011019790036867996218862298842991569120885974886048326033387502953698378133615302401243922247688961985716089571006682513207570785257275998451980963125713690163745765602347884464655950586716799969518523448555424169839595615353855117473450248755481279189599442609910270507636324238963213775550120239335883483353163133027965051565049019093523386773469157733568483623258865923413592167007662264898814484891278386931453051306738753728103731837948987302539585377694037712528136866497579691248913856180649799446137387553509124424382121194530780539754742986946656139904316294297278491847409021825430108255695617126748120076764673078499674217916696743796115445340941655844354492282003143219973548912438604643222613391766003453042114558246035480163"
))

SERVER_VERSION = "0.5.1"
SERVICE = "bililoop-control-server"
SCOPE = ["strategy-update", "metrics-ingest", "app-update"]
MAX_BODY = 4 * 1024 * 1024
MAX_BATCH = 1000
STRATEGY_ID_RE = re.compile(r"^[A-Za-z0-9_.-]{1,80}$")
APP_PLATFORM_RE = re.compile(r"^[a-z0-9][a-z0-9_-]{0,31}$")
APK_NAME_RE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]{0,119}\.apk$")
MODES = {"between_user", "local_crossover"}
EXP_STATUSES = {"running", "paused", "stopped"}
SAFE_SETTINGS = None  # anti-footgun: strategy payloads are opaque to this server
V2_SETTINGS_KEYS = {"explorationMode", "extraPreferenceNote", "avoidTopics", "maxDurationMinutes", "enableWebSearch"}
METHOD_KEYS = {"methodId", "methodInstructions", "methodModeSlots", "methodTemperature"}
METHOD_MODES = {"exploit", "adjacent", "explore", "probe"}


class HttpError(Exception):
    def __init__(self, status: int, message: str):
        super().__init__(message)
        self.status = status
        self.message = message


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def utc_after(hours: int) -> str:
    return (datetime.now(timezone.utc) + timedelta(hours=hours)).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def canonical(obj: Any) -> str:
    return json.dumps(obj, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def sha256_text(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def payload_hash(framework: str, payload: Any) -> str:
    return sha256_text(framework + "\n" + canonical(payload))


def methodscript_signing_message(strategy_id: str, version: str, method_id: str,
                                 permissions: list[str], timeout_ms: int, script: str) -> str:
    """Must stay byte-identical to client MethodScriptSecurity.signingMessage()."""
    for value in (strategy_id, version, method_id):
        if "\n" in value or "\r" in value:
            raise ValueError("methodscript signing metadata must not contain newlines")
    return (METHODSCRIPT_SIGNING_HEADER + "\n"
            + "id=" + strategy_id + "\n"
            + "version=" + version + "\n"
            + "methodId=" + method_id + "\n"
            + "permissions=" + ",".join(sorted(permissions)) + "\n"
            + "timeoutMs=" + str(int(timeout_ms)) + "\n"
            + "scriptSha256=" + sha256_text(script) + "\n")


def validate_methodscript_permissions(raw: Any) -> list[str]:
    if not isinstance(raw, list) or len(raw) > METHODSCRIPT_MAX_PERMISSIONS:
        raise HttpError(400, "permissions must be an array of at most 24 known permissions")
    out: list[str] = []
    for p in raw:
        if not isinstance(p, str) or p not in METHODSCRIPT_PERMISSIONS:
            raise HttpError(400, f"unknown methodscript permission: {p!r}")
        if p in out:
            raise HttpError(400, f"duplicate methodscript permission: {p}")
        out.append(p)
    return sorted(out)


def verify_methodscript_signature(strategy_id: str, version: str, method_id: str,
                                  permissions: list[str], timeout_ms: int, script: str,
                                  signature_b64: str) -> bool:
    """RSASSA-PKCS1-v1_5 + SHA-256 verification using stdlib only."""
    try:
        sig = base64.b64decode(signature_b64.encode("ascii"), validate=True)
        msg = methodscript_signing_message(strategy_id, version, method_id,
                                          permissions, timeout_ms, script)
    except Exception:
        return False
    n, e = METHODSCRIPT_PUBKEY_N, METHODSCRIPT_PUBKEY_E
    k = (n.bit_length() + 7) // 8
    if len(sig) != k:
        return False
    s = int.from_bytes(sig, "big")
    if s >= n:
        return False
    em = pow(s, e, n).to_bytes(k, "big")
    prefix = bytes.fromhex("3031300d060960864801650304020105000420")
    digest = hashlib.sha256(msg.encode("utf-8")).digest()
    expected = b"\x00\x01" + b"\xff" * (k - 3 - len(prefix) - len(digest)) + b"\x00" + prefix + digest
    return hmac.compare_digest(em, expected)


def validate_strategy_payload(framework: str, payload: dict, required_caps: list[str],
                              strategy_id: str = "", version: str = "") -> None:
    """Validate the payload contract for frameworks whose client adapter we know.

    Unknown frameworks stay opaque (the control plane cannot validate an adapter it
    does not own). Invalid known payloads must fail at publish time, not become
    silent no-op arms counted as exposure.
    """
    script_framework = "bililoop.methodscript/v1"
    if framework not in ("bililoop.v2-settings", "bililoop.v3-method", script_framework):
        return
    if framework == script_framework:
        allowed = {"methodId", "script", "timeoutMs", "permissions", "signature"}
    else:
        allowed = set(V2_SETTINGS_KEYS)
        if framework == "bililoop.v3-method":
            allowed |= METHOD_KEYS
    for key in payload:
        if key not in allowed:
            raise HttpError(400, f"{framework} does not allow payload field: {key}")
    if "explorationMode" in payload and payload["explorationMode"] not in ("balanced", "conservative", "curious"):
        raise HttpError(400, "explorationMode must be balanced|conservative|curious")
    if "maxDurationMinutes" in payload:
        v = payload["maxDurationMinutes"]
        if isinstance(v, bool) or not isinstance(v, int) or not (0 <= v <= 180):
            raise HttpError(400, "maxDurationMinutes must be an integer 0..180")
    if "enableWebSearch" in payload and not isinstance(payload["enableWebSearch"], bool):
        raise HttpError(400, "enableWebSearch must be boolean")
    for key in ("extraPreferenceNote", "avoidTopics"):
        if key in payload and (not isinstance(payload[key], str) or len(payload[key]) > 2000):
            raise HttpError(400, f"{key} must be a string of at most 2000 chars")
    if framework == script_framework:
        if "strategy-script.v1" not in required_caps or METHODSCRIPT_SIGNED_CAPABILITY not in required_caps:
            raise HttpError(400, "bililoop.methodscript/v1 requires requiredCapabilities to include "
                                 "strategy-script.v1 and methodscript.signed.v1")
        mid = payload.get("methodId")
        if not isinstance(mid, str) or not (1 <= len(mid.strip()) <= 80) or "\n" in mid or "\r" in mid:
            raise HttpError(400, "methodId must be a single-line string of 1..80 chars")
        script = payload.get("script")
        if not isinstance(script, str) or not script.strip() or len(script) > 64000:
            raise HttpError(400, "script must be a non-empty string of at most 64000 chars")
        timeout_ms = 120000
        if "timeoutMs" in payload:
            tv = payload["timeoutMs"]
            if isinstance(tv, bool) or not isinstance(tv, int) or not (1000 <= tv <= 180000):
                raise HttpError(400, "timeoutMs must be an integer in 1000..180000")
            timeout_ms = tv
        perms = validate_methodscript_permissions(payload.get("permissions"))
        sig = payload.get("signature")
        if not isinstance(sig, str) or not sig.strip() or len(sig) > 4096:
            raise HttpError(400, "signature must be a base64 string of at most 4096 chars")
        try:
            ok = verify_methodscript_signature(strategy_id, version, mid.strip(), perms,
                                               timeout_ms, script, sig.strip())
        except Exception:
            ok = False
        if not ok:
            raise HttpError(400, "invalid methodscript signature (strategy id/version/script/permissions moved?)")
        return
    if framework != "bililoop.v3-method":
        return
    if "strategy-method.v1" not in required_caps:
        raise HttpError(400, "bililoop.v3-method requires requiredCapabilities to include strategy-method.v1")
    mid = payload.get("methodId")
    if not isinstance(mid, str) or not (1 <= len(mid.strip()) <= 80) or "\n" in mid or "\r" in mid:
        raise HttpError(400, "methodId must be a single-line string of 1..80 chars")
    if "methodInstructions" in payload:
        instructions = payload["methodInstructions"]
        if not isinstance(instructions, str) or len(instructions.strip()) > 2000:
            raise HttpError(400, "methodInstructions must be a string of at most 2000 chars")
    if "methodModeSlots" in payload:
        slots = payload["methodModeSlots"]
        if not isinstance(slots, list) or len(slots) != 5 or any(not isinstance(x, str) or x not in METHOD_MODES for x in slots):
            raise HttpError(400, "methodModeSlots must be five values from exploit|adjacent|explore|probe")
    if "methodTemperature" in payload:
        temp = payload["methodTemperature"]
        if isinstance(temp, bool) or not isinstance(temp, (int, float)) or not (0 <= temp <= 1.5):
            raise HttpError(400, "methodTemperature must be a number in 0..1.5")


def version_tuple(v: str) -> tuple[int, ...]:
    return tuple(int(x) for x in re.findall(r"\d+", str(v)))


def version_ge(a: str, b: str) -> bool:
    aa, bb = version_tuple(a), version_tuple(b)
    # pad shorter tuples so "1.18" >= "1.18.0"
    n = max(len(aa), len(bb))
    return aa + (0,) * (n - len(aa)) >= bb + (0,) * (n - len(bb))


def _gamma_q(a: float, x: float) -> float:
    """Regularized upper incomplete gamma Q(a,x), stdlib only (Numerical Recipes)."""
    if x < 0 or a <= 0:
        raise ValueError("bad gamma arguments")
    if x == 0:
        return 1.0
    if x < a + 1.0:
        # series for lower P(a,x), return 1-P
        ap = a
        total = 1.0 / a
        delta = total
        for _ in range(300):
            ap += 1.0
            delta *= x / ap
            total += delta
            if abs(delta) < abs(total) * 1e-15:
                break
        return max(0.0, min(1.0, 1.0 - total * math.exp(-x + a * math.log(x) - math.lgamma(a))))
    # Lentz continued fraction for Q
    tiny = 1e-300
    b = x + 1.0 - a
    c = 1.0 / tiny
    d = 1.0 / b
    h = d
    for i in range(1, 300):
        an = -i * (i - a)
        b += 2.0
        d = an * d + b
        if abs(d) < tiny: d = tiny
        c = b + an / c
        if abs(c) < tiny: c = tiny
        d = 1.0 / d
        delta = d * c
        h *= delta
        if abs(delta - 1.0) < 1e-15:
            break
    return max(0.0, min(1.0, math.exp(-x + a * math.log(x) - math.lgamma(a)) * h))


def chi_square_sf(x: float, df: int) -> float:
    if df <= 0:
        return 1.0
    return _gamma_q(df / 2.0, max(0.0, x) / 2.0)


def _strings(v: Any, limit: int = 50) -> list[str]:
    if not isinstance(v, list) or len(v) > limit or not all(isinstance(x, str) for x in v):
        raise HttpError(400, "expected a list of strings")
    return v


def _bool(v: Any, name: str) -> bool:
    if not isinstance(v, bool):
        raise HttpError(400, name + " must be boolean")
    return v


def _int(v: Any, name: str) -> int:
    if isinstance(v, bool) or not isinstance(v, int):
        raise HttpError(400, name + " must be an integer")
    return v


class Store:
    def __init__(self, data_dir: Path):
        self.data_dir = data_dir.resolve()
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.db_path = self.data_dir / "control.sqlite3"
        self._lock = threading.RLock()
        self._init_db()

    def _connect(self) -> sqlite3.Connection:
        con = sqlite3.connect(self.db_path, timeout=15.0)
        con.row_factory = sqlite3.Row
        con.execute("PRAGMA journal_mode=WAL")
        con.execute("PRAGMA synchronous=NORMAL")
        con.execute("PRAGMA busy_timeout=5000")
        con.execute("PRAGMA foreign_keys=ON")
        return con

    def _init_db(self) -> None:
        with self._lock:
            con = self._connect()
            try:
                con.executescript(
                    """
                    CREATE TABLE IF NOT EXISTS users (
                        user_id TEXT PRIMARY KEY,
                        token_hash TEXT UNIQUE NOT NULL,
                        created_at TEXT NOT NULL,
                        consent_version TEXT NOT NULL,
                        platform TEXT NOT NULL,
                        last_app_version TEXT,
                        last_model_family TEXT,
                        last_frameworks_json TEXT,
                        disabled_at TEXT
                    );
                    CREATE TABLE IF NOT EXISTS strategies (
                        id TEXT NOT NULL,
                        version TEXT NOT NULL,
                        framework TEXT NOT NULL,
                        label TEXT NOT NULL,
                        description TEXT NOT NULL,
                        payload_json TEXT NOT NULL,
                        payload_hash TEXT NOT NULL,
                        min_app_version TEXT NOT NULL DEFAULT '',
                        required_capabilities_json TEXT NOT NULL DEFAULT '[]',
                        status TEXT NOT NULL DEFAULT 'published',
                        created_at TEXT NOT NULL,
                        PRIMARY KEY (id, version)
                    );
                    CREATE TABLE IF NOT EXISTS experiments (
                        id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        mode TEXT NOT NULL,
                        status TEXT NOT NULL,
                        priority INTEGER NOT NULL DEFAULT 100,
                        allocation_bps INTEGER NOT NULL DEFAULT 10000,
                        salt TEXT NOT NULL,
                        eligibility_json TEXT NOT NULL DEFAULT '{}',
                        checkpoint_id TEXT NOT NULL DEFAULT 'A',
                        videos_per_arm INTEGER,
                        start_at TEXT,
                        end_at TEXT,
                        created_at TEXT NOT NULL,
                        updated_at TEXT NOT NULL,
                        arms_json TEXT NOT NULL
                    );
                    CREATE TABLE IF NOT EXISTS assignments (
                        user_id TEXT NOT NULL,
                        experiment_id TEXT NOT NULL,
                        gate_bucket INTEGER NOT NULL,
                        arm_bucket INTEGER NOT NULL,
                        arm_id TEXT NOT NULL,
                        assigned_at TEXT NOT NULL,
                        PRIMARY KEY (user_id, experiment_id)
                    );
                    CREATE TABLE IF NOT EXISTS local_runs (
                        run_id TEXT PRIMARY KEY,
                        experiment_id TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        client_request_id TEXT NOT NULL,
                        checkpoint_id TEXT NOT NULL,
                        videos_per_arm INTEGER NOT NULL,
                        arms_json TEXT NOT NULL,
                        created_at TEXT NOT NULL,
                        expires_at TEXT NOT NULL,
                        UNIQUE (user_id, client_request_id)
                    );
                    CREATE TABLE IF NOT EXISTS metrics (
                        event_id TEXT PRIMARY KEY,
                        received_at TEXT NOT NULL,
                        user_id TEXT NOT NULL,
                        app_version TEXT,
                        experiment_id TEXT NOT NULL,
                        arm_id TEXT NOT NULL,
                        run_id TEXT,
                        kind TEXT NOT NULL,
                        seq INTEGER NOT NULL,
                        client_ts INTEGER NOT NULL,
                        data_json TEXT NOT NULL
                    );
                    CREATE INDEX IF NOT EXISTS idx_metrics_exp
                        ON metrics (experiment_id, arm_id, kind);
                    CREATE INDEX IF NOT EXISTS idx_metrics_user
                        ON metrics (user_id);
                    CREATE TABLE IF NOT EXISTS manifest_state (
                        id INTEGER PRIMARY KEY CHECK (id = 1),
                        revision INTEGER NOT NULL,
                        default_strategy_id TEXT,
                        default_strategy_version TEXT,
                        kill_switch INTEGER NOT NULL DEFAULT 0,
                        updated_at TEXT NOT NULL
                    );
                    CREATE TABLE IF NOT EXISTS app_releases (
                        platform TEXT NOT NULL,
                        version_code INTEGER NOT NULL,
                        version_name TEXT NOT NULL,
                        apk_url TEXT NOT NULL,
                        release_notes TEXT NOT NULL DEFAULT '',
                        apk_sha256 TEXT NOT NULL DEFAULT '',
                        published_at TEXT NOT NULL,
                        PRIMARY KEY (platform, version_code)
                    );
                    """
                )
                con.execute(
                    "INSERT OR IGNORE INTO manifest_state(id,revision,default_strategy_id,default_strategy_version,kill_switch,updated_at) "
                    "VALUES(1,1,NULL,NULL,0,?)", (utc_now(),)
                )
                con.commit()
            finally:
                con.close()

    # ---------------- manifest helpers ----------------

    def _manifest(self, con: sqlite3.Connection) -> sqlite3.Row:
        row = con.execute("SELECT * FROM manifest_state WHERE id=1").fetchone()
        if row is None:
            con.execute("INSERT INTO manifest_state(id,revision,updated_at) VALUES(1,1,?)", (utc_now(),))
            row = con.execute("SELECT * FROM manifest_state WHERE id=1").fetchone()
        return row

    def _bump(self, con: sqlite3.Connection) -> None:
        con.execute("UPDATE manifest_state SET revision=revision+1, updated_at=? WHERE id=1", (utc_now(),))

    # ---------------- app releases / update checks ----------------

    @staticmethod
    def _app_release(row: sqlite3.Row) -> dict:
        return {
            "platform": row["platform"],
            "versionCode": row["version_code"],
            "versionName": row["version_name"],
            "apkUrl": row["apk_url"],
            "releaseNotes": row["release_notes"],
            "sha256": row["apk_sha256"],
            "publishedAt": row["published_at"],
        }

    def list_app_releases(self) -> list[dict]:
        with self._lock:
            con = self._connect()
            try:
                rows = con.execute(
                    "SELECT * FROM app_releases ORDER BY platform, version_code DESC"
                ).fetchall()
                return [self._app_release(r) for r in rows]
            finally:
                con.close()

    def latest_app_release(self, platform: str) -> dict | None:
        with self._lock:
            con = self._connect()
            try:
                row = con.execute(
                    "SELECT * FROM app_releases WHERE platform=? ORDER BY version_code DESC LIMIT 1",
                    (platform,),
                ).fetchone()
                return None if row is None else self._app_release(row)
            finally:
                con.close()

    def check_app_update(self, platform: str, current_code: int | None,
                         current_name: str | None) -> dict:
        latest = self.latest_app_release(platform)
        available = bool(
            latest is not None and current_code is not None
            and int(latest["versionCode"]) > int(current_code)
        )
        return {
            "ok": True,
            "platform": platform,
            "checkedAt": utc_now(),
            "current": None if current_code is None else {
                "versionCode": int(current_code), "versionName": current_name or "",
            },
            "latest": latest,
            "updateAvailable": available,
        }

    def put_app_release(self, body: dict) -> tuple[dict, bool]:
        platform = str(body.get("platform", "android")).strip().lower()
        if not APP_PLATFORM_RE.fullmatch(platform):
            raise HttpError(400, "platform must match [a-z0-9_-]{1,32}")
        code = _int(body.get("versionCode"), "versionCode")
        if not (1 <= code <= 2147483647):
            raise HttpError(400, "versionCode must be 1..2147483647")
        name = str(body.get("versionName", "")).strip()
        if not name or len(name) > 60:
            raise HttpError(400, "versionName is required (1..60 chars)")
        url = str(body.get("apkUrl", "")).strip()
        if not url or len(url) > 2048 or not (url.startswith("https://") or url.startswith("http://") or url.startswith("/")):
            raise HttpError(400, "apkUrl must be http(s)://... or a /path")
        if url.startswith("//"):
            raise HttpError(400, "apkUrl must not be protocol-relative")
        notes = body.get("releaseNotes", "")
        if notes is None:
            notes = ""
        if not isinstance(notes, str) or len(notes) > 4000:
            raise HttpError(400, "releaseNotes must be a string of at most 4000 chars")
        digest = str(body.get("sha256", "")).strip().lower()
        if digest and not re.fullmatch(r"[0-9a-f]{64}", digest):
            raise HttpError(400, "sha256 must be 64 hex chars or empty")
        now = utc_now()
        with self._lock:
            con = self._connect()
            try:
                old = con.execute(
                    "SELECT 1 FROM app_releases WHERE platform=? AND version_code=?",
                    (platform, code),
                ).fetchone()
                con.execute(
                    "INSERT INTO app_releases(platform,version_code,version_name,apk_url,release_notes,apk_sha256,published_at) "
                    "VALUES(?,?,?,?,?,?,?) "
                    "ON CONFLICT(platform,version_code) DO UPDATE SET "
                    "version_name=excluded.version_name, apk_url=excluded.apk_url, "
                    "release_notes=excluded.release_notes, apk_sha256=excluded.apk_sha256, "
                    "published_at=excluded.published_at",
                    (platform, code, name, url, notes, digest, now),
                )
                con.commit()
                row = con.execute(
                    "SELECT * FROM app_releases WHERE platform=? AND version_code=?",
                    (platform, code),
                ).fetchone()
                return self._app_release(row), old is None
            finally:
                con.close()

    def delete_app_release(self, platform: str, code: int) -> dict:
        with self._lock:
            con = self._connect()
            try:
                cur = con.execute(
                    "DELETE FROM app_releases WHERE platform=? AND version_code=?",
                    (platform, code),
                )
                if cur.rowcount == 0:
                    raise HttpError(404, "app release not found")
                con.commit()
                return {"ok": True, "deleted": {"platform": platform, "versionCode": code}}
            finally:
                con.close()

    # ---------------- strategies ----------------

    @staticmethod
    def _strategy(row: sqlite3.Row) -> dict:
        return {
            "id": row["id"],
            "version": row["version"],
            "framework": row["framework"],
            "label": row["label"],
            "description": row["description"],
            "payload": json.loads(row["payload_json"]),
            "payloadHash": row["payload_hash"],
            "minAppVersion": row["min_app_version"],
            "requiredCapabilities": json.loads(row["required_capabilities_json"]),
            "status": row["status"],
            "createdAt": row["created_at"],
        }

    def put_strategy(self, strategy_id: str, body: dict) -> tuple[dict, bool]:
        if not STRATEGY_ID_RE.match(strategy_id or ""):
            raise HttpError(400, "strategy id must match [A-Za-z0-9_.-]{1,80}")
        version = str(body.get("version", "")).strip()
        if not version or len(version) > 100:
            raise HttpError(400, "version is required (1-100 chars)")
        framework = str(body.get("framework", "")).strip()
        if not framework or len(framework) > 120:
            raise HttpError(400, "framework is required (1-120 chars)")
        payload = body.get("payload")
        if not isinstance(payload, dict):
            raise HttpError(400, "payload must be a JSON object")
        label = str(body.get("label", strategy_id))[:200]
        description = str(body.get("description", ""))[:2000]
        min_app = str(body.get("minAppVersion", ""))[:40]
        required_caps = _strings(body.get("requiredCapabilities", []), 30)
        status = str(body.get("status", "published"))
        if status not in ("published", "draft"):
            raise HttpError(400, "status must be published|draft")
        digest = payload_hash(framework, payload)
        now = utc_now()
        caps_json = canonical(required_caps)
        with self._lock:
            con = self._connect()
            try:
                old = con.execute("SELECT * FROM strategies WHERE id=? AND version=?", (strategy_id, version)).fetchone()
                if old is not None:
                    same = (old["framework"] == framework and old["label"] == label
                            and old["description"] == description and old["payload_json"] == canonical(payload)
                            and old["min_app_version"] == min_app and old["required_capabilities_json"] == caps_json
                            and old["status"] == status)
                    if not same:
                        raise HttpError(409, f"strategy {strategy_id}@{version} already exists with different content; publish a new version")
                    return self._strategy(old), False
                validate_strategy_payload(framework, payload, required_caps, strategy_id, version)
                con.execute(
                    "INSERT INTO strategies(id,version,framework,label,description,payload_json,payload_hash,min_app_version,required_capabilities_json,status,created_at) "
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    (strategy_id, version, framework, label, description, canonical(payload), digest, min_app, caps_json, status, now),
                )
                self._bump(con)
                con.commit()
                row = con.execute("SELECT * FROM strategies WHERE id=? AND version=?", (strategy_id, version)).fetchone()
                return self._strategy(row), True
            finally:
                con.close()

    def get_strategy(self, strategy_id: str, version: str | None = None, include_draft: bool = False) -> dict | None:
        with self._lock:
            con = self._connect()
            try:
                if version is not None:
                    row = con.execute("SELECT * FROM strategies WHERE id=? AND version=?", (strategy_id, version)).fetchone()
                else:
                    row = con.execute(
                        "SELECT * FROM strategies WHERE id=? ORDER BY created_at DESC, rowid DESC LIMIT 1", (strategy_id,)
                    ).fetchone()
                if row is None or (row["status"] != "published" and not include_draft):
                    return None
                return self._strategy(row)
            finally:
                con.close()

    def list_strategies(self) -> list[dict]:
        with self._lock:
            con = self._connect()
            try:
                rows = con.execute("SELECT * FROM strategies ORDER BY created_at DESC, rowid DESC").fetchall()
                seen: set[str] = set()
                out: list[dict] = []
                for r in rows:
                    if r["id"] in seen:
                        continue
                    seen.add(r["id"])
                    out.append(self._strategy(r))
                return sorted(out, key=lambda x: x["id"])
            finally:
                con.close()

    def list_strategy_versions(self, sid: str) -> list[dict]:
        with self._lock:
            con = self._connect()
            try:
                rows = con.execute("SELECT * FROM strategies WHERE id=? ORDER BY created_at ASC, rowid ASC", (sid,)).fetchall()
                return [self._strategy(r) for r in rows]
            finally:
                con.close()

    # ---------------- users / enrollment ----------------

    @staticmethod
    def _user(row: sqlite3.Row) -> dict:
        return {"userId": row["user_id"], "createdAt": row["created_at"], "consentVersion": row["consent_version"],
                "platform": row["platform"], "lastAppVersion": row["last_app_version"],
                "lastModelFamily": row["last_model_family"], "disabledAt": row["disabled_at"]}

    def enroll(self, body: dict) -> dict:
        app_version = str(body.get("appVersion", "")).strip()
        if not app_version or len(app_version) > 60:
            raise HttpError(400, "appVersion is required")
        platform = str(body.get("platform", "")).strip()
        if not platform or len(platform) > 40:
            raise HttpError(400, "platform is required")
        consent = str(body.get("consentVersion", "")).strip()
        if not consent or len(consent) > 100:
            raise HttpError(400, "consentVersion is required")
        frameworks = _strings(body.get("frameworks", []), 50)
        capabilities = _strings(body.get("capabilities", []), 100)
        model = str(body.get("modelFamily", ""))[:120]
        token = secrets.token_urlsafe(36)
        user_id = "u_" + secrets.token_hex(8)
        now = utc_now()
        with self._lock:
            con = self._connect()
            try:
                con.execute(
                    "INSERT INTO users(user_id,token_hash,created_at,consent_version,platform,last_app_version,last_model_family,last_frameworks_json) "
                    "VALUES(?,?,?,?,?,?,?,?)",
                    (user_id, sha256_text(token), now, consent, platform, app_version, model, canonical(frameworks)),
                )
                con.commit()
            finally:
                con.close()
        return {"ok": True, "userId": user_id, "clientToken": token, "createdAt": now}

    def user_for_token(self, token: str | None) -> dict | None:
        if not token:
            return None
        with self._lock:
            con = self._connect()
            try:
                row = con.execute("SELECT * FROM users WHERE token_hash=? AND disabled_at IS NULL", (sha256_text(token),)).fetchone()
                return None if row is None else self._user(row)
            finally:
                con.close()

    def delete_user(self, user_id: str) -> dict:
        with self._lock:
            con = self._connect()
            try:
                if con.execute("SELECT 1 FROM users WHERE user_id=?", (user_id,)).fetchone() is None:
                    raise HttpError(404, "user not found")
                counts = {}
                for table in ("metrics", "assignments", "local_runs"):
                    cur = con.execute(f"DELETE FROM {table} WHERE user_id=?", (user_id,))
                    counts[table] = cur.rowcount
                con.execute("DELETE FROM users WHERE user_id=?", (user_id,))
                con.commit()
                return {"ok": True, "deletedUserId": user_id, "deleted": counts}
            finally:
                con.close()

    # ---------------- experiments ----------------

    @staticmethod
    def _experiment(row: sqlite3.Row) -> dict:
        arms = json.loads(row["arms_json"])
        return {
            "id": row["id"], "name": row["name"], "mode": row["mode"], "status": row["status"],
            "priority": row["priority"], "allocationBps": row["allocation_bps"],
            "eligibility": json.loads(row["eligibility_json"]),
            "checkpointId": row["checkpoint_id"], "videosPerArm": row["videos_per_arm"],
            "startAt": row["start_at"], "endAt": row["end_at"],
            "createdAt": row["created_at"], "updatedAt": row["updated_at"], "arms": arms,
            "protocol": "local-rollback-v1" if row["mode"] == "local_crossover" else "between-user-v1",
        }

    def _get_experiment_con(self, con: sqlite3.Connection, eid: str) -> sqlite3.Row | None:
        return con.execute("SELECT * FROM experiments WHERE id=?", (eid,)).fetchone()

    def get_experiment(self, eid: str) -> dict | None:
        with self._lock:
            con = self._connect()
            try:
                row = self._get_experiment_con(con, eid)
                return None if row is None else self._experiment(row)
            finally:
                con.close()

    def list_experiments(self) -> list[dict]:
        with self._lock:
            con = self._connect()
            try:
                rows = con.execute("SELECT * FROM experiments ORDER BY created_at DESC").fetchall()
                return [self._experiment(r) for r in rows]
            finally:
                con.close()

    def create_experiment(self, body: dict) -> dict:
        name = str(body.get("name", "")).strip()[:200] or "blind experiment"
        mode = body.get("mode", "local_crossover")
        if mode not in MODES:
            raise HttpError(400, "mode must be between_user or local_crossover")
        status = body.get("status", "running")
        if status not in EXP_STATUSES:
            raise HttpError(400, "status must be running|paused|stopped")
        arms_in = body.get("arms")
        if not isinstance(arms_in, list) or not (1 <= len(arms_in) <= 8):
            raise HttpError(400, "arms must be an array of 1-8 arms (local_crossover needs at least 2)")
        if mode == "local_crossover" and len(arms_in) < 2:
            raise HttpError(400, "local_crossover needs at least 2 arms")
        priority = _int(body.get("priority", 100), "priority")
        eligibility = body.get("eligibility", {})
        if not isinstance(eligibility, dict):
            raise HttpError(400, "eligibility must be an object")
        if "requiredCapabilities" in eligibility:
            _strings(eligibility["requiredCapabilities"], 100)
        if "platforms" in eligibility:
            _strings(eligibility["platforms"], 20)
        if "modelFamilies" in eligibility:
            _strings(eligibility["modelFamilies"], 50)
        if "allowUsers" in eligibility:
            _strings(eligibility["allowUsers"], 500)

        checkpoint = str(body.get("checkpointId", "A")).strip()
        if not checkpoint or len(checkpoint) > 120:
            raise HttpError(400, "checkpointId must be 1-120 chars")
        videos = body.get("videosPerArm")
        if mode == "local_crossover":
            if isinstance(videos, bool) or not isinstance(videos, int) or videos < 5 or videos > 500 or videos % 5 != 0:
                raise HttpError(400, "local_crossover videosPerArm must be a multiple of 5 from 5 to 500")
        elif videos is not None:
            _int(videos, "videosPerArm")
        allocation = _int(body.get("allocationBps", 10000), "allocationBps")
        if not (0 <= allocation <= 10000):
            raise HttpError(400, "allocationBps must be 0..10000")
        if mode == "local_crossover":
            allocation = 10000

        resolved: list[tuple[dict, dict]] = []
        for item in arms_in:
            if not isinstance(item, dict):
                raise HttpError(400, "each arm must be an object")
            sid = str(item.get("strategyId", "")).strip()
            sver = item.get("strategyVersion")
            sver = str(sver) if sver else None
            st = self.get_strategy(sid, sver)
            if st is None:
                raise HttpError(400, f"strategy not found: {sid}@{sver or 'latest'}")
            resolved.append((item, st))
        keys = [(st["id"], st["version"]) for _, st in resolved]
        if len(set(keys)) != len(keys):
            raise HttpError(400, "arms must reference distinct strategy versions")

        weights: list[int] = []
        if mode == "between_user":
            raw = [a.get("weightBps") for a, _ in resolved]
            if all(w is None for w in raw):
                base = 10000 // len(resolved)
                weights = [base] * len(resolved)
                weights[-1] += 10000 - sum(weights)
            else:
                for i, w in enumerate(raw):
                    if w is None:
                        raise HttpError(400, f"arm {i} missing weightBps")
                    weights.append(_int(w, "weightBps"))
                if any(w < 0 for w in weights) or sum(weights) != 10000:
                    raise HttpError(400, "between_user weightBps must be nonnegative and sum to 10000")
        else:
            weights = [0] * len(resolved)

        arms: list[dict] = []
        for i, (raw_arm, st) in enumerate(resolved):
            arm_id = "arm_" + secrets.token_hex(4)
            while any(a["armId"] == arm_id for a in arms):
                arm_id = "arm_" + secrets.token_hex(4)
            arms.append({
                "armId": arm_id,
                "order": i + 1,
                "label": str(raw_arm.get("label", f"arm-{i + 1}"))[:100],
                "weightBps": weights[i],
                "strategyId": st["id"],
                "strategyVersion": st["version"],
                "strategy": st,
            })

        exp_id = "exp_" + datetime.now().strftime("%Y%m%d-%H%M%S") + "_" + secrets.token_hex(3)
        now = utc_now()
        salt = secrets.token_hex(16)
        start_at = body.get("startAt")
        end_at = body.get("endAt")
        for v, label in ((start_at, "startAt"), (end_at, "endAt")):
            if v is not None and not isinstance(v, str):
                raise HttpError(400, label + " must be ISO string or null")
        with self._lock:
            con = self._connect()
            try:
                if status == "running":
                    other = con.execute("SELECT id FROM experiments WHERE mode=? AND status='running' LIMIT 1", (mode,)).fetchone()
                    if other is not None:
                        raise HttpError(409, f"another {mode} experiment is running: {other['id']}; stop it first")
                con.execute(
                    "INSERT INTO experiments(id,name,mode,status,priority,allocation_bps,salt,eligibility_json,checkpoint_id,videos_per_arm,start_at,end_at,created_at,updated_at,arms_json) "
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    (exp_id, name, mode, status, priority, allocation, salt, canonical(eligibility), checkpoint, videos,
                     start_at, end_at, now, now, canonical(arms)),
                )
                self._bump(con)
                con.commit()
            finally:
                con.close()
        return self.get_experiment(exp_id)

    def set_experiment_status(self, eid: str, status: str) -> dict:
        if status not in EXP_STATUSES:
            raise HttpError(400, "status must be running|paused|stopped")
        with self._lock:
            con = self._connect()
            try:
                row = self._get_experiment_con(con, eid)
                if row is None:
                    raise HttpError(404, "experiment not found")
                if status == "running":
                    other = con.execute("SELECT id FROM experiments WHERE mode=? AND status='running' AND id<>? LIMIT 1",
                                        (row["mode"], eid)).fetchone()
                    if other is not None:
                        raise HttpError(409, f"another {row['mode']} experiment is running: {other['id']}")
                con.execute("UPDATE experiments SET status=?, updated_at=? WHERE id=?", (status, utc_now(), eid))
                self._bump(con)
                con.commit()
            finally:
                con.close()
        return self.get_experiment(eid)

    # ---------------- assignment / sync ----------------

    @staticmethod
    def _bucket(salt: str, domain: str, experiment_id: str, user_id: str) -> int:
        msg = f"{domain}|{experiment_id}|{user_id}".encode("utf-8")
        digest = hmac.new(salt.encode("utf-8"), msg, hashlib.sha256).digest()
        return int.from_bytes(digest[:8], "big") % 10000

    @staticmethod
    def _eligible(exp_row: sqlite3.Row, exp: dict, user: dict, body: dict) -> bool:
        elig = exp.get("eligibility") or {}
        platform = str(body.get("platform", user.get("platform") or ""))
        app_version = str(body.get("appVersion", user.get("lastAppVersion") or ""))
        model = str(body.get("modelFamily", user.get("lastModelFamily") or ""))
        frameworks = set(body.get("frameworks") or [])
        capabilities = set(body.get("capabilities") or [])
        if elig.get("platforms") and platform not in elig["platforms"]:
            return False
        if elig.get("minAppVersion") and not version_ge(app_version, str(elig["minAppVersion"])):
            return False
        if elig.get("requiredCapabilities") and not set(elig["requiredCapabilities"]).issubset(capabilities):
            return False
        if elig.get("modelFamilies") and model not in elig["modelFamilies"]:
            return False
        if elig.get("allowUsers") and user["userId"] not in elig["allowUsers"]:
            return False
        # Exclude the experiment entirely if any arm uses a framework the client
        # does not support; otherwise randomization would be biased.
        for arm in exp["arms"]:
            if arm["strategy"]["framework"] not in frameworks:
                return False
        now = utc_now()
        if exp.get("startAt") and now < exp["startAt"]:
            return False
        if exp.get("endAt") and now > exp["endAt"]:
            return False
        return True

    def sync(self, user: dict, body: dict) -> dict:
        allow_experiment = body.get("experimentOptIn", True) is True
        frameworks = _strings(body.get("frameworks", []), 50)
        capabilities = _strings(body.get("capabilities", []), 100)
        app_version = str(body.get("appVersion", "")).strip()
        platform = str(body.get("platform", "")).strip()
        model = str(body.get("modelFamily", "")).strip()
        if not app_version or not platform:
            raise HttpError(400, "appVersion and platform are required")
        with self._lock:
            con = self._connect()
            try:
                man = self._manifest(con)
                default_strategy = None
                if man["default_strategy_id"] and man["default_strategy_version"]:
                    row = con.execute("SELECT * FROM strategies WHERE id=? AND version=? AND status='published'",
                                      (man["default_strategy_id"], man["default_strategy_version"])).fetchone()
                    if row is not None:
                        default_strategy = self._strategy(row)
                # Refresh last-seen metadata.
                con.execute(
                    "UPDATE users SET last_app_version=?, last_model_family=?, last_frameworks_json=? WHERE user_id=?",
                    (app_version, model, canonical(frameworks), user["userId"]),
                )
                assignment = None
                if allow_experiment and not bool(man["kill_switch"]):
                    # v0.2 allows at most one running between_user experiment.
                    rows = con.execute(
                        "SELECT * FROM experiments WHERE mode='between_user' AND status='running' "
                        "ORDER BY priority DESC, created_at DESC").fetchall()
                    for row in rows:
                        exp = self._experiment(row)
                        if not self._eligible(row, exp, user, {"platform": platform, "appVersion": app_version,
                                                               "modelFamily": model, "frameworks": frameworks,
                                                               "capabilities": capabilities}):
                            continue
                        gate = self._bucket(row["salt"], "gate", exp["id"], user["userId"])
                        arm_bucket = self._bucket(row["salt"], "arm", exp["id"], user["userId"])
                        if gate >= row["allocation_bps"]:
                            continue
                        existing = con.execute("SELECT * FROM assignments WHERE user_id=? AND experiment_id=?",
                                               (user["userId"], exp["id"])).fetchone()
                        if existing is not None:
                            chosen_arm = existing["arm_id"]
                        else:
                            chosen_arm = None
                            upto = 0
                            for arm in exp["arms"]:
                                upto += int(arm["weightBps"])
                                if arm_bucket < upto:
                                    chosen_arm = arm["armId"]
                                    break
                            if chosen_arm is None:
                                continue
                            con.execute(
                                "INSERT INTO assignments(user_id,experiment_id,gate_bucket,arm_bucket,arm_id,assigned_at) "
                                "VALUES(?,?,?,?,?,?)",
                                (user["userId"], exp["id"], gate, arm_bucket, chosen_arm, utc_now()),
                            )
                        arm = next((a for a in exp["arms"] if a["armId"] == chosen_arm), None)
                        if arm is None:
                            continue
                        assignment = {"experimentId": exp["id"], "mode": exp["mode"], "armId": arm["armId"],
                                      "priority": exp["priority"], "strategy": arm["strategy"]}
                        break
                con.commit()
                return {
                    "ok": True,
                    "manifestRevision": man["revision"],
                    "serverTime": utc_now(),
                    "ttlSec": 900,
                    "safety": {"killSwitch": bool(man["kill_switch"])},
                    "defaultStrategy": default_strategy,
                    "assignment": assignment,
                    "userId": user["userId"],
                }
            finally:
                con.close()

    def set_default(self, body: dict) -> dict:
        sid = str(body.get("strategyId", "")).strip()
        sver = body.get("strategyVersion")
        sver = str(sver) if sver else None
        st = self.get_strategy(sid, sver)
        if st is None:
            raise HttpError(400, "strategy not found")
        with self._lock:
            con = self._connect()
            try:
                if con.execute("SELECT 1 FROM experiments WHERE mode='between_user' AND status='running' LIMIT 1").fetchone():
                    raise HttpError(409, "a between_user experiment is running; stop it before changing the default strategy")
                con.execute("UPDATE manifest_state SET default_strategy_id=?, default_strategy_version=? WHERE id=1",
                            (st["id"], st["version"]))
                self._bump(con)
                con.commit()
                man = self._manifest(con)
                return {"ok": True, "manifestRevision": man["revision"], "defaultStrategy": st}
            finally:
                con.close()

    def set_kill_switch(self, enabled: bool) -> dict:
        with self._lock:
            con = self._connect()
            try:
                con.execute("UPDATE manifest_state SET kill_switch=? WHERE id=1", (1 if enabled else 0,))
                self._bump(con)
                con.commit()
                return {"ok": True, "killSwitch": enabled, "manifestRevision": self._manifest(con)["revision"]}
            finally:
                con.close()

    # ---------------- local crossover runs ----------------

    def local_run(self, user: dict, body: dict) -> dict:
        eid = str(body.get("experimentId", "")).strip()
        request_id = str(body.get("clientRequestId", "")).strip()
        if not request_id or len(request_id) > 200:
            raise HttpError(400, "clientRequestId is required")
        exp = self.get_experiment(eid)
        if exp is None:
            raise HttpError(404, "experiment not found")
        if exp["mode"] != "local_crossover":
            raise HttpError(400, "experiment is not local_crossover")
        if exp["status"] != "running":
            raise HttpError(409, "experiment is not running")
        if not self._eligible_for_local(exp, user, body):
            raise HttpError(403, "user/app not eligible for this local experiment")
        with self._lock:
            con = self._connect()
            try:
                old = con.execute("SELECT * FROM local_runs WHERE user_id=? AND client_request_id=?",
                                  (user["userId"], request_id)).fetchone()
                if old is not None:
                    if old["experiment_id"] != eid:
                        raise HttpError(409, "clientRequestId was already used for another experiment")
                    return self._local_run_payload(old)
                randomizer = secrets.SystemRandom()
                ordered = list(exp["arms"])
                randomizer.shuffle(ordered)
                arms = [{"armId": a["armId"], "order": i + 1, "strategy": a["strategy"]} for i, a in enumerate(ordered)]
                run_id = "lrun_" + datetime.now(timezone.utc).strftime("%Y%m%d%H%M%S") + "_" + secrets.token_hex(3)
                now = utc_now()
                expires = utc_after(24)
                con.execute(
                    "INSERT INTO local_runs(run_id,experiment_id,user_id,client_request_id,checkpoint_id,videos_per_arm,arms_json,created_at,expires_at) "
                    "VALUES(?,?,?,?,?,?,?,?,?)",
                    (run_id, eid, user["userId"], request_id, exp["checkpointId"], exp["videosPerArm"],
                     canonical(arms), now, expires),
                )
                row = con.execute("SELECT * FROM local_runs WHERE run_id=?", (run_id,)).fetchone()
                con.commit()
                return self._local_run_payload(row)
            finally:
                con.close()

    @staticmethod
    def _eligible_for_local(exp: dict, user: dict, body: dict) -> bool:
        elig = exp.get("eligibility") or {}
        if elig.get("allowUsers") and user["userId"] not in elig["allowUsers"]:
            return False
        caps = set(body.get("capabilities") or [])
        if elig.get("requiredCapabilities") and not set(elig["requiredCapabilities"]).issubset(caps):
            return False
        frameworks = set(body.get("frameworks") or [])
        for arm in exp["arms"]:
            if arm["strategy"]["framework"] not in frameworks:
                return False
        app_version = str(body.get("appVersion") or user.get("lastAppVersion") or "")
        if elig.get("minAppVersion") and not version_ge(app_version, str(elig["minAppVersion"])):
            return False
        return True

    @staticmethod
    def _local_run_payload(row: sqlite3.Row) -> dict:
        return {"ok": True, "runId": row["run_id"], "experimentId": row["experiment_id"],
                "checkpointId": row["checkpoint_id"], "videosPerArm": row["videos_per_arm"],
                "protocol": "local-rollback-v1", "arms": json.loads(row["arms_json"]),
                "createdAt": row["created_at"], "expiresAt": row["expires_at"]}

    # ---------------- metrics ----------------

    def ingest_metrics(self, user: dict, payload: Any) -> dict:
        if isinstance(payload, list):
            events = payload
        elif isinstance(payload, dict) and isinstance(payload.get("events"), list):
            events = payload["events"]
        elif isinstance(payload, dict):
            events = [payload]
        else:
            raise HttpError(400, "metrics body must be an event object, array, or {events:[...]}")
        if not events:
            raise HttpError(400, "no metric events")
        if len(events) > MAX_BATCH:
            raise HttpError(413, f"too many events in one batch (max {MAX_BATCH})")

        with self._lock:
            con = self._connect()
            try:
                validated: list[dict] = []
                invalid: list[str] = []
                exps: dict[str, sqlite3.Row] = {}
                for i, ev in enumerate(events):
                    if not isinstance(ev, dict):
                        invalid.append(f"events[{i}] is not an object"); continue
                    event_id = ev.get("eventId")
                    if not isinstance(event_id, str) or not event_id.strip() or len(event_id) > 200:
                        invalid.append(f"events[{i}].eventId missing/invalid"); continue
                    eid = ev.get("experimentId"); arm_id = ev.get("armId"); kind = ev.get("kind")
                    if not isinstance(eid, str) or not eid: invalid.append(f"events[{i}].experimentId missing"); continue
                    if not isinstance(arm_id, str) or not arm_id: invalid.append(f"events[{i}].armId missing"); continue
                    if not isinstance(kind, str) or not kind.strip() or len(kind) > 80: invalid.append(f"events[{i}].kind missing/invalid"); continue
                    try:
                        seq = _int(ev.get("seq"), "seq")
                        client_ts = _int(ev.get("clientTime"), "clientTime")
                    except HttpError as e:
                        invalid.append(f"events[{i}].{e.message}"); continue
                    data = ev.get("data", {})
                    if not isinstance(data, dict):
                        invalid.append(f"events[{i}].data must be an object"); continue
                    if eid not in exps:
                        row = self._get_experiment_con(con, eid)
                        if row is None:
                            invalid.append(f"events[{i}].experimentId not found: {eid}"); continue
                        exps[eid] = row
                    exp_row = exps[eid]; arms = json.loads(exp_row["arms_json"])
                    arm = next((a for a in arms if a["armId"] == arm_id), None)
                    if arm is None:
                        invalid.append(f"events[{i}].armId not in experiment"); continue
                    run_id = ev.get("runId")
                    if exp_row["mode"] == "local_crossover":
                        if not isinstance(run_id, str) or not run_id:
                            invalid.append(f"events[{i}].runId required for local_crossover"); continue
                        run = con.execute("SELECT * FROM local_runs WHERE run_id=?", (run_id,)).fetchone()
                        if run is None or run["user_id"] != user["userId"] or run["experiment_id"] != eid:
                            invalid.append(f"events[{i}].runId does not belong to this user/experiment"); continue
                        run_arms = json.loads(run["arms_json"])
                        if not any(a["armId"] == arm_id for a in run_arms):
                            invalid.append(f"events[{i}].armId not in local run"); continue
                    else:
                        if run_id not in (None, ""):
                            invalid.append(f"events[{i}].runId only allowed for local_crossover"); continue
                        assigned = con.execute("SELECT arm_id FROM assignments WHERE user_id=? AND experiment_id=?",
                                               (user["userId"], eid)).fetchone()
                        if assigned is None or assigned["arm_id"] != arm_id:
                            invalid.append(f"events[{i}].user is not assigned to this arm"); continue
                    if kind == "round":
                        shown = data.get("itemsShown"); likes = data.get("likeCount"); completed = data.get("completed")
                        if isinstance(shown, bool) or not isinstance(shown, int) or not (0 <= shown <= 20):
                            invalid.append(f"events[{i}].data.itemsShown invalid"); continue
                        if isinstance(likes, bool) or not isinstance(likes, int) or not (0 <= likes <= shown):
                            invalid.append(f"events[{i}].data.likeCount invalid"); continue
                        if not isinstance(completed, bool):
                            invalid.append(f"events[{i}].data.completed must be boolean"); continue
                    validated.append({"event_id": event_id.strip(), "user_id": user["userId"], "eid": eid, "arm_id": arm_id,
                                      "run_id": run_id if isinstance(run_id, str) and run_id else None,
                                      "kind": kind.strip(), "seq": seq, "client_ts": client_ts,
                                      "app_version": str(ev.get("appVersion", ""))[:120] or None,
                                      "data": data})
                if invalid:
                    raise HttpError(400, "invalid metrics batch; nothing inserted: " + "; ".join(invalid[:12]))
                accepted = 0; duplicates = 0
                for v in validated:
                    if con.execute("SELECT 1 FROM metrics WHERE event_id=?", (v["event_id"],)).fetchone():
                        duplicates += 1; continue
                    con.execute(
                        "INSERT INTO metrics(event_id,received_at,user_id,app_version,experiment_id,arm_id,run_id,kind,seq,client_ts,data_json) "
                        "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                        (v["event_id"], utc_now(), v["user_id"], v["app_version"], v["eid"], v["arm_id"], v["run_id"],
                         v["kind"], v["seq"], v["client_ts"], canonical(v["data"])),
                    )
                    accepted += 1
                con.commit()
                return {"ok": True, "accepted": accepted, "duplicates": duplicates, "received": len(events)}
            finally:
                con.close()

    def list_metrics(self, exp_id: str, arm_id: str | None = None, kind: str | None = None, limit: int = 200) -> dict:
        if self.get_experiment(exp_id) is None:
            raise HttpError(404, "experiment not found: " + exp_id)
        limit = max(1, min(int(limit), 1000))
        sql = "SELECT * FROM metrics WHERE experiment_id=?"; args: list[Any] = [exp_id]
        if arm_id:
            sql += " AND arm_id=?"; args.append(arm_id)
        if kind:
            sql += " AND kind=?"; args.append(kind)
        sql += " ORDER BY received_at ASC, rowid ASC LIMIT ?"; args.append(limit)
        with self._lock:
            con = self._connect()
            try:
                rows = con.execute(sql, args).fetchall()
                return {"ok": True, "events": [
                    {"eventId": r["event_id"], "userId": r["user_id"], "experimentId": r["experiment_id"],
                     "armId": r["arm_id"], "runId": r["run_id"], "kind": r["kind"], "seq": r["seq"],
                     "clientTime": r["client_ts"], "receivedAt": r["received_at"], "data": json.loads(r["data_json"])}
                    for r in rows]}
            finally:
                con.close()

    def metrics_summary(self, exp_id: str) -> dict:
        exp = self.get_experiment(exp_id)
        if exp is None:
            raise HttpError(404, "experiment not found: " + exp_id)
        with self._lock:
            con = self._connect()
            try:
                rows = con.execute("SELECT * FROM metrics WHERE experiment_id=? ORDER BY received_at, rowid", (exp_id,)).fetchall()
                assignments = con.execute("SELECT arm_id, count(*) n FROM assignments WHERE experiment_id=? GROUP BY arm_id", (exp_id,)).fetchall()
            finally:
                con.close()
        assigned = {r["arm_id"]: r["n"] for r in assignments}
        by_arm: dict[str, dict] = {}
        for a in exp["arms"]:
            by_arm[a["armId"]] = {
                "armId": a["armId"], "order": a["order"], "strategyId": a["strategyId"],
                "strategyVersion": a["strategyVersion"], "weightBps": a["weightBps"],
                "assignedUsers": assigned.get(a["armId"], 0),
                "exposedUsers": 0, "eventCount": 0, "byKind": {},
                "completedRounds": 0, "itemsShown": 0, "likes": 0,
                "likesPerCompletedRound": None, "likeRatePerShown": None,
            }
        exposed: dict[str, set] = {a["armId"]: set() for a in exp["arms"]}
        for r in rows:
            arm = by_arm.get(r["arm_id"])
            if arm is None: continue
            arm["eventCount"] += 1
            arm["byKind"][r["kind"]] = arm["byKind"].get(r["kind"], 0) + 1
            if r["kind"] == "exposure":
                exposed[r["arm_id"]].add(r["user_id"])
            if r["kind"] == "round":
                d = json.loads(r["data_json"])
                if d.get("completed") is True:
                    arm["completedRounds"] += 1
                    arm["itemsShown"] += int(d.get("itemsShown", 0))
                    arm["likes"] += int(d.get("likeCount", 0))
        for aid, arm in by_arm.items():
            arm["exposedUsers"] = len(exposed[aid])
            if arm["completedRounds"] > 0:
                arm["likesPerCompletedRound"] = arm["likes"] / arm["completedRounds"]
            if arm["itemsShown"] > 0:
                arm["likeRatePerShown"] = arm["likes"] / arm["itemsShown"]
        return {"ok": True, "experimentId": exp_id, "arms": [by_arm[a["armId"]] for a in exp["arms"]]}

    def metrics_analysis(self, exp_id: str, control_arm_id: str | None = None,
                         bootstrap_samples: int = 2000, permutations: int = 5000) -> dict:
        """User-level analysis for a between-user experiment.

        Each user gets one outcome: mean likes per completed round across their own
        completed rounds. Comparisons are arm minus control. Confidence intervals
        resample users within each arm (cluster bootstrap). P-values are two-sided
        permutation tests over user outcomes. Assignment counts get a chi-square
        sample-ratio-mismatch diagnostic against the declared arm weights.
        """
        exp = self.get_experiment(exp_id)
        if exp is None:
            raise HttpError(404, "experiment not found: " + exp_id)
        if exp["mode"] != "between_user":
            raise HttpError(400, "metrics_analysis is only defined for between_user experiments")
        arms = exp["arms"]
        if control_arm_id is None:
            control_arm_id = sorted(arms, key=lambda a: a["order"])[0]["armId"]
        if not any(a["armId"] == control_arm_id for a in arms):
            raise HttpError(400, "control arm is not part of this experiment")
        summary = self.metrics_summary(exp_id)
        sm_by = {a["armId"]: a for a in summary["arms"]}

        with self._lock:
            con = self._connect()
            try:
                rows = con.execute(
                    "SELECT arm_id,user_id,data_json FROM metrics WHERE experiment_id=? AND kind='round'",
                    (exp_id,),
                ).fetchall()
                assigned_rows = con.execute(
                    "SELECT arm_id,count(*) n FROM assignments WHERE experiment_id=? GROUP BY arm_id", (exp_id,),
                ).fetchall()
            finally:
                con.close()
        valid_ids = {a["armId"] for a in arms}
        # user_id -> [completed_rounds, likes]
        per_user: dict[str, dict[str, list[int]]] = {a["armId"]: {} for a in arms}
        for r in rows:
            if r["arm_id"] not in valid_ids:
                continue
            try:
                d = json.loads(r["data_json"])
                if d.get("completed") is not True:
                    continue
                rec = per_user[r["arm_id"]].setdefault(r["user_id"], [0, 0])
                rec[0] += 1
                rec[1] += int(d.get("likeCount", 0))
            except (ValueError, TypeError, json.JSONDecodeError):
                continue
        arm_out: list[dict] = []
        outcomes: dict[str, list[float]] = {}
        for a in arms:
            aid = a["armId"]; users = per_user[aid]
            vals = [v[1] / v[0] for v in users.values() if v[0] > 0]
            outcomes[aid] = vals
            n = len(vals)
            mean = (sum(vals) / n) if n else None
            sd = None
            if n >= 2:
                sd = math.sqrt(sum((x - mean) ** 2 for x in vals) / (n - 1))
            base = sm_by[aid]
            arm_out.append({
                "armId": aid, "order": a["order"], "label": a.get("label", ""),
                "strategyId": a["strategyId"], "strategyVersion": a["strategyVersion"],
                "weightBps": a["weightBps"], "assignedUsers": base["assignedUsers"],
                "exposedUsers": base["exposedUsers"], "completedRounds": base["completedRounds"],
                "itemsShown": base["itemsShown"], "likes": base["likes"],
                "evaluableUsers": n, "perUserMetricMean": mean,
                "perUserMetricSD": sd,
                "pooledLikesPerCompletedRound": base["likesPerCompletedRound"],
                "likeRatePerShown": base["likeRatePerShown"],
                "isControl": aid == control_arm_id,
            })

        def seeded(*parts: str) -> int:
            return int.from_bytes(hashlib.sha256("|".join(parts).encode("utf-8")).digest()[:8], "big")

        comparisons: list[dict] = []
        control_vals = outcomes[control_arm_id]
        for a in arms:
            aid = a["armId"]
            if aid == control_arm_id:
                continue
            arm_vals = outcomes[aid]
            out = {
                "armId": aid, "controlArmId": control_arm_id,
                "armMean": (sum(arm_vals) / len(arm_vals)) if arm_vals else None,
                "controlMean": (sum(control_vals) / len(control_vals)) if control_vals else None,
                "difference": None, "ci95": None, "permutationPValue": None,
                "evaluableUsersArm": len(arm_vals), "evaluableUsersControl": len(control_vals),
            }
            if arm_vals and control_vals:
                ma = sum(arm_vals) / len(arm_vals); mc = sum(control_vals) / len(control_vals)
                obs = ma - mc
                out["difference"] = obs
                rng = random.Random(seeded(exp_id, aid, control_arm_id, "perm"))
                pooled = arm_vals + control_vals
                total = sum(pooled); na = len(arm_vals); nc = len(control_vals)
                extreme = 0
                for _ in range(permutations):
                    rng.shuffle(pooled)
                    sa = sum(pooled[:na])
                    diff = sa / na - (total - sa) / nc
                    if abs(diff) + 1e-12 >= abs(obs):
                        extreme += 1
                out["permutationPValue"] = (extreme + 1) / (permutations + 1)
                if na >= 2 and nc >= 2:
                    rng = random.Random(seeded(exp_id, aid, control_arm_id, "boot"))
                    diffs = []
                    for _ in range(bootstrap_samples):
                        sa = 0.0
                        for _ in range(na): sa += arm_vals[rng.randrange(na)]
                        sc = 0.0
                        for _ in range(nc): sc += control_vals[rng.randrange(nc)]
                        diffs.append(sa / na - sc / nc)
                    diffs.sort()
                    lo = diffs[int(0.025 * (len(diffs) - 1))]
                    hi = diffs[int(0.975 * (len(diffs) - 1))]
                    out["ci95"] = [lo, hi]
            comparisons.append(out)

        # Sample-ratio-mismatch diagnostic over assigned users.
        assigned = {r["arm_id"]: r["n"] for r in assigned_rows}
        total_assigned = sum(assigned.get(a["armId"], 0) for a in arms)
        srm = {"test": "chi-square goodness-of-fit on assigned users",
               "observed": {a["armId"]: assigned.get(a["armId"], 0) for a in arms},
               "expected": None, "chiSquare": None, "df": None, "pValue": None, "alert": False}
        if total_assigned > 0:
            expected = {a["armId"]: total_assigned * a["weightBps"] / 10000.0 for a in arms}
            chi = sum((assigned.get(a["armId"], 0) - expected[a["armId"]]) ** 2 / expected[a["armId"]]
                      for a in arms if expected[a["armId"]] > 0)
            df = sum(1 for a in arms if expected[a["armId"]] > 0) - 1
            p_srm = chi_square_sf(chi, df) if df > 0 else 1.0
            srm.update({"expected": expected, "chiSquare": chi, "df": df, "pValue": p_srm,
                        "alert": bool(p_srm < 0.001)})
        warnings: list[str] = []
        if len(arms) < 2:
            warnings.append("single-arm experiment: no between-arm comparison")
        for a in arm_out:
            if a["evaluableUsers"] < 2:
                warnings.append(a["armId"] + " has fewer than 2 users with a completed round")
        if total_assigned == 0:
            warnings.append("no assigned users: SRM test not applicable")
        return {
            "ok": True, "analysisVersion": 1, "experimentId": exp_id,
            "generatedAt": utc_now(), "primaryMetric": "likesPerCompletedRound",
            "unitOfAnalysis": "user",
            "method": {
                "userOutcome": "mean over the user's completed rounds of likeCount per round",
                "comparison": "armMean - controlMean",
                "confidenceInterval": "two-sided 95% percentile bootstrap resampling users within arm",
                "pValue": "two-sided randomization permutation test on user outcome means",
                "bootstrapSamples": bootstrap_samples, "permutations": permutations,
                "srm": srm["test"],
            },
            "controlArmId": control_arm_id, "arms": arm_out, "comparisons": comparisons,
            "srm": srm, "warnings": warnings,
            "definitions": {
                "evaluableUsers": "assigned users with at least one completed round (descriptive/available-case)",
                "notITT": "Users with no completed round are counted in assignedUsers but not in armMean; report attrition too.",
            },
        }


class Handler(BaseHTTPRequestHandler):
    server_version = "BiliLoopControl/" + SERVER_VERSION
    protocol_version = "HTTP/1.1"
    store: Store
    admin_token: str = ""

    def log_message(self, fmt: str, *args: Any) -> None:
        # paths only; never log Authorization/admin tokens or bodies
        sys.stderr.write("%s - - [%s] %s\n" % (self.address_string(), self.log_date_time_string(), fmt % args))

    def _send_json(self, status: int, obj: Any) -> None:
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type,Authorization,X-Admin-Token")
        self.end_headers()
        self.wfile.write(body)

    def _error(self, status: int, message: str) -> None:
        self._send_json(status, {"ok": False, "error": message, "status": status})

    def _admin_ok(self) -> bool:
        got = self.headers.get("X-Admin-Token", "")
        if not self.admin_token:
            return False
        a, b = got.encode(), self.admin_token.encode()
        return len(a) == len(b) and hmac.compare_digest(a, b)

    def _bearer(self) -> str | None:
        h = self.headers.get("Authorization", "")
        if h.lower().startswith("bearer "):
            return h[7:].strip()
        return None

    def _json_body(self) -> Any:
        try:
            n = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            raise HttpError(400, "invalid Content-Length")
        if n < 0 or n > MAX_BODY:
            raise HttpError(413, "request body too large (max 4 MiB)")
        raw = self.rfile.read(n) if n else b""
        if not raw:
            raise HttpError(400, "JSON body required")
        try:
            return json.loads(raw.decode("utf-8"))
        except Exception as e:
            raise HttpError(400, "invalid JSON: " + str(e))

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self.send_header("Content-Length", "0")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type,Authorization,X-Admin-Token")
        self.end_headers()

    def do_GET(self) -> None: self._dispatch("GET")
    def do_POST(self) -> None: self._dispatch("POST")
    def do_PUT(self) -> None: self._dispatch("PUT")
    def do_DELETE(self) -> None: self._dispatch("DELETE")

    def _dispatch(self, method: str) -> None:
        try:
            parsed = urllib.parse.urlparse(self.path)
            path = parsed.path
            q = urllib.parse.parse_qs(parsed.query)
            if path in ("/health", "/v1/health"):
                self._send_json(200, {"ok": True, "service": SERVICE, "version": SERVER_VERSION, "scope": SCOPE, "time": utc_now()})
                return
            if path == "/":
                self._send_json(200, {"ok": True, "service": SERVICE, "version": SERVER_VERSION, "scope": SCOPE,
                                      "docs": "README.md", "clientApi": ["/v1/client/enroll", "/v1/client/sync",
                                      "/v1/client/local-crossover", "/v1/metrics", "/v1/app/update"],
                                      "downloads": "/downloads/<filename>.apk"})
                return
            if path.startswith("/downloads/"):
                self._serve_apk(method, path)
                return
            parts = [p for p in path.split("/") if p]
            if len(parts) >= 2 and parts[0] == "v1":
                tail = parts[1:]
                if tail[0] == "app":
                    if tail == ["app", "update"] and method == "GET":
                        self._app_update(q)
                        return
                if tail[0] == "admin":
                    if not self._admin_ok():
                        self._error(401, "need X-Admin-Token")
                        return
                    self._admin(method, tail[1:], q)
                    return
                if tail[0] == "client":
                    self._client(method, tail[1:], q)
                    return
                if tail[0] == "metrics" and len(tail) == 1 and method == "POST":
                    user = self._auth_user()
                    self._send_json(200, self.store.ingest_metrics(user, self._json_body()))
                    return
            self._error(404, "not found")
        except HttpError as e:
            self._error(e.status, e.message)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except Exception as e:
            sys.stderr.write(f"server error: {type(e).__name__}: {e}\n")
            try: self._error(500, f"{type(e).__name__}: {e}")
            except Exception: pass

    def _app_update(self, q: dict[str, list[str]]) -> None:
        platform = (q.get("platform") or ["android"])[0].strip().lower()
        if not APP_PLATFORM_RE.fullmatch(platform):
            raise HttpError(400, "platform must match [a-z0-9_-]{1,32}")
        raw_code = (q.get("versionCode") or [""])[0].strip()
        current_code: int | None = None
        if raw_code:
            try:
                current_code = int(raw_code)
            except ValueError:
                raise HttpError(400, "versionCode must be a non-negative integer")
            if current_code < 0 or current_code > 2147483647:
                raise HttpError(400, "versionCode must be 0..2147483647")
        current_name = (q.get("versionName") or [""])[0][:60]
        self._send_json(200, self.store.check_app_update(
            platform, current_code, current_name if current_code is not None else None))

    def _serve_apk(self, method: str, path: str) -> None:
        if method != "GET":
            raise HttpError(404, "not found")
        name = urllib.parse.unquote(path[len("/downloads/"):])
        if not APK_NAME_RE.fullmatch(name):
            raise HttpError(404, "apk not found")
        root = (self.store.data_dir / "apk").resolve()
        target = (root / name).resolve()
        if target.parent != root or not target.is_file():
            raise HttpError(404, "apk not found")
        size = target.stat().st_size
        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.android.package-archive")
        self.send_header("Content-Length", str(size))
        self.send_header("Content-Disposition", 'attachment; filename="' + name + '"')
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        with target.open("rb") as fh:
            while True:
                chunk = fh.read(64 * 1024)
                if not chunk:
                    break
                self.wfile.write(chunk)
        self.wfile.flush()

    def _auth_user(self) -> dict:
        user = self.store.user_for_token(self._bearer())
        if user is None:
            raise HttpError(401, "need Authorization: Bearer <clientToken> (enroll first)")
        return user

    def _client(self, method: str, tail: list[str], q: dict[str, list[str]]) -> None:
        if len(tail) == 1 and tail[0] == "enroll" and method == "POST":
            body = self._json_body()
            if not isinstance(body, dict): raise HttpError(400, "body must be an object")
            self._send_json(200, self.store.enroll(body)); return
        user = self._auth_user()
        if len(tail) == 1 and tail[0] == "sync" and method == "POST":
            body = self._json_body()
            if not isinstance(body, dict): raise HttpError(400, "body must be an object")
            self._send_json(200, self.store.sync(user, body)); return
        if len(tail) == 1 and tail[0] == "local-crossover" and method == "POST":
            body = self._json_body()
            if not isinstance(body, dict): raise HttpError(400, "body must be an object")
            self._send_json(200, self.store.local_run(user, body)); return
        raise HttpError(404, "not found")

    def _admin(self, method: str, tail: list[str], q: dict[str, list[str]]) -> None:
        if not tail:
            raise HttpError(404, "not found")
        if tail[0] == "strategies":
            if len(tail) == 1 and method == "GET":
                self._send_json(200, {"ok": True, "strategies": self.store.list_strategies()}); return
            if len(tail) == 2 and method == "GET":
                st = self.store.get_strategy(urllib.parse.unquote(tail[1]), (q.get("version") or [None])[0], include_draft=True)
                if st is None: raise HttpError(404, "strategy not found")
                self._send_json(200, {"ok": True, "strategy": st}); return
            if len(tail) == 2 and method == "PUT":
                body = self._json_body()
                if not isinstance(body, dict): raise HttpError(400, "body must be an object")
                st, created = self.store.put_strategy(urllib.parse.unquote(tail[1]), body)
                self._send_json(200, {"ok": True, "created": created, "strategy": st}); return
            if len(tail) == 3 and tail[2] == "versions" and method == "GET":
                vs = self.store.list_strategy_versions(urllib.parse.unquote(tail[1]))
                if not vs: raise HttpError(404, "strategy not found")
                self._send_json(200, {"ok": True, "versions": vs}); return
            raise HttpError(404, "not found")
        if tail[0] == "experiments":
            if len(tail) == 1 and method == "GET":
                self._send_json(200, {"ok": True, "experiments": self.store.list_experiments()}); return
            if len(tail) == 1 and method == "POST":
                body = self._json_body()
                if not isinstance(body, dict): raise HttpError(400, "body must be an object")
                self._send_json(200, {"ok": True, "experiment": self.store.create_experiment(body)}); return
            if len(tail) == 2 and method == "GET":
                exp = self.store.get_experiment(urllib.parse.unquote(tail[1]))
                if exp is None: raise HttpError(404, "experiment not found")
                self._send_json(200, {"ok": True, "experiment": exp}); return
            eid = urllib.parse.unquote(tail[1])
            if len(tail) == 3 and tail[2] == "status" and method == "POST":
                body = self._json_body()
                st = self.store.set_experiment_status(eid, str(body.get("status", "")))
                self._send_json(200, {"ok": True, "experiment": st}); return
            if len(tail) == 3 and tail[2] == "summary" and method == "GET":
                self._send_json(200, self.store.metrics_summary(eid)); return
            if len(tail) == 3 and tail[2] == "analysis" and method == "GET":
                try:
                    boot = int((q.get("bootstrap") or ["2000"])[0])
                    perms = int((q.get("permutations") or ["5000"])[0])
                except ValueError:
                    raise HttpError(400, "bootstrap and permutations must be integers")
                if not (100 <= boot <= 20000) or not (100 <= perms <= 20000):
                    raise HttpError(400, "bootstrap and permutations must be in 100..20000")
                control = (q.get("control") or [None])[0]
                self._send_json(200, self.store.metrics_analysis(eid, control, boot, perms)); return
            if len(tail) == 3 and tail[2] == "metrics" and method == "GET":
                try: limit = int((q.get("limit") or ["200"])[0])
                except ValueError: raise HttpError(400, "limit must be integer")
                self._send_json(200, self.store.list_metrics(eid, (q.get("armId") or [None])[0],
                                                             (q.get("kind") or [None])[0], limit)); return
            raise HttpError(404, "not found")
        if len(tail) == 1 and tail[0] == "default" and method == "PUT":
            body = self._json_body()
            if not isinstance(body, dict): raise HttpError(400, "body must be an object")
            self._send_json(200, self.store.set_default(body)); return
        if len(tail) == 1 and tail[0] == "safety" and method == "POST":
            body = self._json_body()
            self._send_json(200, self.store.set_kill_switch(_bool(body.get("killSwitch"), "killSwitch"))); return
        if len(tail) == 2 and tail[0] == "users" and method == "DELETE":
            self._send_json(200, self.store.delete_user(urllib.parse.unquote(tail[1]))); return
        if tail[0] == "app-releases":
            if len(tail) == 1 and method == "GET":
                releases = self.store.list_app_releases()
                latest_by_platform: dict[str, dict] = {}
                for rel in releases:
                    latest_by_platform.setdefault(rel["platform"], rel)
                self._send_json(200, {"ok": True, "releases": releases,
                                      "latestByPlatform": latest_by_platform})
                return
            if len(tail) == 1 and method in ("POST", "PUT"):
                body = self._json_body()
                if not isinstance(body, dict):
                    raise HttpError(400, "body must be an object")
                rel, created = self.store.put_app_release(body)
                self._send_json(200, {"ok": True, "created": created, "release": rel})
                return
            if len(tail) == 3 and method == "DELETE":
                platform = urllib.parse.unquote(tail[1]).lower()
                try:
                    code = int(tail[2])
                except ValueError:
                    raise HttpError(400, "versionCode must be an integer")
                self._send_json(200, self.store.delete_app_release(platform, code))
                return
            raise HttpError(404, "not found")
        raise HttpError(404, "not found")


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="BiliLoop strategy + metrics control server")
    ap.add_argument("--host", default="127.0.0.1")
    ap.add_argument("--port", type=int, default=8787)
    ap.add_argument("--data-dir", default=str(Path(__file__).resolve().parent / "data"))
    ap.add_argument("--admin-token", default=os.environ.get("BILILOOP_ADMIN_TOKEN", ""))
    args = ap.parse_args(argv)
    if not args.admin_token:
        ap.error("--admin-token or BILILOOP_ADMIN_TOKEN is required")
    Handler.store = Store(Path(args.data_dir))
    Handler.admin_token = args.admin_token
    httpd = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"{SERVICE} {SERVER_VERSION} listening on http://{args.host}:{httpd.server_address[1]}/")
    print("Scope: strategy-update + metrics-ingest (no recommender/state snapshots)")
    print("Data: " + str(Handler.store.data_dir))
    sys.stdout.flush()
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
