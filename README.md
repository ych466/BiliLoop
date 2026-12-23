# BiliLoop

这是一个由 LLM 驱动的、不考虑成本和耗时的生成式推荐系统。LLM 根据你对每个视频产生的反馈，直接联网搜索你可能感兴趣的视频。我愿称之为 LLM4Rec 的最终形态。我很好奇：当视频推荐没有了线上服务耗时和成本的约束，推荐算法没有了奖励稀疏的困境，最后会呈现成什么样子。

与其他项目不同的是，为了让你随时随地刷起来，本项目只需要你下载 APK 后配置 API 即可使用。我们会把你的喜欢和行为逐步记录在上下文中，逐步向你的偏好靠拢。

欢迎关注：[https://space.bilibili.com/74110886?spm_id_from=333.1365.0.0](https://space.bilibili.com/74110886?spm_id_from=333.1365.0.0)

**当前源码版本：v1.23.1（versionCode 60）** · Android 8.0+ · 推荐逻辑与记忆都在手机本地运行 · 非官方开源项目，与哔哩哔哩官方无关联。

<p>
  <img src="docs/screenshots/android-phone-v1194-gate.png" width="330" alt="BiliLoop 开始页">
  <img src="docs/screenshots/android-phone-v1192-feed.png" width="330" alt="BiliLoop Feed">
</p>

## 使用方法

### 1. 安装 APK

到 [Releases](https://github.com/ych466/BiliLoop/releases/latest) 下载 APK（Release 可能略落后于 main），或者按下文的「从源码构建」自己打包。系统要求 **Android 8.0+（minSdk 26，targetSdk 34）**。

### 2. 配置你的模型 API

首次启动会先看到《许可与隐私》。同意后会先出现「你想怎么刷？」的模式选择页，带图示说明可在**标准模式 / 沉浸模式**中选一个。选完会自动进入两步的**首次引导**：① 填写模型 API 并点「保存并测试连接」，成功后进入下一步；② 扫码登录 B 站（可选），可点「跳过登录，开始使用」。之后随时能在设置里改。

| 设置项 | 说明 |
|---|---|
| Base URL | 任意 OpenAI 兼容的 Chat Completions 接口地址 |
| API Key | 你的模型 Key，只保存在这台手机 |
| 模型 | 支持 tool calling 的模型名，例如 `deepseek-chat` |
| 推荐时长 / 探索档位 / 联网搜索 | 控制候选视频的时长上限与探索程度 |
| 额外偏好 / 排除题材 | 可选，会进入之后的推荐上下文 |

设置页按功能分块：**模型 API**（Base URL / API Key / 模型名，区块内紧跟「保存 API 设置」「测试连接」）、**推荐与浏览偏好**（时长、探索档位、联网搜索、沉浸模式、额外口味/排除题材，有自己的保存按钮）、**偏好上下文**、**Agent 改进计划**、**高级与重置**、**检查更新**。模型需要有 **tool calling** 能力；调用模型 API 会产生相应费用与耗时。

### 3. 开始刷

首屏点「开始刷」，一条一条看：

- 一屏一条，自动播放；**喜欢 / 不喜欢**，或者上滑跳过（记为不喜欢）。
- 点标题旁的 **推荐理由**，可以看到这一轮的偏好假设、为什么选了这条，以及它是延续还是探索。推荐理由默认折叠。
- 当前轮内可以改票，顶栏 `↩` 可以撤回上一票。
- 每轮 5 条；你在看这一轮时，它在后台生成下一轮。第 5 条反馈完成后直接进入下一轮，不再等一次完整生成。
- 视频上的手势：点画面暂停/继续，左右点击快退/快进，长按快进，进度条拖动，横屏全屏。
- **回看上一轮**：在第一张继续向下拉，或点顶栏「上轮」进入只读回看；在回看里可以继续下拉看更早轮。回看轮次不能改票；点「回到当前」或系统返回键回到当前轮。每轮回看会重新加载当轮视频。
- **沉浸模式（设置里开启）**：在 **我的 → 设置 → 沉浸模式（单按钮）** 勾选并保存。开启后视频铺满全屏、顶部只有「退出沉浸」，只保留一个「喜欢」按钮——**点击 = 喜欢并自动下一条；一条视频播放完还没点 = 记为不喜欢并自动下一条**；上滑跳过也算不喜欢。标题/评论/理由在底部，弹幕、播放手势、上下滑照常。点「退出沉浸」或系统返回键会退出并记住关闭；之后可在设置里重新开启。
- 评论和弹幕：底部按钮可展开评论；顶栏「弹」开关弹幕。

### 4. 可选：登录 B 站

**我的 → 账号 → 生成登录二维码**，用哔哩哔哩 App 扫码。登录后可使用高清晰度 DASH 播放（按账号/视频/镜像实际支持）、字幕/章节、评论、收藏夹与观看历史（只读）。不登录也能用：默认通过公开接口搜索与播放；清晰度/可用能力以实际返回为准。

### 5. 你的面板

「我的」里有四个面板：

- **Agent**：这一轮正在验证的假设、进度、模式配额，以及 Agent 的六步框架；信念账本可查看/删除/清空。
- **历史**：已经完成的轮次与每轮结果。
- **设置**：模型、时长、探索档位、联网搜索、额外口味、排除题材、连接测试、偏好上下文导出/导入、重置实验。
- **账号**：B 站扫码登录、Cookie 状态、退出登录。

本地数据在 App 私有目录；B 站 Cookie 与 API Key 不会上传到 BiliLoop 自建服务（本项目没有推荐云端）。可选的 A/B 控制面只接收匿名统计，见最后一节。

### 6. 迁移偏好上下文（换设备）

**我的 → 设置 → 偏好上下文** 提供「导出上下文」「导入上下文」。

- 导出会打开系统「保存到…」对话框，保存为 `BiliLoop-context-YYYYMMDD-HHmm.json`，只写你选择的本地文件。
- 文件包含：长期记忆、TasteLedger 证据账本、已经完整提交的历史轮次，以及额外口味说明 / 排除题材。
- **不含**：模型 API 配置（Base URL / API Key / 模型）、B 站登录 Cookie、当前未完成的一轮、待看队列 / prefetch、A/B 实验身份。
- 在新设备上安装 APK 并配置好模型 API 后，从设置里导入旧设备导出的文件。导入会先显示将导入的历史 / 评价 / 信念 / 待解问题数量并二次确认；确认后替换本机偏好、账本和已完成历史，清空当前轮与待看队列，再按导入的偏好重新生成。模型 API、B 站登录、其他设置与实验身份保持不变。
- 只接受 `format=bililoop.context`、`version=1` 且轮次已完整提交的文件；异常文件会被拒绝，不会改动现有数据。导入前原状态会在 App 私有目录保留为 `state.json.pre-import-backup`。上下文文件包含个人偏好摘要与历史，请自行保管，只导入可信来源。

![偏好上下文导入导出](docs/screenshots/android-context-transfer-v1195.png)

### 7. 检查更新

「我的 → 设置 → 检查更新」会显示当前版本并支持手动检查。App 每次启动还会**自动检查一次**：

- 有新版本时弹出提示，点「下载更新」用系统浏览器打开官方 APK；App 不会自动下载或静默安装。
- 弹窗和设置里都可以选择 / 取消 **启动时自动检查并提示更新**。在弹窗勾选「不再提醒」并关闭后，之后启动不会再提示；随时可在「设置 → 检查更新」里重新开启。
- 只向更新接口发送当前 `versionCode` / `versionName` / `platform`，不发送账号、API Key、Cookie 或浏览数据。
- Agent 页与「设置 → Agent 改进计划」显示当前生效策略的**匿名 ID**（例如 `ag_6c7db259`，由策略 payloadHash 前 8 位生成）。盲测期间不展示策略名称/策略 ID；相同内容的策略得到相同匿名 ID。
- **服务端不可达 / 断网**：启动检查静默失败并进入 12 小时冷却，不弹窗、不卡启动；手动检查仍可用。没有控制面时，推荐、B 站功能、历史与本地设置照常工作；A/B 实验只是**冻结**（保留上次分组 / 默认策略，待发指标留在本机队列），不影响正常使用。

### 8. 方法脚本实验（MethodScript · v1.23.1 签名/权限）

v1.23.1 起，客户端内置 Rhino 方法脚本运行时（`bililoop.methodscript/v1`）。以后新方法可以**只推策略**：服务端下发经离线 RSA-3072 签名、带最小权限清单的 JS 脚本，脚本通过 `ctx.llm` / `ctx.tool` / `ctx.plan` / `ctx.state` 编排搜索、核验、重排、critic、记忆读取等步骤，再交给现有硬校验。详见 [METHODSCRIPT.md](docs/METHODSCRIPT.md)。

- 需 `requiredCapabilities: ["strategy-script.v1","methodscript.signed.v1"]`、`minAppVersion: "1.23.1"`；客户端只执行验签通过且声明权限的脚本。
- 脚本失败/超时/校验不通过 → 当前轮自动回退 base；客户端另有实验前快照 + 「设置 → Agent 改进计划 → 回滚到 base 方法」。
- 旧 v2-settings / v3-method 继续可用；不支持的新模态/外部模型仍需新增 host capability（需一次客户端升级）。
- 目前只支持同步 JS 与现有 ctx 能力；v2/v3 策略不要求升级说明。

### 从源码构建

需要 **JDK 17**、Android SDK Platform 34 + Build-Tools 34.0.0。仓库含 Gradle wrapper（Gradle 8.7）。

```powershell
# 在 android/BiliLoopAndroid/local.properties 写 sdk.dir=<Android SDK 路径>
cd android/BiliLoopAndroid
.\gradlew.bat :app:assembleDebug
```

带签名的 Release：在 `android/BiliLoopAndroid/keystore.properties` 配置自己的 keystore（`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），再运行 `gradlew.bat :app:assembleRelease`。也可用 `scripts/build-android.ps1`（需设置 `JAVA_HOME` / `ANDROID_HOME`）。**不要把 keystore、API Key、Cookie 提交进仓库。**

### 可选的 A/B 控制面（本地运行）

想在本地试验策略分发，可运行 `control-server/`（Python 3.12，只用标准库）：

```powershell
$env:BILILOOP_ADMIN_TOKEN = "<自己生成的长随机串>"
python control-server/server.py --host 127.0.0.1 --port 8787 --data-dir control-server/data
```

公网部署请在 HTTPS 反向代理后面运行。详见 [control-server/README.md](control-server/README.md)。

## 架构介绍

BiliLoop 不是训练一个新的推荐模型。它把通用 LLM 放进一个**有记忆、有工具、有反馈闭环**的 Agent 系统里：LLM 负责提出偏好假设、决定找什么、调用工具核验；代码负责状态机、硬约束、证据账本和计费/协议边界。

```text
┌──────────── Android 手机（全部本地） ────────────┐
│                                                 │
│  BiliLoopWeb（透明 WebView）                     │
│    一屏一条 · 喜欢/不喜欢 · 推荐理由 · 我的面板    │
│              │ localhost + 随机 token            │
│              ▼                                   │
│  LocalHttpServer  ←→  LoopEngine                 │
│                         │  ├─ 反馈/改票/撤回        │
│                         │  ├─ 异步预取/状态恢复      │
│                         │  ├─ 历史、设置、账号       │
│                         │  └─ ExperimentManager（可选）│
│                         ├─ TasteLedger（证据→信念） │
│                         └─ LoopAgent ── OpenAI 兼容 API │
│                               ├─ BiliClient（搜索/详情/字幕/评论/弹幕/收藏夹/历史） │
│                               ├─ WebSearch（联网搜索）│
│                               ├─ 记忆检索/提交校验     │
│                               └─ Prompts            │
│                                                 │
│  MainActivity：ExoPlayer（Media3）+ 原生桥 + 缓存  │
└─────────────────────────────────────────────────┘
```

### 一次推荐是怎么产生的

1. **读账本，定假设。** `TasteLedger` 根据领域/形式/主题等证据计数给出候选信念、置信度、未决问题和下一步验证建议；每轮选定一个主问题和探索配额。`predictedLike` 只做记录，不作为已经校准的决策信号。
2. **带着问题去搜。** `LoopAgent` 通过 tool calling 调 B 站搜索、相关视频、视频详情（章节/字幕摘录）、评论、弹幕抽样、联网搜索、记忆检索、收藏夹/历史（只读）等工具，并对候选做硬约束核验。
3. **提交 5 条。** 校验数量、模式配额、时长、重复、UP 主多样性等约束；每条候选都带模式、主题、推荐理由和所验证的假设。
4. **你给反馈。** 喜欢/不喜欢只是显式信号；观看比例、完成度、跳过也会进入证据。改票/撤回在提交前生效。
5. **更新证据，长出新假设。** 一轮 5 条完成后，代码更新证据账本和记忆；新一轮的假设从上一轮的选择里长出来。
6. **后台预取。** 你在看第 N 轮时，它在后台用已确认的证据反思并预取第 N+1 轮；完成第 5 条的那一刻可以无缝切过去，之后继续准备 N+2。首次还没有反馈时，第 2 轮仍需等一次。

### 各层职责

| 层 | 位置 | 作用 |
|---|---|---|
| Android 宿主 | `MainActivity.java` | Media3 ExoPlayer 全屏播放、透明 WebView、手势与旋转、原生桥 `playVideo/preloadVideo/...`、本地缓存 |
| 本机 UI/API | `LocalHttpServer.java` | 只绑定 `127.0.0.1` 的随机端口，随机 token 校验；静态 UI 与 JSON API |
| 推荐状态机 | `LoopEngine.java` | 本机状态、反馈、改票/撤回、异步预取、恢复、记忆/历史/设置/账号 |
| 证据/信念账本 | `TasteLedger.java` | `evidenceGrade`、领域/形式/主题计数、信念状态/后验、动态模式预算、旧记忆迁移 |
| Agent | `LoopAgent.java` + `Prompts.java` + `OpenAiClient.java` | Chat Completions + tool calling，搜索核验候选，失败重试，校验提交 |
| 工具 | `BiliClient.java`、`WebSearch.java` | B 站搜索/详情/字幕/评论/弹幕/收藏夹/历史等；联网搜索 |
| 可选实验客户端 | `ExperimentManager.java` | 匿名 enroll、策略 sync、安全边界应用、exposure/round 上报 |
| 界面 | `assets/BiliLoopWeb/` | 原生 JS/CSS 的粉白 Feed、弹幕、推荐理由、改票、评论区、设置/历史/记忆/账号面板 |

### 反馈、预取与数据

- **每轮 5 条。** 模式配额由代码强制：延续（exploit，只在信念达到 trusted 时分配）、相邻（adjacent）、探索（explore）、探测（probe）；探索档位决定 explore 数量，不再强制旧的 fun/wildcard 配额。
- **长期记忆**：偏好证据与短期叙事分开存。代码维护结构化账本；LLM 写简短叙事、未决问题与搜索经验，不能直接改 evidence 计数。你可以在面板里看/删单条或清空全部。
- **异步一轮预取 + 下一条预热**：同轮下一条提前解析 DASH 地址并缓存视频 2.5MB / 音频 600KB 首段；轮次切换不重新等待。设置变更会令旧预取失效并重取。
- **存储**：App 私有目录 `files/BiliLoop/`（`state.json`、`ledger.jsonl`、`bili-cookies.json`）；可选实验状态单独保存在 `SharedPreferences("bililoop_experiment")`，`allowBackup=false`。卸载/清数据即清本地证据与登录状态；没有自建云端账号或跨设备同步。
- **非目标**：不提供视频下载、离线整片、绕过付费/登录权限；不保证每个镜像 1080P 可用，失败会退回可播放地址（最低到 MP4）。

更多细节：算法见 [docs/ALGORITHM-V2-DESIGN.md](docs/ALGORITHM-V2-DESIGN.md)，早期迭代与验证记录见 [docs/ANDROID-APK.md](docs/ANDROID-APK.md)、[docs/DEV-PLAN.md](docs/DEV-PLAN.md)。旧的设计草稿保留在 docs 里，以当前源码为准。

## A/B 实验

BiliLoop 的 A/B 不是接入另一个推荐服务，也不改变「推荐在手机本地跑」这件事。它是一个**默认关闭、可选择加入的 Agent 改进计划**：用匿名分组和每轮喜欢数，比较不同 Agent 策略在真实使用中的表现。不加入，所有功能照旧。

### 为什么需要 A/B

Prompt 和策略改了一点点，到底有没有让推荐更好？只看自己的体感很难回答。希望把每个策略的探索，从「闭门造车」变成有对照、有样本、有预注册指标的比较。这里的主指标是**每轮 5 条的总喜欢数（likes@5）**，不以点击/停留时长当奖励，也不把逐条 verdict 上传。

### 加入之前：两次同意，默认不加入

首次启动的**《许可与隐私》**必须阅读并勾选同意，才能用 App；「加入 Agent 改进计划」是另一个**默认不勾选**的复选框。

只有你主动勾上，才会弹出字段告知：
- 给出将上传的字段和**不会上传**的字段；
- 你点「同意并加入」后回到许可页，再点「同意并继续」才会真正 enroll/sync；
- 点「暂不加入」会取消勾选；不加入就不 enroll、不联网上报、不会收到任何实验策略。

设置页的底部可看到 **已加入 / 等待连接 / 未加入 / 错误** 状态，并可**重试连接**或**退出改进计划**。退出后在下一个安全轮次（新一轮之前或启动时）恢复进入实验前的 baseline；服务端已有匿名记录目前需要管理员删除，退出不会替你清远端历史。

### 当前实现

客户端在 `ExperimentManager.java`；控制面在 `control-server/`。

1. **匿名身份。** 同意加入后调用 `POST /v1/client/enroll`，服务端生成随机 `userId` 和一次性 `clientToken`。App 之后只带 `Authorization: Bearer <clientToken>`；不在请求里自报 userId/armId，也不用 MAC、IMEI、Android ID、手机号或 B 站账号。服务端只存 token 的 SHA-256。
2. **同步策略。** `POST /v1/client/sync` 上报 `appVersion`、`platform`、`frameworks`、`capabilities`、`modelFamily`、`experimentOptIn`、`clientRevision`；服务端返回 `manifestRevision`、`safety.killSwitch`、`defaultStrategy` 和可能的 `assignment`。同一匿名用户在同一实验内的分组永久稳定。
3. **安全边界应用。** assignment 先存为 pending，**不会打断你正在看的这一轮**；启动时或一轮完成后才应用。当前客户端只接受 `framework = bililoop.v2-settings`，并检查 `minAppVersion` 与 required capabilities。允许下发的只有 5 个设置字段：`explorationMode`、`extraPreferenceNote`、`avoidTopics`、`maxDurationMinutes`、`enableWebSearch`。不能下发代码、Prompt 或任意文件。
4. **事件上报。** 策略真正应用后发一次 `exposure`（带 strategyId / strategyVersion / manifestRevision）；每完成一轮发 `round`：`roundId`、`itemsShown`、`likeCount`（本轮喜欢数）、`completed`。事件带 eventId、seq、clientTime，用本地持久队列（最多 500 条）异步上传；eventId 幂等，网络失败下次再试。没有逐条喜欢/不喜欢、BVID、视频标题、搜索词、推荐理由、Prompt、记忆、评论或弹幕原文。
5. **退出与恢复。** 退出时停止上报、清空待发队列；如果正在一轮里，本轮的实验策略会生效到结束，下个安全边界恢复 baseline。这时**不会**删除服务端已有的匿名用户与历史统计（需要管理接口单独删）。
6. **故障保护。** 服务端有全局 `killSwitch`；sync 拉不到可用 assignment 或退出后会在下个安全边界恢复 baseline。App 没有网络/没有加入计划时推荐照常工作。控制面只接收策略/匿名统计，不调用 LLM、不碰 B 站、不保存你的本地上下文或 API Key。

**v1.19.6 的实验状态机修复**：baseline 在任何 arm 应用前采集；每个 arm 都从进入实验前的 baseline 叠加，不再继承上一臂残留字段；未知 payload 字段会被拒绝而不会误记 exposure；回到前台满 15 分钟会重新同步，启动时会重试待发指标队列。多臂仿真、真实客户端推送与 baseline/opt-out 恢复的审计证据及剩余统计缺口见 [AB-READINESS-REVIEW-2026-12-22.md](docs/AB-READINESS-REVIEW-2026-12-22.md)。

**v1.19.7 的方法实验能力（已配套部署 control-server 0.3.0）**：新增 `bililoop.v3-method` framework（capability `strategy-method.v1`），可在原有 5 个 settings 之外下发受约束的 `methodId` / `methodInstructions` / `methodModeSlots` / `methodTemperature`；旧 v2 客户端自动不 eligible。客户端新增持续同步 ticker 与指标队列指数退避，溢出计数在状态中可见。服务端新增用户级 `analysis`（per-user `likesPerCompletedRound`、cluster bootstrap 95%CI、permutation p、SRM χ²）与 v3 payload 发布校验；管理 CLI/协议模板见 [方法实验手册](control-server/protocols/README.md) 与 [protocols/example-v3-method.json](control-server/protocols/example-v3-method.json)。

**v1.19.8 长历史修补**：推荐 prompt 的“已推荐 BVID”窗口由最老 80 条改为**最近 400 条**（此前 42 轮时只显示1–16轮、最近130条模型看不到，容易重复搜索被校验打回而变慢）。预取耗时（started/ready/reflect/generateMs）会随轮次持久化到 round，便于之后审计延迟趋势。

### 分组方式与当前进度

- **`between_user`（在线 A/B）**：用户 enroll 时按稳定 HMAC 分桶分到一个 arm；先分组后生成，避免把同一用户的偏好混在两个策略里。目前服务端/客户端实现的是这条路径，策略分发和指标上报都已接入客户端。
- **已部署的实验**：`exp_20261222-115143_ecf99d`（名称 `Base v2`），目前是**单臂基线**：`base-v2` v1，`explorationMode=balanced`，100% eligible opt-in 用户。它的作用是先建立基线并走通 enroll → sync → 应用 → exposure/round 链路；**单臂不代表已经能得出 A/B 胜负**。真正有对照的多臂实验要由管理员在控制面里创建策略版本和 arms。
- **`local_crossover`（作者本地盲测）**：设计上是在同一台手机、同一时间点，用本地快照在策略 A、B 之间回滚切换并盲测；服务端已有接口与计划对象，但 **Android 客户端尚未实现本地 snapshot/restore 和 crossover UI**，当前 1.19.6 不会走这条路径。

### 上报边界

| 会经 HTTPS 发到控制面 | 不会上传 |
|---|---|
| consentVersion、appVersion、platform、modelFamily、frameworks/capabilities | B 站账号/UID、Cookie、API key |
| 匿名 userId（服务端根据 token 识别）、clientToken（请求凭证） | 观看历史/收藏/稍后再看、搜索词、视频标题/BVID |
| experimentId、armId、strategyId/version、manifestRevision（exposure） | 逐条喜欢/不喜欢、推荐理由、Prompt、长期记忆 |
| eventId、seq、clientTime、kind；round 的 roundId、itemsShown、likeCount、completed | 评论/弹幕原文、IMEI、MAC、Android ID 等设备标识 |

控制面默认地址是 `https://bili.tcraft.xyz:33106`，仅用于可选的实验功能。它是个人研究项目：`clientToken` 目前在 App 私有 `SharedPreferences` 中，未做 Android Keystore 加密；enrollment 也还没有限流/Play Integrity；不要把它当 hardened 的多人实验平台。服务端接口与数据模型见 [control-server/README.md](control-server/README.md)。

---

GPL-3.0 · 非官方个人项目，与哔哩哔哩官方无关联。视频内容及版权归哔哩哔哩与各 UP 主所有。
