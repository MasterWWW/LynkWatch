# LynkWatch

面向 vivo WATCH 5 和领克 08 EM-P 的个人蓝河手表项目。首个目标是在手腕上看电量、纯电续航、锁车状态，出门前打开空调。

**当前为离线原型。** 所有数据均为模拟值，操作只影响本地内存。没有连接领克账号、云服务或车辆。项目与领克、vivo 无官方隶属关系。

## 开发计划

[阅读开发与验收计划](docs/DEVELOPMENT_PLAN.md) · [直接复制给执行 Agent 的任务说明](docs/DEVELOPMENT_PLAN.md#7-交给执行-agent)

首轮执行 T01–T04，核实第三方授权条件，同时完成可构建的离线演示。真实车况和远程空调分别验收。

## 运行

- 逻辑测试使用 Node.js 20 或更高版本。在仓库根目录执行 `npm test`，无需安装依赖。
- 手表页面基于 [BlueOS Studio 官方示例](https://developers-watch.vivo.com.cn/reference/quickstart/quick-start/)。新建圆表应用，保留模板的应用入口、签名、图标和构建配置，将 `watch/src/pages/Demo/` 下两个文件一起复制到模板的首页目录。确认首页路由指向该目录的 `index.ux`，设计宽度设为 466。
- 在模拟器中检查初始电量 76%、纯电续航 108 km、已锁车和空调关闭。点两次空调按钮应依次显示开启、关闭，顶部始终标注“模拟”。

仓库提供页面源码和测试，暂未在 BlueOS Studio 或真机上编译验证。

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
3. 将 `vehicle.js` 的模拟实现替换为异步适配器。提交空调目标值，按请求 ID 跟踪回执。超时显示状态待确认，重新读取车况，避免重复发送。只在车辆确认目标状态后更新页面。
4. 保留车主认证。首版不提供车辆解锁和启动。禁止提交 VIN、手机号、登录凭据、签名文件及真实车辆日志。

## 参考资料

- [vivo 数字钥匙适配车型](https://developers.vivo.com/product/joviincar/digitalKey)
- [BlueOS 网络请求](https://developers-watch.vivo.com.cn/api/system/fetch/)
- [蓝河手表端互联](https://developers-watch.vivo.com.cn/api/connect/interconnect/)
- [vivo 手机端 SDK](https://developers-watch.vivo.com.cn/api/connect/development-guidance/rpc-sdk-guidance/)
