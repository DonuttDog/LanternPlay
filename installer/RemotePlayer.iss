; 留灯电脑版的安装程序（Inno Setup 7，https://jrsoftware.org/isinfo.php）。由 release.ps1 调用：
;   ISCC.exe /DVersion=x.y.z /DStage=<打包好的文件夹> /O<输出文件夹> installer\RemotePlayer.iss
; Stage 里是 RemotePlayerServer.exe、desktop、ffmpeg、licenses 和 RemotePlayer-x.y.z.apk。
;
; 几条规矩：
;   - 装给当前用户，不要管理员权限。会改动系统的（开机自启、防火墙）都让安装的人自己勾，默认不勾；
;     防火墙要管理员，只在勾了它时由系统弹确认。
;   - 数据不放在安装文件夹里（见 server\datadir.go），更新和卸载都不碰；卸载时单独问，默认留着。
;   - 程序文件夹每次更新整个换掉，不留旧版的库。

#ifndef Version
  #error 要用 /DVersion=x.y.z 指定版本
#endif
#ifndef Stage
  #error 要用 /DStage= 指定打包好的文件夹
#endif
#define Name "留灯"
#define Url "https://github.com/DonuttDog/LanternPlay"
#define Server "RemotePlayerServer.exe"
#define Player "desktop\RemotePlayerDesktop.exe"

[Setup]
; AppId 决定是不是同一个程序的更新，永远不要改
AppId={{B0A4B7C2-6C1E-4F0B-9B57-3D2C8E51A7F4}
AppName={#Name}
AppVersion={#Version}
AppVerName={#Name} {#Version}
AppPublisher=RemotePlayer
AppPublisherURL={#Url}
AppSupportURL={#Url}/issues
AppUpdatesURL={#Url}/releases
VersionInfoVersion={#Version}
VersionInfoProductName={#Name}
VersionInfoDescription={#Name} 安装程序
OutputBaseFilename=RemotePlayer-Setup-{#Version}
SetupIconFile=..\android\desktop\icon.ico
UninstallDisplayIcon={app}\{#Player}
UninstallDisplayName={#Name}

PrivilegesRequired=lowest
DefaultDirName={autopf}\RemotePlayer
DisableProgramGroupPage=yes
DisableDirPage=auto
MinVersion=10.0
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
SetupArchitecture=x64

LicenseFile=..\LICENSE
InfoBeforeFile=第三方组件.txt
WizardStyle=modern dynamic
Compression=lzma2/max
SolidCompression=yes
; 播放器的类归档会核对 jar 的修改时间。默认按当地时间存，装到别的时区就对不上，打开会变慢
TimeStampsInUTC=yes
; 自己关（见 PrepareToInstall）：系统的办法只能请窗口关闭，托盘里的服务没有窗口
CloseApplications=no

[Languages]
Name: "zh"; MessagesFile: "compiler:Languages\ChineseSimplified.isl"

[Types]
Name: "full"; Description: "全部安装（推荐）"
Name: "custom"; Description: "自己选"; Flags: iscustom

[Components]
Name: "main"; Description: "留灯：电脑服务、播放器（自带 Java 运行时和 libmpv）、手机 App 安装包"; Types: full custom; Flags: fixed
Name: "ffmpeg"; Description: "FFmpeg：视频缩略图，手机放不了的格式转码（GPL-3.0，不装的话这些用不了）"; Types: full

[Tasks]
Name: "desktopicon"; Description: "在桌面放一个图标"
Name: "autostart"; Description: "登录 Windows 后自动启动，手机随时能连（以后可以在托盘菜单里改）"; Flags: unchecked
Name: "firewall"; Description: "在 Windows 防火墙里放行，只限专用网络（要管理员确认；不选的话第一次运行时 Windows 会自己问）"; Flags: unchecked

[InstallDelete]
; desktop.new 是没来得及换上的旧更新，留着会把刚装的换回去
Type: filesandordirs; Name: "{app}\desktop"
Type: filesandordirs; Name: "{app}\desktop.new"
Type: filesandordirs; Name: "{app}\desktop.old"
Type: filesandordirs; Name: "{app}\licenses"
Type: files; Name: "{app}\ffmpeg\*.dll"; Components: ffmpeg
Type: files; Name: "{app}\RemotePlayer-*.apk"
Type: files; Name: "{app}\RemotePlayer-*-from-*.patch"
Type: files; Name: "{app}\RemotePlayerServer.old.exe"

[Files]
Source: "{#Stage}\{#Server}"; DestDir: "{app}"; Components: main; Flags: ignoreversion
Source: "{#Stage}\RemotePlayer-{#Version}.apk"; DestDir: "{app}"; Components: main; Flags: ignoreversion
Source: "{#Stage}\desktop\*"; DestDir: "{app}\desktop"; Components: main; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#Stage}\licenses\*"; DestDir: "{app}\licenses"; Components: main; Flags: ignoreversion recursesubdirs
Source: "第三方组件.txt"; DestDir: "{app}\licenses"; Components: main; Flags: ignoreversion
Source: "{#Stage}\ffmpeg\*"; DestDir: "{app}\ffmpeg"; Components: ffmpeg; Flags: ignoreversion
; 有它，服务就把数据放在用户文件夹里
Source: "installed.txt"; DestDir: "{app}"; Components: main; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\{#Name}"; Filename: "{app}\{#Player}"
Name: "{autodesktop}\{#Name}"; Filename: "{app}\{#Player}"; Tasks: desktopicon

[Run]
; 播放器会自己把服务带起来
Filename: "{app}\{#Player}"; Description: "打开{#Name}"; Flags: nowait postinstall skipifsilent

[UninstallDelete]
; 服务换播放器时留下的，不在安装记录里
Type: filesandordirs; Name: "{app}\desktop"
Type: filesandordirs; Name: "{app}\desktop.new"
Type: filesandordirs; Name: "{app}\desktop.old"
Type: files; Name: "{app}\desktop.update.lock"

[Code]
const
  RunKey = 'Software\Microsoft\Windows\CurrentVersion\Run';
  PlayerExe = 'RemotePlayerDesktop.exe';
  RunningCode = 3; // setup.go 里的 setupRunning

var
  TasksShown: Boolean; // 看过「附加任务」那一页，没勾才算是要关

{ 让服务程序查或改一项，返回退出码，见 server\setup.go。Exe 可以是还没装好的那份，Dir 是留灯装在哪 }
function Ask(Exe, Dir, What: String): Integer;
begin
  if not Exec(Exe, '-setup ' + What + ' -dir "' + RemoveBackslashUnlessRoot(Dir) + '"', '', SW_HIDE, ewWaitUntilTerminated, Result) then
    Result := -1;
  if Result <> 0 then Log('-setup ' + What + ' 返回 ' + IntToStr(Result));
end;

function Setting(What: String): Boolean;
begin
  Result := Ask(ExpandConstant('{app}\{#Server}'), ExpandConstant('{app}'), What) = 0;
end;

{ 正在上网的网络被 Windows 设成了「公用」：只放行专用网络的话手机还是连不上，而且 Windows 不会再问 }
function OnPublicNetwork: Boolean;
var
  Code: Integer;
begin
  Result := Exec(ExpandConstant('{sys}\WindowsPowerShell\v1.0\powershell.exe'),
    '-NoProfile -NonInteractive -Command "if (Get-NetConnectionProfile | Where-Object { $_.NetworkCategory -eq ''Public'' -and $_.IPv4Connectivity -eq ''Internet'' }) { exit 4 }"',
    '', SW_HIDE, ewWaitUntilTerminated, Code) and (Code = 4);
end;

function AutoStartOn: Boolean;
var
  V: String;
begin
  Result := RegQueryStringValue(HKCU, RunKey, 'RemotePlayer', V) and
    (CompareText(V, '"' + AddBackslash(WizardDirValue) + '{#Server}"') = 0);
end;

procedure CurPageChanged(CurPageID: Integer);
begin
  if (CurPageID = wpSelectTasks) and not TasksShown then begin
    { 开机自启在托盘菜单里也能改：更新时按现在的样子，不按上次安装时选的。命令行里指明了的照命令行 }
    if ExpandConstant('{param:TASKS}{param:MERGETASKS}') = '' then
      if AutoStartOn then WizardSelectTasks('autostart') else WizardSelectTasks('!autostart');
    TasksShown := not WizardSilent;
  end;
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Exe: String;
begin
  Result := '';
  { 用新带来的这份去查：要更新的旧版可能还不会 }
  ExtractTemporaryFile('{#Server}');
  Exe := ExpandConstant('{tmp}\{#Server}');
  if Ask(Exe, WizardDirValue, 'running') <> RunningCode then exit;
  if SuppressibleMsgBox('留灯正在运行，要先关掉才能继续。正在看的手机会断开，装好后再打开就能接着看。', mbConfirmation, MB_OKCANCEL, IDOK) <> IDOK then
    Result := '留灯还开着，没有安装。'
  else if Ask(Exe, WizardDirValue, 'stop') <> 0 then
    Result := '关不掉正在运行的留灯。请在右下角托盘图标上点右键选「退出」，再重新安装。';
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  Code: Integer;
begin
  if CurStep <> ssPostInstall then exit;
  if WizardIsTaskSelected('autostart') then begin
    if not Setting('autostart-on') then
      SuppressibleMsgBox('没能设成自动启动。可以稍后在托盘图标的右键菜单里再打开。', mbError, MB_OK, IDOK);
  end else if TasksShown and AutoStartOn then
    if not Setting('autostart-off') then
      SuppressibleMsgBox('自动启动还开着：要先在托盘菜单里取消「重启后不登录也能连」，再关掉它。', mbInformation, MB_OK, IDOK);
  if WizardIsTaskSelected('firewall') then
    if not Setting('firewall-on') then
      SuppressibleMsgBox('防火墙没有放行（没有得到管理员确认）。第一次运行时 Windows 可能会再问一次，选「允许」手机才连得上。', mbInformation, MB_OK, IDOK)
    else if OnPublicNetwork then
      if SuppressibleMsgBox('防火墙已经放行专用网络，但现在连着的网络被 Windows 当成了「公用网络」，手机还是连不上。' #13#10 #13#10 +
          '如果这是家里的网络，请在网络设置里点开它的属性，改成「专用网络」。现在打开网络设置？', mbConfirmation, MB_YESNO, IDNO) = IDYES then
        ShellExec('open', 'ms-settings:network-status', '', '', SW_SHOWNORMAL, ewNoWait, Code);
end;

{ 播放器自己登记过的：右键「打开方式」、桌面快捷方式。只清指向这里的 }
procedure RemoveShellEntries;
var
  Cmd, Lnk: String;
  Exts: TArrayOfString;
  I: Integer;
  Shell, Link: Variant;
begin
  if RegQueryStringValue(HKCU, 'Software\Classes\Applications\' + PlayerExe + '\shell\open\command', '', Cmd) and
     (Pos(Lowercase(ExpandConstant('{app}\')), Lowercase(Cmd)) > 0) then begin
    RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\Applications\' + PlayerExe);
    if RegGetSubkeyNames(HKCU, 'Software\Classes', Exts) then
      for I := 0 to GetArrayLength(Exts) - 1 do
        if Pos('.', Exts[I]) = 1 then
          RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\' + Exts[I] + '\OpenWithList\' + PlayerExe);
  end;
  Lnk := ExpandConstant('{autodesktop}\{#Name}.lnk');
  if FileExists(Lnk) then
    try
      Shell := CreateOleObject('WScript.Shell');
      Link := Shell.CreateShortcut(Lnk);
      if CompareText(Link.TargetPath, ExpandConstant('{app}\{#Player}')) = 0 then
        DeleteFile(Lnk);
    except
      Log('看不了桌面快捷方式：' + GetExceptionMessage);
    end;
end;

function InitializeUninstall: Boolean;
begin
  Result := True;
  if Ask(ExpandConstant('{app}\{#Server}'), ExpandConstant('{app}'), 'running') = RunningCode then
    Result := SuppressibleMsgBox('留灯正在运行，卸载前要先关掉。现在关掉并继续？', mbConfirmation, MB_YESNO, IDYES) = IDYES;
end;

procedure CurUninstallStepChanged(Step: TUninstallStep);
var
  Server, Player: String;
begin
  if Step = usUninstall then begin
    Setting('stop');
    if not Setting('remove') then
      SuppressibleMsgBox('防火墙规则或「重启后不登录也能连」的计划任务没有删掉（没有得到管理员确认）。留着没有危险，只是用不到了。', mbInformation, MB_OK, IDOK);
    RemoveShellEntries;
  end;
  if Step = usPostUninstall then begin
    Server := ExpandConstant('{localappdata}\RemotePlayer');
    Player := ExpandConstant('{userappdata}\RemotePlayer');
    if not (DirExists(Server) or DirExists(Player)) then exit;
    if SuppressibleMsgBox('程序已经卸载。你的设置和记录还留着，以后重装能接着用：' #13#10 #13#10 +
        Server + #13#10 + Player + #13#10 #13#10 +
        '要把它们也删掉吗？包括媒体库设置、配对的手机、看过什么和看到哪、收藏、缩略图，删了不能恢复。' #13#10 +
        '这台电脑上别处如果还有一份留灯，它的播放记录也在这里。' #13#10 #13#10 +
        '你的视频、音乐、图片和小说不会动。', mbConfirmation, MB_YESNO or MB_DEFBUTTON2, IDNO) = IDYES then begin
      DelTree(Server, True, True, True);
      DelTree(Player, True, True, True);
    end;
  end;
end;
