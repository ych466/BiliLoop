# Elaina Anime UI — 星空の魔女（v1.10.0）

> 用户否定了 v1.9 的“象牙纸 + 衬线 + 杂志手帐”：那太像纸质编辑设计，不像日漫；且 v1.8 的 AI 立绘是半写实，不是日漫。v1.10 改用 **Animagine XL 4.0 本地赛璐璐出图 + 日漫手游 HUD**。本文件是当前有效规范。

## 参考与方向

- **日漫赛璐璐原画**：粗黑线稿、少层平涂、大眼高光、发丝分块、蓝紫阴影、暖 blush；不是渐变渲染的半写实 / 3D。
- **动画分镜/漫画格**：角色画格用白底 + 3px ink 边 + 8px ink 硬偏移影；保留完整画格，不硬抠成不干净的透明边。
- **日漫手游 HUD**（Blue Archive / Persona 5 一类）：亮青、亮黄、桃粉的高饱和色卡，圆角贴纸、粗字体、硬偏移色影、图标像药丸/方块；深色视频上也要一眼能读。
- **场景感**：Animagine 出的欧式夜镇/白天小镇做全屏背景与 header，让画面先“动画”起来。
- **官方 animagine 模型**：[cagliostrolab/animagine-xl-4.0](https://huggingface.co/cagliostrolab/animagine-xl-4.0)，OpenRAIL++，由用户本地 RTX 4070 推理，非网络图库/官方截图。

## 色板（Anime Flat）

| Token | 色值 | 使用 |
|---|---|---|
| Ink | `#121a45` | 全站墨线、文字描边、硬影 |
| Paper | `#fffdf5` | 漫画画格白、卡片白 |
| Sky | `#45ccff` | 弹幕/天蓝按钮、淡蓝点阵底 |
| Blue | `#247aff` | 色影、焦点 |
| Violet | `#7862ff` | 辅助、记忆摘要淡紫底 `#dcd4ff` |
| Pink | `#ff5c9e` | 标题硬影、喜欢、重点 tag |
| Yellow | `#ffdf63` | 主按钮、active tab、Q 版阴影、进度线 |
| Mint | `#63e5c4` | 模式标签（少量） |

## 7 条硬规则

1. **先有日漫图，再谈 UI**：角色/背景必须是 Animagine XL 4.0 的赛璐璐输出（真实模型日漫图），不用半写实/Sana/Flux 写实图承担主视觉。
2. **Flat，但更 Anime**：平涂色块 + 2–3px ink 描边 + 硬色偏移影（`4px 4px 0 pink`/`3px 3px 0 yellow`），不用模糊 glow。圆角比 v1.9 更大（10–18px）像动漫手游按钮。
3. **画格 = 漫画格**：首屏 270×~395px 伊蕾娜 2D 赛璐璐画格，白底保留，3px ink 描边、8px ink 硬影、微 -1.3°；后面是黄色 16 角星爆 + 星夜小镇。
4. **标题=动画宣传字**：中文标题使用超粗无衬线，白字 + 1.3px ink 描边 + 4px 桃粉硬影；BiliLoop 字标白色粗体带 ink 影；竖排「魔女の旅々」黄色 + ink 影做画面侧标。**不再用衬线纸刊/手帐风**。
5. **双场景背景**：首屏/加载用 `elaina-anime-night.jpg`（星夜屋顶）；我的顶部用 `elaina-anime-sky.jpg`（白天小镇）+ 150px 斜切条；下方浅蓝底 `#f0f8ff` + 16px 蓝色点阵，不再用纸纹网格。
6. **主刷屏=动漫字幕 HUD**：video 上仍可读；round 文字白+ink 影；`弹` sky、`1/5` yellow、`我的` 白；喜欢 = 桃粉实色 + 白描边 + 黄硬影；不喜欢 = 天蓝 + ink 描边；推荐理由 = 白底+黄影+粉星；时间 = ink 底黄字黄边；标题白粗字+ink 影。
7. **统一描边+影的层级**：fill 同色不同层级；所有 pop 卡片硬影色只用 sky/yellow/pink/ink。状态只影响颜色，不改布局；文字对比：暗底白/黄字、浅底 ink 字；别出现白字浅底。

## 页面落点

- **首屏**：星夜小镇 full-bleed；270px 赛璐璐画格 + 黄星爆 + 粉底 `ASHEN WITCH · ELAINA` 题签；黄色 `✦ 与伊蕾娜一起...` ribbon；白粗 BiliLoop、白+粉影 H1；白描边副文案；黄色大按钮 + 粉影；白边深蓝“设置 API”；底部深蓝圆角两行版权条。
- **加载**：夜镇暗遮罩，204px Q 版贴纸（淡紫底保留，白/ink 圆角框 + 黄色硬影，轻微浮动），黄粉影标题，白副文案；不显示 spinner。
- **我的**：顶部 150px 斜切天空小镇 header，白描边大“我的”；4 个 tab（active 黄底/ink 字/粉影，其他白字半透深蓝底）；浅蓝点阵 body；淡紫摘要卡+天蓝硬影；白圆角输入+ink 边+蓝硬影；粉/白胶囊；历史白卡+sky 硬影；模式标签淡紫/淡蓝/淡黄/淡绿。
- **图标**：`res/drawable/elaina_icon.png` 换新赛璐璐头像 + 天空蓝圆角底 + ink/yellow 双层描边；`elaina-avatar.png` 换 9203 脸裁。

## 文件与验收

- 新图：`elaina-anime-panel.jpg`、`elaina-avatar.png`（覆盖）、`elaina-anime-night.jpg`、`elaina-anime-sky.jpg`、`elaina-anime-chibi.png`、`elaina_icon.png`；详见 [THIRD-PARTY-ELAINA.md](THIRD-PARTY-ELAINA.md)。
- 代码：`index.html` 换图源 + 新增 `.gate-vertical`；`style.css` 末尾 `v1.10.0 — ANIME FLAT UI · 星空の魔女` 块覆盖所有 v1.8/v1.9 残留样式；`style.css?v=17`。
- 精确视口（Playwright + Edge，393×873，DPR2.75）结果：`docScroll=393`、`gateInner=745px`、`gateBottom=761px`（一屏内）、设置 `sheet=393`/`bodyScroll=393` 无溢出。GPU 生图参数/种子见 THIRD-PARTY。
- 真机（Redmi K40 Android13，versionCode28）：首屏/主刷屏/我的记忆/历史 4 张截图；状态第22轮 `[null×5]`、prefetch23 ready；未投票/未改记忆。
- 被否定历史：v1.9 `ELAINA-FLAT-DESIGN-SYSTEM.md`（纸手帐）不再使用；该文件顶部已注明。
