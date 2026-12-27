# 第三方代码和库

留灯以 [GPL-3.0](LICENSE) 发布。下面是仓库里移植来的代码，和发布包里带的库。许可证全文附在最后；GPL-3.0 见 [LICENSE](LICENSE)，Apache-2.0 见 <https://www.apache.org/licenses/LICENSE-2.0>。手机 App 里在「设置 → 关于 → 开源组件」也能看到这份声明和许可证全文，电脑版在安装目录的 `licenses` 文件夹。

库的版本以 `server/go.mod` 和 `android/gradle/libs.versions.toml` 为准。

## 移植进仓库的代码

| 来源 | 许可证 | 用在哪 |
|---|---|---|
| [Legado with MD3](https://github.com/HapeLee/legado-with-MD3)，源自 [Legado](https://github.com/gedoor/legado) | GPL-3.0 | `android/shared/reading`：`ChineseLineBreaker.kt`（断行）、`PageLayout.kt`（分页算法）、`PageCurl.kt`（仿真翻页的几何）、`TocRules.kt` 和 `toc-rules.json`（默认章节规则）；`android/app`：`Curl.kt` 里的裁剪路径和阴影 |
| [ICU](https://github.com/unicode-org/icu) | Unicode-3.0 | `android/shared/reading`：`TextEncoding.kt` 里 GB18030、Big5 的打分方法和常用字表 |
| [Gradle Wrapper](https://github.com/gradle/gradle) | Apache-2.0 | `android/gradlew`、`gradlew.bat`、`gradle/wrapper` |

移植的文件开头写了具体来自哪个提交、改了什么。

播放手势参考了 [Next Player](https://github.com/anilbeesetti/nextplayer)（GPL-3.0），歌词显示参考了 [Gramophone](https://github.com/FoedusProgramme/Gramophone)（GPL-3.0）。

## 手机 App

| 库 | 许可证 |
|---|---|
| [NextLib](https://github.com/anilbeesetti/nextlib) 1.11.1-0.19.0，里面编进去的库见下表 | GPL-3.0 |
| [AndroidX](https://developer.android.com/jetpack/androidx)（Media3、Compose、Lifecycle、Navigation 等）、Material Icons | Apache-2.0 |
| [Kotlin](https://github.com/JetBrains/kotlin)、kotlinx.coroutines、kotlinx.serialization、kotlinx-datetime | Apache-2.0 |
| [OkHttp、Okio](https://github.com/square/okhttp) | Apache-2.0 |
| [moko-resources](https://github.com/icerockdev/moko-resources)、[moko-graphics](https://github.com/icerockdev/moko-graphics) | Apache-2.0 |
| [Coil](https://github.com/coil-kt/coil) | Apache-2.0 |
| [Accompanist](https://github.com/google/accompanist)、[Guava](https://github.com/google/guava)、[Error Prone 注解](https://github.com/google/error-prone) | Apache-2.0 |
| [Reorderable](https://github.com/Calvin-LL/Reorderable) | Apache-2.0 |
| [TinyPinyin](https://github.com/promeG/TinyPinyin)（[biezhi 发布的版本](https://github.com/biezhi/TinyPinyin)）、[aho-corasick](https://github.com/robert-bor/aho-corasick) | Apache-2.0 |
| [jsoup](https://github.com/jhy/jsoup)，Copyright (c) 2009-2026 Jonathan Hedley | MIT |
| [JSpecify](https://github.com/jspecify/jspecify) | Apache-2.0 |
| [jbsdiff](https://github.com/malensek/jbsdiff)，Copyright (c) 2016, Colorado State University | BSD-2-Clause |
| [Commons Compress、Commons IO、Commons Lang、Commons Codec](https://commons.apache.org) | Apache-2.0 |
| 内置组网（`tsmobile.aar`） | 见下面的「Go 库」 |

NextLib 里编进去的库：

| 库 | 许可证 |
|---|---|
| [FFmpeg](https://ffmpeg.org) 9.0.1 | LGPL-3.0 以上（没有编进 GPL 的部分） |
| [dav1d](https://code.videolan.org/videolan/dav1d) 1.5.4，Copyright © 2018-2025, VideoLAN and dav1d authors | BSD-2-Clause |
| [Mbed TLS](https://github.com/Mbed-TLS/mbedtls) 3.6.7 | Apache-2.0（与 GPL-2.0 以上二选一） |
| [libass](https://github.com/libass/libass) 0.17.5，Copyright (C) 2006-2016 libass contributors | ISC |
| [FreeType](https://freetype.org) 2.14.1，Portions of this software are copyright © 2025 The FreeType Project (www.freetype.org). All rights reserved. | FTL（与 GPL-2.0 二选一） |
| [HarfBuzz](https://github.com/harfbuzz/harfbuzz) 14.4.0 | MIT（旧式） |
| [FriBidi](https://github.com/fribidi/fribidi) 1.0.16 | LGPL-2.1 以上 |
| [Fontconfig](https://www.freedesktop.org/wiki/Software/fontconfig/) 2.16.0 | MIT 类 |
| [Expat](https://github.com/libexpat/libexpat) 2.8.4 | MIT |
| [libunibreak](https://github.com/adah1972/libunibreak) 7.0 | zlib |

后七个的版权声明和许可证原文由 NextLib 放在安装包的 `assets/native-dependencies`，FFmpeg、dav1d 的在 `assets/licenses`，App 里都能打开看。

## 电脑播放器

| 库 | 许可证 |
|---|---|
| [mpv](https://mpv.io)（`libmpv-2.dll`，[shinchiro 的构建](https://github.com/shinchiro/mpv-winbuild-cmake)，内含 FFmpeg、libass 等） | GPL-2.0 以上，按 GPL-3.0 分发 |
| [Vulkan 加载库](https://github.com/KhronosGroup/Vulkan-Loader)（`vulkan-1.dll`，[Silk.NET 发布的构建](https://www.nuget.org/packages/Silk.NET.Vulkan.Loader.Native)），显卡驱动没带时才用 | Apache-2.0 |
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform)、[Skiko](https://github.com/JetBrains/skiko)、AndroidX、JBR API | Apache-2.0；Skiko 内含 [Skia](https://skia.org)，BSD-3-Clause |
| [JNA](https://github.com/java-native-access/jna) | Apache-2.0（与 LGPL-2.1 以上二选一） |
| Java 运行时（[Eclipse Temurin](https://adoptium.net) 21，[源代码](https://github.com/adoptium/jdk21u)） | GPL-2.0，带 Classpath 例外；各模块的声明在安装目录 `desktop\runtime\legal` |
| Kotlin、kotlinx、OkHttp、Okio、moko-resources、moko-graphics、TinyPinyin、aho-corasick、jsoup、JSpecify | 同上一节 |

## 电脑服务

服务调用 [FFmpeg](https://ffmpeg.org)（LGPL-2.1 以上或 GPL，看用的是哪个构建），作为单独的程序运行。

安装程序里可以选装的是 [BtbN 的构建](https://github.com/BtbN/FFmpeg-Builds)（`win64-gpl-shared`，含 x264、x265 等），按 GPL-3.0 分发，许可证在安装目录 `ffmpeg\LICENSE.txt`。压缩包里不带 FFmpeg，由使用者自己安装。

## 源代码

电脑版的 libmpv 和 FFmpeg 按 GPL 分发；手机 App 里的 NextLib 是 GPL，它带的 FFmpeg 和 FriBidi 是 LGPL。对应版本的源代码和编译脚本打成 `RemotePlayer-<版本>-third-party-source.zip`，和安装包放在同一个 [Release](https://github.com/DonuttDog/LanternPlay/releases) 里；用的哪个版本、哪个提交写在 [`installer/deps.ps1`](installer/deps.ps1)。编译脚本里写明了它们再依赖的库从哪里取，手机那份在 NextLib 的 `ffmpeg/setup.sh`。

安装程序用 [Inno Setup](https://jrsoftware.org/isinfo.php) 制作。

## Go 库

电脑服务和手机的内置组网用到的，包括间接依赖。

| 库 | 许可证 | 版权 |
|---|---|---|
| Go 标准库和运行时 | BSD-3-Clause | Copyright 2009 The Go Authors |
| filippo.io/edwards25519 | BSD-3-Clause | Copyright (c) 2009 The Go Authors |
| fyne.io/systray | Apache-2.0 | Copyright 2014 Brave New Software Project, Inc. |
| github.com/alexbrainman/sspi | BSD-3-Clause | Copyright (c) 2012 The Go Authors |
| github.com/coder/websocket | ISC | Copyright (c) 2025 Coder |
| github.com/creachadair/msync | BSD-3-Clause | Copyright (C) 2022, Michael J. Fromberger |
| github.com/dblohm7/wingoes | BSD-3-Clause | Copyright (c) 2022, Tailscale Inc |
| github.com/fxamacker/cbor/v2 | MIT | Copyright (c) 2019-present Faye Amacker |
| github.com/gaissmai/bart | MIT | Copyright (c) 2026 Karl Gaissmaier |
| github.com/go-json-experiment/json | BSD-3-Clause | Copyright (c) 2020 The Go Authors |
| github.com/godbus/dbus/v5 | BSD-2-Clause | Copyright (c) 2013, Georg Reinke (), Google |
| github.com/golang/groupcache | Apache-2.0 | Copyright 2012 Google Inc. |
| github.com/google/btree | Apache-2.0 | Copyright 2014 Google Inc. |
| github.com/hdevalence/ed25519consensus | BSD-3-Clause | Copyright (c) 2009 The Go Authors |
| github.com/huin/goupnp | BSD-2-Clause | Copyright (c) 2013, John Beisley |
| github.com/klauspost/compress | BSD-3-Clause，部分 MIT、Apache-2.0 | Copyright (c) 2012 The Go Authors |
| github.com/mdlayher/socket | MIT | Copyright (C) 2021 Matt Layher |
| github.com/mitchellh/go-ps | MIT | Copyright (c) 2014 Mitchell Hashimoto |
| github.com/nicksnyder/go-i18n/v2 | MIT | Copyright (c) 2014 Nick Snyder |
| github.com/pires/go-proxyproto | Apache-2.0 | — |
| github.com/tailscale/certstore | MIT | Copyright (c) 2017 Ben Toews |
| github.com/tailscale/go-winio | MIT | Copyright (c) 2015 Microsoft |
| github.com/tailscale/hujson | BSD-3-Clause | Copyright (c) 2019 Tailscale Inc |
| github.com/tailscale/peercred | BSD-3-Clause | Copyright (c) 2021, Tailscale Inc |
| github.com/tailscale/web-client-prebuilt | BSD-3-Clause | Copyright (c) 2020 Tailscale Inc & AUTHORS |
| github.com/tailscale/wireguard-go | MIT | Copyright (C) 2017-2023 WireGuard LLC |
| github.com/x448/float16 | MIT | Copyright (c) 2019 Montgomery Edwards⁴⁴⁸ and Faye Amacker |
| go4.org/mem | Apache-2.0 | Copyright 2020 The Go4 AUTHORS |
| go4.org/netipx | BSD-3-Clause | Copyright (c) 2020 The Inet.af AUTHORS |
| golang.org/x/crypto | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/exp | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/mobile | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/net | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/oauth2 | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/sync | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/sys | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/term | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/text | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.org/x/time | BSD-3-Clause | Copyright 2009 The Go Authors |
| golang.zx2c4.com/wintun | MIT | Copyright (C) 2017-2021 WireGuard LLC |
| golang.zx2c4.com/wireguard/windows | MIT | Copyright (C) 2018-2026 WireGuard LLC |
| gvisor.dev/gvisor | Apache-2.0 | Copyright 2018 The gVisor Authors |
| tailscale.com | BSD-3-Clause | Copyright (c) 2020 Tailscale Inc & contributors |

## 许可证全文

### MIT

```
Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

### BSD-2-Clause

```
Redistribution and use in source and binary forms, with or without modification,
are permitted provided that the following conditions are met:

* Redistributions of source code must retain the above copyright notice, this
  list of conditions and the following disclaimer.

* Redistributions in binary form must reproduce the above copyright notice, this
  list of conditions and the following disclaimer in the documentation and/or
  other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
(INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

### BSD-3-Clause

第三条里的名字换成各个库的版权人。

```
Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

   * Redistributions of source code must retain the above copyright
notice, this list of conditions and the following disclaimer.
   * Redistributions in binary form must reproduce the above
copyright notice, this list of conditions and the following disclaimer
in the documentation and/or other materials provided with the
distribution.
   * Neither the name of <版权人> nor the names of its
contributors may be used to endorse or promote products derived from
this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
```

### ISC

```
Permission to use, copy, modify, and distribute this software for any
purpose with or without fee is hereby granted, provided that the above
copyright notice and this permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES
WITH REGARD TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF
MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE FOR
ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES
WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS, WHETHER IN AN
ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING OUT OF
OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.
```

### Unicode-3.0

```
UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 1991-2026 Unicode, Inc.

NOTICE TO USER: Carefully read the following legal agreement. BY
DOWNLOADING, INSTALLING, COPYING OR OTHERWISE USING DATA FILES, AND/OR
SOFTWARE, YOU UNEQUIVOCALLY ACCEPT, AND AGREE TO BE BOUND BY, ALL OF THE
TERMS AND CONDITIONS OF THIS AGREEMENT. IF YOU DO NOT AGREE, DO NOT
DOWNLOAD, INSTALL, COPY, DISTRIBUTE OR USE THE DATA FILES OR SOFTWARE.

Permission is hereby granted, free of charge, to any person obtaining a
copy of data files and any associated documentation (the "Data Files") or
software and any associated documentation (the "Software") to deal in the
Data Files or Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, and/or sell
copies of the Data Files or Software, and to permit persons to whom the
Data Files or Software are furnished to do so, provided that either (a)
this copyright and permission notice appear with all copies of the Data
Files or Software, or (b) this copyright and permission notice appear in
associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY
KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF
THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE
BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES,
OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS,
WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA
FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall
not be used in advertising or otherwise to promote the sale, use or other
dealings in these Data Files or Software without prior written
authorization of the copyright holder.
```
