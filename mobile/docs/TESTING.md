# 测试文档（TESTING）— 0.6.3

## 环境与命令

```bash
# 1) 从项目根复制干净验证副本（不要带 build/dist/.gradle）
mkdir -p .verify/T5.3-final/{mobile,watch-xlink}
rsync -a --exclude build --exclude .gradle --exclude .kotlin --exclude .idea mobile/ .verify/T5.3-final/mobile/
rsync -a --exclude build --exclude dist --exclude node_modules watch-xlink/ .verify/T5.3-final/watch-xlink/

# 2) 先构建手表
cd .verify/T5.3-final/watch-xlink
node --test test/*.test.js
node "/Applications/BlueOS Studio.app/Contents/Resources/app/extensions/blueos-debugger/node_modules/blueos-pack/bin/index.js" build --device-type watch --debug --force

# 3) Android 全量（沙盒须把 GRADLE_USER_HOME/ANDROID_USER_HOME 指向工作区拷贝）
cd ../mobile
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export GRADLE_USER_HOME=$PWD/../../../.verify/gradle-home
export ANDROID_USER_HOME=$PWD/../../../.verify/android-home
./gradlew :app:testDebugUnitTest --rerun-tasks --no-build-cache --offline
./gradlew :app:assembleDebug :app:lintDebug --offline
```

结果核对见 `docs/reports/T5.3-fix-0.6.3.md`（339/339，51 suites，0 fail/0 error/0 skipped；lint 0 errors / 33 warnings，均为既有 UseKtx/依赖版本类提示）。
防跳过检查必须确认 `CompiledHomeIntegrationTest` 2 例、`CrossEndIntegrationTest` 2 例、`P5SoakTest` 1 例 actual 命中（脚本示例见方案第 10.2 节）。
报告位置：`.verify/<轮次>/mobile/app/build/test-results/testDebugUnitTest/TEST-*.xml`、`app/build/reports/tests/testDebugUnitTest/`、`app/build/reports/lint-results-debug.{xml,txt,html}`；脱敏摘要归档在 `mobile/docs/reports/`。

## 测试原则

- 全部使用合成数据（虚构账号 A/B、车辆 X/Y、合成 VIN）、假传输与虚拟时间；不访问外网、不做真实车辆控制。
- 每个测试新建 fake store、固定时钟；未预期网络请求由假传输失败。
- 不得用删测/弱化断言/跳过维持通过；新增测试沿用 JUnit4 与 org.json。
- UI/设备级（Compose 交互、权限、WorkManager 调度、覆盖安装）无可用设备，标记「设备待验」，状态类单测不能替代 UI 签收。

## 单元测试矩阵（UT-01..UT-27）— 全部通过（2026-12-22）

| 编号 | 测试类（所在包） | 用例数 | 对应验收 |
| --- | --- | --- | --- |
| UT-01 | core.config.AppDefaultsTest | 9 | AC-02 |
| UT-02 | data.remote.lynkco.LynkCoApiTest + feature.auth.LynkCoVerifyGuardTest + data.repository.LynkCoSessionTest | 11+11+37 | AC-03 |
| UT-03 | domain.usecase.RequestPolicyTest + data.remote.usp.UspResultTest | 3+4 | AC-03 |
| UT-04 | data.remote.gric.GricVehicleListTest | 4 | AC-04 |
| UT-05 | domain.usecase.VehicleSelectionPolicyTest | 7 | AC-04/05 |
| UT-06 | data.repository.VehicleSessionTest | 6 | AC-05 |
| UT-07 | data.remote.lynkco.LynkCoTaskApiTest（含 CheckinFlow） | 6 | AC-06/07 |
| UT-08 | domain.usecase.ShareFlowTest | 4 | AC-07 |
| UT-09 | domain.usecase.EnergyReconcileTest | 4 | AC-07 |
| UT-10 | ui.ScreenStateTest（+ today.TodayViewModel） | 3 | AC-03/06/07/19 |
| UT-11 | data.remote.usp.UspSignTest | 6 | AC-08 |
| UT-12 | data.remote.usp.UspApiTest | 4 | AC-08 |
| UT-13 | data.remote.usp.VehicleControlApiTest | 7 | AC-10/11 |
| UT-14 | domain.usecase.ControlReceiptTest | 3 | AC-11/12 |
| UT-15 | domain.model.VehicleStatusRichTest | 5 | AC-08/09 |
| UT-16 | data.repository.VehicleStatusCacheTest | 4 | AC-09 |
| UT-17 | domain.usecase.ControlGateTest + PhoneControlGateTest | 15+6 | AC-10/11/12 |
| UT-18 | domain.usecase.ControlDispatchTest | 3 | AC-11 |
| UT-19 | domain.usecase.TripPagingTest | 4 | AC-13/14 |
| UT-20 | domain.usecase.TripDetailTest | 6 | AC-13/14 |
| UT-21 | data.repository.ScheduleRepositoryTest | 5 | AC-15 |
| UT-22 | domain.usecase.ScheduleTimeTest | 4 | AC-15/16 |
| UT-23 | worker.ScheduleWorkerTest | 4 | AC-16/17/18 |
| UT-24 | data.watch.StatusProtocolTest + StatusResponderTest | 7+32 | AC-19/20 |
| UT-25 | core.logging.LogRedactionTest | 4 | AC-23 |
| UT-26 | domain.model.SettingsStateTest | 4 | AC-22/24 |
| UT-27 | feature.today.ViewModelLayerTest + PhoneVehicleSessionTest + PhoneControlServiceTest | 3+5+5 | AC-22/24/27 |

其余原有用例（迁移保留）：VehicleModelsTest 18、GricApiFlowTest 4、GricAuthTest 9、GricContractTest 11、GricSignatureTest 3、LynkCoSignTest 9、LynkCoGeetestHtmlTest 1、ProtocolTest 3、XlinkProtocolTest 3、VehicleSessionTest 6 等。
全部测试：**339 tests / 51 suites / 0 failure / 0 error / 0 skipped**。

## 集成测试矩阵（IT-01..IT-11）

| 编号 | 用例（位置） | 状态 |
| --- | --- | --- |
| IT-01 | PortingIntegrationTest.it01PhoneFlowOrderUsesGricListThenUspStateAndNoVehicleDetail（生产编排：GricApi→PhoneVehicleRepositoryImpl→UspApi→PhoneStatusRepositoryImpl） | 离线通过 |
| IT-02 | PortingIntegrationTest.it02SameTaskRunsOnlyOnceAcrossManualAndWorker（ScheduleExecutor 写前登记） | 离线通过 |
| IT-03 | PortingIntegrationTest.it03StaleReplyAfterSwitchIsDroppedAndNotCached（UNDISPATCHED 切车后释放旧回复） | 离线通过 |
| IT-04 | PortingIntegrationTest.it04SimulatedControlFlowCountsAndBusyRetryOnlyOnce（PhoneControlService 真实编排+假通道） | 离线通过（模拟） |
| IT-05 | PortingIntegrationTest.it05ScheduleWindowDoesNotBackfillAndInWindowReschedulesImmediately | 离线通过（逻辑） |
| IT-06 | PortingIntegrationTest.it06ReminderPathHasNoControlWrite（提醒路径 gate.totalHttpWrites()==0） | 离线通过（逻辑） |
| IT-07 | PortingIntegrationTest.it07PhoneSelectionDoesNotGrantWatchAuthorization | 离线通过 |
| IT-08 | CompiledHomeIntegrationTest 2、CrossEndIntegrationTest 2、P5SoakTest 1 + watch node 30 | 离线通过，无跳过 |
| IT-09 | PortingIntegrationTest.it09LogoutClearsPhoneCachesSelectionAndScheduleLedger | 离线通过 |
| IT-10 | 无设备实测（覆盖安装/回退演练） | 设备待验 |
| IT-11 | T0.1 vs T0.4 记录（docs/reports）+ LynkCoSessionTest.pageRebuildSharesOneAppLevelSession | 离线通过（同数同语义） |

## 样本与固定向量

- USP 签名：ts=1700000000000 → GMT Tue, 14 Nov 2023 22:13:20 GMT；body={"a":1,"msg":"中文"} → MD5 base64 qfKkrtA5vOVv61/+YFFkFQ==；HMAC 结果 rr/HiL5xMuxJiwXsY3vQIC3Pvr7hXH7FA8LVtJwU7rA=（UspSignTest 独立向量，非被测函数生成）。
- GCJ-02：WGS84(39.90923,116.397428) → (39.9106335,116.4036716)，每轴误差 ≤0.00001（TripDetailTest）。
- dailyOffset：2026-12-22 signin 30→10、share 60→1；2026-12-23 signin 30→5（ScheduleTimeTest）。
- 行程窗口：固定 now-30d；页大小 1/10/50；缓存 10 分钟 = 600000ms 边界（TripDetailTest）。