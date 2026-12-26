//go:build !windows

package media

import "os/exec"

func track(cmd *exec.Cmd) {}
