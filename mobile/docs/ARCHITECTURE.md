# 架构文档 — 领克助手 Android 原生移植（v0.6.3）

## 1. 范围

- `:app` 单模块，Kotlin + Jetpack Compose + MVVM。包根 `dev.lynkco.probe`。
- 手机业务：领克登录/签到/分享/积分走领克网关；手机车况、车控、行程只走 USP。
- 手表：保持原有 BlueXlink + GRIC 只读链路（StatusProtocol → StatusResponder → vehicleStatusLatest），本期不改表端源码。
- 根包仅保留应用入口 `MainActivity.kt`；其它生产文件全部按职责落在 app/core/data/domain/feature/ui/worker/notification 子包。

## 2. 目录与依赖方向

| 层 | 包 | 允许职责 | 边界（已核对） |
| --- | --- | --- | --- |
| 入口 | `MainActivity`、`app/navigation`、`app/di` | 系统入口、窗口保护、权限回调、导航、组装真实实现和生命周期 | 不处理业务/签名/缓存/轮询；BLUETOOTH 权限只服务旧 BLE 诊断 |
| feature | `feature/<功能>` | Screen / ViewModel / UiState；单向读不可变状态 + 事件入 ViewModel | 新增 ViewModel 通过构造参数注入假数据源（TodayViewModel）；未持有 Activity/WebView/SDK |
| domain | `domain/model`、`domain/usecase`、`domain/repository` | 业务模型、选车策略、控制确认与回执状态机、调度/积分规则、**仓库契约**（TaskGateway/PhoneVehicleGateway/PhoneStatusGateway/TripGateway/PhoneControlGateway/PhoneControlRepository/ScheduleRepositoryContract/ScheduleLedgerContract） | 无 android/androidx 导入；domain 不引用 data.remote 实现（0.6.3 消除） |
| data | `data/remote/{lynkco,gric,usp}`、`data/local`、`data/repository`、`data/watch` | 网关请求/响应、签名、解析、会话、缓存、存储、SDK 适配 | 不依赖 UI；手机 USP 与手表 GRIC 的授权、选择、缓存独立 |
| core | `core/{common,config,logging,network,security}` | 通用结果、传输、加密、配置契约、脱敏日志 | 不依赖具体业务；各网关签名留在 data/remote |
| ui | `ui/theme`、`ui/components`、`ui/UiState.kt` | 主题、共享状态展示组件 | 只接收展示数据与事件 |
| worker/notification | `worker/ScheduleWorker.kt`、`notification/NotificationHelper.kt` | 定时判定、去重、提醒文案 | 无车控发送能力；提醒只跳前台复核 |

依赖方向（自上而下，禁止反向）：`MainActivity/app` → `feature` → `domain` ← `data` → `core`。`ui` 被 feature 引用；`data` 实现 `domain` 的契约。

## 3. 数据流

1. UI 事件 → `feature/*ViewModel` → 业务用例（domain/usecase）或仓库接口 → 数据层 → 结果回填不可变 `ScreenState`（LoggedOut / Loading / Empty / Content / Error）。
2. 一次请求开始先抓「账号 + 车辆 + 会话代际 + 选车代际 + 授权代际」快照（`VehicleSession.snapshot`）；提交缓存/刷新页面前用 `stillCurrent/commitStatus` 复核，A→B→A 也拒绝旧回复。
3. 会话是进程级单例：`LynkCoRuntime.shared` → `LynkCoSessionRegistry.getOrCreate`；并发续期 single-flight；`authorized` 只包可重放的只读查询（UT-03 的 RequestPolicy）。
4. 手机与手表的状态完全隔离：`PhoneStatusCache` / `PhoneVehicleSession` 独立于 `VehicleSession`（手表）；`PhoneVehicleSession.select` 不写 `VehicleSession`，`PhoneStatusCache` 不写 GRIC 缓存。
5. 生命周期：`MainActivity.onCreate` 调 `runtime.installBridge()`（进程级一次）→ 离页仍能应答；`LaunchedEffect` 的 `session.restore()` 幂等。
6. 车控：`PhoneControlGate` 默认 CONTROL_DISABLED；确认绑定账号/车辆/会话版本/授权代际/全部意图参数/一次性编号/120s TTL；同车在途只允许一条；`VehicleControlApi` 构造报文 → `UspApi.control` → `ControlReceipt` 轮询规则（4s×20）。

## 4. T0.2 → T0.3 逐文件迁移清单（原路径相对 dev/lynkco/probe）

源：LynkCoHelper/mobile 的 24 个 Kotlin 生产文件 + 19 个测试类（2026-12-22 引入）。

| 批次 | 原文件 / 原声明 | 目标包与职责 | 引用与对应测试 | 回归结果 |
| --- | --- | --- | --- | --- |
| A | `LynkCoApi.kt` 的 `HttpTransport/HttpRequest/HttpResponse` | `core/network/HttpTransport.kt` | 全部网关与测试 fake | 通过（基线 185→迁移后 185，0 失败） |
| A | `LynkCoApi.kt` 的 `LynkCoErrorKind/LynkCoError/LynkCoResult/LynkCoTokens/LynkCoSecurityConfig/LynkCoGeetest/LynkCoRefreshGateway` | `core/common/LynkCoResult.kt` | error 映射（UT-03） | 通过 |
| A | `UrlConnectionTransport.kt` | `core/network/UrlConnectionTransport.kt` | 生产 HttpTransport 实现 | 通过 |
| A | `KeyStoreBox.kt` | `core/security/KeyStoreBox.kt` | 手表 SDK 密钥存储（原键 `xlink-sdk` 不变） | 通过 |
| A | `LynkCoVault.kt` 的 `LynkCoCrypto` | `core/security/LynkCoCrypto.kt` | AES-GCM 别名/格式不变 | 通过 |
| A | `LynkCoVault.kt` 的 3 个 Store | `data/local/LynkCoVault.kt` | 存储键 lynkco-session / lynkco-signing / lynkco-gric 与别名不变 | 通过 |
| B | `LynkCoApi.kt`（LynkCoSecrets/LynkCoApi/parseExpiryMs） | `data/remote/lynkco/LynkCoApi.kt` | LynkCoApiTest 11 例 | 通过 |
| B | `LynkCoSign.kt` | `data/remote/lynkco/LynkCoSign.kt` | LynkCoSignTest 9 例 | 通过 |
| B | `GricApi.kt`（含 GricSecrets/VehicleGateway/VehicleIdentifier） | `data/remote/gric/GricApi.kt` | GricApiFlowTest/GricAuthTest/GricContractTest | 通过 |
| B | `GricSignature.kt` | `data/remote/gric/GricSignature.kt` | GricSignatureTest | 通过 |
| B | `LynkCoSession.kt` | `data/repository/LynkCoSession.kt` | LynkCoSessionTest 37 例 | 通过 |
| B | `LynkCoSessionRegistry.kt` | `app/di/LynkCoSessionRegistry.kt` | 进程级单例，测试 pageRebuildSharesOneAppLevelSession | 通过 |
| C | `VehicleModels.kt` 的 LynkCoVehicle/VehicleIds/VehicleStatus | `domain/model/VehicleModels.kt` | VehicleModelsTest；新增 modelCode/seriesName 默认字段 | 通过 |
| C | `VehicleModels.kt` 的 `VehicleStatusParser` | `data/remote/gric/VehicleStatusParser.kt` | VehicleModelsTest 18 例（原语义不变） | 通过 |
| C | `VehicleSession.kt`（VehicleSelection/StatusSnapshot） | `data/repository/VehicleSession.kt` | VehicleSessionTest 6 例 | 通过 |
| C | `ControlGate.kt`（含 ControlCapability*） | `domain/usecase/ControlGate.kt` | ControlGateTest 15 例（表端 7 项白名单不变） | 通过 |
| D | `LinkScreen.kt` 的 `Bridge`（IDataReceiver） | `data/watch/Bridge.kt` | StatusResponder 驱动、PING/PONG | 通过 |
| D | `StatusProtocol.kt` | `data/watch/StatusProtocol.kt` | StatusProtocolTest 7 例 | 通过 |
| D | `StatusResponder.kt` | `data/watch/StatusResponder.kt` | StatusResponderTest 32 例 | 通过 |
| D | `XlinkProtocol.kt` | `data/watch/XlinkProtocol.kt` | XlinkProtocolTest 3 例 | 通过 |
| D | `BleProbe.kt` | `data/watch/BleProbe.kt` | 旧 BLE 诊断保留 | 通过 |
| D | `Protocol.kt` | `data/watch/Protocol.kt` | ProtocolTest 3 例 | 通过 |
| E | `MainActivity.kt` | 根包 `MainActivity.kt` | 入口全名 dev.lynkco.probe.MainActivity 不变；FLAG_SECURE 保留 | 通过 |
| E | `LynkCoRuntime.kt` | `app/di/LynkCoRuntime.kt` | 新增 taskApi/uspApi/phoneVehicles/phoneStatusCache；installBridge | 通过 |
| E | `LinkScreen.kt` 的 Composable | `feature/watch/LinkScreen.kt` | 互联入口；legacy/login/watchVehicles 路由 | 通过 |
| E | `LynkCoLoginScreen.kt` | `feature/auth/LynkCoLoginScreen.kt` | 原登录流程 + 极验回调 | 通过 |
| E | `LynkCoGeetestHtml.kt` | `feature/auth/LynkCoGeetestHtml.kt` | LynkCoGeetestHtmlTest | 通过 |
| E | `LynkCoVerifyGuard.kt` | `feature/auth/LynkCoVerifyGuard.kt` | LynkCoVerifyGuardTest 11 例 | 通过 |
| E | `VehicleScreen.kt` | `feature/watch/VehicleScreen.kt` | 原手表配套授权页（保持 vehicleDetail 校验） | 通过 |
| 新增 | 无原文件 | `app/navigation/AppNavigation.kt`、`ui/theme/AppTheme.kt`、`ui/components/Common.kt`、`ui/UiState.kt` | 五页 Tab + 互联/登录路由 | 编译通过 |

测试同批迁移到镜像包：`test/java/dev/lynkco/probe/{data/remote/lynkco,data/remote/gric,data/repository,domain/usecase,data/watch,feature/auth,integration}`；跨模块 JVM 测试位于 `test/.../integration`（CompiledHomeIntegrationTest、CrossEndIntegrationTest、P5SoakTest、PortingIntegrationTest）。

## 5. 新业务落位

| 模块 | 文件 | 说明 |
| --- | --- | --- |
| 配置 | `core/config/AppDefaults.kt`、`data/local/{PhoneGricSecretStore,UspSecretStore,VehicleKeyStore,ControlLedgerStore,SettingsStore}.kt` | 字段契约与解析（UT-01）；手机 GRIC/USP/vehicleKey/控制账本/个性化设置均本机加密存储；`AppConfigResolver` 接入运行时配置状态 |
| 日志 | `core/logging/LogRedactor.kt` | 白名单 safeLine、二次脱敏、7 天/5MiB LogStore（UT-25） |
| USP | `data/remote/usp/{UspSign,UspApi,UspResult,VehicleControlApi}.kt` | 签名（UT-11）、端点（UT-12）、结果分层（UT-03）、动作报文（UT-13） |
| 富车况 | `domain/model/VehicleStatusRich.kt`、`data/repository/PhoneStatusCache.kt` | 6.6 字段映射与 issues（UT-15/16） |
| 手机选车 | `data/remote/gric/PhoneVehicleListParser.kt`、`domain/usecase/VehicleSelectionPolicy.kt`、`data/repository/{PhoneVehicleSession,PhoneVehicleRepositoryImpl}.kt` | 6.1.1 三层优选择一 + vehicleKey 加密持久化 + 迟到回复丢弃（UT-04/05/06、PhoneVehicleSessionTest） |
| 今日 | `data/remote/lynkco/LynkCoTaskApi.kt`、`domain/model/TaskModels.kt`、`domain/usecase/{CheckinFlow,ShareFlow}.kt`、`feature/today/TodayScreen.kt`+`TodayViewModel.kt` | 签到/分享/积分（UT-07/08/09） |
| 手机控制 | `domain/usecase/{PhoneControlGate,ControlReceipt,ControlDispatch}.kt`、`data/repository/PhoneControlService.kt`、`feature/control/{ControlScreen,ControlViewModel}.kt` | 闸门/回执/重试 + 封闭任意写入口 + 确认/派发/HTTP/受理/结果分计数 + 4s×20 轮询（UT-14/17/18、PhoneControlServiceTest） |
| 行程 | `domain/model/TripModels.kt`、`domain/usecase/{TripPaging,TripDetail}.kt`、`data/repository/{TripCache,TripRepositoryImpl}.kt`、`feature/trip/{TripScreen,TripViewModel}.kt` | 分页/详情/GCJ-02 + 10 分钟缓存（UT-19/20） |
| 计划 | `domain/model/ScheduleModels.kt`、`domain/usecase/ScheduleTime.kt`、`data/repository/ScheduleRepository.kt`、`worker/ScheduleWorker.kt`、`feature/schedule/ScheduleScreen.kt`、`notification/NotificationHelper.kt` | 时间偏移/窗口/去重/提醒（UT-21/22/23） |
| 设置 | `domain/model/SettingsState.kt`、`data/local/SettingsStore.kt`、`feature/settings/{SettingsScreen,SettingsViewModel}.kt` | 标题/排序/恢复默认/配置管理/日志导出清空（UT-26） |

## 6. 兼容约束核对

- `applicationId` / `namespace` = `dev.lynkco.probe`；入口 = `dev.lynkco.probe.MainActivity`；minSdk 33 / target+compile 36 不变；包内 `app/libs/device-rpc.aar` 原样。
- AndroidManifest 权限/组件/元数据原样（BLUETOOTH_SCAN/CONNECT、INTERNET、appid 106194466、health.device.manager.version=1）；未增无障碍、悬浮窗。
- FLAG_SECURE 在 MainActivity.onCreate 保留；`KeyStoreBox` 的 alias `xlink-sdk` 与 AES-GCM 格式不变；三份领克存储键不变。
- `wm` 无新增 Gradle 依赖（保持原 plugins/依赖版本），未引入 DI 框架/路由框架/新 Gradle 模块。
- 原 185 个测试（19 类）全部保留 → 迁移后同数同语义通过；新增 124 个测试 → 总 309。

## 7. 已知边界与待办

- UI 设备级（Compose）+ WorkManager 系统唤醒、权限弹窗、覆盖安装、回退演练未在设备执行：标 待设备验证。WorkManager 依赖与调度逻辑已在 0.6.2 接入（见 ACCEPTANCE §8）。
- 0.6.3：登录/手表配套旧页已拆 ViewModel（LynkCoLoginViewModel/LinkViewModel/WatchVehicleViewModel），WatchVehicleViewModel 恢复同一有效会话下的已验证车辆列表；新增 domain/repository 契约，domain 不再引用 data.remote；五个主页面全部接通真实实现（无固定空列表/空回调占位）。
- 手机 GRIC 列表授权与真实 USP 响应未联网核实（真机待验）；本轮所有契约由合成样例与假传输验证。
