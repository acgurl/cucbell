# 轻传（CUC Lite）系统设计文档

| 文档属性 | 内容 |
|---|---|
| 版本 | v2.0（架构换路线：**废弃 v1.1 的 nodejs-mobile 内嵌引擎**，改 Kotlin 原生直连上游 + WebView Cookie 全量继承） |
| 变更原因 | v1.1 实测否决：① nodejs-mobile 运行时冷启动需数秒（引擎启动死慢）；② WebView → 引擎的 CASTGC seed 链路环节多、实测不可靠。v2.0 用「WebView 原生行为 + 短小 Kotlin 协议层」替换，详见 D11/D12 |
| 日期 | 2026-12-03 |
| 状态 | 定稿，作为 M1 开发依据（v2.0 起 M0 取消） |
| 上游依据 | [upstream-api.md](./upstream-api.md)（上游原始接口规范，供对照） |
| 协议参照 | [cuc-cli](https://github.com/acgurl/cuc-cli)（MIT，零第三方依赖）：**v2.0 起不再内嵌运行该引擎**，仅以其源码为上游协议与归一化逻辑的参照实现（`http.js`/`bkjw.js`/`timetable.js`/`lms.js`/`auth/refresh.js`/`normalize/*`），翻译为 Kotlin 后以 golden test 对照其 CLI `--json` 真实输出验证等价 |
| 适用平台 | Android 15（API 35）及以上 |

---

## 目录

1. [产品概述](#1-产品概述)
2. [技术基线](#2-技术基线)
3. [系统架构](#3-系统架构)
4. [登录与会话模块（M1）](#4-登录与会话模块m1)
5. [数据同步模块](#5-数据同步模块)
6. [提醒引擎](#6-提醒引擎)
7. [数据层设计](#7-数据层设计)
8. [UI 设计](#8-ui-设计)
9. [权限与隐私](#9-权限与隐私)
10. [错误处理与降级策略](#10-错误处理与降级策略)
11. [测试与质量验收](#11-测试与质量验收)
12. [里程碑计划](#12-里程碑计划)
13. [风险登记册](#13-风险登记册)
- [附录 A：上游接口映射表](#附录-a上游接口映射表)
- [附录 B：术语表](#附录-b术语表)

---

## 1. 产品概述

### 1.1 背景与目标

中国传媒大学在校学生需要跨多个系统手工核对信息：教务课表（有早八需自行设闹钟）、畅课平台待办（容易错过截止时间）。本应用目标：

1. 登录学校统一身份认证后，自动拉取本科教务课表；
2. 对「次日有早八」自动在**系统时钟 App** 中写入一次性闹钟；
3. 拉取畅课待办，按截止时间通过 WorkManager 投递**系统通知**分级提醒。

**核心原则（不造轮子，能交原生就交原生）**：

1. 响铃、贪睡、免打扰穿透、锁屏响铃、重启恢复等能力全部交给**系统原生应用**（系统时钟、系统通知）；
2. **登录、CAS 票据交换、各站会话建立与重建全部交给系统 WebView 原生行为**（浏览器跑 302 换票链是最擅长的事）；App 只继承其结果（Cookie），**自身不重放任何 CAS 协议**；
3. 上游业务协议（教务/畅课只读接口）与归一化逻辑按 cuc 参照实现翻译为 **Kotlin 短小协议层**（约 600~800 行，见 §5.5 代码量核算），golden test 验证与引擎输出等价。

本应用自身只剩四件事：**UI + WebView Cookie 继承 + 提醒计算 + 写入系统时钟**。即使应用被强停，已写入系统时钟的闹钟照常生效。

### 1.2 用户与使用场景

- 用户：拥有统一身份认证账号的在校本科生，使用 Android 15+ 设备。
- 场景 A（早八闹钟）：周日晚自动同步 → 发现周一 8:00 有课 → 系统时钟自动出现闹钟「[CUC]12-07早八 视听语言」，时刻为 7:15（8:00 − 45min 提前量）。
- 场景 B（待办提醒）：畅课作业截止周五 23:59 → 周四 23:59（提前 24h）与周五 22:59（提前 1h）各收到一条系统通知。
- 场景 C（免登录）：CAS 会话有效期内重启 App 免登录；会话过期自动引导重新登录。

### 1.3 功能范围

**范围内（v1.0）**：

- WebView 方式登录统一身份认证（CAS），会话保活与自动重建；
- 教务课表同步（含调停补课）与周课表展示；
- 早八闹钟规划、写入系统时钟、清理与台账管理；
- 畅课待办同步与分级通知提醒；
- 校内邮箱只读（v1.21.0：文件夹未读数、收件列表与详情，短信 2FA 在应用内完成）；
- 设置页（早八阈值、提前量、提醒档位、同步频率等）。

**范围外（明确不做）**：

- 对上游系统的任何写操作（仅只读调用）；必须写学校系统的操作一律带登录会话打开官方网页，由用户在学校页面完成；
- 自建响铃页 / 前台响铃服务 / 精确闹钟权限（`SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM`）——明确不使用；
- 访客邀请、iOS、鸿蒙原生（非安卓）。

> v1.18.0 / v1.19.0 起，考试安排、成绩与 GPA、图书馆、校园卡、消息中心与桌面小组件均已实现；
> v1.21.0 起校内邮箱（网易企业邮 Coremail JS6）只读接入也已实现，不再属于范围外；
> `范围外` 清单只保留真正不做的部分。

### 1.4 关键决策记录（ADR 摘要）

| # | 决策项 | 结论 | 依据 |
|---|---|---|---|
| D1 | 闹钟实现路线 | 写入系统时钟（`AlarmClock` provider），不自建 AlarmManager 响铃链路 | 系统时钟为特权应用，可靠性最高；免维护；用户可在熟悉的时钟 App 中管理 |
| D2 | 最低系统版本 | `minSdk 35`（Android 15），`targetSdk 36` | 用户决策：仅考虑 Android 15 及以上 |
| D3 | 登录通道 | 仅 WebView 登录（细化见 D11/D12）；API 账密直连（AES 加密提交）延后至二期 | 用户决策；滑块验证码无法程序化提交，WebView 是唯一保底通道 |
| D4 | 早八写入策略 | 默认策略 A（滚动一次性闹钟，7~14 天窗口）；策略 B（每周循环闹钟）作为可选「极简模式」 | 策略 A 可精确匹配单双周、调停补课 |
| D5 | 待办提醒 | WorkManager 延时任务 + 系统通知（普通提醒级，非闹钟级） | 分钟级精度足够；WorkManager 跨重启持久 |
| D6 | 闹钟清理 | `ACTION_DISMISS_ALARM` 按标签（label）搜索解除；一次性闹钟（策略 A 与待办闹钟级）标签含唯一日期片段，策略 B 周循环闹钟用固定周标签 | 平台 API 23+ 支持；OEM 兼容性列入真机验证 |
| D7 | 分发方式 | v1 假设侧载 APK 自用（不依赖商店政策，故无需精确闹钟权限豁免审核） | 待确认项见 §1.6 |
| D8 | ~~上游对接路线~~（v1.1，**已废弃**） | ~~内嵌 cuc 引擎（nodejs-mobile）~~ | 实测否决：运行时冷启动数秒；CASTGC seed 链路不可靠（见变更原因） |
| D9 | ~~登录通道终版~~（v1.1，**已废弃**） | ~~WebView 提取 CASTGC 注入引擎~~ | seed 链路环节多：提取→注入→引擎重放建会话，任一环节断即失败 |
| D10 | ~~引擎接口~~（v1.1，**已废弃**） | ~~localhost 网关 + API Key~~ | 随 D8 整体废弃 |
| D11 | 上游对接路线（v2.0 终版） | **Kotlin 原生直连**：OkHttp 按引擎源码翻译上游协议；WebView 登录后 **Cookie 全量继承**（不提取 CASTGC、不重放 CAS 流） | 引擎启动零延迟、新增依赖 <2MB（vs nodejs-mobile +30~40MB）；协议执行者唯一（OkHttp）；会话重建退回 WebView 原生 302 行为，链路最短最可靠 |
| D12 | 会话失效处理 | 站点会话失效 → 前台 WebView 静默续期（CASTGC 在则自动免密跳完，1~2 秒）；CASTGC 失效 → 用户重输密码 | 不在后台重放 CAS 协议；以「偶发的前台秒级续期」换「零协议重放、零引擎」；探测逻辑参照引擎 `ssoAlive`（§4.4） |

### 1.5 命名约定

- 应用显示名：**轻传（CUC Lite）**；
- 包名（暂定）：`com.acgurl.cucbell`（可在 M1 脚手架阶段调整）；
- 闹钟标签前缀：`[CUC]` —— 所有写入系统时钟的闹钟标签**必须**携带该前缀，作为识别与批量清理的依据。

### 1.6 待确认事项（不阻塞 M1 开发）

| 事项 | 默认处理 |
|---|---|
| 应用正式名称与图标 | 以「轻传（CUC Lite）」+ 自适应图标呈现 |
| 分发渠道（侧载 / 上架） | 按侧载处理；若上架需补签名策略与隐私政策页 |
| 包名 | `com.acgurl.cucbell` |

---

## 2. 技术基线

### 2.1 平台与工具链

| 项 | 值 | 说明 |
|---|---|---|
| minSdk | 35（Android 15） | 用户决策 D2 |
| targetSdk / compileSdk | 36（Android 16） | 行为变化适配见 §8.4 |
| 语言 | Kotlin 2.x | 版本经 `gradle/libs.versions.toml` 统一管理，搭建时取最新稳定 |
| UI | Jetpack Compose + Material 3 | Compose BOM 统一版本 |
| 架构 | 单 Activity + Navigation Compose，MVVM（ViewModel + StateFlow） | |
| 网络 | OkHttp + kotlinx-serialization-json | 直连上游（`bkjw.cuc.edu.cn` / `courses.cuc.edu.cn` / `sso.cuc.edu.cn`）；UA/403 重试/登录探测协议见 §5.4 |
| 持久化 | Room + DataStore（Preferences） | |
| 后台调度 | WorkManager | 同步与提醒投递，跨重启持久 |
| 构建 | Gradle KTS + version catalog；debug/release 两种 buildType，无 flavor | v1 无多环境需求 |

### 2.2 依赖清单（核心）

| 依赖 | 用途 |
|---|---|
| `androidx.compose:compose-bom`（BOM）+ `material3` + `navigation-compose` | UI 框架与导航 |
| `androidx.activity:activity-compose`、`androidx.lifecycle:lifecycle-viewmodel-compose`、`lifecycle-runtime-compose` | Activity/ViewModel 集成 |
| `com.squareup.okhttp3:okhttp`（测试加 `mockwebserver`） | 上游直连客户端（D11）：UA 拦截器、CookieJar、403 触发重试；壳页解析用正则（对齐引擎 `bkjw.js` 实现，不引入 HTML 解析库） |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` | JSON 解析（可空字段规范见 §5.4） |
| `androidx.room:room-runtime` / `room-ktx` + KSP 编译器 | 本地数据库 |
| `androidx.datastore:datastore-preferences` | 用户设置 |
| `androidx.work:work-runtime-ktx` | 后台同步与延时提醒 |
| `androidx.core:core-ktx`、`androidx.core:core-splashscreen` | 基础与启动画面 |
| `androidx.webkit:webkit`（可选） | WebView 状态辅助 |
| 测试：`junit`、`kotlinx-coroutines-test`、`robolectric`、`turbine`、`mockk` | 见 §11 |

> 具体版本号在 M1 脚手架生成时锁定于 version catalog，本文不预填数字版本，避免过时。

### 2.3 包结构

```
com.acgurl.cucbell/
├── BellApplication.kt          # Application：通知渠道注册、WorkManager 初始化
├── MainActivity.kt             # 单 Activity + NavHost
├── ui/                          # Compose UI（按页面分包）
│   ├── login/                   # LoginScreen（内嵌 WebView，登录/续期两用）
│   ├── home/                    # 今日概览
│   ├── timetable/               # 周课表网格
│   ├── todos/                   # 待办列表
│   ├── ledger/                  # 闹钟台账
│   └── settings/                # 设置
├── net/                         # 原生协议层（D11，按 cuc_api 源码翻译）
│   ├── CookieStore.kt           # 本地 Cookie 存储：WebView 全量导入 → OkHttp CookieJar；DataStore 持久化
│   ├── UpstreamHttp.kt          # OkHttp 封装：Chrome UA、20s 超时、登录态探测（isSsoUrl/isLoginHtml 同构翻译）
│   ├── BkjwClient.kt            # 教务客户端：POST .do 表单接口 + 403 角色初始化三连 + 壳页学号/APPID 正则提取
│   ├── LmsClient.kt             # 畅课客户端：/api/* JSON 接口 + 登录探测
│   ├── MailClient.kt            # 校内邮箱：apps 单点跳转 + 短信 2FA + Coremail JS6 只读 RPC
│   └── SessionGuard.kt          # ssoAlive 探测（不存 cookie、看 Location ticket）+ 失效标记（§4.4）
├── parsing/                     # 归一化纯函数（对照引擎 normalize/ 翻译，golden test 覆盖）
│   ├── TimetableNormalizer.kt   # schedule/term/period/adjustment：SKZC 位串展开、单双周、调停补归一
│   ├── LmsNormalizer.kt        # 待办归一（endTime UTC → Instant）
│   └── MailNormalizer.kt       # 邮箱文件夹/摘要/详情/附件归一（可空字段 + 单条跳过）
├── sync/
│   ├── SyncCoordinator.kt       # 同步编排（来源独立、部分成功）
│   ├── TimetableIngestor.kt     # 解析产物 → class_events 落库（日期换算）
│   ├── TodoIngestor.kt          # 解析产物 → todos 落库（UTC 解析）
│   └── workers/ SyncWorker.kt    # 周期同步 WorkManager 任务
├── reminder/
│   ├── EarlyEightPlanner.kt     # 早八规划（阈值/提前量/窗口/差量计算）
│   ├── TodoReminderPlanner.kt   # 待办提醒点计算
│   ├── SystemAlarmWriter.kt     # SET_ALARM 写入 / DISMISS 清理
│   ├── AlarmLedger.kt          # 闹钟台账管理
│   └── workers/ TodoReminderWorker.kt  # 到点发通知
├── data/
│   ├── db/（entities + daos）  # 见 §7
│   └── settings/ SettingsRepository.kt  # DataStore
└── util/（时间、标签构造等纯函数）
```

---

## 3. 系统架构

### 3.1 架构图

```
┌─ UI 层（Compose M3，单 Activity）─────────────────────────┐
│  登录/续期(WebView) / 今日概览 / 周课表 / 待办 / 台账 / 设置    │
└────────────────────────┬────────────────────────────────┐
┌─ ViewModel 层 ─────────▼───────────────────────────────┐
└────────────────────────┬────────────────────────────────┘
┌─ 原生协议层（net/，D11，无任何运行时进程）──────────────────┐
│  CookieStore（WebView 导入 → OkHttp CookieJar）          │
│  UpstreamHttp（Chrome UA / 20s 超时 / 登录态探测）          │
│  BkjwClient（教务 .do 接口 + 403 角色初始化）                │
│  LmsClient（畅课 /api 接口）                                │
│  MailClient（校内邮箱单点 + 短信 2FA + JS6 只读 RPC）        │
│  SessionGuard（ssoAlive 探测 + 续期引导）                  │
│  parsing/（归一化纯函数，golden test 对照引擎输出）           │
└────────────────────────┬────────────────────────────┘
│               ↑ 同步时 cookie 从 CookieStore 直出；失效时经 UI 层 WebView 静默续期
┌─ 本地数据与提醒层 ────────▼─────────────────────────────┐
│  Room（class_events/todos/台账）+ DataStore（设置+Cookie）  │
│  EarlyEightPlanner ─→ SystemAlarmWriter ─→ 系统时钟 App     │
│  TodoReminderPlanner ─→ WorkManager(延时) ─→ 系统通知      │
│  AlarmLedger（写入记账、差量清理）                          │
└────────────────────────────────────────────────────────────┘
```

### 3.2 三条主数据流

1. **登录流**：WebView 完成 CAS 登录（302 链自动种好教务会话）→ 追访畅课 login 入口种好畅课会话 → `CookieManager` 三域全量导出存入 CookieStore → 触发首次全量同步。
2. **同步流**（触发点见 §5.3）：WorkManager/生命周期触发 → SessionGuard 探测 → BkjwClient/LmsClient 直连上游（2~6 个请求）→ 归一化 → TimetableIngestor / TodoIngestor 落库 → 进入提醒流。
3. **提醒流**：EarlyEightPlanner 对窗口内每天判定是否早八 → 与台账做差量 → 写入/清理系统时钟闹钟；TodoReminderPlanner 按截止时间计算提醒点 → 注册 WorkManager 延时任务 → 到点发系统通知。

### 3.3 线程与协程规范（遵循 android-native-dev 技能规范）

- ViewModel 内 `viewModelScope.launch`（Main）发起，网络/DB 经 `withContext(Dispatchers.IO)`；Repository 的 suspend 函数保持 main-safe。
- 禁止 `!!`；服务端返回字段一律可空声明（§5.4）。
- 网络结果以 `Result<T>` 封装逐层上传，UI 层区分「失败/空/未登录」三态。
- 日志级别：`i` 正常流程关键节点、`w` 可恢复降级、`e` 失败；Cookie 值与学号不得整串打日志。

---

## 4. 登录与会话模块（M1）

按 D3/D11/D12，v2.0 仅实现 WebView 登录通道；登录后 App 直接继承 WebView 种好的各域 Cookie。**本应用不保存统一认证账号密码，也不重放任何 CAS 协议**——票据交换是登录时 WebView 原生完成的，App 只搬结果。校园网自助平台是独立账号体系，其账密可选保存，使用 Android Keystore（AES-256-GCM）加密后写入独立 DataStore。

### 4.1 登录流程（v2.0：Cookie 全量继承）

```
[LoginScreen]
 1. 启动时 CookieStore 非空 → SessionGuard.ssoAlive()（§4.4）
    ├─ 存活 → 直接进入 Home（免登录）并静默同步
    └─ 不存活/无 Cookie → 显示内嵌 WebView
 2. WebView 加载 CAS 登录页：
    GET https://sso.cuc.edu.cn/authserver/login
        ?service=https%3A%2F%2Fbkjw.cuc.edu.cn%2Fdtjwapp%2Fsys%2Fwdkb%2F*default%2Findex.do
    （service 落教务壳页：登录链 302 会自动为教务域种下会话）
 3. 用户在页面内输入账密、完成字符验证码或滑块验证（全部手工，应用不程序化处理）
 4. WebViewClient.onPageFinished 检测落地：
    ├─ host == bkjw.cuc.edu.cn 且 path 以 /dtjwapp 开头 → 教务会话已种好，进入步骤 5
    ├─ host 仍为 sso.cuc.edu.cn → 可能二次验证，继续等待
    └─ 其他 → 继续观察
 5. 【追加一跳】WebView 静默加载畅课登录入口：
    GET https://courses.cuc.edu.cn/login?next=/user/index
    → CASTGC 在手，CAS 直接 302 免密换票，畅课会话落地 /user/index
 6. 三域 Cookie 全量导出（§4.2）：sso / bkjw / courses → CookieStore 持久化
 7. 触发首次全量同步 → 进入 Home；清理 WebView 自身 Cookie
```

**WebView 配置要点**：`javaScriptEnabled`；`CookieManager.setAcceptCookie(true)` + `setAcceptThirdPartyCookies(webView, true)`（跨域 302 种 Cookie 依赖）；登录页加载完注入勾选 `rememberMe` 的容错 JS（§4.5）。

### 4.2 Cookie 继承（WebView → CookieStore）——v2.0 核心变化

- 登录落地后，用 `CookieManager.getCookie(url)` **依次导出三个域的全部 Cookie**：`sso.cuc.edu.cn`（CASTGC，免密续期凭证）、`bkjw.cuc.edu.cn`（教务会话）、`courses.cuc.edu.cn`（畅课会话）；
- **探针 URL 必须覆盖真实 Cookie 路径**（v0.2.2 实测修正）：`getCookie` 按 URL 做 RFC6265 path-match，实测 Cookie 路径为 `CASTGC@sso path=/authserver`、`GS_SESSIONID/_WEU@bkjw path=/dtjwapp/`——探根路径 (`https://bkjw.cuc.edu.cn`) 一个都拿不到。因此按 `https://sso.cuc.edu.cn/authserver/login`、`https://bkjw.cuc.edu.cn/dtjwapp/`、`https://courses.cuc.edu.cn/user/index` 三个探针导出，并点名校验 `CASTGC` 存在（防同域杂项 Cookie 糊弄非空检查）；
- **不提取、不筛选、不重放**——`getCookie` 不受 HttpOnly 限制，会话 Cookie 全部拿得到；解析为 name/value 对写入 CookieStore（DataStore 持久化，含域字段）；
- CookieStore 实现 OkHttp `CookieJar`：同步时按域匹配回放到每个请求（对齐引擎 `cookies.js` 的 `headerFor` 语义），上游响应的 `Set-Cookie` 也照常回写持久化（滑动续期）；
- 此后 WebView/CookieManager 不再参与数据流，登录完成后清理 WebView Cookie，仅保留 CookieStore。

> 对比 v1.1（已废弃）：旧方案「提取 CASTGC → 注入引擎 → 引擎重放建会话」有三重断点（提取、注入、重放）；新方案只做一次「成品 Cookie 搬运」，无任何协议重放。

### 4.3 会话失效与续期（D12：WebView 静默续期，后台不重放协议）

站点会话失效（教务接口回 401/`loginURL`/落地 CAS、畅课同型判定，见 §5.4）时：

1. **不尝试在后台重放票据**（v1.1 引擎 relogin 的做法，断点多）；
2. 标记「需续期」，下次 App 在前台时 LoginScreen 以**续期模式**重入：直接加载失效域的壳页 URL（如教务壳页）——CASTGC 仍有效时 WebView 自动 302 免密跳完，1~2 秒无感，随后重新导出三域 Cookie；仅当 CASTGC 本身过期才回到登录表单，用户重输密码；
3. 续期成功 → 自动重跑同步。同步频率克制（6h 默认）+ TGC 数周有效（§4.4），续期事件本身低频。

### 4.4 会话保活探测（SessionGuard，参照引擎 `ssoAlive` 同构翻译）

每次同步前探测统一认证本身：`GET CAS_LOGIN?service=bkjw壳页`，**发送 CookieStore 里的 CASTGC**、不跟随重定向、不吸收本次响应 Cookie，仅看响应 `Location` 是否指向业务域且携带 `ticket` 参数——是则 CASTGC 存活（对齐引擎 ssoAlive 的“发送但不吸收”语义；v0.2.1 曾误译为“完全不发 Cookie”，导致探测永远 false）。存活期间同步对 CAS 的成功往返会刷新 TGC 滑动有效期，配合「记住我」可达数周免登录（本机实测：2026-11-26 登录的会话至 12-03 仍全绿）。探测失败即走 §4.3 续期。

### 4.5 「记住我」与验证码处理

- 「记住我」勾选后 TGC 有效期显著延长。登录页加载完成后注入一段 JS 尝试自动勾选 `rememberMe` 复选框（容错执行，失败无影响）；同时在登录界面提示文案「建议勾选记住我以延长免登录周期」；
- 字符验证码 / 滑块验证：一律由用户在 WebView 内手工完成，应用不做任何识别或注入。

### 4.6 安全设计

- **不保存统一认证账号密码**；校园网账密可选保存且经 Android Keystore 硬件加密；三域 Cookie 经 Android Keystore（AES-256-GCM）加密后存于 App 私有沙箱内 CookieStore（DataStore 文件），卸载即清除；
- WebView 仅在登录/续期时使用，登录后清理其 Cookie；
- 全程只读接口（对齐上游只读声明），不产生任何上游写操作；
- 无任何第三方 SDK、无数据外发（见 §9）；上游请求全部由 App 内 OkHttp 发起，行为对齐引擎 `http.js`（Chrome UA + zh-CN）；
- Release 构建关闭日志中的敏感字段输出（Cookie 值与学号不得整串打日志，见 §3.3）。

---

## 5. 数据同步模块

### 5.1 教务课表同步（D11：直连 + Kotlin 归一化，接口清单与引擎 `timetable.js` 同源）

同步 = BkjwClient 对教务域发起的一组 POST（表单→JSON，与引擎同一批接口）：

| 目标 | 上游接口（POST `bkjw.cuc.edu.cn`） | 参照源码 | 归一化产物
|---|---|---|---|
| 学期 | `/dtjwapp/sys/wdkb/modules/jshkcb/dqxnxq.do` → `dqxnxq` | `bkjw.js currentTerm` | `term.code/totalWeeks/teachingWeeks/termStart(=XQKSRQ)` |
| 学期与教学周 | `/modules/jshkcb/dqzc.do`（XN/XQ/RQ） | `timetable.js weekFor` | `week.number/weekday` |
| 学籍档案 | `/modules/xskcb/cxxsjbxx.do`（XH） | `timetable.js profile` | `student`（学号需先从壳页提取，见下） |
| 整学期课表 | `/modules/xskcb/cxxszhxqkb.do`（XNXQDM） | `timetable.js loadSchedule` | **slots[]**（SKZC 位串→`weeks[]` 数字数组、单双周、`isAdjusted`） |
| 节次表 | `/modules/jshkcb/jc.do` + `cxjcs.do` | `timetable.js periods` | **periods[]**：`{index,name,start,end}` |
| 调停补（UI 展示） | `/modules/xskcb/xsdkkc.do` | `timetable.js adjustments` | `items[]`：`adjust/cancel/makeup` 三类 + from/to |

**协议执行关键点（BkjwClient 内置，全部参照引擎同构翻译）**：

1. **403 角色初始化三连**（引擎 `bkjw.js selectAppRole`）：壳页提取 `APPID` → `GET /dtjwapp/sys/funauthapp/api/getAppConfig/{app}-{appId}.do` 取 active 角色 → `POST changeAppRole/{app}/{roleId}.do` 选中 → 重试原请求；
2. **壳页学号提取**：首次同步 GET 壳页，正则提取 `XH`（对齐引擎 `extractStudentId`）；
3. 响应 401 / 落地 sso 域 / `loginURL` 字段 / 返回登录 HTML → 会话失效 → §4.3 续期；
4. `code!=='0'`、`extParams.code!==1` 等失败语义同构翻译（引擎 `postOnce` 全套判定）。

**课表展开（Android 端仅剩日期换算一步，`TimetableIngestor`，纯函数、可单测）**：

```
输入：slots[]（weeks 已为数字数组）+ periods[] + termStart
对每个 slot：
  for w in slot.weeks:
    date = termStart + (w-1)*7 + (slot.weekday-1) 天
    start = periods[slot.startPeriod].start
    end   = periods[slot.endPeriod].end
    产出 ClassEvent(date, start, end, 课程名, 教室, 教师, isAdjusted)
输出：按日期排序的 class_events 流（存 Room，§7）
```

> 调停补修正已在上游侧完成（slots 即修正后口径，`isAdjusted` 标记变更来源）；调停补历史（`xsdkkc.do`）仅用于 UI 展示变更历史，不参与事件流计算。

### 5.2 畅课待办同步（D11：直连）

LmsClient `GET https://courses.cuc.edu.cn/api/todos`（登录探测：先行 GET `/login?next=/user/index`，落地仍为登录页即会话失效 → §4.3 续期，对齐引擎 `lms.js login`）→ 归一化 `items[]`（`id`、`courseId`、`courseName`、`title`、`type`、`endTime`、`isLocked`）。

**关键契约（引擎实测）**：`endTime` 为 **ISO-8601 UTC 格式**（如 `"2026-12-06T14:00:00Z"` = 北京时间 22:00）。解析必须按 UTC → 设备本地时区（Instant → ZonedDateTime）转换，**不得**按本地字符串解析。按 `id` 去重；已过 `endTime` 的条目归入「已过期」分组展示。

### 5.3 同步调度

| 触发点 | 说明 |
|---|---|
| 周期任务 | `PeriodicWorkRequest`（默认 6h，可选 3/6/12h），约束 `NETWORK_CONNECTED`，唯一名 `sync_periodic` |
| App 启动/回前台 | 生命周期触发，距上次成功同步 > 30min 才执行（节流） |
| 手动 | 下拉刷新 / 「立即同步」按钮 |
| 学期切换 | `dqxnxq.do` 返回的学期代码变化 → 全量重同步并重建闹钟窗口 |

各数据源（教务/畅课）独立成功与失败：`sync_state` 表记录每源最近成功时间；部分失败不影响另一源与提醒流（用已缓存数据继续规划，但 UI 标注数据新鲜度）。

### 5.4 公共网络约定（D11）

- UA：Chrome 桌面 UA + `Accept-Language: zh-CN,zh;q=0.9,en;q=0.8`（对齐引擎 `http.js`，避免上游风控）；超时 20s；
- OkHttp 关闭自动重定向跟随的地方仅 `ssoAlive` 探测（§4.4，`followRedirects(false)`）；业务请求让 OkHttp 自动跨重定向（引擎 `http.js` 同语义）；
- Cookie：CookieStore 作为唯一 CookieJar（WebView 导入、DataStore 持久化、Set-Cookie 回写）；
- JSON 解析：kotlinx-serialization，**所有上游字段声明可空**；教师姓名按引擎口径展示（自用场景不脱敏，见 §5.5 说明）；
- 错误分级：会话失效（→ §4.3 续期）/ 上游业务失败（`code != 0`、`extParams`）/ 网络异常（IOException）三类，上层 Result<T> 区分。

### 5.5 翻译范围与等价验证（golden test）

**需要翻译的引擎源码清单**（其余引擎代码不迁移）——总量约 600~800 行 Kotlin：

| 引擎源码 | 行数 | 去向 |
|---|---|---|
| `http.js` / `cookies.js` | 132+141 | OkHttp 原生覆盖大半：UA/超时/CookieJar；仅登录态探测 `isSsoUrl`/`isLoginHtml` 需翻译（~40 行） |
| `bkjw.js` | 210 | BkjwClient：POST 封装 + 403 三连 + 壳页正则 + 重试编排（~150 行） |
| `timetable.js` | 151 | TimetableClient 接口序列（~100 行，多为调用编排） |
| `normalize/timetable.js` | 181 | TimetableNormalizer 纯函数（SKZC 位串展开/单双周/调停补，~150 行） |
| `lms.js` | 266（仅 todo/login 子集 ~80 行） | LmsClient（~80 行） |
| `normalize/lms.js` | 213（仅 todo 子集 ~40 行） | LmsNormalizer（~40 行） |
| `auth/refresh.js` | 53 | 仅 ssoAlive 探测翻译（~30 行）；serviceLogin 重放链不迁移（D12 由 WebView 续期替代） |
| `browser.js`/`login-manager.js`/`bridge.js`/`wechat.js` 等 | ~2700 | **整体不迁移**——程序化登录/重放引擎的能力在 v2.0 中由 WebView 原生行为替代 |

**等价验证（golden test，防翻译走样）**：

1. 本机以引擎 CLI 真实会话导出各接口的**原始上游响应**（fixture）；
2. Kotlin 归一化器吃同一份原始响应，输出与引擎 `--json` 输出**逐字段比对**；
3. 协议层用 MockWebServer 回放 403 三连/401/loginURL/HTML 登录页等序列，验证分支判定与引擎一致；
4. 教师姓名展示差异：引擎 CLI 输出强制脱敏（`武**`），App 自用不脱敏——golden test 比对时跳过该字段，属有意差异。

> 至此「轻量可靠」的两个支柱：① 无运行时、无进程、启动零延迟；② 全部协议逻辑是对参照实现的同构翻译且有 golden test 锁行为。

### 5.6 校内邮箱只读（v1.21.0，Coremail JS6）

上游规范见 `upstream-api.md` §十一。邮箱域名在 `*.cuc.edu.cn` 之外，但仍是**手机直发、无中转、只读**：App 复用 CookieStore 的 CookieJar 能力吸收 `*.qiye.163.com` 会话，不把邮箱域混入教务登录的三域导入清单。

1. **单点登录**：`MailClient` 先 `GET https://apps.cuc.edu.cn/api/sso/go/mail/`，由 OkHttp 跟随 CAS 302 链；落地 `mail*.qiye.163.com` 时从落地 URL、HTML 内联或 `Coremail.sid` Cookie 提取 `sid` 与邮箱原点。
2. **短信 2FA（分支 B）**：落地 `entry.qiye.163.com/static/login/sms/...` 时抛 `MailTwoFactorRequired`，UI 收集 6 位验证码；发送走 `send_code.jsp`（返回 `0/2/1`），提交走 `POST /login/mobileLogin{challenge.search}`（`pass_2fa` 在强制验证时为空，否则 `"0"`）。验证码只用于本次登录，不落盘、不写日志。
3. **JS6 RPC**：`POST {mailOrigin}/js6/s?sid=&func=`，`Content-Type/Accept: text/x-json`；只调用 `mbox:getAllFolders`、`mbox:listMessages`、`mbox:readMessage`。读信固定 `markRead=false`，客户端不提供标记已读、发送、删除或改文件夹的请求。
4. **分页与归一化**：`listMessages` 的 `start` 为 0 基、`limit` 单页条数、`total` 在响应顶层；归一化器对文件夹统计、地址、日期、布尔标记、正文与附件全部可空，列表单条失败跳过。
5. **会话失效**：HTTP `401/403` 或 JSON `code` 为 `FA_INVALID_SESSION` / `FA_UNAUTHORIZED` / `FA_SECURITY` → `SessionExpired`，客户端自动重做一次单点登录；仍失败则由 UI 横幅引导续期统一认证。
6. **附件边界**：附件元数据只展示，不在 App 内下载或渲染；点击只在应用内 CampusWebScreen 打开邮箱官方网页（该页额外放行 `*.qiye.163.com`），由用户在学校/邮箱页面自行处理。

---

## 6. 提醒引擎

### 6.1 统一模型

两类提醒统一抽象为「提醒计划」：

```
AlarmPlan(
  dedupKey: String        // 唯一键，早八 = "ee_{date}"，待办闹钟级 = "todo_{id}_{stage}"
  triggerAt: LocalDateTime // 闹钟触发时刻
  label: String           // 写入系统时钟的闹钟标签（含 [CUC] 前缀）
  type: EARLY_EIGHT | TODO_ALARM
)
```

通知类提醒（待办普通档）不进本模型，直接由 WorkManager 唯一任务表达。

### 6.2 早八规划器（`EarlyEightPlanner`）

**判定与计算规则**：

1. 窗口：`[今天, 今天+窗口天数)`，窗口天数默认 7（可设 14）；
2. 对窗口内每一天 D：取该日最早一节课 `first`；**若 `first.start ≤ 早八阈值（默认 09:00）**，则该日为早八日；
3. 闹钟时刻 `= first.start − 提前量（默认 45min）`；保护约束：不早于 05:30、不晚于 `first.start − 10min`（防异常输入产生荒谬闹钟）；
4. 生成 `AlarmPlan`，`dedupKey = "ee_{yyyyMMdd}"`。

**标签规范**（写入系统时钟的闹钟名，控制长度避免截断）：

| 类型 | 格式 | 示例 |
|---|---|---|
| 早八（策略 A） | `[CUC]{MM-dd}早八 {课程名截8字}` | `[CUC]12-08早八 视听语言` |
| 早八（策略 B 每周） | `[CUC]早八·每周{一~五}` | `[CUC]早八·每周一` |
| 待办闹钟级（可选） | `[CUC]待办{MM-dd} {标题截8字}` | `[CUC]待办12-05 期末作业` |

一次性闹钟（策略 A 与待办闹钟级）的标签含唯一日期片段，使 label 搜索（词组包含匹配）可以**精确命中单条闹钟**，实现定向清理。策略 B 周循环闹钟使用固定周标签、不参与定向清理，仅在切换模式或学期结束时按 `[CUC]早八·每周` 前缀整体清理（见 §6.5）。

### 6.3 系统闹钟写入器（`SystemAlarmWriter`）

**写入**（`AlarmClock.ACTION_SET_ALARM`，权限 `com.android.alarm.permission.SET_ALARM`，normal 级装机自动授予）：

```kotlin
Intent(AlarmClock.ACTION_SET_ALARM).apply {
    putExtra(AlarmClock.EXTRA_HOUR, hour)          // 24 小时制
    putExtra(AlarmClock.EXTRA_MINUTES, minute)
    putExtra(AlarmClock.EXTRA_MESSAGE, label)
    putExtra(AlarmClock.EXTRA_VIBRATE, true)
    putExtra(AlarmClock.EXTRA_SKIP_UI, true)       // 静默创建；合规实现响铃后自动删除一次性闹钟
    // 策略 B 时：putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, 每周星期几)
}
context.startActivity(intent)
```

- 依据平台文档：**参数完全一致的闹钟会被复用而非重复创建**（Google 时钟等合规实现），故对同一 `dedupKey` 的重复写入是安全的；
- 一次性闹钟 + `SKIP_UI=true` 在合规时钟上**响铃后自动删除**，列表不会无限增长；
- 探测：`PackageManager.resolveActivity(ACTION_SET_ALARM)` 为空（极少数无时钟 App 设备）→ 降级为 inexact alarm + 通知（见 §10）。

**清理**（`ACTION_DISMISS_ALARM`）：

```kotlin
Intent(AlarmClock.ACTION_DISMISS_ALARM).apply {
    putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_LABEL)
    putExtra(AlarmClock.EXTRA_MESSAGE, label)      // 搜索词 = 完整标签（AOSP 约定，M3 真机验证项）
}
```

一次性闹钟被 dismiss 后即失效不再响（平台文档语义），用于课表变更后移除不再需要的早八闹钟。

### 6.4 后台启动限制（BAL）与写入时机策略 ⚠️ 重要约束

`ACTION_SET_ALARM` 是 **Activity 跳转**。Android 10+ 的后台 Activity 启动限制（BAL）意味着：**WorkManager 后台同步时直接 `startActivity` 可能被系统拦截**。设计如下写入时机策略：

| 模式 | 行为 | 说明 |
|---|---|---|
| **唯一模式：手动写入** | 同步在后台发现「待写入闹钟」时不强行跳转，只写入 `pending` 状态入台账；用户点击首页横幅或台账页「写入待建闹钟」后才真正写入 | 不申请 `SYSTEM_ALERT_WINDOW`，不自动写系统时钟；符合产品规则「早八闹钟只在用户主动点击时创建」 |

> 后台同步只负责计算与对账，不会静默创建系统闹钟；已写入闹钟的响铃可靠性不受同步时机影响。

### 6.5 闹钟台账与差量算法（`AlarmLedger`）

- 台账 = 应用对「我以为系统时钟里有哪些我写的闹钟」的记账（系统 API 无法查询已有闹钟，这是唯一可靠依据）；
- 每次同步后执行差量：

```
desired = planner 计算的窗口内 AlarmPlan 集合
written = 台账中状态=written 的计划
toWrite   = desired − written          → 逐条 SET_ALARM（受 §6.4 时机约束）→ 台账置 written
toDismiss = written − desired          → 逐条 DISMISS（按唯一 label）→ 台账置 dismissed
housekeeping：triggerAt 已过 48h 的记录置 expired（纯记账，不产生系统调用）
```

- 策略 B（周循环）不参与上述差量：差量仅对策略 A 与待办闹钟级生效；策略 B 闹钟由台账校验存在性并按需补写，课表变更不触发自动清理，切换模式或学期结束时按 `[CUC]早八·每周` 标签整体 DISMISS；
- 台账页（UI）展示所有记录 + 「打开系统闹钟列表」（`ACTION_SHOW_ALARMS`）+ 「一键清理全部 [CUC] 闹钟」（label 搜索 `[CUC]`）兜底。

### 6.6 待办提醒（`TodoReminderPlanner` + Worker）

- 提醒档位：默认「截止前 24h 一次 + 截止前 1h 一次」（可配置档位集合，如 [24h, 1h]、[48h, 24h, 1h]、仅 1h）；**已过档位跳过**——`end_time − 档位 ≤ now` 的档位不再注册；
- 对每条 `end_time > now` 的待办 × 每个档位，注册 `OneTimeWorkRequest`：`initialDelay = (end_time − 档位) − now`，统一打 tag `todo_reminder`；重新同步时先 `cancelAllWorkByTag("todo_reminder")` 再按最新数据整体重排（WorkManager 持久化跨重启，天然去重）；
- Worker 到点执行：回查 Room 中该待办仍存在且未过期才发通知（防已撤销/已完成误报）；
- 通知：渠道 `reminders`（`IMPORTANCE_DEFAULT`），标题「待办还有 {X} 小时截止」，内容含课程名与标题，点击经 PendingIntent 深链到 App 待办页；
- 可选项「重要待办闹钟级提醒」：对用户标记重要的待办，额外在截止前 1h 写入一次性系统闹钟（走 §6.3 同一写入器，type=TODO_ALARM，受同一台账管理）。默认关闭。

### 6.7 校园主动提醒与桌面小组件（v1.11–v1.14）

- 后台 `SyncWorker` 在教务/畅课同步后追加校园心跳：公告概览、消息未读数、考试缓存、借阅页；首次只建立基线，之后只提醒新增内容，避免历史数据一次性轰炸。
- 课表变更：同步时对 `ClassEventEntity` 计算 SHA-256 指纹（课程/日期/节次/地点/调课标记），与 `sync_state.timetable_fingerprint` 比较；变化或学期切换发 `timetable_updates` 通知，静默时段顺延到次日 08:00。
- 考试与借阅：`CampusReminderPlanner` 计算时点，`CampusReminderWorker` 由 WorkManager 单次任务投递；考试前一天 20:00 与开考前 1h，借阅到期前 3/1/0 天 09:00；去重 key 存 `ReminderState.postedReminderKeys`。
- 校园卡/校园网：余额 <20 元、剩余流量 <10% 时提醒，分别 3/7 天冷却；22:00–08:00 免打扰。
- 所有提醒均为系统通知，不写系统时钟；设置页分渠道逐项开关，支持仅 Wi-Fi 同步。
- 课表 ICS：`TimetableIcs` 把整学期 `ClassEventEntity`（含已缓存考试）转 UTC `.ics`，经 FileProvider 分享；周课表今日列绘制当前时间线，左右滑动（横向超过 64dp）切换教学周。
- 图书馆余座：座位页顶卡除总量外列出分区域余座（`LibrarySeatArea`，按余座降序，最多 6 条），数据来自同一次 `findRoomDuration` 请求，由 `parseSeatAreas` 解析；分区域与总量口径同时写入 `LibraryOverview`。
- 桌面小组件：`CucBellWidgetProvider` 用 RemoteViews 展示今日/下一节与待办计数，点击深链课表/待办；今日课程结束后自动切换显示明日第一节课程。
- 同步可观测性：连续 3 次网络型同步失败在 `background_sync` 静默渠道提醒一次（之后每 12 次一次），成功即清零；会话失效仍走原有续期横幅。
- 周课表回到当前周时自动滚动到当前节次附近；今日列另有每分钟刷新的时间线。

### 6.8 课程实况提醒（v1.17.0）

- 输入是 `class_events` 中未来 3 天已展开的课程事件；同步完成、App 启动、设置变更与登出时由 `CourseReminderScheduler` 重排。
- 每节课拆成三段 WorkManager 单次任务：课前（`start - lead`）、上课中（`start`）、下课（`end`），统一 tag `course_live`；重排时先按 tag 清空再整批写入，天然去重。
- 课前 5–30 分钟投递 Android 16 Promoted Ongoing（`ProgressStyle` + `setOngoing` + `setRequestPromotedOngoing`）实况卡，由系统 `setWhen` 倒计时到上课；上课中复用同一通知 ID，标题切换为「正在上课」并倒计时到下课；下课 Worker 取消。
- 不写系统时钟闹钟；不受 22:00–08:00 校园免打扰约束，否则早八课的 07:50 提醒会被吞掉。设置页可单独开关并调整提前量。
- Worker 到点回查 Room：课程已删除、时间已过或提醒已关闭时不发；课表变更/学期切换后走同一重排。

### 6.9 提醒与自检（v1.18.0）

通知类提醒（课前实况、待办、考试、借阅、课表变更）全部是 WorkManager 延时任务，不持有精确闹钟权限，到点时刻可能被 Doze 或厂商省电策略推迟；而且系统拦掉后台任务时只会「不执行」，不会报错。v1.18.0 补上可观测性，原则是**先看得见，再决定要不要调整触发方式**：

- **投递样本**：各调度器给任务写入 `planned_at`，Worker 到点时把「种类 / 计划时刻 / 实际时刻」记入 `ReminderState.reminderDeliveries`（最多保留 40 条，不记提醒正文）；记录失败不影响投递。`ReminderDeliveryLog.summarize` 给出中位、最长延迟与迟到（>2 分钟）次数。
- **提醒链路自检**：`ReminderHealth`（纯函数）把「提醒为什么可能收不到」拆成通知权限、应用内总开关、实况通知授权、电池限制、后台同步陈旧（超过「同步间隔 × 2 + 30 分钟」没有后台成功记录）与尚未观察到后台同步六项，每项带一个跳转动作。电池与厂商后台设置页由 `BackgroundAccess` 打开：只跳转系统/厂商自己的页面（按品牌逐个尝试候选，全部失败退回应用详情页），**不申请 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`**，是否放开限制由用户决定。
- **即将提醒**：`UpcomingReminderPlanner` 用与真实排程相同的规划器重算未来 7 天的通知类提醒（课前提醒只列未来 `CourseReminderScheduler.WINDOW_DAYS` 天，与实际排程一致），只读展示，不注册任务。
- **诊断包**：`DiagnosticsLog` 把 `AppLog` 的 info/warn/error 落到应用私有目录的有上限文件（256KB，超限保留最新一半），并接管未捕获异常（保留最近 3 次崩溃，再交还原处理者）。`DiagnosticsReport` 组装版本、设备、设置、同步状态、提醒统计、日志尾部与崩溃记录，`DiagnosticsSanitizer` 抹掉会话凭据与长数字串；只通过系统分享面板导出，不含任何上报通道。
- **入口**：设置页「提醒与自检」、首页「后台同步长时间未运行」横幅。
- **小组件刷新**：课程开始/结束的 Worker 顺带调用 `CucBellWidgetProvider.refreshAll`，「正在上课 / 下一节」不再等系统 30 分钟定时。

---

## 7. 数据层设计

### 7.1 Room 实体

| 表 | 字段（可空标注 ? 的为可选） | 说明 |
|---|---|---|
| `student_profile` | xh(PK)、name、college?、major?、className? | 教务学籍接口（cxxsjbxx.do）归一化落库（自用不脱敏，见 §5.5） |
| `semesters` | xnxqdm(PK)、termStart、totalWeeks、teachingWeeks、isCurrent | 教务 dqxnxq/cxxljc 归一化落库（termStart = XQKSRQ） |
| `periods` | id(PK auto)、xnxqdm、index、name?、startTime、endTime | 教务 jc/cxjcs 归一化落库 |
| `courses` | teachingClassId(PK)、xnxqdm、courseCode?、courseName?、displayName?、category?、nature? | TimetableNormalizer courses[] 落库（课表页课程分组） |
| `class_events` | id(PK auto)、teachingClassId、date(yyyy-MM-dd)、startTime、endTime、room?、teacher?、weekNo、weekday、isAdjusted | **TimetableIngestor 展开后的事件流，提醒引擎的直接输入** |
| `todos` | id(PK，服务端 id)、courseId?、courseName?、title、type?、endAtEpoch?（**UTC 解析后存 epoch**）、isLocked?、lastSeenAt | 畅课 /api/todos 归一化落库 |
| `alarm_ledger` | dedupKey(PK)、type、label、triggerAtEpoch、writtenAt?、status(WRITTEN/PENDING/EXPIRED/DISMISSED) | 闹钟台账 |
| `sync_state` | key(PK)、value、updatedAt | 每源最近成功时间、学期代码等 |

索引：`class_events(date)`、`todos(endAtEpoch)`、`alarm_ledger(status)`。

### 7.2 DataStore 设置项

| key | 默认值 | 含义 |
|---|---|---|
| `alarm_threshold_time` | `09:00` | 早八判定阈值 |
| `alarm_lead_minutes` | `45` | 闹钟提前量 |
| `alarm_window_days` | `7` | 滚动窗口天数（7/14） |
| `alarm_mode` | `rolling` | `rolling`（策略 A）/ `weekly`（策略 B） |
| `todo_reminder_offsets` | `[24, 1]`（小时） | 提醒档位 |
| `todo_alarm_grade` | `false` | 重要待办闹钟级提醒开关 |
| `course_reminder_enabled` | `true` | 课前课程实况提醒开关 |
| `course_reminder_lead_minutes` | `10` | 课前提前量（5/10/15/20/30 分钟） |
| `sync_interval_hours` | `6` | 同步频率（3/6/12） |
| `notifications_enabled` | `true` | 通知总开关 |
| `sync_wifi_only` | `false` | 后台同步仅在非计费网络运行 |
| `timetable_change_enabled` | `true` | 课表变更/新学期通知 |
| `exam_reminders_enabled` | `true` | 考前 1 天 / 1 小时通知 |
| `library_due_reminders_enabled` | `true` | 借阅到期前 3/1/0 天通知 |
| `campus_notices_enabled` | `true` | 公告与消息新增通知 |
| `card_low_balance_enabled` | `true` | 校园卡低余额提醒（阈值见下一项，默认 20 元） |
| `card_low_balance_yuan` | `20` | 低余额提醒阈值（5–200 元） |
| `inet_traffic_alert_enabled` | `true` | 校园网流量不足提醒（阈值见下一项，默认 10%） |
| `inet_traffic_alert_percent` | `10` | 流量不足阈值（5–50%） |
| `quiet_hours_enabled` | `true` | 校园动态免打扰（时段见下两项，默认 22:00–08:00） |
| `quiet_hours_start` / `quiet_hours_end` | `22` / `8` | 免打扰起止整点；两者相同表示时段为空 |
| `dynamic_color` | `true` | M3 动态取色 |

---

## 8. UI 设计

### 8.1 页面清单与导航

底部导航固定 5 项：**首页 / 课表 / 待办 / 校园 / 设置**；台账、公告、图书馆、消息、考试等二级页从首页卡片或校园页进入，不新增第 6 个 Tab。

| 页面 | 内容要点 |
|---|---|
| ReminderCenter | 提醒链路自检（权限 / 实况 / 电池 / 后台陈旧，见 §6.9）、投递准时率、未来 7 天即将提醒、闹钟台账入口与诊断导出；顶栏可重新自检与立即同步 |
| CampusWeb | 通用应用内 WebView：注入统一认证会话后打开学校官方页面（座位、空间、教室借用等写操作入口，见 §6.9 与 §9.2）；校内邮箱网页额外放行 `*.qiye.163.com` |
| MailScreen | 校内邮箱（Coremail JS6）：文件夹未读数 → 收件分页列表 → 详情 BottomSheet；短信 2FA 在应用内完成，详情只读，附件只在邮箱网页打开 |
| BrandSplash | 品牌启动浮层（叠在导航内容之上）：第一帧与系统启动画面逐像素重合（品牌蓝底 + 整窗正中 288dp 的 logo），随后三枚笔尖旋转充当进度指示、标题淡入；判定完成后减速停稳，目标页在浮层下完成首帧，再交叉淡出 |
| LoginScreen | 内嵌 WebView + 进度条 + 「建议勾选记住我」提示 + 会话过期横幅态 |
| HomeScreen | 下一节课卡、明早闹钟状态卡（闹钟时刻 + 台账数 + 待写入横幅）、待办摘要卡、上次同步时间 + 立即同步 |
| TimetableScreen | 周网格（列=周一~周日，行=节次），当日高亮，周次切换；显示教室/教师；调停补课事件特殊标记 |
| TodosScreen | 按「已过期/今天/明天/本周/更晚」分组；每条显示剩余时间与课程；可标记「重要」（触发闹钟级提醒） |
| LedgerScreen | 台账列表 + 打开系统闹钟列表 + 一键清理 [CUC] 闹钟 |
| SettingsScreen | §7.2 全部设置项 + 隐私声明 + 登出（清 Cookie/台账并清理全部 [CUC] 闹钟） |

### 8.2 视觉规范（Material 3）

- 定位：**工具类 → 极简风格**：干净、高效、中性色；支持动态取色（可关）与暗色主题；
- 硬性验收：正文对比度 ≥ 4.5:1；触控目标 ≥ 48dp；间距遵循 8dp 网格（4/8/16/24/32/48dp）；全部交互元素带 `contentDescription`；字体用 M3 type scale（Title/Body 层级）。

### 8.3 通知渠道

| 渠道 | 重要级 | 用途 |
|---|---|---|
| `reminders` | DEFAULT（有声） | 待办截止提醒 |
| `todo_live_updates` | HIGH | 待办/考试实况小窗倒计时 |
| `course_live_updates` | HIGH | 课前倒计时与上课中的课程实况小窗 |
| `timetable_updates` | DEFAULT | 课表变更、新学期同步 |
| `exam_reminders` | HIGH | 考前 1 天 / 开考前 1 小时 |
| `library_reminders` | DEFAULT | 借阅到期 |
| `campus_updates` | DEFAULT | 公告、消息、校园卡、校园网 |
| `background_sync` | LOW（静默） | 同步结果/失败提示、待写入闹钟提醒 |

### 8.4 Android 15/16 强制行为适配

| 行为 | 适配方案 |
|---|---|
| Edge-to-edge 强制（target 35+） | `enableEdgeToEdge()`；Compose 页面统一 `Modifier.systemBarsPadding()`/`WindowInsets` 处理；WebView 登录页独立处理状态栏 |
| 预测性返回手势（predictive back） | 清单 `android:enableOnBackInvokedCallback="true"`；Compose `BackHandler` 处理返回栈；WebView 页优先消费 WebView 历史返回 |

---

## 9. 权限与隐私

### 9.1 权限清单（5 项）

| 权限 | 类型 | 用途 |
|---|---|---|
| `INTERNET` | normal | 访问学校上游接口 |
| `POST_NOTIFICATIONS` | dangerous（运行时，登录成功后场景化申请） | 待办、考试、借阅与校园提醒 |
| `POST_PROMOTED_NOTIFICATIONS` | normal | Android 16 实况小窗提升 |
| `com.android.alarm.permission.SET_ALARM` | normal（自动授予） | 用户手动写入/清理系统时钟闹钟 |
| `REQUEST_INSTALL_PACKAGES` | special（用户授权） | 应用内更新安装 APK |

**明确不申请**：`SYSTEM_ALERT_WINDOW`（已移除，后台不自动写闹钟）、`SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`（只跳转系统设置页，不弹授权框）、`RECEIVE_BOOT_COMPLETED`（系统闹钟与 WorkManager 自带重启恢复）、前台服务、电池优化豁免。

**包可见性（`<queries>`）**：探测系统时钟的三条 intent；以及一组厂商系统管理器的包名（小米、荣耀、华为、vivo/iQOO、OPPO/realme、一加、三星），仅用于解析其「自启动 / 后台高耗电」设置页是否仍然存在，见 §6.9。

### 9.2 隐私声明（设置页内呈现）

- 应用不向自建服务或分析平台上传任何数据；学校上游（`*.cuc.edu.cn`）与学校指定的校内邮箱（`*.qiye.163.com`）请求全部由 App 内 OkHttp 直发，无任何中转；
- 会话 Cookie（统一认证与各站，含校内邮箱）由 CookieStore 加密保存于应用私有沙箱（Android Keystore AES-256-GCM + DataStore 文件），卸载即清除；短信验证码只在本次登录内存中使用，不落盘；
- 对上游仅执行只读查询；校内邮箱读信固定 `markRead=false`，不调用发送、删除、标记已读等写接口；自用场景下教师/学号等字段直接展示（无脱敏，见 §5.5 有意差异说明）。

---

## 10. 错误处理与降级策略

| 场景 | 检测方式 | 降级动作 |
|---|---|---|
| CASTGC 过期 | SessionGuard.ssoAlive 探测失败 | 横幅引导重登（WebView 登录模式，输密码）；期间用缓存数据规划 |
| 站点会话过期（教务/畅课） | 401 / 落地 sso 域 / `loginURL` / 登录 HTML | 前台 WebView 静默续期（§4.3，CASTGC 在则免密 1~2 秒） |
| 网络失败 | IOException | WorkManager backoff；UI 显示上次成功时间 |
| 上游业务失败 | `code != 0` / `extParams.code != 1` / HTTP ≥400 | 记 `e` 日志；单条跳过不阻塞其余数据 |
| 设备无 SET_ALARM 处理者 | `resolveActivity` 探测 | 早八降级为 inexact alarm（`setAndAllowWhileIdle`，无需权限，非 Doze 下分钟级）+ 通知；UI 明示限制 |
| 后台写入被 BAL 拦截 | 写入结果确认 | 台账置 PENDING，回前台补写 + 横幅（§6.4） |
| DISMISS label 搜索不被 OEM 支持 | 真机矩阵验证 | 台账标 stale，UI 提示「请手动到时钟 App 清理 [CUC] 闹钟」 |
| 用户手动改动系统闹钟 | 无法感知 | 台账定位为「参考账本」，首页展示实际写入时刻，帮助用户对账 |
| 学期切换 | dqxnxq 变化 | 全量重同步 + 重建窗口 |
| 待办 end_time 格式异常 | 多格式解析失败 | 跳过该条 + `w` 日志 |
| 邮箱单点/JS6 会话过期 | 401/403 / `FA_INVALID_SESSION` / `FA_UNAUTHORIZED` / `FA_SECURITY` | 客户端自动重做一次单点登录；仍失败则由 UI 横幅引导续期 |
| 邮箱短信 2FA | 落地 `entry.qiye.163.com/static/login/sms/...` | 应用内输入验证码（`send_code.jsp` / `mobileLogin`），不进入任何邮箱写接口 |
| 邮箱字段漂移/单条异常 | 可空解析 + 单条失败 | 跳过该条，不阻塞文件夹、列表与详情 |

---

## 11. 测试与质量验收

### 11.1 单元测试（JVM，重点覆盖纯函数）

- `TimetableIngestor`：weeks 数组 × termStart 日期换算（跨月/跨年/学期边界）；periods 查表；isAdjusted 传递（fixture 用 2026-12-03 实测 `cxxszhxqkb.do` 上游原始响应）；
- `EarlyEightPlanner`：阈值边界（08:00 含、09:00 含/09:05 不含）、提前量保护（05:30 下限、−10min 上限）、窗口滚动、差量计算（增/删/复用）；
- 标签构造：唯一性、长度截断、非法字符；
- `TodoIngestor`：`endTime` UTC → 本地时区转换、过期分组、按 id 去重（fixture 用实测 `/api/todos` 样本）；
- `TodoReminderPlanner`：档位计算、已过档位跳过；
- **Golden test（§5.5）**：Kotlin 归一化器吃本机导出的上游原始响应，输出与引擎 CLI `--json` 真实输出逐字段比对（教师字段除外，有意差异）；
- **协议分支测试**：MockWebServer 回放 403 三连（壳页→getAppConfig→changeAppRole）、401/`loginURL`、登录 HTML、`code != 0` 序列，验证 BkjwClient/LmsClient 判定与引擎 `bkjw.js`/`lms.js` 一致；
- **提醒规划**：`CampusReminderPlanner` 覆盖夜间边界、汇文多种日期格式、借阅 3/1/0 天、考试前一天/开考前 1h、课表指纹稳定性；
- **导出与成绩**：`TimetableIcs` 覆盖 UTC 时间换算、调课标记、非法时间跳过与 RFC 5545 转义；借阅排序覆盖逾期优先；挂科统计覆盖明确未通过与低于 60 分。
- **成绩预估**：`LmsScoreCalculator` 覆盖剩余权重、所需平均分已达标为负、全部出分时无剩余项、无效权重与当前分数缺失；
- **分区余座**：`LibraryNormalizer.parseSeatAreas` 覆盖楼层/区域名、余座排序、余座超出总量时的钳制、字段缺失跳过与空列表；
- **提醒自检**：`ReminderDeliveryLog` 覆盖有界留存、中位/最长/迟到统计与提前触发不计负值；`UpcomingReminderPlanner` 覆盖排程窗口、各开关与过期/超窗口过滤；`ReminderHealth` 覆盖六类问题的触发条件；免打扰时段覆盖默认、跨零点、同日与空时段；考试并入 ICS 覆盖缺结束时间占位、缺开始时间跳过与排序；诊断日志覆盖脱敏、落盘、轮转与崩溃记录读取；`DiagnosticsReport` 覆盖二次脱敏。
- **校内邮箱**：`MailClientMockWebServerTest` 用 MockWebServer 回放单点落地、正常/缺字段归一化、0 基分页参数、HTTP 401 与 `FA_INVALID_SESSION`、短信 2FA（发送 + 提交 + 会话缓存）；日期断言显式传 `Asia/Shanghai`，不依赖 runner 时区；测试夹具只用 `example.test` 占位地址与占位号。

### 11.2 Robolectric

DataStore 读写、Room DAO 迁移、WorkManager 任务注册唯一性。

### 11.3 真机验证矩阵（M3/M4 必做，OEM 时钟兼容性）

| 检查项 | 基准 | OEM 覆盖 |
|---|---|---|
| `SET_ALARM` + `SKIP_UI` 静默写入（不弹页） | Google 时钟 | 小米、三星、OPPO、vivo、荣耀/华为 |
| 重复写入相同参数是否复用（不重复创建） | 同上 | 同上 |
| `DISMISS_ALARM` label 搜索词传参方式（`EXTRA_MESSAGE`）与命中 | 同上 | 同上 |
| 一次性闹钟响后自动删除 | 同上 | 同上 |
| 策略 B `EXTRA_DAYS` 每周循环 | 同上 | 同上 |
| BAL：后台写入是否需 SAW 豁免 | Pixel（Android 15/16） | 小米、vivo |
| 通知到点（Doze/充电/重启后） | Pixel | 任选 2 家 |

### 11.4 质量指标（对齐 android-native-dev 规范）

启动 < 2s（冷启动，超时须有进度指示）；崩溃率 < 1.09%；ANR < 0.47%；帧率稳定 60fps；§8.2 视觉清单全过。

---

## 12. 里程碑计划

| 里程碑 | 内容 | 任务拆解 | 验收标准 |
|---|---|---|
| **M1 登录桥 + 协议层** | WebView Cookie 继承 + 上游直连拉通（原 v1.1 的 M0 引擎集成随架构废弃整体取消） | NIA 模板裁剪脚手架（version catalog、签名、release 配置）；LoginScreen（§4.1 全流程：CAS 登录 → 追访畅课入口 → 三域 Cookie 导出 CookieStore）；net/ 协议层（UpstreamHttp、CookieStore、BkjwClient 含 403 三连、LmsClient、SessionGuard）；parsing/（TimetableNormalizer + LmsNormalizer）+ golden test 套件（§5.5，fixture 用本机引擎 CLI 先行导出） | 真机登录成功 → 杀进程重启 App 免登录（ssoAlive 存活）；首拉整学期课表与畅课待办成功；golden test 与 MockWebServer 分支测试全绿；会话过期正确走续期/重登；`assembleRelease` 出可安装 APK |
| **M2 课表** | 归一化 slots 落库 + 周课表 UI | TimetableIngestor（日期换算）；Room（§7）；TimetableScreen（slots/periods 渲染，调停补以 isAdjusted 标记） | 与教务网页抽查 ≥3 门课一致（须含 1 处调/停/补案例）；周次切换正确；单测全绿 |
| **M3 早八闹钟** | 规划 + 写入 + 台账 | EarlyEightPlanner；SystemAlarmWriter（SET/DISMISS）；AlarmLedger；BAL 时机策略；LedgerScreen | Google 时钟真机：按计算时刻响铃；连续 3 天同步无重复闹钟；课表变更能定向清理；§11.3 矩阵 ≥5 家通过 |
| **M4 待办提醒** | 畅课待办 + 通知 | TodoIngestor（UTC 解析）；TodoReminderWorker + 渠道；TodosScreen | 模拟 endTime 验证 24h/1h 到点通知；杀后台/重启后仍到点；重排无重复通知 |
| **M5 打磨发布** | 设置 + 视觉 + 稳定性 | SettingsScreen 全项；暗色/动态取色；edge-to-edge/predictive back 复查；登出清理链 | §8.2 + §11.4 清单全过；侧载 release 包安装可正常运行 |

依赖关系：M1 → M2 →（M3 ∥ M4）→ M5。M3（闹钟引擎）不依赖网络层，可与 M1 并行开发。

> v1.20.0 完成图书馆分区域余座与课表滑动切周；v1.21.0 完成校内邮箱只读接入
> （版本码 38），上游 13 个系统里的邮箱整块补齐。

---

## 13. 风险登记册

| # | 风险 | 等级 | 影响 | 缓解 |
|---|---|---|---|---|
| R1 | OEM 时钟对 SET/DISMISS 行为不一致（弹确认页、label 搜索不命中、不自动删除） | 中 | 闹钟重复堆积/清理失效 | §11.3 真机矩阵；SKIP_UI 探测；台账 + 手动清理入口；标签唯一日期 |
| R2 | BAL 限制导致后台写入失败 | 中 | 自动化程度下降 | §6.4 双模式（前台补写 + SAW 自动）；横幅兜底 |
| R3 | CAS 登录页改版（WebView 落地 URL 判定失效） | 低 | 登录成功检测失灵 | 多特征判定（域 + 路径前缀 + 反向排除 sso 登录页）；失败可手动点「我已登录完成」 |
| R4 | 上游接口变动/字段漂移 | 中 | 同步失败 | 可空解析 + 单行跳过；UI 显示上次成功时间；同步失败可见 |
| R5 | 待办 end_time 时区/格式异常 | 低 | 提醒时刻错误 | 多格式解析 + Asia/Shanghai 假设写入文档；单条跳过不阻塞 |
| R6 | TGC 静默过期周期短于预期（未勾记住我） | 低 | 频繁重登 | 自动勾选 JS + 提示文案；探测即时引导 |
| R7 | 用户手动改动/删除系统闹钟导致账实不符 | 低 | 闹钟缺失 | 台账为参考账本；首页展示写入时刻供对账；「一键重写窗口」按钮 |
| R8 | 校方风控/频率限制 | 低 | 同步失败 | 请求频率克制（6h 一次 + 手动）；UA 遵循上游约定 |
| R9 | 协议翻译走样：Kotlin 实现与引擎参照行为不一致（403 分支/归一化边界） | 中 | 同步失败或数据错 | Golden test 逐字段比对 + MockWebServer 分支测试（§5.5）；参照源码在手可随时比对修正 |
| R10 | 某域 Cookie 导出不全（如畅课未种上） | 低 | 待办拉取失败 | 导出前逐域非空检查，缺域补访该域登录入口后重导（§4.1 步骤 5）|
| R11 | WebView CookieManager 在个别 ROM 上行为差异 | 低 | 登录后拿不到会话 | 系统 API 一致性高；登录判定基于落地 URL 而非 cookie 内容；真机验证 |

---

## 附录 A：接口映射表（v2.0 单层：App 直连上游）

App 直接调用上游接口（协议/归一化按 cuc_api 参照实现翻译，详见 §5.1/§5.2/§5.5；上游规范对照 `upstream-api.md`）：

| 本应用功能 | 上游接口 | 参照源码（cuc_api） |
|---|---|---|
| 会话探测/保活 | `GET sso.cuc.edu.cn/authserver/login?service=…`（不跟随重定向，看 Location ticket） | `auth/refresh.js ssoAlive` |
| 登录（WebView） | CAS 登录页 + 教务壳页 + 畅课 login 入口（浏览器原生 302 链） | —（WebView 原生行为，D11/D12） |
| 学期与档案 | `dqxnxq.do` / `cxxljc.do` / `cxxsjbxx.do` | `bkjw.js` + `timetable.js current/profile` |
| 整学期课表（含调停补修正） | `cxxszhxqkb.do` + `jc.do`/`cxjcs.do` | `timetable.js loadSchedule/periods` |
| 调停补历史（UI 展示） | `xsdkkc.do` | `timetable.js adjustments` |
| 畅课待办 | `GET courses.cuc.edu.cn/api/todos` | `lms.js todos` |
| 校内邮箱单点登录 | `GET apps.cuc.edu.cn/api/sso/go/mail/`（跟随 CAS 302 至 `mail*.qiye.163.com`） | `mail-auth.js` |
| 校内邮箱短信 2FA（仅分支 B） | `GET entry.qiye.163.com/login/sms/send_code.jsp`、`POST entry.qiye.163.com/login/mobileLogin…` | `mail-auth.js` |
| 校内邮箱只读 RPC | `POST {mailOrigin}/js6/s?sid=&func=mbox:getAllFolders\|listMessages\|readMessage`（读信 `markRead=false`） | `mail.js` / `normalize/mail.js` |
| 融合门户行政待办（只读分区，不进提醒） | `POST i.cuc.edu.cn/execCardMethod/{cardWid}/CUS_CARD_CUC_TODOTASK`（主卡 + 列表卡） | `portal.js execCard` / `normalizePortalAdminTodo` |
| 书目年度借阅趋势 | `GET lib.cuc.edu.cn/bookBorrow.json?bookid=…` | `library-opac.js borrowTrend` |
| 图书馆空间预约（可预约空间 + 本人记录） | `GET rc.cuc.edu.cn/spa/static/api/book/getVenueList\|getRoomTypeList\|getOpenDateList`、`POST …/book/getRoomList` 与 `…/user/*` | `library-space.js` |

二期扩展（考试提醒、成绩、图书馆、校园卡、消息中心等）：上游接口与参照实现均在手，App 侧增加客户端方法 + 归一化 + UI 即可，无引擎可依赖也无需重建。

## 附录 B：术语表

| 术语 | 含义 |
|---|---|
| CAS / SSO | 学校统一身份认证（`sso.cuc.edu.cn`，金智方案） |
| TGC / CASTGC | CAS 的全局会话 Cookie，有效性即「免登录」 |
| Cookie 继承 | 登录/续期后从 WebView CookieManager 全量导出三域 Cookie 存入 CookieStore 的过程（v2.0 替代旧 seed 机制） |
| 参照实现 | cuc_api（cuc-cli）源码：v2.0 不再内嵌运行，仅作为上游协议与归一化逻辑的翻译参照 |
| golden test | 以参照实现 CLI 真实输出为金标准，逐字段比对 Kotlin 翻译结果的等价性测试 |
| 403 三连 | 教务微应用角色初始化序列：壳页提取 APPID → getAppConfig → changeAppRole → 重试（参照 `bkjw.js selectAppRole`） |
| slots | 归一化课表的最小单元：教学班 × 星期 × 节次 × 周次集合 × 地点 |
| SKZC | 上游课表「上课周次」位串字段，归一化时展开为周次数字数组（含单双周） |
| 调停补 | 教务调课（01）/停课（02）/补课（其他）记录 |
| 早八 | 当日第一节课开始时刻 ≤ 阈值（默认 09:00） |
| 滚动窗口 | 策略 A：仅对未来 N 天存在课的日期维护一次性闹钟 |
| 台账（Ledger） | 应用侧对已写入系统时钟闹钟的记账表 |
| BAL | Background Activity Launch，Android 10+ 后台启动 Activity 限制 |
| SAW | `SYSTEM_ALERT_WINDOW`，「显示在其他应用上层」特殊权限，BAL 豁免路径之一 |
| M3 | Material Design 3 |

> AI生成
