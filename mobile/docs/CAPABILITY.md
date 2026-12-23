# 能力说明 — 选车、数据来源、车况字段、控制能力、计划规则、配置缺项与回退

> 本文所有字段/接口均来自 `lynkco-signin-app/usp-api.js`、`lynkco-api.js`、`trigger.js` 的离线对照。
> 「实测状态」一栏只陈述本轮实际做过的验证：**离线契约通过；真机未测**，真实车控不在本期范围。

## 1. 选车与数据来源

- 登录后自动取车（也允许设置页手动刷新）：`GET /auth/oauth2/access-code`（手机列表路径 appsecret 头为空、x-ca 原生签名）→ GRIC JWT → `GET /ms-vehicle-core/api/v1.0/vehicle/favorite-vehicles`。
- 列表解析：`data[]`；VIN 转大寫、17 位字母数字、排除 I/O/Q；按返回顺序去重；保留 `defaultCarFlag`、`seriesName/modelName/modelCode`、`seriesCode`；展示脱敏。
- 选车优先级：上次同账号选择仍在列表 → 首辆带默认标志的有效车 → 首辆有效车。多车显式切换仅接受当前列表成员。
- 手机选车**不**请求 `vehicleDetail`、不依赖车辆绑定 AES 字段。
- 手机车况/车控/行程只走 USP：`/api/v1/uspAggregation/*`；失败不切 GRIC。
- 手表保持现有 BlueXlink + GRIC `vehicleStatusLatest` 只读链路，手机选车不授予手表查询权限，USP 快照不写 GRIC 缓存。
- 状态缓存按账号+车辆隔离，手机 `PhoneStatusCache` 与手表 `VehicleSession` 不共享。
- 手机 GRIC 列表配置与手表 GRIC 配置**独立**（`lynkco-phone-gric` vs `lynkco-gric` 加密存储）；手机只存 gricSecret 与可分发参数，不存 vehicleAesKey/vehicleAesIv/lynkcoAppsecret；不请求 `vehicleDetail`。
- `vehicleKey`（sha256(vin) 前 12 位）按账号 Keystore 加密保存，用于下次同账号匹配；实际 VIN 只来自最新授权列表内存对象。

## 2. 车况字段表（usp-api.js queryVehicleState）

| UI 字段 | USP 路径 | 类型/单位 | 有效值 | 异常处理 | 缺省显示 |
| --- | --- | --- | --- | --- | --- |
| 电量% | basicVehicleStatus.chargeLevelPct | number,% | 0–100 | 越界→null+issue | 未知 |
| 纯电续航 | basicVehicleStatus.distanceToEmptyOnBatteryOnly | number,km | 0–1500 | 越界→null+issue | 未知 |
| 燃油续航 | basicVehicleStatus.distanceToEmpty | number,km | 0–1500 | 越界→null+issue | 未知 |
| 油量% | basicVehicleStatus.fuelLevelPct | number,% | 0–100 | 越界→null+issue | 未知 |
| 车内/外温度 | vehicleEnvironmentStatus.interiorTemp / exteriorTemp | number,℃ | -50–80 | 越界→null+issue | 未知 |
| 湿度 | vehicleEnvironmentStatus.relHumSts | number,% | 0–100 | 越界→null+issue | 未知 |
| 胎压 | vehicleTyreStatus.tyreStatus{Driver,Passenger,DriverRear,PassengerRear} | number,kPa | 0–600 | 越界→null+issue | 未知（四轮不得错位） |
| 胎温 | vehicleTyreStatus.tyreTemp* | number,℃ | -50–80 | 同上 | 未知 |
| 胎压预警 | vehicleTyreStatus.tyrePreWarning* | number | 0/7 正常，其余预警 | 未知枚举→issue | 未知 |
| 保养 | vehicleMaintainStatus.distanceToService / daysToService / engineHrsToService / serviceWarningStatus | number | — | 缺失→null | 未知 |
| 里程 | vehicleRunningStatus.odometer；缺失时读 basicVehicleStatus.odometer | number,km | ≥0 | — | 未知 |
| 油液 | vehicleMaintainStatus.engineOilLevelStatus；vehicleEngineStatus.* | 枚举 | 0正常/1偏低/2过低/3,4偏高/7未知 | 未知枚举→issue | 未知 |
| PM2.5 | vehicleEnvironmentStatus.interiorPM25 / exteriorPM25 | number | 0–1000 | 越界→null | 未知 |
| 锁/门窗 | vehicleDoorCoverStatus.* / vehicleWindowStatus.* | 枚举 | 1/2/0 等 | 逐字段枚举，不跨字段套用 | 未知 |
| 位置 | vehicleLocationStatus.latitude/longitude/altitude | number | lat[-90,90] lng[-180,180] | 非法→null+issue | 不予显示 |
| 位置可信 | marsCoordinates / posCanBeTrusted / carLocatorStatUploadEn / updateTime | bool/time | GCJ-02 已转换不重复转换 | 不可信/过期→提示 | 提示不可信 |
| 空调/加热状态 | vehicleClimateStatus.airBlowerActive / defrostActive / steerWhlHeatgAvlSts / drvHeatSts / passHeatingSts / rapidCoolingActive / rapidWarmingActive | bool/int | — | — | 未知 |
| 使用模式 | basicVehicleStatus.usageMode / preClimateActive | int/bool | — | — | 未知 |

- `data=null` / 空对象 / 无可识别字段 / 响应 VIN 与请求不符 → 不写缓存、不判成功（`hasSnapshot=false`）。
- 采样时间 `data.updateTime` 与本次查询时间 `queriedAt` 分开保存；无采样时间则 null。
- 异常、越界、未知枚举记入 `issues`，不得把未知推断成正常；合法 0 保留。
- 证据：`lynkco-signin-app/usp-api.js:694–797`；离线样本见 VehicleStatusRichTest / VehicleStatusCacheTest。

## 3. 逐项控制能力表（手机 USP，默认开关全部关闭）

| 动作 | 端点 | 参数要点 | 前置条件 | 终态 | 风险 | 默认开关 | 实测状态 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 开关空调/调温 | climateControl | conditioner=1; operation=1开/2关; temp 16–30℃ 0.5步; 字符串一位小数; duration 900 | 已选车+登录+确认+闸门 | operationResult 1 成功/2 失败/未知→核实 | 误开耗电 | 关 | 离线契约通过；真机未测 |
| 座舱通风 | climateControl | operation 1/2; ventilationLevel=2; ventilations=[99]; duration=60 | 同上 | 同上 | 耗电 | 关 | 离线契约通过；真机未测 |
| 方向盘加热 | climateControl | heats=[8]; heatLevel 1–3; 关=0; duration 900 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 主/副驾座椅加热 | climateControl | heats=[1|2]; heatLevel 1–3; 关=0; duration 900 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 主/副驾座椅通风 | climateControl | ventilations=[1|2]; ventilationLevel 1–3; 关=0; duration 900 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 急速降温 | temperature/intelligent | paa=0 type=3 duration=90 paaAcTemp=15.5 paaVlt=true paaVltPos=8 paaVltDuration=60 paaVentilation=[11,19] paaVentilationValue=3 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 急速升温 | temperature/intelligent | 同上，paaAcTemp=28.5 paaSw=true paaVlt=false paaHeat=[11,19] paaHeatValue=3 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 锁车/解锁 | doorControl | positions=[0]; operation 2锁/1解 | 同上 | 同上 | 误锁/误解锁 | 关 | 离线契约通过；真机未测 |
| 打开尾门 | doorControl | targets=[1]; operation=1 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 全窗/天窗/遮阳帘/透气 | windowControl | position=[1/2/3/4]; operation 1开/2关; 仅全窗带 percent 100/0 | 同上 | 同上 | 误开 | 关 | 离线契约通过；真机未测 |
| 寻车 | searchVehicleLight | operation 1鸣笛/2闪灯/3两者 | 同上 | 同上 | 扰民 | 关 | 离线契约通过；真机未测 |

发送次数：确认后最多 1 次逻辑下发 / 1 次 HTTP 写；唯一重试例外 = 网关明确「已有指令在执行」且明确未受理无回执编号 → 6 秒后复核，最多追加 1 次（合计 ≤2 次 HTTP 写）。安全验证/车辆拒绝/网关失败/busy 用尽 → D5「请在领克 APP 手动操作」。未知结果 → 先核实。
（此表为能力与契约；所有真实写入在本期开关关闭：CONTROL_DISABLED。）

## 4. 计划执行规则

- 每日签到 / 每日分享：默认关闭；开关、时间、仅工作日、随机分钟（0–240）。基准默认 08:30 / 12:00，抖动上限 30 / 60。
- `dailyOffset(dateStr,key,jitter)`: `h=7; for c in (dateStr+"|"+key): h=(h*131+ord(c))%2147483647; return h%(jitter+1)`；目标分钟=(基准分钟+偏移)%1440。固定向量：2026-12-22 signin/30→10，share/60→1；2026-12-23 signin/30→5。
- 窗口：目标分钟至其后 20 分钟（含边界，不跨本地日期）。早到重排；晚到记「错过」并排下一次。
- 去重：账号 + 任务类型（预约再加稳定 ID）+ 业务日期；计划版本拒绝旧任务。手动与后台共享互斥与持久记录。
- 空调预约最多 3 条（第 4 条拒绝）：稳定 ID、账号、车辆、开关、星期、时间、温度、座椅/方向盘加热偏好。
- 到期只提醒：手机通知 + 记录，通知点击须前台重新核对账号/车辆/参数并逐项走闸门；**后台 Worker 无 VIN、无车控写入**。切车后旧车预约停用，不自动改绑。
- 通知被拒：保留计划页到期记录并提示；仅在用户启用提醒时申请权限。
- 证据：trigger.js:127–141,166–206,320–332；ScheduleTimeTest、ScheduleWorkerTest、ScheduleRepositoryTest。

## 5. 配置缺项提示与回退

| 配置组 | 字段（不填值） | 缺项提示 | 影响 |
| --- | --- | --- | --- |
| 领克登录/任务 secrets | nativeAppKey / nativeAppSecret / nativeAppCode / loginAppCode | 「缺少配置：…」只列键名 | 只阻登录/今日，其它仍可启动 |
| 手机 GRIC（独立存储） | gricSecret / appId / appVersion / tenantId / salesPlatform / tspPlatform / vehicleBrand | 同上 | 只阻依赖选车的业务；今日仍可用；与手表 GRIC 配置互不影响 |
| 手机 USP（独立存储） | getAccessKeyIDNew / getAccessKeySecretNew / getAppCodeNew / getXCaStageNew / getApiBaseUrlNew | 「USP 不可用」 | 明确提示 USP 不可用；禁止切 GRIC |
| 手表互联 | sdkKey（本机加密保存） | 沿用手表缺项提示 | 不影响手机 |

- 配置解析：完整本机配置 > 可随包分发的默认参数；本机配置只要出现就不与默认值拼接；占位符/无法解密/环境不一致均有独立 problem。
- 不把任何真实值写进源码、样例、测试报告或日志；`AppDefaultsTest` 只用合成值。
- 回退：同包名同证书且版本号更高的只读构建可覆盖安装；`docs/vivo-watch/P5-quality.md` 的真机矩阵另行执行。数据格式版本 `version=1`，不可识别数据停用并提示，不静默重置。
