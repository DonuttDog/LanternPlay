[简体中文](../构建.md) | English

# Building

Release packages are built on Windows. If you only change the service or the shared code, you can also compile and run the unit tests on Linux and macOS.

## Tools

| Tool | Version | Used for |
|---|---|---|
| [Go](https://go.dev/dl/) | The version in `server/go.mod` or later | PC service, network library for the phone |
| JDK | 17 or later to compile; 21 (with `jlink`) to package the desktop player | Android app, desktop player |
| [Android SDK](https://developer.android.com/tools/sdkmanager) | Platform 37.2 (`platforms;android-37.2`) | Android app |
| Android NDK | A recent version | Only for generating the network library |
| [FFmpeg](https://ffmpeg.org/download.html) | A recent version | Thumbnails and conversion at run time. Tests that need it are skipped without it |
| [Inno Setup](https://jrsoftware.org/isdl.php) | 7 | Only for release packages, to make the installer |
| [PowerShell 7](https://learn.microsoft.com/powershell/scripting/install/installing-powershell) | 7 or later (`pwsh`) | The scripts in this repository. The 5.1 that comes with Windows doesn't work |

You don't need to install Gradle; the repository includes `gradlew`. Set `JAVA_HOME` and `ANDROID_HOME`, and make sure `go` and `git` are on the PATH.

## Two files to prepare

They are too large for the repository.

**1. `android/app/libs/tsmobile.aar`**, the built-in network for the phone. The source is in `server/mobile/tsmobile`. Generate it with gomobile:

```powershell
go install golang.org/x/mobile/cmd/gomobile@latest
go install golang.org/x/mobile/cmd/gobind@latest
$env:ANDROID_NDK_HOME = '<NDK folder>'
.\android\build-tailnet.ps1
```

If you aren't changing the network and only want to compile and run tests, `sh android/stub-tailnet.sh` generates an empty stand-in. It only needs a JDK; on Windows, run it in Git Bash. An app built with the stand-in runs, but turning on the built-in network fails, so don't release it.

**2. `android/desktop/resources/windows/libmpv-2.dll`**, the core of the desktop player. Download `mpv-dev-x86_64-*.7z` from [shinchiro/mpv-winbuild-cmake](https://github.com/shinchiro/mpv-winbuild-cmake/releases) and put its `libmpv-2.dll` there. You need it to run and package the player, but not to compile or run unit tests. Any recent build is fine for running. For release packages, use the build named in `$Mpv` in `installer/deps.ps1`, because the source code we ship has to match it. Packaging stops if it doesn't.

## Compile and test

On Linux, run `export LC_ALL=C.UTF-8` first. Some file names are in Chinese and don't compile without UTF-8.

```powershell
# PC service
cd server
go vet ./...
go test ./...
go build -o RemotePlayerServer.exe .

# Android app, desktop player and shared code
cd android
.\gradlew.bat :shared:test :desktop:test :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:assembleDebug     # app\build\outputs\apk\debug
.\gradlew.bat :desktop:run           # run the desktop player
```

The debug app has `.debug` in its package name, so it can be installed next to the release version.

Dependency versions are all in `android/gradle/libs.versions.toml`. The version number of all three parts is in `VERSION`.

### Run the service in a separate folder

Keep development apart from the service you use every day:

```powershell
.\RemotePlayerServer.exe -dir D:\rp-test -notray
```

`-dir` sets where settings and cache are stored, and `-notray` hides the tray icon. Put a `config.json` in that folder first to change the ports (the defaults are 8686 and 8688):

```json
{ "port": 8697, "remotePort": 8698 }
```

### After changing the API

The service's tests generate API samples, and the tests of the phone and the desktop player parse them. If you change the output of the API, regenerate the samples before you commit:

```powershell
cd server
$env:RP_WRITE_SAMPLES = "1"; go test ./internal/api -run TestAPISamples; Remove-Item Env:RP_WRITE_SAMPLES
```

## Signing

Signing details for release builds stay out of the repository. Put them in `GRADLE_USER_HOME\gradle.properties`, usually `%USERPROFILE%\.gradle\gradle.properties`:

```properties
RP_STORE_FILE=<full path of the keystore>
RP_STORE_PASSWORD=
RP_KEY_ALIAS=
RP_KEY_PASSWORD=
```

Without them, everyday builds use the debug signature and release packaging stops. After packaging, `release.ps1` also checks that the certificate is the one this project has always used, because phones can't update to an app with a different certificate. To build your own version with your own key, set the environment variable `RP_CERT_SHA256` to the SHA-256 of your certificate (64 lowercase hexadecimal digits, shown by `apksigner verify --print-certs`).

An app you signed yourself can't be installed over one signed by someone else. You have to uninstall that one first, which also deletes the app's history.

## Release packages

```powershell
.\release.ps1
```

This runs the checks and tests and puts the results in `dist\<version>\`. If that folder already exists, it is deleted first.

Some tools write the full path of the source code into what they build. The network library is therefore generated from a temporary drive letter (`installer/neutral-drive.ps1`), which is removed afterwards. At the end, `installer/check-paths.ps1` checks everything that was built and stops if a local path is left. If it finds one in `tsmobile.aar`, generate that file again with `build-tailnet.ps1`.

The installer is made from the files in `installer/`:

| File | Contents |
|---|---|
| `RemotePlayer.iss` | The installer itself |
| `deps.ps1` | Versions and checksums of the bundled FFmpeg and Vulkan loader, which are downloaded automatically, and the list of source code to ship. Update it when you change the version of `libmpv-2.dll` or NextLib |
| `check-paths.ps1`, `neutral-drive.ps1` | Keep local paths out of the packages |
| `licenses.ps1`, `licenses/` | Collect the licenses |
| `libraries.txt` | The license of each library in the phone app and PC player. Unit tests and packaging stop if a new library isn’t registered |
| `zh.isl`, `en.isl` | Texts of the installer and uninstaller, one file per language |
| `第三方组件.txt`, `third-party.txt` | Third-party notice shown during installation, in Chinese and English. Change both together |

The full test run and the deployment scripts are described in the [release process](../发布流程.md) (in Chinese).

## Folders used by the scripts

The defaults are worked out from the location of the repository. You can override them with parameters or environment variables:

| Purpose | Parameter | Environment variable | Default |
|---|---|---|---|
| Where to deploy (`deploy.ps1`, `restart-server.ps1`) | `-Release` | `RP_RELEASE_DIR` | `Release`, next to the repository |
| `ISCC.exe` from Inno Setup (`release.ps1`) | None | `RP_ISCC` | The default location of Inno Setup 7 |
| Test cache and emulator data (`smoke.ps1`) | `-Toolchain` | `RP_TOOLCHAIN` | `_toolchain` next to the repository, or `.toolchain` inside it if there is none |

If `_toolchain` contains `env.ps1`, `smoke.ps1` runs it first. You can set `JAVA_HOME`, `ANDROID_HOME` and the PATH there.
