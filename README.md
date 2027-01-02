# 李志音乐 · Android

[下载最新 APK](https://github.com/HurleyWong/lizhi-android/releases/latest) · [发布记录](https://github.com/HurleyWong/lizhi-android/releases) · [维护与签名](docs/RELEASING.md)

一款面向手机和折叠屏的非官方 Android 播放器。当前版本为 **0.9.1**（安装包仅约 **3.1 MB**），支持 Android 9 及以上。应用采用参考锤子桌面（Smartisan OS）设计的 **「黑胶出鞘」不规则拟物应用图标**，内含 24 组专辑、现场录音与合集的 291 条音频曲目索引，以及原仓库的 4 场完整 **Live 跨年/巡演现场视频**（HLS 流媒体），参考 [turkyden/lizhi](https://github.com/turkyden/lizhi) 接入在线音视频源，融合 **谜底黑胶（MD Vinyl）** 拟物黑胶唱机与 3D 唱片架动效、[chrisbanes/haze](https://github.com/chrisbanes/haze) 液态玻璃（Liquid Glass）与 Telegram Android 夜色卡片及进度条组件风格，并内置 2×2 / 4×2 / 4×4 三款高清流畅旋转的 Android 桌面黑胶小组件。

<p>
  <img src="docs/outer.jpg" alt="外屏专辑浏览" height="380">
  <img src="docs/inner.jpg" alt="内屏双栏选曲" height="380">
</p>

## 开始听歌与观看现场

1. **在线听歌与谜底黑胶体验（「专辑」标签）**：收纳全部 24 组专辑（支持按全部 / 录音室 / 现场录音 / 合集筛选），以 **立体 3D 黑胶唱片架** 呈现。滚动唱片架时封套实时 3D 透视倾斜、焦点专辑黑胶自动滑出，点击选碟触发弹簧抽拉黑胶动效；播放页采用「谜底黑胶」拟物黑胶唱机，支持真实惯性 `33⅓ RPM` 黑胶旋转、金属 S 形唱臂弹簧落盘/停靠、手指拨动唱臂放上播放/拿下暂停，以及 **经典黑胶 / 胡桃复古 / 琥珀彩胶 / 深海蓝胶** 四种唱盘风格切换。默认音源遵循 `https://testingcf.jsdelivr.net/gh/nj-lizhi/song@master/audio/${专辑名称}/${歌名}.mp3`（`108个关键词/青春` 自动使用 `.flac`），主线路不可达时自动回退至 `cdn.jsdelivr.net`、`fastly.jsdelivr.net` 与 GitHub Raw 镜像。
2. **桌面黑胶小组件（2×2 / 4×2 / 4×4）**：参考谜底黑胶桌面组件设计，提供 **迷你黑胶（2×2）**、**经典唱机（4×2）**、**复古黑胶唱盘（4×4）** 三种尺寸。采用高清 `300×300` 唱盘绘制与原生硬件加速流畅旋转动画，支持唱臂落盘/停靠状态联动、红心收藏与上一首/播放暂停/下一首桌面直控，多组件同时添加时状态实时一致同步；既可长按手机桌面添加，也可在 **设置与更新 → 黑胶唱盘与桌面小组件** 一键添加到桌面。
3. **Live 现场视频（「现场」标签）**：内置原项目 4 场完整演唱会视频（2009 我爱南京跨年演唱会、2014 IO 跨年演唱会、2015 看见北京站直播实录、2018 洗心革面跨年演唱会），使用 Media3 HLS 引擎直接解码 `.js` 封装的 MPEG-TS 流。进入「现场」后需手动点击播放按钮才会开播，播放期间切换至其他菜单标签不会自动暂停（底部以悬浮液态玻璃迷你视频条持续控制）；支持多 CDN 线路自动回退与手动切换、横屏全屏播放、**退出到手机桌面自动画中画小窗播放**（可在设置或视频页自由开关，小窗内支持快退/暂停/快进）、倍速（0.75x–2.0x）、快进/快退 15 秒与观看进度自动记忆。
4. **自动磁盘缓存**：在线播放的音频会自动写入本机 LRU 磁盘缓存（上限 300 MB），重听或单曲循环无需重复消耗流量；可在右上角齿轮 → **设置与更新** 中查看或清理在线音频缓存。
5. **本地音乐兼容**：如手机中存有本地音频，也可以点右上角的音乐图标或进入「本地」标签授权扫描媒体库、手动选择文件或文件夹。应用会依据歌名、专辑、艺人和文件夹区分同名曲目，已匹配的曲目优先播放本地文件，移除手动关联不会删除原文件。
6. 点底部黑胶迷你条展开完整黑胶唱机面板，可以通过唱臂放上/拿下控制播放暂停，使用进度条精准定位、查看队列、切换列表循环、单曲循环或随机播放。后台支持系统媒体控件和耳机切歌。

## 原版封面

专辑卡片、详情、迷你播放器、播放页与 Android 媒体控件均使用原项目曲目表引用的方形封面。24 组专辑对应 22 张不同的原版封面，构建期验证原版 PNG 的 SHA-256 后自动转码为高质量紧凑 JPEG 随 APK 离线打包，并在运行期以 `RGB_565` 低内存并行解码。

## 折叠屏

按可用窗口宽度切换布局，适配 [OPPO Find N5](https://www.oppo.com/cn/smartphones/series-find-n/find-n5/specs/) 的内外屏。窄窗下使用单页和迷你播放器，宽窗下左侧浏览、右侧显示专辑详情或播放控制。Jetpack WindowManager 提供折叠特征时，界面会预留折痕间距，并支持横向半折时的上下布局。播放服务独立于界面，展开或折叠时保留播放进度和队列。

在 Android 15 模拟器上验证了 1140 × 2616 和 2248 × 2480 两种窗口尺寸及切换过程。模拟器无法覆盖 ColorOS 的后台管理、物理铰链反馈和安装器差异。

## 检查更新

点右上角齿轮 → **检查更新**。应用从 [GitHub Releases](https://docs.github.com/en/rest/releases/releases#get-the-latest-release) 读取最新正式版，下载前以完整的 Markdown 排版展示版本和更新说明。文件通过大小、SHA-256、包名、版本号和签名证书校验后，点「安装更新」进入系统安装器。首次安装更新时，系统可能要求允许本应用安装未知来源软件。

检查更新无需登录，受 GitHub 网络可达性和匿名 API 频率限制影响。当匿名 API 受限时，应用会自动通过公开发布页与 SHA-256 校验文件检查更新。应用不上传曲库、文件路径和收藏，不内置统计 SDK。

## 开发

使用 Kotlin、Jetpack Compose、Haze（Blur + Liquid Glass）、WindowManager、Media3 ExoPlayer 和 MediaSession。建议使用 JDK 21、Android SDK Platform 37 和项目自带的 Gradle Wrapper。将 `ANDROID_HOME` 指向本地 SDK 或在 Android Studio 中打开工程。

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug
```

首次构建时，`prepareArt` 任务按 [封面清单](app/src/main/assets/covers.tsv) 获取原版 PNG、逐张验证 SHA-256 后转码为紧凑 JPEG 离线打包。此任务首次需要网络，已通过校验的本地缓存会复用。

调试包 ID 带 `.debug` 后缀，可与正式版共存。正式签名和后续更新见[发布说明](docs/RELEASING.md)。

## 致谢

专辑分组、选曲流程和全局播放队列的设计参考 [turkyden/lizhi](https://github.com/turkyden/lizhi/tree/25f435ba2c1107e8735026a3fded3a47a06a0b97)。曲名及专辑信息参考原项目的 [曲目表](https://github.com/turkyden/lizhi/blob/25f435ba2c1107e8735026a3fded3a47a06a0b97/src/assets/nj-lizhi.json) 和 [专辑资料](https://github.com/turkyden/lizhi/blob/25f435ba2c1107e8735026a3fded3a47a06a0b97/src/assets/albumInfo.json)。Android 代码独立实现。专辑封面来源见曲目表的 `cover` 字段，封面、音乐及相关权利归各自权利人所有。
