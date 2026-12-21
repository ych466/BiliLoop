# BiliLoop

独立 Android 的 B 站「一人一条」推荐实验客户端：全屏竖刷、只判断喜欢/不喜欢、能真实搜索核验 B 站视频的 Agent、可接第三方 OpenAI 兼容接口的推荐引擎。**所有逻辑都在手机里运行，不需要电脑或自建服务器。** 当前源码版本 **v1.13.0（versionCode 31）**：B 站粉白 UI + 算法 v2（证据账本 → 信念 → 动态预算 → 记忆）。

![BiliLoop Android 粉白首屏](docs/screenshots/android-phone-v1120-pink-gate.png)

> 非官方、非商业的开源项目，与哔哩哔哩官方无关联。视频内容及版权归哔哩哔哩与各 UP 主所有。

## 功能

- 原生 Media3 ExoPlayer 全屏自动播放；一屏一条，喜欢/不喜欢，上滑 = 不喜欢并到下一条。
- 登录 B 站后优先请求 WBI 签名的 **DASH 高清流**（实际可用档位取决于账号、视频与 CDN 镜像；实测播放过 1080P/60fps 与 720P），镜像全部不可达时自动回退 HTML5 MP4。
- **弹幕**：按播放进度同步、本地时钟插值（真机约 61fps）；顶栏“弹”可开关。
- **Agent 工具**：B 站搜索、相关视频、视频详情（含章节与字幕摘录）、评论、弹幕抽样、联网搜索、记忆检索、收藏夹/观看历史（只读）、提交校验。OpenAI 兼容的 Chat Completions + tool calling。
- **长期记忆 v2**：用户 1/0 与观看证据由代码写成 `evidenceGrade`，`TasteLedger.java` 按领域/形式/主题计数得到 `trusted / candidate / parked / watch` 信念；LLM 只写短叙事、未决问题与查询词，不再能重写 traits 或强度。`我的 → 记忆` 可查看、删除单条、清空全部；`历史` 查看已提交轮次与结果。
- **动态实验预算**：每轮有主问题 Q 和模式名额（`exploit / adjacent / explore / probe`）；只有 trusted 才分配 exploit，explore 按探索档位 1/2/3，不再强制 fun/wildcard。`predictedLike` 只记录，校准前不当决策信号。
- **异步一轮预取**：观看第 N 轮时后台已生成好第 N+1 轮；第 5 条反馈后立即切换，同时后台反思第 N 轮并预取第 N+2 轮。只有首次建立反馈后需要等一次。
- **下一条预热**：同轮下一条提前解析 DASH 地址与镜像，并缓存视频 2.5MB/音频 600KB 首段，上滑更快起播。
- **可改票 / 撤回**：当前未完成轮内，已评视频可直接反向改票；顶栏 `↩` 撤回上一票。
- 推荐理由默认折叠；点标题旁的 `推荐理由` 才展开，切条自动恢复隐藏。
- 设置：Base URL、API Key、模型、时长、探索档位、联网搜索、额外口味、排除题材；连接测试与重置实验。

详细安装、架构、限制及逐版本真机验证见 [docs/ANDROID-APK.md](docs/ANDROID-APK.md)。算法见 [docs/ALGORITHM-V2-DESIGN.md](docs/ALGORITHM-V2-DESIGN.md)，UI 与素材说明见 [docs/BILILOOP-PINK-UI.md](docs/BILILOOP-PINK-UI.md)、[docs/THIRD-PARTY-ELAINA.md](docs/THIRD-PARTY-ELAINA.md)。

## 安装

- 系统：Android 8.0+（minSdk 26，targetSdk 34）。
- 仓库不提交 APK（`.gitignore` 排除 `dist/`、`*.apk`）；可从 [Releases](https://github.com/ych466/BiliLoop/releases/latest) 下载已发布的签名 APK（Releases 可能落后于 main），或用下方源码构建。
- 首次打开在 App 里填第三方 OpenAI 兼容 API 的 Base URL / API Key / 模型。
- B 站登录可选：`我的 → 账号 → 生成登录二维码`，用哔哩哔哩手机 App 扫码。登录后可用收藏夹/历史、字幕和更高清晰度。

## 从源码构建

需要 JDK 17、Android SDK Platform 34 + Build-Tools 34.0.0、Gradle 8.7（仓库包含 wrapper）。

```powershell
# android/BiliLoopAndroid/local.properties 中写入 sdk.dir=<Android SDK 路径>
cd android/BiliLoopAndroid
.\gradlew.bat :app:assembleDebug
```

带签名的 Release 构建：在 `android/BiliLoopAndroid/keystore.properties` 配置自己的 keystore（字段：`storeFile`、`storePassword`、`keyAlias`、`keyPassword`），然后运行 `gradlew.bat :app:assembleRelease`。**不要把 keystore 或 `keystore.properties` 提交到 git**——仓库的 `.gitignore` 已排除它们。也可用仓库的 `scripts/build-android.ps1`（需要 `JAVA_HOME`、`ANDROID_HOME`）。

## 架构速览

| 层 | 文件 | 作用 |
|---|---|---|
| Android 宿主 | `MainActivity.java` | ExoPlayer + 透明 WebView；`BiliApp` 原生桥：`playVideo` / `preloadVideo` / 暂停 / 恢复；Media3 `SimpleCache` 首段预加载；DASH 失败自动回退 |
| 本机 HTTP + UI 服务 | `LocalHttpServer.java` | 只绑定 `127.0.0.1` 的随机端口，随机 token 校验；静态页面 + JSON API |
| 引擎 | `LoopEngine.java` | 本机状态、反馈、本轮改票/撤回、异步预取流水线、崩溃恢复、记忆/历史/设置/账号 |
| 证据/信念账本 | `TasteLedger.java` | evidenceGrade、domain/format 计数、belief 状态/后验/幂等回填、动态模式预算、旧 memory 迁移 |
| Agent | `LoopAgent.java` + `Prompts.java` + `OpenAiClient.java` | 真实 B 站候选搜索与核验、评论/弹幕/章节/字幕工具、动态实验卡；反思只输出叙事；校验恰好 5 条与模式名额 |
| B 站客户端 | `BiliClient.java` | 搜索、详情、字幕章节、评论、弹幕、观看历史、收藏夹、WBI 签名、播放地址、扫码登录、Cookie |
| 界面 | `assets/BiliLoopWeb/` | 全屏竖刷卡、弹幕、理由折叠、改票/撤回、我的面板（记忆/历史/设置/账号） |

状态保存在 App 私有目录 `files/BiliLoop/`（`state.json`、`ledger.jsonl`、`bili-cookies.json`）；不会上传到任何自建服务器。`state.json` 含代码维护的 `taste` belief ledger 与压缩后的 memory 视图；旧 traits 会在首次启动自动迁移。

## 隐私与安全

- 仓库**不包含** API Key、B 站 Cookie、个人数据、签名 keystore 或构建工具链。
- API Key 与 B 站 Cookie 保存在 App 私有目录，未额外做 Android Keystore 加密（依赖系统应用沙盒）；请使用自己的 Key 并在设备上妥善保管。
- 本 App 只通过本机 loopback HTTP 给 WebView 提供 UI，随机端口 + 随机 token，不是公网服务。
- Agent 会访问第三方模型接口、B 站公开接口与可选搜索；请自行评估所用服务条款与费用。
- 视频播放与 DASH 地址来自 B 站网页端接口，接口/CDN 变动可能导致失败或清晰度变化；本应用不提供视频下载、离线缓存整片或绕过付费/登录权限的功能。

## 已知限制

- 只有 Android，无 iOS；无 App 账号系统/多用户/云同步。
- 异步预取是一轮滞后：第 N+1 轮基于更早已确认的反馈生成，口味适配会晚一轮；第 1 轮结束后的首次第 2 轮生成仍需一次等待。
- 改票/撤回仅限当前未完成轮；已提交轮次不会回改（保证记忆与预取一致）。
- 弹幕同屏最多 24 条、每帧最多新生成 2 条；下一条只预热首段（视频 2.5MB/音频 600KB）。
- 推荐由第三方模型自行搜索、核验并产生，可能有误；请把模型费用与 B 站接口限流考虑在内。
- 信念状态/阈值是当前设计的透明启发式（Beta(1,9) 仅参考），单用户小样本不做统计显著性结论；critic rubric 仍为 shadow。
- 当前 UI 的粉色/小头像/小 Q 版是自制 AI 素材主题，不是 B 站官方 UI/素材；角色版权与 AI 同人说明见 docs/THIRD-PARTY-ELAINA.md，公开分发前请自行确认授权范围。

## 许可与致谢

- 本项目以 **GPL-3.0** 发布，见 [LICENSE](LICENSE)。
- Android 版的接口方案与推荐/记忆设计参考并改写了 [ABING1111/BiliDesk](https://github.com/ABING1111/BiliDesk)（GPL-3.0）与公开 B 站网页接口；不是把 BiliDesk 桌面源代码整包移植。
- 依赖：AndroidX Media3（Apache-2.0）、ZXing core（Apache-2.0）。感谢这些开源项目。
