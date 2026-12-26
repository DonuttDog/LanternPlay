//go:build !windows

package media

import "os/exec"

func background(c *exec.Cmd) {}
func foreground(c *exec.Cmd) {}
