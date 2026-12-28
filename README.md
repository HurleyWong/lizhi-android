# 李志音乐 · Android

[下载最新 APK](https://github.com/HurleyWong/lizhi-android/releases/latest) · [发布记录](https://github.com/HurleyWong/lizhi-android/releases) · [维护与签名](docs/RELEASING.md)

一款面向手机和折叠屏的非官方 Android 播放器。首版为 **0.1.0**，支持 Android 9 及以上。应用内含 24 组专辑、现场与合集的 291 条曲目索引，播放需要导入自己有权使用的音频。仓库和安装包均不含歌曲录音、歌词或第三方音源地址。

<p>
  <img src="docs/outer.jpg" alt="外屏专辑浏览" height="380">
  <img src="docs/inner.jpg" alt="内屏双栏选曲" height="380">
</p>

## 开始听歌

1. 安装 APK 后，点右上角的文件夹图标，选择一个音乐文件夹或多个音频文件。可以用 Android 文件选择器访问已授权的文件提供方。
2. 以专辑名称建立子文件夹有助于区分同名曲目，例如 `Music/1701/06 热河.flac`。应用会读取音频标签和文件名，支持系统可解码的 MP3、M4A、FLAC、WAV 等格式。
3. 在「本地」中播放已导入的音乐。专辑中未匹配的曲目可以点链接图标，手动关联文件。专辑的「播放全部」只会播放已关联的曲目。
4. 点底部播放器展开控制面板，可以拖动进度、查看队列、切换列表循环、单曲循环或随机播放。点心形图标即可收藏。后台支持系统媒体控件和耳机切歌。

应用只保留系统授予的文件访问权。移除关联不会删除原文件。移动音频或撤销访问权限后，请重新导入。文件选择器中的云端音频需要对应的文件提供方支持读取。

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

调试包 ID 带 `.debug` 后缀，可与正式版共存。正式签名和后续更新见[发布说明](docs/RELEASING.md)。

## 致谢

专辑分组、选曲流程和全局播放队列的设计参考 [turkyden/lizhi](https://github.com/turkyden/lizhi/tree/25f435ba2c1107e8735026a3fded3a47a06a0b97)。曲名及专辑信息参考原项目的 [曲目表](https://github.com/turkyden/lizhi/blob/25f435ba2c1107e8735026a3fded3a47a06a0b97/src/assets/nj-lizhi.json) 和 [专辑资料](https://github.com/turkyden/lizhi/blob/25f435ba2c1107e8735026a3fded3a47a06a0b97/src/assets/albumInfo.json)。Android 代码独立实现，封面由 Compose Canvas 绘制。音乐及相关权利归各自权利人所有。
