// Package playerupdate 把放在旁边的新版电脑播放器换上。
//
// 部署时新版先整个复制到 desktop.new.tmp，复制完改名成 desktop.new（所以看到 desktop.new 就说明是完整的）。
// 播放器开着时它的文件被占用、换不了；服务一直在跑，播放器关掉后由服务把 desktop.new 换成 desktop：
// 服务启动时、每分钟、托盘「打开播放器」之前各试一次。
package playerupdate

import (
	"bufio"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"time"

	"remoteplayer/server/internal/texts"
)

const (
	Current = "desktop"
	Staged  = "desktop.new"
	Old     = "desktop.old"
	Exe     = "RemotePlayerDesktop.exe"
	// Lock 换的时候建的锁文件：服务每分钟的检查、再次双击启动的第二个服务、deploy.ps1 可能同时来换
	Lock = "desktop.update.lock"
)

// staleLock 之前的锁当成上次异常退出留下的
const staleLock = 5 * time.Minute

// lock 独占地建锁文件；别人正在换时返回 false。
func lock(base string) (unlock func(), ok bool) {
	p := filepath.Join(base, Lock)
	for i := 0; i < 2; i++ {
		f, err := os.OpenFile(p, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0o644)
		if err == nil {
			f.Close()
			return func() { _ = os.Remove(p) }, true
		}
		st, serr := os.Stat(p)
		if serr != nil || time.Since(st.ModTime()) < staleLock {
			return nil, false
		}
		_ = os.Remove(p) // 过期的锁
	}
	return nil, false
}

// ErrBusy：播放器正开着，等它关掉再换。
var ErrBusy = texts.T("player_running")

// Pending 返回放在旁边、等着换上的新版本号；没有时为空。
func Pending(base string) string {
	st := filepath.Join(base, Staged)
	if _, err := os.Stat(filepath.Join(st, Exe)); err != nil {
		return ""
	}
	if v := Version(st); v != "" {
		return v
	}
	return "?"
}

// Version 从播放器的启动配置（app\RemotePlayerDesktop.cfg 里的 -Drp.version=）读版本号。
func Version(dir string) string {
	f, err := os.Open(filepath.Join(dir, "app", "RemotePlayerDesktop.cfg"))
	if err != nil {
		return ""
	}
	defer f.Close()
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		if i := strings.Index(sc.Text(), "-Drp.version="); i >= 0 {
			v := sc.Text()[i+len("-Drp.version="):]
			if j := strings.IndexAny(v, " \t\""); j >= 0 {
				v = v[:j]
			}
			return v
		}
	}
	return ""
}

// Apply 有新版本时换上，返回换上的版本号（没有要换的返回 ""）。播放器开着时返回 ErrBusy，什么都不动。
// 换的过程中出错会尽量还原，保证 desktop 总有一份能用的。
func Apply(base string) (string, error) {
	v := Pending(base)
	if v == "" {
		return "", nil
	}
	unlock, ok := lock(base)
	if !ok {
		return "", ErrBusy // 别处正在换
	}
	defer unlock()
	if v = Pending(base); v == "" { // 拿到锁之前别人已经换好了
		return "", nil
	}
	cur := filepath.Join(base, Current)
	st := filepath.Join(base, Staged)
	old := filepath.Join(base, Old)
	// 先看有没有从这个文件夹启动的播放器；万一漏看了，下面改文件夹名也会因为文件被占用而失败
	if running(cur) {
		return "", ErrBusy
	}
	// 上次留下的旧版本
	if err := os.RemoveAll(old); err != nil {
		return "", err
	}
	had := true
	if err := os.Rename(cur, old); err != nil {
		if !errors.Is(err, os.ErrNotExist) {
			return "", ErrBusy // 还有文件被占用（比如刚好又打开了）
		}
		had = false
	}
	if err := os.Rename(st, cur); err != nil {
		if had {
			_ = os.Rename(old, cur)
		}
		return "", err
	}
	_ = os.RemoveAll(old) // 删不掉也没关系，下次换的时候再删
	return v, nil
}
