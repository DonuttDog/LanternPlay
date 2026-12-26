# 发布构建（完整流程见 docs\发布流程.md）：跑检查和测试，把三样东西打到 dist\<版本>\ 里：
#   RemotePlayer-<版本>.apk            手机 App（文件名不能改：电脑服务按这个名字给手机提供更新）
#   RemotePlayerServer.exe              电脑服务
#   RemotePlayer-Setup-<版本>.exe       电脑版安装程序：电脑服务、播放器、FFmpeg 和手机 App，见 installer\
#   RemotePlayer-PC-<版本>-windows.zip  电脑服务、播放器和手机 App（解压版，不带 FFmpeg）
#   RemotePlayer-<版本>-third-party-source.zip  随包的 GPL 组件对应的源代码，要和上面两个一起发布
#   RemotePlayer-<版本>-from-<旧版本>.patch  手机增量更新的差异包：dist 里最近 5 个旧版各一个，直达这个版本
# 另外写一份 BUILDINFO.txt，记下这次用的 Go、JDK、libmpv 版本和提交号。
#
# 版本号只在仓库根目录的 VERSION 里改：手机（versionName，versionCode 由它算出）、电脑播放器、电脑服务都从那里取。
# 签名信息不在仓库里：放在 GRADLE_USER_HOME\gradle.properties（RP_STORE_FILE、RP_STORE_PASSWORD、RP_KEY_ALIAS、RP_KEY_PASSWORD），
# 没有就停下，不会用调试签名打正式包。打完再核对证书是不是一直用的那个；换成自己的密钥发自己的版本时，用环境变量 RP_CERT_SHA256 指定证书指纹。
#
# 前置（都不进仓库）：
#   Inno Setup 7                               https://jrsoftware.org/isdl.php，不在默认位置时用环境变量 RP_ISCC 指定 ISCC.exe
#   android\app\libs\tsmobile.aar              运行 android\build-tailnet.ps1 生成
#   android\desktop\resources\windows\libmpv-2.dll  从 shinchiro/mpv-winbuild-cmake 的 mpv-dev-x86_64 包里取
#
# 参数：
#   -ArchiveLocalAppData <目录>  做类归档（make-archive.ps1 会启动一次播放器）时，让播放器连这个 LOCALAPPDATA 下的服务
#                                （例如一个测试服务），不碰正在使用的那个
#   -SkipTests                   跳过测试（只在刚跑过全部测试时用）
param([string]$ArchiveLocalAppData = "", [switch]$SkipTests)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$root = $PSScriptRoot
# 一直用的签名证书（SHA-256，公开信息，安装包里就有）。换了证书，装着旧版的手机就更新不了
$cert = if ($env:RP_CERT_SHA256) { $env:RP_CERT_SHA256 } else { 'a4fa9d363ea10c224c3aeb75cc0379c16f0ff13f0902464798a412bbf50dcab1' }

$V = (Get-Content "$root\VERSION" -Raw).Trim()
if ($V -notmatch '^\d+\.\d+\.\d+$') { throw "VERSION 格式不对：$V（应为 x.y.z）" }
foreach ($f in 'android\app\libs\tsmobile.aar', 'android\desktop\resources\windows\libmpv-2.dll') {
    if (-not (Test-Path "$root\$f")) { throw "缺少 $f（见脚本开头的说明）" }
}
# 安装程序要用的先备好：别等编译完十几分钟才发现少东西
. "$root\installer\deps.ps1"
$null = Find-Iscc
Assert-Mpv "$root\android\desktop\resources\windows\libmpv-2.dll"
Get-Deps
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT) | Where-Object { $_ -and (Test-Path "$_\build-tools") } | Select-Object -First 1
$tools = if ($sdk) { Get-ChildItem "$sdk\build-tools" -Directory | Where-Object { (Test-Path "$_\aapt2.exe") -and (Test-Path "$_\apksigner.bat") } | Sort-Object { [version]($_.Name -replace '-.*') } -Descending | Select-Object -First 1 }
if (-not $tools) { throw 'Android SDK 里没有 build-tools（aapt2、apksigner），没法核对安装包的版本和签名' }
& "$root\installer\check-paths.ps1" -Path "$root\android\app\libs\tsmobile.aar" # 旧的 aar 会带着路径：运行 android\build-tailnet.ps1 重新生成
$out = "$root\dist\$V"
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory $out | Out-Null

# 1. 电脑服务
Push-Location "$root\server"
try {
    if (-not $SkipTests) {
        $unformatted = gofmt -l .
        if ($unformatted) { throw "这些文件没有 gofmt：$unformatted" }
        go vet ./...; if ($LASTEXITCODE) { throw 'go vet 没通过' }
        go test ./...; if ($LASTEXITCODE) { throw 'go test 没通过' }
    }
    go build -trimpath -ldflags "-H windowsgui -s -w -X main.version=$V" -o "$out\RemotePlayerServer.exe" .
    if ($LASTEXITCODE) { throw 'go build 失败' }
} finally { Pop-Location }

# 2. 手机 App 和电脑播放器（--no-daemon：不留后台进程，脚本跑完就真的结束）
Push-Location "$root\android"
try {
    $tasks = @(':app:assembleRelease', ':desktop:createDistributable')
    # lint 有 error 就不发（warning 不拦）
    if (-not $SkipTests) { $tasks = @(':shared:test', ':desktop:test', ':app:testDebugUnitTest', ':app:lintDebug') + $tasks }
    & .\gradlew.bat @tasks '-Prp.requireSigning=true' --no-daemon --quiet
    if ($LASTEXITCODE) { throw 'Gradle 构建或测试没通过' }
} finally { Pop-Location }
$apk = "$root\android\app\build\outputs\apk\release\app-release.apk"
$desk = "$root\android\desktop\build\compose\binaries\main\app\RemotePlayerDesktop"

# 3. 电脑播放器的类归档（打开更快）
$local = $env:LOCALAPPDATA
try {
    if ($ArchiveLocalAppData) { $env:LOCALAPPDATA = $ArchiveLocalAppData }
    & "$root\android\desktop\make-archive.ps1" -App $desk
} finally { $env:LOCALAPPDATA = $local }

# 4. 核对版本号和签名
$badge = "$(& "$tools\aapt2.exe" dump badging $apk 2>$null | Select-String '^package:')"
if ($badge -notmatch "versionName='$([regex]::Escape($V))'") { throw "APK 的版本号不是 $V：$badge" }
$signers = @(& "$tools\apksigner.bat" verify --print-certs $apk 2>$null | Select-String 'certificate SHA-256 digest:\s*([0-9a-f]{64})' | ForEach-Object { $_.Matches[0].Groups[1].Value } | Sort-Object -Unique)
if ($LASTEXITCODE -or $signers.Count -ne 1 -or $signers[0] -ne $cert) { throw "APK 的签名不对，装着旧版的手机会更新不了。应该是 $cert，实际是 $($signers -join '、')" }
if (-not (Select-String -Path "$desk\app\RemotePlayerDesktop.cfg" -SimpleMatch "-Drp.version=$V" -Quiet)) { throw "电脑播放器的版本号不是 $V" }

# 5. 产物
Copy-Item $apk "$out\RemotePlayer-$V.apk"
# 手机增量更新的差异包。比整包小不到四成的不要，手机会直接下整包
$olds = @(Get-ChildItem "$root\dist\*\RemotePlayer-*.apk" |
    Where-Object { $_.BaseName -match '^RemotePlayer-\d+\.\d+\.\d+$' -and [version]$_.BaseName.Substring(13) -lt [version]$V } |
    Sort-Object { [version]$_.BaseName.Substring(13) } -Descending | Select-Object -First 5)
if ($olds) {
    Push-Location "$root\android"
    try {
        & .\gradlew.bat ':app:apkPatches' "-Prp.patchNew=$out\RemotePlayer-$V.apk" "-Prp.patchOld=$($olds.FullName -join ';')" "-Prp.patchOut=$out" --no-daemon --quiet
        if ($LASTEXITCODE) { throw '生成差异包失败' }
    } finally { Pop-Location }
    $max = (Get-Item "$out\RemotePlayer-$V.apk").Length * 0.6
    Get-ChildItem "$out\*.patch" | Where-Object { $_.Length -gt $max } | ForEach-Object { "差异包太大，不用：$($_.Name)"; Remove-Item $_.FullName }
} else { Write-Warning 'dist 里没有旧版安装包，这次没有差异包，手机都下整包' }
$stage = Join-Path ([IO.Path]::GetTempPath()) "rp-pc-$V-$PID"
New-Item -ItemType Directory $stage | Out-Null
try {
    Copy-Item "$out\RemotePlayerServer.exe" $stage
    Copy-Item $desk "$stage\desktop" -Recurse
    & "$root\installer\licenses.ps1" -App $desk -Out "$stage\licenses"
    Copy-Item "$out\RemotePlayer-$V.apk" $stage # 手机连着电脑时只从电脑更新，没有它就一直显示已是最新
    & "$root\installer\check-paths.ps1" -Path $stage
    Compress-Archive -Path "$stage\*" -DestinationPath "$out\RemotePlayer-PC-$V-windows.zip"
    # 安装程序多带 FFmpeg
    Copy-Item "$depsDir\ffmpeg" "$stage\ffmpeg" -Recurse
    & (Find-Iscc) /Qp "/DVersion=$V" "/DStage=$stage" "/O$out" "$root\installer\RemotePlayer.iss"
    if ($LASTEXITCODE) { throw '安装程序没打出来' }
    Get-DepSources "$out\RemotePlayer-$V-third-party-source.zip"
} finally { Remove-Item $stage -Recurse -Force -ErrorAction SilentlyContinue }

$mpv = (Get-Item "$root\android\desktop\resources\windows\libmpv-2.dll").VersionInfo
@(
    "RemotePlayer $V"
    "构建时间  $(Get-Date -Format 'yyyy-MM-dd HH:mm')"
    "提交      $(git -C $root rev-parse --short HEAD)$(if (git -C $root status --porcelain) { '（有未提交的改动）' })"
    "Go        $((go version) -replace '^go version ', '')"
    "JDK       $((& java -version 2>&1 | Select-Object -First 1))"
    "FFmpeg    $($FFmpeg.Version)（只在安装程序里）"
    "libmpv    $($mpv.ProductVersion) $($mpv.FileVersion)".TrimEnd()
) | Set-Content "$out\BUILDINFO.txt" -Encoding utf8

Get-ChildItem $out | ForEach-Object { '{0,-40} {1,8:N1} MB' -f $_.Name, ($_.Length / 1MB) }
