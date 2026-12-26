package tray

import (
	"fmt"
	"os/exec"
	"time"

	"fyne.io/systray"
)

type Options struct {
	Title      string
	StatusURL  string // 本机状态页（显示地址和配对码）
	AdminURL   string // 设备与远程访问管理页
	Public     func() bool
	SetPublic  func(bool)
	LibsURL    string // 媒体库与共享管理页
	Addr       func() string
	Code       func() string
	Rescan     func()
	ResetPair  func()
	OnQuit     func()
	OpenPlayer func()
	// BootStart、SetBootStart：重启后不登录也能连。改的时候会弹出系统的管理员确认
	BootStart    func() bool
	SetBootStart func(on bool) error
	// OpenSettings 在电脑播放器里打开设置的某一页（libraries、devices…）；没有播放器时返回 false，改开网页。
	// 播放器自己的设置页会照「私密库锁着 / 藏起私密库」藏起私密库，网页不知道哪些库是私密的。
	OpenSettings func(page string) bool
}

// Run 阻塞运行托盘，直到用户点击“退出”。
func Run(o Options) {
	systray.Run(func() { onReady(o) }, func() {
		if o.OnQuit != nil {
			o.OnQuit()
		}
	})
}

func open(target string) { _ = exec.Command("explorer.exe", target).Start() }

// openSettings 先在播放器里打开设置页，打不开再用浏览器开对应的网页。
func openSettings(o Options, page, fallback string, openURL func(string)) {
	if o.OpenSettings != nil && o.OpenSettings(page) {
		return
	}
	openURL(fallback)
}

func onReady(o Options) {
	systray.SetIcon(IconICO())
	systray.SetTitle(o.Title)
	systray.SetTooltip(fmt.Sprintf("%s\n%s", o.Title, o.Addr()))

	mPlayer := systray.AddMenuItem("打开播放器", "在电脑上播放视频和音乐")
	systray.AddSeparator()
	mAddr := systray.AddMenuItem("手机连接地址："+o.Addr(), "在播放器里查看配对说明")
	mCode := systray.AddMenuItem("配对码："+o.Code(), "在播放器里查看配对说明")
	systray.AddSeparator()
	mLibs := systray.AddMenuItem("媒体库与共享…", "添加文件夹、设置每个库共享给哪些手机")
	mScan := systray.AddMenuItem("重新扫描媒体库", "")
	systray.AddSeparator()
	mPublic := systray.AddMenuItemCheckbox("允许外网访问", "让已授权的手机在外面通过 HTTPS 连回这台电脑", o.Public())
	mAdmin := systray.AddMenuItem("设备与远程访问…", "管理已配对的手机、外网访问和安全记录")
	systray.AddSeparator()
	mAuto := systray.AddMenuItemCheckbox("开机自动启动", "登录 Windows 后自动在后台运行", AutoStartEnabled())
	mBoot := systray.AddMenuItemCheckbox("重启后不登录也能连", "电脑重启后停在登录界面时，手机也能连上", o.BootStart())
	mReset := systray.AddMenuItem("移除所有手机并更换配对码…", "所有已配对的手机都需要重新配对")
	systray.AddSeparator()
	mQuit := systray.AddMenuItem("退出", "")

	// 配对码、外网开关可能在播放器或管理页里改掉，电脑的地址会随网络变：定时刷新菜单上的显示
	go func() {
		code, addr, public := o.Code(), o.Addr(), o.Public()
		for range time.Tick(2 * time.Second) {
			if c := o.Code(); c != code {
				code = c
				mCode.SetTitle("配对码：" + c)
			}
			if a := o.Addr(); a != addr {
				addr = a
				mAddr.SetTitle("手机连接地址：" + a)
				systray.SetTooltip(fmt.Sprintf("%s\n%s", o.Title, a))
			}
			if p := o.Public(); p != public {
				public = p
				if p {
					mPublic.Check()
				} else {
					mPublic.Uncheck()
				}
			}
		}
	}()
	go func() {
		for {
			select {
			case <-mPlayer.ClickedCh:
				if o.OpenPlayer != nil {
					o.OpenPlayer()
				}
			case <-mAddr.ClickedCh:
				openSettings(o, "devices", o.StatusURL, open)
			case <-mCode.ClickedCh:
				openSettings(o, "devices", o.StatusURL, open)
			case <-mLibs.ClickedCh:
				openSettings(o, "libraries", o.LibsURL, open)
			case <-mPublic.ClickedCh:
				on := !mPublic.Checked()
				if on && !Confirm("开启外网访问？", "开启后，这台电脑会在公网上开放一个 HTTPS 端口（并尝试用 UPnP 在路由器上自动映射）。\n\n只有已配对、并在管理页里被允许「外网访问」的手机能连进来；其他人只能尝试连接，错误过多会被自动封禁。\n\n确定开启？") {
					continue
				}
				o.SetPublic(on)
				if on {
					mPublic.Check()
				} else {
					mPublic.Uncheck()
				}
			case <-mAdmin.ClickedCh:
				openSettings(o, "devices", o.AdminURL, open)
			case <-mScan.ClickedCh:
				go o.Rescan()
			case <-mAuto.ClickedCh:
				if mAuto.Checked() {
					if mBoot.Checked() { // 否则登录后没人接手，后台一直跑着却看不到托盘图标
						Info("留灯", "请先取消「重启后不登录也能连」，再关掉开机自动启动。")
						continue
					}
					if SetAutoStart(false) == nil {
						mAuto.Uncheck()
					}
				} else if SetAutoStart(true) == nil {
					mAuto.Check()
				}
			case <-mBoot.ClickedCh:
				on := !mBoot.Checked()
				if on && !Confirm("重启后不登录也能连？", "电脑自动更新重启、停电后再开机，会停在登录界面。打开后，留灯在登录之前就在后台运行，手机照样能连上；你登录后换回托盘里的这个。\n\n接下来 Windows 会问一次要不要允许更改，请点「是」。以后随时可以在这里取消。\n\n确定打开？") {
					continue
				}
				if err := o.SetBootStart(on); err != nil {
					Alert("留灯", "没有改成："+err.Error()+"\n\n其他功能不受影响。")
					continue
				}
				if !on {
					mBoot.Uncheck()
					continue
				}
				mBoot.Check()
				if !mAuto.Checked() && SetAutoStart(true) == nil { // 登录后要有人接手
					mAuto.Check()
				}
			case <-mReset.ClickedCh:
				if !Confirm("移除所有手机？", "所有已配对的手机会立即断开，需要用新的配对码重新配对。\n\n只想移除某一台手机，请在「设备与远程访问」里单独移除。\n\n确定继续？") {
					continue
				}
				o.ResetPair()
				mCode.SetTitle("配对码：" + o.Code())
				go Info("留灯", "已移除所有手机。新的配对码："+o.Code())
			case <-mQuit.ClickedCh:
				systray.Quit()
				return
			}
		}
	}()
}
