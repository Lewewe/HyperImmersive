<p align="center"><a href="README.md">English</a> · <strong>简体中文</strong></p>

<div align="center">
  <img src="docs/images/app-icon.png" alt="HyperImmersive 应用图标" width="128" height="128" />
  <h1>HyperImmersive</h1>
  <p><strong>在 HyperOS 4 锁屏上体验 iOS StandBy 风格的待机界面</strong></p>
  <p>
    <a href="https://github.com/Lewewe/HyperImmersive/releases"><img alt="下载" src="https://img.shields.io/github/v/release/Lewewe/HyperImmersive?include_prereleases&amp;style=flat-square&amp;label=Download&amp;color=f38caf" /></a>
    <a href="https://t.me/HyperMusicCoverEnhanced"><img alt="官方 Telegram 群组" src="https://img.shields.io/badge/Telegram-Official_group-26A5E4?style=flat-square&amp;logo=telegram" /></a>
    <a href="https://t.me/HyperMusicCoverEnhancedChannel"><img alt="官方 Telegram 频道" src="https://img.shields.io/badge/Telegram-Official_channel-26A5E4?style=flat-square&amp;logo=telegram" /></a>
    <a href="LICENSE"><img alt="AGPL-3.0 许可证" src="https://img.shields.io/badge/License-AGPL--3.0-ffaaa3?style=flat-square" /></a>
    <a href="https://github.com/Lewewe/HyperImmersive">
    <img src="https://img.shields.io/github/stars/Lewewe/HyperImmersive?style=for-the-badge&logo=github&label=Star&color=yellow" alt="在 GitHub 上 Star">
    </a>
  </p>
</div>

> [!IMPORTANT]
> 使用 HyperImmersive 必须先安装 **[HyperMusicCover-Enhanced](https://github.com/Lewewe/HyperMusicCover-Enhanced)**。它没有自己的设置界面，所有设置都在 HyperMusicCover-Enhanced 里调整，歌词、可视化和锁屏背景也由它提供。如果没装 HyperMusicCover-Enhanced，或者两者签名密钥不同，StandBy 就不会启动。

## 功能

| | |
| --- | --- |
| 🌙 **StandBy** | 灵感来自 iOS 待机显示，手机横放充电时出现在锁屏之上 |
| 📟 **平板** *（Alpha）* | 真正的横屏待机显示，铺满整个屏幕。它不会自动打开：点 HMC-E 放在锁屏媒体播放器上的 HyperImmersive 按钮进入，状态圆环下方的 X 可以退出 |
| 🧩 **小组件** | 时钟、日历等，按页面和堆叠排列，直接在屏幕上编辑 |
| 🎵 **音乐页** | 封面和播放控制，让你看到正在播放的音乐，还有由 HMC-E 提供的歌词与可视化 |
| 🖼️ **封面背景** | 当前歌曲的封面模糊后铺在背后 |
| 🌈 **流动渐变** | 和 HMC-E 一样，从封面提取的渐变或网格渐变色彩在待机显示背后缓缓流动，增添一份活力 |
| ✨ **小米沉浸歌词** | 参考小米背屏的歌词模式，MiSans 歌词，支持的屏幕上还有 HDR 高光 |
| 🔋 **状态一览** | 电量、Wi-Fi 和信号收进一个小图标，画面更简洁 |
| 🛌 **休息与息屏** | 一段时间没人碰就会变暗，之后还能关闭屏幕 |
| 🚫 **屏蔽系统手势** | 借助 LSPosed，系统栏和边缘手势不会来打扰 |

## 安装

**需要：** 已 root 的 HyperOS 4（Android 15+）、LSPosed，以及高于 v1.0.1 的 HyperMusicCover-Enhanced。

1. 在 HyperMusicCover-Enhanced 中打开 **Extensions → HyperImmersive → Download**。
2. 点击 **Request hook permissions**，在 LSPosed 中启用 HyperImmersive，作用域包含系统界面。
3. 点击 **Restart hooks to finish setup**。
4. 打开 **HyperImmersive**，点击 **Grant permissions (root)**。
5. 锁屏后插上充电器，把手机横放。想马上看效果，也可以点击 **Preview StandBy**。平板上请在 HMC-E 的 **平板专属** 设置里打开 **HyperImmersive 按钮**，然后在锁屏上点它。

应用没有桌面图标。所有设置都在 HyperMusicCover-Enhanced 里，**Uninstall HyperImmersive** 也在那儿。

## 构建

```sh
./gradlew assembleRelease
```

需要 Android SDK 37。APK 要用 HyperMusicCover-Enhanced 的密钥签名（`keystore.properties`）。密钥不同的话，两个应用之间无法通信，StandBy 也不会启动。缺少这个文件时，构建会改用调试密钥。

## 状态

Beta 阶段。目前在小米 17 Pro 上测试过，平板部分在 OnePlus Pad 2 上测试过，其他设备可能会有差异。

## 致谢

- [Lewewe](https://github.com/Lewewe)：开发
- [miuix](https://github.com/compose-miuix-ui/miuix)：返回和设置图标（Apache-2.0）

支持开发：[Ko-fi](https://ko-fi.com/yzc26623)（国际）· [爱发电](https://afdian.com/a/yzc26623)（中国大陆）· 许可证：[AGPL-3.0](LICENSE)
