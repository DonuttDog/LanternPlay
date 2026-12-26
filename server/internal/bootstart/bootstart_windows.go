package bootstart

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"syscall"

	"golang.org/x/sys/windows"

	"remoteplayer/server/internal/elevate"
)

func schtasks() string {
	dir, err := windows.GetSystemDirectory()
	if err != nil {
		dir = `C:\Windows\System32`
	}
	return filepath.Join(dir, "schtasks.exe")
}

// Enabled 看任务在不在，不需要管理员权限。
func Enabled() bool {
	exe, err := os.Executable()
	if err != nil {
		return false
	}
	c := exec.Command(schtasks(), "/Query", "/TN", TaskName(exe))
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: windows.CREATE_NO_WINDOW}
	return c.Run() == nil
}

// Set 建立或删除任务。开机任务只有管理员能改，所以会弹出系统的管理员确认，等用户点完才返回。
func Set(on bool) error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	if !on {
		return elevate.Run(schtasks(), "/Delete", "/TN", TaskName(exe), "/F")
	}
	user, err := windows.GetCurrentProcessToken().GetTokenUser()
	if err != nil {
		return err
	}
	f, err := os.CreateTemp("", "liudeng-task-*.xml")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	_, err = f.Write(utf16File(taskXML(exe, user.User.Sid.String())))
	if err := errors.Join(err, f.Close()); err != nil {
		return err
	}
	return elevate.Run(schtasks(), "/Create", "/TN", TaskName(exe), "/XML", f.Name(), "/F")
}
