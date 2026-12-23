# BiliLoop v1.23.1 安全加固测试报告

日期：2026-12-23（Asia/Shanghai）
版本：客户端 **1.23.1 (versionCode 60)** · 服务端 **0.5.1**
APK：`BiliLoop-1.23.1.apk`，7,817,942 B，SHA256 `d55ed2a0f1f553ae6bdc4a8cb9faed986d8553858db3a8f596bf3e96a7095925`
结论：**发布前安全测试全部通过，可以作为最终安全版发布。**

## 1. 本次加固内容

- **离线 RSA-3072 签名（SHA-256, PKCS#1 v1.5）**：签名覆盖 `strategy id / version / methodId / sorted permissions / timeoutMs / script SHA-256`。
  - 服务端 `0.5.1` 用纯 stdlib 验签（不引入第三方依赖），仅公钥。
  - 客户端 `MethodScriptSecurity` 内置 X.509 公钥，在 `ExperimentManager.applyStrategy` 与 `LoopAgent` 执行前各验一次。
  - 未签名、篡改任意被签字段、替换成其它 id/version、缺 `methodscript.signed.v1` 能力 → 不应用/回退 base。
- **最小权限**：`plan.read / state.read / settings.read / favorites.read / llm.chat / tools.bili / tools.web / tools.memory / tools.account`；未声明权限的 ctx getter/宿主调用直接报错。
- 新增能力 `methodscript.signed.v1`；旧 1.23.0 客户端不会拿到签名实验。
- 私钥只在 `D:\bililoop\07_BiliLoop应用源码\methodscript_signing\production_private_key.pem`（离线，**不在 public repo、不在服务器**）；签名工具 `control-server/tools/sign_methodscript.py`。

## 2. 服务端测试 — 全过

- `test_server.py`：**14 组 PASS**，覆盖：
  - 签名信封正反例：未签名、改 script、改 permissions、错 strategy id、错 version、未知 permission、缺 `methodscript.signed.v1`、超长 script、旧 params 字段 → 全部 400；
  - 合法签名 → 200；
  - methodscript eligibility：1.22.4 无能力 → 不分配；**1.23.0 缺 signed 能力 → 不分配**；1.23.1 → assignment + exposure；
  - 其余 13 组（注册、策略冻结、killSwitch、指标、持久化等）不变且 PASS。
- `test_method_analysis.py`：**全 PASS**；`py_compile` 通过。
- **线上 0.5.1 实测**：
  - `/health` = 0.5.1；线上 `server.py` SHA = 本地 `aba8d77a…`
  - 用 admin token 推送未签名策略 → **400**；推送篡改 script 的签名策略 → **400**；两者均未入库
  - `ms-smoke-v2@1` 合法签名策略 PUT 200（512 B 签名）
  - 签名 smoke 实验 `exp_20261223-213304_5d154a`：assignedUsers=1 / exposedUsers=1 / exposure=1
  - running 实验 0；default `base` v1；killSwitch=0；manifest revision 44；release60 已登记，APK sha 匹配
  - 说明：管理员 token 被劫只拿到 HTTP 管理面；**没有私钥就发不出可执行的新脚本**（服务端+客户端双验签）

## 3. 客户端测试 — 全过

- **构建**：`gradle clean assembleRelease` **BUILD SUCCESSFUL**（43 tasks, lintVital 通过）；v2 签名 Verifies。
- **版本/产物**：1.23.1 / 60；7,817,942 B（1.23.0 → +3,700 B）；手机实际安装 APK 拉取哈希 = 发布包 `d55ed2a0…`。
- Clean 重建 APK 与已发布 APK：**所有 zip 条目内容一致**；仅 zip 外 v2 签名块不同。
- JS `node --check` PASS；WebView 无 FATAL/Uncaught/TypeError/ReferenceError。
- **JVM 验签测试 6/6**：Python 生产私钥签 → Java `MethodScriptSecurity.verifyStrategy` 通过；篡改 script/permissions/id/version/timeout 全部拒绝。
- **Rhino 运行时契约 13/13**：ctx 调用、ES6、超时、Java 隔离、语法错、缺 run、非法返回、宿主异常、**缺 `state.read` 时 getter 抛错**。

## 4. 真机端到端（1.23.1 / 60）

1. **签名脚本成功**：发布 `ms-smoke-v2@1`，仅测试机实验；sync pending `ag_07b9abe0` → round10 评完安全边界 → round11 的 goal / 5 条 topic（`签名验证1..5`）全来自签名脚本。
2. **回滚**：`/api/experiment/rollback` → `contextRestored=true`、optIn=false、anon/assignment 清空；停实验、re-opt-in 后回 base `ag_6c7db259`。
3. **篡改拦截**：给 settings 注入“改过 script 但保留旧签名”的配置 → `/api/generate` **没有运行被改脚本**（`TAMPERED` 未出现），而是当轮回退 base round10（旧物修复/美食电影…），error=None。
4. 还原 settings：script/signature 均为空、permissions=[]；round10 + prefetch ready；optIn=true、base default；updateAvailable=false；FATAL 0。
5. 测试实验已 stopped；无 running。

## 5. 残余风险（明确记录）

- 签名私钥是最终信任根：私钥泄露 = 可下发任意签名脚本。必须离线保管、限权、按需签名、考虑后续轮换密钥（需发版）。
- 合法签名的恶意脚本仍可读 `ctx.state`/`favorites` 并把内容放入声明的 LLM/search 通道（数据外泄到第三方）；敏感度高的 capability（如 `tools.account`）必须审慎授权。
- 单条 LLM prompt/返回值/JS 堆内存尚无字节级硬上限（当前只有调用次数 24/70、超时、64KB 脚本上限）；仍可能被有偿/内存型脚本消耗资源。
- Rhino 为同进程 JS 沙箱；已测常见逃逸路径，但无法证明免疫 0-day。
- TLS 未做证书 pinning；控制面仍是信任根之一（但无签名无法下发新脚本）。
- 未做 Android instrumentation 自动化与多设备并发/长期稳定性测试。
