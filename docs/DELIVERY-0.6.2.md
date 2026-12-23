# 交付索引 · 领克助手 Android 原生移植 0.6.2（执行计划审阅后修复）

- 交付：release/out/lynkco-native-0.6.2/（X300-LynkCo-0.6.2.apk + RPK + 文档 + SHA256SUMS）
- 0.6.2 / versionCode 16（覆盖 0.6.1 / 15；旧 0.6.0、0.6.1 目录保留未覆盖）
- APK SHA-256 376c86821d63fb51d72d6410dc6fd93fcb7ef0b607534518db513f73e9f39ec4
- 修复：WorkManager 接入（唯一任务调度 + 执行账本 + 通知 + 计划页）；auth/watch 旧页拆 ViewModel；LinkScreen 版本标签；ShareFlow.run；文档口径。
- 验证：.verify/T5.3-fix-0.6.2 — 325/325 tests，lint 0 errors，node 30/30。