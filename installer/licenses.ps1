# 把电脑版用到的第三方组件的许可证收成一个文件夹，跟安装程序和压缩包一起发出去。
#   Go 库：照实际编进服务的模块，从模块缓存里取原文
#   播放器的 jar：每一个都要登记在 installer\libraries.txt，新加了依赖没登记许可证就停
#   其余（Skia、ICU、mpv…）：installer\licenses 里的原文
#   Java 运行时自带一份，在 desktop\runtime\legal；FFmpeg 的在 ffmpeg\LICENSE.txt
# 用法：installer\licenses.ps1 -App <播放器文件夹> -Out <输出文件夹>
param([Parameter(Mandatory)][string]$App, [Parameter(Mandatory)][string]$Out)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
if (Test-Path $Out) { Remove-Item $Out -Recurse -Force }
New-Item -ItemType Directory (Join-Path $Out 'go') | Out-Null
Copy-Item (Join-Path $PSScriptRoot 'licenses' '*') $Out
Copy-Item (Join-Path $root 'LICENSE') (Join-Path $Out 'LanternPlay-GPL-3.0.txt')
if (Test-Path (Join-Path $root 'THIRD_PARTY_NOTICES.md')) { Copy-Item (Join-Path $root 'THIRD_PARTY_NOTICES.md') $Out }

Push-Location (Join-Path $root 'server')
try {
    $goos = $env:GOOS; $env:GOOS = 'windows'
    try { $mods = go list -deps -f '{{with .Module}}{{if .Dir}}{{.Path}}|{{.Version}}|{{.Dir}}{{end}}{{end}}' . } finally { $env:GOOS = $goos }
    if ($LASTEXITCODE) { throw 'go list 失败' }
    foreach ($m in $mods | Sort-Object -Unique) {
        $path, $ver, $dir = $m -split '\|', 3
        if (-not $ver) { continue } # 自己的模块
        $files = @(Get-ChildItem $dir -File | Where-Object Name -match '^(LICEN[SC]E|COPYING|NOTICE|PATENTS)(\.(txt|md))?$')
        if (-not ($files | Where-Object Name -match '^(LICEN[SC]E|COPYING)')) { throw "$path 没有许可证文件，不能随包分发" }
        $text = "$path $ver`n" + (($files | ForEach-Object { "`n==== $($_.Name) ====`n`n" + (Get-Content $_ -Raw) }) -join "`n")
        Set-Content (Join-Path $Out 'go' (($path -replace '[/\\]', '_') + '.txt')) $text -Encoding utf8
    }
    $goLicense = Join-Path (go env GOROOT) 'LICENSE'
    Copy-Item $goLicense (Join-Path $Out 'go' 'Go.txt')
} finally { Pop-Location }

# 登记表的写法见 libraries.txt 开头
$names = [ordered]@{}
foreach ($line in Get-Content (Join-Path $PSScriptRoot 'libraries.txt') -Encoding utf8) {
    $side, $lic, $some = $line.Trim() -split ' +'
    if ($side -eq 'desktop') { $names[$lic] = @($names[$lic]) + $some | Where-Object { $_ } }
}
function Pattern($list) { '^(' + (($list | ForEach-Object { [regex]::Escape($_) }) -join '|') + ')-' }
if (-not $names['own'] -or $names.Count -lt 2) { throw 'libraries.txt 里没有电脑播放器的登记' }
$own = (Pattern $names['own']) + '[0-9a-f]+\.jar$'
$names.Remove('own')
$known = [ordered]@{}
foreach ($lic in @($names.Keys)) { $known[$lic] = Pattern $names[$lic] }
$list = foreach ($j in Get-ChildItem (Join-Path $App 'app' '*.jar') | Sort-Object Name) {
    if ($j.Name -match $own) { continue }
    $lic = $known.Keys | Where-Object { $j.Name -match $known[$_] } | Select-Object -First 1
    if (-not $lic) { throw "$($j.Name) 没登记许可证：查清楚能不能随包分发，再加进 installer\libraries.txt" }
    '{0}  {1}' -f $lic.PadRight(10), ($j.Name -replace '-[0-9a-f]{28,32}\.jar$', '')
}
Set-Content (Join-Path $Out '播放器用到的库.txt') (@('电脑播放器用到的库和它们的许可证。原文见这个文件夹里的 Apache-2.0.txt、jsoup.txt。', '') + $list) -Encoding utf8
"许可证：$(@(Get-ChildItem $Out -Recurse -File).Count) 个文件"
