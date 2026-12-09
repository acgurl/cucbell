# 轻传（CUC Lite）

[![CI](https://github.com/acgurl/cucbell/actions/workflows/ci.yml/badge.svg)](https://github.com/acgurl/cucbell/actions/workflows/ci.yml)
[![Release](https://github.com/acgurl/cucbell/actions/workflows/release.yml/badge.svg)](https://github.com/acgurl/cucbell/actions/workflows/release.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Android-15%2B%20(API%2035%2B)-3DDC84.svg)

中国传媒大学（CUC）**非官方**轻量原生 Android 客户端（原开发代号「中传早八 / CUC Bell」），聚焦**「教务课表同步与早八自动写系统闹钟」**、**「畅课待办与分级通知 / 实况小窗倒计时」**与**「校园码 / 校园卡 / 校园网 / 校内邮箱 / 校园公告一站式校园服务」**，全本地直连上游、零中转服务器，减少跨系统来回切换与遗漏重要日程的精力消耗。

> 详细架构设计与上游协议规范见 [系统设计文档](docs/design.md) 与 [上游原始接口规范](docs/upstream-api.md)；上游业务协议与归一化逻辑参照开源项目 [cuc-cli](https://github.com/acgurl/cuc-cli) 翻译为原生 Kotlin 并通过黄金测试验证等价。

## 免责声明

本项目由个人开发维护，**与中国传媒大学及学校信息化部门无关**，未获其授权、认可或支持。

- 仅用于同步与查询你本人有权访问的教务课表、畅课待办、校园码、校园卡、校园网、校内邮箱及校园公告等只读数据；所有校园上游业务接口均不包含任何修改类写操作，校内邮箱读信固定 `markRead=false`。
- 统一身份认证通过系统 WebView 原生完成，应用**不保存统一认证账号密码**，仅在本地持久化会话 Cookie 与课程/待办/校园服务缓存；会话 Cookie（含校内邮箱 `*.qiye.163.com`）与可选的校园网账密均使用 Android Keystore（AES-256-GCM）加密后写入应用私有 DataStore。
- 请遵守学校信息系统管理规定与相关法律法规，不得用于批量采集、绕过权限或干扰服务等不当用途。

## 核心特性

- **WebView 原生登录与 Cookie 全量继承**：通过内置 WebView 完成金智 CAS（`sso.cuc.edu.cn`）登录（支持滑块/扫码/二次验证），自动按精确路径继承三域 Cookie 至 OkHttp 客户端，无内置 JS 运行时与第三方中转服务器，支持静默会话保活与一键续期。
- **本科教务课表同步**：直连 `bkjw.cuc.edu.cn` 拉取学期配置、节次时间、课程表与调停补课记录，精确展开单双周（`SKZC` 位串）及调课/停课/补课状态。
- **早八闹钟写入系统时钟**：
  - 支持**滚动窗口一次性闹钟**（7 / 14 天，精确匹配单双周与调停补）与**每周循环闹钟**两种模式；
  - 可自定义早八阈值（如 `09:00`）与提前量（如 `45` 分钟），通过系统时钟 `AlarmClock` 写入 `[CUC]` 前缀闹钟；
  - 提供闹钟台账管理，支持一键写入待建闹钟、重算窗口及批量清理 `[CUC]` 闹钟；未检测到系统时钟应用时自动降级为本地通知提醒。
- **畅课待办与分级 / 实况提醒**：直连 `courses.cuc.edu.cn` 拉取待办与详情，支持按截止时间（如提前 24h / 1h）通过 WorkManager 投递系统通知，支持重点任务标记（可选生成截止前 1h 闹钟）与 Android 16 原生实况小窗（Promoted Notification / `ProgressStyle`）倒计时。
- **校园主动提醒（v1.11.0）**：
  - **课表变更检测**：每次同步对课程事件流计算 SHA-256 指纹，调课/停课/补课或学期切换时发本地通知，首页数据仍以教务为准；
  - **考试与借阅到期**：考试前一天 20:00 与开考前 1 小时、图书到期前 3 天/前 1 天/当天 09:00 通过 WorkManager 单次任务提醒；
  - **校园动态**：后台心跳刷新校园公告与消息未读，新增内容才提醒；校园卡余额低于 20 元、校园网剩余流量低于 10% 时提醒，并带 3/7 天冷却；
  - **通知治理**：课表/考试/图书馆/校园动态分渠道，设置页可逐项关闭；22:00–08:00 夜间免打扰；支持「仅 Wi-Fi 同步」。全部为本地通知，不写系统时钟闹钟。
- **课表与借阅体验（v1.12.0）**：
  - 周课表今日列显示**当前时间线**，每分钟刷新，直接定位「现在上到哪一节」；
  - **整学期课表导出 `.ics`**：把已落库的全部课程事件（含单双周与调停补）导出为系统日历可导入的文件，并通过系统分享面板发给同学；已缓存的考试安排（考场与座位号）也一并导出（v1.18.0）；
  - **我的借阅**按「逾期优先、应还日期从近到远」排序，新增**借阅历史**分段（只读）。
- **学业洞察与桌面小组件（v1.13.0）**：
  - 成绩页新增**学期 GPA 趋势**（最多 8 个学期，条形对比）与**挂科门数**提示；
  - 新增 **4×2 桌面小组件**：今日课程 / 正在上课 / 下一节、时间地点、待办与逾期计数；点击课表区直达课表，点击待办区直达待办；每 30 分钟刷新，同步完成后也会主动刷新，课程开始与结束时刻即时切换（v1.18.0）。
- **检索与权限清理（v1.14.0）**：
  - 待办页支持按**标题 / 课程名 / 课程号**即时搜索，并保留「全部 / 未截止 / 重要 / 已过期」筛选；
  - 移除未使用的 `SYSTEM_ALERT_WINDOW` 悬浮窗权限与自动写闹钟开关，后台只生成待写入计划，系统闹钟仍由用户手动确认；
  - `docs/design.md` 与 README 同步到 v1.14.0 的实际权限、通知渠道与 5 Tab 布局。
- **稳定性收尾（v1.15.0）**：
  - 后台连续 3 次网络型同步失败时发一条静默渠道提醒（之后每 12 次提醒一次），成功即清零；
  - 周课表回到当前周时自动滚动到当前节次附近，上方保留一行上下文。
- **小组件预览打磨（v1.15.1）**：桌面小组件补上独立预览版式、名称与说明，选择器里不再显示空白卡片。
- **小组件明日预告（v1.16.0 – v1.16.1）**：桌面小组件在今日课程结束后自动切换显示明日第一节课程，标题同步显示明日日期与周次；课程聚焦计算抽为纯函数并补齐 JVM 单测。
- **课程实况提醒（v1.17.0）**：
  - 课表同步后自动为未来 3 天课程排程，课前 5–30 分钟以 Android 16 原生实况小窗（Promoted Ongoing / 灵动岛）倒计时；
  - 上课中自动切换为「正在上课，距下课 X 分钟」实况卡，下课自动收起；不写系统时钟闹钟，设置页可单独关闭或调整提前量。
- **提醒与自检（v1.18.0）**：
  - 新增「提醒与自检」页（设置页与首页横幅进入）：**提醒链路自检**逐项检查通知权限、实况通知授权、电池限制与后台同步是否按时运行，每项都带跳转修复入口；不申请电池优化豁免权限，只跳转系统或厂商自己的设置页；
  - **提醒准时率**：记录最近 40 次课前 / 待办 / 考试提醒的计划时刻与实际到点时刻，展示中位延迟、最长延迟与迟到次数；
  - **即将提醒**：列出未来 7 天已排定的课前、待办与考试提醒，排没排上一眼可见；
  - **诊断信息导出**：版本、设备、设置、同步状态、提醒统计、本地日志尾部与最近 3 次崩溃记录；日志不含会话凭据，导出前再次脱敏，经系统分享面板交给用户选择的目标，无任何上报通道。
- **提醒阈值可调（v1.18.0）**：夜间免打扰时段、校园卡低余额阈值与校园网流量不足阈值可在设置页调整（默认 22:00–08:00、20 元、10%）；桌面小组件在考试周没有课时退回显示最近一场考试。
- **成绩预估与去预约（v1.19.0）**：
  - 畅课课程成绩构成页新增**成绩预估**：按成绩项权重算出还剩多少权重没出分、想拿 60/75/85/90 分剩余项平均需要多少，并给出剩余项全部满分时的可达上限；
  - 图书馆「座位 / 空间」页与空闲教室页新增**去预约**入口：在应用内 WebView 带着统一认证会话打开学校官方预约页，座位的选座、空间与教室的预约截止与提交都仍由学校页面完成，App 不调用任何写接口；
  - 提醒与自检页顶栏支持重新自检与立即同步；考试周首页在没有课时把最近一场考试顶到焦点卡。
- **分区余座与滑动切周（v1.20.0）**：
  - 图书馆座位页顶卡列出各楼层/区域的实时余座（按余座降序，最多 6 条），与总量估算同一次请求取得；
  - 周课表支持**左右滑动切换教学周**（横向超过 64dp 触发），与顶部箭头、周次选择面板并存。
- **校内邮箱只读（v1.21.0）**：
  - 校园页新增**校内邮箱**入口：经 `apps.cuc.edu.cn` 单点跳转到网易企业邮（Coremail JS6），读取文件夹未读数、收件列表（分页）与邮件详情；
  - 短信二次验证在应用内完成：验证码发送与提交直连 `entry.qiye.163.com`，不新增短信权限，验证码不落盘；
  - 邮件详情固定 `markRead=false`，App 不提供发送、删除、标记已读或改文件夹等写接口；附件不在 App 内下载，只在应用内 WebView 的邮箱网页中打开；
  - 邮箱域名在 `*.cuc.edu.cn` 之外，但仍是手机直发、无中转；邮箱会话 Cookie 与其他站点一样使用 Android Keystore 加密保存在应用私有目录。
- **一站式校园服务聚合（v1.1.0 – v1.2.0）**：
  - **校园码（动态校园身份二维码）**：直连 `sso.cuc.edu.cn` 身份二维码接口，支持门禁/食堂/校医院多场景切换、15 秒自动静默刷新、进入自动调亮屏幕并保持常亮（退出自动恢复）、纯白静区与最近邻缩放，并支持桌面长按应用图标快捷方式一键直达；
  - **校园卡余额与流水**：内置与上游对齐的 `CampusCrypto`（AES-128-ECB + RSA-PKCS1）双向加解密协议，查询余额、卡状态、月度账单及交易流水；
  - **深澜校园网流量**：支持 RSA 加密登录与网页登录入口，展示可用流量、套餐余量与在线设备；
  - **校园通知公告**：聚合 `i.cuc.edu.cn` 融合门户公告，支持置顶标记、栏目标签、正文详情与附件预览。
- **只读校园查询扩展**：
  - **校园活动平台**：直连 `apps.cuc.edu.cn` 活动模块，通过统一认证换取 JWT 查询首页推荐、分类、活动列表与详情、我的报名 / 候补 / 想看 / 票券；封面原生加载并走内存 LRU + 64MB 磁盘缓存；报名、取消与签到在应用内官方网页完成，不调用任何上游写接口；
  - **图书馆座位预约记录**：直连 `wxlib.cuc.edu.cn/jsq` 查询当前生效预约、最近预约、历史预约与违约记录；
  - **图书馆空间预约**：直连 `rc.cuc.edu.cn/spa` 查询今日可预约空间（房间容量与可约时段）及本人空间预约、违约与黑名单记录，与座位预约同处「座位」页内切换；
  - **图书馆馆藏检索**：直连 `lib.cuc.edu.cn` 汇文 OPAC 检索纸本图书与期刊，展示馆藏数量、可借数量、馆藏地/索书号/在架状态，书目详情附带年度借阅趋势条形图，并支持查询本人借阅与应还日期；首次使用由 WebView 自动完成图书馆 WAF 人机检测，之后全部走原生只读请求；
  - **畅课课程**：直连 `courses.cuc.edu.cn` 查询我的课程、成绩构成（总分 / 成绩项 / 分组 / 视频完成度）、课程公告与章节；
  - **消息中心**：直连 `i.cuc.edu.cn/message_pocket_web` 查询学校推送给本人的消息、应用筛选与详情；
  - **校园网账号状态**：补齐无感知认证开关与绑定设备、认证日志、报停状态与报停记录；
  - **学籍信息**：直连 `bkjw.cuc.edu.cn` 的 `xjxxbg` 微应用，仅取白名单字段（不含身份证号、联系方式、照片）；
  - **融合门户行政待办**：直连 `i.cuc.edu.cn` 两张 `CUS_CARD_CUC_TODOTASK` 门户卡片并合并去重，在待办页顶部展示学校行政待办（标题 / 来源 / 状态 / 创建时间），点击在系统浏览器打开学校页面；行政待办无截止时间，仅作只读展示，不参与截止提醒档位。
- **Material 3 与 5 Tab 架构**：Jetpack Compose 单 Activity 5 Tab 架构（首页 / 课表 / 待办 / 校园 / 设置），抽离 `BellComponents` 共享组件库，支持 Android 动态取色（Dynamic Color）、浅/深色主题、Edge-to-Edge 全面屏与预测性返回手势；手机使用底部导航，平板/折叠屏展开时自动切换左侧 NavigationRail。
- **应用内更新检查**：设置页可直连 GitHub Releases 检查新版本，展示更新说明与安装包大小，下载后校验 SHA-256 并调起系统安装（需要用户允许「安装未知应用」）；仅在你主动点击「检查更新」时联网，无中转服务器。
- **会话与隐私加固**：统一认证与各站（含校内邮箱 `*.qiye.163.com`）的会话 Cookie 与可选的校园网账密均使用 Android Keystore（AES-256-GCM）加密后落盘；登录与联网操作 WebView 默认仅放行 `*.cuc.edu.cn`，校内邮箱网页只额外放行其官方 `*.qiye.163.com` 根域，其余外部链接交由系统浏览器；本地诊断日志保存在应用私有目录、不含会话凭据，仅在你主动导出时离开设备。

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

- **CI（[.github/workflows/ci.yml](.github/workflows/ci.yml)）**：在推送或 Pull Request 到 `main` 分支时自动执行隐私检查、`lintDebug`、JVM 单元测试、`assembleDebug` 与 `assembleRelease`（同时验证 R8 规则），并上传 Debug APK 与测试报告。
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
│       │   ├── data/         # Room 9 表数据库与 DataStore 设置仓库
│       │   ├── net/          # OkHttp 上游直连客户端、CookieStore、SessionGuard 与 CampusCrypto
│       │   ├── parsing/      # 课表、待办、校园码、校园卡、校园网与公告归一化纯函数
│       │   ├── reminder/     # 早八闹钟规划、系统时钟写入、台账与待办/实况通知
│       │   ├── sync/         # 同步编排、Ingestor、CampusRepository 与 WorkManager 任务
│       │   ├── ui/           # Compose 页面（登录/首页/课表/待办/校园服务/台账/设置）与 BellComponents
│       │   ├── update/       # GitHub Releases 检查、APK 下载校验与 PackageInstaller 安装
│       │   └── util/         # 日期、日志与着陆页检测工具
│       ├── test/             # 56 个 JVM 测试套件（330 项单元测试与脱敏后的原始/黄金夹具）
│       └── androidTest/      # 8 项 Compose UI / 导航 / 冷启动 / 课程实况 / 提醒自检 / 设置阈值 / 首页本地数据 / 课表滑动切周仪器测试
├── docs/                     # 系统设计文档与上游接口规范
├── gradle/                   # Gradle Wrapper 与 Version Catalog
└── scripts/                  # 隐私与敏感文件检测脚本
```

## 参与贡献

欢迎提交 Issue 与 Pull Request，贡献流程与隐私规范请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
