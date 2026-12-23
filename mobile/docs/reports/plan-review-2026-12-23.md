# 执行计划审阅 · 领克助手 Android 原生移植（对照 v3.1 计划）

- 审阅对象：《移植方案-详细任务版.md》v3.1 与当前实施状态
- 审阅日期：2026-12-23
- 工程根：/Users/weichaoying/code/other/LynkCoApp（唯一实施目录）
- 当前版本：0.6.1 / versionCode 15（修复「今日 加载中」后）
- 证据来源：mobile/docs/ACCEPTANCE.md、mobile/docs/reports/T5.3-fix-0.6.1.md、docs/DELIVERY-0.6.1.md、mobile/app/build.gradle、源码树与测试清单

## 1. 总体结论

| 门槛（计划 §13.1） | 现状 | 审阅意见 |
| --- | --- | --- |
| G0 基线 | 通过 | T0.1-baseline 证据齐全（node 30/30，JUnit 185/185，lint 0err，证书 874c2dbb…368），可复现 |
| G0-A 架构 | 主体通过，**AC-27 签收过强** | 分层清单、domain 无 android 导入、根包仅 MainActivity 已证；但「页面不直接调用网络/存储」条款未满足（见 P0-1） |
| G1 模块 | 离线通过 | 45 个测试类覆盖 UT-01..27 具名分支；真机项另行标注 |
| G2 集成与设备 | 离线部分通过，设备阻塞 | 设备/模拟器缺失（LIM-01）；WorkManager 系统调度未接入（见 P0-2），IT-05/06 无法落地 |
| G3 交付 | 离线交付成立 | 0.6.1 目录、SHA256SUMS、文档齐全；「注明限制的离线验证包」口径成立 |
| G4 真机确认 | 待验 | 登录 / GRIC 列表 / USP 只读 / 手表往返均需用户实测 |

结论：**离线自动化与交付链已基本闭合，可按「限制版离线验证包」继续交付；但存在 2 项 P0 口径偏差（AC-27、T3.2/T3.3 完成状态）需在下一轮修正，否则不能对外宣称 G0-A/G2 离线全绿。** 真实车控写入次数保持 0（CONTROL_DISABLED），符合 D5/§13。

## 2. 任务逐项审阅

| 任务 | 计划要求 | 当前标注 | 审阅意见 |
| --- | --- | --- | --- |
| T0.1 本地工程与基线 | 独立 mobile/watch-xlink，构建+跨端，基线报告 | 完成 | 证据一致（AC-01） |
| T0.2 架构盘点 | 逐文件清单 + A–E 批次 | 完成 | ARCHITECTURE §4 有清单 |
| T0.3 分批重构 | A–E 逐批迁移，同步测试 | 完成 | 185/185 保持，包结构符合 §5.1 |
| T0.4 架构回归 | 独立副本重跑，设备行为核对 | 完成（离线） | 离线部分成立；AC-28 设备项仍待设备 |
| T0.5 应用配置 | 分级/缺项/未配手表可启动 | 完成（离线） | AppDefaultsTest 9 例 |
| T0.6 会话与结果 | 登录/恢复/续期/退出清理 | 完成（离线） | 既有测试 + RequestPolicy/UspResult |
| T0.7 GRIC 手机选车 | 三层优先级、空 appsecret、详情 0 次 | 完成（离线） | 真机授权契约待验（LIM-05） |
| T1.1 任务接口 | 签到/分享/积分/记录 | 完成（离线） | UT-07..09 覆盖 |
| T1.2 今日页及导航 | 登录引导、只读首屏、互联入口 | 部分（设备待验） | 0.6.1 重写 AppNavigation 后需重新 UI 复核 |
| T2.1 USP 网关 | 签名/头/读写分离/分类 | 完成（离线） | UspSign/UspApi 测试 |
| T2.2 动作与结果解析 | 全量动作构造 + 回执映射 | 完成（离线） | VehicleControlApi 7 + ControlReceipt 3 |
| T2.3 富车况 | 字段表/单位/缓存隔离 | 完成（离线） | Rich 5 + Cache 4 |
| T2.4 手机控制闸门 | 绑定/串行/上限/重启 | 完成（离线） | Gate 15 + PhoneGate 6 + Dispatch 3 |
| T2.5 车控页 | 富车况 + 动作态 + D5 提示 | 部分（设备待验） | ControlScreen 存在，默认关闭 |
| T3.1 行车页 | 分页/详情/轨迹/缓存 | 部分（设备待验） | TripPaging/TripDetail 离线通过 |
| T3.2 调度和执行 | WorkManager 唯一任务、窗口、去重、冷启动 | **部分（设备待验）→ 应改「未实现（依赖未接入）」** | 见 P0-2：build.gradle 无 work 依赖，系统调度不会运行 |
| T3.3 计划页及提醒 | 增删改停/预览/历史/权限 | **部分（设备待验）→ 同上，系统提醒未接入** | ScheduleScreen/NotificationHelper 仅文案与逻辑 |
| T4.1 手机桥接 | 互联入口 + 原鉴权/查询/失效 | 完成（离线） | StatusProtocol 7 / StatusResponder 32 / CrossEnd / CompiledHome |
| T4.2 跨端回归 | 源码+编译首页+生命周期 | 完成（离线） | node 30、CompiledHome 20 连刷、P5Soak |
| T4.3 配对清单 | 包名/指纹/版本/真机清单 | 部分 | 真机清单待填 |
| T5.1 设置和日志 | 账号/车辆/手表/配置/日志/导出 | 部分（设备待验） | SettingsState 4 + LogRedaction 4 |
| T5.2 端到端回归 | 全 UT/IT + 设备 + 升级/回退 | 部分 | 离线通过；设备/升级/回退待验 |
| T5.3 构建交付 | 全量重跑 + 归档 | 完成（离线） | 0.6.1 目录 + SHA256SUMS |

## 3. 审阅发现（按严重度）

### P0-1 · AC-27 被标「离线通过」，实际只满足部分条款

计划 AC-27 要求「页面和 ViewModel 不直接调用网络或存储」。实检源码：

- feature/watch/LinkScreen.kt 直接 import core.security.KeyStoreBox 并调用 KeyStoreBox.load(app)/clear(app)（直接读写存储）
- feature/watch/VehicleScreen.kt 直接经 GricApi 查询（直接调用网络）
- feature/auth/LynkCoLoginScreen.kt 直接依赖 data.repository.LynkCoSessionState 并在页面内自持会话状态

ACCEPTANCE §2 的 AC-27 结论「离线通过」仅由「domain 无 android 导入 + 根包仅 MainActivity」两条 grep 证据支撑，未覆盖上述条款；与 LIM-04（旧页面未拆 ViewModel）自相矛盾。

建议（二选一，需在计划中落字）：
1. 补齐 auth/watch 旧页面 ViewModel 拆分（对齐 D11「存量代码与新增功能同一结构」，工程量大、需回归跨端）；或
2. 正式记录「auth/watch 存量页维持原样」为已接受的迁移豁免，AC-27 改为「部分通过（豁免存量页）」，同步改 ACCEPTANCE §2 与 LIM-04。

### P0-2 · WorkManager 未接入，T3.2/T3.3 完成状态被低估为「设备待验」

mobile/app/build.gradle dependencies 无 androidx.work 与 lifecycle 依赖；ScheduleWorker 为纯逻辑状态机（LIM-03）。计划 T3.2/T3.3 与 AC-15..18、IT-05/06 依赖真实系统调度（唯一任务、窗口重排、到期提醒、通知权限）。现状不是「设备待验」，而是**未实现**：安装到设备后计划不会按点执行。

建议：明确决策 —— (a) 接入 work-runtime(-ktx) 并补 IT-05/06；或 (b) 本期降级为「纯手动计划 + 应用内到期记录」，在能力表/交付说明中明确「系统定时未接入」，并把 T3.2/T3.3、AC-16/17/18 的调度子项改为「未实现/降级」。

### P1-3 · LinkScreen 版本标签残留 0.6.0

feature/watch/LinkScreen.kt:40 仍显示「0.6.0」，0.6.1 包内 UI 显示旧版本号，影响 AC-26 可追溯性与用户版本判断。建议改为 0.6.1 后重跑 assembleDebug + lint，并更新交付 SHA。

### P1-4 · ACCEPTANCE 口径仍停留在 0.6.0

- 标题与 §1 仍写 v0.6.0 / versionCode 14；候选版本哈希为 0.6.0 的 be70…；0.6.1 仅在 §7 追加
- §2 AC 状态表未反映 0.6.1 的 AppNavigation 重写与 PhoneVehiclePage 新增（T1.2/T5.1 应重新 UI 复核）

建议：标题与候选版本列更新为 0.6.1/15、SHA 7af97374…，0.6.0 保留为前版行。

### P2-5 · UT-27 分层测试覆盖单薄

仅 feature/today/ViewModelLayerTest 一个分层测试类；control/trip/schedule/settings/vehicle 的 ViewModel 无对应 UT-27 级用例。计划要求「新增页面沿用同一要求」。建议至少补 Control/Trip/Schedule ViewModel 关键状态分支，或在测试报告明示覆盖边界。

### P2-6 · 0.6.0 归档与 0.6.1 并存，注意版本引用

release/out/lynkco-native-0.6.0 与 .verify/T5.3-final 保留无碍（计划要求不覆盖旧产物）；但引用哈希/报告时需明确版本，避免混用（ACCEPTANCE §3 已出现 0.6.0 与 0.6.1 并存）。

## 4. AC-01..28 状态复核

| 编号 | 现状标注 | 复核意见 |
| --- | --- | --- |
| AC-01 | 离线通过 | 成立 |
| AC-02..05 | 离线通过 / 真机待验 | 成立；AC-04 空 appsecret 真机契约是主要风险（LIM-05） |
| AC-06..09 | 离线通过 | 成立 |
| AC-10..12 | 离线通过 | 成立；写 0 次口径正确 |
| AC-13..14 | 离线通过 / 真机待验 | 成立 |
| AC-15 | 离线通过；设备待验 | 逻辑成立；系统调度部分依赖 P0-2 决策 |
| AC-16..18 | 离线通过（逻辑）；设备待验 | 需改为「逻辑离线通过；系统调度未接入」 |
| AC-19..21 | 离线通过 / 真机待验 | 成立；AC-21 前后台矩阵未做 |
| AC-22 | 设备待验 | 成立；0.6.1 重写导航后必须重验 |
| AC-23..24 | 离线通过；设备待验 | 成立 |
| AC-25 | 设备待验 | 成立；覆盖安装/回退未演练 |
| AC-26 | 离线通过 | 成立（离线范围）；P1-3/P1-4 修正后重算 SHA |
| AC-27 | **离线通过 → 建议改「部分通过」** | 见 P0-1 |
| AC-28 | 离线通过；设备待验 | 成立（185→309 对照可追溯） |

## 5. 风险与阻断

| 风险 | 来源 | 状态 | 影响 |
| --- | --- | --- | --- |
| 设备/模拟器缺失 | LIM-01 | 阻塞 | AC-22/25/28 设备项、§9.4 UI、IT-05/06/10 无法执行 |
| 真机未验 | LIM-02/05 | 待用户 | 登录、GRIC 空 appsecret、USP 真实响应、手表往返 |
| AC-27 过度签收 | 本次审阅 | 待修正 | G0-A 签收依据不完整 |
| WorkManager 决策未定 | 本次审阅 | 待决策 | 计划功能在设备上不可用 |
| 真实车控 | D5/§13 | 已关闭 | 写入 0，不在本期范围 |

环境约束（沿用既有结论）：沙盒 workspace-write；~/.gradle 与 ~/.android 不可写，须使用 .verify/gradle-home 与 .verify/android-home 并加 --offline；danger-full-access 调用会卡死，勿用。

## 6. 建议下一轮执行顺序

1. 决策 P0-2：WorkManager 接入 vs 本期降级，改 build.gradle / 能力表 / ACCEPTANCE 状态。
2. 决策 P0-1：auth/watch 存量页补拆 ViewModel，或正式记录豁免并改 AC-27 为「部分通过」。
3. 修 P1-3：LinkScreen 版本标签 → 0.6.1。
4. 修 P1-4：ACCEPTANCE 标题/候选版本/汇总表更新到 0.6.1。
5. （可选）补 P2-5：Control/Trip/Schedule ViewModel 分层测试。
6. 若改动代码：rsync 干净副本 → .verify/T5.3-fix-0.6.2 全量（node 30、JUnit、lint、assembleDebug、apksigner/aapt、SHA256SUMS），归档 release/out/lynkco-native-0.6.2（不覆盖旧目录）。
7. 向用户提供 G4 真机 runbook：今日→去登录（极验/短信）→ 设置→手机车辆→读取车辆列表→ 今日/车况/行程只读验证 → 设置→手表互联往返；真实签到/分享仅在用户同意时执行一次。

## 7. 审阅结论

当前状态可继续按「注明限制的离线验证包」交付，但下一轮必须先落定 P0-1 与 P0-2 两个口径问题，并完成 P1-3/P1-4 的版本一致性修正。G2 的设备项与 G4 的真机项无法在无设备/无账号环境下闭环保收，应保持「设备待验/真机待验」的如实标注。真实车控开关维持 CONTROL_DISABLED。