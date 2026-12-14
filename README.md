# ECList

为 Android 9 及以上手机打造的本地记账应用，开发者为 Evrain。适配 iQOO Neo9S Pro 的竖屏体验。

**目前已完成** 手工收支、医疗与日常消费分类、微信支付宝银行卡账户和余额、自动计算余额、月支出概览、分类环图与占比、近七日柱状图、账单更正和删除、收支通知识别与待确认。

账单保存在手机本地 SQLite，不上传网络。自动识别仅在你主动授予安卓通知使用权后读取通知，初次使用默认关闭。系统或支付应用不发扣款通知时，需手动记账。银行短信未获授权读取。通知只用于识别。自动识别记录需要本人确认账户，确认后才改变余额。手工记账立即改变对应账户余额。账户页支持调整余额。通知使用权可随时撤销。

## Windows 上构建

安装 OpenJDK 17 或以上并联网，在 PowerShell 运行

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\build.ps1
```

脚本按 SHA-1 验证 Android 35 构建工具和 API，用 JDK 签署并验证 APK，生成 `dist/ECList.apk`。本地发布签名保存在 `%USERPROFILE%\.android\eclist\`。请保管 `release.p12` 和 `release.pass`，否则不能原位升级已安装的版本。

## GitHub

仓库地址 https://github.com/Ev-rain/ECList 。在 PowerShell 中运行 `gh auth login -h github.com -p https -w`，选择使用浏览器登录。将终端显示的一次性验证码输入 GitHub 设备登录页面，登录有仓库写入权限的账号，并确认授权 Codex 或 Git Credential Manager。网页提示完成后回到 PowerShell，运行 `gh auth status` 确认已登录，再在项目目录运行 `git push -u origin main`。设备码只在 GitHub 官方页面输入，不要发给别人。

## 手动安装

将 `dist/ECList.apk` 传到手机并打开，允许安装此来源的应用。进入「账户」→「自动记账设置」，进入安卓「通知使用权」开启「ECList · 支付识别」。iQOO 系统也可在系统设置搜索「通知使用权」。请同时允许本应用发送通知。

## 支持范围

通知格式依赖微信、支付宝和银行使用的 Android 通知内容。应用提供待确认、手动添加、编辑和删除。仅有消费账单通知的支付应用会自动记入。收款和退款通知跳过。微信和支付宝付款方式如果无法从系统通知确定，自动记录会先作为待确认事项，记账前应确认账户。

## 项目布局

- `java/` 原生 Android Activity、SQLite 账本及支付通知监听器
- `res/` 主题和应用图标
- `build.ps1` 在 Windows 上下载、校验并构建 Android APK
- `tests/` 检查构建产物与关键功能的验证脚本
