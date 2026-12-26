# 把正在运行的电脑服务重启成安装目录里的 exe（deploy.ps1 放好新版之后跑），并核对重启前后一致：
# 媒体库、设备、端口、证书指纹不变，日志里没有 panic / error。只打印数量和前缀，不打印库名、路径和配对码。
# 用法：pwsh -NoProfile -File restart-server.ps1 [-Release <目录>]
# 安装目录依次取：-Release 参数 → 环境变量 RP_RELEASE_DIR → 和仓库并排的 Release 文件夹
param([string]$Release = $(if ($env:RP_RELEASE_DIR) { $env:RP_RELEASE_DIR } else { Join-Path (Split-Path $PSScriptRoot) 'Release' }))
$ErrorActionPreference = 'Stop'
$R = $Release
if (-not (Test-Path "$R\RemotePlayerServer.exe")) { throw "$R 里没有 RemotePlayerServer.exe。用 -Release 或环境变量 RP_RELEASE_DIR 指定安装目录" }

function Get-State {
    $cfg = Get-Content "$R\config.json" -Raw | ConvertFrom-Json
    $port = if ($cfg.remotePort) { $cfg.remotePort } else { 8688 }
    $info = Invoke-RestMethod "http://127.0.0.1:$($cfg.port)/api/info" -TimeoutSec 5
    $c = [Net.Sockets.TcpClient]::new('127.0.0.1', $port)
    $s = [Net.Security.SslStream]::new($c.GetStream(), $false, { $true })
    $s.AuthenticateAsClient('localhost')
    $fp = ([BitConverter]::ToString([Security.Cryptography.SHA256]::HashData($s.RemoteCertificate.GetRawCertData())) -replace '-', '')
    $s.Dispose(); $c.Dispose()
    [pscustomobject]@{
        Version = $info.version; Api = $info.api
        Libraries = @($cfg.libraries).Count; LibIds = ((@($cfg.libraries).id | Sort-Object) -join ',')
        Devices = @($cfg.devices).Count; DevIds = ((@($cfg.devices).id | Sort-Object) -join ',')
        Port = $cfg.port; HttpsPort = $port; Cert = $fp.Substring(0, 12)
    }
}

$procs = @(Get-Process | Where-Object { $_.Path -like "$R\RemotePlayerServer*.exe" })
if ($procs.Count -ne 1) { throw "找到 $($procs.Count) 个服务进程，不动手" }
$p = $procs[0]
"运行中：pid $($p.Id) $([IO.Path]::GetFileName($p.Path))"
$busy = @(Get-NetTCPConnection -State Established -ErrorAction SilentlyContinue | Where-Object { $_.OwningProcess -eq $p.Id -and $_.RemoteAddress -notin '127.0.0.1', '::1' }).Count
"外部连接：$busy"
$before = Get-State
"重启前：$($before.Version) 库 $($before.Libraries) 设备 $($before.Devices) 证书 $($before.Cert)"
$logLen = (Get-Item "$R\server.log").Length

Stop-Process -Id $p.Id -Force
$p.WaitForExit(10000) | Out-Null
Start-Sleep 1
$n = $null
try { $n = Start-Process "$R\RemotePlayerServer.exe" -WorkingDirectory $R -PassThru } catch { "新服务启动不了：$($_.Exception.Message)" }
$after = $null
if ($n) { foreach ($i in 1..20) { Start-Sleep 1; try { $after = Get-State; break } catch {} } }
if (-not $after) {
    # 新版起不来：别让电脑上没有服务，换回刚才在跑的那份（deploy.ps1 把它改名成了 .old.exe）
    if ($n -and -not $n.HasExited) { Stop-Process -Id $n.Id -Force; $n.WaitForExit(10000) | Out-Null }
    $old = "$R\RemotePlayerServer.old.exe"
    if (Test-Path $old) {
        Start-Process $old -WorkingDirectory $R | Out-Null
        throw '新服务 20 秒内没响应，已换回旧版（RemotePlayerServer.old.exe 在跑）'
    }
    throw '新服务 20 秒内没响应，也没有 .old.exe 可以换回，请手动启动服务'
}
"重启后：pid $($n.Id) $($after.Version) 库 $($after.Libraries) 设备 $($after.Devices) 证书 $($after.Cert)"
$bad = @(foreach ($k in 'Api', 'Libraries', 'LibIds', 'Devices', 'DevIds', 'Port', 'HttpsPort', 'Cert') { if ($before.$k -ne $after.$k) { $k } })
if ($bad) { "不一致：$($bad -join '、')" }
Start-Sleep 5
$fs = [IO.File]::Open("$R\server.log", 'Open', 'Read', 'ReadWrite')
# 新版启动时会把旧日志里的文件名抹掉，日志可能比原来短：那时从头看
$fs.Seek($(if ($fs.Length -ge $logLen) { $logLen } else { 0 }), 'Begin') | Out-Null
$new = ([IO.StreamReader]::new($fs)).ReadToEnd(); $fs.Dispose()
$lines = @($new -split "`n" | Where-Object { $_.Trim() })
$panic = @($lines | Where-Object { $_ -match 'panic' }).Count
$errs = @($lines | Where-Object { $_ -match '(?i)error|fail|fatal' }).Count
"新日志 $($lines.Count) 行；panic $panic，error/fail $errs"
"播放器在开着：$([bool](Get-Process RemotePlayerDesktop -ErrorAction SilentlyContinue))"
if ($bad -or $panic -or $errs) { exit 1 }
