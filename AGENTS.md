# 发布与版本规则

每次完成功能或体验优化后，按以下流程提升版本、构建正式签名包并发布到 GitHub：

1. **递增版本号**：在 `app/build.gradle.kts` 中同步递增 `versionCode` 与三段数字格式的 `versionName`（`X.Y.Z`；小修复递增修订号，功能升级递增次版本号）。同一次发布内的反复修改与验证无需重复升版。
2. **测试与正式签名打包**：
   - 使用原始签名密钥 `/Users/huangpengyuan/Library/Application Support/LizhiAndroid/release.p12`（别名 `lizhi`，环境变量 `LIZHI_KEYSTORE` 与 `LIZHI_KEY_PASSWORD`，切勿将密钥或密码提交到 Git 或打印到日志）。
   - 运行 `./gradlew testDebugUnitTest lintDebug assembleRelease`。
   - 使用 Android SDK 的 `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` 确认签名证书 SHA-256 仍为 `9cc418722c5cf3aa4915259babca6fa2b8ed77e0c529ca623c545f40898bc58b`。
3. **准备发布产物**：将正式签名 APK 复制命名为 `lizhi-android-X.Y.Z.apk`，在其所在目录生成不带路径前缀的校验文件 `shasum -a 256 lizhi-android-X.Y.Z.apk > lizhi-android-X.Y.Z.apk.sha256`。
4. **推送代码、打标签并发布 Release**：
   - 提交改动并推送至 `main` 分支，对同一提交创建并推送标签 `vX.Y.Z`。
   - 创建 GitHub 正式 Release（非草稿/非预发布），填写面向用户的中文更新说明，上传 `lizhi-android-X.Y.Z.apk` 与 `lizhi-android-X.Y.Z.apk.sha256`。
   - 为提升 Git 推送与 Release 上传速度，可使用系统本地代理（如 `127.0.0.1:17890`）或加速镜像。
