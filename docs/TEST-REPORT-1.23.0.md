# BiliLoop v1.23.0 发布前完整测试报告

日期：2026-12-23（Asia/Shanghai）
版本：客户端 **1.23.0 (versionCode 59)** · 服务端 **0.5.0**
APK：`BiliLoop-1.23.0.apk`，7,814,578 B，SHA256 `5114ca1b7a5d1205cd3d97f91240b41938326be946af5b1042d689b8929a1753`
结论：**全部通过**（服务端自动化、客户端构建/静态、Rhino 契约、真机端到端成功/回滚/回退/冷启动）。

## 1. 服务端测试

| 项 | 结果 |
|---|---|
| `py_compile server.py ab_admin.py` | PASS |
| `tests/test_server.py` 全部 14 组 | **ALL TESTS PASSED** |
| `tests/test_method_analysis.py` | **ALL METHOD + ANALYSIS TESTS PASS** |
| 线上 `/health` | 0.5.0, scope 三项 |
| 线上默认策略 | `base` v1，无 running 实验（测试后） |
| 更新接口 | v58 → updateAvailable=true 1.23.0；v59 → false；sha 与下载 APK 一致 |
| smoke 实验摘要 | assignedUsers=1 / exposedUsers=1 / exposure=1 |
| 老客户端排除 | 1.22.4（无 methodscript 能力）不能拿脚本 arm；1.23.0 能拿 assignment |
| methodscript 发布校验 | 缺 `strategy-script.v1`、>64000 字符、params 非对象 → 400；合法 → 200 |
| killSwitch/停止实验/default | 既有测试 PASS；默认 base 未改 |

`test_server.py` 本次新增并 PASS：`methodscript eligibility/assignment/exposure lifecycle (old client excluded)`。
另外 `methodscript strategy validation (capability + size + schema)` 也 PASS。

## 2. 客户端构建/静态/产物

- `node --check app.js`：PASS。
- `gradle clean assembleRelease --no-daemon`：**BUILD SUCCESSFUL**（43 tasks executed；lintVital 通过）。
- 产物：versionCode=59 / versionName=1.23.0；minSdk 26 / targetSdk 34；v2 签名 **Verifies**；仅 INTERNET/ACCESS_NETWORK_STATE。
- Rhino 已打进 dex（`org/mozilla/javascript/Context` 存在）。
- APK 内 `assets/BiliLoopWeb/index.html`、`app.js` 与源码大小一致（28364/122224 B）；`experimentRollbackBtn`、`/api/experiment/rollback` 均在。
- Clean 重建 APK 与已发布 APK：**所有 zip 条目内容/大小完全一致**，大小同为 7,814,578 B；仅 zip 外 v2 签名块字节不同所以 SHA 不同（签名时间非确定性），已发布包即为该源码产物。
- 包体：1.22.4 7,238,869 B → 1.23.0 7,814,578 B（+575,709 B，+7.95%）。

## 3. MethodScript 运行时契约（JVM + Rhino 1.7.15 真实依赖）

测试桩模拟宿主；**12/12 PASS**：
- ctx.plan/state/settings/favorites/llm/tool/trace 通路与 JSON 返回
- llm options（temperature/tools）正确转发
- ES6 const/let/箭头函数
- while(true) 指令数超时强制终止（400ms）
- java.* 访问被 ClassShutter 阻断
- 语法错误带 method.js 行号
- 缺少 run() 被拒
- 非对象返回值被拒
- 宿主异常透传为 JS 错误；非法 messages 被宿主拒绝

## 4. 真机端到端（测试机 M2012K11AC / Android 13 / 4fb673c2）

测试机先升级并安装 1.23.0；启动无崩溃。

### 4.1 脚本成功路径
1. 发布 `ms-smoke-v1`（`bililoop.methodscript/v1`，script 通过 `bili_search(latest=true)` 搜 3 个方向→过滤已看/超时长→逐条 `bili_video_detail`→返回 5 条）。
2. 创建仅允许测试机的单臂实验 `exp_20261223-205801_5bb65d`，客户端 sync 后为 pending（`pendingStrategyAnonId=ag_397c4dd6`）。
3. 将 round10 五条评完 → 安全边界自动切脚本；`strategySource=assignment`、`strategyAnonId=ag_397c4dd6`。
4. round11 出现：goal、searchSummary、5 条 topic（脚本验证1..5）均为脚本返回 → **MethodScript 真机生成成功**。
5. 服务端记录 exposure（smoke summary exposedUsers=1）。

### 4.2 回滚到 base
1. 调用 `POST /api/experiment/rollback` → `contextRestored=true`、`optIn=false`、assignment/strategyAnonId 清空、`lastError=已回滚到 base 方法…`。
2. 与测试前 context 备份对比：**memory / taste / rounds(1..9) / preferences 完全一致**（SHA 相同）。
3. 停掉 smoke 实验；重新 optIn+sync → `strategyAnonId=ag_6c7db259`、`strategySource=default`、assignment=null。

### 4.3 脚本抛错自动回退 base
临时注入 `function run(ctx){ throw new Error('intentional fallback test'); }` → `/api/generate` 仍成功产出 round10 base 轮（goal/topics/searchSummary 均为 base 的“创意手作/实物拆解…”），无 error；说明当轮自动回退 base 生效。随后还原 settings，`methodScript` 清空。

### 4.4 冷启动
`am force-stop` → 启动：round10/prefetch 保留、generating=false、prefetch=ready、`methodScript=''`/`methodScriptId=''`、optIn=true、base `ag_6c7db259`、updateAvailable=false；**FATAL EXCEPTION 0、WebView JS 异常 0**。

### 4.5 测试后线上/手机状态
- 服务端：running 实验 0、default `base` v1、manifest revision 41、users 5。
- 测试机：optIn=true、base default、round10 base、prefetch ready。
- 注：测试中 round10 原先的未完成内容被 base 重生成轮替换；rounds1–9 memory/taste 未变。

## 5. 未覆盖/已知限制
- 未做 Android instrumentation 自动化；客户端采用 JVM 沙箱契约测试 + 真机端到端手工用例。
- 未模拟多设备同时被分配/长时间运行；MethodScript v1 为同步 JS（不支持 async/await）。
- MethodScript v1 的 ctx 是读取 state + LLM/tools；写入 memory 等新 host capability 尚未提供。
- 尚未做外部模型/视觉输入的 host capability。
