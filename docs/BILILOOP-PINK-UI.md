# BiliLoop 粉白可爱 UI — v1.12.0

> 用户要求：**风格和 B 站类似的粉白可爱风格，适当有一点点二次元形象就行。** 在 v1.11 Clean Product UI 的干净骨架上换 B 站粉白系；动漫只做三处小点缀。v1.9 纸手帐、v1.10 日漫 HUD 均为历史。

## 颜色 / 形状

| Token | 色值 | 用途 |
|---|---|---|
| B站粉 | `#FB7299` | 主按钮、active、喜欢按钮、品牌图标 |
| 深粉字 | `#E25580` | 文字链接/选中 tab/完成 |
| 浅粉面 | `#FFE9F0` | 小标签、tab 条、完成按钮 |
| 淡粉提示 | `#FFF0F5` | 记忆摘要卡/登录已登录卡 |
| 粉白底 | `#FFF8FA` | 页面/我的/加载底 |
| 白 | `#FFFFFF` | 卡片、输入框、漫画式头像底 |
| 深梅字 | `#28212A` | 主文字 |
| 次字/弱字 | `#7B6E78` / `#A99BA5` | 说明/弱说明 |
| 细线 | `#F3E3E9` / `#FFD7E3` | 卡片边/头像粉线 |
| 危险 | `#D9566B` | 清空记忆/错误 |

- 圆角：主按钮 **999px 胶囊**；卡片/输入 12–16；头像圆形；Q 版贴纸 24px 圆角。
- 软阴影只用于粉色主按钮/float 小元素，无硬影、无粗描边字、无大背景图；首屏顶部是一层很浅的粉白渐变（`#FFEAF2 → #FFF8FA`）。
- 字体仍是系统无衬线、正常字重；首屏 44px 黑标题、灰字说明。整体结构沿用 v1.11（浅色、干净、克制），只调色彩与三个小动漫点缀。

## 三处“少量二次元”

1. **首屏**：64px 圆形伊蕾娜头像（白圈 + 粉色环）+ 白底粉边小气泡「今天想看点什么？✦」。只占左上一小行，不铺图。
2. **我的**：32px 小圆头像放在「我的」标题左侧。
3. **加载**：92px 圆角 Q 版伊蕾娜贴纸，放在粉色 spinner 上方；error 时隐藏。

品牌图标/favicon = 粉色渐变圆角方块 + 白色环形箭头/播放标记（BiliLoop 自己的标记，不是 B 站 logo）；首屏大图、竖排日文、漫画格、星夜背景、Q 版大贴纸、硬边 HUD 全部不显示。

## 页面落点

- **首屏**：浅粉白渐变 → 小圆头像气泡 → 粉色 BiliLoop 图标+字标 → 淡粉标签「为你的口味，找到下一段好看」→ 黑色大标题/灰色说明 → 粉色全宽胶囊 `开始刷 →` → 灰 hint → 深粉文字「设置 API / 账号」→ 灰底「本地运行 · 推荐与记忆只保存在这台手机」。
- **主刷屏**：`弹` active=粉、喜欢按钮=粉、粉色品牌图标；dislike 深色半透明、title 白、进度白细线、时间灰黑 chip；其余同 Clean 的克制层级。
- **我的/历史/设置**：淡粉白底、白卡淡粉边；tab 条浅粉，active 白底 + 粉字；完成=浅粉底深粉字；输入框白底淡粉边，focus 粉色 ring；按钮粉/浅粉/淡红；模式 chip 低饱和。
- **加载**：淡粉白底，小 Q 版贴纸 + 粉色 spinner + 黑字标题/灰字说明。
- **图标**：`res/drawable/elaina_icon.png` 内容为粉色 BiliLoop 品牌图标；`web/brand-icon.png` 256px 用于 favicon/`.brand-dot`。小头像用 `/elaina-avatar.png`，加载贴纸用 `/elaina-anime-chibi.png`。

## 代码落点

- `index.html`：`theme-color #FFF8FA`；`style.css?v=19`；新增 `.gate-cute`（头像 + 气泡）与 `.loading-cute`（92px Q 版）；其余沿用 v1.11 已正常化的文案/品牌。
- `style.css` 末尾 `v1.12.0 — 粉白可爱 · Bilibili-like pink & white` 覆盖块：重定义 clean 变量为粉白；全局粉色按钮/圆角、feed 粉、分段 tab 浅粉、字段 focus 粉、记忆卡淡粉、history 白卡淡粉边；新增 `.gate-cute-*`、`.loading-cute`、恢复 `.sheet-title::before` 小头像。
- JS 未改；v1.11 已把 gateHint 正常化。

## 验收

- Playwright + Edge 精确 393×873 DPR2.75：`docScroll=393`；`gateInner=511px`、`gateBottom=692px`（居中一屏）；`sheet=393/bodyScroll=393`；头像 naturalWidth=320、Q版 naturalWidth=500；spinner display=block；sheet 标题 `::before` display=block。
- 真机 Redmi K40 / Android13，versionCode **30** 安装成功；真机截图：粉白首屏（冷启动）、主刷屏（第23轮 1/5）、我的记忆（第22轮记忆）、我的历史（第22轮历史）；设置/加载为 Playwright 精确预览（真机设置 tab 的上一步误点仍落在记忆，待真机下一轮可补，但预览已验证）。
- 验收时状态：**第23轮 `[未评×5]`，prefetch24 generating**（force-stop 冷启动后重新开始预取）；手机留在首屏。验收后用户继续使用了手机，最终读数变成第23轮 `[0,1,0,未评,未评]`、prefetch24 `failed`（后台预取失败，不是界面错误）；前3条为用户所评，未由我新增投票。
- 交付：`dist/BiliLoop-1.12.0.apk`，SHA256 `6104879fe2d7f03413ef393e1e7da668694b3e8a9ab6dff1accc56c0285e41a1`，约 6.52 MB；桌面同名。
- 截图：[真机粉白首屏](screenshots/android-phone-v1120-pink-gate.png) · [真机粉白主刷屏](screenshots/android-phone-v1120-pink-feed.png) · [真机粉白记忆](screenshots/android-phone-v1120-pink-memory.png) · [真机粉白历史](screenshots/android-phone-v1120-pink-history.png) · [设置预览](screenshots/android-v1120-pink-settings-preview.png) · [加载预览](screenshots/android-v1120-pink-loading-preview.png) · [粉色品牌图标](screenshots/brand-icon-v1120.png)
