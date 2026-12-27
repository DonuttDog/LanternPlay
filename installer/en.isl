; 安装和卸载程序里的英文。%n 是换行，%1、%2 是文件夹

[CustomMessages]
Name=LanternPlay
TypeFull=Full installation (recommended)
TypeCustom=Custom
MainPart=LanternPlay: PC service, player (with its own Java runtime and libmpv) and the phone app package
FFmpegPart=FFmpeg: video thumbnails, and converting formats the phone can't play (GPL-3.0; these don't work without it)
DesktopIcon=Put an icon on the desktop
AutoStart=Start when you sign in to Windows, so phones can always connect (you can change this later in the tray menu)
Firewall=Allow through Windows Firewall, private networks only (asks for an administrator; if you skip this, Windows asks on first run)
OpenApp=Open LanternPlay
Running=LanternPlay is running and has to be closed first. Phones that are watching will be disconnected and can carry on once it is open again.
StillOpen=LanternPlay is still open, so nothing was installed.
CannotStop=LanternPlay couldn't be closed. Right-click its icon in the system tray at the bottom right, choose Quit, then run this installer again.
AutoStartFailed=Automatic start couldn't be turned on. You can turn it on later from the tray icon's menu.
AutoStartStillOn=Automatic start is still on. In the tray menu, first turn off “Connect before sign-in after a restart”, then “Start with Windows”.
FirewallFailed=The firewall wasn't changed, because the administrator prompt wasn't confirmed. Windows may ask again on first run. Phones can only connect if you choose Allow.
UninstallRunning=LanternPlay is running and has to be closed before uninstalling. Close it and continue?
LeftBehind=The firewall rule or the scheduled task for “Connect before sign-in after a restart” wasn't removed, because the administrator prompt wasn't confirmed. They are harmless, just no longer used.
PublicNetwork=The firewall now allows private networks, but Windows treats the current network as public, so phones still can't connect.%n%nIf this is your home network, open its properties in the network settings and set it to Private network. Open the network settings now?
DeleteData=LanternPlay has been uninstalled. Your settings and history are still here, so you can pick up again if you reinstall:%n%n%1%n%2%n%nDelete them too? This includes library settings, paired phones, history and progress, favorites, thumbnails and the built-in network sign-in, and can't be undone.%nIf there is another copy of LanternPlay on this PC, its playback history is in here as well.%n%nYour videos, music, pictures and books are not touched.
