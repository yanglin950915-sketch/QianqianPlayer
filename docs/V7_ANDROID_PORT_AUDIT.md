# V7 → Android 移植现状审计

审计基准：v7-full-port-overlay-fixed 分支，提交 f174935109e1b853339a1cee685c8261161ebcee（2026-12-25）。参考 Sonic853/TTPlayer README 与 docs/MAJOR_FEATURE_RECOVERY.md。按 Android 仓库实际源码核验；“存在接口/类”不等于完整功能，“构建通过”不等于设备端行为已验证。

## 已移植且有 Android 实际实现
| 功能 | 当前实现与边界 |
|---|---|
| 本地音乐库 | MediaStore 扫描，歌曲/专辑/歌手/文件夹分类；尚未达到 V7 独立媒体库数据库和完整元数据事务 |
| 基础播放 | Media3 ExoPlayer、MediaSessionService、后台播放、媒体通知、播放队列、随机/循环、音频焦点；使用 Android 音频栈 |
| 歌词 | LRC、增强逐字 LRC、LRCLIB/网易云/酷狗/AMLL 检索、缓存、自动匹配、手动编辑/导出、偏移与翻译 |
| 歌词显示 | Android 歌词页、通知栏/悬浮歌词入口；不是原版 TOM/RichEdit 桌面歌词窗口 |
| 音效 | Android Equalizer、BassBoost、Virtualizer、Preamp、预设和设置持久化；不是 Winamp DSP 插件链 |
| ReplayGain | 读取 MP3 ID3、FLAC Vorbis、APEv2 标签并进行增益/削波保护；尚无完整扫描/写入工作流 |
| 可视化 | Android Visualizer FFT/波形；尚无 Dream、Scope、封面可视化和全屏状态机 |
| 播放列表 | 本地列表、收藏、创建/重命名/删除、批量移除、JSON 备份恢复；尚未见完整 M3U8 工作流/CUE 子曲目 |
| 在线曲库 | 有网易云/B站/QQ 适配代码和平台凭证模块；不能仅凭代码存在认定授权、歌单和播放均可用 |
| 下载 | 下载队列、并发设置、暂停/继续/取消/重试；各来源仍受授权和可下载性限制 |
| 封面 | 本地/网络封面查询与媒体会话封面发布；匹配质量需设备实测 |
| 皮肤基础 | 解析 .skn ZIP、Skin.xml 窗口/控件坐标与图片资源；预览、部分配色及显示状态读取 |

**皮肤关键缺口：当前没有让完整原版窗口控件树接管实际播放器 UI。** V7SkinWindowPreview 只在皮肤管理预览中使用；ClassicHome 实际消费的是部分主题颜色/显示状态。因此目前不能称为完整 V7 皮肤引擎。

## 不需要照搬的 Windows 专属功能
| Windows 功能 | Android 等价处理 |
|---|---|
| waveOut、DirectSound、KS、ASIO 和 Windows 设备枚举 | 不移植原实现；由 Media3/Android 音频栈承担 |
| Windows SMTC、任务栏缩略图控制 | 不移植原实现；MediaSession、媒体通知和锁屏卡片替代 |
| HWND、WTL/MFC、Win32 消息循环/窗口重挂接 | Compose、Activity/Service 生命周期替代 |
| 注册表、EXE 本地 DLL、单实例事件、WM_COPYDATA | Preferences/DataStore、Intent、Android 组件替代 |
| Windows 安装器、EXE 更新器、文件关联注册 | APK 安装更新、SAF/媒体权限替代 |
| 右键菜单、任务栏、桌面窗口、多显示器窗口位置 | Android 长按菜单、系统窗口和多窗口适配 |
| CD-DA 抓轨、CDA 转换源 | 不作为首版目标；手机通常没有可直接访问的光驱 |
| Discord Rich Presence、MSN、旧 FreeDB/推荐/旧缓存服务 | 不作为首版目标；外部服务可替换或已退役 |
| 私有 AddIn DLL ABI、x86 IStream/PCM 缓冲接口 | 不移植 ABI；需要时定义 Android/Kotlin 插件接口 |

## 有用户价值、需要移植但尚未完成
| 优先级 | 功能 | 核验结果 |
|---|---|---|
| P0 | CUE 解析、INDEX 01 分轨、单张无损专辑按曲目播放 | 当前未发现 CUE 解析/分轨实现或测试 |
| P0 | 原版 V7 皮肤实际驱动主播放窗口、控件状态/贴图/交互 | 当前仅导入/预览/配色，未接管实际 UI |
| P0 | 在线源账号授权、歌单与播放链路稳定性 | 有适配代码，需逐源实测；未授权不能标为已接通 |
| P1 | ID3v1/v2、APEv2、FLAC 标签与封面编辑 | 当前只有 ReplayGain 读取，不是标签编辑器 |
| P1 | M3U/M3U8 播放列表导入导出 | 当前应用备份主要是 JSON |
| P1 | 歌词窗口等价操作、迷你布局、逐行拖动定位 | 有歌词页/悬浮/通知栏，但不是完整 V7 窗口能力 |
| P1 | 淡入淡出、切歌边界、音频恢复等稳定性回归 | 有部分设置/逻辑，缺完整测试矩阵 |
| P2 | Dream/Scope/封面可视化及全屏歌词 | 当前主要是 FFT/波形 |
| P2 | 常见格式扩展、转码/编码 | Media3 格式覆盖有限，未见 V7 编码器链 |
| P2 | 文件属性、批量标签/封面、ReplayGain 扫描 | 未见完整工作流 |

## 首版成品验收范围
1. 本地音乐稳定扫描、播放、切歌、队列、收藏/歌单、后台通知和上次播放恢复。
2. 常见格式播放、CUE 分轨和无损专辑曲目定位。
3. 多源歌词、逐句/逐字同步、手动编辑与偏移。
4. EQ/音效、ReplayGain 读取、封面和至少一种稳定可视化。
5. 原版 V7 皮肤真正映射到主播放界面，而非只展示预览或改配色。
6. M3U8 导入导出、常用标签编辑。
7. 无网络/无授权时本地播放完整可用；在线源失败不得影响本地播放。

暂缓 Windows 专属接口、CD 抓轨、Discord/旧服务、全部 Winamp DSP 插件兼容和所有历史可视化逐像素复刻。

## 验证声明
- 当前分支最新可见 GitHub Actions #442 成功，包含测试和 APK 构建；仅证明 CI 环境编译/测试通过。
- 本报告列出的全部 P0/P1 功能尚未完成设备端验收。
- 移植分支与 main 分叉、尚未合并；发布前必须完成回归并确认签名配置。
