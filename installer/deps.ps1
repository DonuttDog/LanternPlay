# 电脑版要一起打包、但不进仓库的第三方程序：在这里写死版本和 SHA-256，下载后核对，对不上就停。
# 下载过的放在 installer\deps，不会重复下载。升级时改这里的版本，再看 第三方组件.txt、third-party.txt 里写的要不要跟着改。
#   . installer\deps.ps1; Get-Deps            取 FFmpeg 和 Vulkan 加载库
#   . installer\deps.ps1; Get-DepSources <文件>  把 GPL 组件对应的源代码打成一个 zip（和安装程序一起发布）
$ErrorActionPreference = 'Stop'
$depsDir = "$PSScriptRoot\deps".Replace('\', [IO.Path]::DirectorySeparatorChar)

$FFmpeg = @{
    Version = 'n9.1-7-gb19b76de55'; Commit = 'b19b76de55'; Build = 'autobuild-2026-11-30-12-45' # 每月最后一次构建，上游保留两年
    Sha256  = '65b78c3dd8e2885e1ac98f8ff39ae04fde4d88e9373fe30f24b87a4644ff3df4'
}
$FFmpeg.Name = "ffmpeg-$($FFmpeg.Version)-win64-gpl-shared-9.1"
$FFmpeg.Url = "https://github.com/BtbN/FFmpeg-Builds/releases/download/$($FFmpeg.Build)/$($FFmpeg.Name).zip"

# Khronos 官方加载库，由 Silk.NET 编译后发布在 NuGet 上
$Vulkan = @{
    Version = '2025.9.12'
    Url     = 'https://api.nuget.org/v3-flatcontainer/silk.net.vulkan.loader.native/2025.9.12/silk.net.vulkan.loader.native.2025.9.12.nupkg'
    Sha256  = '33811c05ab0bcba632ad38abba459b0d72d6e58859342e0782d011863dde07d1'
}

# libmpv-2.dll 手动放（见 docs\构建.md）；换了版本这里要跟着改，否则随包的源代码就对不上
$Mpv = @{ Commit = 'afd386480'; FFmpegCommit = 'ebbe65a1f'; Build = '20261209' }

# 手机 App 里的 NextLib（android\gradle\libs.versions.toml 的 nextlib-media3ext），升级时一起改。
# 它编进去的库的版本写在它的 ffmpeg\setup.sh 里；其中 FFmpeg、FriBidi 是 LGPL，源代码也要一起给
$NextLib = @{ Version = '1.11.1-0.19.0'; FFmpeg = 'n9.0.1'; FriBidi = 'v1.0.16' }

# Inno Setup 的命令行编译器
function Find-Iscc {
    $p = @($env:RP_ISCC, "$env:ProgramFiles\Inno Setup 7\ISCC.exe", "$env:LOCALAPPDATA\Programs\Inno Setup 7\ISCC.exe") |
        Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
    if (-not $p) { throw '没找到 Inno Setup 7：从 https://jrsoftware.org/isdl.php 安装，或者用环境变量 RP_ISCC 指定 ISCC.exe' }
    $p
}

# 手动放的 libmpv 和上面写的是不是同一版
function Assert-Mpv([string]$dll) {
    $v = (Get-Item $dll).VersionInfo.ProductVersion
    if ($v -notmatch "g$($Mpv.Commit)") { throw "libmpv 是 $v，不是 installer\deps.ps1 里写的 $($Mpv.Commit)：两边改成一样，发布的源代码才对得上" }
}

function Get-Dep([hashtable]$d, [string]$file) {
    New-Item -ItemType Directory -Force $depsDir | Out-Null
    $p = Join-Path $depsDir $file
    if (-not (Test-Path $p) -or (Get-FileHash $p -Algorithm SHA256).Hash -ne $d.Sha256) {
        $ProgressPreference = 'SilentlyContinue' # 显示进度会慢很多
        Invoke-WebRequest $d.Url -OutFile $p
        $got = (Get-FileHash $p -Algorithm SHA256).Hash
        if ($got -ne $d.Sha256) { Remove-Item $p; throw "$file 的 SHA-256 对不上（$got），没有用它" }
    }
    $p
}

function Get-Deps {
    $zip = Get-Dep $FFmpeg "$($FFmpeg.Name).zip"
    $ff = Join-Path $depsDir 'ffmpeg'
    if (Test-Path $ff) { Remove-Item $ff -Recurse -Force }
    $tmp = Join-Path $depsDir 'tmp'
    if (Test-Path $tmp) { Remove-Item $tmp -Recurse -Force }
    Expand-Archive $zip $tmp
    New-Item -ItemType Directory $ff | Out-Null
    # ffplay 用不到；其余的程序和库、许可证原样带上
    Get-ChildItem (Join-Path $tmp $FFmpeg.Name 'bin') | Where-Object Name -ne 'ffplay.exe' | Move-Item -Destination $ff
    Move-Item (Join-Path $tmp $FFmpeg.Name 'LICENSE.txt') $ff
    Remove-Item $tmp -Recurse -Force

    $pkg = Get-Dep $Vulkan 'vulkan-loader.zip'
    Expand-Archive $pkg $tmp
    $to = Join-Path (Split-Path $PSScriptRoot) 'android' 'desktop' 'resources' 'windows' 'vulkan'
    New-Item -ItemType Directory -Force $to | Out-Null
    Copy-Item (Join-Path $tmp 'runtimes' 'win-x64' 'native' 'vulkan-1.dll') $to -Force
    Remove-Item $tmp -Recurse -Force
}

function Get-DepSources([string]$out) {
    $toml = Get-Content (Join-Path (Split-Path $PSScriptRoot) 'android' 'gradle' 'libs.versions.toml') -Raw
    if ($toml -notmatch "nextlib-media3ext`", version = `"$([regex]::Escape($NextLib.Version))`"") { throw 'NextLib 升级过：把 installer\deps.ps1 里的 $NextLib 改成对应的版本，发布的源代码才对得上' }
    $src = Join-Path $depsDir "source-$($FFmpeg.Commit)-$($Mpv.Commit)-$($NextLib.Version)"
    New-Item -ItemType Directory -Force $src | Out-Null
    $ProgressPreference = 'SilentlyContinue'
    foreach ($s in @(
            @{ Repo = 'FFmpeg/FFmpeg'; Ref = $FFmpeg.Commit; File = "ffmpeg-$($FFmpeg.Commit).tar.gz" }
            @{ Repo = 'BtbN/FFmpeg-Builds'; Ref = $FFmpeg.Build; File = "ffmpeg-build-scripts-$($FFmpeg.Build).tar.gz" }
            @{ Repo = 'mpv-player/mpv'; Ref = $Mpv.Commit; File = "mpv-$($Mpv.Commit).tar.gz" }
            @{ Repo = 'FFmpeg/FFmpeg'; Ref = $Mpv.FFmpegCommit; File = "ffmpeg-in-libmpv-$($Mpv.FFmpegCommit).tar.gz" }
            @{ Repo = 'shinchiro/mpv-winbuild-cmake'; Ref = $Mpv.Build; File = "mpv-build-scripts-$($Mpv.Build).tar.gz" }
            @{ Repo = 'anilbeesetti/nextlib'; Ref = "v$($NextLib.Version)"; File = "android-nextlib-$($NextLib.Version).tar.gz" }
            @{ Repo = 'FFmpeg/FFmpeg'; Ref = $NextLib.FFmpeg; File = "android-ffmpeg-$($NextLib.FFmpeg).tar.gz" }
            @{ Repo = 'fribidi/fribidi'; Ref = $NextLib.FriBidi; File = "android-fribidi-$($NextLib.FriBidi).tar.gz" })) {
        $p = Join-Path $src $s.File
        if (Test-Path $p) { continue }
        Invoke-WebRequest "https://codeload.github.com/$($s.Repo)/tar.gz/$($s.Ref)" -OutFile "$p.tmp"
        Move-Item "$p.tmp" $p
    }
    Compress-Archive (Join-Path $src '*.tar.gz') $out -CompressionLevel NoCompression -Force
}
