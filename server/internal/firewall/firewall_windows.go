package firewall

import (
	"os/exec"
	"path/filepath"
	"syscall"

	"golang.org/x/sys/windows"

	"remoteplayer/server/internal/elevate"
)

func netsh() string {
	dir, err := windows.GetSystemDirectory()
	if err != nil {
		dir = `C:\Windows\System32`
	}
	return filepath.Join(dir, "netsh.exe")
}

// Allowed 看规则在不在，不需要管理员权限。
func Allowed(exe string) bool {
	c := exec.Command(netsh(), showArgs(exe)...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: windows.CREATE_NO_WINDOW}
	return c.Run() == nil
}

// Allow 加上规则，会弹出系统的管理员确认。
func Allow(exe string) error { return elevate.Run(netsh(), addArgs(exe)...) }

// Remove 删掉规则，会弹出系统的管理员确认。
func Remove(exe string) error { return elevate.Run(netsh(), removeArgs(exe)...) }
