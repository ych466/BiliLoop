# BiliLoop A/B 实验管线审计（2026-12-22，v1.19.6）

结论：**between-user、settings 级别的策略分发与指标管线已端到端跑通**；但当前仍是 1 个真实用户的单臂 Base，不能做任何胜负/显著性结论。正式文献式 A/B 前，统计设计与功效分析仍需按之后的要求另行完成。

## 1. 审计时的现网（只读）

- 控制面 health: `bililoop-control-server` v0.2.0，healthy。
- running：`exp_20261222-115143_ecf99d` — Base v2，单 arm `base-v2@1`，payload `{"explorationMode":"balanced"}`，100%。
- 真实 Base summary：assignedUsers=1，exposedUsers=1，eventCount=2，byKind={exposure:1, round:1}，completedRounds=1，itemsShown=5，likes=2，likesPerCompletedRound=2.0。
  - 这证明真实用户已经走过：enroll → sync/assignment → apply/exposure → 完成 5 条并上报 round。
- 其余实验均 stopped（上一个 push-selftest 与本次审计创建的 allowlist 实验）；Base 审计后已恢复 running，真实用户计数仍为 1。
- 客户端审计前：真机 v1.19.5/code47；模拟器新装审计版 v1.19.6/code48。
- 服务端原 11 项测试全部通过。本次未发现服务端分配算法/鉴权的实现错误。

## 2. 服务端多臂流量仿真（隔离临时库，不碰现网）

脚本：`bili-rec/.tools/audit_ab_pipeline.py`；使用真实 `Store`/HTTP 服务。

- 新建两 arm：control payload `explorationMode=balanced`（weight 6000），treatment payload `explorationMode=curious`（weight 4000），600 个新匿名用户依次 enroll + sync。
- 实际分配：**control 355 / treatment 245**（期望 360/240；在 3.2σ sanity band 内）。
- 每人拿到的 `assignment.strategy.payload` 与自己的 arm 完全一致；同一用户重复 sync 30 次均保持原 arm。
- 600 个 exposure + 600 个 round（control likeCount=2、treatment likeCount=3）全部 accepted；精确重复提交返回 duplicates=1、accepted=0。
- 某用户拿自己的 token 向另一 arm 报 round：HTTP 400；批次无插入。
- summary 按 arm 精确：
  - control：assigned=exposed=completedRounds=355，likes=710，likesPerCompletedRound=2.0
  - treatment：assigned=exposed=completedRounds=245，likes=735，likesPerCompletedRound=3.0
- 停止该实验后 sync 返回 assignment=null；assignment 历史仍在。
- 新开 allocationBps=6000 实验：300 个新用户中 190 个入选（arm 99/91），110 个未分配 → 配额门控正确。
- 端到端测试限制：这是固定 salt 的一次仿真，证明语义与代表性，不构成随机性/均匀性的数学证明；正式实验仍应做 SRM 检查。

## 3. 真实 Android 客户端多臂与恢复（模拟器，v1.19.6）

使用临时 `allowUsers` 实验（绝不包含真实用户），每轮试后 finally 清理：

1. 模拟器设置进入实验前 baseline：`explorationMode=conservative`，`extraPreferenceNote=BASE-NOTE`，`avoidTopics=BASE-AVOID`。
2. 同意 opt-in，此时 Base v2 running → 分配到 Base，settings 变为 `balanced`，但 extraPreferenceNote/avoidTopics 仍是基线值。
3. 暂停 Base，创建 50/50 两臂（control=`base-v2@1`，treatment=`audit-note-only@1` 只含 `extraPreferenceNote=TREATMENT-NOTE`），只允许该测试用户。
   - 分到 treatment（连续 3 次新实验）时：`explorationMode` 为 **conservative（回到 baseline，而非上一个 arm 的 balanced）**，extraPreferenceNote=TREATMENT-NOTE，avoidTopics=BASE-AVOID。
   - 分到 control 时：`explorationMode=balanced`，extraPreferenceNote 回 **BASE-NOTE**（不保留 TREATMENT-NOTE）。
   - 每个实验的 summary：assignedUsers=1，exposedUsers=1。
4. opt-out：立刻（当前无未完成轮）恢复到 baseline `conservative / BASE-NOTE / BASE-AVOID`，status 变为 optIn=false、assignment=null、pending=false。
5. 全部审计实验已 stopped，匿名审计用户已 DELETE，Base 恢复 running；真实 Base summary 未变化。

注意：treatment 连抽 3 次、control 第 4 次是新开 salt 的随机结果，**不能当作臂比例证据**（比例证据见上面的 600 人仿真）。同实验内 assignment 是永久 sticky 的，所以同一用户无法在同一实验里自己“换到另一臂”。

## 4. 本次发现并修复的客户端 bug

### P0 — baseline 在 apply 之后才保存
`ExperimentManager.applyPendingIfSafe()` 原先在 `applyStrategy(...)` 成功后才把 `engine.getSettings()` 存为 `baselineSettings`。这保存的是已应用实验策略的设置，退出改进计划/停实验时会恢复到实验值，而不是进入实验前的值。v1.19.5 及以前存在。
**修复**：首次应用前就取 settings 作为 baseline；只在成功后持久化；退出/恢复完成后删除 baseline。

### P0 — 换臂/顺序实验会继承上一臂字段
原先 `applyStrategy` 从当前 settings 拷贝再叠加 payload。若 arm A 设置了字段 F，下个只覆盖字段 G 的 arm/实验会保留 arm A 的 F，导致实际生效的组合不等于该臂定义的策略，污染对照。
**修复**：arm payload 始终叠加到**进入实验前 baseline 的副本**上，不叠加到当前 settings/上一臂。退出恢复后清 baseline，下一实验重新从当前设置采集。

### P1 — 不认识的 payload 字段会静默被当作已应用
v1.19.5 的 payload 合并只遍历白名单 `APPLY_KEYS`，多余字段被忽略、但仍会发 exposure。若管理员写错字段，实验会被计为已暴露但实际无差异。
**修复**：`bililoop.v2-settings` payload 出现非白名单字段时拒绝应用，不覆盖 baseline、不发 exposure；错误写 lastError。
允许的 keys 固定为：`explorationMode`, `extraPreferenceNote`, `avoidTopics`, `maxDurationMinutes`, `enableWebSearch`。

### P1 — 新策略只能在下一次进程启动被拉到
原先 `onAppStart` 只在进程创建（或手动重试）时 sync；服务端 `ttlSec=900` 未被利用，长期不重启的客户端收不到新臂/停实验。
**缓解**：新增 `onAppForeground()`；MainActivity.onResume 且距上次请求≥60s/距上次成功 sync≥15min 时重新 sync。仍保持安全边界应用，不会打断半轮。
**仍有限制**：如果 App 一直停在前台且进程不重建，没有定时器；要等下一次 onResume/重启或手动重试。正式长实验若要精确停止，需要后续加定时同步或 WorkManager。

### P1 — 启动时不会重发已入队的失败指标
原先指标只有在产生新事件时才会 flush；上次离线留下的队列在启动后如果没有新事件会一直躺着。
**修复**：onAppStart 的 sync 任务 finally 调用 `flushAsync()`；仍为单线程队列、幂等 eventId、重复重试安全。

## 5. 尚未满足“正式文献级 A/B”的缺口（不阻塞现在继续 Base 积累，但不可直接开始结论）

1. **统计推断没有内建**：summary 只有 pooled counts、每 round 均值，没有 per-user 聚合、cluster bootstrap/置信区间、p 值、power/MDE、序贯监测边界、SRM 告警、预注册。后续须先读文献、写预注册方案，再做基于 userId 的分析（同一用户多轮相关）。
2. **只能推 settings 级策略**：客户端支持 `bililoop.v2-settings` 的 5 个 key；若要试 prompt/agent 框架等其他方法，必须新增 framework/capability 与客户端 adapter，且更新同意文案。不能靠塞未知 key。
3. **只有 between_user 在线路径**：服务端有 local_crossover plan 对象，但 Android 客户端尚未实现 snapshot/restore 和 crossover UI（README 已注明）。若文献设计需要 within-subject/crossover，得先开发客户端，不是今日可用路径。
4. **exposure 语义**：客户端是策略成功 apply 时发 exposure，不是“第一次用该策略开始生成”的瞬间；当前没有配置模型或生成失败也可能曾有 exposure。分析时应明确是 ITT/apply 口径；若要用 per-protocol，需要后续调整。
5. **队列运维**：队列最多 500，溢出会丢最旧（没有 drop counter）；只有事件驱动+启动/重试 flush，没有指数退避；请求幂等在服务端按 eventId。
6. **完整性与清洁度**：客户端没有自行重算 `payloadHash`（依赖 HTTPS/TLS）；admin 没有删除 stopped experiment 的接口（本次审计实验会留在已停止列表里）；本轮没有验证主机备份/证书轮换等运维项。
7. **当前样本量极小**：真实只有 1 个 Base 用户、1 轮/5 条/2 赞。现在绝不能解读 likesPerCompletedRound=2.0 为“平衡策略有效”。在用户量足够前保持 Base 单臂，不要提前上多臂结论。

## 6. 上线前检查单

- [x] 未知/不支持 framework、appVersion、capabilities 不被错误计入 exposure
- [x] 旧版/离线客户端保留 last-good assignment，不阻塞本地推荐
- [x] 半轮不切换策略；只在 round complete 或 round=null 的边界 apply
- [x] 切臂/恢复使用 pre-experiment baseline，退出/停实验恢复真实原值
- [x] assignment sticky；不同 arm 得到不同 payload；exposure/round 归属右臂
- [x] metric eventId 幂等；重复提交 summary 不重计
- [x] allocation/weights 门控；错臂/错误 token 被拒
- [x] 应用层修复已编译（1.19.6/code48）并在测试模拟器实测
- [ ] 预注册 + 功效/MDE + 用户级聚类分析脚本（等进入正式实验前，按文献步骤再做）
- [ ] 如需 prompt/framework 级策略或 crossover：先补对应客户端能力与隐私同意版本
- [ ] 如需严格 TTL 停止：补前台定时同步（当前仅 onResume 15min/重启/手动）

---

## 7. 后续补齐（v1.19.7 / control-server 0.3.0）

上文保留审计当时的状态。随后已补齐：

- **`bililoop.v3-method` 方法层**（客户端 v1.19.7/code49）：新增受约束的 methodId、methodInstructions、methodModeSlots、methodTemperature；旧 v2 framework 行为不变；旧客户端不 eligible。已用 JVM 测试验证 plan slots/prompt 注入，并在真实模拟器上验证策略成功应用及 opt-out 清空方法字段。
- **服务端 v0.3.0**：发布 v3/v2 payload schema 校验；新增 `GET /v1/admin/experiments/{id}/analysis`，提供用户级 `likesPerCompletedRound` 均值、arm−control 差、cluster bootstrap 95%CI、双侧 permutation p、SRM χ² 诊断。测试见 `control-server/tests/test_method_analysis.py`。
- **可靠性**：Android 端常驻 ticker 每60s触发到期 sync/flush（不再依赖 onResume）；队列失败 1m→5m→30m→2h 退避，成功清零；>500 条溢出计入 `droppedMetrics`。
- **论文→实验工作流**：`control-server/ab_admin.py protocol FILE` 可一次发布 strategies + 创建 experiment；`protocols/example-v3-method.json` 与 `protocols/README.md` 给出方法与命令。

仍未完成/明确不在当前范围：

- `local_crossover` 客户端 snapshot/restore 与 crossover UI 仍未实现；当前论文式 A/B 是 `between_user`。
- 任意 prompt/agent 框架需要新客户端 adapter 与新 capability，不能用未知字段硬塞。
- 分析接口不是完整统计方案：预注册、MDE/power、序贯边界、缺失处理、多重比较仍需在正式实验前按文献方法制定。
- 客户端未自行校验 payloadHash（依赖 HTTPS/TLS）；主机级备份/证书轮换等运维项未在本审计验证。
- 已于 2026-12-22 21:08（UTC+8）将控制面升级到 **0.3.0**：线上 `/health` 与本机回环均返回 0.3.0，新 PID 生效；Base summary 部署前后不变（assigned1/exposed1/round1/likes2）。线上 `/analysis` 对单臂 Base 返回 200（正常 warning），非法 v3 payload 被 400 拒绝。部署前已将旧 server.py 与 SQLite 在线备份到 `/opt/bililoop-control`（prod 备份文件，不随仓库分发）；服务 `bililoop-control.service` active。
