# BiliLoop 推荐策略：替“懒得想”的用户找到更有意思的视频

> **后续设计（v1.12 后，提案）：** [ALGORITHM-V2-DESIGN.md](ALGORITHM-V2-DESIGN.md) 基于真机反馈修正在此之后暴露的问题：predictedLike 未校准、固定 fun/wildcard 配额无收益、自由 topic 疲劳统计不到、LLM 重写整盘记忆。本文保留为 v1.6 的设计基线。

> 设计基线：BiliLoop 1.6.0（2026-12-20）。这份是设计文档，不是已交付功能的验收记录。
> 核心用户模型：用户只愿意付出“看 / 划走 / 偶尔点喜欢”；搜索、试探、记忆和校准都由后台 Agent 承担。

> **实施状态（2026-12-20，v1.7.0）**：四个模块已在本地 Android 版落地——被动观看信号、topic 疲劳、shadow 有趣度评审、research brief/search_summary/nextQueries。真机生成、topic/critic 数据与观看比例已核对，详见 [ANDROID-APK.md](ANDROID-APK.md) 的 v1.7.0 段落。尚未真实触发的是：高疲劳硬校验（需新 topic 轮次积累）和下一轮 `nextQueries`（需下一轮反思）。

## 0. 设计原则

1. **界面要笨，后台要聪明**：不增加问卷、记忆确认、原因填写、兴趣探针这类需要用户动脑的步骤。
2. **显式 0/1 是主信号，观看行为是免费副信号**：副信号自动采集，但绝不覆盖用户的明确选择。
3. **LLM 不是“写理由的嘴”**：它应该规划搜索、判断信息增量/惊喜/质量、从失败中改进下一轮。
4. **先 shadow 再 enforce**：凡是没有验证过效果的评分/惩罚，先记录，不直接卡推荐。
5. **目标不是命中已知偏好，而是遇到“意外地有意思”**：现有历史实验报告里的 `探索命中` 是比单纯喜欢率更重要的信号。

现状依据：1.6.0 真机历史页第 16 轮显示 `方向猜对 5/5 · 探索命中 0/2`——五条都被模型准确预测为不喜欢，但探索槽全部失败。模型目前很会“避开雷”，还不够会“制造惊喜”。

## 1. 相关论文能借什么

| 论文 / 研究 | 可直接借用的东西 | BiliLoop 的落点 |
|---|---|---|
| [RecMind](https://aclanthology.org/2024.findings-naacl.271/)（NAACL Findings 2024）与 [LLM-powered agents for RecSys survey](https://arxiv.org/abs/2502.10050) | 推荐 Agent = 工具使用 + 计划 + 记忆 + 反思，而不是一次 prompt | 现有工具循环和记忆已在这一路线上；补“搜索前计划”和“候选后评审” |
| [ReAct](https://arxiv.org/abs/2210.03629) | 推理与行动交错，行动结果反过来修计划 | 要求 Agent 先提出本轮的 4 个方向/查询，再逐步搜索；记录每轮探索了什么 |
| [Self-Refine](https://arxiv.org/abs/2303.17651) 与 [Reflexion](https://arxiv.org/abs/2303.11366) | 生成→反馈→修正；回合结束后的语言反思用于下一轮 | 对最终 5 条做一次“挑最没意思的一条”的 critique；反思输出具体下一轮查询 |
| [LLM-as-a-Judge](https://arxiv.org/abs/2306.05685) | 用模型按 rubric 做相对评价；注意位置/风格偏差 | 用同一模型但独立评审 prompt（不共享主 Agent 的辩护），先 shadow 评分 |
| [Temporal diversity in recommender systems](https://doi.org/10.1145/1835449.1835486)（Lathia et al., SIGIR 2010） | 推荐列表的时间维度多样性：连续几批不能老给同一类 | 跨轮主题暴露与负反馈衰减 → “主题疲劳” |
| [MMR](https://doi.org/10.1145/290941.291025)（Carbonell & Goldstein, SIGIR 1998） | relevance 与 redundancy 的权衡：既相关又不重复 | 同批题材/话题的近义重复惩罚；已有模式配额的补充 |
| [Serendipity survey](https://doi.org/10.1016/j.knosys.2016.08.014)（Kotkov et al. 2016）及 [2026 systematic review](https://doi.org/10.1007/s10462-026-11762-9) | 意外之喜不是随机：novelty + unexpectedness + diversity + relevance 的组合 | `fun/wildcard/adjacent` 槽按“相关但意外”评分，不用“随便换个领域”凑数 |
| [Deep Neural Networks for YouTube Recommendations](https://doi.org/10.1145/2959100.2959190)（Covington et al., RecSys 2016） | 海量候选 → 精排的两阶段；观看时长比点击更接近满意度 | 扩大便宜候选搜索、把详情预算留给最有希望的；用完播率辅助，而不是只看喜欢 |
| [Relative Advantage Debiasing for Watch-Time Prediction in Short-Video Recommendation](https://arxiv.org/abs/2508.11086)（2025） | 原始观看时长会受视频长度/用户偏差影响，需要去偏 | 只用 `watchRatio = maxWatched/duration` 并和 verdict 一起解释，不把长视频看完自动当喜欢 |
| [Contextual bandits for news recommendation](https://arxiv.org/abs/1003.0146)（Li et al. 2010） | 探索-利用要有策略、有不确定性 | 现在的模式配额是手工 bandit；先做主题疲劳与证据强度，不急着上复杂 bandit |

## 2. 四个可落地工作流

### A. “有趣度评审”：对最终 5 条做一次独立 critique

**问题**：`predicted_like` 只回答“用户会不会喜欢”，没有衡量“这条本身是否值得看”。模型可能为了安全选五条正确但无聊的内容。

**设计**（Self-Refine + LLM-as-Judge 的轻量版）：

1. 主 Agent 照旧搜索、核验、提交恰好 5 条。
2. 在最终接受前，用**独立的评审 prompt**读这 5 条已核验的资料（标题、简介、章节、字幕摘录、评论/弹幕样本、发布 age），不再给主 Agent 辩护。
3. 不问“整体好不好”（容易全给高分），只问：
   - 这 5 条里**最不值得看的是哪一条**？若无明显弱项返回 `none`；
   - 是错在“明显不相关/老生常谈/标题党/太长太拖/只是重复已知/低质搬运”哪一类；
   - 它建议换成什么**类型**（不指定具体 BVID，不编造视频）。
4. 只有主 Agent 的草稿已通过硬校验才运行评审；默认**shadow 模式**：只记录 `weakest_bvid/type/reason`，不影响本轮推荐。
5. 等积累至少约 8–10 轮的 shadow 数据后，再看：被评为 weakest 的条目是不是更常被划走、完播率更低。如果确有区分度，再切换为 `enforce`：把评审反馈交回主 Agent，允许最多一次替换（最多多一次工具搜索/评审，避免无限 Self-Refine 循环）。

**代码落点**：`LoopAgent.generateRound` 在 `submit_batch` 成功返回前加 `qualityCritic(round, details, settings)`；评审结果存 `round.critic = { mode:"shadow", weakestBvid, category, reason, at }`；ledger 写入 `agent_critic_trace`。`getHistory` 可以以后在实验报告里展示 critic 结果，主界面不加任何东西。

**风险**：LLM 自评可能偏袒 LLM 生成的“漂亮”内容，且有位置偏差。缓解：用相对“最弱一条”而不是 1-5 分；随机化候选顺序；证据必须引用资料字段；shadow 对照真实 verdict/watch。

### B. 跨轮主题疲劳：同一种东西不要连续几轮再来

**问题**：现在只有同批同 UP 主上限 + 同批模式配额，没有跨轮 topic 记录。一个题材被三连划走后，下一轮仍可能换个标题出现。

**设计**：

1. 让 Agent 在 `submit_batch` 的每条 item 里加一个**短主题键 `topic`**（2–8 个汉字，如 `AI短片`、`城市财政`、`机械拆解`），并给出最近轮次的 topic 表；能复用旧标签就复用，避免近义词漂移。
2. `validateSubmit` 写入 `item.topic`；`Prompts.agentUser` 在记忆块前增加一段“近期主题与疲劳”：
   - 最近 6 轮（已完成轮次）按 `topic` 聚合：出现次数、最近轮次、喜欢数、划走数、探索槽命中数。
   - 疲劳分可用一个透明公式，先不追求最优：
     `fatigue(topic) = Σ (0.65^age) * (1 + 1.2*[dislike] - 0.35*[like])`
     `age` = 距当前轮的轮数差。被喜欢会抵消一小部分，但重复曝光本身仍增加疲劳。
   - 高疲劳（例如 ≥1.8）标为“除非有真正新的角度，否则别选”。
3. 第一版**先 prompt 软约束**：显示表格、要求解释“为什么这个主题不算重复”。稳定后再加硬校验：
   - 同批同 `topic` 最多 2 条（或按配额收紧）；
   - 高疲劳 topic 不允许作为 `exploit`，只能作为有明确新角度的 `adjacent/wildcard`，每批最多 1 条；
   - 连续两轮被 dislike 的 topic 进 1–2 轮冷却。
4. 归类标签由同一模型生成、用户看不到；**不要加 embedding/新数据库**，先用少量固定规范与最近 topic 表。

**评价**：看不同 batch 之间的 topic 重复率、被划走主题的重复出现次数、探索命中是否上升；不要只看总喜欢率（保守化可能让喜欢率上升但更无聊）。

### C. 被动信号：用观看行为代替让用户多填一笔

**问题**：0/1 信息太少：看完但不点喜欢、秒划走但点了个喜欢、被标题骗了看 3 秒就退，这些都混在一起。但用户又“懒”，不能靠额外评分解决。

**设计**：

1. 前端在 `onNativeProgress(ms)` 里按 bvid 记录 `maxWatchedMs`（只增不减）；`activateSlide` 重置当前条。`activeDurationSec` 已有。切走、暂停不丢。
2. `onVote` 的 `/api/feedback` 请求体增加可选 `watchedSec`（以及可选的 `durationSec`，便于校验）。`LocalHttpServer` 解析后传给 `LoopEngine.feedback(...)`。`source` 已经区分 button_like / button_dislike / swipe。
3. 后端在 item 上存 `watchRatio = clamp(watchedSec / durationSec, 0, 1)`、`completion`：
   - `instant`：< 8% 或 < 5 秒；
   - `skim`：8–40%；
   - `most`：40–85%；
   - `full`：≥ 85%；
   - 时长未知或旧数据：`unknown`（不参与推理）。
4. **只在反思/下一轮 prompt 中解释，不自动改 verdict**：
   - `喜欢 + full`：强正证据，可以延续此方向；
   - `喜欢 + instant/skim`：弱正，可能是反射性喜欢/标题有趣，不应过度泛化；
   - `不喜欢 + instant`：对这条强负，对题材仅弱负（可能只是这一个 UP/标题不行）；
   - `不喜欢 + full`：**看完但不满意**——别把整个 topic 拉黑，优先检查“形式/长度/收尾/信息兑现”的假设。
5. 反思 prompt（`Prompts.reflectionSystem/User`）的轮次摘要加 `观看 62% (most)`；`memory.learned` 里区分“偏好判断”和“观看投入”。`RoundAgent`/memory 当前已有 `consumptionState` 占位可以升级为以上字段。
6. 隐私：这些数据只在手机本地；不上传任何外部服务（除了和既有 verdict 一起发给用户自备的模型时作为文本摘要）。

**论文依据**：YouTube 2016 把 watch time 作为排序目标说明它比点击更接近满意；但 2025 的 watch-time debiasing 说明原始时长有 duration/用户偏差——所以我们用比例 + 分桶，且永远结合明确 verdict，不用“看完=喜欢”。

**代码注意**：`onNativeProgress` 触发频率高，只更新内存对象/最大 ms，不要每帧发 HTTP；只在投票时附带一次。撤销/改票时保留已测得的 watchRatio，避免用户改票就丢真实观看信号。

### D. 更主动的 LLM 搜索：先计划，再搜索，最后反思

**问题**：Agent 目前能调用工具，但搜索策略不稳定；可能凭印象先搜自己熟悉的词。没有强制它先对本轮假设做组合规划。

**设计**：

1. `agentUser` 开头（在记忆块前）要求先形成一页式 `research_brief`（内部，不必展示给用户）：
   - 本轮主假设（引用哪条记忆/反馈）；
   - 4 个搜索角度：延续、相邻、wildcard、fun 各一个；
   - 每个角度 1–2 个具体查询词；至少一个是非知识讲解/非旧视频的方向；
   - 明确哪些近期主题已疲劳、哪些已否证。
2. 工具调用顺序建议：`bili_hot_keywords` → 选 1–2 个当下主题用 `bili_search(latest=true)`；`bili_hot` 取 1–2 个合格热门候选；主假设的窄方向用普通 `bili_search`；必要时 `bili_related`。仍强制 ≥2 条 30 天内、≥1 条 7 天内、热门榜可用时 ≥1 条热门。
3. **扩大便宜召回、节省昂贵核验**：先看 20–40 条精简候选的标题/age/hot，再只对 8–12 条 `bili_video_detail`。章节/字幕/评论只用于最终入围和 critic，不必看完所有。
4. 反思的 `searchTips` 里要求输出“下一轮值得直接试的 2 个具体查询词 + 不要再搜的方向”；下一轮 prompt 原样展示，形成闭环。
5. 在 ledger 记录每轮 `estimated tool rounds / detail count / 最终 5 条的来源分布（普通搜索/最新/热门/相关）`，以后能分析“有趣结果是不是总来自最新/热点/某工具”。

**相关**：RecMind 的工具规划、ReAct 的 think-act 交错、Reflexion 的跨轮语言记忆；现有 `searchSummary` 已经在最终提交里，但目前没有强制包含尝试过的角度。可以要求 `search_summary` 非空且写出“试了哪些方向、为何保留这 5 条”。

## 3. 建议的数据结构与文件改动

每个 round item 增加（第一版均为可选/向后兼容）：

```json
{
  "topic": "AI短片",
  "predictedLike": 0.72,
  "probe": "…",
  "verdict": 1,
  "watchRatio": 0.93,
  "completion": "full",
  "source": "button_like"
}
```

- round 级：`critic`（shadow 结果）以及可选 `researchBrief`。
- `LoopEngine.getUiStateLocked` 可继续暴露旧字段；`getHistory` 增加 watchRatio/completion/topic（以后在实验报告里显示“完播 93%”）。
- `LoopAgent.validateSubmit`：schema 增加 `topic`；watch 字段由后端补，不信任客户端。
- `Prompts.agentUser/reflectionUser/reflectionSystem`：新增 `topicFatigueBlock`；观看比例进摘要；搜索计划成硬提示。
- `LoopAgent`：新增 `qualityCritic` 单独调用；结果先 shadow。
- `app.js`：只在内存里记录 per-bvid 的 maxWatchedMs，`onVote` 附带 `watchedSec`；不增加 UI 表单。
- `LocalHttpServer`：`/api/feedback` 解析可选 `watchedSec`。

## 4. 推荐实施顺序（每步都可独立验证）

1. **1.6.1 被动观看信号**（改动最小、零交互）：记录最大观看位置 → 投票带 `watchedSec` → 存 `watchRatio/completion` → 反思 prompt 读它。验证：截图/DOM 不可见；用现有视频看几秒后投票，查 `/api/history` 或 state/ledger 的 watchRatio 与真实播放时间吻合；快速划走 ratio 接近 0。
2. **1.6.2 跨轮主题疲劳**：submit 增加 `topic`；近期 topic 疲劳表进 prompt；先软约束；写 ledger。验证：预取重新生成，检查 goal/topic 与最近轮主题；可手工比较疲劳表。
3. **1.6.3 有趣度 critic（shadow）**：final submit 后独立评审，记录最弱者/类型/理由；不改推荐。用几轮后比较弱者的实际 verdict/watchRatio。**只有 shadow 有效才 enforce**。
4. **1.6.4 搜索 brief / query plan**：提示词和 ledger；比较候选来源分布、生成耗时、探索命中。仍不需要任何用户操作。

## 5. 指标（全部自动，不加用户负担）

- 每轮喜欢数 `likes/5`；
- **探索命中**（已有实验报告）：非 exploit 槽的 likes / 数量；
- 方向猜对（已有，但是校准指标，不等于有趣）；
- 平均 `watchRatio`、`full` 比例、`instantSkip` 比例；
- 第一条喜欢出现前的条数 / 时间；
- 预取从 generating→ready 的时长（是否因 critic 增加；目标仍是 ≤ 30 秒，且被一轮预取隐藏）；
- `critic weakest` 与真实 verdict/watch 的一致性（shadow 评估）。
- 小样本只有一位用户，不能做学术意义上的显著性检验；看方向性变化，警惕过拟合。

## 6. 不做（与核心用户模型冲突或收益低）

- 新增问卷、兴趣确认、记忆“是对是错”按钮、原因输入、聊天调教、引导页；
- 用 raw watch time 自动把“看完”当喜欢，或覆盖用户的 0/1；
- 五层人格/MBTI、多平台、自建后端、自动写 B 站账号；
- 在没验证 critic 之前就让它否决候选（先 shadow）；
- 为了多样性强行把不相关内容塞进 fun/wildcard（serendipity 仍需要 relevance）。
