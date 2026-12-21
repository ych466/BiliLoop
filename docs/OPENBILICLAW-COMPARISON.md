# OpenBiliClaw × BiliLoop 研究与借鉴清单

> 调研快照：2026-12-20。资料来自公开 GitHub 仓库、README、`docs/architecture-overview.md`、`docs/modules/{recommendation,memory,discovery,director,bilibili}.md`、`OpenBiliClaw-mobile` README 以及 GitHub API。不是完整查新/法律意见。

## 一句话结论

- **OpenBiliClaw 是目前最直接、也最成熟的公开参照物**：本地优先、LLM、个性化画像、主动发现、多源推荐、反馈闭环、B 站支持，它都有。
- **BiliLoop 的差异在交互形态和延迟隐藏**：纯 Android 单机、一屏一条、强制二选一、5 条一批的探索配额、后台一轮预取 + 下一条视频首段缓存、同轮可改票撤回。这是产品/工程组合差异，不是“LLM 推荐”这个想法的首创。
- **我们应该借鉴它的记忆纪律、多样性治理、时效评分、可校准反馈；不应该照搬它的多平台范围、常驻后端、五层人格心理学、自动同步 B 站账号。**

## 1. 他们做到了哪一步（2026-12-20 查）

### 仓库与社区

- 仓库：[whiteguo233/OpenBiliClaw](https://github.com/whiteguo233/OpenBiliClaw)，**MIT**。
- 创建 2026-03-07；最近 push 2026-12-20；star 约 **3,955**，fork 219，34 位 contributor，开放 issue 约 19 个，仓库体积约 140 MB。
- 语言主体：Python 约 26.9 MB，TypeScript 3.2 MB、JavaScript 2.5 MB、HTML/CSS 等；是 FastAPI 后端 + 浏览器扩展 + Web/桌面 + 移动端协作的项目。
- 官方 release 最新为 **v0.3.241（2026-11-25）**：Windows Setup、macOS dmg（含 embedding 版约 1.4GB 的 arm64 包）、Chrome/Firefox/Safari 扩展、8 个资产。
- 移动端独立仓库 [OpenBiliClaw-mobile](https://github.com/whiteguo233/OpenBiliClaw-mobile)：MIT，Flutter；最新 release **v0.3.160（2026-11-05）**，含 Android arm64/v7a 签名 APK（约 58–64MB）、AAB、iOS unsigned IPA（约 24MB）等。
- README/文档包含大量验收 ledger、架构合同与测试记录；移动端有 CI 构建验证。工程成熟度明显高于我们的本地单人项目。

### 产品范围

- 14 个平台：B 站、小红书、抖音、YouTube、TikTok、X、知乎、Reddit、Linux.do、Bangumi、V2EX、微博、GitHub、Instagram，另有自定义网站/RSS/Atom/JSON Feed。
- 三个使用入口（浏览器扩展、桌面 Web/安装包、移动 App），加 DSH 客户端插件/第三方 Agent 工具桥；本地 SQLite + JSON 存储。
- 免费模型额度（SiliconFlow）、多 Provider 路由、embeddings（BGE-M3）、免费模型紧凑规划等；更偏“平台”的配置和运维能力。
- 有用户画像、自然语言对话、稍后再看/收藏/30 天历史、兴趣探针、避雷探针、消息收件箱、推荐理由、惊喜推荐、推荐导演。
- **移动端要连接自建后端**（局域网 / Tailscale / 内嵌 Tailnet / 公网）；它不是把全部逻辑放在手机里离线自足。

### 推荐与记忆的深度

- **五层记忆**：Event（原始事件，SQLite）→ Preference（偏好）→ Awareness（近期观察）→ Insight（解释性假设）→ Soul（长期画像）；带证据/置信与可追溯性。
- **画像相关功能**：猜测兴趣生命周期、兴趣探针、讨厌领域探针、四状态确认语义、情绪/心理维度、MBTI 等。
- **推荐**：候选池 + 多来源供给 + 评分/多样性/疲劳/去重；topic key/topic group、embedding supergroup、近期 topic fatigue、多策略发现、惊喜推荐（delight）、朋友式语气、推荐历史。
- **时效**：架构文档已列出 B 站普通搜索 + `1×5 pubdate recent lane`；评估时用结构化时效证据 + age bonus，并对推荐时效做 shadow audit。按发布时间偏好过滤也已上线过（changelog 提到）。
- **推荐导演**：多种屏级规划策略（逐对 Jev / Agent+Jev / Agent only）、真实曝光 ACK、原子屏提交、跨屏去重、画像/意图换代使旧计划失效。**默认关闭；文档自己注明真实 Jev / 中文用户效果尚未实测，离线测试不等于质量承诺。**
- **互动**：喜欢/不感兴趣/稍后再看/收藏/少来点/说原因/对话，30 天历史，四状态探针；B 站移动端播放器支持弹幕、字幕、倍速、画质/分 P、记忆播放、双击快进、滑动音量、点赞投币收藏三连评论等。

### 简评

这是“已经工程化、有用户量、有 CI/发布”的项目，不只是 demo。不过很多最复杂的能力（推荐导演、视觉 embedding、Jev 评估等）文档标注默认关闭、仍在验证；值得学其思想与工程纪律，而不是被它的功能数量吓住。

## 2. 逐项异同

| 维度 | OpenBiliClaw | BiliLoop（本地版 1.5.1） |
|---|---|---|
| 形态 | 自建后端 + 浏览器扩展 + Web/桌面 + Flutter 移动端 + DSH 插件 | 单个 Android APK（约 4MB），本机 HTTP + WebView + Media3 |
| 是否依赖电脑 | 移动 App 依赖后端连接（局域网/Tailscale/公网） | 不依赖任何电脑/自建服务；只调用模型和 B 站等外网接口 |
| 平台与来源 | 14 平台 + 自定义源/RSS；浏览器登录态采集 | 只做 B 站；App 内扫码登录、只读收藏夹/历史；不做其他平台 |
| 主要交互 | 推荐卡/卡片网格、惊喜卡、换一批、对话、收件箱、移动底部导航 | 一屏一条全屏视频，喜欢/不喜欢/上滑，极简强制二选一 |
| 推荐单位 | 卡池 + 页面推荐 + 可换批；默认无我们这种固定模式配额 | 固定 5 条一批：probe/exploit/adjacent/wildcard/fun 配额；硬校验时长/UP/时效/安全 |
| 反馈 | 丰富动作、对话、原因、四状态探针、历史、收藏等 | 主要 0/1；上滑=not_interested；当前轮可改票、撤回；额外口味仅设置文本 |
| 记忆 | 五层记忆、事件溯源、偏好/觉察/洞察/灵魂，可追溯和校准 | 单一 memory JSON：traits/openQuestions/searchTips/recentContext/lastLearned；有证据轮/强度，可删除/清空 |
| 发现 | 多源、embedding、语义过滤、学习型打分、关键词策划、视觉预热、热点/时效 | B站 API：search（可 latest）、related、hot、hot topics、favorites/history（只读）、评论/弹幕/章节/字幕 |
| 推荐延误 | 持续后台补池；换一批可秒级从池里取（文档给过 2.6s→0.6s） | 一轮滞后预取：看 N 时已备 N+1，评完立即切；后台反思 N 再预取 N+2；下一条视频首段缓存 |
| 播放体验 | 移动端原生播放器/弹窗体验、弹幕字幕倍速画质分P、评论等；多平台普通内容常见外链 | 竖屏自动播放、DASH 高清、弹幕、进度线/时间、点画面暂停、下一条缓存、失败回退 MP4 |
| 模型 | 免费额度/多 Provider/路由/健康探测/embeddings/可选视觉 | 单一 OpenAI 兼容配置，用户自备 Key；基础工具调用；无 embedding、无多模型路由 |
| 质量/安全 | 复杂 provenance、fence/lease、审批、测试 ledger、隐私文档 | 本地 token 配对、简单状态机、标题黑名单、硬校验；测试主要靠真机脚本/人工 |
| 成熟度 | 近 4k star、34 贡献者、正式 releases/移动包/CI | 单人打磨、本地测试；GitHub 仅早先 1.3.3 版本，本地已到 1.5.1 |

## 3. 我们相对不那么常见/仍有辨识度的部分

1. **“信息流实验”而不是“内容发现工作台”**：BiliLoop 把模型放在一次只给你一条、看完就投 0/1 的高约束环境；它逼用户快速表达，也给模型低成本真信号。
2. **探索策略的显式配额 + 硬验收**：每轮固定五条、模式配额、时长、同 UP 上限、30 天/7 天/热门字段、标题安全过滤。学术上 explore/exploit 不新，但这种“每批强制配额并由 submit 校验”的产品化组合，在 OpenBiliClaw README 里没看到同构设计（他们有软角色、多样性与探针，没有固定 fun 槽/硬配额）。
3. **延迟隐藏的一轮预取**：看 N 时生成 N+1；评完立即切；同时后台反思 N 并预取 N+2。OpenBiliClaw 有后台补池/换批，但我们的“一轮滞后反馈”是为了消掉评分后的等待，是一种有明确取舍的架构；公开资料中暂未看到完全相同的描述。
4. **纯单机 Android 闭环**：不需要电脑常开；DASH 竖屏原生播放 + 下一条缓存 + 一轮预取，在一个 4MB APK 里完成。OpenBiliClaw 移动端很强，但连后端。
5. **改票/撤回**：当前轮允许滑回改票，顶栏 ↩ 撤回上一票；修改的 verdict 直接进入后续反思。OpenBiliClaw 有 rich feedback，但这种针对二元训练信号的回滚体验没在 README 里见到。

注意：这些是“未看到完全相同实现”，不等于已经被证明首创；公开项目可以很快跟进。

## 4. 值得借鉴的优先级

### P0：推荐质量（最能直接提升体验）

1. **把“最新/热点”从硬门槛升级成软评分 + 审计**
   - 现状：我们硬性要求 ≥2条30天内、≥1条7天内、≥1条热门榜；这会逼模型凑数，也出现过为了追热点选低质标题，被安全过滤后再重试。
   - 借鉴 OpenBiliClaw：pubdate recent lane + 时效证据 + age bonus + shadow audit。
   - 建议：保留“至少1条7天内/1条热线”的地板，同时让排序对“内容匹配度、信息密度、fun、时效”做加权；记录每轮年龄分布，后续观察新鲜是否真的提升喜欢率。
2. **Topic fatigue / 跨轮多样性**
   - 现状：只有同批 UP 主上限 + 提示词“不要近义变体”；没有跨轮 topic 记录。
   - 借鉴：给每条视频生成轻量 topic key/group（可从标题/简介/标签/章节做规则或让现有模型一次产出），按最近 3–5 轮加权抑制同 topic；同一 UP 主只在同批限制，跨轮可再加软罚。
   - 先做便宜版：不引入 embedding，用现有 LLM 在 `submit` 时简述主题 + 本地维护最近主题；或基于 title 关键词。
3. **兴趣探针 / 明确“多来点/少来点”**
   - 现状：二元信号噪声大（“今天不想看”被当偏好），你的记忆已经出现 48 条弱推断。
   - 借鉴：不要直接抄五层灵魂，而是加**低频探针**：比如一轮结束后若模型不确定，给一个可选的“多想看这类？”选择（多来点/一般/别推）；以及在前端提供“少来点 [topic]”。确认后写强证据，未确认的 0 只做弱负。
   - 这能减少“过拟合单个不喜欢”并让用户觉得被理解。

### P1：可信度与可控性

4. **记忆的“证据/纠正”界面**
   - 现状：我们已有 strength/evidenceRounds/删除，但用户缺少“这条不准/改成…”的直接操作。
   - 借鉴：每条记忆加“确认/不对/修改”轻量操作，保留 ledger 证据；只把用户确认的标强，降低推断项。
5. **模型路由/免费预设**：提供内置常用 OpenAI 兼容预设、测速/失败回退；不要一开始自建 14 平台和 embedding 平台，只做可在手机上跑的轻量 fallback。
6. **本地备份/迁移**：导出/导入 memory/settings/rounds（注意用户数据，不含 key 或单独加密），这是完整产品的常见需求。

### P2：工程纪律（成本较高）

7. **验收 ledger/契约测试**：我们目前主要靠真机截图和脚本；可把每个功能的关键断言（数据迁移、改票、撤回、设置失效、预取恢复）固化成可重跑测试。OpenBiliClaw 的文档/ledger 工程纪律值得学，不必抄其庞大架构。
8. **免费的推荐原因/语气**：OpenBiliClaw 用画像 tone 生成朋友式推荐理由；我们的理由目前是模型直接写的解释。可在“推荐理由”文案上做轻量个性化（别变成营销腔）。

## 5. 不值得照抄的部分

- **常驻后端 + 浏览器扩展 + Tailnet/TS 客户端**：会毁掉我们“单机 APK”的差异化，维护成本也远高于个人项目。
- **14 平台、全站点自定义源、多端同步**：不是你的核心用户场景，先把 B 站做深。
- **五层灵魂画像 / MBTI / 深层需求推断**：输入只有 0/1 时容易伪心理学化；我们应保持证据克制（弱/中/强 + 轮次）而不是断言人格。
- **推荐导演/多代理多屏规划**：他们的文档自己说默认关闭、真实中文效果未验证；我们的一轮滞后预取更简单且可解释。
- **自动点赞/评论/收藏/同步到 B 站账号**：我们的只读边界是安全优势，不要主动变成写操作。

## 6. 参考链接

- [OpenBiliClaw](https://github.com/whiteguo233/OpenBiliClaw)
- [OpenBiliClaw-mobile](https://github.com/whiteguo233/OpenBiliClaw-mobile)
- 本地参考克隆：`bili-rec/.tools/ref/OpenBiliClaw`
- 学术参考：[Generative Agents (UIST 2023)](https://dl.acm.org/doi/10.1145/3586183.3606763)、[Agent4Rec](https://huggingface.co/papers/2310.10108)、[RecMind](https://aclanthology.org/2024.findings-naacl.271/)、[LLM agents for recommender systems survey](https://arxiv.org/abs/2502.10050)
