// Package firewall 在 Windows 防火墙里放行留灯，手机才连得进来。只放行「专用网络」（家里的网络），公共场所的 Wi-Fi 照旧拦着。
//
// 用户不选的话什么都不改：第一次运行时 Windows 会自己问要不要放行。
package firewall

import "remoteplayer/server/internal/bootstart"

// ruleName 和开机任务用同一个名字，带着程序位置的校验值：不同文件夹里的留灯各管各的。
func ruleName(exe string) string { return bootstart.TaskName(exe) }

func addArgs(exe string) []string {
	return []string{"advfirewall", "firewall", "add", "rule", "name=" + ruleName(exe),
		"dir=in", "action=allow", "profile=private", "enable=yes", "program=" + exe}
}

func removeArgs(exe string) []string {
	return []string{"advfirewall", "firewall", "delete", "rule", "name=" + ruleName(exe)}
}

func showArgs(exe string) []string {
	return []string{"advfirewall", "firewall", "show", "rule", "name=" + ruleName(exe)}
}
