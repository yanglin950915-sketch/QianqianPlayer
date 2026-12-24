# 千千静听 Android

独立 Android 音乐播放器，目标是复刻经典千千静听 V7 的核心体验。

## 当前基础
- Kotlin + Jetpack Compose
- Media3 ExoPlayer / MediaSession
- 本地音乐 MediaStore 扫描
- 基础播放控制与列表
- GitHub Actions 自动构建 Debug APK

## 构建
`gradle :app:assembleDebug`

## 开发路线
1. V7 主界面与本地音乐库精细还原
2. 播放列表、专辑/歌手/文件夹视图
3. LRC 歌词解析、同步与歌词搜索
4. 10 段均衡器、音效预设与频谱可视化
5. 皮肤系统、横屏布局、锁屏控制
6. 音频格式解码与标签管理

项目为独立 Android 实现，不包含原版 Windows 程序二进制或未授权专有资源。
