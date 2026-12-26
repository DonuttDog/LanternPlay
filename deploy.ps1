# 把 dist\<版本>\ 部署到这台电脑上正在用的安装目录，不重启服务：
#   电脑服务  正在运行的 RemotePlayerServer.exe 改名成 .old.exe，放上新的；重启服务后才生效（接着跑 restart-server.ps1）
#   电脑播放器 新版放进 desktop.new；播放器没开着就当场换上，开着的话由（新版）服务在它关掉后自动换上
#   手机 App  放上新的 RemotePlayer-<版本>.apk（手机从电脑更新用这个）和差异包 .patch，旧版本的进回收站
# 用法：.\deploy.ps1 [-Release <目录>]
# 安装目录依次取：-Release 参数 → 环境变量 RP_RELEASE_DIR → 和仓库并排的 Release 文件夹
# 流程见 docs\发布流程.md
param([string]$Release = $(if ($env:RP_RELEASE_DIR) { $env:RP_RELEASE_DIR } else { Join-Path (Split-Path $PSScriptRoot) 'Release' }))
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
$root = $PSScriptRoot
$V = (Get-Content "$root\VERSION" -Raw).Trim()
$dist = "$root\dist\$V"

# 0. 产物齐全，并且是从干净的当前提交构建的
foreach ($f in "RemotePlayer-$V.apk", "RemotePlayer-PC-$V-windows.zip", 'RemotePlayerServer.exe', 'BUILDINFO.txt') {
    if (-not (Test-Path "$dist\$f")) { throw "缺少 $dist\$f：先运行 release.ps1" }
}
$head = git -C $root rev-parse --short HEAD
$info = Get-Content "$dist\BUILDINFO.txt" -Raw
if ($info -notmatch "提交\s+$head\b" -or $info -match '未提交的改动') { throw "dist\$V 不是从当前提交 $head 的干净工作区构建的，重新运行 release.ps1" }
if (-not (Test-Path "$Release\RemotePlayerServer.exe")) { throw "$Release 里没有 RemotePlayerServer.exe。用 -Release 或环境变量 RP_RELEASE_DIR 指定安装目录" }

# 1. 电脑服务：运行中的 exe 不能覆盖，但能改名
$old = "$Release\RemotePlayerServer.old.exe"
if (Test-Path $old) { Remove-Item $old -Force } # 上次部署留下的；服务重启过就没人在用了
Rename-Item "$Release\RemotePlayerServer.exe" 'RemotePlayerServer.old.exe'
Copy-Item "$dist\RemotePlayerServer.exe" "$Release\RemotePlayerServer.exe"
"服务：已放上 $V（正在运行的那份改名为 .old.exe，重启服务后生效）"

# 2. 电脑播放器：先完整解到 desktop.new.tmp，再改名成 desktop.new（服务看到 desktop.new 就认为是完整的）
$tmp = "$Release\desktop.new.tmp"; $new = "$Release\desktop.new"
foreach ($d in $tmp, $new) { if (Test-Path $d) { Remove-Item $d -Recurse -Force } }
$zip = Join-Path ([IO.Path]::GetTempPath()) "rp-deploy-$V-$PID"
try {
    Expand-Archive "$dist\RemotePlayer-PC-$V-windows.zip" $zip
    Move-Item "$zip\desktop" $tmp
} finally { Remove-Item $zip -Recurse -Force -ErrorAction SilentlyContinue }
if (-not (Select-String -Path "$tmp\app\RemotePlayerDesktop.cfg" -SimpleMatch "-Drp.version=$V" -Quiet)) { throw '解出来的播放器版本号不对' }
Rename-Item $tmp 'desktop.new'
$running = @(Get-CimInstance Win32_Process -Filter "Name='RemotePlayerDesktop.exe'" | Where-Object { $_.ExecutablePath -like "$Release\desktop\*" })
# 和服务换播放器用同一个锁文件（见 server\internal\playerupdate），免得两边同时换
$lock = $null
if ($running.Count -eq 0) { try { $lock = [IO.File]::Open("$Release\desktop.update.lock", 'CreateNew', 'Write') } catch { $lock = $null } }
if ($lock) {
    try {
        if (Test-Path "$Release\desktop.old") { Remove-Item "$Release\desktop.old" -Recurse -Force }
        $had = Test-Path "$Release\desktop"
        if ($had) { Rename-Item "$Release\desktop" 'desktop.old' }
        try { Rename-Item $new 'desktop' }
        catch {
            if ($had) { Rename-Item "$Release\desktop.old" 'desktop' } # 换不上就还原，desktop.new 留着让服务以后再换
            throw "播放器没换成（已还原旧版，新版留在 desktop.new）：$($_.Exception.Message)"
        }
        Remove-Item "$Release\desktop.old" -Recurse -Force -ErrorAction SilentlyContinue
        "播放器：已换成 $V"
    } finally { $lock.Dispose(); Remove-Item "$Release\desktop.update.lock" -Force -ErrorAction SilentlyContinue }
} elseif ($running.Count -gt 0) {
    "播放器：正开着（$($running.Count) 个进程），新版放在 desktop.new，关掉后由新版服务自动换上"
} else {
    "播放器：服务正在换，新版放在 desktop.new，由服务换上"
}

# 3. 手机 App：新的放上，旧的进回收站（电脑服务给手机提供最新的那个）
Copy-Item "$dist\RemotePlayer-$V-from-*.patch" $Release -Force # 先放差异包：手机看到新 APK 时它们已经在了
Copy-Item "$dist\RemotePlayer-$V.apk" "$Release\RemotePlayer-$V.apk" -Force
Add-Type -AssemblyName Microsoft.VisualBasic
Get-ChildItem "$Release\RemotePlayer-*.apk" | Where-Object { $_.Name -ne "RemotePlayer-$V.apk" } | ForEach-Object {
    [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteFile($_.FullName, 'OnlyErrorDialogs', 'SendToRecycleBin'); "旧 APK 进回收站：$($_.Name)"
}
Get-ChildItem "$Release\RemotePlayer-*-from-*.patch" | Where-Object { $_.Name -notlike "RemotePlayer-$V-from-*" } | ForEach-Object {
    [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteFile($_.FullName, 'OnlyErrorDialogs', 'SendToRecycleBin'); "旧差异包进回收站：$($_.Name)"
}
"手机：已放上 RemotePlayer-$V.apk，差异包 $(@(Get-ChildItem "$Release\RemotePlayer-$V-from-*.patch").Count) 个"
