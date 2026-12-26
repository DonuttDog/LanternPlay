//go:build !windows

package playerupdate

// running：非 Windows 上没有电脑播放器，靠改文件夹名失败兜底。
func running(dir string) bool { return false }
