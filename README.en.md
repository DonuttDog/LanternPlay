[简体中文](README.md) | English

# LanternPlay

**Watch the videos, music, comics and books on your home PC from your phone, at home or away.**

LanternPlay is a self-hosted media player for people who keep their files in folders. It has three parts: a small Windows service, a Windows player and an Android app.

Pick a few folders on the PC, let the phone find it, enter the pairing code once, and start watching. There is no library to organize, no metadata to download and no account to create. Your folders appear exactly as you arranged them.

<p align="center">
  <img src="docs/images/desktop-home.jpg" width="80%" alt="Home page of the desktop player">
</p>

<details>
<summary>More screenshots</summary>
<p align="center">
  <img src="docs/images/desktop-book.jpg" width="80%" alt="Reading a book on the PC, two pages side by side">
</p>
</details>

## What it does

- **Folders first**: turn any folder into a library. Videos, songs, pictures and books can share a folder. For each library you choose which phones can see it and whether it's available away from home.
- **Video**: resumes where you left off, external subtitles, preview pictures while seeking, press and hold to speed up, picture-in-picture. The PC converts formats the phone can't play.
- **Music**: scrolling lyrics, lyrics on top of the desktop or other apps, background playback and a sleep timer. Music and video share one queue.
- **Pictures and comics**: swipe sideways, right to left, or scroll down one long strip. LanternPlay remembers which picture you were on. The PC converts HEIC, AVIF and TIFF.
- **Books**: TXT, EPUB and DOCX, with automatic encoding and chapter detection, adjustable layout, and read aloud on the phone.
- **Away from home**: a built-in [Tailscale](https://tailscale.com) network, so you don't need to set up your router. Quality drops automatically on slow connections, and you can download to the phone beforehand.
- **Private libraries**: protected by a PIN on the phone and on the PC. While locked, they stay out of Home, notifications and recent items.

The [user guide](docs/en/guide.md) covers everything in detail.

## Install

You need a PC with 64-bit Windows 10 or 11, and a 64-bit phone with Android 8.0 or later. The app also works without a PC, for files stored on the phone.

Download the latest version from [Releases](https://github.com/DonuttDog/LanternPlay/releases/latest):

1. **PC**: run `RemotePlayer-Setup-<version>.exe`. Everything it needs is included, so there's no separate Java or player to install. It asks whether you want FFmpeg (thumbnails and conversion), automatic start, and a firewall rule. It doesn't need administrator rights unless you choose the firewall rule.
   If you'd rather not install anything, download `RemotePlayer-PC-<version>-windows.zip`, extract it and run `RemotePlayerServer.exe`. You'll need to add FFmpeg yourself. The phone app package in that folder is used to update your phone, so keep it.
2. **Phone**: install `RemotePlayer-<version>.apk`.
3. Connect the phone and the PC to the same Wi-Fi, open the app, tap the name of your PC and enter the 6-digit pairing code from the tray menu.

The interface follows the system language: Chinese on Chinese systems, English everywhere else. English is available since version 0.29.0. You can change it in “Settings → Appearance → Language”.

The programs aren't code-signed, so Windows may show a SmartScreen warning the first time.

## Privacy

There are no accounts and no analytics, and your media is never uploaded. The phone and the PC talk to each other directly, and the phone checks the PC's certificate, which it saved when you paired. Other services are contacted only in these cases:

- You turn on the built-in network: signing in and coordination go through Tailscale. When a direct connection isn't possible, Tailscale relays the encrypted data.
- You allow access from the internet: the PC may ask your router to forward a port. If you entered an update address for dynamic DNS, it's contacted too.
- The phone checks for updates while it can't reach the PC: it contacts GitHub.
- You choose a voice marked “online” for read aloud: the text is sent to the company that provides the voice.

Private libraries are only hidden inside the player. The files aren't encrypted.

## Build from source

See [Building](docs/en/building.md) for the tools, the two files you need to generate or download, and the test commands.

| Folder | Contents |
|---|---|
| `server/` | PC service (Go) |
| `android/app/` | Android app (Kotlin, Jetpack Compose, Media3) |
| `android/desktop/` | Desktop player (Compose Desktop, libmpv) |
| `android/shared/`, `android/shared-ui/` | Rules and interface code shared by the phone and the desktop player |
| `android/i18n/` | Interface texts in Chinese and English |
| `android/smoke/`, `smoke.ps1` | Full test run before a release |
| `testdata/` | Test samples shared by all three parts |

## Documentation

- [User guide](docs/en/guide.md)
- [Building](docs/en/building.md) · [Contributing](CONTRIBUTING.en.md) · [Security](SECURITY.en.md)
- In Chinese only: [architecture](docs/架构.md), [translation](docs/翻译.md), [release process](docs/发布流程.md), [roadmap](docs/路线图.md), [changelog](CHANGELOG.md)

## Name

The Chinese name is 留灯, “leaving a light on”. The project used to be called RemotePlayer. Package names, program files and data folders keep the old name, because changing them would break updates.

## License

[GPL-3.0](LICENSE). Third-party code and libraries are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Line breaking, pagination and the page curl for books are ported from [Legado with MD3](https://github.com/HapeLee/legado-with-MD3) and [Legado](https://github.com/gedoor/legado). Software decoding on the phone uses [NextLib](https://github.com/anilbeesetti/nextlib), and the desktop player is built on [mpv](https://mpv.io). The playback gestures were inspired by [Next Player](https://github.com/anilbeesetti/nextplayer) and the lyrics view by [Gramophone](https://github.com/FoedusProgramme/Gramophone). Thank you to all of these projects.
