# BiliLoop Clean Product UI — v1.11.0

> **历史方案，已被 v1.12.0 替代。** 用户最后要求“风格和 b 站类似的粉白可爱风格，适当有一点点二次元形象就行”。v1.12 保留 Clean 的干净结构，改为 B 站粉 `#FB7299` + 浅粉白 `#FFF8FA`，并加三处小动漫点缀（首屏 64px 头像气泡、我的 32px 头像、加载 92px Q 版）。当前规范见 [BILILOOP-PINK-UI.md](BILILOOP-PINK-UI.md)。本文仅作 v1.11 历史记录。

> 用户最终反馈：不需要二次元主题，也不要皮肤/手帐/漫画，只要一个**正常、简洁、美观的 App**。v1.11.0 清掉 v1.8–v1.10 的所有主题化装饰，按主流内容类 App 的产品 UI 重做。v1.9 纸质、v1.10 日漫稿均为被否定历史。

## 设计原则

1. **中性画布 + 一个 accent**：`#F7F7F9` 页面底、`#FFFFFF` 表面、`#17181C` 主文字、`#6D6D7B` 次文字、`#E7E7ED` 分隔线、`#6C5CE7` 唯一主色（淡色 `#E9E5FF` 只做弱强调）。没有图案、照片背景、彩条、星爆。
2. **系统字体与正常字重**：`system-ui / Segoe UI / Roboto / Noto Sans SC`；标题 650–750，正文 400–500，不使用描边字、硬投影字、粗黑海报体。
3. **正常组件**：主按钮=紫色圆角 15px 高对比实心、轻微阴影；次操作=文字按钮；卡片=白底 1px 淡边、12–16px 圆角、不做硬偏移影；tab=灰底分段控件（选中白底轻阴影）；输入框=白底细边、focus 用 3px 淡紫 ring。
4. **克制层级**：主刷屏视频上只用半透明深色控件 + 白色文字（Shorts/Reels 式）；底部投票喜欢=紫色实心， 不喜欢=半透明深色；标题/元数据靠亮度层级不靠花哨色。
5. **文案正常化**：首屏标签「为你的口味，找到下一段好看」，正文「点击开始后自动播放，可随时暂停或跳过」，底部「本地运行 · 推荐与记忆只保存在这台手机」；去掉动漫人物/生图版权装饰条（当前界面已无 Elaina 图）。
6. **状态清楚**：按钮 active/disabled、输入 focus、错误红、成功绿（低饱和），不依赖装饰；loading 只一个紫色 spinner + 两行文字。

## 色板与尺寸

- Background `#F7F7F9` · Surface `#FFFFFF` · Text `#17181C` · Text2 `#6D6D7B` · Text3 `#9696A4`
- Line `#E7E7ED` · Accent `#6C5CE7` · Accent soft `#E9E5FF` · Tint `#F4F2FF` · Danger `#D1495B`
- 页面横向 26px；按钮高 50–54px；圆角按钮 15、输入/卡片 12–16、tab 12/9；主按钮阴影 `0 6px 18px rgba(108,92,231,.24)`（轻，不硬）。
- 旧 Elaina/Anime 素材仍留在 assets 作为历史，但 v1.11 的 HTML 已删掉首屏动漫画格、竖排「魔女の旅々」和加载 Q 版 DOM；当前页面不引用任何 Elaina 图或纹样。

## 各页落点（v1.11.0）

- **首屏**：浅灰全屏；从上到下 = 品牌图标（新紫色圆角方块环形播放标记）+ BiliLoop 26px；淡紫小标签；44px 大标题「一条一条刷。」；灰色两行说明；紫色全宽 `开始刷 →`；居中灰 hint；紫色文字「设置 API / 账号」；居中「本地运行 · 推荐与记忆只保存在这台手机」。一屏居中，留白充足。
- **主刷屏**：视频满屏；顶部 BiliLoop 白字 + 白色环形品牌圆角标；撤销/弹幕/我的 = 36px 半透明深色圆角按钮；round 文案白色 .74；计数/弹幕激活=紫色；进度白色细线；时间小深色 chip；标题白色 650；推荐理由深色半透明小按钮；喜欢=紫色实心 + 白色心，不喜欢=半透明深底；hint 淡灰。
- **我的**：浅灰底、无 header 图；标题「我的」28px 黑色；完成=淡紫胶囊文字；4 等分灰底 segmented tab（active 白底轻阴影）；正文白卡/淡紫摘要卡；输入白底细边；底部可用区安全。
- **历史/设置/账号**：白卡、淡描边；历史实验块浅灰；模式标签是低饱和淡蓝/紫/黄/绿小圆角 chip；按钮主紫、次浅灰、危险淡红灰底；无粗描边。
- **加载**：浅灰底；34px 浅灰环 + 紫色旋转弧；标题「正在找下一波…」21px 黑字；body 灰色两行；error 时 spinner 隐藏并显示紫色按钮。

## 新品牌图标与文件

- `res/drawable/elaina_icon.png`（432×432）**内容已换成新 BiliLoop 品牌图标**（紫蓝渐变圆角方块 + 白色环形箭头/播放标记），文件名沿用 Manifest 引用；`web/brand-icon.png` 为 favicon/`.brand-dot` 源。
- HTML 改动：`theme-color #F7F7F9`、favicon `/brand-icon.png`、`style.css?v=18`、`app.js?v=12`；删除 `.gate-mascot`/`.gate-vertical`/`.loading-chibi` DOM；标签/版权文案正常化。
- CSS：`style.css` 最末 `v1.11.0 — CLEAN PRODUCT UI · BiliLoop` 块，覆盖之前所有主题残留；旧主题块保留仅历史。
- JS 仅改一行门文案：`gateHint` → 「点击开始后自动播放，可随时暂停或跳过。」

## 验收

- Playwright + Edge 393×873 CSS 视口，DPR2.75：`docScroll=393`；`gateInner=423px`，`gateBottom=648px`（垂直居中、一屏）；`sheet=393/bodyScroll=393`；loading spinner computed `display:block`；sheet title computed `rgb(23,24,28)`。
- 真机 Redmi K40 / Android 13，versionCode **29**：安装成功；真机 gate / feed / settings / memory / history 截图确认 Clean UI；状态第22轮 `[1,0,未评,未评,未评]`、prefetch23 ready（用户已评前两条；我未投票）。
- 当前交付：`dist/BiliLoop-1.11.0.apk`，SHA256 `e8a611c4179b97b0ee7076fc8ed55bed4e8af3d012c16e90d46f3cd65eabfb70`，约 6.52 MB。桌面副本同名。
