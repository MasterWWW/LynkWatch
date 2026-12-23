# 验收记录（ACCEPTANCE）— 领克助手 Android 原生移植 v0.6.3

- 工程根：/Users/weichaoying/code/other/LynkCoApp（唯一实施目录）
- 候选版本：0.6.3 / versionCode 17（debug，签名 874c2dbb…368）
- 日期：2026-12-23
- 状态口径：**离线通过** = 合成数据/假传输/虚拟时间自动化测试已通过；**设备待验** = 需模拟器/真机 UI、权限或系统调度，未执行；**待真机验证** = 需用户授权账号与真实网关，未执行。
- 本轮结论：G0 / G0-A 通过（离线）；G1 离线通过（339/339）；G2 设备部分**阻塞待验**；G3 交付物齐全（注明限制）；G4 真机**待验**。真实车控写入次数：**0**（开关 CONTROL_DISABLED）。

## 1. 任务进度（T0.1 → T5.3）

| 任务 | 状态 | 说明 / 证据 |
| --- | --- | --- |
| T0.1 本地工程与基线 | 完成 | .verify/T0.1-baseline 全量：node 30/30，JUnit 185/185，lint 0err（reports/T0.1-baseline.md） |
| T0.2 架构盘点 | 完成 | docs/ARCHITECTURE.md §4 逐文件迁移清单（A–E） |
| T0.3 分批重构 | 完成 | A–E 逐批迁移，测试同步镜像包 |
| T0.4 架构回归 | 完成（离线） | 0 skip；设备行为复核待设备 |
| T0.5 应用配置 | 完成（离线） | AppDefaultsTest 9 例；0.6.3 接入 AppConfigResolver + UspSecretStore/PhoneGricSecretStore |
| T0.6 会话与结果 | 完成（离线） | LynkCoSessionTest 37、LynkCoApiTest 11、RequestPolicyTest / UspResultTest |
| T0.7 GRIC 手机选车 | 完成（离线） | 0.6.3 新增 PhoneVehicleSessionTest 5（autoPick/空列表清会话/加密 vehicleKey/A→B→A 旧回复）；真机待验 |
| T1.1 任务接口 | 完成（离线） | LynkCoTaskApiTest、ShareFlowTest、EnergyReconcileTest；签到未知状态零写入、分享查询参数签名/Origin/动态时间/幂等分层 |
| T1.2 今日页及导航 | 完成（离线） | 0.6.3 TodayScreen/TodayViewModel 接通签到/分享/复制链接/积分补拉；签到分享不依赖已选车辆 |
| T2.1 USP 网关 | 完成（离线） | UspSignTest 6、UspApiTest 4；`uspConfig` 不再恒空 |
| T2.2 动作与结果解析 | 完成（离线） | VehicleControlApiTest 7、ControlReceiptTest 3 |
| T2.3 富车况 | 完成（离线） | VehicleStatusRichTest 7（新增仅非法字段/错车 VIN）；PhoneStatusRepositoryImpl |
| T2.4 手机控制闸门 | 完成（离线） | PhoneControlGateTest 6、ControlDispatchTest 3、ControlGateTest 15；0.6.3 PhoneControlServiceTest 5 |
| T2.5 车控页 | 完成（离线） | 0.6.3 ControlScreen/ControlViewModel 接通富车况刷新/缓存/异常 + 默认关闭动作（D5 提示） |
| T3.1 行车页 | 完成（离线） | 0.6.3 TripScreen/TripViewModel 接通分页/详情/轨迹/10 分钟缓存 |
| T3.2 调度和执行 | 完成（离线） | work-runtime-ktx；ScheduleRunLog 原子 register/finish；版本递增 + Worker 验证入队版本；修复窗口内重排跳次日 |
| T3.3 计划页及提醒 | 完成（离线） | 0.6.3 ScheduleScreen 支持编辑/历史/提醒权限；系统唤醒仍待设备 |
| T4.1 手机桥接 | 完成（离线） | StatusProtocolTest 7 / StatusResponderTest 32 / CrossEnd / CompiledHome |
| T4.2 跨端回归 | 完成（离线） | node 30、CompiledHome 20 连刷、P5Soak，无跳过 |
| T4.3 配对清单 | 部分 | 包名/指纹/版本见 §4；真机清单待填 |
| T5.1 设置和日志 | 完成（离线） | 0.6.3 SettingsScreen/ViewModel 配置管理/日志导出清空/标题/排序/恢复默认 |
| T5.2 端到端回归 | 完成（离线） | 339/339、lint 0 error；设备/升级/回退待验 |
| T5.3 构建交付 | 完成（离线） | release/out/lynkco-native-0.6.3 全套 + SHA256SUMS |

## 2. AC-01 至 AC-28 状态

| 编号 | 结论 | 脱敏证据 / 备注 |
| --- | --- | --- |
| AC-01 | 离线通过 | T5.3-fix-0.6.3 干净副本两端构建：node 30/30，JUnit 339/339，无跳过；lint 0 err；APK/RPK 可追溯 |
| AC-02 | 离线通过；设备待验 | AppDefaultsTest 9 + AppConfigResolver；真机配置界面未验 |
| AC-03 | 离线通过；真机待验 | LynkCoApiTest 11、LynkCoVerifyGuardTest 11、LynkCoSessionTest 37；真机登录未做 |
| AC-04 | 离线通过；真机待验 | GricVehicleListTest 4、PhoneVehicleSessionTest 5；详情调用 0；真机授权待验 |
| AC-05 | 离线通过 | PhoneVehicleSessionTest（A→B→A 旧快照拒绝、空列表清会话、移除后重选） |
| AC-06 | 离线通过 | LynkCoTaskApiTest、ViewModelLayerTest：未知状态零写入、已签零 POST、未签一次 |
| AC-07 | 离线通过 | ShareFlowTest、LynkCoTaskApiTest：复制不写、缺码不报、幂等、5s 核对、Origin/Referer h5.lynkco.com |
| AC-08 | 离线通过；真机待验 | UspSignTest 6、UspApiTest 4、VehicleStatusRichTest 7；真实响应待验 |
| AC-09 | 离线通过 | VehicleStatusCacheTest、VehicleStatusRichTest（空/错车/仅非法字段/迟到） |
| AC-10 | 离线通过 | VehicleControlApiTest 7、PhoneControlGateTest、PhoneControlServiceTest：交付关闭写 0 |
| AC-11 | 离线通过 | ControlDispatchTest 3、PhoneControlServiceTest：唯一 busy 6s 重试、切车停止 |
| AC-12 | 离线通过 | ControlReceiptTest 3、PhoneControlServiceTest：受理编号、20 次上限、终态即停、未知先核实 |
| AC-13 | 离线通过；真机待验 | TripPagingTest 4：30 天窗口、页大小、重复页、缺总数 |
| AC-14 | 离线通过 | TripDetailTest 6：非法点、空轨迹、顺序、GCJ-02、10 分钟缓存 |
| AC-15 | 离线通过；设备待验 | ScheduleRepositoryTest 6（新增版本递增）、ScheduleTimeTest、ScheduleViewModelTest |
| AC-16 | 离线通过（逻辑）；系统调度设备待验 | ScheduleTimeTest、ScheduleNextTest 6（窗口内立即重排）、WorkManager 已接 |
| AC-17 | 离线通过（逻辑）；系统调度设备待验 | ScheduleExecutorTest 5、PortingIntegrationTest.it02：写前登记、去重、无车控写 |
| AC-18 | 离线通过（逻辑）；设备待验 | NotificationHelper 无权限 false + 应用内记录；真实送达未验 |
| AC-19 | 离线通过；设备+真机待验 | StatusResponderTest 32、StatusProtocolTest 7、LinkScreen 路由存在 |
| AC-20 | 离线通过；真机待验 | CompiledHome 2 例 20/20 + lifecycle、CrossEnd 2、P5Soak 1；手表无 USP 请求 |
| AC-21 | 部分；真机待验 | P5Soak/StatusResponder；前后台 5/30 分钟矩阵未做 |
| AC-22 | 设备待验 | 五页接通真实实现；设备 UI 遍历未执行 |
| AC-23 | 离线通过；设备待验 | LogRedactionTest 4；无无障碍；APK 权限含 POST_NOTIFICATIONS |
| AC-24 | 离线通过；设备待验 | PortingIntegrationTest.it09；退出清 phoneVehicles/计划/任务/设置 |
| AC-25 | 设备待验 | 覆盖安装与只读回退演练未做 |
| AC-26 | 离线通过 | release/out/lynkco-native-0.6.3 全套 + SHA256SUMS |
| AC-27 | 离线通过 | domain 无 android 导入、无 data.remote 引用；根包仅 MainActivity；页面/VM 经领域契约 |
| AC-28 | 离线通过；设备待验 | T0.1 185 → 0.6.3 339 全绿；同包名/证书/入口/存储键不变 |

**汇总**：离线自动化通过项 25；部分通过（设备/系统调度待验）3；设备待验 1（AC-25）；真机待验项已在结论注明。

## 3. 汇总表（模板）

| 检查项 | 基线 | 架构迁移版 | 候选版本 0.6.3 | 复验版本 |
| --- | --- | --- | --- | --- |
| 迁移清单、分层及兼容性复核 | 清单建立 | 通过（A–E） | 通过（domain/repository 契约） | — |
| Android 测试总数、通过、失败、错误、跳过 | 185/185/0/0/0 | 185/185/0/0/0 | 339/339/0/0/0 | — |
| Node 测试总数、通过、失败、取消、跳过、待办 | 30/30/0/0/0/0 | 同 | 30/30/0/0/0/0 | — |
| 编译首页 20 次、跨端及生命周期探针 | 通过 | 通过 | 通过 | — |
| lint、APK/RPK 构建、证书、摘要 | 0e/11w | — | 0e/33w；APK/RPK SHA 见 §4 | — |
| UI、定时、隔离、升级与回退 | 未执行 | 未执行 | 设备待验 | — |
| AC 分环境通过、失败、阻塞、待验及已知限制 | — | — | 见 §2 | — |
| 真实车控写入次数（要求为 0） | 0 | 0 | 0 | 0 |

## 4. 配对与版本

- APK：dev.lynkco.probe 0.6.3 (17)，debug，SHA-256 见 release/out/lynkco-native-0.6.3/SHA256SUMS；证书摘要 874c2dbb74505da9fa0547725dc6e948ec4a08d7d01b574676f9cda839bba368。
- RPK：dev.lynkco.xlinkcheck.debug.0.4.2.rpk（同版本未改源码构建）SHA-256 见同目录 SHA256SUMS；配对指纹 874c2dbb…368。
- 旧产物：未覆盖；release/out/lynkco-native-0.6.0、0.6.1、0.6.2 保留。

## 5. 缺陷 / 待验 / 技术债务

| 编号 | 等级 | 描述 | 状态 |
| --- | --- | --- | --- |
| LIM-01 | 阻塞（设备） | 无可用模拟器/真机：Compose UI、权限弹窗、WorkManager 系统唤醒、覆盖安装/回退未执行 | 待设备 |
| LIM-02 | 待验 | 用户账号真机：登录、GRIC 授权列表、USP 只读、原手表往返 | 待真机 |
| LIM-05 | 待验 | 手机 GRIC 授权契约（空 appsecret）与真实 USP 响应未联网核实 | 待真机 |
| LIM-06 | 待验 | 真实车控未开放（CONTROL_DISABLED）——不在本期范围 | 已按 D5/§13 关闭 |
| P0-1..9（本轮） | 已解决（0.6.3） | MVVM 分层、手机 GRIC 选车、USP 链路、五页接通、后台安全、签到分享、车控安全、车况解析、手表配套页回归 | 关闭（见 §7） |

## 6. 回退与恢复

- 源回退：`docs/baseline/0.6.2-pre-fix.sha256` + `docs/baseline/0.6.2-pre-fix/src-backup`（本轮整改前的 136 个源码文件可恢复）。
- 运行回退：同包名同证书、版本号高于候选的只读构建。禁用调度→取消唯一任务→清未确认授权→记录未决→只读版覆盖。
- 数据回退：ScheduleSettings 版本递增、ScheduleRunLog 与 ControlLedger 加密存储；不可识别数据停用并提示。
- 未执行：设备升级/回退演练（AC-25）待设备。

## 7. 0.6.3 修复记录（2026-12-23，全面整改）

按用户本轮审查要求执行（基准《移植方案-详细任务版.md》v3.1 + 本轮 P0 清单）：

- **P0-1 MVVM**：新增 `domain/repository/`（TaskGateway、PhoneVehicleGateway、PhoneStatusGateway、TripGateway、PhoneControlGateway、PhoneControlRepository、ScheduleRepositoryContract、ScheduleLedgerContract、PhoneVehicleRepository、PhoneStatusRepository、TripRepository）；CheckinFlow/ShareFlow/PhoneControlGate 改依赖领域契约；`PhoneControlIntent` 等移入 `domain/model`；运行时只暴露领域仓库给页面。
- **P0-2 手机 GRIC 选车**：`PhoneVehicleSession` 增加 ctx/代际快照与迟到回复拒绝、空列表撤销选择、`vehicleKey` 按账号 Keystore 加密（`VehicleKeyStore`）；`PhoneGricSecretStore` 独立于手表；`PhoneVehicleRepositoryImpl` 编排 accessCode→JWT→favorite-vehicles→autoPick；登录成功自动取车、恢复会话按需刷新；切车清关联缓存/停用旧预约/取消待确认/失效手表上下文（`phoneVehicles.changeListener`）。
- **P0-3 USP 链路**：`UspSecretStore` 加密存储；`uspConfig` 接入（不再恒空）；`AppConfigResolver.configResolution(group)` 接入设置页；手机业务只走 USP。
- **P0-4 五页接通**：Today/Control/Trip/Schedule/Settings 全部 ViewModel+Screen 重写接通真实实现，移除固定空列表与空回调。
- **P0-5 后台安全**：`ScheduleRunLog` 原子 `register/finish`；`ScheduleRepository` 每次保存递增版本；`ScheduleWorker` 拒绝旧版本任务；`ScheduleWork` 验证入队版本；`ScheduleNext` 修复窗口内重排跳次日；Worker 无车控写、不以手表车辆授权兜底。
- **P0-6 签到分享**：`SignInfo` 三态（SIGNED/NOT_SIGNED/UNKNOWN），未知状态零写入；`LynkCoTaskApi` 逐接口对照 lynkco-api.js（shareReporting 查询参数参与签名、Origin/Referer h5.lynkco.com、getShareCode 动态时间与 token 头、幂等/已结束/结果未知分层）。
- **P0-7 车控安全**：`UspApi` 删除公开任意 path/body 写入口（仅 `controlChannel`）；`PhoneControlService` 实现确认/派发/HTTP/受理/结果分计数、busy 唯一重试、受理编号关联、4s×20 轮询、终态/未知/重启恢复；`ControlLedgerStore` 加密保存未决订单。
- **P0-8 车况解析**：`VehicleStatusRichParser` 错车 VIN、仅非法字段不判成功不写缓存；未知油液枚举置 null+issue；合法 0 保留。
- **P0-9 手表配套页**：`WatchVehicleViewModel` 恢复同一有效会话下已验证的车辆列表与缓存状态。
- **测试**：重写 `PortingIntegrationTest` 为生产编排（假传输/假存储/假时钟），新增 PhoneVehicleSessionTest 5、PhoneControlServiceTest 5、VehicleStatusRichTest +2、ScheduleRepositoryTest +1、ScheduleNextTest +1；保留全部既有测试。
- **验证**：JUnit 339/339（51 suites，0 fail/0 error/0 skip）；lint 0 errors；assembleDebug 产出 0.6.3 APK。
- **设备/真机仍待**：AC-16..18 系统唤醒与通知送达、AC-22 UI、AC-25 覆盖安装/回退、G4 真机项。
