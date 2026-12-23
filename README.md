# LynkWatch

面向 vivo WATCH 5 和领克 08 EM-P 的个人蓝河手表项目。首个目标是在手腕上看电量、纯电续航、锁车状态，出门前打开空调。

**当前为已验收的 M1 离线圆表演示。** 所有数据均为模拟值，操作只影响本地内存。没有连接领克账号、云服务或车辆。项目与领克、vivo 无官方隶属关系。

## 开发计划

[开发与验收计划](docs/DEVELOPMENT_PLAN.md) · [任务卡与依赖](docs/DEVELOPMENT_PLAN.md#3-执行任务) · [复制给 Agent 的执行指令](docs/DEVELOPMENT_PLAN.md#7-交给执行-agent)

首轮已执行 T01–T04 和 T08，证据见[首轮验收与交接](docs/acceptance.md)。等待厂商回复期间仍只做离线模拟；真实车况和远程空调分别验收。

## 运行

### 逻辑与回归测试

逻辑测试使用 Node.js 20 或更高版本。在仓库根目录执行：

```sh
npm test
```

无需下载测试依赖。测试覆盖模拟车、异步适配器、请求状态机、展示映射和工程静态路由；圆屏编译和 A01–A05 模拟器回放另行记录在验收表。

### BlueOS 圆表工程

仓库的 `watch/` 包含按[蓝河快速开始](https://developers-watch.vivo.com.cn/reference/quickstart/quick-start/)和 [manifest 说明](https://developers-watch.vivo.com.cn/reference/configuration/manifest/)整理的 `src/app.ux`、466 px 圆屏 `src/manifest.json`、图标、`Demo/` 全部源码及一个仅用于 ESM 解析的最小 `package.json`。该 `package.json` 不声明猜测的 BlueOS 依赖或构建脚本。

本轮在 macOS 27.2.1（arm64）上实测：

- 从 [BlueOS Studio 官方安装页](https://blueos-studio.vivo.com.cn/install)取得并安装 `BlueOS Studio 2.2.1`。
- 在仓库外使用 Studio 新建官方手表模板“你好，蓝河”，以 pnpm `12.29.0` 执行 `pnpm install --frozen-lockfile`；模板自身实际编译成功。模板的 Tailwind/PostCSS 配置是 CommonJS，而根测试导入手表源码要求 `watch/package.json` 保持 ESM。本项目页面只用普通 CSS，不引入该模板的 CommonJS 配置或依赖后也能由内置编译器直接构建。
- Studio 内置 `blueos-pack 1.0.12-beta.13`（日志显示 Vite `5.4.21`）在 Node.js `v22.22.2` 上实际生成 debug 包。构建会打印内置 Tailwind 默认配置的弃用警告，但退出码为 0。

在 `watch/` 复现编译：

```sh
node '/Applications/BlueOS Studio.app/Contents/Resources/app/extensions/blueos-debugger/node_modules/blueos-pack/bin/index.js' \
  build --debug --device-type watch
```

成功产物为 `watch/dist/watch-round/debug/com.example.lynkwatch.debug.0.1.0.rpk`（本轮多次构建为 35,861–35,862 字节）。`dist/`、`build/`、`.ide/`、`.preview.json`、`node_modules/` 和 `*.rpk` 均为本地生成物，不进入交付。

在 Studio 中打开 `watch/`，执行普通编译后使用 `watch-round` 圆表模拟器；本轮实际在 Previewer 的 `pages/Demo` 看到顶部“08 EM-P · 模拟”、76%、纯电 108 km、已锁车、更新时间、空调状态、状态提示、操作按钮和刷新按钮。初始数据不需要模板 `node_modules`。若另一台机器由 Studio 提示缺少文件，先与同版本官方模板逐项核对，只补实际缺失项，保留本仓库的 `app.ux`、manifest、图标和完整 `Demo/`。签名与上传不在本里程碑范围。

干净复现时只复制待交付文本与源码，排除 `.git/`、本地 IDE 设置、依赖、缓存和上述生成物；分别执行根目录 `npm test` 与 `watch/` 构建命令。本轮已用此方式得到 32/32 通过、构建退出码 0 和相同大小的 debug RPK。

### 离线场景回放

`watch/src/pages/Demo/index.ux` 的 `DEMO_SCENARIO` 默认为 `normal`。在隔离副本中一次只改这一个值，重新编译后从新页面实例开始；取证后恢复 `normal`，再次构建并确认交付副本不含场景菜单或测试日志。本轮已按圆表实际回放 A01–A05，详见验收表。

| 场景 | 操作 | 应看到 |
| --- | --- | --- |
| `normal` | 待首读完成，依次开启、关闭空调，再刷新 | 先 76%、108 km、已锁车、空调关闭；两次各写一次，顶部始终有“模拟” |
| `stale` | 首读后立即点空调，再手动刷新 | 首读为 0%、续航未知、未锁车且数据过期，写入 0 次；刷新后时间更新并按新状态判断可用性 |
| `accepted` | 点开启后快速连点共 5 次 | 只发送一次，显示“等待车辆确认”，空调仍显示关闭 |
| `timeout` | 点开启后不操作，等待 30 秒 | 从“正在发送指令”转为“结果待确认”，不显示成功 |
| `disconnect` | 点开启并收到受理，等刷新结束后依次手动刷新三次 | 依次为查询离线、当前状态更新但“结果待确认”、旧快照不覆盖新状态；写入 1 次、结果查询 3 次、车况读取含首读共 3 次 |
| `phoneCancel` | 点开启，待“请在手机确认”后刷新 | 明确显示“操作已取消”，不提前翻转空调 |
| `denied` | 发起一次开启 | 显示“操作已拒绝”，空调保持关闭 |
| `conflict` | 发起开启后刷新 | 显示“结果待确认”，空调状态不伪装成成功 |
| `confirmed` | 发起开启后刷新 | 只在本次匹配终态到达后显示“操作成功” |

`node --test` 中的 A01–A05 用例用可控时钟和异步替身验证上述分支及写入次数；圆屏裁切、按钮实际点击区域和完整构建也已在本轮 Studio 2.2.1 模拟器逐例观察。

## 官方接口接入计划

| 路线 | 验证条件 |
| --- | --- |
| 手表直接请求领克云端 | 领克向第三方开放国内车型授权、车况和空调接口，允许可穿戴客户端使用且无需嵌入保密密钥。需分别实测蓝牙联网和独立联网。 |
| X300 作为中转 | 领克提供 Android SDK 或可由第三方触发的车控动作。通过 vivo 互联 SDK 把请求交给配套手机应用，实测锁屏与后台运行。 |
| 仅有官方 App 内部接口 | 保持模拟模式，先向厂商确认第三方接入渠道。 |

vivo 的数字钥匙列表包含领克 08，未据此确认国内 2023 款的 WATCH 5 远程空调能力。领克 App 可以控车也不代表个人开发者可使用其内部接口。

### 联调顺序

1. 在 X300 的车钥匙管理中核对车型。将手机置于车辆蓝牙范围外，用官方 App 验证车况刷新、空调开关及二次认证要求。
2. 向领克确认个人应用准入、授权范围、回调地址、撤销授权、限流及指令结果查询方式。先接只读车况并展示更新时间。
3. 保留 `vehicle.js` 的离线模拟车，让页面通过同一套异步接口访问模拟车或已授权车辆。提交空调目标值，按请求 ID 跟踪回执。超时显示“结果待确认”，重新读取车况，避免重复发送。仅有新车况时显示当前状态，取得与本次请求匹配的最终执行证据后才显示“操作成功”。
4. 保留车主认证。首版不提供车辆解锁和启动。禁止提交 VIN、手机号、登录凭据、签名文件及真实车辆日志。

## 参考资料

- [vivo 数字钥匙适配车型](https://developers.vivo.com/product/joviincar/digitalKey)
- [BlueOS 网络请求](https://developers-watch.vivo.com.cn/api/system/fetch/)
- [蓝河手表端互联](https://developers-watch.vivo.com.cn/api/connect/interconnect/)
- [vivo 手机端 SDK](https://developers-watch.vivo.com.cn/api/connect/development-guidance/rpc-sdk-guidance/)
