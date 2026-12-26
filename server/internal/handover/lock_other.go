//go:build !windows

package handover

import (
	"os"
	"syscall"
)

var holding *os.File // 留着引用，免得文件被回收时自动关掉

func acquire(p string) error {
	f, err := os.OpenFile(p, os.O_CREATE|os.O_RDWR, 0o600)
	if err != nil {
		return err
	}
	if syscall.Flock(int(f.Fd()), syscall.LOCK_EX|syscall.LOCK_NB) != nil {
		f.Close()
		return ErrRunning
	}
	holding = f
	return nil
}

func held(p string) bool {
	f, err := os.Open(p)
	if err != nil {
		return false
	}
	defer f.Close()
	return syscall.Flock(int(f.Fd()), syscall.LOCK_EX|syscall.LOCK_NB) != nil
}
