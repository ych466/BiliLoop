# 从论文到 A/B：BiliLoop 方法实验手册

适用：**App v1.19.7+（code49）**、控制面 **v0.3.0+**。

目标流程：

```
读论文 → 写出可证伪假设与首要指标
      → 把方法落成 v3-method payload / 如需新机制先改客户端 adapter
      → protocol JSON（strategies + experiment）
      → ab_admin.py protocol 发布 & 创建（默认 paused）
      → 确认 eligibility / 当前 running Base 处理
      → resume → 用户 sync（启动/回到前台/重试）
      → 安全边界应用 → exposure → 完成轮次 → round
      → summary 观察依从性 → analysis（用户级）
```

## 1. 客户端当前能承载的“论文方法”

`bililoop.v3-method` payload 在旧 5 个 settings 之外新增 4 个**受约束**字段。旧 v2 客户端不会 eligible（新 framework 不在其 capabilities），所以不会把不支持的 arm 误计 exposure。

| 字段 | 类型/范围 | 实际作用 |
|---|---|---|
| `explorationMode` | `balanced` / `conservative` / `curious` | 原有探索配额和 prompt 措辞 |
| `extraPreferenceNote`, `avoidTopics`, `maxDurationMinutes`, `enableWebSearch` | 旧 settings 类型 | 原有设置，会进入硬约束/prompt |
| `methodId` | 1–80 字单行，**v3 必填** | 标签；仅进入本地 trace / plan，不进入统计出口 |
| `methodInstructions` | ≤2000 字 | 追加在 `agentUser` prompt 尾部的《本轮实验方法》块；只补充选片/搜索策略，明确不得覆盖硬约束、安全、名额、schema |
| `methodModeSlots` | 恰好 5 个值，取自 `exploit`/`adjacent`/`explore`/`probe` | 覆盖本轮 5 条的模式配额；第 1 轮仍强制 5×probe；若没有 trusted 信念，`exploit` 会安全降级为 `adjacent` |
| `methodTemperature` | 0–1.5，默认 0.6 | 只替换主推荐生成调用的温度；critic/reflection 不变 |

注意：

- 方法层是“在现有质量/安全硬约束内的偏向”，不是能任意重写推荐器。比如它不能改变候选来源上限、输出 5 条、时效/安全校验。
- 如果论文要求**客户端没有的机制**（例如新的排序聚合、新的 memory 更新、新的反馈界面），必须：改 Android 代码 → 增加新的 framework/capability → bump `minAppVersion` → 更新同意文案（如有新数据）→ 新版本分发后才能做该 arm。不要在 `methodInstructions` 里假装实现了机制。
- `methodInstructions` 由控制面 admin 下发，受 TLS 保护；客户端不自行重算 payloadHash（当前信任边界）。

## 2. 写 protocol JSON

模板：`control-server/protocols/example-v3-method.json`（默认 paused）。格式：

```json
{
  "strategies": [{"id": "strategy-id", "...": "PUT /v1/admin/strategies/{id} body"}],
  "experiment": {"..." : "POST /v1/admin/experiments body"}
}
```

要点：

- `strategy.id` + `version` 一经发布不可改；新方法必须发新 version。
- `framework` 用 `bililoop.v3-method`；`requiredCapabilities` 必含 `strategy-method.v1`，`minAppVersion` 至少 `1.19.7`。
- `experiment.mode` 当前用 `between_user`（A/B 用户不同组，用户内多轮同策略）。
- `arms[].weightBps` 为非负整数、总和 10000；支持最多 8 arms，其中至少一个可作 control。
- `allocationBps` 控制 eligible 用户的抽取比例（0..10000）。
- `eligibility` 可用 `platforms`、`minAppVersion`、`requiredCapabilities`、`modelFamilies`、`allowUsers`（小范围试点/验证）。
- `status` 建议先 `paused`，检查后 resume。**同一 mode 只能有一个 running**；要开新实验先停止/暂停 Base。`protocol` 命令不会自动停任何东西。

## 3. 常用命令

```powershell
$env:BILILOOP_ADMIN_TOKEN = '<admin token>'   # 不入库、不打印
python control-server/ab_admin.py health
python control-server/ab_admin.py list-experiments

# 发布 strategy + 创建 experiment（建议 protocol 里先 paused）
python control-server/ab_admin.py protocol control-server/protocols/my-paper.json

python control-server/ab_admin.py resume exp_...
python control-server/ab_admin.py summary exp_...
python control-server/ab_admin.py analysis exp_... --control arm_xxx --bootstrap 2000 --permutations 5000
python control-server/ab_admin.py pause exp_...
python control-server/ab_admin.py stop exp_...
python control-server/ab_admin.py kill on   # 全局 killSwitch：客户端下一安全边界回 baseline
```

Token 从 `BILILOOP_ADMIN_TOKEN` 或 `--token` 读；脚本不打印它。`BILILOOP_CONTROL_URL` 可覆盖默认控制面 URL。

## 4. 实验生效与控制

- 用户在设置里主动勾选“加入 Agent 改进计划”才 enroll/sync；不加入不会收到策略。
- 新 arm 只在**安全边界**应用（无当前轮或当前轮 complete），不会打断半轮。
- 客户端在启动、回到前台且距上次成功 sync ≥15 分钟、或点“重试连接”时 sync；1.19.7 起后台 ticker 每 60s 检查一次，所以即使一直在前台，满15分钟也会 sync。
- 只有成功 apply 后才发 `exposure`；完成一整轮（5条全评）才发 `round`，内容只有 `roundId/itemsShown/likeCount/completed`，不含视频/逐条 verdict。
- 断网不阻塞推荐；metrics 持久队列（上限500）按 1m→5m→30m→2h 退避重试，成功清零。溢出会累加 `droppedMetrics`（`/api/experiment/status` 可看），分析时报告此缺失风险。
- 退出改进计划/停实验：下个安全边界恢复**进入实验前 baseline**；`analysis` 里 assigned 数仍包含已退出用户（他们不再有 round）。

## 5. 如何定义“验证方法”（分析口径）

`GET /v1/admin/experiments/{id}/analysis`（v0.3.0 新增）目前实现：

- **首要指标**：`likesPerCompletedRound`（每完成一轮的喜欢数，0–5）。
- **分析单位**：用户。对每个有 ≥1 completed round 的用户，先算其多轮 likeCount 的均值；再在 arm 间比较用户均值。
- **comparison**：`armMean - controlMean`。默认 control 是 `order` 最小的 arm；可用 `?control=arm_...` 覆盖。
- **95% CI**：在每个 arm 内对**用户**重采样（cluster bootstrap，默认2000次；确定 seed 可复现）。
- **p 值**：双侧 randomization/permutation test，在 arm 标签间置换用户结果（默认5000次；Monte Carlo `(extreme+1)/(B+1)`）。
- **SRM**：对 `assignments` 的各 arm 用户数按 `weightBps` 期望做 χ² goodness-of-fit，`alert = p < 0.001`（仅诊断，不能替代设计）。
- 同时返回：assignedUsers、exposedUsers、completedRounds、evaluableUsers（有 completed round 的用户数）、pooledLikeRate 等；`evaluableUsers <2` 会 warnings，不做虚假 CI。
- `definitions.notITT` 明确：assignedUsers 包含无 round 的用户，`armMean` 只覆盖有 completed round 的 available-case 用户；要报告 attrition（assigned→exposed→evaluable）。

**这不是自动化的完整统计方案**：正式实验前仍须人工（或之后按论文要求）写好预注册：假设、主要/次要指标、MDE/功效/样本量、是否允许多次看数据/序贯边界、缺失与退出处理、分层/协变量与多重比较。分析端点只是把确定的用户级比较方法固定下来，不能代替这些设计。

## 6. 一次正式实验前的最低检查单

1. 用户量够不够？用 per-user 的 outcome 做 power/MDE（不是按轮数当独立样本）。
2. 论文方法是否能准确落到上面的字段；若不能先改客户端并发布新 capability。
3. 控制臂与处理臂只有**一个**有意改变（或明确说明组套干预）。
4. 先小范围 `allowUsers` 验证：收到正确 strategy、settings、exposure、round。
5. 预注册指标/样本量/停止规则，再 resume 全量。
6. 定期看 SRM/依从性，不看一次 p 就提前停。
7. 实验结束：stop/resume 原本运行的模式，保留 summary/analysis/audit 记录。

## 7. 参考

- 审计与修复记录：`docs/AB-READINESS-REVIEW-2026-12-22.md`
- 控制面源码：`control-server/server.py`
- CLI：`control-server/ab_admin.py`
- v3模板：`control-server/protocols/example-v3-method.json`
- 客户端策略应用：`android/.../ExperimentManager.java`；prompt/plan：`Prompts.java`、`TasteLedger.java`、`LoopAgent.java`
