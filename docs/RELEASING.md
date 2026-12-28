# 维护与发布

正式包名为 `io.github.hurleywong.lizhi`。首版 `versionName = "0.1.0"`、`versionCode = 100`。安装更新要求包名和签名证书保持不变，版本名和版本码均递增。

## 构建

1. 在 `app/build.gradle.kts` 增加 `versionCode`，更新三段数字格式的 `versionName`。例如下一版可用 101 与 0.1.1。
2. 将 `LIZHI_KEYSTORE` 设置为原始 PKCS12 文件的绝对路径，`LIZHI_KEY_PASSWORD` 由安全存储提供。密钥别名为 `lizhi`。请备份密钥和密码，切勿提交到 Git 或附加到 Release。缺少密钥时生成的未签名产物不能用于更新。
3. 运行 `./gradlew testDebugUnitTest lintDebug assembleRelease`，使用 SDK 的 `apksigner verify --print-certs` 检查 `app/build/outputs/apk/release/app-release.apk`。
4. 签名证书 SHA-256 应为 `9cc418722c5cf3aa4915259babca6fa2b8ed77e0c529ca623c545f40898bc58b`。更换证书会导致旧版拒绝更新。

## GitHub Releases

将代码推到主分支，对同一提交创建标签。标签使用 `vX.Y.Z`，安装包命名为 `lizhi-android-X.Y.Z.apk`。例如发布 0.1.1 时使用 `v0.1.1` 和 `lizhi-android-0.1.1.apk`。

上传通用签名 APK 及其 SHA-256 校验文件，填写面向用户的中文说明，然后将 Release 发布为最新正式版。草稿和预发布版不会进入更新通道。避免覆盖已经发布的同版本文件。

在装有上一版的测试设备上进入「设置与更新」，依次检查发现版本、下载、签名校验和系统安装确认。安装后确认收藏、文件授权和播放位置保留，并再次检查已为最新版本。

更新器固定访问 `BuildConfig.REPO` 指定仓库的 latest 接口。分支项目需自行设置仓库、包名与签名。参阅 [Android 应用更新机制](https://developer.android.com/google/play/app-updates) 和 [GitHub Release 资源摘要](https://docs.github.com/en/rest/releases/assets)。

备用更新通道会读取发布页最新标签和同名 SHA-256 文件。每次发布时，将 APK 重命名后，在 APK 所在目录运行 `shasum -a 256 lizhi-android-0.1.1.apk > lizhi-android-0.1.1.apk.sha256`（替换为实际版本号），将这两个文件一起上传。校验文件内的文件名不带目录前缀。
