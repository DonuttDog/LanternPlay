//go:build !windows

package texts

// system 只有 Windows 上才用得到，其他系统只跑测试
func system() string { return English }
