# P3 手表只读闭环 · 协议 v1 与样例

## v1 合成样例（两端口径，docs/vivo-watch/P3-samples.jsonl）

```jsonl
{"v":1,"type":"STATUS_GET","id":"demo-001"}
{"v":1,"type":"STATUS_RESULT","id":"demo-001","ctx":"sample-a","source":"cloud","sampledAt":null,"queriedAt":1800000000000,"batteryPct":0,"rangeKm":210,"rangeKind":"electric"}
{"v":1,"type":"ERROR","id":"demo-001","stage":"account","code":"LOGIN_REQUIRED"}
```

## 字段与限制

| 项 | 约定 |
|---|---|
| v | 必须 1，否则 ERROR protocol/VERSION |
| type | 白名单：STATUS_GET / STATUS_RESULT / ERROR（其他类型 → ERROR protocol/TYPE；PING/PONG 仍走原 XlinkProtocol） |
| id | 1..32 安全字符 [A-Za-z0-9_-]；每请求唯一；保留原 8 位 PING 编号风格（StatusProtocol.newId） |
| ctx | 1..64 字符的不透明串，**不含 VIN**；手机选车时生成，退出/切车即轮换 |
| 总长/嵌套 | 原始字符串 ≤4096 字节；JSON 嵌套深度 ≤4；超出 → protocol/TOO_LARGE / TOO_DEEP |
| 时间 | Unix 毫秒；缺省 null |
| source | `cloud`（本次查询）或 `cache`（失败时旧值；sampledAt/queriedAt 是旧的，另带 `reason` 可公开错误码） |
| reason | 仅 source=cache 时出现：可公开错误码（NETWORK/TIMEOUT/VEHICLE_SERVICE/UNKNOWN），说明为什么显示旧值 |
| 空值 | 一律 null（不填 0 冒充）；字段异常原样报 issues |
| 包装 | SDK 可包 JSON 对象或 JSON 字符串，最多 4 层 msg/data/result（unwrapStatusPacket / StatusProtocol.unwrap） |

## 流程与错误语义

1. **表端只保留一个进行中的刷新**（`createStatusFlow.start()`：active 时再 start 返回 false）。建议总时限 15 秒（TIMEOUT_MS=15000）；到点变 timeout。
2. **发送成功不能结束等待**：`send` 成功只是开始等 `STATUS_RESULT`/`ERROR`；迟到回包（active 已清或 id 不同）一律忽略，不得覆盖新状态。
3. **ctx**：首次查询允许不带 ctx；后续必须等于当前选车 ctx。不匹配 → 手机清空该车旧缓存并回 `ERROR stage=ctx code=CTX_MISMATCH`；表端见 CTX_MISMATCH 丢 ctx，下一次不带 ctx 重新同步（有效期靠 ctx 轮换 + 不匹配，不靠推送通知，所以通知丢失也能恢复）。
4. **回包前复核账号及车辆**：手机在查完、回包前重新比对 `session.generation() / accountId() / selection().ctx`，变了 → ERROR account/CANCELLED（换号/切车期间的迟到结果不外泄）。
5. **错误阶段**：stage = account / vehicle / ctx / network / timeout / protocol / input / unknown；code 可公开（LOGIN_REQUIRED、VEHICLE_REQUIRED、CTX_MISMATCH、NETWORK、TIMEOUT、CANCELLED、VERSION、ID、TOO_DEEP、TOO_LARGE、TYPE…）。
6. **表端显示**：刷新中、数据（电量% / 续航 km / 类型）、数据时间（sampledAt）与查询时间（queriedAt）、未登录（LOGIN_REQUIRED）、未选车（VEHICLE_REQUIRED）、手机离线（NETWORK）、超时与重试。
7. **默认不持久化**：表端不写存储；`reset()`（断连/重进）清空旧值回到 idle；`invalidate()` 丢 ctx。
8. **退出或切车**：手机侧 `onAccountStateCleared` → `vehicles.clearAll()`（选车与缓存清空）；表端靠 CTX_MISMATCH 或 ERROR 同步。
9. **发送成功 ≠ 成功**：只有收到匹配 id 的 STATUS_RESULT（或 ERROR）才结束本轮；"成功"显示来自 source 与字段，不来自 send 的 success 回调。
10. **B06 表端校验**：回复的 v 必须=1；source 必须是 cloud/cache；ctx 必须是字符串。已有 ctx 后回复 ctx 不一致 → "需要同步"并清 ctx（首次同步 ctx 为空时接受回复的 ctx）。sdk send 的 fail 回调立即结束等待。表端在成功/错误第 4 行显示查询编号（"单 <id>"）与安全错误码。
11. **B01 发送前复核**：StatusResponder 的应答带 guard（session.generation + 选车代际 + ctx）；LinkScreen 在真正回包前再调用 stillValid；排队期间换号/切车/清空 → 改回同编号 account/CANCELLED，旧数据不回。缓存提交与选车校验在 VehicleSession 同一把锁里原子化。
12. **C01 快照（BATCH-fix-02）**：StatusResponder 在请求开始时抓 StatusSnapshot（账号 + 选车/ctx + sessionVersion + selectionSerial + authEpoch）；取数后、提交缓存时、回包前都按同一份快照复核。授权被拒（ACCOUNT）→ clearAfterDenial（清选车 + 清该车缓存 + 推进授权代际）→ 在途旧请求的旧快照失效，不得回填；重新选车（重新授权）后可以再提交。UNKNOWN 不再当临时故障（只有 NETWORK/TIMEOUT 才回显缓存）。
13. **C04 空快照**：HTTP 200 + `data:null`（或 `{}`）没有可识别字段（`hasSnapshot=false`）→ ERROR vehicle/EMPTY_SNAPSHOT，不写缓存、不报成功；响应带 vin 与已选车不一致 → ERROR vehicle/VEHICLE_MISMATCH。
14. **C05 主动失效**：手机在退出/切车/授权撤销时发 `{"v":1,"type":"STATUS_INVALIDATE","reason":"account|vehicle|auth"}`（`StatusProtocol.invalidate` → `Bridge.notifyWatchInvalidate`）。表端 `onMessage` 见到该 type 不管请求编号立即 `invalidate(reason)`（丢 ctx、取消在途、要求重新同步）。送达待真机；送不到靠第 15 条与 CTX_MISMATCH。
15. **C05 有限显示期限**：成功显示后 `VIEW_TTL_MS=30*60*1000` 到期自动变 `stale`（「数据已过期」），不再显示旧值。成功视图第 3 行写「有效 30 分钟」。
16. **C05 连接归属**：`statusConnect` 的回调捕获 conn，`statusConn !== conn` 的迟到 onClose/onError 一律忽略（不得破坏新连接/新请求）。onError → `connectionError(err)` 保留可公开 code、请求编号、重试建议；send fail 回调同样保留 code。

## 实现

- 手机：`StatusProtocol.kt`（解析/编码/限制）、`StatusResponder.kt`（账号/选车/ctx 检查、cloud/cache、回包前复核）、`LinkScreen.kt Bridge` 的 `statusHandler`（收到 STATUS_GET → StatusResponder → 回 STATUS_RESULT/ERROR）、`LynkCoRuntime.statusResponder`。
- 表端：`watch-xlink/src/status.js`（createStatusFlow / unwrapStatusPacket / TIMEOUT_MS / VIEW_TTL_MS）、`watch-xlink/src/Home/index.ux`（默认首页底部「车辆状态」按钮 → 同一页面的状态视图，B03）、版本 0.4.2/6。
- 跨端：`watch-xlink/test/cross-end-driver.mjs` ↔ `CrossEndIntegrationTest.kt`（表端状态机 ↔ 真实 StatusResponder，假网络）；`watch-xlink/test/compiled-home-driver.mjs` ↔ `CompiledHomeIntegrationTest.kt`（**编译后的手表首页** index.js 在 Node VM 里执行，20 次连续刷新 + 生命周期探针）。
- 样例：`docs/vivo-watch/P3-samples.jsonl`。

## 测试

- Kotlin：`StatusProtocolTest` 7、`StatusResponderTest` 32（20 + FINAL-02 6 + C01/C03/C04 5 + peer 1）、`CrossEndIntegrationTest` 2、`CompiledHomeIntegrationTest` 2。
- 表端 Node：`watch-xlink/test/status.test.js` 23 项（19 + C05 4），`check.test.js` 7；合计 30/30。
- 真机：连续刷新 3 次、至少 1 次真实云查询、断网恢复、退出 → **待验**（无设备）。