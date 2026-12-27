package main

import (
	"errors"
	"log"
	"path/filepath"
	"time"

	"remoteplayer/server/internal/bootstart"
	"remoteplayer/server/internal/firewall"
	"remoteplayer/server/internal/playerupdate"
	"remoteplayer/server/internal/procs"
	"remoteplayer/server/internal/tray"
)

// installed 是装在 dir 里、可能正开着的程序。先关播放器：服务先没了，它会以为出错。
func installed(dir string) (player string, servers []string) {
	return filepath.Join(dir, playerupdate.Current, playerupdate.Exe),
		[]string{filepath.Join(dir, "RemotePlayerServer.exe"), filepath.Join(dir, "RemotePlayerServer.old.exe")}
}

// setupRunning 是 -setup running 的退出码：dir 里的留灯正开着。
const setupRunning = 3

// runSetup 替安装和卸载程序查、改系统设置，返回进程的退出码（0 成功）。dir 是留灯装在哪，默认是 exe 所在的文件夹。
// 放在这里而不写在安装脚本里：这几项托盘菜单也能改，名字和写法只有一处，才不会一边开了另一边认不出。
func runSetup(exe, dir, what string) int {
	if dir == "" {
		dir = filepath.Dir(exe)
	}
	player, servers := installed(dir)
	var err error
	switch what {
	case "running":
		for _, p := range append(servers, player) {
			for _, r := range procs.Running(p) {
				if r.Path != "" {
					return setupRunning
				}
			}
		}
	case "stop": // 安装和卸载之前
		err = procs.Stop(player, 5*time.Second)
		for _, p := range servers {
			err = errors.Join(err, procs.Stop(p, 0)) // 只有托盘图标，没有窗口可以请它关；重启服务也是直接结束，进度平时就在存
		}
	case "autostart-on":
		err = tray.SetAutoStart(true)
	case "autostart-off":
		if bootstart.Enabled() { // 和托盘菜单一样：否则登录后没人接手后台那个，看不到托盘图标
			err = errors.New("「重启后不登录也能连」还开着，不能只关开机自动启动") // 不翻：只进日志
		} else if tray.AutoStartEnabled() {
			err = tray.SetAutoStart(false)
		}
	case "firewall-on":
		if !firewall.Allowed(exe) {
			err = firewall.Allow(exe)
		}
	case "remove": // 卸载：只清掉指向这个 exe 的，别处的另一份留灯不受影响
		if tray.AutoStartEnabled() {
			err = tray.SetAutoStart(false)
		}
		if bootstart.Enabled() {
			err = errors.Join(err, bootstart.Set(false))
		}
		if firewall.Allowed(exe) {
			err = errors.Join(err, firewall.Remove(exe))
		}
	default:
		err = errors.New("不认识的设置：" + what) // 不翻：只进日志
	}
	if err != nil {
		log.Printf("设置 %s 没成功: %v", what, err)
		return 1
	}
	return 0
}
