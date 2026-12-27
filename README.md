<p align="center"><strong>English</strong> · <a href="README.zh-CN.md">简体中文</a></p>

<div align="center">
  <img src="docs/images/app-icon.png" alt="HyperImmersive app icon" width="128" height="128" />
  <h1>HyperImmersive</h1>
  <p><strong>An iOS StandBy-style screen for HyperOS 4, right on your lock screen</strong></p>
  <p>
    <a href="https://github.com/Lewewe/HyperImmersive/releases"><img alt="Download" src="https://img.shields.io/github/v/release/Lewewe/HyperImmersive?include_prereleases&amp;style=flat-square&amp;label=Download&amp;color=f38caf" /></a>
    <a href="https://t.me/HyperMusicCoverEnhanced"><img alt="Official Telegram group" src="https://img.shields.io/badge/Telegram-Official_group-26A5E4?style=flat-square&amp;logo=telegram" /></a>
    <a href="https://t.me/HyperMusicCoverEnhancedChannel"><img alt="Official Telegram channel" src="https://img.shields.io/badge/Telegram-Official_channel-26A5E4?style=flat-square&amp;logo=telegram" /></a>
    <a href="LICENSE"><img alt="License AGPL-3.0" src="https://img.shields.io/badge/License-AGPL--3.0-ffaaa3?style=flat-square" /></a>
    <a href="https://github.com/Lewewe/HyperImmersive">
    <img src="https://img.shields.io/github/stars/Lewewe/HyperImmersive?style=for-the-badge&logo=github&label=Star&color=yellow" alt="Star on GitHub">
    </a>
  </p>
</div>

> [!IMPORTANT]
> You need **[HyperMusicCover-Enhanced](https://github.com/Lewewe/HyperMusicCover-Enhanced)** to use HyperImmersive. It has no settings screen of its own. You change everything from HyperMusicCover-Enhanced, which also supplies the lyrics, the visualizer and the lock screen backdrop. If HyperMusicCover-Enhanced isn't installed, or isn't signed with the same key as HyperImmersive, StandBy won't start.

## Features

| | |
| --- | --- |
| 🌙 **StandBy** | Inspired by iOS StandBy, it comes up over the lock screen when you charge the phone lying horizontally |
| 📟 **Tablets** *(alpha)* | A true landscape StandBy that fills the screen. It never opens by itself: tap the HyperImmersive button HMC-E puts on the lock screen's media player, and the X under the status ring takes you back out |
| 🧩 **Widgets** | Clocks, a calendar and more, arranged in pages and stacks you can edit right on the screen |
| 🎵 **Music page** | See the music you're playing with cover art and playback controls, plus lyrics and a visualizer powered by HMC-E |
| 🖼️ **Artwork background** | The current song's cover, blurred, sits behind everything |
| 🌈 **Moving gradient** | Just like HMC-E, Gradient or Mesh Gradient colors from the cover art drift behind StandBy, adding a sense of vitality |
| ✨ **Xiaomi Immersive Lyrics** | Based on the lyrics mode of the Xiaomi rear screen, with MiSans lyrics and HDR highlight on supported screens |
| 🔋 **Status at a glance** | Battery, Wi-Fi and signal fold into one small glyph, keeping the screen clean |
| 🛌 **Rest & sleep** | Dims when nobody touches it for a while, and can then turn the screen off |
| 🚫 **No system gestures** | LSPosed keeps the system bars and edge swipes from getting in the way |

## Install

**Requires:** rooted HyperOS 4 (Android 15+), LSPosed and HyperMusicCover-Enhanced newer than v1.0.1.

1. In HyperMusicCover-Enhanced, open **Extensions → HyperImmersive → Download**.
2. Tap **Request hook permissions** and enable HyperImmersive in LSPosed with System UI in its scope.
3. Tap **Restart hooks to finish setup**.
4. Open **HyperImmersive** and tap **Grant permissions (root)**.
5. Lock the phone, plug it in and lay it on its side. To see it right away, tap **Preview StandBy** instead. On a tablet, turn on **HyperImmersive button** in HMC-E's **Tablet exclusive** settings and tap it on the lock screen.

There's no launcher icon. Every setting, **Uninstall HyperImmersive** included, is in HyperMusicCover-Enhanced.

## Build

```sh
./gradlew assembleRelease
```

You'll need Android SDK 37. Sign the APK with the key HyperMusicCover-Enhanced uses (`keystore.properties`). With a different key the two apps can't talk to each other, and StandBy won't start. If that file is missing, the build falls back to the debug key.

## Status

Beta. It's been tested on a Xiaomi 17 Pro and, for tablets, a OnePlus Pad 2, so other devices may behave differently.

## Credits

- [Lewewe](https://github.com/Lewewe): development
- [miuix](https://github.com/compose-miuix-ui/miuix): the back and settings icons (Apache-2.0)

Support development: [Ko-fi](https://ko-fi.com/yzc26623) (international) · [Afdian](https://afdian.com/a/yzc26623) (mainland China) · License: [AGPL-3.0](LICENSE)
