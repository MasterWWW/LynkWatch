# 首轮验收与交接

日期：2026-12-18

## 结论

本轮交付：T01 公开证据表、T02 BlueOS 圆表工程与构建验证、T03 异步模拟逻辑与测试、T04 页面接入与展示映射、首轮 T08 复现与交接。

实际达到的等级：**M1 离线圆表演示验收通过。** 在 BlueOS Studio `2.2.1` 的 `watch-round` 模拟器中完成了 A01–A05，根测试为 32/32，通过官方内置编译器生成了 debug RPK，并在只含交付源码的临时副本中复现测试和构建。该结论只覆盖 466 px 圆表和离线模拟数据，不代表 M2 真实只读或 M3 远程空调已通过。

本轮没有进入 T05–T07，没有申请车辆相关权限、登录领克账号、连接真实车辆、部署或提交。公开下载 BlueOS Studio、构建工具和官方模板只用于本地工具链验证。

## 基线与版本

| 项目 | 记录 |
| --- | --- |
| 分支与基线 | `main`，基线 HEAD `849aa3f`；本轮未提交或推送 |
| 基线工作区 | 开始前已有 `README.md`、`docs/DEVELOPMENT_PLAN.md` 未提交改动；本轮保留并在其上继续 |
| 最终工作区 | 保留原改动；新增能力表、验收表、根测试、圆表源码和最小工程文件；默认场景为 `normal`；生成物已清理 |
| 系统 | macOS 27.2.1，zsh |
| Node / npm / pnpm | Node.js `v22.22.2` / npm `10.9.7` / pnpm `12.29.0` |
| 基线测试 | 开始前 `npm test`：4 项通过、0 失败 |
| BlueOS Studio | 官方 Apple Silicon 包安装为 `/Applications/BlueOS Studio.app`，应用版本 `2.2.1` |
| 官方模板 | 在 Studio 中新建官方手表模板“你好，蓝河”；位于仓库外，使用 `pnpm install --frozen-lockfile` 安装锁文件依赖，原模板实际编译成功 |
| 内置编译器 | `blueos-pack 1.0.12-beta.13`，构建日志显示 Vite `5.4.21` |
| 模拟器与设备 | Studio 内置 `watch-round` 圆表 Previewer；未连接真机 |
| 路线 | 公开资料尚不足以选定生产路线；五项厂商权限与车型/年款组合仍待确认 |

## 修改文件

| 文件 | 用途 |
| --- | --- |
| `.gitignore` | 保留已有排除项，补充 Studio 的 `.ide/` 和 `.preview.json` 本地生成物 |
| `README.md` | 更新 M1 状态、实际工具版本、编译与圆表运行方法、场景回放和复现步骤 |
| `docs/capabilities.md` | T01 公开证据、五项待确认权限和路线边界 |
| `docs/DEVELOPMENT_PLAN.md` | 保留已有规划；勾选已有证据的 T02、T03、T04、T08 子项 |
| `docs/acceptance.md` | 本轮基线、命令、逐项证据、限制和下一任务 |
| `watch/package.json` | 最小 ESM 标记，供根测试导入手表源码；不声明猜测的 BlueOS 依赖或脚本 |
| `watch/src/app.ux` | 采用官方模板验证过的应用入口结构 |
| `watch/src/manifest.json` | 包名、名称、图标、版本、466 px 圆表路由和空权限/能力列表 |
| `watch/src/assets/images/icon.svg` | 无圆角的应用图标 |
| `watch/src/pages/Demo/vehicle.js` | 未改；保留旧同步内存车和四项基线能力 |
| `watch/src/pages/Demo/demoAdapter.js` | 异步模拟读、绝对目标、结果查询、九种场景、重置和计数 |
| `watch/src/pages/Demo/vehicleSession.js` | 订阅、合并刷新、过期、单次写入、超时、回执关联、查询恢复和释放 |
| `watch/src/pages/Demo/presentVehicle.js` | 0/false/null、时间、阶段、错误、只读和按钮状态映射 |
| `watch/src/pages/Demo/index.ux` | 接入异步会话、明确布尔目标、前台过期判断、禁用拦截和销毁清理 |
| `test/demoAdapter.test.js` | T03.1–T03.4 模拟适配器断言 |
| `test/vehicleSession.test.js` | 刷新/过期/乱序、单次写入、超时、回执关联、释放及 A01–A05 逻辑回放 |
| `test/presentVehicle.test.js` | T04.1 展示与可用性断言 |
| `test/watchProject.test.js` | Manifest、路由、空权限、ESM 与页面接入静态断言 |

## 实际命令

| 命令或检查 | 实际结果 |
| --- | --- |
| 修改前 `npm test` | 4 tests，4 pass，0 fail |
| 官方模板执行 `pnpm install --frozen-lockfile` | 成功，锁文件未改 |
| 官方模板使用 `blueos-pack build --debug --device-type watch` 编译 | 成功生成模板 debug RPK |
| `node --test test/vehicle.test.js` | 4 pass，0 fail |
| `node --test test/demoAdapter.test.js` | 5 pass，0 fail |
| `node --test test/vehicleSession.test.js` | 14 pass，0 fail |
| `node --test test/presentVehicle.test.js` | 6 pass，0 fail |
| `node --test test/watchProject.test.js` | 3 pass，0 fail |
| 最终 `npm test` | 32 tests，32 pass，0 fail |
| `watch/` 构建：`node '/Applications/BlueOS Studio.app/Contents/Resources/app/extensions/blueos-debugger/node_modules/blueos-pack/bin/index.js' build --debug --device-type watch` | 退出码 0；生成 `watch/dist/watch-round/debug/com.example.lynkwatch.debug.0.1.0.rpk`，多次构建为 35,861–35,862 字节 |
| 仅复制交付文本与源码到独立临时目录后执行 `npm test` | 32 tests，32 pass，0 fail |
| 在同一干净临时目录执行上述 debug 构建 | 退出码 0；生成同路径 RPK（35,861–35,862 字节），随后删除临时目录 |
| 清空本地生成物后重新打开 Studio | 从交付源码重新编译并启动圆表 Previewer，说明预览不依赖手工复制模板页面或旧缓存 |
| `git diff --check` | 通过，无空白错误 |
| 常见私钥与访问令牌格式扫描 | 无命中 |

构建会打印内置 Tailwind 默认配置的弃用警告；页面不使用 Tailwind，编译器退出码为 0，圆表 Previewer 未出现应用运行时错误。官方模板的 CommonJS 配置没有复制进仓库，因为根测试导入手表源码要求 `watch/package.json` 保持 ESM，而当前普通 CSS 页面可由内置编译器默认配置直接编译。

## 自动化断言矩阵

| 验收点 | 环境与输入 | 预期 | 实际 | 状态 | 证据或复现 |
| --- | --- | --- | --- | --- | --- |
| T03.1 | 修改快照；true、true、false、false；null、数字、字符串、空编号 | 快照隔离、绝对目标、非法值不写入、无解锁 | 独立快照、重复绝对目标、非法输入均通过；旧 `vehicle.js` 四项保持通过 | 通过 | `node --test test/demoAdapter.test.js test/vehicle.test.js` |
| T03.2 | 299999/300000 ms、未知时间、离线、刷新失败、迟到和跨会话读取 | 临界点到即过期；失败保留旧值原时间；旧数据不覆盖新数据 | 全部边界、离线保留、恢复、旧会话和较旧采集时间用例通过 | 通过 | `test/vehicleSession.test.js` |
| T03.3 | 首响应挂起时连点 5 次；无首响应和仅受理分别在 29999/30000 ms | 写入 1 次、编号 1 个、空调不提前翻转；超时后只查询 | 连点、受理、手机确认、两类超时和手动查询均通过 | 通过 | `test/vehicleSession.test.js` |
| T03.4 | 错车、错编号、错目标、缺终态、有效终态、重复查询/回执、销毁后回调 | 仅匹配终态成功一次；释放后无通知、无活动计时器、无重发 | 全部关联、成功一次和销毁用例通过 | 通过 | `test/vehicleSession.test.js` |
| T04.1 | 0、0 km、false、null、过期、手机确认、读取失败、只读、首次加载 | 不出现 `null%`/`undefined`、假锁车或错误开关入口 | 6 项展示测试全部通过 | 通过 | `node --test test/presentVehicle.test.js` |
| T02 静态 | manifest、路由、图标、权限、ESM、异步接入和清理 | 466 px 圆表、`Demo/index`、无网络/车控权限、兼容旧模拟车测试 | 3 项静态测试通过 | 通过 | `node --test test/watchProject.test.js` |
| T02 工具链与产物 | Studio 2.2.1、官方模板、内置编译器和干净副本 | 模板可编译；仓库可编译、预览并生成 debug RPK | 均实际完成；多次构建产物为 35,861–35,862 字节 RPK | 通过 | `npm test`；`watch/` 下执行 README 的 `blueos-pack` 命令 |

## M1 圆表回放矩阵

以下均以 Studio `2.2.1` 的 466 px `watch-round` Previewer 实际画面为准；写入次数和异步分支由 Node 测试交叉证明。每个场景使用独立页面实例，结束后已恢复 `DEMO_SCENARIO = 'normal'`。

| 编号 | 场景与操作 | 预期 | 实际 | 状态 | 证据或复现 |
| --- | --- | --- | --- | --- | --- |
| A01 | `normal` 冷启动，开启、关闭、手动刷新 | 76%、108 km、已锁车、初始关闭；先开后关；顶部“模拟”和两按钮完整 | 圆表依次显示“空调已开启/操作成功”“空调已关闭/操作成功”；刷新后时间更新并显示“车况已就绪”；文字和两个按钮均未被圆边裁切。逻辑用例证明开启、关闭各写 1 次 | 通过 | `node --test test/vehicleSession.test.js`；按 README 打开 Studio 圆表复验 |
| A02 | `stale` 首读后尝试操作，再手动刷新 | 0%、续航未知、未锁车、过期提示；刷新前不写；刷新后按新时间可用 | 圆表显示 0%、纯电续航未知、未锁车、“数据已过期，请刷新”；点击操作后状态不变。刷新后时间更新、显示“车况已就绪”，随后操作得到“操作成功”。逻辑用例证明刷新前写入 0 次 | 通过 | 同上；`stale` 场景 |
| A03 | `accepted` 点击并快速连点共 5 次 | 只写 1 次；显示等待；空调仍关闭；期间不重复发送 | 圆表显示“等待车辆确认”，仍为“空调已关闭”；后续快速点击未改变画面或提前翻转。逻辑用例证明设置调用 1 次、请求编号 1 个、确认写入 0 次 | 通过 | 同上；`accepted` 场景 |
| A04 | `timeout` 实等 30 秒；`disconnect` 三次刷新；等待时返回首页重开 | 超时和断连不误报成功；新状态与新时间可见；旧快照不倒退；重开不追加写入 | 超时从“正在发送指令”在约 30 秒后转为“结果待确认”，空调仍关闭。断连后三次刷新保留待确认语义：当前状态最终为开启且时间更新，第三次旧关闭快照未覆盖；逻辑计数为设置 1 次、结果查询 3 次、车况读取 3 次、确认写入 0 次。等待中返回首页后冷启动为空调关闭，无自动写入 | 通过 | 同上；`timeout`、`disconnect`、`accepted` 场景；`A04 disconnect replay...` 和销毁用例 |
| A05 | `phoneCancel`、`denied`、`conflict`、`confirmed` 各发起一次请求 | 依次区分手机确认与取消、拒绝、待确认、成功；前三项不提前翻转 | 圆表依次显示“请在手机确认”→“操作已取消”、“操作已拒绝”、“结果待确认”，空调保持关闭；`confirmed` 刷新后显示“空调已开启/操作成功”。逻辑测试证明只有匹配终态改变模拟车 | 通过 | 同上；四个对应场景和 `A05 ...` 用例 |

## 圆屏与兼容性检查

- 首屏持续显示“08 EM-P · 模拟”、大号电量、纯电续航、锁车状态、更新时间、空调可信状态、提示文字和两个按钮；0% 与未知续航不会拼出非法单位。
- “数据已过期，请刷新”“请在手机确认”“等待车辆确认”“结果待确认”“操作已拒绝”“操作已取消”和“操作成功”都在 466 px 圆屏内可见，且手机确认期间仍保留上次空调状态。
- 操作和刷新点击区实际可用；等待、过期和未知期间重复点击不会绕过禁用保护。
- `watch/src/pages/Demo/vehicle.js` 的旧导出和 4 项基线测试保持不变；根测试可继续导入手表 ESM 源码。
- 默认 manifest 无权限，源码无网络、登录、解锁、启动或真实车控调用；页面没有场景选择菜单或测试日志。

## 已知限制与回退

- 本轮只验收 M1 离线模拟；没有真机、蓝牙/联网差异、厂商 API、账号绑定或真实车辆证据。T01 的五项权限与适配车型仍待厂商确认，不能由公开页面推断。
- BlueOS Studio 是安装在当前开发机 `/Applications` 的本地工具，不在仓库中。其他开发机需安装同版本并核对官方模板；没有 Studio 时仍可执行根目录 Node 测试。
- 构建的 Tailwind 弃用提示来自内置默认配置，不是页面样式或编译失败；当前页面不依赖 Tailwind。
- 回退时保持旧同步 `vehicle.js` 不变；需要恢复旧页面时可从基线 `849aa3f` 取旧 `index.ux`，不要覆盖当前其他未提交改动。软件回退不涉及车辆指令。
- 未生成或保留签名、发布包、真实日志和后端；本轮临时构建产物、Studio 私有配置、下载镜像、模板试验目录均不属于交付。

## 下一项

| 下一子项 | 还缺的材料或权限 | 由谁提供 | 恢复位置 |
| --- | --- | --- | --- |
| T01 补充 / T05 | 领克对个人主体、目标车型年款、WATCH 5、车况读取、开关空调、结果查询和撤销授权的明确答复 | 车主自行咨询并提供脱敏材料 | 更新 `docs/capabilities.md` 后选择一条路线，再执行 T05 |

下一任务编号：**T05**。当前前置阻塞是 T01 的厂商权限与接入路线尚未确认；在取得可追溯答复前不进入真实接口实现。
