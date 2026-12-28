# 李志音乐 · Android

[下载最新 APK](https://github.com/HurleyWong/lizhi-android/releases/latest) · [发布记录](https://github.com/HurleyWong/lizhi-android/releases) · [维护与签名](docs/RELEASING.md)

一款面向手机和折叠屏的非官方 Android 播放器。当前版本为 **0.1.1**，支持 Android 9 及以上。应用内含 24 组专辑、现场与合集的 291 条曲目索引，授权后自动识别手机已有的音乐，在应用内直接播放。仓库和安装包均不含歌曲录音、歌词或第三方音源地址。

<p>
  <img src="docs/outer.jpg" alt="外屏专辑浏览" height="380">
  <img src="docs/inner.jpg" alt="内屏双栏选曲" height="380">
</p>

## 开始听歌

1. 打开专辑，点歌曲或「查找并播放这张专辑」。首次使用时，允许应用访问「音乐和音频」。应用通过 [Android 媒体库](https://developer.android.com/training/data-storage/shared/media) 查找已保存的录音，并播放匹配曲目。无需配置音源或逐首导入。
2. 应用会依据歌名、专辑、艺人和文件夹区分同名曲目。比如 `Music/1701/06 热河.flac` 和 `Music/北京不插电/热河.flac` 会分别归入不同专辑。确认是李志、但无法判断版本的同名歌曲，在「本地」中显示为「未分类」。
3. 再次打开应用时自动刷新。右上角的音乐图标也可以刷新曲库或选择文件。手动选择的录音优先使用，升级会保留既有绑定和收藏。
4. 点底部播放器展开控制面板，可以拖动进度、查看队列、切换列表循环、单曲循环或随机播放。后台支持系统媒体控件和耳机切歌。

**手机上没有对应录音时，曲目索引本身无法播放。** 可以通过系统文件选择器访问自己已授权的文件库。若不授予音乐访问权限，也可以只选择个别文件。移除手动关联不会删除原文件。

## 原版封面

专辑网格、详情、迷你播放器、播放页与 Android 媒体控件均使用原项目曲目表引用的方形封面。24 组专辑对应 22 张不同的 PNG 图片。封面随 APK 安装，离线也能显示。

## 折叠屏

按可用窗口宽度切换布局，适配 [OPPO Find N5](https://www.oppo.com/cn/smartphones/series-find-n/find-n5/specs/) 的内外屏。窄窗下使用单页和迷你播放器，宽窗下左侧浏览、右侧显示专辑详情或播放控制。Jetpack WindowManager 提供折叠特征时，界面会预留折痕间距，并支持横向半折时的上下布局。播放服务独立于界面，展开或折叠时保留播放进度和队列。

在 Android 15 模拟器上验证了 1140 × 2616 和 2248 × 2480 两种窗口尺寸及切换过程。模拟器无法覆盖 ColorOS 的后台管理、物理铰链反馈和安装器差异。

## 检查更新

点右上角齿轮 → **检查更新**。应用从 [GitHub Releases](https://docs.github.com/en/rest/releases/releases#get-the-latest-release) 读取最新正式版，下载前显示版本和更新说明。文件通过大小、SHA-256、包名、版本号和签名证书校验后，点「安装更新」进入系统安装器。首次安装更新时，系统可能要求允许本应用安装未知来源软件。

检查更新无需登录，受 GitHub 网络可达性和匿名 API 频率限制影响。当匿名 API 受限时，应用会自动通过公开发布页与 SHA-256 校验文件检查更新。应用不上传曲库、文件路径和收藏，不内置统计 SDK。

## 开发

使用 Kotlin、Jetpack Compose、WindowManager、MediaPlayer 和 MediaSession。建议使用 JDK 21、Android SDK Platform 37 和项目自带的 Gradle Wrapper。将 `ANDROID_HOME` 指向本地 SDK 或在 Android Studio 中打开工程。

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

首次构建时，`prepareArt` 任务按 [封面清单](app/src/main/assets/covers.tsv) 获取 PNG，并逐张验证 SHA-256。此任务需要网络，已通过校验的本地封面会复用。

调试包 ID 带 `.debug` 后缀，可与正式版共存。正式签名和后续更新见[发布说明](docs/RELEASING.md)。

## 致谢

专辑分组、选曲流程和全局播放队列的设计参考 [turkyden/lizhi](https://github.com/turkyden/lizhi/tree/25f435ba2c1107e8735026a3fded3a47a06a0b97)。曲名及专辑信息参考原项目的 [曲目表](https://github.com/turkyden/lizhi/blob/25f435ba2c1107e8735026a3fded3a47a06a0b97/src/assets/nj-lizhi.json) 和 [专辑资料](https://github.com/turkyden/lizhi/blob/25f435ba2c1107e8735026a3fded3a47a06a0b97/src/assets/albumInfo.json)。Android 代码独立实现。专辑封面来源见曲目表的 `cover` 字段，封面、音乐及相关权利归各自权利人所有。
