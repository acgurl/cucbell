# 中传早八（CUC Bell）

[![CI](https://github.com/acgurl/cucbell/actions/workflows/ci.yml/badge.svg)](https://github.com/acgurl/cucbell/actions/workflows/ci.yml)
[![Release](https://github.com/acgurl/cucbell/actions/workflows/release.yml/badge.svg)](https://github.com/acgurl/cucbell/actions/workflows/release.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Android-15%2B%20(API%2035%2B)-3DDC84.svg)

中国传媒大学（CUC）**非官方** Android 客户端，聚焦「教务课表同步 → 次日早八自动写系统闹钟」与「畅课待办同步 → 分级通知/实况倒计时提醒」，帮助减少跨系统核对课表与遗漏作业截止时间的精力消耗。

> 详细架构设计与上游协议规范见 [系统设计文档](docs/design.md) 与 [上游原始接口规范](docs/upstream-api.md)；上游业务协议与归一化逻辑参照开源项目 [cuc-cli](https://github.com/acgurl/cuc-cli) 翻译为原生 Kotlin 并通过黄金测试验证等价。

## 免责声明

本项目由个人开发维护，**与中国传媒大学及学校信息化部门无关**，未获其授权、认可或支持。

- 仅用于同步与提醒你本人有权访问的教务课表与畅课待办数据；所有上游接口均为**只读查询**，不包含任何写操作。
- 统一身份认证通过系统 WebView 原生完成，应用**不保存账号密码**，仅在本地持久化会话 Cookie 与课程/待办缓存。
- 请遵守学校信息系统管理规定与相关法律法规，不得用于批量采集、绕过权限或干扰服务等不当用途。

## 核心特性

- **WebView 原生登录与 Cookie 全量继承**：通过内置 WebView 完成金智 CAS（`sso.cuc.edu.cn`）登录（支持滑块/扫码/二次验证），自动继承 Cookie 至 OkHttp 客户端，无内置 JS 运行时与第三方中转服务器，支持静默会话保活与一键续期。
- **本科教务课表同步**：直连 `bkjw.cuc.edu.cn` 拉取学期配置、节次时间、课程表与调停补课记录，精确展开单双周（`SKZC` 位串）及调课/停课/补课状态。
- **早八闹钟写入系统时钟**：
  - 支持**滚动窗口一次性闹钟**（7 / 14 天，精确匹配单双周与调停补）与**每周循环闹钟**两种模式；
  - 可自定义早八阈值（如 `09:00`）与提前量（如 `45` 分钟），通过系统时钟 `AlarmClock` 写入 `[CUC]` 前缀闹钟；
  - 提供闹钟台账管理，支持一键写入待建闹钟、重算窗口及批量清理 `[CUC]` 闹钟；未检测到系统时钟应用时自动降级为本地通知提醒。
- **畅课待办与分级提醒**：直连 `courses.cuc.edu.cn` 拉取待办与详情，支持按截止时间（如提前 24h / 1h）通过 WorkManager 投递系统通知，支持重点任务标记与 Android 16 实况小窗（Promoted Notification）倒计时。
- **Material 3 与动态配色**：Jetpack Compose 单 Activity 架构，支持 Android 动态取色（Dynamic Color）与浅/深色主题。

## 环境与系统要求

- **运行环境**：Android 15（API 35）及以上（`minSdk = 35`、`targetSdk = 36`）
- **本地构建环境**：
  - JDK 21+（本地建议使用 JDK 21 / 25）
  - Android SDK（`compileSdk = 37`，Build Tools `36.0.0`）
  - Gradle Wrapper（内置 Gradle `9.9.3`，AGP `9.5.3`，Kotlin `2.4.21`）

## 下载与安装

前往本仓库的 [GitHub Releases](https://github.com/acgurl/cucbell/releases) 页面下载最新版本的 `cucbell-<version>.apk`（附带 `.sha256` 校验文件），在 Android 15+ 设备上安装即可。

## 本地开发与构建

### 1. 克隆并准备环境

```bash
git clone https://github.com/acgurl/cucbell.git
cd cucbell
```

确保已配置 `ANDROID_HOME` 环境变量，或在项目根目录创建 `local.properties`：

```properties
sdk.dir=/path/to/Android/Sdk
```

### 2. 运行单元测试与 Debug 构建

```bash
# 运行隐私/敏感文件检查
bash scripts/check-pii.sh

# 运行纯 JVM 单元测试（含 golden tests 与 MockWebServer 协议测试）
./gradlew testDebugUnitTest --no-daemon

# 构建 Debug APK
./gradlew assembleDebug --no-daemon
```

Windows PowerShell 可使用 `.\gradlew.bat testDebugUnitTest --no-daemon` 与 `.\gradlew.bat assembleDebug --no-daemon`。

### 3. 构建 Release APK 与签名配置

默认情况下，如果不存在 `app/keystore.properties`，`assembleRelease` 会自动回退到 debug 签名以便本地和外部贡献者快速测试。如需使用正式密钥签名：

1. 复制 [app/keystore.properties.example](app/keystore.properties.example) 为 `app/keystore.properties`；
2. 将 keystore 文件放入 `app/keystore/` 并填写真实密码与别名；
3. 执行构建：

```bash
./gradlew assembleRelease --no-daemon
```

输出文件位于 `app/build/outputs/apk/release/`。`app/keystore.properties` 与 `app/keystore/` 已加入 `.gitignore`，请勿提交入库。

## CI/CD 自动构建与发布

仓库在 `.github/workflows/` 下配置了两条自动化流水线：

- **CI（[.github/workflows/ci.yml](.github/workflows/ci.yml)）**：在推送或 Pull Request 到 `main` 分支时自动执行隐私检查、JVM 单元测试与 `assembleDebug`，并上传 Debug APK 与测试报告。
- **CD（[.github/workflows/release.yml](.github/workflows/release.yml)）**：在推送 `v*` 标签（如 `v1.0.0`）或手动触发 `workflow_dispatch` 时，先运行单元测试，随后构建 Release APK、生成 `.sha256` 校验并自动发布到 GitHub Releases。

若要在 Fork 或自建仓库的 CD 中启用正式 Release 签名，请在 GitHub 仓库的 **Settings → Secrets and variables → Actions** 中配置以下 Repository Secrets（未配置时 CD 会自动回退为 debug 签名并在文件名标明 `-debugsigned`）：

| Secret 名称 | 说明 |
|---|---|
| `KEYSTORE_BASE64` | Keystore 文件的 Base64 编码字符串（单行，无换行或标准 Base64） |
| `KEYSTORE_PASSWORD` | Keystore 存储密码（`storePassword`） |
| `KEY_ALIAS` | 密钥别名（`keyAlias`） |
| `KEY_PASSWORD` | 密钥密码（`keyPassword`） |

## 项目结构

```text
.
├── .github/                  # Issue / PR 模板与 CI/CD 工作流
├── app/
│   ├── build.gradle.kts      # App 模块构建与签名配置
│   ├── keystore.properties.example
│   └── src/
│       ├── main/java/com/acgurl/cucbell/
│       │   ├── data/         # Room 数据库与 DataStore 设置仓库
│       │   ├── net/          # OkHttp 上游直连客户端、CookieStore 与 SessionGuard
│       │   ├── parsing/      # 课表与畅课数据归一化纯函数
│       │   ├── reminder/     # 早八闹钟规划、系统时钟写入、台账与待办实况通知
│       │   ├── sync/         # 同步编排、Ingestor 与 WorkManager 周期任务
│       │   ├── ui/           # Compose 页面（登录/首页/课表/待办/台账/设置）
│       │   └── util/         # 日期、日志与着陆页检测工具
│       └── test/             # 单元测试与脱敏后的原始/黄金夹具
├── docs/                     # 系统设计文档与上游接口规范
├── gradle/                   # Gradle Wrapper 与 Version Catalog
└── scripts/                  # 隐私与敏感文件检测脚本
```

## 参与贡献

欢迎提交 Issue 与 Pull Request，贡献流程与隐私规范请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
