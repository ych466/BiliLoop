# Elaina Flat Design System — 灰之魔女 · 旅行手帐（v1.9.0）

> **历史方案，已被否定：v1.10.0 已完全替代。** 用户评价 v1.9 纸质手帐“太丑、不是日漫”；当前有效规范是 [ELAINA-ANIME-UI.md](ELAINA-ANIME-UI.md)（Animagine XL 4.0 赛璐璐图 + 日漫手游 HUD + 星夜/天空小镇）。本文只保留 v1.9 当时的规则与复盘，不代表当前界面。

## 参考（只研究版式/规则，不取用图像）

- 《魔女之旅》官方动画站（[majotabi.jp](https://majotabi.jp/)）与 KADOKAWA 作品页（[魔女の旅々](https://kadokawa-animation.jp/lineup/majotabi)）：象牙白/浅灰纸底、藏青文字、紫色标签、细线框、衬线大标题，插画只占一个清晰矩形。
- Blue Archive / 二次元手游 UI：干净的几何色块、有限配色、清晰的前后层级、粗体大标题、斜切/切角与贴纸标签。
- Persona 5：只借“切纸/斜线”的图形能量，压低占比，避免做成吵闹的海报。
- BanG Dream! 女团 UI 访谈/百科：低噪白灰底，把界面元素和内容分开，突出角色立绘。
- [MindMarket flat editorial style](https://styles.refero.design/style/9130ad37-bf80-458f-b808-ac0ef6a8d1e9)：卡片靠面颜色/硬边分层，**不靠模糊投影**；paper-cut 插画、bold outlines、vivid flat fills。

## 8 条硬规则

1. **先设色板，不即兴发光**  
   - Ink `#1b2554`（藏青墨）  
   - Paper `#f6efe2` / Paper-2 `#fffaf1`（象牙纸）  
   - Wisteria `#7462b3` / Soft `#dcd3f1`  
   - Sky `#63bfe3` / Soft `#cae8f3`  
   - Moon Gold `#e4b656` / Soft `#f7dfac`  
   - Rose `#df8ca7`（仅 Like/强调）  
   页面最多同时用 4 个主色；渐变只用于视频底可读性，不用在卡片/按钮/文字上。

2. **Flat 2.0：颜色分层 + 硬边，不用 glow / blur / 彩色渐变**  
   卡片=纸面颜色 + 2px ink 边框，最多加 3–6px 的**实心偏移影**（如 `4px 4px 0 ink`）；禁止 `box-shadow` 大模糊光晕。

3. **形状系统**  
   主按钮/标签：4–10px 小圆角（不是全药丸）；卡片：直角或 8px；重要贴纸：轻微旋转 -2°~-4°；`clip-path` 切角只给少量 tag。  
   星=四角实心形，不用发光星星；圆=纯色圆；斜=单一色块，不做多层渐变。

4. **字体层级**  
   Display（首屏 H1、我的标题、BiliLoop 字标）：`Noto Serif SC/Georgia/serif`，900，紧行高。  
   正文/按钮：系统无衬线；标签：10–11px、letter-spacing .8–1.4px 的大写/小型大写。  
   标题大小只留 3 档：42 / 24 / 16。

5. **8pt 间距/对齐**  
   横向 22px 页边距；竖向右对齐到 8 的倍数（8/16/24/32）。首屏是“海报封面”：图片块、标题块、主按钮、次按钮、版权小字五层，不堆气泡。

6. **首屏 = 杂志封面，不是深色霓虹**  
   纸底细网格；插画是带 2px ink 边 + 硬偏移影的矩形照片卡（轻微旋转），背后只有 2 个扁平几何色块（wisteria 斜块 + sky 圆）。黑色文字，无光晕。

7. **主刷屏 = 动画字幕牌**  
   视频底保持暗色；UI chrome 改成“贴纸/标签”：纯色圆角小方块、藏青描边、金/玫瑰强调。不要发光渐变；给视频可读性的底部黑色线性遮罩可保留。  
   喜欢=Rose 实色（ink 字或 ivory 字），不喜欢=Deep Navy 实色 + ivory 描边；两者用硬边/4px 偏移影，不用阴影模糊。

8. **我的/历史/设置 = 纸质手帐**  
   象牙网格纸底；藏青墨文字；紫色标题小标签；白卡片+ink 边；历史/记忆卡用实心淡紫、淡金、淡蓝面分块；所有图标线性、统一 1.5–2px。

## 页面落点

- **Gate**：纸底细网格、紫色斜切块和天蓝圆（CSS 纯色形状）、略微 -2° 的伊蕾娜画片、金底“……ASHEN WITCH · ELAINA”条、藏青衬线大标题、纯藏青主按钮（金色硬影）、页脚两行版权。
- **主刷屏**：顶部头像小圆 + 衬线 BiliLoop、实色 label chips、金色进度线；推荐理由 = ivory 小方块+金✦；按钮=扁平面块+hard offset shadow；hint 用细 sans 小字。
- **Loading**：奶油纸底网格 + Q 版伊蕾娜透明贴纸（保留轻微浮动）、藏青标题；隐藏 spinner；出错时隐藏 Q 版。
- **我的**：纸底；标题前圆头像；选中 tab 用藏青底 ivory 字（平涂）；tab 底线为 ink；memory summary 用淡紫面 + ink 边 + 硬影；history cards 用 ivory 面+ink 边，experiment 标签用 flat 色块区分模式。
- **图标/头像**：沿用 elaina_icon.png / elaina-avatar.png；头像有 ink 或金圈（小尺寸）。
- **不保留**：v1.8.0 的渐变标题、金色/紫色光晕、玻璃感 backdrop blur、深紫 sheet 背景、渐变主按钮、模糊背景图（不再使用 `elaina-sheet-bg.jpg` / `elaina-gate-bg.jpg`）。

## 验收清单

- [ ] 首屏在 393×873 CSS 视口内完整、版权小字两行不溢出。
- [ ] 首屏纯色纸面，无大面积渐变/发光；几何色块是纯色；图像卡有 ink 边+硬影。
- [ ] 我的面板白纸底，所有文字对比度足够（藏青 on ivory）；tab 选中态可见。
- [ ] 主刷屏上所有标签/按钮在 1080×2400 真机截图里清楚、不挡视频/时间/进度/标题。
- [ ] 历史/记忆卡片不出现白字白底或深字深底。
- [ ] 加载页 Q 版可见，无 spinner，错误态回退正常。
- [ ] `node --check`、Android build、apksigner、真机安装；状态不变。
