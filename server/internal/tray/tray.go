package tray

import (
	"os/exec"
	"time"

	"remoteplayer/server/internal/texts"

	"fyne.io/systray"
)

type Options struct {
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
	// 菜单文字换语言时要重写一遍，所以建的时候先空着，由 label 统一写
	add := func() *systray.MenuItem { return systray.AddMenuItem("", "") }
	mPlayer := add()
	systray.AddSeparator()
	mAddr, mCode := add(), add()
	systray.AddSeparator()
	mLibs, mScan := add(), add()
	systray.AddSeparator()
	mPublic := systray.AddMenuItemCheckbox("", "", o.Public())
	mAdmin := add()
	systray.AddSeparator()
	mAuto := systray.AddMenuItemCheckbox("", "", AutoStartEnabled())
	mBoot := systray.AddMenuItemCheckbox("", "", o.BootStart())
	mReset := add()
	systray.AddSeparator()
	mQuit := add()

	setCode := func(c string) { mCode.SetTitle(texts.Now("tray_code", "Code", c)) }
	setAddr := func(a string) {
		mAddr.SetTitle(texts.Now("tray_address", "Address", a))
		systray.SetTooltip(texts.Now("app") + "\n" + a)
	}
	label := func() {
		systray.SetTitle(texts.Now("app"))
		for _, x := range []struct {
			m         *systray.MenuItem
			text, tip string
		}{
			{mPlayer, "tray_player", "tray_player_tip"},
			{mLibs, "tray_libraries", "tray_libraries_tip"},
			{mScan, "tray_rescan", ""},
			{mPublic, "tray_public", "tray_public_tip"},
			{mAdmin, "tray_devices", "tray_devices_tip"},
			{mAuto, "tray_autostart", "tray_autostart_tip"},
			{mBoot, "tray_bootstart", "tray_bootstart_tip"},
			{mReset, "tray_reset", "tray_reset_tip"},
			{mQuit, "tray_quit", ""},
		} {
			x.m.SetTitle(texts.Now(x.text))
			if x.tip != "" {
				x.m.SetTooltip(texts.Now(x.tip))
			}
		}
		mAddr.SetTooltip(texts.Now("tray_pairing_tip"))
		mCode.SetTooltip(texts.Now("tray_pairing_tip"))
		setCode(o.Code())
		setAddr(o.Addr())
	}
	label()

	// 配对码、外网开关、界面语言可能在播放器或管理页里改掉，电脑的地址会随网络变：定时刷新菜单上的显示
	go func() {
		code, addr, public, lang := o.Code(), o.Addr(), o.Public(), texts.UI()
		for range time.Tick(2 * time.Second) {
			if l := texts.UI(); l != lang {
				lang = l
				label()
			}
			if c := o.Code(); c != code {
				code = c
				setCode(c)
			}
			if a := o.Addr(); a != addr {
				addr = a
				setAddr(a)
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
				if on && !Confirm(texts.Now("tray_public_ask"), texts.Now("tray_public_ask_body")) {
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
						Info(texts.Now("app"), texts.Now("tray_boot_first"))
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
				if on && !Confirm(texts.Now("tray_boot_ask"), texts.Now("tray_boot_ask_body")) {
					continue
				}
				if err := o.SetBootStart(on); err != nil {
					Alert(texts.Now("app"), texts.Now("tray_boot_failed", "Err", err))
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
				if !Confirm(texts.Now("tray_reset_ask"), texts.Now("tray_reset_ask_body")) {
					continue
				}
				o.ResetPair()
				setCode(o.Code())
				go Info(texts.Now("app"), texts.Now("tray_reset_done", "Code", o.Code()))
			case <-mQuit.ClickedCh:
				systray.Quit()
				return
			}
		}
	}()
}
