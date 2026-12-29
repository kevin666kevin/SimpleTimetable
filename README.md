# 简课表（SimpleTimetable）

简洁、无广告、纯本地存储的大学课表软件，包含 **Android（Kotlin + Jetpack Compose）** 与 **iOS（SwiftUI）** 双端源码，两端 JSON 备份完全互通。

## 主要功能

- **周课表视图**：按周左右滑动切换、非本周课程灰显或隐藏、多课重叠 `+N` 角标与选择、当天高亮、点击空白格快速加课、自定义背景图与透明度。
- **今日视图**：今天 / 明天切换、正在上课与下节课实时倒计时。
- **多种导入方式**：
  - **教务系统网页导入**：内置 WebView 手动登录（支持校园网/VPN/验证码，不保存账号密码，可一键清除登录态），点击按钮提取当前页课程并核对后导入。
  - **离线图片识别导入**：安卓端内置 ML Kit 中文模型、iOS 端调用系统 Apple Vision，自动定位彩色课程卡片方框与分割横线、转为白底黑字并擦除行首图标后离线识别。
  - **日历文件（`.ics`）导入导出**（安卓端支持导入与导出，iOS 端支持导出）：兼容 WakeUp 课表与标准 RFC 5545 日历。
  - **JSON 备份互通**：安卓与 iOS 端共享 `schemaVersion = 1` 备份格式，支持无损迁移。
- **课表与作息管理**：多学期课表切换、自定义每节上下课时间、一键保存默认作息与恢复、一键清空当前课表（保留作息）。
- **提醒与小组件**：课前本地通知提醒；安卓端支持 Jetpack Glance 今日桌面小组件与高清周课表图片分享。

## 目录结构

```text
.
├── SimpleTimetable/           # Android 工程 (Kotlin + Jetpack Compose + Room + ML Kit + Glance)
├── SimpleTimetable-iOS/       # iOS 工程 (SwiftUI + Vision + JavaScriptCore, iOS 17+)
└── .github/workflows/build.yml # 云端自动测试 Android 与编译无签名 iOS .ipa
```

## 下载与安装

### Android
- 直接在右侧 **Releases** 页面下载最新签名安装包（如 `简课表-v1.0.6.apk`），支持 Android 8.0+。

### iPhone（无 Mac 也可安装）
1. 打开本仓库的 **Actions** → **Build & Test** → 点开最近一次成功的运行记录，在底部 **Artifacts** 下载 `SimpleTimetable-iOS-unsigned.ipa`。
2. 在 Windows/macOS 上使用免费工具 **Sideloadly** 或 **SideStore / AltStore**（登录自己的 Apple ID）签名并安装到 iPhone。
3. 有 Mac 的用户也可以直接用 Xcode 打开 `SimpleTimetable-iOS/SimpleTimetable.xcodeproj` 运行到真机或模拟器。

## 本地开发与测试

### Android
```bash
cd SimpleTimetable
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

### iOS 解析器测试
```bash
node --test SimpleTimetable-iOS/Tests/Parser.test.js
```

## 隐私说明

- 无任何广告、无统计埋点、无自建远程服务器。
- 课表、作息、设置全部保存在设备本地。
- 仅在用户主动打开「教务系统导入」内置浏览器访问自己输入的网址时联网，且支持随时一键清除浏览器 Cookie 与缓存。
