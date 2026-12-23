# BiliLoop v1.24.0 正式发包测试记录

日期：2026-12-23（Asia/Shanghai）
版本：客户端 **1.24.0（versionCode 61）** · 服务端 0.5.1
APK：`BiliLoop-1.24.0.apk`，7,817,942 B，SHA256 `3609017644e62e38467c13d96b02ca0e2c4a8f7e00fb691e88e198d16971a176`
结论：**1.24.0 正式发包构建、云端版本推送、手机端自动更新检测全部验证通过。**

## 发包内容
- 与 1.23.1 安全加固版同源（MethodScript 离线签名 + 最小权限 + 回滚）；仅版本号/versionCode 变更。
- 安全测试结果见 `docs/TEST-REPORT-1.23.1.md`（服务端 14 组、JVM 验签 6/6、运行时 13/13、真机 signed E2E/tamper/rollback 全过）。

## 1.24.0 构建/云端
- `assembleRelease` 成功；versionCode=61 / versionName=1.24.0；v2 签名 Verifies；7,817,942 B。
- 服务端 app_releases 登记 61/1.24.0；上传 `/downloads/BiliLoop-1.24.0.apk`。
- 公网 update：`versionCode=60` → `updateAvailable=true, latest=1.24.0`；`versionCode=61` → false。
- GitHub Release v1.24.0 latest，资产 sha 与本地一致。
- 线上 default=`base` v1、running=0、killSwitch=0。

## 手机端自动更新检测
- 自动检测验证时手机仍为 **1.23.1（60）**（本助手未安装 1.24.0，仅重启 App + 截图/查询）。
- 当时 `remindersEnabled=true`、`autoCheckAllowed=true`；线上日志见 `/v1/app/update?versionCode=60&versionName=1.23.1` 请求（21:42:56 / 21:43:30 / 21:43:32）。
- 重启 App（仍在1.23.1）后，设置→检查更新显示：
  - 当前版本 `v1.23.1 (60)`
  - `发现新版本 v1.24.0 (61)` + 1.24.0 release notes
  - “下载新版本”按钮可见
- 本助手未点击“下载更新”、未执行 `adb install`。
- **2026-12-23 21:44:06**：手机 `lastUpdateTime` 变为 21:44:06，`installerPackageName=com.miui.packageinstaller`；随后 dumpsys 显示 **1.24.0 (61)**。这是用户侧通过系统安装器完成的更新（并非本助手操作），说明从“检测到新版本 → 用户下载安装”闭环成功。
- 更新后手机当前为 1.24.0(61)；App 仍以 base 默认策略运行。

## 备注
- 云端保留 1.23.0/1.23.1 历史 release；latest 指向 1.24.0（61）。
- 本版本不改服务端代码/版本（仍 0.5.1）。
