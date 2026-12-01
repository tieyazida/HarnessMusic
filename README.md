# HarnessMusic

一款 Android 本地音乐播放器 / 在线音乐聚合客户端，纯 Java + AndroidX 实现。
深色沉浸式 UI：黑胶唱片播放页、逐行滚动歌词、可拖拽歌单滚动条、底部迷你播放条。

> 项目原名 ClaudeMusic，应用显示名为 **HarnessMusic**。

## 截图

| 发现 / 首页 | 歌单详情 | 扫码登录 | 我的 |
| --- | --- | --- | --- |
| ![home](docs/screenshots/home.png) | ![playlist](docs/screenshots/playlist.png) | ![login](docs/screenshots/login.png) | ![mine](docs/screenshots/mine.png) |

## 功能

### 播放
- 基于 `MediaPlayer` + 前台 `PlaybackService`，带 `MediaSession`（锁屏 / 蓝牙 / 耳机按键控制）与媒体通知栏。
- 播放模式：顺序、单曲循环、列表循环、随机。
- 黑胶唱片播放页：唱片旋转、封面模糊背景、上下滑切歌（`PagerSnapHelper`）。
- 逐行高亮歌词，支持「原文 + 翻译」双 LRC 合并，自动居中滚动。
- 底部迷你播放条（圆角胶囊），支持左右滑动切歌。
- 播放队列 / 历史记录底部弹窗，支持删除与拖动排序。
- 桌面歌词开关、边到边（Edge-to-Edge）沉浸式布局。

### 音乐源
- **聚合音源引擎**（`MusicSourceEngine`）：星海 → 溯音（按平台）→ 长青 SVIP → 念心 SVIP 多链路自动回退。
  单平台连续失败会进入 180 秒冷却，避免每首歌都卡在死源上白等。
- 平台官方接口：
  - **酷狗**：搜索一次带回 128 / 320 / 无损三档 hash 与体积，母带档再走 `song_search_v2` 对齐 `ResFileHash`；直链走 `trackercdn`。
  - **酷我**：`search.kuwo.cn` 搜索 + `mobi.kuwo.cn` 取直链，查询串用酷我自有的 DES 变体加密（见 `KuwoDes`，含金标测试向量）。
  - **QQ 音乐**：`musicu.fcg` 网关取 vkey，设备指纹 / 签名走 `QQMusicApi`。
- 搜索联想、热门搜索、搜索历史。
- 跨源歌词匹配（`LyricMatch`）：歌名归一化 + 歌手拆分比对 + 时长校验，避免「同名不同曲」。

### 登录
- 扫码登录：网易云（unikey 轮询）、QQ 音乐、酷狗（含设备注册换 `dfid`）。
- QQ 音乐额外支持手机号验证码登录与 QQ 网页授权登录（`QQWebLoginActivity`）。
- Cookie 仅保存在本机 `SharedPreferences`，不上传任何服务器。

### 曲库与文件
- 收藏、最近播放、自建歌单、歌单导入（支持从其它平台歌单链接导入）。
- 本地音乐扫描（`READ_MEDIA_AUDIO`）。
- 下载：音频写入系统音乐库 `Music/ClaudeMusic`，歌曲记录保存 `content://` URI，之后播放完全离线。
- 缓存管理：设置抽屉里的缓存总览 + 详细清理（逐张图片 / 逐首音频选择删除）。

## 技术栈

| 项 | 版本 |
| --- | --- |
| 语言 | Java 11 |
| minSdk / targetSdk | 34 / 37 |
| AGP | 9.4.0 |
| 依赖 | AndroidX AppCompat、Material、ConstraintLayout、Navigation、RecyclerView、ZXing（二维码） |
| 构建 | Gradle（Kotlin DSL + Version Catalog `gradle/libs.versions.toml`） |

无第三方网络库：HTTP 走 `HttpURLConnection` 轻量封装（`api/HttpClient.java`），
图片加载为自实现的 `util/ImageLoader.java`（带内存 + 磁盘缓存）。

## 项目结构

```
app/src/main/java/com/tieyazida/claudemusic/
├── MainActivity.java            # 主框架：发现 / 播客 / 我的 三个 Tab
├── SplashActivity.java          # 黑色全屏启动页
├── HomeFragment.java            # 发现页：轮播 + 推荐歌曲
├── PodcastFragment.java         # 播客页（占位）
├── MineFragment.java            # 我的：头像、快捷入口、自建歌单
├── PlayerActivity.java          # 黑胶播放页 + 歌词
├── SearchActivity.java          # 搜索 + 联想 + 历史
├── SongListActivity.java        # 歌单 / 列表详情
├── LoginActivity.java           # 三平台扫码 / 验证码登录
├── QQWebLoginActivity.java      # QQ 网页授权登录
├── CacheDetailActivity.java     # 缓存详细清理
├── PlaybackService.java         # 前台播放服务 + MediaSession
├── MiniPlayerBar.java           # 迷你播放条
├── PlaylistSheet.java           # 播放队列弹窗
├── PlaylistScrollBar.java       # 自绘可拖拽滚动条
├── SettingsDrawer.java          # 设置抽屉
├── api/                         # 各平台接口、聚合音源、歌词解析、登录
├── model/                       # Song / SearchResult / LyricLine / ...
├── player/                      # PlayerManager / LibraryStore / AccountStore
├── util/                        # 缓存、图片、下载、二维码、工具
└── adapter/                     # RecyclerView 适配器
```

## 下载

最新版 APK 见 [Releases](https://github.com/tieyazida/HarnessMusic/releases/latest)：

| 版本 | 大小 | 要求 |
| --- | --- | --- |
| [v1.7](https://github.com/tieyazida/HarnessMusic/releases/download/v1.7/HarnessMusic-v1.7.apk) | 5.6 MB | Android 14 (API 34) 及以上 |

> v1.7 使用项目当前 release 密钥签名。早期版本（v1.6 及以前）由另一把密钥签名，
> 从旧版本升级到 v1.7 需要先卸载旧版本再安装（数据会丢失，请先在设置里备份歌单）。

## 构建

```bash
# 1. 在 local.properties 里写入 SDK 路径
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# 2. 构建
./gradlew :app:assembleDebug        # 产物 app/build/outputs/apk/debug/
./gradlew :app:assembleRelease      # 已开启 R8 优化

# 3. 单元测试
./gradlew :app:testDebugUnitTest
```

> `local.properties`、`*.jks` / `*.keystore` 已在 `.gitignore` 中排除，不会被提交。

## 说明

- 本项目仅用于学习 Android 开发与网络协议分析，所有音乐版权归各平台与版权方所有。
- 各平台接口均为非公开接口，随时可能变更或失效；请勿用于商业用途。
- 部分音源（星海 / 溯音 / 长青 / 念心 / 汽水）为第三方聚合服务，其可用性不由本项目保证。

## License

未指定。如需开源协议请自行补充。
