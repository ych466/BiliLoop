# BiliLoop 算法设计 v2：证据 → 假设 → 搜索 → 记忆（v1.13.0 已实施核心）

> 2026-12-21。**实施状态（v1.13.0，2026-12-21）**：核心已落地——`TasteLedger.java`（evidenceGrade、facets、belief 计数/状态/衰减边界/迁移）、`LoopAgent` 新 prompt + domain/format 校验 + 动态预算、`LoopEngine` 的加载迁移/反馈 grade/提交后幂等更新，以及 memory 视图。真机已验证迁移与 prefetch 新链路（见文末“实施记录”）。**尚未做**：critic rubric 重做/校准仪表盘（第4步后续）；先保留 shadow。
> 2026-12-21。设计基线来自 v1.12 实现与真机 history（截至第 22 轮 110 条已评、第 23 轮进行中）。
> 旧版 v1.6 策略见 [AGENT-RECOMMENDATION-STRATEGY.md](AGENT-RECOMMENDATION-STRATEGY.md)；本文修正其落地后暴露的结构问题。

## 0. 一句话

现在的闭环是「5 条 → 一次 LLM 反思 → LLM 重写整份 memory JSON → 下轮 prompt 自由发挥」。
v2 拆成三个职责：

- **事实账本（代码）**：每条推荐的结果，用户 verdict 为主、watch 副信号为辅，只追加、不可被 LLM 改写。
- **信念账本（代码算）**：哪些题材/形式有证据、处于什么状态、下一步怎么验证。计数与强度不由 LLM 随手写。
- **研究与叙事（LLM）**：提假设、写搜索词、做内容评审、写 1–2 句用户摘要。**能提议，不能改事实，不能自己定强弱。**

> 核心：LLM 不是 ground truth。用户的行为才是；LLM 是出题人、搜素规划者和陪审团，不是计分器。

---

## 1. 先用真机数据看现状（不要把问题归咎于 prompt 不够长）

截至第 22 轮：已评 110 条，喜欢 9 条 = **8.2%**；最近 5 轮 25 条只有 1 条喜欢。

| 观察 | 数据 | 含义 |
|---|---|---|
| `predictedLike` 没有校准 | 喜欢均 p=0.289，不喜欢均 p=0.321；**AUC 0.456**（<0.5）；Brier 0.156；常数基线（永远报 8%）Brier 0.075 | 当前概率预测比“永远报基础赞率”还差。先不要拿它当排序/决策信号；只能作为待校准日志。 |
| 模式配额没产生价值 | exploit 7/57=12.3%；adjacent 1/21=4.8%；wildcard 0/21；fun 0/6；probe 1/5=20% | 小样本有噪声，但“强制 1 条 fun + 1 条 wildcard”没有证据支持；不能再当质量来源。 |
| 观看信号很有信息但覆盖低 | 110 条仅 27 条有 watchRatio；23 条 instant、2 skim、2 most、0 full；2 条喜欢平均观看 36%，25 条不喜欢平均 3.7% | 观看率比 verdict 更接近“真的看了”；但 27/110 的覆盖不足以训练/校准。以后 feedback 必须带，unknown 保持 unknown。 |
| “喜欢但秒划”不是孤例 | 第22轮 1 条 verdict=1 但 watchRatio=1.1% | 显式 verdict 要保留，但不能当成强正向去大举复现；应有“疑似例外”分支。 |
| 主题疲劳按字面生效不了 | 25 条有 topic 的记录：23 个唯一标签，只有 2 个标签重复过（各2次） | “地铁财报对比/机票定价对比/零售财报对比”是同一类但字面不同，`topicFatigue` 不会合并；自由 topic 不足以做跨轮学习。 |
| critic 还只是影子 | 5 条 shadow weakest 全部 verdict=0、watch<1%；但同期 25 条本来只有 1 条喜欢 | 方向不坏，但**区分度没被证明**；不能现在让它否决候选。 |
| memory 被 LLM 写成了实验日记 | 24 条 traits 已满；首条是「本轮首次系统测试即失败…」的阶段性结论，单轮 [22] 却标“中”；有“正向不再复现”却标强；一条 scope 混了动画/手作/萌宠/料理/木工/旅行 | “strength”没有语义约束；narrative 结论不是可执行偏好；旧证据越积越重，注意力被稀释。 |

结论：问题不在“再多写 1000 字 prompt”，而是缺四样东西：
1. 明确的**好坏定义与权重**（单条、整轮、内容质量、实验价值分开）；
2. **credit assignment**（这一条失败，到底怪题材、形式、包装、长度还是概率）；
3. **由代码掌握的偏好账本**与强度计算；
4. **基于假设的下一轮预算与查询生成**，而不是固定模式配额+自由发挥。

---

## 2. “好坏”要分成三个不同的东西

把三者混成一个“好”会互相打架：

| 维度 | 谁说了算 | 用来干什么 |
|---|---|---|
| **A. 用户喜不喜欢这条**（utility） | 用户显式 verdict，watch 为辅助 | 更新信念、评价本轮 |
| **B. 这条内容是否值得看**（quality） | 独立 critic 的 rubric（仍 shadow） | 在推荐前挑最弱的一条/比较候选 |
| **C. 这次尝试是否值得做**（learning value） | 代码：是否让一个假设更确定 | 决定下一轮探索预算；一条被划走的探针也可以很有价值 |

### 2.1 交互后的证据等级（代码计算，LLM 不能改）

沿用 `completion`：`full ≥85%`、`most 40–85%`、`skim 8–40%`、`instant <8%`、无观看数据 `unknown`。
`reaction` 保留区分：`button_like` / `button_dislike` / `swipe (not_interested)`。

| 用户行为 | 观看 | 对“这条”的结论 | 对“题材/形式”的意味 |
|---|---|---|---|
| 喜欢 | most/full | **强正例** | 中等正证据，值得小范围复现 |
| 喜欢 | skim/instant/unknown | **弱正例/疑似例外** | 只算弱证据；不因一次点赞就认为整个形式成立 |
| 不喜欢 | most/full | **看完但失望**（强负） | 别把整个题材拉黑：优先怀疑长度/节奏/收尾/兑现；下一步换形式或更短版本 |
| 不喜欢/swipe | instant/skim | **即时否定** | 对“包装+题材”弱负；同一 facet 跨多条重复才升级；对质量本身不乱下结论 |
| swipe 而非点不喜欢 | 任意 | 视为“不适合/不想看”，权重低于主动不喜欢 | 不把它写成“讨厌/低质” |

实现字段（每条 item，submit 时由代码写，客户端只传 watchedSec）：

```json
{
  "verdict": 1,
  "reaction": "button_like",
  "watchRatio": 0.72,
  "completion": "most",
  "evidenceGrade": "strong_pos",
  "topic": "规则沙盒",
  "facets": {"domain": "知识/科技", "format": "规则沙盒", "hook": "反直觉实验"}
}
```

`evidenceGrade` 初版枚举：`strong_pos | weak_pos | conflict_pos | strong_neg | instant_neg | swipe_neg | unknown`。
- `conflict_pos` = 喜欢+instant（疑似误点/标题赞）；不否定用户，也不当强正例。
- watch 缺失 = unknown，不猜；显式 verdict 仍是主信号。
- 改票：保存事件（from/to），但最终 round 提交时只用最终 verdict 计算本轮证据；watch 保留最大值。撤销后 verdict 回到未评，尚未提交不写证据。

### 2.2 推荐前的质量评审（critic）要问可检验的问题

不再用单一 `predicted_like` 或“最不最弱”当分数。独立 jury 输出（仍先 shadow，不直接否决）：

- `info_gain`：看完能多知道什么非显然的事实？（0–2）
- `unexpected`：反常识/转折/惊喜程度（0–2）
- `craft`：创意/手艺/审美/制作值得看（0–2）
- `emotion`：开心/治愈/好奇/共鸣（0–2）
- `delivery`：标题承诺是否在开头/章节里兑现（0–2）
- 每条必须引用 description / 章节 / 字幕摘录中的具体线索；无证据用 `null`，不硬给分。
- 只用于：同轮候选排序、找最弱、提醒“信息密度不等于有趣”。永远不把 LLM 分数写成用户事实。
- **先看 lift**：weakest 被判 0/watch 的比例 vs 非 weakest；若不能稳定区分，就继续 shadow，不 enforce。

### 2.3 整轮怎么算好

- **推荐成功**：`强点赞数 / 5`（主），`喜欢数 / 5`，`instant 比例`，`平均 watch`（仅覆盖到的样本，报覆盖率）。
- **学习成功**：本轮主问题是否被回答；若原本不确定→更确定，即使 0 喜欢也计入探索收益（不进用户喜欢率）。
- **校准**：Brier / log-loss / 预测 vs 实际，滚动 20 轮；小样本只做方向性观察。**预测若仍差于常数基线，禁止把它当决策权重。**

---

## 3. 从证据到信念：代码算，不是 LLM 拍

### 3.1 Facet：把自由 topic 拆成受控维度

现在 `topic` 自由生成，长且独，疲劳失效。改为每条必须有：

- `domain`：大领域（知识科普 / 科技数码 / 历史人文 / 游戏 / 影视娱乐 / 生活 / 创意手作 / 户外旅行 / 其他）
- `format`：内容形式（规则沙盒 / 数据算账 / 实物拆解 / 知识讲解 / 故事解说 / 实拍体验 / 清单盘点 / 手艺展示 / 实况反应 / 教程步骤 / 其他）
- `topic`：具体短题（2–8 字，如「规则沙盒」本身可能属于 format；具体题目如「桥的承重」可放 subject）
- `creator`、`source`（fresh/hot/search）只用于多样性和归因，不直接做口味信念。

Facet 词表由代码维护；LLM 可以提议新值但需写一句“为什么不是已有值”，代码/规则归一化，避免同义词漂移。**跨轮疲劳至少同时按 format 与 format×domain 统计**，不能只按字面 topic。

### 3.2 每条反馈对 facet 的信用（credit assignment）

- 只有 **同一 facet 跨 ≥2 条不同视频/轮次** 并且方向一致，才升级为 facet 级信念。
- 单条只是 `observation`，不是稳定 preference。
- **一次只改一个维度**的 adjacent 才是强证据：
  - 同 format + 新 domain；或 同 domain + 新 format。
  - 允许把“改的维度”记为 `changedFacet`；代码给它 1.0 归因权重，未改维度 0.25 或 0（避免同题两条都给整组背锅）。
- 无对照的自然观察给 `0.5` 归因权重。
- 不因为一条差评就给整个 domain「黑名单」；不看够就不敢怪“题材”。

### 3.3 信念状态与强度由代码算

每个 facet 一条 `belief`（取代现在 24 条长 traits）：

```json
{
  "id": "format:规则沙盒",
  "kind": "format", "key": "规则沙盒",
  "status": "candidate",
  "effectivePos": 1.0, "effectiveNeg": 2.0,
  "trials": 4, "lastTestedRound": 22,
  "evidence": [{"round":22,"bvid":"BV...","grade":"instant_neg","weight":0.5}, ...],
  "nextTest": "换一个短、直观的新 domain，验证是否只是节奏问题",
  "statement": "规则沙盒形式在多个题目下尚未得到喜欢"
}
```

**状态建议（初版，可按数据调）：**

| 状态 | 进入条件（初始值） | 下一轮怎么用 |
|---|---|---|
| `candidate` 候选 | 1 次强正，或 ≥2 次弱正/跨轮正 | 至多 1 条 adjacent 复现；不得大量 exploit |
| `trusted` 可用 | ≥2 次独立强正且后验下界高于基础赞率（~8%）；最近未连续失败 | exploit 1–3 条，优先换一个变量的小扩展 |
| `watch` 观察 | 0 次强正，有效尝试 <3 | 只可作探索/对照，不能当“用户喜欢” |
| `parked` 暂停 | 最近 ≥3 次无正或连续 2 次强负 | 冷却 2–3 轮；仅允许有明确新角度的单条实验，不做 exploit |
| `falsified` 已否证 | 有对照的假设连续 2 次失败 | 记录在案，不能再拿来做“延续”；可保留为探索禁区 |

- 强度用 **Beta-Binomial** 或等同的计数方法：先验按基础赞率（比如 Mean 8–10%），再累加带权重证据；代码算后验均值和区间。
- **不要**让 LLM 输出“强/中/弱”或改写 `effectivePos`。它最多写一句 `statement` 与 `nextTest` 建议。
- 证据权重随轮次衰减（如 `0.85^age`），但保留原始证据可追溯；一个 belief 的 `evidence` 要能点回 round/bvid。
- 每条 belief 必须能在下一次被验证；不能验证的空话不入账。
- 上限：active/candidate 8 条、parked 12 条、observation 不入长期画像；避免 24 条长文本淹没 prompt。

---

## 4. 从好坏到下一轮搜索：一轮 = 一张实验卡

### 4.1 不再固定 `2 exploit + 1 adjacent + 1 wildcard + 1 fun`

`fun` 不是一种 quota，它是内容质量的一种（有趣的类型）。目前 fun 0/6、wildcard 0/21，强制名额没有收益。改成**根据信念状态和探索档位分配 5 个名额**：

- **主问题**：本轮只设 1 个主要未决问题 Q（例如：“规则沙盒失败是形式本身，还是迁移题材不对？”）。本轮 5 条至少 3 条直接服务 Q。
- 名额（balanced 默认）：
  1. `exploit` 1–2 条：只从 `trusted` 里选；没有 trusted 就不硬凑 exploit；
  2. `adjacent` 1–2 条：`candidate` 复现；同 format 新 domain 或同 domain 新 format，**只改一个变量**；
  3. `explore` 1–2 条：新方向，必须写明“在问什么、预期什么、什么结果算失败”；
  4. 硬约束保留：新鲜/热点/时长/不重复/UP 多样性只是覆盖条件，不当作学习信号。
- `conservative / balanced / curious` 对应探索名额 1 / 2 / 3（其余由候选/已验证补），但上限仍是 5。
- 每个 item 必须有 `hypothesisId` + `testedChange`（exploit 可无）；没有归属的“感觉不错”不占 main slot。

### 4.2 不同结果→不同下一步（具体搜索动作）

| 本轮结果 | 对下一个视频/查询怎么做 |
|---|---|
| 强正（喜欢+看大半） | 复制 format/domain，先只换 subject/domain 做 replication；连续2次独立强正→trusted；再尝试一个相邻变体。 |
| 弱正（喜欢+秒划） | 停止泛化；记 `conflict_pos`。下轮最多一条相似复核；检查是否误点/标题吸引，不把 format 直接升级。 |
| 不喜欢+看大半 | 不拉黑题材；换同 domain 的另一个 format、更短的版本；把疑点写为“节奏/收尾/兑现”的 Q；因高投入，给 execution 归因。 |
| 秒划/swipe 的一整类 | 先降该 topic/包装的优先级；下轮做一个对照（换 form 或换 domain）。若同一 format 已在 ≥3 个不同 domain 失败→park。 |
| 5 条全 0 | 不要一次性更新 5 个方向 → 这是“整轮查询/评审失败”信号。看 searchSummary/critic；下轮只留 1 条对照，其他换新问题；不把 5 个 domain 都判死刑。 |
| fun/wildcard 连续失败 | 取消强制名额；只保留“有明确假设的 explore”。把“有趣”交给 quality rubric 去评，不靠标签。 |

### 4.3 搜索规划（由代码约束，LLM 执行）

1. 代码选：本轮 Q、1–2 个要测的 belief、每个 slot 的 `testedChange`。
2. 给 LLM 一张小卡片（≤1200 字）：top 6 active beliefs（含计数/状态/最后验证轮）、2 个 parked、1个 Q、必需覆盖条件、最近一轮精简结果。**不再灌 24 条长日记**。
3. LLM 产出 2–3 个 query proposals/槽，必须有 `hypothesisId`、查询词、为什么；代码按状态过滤（parked 不能是 exploit；candidate 只能 adjacent）。
4. 搜索候选到最终 5 条：先节省候选池（20–40）→按 facet 匹配/新颖度/固定规则去重→只核验 8–12→critic rubric→最后 5。
5. 排序分（先启发式，不上新模型）：
   `score(v) = beliefFit(v) + 0.5*qualityRubric(v) + novelty(v) - fatigue(format/domain) - redundancyWithRecent(v)`
   各权重先记录在 ledger，跑几轮看与结果关系再调。**预测/评分不作为用户事实**。
6. `nextQueries` 不再当长期 memory：它是本轮实验的产物，下一轮用了就归到 `queryOutcome`（命中否/喜欢否）；连续 2 次无效就丢掉。

### 4.4 例：基于真机数据的下一轮卡片

当前「规则沙盒」在多个题材上 0 喜欢，但第21轮两条分别看了 49% / 20%：
- 不是“继续找更多规则沙盒”，也不是把它永久拉黑。
- Q：「规则沙盒是否因为‘抽象算账+节奏慢’，而不是形式本身？」
- 1 条对照：同 topic 换更短、更直观的解说形式；
- 1 条 adjacent：同 format 换一个轻题材；
- 1 条探索：用户历史里唯一有点击/强正的「实物/机械/创意」类新题材（从证据里选，不凭空编）；
- 其余按已验证（trusted）或新鲜/热点硬约束补。
- 结果写回：format 证据、domain 证据、Q 是否被回答、以及下一条查询。

---

## 5. 记忆怎么归纳：三层，不让 LLM 重写整盘

### 5.1 三层职责

| 层 | 内容 | 谁写 | 生命周期 |
|---|---|---|---|
| **L1 事实证据** | round/item：verdict, reaction, watchRatio, completion, evidenceGrade, facets, critic, source, prediction | 代码；append-only | 不删；用于审计/重算 |
| **L2 信念账本** | belief：status, counts, evidence refs, lastTestedRound, nextTest | 代码按规则/统计更新 | 衰减、合并、降级、park；可重建 |
| **L3 叙事记忆** | 给用户/Agent 的短摘要：learned, uncertain, openQuestions(≤3), searchTips(≤5), recentContext（TTL） | LLM 提议，代码限长和引用；或规则生成 | 每轮重写文案但不改L1/L2 |

### 5.2 每轮流程（代码主导）

1. 收齐 5 条反馈 → 计算每条 `evidenceGrade`、facet 信用、round 统计。
2. 代码更新 L2：对对应 belief 的 evidence 列表 push；重算状态；生成/关闭 Q 的候选结果。
3. 调 LLM（输入：本轮证据摘要 + 当前 top beliefs + 上一份叙事，不输入整盘 24 条）。
4. LLM 返回**提议**：

```json
{
  "learned": "1–2句有证据的中文摘要",
  "uncertain": "还没确定的1句",
  "openQuestions": ["最多3条，每条可用下一轮验证"],
  "searchTips": ["最多5条，须带适用条件"],
  "beliefNotes": [{"id":"format:规则沙盒","note":"下次只换director；不要换体裁"}],
  "nextRoundQuestion": "只留1个主问题"
}
```

5. 代码校验：evidence ID 必须存在、不超出限制、不能覆盖状态/计数；丢弃无引用的断言；然后写 L3。L2 只按代码统计改。
6. 合并节奏：每轮只做增量；每 5 轮做一次合并（同义 belief 合并、超过 TTL 的 recentContext 过期、连续未用/失效的 searchTip 删除、保底保留有近期证据的）。每次合并写 audit。

### 5.3 给 Agent 的 memory 块（每轮只放小的）

```
硬约束（用户设置）
可能喜欢（trusted）：某 format/domain —— 2次独立强赞 / 3次尝试
还在验证（candidate）：…
最近暂停（parked）：…（为什么、最后验证轮）
本轮问题 Q：…
最近 2 条反馈（摘要，含 watch/证据等级）
叙事摘要：learned / uncertain / 最多2个 Q
```

- 不再把 `strength=强` 当作排序权重；**排序用证据数/后验均值**。
- 用户界面「我记住的偏好」只显示 L2 的活跃信念（简短人话 + “2/3 次喜欢 / 最近第22轮验证”），不显示 24 条叙事长段；长文放历史/可展开。
- 任何“强负/黑名单”只在 facet 层且有多次证据；delete memory = 用户显式撤销 belief（以后不自动从旧证据复活）。

### 5.4 现有 24 条 traits 怎么迁移

不继续在旧 JSON 上增量改写。写一次迁移器/审计：
- 保留有 ≥2 轮证据的 claim → 转成 candidate/parked 的 belief 或 openQuestion；
- 单轮观察（如「解说型信息增量首次失败」）→ 不进长期画像，只保留在 L1/第22轮历史；
- 混合多个 facet 的 scope（如“动画/手作/萌宠/料理…”）→ 拆开或降级成 `observation`；
- “正向不再复现但 strength=强”这类 → 按证据重算状态（更可能是 parked/watch），删除“强”字面。
- 迁移后可对比：memory prompt 字数（目标 <1/3）、active beliefs 数量、下一轮是否减少重复题材。

---

## 6. 先量什么、怎么验证这版算法真的更好

每轮写进 ledger，并在历史页内部显示（用户 UI 不加负担）：

- 主：`strongLikes/5`、`likes/5`、`instantRate`、平均 watch（带覆盖率）。
- 探索：explore/adjacent 槽的命中率；新 trusted 数；Q 解决数（统计为 learning success，不混入点赞率）。
- 质量：`criticWeak → 0/watch` 一致率（shadow）；rubric 各维度与用户 verdict 的相关性；不通过就继续 shadow。
- 校准：predictedLike 的 Brier/logloss vs 常数基线，AUC；滚动 20 轮；差于基线就不再用于作决定。
- 记忆：belief 被后续 3 次使用的命中；被降级/推翻的频率；prompt 注入字数；topic/facets 重复率。
- 体验：预取生成耗时、失败率、详情调用数（30秒目标不变）。

**rollout 顺序（不要一次全上）：**
1. **仪表+证据**：加 `evidenceGrade` / facets / 必传 watch / `prediction` 日志，不改推荐行为。
2. **L2/L3 迁移**：代码算 belief，重建旧 traits；prompt 只喂 top beliefs；A/B 对比（可用相邻轮次，单用户不做显著性结论）。
3. **实验卡与动态预算**：去掉强制 fun/wildcard；先观察几轮 Q 解决率/喜欢率。
4. **critic rubric + calibration**：shadow 达标才 enforce；`predictedLike` 差值时剥掉权重。
5. **最后**才考虑 embedding/bandit 自动调参；在此之前用透明的计数+规则，能解释、能回滚。

## 7. 反面清单（明确不做）

- 不用 LLM 的 `strength` 字符串、`predictedLike` 或 critic 分数冒充用户事实。
- 不用原 watch 时长当喜欢，不覆盖显式 verdict；不把“看完但不喜欢”当“题材被否定”。
- 不强制凑 fun/wildcard；不为多样性塞不相关内容。
- 不让 LLM 每轮重写整盘 memory；不把上一轮实验结论写成永久 trait。
- 不急着上 embedding/大 bandit/深度模型：当前 n=110、9 个正例，先把测量、归因、预算做对。

---

## 8. 实施记录（v1.13.0）

已按上面 1–3 核心实现，实际落点与初版阈值的偏差如实记录：

- **新类 `TasteLedger.java`**：纯 `org.json`、不调 LLM、可离线测。
  - `evidenceGrade`：`strong_pos`（喜欢+full/most）、`weak_pos`（喜欢且 watch 未知）、`conflict_pos`（喜欢+instant/skim）、`strong_neg`（不喜欢+full/most）、`instant_neg`（不喜欢+instant/skim）、`swipe_neg`（reaction=not_interested）、`unknown_neg`（不喜欢且 watch 未知）、`pending`。
  - 权重：strong_pos 1.0 / weak_pos .35 / conflict_pos .15 / strong_neg .8 / instant_neg .35 / swipe_neg .25 / unknown_neg .2。
  - Belief 状态（代码阈值）：`trusted` = strongPos≥2 且 strongPos>strongNeg；`candidate` = (strongPos≥1 且 strongPos≥strongNeg) 或 (weakPos≥2 且 posWeight≥negWeight*0.5)；`parked` = (trials≥3 且 posWeight<negWeight) 或 (strongNeg≥2 且末尾连续负向≥2)；否则 `watch`。强度视图由状态派生（强/中/弱），不由 LLM 写。
  - `posteriorLike = (1+posWeight)/(10+posWeight+negWeight)`（Beta(1,9) 初先验）记录在 belief；暂只作参考，未用于最终状态判定（状态按上面的透明计数阈值）。
  - Facets：`domain`（9 个规范值）、`format`（11 个规范值）由 LLM 填，代码 `canonicalDomain/canonicalFormat` 容错归一化、未知归“其他”；`topic` 沿用自由 2–8 字标签（历史兼容）。`其他` 不建 belief。
  - 去重/幂等：`appliedRounds` 记录 + 每条 evidence 按 round/bvid/grade 再兜底；同一轮重复 ensure 不重复计数。
  - 裁剪：trusted+candidate 最多 8、parked 最多 12、watch 最多 10 且只保留最近 3 轮有测试的；每条 belief evidence 最多保存 24 条。
  - `syncMemoryView`：`memory.traits` 变为代码派生的 top≤8 视图（statement 带次数/状态；scope=领域/形式/主题·阶段；附 status/trials/strongPos/weakPos/posteriorLike/nextTest/evidenceRounds）；只保留最多 4 条 watch 兜底，避免旧观测淹没。
  - `roundStats`：存 `outcomeStats`（likes/strongLikes/conflictPos/strongNeg/instantNeg/swipeNeg/watchKnown/watchCoverage/predictionBrier）。
- **迁移**：`ensureDefaults()` 末尾 `TasteLedger.ensure(state)`；若没有 v2 taste，从已有 all-rated rounds 回填 beliefs（旧 rounds 没有 domain/format，只能按旧 topic 建 topic beliefs）；旧 memory traits 退役；旧 narrative 保留；`openQuestions` 3 / `searchTips` 5 / `nextQueries` 4 截断。`load()` 的 try/catch 防止迁移异常走“重置 state”路径。
- **反馈**：`LoopEngine.feedback` 在 watch 更新、新投票、改票路径都 `applyEvidenceGrade(item)`；ledger 只在轮次提交时更新。
- **提交**：`markRoundSubmittedLocked` 先写 memory，再 `TasteLedger.ensure`（应用未入账的 submitted 轮）→ `outcomeStats` → save；幂等。
- **动态模式预算**：`TasteLedger.buildPlan` → `experimentPlan` 写进 round（含主问题/Q、focusBeliefId/Label/Status、modeSlots、explorationLevel）。模式改为 `exploit / adjacent / explore / probe`；`fun/wildcard` 只保留历史显示，新预算不再生成。预算：round1=5 probe；此后 explore=conservative1 / balanced2 / curious3，exploit 有 trusted 才分配（conservative≤3、balanced≤2、curious=1，且≤trusted 数量），adjacent=剩余；若 adjacent<1 借 1。实际 harness：balanced `["exploit","exploit","adjacent","explore","explore"]`、curious `["exploit","adjacent","explore","explore","explore"]`、conservative `["exploit","exploit","adjacent","adjacent","explore"]`。
- **Prompt/schema**：`agentSystem/agentUser` 改成动态实验卡和 domain/format 必填（schema enum 移除 wildcard/fun，加入 explore），`submit_batch` 校验 domain/format 非空。`reflectionSystem` 明确“只写叙事，不输出 traits”；`reflectionUser` 带 roundStats/domain/format/evidenceGrade；`LoopAgent.reflect` 不再接收 LLM traits，只接受 ≤3 openQuestions/≤5 searchTips/≤4 nextQueries。`memoryBlock` 标题变“长期信念账本”，展示 top8 与状态/次数/下一步。`app.js` modeNames 加 `explore: '探索'`。
- **不再强制 fun 预取校验**：`recoverPipelineLocked` 不再因缺 fun 失效 prefetch；仍保留新鲜度/topic/屏蔽标题校验。`prefetchHasFun` 方法暂留未用。
- **验证（实际）**：
  - 离线 JVM harness：**40/40 通过**（证据等级 7 类、Beta 后验、trusted/candidate/watch、迁移裁剪、幂等、三档预算、round1 probe、prompt 文案/禁 traits）。harness 在 `.tools/v2test/`，不打包。
  - 真机 v1.13.0 code31 安装：旧 memory 24 traits → **4 条 belief 视图**（算法与骑手 candidate；规则沙盒 parked；惊悚短片/日本制造造假 watch），openQ=3、searchTips=5、nextQueries=4，`beliefVersion=2`；旧历史 23 轮仍在。
  - 无用户数据损失。为验证新生成链，临时将 explorationMode balanced→curious→balanced，仅使**旧 prefetch25**失效；新代码用新 prompt 在 **93s** 生成 `prefetch25=ready`，最终 mode=balanced；当前 round24 未动（用户之前评完 round23 后自动进 24）。未新增任何用户投票。
  - 尚未做：critic rubric 五维评分/校准、`changedFacet` 对比权重、长期校准看板。这些仍按原计划先 shadow，后续再做。
