# BiliLoop control plane

Optional server for **strategy distribution** and **minimal A/B metrics**. It does not call an LLM, search Bilibili, store recommendation context, or upload a user's local snapshot. The Android app works normally without it.

- Python 3.12, standard-library `http.server` + SQLite (WAL). No third-party packages.
- Client entry: `http://127.0.0.1:8787` in local development, behind HTTPS in production.
- Admin endpoints use `X-Admin-Token`. Set `BILILOOP_ADMIN_TOKEN` in the server environment, not in the APK or source.
- `data/`, `build/`, `*.log` and `.deploy/` are local-only and gitignored.

**v0.3.0 additions:** schema validation for the known `bililoop.v2-settings` / `bililoop.v3-method` strategy payloads (unknown frameworks remain opaque), and a user-level experiment `analysis` endpoint (cluster bootstrap CI, permutation test, SRM). Operator CLI and paper-to-experiment protocol template: [`ab_admin.py`](ab_admin.py) and [`protocols/README.md`](protocols/README.md).

**v0.4.0 additions:** app release registry and update check — public `GET /v1/app/update`, admin `/v1/admin/app-releases`, and APK streaming from `data/apk/`. The process scope now includes `app-update`.

**v0.5.0 additions:** `bililoop.methodscript/v1` payload validation (script ≤64000, requires `strategy-script.v1`, params/timeout limits) and client MethodScript runtime + rollback; v2-settings/v3-method unchanged.

**v0.5.1 additions:** MethodScript offline RSA-3072 signatures verified at publish (`methodscript.signed.v1` + `strategy-script.v1` required) and signed permission manifest; client verifies at apply and before execution. Sign with `tools/sign_methodscript.py` (private key stays offline).

## Run locally

```powershell
$env:BILILOOP_ADMIN_TOKEN = "<a long random admin secret>"
python server.py --host 127.0.0.1 --port 8787 --data-dir ./data
```

or with the helper:

```powershell
$env:BILILOOP_ADMIN_TOKEN = "<a long random admin secret>"
.\run.ps1 -Port 8787 -ListenHost 127.0.0.1
```

For internet use, put it behind an HTTPS reverse proxy. Do not expose the admin API without TLS and a secret token.

## What it does

1. Registers immutable, versioned **strategies** (`framework`, `payload`, `minAppVersion`, `requiredCapabilities`). Known frameworks have their payload schema validated at publish time; unknown frameworks remain opaque.
2. Enrolls **anonymous users** (`/v1/client/enroll`): returns one random `userId` and `clientToken`; only the token hash is stored. Later client requests use `Authorization: Bearer <clientToken>`.
3. Assigns strategies (`/v1/client/sync`): supports `between_user` online assignment and the `local_crossover` plan (the Android client currently implements the online path; local snapshot rollback and crossover UI are not implemented).
4. Ingests minimal metrics (`/v1/metrics`) and produces per-arm summaries. `round` events carry `roundId`, `itemsShown`, `likeCount`, `completed`; `exposure` carries `strategyId`, `strategyVersion`, `manifestRevision`. Event IDs are idempotent.

The server deliberately does **not** receive: Bilibili account/UID, cookies, API keys, watch history/favorites, search terms, video titles/BVIDs, per-item verdicts, recommendation reasons, prompts, memories, comments or danmaku. It stores strategy/experiment metadata and anonymous event counts only.

## Client API

| Method | Path | Auth | Purpose |
|---|---|---|---|
| `GET` | `/health` | — | service status |
| `POST` | `/v1/client/enroll` | — | anonymous `userId` + one-time `clientToken` |
| `POST` | `/v1/client/sync` | Bearer | manifest revision, safety kill switch, assignment/default strategy |
| `POST` | `/v1/client/local-crossover` | Bearer | server issues a local run plan (client-side implementation pending) |
| `POST` | `/v1/metrics` | Bearer | idempotent `exposure` / `round` events |
| `GET` | `/v1/app/update` | — | public app update check (`platform`, `versionCode`, optional `versionName`) |
| `GET` | `/downloads/{filename}.apk` | — | stream an APK from `<data-dir>/apk/` |

Assignments are stable for one anonymous user/experiment. A client only applies a new strategy at a safe boundary (before any round or after a completed round), validates framework/version/capabilities, and records whether it was actually applied.

## Admin API (`X-Admin-Token`)

| Method | Path | Purpose |
|---|---|---|
| `PUT` | `/v1/admin/strategies/{id}` | register immutable strategy version |
| `GET` | `/v1/admin/strategies` | list latest strategies |
| `GET` | `/v1/admin/strategies/{id}` | inspect one strategy |
| `POST` | `/v1/admin/experiments` | create experiment (`between_user` or `local_crossover`) |
| `GET` | `/v1/admin/experiments` / `/{id}` | inspect experiments |
| `POST` | `/v1/admin/experiments/{id}/status` | `running` / `paused` / `stopped` |
| `GET` | `/v1/admin/experiments/{id}/summary` | per-arm counts |
| `GET` | `/v1/admin/experiments/{id}/analysis` | user-level `likesPerCompletedRound` comparison: bootstrap CI, permutation p, SRM |
| `GET` | `/v1/admin/experiments/{id}/metrics` | raw events (optional arm/kind filters) |
| `PUT` | `/v1/admin/default` | set a default strategy (blocked while a between-user experiment is running) |
| `POST` | `/v1/admin/safety` | global `killSwitch` |
| `DELETE` | `/v1/admin/users/{userId}` | delete one anonymous user and scoped data |
| `GET` | `/v1/admin/app-releases` | list releases + latest per platform |
| `PUT` | `/v1/admin/app-releases` | upsert release: `platform`, `versionCode`, `versionName`, `apkUrl`, `releaseNotes` (optional `sha256`) |
| `DELETE` | `/v1/admin/app-releases/{platform}/{versionCode}` | delete one release record |

## App releases / in-app update check

Public check (no auth): `GET /v1/app/update?platform=android&versionCode=57&versionName=1.22.3`.
The response contains `current`, `latest`, `updateAvailable`, `latest.apkUrl`, `latest.releaseNotes`, `latest.sha256`, `checkedAt`.
The highest `versionCode` for the platform is the latest release.

Publish an APK (upload it to `<data-dir>/apk/BiliLoop-<version>.apk` first):

```powershell
python control-server/ab_admin.py publish-app-release `
  --version-code 57 --version-name 1.22.3 `
  --apk-url https://your-host/downloads/BiliLoop-1.22.3.apk `
  --release-notes "启动检查更新；可关闭提醒" --sha256 <hex>
python control-server/ab_admin.py app-update --version-code 56
```

Android client behavior: `UpdateChecker` (Java) is called through local `/api/update/check`; manual/auto check only sends platform + installed version fields.
If the server is unavailable, auto-check fails silently and backs off for 12 hours; the app continues normally and manual check still works.
A/B experiment assignments and default strategies stay local; when the control server is offline they freeze at the last saved state and pending metrics stay queued (with retry backoff), never blocking use.

## Notes on experiments

- Primary metric for a recommendation experiment: **likes per round (`likes@5`)**; do not treat rounds as independent samples across a user.
- `between_user` assigns an arm before generation, based on a stable HMAC bucket. `local_crossover` was designed for author-side blind testing using local snapshots; it is not yet wired into the Android UI.
- The currently deployed experiment in the v1.19.1 notes is a single-arm baseline (`Base v2`, `explorationMode=balanced`) to validate the pipeline, not a completed two-arm efficacy test.
- Security boundary: the token protects against one user reporting as another; enrollment rate limiting / Play Integrity and token-at-rest encryption are not implemented yet. Treat this as a personal research control plane, not a hardened multi-tenant service.
- `analysis` aggregates each evaluable user's completed rounds first, then compares arm means (default control: first arm by order; override with `?control=`). It returns a deterministic user-level cluster-bootstrap 95% CI and two-sided permutation p-value, plus a chi-square sample-ratio-mismatch diagnostic over assigned users (alert at p&lt;0.001). Users without a completed round count in assignedUsers but not in armMean, so report attrition; this is not an ITT analysis and the endpoint does not replace pre-registration, power analysis or a full statistical plan. Use `ab_admin.py analysis <experimentId>`.

## Tests

```powershell
python -m unittest discover -s tests -p "test_server.py"
```

or run `python tests/test_server.py` and `python tests/test_method_analysis.py`. Tests cover enrollment/token auth, stable assignment, payload hash, idempotent metrics, visibility/kill switch, experiment summary, SQLite persistence and user deletion, plus v3-method payload validation and the user-level analysis endpoint.
