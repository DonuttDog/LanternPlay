//go:build !windows

package index

import "os"

// addedOf 在别的系统上没有可靠的创建时间，客户端改用修改时间。
func addedOf(os.FileInfo) int64 { return 0 }
