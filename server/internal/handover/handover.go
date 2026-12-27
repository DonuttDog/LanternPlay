// Package handover 让「开机后还没登录时在后台跑的服务」和「登录后带托盘图标的服务」交接，同一时间只有一个。
//
// 后台那个跑着时一直独占着 background.lock；登录后启动的看到它被占着，就放一个 background.stop，
// 等后台那个收拾完退出（锁放开）再接手。进程不管怎么结束，系统都会放开锁，不会留下假的占用。
package handover

import (
	"os"
	"path/filepath"
	"time"

	"remoteplayer/server/internal/texts"
)

const (
	lockName = "background.lock"
	stopName = "background.stop"
)

// ErrRunning：已经有一个后台服务在跑。
var ErrRunning = texts.T("already_running")

var pollEvery = 500 * time.Millisecond

// Hold 由后台服务在启动时调用：占住 dir 里的锁，直到进程退出。返回的通道在有人要接手时关闭。
func Hold(dir string) (<-chan struct{}, error) {
	if err := acquire(filepath.Join(dir, lockName)); err != nil {
		return nil, err
	}
	stop := filepath.Join(dir, stopName)
	_ = os.Remove(stop) // 上次没来得及删的；要是刚好有人在等，它会再放一个
	asked := make(chan struct{})
	go func() {
		for {
			time.Sleep(pollEvery)
			if _, err := os.Stat(stop); err == nil {
				close(asked)
				return
			}
		}
	}()
	return asked, nil
}

// TakeOver 由登录后启动的服务调用：有后台服务在跑就请它退出，等它退出后返回 true。
// 没有在跑时马上返回 false；等了 wait 还没退出时返回错误。
func TakeOver(dir string, wait time.Duration) (bool, error) {
	lock, stop := filepath.Join(dir, lockName), filepath.Join(dir, stopName)
	if !held(lock) {
		return false, nil
	}
	defer os.Remove(stop)
	for end := time.Now().Add(wait); time.Now().Before(end); time.Sleep(100 * time.Millisecond) {
		if !held(lock) {
			return true, nil
		}
		if _, err := os.Stat(stop); err != nil {
			if err := os.WriteFile(stop, nil, 0o600); err != nil {
				return false, err
			}
		}
	}
	return false, texts.T("background_stuck")
}
