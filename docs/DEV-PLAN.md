# BiliLoop 开发计划与进展

> 基线：PRD v0.3 + 已确认的[手机网页版形态提案](MOBILE-WEB-PROPOSAL.md)。桌面 WPF 仍是管理台，手机网页是主要刷视频界面。

## 1. 已完成的 Spike

- 工具链：本地 `.dotnet/` 安装 .NET SDK **10.0.405**（仓库 `global.json` 要求 10.0.402，`latestFeature` 可滚动）。
- 基座：[BiliDesk](../BiliDesk) 已克隆；`BiliDesk.csproj` **构建成功，0 警告 0 错误**。
- libmpv：从 shinchiro `20261210` dev 包取出 `libmpv-2.dll`，放到 `BiliDesk/BiliDesk/libmpv/win-x64/`，构建输出自动复制。
- 启动：直接启动依赖 `%LocalAppData%\BiliDesk`，在本机沙箱下无法写；实现阶段会给数据目录加 `BILILOOP_DATA_DIR` 开发覆盖，默认仍是原基座目录。
- 环境备注：本机 PowerShell/curl Schannel 下载异常，NuGet 用 Python 取包到 `.nuget-local` 作为本地源；这是开发机环境问题，不是应用代码问题。

## 2. 代码组织

```text
bili-rec/
├─ BiliDesk/                         # 上游基座 + 我们的 BiliLoop 改动
│  ├─ BiliDesk/
│  │  ├─ BiliLoop/                   # WPF 适配和界面
│  │  │  ├─ BilibiliGateway.cs       # 复用 Svc.Api 做只读 B 站工具
│  │  │  ├─ LoopAppService.cs        # 串起 Core + B 站 + UI 状态
│  │  │  ├─ LoopRuntime.cs           # 桌面与手机服务共享同一个 Service
│  │  │  ├─ LoopWebServer.cs         # Kestrel 局域网 API + 静态文件 + token
│  │  │  └─ LoopViewModel.cs
│  │  ├─ BiliLoopWeb/                # 手机竖刷前端（index.html/style.css/app.js）
│  │  ├─ Views/Pages/LoopPage.xaml   # 推荐实验工作区
│  │  └─ ...
│  ├─ BiliLoop.Core/                 # 纯 .NET 10 类库：可单测
│  └─ BiliLoop.Tests/                # 无额外 NuGet 的轻量测试控制台
├─ docs/
└─ state.json
```

**MVP 存储决定**：第一版用 `loop-state.json` + `loop-settings.json` + append-only `ledger.jsonl`（原子写），不新增 SQLite 依赖；接口隔离，以后可换 SQLite。PRD 中的 SQLite 是目标方案，此处是为尽快跑通闭环做的收敛。

## 3. 任务拆分

| 阶段 | 内容 | 状态 |
|---|---|---|
| S0 基座 spike | 克隆、.NET 10、NuGet 本地源、libmpv、构建 | 完成 |
| S1 开发计划 | 本文件、代码边界 | 完成 |
| S2 Core 模型与存储 | LoopState / Round / Item / Profile / Settings；原子 JSON + JSONL 账本；批次完成校验 | 完成 |
| S3 批次与评价 | 5 条批次状态机；一键 `1/0/不想看`；可选原因、标签、自由文本、最佳/最差；晚补 | 完成 |
| S4 B 站工具适配 | `bili_search`、`bili_video_detail`（含简介/标签/字幕）、`bili_related`、`bili_comments`、`bili_account_context`（收藏夹/历史/稍后再看）；复用 ApiClient 登录态与 WBI | 完成 |
| S5 云端 Agent | OpenAI 兼容 Chat Completions + tools；高权限只读 loop；最终 5 条 JSON 校验；失败重试 | 完成（真实 DeepSeek 多轮生成/反思已验证） |
| S6 长期记忆 | 核心画像 + 情景摘要；轮后反思更新；硬约束仅来自用户；清理/重置 | 完成 |
| S7 探索选片 | 冷启动全探针；后续 3 延续 + 1 边界 + 1 惊喜（支持档位） | 完成 |
| S8 UI | `实验` 导航 + LoopPage：本轮 5 条卡、按钮、进度、可选补充、设置、记忆、历史 | 完成（MVP 样式） |
| S9 测试与交付 | 单元测试、构建、启动验证、使用说明 | 完成 |
| S10 手机网页竖刷 | 本地 Kestrel 服务、配对 token、PWA 静态页；一屏一条，自动播放，仅喜欢/不喜欢/上滑=0；5 条后自动换下一波；桌面设置页显示/复制地址 | 完成（手机仿真 + 真实服务独立副本闭环；真机待测） |

## 4. 关键实现约束

- 评价默认极简：每条必须且只需点击 `好看 1` / `不好看 0` / `不想看`；不弹表单。原因、标签、比较均可跳过并可事后补。
- 只有 5 条都有判断才可提交本轮并生成下一轮；`不想看` 是 `y=0`；系统故障才 invalid 替换。
- 数据/模型输出分离：`loop-state.json` 是状态真相，`ledger.jsonl` 记录事件；API Key 不进日志/导出。
- 只读边界：全部 B 站/网页工具只读；不接点赞/评论/关注/购买。外部内容一律作为不可信资料。
- 真实推荐：最终 5 个 BVID 必须来自本轮 `bili_search`/`bili_related` 等工具返回并由 `bili_video_detail` 校验；不得由模型凭空生成。
- 模型：默认 `OpenAI-compatible /chat/completions` 云端 API；工具调用失败有明确错误，不假装完成。
- 先跑通，再优化：后台候选预热、封面视觉、精细账号只读、自动化 UI 测试放后续；MVP 先确保闭环、持久化、真实性、可解释。

## 5. 验收脚本（MVP）

1. 配置云端 API（Base URL、Key、Model）并保存。
2. 进入“实验”页，点击生成第一批：模型调用 B 站搜索/详情/网页搜索，返回 5 条真实 B 站视频。
3. 每条点一键评价；未评完时不能提交本轮；`＋原因` 可填可不填。
4. 5 条评完后提交：本轮进入历史，显示简要反思/记忆更新，并开始下一批。
5. 重启应用：已提交历史、记忆和当前待评批次都还在。
6. 检查导出/设置中不含 API Key；无网络/模型报错时提示清楚且不编造推荐。

## 6. 进展日志

- 2026-12-19：S0 完成；开始 S2/S3。
- 2026-12-19：S2–S8 初版实现完成；`BiliDesk.sln` 全量构建 0 警告 0 错误。
- 2026-12-19：`BiliLoop.Tests` 9 项全部通过（存储往返/脱敏导出、评价语义、探索配比、Agent 工具循环、非法提交重试、记忆反思、Web 解析、Endpoint 归一化、记忆检索）。
- 2026-12-19：真实窗口端到端验证（本地 mock LLM + 真实 B 站 ApiClient）：
  - 生成 5 条真实 B 站候选，BVID/标题/时长/UP 来自 B 站详情与字幕/章节校验；
  - 逐条一键评价 `1/1/0/1`（含 `不想看` 与 `不好看`）落盘；5 条未评完时提交按钮禁用；
  - 重启后恢复 5/5 待提交状态；
  - 提交 → mock 反思 → 第 2 批生成，模式准确为 `exploit×3 + adjacent×1 + wildcard×1`；
  - 记忆写入 1 条 trait + 2 条 open question；ledger 增长。
- 2026-12-19（用户反馈后）：改为**纯模式**——启动直达 BiliLoop；隐藏并停止加载基座首页/动态/我的等普通浏览页面与导航；移除基座 onboarding、动态轮询、自动更新检查；设置页保留可选 B 站登录用于账号只读工具。
- 2026-12-19（用户反馈后）：主卡增加大封面 + 时长角标（点击可播放），历史卡增加小封面；复用基座 `CoverLoader` 缓存/解码。已重新构建 0 警告 0 错误，9 项测试通过，并实机确认封面显示。
- 2026-12-19（测试反馈）：`bili_account_context(kind="favorites")` 接入收藏夹只读；第 1 轮生成前若已登录会自动读取收藏夹（默认夹优先，最多 40 条）作为冷启动种子并排除重复推荐；未登录自动退回纯探测。设置页增加“重置实验（保留设置）”按钮，便于登录后从收藏夹重新冷启动。
- 2026-12-19/20（测试反馈）：修复 `不好看/不想看` 选中不高亮；新增“这一波都不想看，换一波 + 必填理由”；Agent 工具轮次上限 12→20、calls 40→70，并加收敛提醒，解决一次生成失败后需要反复点击重试的问题；加入生成轨迹日志便于排查。
- 2026-12-20：用户确认真实 DeepSeek API 已连续跑通多轮（生成、逐条评价、整批拒绝、反思、下一轮）。
- 2026-12-20：手机网页竖刷版实现：`--web-only` 可用于测试（无窗口服务）；日常应用启动时在桌面进程内起 Kestrel（5080–5090 自动找空闲端口）。用手机仿真（390×844）+ 真实本地服务独立副本验证：喜欢→自动下一条、不喜欢→下一条、上滑 3 次均记 0→loading→真实反思→生成第 6 轮并自动渲染。修过两处竞态：桌面/网页同时生成时第二次请求复用已有批次；另修滚动后视频不切换的 JS bug。
- 2026-12-20（新方向）：用户要求放弃依赖电脑的网页形态，改为**独立手机 APK**。已新建 `android/BiliLoopAndroid`：Java 原生宿主 + WebView/JS UI + Media3 ExoPlayer + 应用内 LoopEngine/LoopAgent/BiliClient；实现 B 站扫码登录、收藏夹冷启动、第三方 OpenAI 兼容 API / tools、全屏竖刷、喜欢/不喜欢/上滑、自动反思换波、记忆/历史/设置/账号管理。完成 Android 14 模拟器上的真实 DeepSeek + B 站端到端验证（生成→播放→喜欢→不喜欢→上滑→反思→第 2 轮→删除记忆→历史→设置测试）并构建签名 release APK。安装与详细验证见 [ANDROID-APK.md](ANDROID-APK.md)。
- 2026-12-20（v1.1）：补齐用户指出的缺口——登录后优先 DASH 高清（失败自动回退 MP4）；弹幕滚动显示 + 开关；新增 `bili_comments`、`bili_danmaku`、章节/字幕摘录、`bili_account_context(history)`；修复弹幕 XML raw-deflate 解压。v1.1 debug 在模拟器上以真实 API 生成第 1 轮并验证弹幕出现、随播放进度移动（截图见 docs/screenshots/android-danmaku.png）。
- 2026-12-20（v1.1.1，真机验证）：登录后 DASH 改用 WBI 签名的 `x/player/wbi/playurl`（旧无签名接口导致 403），并增加多 CDN 镜像 1 KB Range 探活。用户在 Xiaomi M2012K11AC / Android 13 上已登录 `ych233` 后，真机播放第 2 条 `quality=80 / 1080×1920` DASH 成功，第 3 条 720P DASH + 弹幕滚动成功；真实触摸喜欢/不喜欢/上滑完成第 1 轮 `[0,1,0,0,0]`，18 秒后自动反思并生成第 2 轮 `exploit×3 + adjacent×1 + wildcard×1`。真机截图 docs/screenshots/android-phone-danmaku.png。
- 2026-12-20（v1.1.2，弹幕流畅度）：真机反馈“弹幕好卡”。根因是 JS 只在原生每 250ms 进度回调时重算弹幕 x（约 4 次/秒）。改为 `performance.now()` 本地时钟插值 + rAF 每帧移动；新增 `onIsPlayingChanged → playing` 事件同步暂停/恢复；同屏上限 36→24、每帧最多新生成 2 条、简化阴影/描边。Redmi K40 真机 1.2s 采样 73 个 rAF 帧 / 73 次实际 transform 更新（约 61fps，21 条同屏），正式非调试 v1.1.2 覆盖安装后登录与第 2 轮数据保留、播放正常。
- 2026-12-20（v1.2.0，异步一轮预取）：用户要求“看 a 时后台推理，无缝显示 b/c”。LoopEngine 增加 `prefetch` 单轮缓存、单 worker 流水线、`pipelineEpoch` 重置隔离、崩溃恢复（`rated` 轮补反思）；看第 N 轮时预取 N+1（基于已确认的前序反馈），第 5 条反馈后若有 ready 预取立即提升并开始播放，后台 reflect N + 预取 N+2。前端 `generating` 只作后台状态，不再暂停可播放轮。真机验证：启动预取时页面可直接开始，第 4 轮预取 5 在 12.1s 后 ready；评完第 4 轮后 0.74s 切第 5 轮；后台 18s 完成第 5 轮反思+预取 6；修复并验证旧上滑惯性不会误评新轮首条，第 6 轮保持 1/5 与全 null。
- 2026-12-20（v1.3.0，下一条预加载）：用户要求同轮下一条也预加载。JS 在 `playVideo` 后调用 `BiliApp.preloadVideo(next)`；MainActivity 后台解析下一条 playUrls（WBI + DASH + 镜像探活）缓存到 `prefetchedUrls`，并用 Media3 SimpleCache(256MB LRU)+CacheDataSource/CacheWriter 缓存视频首 2.5MB/音频首 600KB。Redmi K40 真机日志：下一条 URL 就绪 → 视频缓存完成 → 音频缓存完成 → 上滑命中 `playurl preload hit`，约 0.68s 后 `videoReady`；预热和取消是 best-effort，失败不影响播放。
- 2026-12-20（v1.3.2，改票/撤回）：用户问点完不喜欢怎么撤回改成喜欢。`feedback` 允许当前未完成轮里已评条改票（旧值→新值，写 `mobile_verdict_changed` 账本）；新增 `POST /api/undo`＋`undoLastVote()`（`lastVote` 记录 round/bvid/from/to，撤回改为未评或改前值，写 `mobile_verdict_undone`）；`/api/state` 新增 `canUndo/undoBvid`。前端已评按钮不再禁用，提示可改票；顶栏新增 ↩ 撤回按钮并滑回被撤条；同轮改票不影响预取（其依赖更早记忆），最终反思用改后 verdict。真机验证：0→1 改票成功；↩ 将 [0,0,None,None,None] 撤回至 [0,None,None,None,None] 并回滚到该条，再点不喜欢恢复。
- 2026-12-20（v1.3.3，推荐理由默认隐藏）：用户要求“推荐理由隐藏 默认不打开”。卡片 `.why` 加 `hidden`，标题/UP 行右侧保留小 `推荐理由` 按钮，点击展开为 `收起理由`，再点折叠；换条/换轮重建时恢复折叠。真机截图确认默认仅显示标题/UP/时长/按钮，点击可展开、再点可收起。
- 2026-12-20（v1.4.0，本地打磨）：新增 `fun` 有趣优先配额（balanced 2/1/1/1、curious 1/1/1/2、conservative 3/1/1）；更新系统/用户提示要求 5 条不能全是知识讲解、避免同小簇近义变体、连续 0 后换方向；submit schema 与校验允许 `fun`；设置页档位文案同步。新增点画面暂停/继续，中央提示“已暂停 · 点画面继续 / 继续播放”，原生 `playing` 事件驱动状态。JVM 探针确认三档配额；Redmi K40 真机验证暂停与恢复。未推送 GitHub（用户要求）。
- 2026-12-20（v1.4.1–1.4.2，本地打磨）：添加视频底部渐变进度线（rAF 本地时钟推进）；反思提示及 normalize 加记忆硬上限 24/10/10，要求合并去重；升级 1.4.2 时检测旧预取无 fun 则作废重取，/api/state prefetch 暴露 modes。真机：v1.4.2 装后旧预取立即 generating，18.1s 后 ready 且 modes=exploit,exploit,adjacent,wildcard,fun；进度线实机可见。未推送 GitHub。
- 2026-12-20（v1.4.3–1.4.4，本地回归修复）：新增 JS `userPaused`，手动暂停后开关“我的”面板不再自动恢复播放（仅恢复面板造成的暂停）；修复 Java `onBackPressed` 对 `evaluateJavascript` 返回值的误判（JS 字符串带引号导致永远 finish），改为 boolean 返回且兼容；按返回键现在关闭面板并留存 App。真机验证：playing 帧差 54.9 → paused 4.1 → 返回后 0.00 且焦点仍在 App → 点画面恢复 65.2。
- 2026-12-20（v1.4.5，设置变更刷新预取）：`saveSettings` 对影响生成的关键配置做签名比较，变更则 `pipelineEpoch++` 取消旧任务、移除 ready/生成中的 prefetch、重新后台预取；保存相同值不失效。`/api/state` prefetch 增加 modes/titles/goal 预览。真机验证：原样保存不改预取；20→19→20 各一次，预取立即 generating 后分别 22.1s / 18.1s ready，当前第16轮不变，最终设置恢复。
- 2026-12-20（v1.4.6，多样性硬校验）：`LoopAgent.validateSubmit` 新增 `creatorCount`，同一批同一 UP 主最多 2 条（超过会返回错误让模型换候选），提示词同步；升级安装验证数据保留、第 16 轮 [0,null,null,null,null] 与含 fun 的第 17 轮预取不变。
- 2026-12-20（v1.4.7，本地打磨）：视频区域右下角增加 `已播 / 总时长` 标签，rAF 本地时钟按秒更新，暂停停住，切条重置；真机截图 0:06 / 8:25 与进度线同步、无错误日志；升级后状态保持。
- 2026-12-20（v1.4.8，记忆排序）：`Prompts.memoryBlock` 将 traits 按 strength/最近 evidenceRounds/证据数排序后取前 20（原来按数组顺序）；当前 48 条实际对比：旧前20弱18中2、近年份证据3条，新前20弱12中7强1、证据轮≥13有9条。真机安装验证状态保留。
- 2026-12-20（v1.5.0–1.5.1，最新+热点）：搜索/相关/详情补 pubdate；新增 bili_hot / bili_hot_keywords；submit 硬校验 ≥2条30天内/≥1条7天内/热门榜可用时≥1条热门；状态条目带 pubdate/isHot/source，byline 显示相对日期与热门；标题安全黑名单+prompt质量底线；旧预取缺时效元数据或含黑名单自动作废重取。v1.5.0 生成 36.2s、ages [8,1,1,0,0] 但含侮辱词标题；v1.5.1 作废重取 18.1s 后 ages [3,5,1,1,2]、hot [F,F,F,T,T]，全部合规。
- 2026-12-20（v1.6.0，历史实验报告）：借鉴 OpenBiliClaw 的证据纪律，`/api/history` 增加 probe/predictedLike；历史卡片新增可展开实验报告（方向猜对、探索命中、逐条模式/概率/猜中看走眼/想验证的 probe）；真机 Redmi K40 验证折叠摘要真实渲染（第16轮 5/5 与0/2、第15轮 4/5 与0/2）。
- 2026-12-20（v1.7.0，完整推荐策略）：被动观看信号 watchRatio/completion 注入反思；submit 必填 topic，主题疲劳公式与高疲劳硬控、prompt 疲劳表；独立 shadow 有趣度 critic；research brief/search_summary≥12字/nextQueries 记忆字段；历史报告显示 topic/watch/critic。真机：新 schema 预取 24.1 秒就绪（5 topics、critic 指出 AI 动画“重复已知”、searchSummary 完整）；实测 10 秒观看→投票记录 0.0205/instant，撤回 verdict 恢复 null，state [0,0,1,null,null]，prefetch18 ready。
- 2026-12-20（v1.7.1，二次元视觉）：新增原创猫耳小电视 SVG 吉祥物与居中星标标语；全主题粉/青/紫调色板、星星贴纸、漫画硬阴影按钮、渐变 memory summary/history 卡；真机三张截图验证首屏/主刷屏/我的；返回键关面板后状态 [0,0,1,null,null]、prefetch18 ready 不变。仅 CSS/HTML 装饰改动。
- 2026-12-20（v1.7.2，少女看板娘）：原创 360×460 透明底 SVG 少女，粉紫双马尾/呆毛/青色蝴蝶结/星发卡/渐变大眼/水手领胸结；首屏换成 img 资源、压缩留白，边缘星星 + 浮动；真机截图首屏完整，状态保持 [0,0,1,null,null]、prefetch18 ready；修复渐变 id 冲突与蝴蝶结遮眼并拉出标语间距。
- 2026-12-20（v1.7.3，2233 双人看板娘）：按用户要求用官方 22/33 图；B站文章 cv9809459 的图黑底色键去背→透明 PNG 900×1011，首屏 img + 版權小字；docs/THIRD-PARTY-2233.md 注明版权与非商业自用；真机 code25 完成，用户已推进至第18轮 [null×5]、prefetch19 ready（带 topics/critic）。
- 2026-12-20（v1.8.0，伊蕾娜 AI 同人主题）：Pollinations 生成 3 张主立绘 + Q 版；裁水印、Q 版白底去背、派生模糊背景；首屏金框 hero/头像/我的页背景/加载 Q 版/新应用图标；换灰之魔女星夜紫金主题，移除 2233 资源，更新 THIRD-PARTY-ELAINA 与版权小字。Edge 393×873 预览通过；真机安装结果见 ANDROID-APK v1.8.0。
- 2026-12-21（v1.9.0，Elaina flat redesign）：参考官方魔女之旅站/Blue Archive/Persona 5/BanG Dream/MindMarket，先写 ELAINA-FLAT-DESIGN-SYSTEM；纸底+ink+紫/天蓝/金/玫瑰 flat 色块、硬偏移影、衬线标题、首屏杂志封面、主刷屏扁平字幕牌、我的/历史/设置/加载浅色手帐；修复 flex sheet 溢出；Playwright 393×873 验证 4 tabs/field=357/docScroll=393；真机 code27 安装，四张截图，状态第21轮 [0,0,0,0,null]，prefetch22 ready。v1.8.0 未安装，v1.8.0 深色版被取代。
- 2026-12-21（v1.10.0，日漫赛璐璐 ANIME FLAT UI「星空の魔女」）：用户否定 v1.9 纸手帐“太丑、不是日漫”。本地 RTX4070 跑 Animagine XL 4.0（hf-mirror 下模型，diffusers 0.30.3+CUDA torch 2.2.1/gpu conda env 修复依赖）生成 9201/9202/9203 日漫立绘 + 9301 Q版 + 101 天空小镇 + 102 星夜屋顶；9201 原画做漫画格（白底完整，不硬抠），9203 脸裁头像，重做 elaina_icon；首屏星夜小镇+黄星爆+漫画格+白字ink描边粉影标题+竖排魔女の旅々；加载页夜镇+Q版圆角贴纸卡；我的=天空小镇 150px header+淡蓝点阵+淡紫摘要卡+白卡+sky硬影，HUD 青黄粉贴纸与硬影。精确 393x873 预览通过；真机 code28 安装，状态第22轮 [None×5]、prefetch23 ready，四张真机截图，未投票。旧纸手帐规则文档标历史；新增 ELAINA-ANIME-UI.md 与 THIRD-PARTY-ELAINA 更新。
- 2026-12-21（v1.11.0，Clean Product UI）：用户不再要求二次元，只要正常简洁美观的 App。撤掉全部主题装饰与动漫 DOM，写 BILILOOP-CLEAN-UI 规范：浅灰底/白卡/黑字/细线/唯一紫 accent/系统字体；首屏品牌图标+紫色全宽按钮；主刷屏半透明深色圆角控件；我的灰底 segmented tabs、淡紫摘要卡、白输入框细边；加载恢复单 spinner；新 BiliLoop 品牌图标（环形播放标记）换掉动漫头像；JS 文案改成正常 App 语。Playwright 精确 393×873：gateInner=423/gateBottom=648/docScroll=393；真机 code29 安装，状态第22轮 [1,0,None,None,None]，prefetch23 ready；真机 gate/feed/settings/memory/history 五张 Clean 截图；未新增投票。
- 2026-12-21（v1.12.0，粉白可爱 B 站风）：用户要“B 站类似粉白可爱 + 一点点二次元”。保留 Clean 骨架，重定义色板为 B站粉 #FB7299/深粉 #E25580/浅粉 #FFE9F0/淡粉 #FFF0F5/粉白底 #FFF8FA/白卡/深梅字；粉色 999 胶囊按钮、粉色 active/喜欢、浅粉 segmented tab、粉色 focus；品牌图标重绘粉底白环形播放。只加三处小动漫：首屏 64px 圆头像+气泡、我的 32px 头像、加载 92px Q 版。Playwright 393×873 gateInner=511/gateBottom=692/docScroll=393；真机 code30 安装，冷启动截真机首屏/feed/记忆/历史，设置加载预览；状态第23轮 [None×5]，prefetch24 generating（中途用户已从22推进到23），未新增投票；新增 BILILOOP-PINK-UI 规范。
- 2026-12-21（v1.13.0，算法 v2 核心）：新增 TasteLedger.java（evidenceGrade/facets/belief counts+candidates/trusted/parked/watch、Beta(1,9) 参考、幂等迁移和裁剪、roundStats、buildPlan）；LoopEngine 加载迁移（异常绝不走 reset）、feedback 写 grade、markRoundSubmitted 后 ensure/outcomeStats；agentSystem/User 改动态实验卡+domain/format+explore，reflectionSystem 仅叙事，reflect 不接 LLM traits，memoryBlock top8 信念；去掉 fun prefetch 校验；app.js modeNames 加 explore。真机 code31：memory 24 traits→4 条 beliefs、openQ3/tips5/nextQ4、beliefVersion2，历史23轮保留；离线 harness 40/40；通过设置模式临时切换无损失效旧 prefetch，93s 新 prefetch25 ready；round24 未动、未投票。详细实施记录在 ALGORITHM-V2-DESIGN 文末。
- 2026-12-21（v1.14.0，无缝预加载修复）：用户反馈同轮/跨轮切换不够无缝。根因：prefetch UI 不暴露首条 bvid/cid/aid；app.js 最后一条不预热下一轮首条；可播期间停止轮询导致 prefetch ready 前端不知道；requestPreload 每次 clear prefetchedUrls 与 playNative 后台读取有竞态。修复：getUiStateLocked prefetch.firstItem；app.js ensureNextRoundPrefetch 在最后一条 ready 即 preload / generating 1.5s 轮询+立即 refresh / 离开停；MainActivity 不再 clear、map≤12 prune。验证：node --check，Playwright mock 两场景（ready-now / generating→ready watcher）全部 PASS、同轮每条 preload 下一条；真机 code32 安装，round27 [0,0,null,null,null]，prefetch28 ready 且 firstItem 返回 BV1Ur1pzkEKt/cid 43954866412/aid 117685744638304。未新增投票，完整真机跨轮计时待用户自然使用。
- 2026-12-21（v1.15.0，播放器控制+评论）：用户反馈没有拖动进度条/前进后退/评论区。MainActivity 加 seekTo(ms) bridge+log；HTML/CSS `.player-controls`（−10s/▶或❚❚/+10s/range 滑条）与粉白 comment sheet；app.js updateProgressUi/seekPlayerTo/jumpPlayback、滑条 input/change、按钮事件、onNativeProgress/当前位置、评论 open/load/render/close、返回键先关评论；recordWatched 改累计连续播放增量防拖动刷 watch；LoopEngine.getComments(bvid) 按 rounds 查 aid 调 BiliClient.comments，LocalHttpServer GET /api/comments。验证：node --check；Playwright mock 拖50%→seek150000、+10/−10、暂停图标、评论3条渲染/关闭 resume 全PASS；真机 code33 安装，logcat seekTo 33481/24290/74520（dur119700），暂停截图1:15/2:00/thumb62%，评论API 13条真实评论与面板，返回关闭恢复，状态round28 [null×5] pref29 ready 无投票。截图 controls/seek-paused/comments 已存 docs。
- 2026-12-21（v1.16.0，手势优先播放器+横屏）：用户批评常驻控制条太丑，要求按优酷等主流播放器做——点中间暂停、左右/长按快进快退、横屏视频可横过来。调研 docs/PLAYER-UX-RESEARCH.md。重做 HTML：删除 `.player-controls` 常驻按钮，改为 `.player-overlay` 手势胶囊、`.player-center-state` 暂停 ▶、`.player-dock` 交互后短暂出现的滑块/时间/横屏按钮。app.js 加 pointer 状态机：中心 tap 暂停(显示 ▶+dock)/恢复(dock 2.6s 自动隐)、左右 tap ±10s、长按右 setPlaybackSpeed 3→1、长按左 pause+140ms 递减 seek→resume、水平拖动 preview→seek、竖直滚动不截获；fixed 50% 居中反馈；dock 只在手势结束后显示，竖直拖动立即隐藏。MainActivity：onVideoSizeChanged→notifyJs videoSize；setPlaybackSpeed/enterLandscape/exitLandscape bridge；setRequestedOrientation(SENSOR_LANDSCAPE)+沉浸式；onConfigurationChanged/onWindowFocusChanged 重施；configChanges 已有 orientation 不重建。app.js videoSize 仅横屏显示「横屏」，返回先退出；暂停旋转/退出恢复 ▶+dock。验证：Playwright test-gesture-player.py 全 PASS（含竖直拖拽不截获）；node check/build 成功；真机 code34 logcat videoSize 1920x1080，paused/resumed、seek 23106/13414、speed3.0→1.0、长按左 33926→…→29306→resumed、横滑96727、landscapeFullscreen on/off、横屏内 resumed；另真机从 stage 上拖100px页面移动→拖回原位 snap 同条、状态不变。手势测试期间 round28 [1,None×4] pref ready；之后用户自己点了第2条不喜欢，最终 [1,0,None,None,None]；本人未新增投票。截图 docs/screenshots/*v1160* 已存。
- 2026-12-21（v1.16.1，轮次过渡 loading）：用户反馈下一轮仍转圈。定位：最后一票时 prefetch 仍 generating，`advancePipelineLocked` 因 generating 直接 return；prefetchOnly 完成会再推进，所以非死锁，而是整轮生成尚未完成时前端立即盖 loading，且 1600ms 轮询造成尾延迟。修复：applyState complete 分支 800ms 宽限 + 250ms 轮询，宽限内 ready 不显示 loading；loadingShownForRound 防重复；error 重置；ensurePolling 可设间隔。可观测性：reflectAndPrefetch 开始时即写 prefetch generating/phase/startedAt，reflect 完写 reflectMs，生成完写 generateMs/finishedAt；prefetchOnly 同步；getUiState 暴露 phase/startedAt/finishedAt/reflectMs/generateMs。验证：test-round-loading 两场景 PASS（宽限内 ready 不闪、超宽限显示后隐藏）；旧 preload/gesture mock 回归 PASS；node check/build 成功 v1.16.1 hash e594...；**手机全程 offline，未安装/未真机验证**。

## 7. 已验证的构建/运行

- Release 构建命令（见 `scripts/build.ps1`）：`dotnet build BiliDesk.sln -c Release` → 0 warnings / 0 errors。
- 测试：`dotnet run --project BiliLoop.Tests/BiliLoop.Tests.csproj -c Release` → `ALL PASS (10)`。
- 运行：`scripts/run-dev.ps1 -Loop`（本地 .dotnet 存在时自动设置环境变量；可用 `-DataDir` 重定向数据目录）。
- 真实 API 配置：设置页 Base URL / API Key / Model（OpenAI 兼容 `/chat/completions`）；未提供真实 key 时可用 `.tools/mock_llm_server.py` 做界面/闭环测试。

## 8. 已知限制 / 下一轮

- **搜索等待**：当前提交本轮后才开始下一轮 Agent 搜索；PRD 里的“观看时后台预热、下批常秒出”尚未实现。
- **存储**：MVP 使用本地 JSON + JSONL（非 SQLite）；API Key 存在本机 `loop-settings.json` 明文文件（不进日志/导出），尚未接 Windows Credential Manager/DPAPI。不要分享设置文件。
- **记忆检索**：MVP 是结构化画像 + 最近两轮 + 关键字/二元组检索；未接向量库、独立图数据库。
- **账号上下文**：只读工具支持 `favorites`（收藏夹）、`history`（观看历史）和 `watch_later`（稍后再看），需在设置页登录 B 站；未接关注 UP/首页推荐。
- **评价补充**：一键评价、原因标签、自由文本、最佳/最差数据层都可用；当前 UI 支持当场补标签/文本与历史页事后补文本（历史页未提供标签编辑）；每次提交后有反思；补原因后的再次反思不会立刻自动触发，但在下一轮生成时原始反馈已进入上下文。
- **视觉/行为**：未接封面/关键帧视觉理解、评论弹幕的 UI 展示和播放完播进度自动采集（点击“观看”只标 `IsPlayed`，消费状态在评分时为 partial/not_started）。
- **UI**：已改为纯模式并加上封面；仍是默认 WPF Tab 样式 + 本地卡片，功能可用但视觉与交互细节还可打磨；尚无自动 UI 测试，仅手工/脚本冒烟。基座普通页面代码仍在仓库里（被隐藏、不加载），不是彻底裁剪的瘦身版本。
- **手机网页版**：真机和 iOS/Android 实机还未由用户验证；视频用 B 站官方嵌入 iframe，手机首次需点一次“开始刷”才开启自动播放；横屏视频居中加模糊背景，不是抖音原生竖屏拼接；有官方播放器自带的“进入哔哩哔哩”提示条。手机端不要求原因/标签/最佳最差；只记录 verdict 与 `source`（button_like/button_dislike/swipe）。手机与桌面共用同一服务状态；桌面窗口被重新激活时会自动同步批次，但建议主用手机、桌面保持服务运行。
- **移动端网络**：仅局域网 HTTP + 配对 token，未做 HTTPS/公网云部署/正式账号系统；手机地址依赖电脑 IP，电脑换网络后设置页地址会变；手机打不开先检查 Windows 防火墙专用网络放行。
