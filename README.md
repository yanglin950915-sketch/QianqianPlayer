# 千千静听 Android

独立 Android 音乐播放器，目标是还原经典千千静听 V7 的播放体验与操作习惯。

## 已实现的基础功能
- Kotlin + Jetpack Compose
- Media3 ExoPlayer / MediaSession 后台播放
- MediaStore 本地音乐扫描、歌曲/专辑/歌手/文件夹分类
- 播放队列、上一首/下一首、随机播放、循环模式
- LRC 解析、在线歌词搜索与自动匹配（LRCLIB）；新增手机全屏同步歌词视图
- 全局液态玻璃弹窗与下拉菜单，Android 12+ 请求系统背景模糊，低版本使用半透明玻璃降级；导入 V7 皮肤窗口也使用玻璃外层
- M3U 导入支持相对路径、Windows 路径和 SAF URI 的安全匹配，重名歌曲不再随意选取
- Android MediaStore 标签编辑扩展至专辑艺术家、作曲、年份、音轨号与碟号（可写字段受系统媒体库支持范围限制）
- 在线歌词缓存、自动匹配、按曲目切换本地/LRCLIB 来源、逐句高亮、增强 LRC 逐字高亮
- 翻译服务地址与目标语言设置持久化、逐曲保存翻译结果
- 歌词手动时间校准、可配置 LibreTranslate 兼容翻译服务
- Android Equalizer / BassBoost / Virtualizer 音效、预设、频谱可视化、ReplayGain（MP3 ID3 / FLAC Vorbis / APEv2）标签读取、Android 解码器 RMS/峰值扫描与削波保护
- V7 风格扩展播放面板、千千静听橙色耳机波形启动图标
- 睡眠定时（15/30/45/60/90 分钟，重启后恢复倒计时）、耳机/蓝牙音频设备断开自动暂停
- 音频焦点管理，接收其他音频应用抢占时按 Android 系统策略处理
- Provider Adapter 接口、跨来源统一队列模型（来源 ID 与曲目 ID 组合去重）
- GitHub Actions 自动运行单元测试并构建 Debug APK

## 在线歌词
当前内置 LRCLIB 作为歌词来源。歌词翻译不会在后台静默上传内容；需要用户明确配置 HTTPS 的 LibreTranslate 兼容服务地址。普通纯文本歌词没有可靠时间戳，不会被当作精准同步歌词。

## 第三方平台与在线曲库接入边界
账号中心与在线音乐源采用 Provider/Adapter 架构。网易云音乐、哔哩哔哩等平台的真实登录、歌单读取和曲目播放，需要相应平台审核通过的开发者应用、授权范围、回调配置，以及安全的服务端凭证交换。应用不内置或伪造第三方 Cookie，不把平台密码写入本地，也不使用未经授权的接口绕过会员或 DRM。
- 哔哩哔哩开放平台：<https://open.bilibili.com/doc>
- 网易云音乐开发者/技术合作联系：<https://app.wyyunmusic.com/contact.html>

在取得平台应用凭证与服务端授权适配之前，第三方账号状态会显示为未授权；不能将其视为已接通的在线音乐源。

## 构建与稳定签名
`gradle :app:assembleDebug`

CI 默认构建 Debug APK。为确保后续 APK 可以覆盖安装，需在 GitHub 仓库 Settings → Secrets and variables → Actions 中配置以下四个 Actions secrets：
- `QIANQIAN_KEYSTORE_BASE64`：你自己的 JKS/PKCS12 签名文件进行 Base64 编码后的完整内容
- `QIANQIAN_STORE_PASSWORD`：keystore 密码
- `QIANQIAN_KEY_ALIAS`：密钥别名
- `QIANQIAN_KEY_PASSWORD`：密钥密码

配置后，CI 会使用同一密钥签署 Debug 与 Release APK，并额外上传 `QianqianPlayer-release-signed`。请妥善备份 keystore；丢失后无法继续为已安装版本签署兼容更新。不要将 keystore 或密码提交到仓库。由于此前 CI Debug 构建使用临时 runner 密钥，切换到固定密钥时需要先卸载旧版一次；之后安装同一固定密钥签署的版本即可覆盖更新。

## 版权
项目为独立 Android 实现，不包含原版 Windows 程序二进制或未授权专有资源。
