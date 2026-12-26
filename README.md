# 留灯 LanternPlay

**把家里电脑上的视频、音乐、漫画和小说，放到手机上看。在外面也能连回来。**

LanternPlay is a self-hosted media player for people who keep their files in folders: a small Windows server, a Windows player, and an Android app that streams videos, music, comics and novels from your home PC. The app and the documentation are in Chinese. Issues and pull requests in English are welcome.

电脑上选几个文件夹，手机扫到电脑、输一次配对码就能看。不用整理片库，不用刮削，不用账号，文件夹怎么放就怎么显示。

<p align="center">
  <img src="docs/images/电脑-首页.jpg" width="68%" alt="电脑播放器首页">
  <img src="docs/images/手机-首页.jpg" width="21%" alt="手机首页">
</p>

<details>
<summary>更多截图</summary>
<p align="center">
  <img src="docs/images/电脑-看小说.jpg" width="68%" alt="电脑上看小说，两页并排">
  <img src="docs/images/手机-文件夹.jpg" width="21%" alt="手机上的文件夹页">
</p>
</details>

## 能做什么

- **按文件夹管理**：任选文件夹建媒体库，视频、歌曲、图片、小说可以混放；每个库单独设置给哪些手机看、在外面能不能看。
- **视频**：续播、外挂字幕、进度预览图、按住倍速、小窗；手机放不了的格式由电脑转码。
- **音乐**：滚动歌词、桌面歌词、后台播放、睡眠定时，和视频共用一个播放队列。
- **图片和漫画**：左右翻、从右往左翻、竖向连续三种方式，记住看到第几张；HEIC、AVIF、TIFF 由电脑转换。
- **小说**：TXT、EPUB、DOCX，自动识别编码和章节，排版可调，手机上能听书。
- **在外面看**：内置 [Tailscale](https://tailscale.com) 组网，不用设路由器；网慢时自动降画质，也能提前下载到手机。
- **私密库**：手机和电脑各设密码，锁上后不出现在首页、通知和最近播放里。

完整说明见 [使用教程](docs/使用教程.md)。

## 安装

需要一台 Windows 10 / 11（64 位）电脑，和一部 Android 8.0 以上的 64 位手机。手机也可以单独用，只看手机里的文件。

在 [Releases](https://github.com/DonuttDog/LanternPlay/releases/latest) 下载最新版（那里还是空的，就是第一版还没发布，只能先[自己编译](docs/构建.md)）：

1. **电脑**：下载 `RemotePlayer-Setup-<版本>.exe`，双击安装。需要的东西都在里面，不用另外装 Java 或播放器；FFmpeg（缩略图和转码）、开机自启、防火墙放行都会问你要不要。不需要管理员权限，只有勾了防火墙放行才会要求确认。
   不想安装的，可以下载 `RemotePlayer-PC-<版本>-windows.zip`，解压后双击 `RemotePlayerServer.exe`，FFmpeg 要自己放。里面也有手机的安装包，更新手机用的，别删。
2. **手机**：安装 `RemotePlayer-<版本>.apk`。
3. 手机和电脑连同一个 Wi-Fi，打开 App，点电脑的名字，输入电脑托盘菜单里的 6 位配对码。

程序没有代码签名，Windows 第一次运行时可能弹出 SmartScreen 提示。

## 隐私

没有账号，没有统计，不上传媒体内容。手机和电脑直接通信，手机会核对配对时记下的电脑证书。下面这些时候会连别的服务：

- 打开内置组网：登录和协调经过 Tailscale，直连不了时由它中转加密后的数据。
- 打开外网访问：可能向路由器申请端口映射；填了动态域名的更新地址时会访问它。
- 手机检查更新时连不上电脑：访问 GitHub。
- 听书时选了标着「联网」的声音：文字会发给提供这个声音的公司。

「私密库」只是在播放器里隐藏，文件没有加密。

## 从源码构建

环境准备、两个要自己生成或下载的文件、测试命令，见 [构建](docs/构建.md)。

| 目录 | 内容 |
|---|---|
| `server/` | 电脑服务（Go） |
| `android/app/` | 安卓 App（Kotlin、Jetpack Compose、Media3） |
| `android/desktop/` | 电脑播放器（Compose Desktop、libmpv） |
| `android/shared/`、`android/shared-ui/` | 手机和电脑播放器共用的规则和界面代码 |
| `android/smoke/`、`smoke.ps1` | 发版前的完整测试 |
| `testdata/` | 三端共用的测试样例 |

代码怎么分块、为什么这样分，见 [架构](docs/架构.md)。

## 文档

- [使用教程](docs/使用教程.md)
- [构建](docs/构建.md) · [架构](docs/架构.md) · [发布流程](docs/发布流程.md)
- [路线图](docs/路线图.md) · [更新日志](CHANGELOG.md)
- [参与开发](CONTRIBUTING.md) · [安全问题](SECURITY.md)

## 名字

「留灯」的英文名是 LanternPlay，以前叫 RemotePlayer。包名、程序文件名和数据文件夹沿用旧名，改了就不能升级。

## 许可证

[GPL-3.0](LICENSE)。用到的第三方代码和库见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

小说的断行、分页和仿真翻页移植自 [Legado with MD3](https://github.com/HapeLee/legado-with-MD3) 和 [Legado](https://github.com/gedoor/legado)，手机的软解用 [NextLib](https://github.com/anilbeesetti/nextlib)，电脑播放器的内核是 [mpv](https://mpv.io)。播放手势参考了 [Next Player](https://github.com/anilbeesetti/nextplayer)，歌词显示参考了 [Gramophone](https://github.com/FoedusProgramme/Gramophone)。感谢这些项目。
