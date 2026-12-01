# HarnessMusic for iOS

HarnessMusic 的 iOS 版本，SwiftUI 重写，与 Android 版共用同一套网易云公开接口。

## 能跑在哪

| 场景 | 需要什么 |
|---|---|
| Xcode 直接运行（模拟器 / 真机） | macOS + Xcode 15 以上，真机需要登录 Apple ID 配置签名 |
| 自己打未签名 IPA 再自签安装 | macOS + Xcode（`Scripts/build-ipa.sh`），或 GitHub Actions（`.github/workflows/ios.yml`） |
| 直接安装 IPA | iPhone 需自签（AltStore / Sideloadly / TrollStore）或用付费开发者账号签名 |

> **iOS 无法像 Android 那样给出一个「直接双击安装」的 APK。**
> Apple 要求所有 App 用开发者证书签名，证书必须绑定你的 Apple ID / 开发者账号。
> 本项目提供完整可编译工程 + 一键出未签名 IPA 的脚本，签名那一步需要你自己的账号。

## 功能

- 搜索歌曲（网易云公开搜索接口），列表带封面 / 时长 / 收藏
- 播放：AVPlayer + `AVAudioSession.playback`，支持后台播放、锁屏控制、耳机线控
- 播放页：旋转唱片式封面、逐行滚动歌词、进度拖动、上一首 / 下一首
- 迷你播放条常驻底部，点开全屏播放页
- 播放队列：点击切歌、左滑删除、拖动排序（`EditMode`）
- 收藏：本地持久化（UserDefaults）
- 深色沉浸 UI，主题红 `#EC4141` 与 Android 版一致

## 目录结构

```
ios/
├── HarnessMusic.xcodeproj/       Xcode 工程
├── HarnessMusic/
│   ├── HarnessMusicApp.swift     入口
│   ├── Info.plist                后台音频等配置
│   ├── Assets.xcassets/          AppIcon（1024×1024）
│   ├── Models/Song.swift         歌曲 / 歌词模型
│   ├── API/NeteaseAPI.swift      接口封装 + LRC 解析
│   ├── Player/
│   │   ├── PlaybackManager.swift 播放器 / 队列 / 锁屏
│   │   └── FavoritesStore.swift  收藏
│   └── Views/
│       ├── RootView.swift        TabView + 迷你条
│       ├── HomeView.swift        搜索
│       ├── PlayerView.swift      播放页
│       ├── MiniPlayerBar.swift   迷你条
│       ├── QueueView.swift       播放队列
│       └── FavoritesView.swift   收藏
└── Scripts/build-ipa.sh          一键构建未签名 IPA
```

## 用 Xcode 跑

```bash
open ios/HarnessMusic.xcodeproj
```

选中 HarnessMusic target → Signing & Capabilities → 勾选 `Automatically manage signing`，
Team 选你自己的 Apple ID（免费账号也行，7 天有效期）→ 选设备 → Run。

免费账号的限制：App 只能用 7 天，到期需重新签名；不能上架 App Store。

## 打未签名 IPA

```bash
cd ios
./Scripts/build-ipa.sh            # 产物在 build/HarnessMusic-unsigned.ipa
```

脚本做的事：`xcodebuild archive`（`CODE_SIGNING_ALLOWED=NO`）→ 把 `.app` 塞进 `Payload/` → `zip` 成 ipa。
得到的 IPA 用 AltStore / Sideloadly 等工具自签后即可安装。

## 用 GitHub Actions 出 IPA

`ios/ci/ios.yml` 是一份现成的 workflow 模板。复制到仓库的 `.github/workflows/ios.yml` 后，
推 tag 或在 Actions 页面手动触发，会在 macOS runner 上构建并上传 `HarnessMusic-unsigned.ipa` 作为 artifact
（未签名，仍需自签）。

> 之所以放在 `ios/ci/` 而不是直接放 `.github/workflows/`：推送用的 token 只有 `repo` scope，
> 没有 `workflow` scope，写 `.github/workflows/` 下的文件会被 GitHub 拒绝（404）。

## 与 Android 版的差异

- 音源：iOS 版只用网易云公开接口（`music.163.com/song/media/outer/url`，免费曲目可播）；
  Android 版的聚合多源引擎（星海 / 溯音 / 长青 / 念心 / 汽水）未移植
- 登录：iOS 版暂不做三平台扫码登录，只读公开数据
- 本地音乐：iOS 版暂不读系统媒体库
- 下载 / 缓存：iOS 版暂未实现

## 免责声明

本项目仅供学习与个人使用，所有音乐版权归各平台与版权方所有。请勿用于商业用途。

## License

未指定。
