# 伊蕾娜主题素材与 AI 生成说明（v1.10.0，本地非商业同人）

> **当前状态（v1.12.0）：界面回到少量二次元点缀。** 用户最后要求“B 站类似的粉白可爱风 + 适当有一点点二次元形象”。Clean UI 骨架+粉白配色见 [BILILOOP-PINK-UI.md](BILILOOP-PINK-UI.md)。当前界面只使用：首屏 64px 圆头像与「我的」32px 圆头像（`elaina-avatar.png`）、加载页 92px Q 版贴纸（`elaina-anime-chibi.png`）；旧的 AE 动漫画格/夜景/天空/竖排/漫画 UI 仍保留在 assets 但不再渲染。品牌图标/favicon 为自制粉色环形播放标记；以下版权提示仍适用于这两张 AI 小图及其余历史素材。v1.11 曾完全去二次元（历史，见 BILILOOP-CLEAN-UI.md）。

## 角色与版权

- 主题角色：**伊蕾娜 / Elaina**，出自《魔女之旅》（魔女の旅々）。原作：白石定规；插画：あずーる；出版/动画相关权利归 KADOKAWA 及动画制作委员会等权利人所有。
- 本项目的图片是**AI 生成的同人二创**，不是官方图，也不代表官方授权、合作或背书。
- 当前用途：用户本机 Android App 主题 + 计划中的 B 站**非商业项目展示视频**；首屏已放置：
  `伊蕾娜 /《魔女之旅》版权归原作者及制作委员会所有 · 非官方同人 · AI 生成素材 · 非商业展示`
- 如果要公开分发带伊蕾娜素材的 APK/源码、商用、接广告或售卖，请先确认权利人的二创/公开使用规则；不要用“非商业”代替授权。`魔女之旅`、伊蕾娜不是本项目原创角色。
- v1.7.3 使用的 22/33 官方图已从资源目录和 APK 移除；见 [THIRD-PARTY-2233.md](THIRD-PARTY-2233.md)。

## v1.10.0 日漫风重做：Animagine XL 4.0（本地 GPU）

- v1.8/v1.9 使用的是 Pollinations 的 Sana/ Flux 半写实 AI 图，用户反馈“不日漫、太丑”。**v1.10.0 不再使用那套图做主视觉。**
- 改用 [Cagliostro Lab / Animagine XL 4.0](https://huggingface.co/cagliostrolab/animagine-xl-4.0)：基于 SDXL 的日系动漫微调模型（模型卡：8.4M anime images，OpenRAIL++ license）。
- 从 hf-mirror 下载 diffusers 组件到 `bili-rec/.tools/models/animagine-xl-4.0`（不打包、不推远端）；在本机 **RTX 4070 12G** 上用 `diffusers==0.30.3` + CUDA torch 2.2.1 跑推理。
- 参数：832×1216（竖）、28 steps、CFG 5、Euler Ancestral、FP16、种子 9201/9202/9203/9301/101/102；输出为日漫赛璐璐平涂粗线稿（不是写实/3D）。
- 提示词（角色立绘）：`1girl, solo, elaina \(majo no tabitabi\), majo no tabitabi, safe, witch hat, purple eyes, long silver hair, looking at viewer, gentle smile, white collared shirt, blue ribbon, black cloak, blue gem brooch, hand on hat, cowboy shot, standing, white background, simple background, cel shading, flat color, bold lineart, anime key visual, masterpiece, high score, great score, absurdres`
- 负面词：`lowres, bad anatomy, bad hands, text, error, ... realistic, photorealistic, 3d, cgi, nsfw, multiple girls, scenery`（README 官方推荐负面 + 反写实补充）。
- 输入仅文本标签；**没有上传用户照片、记忆或 B 站账号数据**。提示词/种子/候选全部在 `bili-rec/.tools/elaina2/`（不打包）。

## 当前实际进入 APK 的素材

| 资源（assets/BiliLoopWeb 或 res/drawable） | 来源/处理 | 用在哪里 |
|---|---|---|
| `elaina-anime-panel.jpg`（832×1216，JPG） | 立绘候选 9201 原图，白底保留成漫画画格；JPG q90 | 首屏日漫伊蕾娜主视觉画格 |
| `elaina-avatar.png`（320×320） | 候选 9203 的脸/帽檐裁切，重存自 `elaina-anime-avatar.png` | 顶栏/BiliLoop 头像、我的页标题头像、favicon |
| `elaina-anime-night.jpg`（约1100×752） | `night-town` 背景（seed 102），无人物 · 夜间欧式屋顶/星空，下采样 JPG | 首屏全屏背景、加载页全屏背景 |
| `elaina-anime-sky.jpg`（约1100×752） | `sky-town` 背景（seed 101），无人物 · 白天欧式小镇，下采样 JPG | 我的面板顶部天空小镇实景条 |
| `elaina-anime-chibi.png`（500×500） | `chibi-xl-9301` 的 Q 版（seed 9301），保留淡紫贴纸底并缩放到 500 | 加载页 204px 圆角贴纸卡（边框/黄硬影） |
| `res/drawable/elaina_icon.png`（432×432） | 新日漫头像缩放 + 天空蓝圆角底 + 深蓝/黄双层描边；Manifest `icon`/`roundIcon` | Android 启动图标 |

旧 v1.8/v1.9 的 `elaina-hero.jpg`、`elaina-gate-bg.jpg`、`elaina-sheet-bg.jpg`、`elaina-chibi.png` 及未完成的透明抠图 `elaina-anime-hero.png` 仍在 assets 目录中，但当前 CSS/HTML 已不引用（不再显示半写实图）；后续清理需重新 build/verify。

## 设计与检查

- 设计规则/参考/色板见 [ELAINA-ANIME-UI.md](ELAINA-ANIME-UI.md)。
- 先本地 Playwright（Edge）精确 393×873 CSS 视口、DPR 2.75 预览三张；再真机 Redmi K40 / Android 13 安装（versionCode 28）截图确认：
  - 首屏：[android-phone-v1100-anime-gate.png](screenshots/android-phone-v1100-anime-gate.png)
  - 主刷屏：[android-phone-v1100-anime-feed.png](screenshots/android-phone-v1100-anime-feed.png)
  - 我的·记忆：[android-phone-v1100-anime-sheet.png](screenshots/android-phone-v1100-anime-sheet.png)
  - 我的·历史：[android-phone-v1100-anime-history.png](screenshots/android-phone-v1100-anime-history.png)
  - 设置/加载为精确预览：[设置预览](screenshots/android-v1100-anime-settings-preview.png)、[加载预览](screenshots/android-v1100-anime-loading-preview.png)
- 验收状态：第22轮 `[null×5]`、prefetch23 ready；安装只回到首屏，没改评价/记忆。真机首屏截图完整，版权小字两行未溢出。
- 历史：v1.8 深色星夜（未真机装）→ v1.9 纸质扁平手帐（真机 code27，被用户评价“太丑、不是日漫”）→ v1.10 日漫赛璐璐灵动/漫画 UI（真机 code28，当前交付）。v1.9 的规则稿见 [ELAINA-FLAT-DESIGN-SYSTEM.md](ELAINA-FLAT-DESIGN-SYSTEM.md)，仅作被否定的历史方案。
