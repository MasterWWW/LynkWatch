# 交付索引 · 领克助手 Android 原生移植 0.6.1（修复「今日 加载中」）

- 交付：release/out/lynkco-native-0.6.1/（X300-LynkCo-0.6.1.apk + RPK + 文档 + SHA256SUMS）
- 0.6.1 / versionCode 15（覆盖 0.6.0 / 14；旧 0.6.0 目录保留未覆盖）
- APK SHA-256 7af97374d5d4718b1cc0e8559720216d96abb4ab361f77a70fc558a43e211f53
- 修复：TodayViewModel 永远 Loading（TodayScreen 未 refresh）→ 重写 AppNavigation（safeDrawingPadding、可点 Tab、未登录「去登录」按钮）；新增设置→手机车辆页；TodayScreen 加 LaunchedEffect refresh。
- 验证：.verify/T5.3-fix-0.6.1 — 309/309 tests, lint 0 errors
