# BiliLoop MethodScript（`bililoop.methodscript/v1`）

> **v1.23.1 起要求离线签名 + 最小权限清单**。目标：不为一篇新论文发新版 APK，只推一个经离线私钥签名的策略脚本。
> 客户端内置 Rhino 沙箱，只允许脚本通过宿主暴露的 `ctx` 读写推荐流程数据。

## 1. 安全模型（先读）

- **签名**：客户端内置 RSA-3072 公钥，只执行签名验证通过的脚本。策略发布者/控制服务器只有公钥；私钥离线保存，**永远不要上传服务器或提交到仓库**。
- 签名覆盖：`strategy id`、`version`、`methodId`、排序后的 `permissions`、`timeoutMs`、`script` 的 SHA-256。任何字段被改（包括 admin token 被劫持、数据库行被改）都会验签失败。
- **双层验签**：服务端 `PUT /v1/admin/strategies` 发布时验签；客户端在 `ExperimentManager.applyStrategy` 应用时、`LoopAgent` 真正执行前再验两次。
- **最小权限**：脚本必须在 `payload.permissions` 声明它需要的宿主能力；宿主对每一次 `plan/state/settings/favorites/llm/tool` 调用都校验权限。未声明的接口（例如 `tools.account` 观看历史/收藏夹、`tools.web` 联网搜索）默认拿不到。
- 未签名、被篡改、权限不足、校验失败 → **不应用 / 当轮回退 base**，不会执行。
- **不暴露的秘密**：`ctx.settings` 是白名单副本（不含 `apiKey`）；`ctx.state` 已去掉 `settings`/`account`；脚本拿不到 B 站 Cookie、clientToken、本机文件，也没有 Java/Android/任意 HTTP API。
- 已知限制：恶意但**合法签名**的脚本仍可读 `ctx.state`（长期记忆/历史/偏好）、`ctx.favorites`，并向脚本声明的 LLM/search 通道发送内容；所以签名私钥是所有客户端代码执行权限的根，必须严格保管、按需签名。资源上限（LLM 24 次 / 工具 70 次 / 超时）仍在，单条 prompt 字节上限尚未加。

## 2. 策略长什么样

请使用签名工具生成，不要手写 `signature`：

```bash
python -X utf8 control-server/tools/sign_methodscript.py   --key methodscript_signing/production_private_key.pem   --strategy-id ms-smoke-v2 --version 1 --method-id ms-smoke-v2   --permissions plan.read,state.read,settings.read,tools.bili   --script-file methodscript_signing/scripts/smoke_signed_v1.js   --min-app-version 1.23.1   --label "MethodScript signed smoke" --out methodscript_signing/ms-smoke-v2-v1.json
```

输出（PUT `/v1/admin/strategies/{id}` 的 body）：

```json
{
  "version": "1",
  "framework": "bililoop.methodscript/v1",
  "label": "Paper XXX",
  "description": "...",
  "minAppVersion": "1.23.1",
  "requiredCapabilities": ["strategy-script.v1", "methodscript.signed.v1"],
  "status": "published",
  "payload": {
    "methodId": "paper-xxx-v1",
    "script": "function run(ctx) { ... }",
    "timeoutMs": 120000,
    "permissions": ["plan.read", "state.read", "settings.read", "tools.bili"],
    "signature": "<base64 RSA PKCS#1 v1.5 SHA-256>"
  }
}
```

服务端校验（`0.5.1+`）：`requiredCapabilities` 必须同时含 `strategy-script.v1` 与 `methodscript.signed.v1`；`methodId` 单行 1–80 字；`script` 非空 ≤64000 字符；`timeoutMs` 1000–180000；`permissions` 只能来自白名单且 ≤24 个；`signature` 必须通过 RSA 验签。`payload` 不再接受 `params` / v2 settings 字段。

## 3. 脚本契约

同步 JS，定义 `function run(ctx)`，返回 `submit_batch` 同构对象：

```js
function run(ctx) {
  ctx.trace("start");
  const plan = ctx.plan;         // 需 plan.read
  const st = ctx.state;          // 需 state.read（memory/taste/rounds，无 settings/account）
  const settings = ctx.settings; // 需 settings.read（安全副本，无 apiKey）
  // ctx.favorites               // 需 favorites.read

  // 需 llm.chat（可多轮；tools:true 时给 LLM 完整工具定义）
  const reply = ctx.llm([{ role: "user", content: "..." }], { temperature: 0.4, tools: false });

  // 需 tools.bili（bili_search/related/hot/hot_keywords/video_detail/comments/danmaku）
  const r = ctx.tool("bili_search", { query: "科技 科普", page: 1, latest: true });
  const detail = ctx.tool("bili_video_detail", { bvid: r.items[0].bvid });

  return { goal: "本轮验证什么", search_summary: "搜索角度与保留原因", items: [/* 恰好5条 */] };
}
```

返回后仍走原有 `validateSubmit` 硬校验（5 条、去重、detail 核验、时长、模式配额、新鲜度、热门覆盖、topic 限制等），脚本不能绕过硬约束。

### ctx API 与权限

| 权限 | 暴露的 ctx |
|---|---|
| `plan.read` | `ctx.plan`：`roundNumber/requiredModes/plan/modeSummary` |
| `state.read` | `ctx.state`：memory/taste/rounds/...（已去 settings/account） |
| `settings.read` | `ctx.settings`：maxDurationMinutes/enableWebSearch/methodScriptId/methodScriptHash（无 apiKey） |
| `favorites.read` | `ctx.favorites`：第 1 轮收藏夹种子 |
| `llm.chat` | `ctx.llm(messages, {temperature, tools})` |
| `tools.bili` | `ctx.tool`: bili_search / bili_related / bili_hot / bili_hot_keywords / bili_video_detail / bili_comments / bili_danmaku |
| `tools.web` | `ctx.tool("web_search", ...)` |
| `tools.memory` | `ctx.tool("memory_search", ...)` |
| `tools.account` | `ctx.tool("bili_account_context", ...)`（观看历史/收藏夹） |

`ctx.trace(message)` 无需声明权限。权限缺失时 getter/宿主调用会抛错，当轮回退 base，并在 trace 留原因。

预算 `maxScriptLlmCalls` 24、`maxToolCalls` 70；超预算/超时/语法错/校验失败 → **本轮自动回退 base**。

## 4. 沙箱与超时

- Rhino `ContextFactory` + 指令数观察器：到 deadline 强制抛错，死循环可控。
- 脚本作用域 `ClassShutter` 全禁 Java 访问；没有 `fetch`/XHR/文件/`load`/`readFile`；宿主对象为 Rhino 原生函数。
- 测试过的逃逸向量（java/Packages/Runtime.exec/File/getClass/constructor/eval/load/fetch/XHR/importClass）均被拦；不能证明对 0-day 免逸。
- 脚本是同步调用，不支持 `async/await`/Promise。
- 脚本返回值只作为文本/数字进入 UI（`textContent`），目前没有 HTML/XSS 注入面；以后新增渲染入口必须保持 textContent/转义。

## 5. 回滚与备份

- `base` 策略不可变，`defaultStrategy=base` 兜底；停实验 / killSwitch 后客户端下次 sync 在安全边界恢复 base。
- 进入实验 arm 前保存 `experiment_base_snapshot.json`（memory/taste/已完成 rounds/偏好）与 baseline settings。
- 设置 → Agent 改进计划 → **回滚到 base 方法**（`/api/experiment/rollback`）：停参与、恢复快照与 baseline、清 pending/队列。
- 脚本执行失败只回退当轮；永久停用用 admin stop / killSwitch 或手动回滚。

## 6. 发布/升级步骤

1. 保管 `methodscript_signing/production_private_key.pem`（**不入仓库、不上服务器**）。公钥已内置客户端与 server。
2. `control-server/tools/sign_methodscript.py` 生成签名 body。
3. `PUT /v1/admin/strategies/{id}` 发布；server `0.5.1` 验签通过。
4. 建 `between_user` 实验；eligibility 的 `requiredCapabilities` 含 `["strategy-script.v1","methodscript.signed.v1"]`，`minAppVersion` ≥ `1.23.1`。
5. 先 `allowUsers` 小范围 test；sync→安全边界应用；出问题 stop/killSwitch 或客户端回滚。

旧 v2-settings / v3-method 不变；1.23.0 及更早客户端不满足 `methodscript.signed.v1`，不会拿到签名脚本实验（留在 base）。
