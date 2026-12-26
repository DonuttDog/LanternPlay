# 把文件夹临时映射成一个盘符，在里面跑一段：有的工具会把所在的完整路径写进产物，这样写进去的只是「R:\…」。
#   . installer\neutral-drive.ps1; Use-NeutralDrive <文件夹> { param($d) … }    $d 是「R:」这样的盘符，用完自动去掉
function Use-NeutralDrive([string]$dir, [scriptblock]$body) {
    $used = [IO.DriveInfo]::GetDrives() | ForEach-Object { $_.Name.Substring(0, 1) }
    $d = 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z', 'Q', 'P', 'O', 'N', 'M' | Where-Object { $_ -notin $used } | Select-Object -First 1
    if (-not $d) { throw '没有空的盘符，没法用中性的路径打包' }
    subst "${d}:" (Resolve-Path $dir).ProviderPath.TrimEnd('\')
    if ($LASTEXITCODE) { throw "subst ${d}: 失败" }
    try { & $body "${d}:" } finally { subst "${d}:" /D }
}
