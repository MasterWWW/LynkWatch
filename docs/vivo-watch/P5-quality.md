# P5 后台、稳定性与交付

体系：vivo X300 + vivo WATCH 5 蓝牙版；手机 dev.lynkco.probe 0.5.2 (9)，表 dev.lynkco.xlinkcheck 0.4.2 (6)。
**本轮无真机连接：以下真机项全部 待验，仅记录预案与离线证据。禁止把模拟当真实结果。**

## P5-1 后台与断连恢复矩阵（全部待验）

| 场景 | 预期到达阶段/恢复 | 本轮结果 |
|---|---|---|
| 前台（两端亮屏） | PING/PONG 或 STATUS_RESULT 往返成功 | 待验（P0 0.3.0 用户反馈曾通过） |
| 后台 5 分钟 | 记录是否到达、耗时、是否自动恢复 | 待验 |
| 后台 30 分钟 | 同上；观察是否被系统回收 | 待验 |
| 锁屏 | 记录锁屏期间是否可响应 | 待验 |
| 系统回收 | 记录是否被拉起；未拉起=受限 | 待验 |
| 用户强停 | 不承诺自动恢复，需手动打开 | 待验 |
| 手机重启 | 重开需重新鉴权/登录；记录 | 待验 |
| 蓝牙断连后恢复 | 恢复后重试；不重复注册监听 | 待验 |
| vivo 健康断连 | 重连 vivo 健康 | 待验 |
| 无网 | NETWORK/TIMEOUT 报文；有 cache 显示旧值 | 待验 |

- **监听不重复注册**：`LinkScreen.Bridge.connect` 以 `busy || ready` 短路（重复点连接不会重复注册）——代码审阅；`Bridge.ready` 只有成功注册才置 true。真机待验。
- 自动恢复 vs 手动打开：P0 已说明不承诺后台唤醒；P5 记录。
- 设计上无周期轮询：全工程无定时器/轮询任务（只有查状态时的 15 秒等待）；`grep` 未见 Timer/schedule。静态检查通过；耗电观察（条件：前台两端亮屏、无操作 30 分钟）待真机。

## P5-2 稳定性与圆屏

- 模拟批测（**模拟车辆服务，合成数据，非真机**）：`P5SoakTest.twentySequentialStatusRoundTrips` → 20/20 成功、20 个唯一 id、20 次 gateway 调用；实测 `medianMs=0.209, maxMs=2.837`（JVM 单测，无真机含义）。报告见 BATCH。
- 真机 P3 只读抽测（连续刷新 3 次 + 至少 1 次真实云查询）→ 待验。
- 圆屏（466×466）：首页「车辆状态」状态视图 4 行 392px 宽文本 + 刷新/返回（同页，非二级页），未在真机检查截断/遮挡/误触/报错；**待验**。敏感页面保护：登录页防截屏沿用 P0 `FLAG_SECURE`（window.addFlags，MainActivity.onCreate）；无敏感数据进入表端。
- 无串号/错车/重复处理：协议 id 唯一、ctx 轮换、回包前复核（离线测试覆盖：StatusResponderTest、status.test.js 23 项）。

## P5-3 升级、兼容与回退

- 双端版本递增：Android 0.4.1/6 → 0.5.0/7 → 0.5.1/8 → **0.5.2/9**；watch 0.3.0/3 → 0.4.0/4 → 0.4.1/5 → **0.4.2/6**。同签名（APK 证书 SHA-256 874c2dbb…bba368 与 RPK 绑定一致）。
- 覆盖安装：versionCode 增大可覆盖旧版（0.4.1→0.5.0→0.5.1）；P0 包 0.1.x / 0.3.0 原样保留。升级提示：表端/手机端若版本不匹配：仅显示既有状态，不送控制意图（控制始终关闭）。
- 回退方案：同签名更高版本号的只读构建（0.5.2 / 9）覆盖；当前控制未启用，只需回退到只读（默认即只读）。未生成额外回退包。卸载会清会话/配置，不自动执行。
- 交付物：`release/out/vivo-watch-0.5.1/`（APK、RPK、TEST.md、KNOWN-LIMITS.md、SHA256SUMS.txt）与 `release/out/vivo-watch-0.5.1.zip`；旧 P0 包保留。
- 已知限制：所有真机项待验；GRIC 真实接口未联网（字段路径为候选）；控制全部关闭；无后台唤醒承诺。

## P5 证据与命令

- `./gradlew clean :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` → exit 0（141/141 测试；lint 0 errors/15 warnings/1 hint）。
- `node --test watch-xlink/test/*.test.js` → 26/26。
- apksigner verify → Verifies，v2 true，cert 874c…；unzip -t RPK 通过；SHA256SUMS 校验。