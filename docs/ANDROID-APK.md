# BiliLoop Android APK · 独立手机版

> 版本 **1.3.3** · 包名 `com.bililoop.app` · minSdk 26（Android 8.0+）· targetSdk 34  
> 交付 APK：`dist/BiliLoop-1.3.3.apk`
> SHA256：`316343c5a337624896ae2f20b8d876e10c7e132d360ecc45bdb80a65e5d2abf6`

![BiliLoop Android 全屏竖刷](screenshots/android-feed.png)

<sub>[v1.3.3：推荐理由默认折叠](screenshots/android-phone-v133-collapsed.png) · [v1.3.2：撤回上一票](screenshots/android-phone-v132-undo.png) · [v1.3.0：预加载命中后的下一条](screenshots/android-phone-v130-swipe.png) · [v1.2.0：预取就绪时进入第 6 轮](screenshots/android-phone-v120-round6.png) · [后台预取时的首屏](screenshots/android-phone-v120-gate.png) · [真机：弹幕+高清 v1.1.2](screenshots/android-phone-danmaku-v112.png) · [v1.1.1 真机](screenshots/android-phone-danmaku.png) · [第 2 轮](screenshots/android-phone-round2.png) · [模拟器：弹幕](screenshots/android-danmaku.png) · [首屏/接入模型](screenshots/android-gate.png) · [我的 · 记忆](screenshots/android-memory.png) · [我的 · 设置](screenshots/android-settings.png) · [B 站扫码登录](screenshots/android-login.png)</sub>

这是一版**不需要电脑、不需要局域网服务器**的独立 Android App。推荐引擎、B 站访问、长期记忆和界面全部在手机里运行。

## v1.3.3 更新（推荐理由默认隐藏）

- 卡片上的“为什么推：…”默认完全折叠，不再占据标题与按钮之间的空间。
- 标题下方保留一个小 `推荐理由` 按钮；点开显示理由、按钮变 `收起理由`，再点恢复折叠。没有 `why` 的旧条目会自动隐藏按钮。
- 切换下一条或新一轮会重新建立卡片，自动回到默认隐藏状态；不影响标题、UP 主、时长、喜欢/不喜欢或改票。
- 真机验证（Redmi K40）：默认进入第 11 轮后端只显示标题/UP/时长/按钮和 `推荐理由`，理由不可见；点击后理由出现且按钮变 `收起理由`，再点击恢复折叠（[默认截图](screenshots/android-phone-v133-collapsed.png)）。

## v1.3.2 更新（撤回上一票 / 改票）

- 同轮里已评过的视频不再锁按钮：**滑回上一条，直接点另一个按钮就能改票**（如不喜欢→喜欢）；当前选择保持高亮，另一个按钮仍可点，提示显示“已记录：不喜欢 · 点♥可改成喜欢”。
- 顶栏新增 **↩ 撤回上一票** 按钮：调用 `POST /api/undo`，把当前轮最近一次记录恢复成上一状态（首次投票→未评；改票→改前值），并滑回那一条重新选择。
- `/api/state` 新增 `canUndo`、`undoBvid`；后端保存 `lastVote`（round/bvid/from/to），撤回账本事件 `mobile_verdict_undone`。
- 撤回/改票只允许当前**未完成**的轮；最后一票提交后该轮立即进入无缝换轮，后台已开始按最终 verdict 反思/预取，所以已提交的旧轮不能再回改（保证异步流水线一致）。
- 同轮改票不会改变预取顺序或触发重新生成：预取本来只依赖更早的已提交反馈；最终反思读取的是改动后的实时 verdict。
- 真机验证：第 9 轮一条 不喜欢(0)→喜欢(1)→不喜欢(0) 改票成功；顶栏 ↩ 把第 10 轮最近一票从已评撤回为未评（`[0,0,None,None,None] → [0,None,None,None,None]`），页面滑回该条并提示重新选择；再次点不喜欢后恢复原状态。

## v1.3.0 更新（同一轮的下一条视频预加载）

- 每条视频开始播放时，JS 立即把下一条的 `bvid/cid` 交给原生 `BiliApp.preloadVideo(...)`。
- 原生在独立后台线程提前完成下一条的 `playUrls`（WBI 签名、DASH 选流、CDN 镜像探活），把结果按 `bvid|cid` 缓存；上滑到它时 `playNative()` 直接命中，不再现场解析地址。
- 同时用 Media3 `SimpleCache`（256MB LRU）+ `CacheDataSource/CacheWriter` 预取该条 **视频前 2.5MB + 音频前 600KB**；播放通过同一缓存数据源读取，首段直接从缓存起播，缺失部分照常从网络续读。
- 预加载是 best-effort：取消旧任务、失败只记日志，不影响正常播放；`FLAG_IGNORE_CACHE_ON_ERROR` 保证缓存异常时回退网络。缓存保存在 App 私有 `cache/media-cache`，不会上传。
- 只预加载“当前轮的下一待评条”；不会提前播放/评分，也不会把下一条移出队列。跨轮首条暂不预加载（下一轮整批已在更早的后台预取阶段生成，进入新一轮时再按需解析）。
- 真机日志（Redmi K40）：第 6 轮第 1 条播放时，下一条 `BV1NgwuzsE6B` 的 `preload urls ready`（DASH）→ `preload video buffered`（2.5MB）→ `preload audio buffered`（600KB）→ `preload buffers done` 全部在约 3.4 秒内完成；上滑后日志命中 `playurl preload hit bvid=BV1NgwuzsE6B`，约 **0.68 秒**后 `videoReady`，无需再等 WBI/镜像探活；随后下一条 `BV1k8CXzyEme` 也开始自动预加载。

## v1.2.0 更新（异步一轮预取）

之前第 5 条评完要停在 loading 等反思+下一轮生成。现在是**一轮流水线**：

- 看第 N 轮时，后台已经按此前反馈预取第 N+1 轮（`state.prefetch`，保存在本机，重启可续）。
- 第 N 轮第 5 条提交后，若预取就绪：当前轮立即标记为 `rated`，第 N+1 轮直接进入播放；不再盖 loading、不再暂停。
- 与此同时后台才反思第 N 轮（更新长期记忆/历史），并预取第 N+2 轮，供下一次无缝切换。
- 单 worker 串行执行；用 `pipelineEpoch` 让“重置实验”可以丢弃正在跑的旧结果。预取失败不会打断当前轮；若第 5 条评完时下一波还没好/失败，才回退到旧的等待并重新生成。
- 首次建立反馈（第 1 轮）仍需等一次第 2 轮生成；从第 2 轮起进入流水线，之后没有评分后的生成等待。
- 修复无缝切换带来的新问题：旧上滑惯性可能把新一轮第 1 条误记为 0；新轮构建时临时锁滚动并屏蔽旧滚动事件，确保新一轮从 1/5 开始。
- API 新增 `prefetch`：`{number,status,error}`（`generating / ready / failed`）；`generating` 现在可能只是后台在预取，不再意味着要暂停当前轮。

## v1.1.2 更新（弹幕流畅度）

- 原因：弹幕坐标原来只在原生层每 250ms 上报一次播放进度时更新，等于每秒只动 4 次。
- 修复：JS 用 `performance.now()` 在两次原生进度回调间做本地时间插值，`requestAnimationFrame` 每帧更新位置；播放/暂停通过 `onIsPlayingChanged → playing` 事件同步。
- 负载优化：同屏弹幕上限 36→24，每帧最多新生成 2 条；去重阴影和文字描边，保留单层可读阴影。
- 真机实测（Redmi K40）：1.2 秒采样 **73 个 rAF 帧、73 次实际 transform 变化（约 61fps）**，同时 21 条弹幕在屏；播放仍为高清 DASH。之前同一测量会只有约 5 次位置变化/秒。
- 详情与历史工具等其余 v1.1.1 功能不变。

## v1.1.1 更新（补齐 B 站能力）

- **高清**：已登录时请求 B 站 **WBI 签名的 playurl** 拿 DASH（H.264 + 独立 AAC，qn=80，账号有权限时可到 1080P/60fps）；对候选 CDN 镜像做 1 KB Range 探活，选可用镜像；全部不可达才自动改用 HTML5 progressive MP4，不会卡死。
- **弹幕**：视频画面顶部实时滚动显示 B 站弹幕（按播放进度同步）；顶栏“弹”按钮可开关。弹幕接口的 DEFLATE 压缩已处理。
- **新 Agent 工具**：
  - `bili_comments`：读热门评论（只读，最多 20 条）；
  - `bili_danmaku`：抽样弹幕（用于理解观众即时反应）；
  - `bili_video_detail`：新增 **章节**（`view_points`）和 **字幕摘录**（WBI player info + subtitle JSON；B 站要求登录后才能看到 CC 字幕）；
  - `bili_account_context(kind=history)`：登录后的只读**观看历史**，与 `favorites` 一样不进入最终推荐池。
- 已登录与不登录的差别：不登录时可搜索/播放/记忆；登录后可读收藏夹+历史、字幕摘录和更高清晰度。
- 直接覆盖安装 v1.3.3 即可（相同包名/签名，versionCode 9），不会丢设置、B 站登录、轮次或记忆。

## 安装

1. 把 `BiliLoop-1.3.3.apk` 发到 Android 手机（Android 8.0 及以上）。
2. 在手机上点开 APK，允许“安装未知应用”后安装。
3. 打开 **BiliLoop**。

首次打开不会要求登录或注册 App 账号。

## 第一次使用（建议顺序）

1. 首屏会提示“还差一步：接入模型”。点 **去设置 API**（或 `我的` 顶部按钮）。
2. **建议先登录 B 站**：点 `账号` → `生成登录二维码` → 用哔哩哔哩手机客户端扫码并在手机上确认。
   - 登录只读：用于收藏夹/观看历史、字幕、弹幕与可用的更高视频清晰度；不会点赞、评论或改账号。
   - 不登录也能搜索、推荐、播放和保存记忆。
3. 切到 `设置`，填写：
   - **Base URL**：第三方 OpenAI 兼容接口，例：`https://api.deepseek.com/v1`
   - **API Key**、**模型名**（如 `deepseek-chat`）
   - 可选：最长分钟、探索档位、联网搜索、额外口味、排除题材。
4. 点 **测试模型连接**（应显示“连接成功”），再点 **保存设置**。
5. 回到首屏，点 **开始刷**。
6. 之后一屏一条视频：
   - 视频自动播放（原生 ExoPlayer，不走抖音/网页套壳的 iframe）。
   - 点 `喜欢` 或 `不喜欢` 后自动切下一条。
   - **上滑** = 不喜欢，也可切下一条；下滑可以回看。
   - 每条都会立即保存；第 5 条结束后自动反思长期记忆、生成下一波，并自动展示第 1 条。

> 想从收藏夹重新冷启动：先在 `账号` 登录，然后在 `设置` 底部点 `重置实验（保留设置和登录）`。它会清空轮次、历史和长期记忆，保留 API 设置和 B 站登录，并自动重新生成第一批。

## 功能

### 刷视频

- 原生 APK 内的全屏竖刷（WebView 的 scroll-snap 竖屏流，一屏一条）。
- 只保留 `喜欢 / 不喜欢`；上滑自动记 0（`source=swipe`）；不要求原因、标签、最佳/最差或“提交本轮”。
- `BiliClient.playUrls` 获取 B 站 HTML5 progressive MP4，交给 Media3 ExoPlayer 播放；无 B 站 iframe 广告条；手机无需跳转 B 站 App。
- 网络错误会直接显示可重试提示；旧视频播放会立刻停止，不会串音。

### 推荐 Agent（手机内运行）

- 5 条一波；第 1 轮 5 条 `probe`；后续按 `平衡 3+1+1 / 保守 4+1 / 好奇 2+2+1`。
- 真实 B 站搜索候选 → 逐条 `bili_video_detail` 核验 → `submit_batch` 严格校验（恰好 5 条、不重复、必须已详情、真实时长、模式名额）。
- 工具：`bili_search`、`bili_related`、`bili_video_detail`、`web_search`（Bing RSS）、`memory_search`、`bili_account_context(favorites)`。
- 第 1 轮已登录时先读收藏夹（最多 30 条）做口味种子，并要求 Agent 不直接推荐收藏夹旧条目。
- 第 5 条后自动用云端模型反思并写入长期记忆，再根据新一轮记忆搜索下一波。
- 工具轮次上限 20、调用上限 70，并带收敛提醒。模型/接口异常会写入手机会话账本，界面显示可重试。

### 我的

顶栏的 **我的** 打开全屏面板，有四个标签：

| 标签 | 内容 |
|---|---|
| 记忆 | 本轮学到的总结、“还不确定”、偏好（范围/强度/证据轮次）、未决问题、搜索经验、近期情境；支持删除单条、刷新、清空全部记忆。 |
| 历史 | 已提交轮次、日期、每轮目标、5 条喜欢/不喜欢结果、这一轮学到的总结。 |
| 设置 | 第三方模型 Base URL / API Key / 模型名；单条最长分钟；探索档位；联网搜索开关；额外口味；排除题材；保存、测试连接、重置实验。 |
| 账号 | B 站扫码登录（App 内生成二维码并轮询）、登录状态、退出登录；说明只读范围。 |

### 本地持久化

数据全部在 App 私有目录（`files/BiliLoop/`）：

- `state.json`：设置、当前待评批次、历史轮次、长期记忆、B 站账号状态；
- `ledger.jsonl`：生成/评价/反思/登录等事件轨迹；
- `bili-cookies.json`：B 站登录 Cookie。

API Key 存在应用私有文件中，不进日志；目前未接 Android Keystore 加密（仅应用沙盒保护）。

## 在电脑上验证过什么

测试环境：Windows 11 + Android SDK 34 + Pixel 6 AVD（1080×2400，Android 14），APK 的 debug 版通过 adb/CDP 自动化驱动，release 版通过真实触摸验证。

已经完成：

1. Gradle Release 构建成功并签名（APK Signature Scheme v2，`apksigner verify` 通过）。
2. 真机同级的 Android 14 模拟器安装、启动、WebView UI 首屏渲染正常。
3. **真实 DeepSeek API + 真实 B 站 API 的完整第一轮**：
   - App 内生成真实 5 条视频（probe 模式均衡）；
   - ExoPlayer 成功加载并播放第 1 条；
   - 点 `喜欢` → 自动切到第 2 条并播放；点 `不喜欢` → 自动切到第 3 条并播放；
   - **真实 adb 上滑手势** → 第 3 条记 `0` 并切到第 4 条；继续上滑第 4、5 条；第 5 条后出现 loading；
   - App 内自动反思，生成第 2 轮（5 条，`exploit×3 + adjacent×1 + wildcard×1`）；页面自动显示第 2 轮第 1 条；
   - `state` 中第 1 轮 verdict 为 `[1,0,0,0,0]`，对应 `button_like`、`button_dislike` 和三次 `swipe`。
4. 记忆页真实渲染第 1 轮反思（5 条偏好/4 条未决/3 条搜索经验），并验证了删除单条记忆后数量从 5→4。
5. 历史页显示第 1 轮 5 条结果与学到内容；设置页“测试模型连接”显示“连接成功”。
6. 账号页生成 B 站登录二维码、轮询并显示“等待扫码”正常。
7. App 重启后轮次、记忆、Cookie 保留。
8. Android 14 的 release APK 通过真实触摸：启动 → 重新检查 → 开始刷 → 原生视频播放。  
9. **v1.1 增量验证**（debug + 真实 B 站接口）：
   - 用真实 DeepSeek + B 站 API 生成第 1 轮 5 条（含 probe 配额）；
   - `/api/danmaku` 对第 4 条返回 10 KB 压缩弹幕数据并解码成功，页面同时出现多条弹幕、随播放进度从右向左移动（[截图](screenshots/android-danmaku.png)）；
   - 无弹幕视频返回空数组不报错；顶栏“弹”开关已实现（本次自动化验证覆盖了弹幕显示与移动，开关按钮未单独点击验证）；
   - 评论接口（真实请求返回 3 条热门评论）、章节/字幕 WBI player 接口（返回 code=0，匿名时 `need_login_subtitle=true`）、观看历史接口字段结构已按桌面 BiliDesk 的成熟实现核对；
   - Release 通过 Gradle 构建、lintVitalRelease、v2 签名校验。
10. **真机验证（Xiaomi M2012K11AC / Redmi K40，Android 13，1080×2400）**：
    - 用户已登录 B 站（已登录），覆盖安装 v1.1.1 后登录态、API 设置、第 1 轮待评项全部保留；
    - 真机 `/api/playurl`：第 2 条返回 `source=dash, quality=80, height=1080, audio=true`；第 3 条（DASH 主镜像 403）经镜像探活后返回 `source=dash, quality=64, height=720`；
    - 真机上第 2 条 **1080P DASH 实际播放成功**，第 3 条 **720P DASH + 弹幕滚动**实际显示（[真机截图](screenshots/android-phone-danmaku.png)）；
    - 真实触摸：`喜欢` → 自动下一条；`不喜欢` → 自动下一条；adb 上滑 ×2 → 两条均记为 0 → 自动反思并生成第 2 轮（`exploit×3 + adjacent×1 + wildcard×1`，用时约 18 秒）；第 1 轮 verdict `[0,1,0,0,0]`；
    - 第 1 轮记忆反思 4 条偏好/4 条未决/3 条搜索经验；历史接口返回第 1 轮 `[0,1,0,0,0]`；
    - 自动进入第 2 轮，真机自动显示第 2 轮第 1 条（《普通人如何理解和想象4维空间？》）并带弹幕播放（[第 2 轮截图](screenshots/android-phone-round2.png)）。
11. **v1.1.2 弹幕流畅度验证**：在同一台 Redmi K40 上用临时开启 WebView 调试的 release 签名测试包（测试后已换回正式非调试包）采样，第 2 轮第 1 条在 21 条弹幕同屏时 1.2 秒内 73 个 rAF 帧、73 次实际 `transform` 更新（约 61fps）；正式非调试包覆盖安装后登录态/第 2 轮保留，弹幕播放正常。
12. **v1.2.0 异步流水线真机验证（同一台 Redmi K40）**：
    - 覆盖安装后 App 启动即开始后台预取第 5 轮（`generating=true, prefetch.status=generating`），但页面直接显示“开始刷”，没有 loading（[截图](screenshots/android-phone-v120-gate.png)）；12 秒后预取变 `ready`，第 4 轮仍是待评、没有被覆盖。
    - 真实上滑评完第 4 轮，第 5 轮在最后一次反馈后约 **0.74 秒**切到屏幕；同时 `generating=true` 在后台反思第 4 轮并预取第 6 轮。
    - 第 5 轮播放期间，后台约 18 秒完成第 5 轮反思与第 6 轮预取；历史出现第 5 轮、记忆更新，第 6 轮保持全部未评且预取 7 已就绪。第 6 轮截图见上（1/5 正常显示）。
    - 测试中发现并修复“旧上滑惯性误评新轮首条”，修复后第 6 轮首条 `verdict` 保持 `null`。
13. **v1.3.0 下一条预加载真机验证**：App 每次进入一条视频都会通过 `BiliApp.preloadVideo` 预取同轮下一条。日志确认先完成下一条的 URL/DASH 镜像解析，再写入视频 2.5MB 与音频 600KB 缓存；上滑后 `playurl preload hit`，约 0.68 秒后 `videoReady`。第 6 轮第 2 条播放时第 1 条正确记为 0，第 3 条开始后台预取。
14. **v1.3.2 撤回/改票真机验证**：同轮已评条可反向改票（实测 0→1 成功且自动进入下一条）；顶栏 ↩ 通过 `/api/undo` 将最近一票清回未评并滑回该条，再用原选项重评恢复；不改变其他已评项、预取状态与本轮顺序。
15. **v1.3.3 推荐理由折叠真机验证**：默认卡片无“为什么推”段落，仅有 `推荐理由` 按钮；点击后理由出现且按钮变 `收起理由`，再点恢复折叠。

未能在没有你的手机的情况下验证：

- 使用你的 B 站 App **实际扫码确认**的那一下（二维码生成和轮询请求已验证，需要你拿手机扫）；
- 你在真实移动网络下的速度、不同 Android 厂商后台限制和屏幕比例。

## 已知限制

- 登录能力：`账号 → 生成登录二维码` 会展示真实 B 站二维码并轮询；成功 Cookie 捕获/用户名读取走 B 站 passport/nav 接口。如果登录后遇到风控或 Cookie 失效，重新生成二维码即可。
- Agent 工具：搜索、相关视频、详情（含章节和字幕摘录）、评论、弹幕、联网搜索、记忆检索、收藏夹/观看历史、提交校验。没有做“评论/弹幕生成/发弹幕”等写操作。
- 视频流：登录后优先 DASH 高清（实测 1080P 60fps/720P，实际档位由账号/视频/可用镜像决定）；镜像全部不可达时回退 HTML5 MP4（通常 480P/720P）。没有手动清晰度菜单。B 站接口/CDN 变动时可能无法解析播放地址，会显示可重试错误。
- 字幕/章节依赖 B 站 `x/player/wbi/v2` 响应；字幕通常需要登录，部分视频本身无字幕/无章节。观看历史/收藏夹同样依赖账号登录态。
- 弹幕仅在登录或匿名可访问时展示，按播放进度同步；同屏最多保留 24 条、每帧最多新生成 2 条；这是渲染层的性能上限，不是 B 站有限制。
- 首轮生成和每波后续生成需要几十秒到几分钟（DeepSeek + B 站搜索）；不做后台预热。
- 不公开云部署、无 App 账号系统/多用户，所有数据仅本机；不做 iOS。
- 没有离线缓存/下载视频。
- 流水线是“一轮滞后预取”：第 N+1 轮基于第 N 轮之前已经确认并写入记忆的反馈生成，不读取尚未完成的第 N 轮；这样用户永远不用等生成，但换轮后的口味适配会晚一轮。第 1 轮结束后的首次第 2 轮生成仍有一次等待，从第 2 轮起无生成等待。
- 下一条预加载只缓存首段（视频 2.5MB + 音频 600KB）和已解析 URL；若首段不足或缓存被系统清理，ExoPlayer 会正常从网络续读；缓存总量上限 256MB，最久未用自动淘汰。只预加载同轮下一待评条，不预加载跨轮首条。
- 改票/撤回仅限当前未完成的轮；一轮在第五票后已经无缝换轮并开始后台反思，不支持回溯修改历史轮（否则要作废并重算当前预取与记忆）。

## 代码与重新构建

项目：`android/BiliLoopAndroid/`（Java 17、Android Gradle Plugin 8.5.2、Media3 ExoPlayer 1.4.1、ZXing core 3.5.3）。

```powershell
cd <repo>\bili-rec
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build-android.ps1
```

构建脚本会使用 `.android` 下的本地 JDK17 / Gradle 8.7 / Android SDK，并把签名后的 APK 复制到 `dist/BiliLoop-1.3.3.apk`。

主要文件：

```text
android/BiliLoopAndroid/app/src/main/java/com/bililoop/app/
  MainActivity.java        WebView + ExoPlayer 原生播放器 + Activity 生命周期
  LocalHttpServer.java     仅 127.0.0.1 的内部 HTTP 服务（静态页 + JSON API）
  LoopEngine.java          状态、线程、生成队列、反馈、记忆、历史、登录
  LoopAgent.java           LLM 工具循环、submit_batch 校验、反思解析
  BiliClient.java          B 站搜索/详情/相关/播放流/收藏夹/扫码登录/Cookie
  OpenAiClient.java        OpenAI 兼容 Chat Completions + tools
  Prompts.java             系统提示词、记忆块、反思提示词
  WebSearch.java           Bing RSS 联网搜索
android/BiliLoopAndroid/app/src/main/assets/BiliLoopWeb/
  index.html / style.css / app.js   手机 UI：竖刷流 + 我的（记忆/历史/设置/账号）
```

发布签名密钥与口令在 `android/BiliLoopAndroid/keys/` 与 `keystore.properties`（本地文件）；后续升级必须用同一签名密钥，否则 Android 会拒绝覆盖安装。请妥善保存。

旧的桌面端手机网页版（需要电脑常驻）仍保留在仓库里供参考，但**不是**本次交付的手机形态，也无需再启动它。
