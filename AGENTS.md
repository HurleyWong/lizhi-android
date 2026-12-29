# 发布与版本规则

每次完成功能或体验优化后，按以下流程提升版本、构建正式签名包并发布到 GitHub：

1. **递增版本号**：在 `app/build.gradle.kts` 中同步递增 `versionCode` 与三段数字格式的 `versionName`（`X.Y.Z`；小修复递增修订号，功能升级递增次版本号），并同步更新 `README.md` 中的当前版本号。同一次发布内的反复修改与验证无需重复升版。
2. **测试与正式签名打包**：
   - 签名密钥路径：`LIZHI_KEYSTORE="/Users/huangpengyuan/Library/Application Support/LizhiAndroid/release.p12"`（别名 `lizhi`）。
   - 签名密码从本机 macOS 钥匙串读取（切勿打印或提交明文）：
     `LIZHI_KEY_PASSWORD="$(security find-generic-password -s "Lizhi Android Release" -a "io.github.hurleywong.lizhi" -w)"`
   - 运行 `ANDROID_HOME="$HOME/Library/Android/sdk" ./gradlew testDebugUnitTest lintDebug assembleRelease --no-daemon`。
   - 使用 Android SDK 的 `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk` 确认签名证书 SHA-256 仍为 `9cc418722c5cf3aa4915259babca6fa2b8ed77e0c529ca623c545f40898bc58b`。
3. **准备发布产物**：将正式签名 APK 复制到临时发布目录并命名为 `lizhi-android-X.Y.Z.apk`（切勿提交 APK 到 Git），在该目录生成不带路径前缀的校验文件：
   `shasum -a 256 lizhi-android-X.Y.Z.apk > lizhi-android-X.Y.Z.apk.sha256`
4. **推送代码、打标签并发布 GitHub Release**：
   - 提交改动并推送至 `main` 分支，对同一提交创建并推送标签 `vX.Y.Z`（使用本机代理 `HTTP_PROXY=http://127.0.0.1:17890 HTTPS_PROXY=http://127.0.0.1:17890` 加速推送）。
   - 若 Antigravity `gh` 插件未登录，可通过本机 `git credential fill`（`protocol=https` / `host=github.com`）获取已保存凭据（禁止打印凭据），经由 `socks5h://127.0.0.1:17890` 代理或加速镜像调用 GitHub Releases REST API 创建正式 Release（`draft=false`、`prerelease=false`），填写面向用户的中文更新说明，并上传 `lizhi-android-X.Y.Z.apk` 与 `lizhi-android-X.Y.Z.apk.sha256`。
   - 发布后校验 `releases/latest` 接口与 APK / `.sha256` 附件状态（`uploaded`）及摘要一致。
