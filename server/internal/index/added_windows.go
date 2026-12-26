//go:build windows

package index

import (
	"os"
	"syscall"
	"time"
)

// addedOf 是文件放进这个盘的时间（Unix 毫秒）：Windows 的创建时间。复制、下载进来时是当时，修改内容、同一个盘里移动都不会变。
// 取不到时为 0，客户端改用修改时间。
func addedOf(info os.FileInfo) int64 {
	d, ok := info.Sys().(*syscall.Win32FileAttributeData)
	if !ok || d.CreationTime == (syscall.Filetime{}) {
		return 0
	}
	return max(time.Unix(0, d.CreationTime.Nanoseconds()).UnixMilli(), 0)
}
