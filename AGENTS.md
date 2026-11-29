# AGENTS.md — AI-Freegrip 演示程序开发规划

本文件指导 AI/开发者在本仓库中完成「荣耀 AI 随心握（AI FreeGrip）」演示程序的开发。动手前请通读本文，尤其是「官方文档要点」「合规红线」「任务分期」三节。

---

## 1. 项目概述

| 项 | 值 |
|---|---|
| 项目名 | AI-Freegrip（单模块 `:app`） |
| 包名 | `org.anjisuan608.hihonor.ai_freegrip` |
| 语言/UI | Kotlin 2.2.10 + Jetpack Compose（Material3，BOM 2026.02.01） |
| 构建 | AGP 9.4.1，Gradle Version Catalog（`gradle/libs.versions.toml`），configuration-cache 已开启 |
| SDK 范围 | minSdk 36 / targetSdk 37 / compileSdk 37，**Java 17**（2026-09 由 11 升级；构建 daemon 用 JDK 25 LTS） |
| 现状 | 已完成 P0：接入 SmartGripKit SDK 依赖（坐标经官方 Maven 仓实测） |

**目标**：做一个演示程序，展示 AI FreeGrip 握持检测能力——根据用户握姿（未握持/左手/右手/双手/未识别）实时调整 Compose UI 布局与交互入口位置，并完整演示支持状态查询、监听器注册/解注册、错误码处理与合规披露。

---

## 2. 官方文档要点（已阅读，作为实现依据）

参考文档（内容以线上为准，若与本节冲突以文档链接为准）：

1. 接入指导：<https://developer.honor.com/cn/docs/aifreegrip/guides/smartgrip-guide>
2. 合规使用说明：<https://developer.honor.com/cn/docs/aifreegrip/guides/compliance-instructions>
3. 错误码：<https://developer.honor.com/cn/docs/aifreegrip/reference/error-code>
4. 附：SmartGrip Kit SDK 清单：<https://developer.honor.com/cn/docs/aifreegrip/sdk/smartgripkit>

### 2.1 SDK 集成（Maven）

- 项目级 `settings.gradle.kts` 的 `dependencyResolutionManagement.repositories` 中添加：

  ```kotlin
  maven { url = uri("https://developer.honor.com/repo") }
  ```

  注意：本项目 `settings.gradle.kts` 使用 `RepositoriesMode.FAIL_ON_PROJECT_REPOS`，仓库**必须**加在 settings 层，禁止写进模块 build.gradle。

- 应用级依赖（**已实测验证**：直接 GET 官方 Maven 仓，pom/aar 均 200）：

  ```kotlin
  // libs.versions.toml 中统一管理
  hihonor-smartgripkit = { group = "com.hihonor.mcs", name = "smartgripkit", version = "1.0.0.302" }
  ```

  ⚠️ 坐标勘误：接入指南正文的 `com.hihonor.mcs:smartgripkit` **正确**；SDK 清单页所写的 `com.hihonor.mcs:smartgrip` 在 Maven 仓中为 404，系清单页笔误，不要使用。若未来版本变更，以 `https://developer.honor.com/repo/com/hihonor/mcs/smartgripkit/maven-metadata.xml` 为准。

  📌 **升级流程**：先看官方[版本更新日志](https://developer.honor.com/cn/docs/aifreegrip/guides/version-history)确认变更点，再以 `maven-metadata.xml` 的 `latest` 为准；
  升级后**必须重新比对 AAR 内 sources jar 的公开 API 与实测行为**（公开 API 是否变、错误码是否增减、线程模型、回调过滤条件），
  并同步更新本节与「关于」页的 `compliance_sdk_version`（6 份 strings 同步）。
  1.0.0.300 → 1.0.0.302 即属**实现重写但公开 API 未变**（详见下方运行时风险条目）。

- **运行时风险与 1.0.0.302 的变化（SDK 源码实测对比，P1 仍必须防御）**：
  - POM **零依赖**（302 依旧）：SDK 依赖的 `com.hihonor.android.hwextdevice.*`、`com.hihonor.android.fsm.*`、`com.hihonor.android.os.SystemPropertiesEx` 等**荣耀私有 framework 类不随包分发**，只存在于 MagicOS 设备上。
  - **1.0.0.302 起 SDK 内部已自行消化该风险**（对 300 的源码 diff 实测）：
    - 私有依赖被隔离到新增的 package-private 类 `SmartGripManagerImpl`；对外门面 `SmartGripEventManager` 不再触碰私有类。
    - 门面先过 `isSupportedDevice()` 门禁：`Build.BRAND` 必须 equalsIgnoreCase("honor") **且** `Build.VERSION.SDK_INT >= 36`（`W_VERSION`，即 MagicOS 10.0 / Android 16 起）；
      不满足时 `getSmartGripSupportState` 返回 `SMART_GRIP_NOT_SUPPORT`(1)、`register`/`unregister` 返回 `false`，**不再抛 `ExceptionInInitializerError`/`NoClassDefFoundError`**。
    - **公开 API 与 300 完全一致**（常量值、方法签名、抽象监听器均未变），故升级属**无破坏性变更**，业务代码无需改动。
  - **但 try/catch 仍不可移除**：`SmartGripManagerImpl` 的静态初始化仍会 `new HWExtMotion()` / 读 `SystemPropertiesEx` / `HwFoldScreenManagerEx.isFoldable()`；
    若设备 brand 被伪装为 "honor"（改机/定制 ROM/模拟器）而实际缺少私有类，仍会抛 `ExceptionInInitializerError`。
    因此 `SmartGripRepository` 对 SDK 的每次调用都必须包 try/catch（捕 `Throwable`），失败时降级为「设备不支持」状态，绝不让 crash 冒泡到 UI；Compose `@Preview`、单元测试**一律不得触碰 SDK 类**。
  - 302 AAR 新增 `proguard.txt`（consumer 规则：keep `SmartGripEventManager`/`SmartGripEventListener`、`-dontwarn com.hihonor.android.**`），我方无需额外混淆配置；AAR 的 `AndroidManifest.xml` **无任何 `uses-permission`**（红线 4 保持）。

### 2.2 API 速览（`SmartGripEventManager`，包名 `com.hihonor.smartgripkit`，全部静态方法，私有构造）

| 方法 | 返回 | 说明 |
|---|---|---|
| `getSmartGripSupportState(Context)` | `Int` | 查询设备支持状态，错误码见 2.3；Context 建议传 `ApplicationContext` |
| `registerSmartGripMotionListener(Context, SmartGripEventListener)` | `Boolean` | `true` 成功；`false` 失败（入参为空/系统服务不可用） |
| `unregisterSmartGripMotionListener(Context, SmartGripEventListener)` | `Boolean` | 解注册，返回是否成功；**须传同一 listener 实例** |
| 监听器回调 `onSmartGripEventChanged(int state)` | — | ⚠️ **运行在系统设备事件线程，非主线程**，更新 UI 必须切主线程 |

> ⚠️ `SmartGripEventListener` 是**抽象类**（`public abstract class`），Kotlin 中必须用 `object : SmartGripEventListener() { ... }` 继承，不能当接口实现。
> ⚠️ 握持状态值**不连续**：`GRIP_STATE_UNKNOWN = 16`（不是 4/5），映射必须显式按常量值处理，不能按序号推断。

SDK 源码（AAR 内 sources jar）实测行为，影响测试预期（**1.0.0.302 实测**）：

- **设备门槛（302 新增，重要）**：`SmartGripEventManager.isSupportedDevice()` 要求 `Build.BRAND` 为 `honor` **且** `SDK_INT >= 36`（MagicOS 10.0 / Android 16 起）。
  不满足 → 支持状态直接返回 `SMART_GRIP_NOT_SUPPORT`(1)、注册/解注册返回 `false`。
  **P4 真机验证必须用 Android 16+ 的荣耀机型**；Android 15 及以下即使机型在支持列表内也会返回「设备不支持」，属预期行为，不是 bug。
- **解注册非幂等**：`unregister` 对未注册的 listener 返回 `false`（302 明确 `remove` 失败即 `return false`，**不会**再去调系统 `unregisterDeviceListener`），不抛异常 —— 我方仍须自行保证 register/unregister 成对、不重复。
- **多监听器共享**：SDK 内部用 `CopyOnWriteArraySet` 管理多个 listener，仅首个注册时真正调系统接口、最后一个移除时才注销系统监听 —— 我方重复注册同一 listener 不会泄漏系统资源，但状态位要自己维护。
- **横屏可能收不到回调**：老版本（`SMART_GRIP_VERSION <= 1`）在非折叠屏上**仅竖屏分发事件**，横屏被 SDK 主动过滤。P4 验证「横竖屏切换」时，横屏无回调属预期行为，不是 bug。
- Context 传 `ApplicationContext`（SDK 内部也用它创建匿名监听器，避免 Activity 泄漏）。

握持状态常量（5 种，值见上）：

| 常量 | 值 | 含义 | 演示 UI 策略 |
|---|---|---|---|
| `GRIP_STATE_NOT_HELD` | 0 | 未握持 | 居中默认布局 |
| `GRIP_STATE_LEFT_HAND` | 1 | 左手握持 | 交互入口靠左 |
| `GRIP_STATE_RIGHT_HAND` | 2 | 右手握持 | 交互入口靠右 |
| `GRIP_STATE_BOTH_HANDS` | 3 | 双手握持 | 对称布局 |
| `GRIP_STATE_UNKNOWN` | 16 | 未识别 | 保持当前或恢复默认 |

### 2.3 错误码与处理（`getSmartGripSupportState` 返回值）

| 值 | 常量 | 含义 | 处理建议（必须照做） |
|---|---|---|---|
| 0 | `SMART_GRIP_SUPPORT` | 设备支持 | 继续注册监听器 |
| 1 | `SMART_GRIP_NOT_SUPPORT` | 设备不支持 | 隐藏功能入口，参考支持设备列表文档 |
| 2 | `SMART_GRIP_SETTING_OFF` | 用户关闭了开关 | 引导：**设置 > 智能辅助 > AI 随心握** 开启后再注册 |
| 3 | `SMART_GRIP_NO_PERMISSION` | 无权限 | 引导：**设置 > 隐私和安全 > 权限管理 > 设备动作与方向** 中将本应用设为「允许」，参见 FAQ |
| 4 | `SMART_GRIP_REGISTER_FAILED_OTHER` | 其他错误 | 检查 Context 是否为空、系统服务是否可用，参见 FAQ |

### 2.4 生命周期映射（官方建议，必须遵守）

| Activity 生命周期 | 动作 |
|---|---|
| `onCreate` | 调 `getSmartGripSupportState` 查询支持状态 |
| `onResume` | 设备支持（状态 0）时调 `registerSmartGripMotionListener` 注册 |
| `onPause` / `onDestroy` | 调 `unregisterSmartGripMotionListener` 解注册，避免监听器泄漏 |

> ⚠️ **实况通知开启时的例外（有意偏离，勿当 bug 修）**：实况通知要求应用退到后台后
> 状态栏胶囊/卡片**继续实时刷新**，因此 `AIFreegripApp.onPauseUnregister()` 在
> `liveUpdateEnabled == true` 时**保持注册**（官方 2.4 的解注册建议是为了省资源，
> 而实况通知的语义恰恰要求后台持续采集）。实测：若无条件解注册，用户一回到桌面
> 事件源即断开，通知立刻冻结在旧状态。
> 实况通知**关闭**时仍严格按官方建议在 `onPause` 解注册，不泄漏监听器。
>
> ⚠️ **仅保持注册仍不够，必须配前台服务**：官方 Sensors 文档明确
> 「传感器事件应在前台或作为前台服务的一部分获取」——**后台应用会被系统冻结传感器事件投递**，
> 进程也可能被回收。实测现象：退到桌面/锁屏后通知停在旧值；解锁后仍有概率不响应
> （进程已死需重新注册，而用户可能没再打开应用）。
> 解法：`notification/LiveUpdateService`（前台服务，`specialUse` 类型）持有监听，
> `START_STICKY` 让进程被回收后系统重建服务并重新注册（详见该类注释）。
> 它复用**同一条**实况通知作为 `startForeground` 的常驻通知，不额外产生第二条通知。

---

## 3. 合规红线（来自合规使用说明，任何改动不得违反）

1. **隐私声明披露**：App《隐私声明》必须明确告知集成了 AI 随心握服务，按官方样例披露下列字段（`app/src/main/res/values/strings.xml` 或专门页面中提供可展示的文案）：
   - 第三方公司名称：**荣耀终端股份有限公司**
   - 第三方 SDK 名称：**AI FreeGrip**
   - SDK 使用目的：给三方应用提供荣耀 AI 随心握（握姿检测）开放能力
   - SDK 使用场景：应用可根据用户握姿（左手/右手/双手/未握持）调整 UI 布局、交互入口位置等
   - 处理的个人信息类型：**不涉及**
   - 实现 SDK 功能所需权限：**不涉及**
   - SDK 隐私声明链接：**不涉及**
2. **不收集个人信息**：获得用户同意前（本演示程序为纯本地握姿 → UI 适配，全程不收集、不上报任何个人信息），不得收集最终用户个人信息。
3. **不自启动/关联启动**：非服务所必需不得自启动或关联启动；本演示程序不得实现任何自启动逻辑。
4. **不新增权限**：**SDK 集成层面**「所需权限：不涉及」——除非官方文档更新，**不要**为了调用
   SmartGrip SDK 而在 `AndroidManifest.xml` 增加任何 `<uses-permission>`；状态 3 提到的
   「设备动作与方向」是系统侧权限管理入口，非 manifest 声明项。
   ⚠️ **但应用自身功能（如实况通知）所需的权限不在此红线范围内**，需满足：
   (a) 有官方文档依据；(b) 在「关于」页合规说明中披露；(c) 不涉及个人信息收集。
   当前已声明的 4 个权限均属此类：
   - `POST_NOTIFICATIONS`（运行时，用户可拒绝）：发通知的前提；
   - `POST_PROMOTED_NOTIFICATIONS`（非运行时）：**官方实况通知文档硬性要求**，
     否则系统不把通知提升为实况通知；
   - `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE`：官方 Sensors 文档要求
     传感器事件须在前台或前台服务中获取，否则后台/锁屏时事件被冻结（实况通知会停更）。
   以上均**不收集、不上传任何个人信息**。
5. **使用最新版 SDK**：版本升级时及时更新（当前 1.0.0.302）。
6. **HONOR 品牌标识**：应用图标使用 HONOR 官方标识（由本地 `tmp/brand/hn-lg.svg` 派生），属第三方演示程序使用他人注册商标——
   **必须在「关于」页与 README 明示「非荣耀官方应用、标识仅作演示用途、不表示任何官方授权或背书」**（文案 key：`about_section_trademark` / `about_trademark_notice`，6 份 strings 同步）。
   改动图标资源或该声明措辞时，两边必须一起改，否则出现「图变了、声明没变」的失配。
7. 合规接口配置说明一节官方标注「**不涉及**”，无需额外配置。

---

## 4. 架构规划

包结构（在 `app/src/main/java/org/anjisuan608/hihonor/ai_freegrip/` 下）：

```
grip/
  GripState.kt            # UI 层枚举：NotHeld/LeftHand/RightHand/BothHands/Unknown，与 SDK int 互转
  GripSupportStatus.kt    # 支持状态枚举 + 错误码 → 文案/引导动作 的映射
  SmartGripRepository.kt  # 对 SmartGripEventManager 的唯一封装（SDK 交互出口，便于测试替身）
ui/
  AppPage.kt              # 底部导航三页面枚举（主页/模拟/设置）：导航 label、顶栏标题、底部图标
  MainScreen.kt           # 主页：GripUiState + 设备支持模块 + 演示模块（含 GripUiState 定义）
  GripStatusCard.kt       # 展示当前支持状态/握持状态/错误引导
  AdaptedLayout.kt        # 根据 GripState 重排的演示布局（居中/靠左/靠右/对称）
  SimulatorScreen.kt      # 模拟页：演示模拟器 + 演示区「商品详情 · 模拟」（仅跟随模拟器，复用 AdaptedLayout）
  SettingsScreen.kt       # 设置页：主题模式下拉菜单三选一 + OLED 纯黑开关 + 应用语言入口 + 关于入口
  AboutScreen.kt          # 关于子页（设置内入口/深链打开）：合规 7 字段 + HONOR 链接；作者行→GitHub 主页，「仓库」行 value=GitHub→仓库 URL
  LogScreen.kt            # 日志页：行数下拉 + 5 个级别筛选按钮 + 日志列表 + 导出/复制/清除
  theme/DarkMode.kt       # 深色三态枚举：System/Light/Dark（SharedPreferences 持久化，脏数据回退 System）
MainActivity.kt           # 主活动：主体四页（AppPage 内存切换）+ launcher + Shortcuts meta-data + 深链 VIEW filter
AboutActivity.kt          # 关于独立子活动（exported，standard 压栈：从设置入口/深链打开，返回 关于→设置→主页）
AIFreegripApp.kt          # Application：uiState/darkMode/oledBlack/repository/prefs 唯一状态源
BaseAppActivity.kt        # Activity 基类：AppTheme 包裹 + onResume/onPause 桥接握持监听
ui/AppScaffold.kt          # 主活动三页共用外层脚手架（顶栏标题 + 底部导航）
ui/theme/                 # 沿用模板主题，不引入第三方主题库
```

导航约定：**主体三页（主页/模拟/设置）在单一主活动 `MainActivity` 内**（`AppPage` 枚举 + `mutableStateOf` 切换，`singleTask` 防止 shortcut 反复点击堆叠实例，**不引入导航库**）；
「关于」是**独立的 `AboutActivity`**（`exported`），从设置入口或深链 `standard` 压栈打开，顶栏返回箭头与系统返回键都 `finish()`，返回链 关于→设置→主页。
跨界面共享的 `GripUiState`、主题设置、握持监听、偏好全部收敛在 `AIFreegripApp`（Application 唯一状态源），
`BaseAppActivity` 在每个前台活动 `onResume` 注册 / `onPause` 解注册（同屏前台唯一，切换顺序 pause→resume 不断档，repository 幂等）。
返回处理走 `BackHandler`（非主页 tab 先回主页，主页交系统 finish）。
预测性返回：application 级开 `enableOnBackInvokedCallback`，但 **`MainActivity` 显式关闭**（主活动按需求不用预测性返回，
BackHandler/finish 走传统 back 分发）；`AboutActivity` 未覆盖、继承启用。
tab 切换带方向感知滑动动画（`AnimatedContent`：前进自右滑入、后退自左，300ms；padding 挂动画容器外防抖）。
**App Shortcuts**：静态四入口（主页/模拟/设置/关于）声明于 `res/xml/shortcuts.xml`（主活动的 `android.app.shortcuts` meta-data），
经 `aifreegrip://page/{id}` 深链路由——`MainActivity.applyShortcutRoute` 在 `onCreate`/`onNewIntent` 解析切 tab，
「about」先切设置 tab 再压入 `AboutActivity`；⚠️ scheme 必须在主活动注册 VIEW intent-filter——
静态 shortcut 的 intent 是隐式 `VIEW+data`，**resolve 不到会报「未找到应用」**（已修复；副作用是外部应用可借该 scheme 打开对应页面，无敏感数据、无权限）。
主体三页外层统一由 `ui/AppScaffold.kt` 提供 TopAppBar + 底部 `NavigationBar`，页面内容组件不再各自套 Scaffold（避免嵌套 inset 双重填充）。
外跳链接一律 `LocalUriHandler.openUri` 交给系统浏览器，**不新增 manifest 权限**。

显示与语言（设置页）：
- **主题模式**：设置行点开下拉菜单三选一（跟随系统/浅色/深色），**默认跟随系统**；状态存 SharedPreferences。
- **OLED 纯黑**：仅深色模式下把背景与各层级表面覆盖为纯黑（`Theme.kt` 中 `oledBlack` 参数），默认关；
  纯黑会让模块卡与背景融为一体，激活时经 `oledModuleBorder()` 给模块卡补 1dp `outlineVariant` 范围边框；
  底栏 `NavigationBar` 同时换区分色 `#141414`（`AppScaffold` 读 `LocalOledActive`），非 OLED 维持默认 surfaceContainer。
- **应用语言**：跳 Android 原生 `Settings.ACTION_APP_LOCALE_SETTINGS`（`res/xml/locales_config.xml` 声明
  zh-CN/zh-TW/zh-HK/en-US），个别 ROM 无该页时回退 `ACTION_APPLICATION_DETAILS_SETTINGS`；均不需要 manifest 权限。
- **多语言资源**：6 份 `strings.xml`（`values/` 默认 zh-CN、`values-zh/`、`values-zh-rCN/`、`values-en/`、
  `values-zh-rTW/`、`values-zh-rHK/`），**key 必须全量对齐**（lint MissingTranslation）。
  应用名/标题：zh-CN 为「适人握持」，en 为「AI FreeGrip」，zh-TW/HK 为「AI 隨心握」。

### 图标资源规范（启动器图标 + 实况通知素材）

素材：`tmp/brand/hn-lg.svg`（HONOR 标识，42×42，两条纯黑 path，无渐变/描边 → 天然适配 monochrome 层）。
生成器：`tmp/brand/gen_icons.py`（纯 stdlib，解析 SVG path → **预乘坐标**后写死 pathData，规避 VectorDrawable `<group>` 变换顺序偏差；自动向上定位仓库根，可在任意目录运行）。

⚠️ **素材与生成器均不入库**（`.gitignore` 已忽略 `tmp/`）：荣耀官方标识属他人注册商标素材，
不应随本仓库分发；`app/src/main/res/drawable/` 下的**已生成结果**才是入库产物。
改动图标时用本地脚本重新生成即可；若要复现，先自行取得标识素材放到 `tmp/brand/`。

| 资源 | 用途 | viewport | 颜色 | 规格 |
|---|---|---|---|---|
| `drawable/ic_launcher_background.xml` | 自适应背景 | 108 | `#FFFFFFFF` 纯白满幅 | — |
| `drawable/ic_launcher_foreground.xml` | 自适应前景 | 108 | `#FF000000` | 标识 48dp 居中 |
| `drawable/ic_launcher_monochrome.xml` | 主题图标层（API 33+） | 108 | `#FF000000` | 与前景**分文件**，纯黑扁平剪影 |
| `drawable/ic_notification.xml` | 通知 / 实况通知 smallIcon | 24 | `#FFFFFFFF` | 标识 22dp 居中 |
| `drawable/ic_live_tracker.xml` | 实况 tracker icon（**预留，当前未接线**） | 48 | `#FF000000` | 标识 44dp 居中 |
| `mipmap-anydpi-v26/ic_launcher{,_round}.xml` | 自适应图标 | — | — | 三层引用上面三个 drawable |

硬约束（改动前先读）：

- **标识 48dp 不是随手定的**：mask 只保留中心 72dp 区域（半径 36dp），标识是满幅对角构图，
  bbox 角点距中心 `48/2·√2 = 33.9dp < 36dp`；放大到 60dp 变 42.4dp → **圆形 mask 切角**。
- **monochrome 必须与 foreground 分文件**：主题化只取 alpha 通道并整体替换颜色，前景若含渐变/描边会糊成色块。
- **通知 smallIcon 必须纯白 alpha 蒙版**：系统按状态栏色着色，带色会被忽略。
- `minSdk 36` ⇒ 全部设备 ≥26，adaptive icon 恒生效，**不再需要 legacy `mipmap-*/ic_launcher*.webp`**（已删）。
  ⚠️ 但**目录必须保留 `-v26` 限定符**（`mipmap-anydpi-v26/`）：lint 的 `ObsoleteSdkInt` 会建议合并到不带限定符的 `mipmap-anydpi/`，
  **在本项目不可行**——`anydpi` 不提供默认配置，而 legacy 密度变体已删光，实测 AAPT2 直接报
  `resource mipmap/ic_launcher not found`。`-v26` 才是这里唯一的默认配置来源。
- **shortcut 图标保留 Material 线性图标**（`ic_shortcut_*.xml`，白色剪影）：长按菜单四个入口需靠图形区分，不能都用标识。

### 实况通知（Live Update）

Android 16 / API 36 的 promoted ongoing 通知，两种形态：**胶囊**（状态栏小胶囊）与**卡片**（通知栏展开）。

| 资源/类 | 职责 |
|---|---|
| `drawable/ic_notification.xml` | 胶囊左侧的 smallIcon（24dp 白色 alpha 蒙版，系统按状态栏色着色） |
| `notification/LiveUpdateController.kt` | 通知的**唯一出口**：建渠道、拼装胶囊/卡片、按钮 PendingIntent |
| `notification/LiveUpdateSnapshot.kt` | 通知内容快照（真实握姿 + 支持状态），不含 View 依赖 |
| `notification/LiveUpdateReceiver.kt` | 卡片按钮广播接收端（重新检测 / 刷新状态 / **被划掉**），`exported="false"` |
| `notification/LiveUpdateSupport.kt` | 可用性判定（`MIN_SDK_FOR_LIVE_UPDATE = 36`），供设置页置灰与控制器短路共用 |
| `notification/LiveUpdateService.kt` | 前台服务（`specialUse` 类型）：后台/锁屏期间维持监听与进程存活，复用同一条实况通知作常驻通知 |

官方硬性要求（缺一则不提升为实况通知）：样式 ∈ {Standard, BigTextStyle, CallStyle, ProgressStyle, MetricStyle}；
manifest 声明 `POST_PROMOTED_NOTIFICATIONS`；请求提升；ongoing；有 contentTitle；无自定义 RemoteViews；
非分组 summary；未 setColorized(true)；渠道 importance ≠ IMPORTANCE_MIN。

官方文档（<https://developer.android.com/develop/ui/compose/notifications/live-update>）要点与本工程对应：

| 官方要求 | 本工程实现 |
|---|---|
| 胶囊用 `setShortCriticalText` 传状态信息 | 短文案：左侧/右侧/两侧/未握持/未识别/错误（en: Left/Right/Both/None/Unknown/Error） |
| 胶囊宽上限 96dp；**文本 <7 字符才保证全显** | 英文最长 `Unknown` 恰为 7 字符（边界值，96dp 内可能截断）→ 真机需确认；如截断则改用更短词 |
| 卡片用 `ProgressStyle` 呈现进度条 | **不定（indeterminate）进度条**——表示实况通知这项实时活动持续进行中，对应 MD3 `LinearProgressIndicator(progress = null)` |
| **用户划掉后不要重新发布**（`setDeleteIntent` 检测） | `ACTION_DISMISSED` 广播 → `dismissedByUser` → 停止发布，用户重新打开应用才恢复 |
| `canPostPromotedNotifications()` 检测用户是否禁用 | 设置页显示「前往系统设置开启实况通知」入口 |
| 跳系统设置的 action | 文档写 `Settings.ACTION_MANAGE_APP_PROMOTED_NOTIFICATIONS`，**但该常量在 API 37 SDK 中已不存在**，实际可用名是 `Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`（since=36）→ 本工程用后者 |
| 被提升的通知卡片「默认展开、不可折叠」 | 系统行为，无需干预 |

⚠️ **版本兼容（易踩坑）**：`Notification.Builder.setRequestPromotedOngoing` 是 **API 36.1** 才有的方法，
在 36.0 上直接调用会抛 `NoSuchMethodError`。因此**必须用 `NotificationCompat.Builder.setRequestPromotedOngoing()`**——
androidx 内部统一走 extras 键 `android.requestPromotedOngoing`，36.0 / 36.1+ 行为一致（`setShortCriticalText` 同理）。
这要求 `androidx.core` ≥ 1.17（当前 1.19.1）。

形态与展开规则（对应需求）：

- **胶囊**：左侧 smallIcon，右侧 `shortCriticalText` = 左侧/右侧/两侧/未握持/未识别/错误（en: Left/Right/Both/None/Unknown/Error）。
- **卡片**：正文 = 完整握持状态（左手握持/右手握持/双手握持/未握持/未识别）；异常时挂「重新检测 + 查看详细」；
  「AI 随心握未开启」（错误码 2）时挂三按钮：打开设置 / 刷新状态 / 查看详细。
- **胶囊态遇错误** → 更新通知时**重置提醒状态**（`setOnlyAlertOnce(false)`），卡片带错误详情展开；
  **本来就是错误态** → 回到胶囊态**不展开**、不重复提醒（`LiveUpdateController.lastPublishedWasError` 记录）。
- **只跟随真实握姿**：`AIFreegripApp` 只在 repository 的真实回调里调 `publishLiveUpdate()`；
  模拟器只写 `uiState.simulatedGrip`，完全不参与通知内容。
- **用户划掉 vs 前台服务**：官方要求「划掉后不要重新发布」，但前台服务继续运行会让系统
  把常驻通知重新贴回。故 `ACTION_DISMISSED` 广播里**一并停止前台服务**，
  让「划掉」真正生效；用户下次打开应用（`onResume`）会重新启动服务并恢复发布。
- **卡片进度条**：`Notification.ProgressStyle` 的**不定（indeterminate）模式**
  （`setProgressIndeterminate(true)` + `setStyledByProgress(false)`），表示这项实时活动持续进行中——
  语义对应 MD3 的 `LinearProgressIndicator(progress = null)`。
  ⚠️ **通知里放不了 Compose 组件**：通知卡片由系统模板渲染，不在 App 的 View 树内，
  因此无法直接用 MD3 的 `LinearProgressIndicator`；通知体系里唯一可用的进度条就是 `ProgressStyle`。
  该模式下 `setProgress` / `setProgressSegments` / `setProgressPoints` / `setProgressTrackerIcon`
  **全部被忽略**，故不需要握姿比例统计（原 `GripDistribution` 已删除）与 tracker 图标
  （`ic_live_tracker` 保留为预留素材，当前未接线）。
- **权限**：`POST_NOTIFICATIONS`（运行时，MainActivity 申请；拒绝则关闭开关，避免显示"已开启"但无通知）
  + `POST_PROMOTED_NOTIFICATIONS`（非运行时，manifest 声明）
  + `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE`（前台服务，见 2.4 的例外说明）。
  以上均仅用于本程序通知功能，不涉及个人信息。
- **降级预案**：若将来把 minSdk 下调到 36 以下，改 `LiveUpdateSupport.MIN_SDK_FOR_LIVE_UPDATE` 即可——
  设置页开关自动置灰并呈现为关闭，控制器直接 `cancel()` 不发布。

设计约定：

- **单一出口**：所有 SDK 调用只出现在 `SmartGripRepository`，UI 只依赖 `GripState`/`GripSupportStatus`，不直接 import `com.hihonor.*`。这样单元测试无需真机/SDK。
- **状态持有**：`AIFreegripApp`（Application）用 `mutableStateOf` 持有 `GripUiState`（含 `GripState` 与支持状态）与主题设置，`MainActivity` 与 `AboutActivity` 观察同一实例；Repository 以回调暴露状态，回调内**先切主线程**（`Handler(Looper.getMainLooper())` 或 `runOnUiThread`）再更新 Compose state。
- **注册幂等**：`BaseAppActivity.onResume` 注册前判断当前支持状态为 0 且尚未注册，防止重复注册；`onPause` 解注册并置空 listener（每个前台界面各接一次，前台同时只有一个）。
- **错误可视化**：状态 1/2/3/4 分别在 `GripStatusCard` 显示对应引导文案（含 2.3 表中的设置路径，状态 2 提供「智能辅助」与「荣耀 AI & YOYO」两条路径），状态 2、3 提供「尝试重新检测」按钮，状态 4 提供「重新检测 + 重启应用」按钮。
- **不引入** Hilt/Room/Retrofit/导航库——演示程序 单主活动 + 独立关于子活动 + Compose（状态收敛在 `AIFreegripApp`）即可，避免过度设计。

### 日志页（应用内日志）

底栏第四个 tab（模拟与设置之间）。数据源 `log/LogRepository`：**内存环形缓冲，重启即消失**。

| 项 | 规则 |
|---|---|
| 容量 | 500（默认）/ 2k / 5k / 10k，**记忆**（SharedPreferences `log_max_lines`） |
| 筛选 | 5 个级别按钮（fatal/error/warn/info/debug）可点击切换显隐，**默认全显、不记忆** |
| 级别来源 | debug=模拟器操作；info=传感器读取；error/fatal=按 SDK 错误码分级（`LogLevel.fromSupportCode`：4→FATAL，1/2/3→ERROR）；warn=**应用自身权限问题**（如实况通知已开但未授予 `POST_NOTIFICATIONS`） |
| 导出 | SAF（`ACTION_CREATE_DOCUMENT`）选位置存 `.log`，**不需要任何存储权限** |
| 复制 | 写系统剪贴板 |

⚠️ 实现要点：
- 条目用 Compose `SnapshotStateList`（增量刷新），**不要**每次全量 `toList()`——握持回调频繁，全量重建会拖慢界面；
- 状态变更统一 post 到主线程（SDK 回调线程 / 广播线程都可能写日志）；
- `POST_NOTIFICATIONS` 未授予时 `notify()` **不抛异常而是静默丢弃**，故权限告警必须**主动查权限**而非靠捕获异常。

---

## 5. 任务分期（按顺序执行，每期结束须可编译）

> 构建/测试命令（Windows PowerShell）：`./gradlew build`、`./gradlew test`、`./gradlew connectedAndroidTest`（需设备）。无荣耀真机时：SDK 相关代码保证编译通过，UI 用模拟状态预览。

- **P0 — 仓库与依赖**：settings.gradle.kts 加 Maven 仓；`libs.versions.toml` 加 smartgrip 依赖；验证坐标可解析（见 2.1 风险点）；提交一次。
- **P1 — 数据层**：实现 `GripState`、`GripSupportStatus`、`SmartGripRepository`（支持状态查询 + 注册/解注册 + 回调线程切换）；为状态映射写单元测试（`app/src/test`）。
- **P2 — 主界面**：`MainScreen` + `GripStatusCard` + `AdaptedLayout`，按 2.4 生命周期接到 `MainActivity`；5 种握姿 + 5 种支持状态均可在 Compose `@Preview` 中预览。
- **P3 — 合规页**：`AboutScreen` 展示第 3 节披露字段；从设置页「关于」入口可达（子页面 + 返回）。
- **P4 — 真机验证**：在支持设备（见支持的设备列表文档）上验证：支持状态 0 全流程、状态 2/3 的引导跳转文案、onPause/onResume 反复注册无泄漏、横竖屏/前后台切换稳定。
- **P5 — 收尾**：README（接入步骤 + 截图 + 支持设备说明）、`.gitignore` 复核（勿提交 aar/keystore/local.properties）、全量构建通过。
- **P6 — 图标与 SDK 版本跟进**（2026-11 已完成）：
  - 启动器图标改造为自适应图标三层 + 独立 monochrome 层，实况通知素材只备料不启用（见「图标资源规范」）；
  - SDK 升级 1.0.0.300 → 1.0.0.302：公开 API 未变、实现重写，新增设备门槛 `brand=honor && SDK_INT>=36`（见 2.1/2.2）。
  - ⚠️ P4 真机验证必须用 **Android 16+ 的荣耀机型**，否则一律返回「设备不支持」。

---

## 6. 通用约定

- 新增依赖一律进 `gradle/libs.versions.toml`，不写死坐标。
- Kotlin 官方代码风格（`kotlin.code.style=official`）；中文注释解释「为什么」，不复述代码。
- 敏感文件（`*.jks`/`*.keystore`/`keystore.properties`/`local.properties`/`.idea/`）已被 `.gitignore` 排除，禁止提交。
- 修改 SDK 交互时，回头核对第 2、3 节，确保生命周期、线程、错误处理、合规披露未被破坏。
- 文档要点与线上不一致时，以第 2 节列出的官方链接为准，并同步更新本文件。
