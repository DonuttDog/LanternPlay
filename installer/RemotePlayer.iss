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
; 两种语言的程序名。开始菜单和桌面的图标按安装时的语言起名，换语言重装、卸载时两个都认
#define NameZh "留灯"
#define NameEn "LanternPlay"
#define Url "https://github.com/DonuttDog/LanternPlay"
#define Server "RemotePlayerServer.exe"
#define Player "desktop\RemotePlayerDesktop.exe"

[Setup]
; AppId 决定是不是同一个程序的更新，永远不要改
AppId={{B0A4B7C2-6C1E-4F0B-9B57-3D2C8E51A7F4}
AppName={cm:Name}
AppVersion={#Version}
AppVerName={cm:Name} {#Version}
AppPublisher=RemotePlayer
AppPublisherURL={#Url}
AppSupportURL={#Url}/issues
AppUpdatesURL={#Url}/releases
VersionInfoVersion={#Version}
; 文件属性里只能写一种，不随语言变
VersionInfoProductName={#NameEn}
VersionInfoDescription={#NameEn} Setup
OutputBaseFilename=RemotePlayer-Setup-{#Version}
SetupIconFile=..\android\desktop\icon.ico
UninstallDisplayIcon={app}\{#Player}
UninstallDisplayName={cm:Name}

PrivilegesRequired=lowest
DefaultDirName={autopf}\RemotePlayer
DisableProgramGroupPage=yes
DisableDirPage=auto
MinVersion=10.0
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
SetupArchitecture=x64

LicenseFile=..\LICENSE
WizardStyle=modern dynamic
Compression=lzma2/max
SolidCompression=yes
; 自己关（见 PrepareToInstall）：系统的办法只能请窗口关闭，托盘里的服务没有窗口
CloseApplications=no

; 不问用哪种语言：跟随系统，没有对应的用第一个（英文）；更新时沿用上次的（UsePreviousLanguage 默认开着）
ShowLanguageDialog=no

[Languages]
; 名字存在安装记录里，更新时靠它沿用语言，不要改。加语言见 docs\翻译.md
Name: "en"; MessagesFile: "compiler:Default.isl,en.isl"; InfoBeforeFile: "third-party.txt"
Name: "zh"; MessagesFile: "compiler:Languages\ChineseSimplified.isl,zh.isl"; InfoBeforeFile: "第三方组件.txt"

[Types]
Name: "full"; Description: "{cm:TypeFull}"
Name: "custom"; Description: "{cm:TypeCustom}"; Flags: iscustom

[Components]
Name: "main"; Description: "{cm:MainPart}"; Types: full custom; Flags: fixed
Name: "ffmpeg"; Description: "{cm:FFmpegPart}"; Types: full

[Tasks]
Name: "desktopicon"; Description: "{cm:DesktopIcon}"
Name: "autostart"; Description: "{cm:AutoStart}"; Flags: unchecked
Name: "firewall"; Description: "{cm:Firewall}"; Flags: unchecked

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
; 换了语言重装：另一种语言的图标不留着，免得有两个
Type: files; Name: "{autoprograms}\{#NameZh}.lnk"; Languages: not zh; Check: LinksHere('{autoprograms}\{#NameZh}.lnk')
Type: files; Name: "{autoprograms}\{#NameEn}.lnk"; Languages: zh; Check: LinksHere('{autoprograms}\{#NameEn}.lnk')
Type: files; Name: "{autodesktop}\{#NameZh}.lnk"; Languages: not zh; Tasks: desktopicon; Check: LinksHere('{autodesktop}\{#NameZh}.lnk')
Type: files; Name: "{autodesktop}\{#NameEn}.lnk"; Languages: zh; Tasks: desktopicon; Check: LinksHere('{autodesktop}\{#NameEn}.lnk')

[Files]
Source: "{#Stage}\{#Server}"; DestDir: "{app}"; Components: main; Flags: ignoreversion
Source: "{#Stage}\RemotePlayer-{#Version}.apk"; DestDir: "{app}"; Components: main; Flags: ignoreversion
Source: "{#Stage}\desktop\*"; DestDir: "{app}\desktop"; Components: main; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#Stage}\licenses\*"; DestDir: "{app}\licenses"; Components: main; Flags: ignoreversion recursesubdirs
Source: "第三方组件.txt"; DestDir: "{app}\licenses"; Components: main; Flags: ignoreversion
Source: "third-party.txt"; DestDir: "{app}\licenses"; Components: main; Flags: ignoreversion
Source: "{#Stage}\ffmpeg\*"; DestDir: "{app}\ffmpeg"; Components: ffmpeg; Flags: ignoreversion
; 有它，服务就把数据放在用户文件夹里
Source: "installed.txt"; DestDir: "{app}"; Components: main; Flags: ignoreversion

[Icons]
Name: "{autoprograms}\{cm:Name}"; Filename: "{app}\{#Player}"
Name: "{autodesktop}\{cm:Name}"; Filename: "{app}\{#Player}"; Tasks: desktopicon

[Run]
; 播放器会自己把服务带起来
Filename: "{app}\{#Player}"; Description: "{cm:OpenApp}"; Flags: nowait postinstall skipifsilent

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
  if SuppressibleMsgBox(CustomMessage('Running'), mbConfirmation, MB_OKCANCEL, IDOK) <> IDOK then
    Result := CustomMessage('StillOpen')
  else if Ask(Exe, WizardDirValue, 'stop') <> 0 then
    Result := CustomMessage('CannotStop');
end;

procedure CurStepChanged(CurStep: TSetupStep);
var
  Code: Integer;
begin
  if CurStep <> ssPostInstall then exit;
  if WizardIsTaskSelected('autostart') then begin
    if not Setting('autostart-on') then
      SuppressibleMsgBox(CustomMessage('AutoStartFailed'), mbError, MB_OK, IDOK);
  end else if TasksShown and AutoStartOn then
    if not Setting('autostart-off') then
      SuppressibleMsgBox(CustomMessage('AutoStartStillOn'), mbInformation, MB_OK, IDOK);
  if WizardIsTaskSelected('firewall') then
    if not Setting('firewall-on') then
      SuppressibleMsgBox(CustomMessage('FirewallFailed'), mbInformation, MB_OK, IDOK)
    else if OnPublicNetwork then
      if SuppressibleMsgBox(CustomMessage('PublicNetwork'), mbConfirmation, MB_YESNO, IDNO) = IDYES then
        ShellExec('open', 'ms-settings:network-status', '', '', SW_SHOWNORMAL, ewNoWait, Code);
end;

{ 这个快捷方式在不在、是不是指向这里装的播放器 }
function LinksHere(Lnk: String): Boolean;
var
  Shell, Link: Variant;
begin
  Result := False;
  Lnk := ExpandConstant(Lnk);
  if FileExists(Lnk) then
    try
      Shell := CreateOleObject('WScript.Shell');
      Link := Shell.CreateShortcut(Lnk);
      Result := CompareText(Link.TargetPath, ExpandConstant('{app}\{#Player}')) = 0;
    except
      Log('看不了快捷方式：' + GetExceptionMessage);
    end;
end;

procedure RemoveDesktopLink(Name: String);
var
  Lnk: String;
begin
  Lnk := '{autodesktop}\' + Name + '.lnk';
  if LinksHere(Lnk) then DeleteFile(ExpandConstant(Lnk));
end;

{ 播放器自己登记过的：右键「打开方式」、桌面快捷方式。只清指向这里的 }
procedure RemoveShellEntries;
var
  Cmd: String;
  Exts: TArrayOfString;
  I: Integer;
begin
  if RegQueryStringValue(HKCU, 'Software\Classes\Applications\' + PlayerExe + '\shell\open\command', '', Cmd) and
     (Pos(Lowercase(ExpandConstant('{app}\')), Lowercase(Cmd)) > 0) then begin
    RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\Applications\' + PlayerExe);
    if RegGetSubkeyNames(HKCU, 'Software\Classes', Exts) then
      for I := 0 to GetArrayLength(Exts) - 1 do
        if Pos('.', Exts[I]) = 1 then
          RegDeleteKeyIncludingSubkeys(HKCU, 'Software\Classes\' + Exts[I] + '\OpenWithList\' + PlayerExe);
  end;
  RemoveDesktopLink('{#NameZh}');
  RemoveDesktopLink('{#NameEn}');
end;

function InitializeUninstall: Boolean;
begin
  Result := True;
  if Ask(ExpandConstant('{app}\{#Server}'), ExpandConstant('{app}'), 'running') = RunningCode then
    Result := SuppressibleMsgBox(CustomMessage('UninstallRunning'), mbConfirmation, MB_YESNO, IDYES) = IDYES;
end;

procedure CurUninstallStepChanged(Step: TUninstallStep);
var
  Server, Player: String;
begin
  if Step = usUninstall then begin
    Setting('stop');
    if not Setting('remove') then
      SuppressibleMsgBox(CustomMessage('LeftBehind'), mbInformation, MB_OK, IDOK);
    RemoveShellEntries;
  end;
  if Step = usPostUninstall then begin
    Server := ExpandConstant('{localappdata}\RemotePlayer');
    Player := ExpandConstant('{userappdata}\RemotePlayer');
    if not (DirExists(Server) or DirExists(Player)) then exit;
    if SuppressibleMsgBox(FmtMessage(CustomMessage('DeleteData'), [Server, Player]), mbConfirmation, MB_YESNO or MB_DEFBUTTON2, IDNO) = IDYES then begin
      DelTree(Server, True, True, True);
      DelTree(Player, True, True, True);
    end;
  end;
end;
