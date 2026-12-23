# BiliLoop MethodScript v1（`bililoop.methodscript/v1`）

> v1.23.0 起支持。目标：**不再为每个新方法发新版 APK**。客户端内置 Rhino JS 沙箱，服务端可下发一段方法脚本，在推荐循环中调用 LLM、B 站工具与当前状态，走完“规划 → 检索 → 核验 → 排序 → 提交”。

## 1. 策略长什么样

```json
{
  "id": "paper-xxx",
  "version": "1",
  "framework": "bililoop.methodscript/v1",
  "label": "Paper XXX",
  "minAppVersion": "1.23.0",
  "requiredCapabilities": ["strategy-script.v1"],
  "status": "published",
  "payload": {
    "methodId": "paper-xxx-v1",
    "script": "function run(ctx) { ... }",
    "params": {},
    "timeoutMs": 120000
  }
}
```

`payload` 还可以带 `explorationMode` / `extraPreferenceNote` / `avoidTopics` / `maxDurationMinutes` / `enableWebSearch` / `methodTemperature`。
服务端 `validate_strategy_payload` 会检查：`requiredCapabilities` 必须含 `strategy-script.v1`；`methodId` 单行 1–80 字；`script` 非空且 ≤64000 字符；`params` 为 ≤4096 字符对象；`timeoutMs` 1000–180000。

## 2. 脚本契约

脚本必须是**同步 JS**，定义 `function run(ctx)`，返回与 `submit_batch` 同构的对象：

```js
function run(ctx) {
  ctx.trace("start");
  const plan = ctx.plan;              // { roundNumber, requiredModes, plan, modeSummary }
  const st = ctx.state;               // 当前 state（去掉了 settings/account）
  const settings = ctx.settings;      // maxDurationMinutes, enableWebSearch, methodScriptId...
  const favorites = ctx.favorites;    // 第 1 轮收藏夹种子（无登录则 []）

  // 调模型（可多轮；opts.tools=true 时给 LLM 完整工具定义）
  const reply = ctx.llm([
    { role: "system", content: "你是推荐策略..." },
    { role: "user", content: "..." }
  ], { temperature: 0.4, tools: false });
  // reply: { role, content, tool_calls? }

  // 调 B 站工具；参数和原生 Agent 相同
  const r = ctx.tool("bili_search", { query: "科技 科普", page: 1, latest: true });
  const detail = ctx.tool("bili_video_detail", { bvid: r.items[0].bvid });

  // ...自己规划/过滤/排序/写 critic 循环...
  return {
    goal: "本轮验证什么",
    search_summary: "搜索角度与保留这 5 条的原因",
    items: [/* 恰好5条：bvid, mode, topic, domain, format, why, predicted_like, probe */]
  };
}
```

宿主会把你返回的 `items` 仍送进原来的 `validateSubmit` 硬校验（5 条、BVID 去重、必须 detail 核验、时长、模式配额、新鲜度、热门覆盖、topic 限制等）。**脚本不能绕过硬约束**。

### ctx API

| 字段/方法 | 说明 |
|---|---|
| `ctx.plan` | 本轮计划：`roundNumber/requiredModes/plan/modeSummary` |
| `ctx.state` | 当前状态快照（memory/taste/rounds/...；去 settings/account） |
| `ctx.settings` | 安全设置副本（不含 API key） |
| `ctx.favorites` | 第1轮收藏夹种子（若登录） |
| `ctx.llm(messages, {temperature, tools})` | 宿主执行一次 Chat Completions；返回完整 assistant message |
| `ctx.tool(name, args)` | 执行原生工具（bili_search / bili_related / bili_hot / bili_hot_keywords / bili_video_detail / bili_comments / bili_danmaku / web_search / memory_search / bili_account_context）|
| `ctx.trace(message)` | 写入本轮 trace |

预算：`maxScriptLlmCalls` 默认 24、`maxToolCalls` 默认 70；超预算/超时/语法错/校验失败 → **本轮自动回退普通 base Agent 生成**并把原因写入 trace。

## 3. 沙箱与超时

- Rhino `ContextFactory` + 指令数观察器：到 deadline 强制抛错，死循环可控。
- 脚本作用域 `ClassShutter` 全禁 Java 访问；只暴露 `ctx` 宿主函数，没有 `eval` 以外的宿主扩展。
- 沙箱异常/超时：`MethodScriptRunner.run` 抛 `IOException`；`LoopAgent.generateRound` 捕获后回退 built-in 流程，当前轮不失败。
- v1 是同步调用（LLM/工具是阻塞 host call）；不支持 `async/await` 与 Promise，写普通同步 JS。

## 4. 回滚与备份

- `base` 策略不可变，`defaultStrategy=base` 永为兜底；停实验 / killSwitch 后客户端下次 sync 在安全边界恢复 base。
- 首次进入某实验 arm 前，客户端把 `engine.exportContextBundle()`（memory / taste / 已完成 rounds / 偏好）写入私有文件 `experiment_base_snapshot.json`，同时保存 `baselineSettings`。
- 设置 → Agent 改进计划 → **回滚到 base 方法**：停止参与（optIn=false）、恢复该快照与 baseline settings、清 pending/队列、回 base。B 站登录与 API Key 不动。
- 脚本失败当前只**本轮回退 base**；永久停用由管理员 stop experiment / killSwitch 或上述手动回滚完成。

## 5. 重要限制

- 只支持现有 `ctx` 宿主能力能表达的方法：Agent 规划、记忆读、工具编排、LLM 重排/critic、反馈权重等。
- **外部模型/语义ID检索/视觉输入**等仍需要新 host capability；它们需要客户端升级一次，之后才能由脚本调用。
- 旧 v2-settings / v3-method 继续可用；实验 eligibility 会按 framework/capability 筛选客户端，不支持的用户留在 base。
- 当前 `local_crossover` 仍只存在服务端设计，Android 端使用 `between_user`。

## 6. 最小发布步骤

1. 服务端登记策略（PUT `/v1/admin/strategies/{id}`，`framework=bililoop.methodscript/v1`，`requiredCapabilities` 包含 `strategy-script.v1`）。
2. 建 `between_user` 实验：A 臂 `base`，B 臂新脚本策略；eligibility 的 `requiredCapabilities` 加 `strategy-script.v1`；`minAppVersion` ≥1.23.0。
3. 先 test `allowUsers` 小范围；客户端 sync 后在安全边界应用，`exposure` 上报。
4. 出问题：admin stop experiment / killSwitch，或客户端“回滚到 base 方法”。
