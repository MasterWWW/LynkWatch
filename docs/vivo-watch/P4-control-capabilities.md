# P4 按能力逐项验收 · 控制能力表（当前全部关闭）

**结论：当前没有可用的车控写接口依据（geely_gric.py 只有只读接口），任何车控入口默认关闭、只读模式为真。**
实车下发须先经本对话专项复审 + 用户明确授权具体动作和车辆 + 现场确认安全；在未满足前置条件前保持关闭。
本表为 P4-1 的逐项登记；P4-2/P4-3 的模拟状态机见 ControlGate。

## P4-1 逐项能力（默认关闭，全部 待验）

| 能力 | 接口依据 | 车型 | 权限 | 前置条件 | 最终结果查询 | 风险 | 默认开关 | 状态 |
|---|---|---|---|---|---|---|---|---|
| 锁车 LOCK | 无：geely_gric.py 仅有读接口，未找到写接口 | 未确认 | 未确认 | 未确认 | 未确认（无回执接口） | 误锁/重复锁 | 关闭 | 待验（入口关闭） |
| 解锁 UNLOCK | 无 | 未确认 | 未确认 | 未确认 | 未确认 | 误解锁 | 关闭 | 待验（入口关闭） |
| 开空调 CLIMATE_ON | 无 | 未确认 | 未确认 | 未确认 | 未确认 | 误开耗电 | 关闭 | 待验（入口关闭） |
| 关空调 CLIMATE_OFF | 无 | 未确认 | 未确认 | 未确认 | 未确认 | 误关 | 关闭 | 待验（入口关闭） |
| 调温 SET_TEMP 16–30℃ | 无 | 未确认 | 未确认 | 未确认 | 未确认 | 误调温 | 关闭 | 待验（入口关闭） |
| 寻车 FIND_CAR | 无 | 未确认 | 未确认 | 未确认 | 未确认 | 扰民/耗电 | 关闭 | 待验（入口关闭） |
| 鸣笛闪灯 HORN_LIGHT | 无 | 未确认 | 未确认 | 未确认 | 未确认 | 扰民/耗电 | 关闭 | 待验（入口关闭） |

代码：`ControlCapabilities.all`（ControlGate.kt，7 项，enabledByDefault=false，status 均含「待验」）；`ControlGateTest.defaultIsDisabledAndReadOnly` 断言没有任何默认开启项。
**模拟下发次数：0（默认关闭时所有 request 被 CONTROL_DISABLED 拒绝）。真实下发：未执行（禁止未授权真实车辆控制）。**

## P4-2 确认、切车与防重放（模拟）

- **默认关闭**：`ControlGate.enabled=false, readOnly=true`；`request()` → Reject("CONTROL_DISABLED")；`emergencyDisable()` 一键停用并回只读。
- **表端只提交白名单意图**：`ControlAction` 7 个枚举值；`ControlIntent(action, temperatureC?)`；未知动作无从构造。
- **用户逐次确认 + 确认绑定**：`request()` 生成一次性 `ControlRequest(id, accountId, vehicleKey, action, temperatureC, createdAt, expiresAt)`（有效期 120 秒）；`confirm(id, accountId, vehicleKey, action, temperatureC)` 必须逐项一致（BINDING_MISMATCH）；用户确认才下发。
- **拒绝**：越界（TEMP_RANGE/ TEMP_STEP/ TEMP_REQUIRED/ TEMP_NOT_ALLOWED）、过期（EXPIRED）、重放（REPLAY/无 pending）、取消（cancel → CANCELLED）、切车（CONTEXT_CHANGED）、断连（DISCONNECTED）。`setContext`/`setConnected(false)` 立即清 pending 并 CANCELLED。
- **一次授权至多下发一次**：`dispatchCount` 只在 confirm 成功 +1；重复 confirm 被拒（`confirmBinds…`）。模拟重复投递/伪造/确认后切车：见 ControlGateTest。
- **B07 逐单账本**：每条请求按 id 单独保存状态（不覆盖上一条的回执）；存在 PENDING_CONFIRM 时拒绝新意图（PENDING_CONFIRM_EXISTS）；`exportState()/importState()` 可把账本序列化给新实例（模拟进程重启后查回结果）；`onAccepted(id)` 按 id 更新，不受之后新意图影响。

## P4-3 最终反馈与未知结果（模拟）

- 状态：`PENDING_CONFIRM → DISPATCHED → ACCEPTED → EXECUTED / FAILED / UNKNOWN`；另有 CANCELLED / REJECTED。
- **受理 ≠ 执行**：`onAccepted` → ACCEPTED 不是成功；只有 `onFinalFeedback(id, verified=true, success)` 才能进 EXECUTED / FAILED；`verified=false` 被拒（`acceptedIsNotExecutedUntilVerifiedFinalFeedback`）。
- **超时/重启先查结果，禁止自动重发**：`onTimeoutOrRestart(id)` → UNKNOWN，`dispatchCount` 不变；可凭可核验最终反馈收敛；不会重新发。
- 模拟重复投递、伪造、确认后切车、进程重启和回执丢失：见 ControlGateTest 8/8。

## P4 测试（ControlGateTest 15 项）

defaultIsDisabledAndReadOnly；confirmBindsAccountVehicleActionParamsAndDispatchesExactlyOnce；outOfBoundsAndBadParamsRejected；expiredConfirmationRejected；cancelAndDisconnectAndSwitchRejectConfirmation；acceptedIsNotExecutedUntilVerifiedFinalFeedback；timeoutOrRestartBecomesUnknownWithoutAutoResend；emergencyDisableStopsEverything。
新增 B07 3 项：b07NewIntentDoesNotOverwritePendingReceiptAndUnconfirmedBlocksNewIntent；b07RestartFromSnapshotCanQueryResultAndNeverResends；b07DuplicateAndOutOfOrderReceiptsAreRejected。
（全部为离线纯状态机模拟；**未执行任何真实车辆控制**，实车能力待真机 + 专项复审。）

## BATCH-fix-02（C06）：停用与重启授权

- **确认与停用串行**：`confirm()` 先核对 `enabled/readOnly`；`clock()` 是外部钩子可能重入造成 `emergencyDisable()`（readOnly 已真）→ 取完时间**重新核对当前开关与记录状态**，再校验过期/连接/上下文/一次性编号。反例 `final2DisableDuringConfirmation`：readOnly=true 且 dispatchCount=0。
- **重启默认只读**：`importState()` 一律强制 `enabled=false, readOnly=true`，不恢复历史发送权限；`PENDING_CONFIRM` → `CANCELLED`（不恢复待确认意图），只保留已提交订单的查询/追踪记录（DISPATCHED/ACCEPTED/EXECUTED/FAILED/UNKNOWN）。反例 `final2RestartMustNotRestoreAuthority`：导入后 confirm 不生效，dispatchCount=0。
- 真实控制仍全部关闭：ControlCapabilities 7 项 enabledByDefault=false；未执行任何真实车辆控制。