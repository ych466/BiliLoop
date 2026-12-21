# BiliLoop MVP — 构建、运行与使用

> 当前是工程 MVP：已跑通 5 条一批 + 一键评价 + 真实 B 站搜索/详情/字幕校验 + 云端 Agent 工具循环 + 记忆反思 + 探索配比。已知限制见 `DEV-PLAN.md` 第 8 节。

## 1. 构建

在本机（已带本地 `.dotnet` 与 `libmpv`）：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/build.ps1
```

应看到 `0 个警告 / 0 个错误`。

普通开发机需要：

- Windows 10/11 x64、.NET SDK 10（`global.json` 要求 10.0.402，可按 latestFeature 滚动）；
- `BiliDesk/BiliDesk/libmpv/win-x64/libmpv-2.dll`（按基座 README 的 shinchiro 构建放置）；
- Visual Studio 可选；命令行 `dotnet build BiliDesk/BiliDesk.sln -c Release` 即可。

## 2. 运行

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-dev.ps1
```

- **纯模式**：启动直接进入 BiliLoop 本轮页；基座首页/动态/我的等普通浏览入口已隐藏，也不会在后台加载这些页面。页面只保留 `本轮 / 记忆 / 设置 / 历史` 四个实验功能标签。`-Loop` 参数仍可传，但已无需使用。
- **手机网页服务随应用自动启动**（端口 5080，若占用自动尝试后续端口）；在设置页的“手机网页版”区域可以看到完整地址并复制。也可用 `-WebOnly` 仅启动本地手机服务（无窗口，测试/后台用）。
- `-DataDir <路径>` 可把全部本地数据放到指定目录（开发/测试用）；默认使用基座的 `%LocalAppData%\BiliDesk`。
- 设置页保留了可选的“登录 B 站账号”按钮（用于收藏夹冷启动与只读观看历史/稍后再看）；不登录也可以搜索、生成和播放。BiliLoop 的“设置”页需填云端 API。

## 3. 设置云端模型

进入 `实验 → 设置`：

- **Base URL**：OpenAI 兼容 Chat Completions 接口；例如 `https://api.deepseek.com/v1`（兼容 DeepSeek / OpenAI 风格网关）。如果粘贴的是完整 `/chat/completions` 地址也接受。
- **API Key**：只保存在本机 `loop-settings.json`（不进日志、不进导出）。MVP 暂未接 Windows 凭据管理器，不要分享设置文件。
- **模型名**：如 `deepseek-chat`、`gpt-4o-mini` 或其他支持 function/tool calling 的模型。
- **允许联网搜索**：Bing / DuckDuckGo HTML 搜索 + 网页读取（best-effort，无额外 key）。
- 默认：单条 ≤20 分钟、探索“平衡（3 延续 + 1 边界 + 1 惊喜）”；可改“保守/好奇”或关联网搜索。

> 模型必须支持 OpenAI 风格 `tools` / `tool_calls`（Agent 依靠它调用 B 站搜索、详情、字幕、评论、联网搜索等）。不支持工具调用的模型无法完成一轮。

## 4. 一轮怎么用

1. 点击 `生成第 1 批 5 条`。等待 Agent 搜索与校验（mock 测试约数秒；真实模型/网络可能需要几十秒到几分钟）。
   若已登录 B 站，第 1 轮会先只读收藏夹作为冷启动种子；若未登录则做 5 条纯探测。登录后想从收藏夹重来，可在设置页点“重置实验（清空轮次和记忆，保留设置）”。
2. 卡片顶部是大封面（带时长角标）；点封面或 `▶ 观看` 会用基座原生播放器打开。每条视频只强制点一下：`好看 1` / `不好看 0` / `不想看`。点完立即保存。
3. 想补原因再点 `＋原因（可选 · 可稍后补）`：选标签、写一句；不想写完全跳过。
4. 5 条都有判断后，下方 `提交本轮，生成下一轮` 可点；可顺手选本批最值得留/最不想再看到（可不选）。
5. 提交后：本轮进入“历史”，Agent 做一次记忆反思，并开始下一轮；`记忆` 页可看学到什么、删除单条偏好、清空记忆；`历史` 页可在提交后补原因。

## 5. 手机网页版（同一 Wi-Fi）

1. 电脑与手机连接同一个 Wi-Fi；电脑运行 BiliLoop（`scripts/run-dev.ps1` 或桌面快捷方式），保持应用在托盘/窗口运行。
2. 电脑打开 `设置` 页，找到“手机网页版”地址框，点 **复制手机版地址**。地址形如 `http://192.168.x.x:5080/?token=...`。
3. 把完整地址发到手机（或手输），用手机浏览器打开。第一次点一次 **开始刷**（手机浏览器要求一次手势才允许带声音自动播放）；之后一屏一条自动播。
4. 底部只有 **喜欢 / 不喜欢** 两个按钮；点完自动切下一条。直接 **上滑** 也会把当前条记为不喜欢并到下一条；下滑可回看上一条（已记录的状态保留）。没有“不想看”“原因”“标签”“最佳/最差”“提交本轮”。
5. 第 5 条评完（或上滑划走）后自动：记忆反思 → Agent 生成下一波 → 页面自动加载第 1 条。生成期间显示 loading，可能几十秒到几分钟，不要重复点；完成前不要关闭电脑上的 BiliLoop。
6. 如果手机打不开：确认电脑 Wi-Fi 地址与设置页显示一致；Windows 首次可能弹防火墙，需允许 **专用网络**。只支持同一局域网，不暴露公网；完整地址含配对 token，不要发给别人。

说明：

- 视频用 B 站官方嵌入播放器（`player.bilibili.com`），不下载/转存。B 站多数为 16:9 横屏，布局为深色模糊背景 + 居中 16:9 视频；不同的 B 站片源/手机浏览器可能显示播放器自带的高清提示或“打开 App”条。
- 手机浏览器限制带声音的自动播放，所以首次需点一次“开始刷”；之后由页面自动播和切换。若某条一直停在加载，检查手机网络/浏览器是否拦截了 B 站 iframe。
- 电脑桌面端和手机端共用同一个 `LoopAppService` 状态；窗口重新激活时桌面会自动同步。建议主要用手机刷，桌面保持服务运行即可，避免两边同时点。
- 当前不做账号系统/公网云部署；局域网 token 存在 `BiliLoop/web-token.txt`，手机地址存放在浏览器 sessionStorage。
- 仅测试本地服务（无桌面窗口）：`scripts/run-dev.ps1 -WebOnly -DataDir <目录>`，会尝试 5080–5090 中的空闲端口。

## 6. 开发测试 / mock 模型

没有真实 API Key 时可用仓库内本地 mock（只脚本化 tool calls；B 站工具仍真实运行）：

```powershell
python -u .tools/mock_llm_server.py --port 8765
```

另开终端启动应用，`-DataDir .runtime-data`（或手工在设置页填 `http://127.0.0.1:8765/v1`、任意 key、model `mock-agent`）。

Core 单元测试（无额外 NuGet 依赖）：

```powershell
dotnet run --project BiliDesk/BiliLoop.Tests/BiliLoop.Tests.csproj -c Release
```

本机（使用仓库的本地 .NET 10）可直接运行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-core.ps1
```

## 7. 数据文件

位于数据目录的 `BiliLoop/`：

- `loop-state.json`：当前批次、历史轮次、长期记忆；
- `loop-settings.json`：模型/约束/API Key；
- `ledger.jsonl`：追加式事件账本；
- `exports/`：脱敏导出（API Key 为空）。
- `web-token.txt`：手机网页版局域网配对 token；
- `mobile-web.log`：手机服务启动/生成失败日志（不含 API Key）。
