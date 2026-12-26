package main

import (
	"os"
	"path/filepath"
)

// installedMark 由安装程序放在 exe 旁边：有它就是安装版。
const installedMark = "installed.txt"

// dataDir 是放配置、记录和缓存的文件夹。
//
// 解压版放在 exe 旁边。安装版放在 %LOCALAPPDATA%\RemotePlayer\server：程序文件夹会随更新和卸载整个换掉，数据不能放在里面。
// 把安装版装到解压版的文件夹里时，旁边已经有配置，照旧用它：换成别处的话媒体库和配对的手机就都不见了。
func dataDir(exe string) string {
	dir := filepath.Dir(exe)
	for _, name := range []string{"config.json", "config.json.bak"} {
		if _, err := os.Stat(filepath.Join(dir, name)); err == nil {
			return dir
		}
	}
	if _, err := os.Stat(filepath.Join(dir, installedMark)); err != nil {
		return dir
	}
	local, err := os.UserCacheDir() // Windows 上就是 %LOCALAPPDATA%
	if err != nil {
		return dir
	}
	return filepath.Join(local, "RemotePlayer", "server")
}
