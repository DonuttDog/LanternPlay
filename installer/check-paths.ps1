# 查打好的东西里有没有带上这台电脑的路径（源码所在的文件夹和它的上一层、用户文件夹、工具在哪），有就停下。
# 文件夹会整个查，zip、apk、aar、jar 会打开查里面的每个文件。只报哪个文件里有，不打印路径。
# 太短的路径（D:\ab 这样）不查，在压缩过的数据里会碰巧出现。
# 用法：installer\check-paths.ps1 -Path <文件或文件夹>,… [-Find <要找的路径>,…]
param(
    [Parameter(Mandatory)][string[]]$Path,
    [string[]]$Find = @((Split-Path $PSScriptRoot), (Split-Path (Split-Path $PSScriptRoot)), $env:USERPROFILE, $env:GRADLE_USER_HOME, $env:ANDROID_HOME, $env:JAVA_HOME)
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$latin = [Text.Encoding]::Latin1
# 反斜杠、正斜杠、源码里转义过的双反斜杠，再加 UTF-8、UTF-16 和中文 Windows 的 GBK 各一份
[Text.Encoding]::RegisterProvider([Text.CodePagesEncodingProvider]::Instance)
$encodings = [Text.UTF8Encoding]::new($false), [Text.Encoding]::Unicode, [Text.Encoding]::GetEncoding(936)
$needles = @(foreach ($f in $Find | Where-Object { $_ } | ForEach-Object { $_.TrimEnd('\', '/') } | Where-Object { $_.Length -gt 5 } | Sort-Object -Unique) {
    foreach ($v in $f, $f.Replace('\', '/'), $f.Replace('\', '\\')) { foreach ($e in $encodings) { $latin.GetString($e.GetBytes($v)) } }
}) | Sort-Object -Unique
if (-not $needles) { throw '没有要找的路径' }

$bad = [Collections.Generic.List[string]]::new()
$script:count = 0
function Test-Bytes([byte[]]$bytes, [string]$name) {
    $script:count++
    $s = $latin.GetString($bytes)
    foreach ($n in $needles) { if ($s.Contains($n, [StringComparison]::OrdinalIgnoreCase)) { $bad.Add($name); break } }
    if ($name -match '\.(zip|apk|aar|jar)$') {
        $zip = [IO.Compression.ZipArchive]::new([IO.MemoryStream]::new($bytes))
        try {
            foreach ($e in $zip.Entries | Where-Object Length) {
                $m = [IO.MemoryStream]::new([int]$e.Length); $r = $e.Open()
                try { $r.CopyTo($m) } finally { $r.Dispose() }
                Test-Bytes $m.ToArray() "$name > $($e.FullName)"
            }
        } finally { $zip.Dispose() }
    }
}
foreach ($p in $Path) {
    $root = (Resolve-Path $p).ProviderPath
    foreach ($f in Get-ChildItem $root -Recurse -File) { Test-Bytes ([IO.File]::ReadAllBytes($f.FullName)) ([IO.Path]::GetRelativePath((Split-Path $root), $f.FullName)) }
}
if ($bad.Count) { throw "$($bad.Count) 个文件里带着这台电脑的路径，不能发布：`n$($bad -join "`n")" }
"没有带上本机路径：查了 $($script:count) 个文件"
