# 打包后运行：让播放器启动一遍，把用到的类存成 startup.jsa（打开窗口 1.8 秒 → 1.2 秒，内存少约 90 MB）。
# 会短暂弹出播放器窗口；用临时数据目录，不影响正在使用的播放器。
param([string]$App = "$PSScriptRoot\build\compose\binaries\main\app\RemotePlayerDesktop")
$ErrorActionPreference = 'Stop'
$cfg = "$App\app\RemotePlayerDesktop.cfg"; $jsa = "$App\app\startup.jsa"
Remove-Item $jsa -Force -ErrorAction SilentlyContinue
# 归档会核对 jar 的修改时间。zip 只精确到 2 秒，先取整，解压后才对得上
Get-ChildItem "$App\app\*.jar" | ForEach-Object {
    $t = $_.LastWriteTime; $_.IsReadOnly = $false
    $_.LastWriteTime = [datetime]::new($t.Year, $t.Month, $t.Day, $t.Hour, $t.Minute, $t.Second - $t.Second % 2)
}
$old = [IO.File]::ReadAllText($cfg)
$tmp = Join-Path ([IO.Path]::GetTempPath()) "rp-archive-$PID"
$appdata = $env:APPDATA
. "$PSScriptRoot\..\..\installer\neutral-drive.ps1"
try {
    [IO.File]::WriteAllText($cfg, $old.Replace('java-options=-Xshare:auto', 'java-options=-XX:+AutoCreateSharedArchive'))
    New-Item -ItemType Directory -Force $tmp | Out-Null
    $env:APPDATA = $tmp
    # 归档里会记下每个 jar 的完整路径：从临时的盘符启动，不把源码在哪带出去
    Use-NeutralDrive (Split-Path $App) {
        param($d)
        $p = Start-Process "$d\$(Split-Path $App -Leaf)\RemotePlayerDesktop.exe" -ArgumentList '--make-archive' -PassThru
        if (-not $p.WaitForExit(90000)) { $p.Kill($true); throw '播放器没有自己退出' }
    }
} finally {
    $env:APPDATA = $appdata
    [IO.File]::WriteAllText($cfg, $old)
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
if (-not (Test-Path $jsa)) { throw '没有生成 startup.jsa' }
(Get-Item $jsa).IsReadOnly = $false
"startup.jsa {0:N0} MB" -f ((Get-Item $jsa).Length / 1MB)
