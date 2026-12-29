# 千千静听 · 复刻版（Android）

<p align="center">
  <strong>把熟悉的千千静听体验，重新带回 Android。</strong>
</p>

<p align="center">
  <a href="https://github.com/yanglin950915-sketch/QianqianPlayer/releases/latest">下载最新版</a>
  ·
  <a href="https://github.com/yanglin950915-sketch/QianqianPlayer/issues">反馈问题</a>
  ·
  <a href="https://github.com/yanglin950915-sketch/QianqianPlayer/actions">构建记录</a>
</p>

**千千静听 Android** 是一个面向手机和平板重新设计的音乐播放器项目。项目延续千千静听经典的视觉元素与音乐播放体验，并针对 Android 的触控操作、系统媒体控制和移动设备使用习惯进行重新设计与适配。它不是把 Windows 桌面界面简单缩小，而是在保留经典元素的基础上重新组织移动端交互。

> 当前最新正式版：**v1.0.6**  
> 最低系统要求：**Android 8.0（API 26）**

## 最近版本更新

### v1.0.6
- 播放页采用当前歌曲专辑封面的高斯模糊背景与动态封面取色。
- 仅底部导航胶囊和弹窗保留液态玻璃效果，普通内容页面使用清晰界面层次。
- 修正 Android 内部版本号，支持从此前正式版直接覆盖更新。

## 下载与安装

前往 [GitHub Releases 最新版本页面](https://github.com/yanglin950915-sketch/QianqianPlayer/releases/latest)，下载发布附件中的 `app-release.apk` 安装。

- 建议始终从 Releases 页面获取正式版，不要使用 Actions 中的临时 Debug 构建作为日常版本。
- 后续版本使用项目配置的固定签名密钥签名时，可直接覆盖安装更新。
- 如果设备提示安装风险，请确认 APK 来自本项目的 GitHub Releases 页面后再决定是否继续。

## 功能一览

### 播放与界面
- 千千静听经典橙色视觉风格与耳机标识。
- 面向手机触控重新设计的播放页、迷你播放器和底部导航。
- 底部悬浮导航胶囊与弹窗采用液态玻璃风格；播放页使用专辑封面高斯模糊背景与动态封面配色。普通内容页面采用清晰的实体界面层次。
- 专辑封面、歌曲信息、播放进度、播放队列与当前播放状态。
- 随机播放、顺序/循环播放、上一首/下一首及音量控制。
- 动态频谱可视化与多种显示样式。
- 播放页支持在歌曲列表、歌词和音效等内容间切换。

### 本地音乐管理
- 扫描和播放设备中的本地音频。
- 按歌曲、专辑、歌手、文件夹浏览音乐。
- 搜索音乐、管理播放队列与个人歌单。
- 读取本地音频标签及内嵌专辑封面；部分文件的标签编辑能力受 Android 媒体库和文件提供方权限限制。

### 在线曲库与平台音乐
- 集成在线曲库入口及多平台音乐内容。
- 根据平台及账号状态提供搜索、歌单读取、曲目列表和播放地址解析。
- 支持的来源与可用功能以应用内实际显示为准；不同平台的登录状态、接口策略、版权范围和曲目授权可能影响歌单数量及播放可用性。
- 在线曲目能否播放取决于平台返回的有效音源地址及账号权限，并非所有搜索结果都保证可播放。

### 歌词与封面
- 在线歌词搜索、自动匹配与缓存。
- 支持多来源歌词获取；提供逐行同步、高亮显示及逐字歌词展示（取决于歌词文件本身是否包含时间信息）。
- 歌词时间偏移调整与翻译相关设置。
- 对缺少歌词或封面的曲目，可使用应用提供的匹配能力补全信息。
- 支持歌词显示服务；具体显示方式和系统后台限制受 Android 版本影响。

### 音效与播放体验
- Android 系统均衡器及低音增强、虚拟环绕等音效能力（受设备音效实现支持情况影响）。
- 频谱可视化与音效预设。
- 播放淡入淡出等播放体验设置。
- 睡眠定时。
- 耳机或蓝牙音频设备断开时按设置/系统策略处理播放。
- 媒体通知栏与锁屏媒体控制。
- 可配置下载队列、并发数量、仅 Wi-Fi 下载及下载任务恢复；在线资源是否允许下载取决于平台规则和实际音源权限。

## 平台与内容可用性说明

在线音乐平台的接口、登录验证、曲库数据和播放授权可能随平台策略变化。登录成功不代表每首歌曲都拥有可播放或可下载的授权；部分曲目可能因版权、地区、会员等级、账号状态、接口变更或网络环境而无法使用。

请仅使用自己有权访问和使用的账号及内容，并遵守各平台服务条款、版权规定和当地法律。项目不承诺绕过会员限制、DRM 或平台访问控制。

## 隐私与凭据

- 平台登录凭据在本地保存时使用 Android Keystore 提供的加密能力保护。
- 请勿将账号密码、Cookie、签名密钥或其他私人凭据提交到 GitHub Issue、日志或公开仓库。
- 歌词翻译等需要外部服务的功能，应由用户自行配置服务地址；提交内容前请先了解所使用服务的隐私政策。

## 技术栈

- Kotlin
- Jetpack Compose / Material 3
- AndroidX Media3（ExoPlayer、MediaSession）
- Kotlin Coroutines
- Android MediaStore
- Android Audio Effects
- Android Keystore

最低支持 Android 8.0（API 26）。项目使用 Java 17 / Kotlin JVM 17 工具链构建。

## 本地构建

确保已安装 Android SDK、JDK 17，并接受 Android SDK License。

```bash
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

Debug APK 输出位置：

```
app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions 与签名

仓库配置了 GitHub Actions，用于运行单元测试、构建 APK 并上传构建产物。

如需由 CI 构建可覆盖安装的签名 APK，请在仓库 **Settings → Secrets and variables → Actions** 中配置以下 Secrets：

| Secret | 说明 |
| --- | --- |
| `QIANQIAN_KEYSTORE_BASE64` | JKS/PKCS12 签名文件的 Base64 内容 |
| `QIANQIAN_STORE_PASSWORD` | keystore 密码 |
| `QIANQIAN_KEY_ALIAS` | 密钥别名 |
| `QIANQIAN_KEY_PASSWORD` | 密钥密码 |

配置完成后，CI 可使用同一签名密钥构建 Debug 与 Release APK。**请妥善备份签名文件及密码**：如果丢失或更换签名密钥，已安装版本可能无法直接覆盖更新。绝不要把 keystore 文件或密码提交到仓库。

## 问题反馈与参与

遇到闪退、播放失败、歌单读取异常或界面问题时，请前往 [Issues](https://github.com/yanglin950915-sketch/QianqianPlayer/issues) 提交反馈。建议附上：

1. 应用版本号与 Android 系统版本；
2. 问题出现的页面及操作步骤；
3. 必要的错误提示或脱敏后的日志；
4. 在线平台问题请注明平台名称及相关曲目/歌单信息。

提交前请删除 Cookie、账号标识、手机号、个人文件路径等隐私内容。

## 项目声明

本项目是独立开发的 Android 音乐播放器，旨在延续千千静听经典的交互与视觉风格，并结合现代 Android 使用习惯持续改进。项目名称及相关历史产品元素仅用于说明设计来源；本项目不代表原软件权利方，也不包含原版 Windows 程序二进制文件或未经授权的专有资源。
