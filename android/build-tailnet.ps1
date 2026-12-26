# 生成内置组网（Tailscale）的安卓库 app/libs/tsmobile.aar。
# 源码在 server/mobile/tsmobile 与 server/internal/tailnet；改了它们或升级 tailscale.com 后重新运行。
# 需要：Go、Android NDK（ANDROID_NDK_HOME）、gomobile（go install golang.org/x/mobile/cmd/gomobile@latest 和 gobind）。
$ErrorActionPreference = 'Stop'
$out = Join-Path $PSScriptRoot 'app\libs\tsmobile.aar'
New-Item -ItemType Directory -Force (Split-Path $out) | Out-Null
. "$PSScriptRoot\..\installer\neutral-drive.ps1"
# 库里会记下 server 的完整路径（-trimpath 管不到）：从临时的盘符编，不把源码在哪带出去
Use-NeutralDrive (Split-Path $PSScriptRoot) {
    param($d)
    Push-Location "$d\server"
    try {
        gomobile bind -target "android/arm64,android/amd64" -androidapi 26 -javapkg app.remoteplayer.go `
            -ldflags "-s -w" -trimpath -o $out ./mobile/tsmobile
        if ($LASTEXITCODE -ne 0) { throw "gomobile bind 失败" }
    } finally { Pop-Location }
}
& "$PSScriptRoot\..\installer\check-paths.ps1" -Path $out
"已生成 $out（$([int]((Get-Item $out).Length / 1MB)) MB）"
