# 发版前的完整测试，一条命令：编译 → 电脑服务 → 电脑播放器 → 手机模拟器（从上一版升级上来再走一遍主要功能），最后出一张表。
# 哪一步没过就停下，截图和日志留在 <工具链>\smoke\runs\<时间>。全过返回 0，否则返回 1。
# 用法：pwsh -NoProfile -File smoke.ps1
#
# 只用测试环境：端口 8697 / 8698、脚本自己生成的测试库、单独的数据目录和单独的模拟器（rp-smoke）；只停自己启动的进程。
# 手机的步骤在 android\smoke（官方的 UI Automator），怎么找控件见 android\app 的 ui\components\Tag.kt。
#
# 参数：
#   -SkipBuild   用上次编好的包（只改了测试脚本时用）
#   -Only        只跑一部分：pc（服务和播放器）或 phone
#   -Steps       只跑手机的这几步，用来重测修好的地方，例如 -Steps t12,t14。前面的配对、留记录和更新照跑，后面的都靠它们
#   -Repeat      和 -Steps 一起用：选的这几步跑几遍，查时好时坏的问题，例如 -Steps t14 -Repeat 5。配对和更新只做一次
#   -Rollback    只测升级再装回：旧版留下数据，升到新版，再退回旧版（手机用旧代码打的、版本号更高的包），每次都核对进度、收藏、看过、私密设置。动过存盘的版本发版前跑
#   -Toolchain   放测试缓存和模拟器数据的目录，不进仓库。依次取：这个参数 → 环境变量 RP_TOOLCHAIN → 和仓库并排的 _toolchain 文件夹 → 仓库里的 .toolchain
#                里面有 env.ps1 的话先运行它（用来设 JAVA_HOME、ANDROID_HOME、PATH）；没有就用系统里已经设好的
#   -OldRepo     上一版的标签和 dist 在哪个仓库里，默认就是这个仓库。只有换过仓库、这里还没有上一版的标签时才要指定；只从那里读源码和安装包
param([switch]$SkipBuild, [ValidateSet('all', 'pc', 'phone')][string]$Only = 'all', [string[]]$Steps = @(), [ValidateRange(1, 20)][int]$Repeat = 1, [switch]$Rollback, [string]$Toolchain = $env:RP_TOOLCHAIN, [string]$OldRepo = $PSScriptRoot)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$root = $PSScriptRoot
# 用 pwsh -File 调用时，t12,t14 是一整个字符串
$Steps = @($Steps -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
if ($Steps) { $Only = 'phone' } elseif ($Repeat -gt 1) { throw '-Repeat 要和 -Steps 一起用' }
if ($Rollback -and ($Steps -or $Only -ne 'all')) { throw '-Rollback 不和 -Only、-Steps 一起用' }
if (-not $Toolchain) { $Toolchain = Join-Path (Split-Path $root) '_toolchain'; if (-not (Test-Path $Toolchain)) { $Toolchain = "$root\.toolchain" } }
if (Test-Path "$Toolchain\env.ps1") { . "$Toolchain\env.ps1" }
if (-not $env:ANDROID_HOME) { throw '没有设 ANDROID_HOME（Android SDK 的位置），见 docs\构建.md' }
$env:ANDROID_USER_HOME = "$Toolchain\android-user"
$env:ANDROID_AVD_HOME = "$Toolchain\android-user\avd"

$cache = "$Toolchain\smoke"             # 测试媒体、旧版安装包，下次接着用
$bin = "$cache\bin"                     # 这次要测的东西；位置固定，防火墙最多问一次
$run = "$cache\runs\$(Get-Date -Format 'yyyyMMdd-HHmmss')"
$media = "$cache\media"
$PORT = 8697; $CODE = '246810'
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"; $serial = 'emulator-5584'
New-Item -ItemType Directory -Force $bin, $run, "$cache\apk" | Out-Null

# ---------- 结果表 ----------

$rows = [Collections.Generic.List[object]]::new()
$clock = [Diagnostics.Stopwatch]::StartNew()
function Add-Row([string]$name, [string]$result, [double]$sec = 0, [string]$note = '') {
    $rows.Add([pscustomobject]@{ 项目 = $name; 结果 = $result; 秒 = [int]$sec; 说明 = $note })
    Write-Host ("{0,6:N0}s  {1}  {2}  {3}" -f $clock.Elapsed.TotalSeconds, $result, $name, $note)
}
function Say([string]$t) { Write-Host ("{0,6:N0}s  {1}" -f $clock.Elapsed.TotalSeconds, $t) }
class Stop : Exception { Stop([string]$m) : base($m) {} }

# 跑一项，记进表里；没过就整个停下
function Test-Step([string]$name, [scriptblock]$body) {
    $t = [Diagnostics.Stopwatch]::StartNew()
    try { $note = "$(& $body)" } catch { Add-Row $name '没过' $t.Elapsed.TotalSeconds $_.Exception.Message; throw [Stop]::new($name) }
    Add-Row $name '通过' $t.Elapsed.TotalSeconds $note
}
function Wait-For([string]$what, [scriptblock]$ok, [int]$sec = 15) {
    $end = (Get-Date).AddSeconds($sec)
    while ($true) {
        $v = try { & $ok } catch { $null }
        if ($v) { return $v }
        if ((Get-Date) -gt $end) { throw "等了 $sec 秒，没等到：$what" }
        Start-Sleep -Milliseconds 300
    }
}

# ---------- 自己启动的进程 ----------

$mine = [Collections.Generic.List[Diagnostics.Process]]::new()
function Start-Mine([string]$exe, [string[]]$arg, [hashtable]$vars = @{}) {
    $i = [Diagnostics.ProcessStartInfo]::new($exe)
    $i.UseShellExecute = $false; $i.CreateNoWindow = $true; $i.WorkingDirectory = $run
    $i.RedirectStandardOutput = $i.RedirectStandardError = $true # 不让它们的输出混进结果
    foreach ($a in $arg) { $i.ArgumentList.Add($a) }
    foreach ($k in $vars.Keys) { $i.Environment[$k] = $vars[$k] }
    $p = [Diagnostics.Process]::Start($i); $p.BeginOutputReadLine(); $p.BeginErrorReadLine(); $mine.Add($p); $p
}
function Stop-Mine { foreach ($p in $mine) { try { if (-not $p.HasExited) { $p.Kill($true); [void]$p.WaitForExit(10000) } } catch {} } }

# ---------- 编译 ----------

function Invoke-Gradle([string]$dir, [string[]]$tasks, [string]$log) {
    Push-Location "$dir\android"
    try { & .\gradlew.bat @tasks --no-daemon --quiet *> $log } finally { Pop-Location }
    if ($LASTEXITCODE) { throw "Gradle 没通过，见 $log" }
}

$version = (Get-Content "$root\VERSION" -Raw).Trim()
$old = git -C $OldRepo tag -l 'v*' | ForEach-Object { $_.Substring(1) } | Where-Object { $_ -match '^\d+\.\d+\.\d+$' -and [version]$_ -le [version]$version } | Sort-Object { [version]$_ } | Select-Object -Last 1
if (-not $old) { throw "$OldRepo 里没有上一版的标签（v 开头），没法测更新。先 git fetch --tags；上一版在别的仓库里就用 -OldRepo 指定" }
# 还没改 VERSION（和上一版一样）：测更新要有个更高的版本号，安装包临时加 1
$new = if ($old -eq $version) { $v = [version]$version; "$($v.Major).$($v.Minor).$($v.Build + 1)" } else { $version }
$oldApk = "$cache\apk\RemotePlayer-$old.apk"
$newApk = "$bin\apk\RemotePlayer-$new.apk"
$player = "$bin\desktop\RemotePlayerDesktop.exe"
$abis = '-Prp.abis=arm64-v8a,x86_64' # 模拟器是 x86_64，正式包只带 arm64

# 手机不让装版本号更低的包，卸载又会清空数据：要退回去，只能用旧代码打一个版本号更高的包更新过去
$back = & { $v = [version]$new; "$($v.Major).$($v.Minor).$($v.Build + 1)" }
$backApk = "$cache\apk\RemotePlayer-$old-as-$back.apk"

function Build-Old([string]$to = $oldApk, [string[]]$as = @()) {
    if (Test-Path $to) { return "用留着的 $(Split-Path $to -Leaf)" }
    $wt = "$cache\src-$old"
    git -C $OldRepo worktree add --detach $wt "v$old" *> "$run\old-worktree.log"; if ($LASTEXITCODE) { throw "取不出 v$old 的源码" }
    try {
        foreach ($f in 'android\app\libs\tsmobile.aar', 'android\local.properties') {
            if (Test-Path "$root\$f") { New-Item -ItemType Directory -Force (Split-Path "$wt\$f") | Out-Null; Copy-Item "$root\$f" "$wt\$f" }
        }
        Invoke-Gradle $wt (@(':app:assembleRelease', $abis) + $as) "$run\build-old.log"
        Copy-Item "$wt\android\app\build\outputs\apk\release\app-release.apk" $to
    } finally { git -C $OldRepo worktree remove --force $wt *>> "$run\old-worktree.log" }
    "编了 $(Split-Path $to -Leaf)，下次不用再编"
}
function Build-New {
    Push-Location "$root\server"
    try { go build -trimpath -ldflags "-H windowsgui -s -w -X main.version=$new" -o "$bin\RemotePlayerServer.exe" .; if ($LASTEXITCODE) { throw 'go build 失败' } } finally { Pop-Location }
    Invoke-Gradle $root @(':app:assembleRelease', ':smoke:assembleDebug', ':desktop:createDistributable', $abis, "-Prp.version=$new") "$run\build.log"
    Remove-Item "$bin\apk", "$bin\desktop" -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory "$bin\apk" | Out-Null
    Copy-Item "$root\android\app\build\outputs\apk\release\app-release.apk" $newApk
    Copy-Item "$root\android\smoke\build\outputs\apk\debug\smoke-debug.apk" "$bin\apk\smoke.apk"
    Copy-Item "$root\android\desktop\build\compose\binaries\main\app\RemotePlayerDesktop" "$bin\desktop" -Recurse
    Invoke-Gradle $root @(':app:apkPatches', "-Prp.patchNew=$newApk", "-Prp.patchOld=$oldApk", "-Prp.patchOut=$bin\apk") "$run\build-patch.log"
    "$old → $new"
}

# ---------- 测试媒体（全部是生成的，做好后一直留着用） ----------

$ffmpeg = @("$Toolchain\ffmpeg\ffmpeg.exe", "$(Split-Path $root)\Release\ffmpeg\ffmpeg.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $ffmpeg) { $ffmpeg = (Get-Command ffmpeg -ErrorAction SilentlyContinue).Source }
function New-Media {
    $done = "$media\完成.txt"; $stamp = '4' # 改了下面的内容就加 1，会重新生成
    if ((Test-Path $done) -and (Get-Content $done -Raw).Trim() -eq $stamp) { return '用上次生成的' }
    if (-not $ffmpeg) { throw '找不到 ffmpeg：装好后加进 PATH，或者放到 <Toolchain>\ffmpeg\ffmpeg.exe' }
    Remove-Item $media -Recurse -Force -ErrorAction SilentlyContinue
    $a = "$media\影音"; $b = "$media\私密"; $c = "$media\随机"
    foreach ($d in "$a\视频", "$a\歌曲", "$a\漫画", "$a\很多图", "$a\小说", "$a\大文件", "$b\机密歌曲") { New-Item -ItemType Directory -Force $d | Out-Null }
    # 带冒号的参数要加引号，不然 PowerShell 会从冒号处拆成两个
    function Make { & $ffmpeg -hide_banner -loglevel error -y @args; if ($LASTEXITCODE) { throw "生成测试媒体失败：$($args[-1])" } }
    function Make-Video([int]$sec, [string]$to) { Make -f lavfi -i "testsrc2=s=640x360:r=25:d=$sec" -f lavfi -i "sine=f=330:d=$sec" '-c:v' libx264 -preset veryfast -pix_fmt yuv420p '-c:a' aac -movflags +faststart $to }
    Make-Video 60 "$a\视频\短片一.mp4"; Make-Video 40 "$a\视频\短片二.mp4"; Make-Video 60 "$b\机密视频.mp4"
    "1`n00:00:00,000 --> 00:01:00,000`n短片一的字幕`n" | Set-Content "$a\视频\短片一.srt" -Encoding utf8
    foreach ($s in @(@(440, "$a\歌曲\第一首.mp3"), @(550, "$a\歌曲\第二首.mp3"), @(660, "$b\机密歌曲\机密一.mp3"))) { Make -f lavfi -i "sine=f=$($s[0]):d=90" '-b:a' 128k $s[1] }
    "[00:00.00]第一句歌词`n[00:40.00]第二句歌词" | Set-Content "$a\歌曲\第一首.lrc" -Encoding utf8
    foreach ($i in 1..6) { Make -f lavfi -i "color=c=0x$('{0:X2}' -f ($i * 35))5080:s=720x1080,drawgrid=w=$($i * 40):h=$($i * 40):c=white" '-frames:v' 1 "$a\漫画\0$i.png" }
    # 随机和排序用：每类两个系列。文件夹先建甲、后建乙，按拼音、按添加时间排出来正好相反
    foreach ($s in '甲', '乙') {
        foreach ($d in "剧\${s}剧", "专辑\${s}专辑", "漫画集\${s}本") { New-Item -ItemType Directory -Force "$c\$d" | Out-Null }
        foreach ($i in 1..2) { Make-Video 20 "$c\剧\${s}剧\${s}剧 第${i}集.mp4"; Make -f lavfi -i "sine=f=$(300 + $i * 100):d=30" '-b:a' 128k "$c\专辑\${s}专辑\${s}专辑$i.mp3" }
        foreach ($i in 1..3) { Make -f lavfi -i "color=c=0x$('{0:X2}' -f ($i * 60))8050:s=720x1080" '-frames:v' 1 "$c\漫画集\${s}本\0$i.png" }
    }
    # 快速滑动用：一张张编号的图，都是同一种少见的颜色，测试看屏幕上有没有它就知道缩略图出来没有
    Make -f lavfi -i 'color=c=0xFF00C0:s=600x600:r=25:d=120' '-q:v' 5 "$a\很多图\%04d.jpg"
    $book = foreach ($i in 1..20) { "第${i}章 测试标题$i"; foreach ($k in 1..40) { "　　这是第${i}章的第${k}段，内容是生成的，只用来测试翻页和朗读。窗外下着雨，屋里亮着灯，他把信收好，又倒了一杯茶。" } }
    $book -join "`r`n" | Set-Content "$a\小说\测试长篇.txt" -Encoding utf8
    ($book -replace '测试标题', '机密标题') -join "`r`n" | Set-Content "$b\机密书.txt" -Encoding utf8
    $zip = [IO.Compression.ZipFile]::Open("$a\小说\测试电子书.epub", 'Create')
    try {
        $put = { param($name, $text, $level = 'Optimal') $w = [IO.StreamWriter]::new($zip.CreateEntry($name, $level).Open()); $w.Write($text); $w.Dispose() }
        & $put 'mimetype' 'application/epub+zip' 'NoCompression'
        & $put 'META-INF/container.xml' '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>'
        & $put 'book.opf' '<?xml version="1.0"?><package version="3.0" xmlns="http://www.idpf.org/2007/opf" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">smoke</dc:identifier><dc:title>测试电子书</dc:title><dc:language>zh</dc:language></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c1"/></spine></package>'
        & $put 'nav.xhtml' '<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body><nav epub:type="toc"><ol><li><a href="c1.xhtml">第一章</a></li></ol></nav></body></html>'
        & $put 'c1.xhtml' "<html xmlns=`"http://www.w3.org/1999/xhtml`"><head><title>第一章</title></head><body><h1>第一章</h1>$('<p>这是电子书的正文，内容是生成的。</p>' * 60)</body></html>"
    } finally { $zip.Dispose() }
    # 断网续传用（192 MB）：要大到断网时还没下完，又要在限时内下得完（模拟器里约 5 MB/秒）；用噪声，接错一个字节校验值就不对
    Make -f lavfi -i 'anoisesrc=r=48000:d=1000:seed=7' -ac 2 '-c:a' pcm_s16le "$a\大文件\大文件.wav"
    $stamp | Set-Content $done -Encoding utf8
    '重新生成'
}

# 测到一半才放进库里的，用来测「新加的」；每次开始前和结束后都删掉，不然下次一开始就在，不算新加的
$added = "$media\随机\剧\甲剧\甲剧 第3集.mp4", "$media\私密\机密新片.mp4"
function Remove-Added { Remove-Item $added -Force -ErrorAction SilentlyContinue }
function Add-Files {
    foreach ($f in $added) { Copy-Item "$media\随机\剧\甲剧\甲剧 第2集.mp4" $f }
    # 等最后一个文件放好几秒后服务才扫描
    [void](Wait-For '服务认出新加的' { $l = (Get-Json 'fresh').libs; $l.'lib-random' -and $l.'lib-secret' -and -not $l.'lib-media' } 60)
}

# ---------- 电脑服务 ----------

$http = [Net.Http.HttpClient]::new(); $http.Timeout = [TimeSpan]::FromSeconds(60)
function Api([string]$path, [hashtable]$q = @{}) {
    # v 是接口版本（server 的 APIVersion），不带会被当成旧客户端
    "http://127.0.0.1:$PORT/api/${path}?v=2" + -join ($q.Keys | ForEach-Object { "&$_=$([Uri]::EscapeDataString($q[$_]))" })
}
function Get-Json([string]$path, [hashtable]$q = @{}) { $http.GetStringAsync((Api $path $q)).GetAwaiter().GetResult() | ConvertFrom-Json }
function Get-ServerLog {
    $f = [IO.File]::Open("$run\server\server.log", 'Open', 'Read', 'ReadWrite'); $r = [IO.StreamReader]::new($f)
    try { $r.ReadToEnd() } finally { $r.Dispose() }
}
function Start-Server {
    New-Item -ItemType Directory -Force "$run\server", "$run\local", "$run\roaming\RemotePlayer" | Out-Null
    Remove-Item "$bin\RemotePlayer-*" -Force -ErrorAction SilentlyContinue # 上次放在服务旁边的安装包
    $lib = { param($id, $name, $path) @{ id = $id; name = $name; path = $path; shareAll = $true; remote = $true } }
    @{ format = 2; port = $PORT; remotePort = $PORT + 1; pairCode = $CODE; ffmpeg = "$ffmpeg"; cacheDir = "$run\server\cache"; thumbJobs = 2; noUPnP = $true; devices = @()
        libraries = @((& $lib 'lib-media' '测试影音' "$media\影音"), (& $lib 'lib-secret' '测试私密' "$media\私密"), (& $lib 'lib-random' '测试随机' "$media\随机")) } | ConvertTo-Json -Depth 5 | Set-Content "$run\server\config.json" -Encoding utf8
    # 先像「开机后还没登录」那样在后台启动，再像登录后那样启动：后台的要退出，由新的接手
    $server = { param($more) Start-Mine "$bin\RemotePlayerServer.exe" (@('-dir', "$run\server") + $more) @{ LOCALAPPDATA = "$run\local" } }
    $back = & $server @('-background')
    [void](Wait-For '后台的服务启动好' { (Get-ServerLog) -match '手机访问地址' })
    [void](& $server @('-notray', '-player'))
    [void](Wait-For '后台的服务让位' { $back.HasExited -and (Get-ServerLog) -match '已从后台服务接手' } 20)
    # 每次启动密钥都会换，等接手的那个写好再读
    [void](Wait-For '接手的服务启动好' { ([regex]::Matches((Get-ServerLog), '手机访问地址')).Count -eq 2 })
    $key = (Get-Content "$run\local\RemotePlayer\local.key" -Raw | ConvertFrom-Json).key
    $http.DefaultRequestHeaders.Add('X-RP-Local', $key)
    $info = Wait-For '服务有响应' { Get-Json 'info' }
    if ($info.version -ne $new -or @($info.roots).Count -ne 3) { throw "版本 $($info.version)，媒体库 $(@($info.roots).Count) 个" }
    [void](Wait-For '媒体库扫完' { @((Get-Json 'list' @{ root = 'lib-media'; path = '视频' }).items).Count -eq 2 })
}
function Test-Media {
    # 缩略图、大图各要两张，同时来
    $want = @('视频/短片一.mp4', '视频/短片二.mp4', '漫画/01.png', '漫画/02.png' | ForEach-Object { Api 'thumb' @{ root = 'lib-media'; path = $_ } }) + (Api 'image' @{ root = 'lib-media'; path = '漫画/03.png' })
    $got = $want | ForEach-Object { $http.GetByteArrayAsync($_) }
    foreach ($g in $got) { $b = $g.GetAwaiter().GetResult(); if ($b.Length -lt 500) { throw "图片只有 $($b.Length) 字节" } }
}
function Test-Transcode {
    # 两个一起转。取一段就够，不等整段转完
    $rs = '视频/短片一.mp4', '视频/短片二.mp4' | ForEach-Object { $http.GetAsync((Api 'transcode' @{ root = 'lib-media'; path = $_; start = '5' }), 'ResponseHeadersRead') }
    foreach ($r in $rs) {
        $r = $r.GetAwaiter().GetResult()
        if ([int]$r.StatusCode -ne 200) { throw "返回 $([int]$r.StatusCode)" }
        $s = $r.Content.ReadAsStream(); $buf = [byte[]]::new(65536); $n = 0
        while ($n -lt 100000 -and ($k = $s.Read($buf, 0, $buf.Length)) -gt 0) { $n += $k }
        $r.Dispose()
        if ($n -lt 100000) { throw "只转出 $n 字节" }
    }
}

# ---------- 电脑播放器 ----------

$pc = "$run\roaming\RemotePlayer"
$pcEnv = @{ APPDATA = "$run\roaming"; LOCALAPPDATA = "$run\local"; RP_INSTANCE_PORT = '18697' }
function Read-Pc([string]$file) { Get-Content "$pc\$file" -Raw | ConvertFrom-Json -AsHashtable }
# 第一次是启动，之后是把命令交给开着的那个
function Send-Player([string]$path) { Start-Mine $player @('--play', 'lib-media', $path) $pcEnv }
function Get-PcPosition { (Read-Pc 'desktop.json').positions['lib-media:视频/短片一.mp4'].posMs }

function Start-Player {
    @{ volume = 0; closeAction = 2; backgroundHintShown = $true } | ConvertTo-Json | Set-Content "$pc\desktop.json" -Encoding utf8
    $script:pcMain = Send-Player '视频/短片一.mp4'
    [void](Wait-For '放过 5 秒并记下进度' { (Get-PcPosition) -gt 5000 } 45)
    [void](Wait-For '进度同步到服务' { (Get-Json 'progress' @{ root = 'lib-media'; path = '视频/短片一.mp4' }).posMs -gt 5000 })
}
function Test-PcMusic {
    foreach ($s in '第一首', '第二首') {
        [void](Send-Player "歌曲/$s.mp3")
        [void](Wait-For "在放「$s」" { (Read-Pc 'desktop.json').recents[0].path -eq "歌曲/$s.mp3" })
    }
}
function Test-PcResume {
    $from = Get-PcPosition
    [void](Send-Player '视频/短片一.mp4')
    [void](Wait-For '从上次的位置接着放' { $p = Get-PcPosition; if ($p -lt $from) { throw '从头放了' }; $p -gt $from + 1000 } 25)
}
function Test-PcReading {
    [void](Send-Player '漫画/03.png')
    [void](Wait-For '记下看到第 3 张' { (Read-Pc 'desktop.json').reading['lib-media:漫画'].path -eq '漫画/03.png' })
    [void](Send-Player '小说/测试长篇.txt')
    [void](Wait-For '打开小说' { (Read-Pc 'novels.json').ContainsKey('lib-media:小说/测试长篇.txt') })
}
function Stop-Player {
    # 打包的 exe 可能再起一个同名的子进程来开窗口
    $ids = @($pcMain.Id) + @(Get-CimInstance Win32_Process -Filter "ParentProcessId=$($pcMain.Id)" | ForEach-Object { $_.ProcessId })
    # 按标题认：刚启动时的启动画面也是窗口，没有标题，关它不会退出
    $w = Get-Process -Id $ids -ErrorAction SilentlyContinue | Where-Object MainWindowTitle | Select-Object -First 1
    if (-not $w) { throw '播放器已经不在了' }
    [void]$w.CloseMainWindow()
    if (-not $w.WaitForExit(15000)) { throw '关了窗口，15 秒还没退出' }
    if (Get-ChildItem $run, "$bin\desktop" -Recurse -Filter 'hs_err*') { throw '有虚拟机崩溃记录' }
    # 没东西要记时不会有这个文件
    if ((Test-Path "$pc\desktop.log") -and (Select-String -Path "$pc\desktop.log" -SimpleMatch '未处理的异常' -Quiet)) { throw 'desktop.log 里有没接住的异常' }
}

# ---------- 手机模拟器 ----------

function Adb { & $adb -s $serial @args 2>&1 }
function Start-Emulator {
    if (-not (Test-Path "$env:ANDROID_AVD_HOME\rp-smoke.ini")) {
        'no' | & "$((Get-ChildItem "$env:ANDROID_HOME\cmdline-tools" -Recurse -Filter avdmanager.bat | Select-Object -First 1).FullName)" create avd -n rp-smoke -k 'system-images;android-35;default;x86_64' -d pixel_6 *> "$run\avd.log"
        if ($LASTEXITCODE) { throw '建模拟器失败，见 avd.log' }
    }
    # adb 的后台服务会一直留着，要和这个脚本的输出脱开，不然调用脚本的一方等不到结束
    (Start-Process $adb 'start-server' -WindowStyle Hidden -PassThru).WaitForExit(20000) | Out-Null
    # 用显卡渲染：默认的软件渲染（SwiftShader）放第二个视频时模拟器会自己退出
    $p = Start-Process "$env:ANDROID_HOME\emulator\emulator.exe" '-avd rp-smoke -port 5584 -gpu host -wipe-data -no-snapshot -no-window -no-audio -no-boot-anim -no-metrics -memory 3072' -WindowStyle Hidden -PassThru -RedirectStandardOutput "$run\emulator.log" -RedirectStandardError "$run\emulator.err.log"
    $mine.Add($p)
}
function Wait-Emulator {
    [void](Wait-For '模拟器开机' { "$(Adb shell getprop sys.boot_completed)".Trim() -eq '1' } 180)
    foreach ($k in 'window_animation_scale', 'transition_animation_scale') { Adb shell settings put global $k 0 | Out-Null }
    Adb shell svc power stayon true | Out-Null
    Adb shell settings put secure immersive_mode_confirmations confirmed | Out-Null # 不弹「正在全屏」的说明，它会挡住返回键
    Adb shell locksettings set-disabled true | Out-Null
    foreach ($a in $oldApk, "$bin\apk\smoke.apk") {
        [void](Wait-For "装上 $(Split-Path $a -Leaf)" { "$(Adb install -r -g $a)" -match 'Success' } 90)
    }
    # 测试按中文找字。模拟器的系统是英文，0.29 起新装的跟着系统走，所以先指定中文
    Adb shell cmd locale set-app-locales app.remoteplayer --user 0 --locales zh-CN | Out-Null
    Adb shell appops set app.remoteplayer REQUEST_INSTALL_PACKAGES allow | Out-Null
    # install -g 连「显示在其他应用上层」也给了。收回：更新后不会自己打开，好检查「已更新」通知
    Adb shell appops set app.remoteplayer SYSTEM_ALERT_WINDOW deny | Out-Null
    Adb shell am wait-for-broadcast-idle | Out-Null # 刚开机一堆系统程序在启动，等它们忙完
    Adb shell input keyevent KEYCODE_HOME | Out-Null
}
$suite = Get-Content "$root\android\smoke\src\main\java\app\remoteplayer\smoke\ReleaseCheck.kt" -Encoding utf8 | Select-String '^    fun (t\d\d_\S+)\(\)' | ForEach-Object { $_.Matches[0].Groups[1].Value }
$tests = $suite # 这次要跑的
if ($Steps) {
    $bad = $Steps | Where-Object { $k = $_; -not ($suite | Where-Object { $_.StartsWith("${k}_") }) }
    if ($bad) { throw "没有这一步：$($bad -join '、')。有的是：$($suite -join '、')" }
    $tests = $suite | Where-Object { $_.Substring(0, 3) -in (@('t01', 't02', 't03') + $Steps) }
    if ($Repeat -gt 1 -and -not ($Steps | Where-Object { $_ -gt 't03' })) { throw '-Repeat 要选更新以后的步骤' }
}
# 跑一个测试类，边跑边记。am instrument 的输出是一行一个状态：1 开始，0 通过，-2 没过，-4 没跑
function Invoke-Phone([string]$class, [string]$skip = '^t0[12]_', [string]$mark = '') {
    $big = Get-Item "$media\影音\大文件\大文件.wav"
    $md5 = (Get-FileHash $big -Algorithm MD5).Hash.ToLower()
    $what = "app.remoteplayer.smoke.$class"
    if ($Steps -and $class -eq 'ReleaseCheck') { $what = ($tests | Where-Object { $_ -notmatch $skip } | ForEach-Object { "$what#$_" }) -join ',' }
    $s = @{ test = ''; stack = ''; bad = $false; t = [Diagnostics.Stopwatch]::StartNew(); in = '' }
    & $adb -s $serial shell timeout 900 am instrument -r -w -e class $what -e old $old -e new $new -e server "10.0.2.2:$PORT" -e code $CODE -e bigSize $big.Length -e bigMd5 $md5 app.remoteplayer.smoke/androidx.test.runner.AndroidJUnitRunner 2>&1 | Tee-Object "$run\$class.log" | ForEach-Object {
        $l = "$_"
        if ($l -match '^INSTRUMENTATION_STATUS: (\w+)=(.*)$') { $s.in = $Matches[1]; $s[$s.in] = $Matches[2] }
        elseif ($l -match '^INSTRUMENTATION_STATUS_CODE: (-?\d+)') {
            $name = '手机：' + ($s.test -replace '^t\d\d_', '') + $mark
            switch ($Matches[1]) {
                '1' { $s.t.Restart(); $s.stack = '' }
                '0' { Add-Row $name '通过' $s.t.Elapsed.TotalSeconds; $s.last = $s.test }
                '-2' { Add-Row $name '没过' $s.t.Elapsed.TotalSeconds ($s.stack -replace '^[\w.]+(Error|Exception): '); $s.bad = $true; $s.last = $s.test }
            }
        }
        elseif ($l -match 'shortMsg=(.*)') { $s.crash = $Matches[1] }
    }
    if ($s.bad) { throw [Stop]::new($class) }
    if ($s.crash -or $s.last -ne $s.test -or -not $s.last) { Add-Row "手机：$($s.test -replace '^t\d\d_', '')" '没过' $s.t.Elapsed.TotalSeconds "测试没跑完 $($s.crash)"; throw [Stop]::new($class) }
}
function Test-NoCrash {
    $l = Adb logcat -d -b main -b system -b crash
    if ($l -match 'Process: app\.remoteplayer,|ANR in app\.remoteplayer |>>> app\.remoteplayer <<<') { throw '日志里有崩溃或卡死' }
}
function Save-Phone {
    if ("$(& $adb devices)" -notmatch $serial) { return }
    Adb logcat -d -b main -b system -b crash > "$run\logcat.txt"
    Adb pull /sdcard/Android/data/app.remoteplayer.smoke/files "$run\phone" | Out-Null # adb 建不了中文名的文件夹
}

# ---------- 升级再装回（-Rollback） ----------

# 列表里的一条写成一行，字段按名字排：两个版本写的先后可能不同
function Format-Data($v) {
    if ($v -isnot [Collections.IDictionary]) { return ($v | ConvertTo-Json -Compress -Depth 20) }
    '{' + (($v.Keys | Sort-Object | ForEach-Object { "`"$_`":$(Format-Data $v[$_])" }) -join ',') + '}'
}
# 把一份数据拆成「哪一项 = 什么值」。列表不看先后，一整条算一项
function Expand-Data($v, [string]$at, [hashtable]$to) {
    if ($v -is [Collections.IDictionary]) { foreach ($k in $v.Keys) { Expand-Data $v[$k] "$at/$k" $to } }
    elseif ($v -is [Collections.IList]) { foreach ($x in $v) { $to["$at[$(Format-Data $x)]"] = $true } }
    else { $to[$at] = $v }
}
function Read-Data([string]$dir) {
    $to = @{}
    foreach ($f in Get-ChildItem $dir -File | Where-Object Extension -in '.json', '.xml') {
        $text = Get-Content $f -Raw -Encoding utf8
        if (-not $text) { continue } # 没有这个文件
        if ($f.Extension -eq '.json') { Expand-Data ($text | ConvertFrom-Json -AsHashtable -DateKind String) $f.Name $to; continue }
        foreach ($n in ([xml]$text).map.ChildNodes) {
            if ($n.LocalName -eq 'set') { foreach ($x in $n.ChildNodes) { $to["$($f.Name)/$($n.name)[$($x.InnerText)]"] = $true } }
            else { $to["$($f.Name)/$($n.GetAttribute('name'))"] = if ($n.LocalName -eq 'string') { $n.InnerText } else { $n.GetAttribute('value') } }
        }
    }
    $to
}
# 两份数据哪里不一样；$allow 是说得清原因、可以变的（正则）
function Compare-Data([string]$from, [string]$to, [string[]]$allow = @()) {
    $a = Read-Data $from; $b = Read-Data $to
    if ($a.Count -lt 10) { throw "$from 里没有数据" }
    $bad = @(foreach ($k in @($a.Keys) + @($b.Keys | Where-Object { -not $a.ContainsKey($_) }) | Sort-Object) {
        if ($allow | Where-Object { $k -match $_ }) { continue }
        if (-not $b.ContainsKey($k)) { "少了 $k" } elseif (-not $a.ContainsKey($k)) { "多了 $k" } elseif ("$($a[$k])" -cne "$($b[$k])") { "$k：$($a[$k]) → $($b[$k])" }
    })
    if ($bad) { $bad | Set-Content "$to\和上一步不同.txt" -Encoding utf8; throw "$($bad.Count) 项不一样，见 $to\和上一步不同.txt。第一项：$($bad[0])" }
    "$($a.Count) 项都对"
}

# 版本从源码编的话和发出去的不是同一份，所以电脑播放器用发布时留在 dist 里的
function Get-OldPlayer {
    $main = Split-Path (git -C $root rev-parse --path-format=absolute --git-common-dir) # 在 worktree 里跑时，dist 在主目录
    $zip = @("$root\dist\$old\RemotePlayer-PC-$old-windows.zip", "$OldRepo\dist\$old\RemotePlayer-PC-$old-windows.zip", "$main\dist\$old\RemotePlayer-PC-$old-windows.zip") | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $zip) { throw "找不到 $old 发布的电脑播放器（dist\$old）" }
    $to = "$run\old-pc"; Expand-Archive $zip $to
    "$to\desktop\RemotePlayerDesktop.exe"
}

# 电脑播放器：0.27.0 的样子。放视频、看漫画、看小说由旧版自己记，这里补上点不到的：收藏、看过、下一集、长音频、私密库
function New-PcData {
    $now = [DateTimeOffset]::Now.ToUnixTimeMilliseconds() - 600000
    $salt = [byte[]](1..16)
    $hash = [Security.Cryptography.Rfc2898DeriveBytes]::Pbkdf2('2468', $salt, 120000, 'SHA256', 32)
    @{
        format = 1; volume = 0; closeAction = 2; backgroundHintShown = $true; themeMode = 'LIGHT'; lastVolume = 33; subScale = 1.2
        positions = @{ 'lib-media:视频/短片二.mp4' = @{ posMs = 15000; durMs = 40000; at = $now }; 'lib-secret:机密视频.mp4' = @{ posMs = 21000; durMs = 60000; at = $now } }
        watched = @('lib-random:剧/甲剧/甲剧 第1集.mp4')
        nextUp = @{ 'lib-random:剧/甲剧' = @{ path = '剧/甲剧/甲剧 第2集.mp4'; time = $now } }
        reading = @{ 'lib-random:漫画集/甲本' = @{ path = '漫画集/甲本/02.png'; index = 1; count = 3; updated = $now } }
        listening = @{ 'lib-media:大文件/大文件.wav' = @{ posMs = 400000; durMs = 1000000; at = $now } }
        favorites = @(@{ root = 'lib-media'; path = '歌曲'; name = '歌曲'; folder = $true }, @{ root = 'lib-secret'; path = '机密歌曲'; name = '机密歌曲'; folder = $true })
        offContinue = @{ 'lib-random:漫画集/乙本' = $now }
        sorts = @{ 'lib-random' = @{ by = 'PINYIN'; desc = $true } }
        # 没放开「最近」时，0.27.0 会把私密库的留在这里，新版打开时搬去 private.json
        recents = @(@{ root = 'lib-secret'; path = '机密视频.mp4'; name = '机密视频.mp4'; at = $now; title = '测试私密' })
    } | ConvertTo-Json -Depth 6 | Set-Content "$pc\desktop.json" -Encoding utf8
    @{ roots = @{ 'lib-secret' = "$media\私密".Replace('\', '/') }; salt = [Convert]::ToBase64String($salt); hash = [Convert]::ToBase64String($hash); allow = @('progress', 'capture'); lockDelaySec = 300; hideEntry = $false } |
        ConvertTo-Json | Set-Content "$pc\privacy.json" -Encoding utf8
    @{ picks = @(@{ root = 'lib-secret'; path = '机密书.txt'; name = '机密书.txt'; type = 'book'; added = $now }) } | ConvertTo-Json -Depth 4 | Set-Content "$pc\private.json" -Encoding utf8
}
# 打开播放器等它读完数据；$todo 是开着时要做的。关掉时它会把数据整份写一遍
function Use-Player([string]$exe, [string]$save, [scriptblock]$todo = {}) {
    $script:player = $exe
    $script:pcMain = Start-Mine $exe @() $pcEnv
    [void](Wait-For '播放器窗口出来' {
        $ids = @($pcMain.Id) + @(Get-CimInstance Win32_Process -Filter "ParentProcessId=$($pcMain.Id)" | ForEach-Object ProcessId)
        Get-Process -Id $ids -ErrorAction SilentlyContinue | Where-Object MainWindowTitle
    } 45)
    Start-Sleep 5
    & $todo
    Stop-Player
    Copy-Item $pc "$run\$save" -Recurse
}
function Watch-More([int]$sec) {
    $from = try { Get-PcPosition } catch { 0 }
    [void](Send-Player '视频/短片一.mp4')
    $until = $from + $sec * 1000 # 先算好：等的时候 $sec 是 Wait-For 自己的超时
    [void](Wait-For "又放了 $sec 秒" { (Get-PcPosition) -gt $until } 45)
}
$pcFree = '^desktop\.json/(window|openWith)', '^desktop\.json/language$' # 和记录无关，每次打开都可能变；语言另外查
# 0.28 以前没有语言这一项：升级后第一次打开要记成中文，不跟着系统变。旧版会把它丢掉，所以装回后不查
function Assert-Chinese([string]$file) {
    if ((Get-Content $file -Raw) -notmatch '"language"\s*(:\s*"|>\s*)zh-CN') { throw "升级后没有保持中文，见 $file" }
}

# 手机：先关掉 App，再把数据文件抄出来
function Save-PhoneData([string]$name) {
    Adb shell am force-stop app.remoteplayer | Out-Null
    $to = "$run\$name"; New-Item -ItemType Directory -Force $to | Out-Null
    foreach ($f in 'files/store.json', 'files/novels.json', 'files/private.json', 'files/queue.json', 'files/queue-spot.json', 'no_backup/downloads.json', 'no_backup/follows.json', 'shared_prefs/settings.xml', 'shared_prefs/privacy.xml') {
        # base64：直接从 adb 的输出里取，中文会被按别的编码解
        $b = "$(Adb shell "su 0 sh -c 'test -f /data/data/app.remoteplayer/$f && base64 /data/data/app.remoteplayer/$f'")" -replace '\s'
        if ($b) { [IO.File]::WriteAllBytes("$to\$(Split-Path $f -Leaf)", [Convert]::FromBase64String($b)) }
    }
    if (-not (Test-Path "$to\store.json")) { throw '没取到手机上的数据' }
}
function Install-Phone([string]$apk, [string]$want) {
    $r = "$(Adb install -r $apk)"; if ($r -notmatch 'Success') { throw "装不上 ${want}：$r" }
    if ("$(Adb shell dumpsys package app.remoteplayer)" -notmatch "versionName=$([regex]::Escape($want))") { throw "装上的不是 $want" }
}
# 每次打开都可能变的：查更新的时间、连接地址、私密库图片上次用的时间
$phoneFree = '^settings\.xml/(language$|lastGithubCheck|serverUrl|remoteHosts|remotePort|pcLibraries|tailnetHosts)', '^privacy\.xml/lastUse'

function Test-Rollback {
    Test-Step '电脑：旧版留下数据' {
        New-PcData; $script:oldPlayer = Get-OldPlayer; $script:newPlayer = "$bin\desktop\RemotePlayerDesktop.exe"
        Use-Player $oldPlayer 'pc-1-旧版' { Watch-More 6; Test-PcReading; Start-Sleep 2 }
    }
    Test-Step '电脑：升级后数据都在' {
        Use-Player $newPlayer 'pc-2-升级后'
        $moved = 'desktop\.json/recents\[.*"lib-secret"', '^private\.json/recents\['
        $n = Compare-Data "$run\pc-1-旧版" "$run\pc-2-升级后" (@($pcFree) + $moved)
        if ("$(Get-Content "$run\pc-2-升级后\desktop.json" -Raw | ConvertFrom-Json | ForEach-Object { $_.recents.root })" -match 'lib-secret') { throw '私密库的「最近」还留在普通记录里' }
        if ("$(Get-Content "$run\pc-2-升级后\private.json" -Raw | ConvertFrom-Json | ForEach-Object { $_.recents.path })" -notmatch '机密视频') { throw '私密库的「最近」没搬到私密页' }
        Assert-Chinese "$run\pc-2-升级后\desktop.json"
        "$n，私密库的「最近」搬到了私密页，还是中文"
    }
    Test-Step '电脑：新版再记一些' {
        Use-Player $newPlayer 'pc-3-新版用过' { Watch-More 6 }
        Compare-Data "$run\pc-2-升级后" "$run\pc-3-新版用过" (@($pcFree) + '短片一', '^desktop\.json/queue', '^queue\.json')
    }
    # 装回前先备份：就是 pc-3-新版用过
    Test-Step '电脑：装回旧版数据都在' {
        Use-Player $oldPlayer 'pc-4-装回旧版'
        Compare-Data "$run\pc-3-新版用过" "$run\pc-4-装回旧版" $pcFree
    }
    Wait-Emulator
    Invoke-Phone 'OldVersion'
    Invoke-Phone 'RollbackOld'
    Invoke-Phone 'RollbackLook' -mark "（$old）"
    Save-PhoneData '手机-1-旧版'
    Test-Step '手机：升级后文件没变' {
        Install-Phone $newApk $new
        Adb shell am start -W -n app.remoteplayer/.MainActivity | Out-Null; Start-Sleep 6
        Save-PhoneData '手机-2-升级后'
        Assert-Chinese "$run\手机-2-升级后\settings.xml"
        "$(Compare-Data "$run\手机-1-旧版" "$run\手机-2-升级后" $phoneFree)，还是中文"
    }
    Invoke-Phone 'RollbackLook' -mark "（升到 $new）"
    Invoke-Phone 'RollbackNew'
    Save-PhoneData '手机-3-新版用过'
    Test-Step '手机：新版只多了刚记的' {
        Compare-Data "$run\手机-2-升级后" "$run\手机-3-新版用过" (@($phoneFree) + '短片一', '^store\.json/(queue|recents|reading/lib-media:漫画)', '^store\.json/favorites\[.*"小说"', '^queue')
    }
    Test-Step '手机：备份后退回旧代码' {
        Adb shell "su 0 tar -czf /sdcard/Download/rp-backup.tgz -C /data/data/app.remoteplayer files shared_prefs no_backup/downloads.json" | Out-Null
        Adb pull /sdcard/Download/rp-backup.tgz "$run\手机备份.tgz" | Out-Null
        if (-not (Test-Path "$run\手机备份.tgz") -or (Get-Item "$run\手机备份.tgz").Length -lt 1000) { throw '没备份成' }
        Install-Phone $backApk $back
        Adb shell am start -W -n app.remoteplayer/.MainActivity | Out-Null; Start-Sleep 6
        Save-PhoneData '手机-4-退回旧代码'
        Compare-Data "$run\手机-3-新版用过" "$run\手机-4-退回旧代码" $phoneFree
    }
    Invoke-Phone 'RollbackLook' -mark "（退回 $old 的代码）"
    Test-Step '手机：没有崩溃' { Test-NoCrash }
}

# ---------- 开始 ----------

$pcSteps = '服务：后台启动、登录后交接、扫描', '服务：缩略图和图片', '服务：两个同时转码', '播放器：放视频、记进度、同步', '播放器：音乐', '播放器：接着上次的位置放', '播放器：漫画和小说', '播放器：退出，没有崩溃'
$plan = @('编译和测试媒体') + $(if ($Only -ne 'phone') { $pcSteps }) + $(if ($Only -ne 'pc') { @($tests | ForEach-Object { '手机：' + ($_ -replace '^t\d\d_', '') }) + '服务：认出新加的文件' + '手机：更新用的是差异包' + '手机：没有崩溃' + '服务：手机在用时不让电脑睡' }) + '服务：日志里没有 panic'
if ($Rollback) { $plan = @('编译和测试媒体'); $suite = @() }
$ok = $false
try {
    # 变量名不分大小写：循环变量叫 $port 会把上面的 $PORT 改掉
    foreach ($n in $PORT, ($PORT + 1)) { if (Get-NetTCPConnection -LocalPort $n -State Listen -ErrorAction SilentlyContinue) { throw "端口 $n 有别的测试在用，等它用完" } }
    if ($Only -ne 'pc' -and (Get-Process 'qemu-system*' -ErrorAction SilentlyContinue)) { throw '有别的模拟器在跑，等它用完' }
    $free = (Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory / 1MB
    if ($free -lt 6) { throw ('空闲内存只有 {0:N1} GB，不到 6 GB，先不跑' -f $free) }

    Test-Step '编译和测试媒体' {
        $m = New-Media
        if ($SkipBuild) { "测试媒体$m，安装包用上次的" } else { "测试媒体$m，$(Build-Old)，$(if ($Rollback) { "$(Build-Old $backApk @("-Prp.version=$back"))，" })$(Build-New)" }
    }
    # 模拟器开机要一分钟左右，这段时间先测电脑
    if ($Only -ne 'pc') { Start-Emulator }
    Remove-Added
    if ($Rollback) { Start-Server; Test-Rollback }
    elseif ($Only -eq 'phone') { Start-Server } else {
        Test-Step '服务：后台启动、登录后交接、扫描' { Start-Server }
        Test-Step '服务：缩略图和图片' { Test-Media }
        Test-Step '服务：两个同时转码' { Test-Transcode }
        Test-Step '播放器：放视频、记进度、同步' { Start-Player }
        Test-Step '播放器：音乐' { Test-PcMusic }
        Test-Step '播放器：接着上次的位置放' { Test-PcResume }
        Test-Step '播放器：漫画和小说' { Test-PcReading }
        Test-Step '播放器：退出，没有崩溃' { Stop-Player }
    }
    if ($Only -ne 'pc' -and -not $Rollback) {
        Wait-Emulator
        Say '模拟器好了，开始测手机'
        Invoke-Phone 'OldVersion'
        Test-Step '服务：认出新加的文件' { Add-Files }
        # 旧版的记录都有了，这时才把新版放到服务旁边，手机下次打开会提示更新
        Copy-Item $newApk, "$bin\apk\RemotePlayer-$new-from-$old.patch" $bin
        Invoke-Phone 'ReleaseCheck'
        for ($k = 2; $k -le $Repeat; $k++) { Invoke-Phone 'ReleaseCheck' '^t0[123]_' "（第 $k 遍）" }
        Test-Step '手机：更新用的是差异包' {
            $l = Get-ServerLog
            if ($l -notmatch '/api/app/patch -> 200') { throw '没下差异包' }
            if ($l -match '/api/app/apk ->') { throw '又下了整包' }
        }
        Test-Step '手机：没有崩溃' {
            Test-NoCrash
        }
    }
    if ($Only -ne 'pc' -and -not $Rollback) {
        # 每 10 秒看一次有没有人在用；手机测试跑了几分钟，早该记下了
        Test-Step '服务：手机在用时不让电脑睡' { if ((Get-ServerLog) -notmatch '先不让电脑自动睡眠') { throw '没有拦住自动睡眠，见 server.log' } }
    }
    Test-Step '服务：日志里没有 panic' { if ((Get-ServerLog) -match '(?i)panic|fatal error') { throw '有 panic，见 server.log' } }
    $ok = $true
} catch {
    if ($_.Exception -isnot [Stop]) { Add-Row '准备' '没过' 0 $_.Exception.Message; $_ | Out-String | Set-Content "$run\error.txt" -Encoding utf8 }
    try { Save-Phone } catch {}
} finally {
    if ("$(& $adb devices)" -match $serial -and $Only -ne 'pc') { Adb emu kill | Out-Null; Start-Sleep 3 }
    Stop-Mine
    Remove-Added
    Remove-Item "$bin\RemotePlayer-*" -Force -ErrorAction SilentlyContinue
}

foreach ($n in $plan) { if ($n -notin $rows.项目) { $rows.Add([pscustomobject]@{ 项目 = $n; 结果 = '没测'; 秒 = 0; 说明 = '前面没过，没跑到' }) } }
foreach ($n in $suite | Where-Object { $_ -notin $tests }) { $rows.Add([pscustomobject]@{ 项目 = '手机：' + ($n -replace '^t\d\d_', ''); 结果 = '没测'; 秒 = 0; 说明 = '这次没选' }) }
if (-not $Rollback) { foreach ($n in '真手机（锁屏、耳机、真的语音引擎）', '不在家（HTTPS、组网）和播放缓存', '追剧', '更新时退回整包', '电脑播放器的界面操作（按钮、桌面歌词、托盘）') { $rows.Add([pscustomobject]@{ 项目 = $n; 结果 = '没测'; 秒 = 0; 说明 = '脚本不包括' }) } }
$sum = "留灯 $old → $new：通过 $(@($rows | Where-Object 结果 -eq '通过').Count)，没过 $(@($rows | Where-Object 结果 -eq '没过').Count)，没测 $(@($rows | Where-Object 结果 -eq '没测').Count)，用时 {0:N1} 分钟" -f $clock.Elapsed.TotalMinutes
$table = @("| 结果 | 项目 | 秒 | 说明 |", "|---|---|---|---|") + ($rows | ForEach-Object { "| $($_.结果) | $($_.项目) | $($_.秒) | $($_.说明 -replace '\|', '/') |" })
@("# $sum", '') + $table | Set-Content "$run\结果.md" -Encoding utf8
''; $table; ''; $sum; "记录在 $run"
Get-ChildItem "$cache\runs" -Directory | Sort-Object Name -Descending | Select-Object -Skip 5 | Remove-Item -Recurse -Force
exit $(if ($ok) { 0 } else { 1 })
