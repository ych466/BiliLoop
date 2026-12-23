# BiliLoop Android APK · 独立手机版

> 版本 **1.24.0（versionCode 61）** · 包名 `com.bililoop.app` · minSdk 26（Android 8.0+）· targetSdk 34
> 交付 APK：`BiliLoop-1.24.0.apk`（GitHub Release v1.24.0）
> SHA256：`3609017644e62e38467c13d96b02ca0e2c4a8f7e00fb691e88e198d16971a176`

![BiliLoop Android 全屏竖刷（v1.12.0 粉白主刷屏）](screenshots/android-phone-v1120-pink-feed.png)

<sub>[v1.12.0：粉白首屏](screenshots/android-phone-v1120-pink-gate.png) · [v1.12.0：粉白主刷屏](screenshots/android-phone-v1120-pink-feed.png) · [v1.12.0：粉白记忆](screenshots/android-phone-v1120-pink-memory.png) · [v1.12.0：粉白历史](screenshots/android-phone-v1120-pink-history.png) · [v1.12.0：设置预览](screenshots/android-v1120-pink-settings-preview.png) · [v1.12.0：加载预览](screenshots/android-v1120-pink-loading-preview.png) · [v1.12.0：粉色品牌图标](screenshots/brand-icon-v1120.png) · [v1.11.0：Clean 首屏](screenshots/android-phone-v1110-clean-gate.png) · [v1.11.0：Clean 主刷屏](screenshots/android-phone-v1110-clean-feed.png) · [v1.11.0：Clean 设置](screenshots/android-phone-v1110-clean-settings.png) · [v1.11.0：Clean 记忆](screenshots/android-phone-v1110-clean-memory.png) · [v1.11.0：Clean 历史](screenshots/android-phone-v1110-clean-history.png) · [v1.11.0：加载预览](screenshots/android-v1110-clean-loading-preview.png) · [v1.11.0：品牌图标](screenshots/brand-icon-v1110.png) · [v1.10.0：日漫旧稿](screenshots/android-phone-v1100-anime-gate.png) · [v1.9.0：纸质旧稿](screenshots/android-phone-v190-flat-gate.png) · [v1.7.3：B 站 2233 看板娘](screenshots/android-phone-v173-2233-gate.png) · [v1.7.2：二次元少女看板娘](screenshots/android-phone-v172-girl-gate.png) · [v1.7.1：二次元首屏](screenshots/android-phone-v171-gate.png) · [v1.4.7：播放时间标签](screenshots/android-phone-v147-time.png) · [v1.4.1：视频进度线](screenshots/android-phone-v141-progress.png) · [v1.4.0：点画面暂停](screenshots/android-phone-v140-pause.png) · [v1.3.3：推荐理由默认折叠](screenshots/android-phone-v133-collapsed.png) · [v1.3.2：撤回上一票](screenshots/android-phone-v132-undo.png) · [v1.3.0：预加载命中后的下一条](screenshots/android-phone-v130-swipe.png) · [v1.2.0：预取就绪时进入第 6 轮](screenshots/android-phone-v120-round6.png) · [后台预取时的首屏](screenshots/android-phone-v120-gate.png) · [真机：弹幕+高清 v1.1.2](screenshots/android-phone-danmaku-v112.png) · [v1.1.1 真机](screenshots/android-phone-danmaku.png) · [第 2 轮](screenshots/android-phone-round2.png) · [模拟器：弹幕](screenshots/android-danmaku.png) · [首屏/接入模型](screenshots/android-gate.png) · [我的 · 记忆](screenshots/android-memory.png) · [我的 · 设置](screenshots/android-settings.png) · [B 站扫码登录](screenshots/android-login.png)</sub>

这是一版**不需要电脑、不需要局域网服务器**的独立 Android App。推荐引擎、B 站访问、长期记忆和界面全部在手机里运行。






## v1.24.0 更新（正式发包：MethodScript 签名安全版）

- 内容与 1.23.1 安全加固一致，作为 **1.24.0 正式发包版**（versionCode 61）。
- MethodScript 离线 RSA-3072 签名 + 最小权限、双层验签、未签名/篡改回退 base。
- 本次只发布云端（APK/GitHub/app_releases latest=1.24.0）；手机 1.23.1(60) 自动检测到 v1.24.0(61)（设置→检查更新显示发现新版本/下载新版本按钮）。
- APK：7,817,942 B；SHA256：`3609017644e62e38467c13d96b02ca0e2c4a8f7e00fb691e88e198d16971a176`；clean/assembleRelease 成功、v2 签名通过。

## v1.23.1 更新（MethodScript 离线签名 + 权限校验）

- **离线 RSA-3072 签名**：服务端发布时纯 Python 验签；客户端 `MethodScriptSecurity` 在 apply 与执行前验签；只执行签名覆盖的 `strategy id/version/methodId/permissions/timeoutMs/script SHA`。未签名/篡改 → 不应用/回退 base。
- **最小权限**：`plan.read / state.read / settings.read / favorites.read / llm.chat / tools.bili / tools.web / tools.memory / tools.account`，宿主逐调用校验；新增 `methodscript.signed.v1` 能力，旧 1.23.0 客户端不参与签名试验。
- 签名工具：`control-server/tools/sign_methodscript.py`；私钥离线，public repo 不含私钥。
- 体积：1.23.1 APK 7,817,942 B（+3,700 B 相对 1.23.0）。
- 实测：服务端 14 组 PASS；JVM 验签 6/6 + 运行时 13/13；真机签名策略生成 round11 成功、篡改 script 保留旧签名被拦截回退 base。详见 docs/TEST-REPORT-1.23.1.md。

## v1.23.0 更新（MethodScript 方法运行时 + 回滚）

- 客户端内置 Rhino 沙箱：`bililoop.methodscript/v1` 支持服务端下发同步 JS 方法脚本；`ctx.llm` / `ctx.tool` / `ctx.plan` / `ctx.state` / `ctx.favorites` / `ctx.trace`，返回 submit_batch 同构对象，仍走原有硬校验。
- 服务端 `validate_strategy_payload` 增加方法脚本校验（能力/大小/params/timeout），health `0.5.0`；`requiredCapabilities` 必须含 `strategy-script.v1`。
- 安全：ClassShutter 全禁 Java 访问；指令数观察器超时强杀；LLM/工具调用预算（默认 24/70）；超时/异常/校验失败当轮自动回退 base。
- 回滚备份：首次进入实验臂前保存 `experiment_base_snapshot.json`（上下文 bundle）；设置新增「回滚到 base 方法」；`/api/experiment/rollback` 恢复快照+baseline settings、停止参与并清队列。
- 体积：1.23.0 APK 7,814,242 B（1.22.4: 7,238,869 B，+575,373 B / +7.9%）。
- 验证：Rhino JVM 测试通过（ctx 调用/JSON/超时/Java 禁止）；Gradle assembleRelease + v2 签名通过；control-server 全测通过。

## v1.22.4 更新（当前 Agent 策略匿名 ID）

- 客户端 `/api/experiment/status` 新增 `strategyAnonId`（`ag_` + 策略 payloadHash 前 8 位）；同时不再向客户端界面下发 `strategyLabel` / `strategyId`。
- Agent 页顶部与「设置 → Agent 改进计划」显示当前生效策略的匿名 ID；盲测期间不展示策略名称。相同策略内容的匿名 ID 相同（如当前 base：`ag_6c7db259`）。
- 当前生效策略从 `activeAssignment` 或 `activeDefault` 读取；等待安全边界的新策略会带 `pendingStrategyAnonId`。
- 实机（1.22.4/58）：`assignment:null`、`strategySource:"default"`、`strategyAnonId:"ag_6c7db259"`；status 确认不含 `strategyLabel`/`strategyId`。

## v1.22.3 更新（启动检查更新 + 不再提醒 + 离线兜底）

- 设置新增第 6 组 **检查更新**：显示当前版本，可手动检查；发现新版可点「下载更新」用系统浏览器打开 APK（不会自动下载/安装）。
- 每次启动自动检查一次；发现新版弹窗提示。弹窗可勾选 **不再提醒** 关闭启动提醒，之后可在「设置 → 检查更新」重新开启。
- 更新检查失败（控制面关闭 / 断网）时静默跳过并进入 12 小时冷却；不阻塞启动、不弹报错；手动检查仍可用。
- A/B 控制面不可用时实验冻结在本地最后状态（保留上次分组 / 默认策略；指标进入本地待发队列并退避），不影响推荐和其他功能。
- 服务端 v0.4.0：`GET /v1/app/update`、`GET/PUT/DELETE /v1/admin/app-releases`、`GET /downloads/<filename>.apk`；`/health` scope 新增 `app-update`。
- 验证：control-server 全部测试通过（新增更新登记/检查/APK 下载安全用例）；Gradle assembleRelease 成功；APK Signature v2 通过；`BiliLoop-1.22.3.apk` 已上传 GitHub Release。

## v1.16.1 更新（轮次过渡 loading 修复 + prefetch 时序可观测性）

- 用户反馈“异步加载还是不对劲，下一轮还是会转圈”。代码诊断：`/api/feedback` 最后一票返回时如果 prefetch 仍 `generating`，`advancePipelineLocked()` 因 `if (generating) return` 不会 promote；`prefetchOnly` 完成后会重新推进并 promote，所以不是死锁，而是**下一轮整轮生成尚未完成**时前端立刻盖了全屏 loading。旧实现还最多等 1600ms 轮询才看到“已 ready”。
- **前端**：`applyState` 遇到 `round.isComplete` 时不再立刻 `setLoading`：给 **800ms 宽限**，期间以 **250ms** 轮询 `/api/state`；若 prefetch 在宽限内完成/promote，新轮直接出现，不显示 loading；只有仍 complete 超过 800ms 才显示原 loading，之后每 250ms 轮询，新轮到立刻 `hideLoading()+buildRound`。新增 `loadingShownForRound` 防止重复显示/错误覆盖；error 分支重置。`ensurePolling(intervalMs)` 改为可切换间隔，stop 时清 `pollIntervalMs`。`setLoading` 取消未触发的 grace timer。
- **后端可观测性**（不改生成逻辑/内容）：`reflectAndPrefetch` 一开始就把 `prefetch` 写成 `{status:"generating", phase:"reflecting", startedAt}`，reflect 完成写 `phase:"generating", reflectMs`，生成完成写 `finishedAt, reflectMs, generateMs, phase:"done"`；失败写 `phase:"failed"`。`prefetchOnly` 路径同步写 phase/generateMs。`/api/state.prefetch` 新增 `phase, startedAt, finishedAt, reflectMs, generateMs`。这样下次连机可区分“reflect 慢/生成慢/ready 后前端慢”。
- **验证**：`node --check`；Playwright `test-round-loading.py` 通过——ready on 2nd state poll（宽限内）loading 全程不出现；ready on 6th poll（超宽限）loading 出现且新轮到达后隐藏并 build 新轮；旧 `test-preload.py` / `test-gesture-player.py` 回归全 PASS；构建成功。**真机验证待手机上线**（本轮 adb 全程 offline，未安装/未实测，不声称已验证）。

## v1.16.0 更新（播放器重做为手势优先 + 横屏全屏）

- 用户批评 v1.15“把 −10s/▶/+10s/进度条直接摆在画面上，不像正常播放器”，并要求先调研优酷：点中间暂停、点左右/长按快进快退、横屏视频可横过来播放。调研记录：[PLAYER-UX-RESEARCH.md](PLAYER-UX-RESEARCH.md)。
- **调研结论**：优酷 v11.0.60/v11.0.67 更新日志有“长按快退可在全屏播放-更多面板开启”“长按倍速可自定义”；体验文章写长按画面 3×、松手回原速；左右分区（左退右进）的公开明确描述是腾讯视频，优酷旧版为任意位置快进 3×。本版按用户要求用左右分区，但沿用优酷式 3×/松手恢复。
- **删除常驻 UI**：slide 模板不再有 `.player-controls` 的 −10s/❚❚/+10s 常驻按钮和常驻进度条；正常播放时画面干净（`docs/screenshots/android-phone-v1160-clean.png`）。
- **手势状态机**（`app.js`，pointerdown/move/up/cancel + `touch-action: pan-y`，不拦竖直 feed 滑动）：
  - 中心 tap（stage 35%–65%）→ `togglePlayback`：暂停显示居中大 ▶ + dock；再 tap 恢复；播放中 dock 2.6 秒自动隐藏；
  - 左/右 tap → ±10 秒 seek，短暂居中胶囊 `« 后退10秒` / `» 快进10秒 · 目标时间`；
  - 长按右（360ms）→ `BiliApp.setPlaybackSpeed('3')` 真 3× 快进，松手 `'1'` 恢复；暂停中长按会临时预览后回暂停；
  - 长按左 → 暂停 + 每 140ms 按 3× 回退 `seekTo`（约 3 秒内容/秒），松手恢复原播放状态；居中胶囊实时显示 `« 3× 快退中 · 0:30`；
  - 水平拖动 → 居中预览目标时间，松手 seek（不改原生播放状态）；dock 滑块仍可拖，改完 seek；
  - 手势反馈/中央 ▶ 用 `position: fixed; top:50%` 锚在屏幕中心（PlayerView 全屏 fit 的几何中心），不再压在视频上边缘；
  - 反馈停留位置：手势胶囊居中，未使用常驻按钮。
- **横屏全屏**：`MainActivity.Player.Listener.onVideoSizeChanged(VideoSize)` 换算旋转后通知 JS `videoSize "WxH"`；只有 `w>h` 才在临时 dock 显示「横屏」按钮（竖屏视频隐藏）。点击后 `BiliApp.enterLandscape` → `setRequestedOrientation(SENSOR_LANDSCAPE)` + 沉浸式隐藏系统栏；CSS `html.landscape-player` 隐藏 topbar/meta/actions，只保留当前 slide 的 root `.stage/.video-shell` 铺满。返回键由 JS `onAndroidBack` 先 `exitLandscape`（`landscapeMode` → false），不退出 App、不重建 WebView、不重置当前视频。横屏/退出后若为暂停态会恢复中央 ▶ 与 dock；播放态退出保持干净。截图：[landscape paused](screenshots/android-phone-v1160-landscape-paused.png) · [landscape clean](screenshots/android-phone-v1160-landscape-clean.png)。
- **保留** v1.15 评论面板/评论 API、v1.14 预加载修复、watch 累计（seek 不刷观看证据；长按快退期间的陈旧 progress 被忽略）。`setPlaybackSpeed`/`enterLandscape`/`exitLandscape` 都为 native bridge。
- **验证**：Playwright mock（`test-gesture-player.py`）全部 PASS：初始 dock 隐藏；中心 pause/resume + dock 2.6s 自动隐藏；左右 tap ±10s；长按右 3×→1×；长按左递减 seek→resume；水平拖动 preview→seek；dock slider→150000；横屏按钮只在 1920×1080 显示且 enter/exit；竖屏 1080×1920 隐藏；评论关闭 resume。`node --check`/build 成功。
  - 真机 code34（Redmi K40）：`videoSize 1920x1080 bvid=BV1PC4H6qEcN`，初始干净；中心 tap `paused bvid=...`，居中 ▶ + dock（0:08/2:51、`横屏`）；恢复 `resumed`；右 tap `seekTo 23106 dur169966`，左 tap `13414`；长按右 `playbackSpeed rate=3.0`→松手 `rate=1.0`；长按左 `paused`→seek `33926→33506→…→29306`→`resumed`；横滑松手 `seekTo 96727`（1:36）；横屏 `landscapeFullscreen on`，横屏内点中心 `resumed`，返回 `landscapeFullscreen off` 回竖屏；手势测试期间状态 round28 `[1,None,None,None,None]`、prefetch ready。另做安全竖直滚动验证：在 stage 上拖 100px 页面整体上移、拖回原位松手 snap 回同一条、状态未变，证明 `touch-action: pan-y` 保留 feed 上滑，不误触 dislike；竖直拖动时立即隐藏 dock/提示避免闪动。随后用户自己对第2条点了不喜欢，最终安装后状态 `[1,0,None,None,None]`、prefetch ready（自动进入第3条 BV1FNUxz1Eh6 横屏播放），我的手势测试未新增投票。

## v1.15.0 更新（播放器拖动进度条 + 前进后退 + 评论区）

- 用户反馈“播放器拖动进度条、前进后退啥的都没有，评论区也没有”。这版补齐：**可拖动进度条、−10s/+10s、播放/暂停按钮、评论入口和评论底部面板**。
- **原生 seek 桥接**：`MainActivity.PlayerBridge.seekTo(ms)` 调 ExoPlayer `player.seekTo`（0..duration clamp），UI 线程执行，并写 `seekTo bvid=... pos=... dur=...` 日志；前端 JS 用当前进度 + delta 调它。
- **播放器 UI**：slide 模板新增 `.player-controls`：`−10s / 粉色圆形 ▶或❚❚ / +10s` 三个半透明深色圆按钮、24px 高的可拖动 range 进度条（粉色填充白 thumb）；时间标签在右上显示 `当前/总长`。`html.native.video-ready .player-controls` 才显示，避免加载态遮挡。
- **进度同步**：`onNativeProgress` 更新当前 ms，`danmakuFrame` 每帧 `updateProgressUi` 更新 slider value/`--progress` 和时间；拖动（input）时暂停 UI 回写只预览目标时间，change 时 `seekPlayerTo(ms)` 真正 seek，同时重置弹幕时钟/下一弹幕位置；点击 `−10s/+10s` 直接 `seekPlayerTo(currentPositionMs + delta)`，中央按钮复用 `togglePlayback` 并随 playing 事件切 ▶/❚❚。
- **观看信号防作弊**：`recordWatched` 从“最大播放位置”改为“连续播放增量累计（delta≤2000ms）”，seek 的大跳不累计；`watchedSecFor` 返回真实累计观看秒数，避免拖到片尾把 watchRatio 刷满。
- **评论后端**：新增 `LoopEngine.getComments(bvid, limit)`——按 bvid 从最近 rounds 的 item 找 aid（不信任 JS 传来的大整数），调 `BiliClient.comments()`（B 站 `x/v2/reply`，top-level 前 20）；`LocalHttpServer` 新增 `GET /api/comments?bvid=&limit=20`。
- **评论区 UI**：slide byline 行新增「评论」按钮；点击打开底部 `#commentSheet`（白底粉白 header、关闭/点遮罩/返回键关闭、自动暂停并在关闭后恢复）；`loadComments` 请求真实接口，有加载/空/失败重试状态；每条显示首字圆头像、昵称、点赞数和正文（textContent 防注入）；`commentVideoTitle` 显示当前视频标题，列表显示“评论 · 显示前 N 条”。
- **真机验证**：最终 code33 安装成功。真实视频 `BV1Ur1pzkEKt`（119.7s）：
  - 点 `+10s` → logcat `seekTo pos=33481 dur=119700`；点 `−10s` → `pos=24290`；
  - 从约 20% 拖到 62% → `seekTo pos=74520`；暂停态截图时间 1:15/2:00、thumb 62%、中央 ▶；再点恢复播放；
  - 点评论 → `/api/comments?bvid=BV1Ur1pzkEKt` 200，返回 13 条真实评论（昵称/正文/likes），面板正常显示；返回键关闭评论后视频恢复；状态第28轮 `[null×5]`、prefetch29 ready，无投票。
  - Playwright mock：真实 app.js/HTML/CSS + mock BiliApp/API——拖到 50% 发 `seekTo('150000')` 且时间 2:30/5:00；progress=120000 +10s→130000、−10s→120000；播放/暂停图标；评论请求返回3条并渲染、关闭后 resume——全部 PASS。`node --check` 通过。截图：[controls](screenshots/android-phone-v1150-player-controls.png) · [seek paused](screenshots/android-phone-v1150-seek-paused.png) · [comments](screenshots/android-phone-v1150-comments.png)。

## v1.14.0 更新（无缝切换：跨轮首条预热 + 预加载竞态修复）

- 用户反馈“下一个视频/下一轮切换不够无缝，怀疑预加载不完整”。定位到三个实际问题：
  1. `state.prefetch` 只暴露 modes/titles/topics/ages/hot/critic，**不暴露下一轮首条的 bvid/cid/aid**，前端无法 preload；
  2. `activateSlide` 只预热 `items[index+1]`，第5条时没有 next，**不预热下一轮首条**；可播期间 `stopPolling()`，prefetch 变 ready 时前端也不知道；
  3. `MainActivity.requestPreload` 每次请求新预加载都会 `prefetchedUrls.clear()`；`playNative` 在后台线程读取 prefetched URL，若下一条预热在读取前开始，会清掉当前视频的 URL→错过 hit→重解析 URL，造成额外停顿（同轮也可能出现）。
- **修复**：
  - `LoopEngine.getUiStateLocked` 的 prefetch 对象新增 `firstItem`（仅首条：bvid/cid/aid/title/durationSec），status ready 时前端可预热；不改生成/校验逻辑。
  - `app.js` 新增 `ensureNextRoundPrefetch`：只有当前是最后一条时，若 prefetch ready → 调 `BiliApp.preloadVideo(firstItem)`；若 generating/尚未创建 → 立即 `refresh()` 一次 + 每 1.5s 本地状态轮询，ready 即预热；离开最后一条/开始新轮/loading 时 `stopNextRoundWatch()`，key 去重不重复请求。
  - `MainActivity.requestPreload` 删除 `prefetchedUrls.clear()`，改为 map 最多保留 12 个 key，超出时清理非当前 key；`playNative` 的 hit 不再被下一条预热抢清。
  - 同轮下一条预热维持：视频 2.5MB + 音频 600KB 首段写入 Media3 SimpleCache，URL 命中复用；跨轮首条使用同一机制。
- **验证**：
  - `node --check app.js` 通过；构建成功。
  - Playwright 用真实 app.js/HTML/CSS + mock `BiliApp`/`/api/state`/`/api/feedback`，从第1条滑到第5条：两条路径都 PASS——① prefetch 已 ready：激活第5条立即 `preloadVideo(NEXT26_0,9001,8001)`；② prefetch generating → watcher 轮询 ready 后自动 `preloadVideo(NEXT26_0,9001,8001)`。同时验证每条激活都 preload 下一条。
  - 真机安装 v1.14.0 code32 成功；第27轮 `[0,0,null,null,null]`，prefetch28 从 generating → ready，`/api/state.prefetch.firstItem` 返回 `BV1Ur1pzkEKt / cid 43954866412 / aid 117685744638304 / 120s`。**未投票**，所以完整的真机跨轮计时留给用户自然刷完一轮后观察；真实 app.js 行为已由 mock 覆盖。当前真机生成结果与旧历史保留。
  - 已知剩余：如果 LLM 生成本身在用户看完一轮前没 ready，仍会等 loading（生成延迟不是预热能解决）；此次解决的是 prefetch 已 ready 时跨轮首条的预热/URL 复用与 ready 通知，以及 URL-map 竞态。

## v1.13.0 更新（算法 v2 · 证据账本 → 信念 → 动态预算 → 记忆 v2）

- 按 [ALGORITHM-V2-DESIGN.md](ALGORITHM-V2-DESIGN.md) 落地核心。新增 `TasteLedger.java`（纯 org.json、不调 LLM、可离线测）：evidenceGrade（strong_pos / weak_pos / conflict_pos / strong_neg / instant_neg / swipe_neg / unknown_neg / pending）、facets（domain 9 规范值、format 11 规范值、topic 兼容旧）、belief 计数/状态/幂等回填/裁剪。
- **信念状态由代码计数**：trusted（strongPos≥2 且 >strongNeg）；candidate（1 强正且不输于强负，或 2 弱正且 posWeight≥negWeight*0.5）；parked（trials≥3 且 posWeight<negWeight，或末尾连续 2 个强负以上）；其余 watch。权重：strong_pos 1.0 / weak_pos .35 / conflict_pos .15 / strong_neg .8 / instant_neg .35 / swipe_neg .25 / unknown_neg .2。`posteriorLike=(1+posWeight)/(10+posWeight+negWeight)` 仅参考。**不再让 LLM 输出 strength/traits。**
- **反馈**：`LoopEngine.feedback` 在 watch 更新/新投票/改票时写 `evidenceGrade`；ledger 只在 round 提交时按 `appliedRounds` 幂等更新。`outcomeStats` 记录 likes/strongLikes/conflictPos/strongNeg/instantNeg/swipeNeg/watchCoverage/predictionBrier。
- **记忆迁移（真机实测）**：旧 24 条长 traits → **4 条 code belief 视图**（候选「算法与骑手」1强正/2次、暂停「规则沙盒」3次、watch 惊悚短片/日本制造造假）；openQuestions 3、searchTips 5、nextQueries 4；`beliefVersion=2`。旧 narrative 保留、旧历史 23 轮都在；`memory.traits` 是 top≤8 派生视图（statement 含次数/状态，scope=领域/形式/主题·阶段，附 status/trials/strongPos/weakPos/posteriorLike/nextTest/evidenceRounds）。旧 LLM traits 不再注入 prompt。
- **Prompt v2**：`agentSystem/agentUser` 改用动态实验卡（主问题 Q、focusBeliefId、modeSlots）并要求 domain/format 规范值；`explore` 加入 schema enum，wildcard/fun 从新预算消失（仍兼容旧历史显示）；`reflectionSystem` 只能输出 learned/uncertain/openQuestions≤3/searchTips≤5/nextQueries≤4，不能写 traits/状态/计数；`memoryBlock` 变“长期信念账本”，展示 top8 与状态/次数/下一步；app.js 增加 `explore:'探索'`。
- **动态模式预算**：round1=5 probe；之后 explore=conservative1 / balanced2 / curious3，exploit 仅当有 trusted（conservative≤3 / balanced≤2 / curious=1，且≤trusted 数），adjacent=剩余（至少1，必要时借1）；不再强制 fun/wildcard；prefetch 失效校验不再要求 fun（保留 freshness/topic/blocked title）。
- **验证**：离线 JVM harness **40/40 通过**（证据分级、Beta 后验、trusted/candidate/watch、迁移裁剪、幂等、三档预算、prompt 契约）；`.tools/v2test/` 不打包。真机 **versionCode 31** 安装成功，迁移/历史保留；临时 explorationMode balanced→curious→balanced 仅使旧 prefetch25 失效，新代码用新 prompt 在 **93 秒**生成 `prefetch25=ready`、无 error，最终 mode 恢复 balanced、round24 未动、未新增投票。**尚未做**：critic rubric 五维评分/校准、changedFacet 对比权重、长期校准看板（继续 shadow）。

## v1.12.0 更新（粉白可爱 · B 站式配色 + 一点点二次元）

- 用户要求：**“风格和 b 站类似的粉白可爱风格适当有一点点二次元形象就行。”** 在 v1.11 Clean Product UI 的干净骨架上升级为 B 站粉白：B 站粉 `#FB7299`、深粉字 `#E25580`、浅粉面 `#FFE9F0`、淡粉提示 `#FFF0F5`、粉白底 `#FFF8FA`、白卡、深梅字 `#28212A`、淡粉细线。规范见 [BILILOOP-PINK-UI.md](BILILOOP-PINK-UI.md)。
- **少量二次元 = 只三处**：首屏 64px 圆形伊蕾娜头像（白圈粉环）+ 白底粉边小气泡「今天想看点什么？✦」；「我的」标题旁 32px 小圆头像；加载页 92px 圆角 Q 版贴纸。没有动漫背景、漫画格、竖排日文、硬描边 HUD、大 Q 版或星爆。
- **首屏**：浅粉白顶部渐变 → 头像气泡 → 粉色 BiliLoop 品牌图标+字标 → 淡粉标签「为你的口味，找到下一段好看」→ 黑色 44px 标题/灰说明 → **粉色全宽 999px 胶囊 `开始刷 →`** → 灰 hint → 深粉文字「设置 API / 账号」→ 灰底「本地运行 · 推荐与记忆只保存在这台手机」。
- **主刷屏**：`弹` active/喜欢按钮/品牌图标用 B 站粉；dislike 半透明深色、白标题、白细进度、灰黑时间 chip；无彩条/硬边/发光。**我的/历史/设置**：粉白底、白卡淡粉边、浅粉 tab 条、active 白底+粉字、完成按钮浅粉底深粉字；输入 focus 粉色 ring；记忆摘要淡粉卡；模式 chip 低饱和。加载 = Q 版小贴纸 + 粉色 spinner。
- **品牌图标**：`elaina_icon.png`（Manifest 旧文件名沿用）内容换成**粉色渐变圆角方块 + 白色环形播放标记**；`web/brand-icon.png` 256px favicon/`.brand-dot`。小头像 `/elaina-avatar.png`，加载 Q 版 `/elaina-anime-chibi.png`。`index.html` 加 `.gate-cute` 和 `.loading-cute`，`theme-color #FFF8FA`，`style.css?v=19`；CSS 末尾 `v1.12.0 — 粉白可爱 · Bilibili-like pink & white` 覆盖层。
- **验证**：Playwright 精确 393×873 DPR2.75：`docScroll=393`、`gateInner=511`、`gateBottom=692`（居中一屏）、`sheet=393/bodyScroll=393`、头像 naturalWidth=320、Q版 naturalWidth=500、spinner display=block、sheet-title::before display=block。真机 Redmi K40/A13 **versionCode 30 安装成功**；真机截图首屏/主刷屏（第23轮 1/5）/我的记忆/历史；设置/加载为精确预览。当前第23轮 `[未评×5]`，prefetch24 generating（冷启动重启后开始）；未由我新增投票。APK 约 6.52 MB。
- 截图：[粉白首屏](screenshots/android-phone-v1120-pink-gate.png) · [粉白主刷屏](screenshots/android-phone-v1120-pink-feed.png) · [粉白记忆](screenshots/android-phone-v1120-pink-memory.png) · [粉白历史](screenshots/android-phone-v1120-pink-history.png) · [设置预览](screenshots/android-v1120-pink-settings-preview.png) · [加载预览](screenshots/android-v1120-pink-loading-preview.png) · [粉色品牌图标](screenshots/brand-icon-v1120.png)

## v1.11.0 更新（Clean Product UI · 正常简洁的 App）

> **已被 v1.12.0 替代（历史）**：用户最后要求 B 站式粉白可爱 + 一点点二次元；Clean UI 的中性色/粉色升级见 BILILOOP-PINK-UI。以下保留 Clean 版记录。

- 用户最后反馈：**“也不要求什么二次元了，就以一个正常的简洁美观的 app 来设计吧。”** 前面 v1.8 星夜、v1.9 纸手帐、v1.10 日漫 HUD 都是在换皮肤；这一版把主题化装饰全部撤掉，按主流内容 App 的产品设计重做。规范见 [BILILOOP-CLEAN-UI.md](BILILOOP-CLEAN-UI.md)。
- **纯净画布**：`#F7F7F9` 浅灰底 / 白表面 / `#17181C` 黑文字 / `#6D6D7B` 灰说明 / `#E7E7ED` 细分隔线 / **唯一 accent `#6C5CE7` 紫**；系统字体、正常字重、没有描边字/硬影/星爆/漫画/纸纹/点阵/动漫背景。
- **首屏**：品牌图标 + BiliLoop 26px → 淡紫小标签「为你的口味，找到下一段好看」→ 44px 黑色大标题「一条一条刷。」→ 灰色两行说明 → 全宽紫色 15px 圆角 `开始刷 →`（轻阴影）→ 灰 hint → 紫色文字「设置 API / 账号」→ 「本地运行 · 推荐与记忆只保存在这台手机」。一屏居中、留白充足。
- **主刷屏**：白字 + 半透明深色圆角控件（Shorts 式）。撤销/弹幕/我的是 36px 深色半透明；计数/时间小 chip；进度=白色细线；标题=白 650、下方灰元数据；推荐理由=深色小按钮；喜欢=紫色实心+白心、 不喜欢=半透明深底；弹幕激活=紫色。没有硬边、彩色外描边、渐变按钮。
- **我的/历史/设置/账号**：浅灰页面、黑色 28px 标题、淡紫“完成”；4 等分**灰底分段 tab**（active 白底轻阴影）；记忆提醒/摘要卡=很淡紫 `#F4F2FF` + 细边，普通内容白卡+细边；输入框白底细边、focus 3px 淡紫 ring；主按钮紫、次按钮灰、危险淡红；历史实验块浅灰、模式 chip 低饱和。
- **加载/错误**：恢复 34px 紫色 spinner（此前隐藏）；浅灰底、黑色标题、灰色说明；错误隐藏 spinner，显示紫色重试按钮。
- **新品牌图标**：`res/drawable/elaina_icon.png`（旧文件名仍被 Manifest 引用）**内容换成紫色圆角方块 + 白色环形箭头/播放标记**；`web/brand-icon.png` 用于 favicon 和 `.brand-dot`。首屏 HTML 删除动漫 `gate-mascot`/`gate-vertical`/`loading-chibi`，文案正常化；JS `gateHint` 改成「点击开始后自动播放，可随时暂停或跳过。」
- **验证**：Playwright + Edge 精确 393×873 DPR2.75：`docScroll=393`、`gateInner=423px`、`gateBottom=648px`、`sheet=393/bodyScroll=393`、spinner `display:block`；真机 Redmi K40/A13 **versionCode 29 安装成功**，真机截图门/主刷屏/设置/记忆/历史；当前状态第22轮 `[1,0,未评,未评,未评]`（用户已评前两条），prefetch23 ready；我只点开始/设置/记忆/历史/返回，**未投票、未改数据**。APK 约 6.52 MB。
- 截图：[Clean 首屏](screenshots/android-phone-v1110-clean-gate.png) · [Clean 主刷屏](screenshots/android-phone-v1110-clean-feed.png) · [Clean 设置](screenshots/android-phone-v1110-clean-settings.png) · [Clean 记忆](screenshots/android-phone-v1110-clean-memory.png) · [Clean 历史](screenshots/android-phone-v1110-clean-history.png) · [加载预览](screenshots/android-v1110-clean-loading-preview.png) · [品牌图标](screenshots/brand-icon-v1110.png)。旧主题图/v1.8-v1.10 素材仍在 assets 但当前 HTML/CSS 已不渲染。

## v1.10.0 更新（日漫赛璐璐 · ANIME FLAT UI「星空の魔女」）

> **已被 v1.11.0 替代（历史）**：用户不再要求二次元，要求正常简洁的 App；以下保留记录。

- 用户反馈“我要日漫风的你这个太丑了”：v1.9 的纸手帐 + 衬线 + 半写实 AI 图方向被彻底否定。**这次先换真正的日漫图，再做日漫 UI**；旧纸质规则稿作废（[ELAINA-FLAT-DESIGN-SYSTEM.md](ELAINA-FLAT-DESIGN-SYSTEM.md) 已标历史），当前规范 [ELAINA-ANIME-UI.md](ELAINA-ANIME-UI.md)。
- **真日漫出图**：改用本地 RTX 4070 跑 [Cagliostro Lab / Animagine XL 4.0](https://huggingface.co/cagliostrolab/animagine-xl-4.0)（SDXL 日系动漫微调，OpenRAIL++），不再用 Pollinations/Sana 的半写实图做主视觉。832×1216，28 steps，CFG5，Euler a；赛璐璐平涂、粗线稿、大眼；提示词/候选在 `.tools/elaina2`，未上传用户数据。生图说明见 [THIRD-PARTY-ELAINA.md](THIRD-PARTY-ELAINA.md)。
- **新素材**：`elaina-anime-panel.jpg`（候选 9201 白底原画，保留成漫画格）、`elaina-avatar.png`（9203 脸裁，覆盖旧头像）、`elaina-anime-night.jpg`（星夜屋顶背景，seed102）、`elaina-anime-sky.jpg`（白天小镇，seed101）、`elaina-anime-chibi.png`（Q 版 9301，淡紫贴纸底）、`elaina_icon.png`（天空蓝圆角底 + 双层描边的新日漫图标）。
- **首屏=动画 key visual**：星夜小镇全屏 + 黄色 16 角星爆 + 270px 伊蕾娜赛璐璐漫画格（3px ink 边 + 8px 硬影 + -1.3°）；竖排日文「魔女の旅々」；黄底粉影 ribbon、白粗 BiliLoop、白字+ink 描边+桃粉硬影大标题、亮黄大按钮+粉影；版权小字仍在，两行不溢出。
- **主刷屏=日漫手游 HUD**：`弹` 天蓝、`1/5` 黄底粉影、`我的` 白底天蓝影、undo 黄；时间 ink 底黄字；推荐理由白底黄影+粉星；喜欢=桃粉白心+黄硬影、不喜欢=天蓝 ink 字；渐变只保留视频可读性遮罩。
- **我的=天空小镇 header + 淡蓝点阵底**：150px 斜切白天小镇、白描边大“我的”、active tab 黄底+粉影；淡紫摘要卡+天蓝硬影；白圆角输入+ink 边+蓝硬影；历史白卡+sky 影；模式标签 flat 淡紫/天蓝/淡黄/淡绿。**不再用纸纹、衬线、墨绿手帐风。**
- **加载**：星夜屋顶暗遮罩 + 204px Q 版伊蕾娜圆角贴纸（白/ink 框+黄硬影浮动）+ 黄粉影标题；不显示 spinner。
- **验证**：Playwright 精确 393×873（DPR2.75）：`docScroll=393`、`gateInner=745px`、`gateBottom=761px`（一屏内）、设置 `sheet=393/bodyScroll=393` 无溢出；`node --check` 通过。真机 Redmi K40 / Android13，**versionCode 28 安装成功**：首屏/主刷屏/我的记忆/历史 4 张截图；当前第22轮 `[null×5]`、prefetch23 ready；安装回到首屏，点开始刷后验证，未投票、未改记忆。
- 截图：[首屏](screenshots/android-phone-v1100-anime-gate.png) · [主刷屏](screenshots/android-phone-v1100-anime-feed.png) · [记忆](screenshots/android-phone-v1100-anime-sheet.png) · [历史](screenshots/android-phone-v1100-anime-history.png) · [设置预览](screenshots/android-v1100-anime-settings-preview.png) · [加载预览](screenshots/android-v1100-anime-loading-preview.png) · [候选日漫立绘](screenshots/elaina-animagine-candidates.png)。APK 约 6.69 MB（新增日漫赛璐璐图 + 背景）。旧 v1.8/v1.9 素材仍在 assets 但未被当前 CSS/HTML 引用。

## v1.9.0 更新（扁平设计系统 · 灰之魔女旅行手帐）

> **已被 v1.10.0 替代（历史）**：用户评价这套纸手帐“太丑、不是日漫”；以下仅保留记录与复盘，当前界面是 v1.10 日漫赛璐璐 HUD。

- 反馈“深色渐变 AI 立绘不 flat、不像二次元 UI”，所以这次**停止叠光晕**，先写设计规范再重做整套 chrome。规范见 [ELAINA-FLAT-DESIGN-SYSTEM.md](ELAINA-FLAT-DESIGN-SYSTEM.md)；参考：官方《魔女之旅》站的象牙纸底 + 藏青字 + 紫标签 + 细线框 + 衬线大标题、Blue Archive/Persona 5 的几何色块与切纸感、BanG Dream 的低噪底、MindMarket flat editorial 的“靠面颜色分层、不用投影抬卡片”。
- **设计令牌**：Paper `#f6efe2`/`#fffaf1`、Ink `#1b2554`、Wisteria soft `#dcd3f1`、Sky `#63bfe3`/`#cae8f3`、Moon gold `#e4b656`/`#f7dfac`、Rose `#df8ca7`。页面同时最多 4 个主色；渐变不再用于卡片/按钮/标题/背景图（只在视频底可读性遮罩保留黑线性过渡）。
- **Flat 2.0 规则**：色块 + 2px ink 边 + 实心偏移影（`4px 4px 0` / `7px 7px 0`），无 glow、无 blur 卡片、无渐变主按钮。主按钮纯藏青 + 金硬影；小标签/按钮 4–8px 小圆角，不用全药丸。
- **首屏变纸质旅行手帐**：奶油细网格纸底；淡紫斜切大色块 + 天蓝圆（纯 CSS 几何）；伊蕾娜 AI 主视觉裁片放进 2px 墨线相片卡 + 硬影 + 轻微 -1.5°；金底 `ASHEN WITCH · ELAINA` 标签、金色星屑；藏青衬线 BiliLoop 字标与大标题；藏青“开始刷 →”纯色按钮；底部两行版权小字不溢出。
- **主刷屏变扁平字幕牌**：顶部头像圆、金色 undo、天蓝“弹”、纸白轮次/我的标签；进度线纯金；时间标签纸底墨线；`推荐理由` 为纸白小方块；喜欢 = Rose 实色 + 纸白描边 + 深色硬影、不喜欢 = Deep Navy + 纸白描边；不再用渐变/发光。
- **我的/历史/设置/加载全部改浅色手帐**：22px 纸网格；选中 tab=藏青实底+纸白字（不再是下划线）；摘要卡=实心淡紫面+墨线+硬影；输入=白纸底 2px 墨线；历史卡=白纸面+墨线+硬影；模式标签用 flat 淡紫/淡蓝/淡金/淡绿；加载页=纸底+Q 版伊蕾娜浮动贴纸+藏青衬线标题；加载 spinner 隐藏（end-slide 仍保留）。
- **真机验收（Redmi K40 / Android 13，code 27）**：
  - 首屏真机截图 [android-phone-v190-flat-gate.png](screenshots/android-phone-v190-flat-gate.png)；开始刷后主刷屏 [android-phone-v190-flat-feed.png](screenshots/android-phone-v190-flat-feed.png)；我的记忆 [android-phone-v190-flat-sheet.png](screenshots/android-phone-v190-flat-sheet.png)；历史 [android-phone-v190-flat-history.png](screenshots/android-phone-v190-flat-history.png)。
  - 当前状态：第 21 轮 `[0,0,0,0,未评]`，预取 22 ready。此前发现用户已从第18轮刷到第20轮；本轮安装只回到首屏，按开始刷继续到第21轮第5条。
  - 设置/加载截图是 Playwright 精确 393×873 CSS 视口（DPR 2.75）的静态预览：[设置](screenshots/android-v190-flat-settings-preview.png)、[加载](screenshots/android-v190-flat-loading-preview.png)。用 DOM box 实测 `sheet=393 / inner=393 / field=357 / tabs=393 / 4个 tab / docScroll=393`，无横向溢出。（此前 Edge CLI `--window-size=393` 实测 innerWidth 478 导致假裁切，已改用 Playwright set_viewport。）
- **修复**：`.sheet-inner { min-width:0 }`、`.sheet{overflow:hidden}`、`.sheet-body{overflow-x:hidden;min-width:0}`、`.field/select max-width:100%`，长 select 不再撑破设置页；`.sheet` 的浅色子元素逐一重写色值避免白字白底/白字纸底。
- 旧 v1.8.0 的暗色星夜版**没有真机安装**（USB 离线直到次日），只留作历史与素材来源；素材仍是 A/C 主视觉、头像、Q 版、图标，仅重排颜色与 CSS。v1.8.0 的 `elaina-gate-bg.jpg` / `elaina-sheet-bg.jpg` 不再是页面背景；实测 APK 约 4.69 MB。

## v1.8.0 更新（伊蕾娜 · 灰之魔女星夜主题）

> **本版为未交付的中间稿**：完成编译与 Edge 预览后手机 USB 离线，未安装；次日直接迭代为 v1.9.0 扁平手帐并真机验收。以下保留素材/生图/版权记录。

- 全面替换 v1.7.3 的 2233 官方图，改用用户指定的 **《魔女之旅》伊蕾娜** AI 同人素材。`mascot-2233.png` 和 `mascot-girl.svg` 均已从资源目录删除。
- AI 生图：通过 Pollinations.ai 公共图像端点，提示词指定 Elaina、灰紫长卷发、黑魔女帽、白衬衫/紫领结/蓝宝石、黑披风、星夜；**未上传用户照片、记忆或 B 站账号数据**。候选与 prompt 在 `bili-rec/.tools/elaina/`。
- 素材组：
  - `elaina-hero.jpg`（665×850）主视觉：候选 A，裁掉底部水印条 + 金色圆角画框 + 紫色光晕；
  - `elaina-avatar.png`（320×320）：候选 A 的头像裁切，用于顶栏/BiliLogo 头像、我的页标题头像、favicon；
  - `elaina-gate-bg.jpg` / `elaina-sheet-bg.jpg`：由候选 C/A 模糊压暗派生的夜场背景；
  - `elaina-chibi.png`（477×480 透明）：Q 版伊蕾娜，白底亮度连通域去背 + 羽化，用于加载页浮动贴纸；
  - `res/drawable/elaina_icon.png`（432×432）：头像圆角 + 金边，Manifest `icon` / `roundIcon` 已切到新图标。
- 整体换肤：原 B 站粉青紫改为 **灰之魔女星夜**——深靛夜空 + 紫罗兰 + 月光金。首屏金边伊蕾娜立绘卡、星屑点阵、模糊夜行背景；主刷屏紫金“喜欢”、深靛“不喜欢”、金/紫/蓝进度线；我的页背景、头像标题、深紫金边卡片；加载页换成 Q 版伊蕾娜。
- 预算：新增素材约 0.8 MB，APK 大小约 4.69 MB（应用图标 + 五张 Web 图 + 去旧资源后）。
- 版权：首屏小字 `伊蕾娜 /《魔女之旅》版权归原作者及制作委员会所有 · 非官方同人 · AI 生成素材 · 非商业展示`。素材非官方、AI 生成、同人非商业；若公开分发 APK/源码需确认权利人二创规则。详见 [THIRD-PARTY-ELAINA.md](THIRD-PARTY-ELAINA.md)。
- **本地预览验证**：用本地 HTTP + Edge 393×873 CSS 视口（DPR 2.75）渲染真实 gate HTML，确认立绘卡、徽章、标题、按钮、两行版权小字全部在一屏内；`node --check` / 编译通过。**v1.8.0 未真机安装**，其真机验收结果请见 v1.9.0。

## v1.7.3 更新（B 站官方 2233 双人看板娘）

> v1.8.0 已撤下 2233 图并删除资源，仅保留历史截图/素材说明。

- 应用户要求，首屏从 v1.7.2 的原创少女换成 **22 娘 + 33 娘**：22 给 33 喂蛋糕的蓝白制服双人图。`index.html` 的 `img.gate-girl` 改为 `/mascot-2233.png?v=1`，`mascot-girl.svg` 已从资源目录移除。
- 图片来自 B 站公开文章 [【新春特别篇】2233娘透明背景图合集第2弹](https://www.bilibili.com/read/cv9809459/)。原图 1535×1771 JPG 带黑底 → 本地按像素最大通道做色键去背 → 裁白边 → 900×1011 透明 PNG（约 714 KB），未改人物内容。
- **版权说明**（详见 [THIRD-PARTY-2233.md](THIRD-PARTY-2233.md)）：22/33 形象版权归哔哩哔哩所有；官方开放非商业二创，商业使用需授权。本机自用、非商业、未推 GitHub；首屏加了小字 `22 / 33 形象版权归哔哩哔哩所有 · 本地非商业自用`。如果以后公开分发带此图的 APK，请先确认授权。
- 首屏宽度调整为 252px、三颗外来星屑重新定位；标语与立绘分开；用 Edge 按 393×873 CSS 视口先验证，再真机截图确认一致。
- **真机验证（Redmi K40 / Android 13，code 25）**：安装成功，首屏 2233、版权小字正常；截图 [android-phone-v173-2233-gate.png](screenshots/android-phone-v173-2233-gate.png)。安装时发现用户已经评完第 17 轮——当前为第 18 轮 `[未评×5]`，预取 19 ready（topics=`地铁财报对比/机票定价对比/零售财报对比/珠海航展探展/不A钱朋友`，shadow critic 已返回）；安装重启回到首屏，数据无损。

## v1.7.2 更新（二次元少女看板娘）

> 此原创少女已按用户要求在 v1.7.3 撤下（资源文件 `mascot-girl.svg` 已删除，仅保留历史截图/预览在 docs）。

- 首屏吉祥物从猫耳小电视换成原创 **BiliLoop 看板娘**，独立 SVG 资源 `app/src/main/assets/BiliLoopWeb/mascot-girl.svg`（viewBox 360×460，透明底）：
  - 粉紫渐变长双马尾 + 呆毛，青色渐变双马尾蝴蝶结（黄色星星扣），星形发卡；
  - 大眼虹膜（蓝→紫渐变）、高光与睫毛、腮红、开口笑、耳下侧发；
  - 深紫水手服 + 白色水手领 + 青色大胸结（星星扣）。
  - 全为手写原创矢量，不是 B 站 22/33 的复制，不引用外部版权图。
- 首屏 `.gate-mascot` 改为 `<img class="gate-girl" src="/mascot-girl.svg?v=1">`，宽 228px（实际约 292px 高），带轻微浮动 + 周围三颗闪烁星屑；首屏垂直留白做了压缩（padding、h1/p 间距、按钮间距）保证整屏仍在一屏内。标语下加 5px 上间距，与胸口分开。
- 主刷屏/我的/历史/设置沿用 v1.7.1 的粉青紫二次元夜场主题；不改 JS 逻辑与数据。
- **真机验证（Redmi K40 / Android 13，code 24）**：截图 [android-phone-v172-girl-gate.png](screenshots/android-phone-v172-girl-gate.png)（新首屏）、[mascot-girl-preview.png](screenshots/mascot-girl-preview.png)（立绘预览）；安装成功，状态保持第17轮 `[0,0,1,未评,未评]`、prefetch18 ready。
- 迭代过程：先用 Edge headless 渲染独立 SVG 预览检查角色；修了渐变 id 与蝴蝶结 g id 冲突、把双马尾蝴蝶结外移避免遮眼，最后真机截图确认。

## v1.7.1 更新（B 站味 · 二次元夜场主题）

- **首屏原创吉祥物**：新增 inline SVG 的猫耳小电视「Loop 酱」——粉色/淡紫渐变机身、大眼高光、腮红、猫耳和悬浮阴影，旁边三颗青/黄/粉星星闪烁。不是 B 站 2233 的复制，是自有吉祥物；`aria-hidden` 纯装饰。首屏文案上方加独立小标语 `✦ AI 正在替你找有意思的`（居中胶囊），不再和字标挤一行。
- **主刷屏换肤**：品牌星芒、渐变宝石 logo、粉/紫 round pill、青/紫弹幕按钮、星芒「推荐理由」、青粉紫进度线；喜欢键变粉紫渐变 + 白色描边 + 漫画硬阴影，不喜欢键变深紫玻璃 + 青色描边。标题加粉描边投影，hint 加青色星标。**只改 CSS/装饰，不改任何交互和判分逻辑。**
- **我的面板换肤**：深紫 radial 背景、青 underline tab、蓝紫渐变 memory summary 卡片、紫色玻璃字段、渐变主按钮、带边框的 history 试验卡、空状态星标。设置/历史/记忆功能保持原样。
- **真机检查（Redmi K40 / Android 13，code 23）**：安装后验证首屏截图（`docs/screenshots/android-phone-v171-gate.png`）、开始刷进入主刷屏截图（`android-phone-v171-feed.png`）、打开「我的」截图（`android-phone-v171-sheet.png`）；系统返回键关闭 sheet 后仍为第17轮 `[0,0,1,未评,未评]`、prefetch18 ready，无状态副作用。首屏按钮因新增吉祥物下移，测试点击位置改为 `(540,1650)`（旧 `(540,1425)` 会点到文案）。
- 改动文件：`index.html`（metadata/SVG 吉祥物/标语）、`style.css`（:root 调色板 + 末尾 `Anime night theme` 覆盖块）、无 JS 逻辑变更。

## v1.7.0 更新（观看信号 · 主题疲劳 · 影子评审 · 搜索计划）

完整设计依据见 [AGENT-RECOMMENDATION-STRATEGY.md](AGENT-RECOMMENDATION-STRATEGY.md)。这版四个模块都落在后台，**没有给用户增加任何操作**。

- **被动观看信号**：`app.js` 的 `onNativeProgress(ms)` 按 BVID 记录 `maxWatchedMs`，不用发额外请求；`onVote` 与自动划走只在下一次 `/api/feedback` 附带 `watchedSec`。后端 `LoopEngine.feedback(..., watchedSec)` 保存 `watchRatio`、`watchedSec`、`completion`（`instant < 8%`、`skim 8–40%`、`most 40–85%`、`full ≥ 85%`；比例只增不减）。反思 prompt 收到“观看约 X%（标签）”，并区分“喜欢+full=强正 / 喜欢+instant=弱正 / 不喜欢+full=看完但不满意，别拉黑整 topic / 不喜欢+instant=这条强负、题材弱负”。`/api/state` 和 `/api/history` 暴露 watchRatio/completion 便于诊断，主界面没有新按钮。
- **跨轮主题疲劳**：`submit_batch` 每条新增必填 `topic`（2–8 字主题键，优先复用近期标签）；同批同 topic 最多 2 条、高疲劳（≥1.8）整批最多 1 条且不能做 `exploit`。`Prompts.topicFatigueBlock` 给 Agent 展示最近 6 轮的 topic 聚合（出现次数/最近轮次/喜欢/划走/疲劳分），公式 `Σ 0.65^age × (1 + 1.2×[dislike] − 0.35×[like])`。旧轮次没有 topic 时自动忽略；旧无 topic 的预取启动时作废重取。
- **独立有趣度评审（shadow）**：草稿通过所有硬校验后，`LoopAgent.critiqueDraft` 用独立 prompt（不看主 Agent 推理，只读候选资料与简介/章节/字幕摘录）找“最不值得看的一条”，返回 `weakest_bvid/category/reason`。**只记录 shadow，不影响推荐**；结果存 `round.critic`，ledger trace 写入 `critic reply/weakest=`，并出现在 `/api/state.prefetch.critic` 与 `/api/history.critic`。
- **搜索计划与下一轮查询**：`agentUser` 先要求写 `research_brief`（主假设/四个角度查询词/待验证问题/要避开的疲劳主题），再用工具；`search_summary` 至少 12 字（写清试过的搜索角度、最新热点来源、为何保留 5 条），并在反思中强制输出 `nextQueries`（2–4 个下一轮可直接试的查询词，存入 `memory.nextQueries` 并在下一轮 prompt 展示）。同时要求先看 20–40 条精简候选，只核验 8–12 条。
- **历史实验报告增强**：报告逐条显示 `topic`、观看百分比和影子评审最弱项；旧轮次自动按缺失字段跳过。
- **真机验证（Redmi K40 / Android 13，code 22）**：
  - 安装 `1.7.0` 后旧预取 18 因缺 topic 被作废，约 **24.1 秒**重新 ready（含 critic 额外一次调用）；模式 `exploit×2+adjacent×1+wildcard×1+fun×1`，topics=`城市通勤/算法与骑手/AI短片/AI科研造假/AI动画`，ages=`[12,31,1,0,0]`，hot=`[false,false,false,true,true]`。
  - critic shadow 返回 `weakestBvid=BV1vvUVziEht`（AI 西游动画），category=`重复已知`，reason 引用了“字幕是常规西游对白、工作流仅一句宣传、与另一条 AI 动画同质且信息更少”。未执行替换，符合 shadow 模式。
  - 真机观看约 10 秒后点喜欢：未评第 4 条的 state 从 verdict null → 1，同时 `watchRatio=0.0205 / completion=instant`；撤回后 verdict 回到 null，`watchRatio` 按设计保留已观察的观看元数据；state 仍为 `[0,0,1,未评,未评]`，prefetch 18 ready。
  - 暂未真实触发：高疲劳主题的拒绝（需要等带 topic 的新轮次积累后才会命中）、下一轮 `nextQueries` 写入（需要下一轮真正完成并反思）。

## v1.6.0 更新（历史页 · 本轮实验报告）

- 借鉴 OpenBiliClaw 的“证据纪律”：把本来已经存进每轮的 `goal / probe / predictedLike / verdict` 展示出来，而不是只留一段反思。
- `GET /api/history` 的每条 item 新增 `probe` 和 `predictedLike`（以及原有的 `mode / verdict / why`）。
- 历史页每张轮次卡新增可折叠的 **本轮实验** 摘要：
  - `方向猜对 X/5`：把 `predictedLike >= 0.5` 当作模型猜“会喜欢”，与真实 verdict 比对；
  - `探索命中 X/Y`：非 `exploit` 的 adjacent/wildcard/fun/probe 条目里有多少真的被喜欢；
  - 点开后逐条显示模式（延续/边界/惊喜/有趣/探测）、预测概率、`猜中/看走眼`，以及 Agent 当时写的“想验证” probe。
- 旧轮次也自动可用：原有状态里已经保存了 predictedLike/probe，无需迁移。
- 真机验证（Redmi K40，v1.6.0）：安装后第 17 轮保持 `[不喜欢, 不喜欢, 喜欢, 未评, 未评]`，预取 18 ready；历史 16 轮。第 16 轮卡片真实显示 `方向猜对 5/5 · 探索命中 0/2`，第 15 轮显示 `方向猜对 4/5 · 探索命中 0/2`；截图 [android-phone-v160-history-report.png](screenshots/android-phone-v160-history-report.png)。

## v1.5.0–1.5.1 更新（最新 + 热点，且不能为追热点降质）

- **发布时间进入数据层**：`bili_search`、相关视频、视频详情增加 `pubdate`；工具返回 `published / age_days`；`bili_video_detail` 把候选来源与是否热门带到核验结果。
- **新工具**：
  - `bili_hot`：B 站实时热门榜候选（`is_hot=true`，加入本轮候选后仍需详情核验）；
  - `bili_hot_keywords`：B 站实时热搜词，配合 `bili_search(latest=true)` 找当下热点相关的新视频；
  - `bili_search` 的 `latest=true` 现在明确标为最新发布排序。
- **硬性时效/热点名额**：5 条里至少 2 条在最近 30 天内发布、至少 1 条在最近 7 天内发布；热门榜可用时至少 1 条来自 `bili_hot`。不满足会由 `submit_batch` 退回让 Agent 补新/换热点，而不是默默通过。
- **界面显示时间与热门**：`/api/state` 条目新增 `pubdate / isHot / source`；卡片 byline 显示 `UP · 时长 · 今天/昨天/N天前/日期 · 热门`（只有新生成的轮次带这些字段；旧轮次 17 仍按旧格式显示）。
- **安全硬过滤**：为“为了热点不择手段”加标题黑名单（种族侮辱、性暗示、血腥猎奇等）；提示词同步要求所有模式有质量底线，`fun` 不选低俗整活/歧视/猎奇。旧预取若含黑名单标题会在启动时被作废重取。
- **真实生成验证**（v1.5.0）：预取 18 在 36.2 秒后 ready，`ages=[8,1,1,0,0]`、`hot=[false,false,false,true,true]`，模式仍 `exploit×2+adjacent×1+wildcard×1+fun×1`；但这一版模型为追热点给出了一条含种族侮辱词的标题。
- **v1.5.1 修正后验证**：安装后检测到黑名单标题，自动作废旧预取；18.1 秒后新预取 18 ready，标题为：农业对比、修路为何更堵、AI 动画短片、百元自制“赛博磁带机”、朋友聚会不主动 A 钱；`ages=[3,5,1,1,2]`、`hot=[false,false,false,true,true]`，全部通过安全过滤，且满足 30天/7天/热门名额。
- 当前第 17 轮是旧规则预取的存量（`[0,0,未评,未评,未评]`）；等它评完自动进入第 18 轮，就是带最新/热点与日期标记的新一批。

## v1.4.8 更新（让 Agent 看到更相关的记忆）

- 发现旧实现只按数组顺序截 `traits` 前 20 条；你的 48 条里最早的 20 条大多是弱、旧证据，最新洞察反而没给 Agent 看。
- `Prompts.memoryBlock` 现在按 **强度（强>中>弱）→ 最近证据轮次 → 证据数量** 排序后展示前 20 条，只改变给模型看的顺序，不改写已经保存的记忆数组。
- 当前真实记忆对比：旧前 20 条为 `弱18 + 中2`、其中仅 3 条证据轮 ≥13；新排序前 20 条为 `弱12 + 中7 + 强1`、9 条证据轮 ≥13，平均证据数 1.4→1.6。
- 与反思上限（偏好≤24/问题≤10/经验≤10）和旧预取自动重取配套：下一批推荐更可能用到最新、最有证据的偏好；升级安装后第16轮/设置/登录/第17轮预取都保持。

## v1.4.7 更新（播放时间标签）

- 在原生视频区域右下角显示 `已播 / 总时长`（例如 `0:06 / 8:25`），跟着同一套 rAF 本地时钟按秒更新；暂停时停住，切条从 `0:00 / 总时长` 开始，非原生 iframe 模式隐藏。
- 仍沿用原有进度线和点击暂停/继续；标题旁的 `推荐理由`、弹幕开关、投票按钮不会受影响。
- 真机验证（Redmi K40）：视频播放中标签正确显示并变化，截图显示 `0:06 / 8:25`，进度线同步；没有错误日志（[截图](screenshots/android-phone-v147-time.png)）。
- 同期硬约束：同一批同一 UP 主最多 2 条（`validateSubmit` 的 creatorCount），5 条至少来自 3 位不同 UP 主。

## v1.4.6 更新（同批 UP 多样性硬校验）

- 推荐搜索提示明确“同批同一 UP 主最多 2 条，5 条至少来自 3 位不同 UP 主”；`validateSubmit` 用 `creatorCount` 做硬校验，超过 2 条会返回错误让 Agent 换候选，避免同一批换标题重复推同一个账号。
- 升级后已有预取不重新生成（仍为含 `fun` 的第 17 轮），新规则从下一次后台预取开始生效。

## v1.4.5 更新（设置变更自动刷新预取）

- **改设置后下一波立刻按新要求来**：保存时对影响生成的关键配置做签名比较（API Base、模型、探索档位、时长上限、联网搜索、额外口味、排除题材）。只要发生变化，就作废旧的 ready/ingenerating 预取，并用 `pipelineEpoch` 取消正在跑的旧任务，然后后台按新设置重取；当前正在看的轮次不暂停。
- **保存相同值不会误伤预取**：实测把设置表单原样 POST，预取仍为 ready #17、不触发重新生成。
- **设置失效验证**：临时把时长上限 20→19，预取立即变 `generating`，22.1 秒后按 ≤19 分钟重新 ready；再保存回 20，又立即 `generating`，18.1 秒后 ready，模式仍为 `exploit×2 + adjacent×1 + wildcard×1 + fun×1`，当前第 16 轮/反馈原样。最终设置已恢复原样。
- `/api/state` 的 `prefetch` 预览现在带 `modes / titles / goal`（就绪后），便于验收推荐是否真的有趣；实测当前 fun 槽为《【花小烙】鸭嘴兽：哺乳动物会下蛋怎么了？我还会下毒！》。

## v1.4.3–1.4.4 更新（交互回归修复）

- **手动暂停不再被面板误恢复**：用 JS 的 `userPaused` 记录用户的主动暂停；此时打开/关闭“我的”面板只暂停/恢复面板自身造成的那次暂停，不会把手动暂停的视频悄悄恢复。点画面恢复后 `userPaused` 才清掉；切条/重新开始刷会重置。
- **系统返回键终于能关闭“我的”面板**：`evaluateJavascript` 会把 JS 字符串 `'true'` 编码成 `"\"true\""`，旧代码直接和 `"true"` 比较导致永远判定为 false → 直接 finish Activity。现在改为返回 boolean 并兼容 `"true"`，按返回键关闭面板、停留在 App；不在面板时仍按原有逻辑退出。
- **真机回归验证**（Redmi K40）：播放中画面区域帧差均值约 54.9；点画面暂停后降到约 4.1；按系统返回键后 `mCurrentFocus` 仍是 `com.bililoop.app/MainActivity`，暂停帧差 **0.00**（说明未被面板关闭动作误恢复），再点画面后帧差回升到约 65.2（恢复播放）。

## v1.4.1–1.4.2 更新（进度线、记忆压缩、旧预取自动换新）

- **视频进度线**：原生模式在视频区域底部显示 3px 渐变进度线，用弹幕同一个 rAF 本地时钟逐帧推进；暂停时停止，切条重新开始，非原生模式隐藏。真机截图可见进度线（[截图](screenshots/android-phone-v141-progress.png)）。
- **记忆不再无限膨胀**：反思提示增加硬性上限 `traits≤24 / openQuestions≤10 / searchTips≤10`，要求合并近义、删除过时条目；`normalizeTraits/normalizeStrings` 增加相同上限兜底。目标是从 48 条偏好等历史积压收敛成更短、更有证据的画像（从下一次反思开始生效）。
- **旧预取即时应用“有趣”规则**：升级到 1.4.2 后若发现已就绪的预取批次没有 `fun` 槽，会丢弃它并在当前轮播放时后台重新生成；`/api/state` 的 `prefetch` 现在附带 `modes` 以便验证。
- 真机验证：v1.4.2 安装后旧预取立刻变成 `generating`，约 **18.1 秒**后 `ready`，`modes` 为 `["exploit","exploit","adjacent","wildcard","fun"]`；当前第 16 轮与反馈/设置/登录态未被重置。

## v1.4.0 更新（更有趣 + 点画面暂停）

- **推荐更有趣**：每批新增独立的 `fun` 模式名额：
  - 平衡：`exploit×2 + adjacent×1 + wildcard×1 + fun×1`
  - 好奇：`exploit×1 + adjacent×1 + wildcard×1 + fun×2`
  - 保守：`exploit×3 + adjacent×1 + fun×1`
  - `fun` 要求选看完会开心、好奇或想分享的内容（幽默、离谱但真实、神转折、创意巧思、惊艳技艺、可爱治愈），优先 8 分钟内紧凑视频；明确拒绝低质搬运、标题党与广告感。
- **降低无聊重复**：Agent 系统提示现在明确“5 条不能全是知识讲解/测评/教程”，用户提示要求同批覆盖不同题材大类、情绪和时长，不要围绕同一个小簇做多条近义变体；同方向连续 y=0 时必须换方向或形式。设置页三个探索档位文案已同步。
- **点画面暂停**：视频就绪后，单击画面暂停，再点继续；屏幕中央短暂显示“已暂停 · 点画面继续 / 继续播放”。打开“我的”面板或切条仍沿用原有暂停/恢复逻辑；按钮、弹幕、推荐理由区域不触发暂停。
- 兼容性：`fun` 已加入 `submit_batch` schema 与校验允许列表；旧历史轮次（没有 fun）仍正常显示；`exploit/adjacent/wildcard/probe` 含义不变。
- 验证：配额函数 JVM 探针验证三种档位均恰好 5 条且含正确数量的 `fun`；Redmi K40 真机点击画面→显示“已暂停 · 点画面继续”，再点→显示“继续播放”，播放器恢复且无错误日志（[截图](screenshots/android-phone-v140-pause.png)）。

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
- 直接覆盖安装 v1.16.1 即可（相同包名/签名，versionCode 35），不会丢设置、B 站登录、轮次或记忆（memory traits 会在首次启动由代码重建为 compact belief 视图）。

## 安装

1. 把 `BiliLoop-1.16.1.apk` 发到 Android 手机（Android 8.0 及以上）。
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
    - 用户已登录 B 站（`ych233`，mid 74110886），覆盖安装 v1.1.1 后登录态、API 设置、第 1 轮待评项全部保留；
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
16. **v1.4.0 有趣优先与暂停真机验证**：三种探索档位的 `requiredModes()` 为 5 条、含 `fun`；真机视频就绪后点击画面显示暂停提示并暂停，再点显示继续播放并恢复；没有播放器错误日志。
17. **v1.4.1–1.4.2 真机验证**：进度线随播放推进显示；v1.4.2 升级自动把旧的无 fun 预取作废并重新生成，18.1 秒后拿到含 `fun` 的新预取。记忆上限从下一次真实反思起生效，本轮未强制触发反思。
18. **v1.4.3–1.4.4 真机验证**：手动暂停 → 打开“我的” → 按系统返回键关闭面板，焦点仍在 App，视频保持暂停；再点画面恢复播放。返回键不再退出 App。
19. **v1.4.5 真机验证**：保存相同设置不使预取失效；修改时长上限 20→19→20 各一次，均先立即 `generating` 再重新 `ready`（22.1 秒 / 18.1 秒），当前轮不受影响，最终设置与轮次原样。真实上滑切换后新视频正常播放，未误触“点画面暂停”；测试票通过顶栏 ↩ 撤回，第 16 轮恢复原评价。
20. **v1.4.7 真机验证**：播放中的时间标签显示并更新，进度线同步；升级安装后第 16 轮、设置、登录和第 17 轮预取保持不变。
21. **v1.4.8 真机验证**：升级安装保留数据；排序前后可用上一节真实记忆对比核对（更强、更近的证据进入 Agent 的上下文）。记忆内容本身不删不改。
22. **v1.5.0–1.5.1 真机验证**：旧预取自动按最新/热点规则重生成；v1.5.0 实测满足时效/热点但暴露低质标题；v1.5.1 黑名单作废重取后 18.1 秒得到全部合规的新预取（ages 3/5/1/1/2，2 条来自热门榜）。
23. **v1.6.0 真机验证**：历史接口返回 probe/predictedLike；历史页真实显示可折叠的本轮实验摘要和两组命中统计；第 16/15 轮数字与历史 verdict/predictedLike 一致（5/5、0/2；4/5、0/2）。
24. **v1.7.0 真机验证**：新 schema 预取成功（24.1 秒，5 topics，shadow critic 有 weakest/category/reason，searchSummary 非空）；观看约 10 秒后投票记录 watchRatio=0.0205/instant，撤回 verdict 恢复 null；详见上方 v1.7.0 段落。
25. **v1.7.1 真机验证**：v2 签名/versionCode 23 安装成功；首屏吉祥物与标语居中、主刷屏与我的面板新主题截图为证；按返回键关闭我的后状态仍为第17轮 `[0,0,1,null,null]`、prefetch18 ready。
26. **v1.7.2 真机验证**：v2 签名/versionCode 24 安装成功；首屏真实加载原创少女 SVG，布局一屏完整、标语不压胸口；状态仍为第17轮 `[0,0,1,null,null]`、prefetch18 ready。
27. **v1.7.3 真机验证**：v2 签名/versionCode 25 安装成功；首屏 2233 双人透明图和版权小字正常，Edge 预览与真机布局一致；当前第18轮 `[null×5]`、prefetch19 ready。
28. **v1.9.0 真机验证**：v2 签名/versionCode 27 安装成功；首屏/主刷屏/我的记忆/历史 4 张真机截图；状态第21轮 `[0,0,0,0,null]`、prefetch22 ready；Playwright 393×873 设置/加载预览 + 盒模型无溢出。
29. **v1.10.0 真机验证**：v2 签名/versionCode 28 安装成功（期间 adb offline 重启一次）；Animagine XL 4.0 本地生成赛璐璐立绘/Q 版/两张小镇背景；Playwright 精确 393×873 `docScroll=393`、`gateInner=745`、`gateBottom=761`，gate 一屏内；真机首屏/主刷屏/记忆/历史截图；状态第22轮 `[null×5]`、prefetch23 ready；未投票。
30. **v1.11.0 真机验证**：v2 签名/versionCode 29 安装成功；Clean UI 首屏/主刷屏/设置/记忆/历史真机截图；Playwright 精确 393×873 `docScroll=393`、`gateInner=423`、`gateBottom=648`、`sheet/bodyScroll=393`、spinner display=block；状态第22轮 `[1,0,null,null,null]`、prefetch23 ready；用户已评前两条，未新增投票。
31. **v1.12.0 真机验证**：v2 签名/versionCode 30 安装成功；B站粉白 Clean 骨架，粉色品牌图标/按钮/active/喜欢；首屏 64px 圆头像气泡、我的 32px 头像、加载 92px Q 版；Playwright 精确 393×873 `docScroll=393`、`gateInner=511`、`gateBottom=692`、`sheet/bodyScroll=393`、spinner display=block；真机粉白首屏（冷启动）、主刷屏、记忆、历史截图；当前第23轮 `[null×5]`、prefetch24 generating；未新增投票。
32. **v1.13.0 真机验证**：code31 安装成功；旧 memory 24 traits → 4 条代码 belief 视图（算法与骑手 candidate；规则沙盒 parked；惊悚短片/日本制造造假 watch），beliefVersion=2、openQ3/tips5/nextQ4，旧历史23轮保留；离线 harness 40/40；无损失效旧 prefetch 后新 prompt 93s 生成 prefetch25 ready，最终 mode balanced，round24 未动，未新增投票。
33. **v1.14.0 真机验证**：code32 安装成功；node --check 通过；Playwright mock 两场景 PASS（prefetch ready-now/ generating→ready 时第5条均 preload 下一轮 firstItem；同轮每条 preload 下一条）；真机 round27 [0,0,null,null,null]、prefetch28 ready 且 state.prefetch.firstItem=bvid BV1Ur1pzkEKt/cid 43954866412/aid 117685744638304；未投票。
34. **v1.15.0 真机验证**：code33 安装成功；真实视频 BV1Ur1pzkEKt（119.7s）+10s/-10s/拖到62% logcat seekTo=33481/24290/74520；暂停截图1:15/2:00、▶、thumb62%；/api/comments 返回13条真实评论、面板展示并用返回键关闭恢复；状态round28 [null×5]、prefetch29 ready，无投票；Playwright mock 全部 PASS。
35. **v1.16.0 真机验证**：code34，Redmi K40 横屏视频 BV1PC4H6qEcN（1920x1080，169966ms）；初始干净无按钮；中心 tap paused/resumed、中央 ▶+dock；右 tap seekTo 23106、左 tap 13414；长按右 playbackSpeed 3.0→1.0；长按左 paused+递减 seekTo 33926→…→29306→resumed；横滑松手 seekTo 96727；横屏 landscapeFullscreen on→横屏内点中心 resumed→返回 landscapeFullscreen off；竖直拖100px页面移动、拖回snap原条且状态不变。最终状态 round28 [1,0,None,None,None]（用户期间自己点了第2条不喜欢），本人手势测试未新增投票。
36. **v1.16.1 轮次 loading**：node check + build 成功（hash e594...）；Playwright test-round-loading：宽限内 ready loading 全程未出现，超过宽限才显示且新轮到后隐藏/build（2/2 PASS）；旧 preload/gesture mock 回归 PASS；手机全程 offline，**未安装、未真机验证**；等连机看 /api/state.prefetch 的 phase/reflectMs/generateMs。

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

构建脚本会使用 `bili-rec/.android` 下的本地 JDK17 / Gradle 8.7 / Android SDK，并把签名后的 APK 复制到 `dist/BiliLoop-1.16.1.apk`。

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
