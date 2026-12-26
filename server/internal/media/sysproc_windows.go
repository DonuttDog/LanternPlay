//go:build windows

package media

import (
	"os/exec"
	"syscall"
)

const (
	createNoWindow      = 0x08000000
	belowNormalPriority = 0x00004000
)

// background 让后台任务（缩略图）不弹窗、低优先级运行。
func background(c *exec.Cmd) {
	c.SysProcAttr = &syscall.SysProcAttr{CreationFlags: createNoWindow | belowNormalPriority, HideWindow: true}
}

// foreground 用于转码：不弹窗，正常优先级。
func foreground(c *exec.Cmd) {
	c.SysProcAttr = &syscall.SysProcAttr{CreationFlags: createNoWindow, HideWindow: true}
}
