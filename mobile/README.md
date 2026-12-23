# 领克助手 · 原生 Android 移植（mobile/）

本目录是 `LynkCoApp` 的 Android 原生移植实施目录（唯一实施根目录之外不落任何产物）。
包名 `dev.lynkco.probe`，版本 **0.6.3 / versionCode 17**（0.6.2 为 16，基线为 0.5.6 / 13）。
构建类型 debug，签名证书沿用原版 debug 证书（SHA-256: 874c2dbb74505da9fa0547725dc6e948ec4a08d7d01b574676f9cda839bba368，与 watch-xlink/src/check.js 的配对指纹一致）。
**车控开关：CONTROL_DISABLED（默认关闭、只读）。** 任何模拟闸门只在测试代码中启用，交付构建没有可启用真实写入的入口。

## 本版（0.6.3）整改摘要

- MVVM 分层落地：新增 `domain/repository` 契约（TaskGateway/PhoneVehicleGateway/PhoneStatusGateway/TripGateway/PhoneControlGateway/PhoneControlRepository/ScheduleRepositoryContract/ScheduleLedgerContract），domain 不再引用 data.remote；页面/ViewModel 只经领域仓库与运行时组装器访问业务，不直接碰网络/密钥/持久化。
- 手机 GRIC 选车：登录后自动取车、恢复会话按需刷新；上次有效→默认→首辆三层优先级；`vehicleKey` 按账号 Keystore 加密保存；空列表撤销选择；手机 GRIC 配置与手表独立；不请求 vehicleDetail、不依赖车辆绑定 AES；切车清关联缓存/停用旧预约/取消待确认/失效手表上下文。
- USP 生产链路：`uspConfig` 接入本机加密存储（不再恒空），`AppConfigResolver` 用于配置状态展示；手机车况/车控/回执/行程只走 USP，失败不切 GRIC。
- 五页接通：今日（签到状态/签到/分享/复制链接/积分补拉，不依赖已选车辆）、车控（富车况刷新/缓存/异常 + 默认关闭动作）、行车（近30天/分页/详情/轨迹/10分钟缓存）、计划（增删改停/执行历史/提醒权限/版本递增）、设置（配置管理/日志导出清空/标题/排序/恢复默认）。
- 后台安全：手动与 Worker 共享持久互斥账本（写前原子登记，登记失败禁止请求）；计划修改递增版本、Worker 验证入队版本；修复窗口内重排跳到次日；Worker 无车控写能力、不以手表车辆授权兜底。
- 签到/分享：仅明确未签才提交（缺字段/未知状态零写入）；分享逐接口对照 lynkco-api.js（查询参数签名、Origin/Referer h5.lynkco.com、动态时间、幂等/已结束/结果未知分层、积分核对）。
- 车控安全：封闭 UspApi 任意 path/body 写入口（只经 `controlChannel`）；确认/派发/HTTP/受理/结果分别计数；busy 唯一重试、受理编号关联、4s×20 轮询、终态/未知/重启恢复；真实车控 CONTROL_DISABLED。
- 车况解析：错车 VIN、空快照、仅非法字段不判成功不写缓存；位置可信度/异常单位/未知枚举/合法零值正确处理。
- 手表配套页：恢复同一有效会话下已验证的车辆列表与缓存状态；BlueXlink + GRIC 只读链路与授权校验不变（未改手表源码）。

## 环境要求

- JDK 21：`/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`
- Android SDK：`/opt/homebrew/share/android-commandlinetools`（platform 36，build-tools 36.0.0）
- Gradle Wrapper 8.14.3（`gradle/wrapper`）
- 本机缓存：`GRADLE_USER_HOME`、`ANDROID_USER_HOME` 指向 `.verify/gradle-home`、`.verify/android-home`；`--offline` 可跑
- Node.js 22 与 BlueOS Studio 打包器（`/Applications/BlueOS Studio.app/Contents/Resources/app/extensions/blueos-debugger/node_modules/blueos-pack/bin/index.js`）

## 构建与测试入口

```bash
# 在 .verify/<本轮编号>/ 的干净副本里（见 docs/TESTING.md）
cd .verify/<本轮>/watch-xlink
node --test test/*.test.js
node "$PACK/bin/index.js" build --device-type watch --debug --force

cd ../mobile
export JAVA_HOME=... ANDROID_HOME=... GRADLE_USER_HOME=... ANDROID_USER_HOME=...
./gradlew :app:testDebugUnitTest --rerun-tasks --no-build-cache --offline
./gradlew :app:assembleDebug :app:lintDebug --offline
```

## 文档索引

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 分层、依赖方向、数据流、领域契约、迁移清单
- [docs/TESTING.md](docs/TESTING.md) — 测试命令、UT/IT 矩阵映射、样本、报告位置
- [docs/ACCEPTANCE.md](docs/ACCEPTANCE.md) — 任务进度、验收记录、缺陷、待验项
- [docs/CAPABILITY.md](docs/CAPABILITY.md) — 选车/数据来源/车况字段/控制能力/计划规则/配置缺项
- [docs/KNOWN-LIMITS.md](docs/KNOWN-LIMITS.md) — 已知限制与待真机项
- docs/reports/ — 各轮脱敏摘要

## 目录

```
app/src/main/java/dev/lynkco/probe/
  MainActivity.kt
  app/{di,navigation}
  core/{common,config,logging,network,security}
  data/{remote/{lynkco,gric,usp},local,repository,watch}
  domain/{model,usecase,repository}
  feature/{auth,today,vehicle,control,trip,schedule,settings,watch}
  ui/{theme,components}
  worker/ notification/
```

## 已知限制（摘要）

- 设备/真机：Compose UI 五页遍历、通知权限弹窗、WorkManager 系统唤醒时序、覆盖安装/回退、登录/GRIC/USP/手表往返未在设备执行 → 标「设备待验/真机待验」。
- 真实车控不在本期范围：交付包车控默认关闭（CONTROL_DISABLED），真实写入 0。详见 ACCEPTANCE.md 与 KNOWN-LIMITS.md。
