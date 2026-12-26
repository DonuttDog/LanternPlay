package main

import (
	"os"
	"path/filepath"
	"testing"
)

func TestDataDir(t *testing.T) {
	local := t.TempDir()
	t.Setenv("LOCALAPPDATA", local)
	t.Setenv("XDG_CACHE_HOME", local) // 在 Linux 上跑测试时 UserCacheDir 看这个
	app := t.TempDir()
	exe := filepath.Join(app, "RemotePlayerServer.exe")
	put := func(name string) {
		t.Helper()
		if err := os.WriteFile(filepath.Join(app, name), nil, 0o600); err != nil {
			t.Fatal(err)
		}
	}
	if got := dataDir(exe); got != app {
		t.Errorf("解压版应该用 exe 旁边：%s", got)
	}
	put(installedMark)
	if got, want := dataDir(exe), filepath.Join(local, "RemotePlayer", "server"); got != want {
		t.Errorf("安装版：%s，应该是 %s", got, want)
	}
	put("config.json.bak") // config.json 丢了，只剩备份，也不能当成没有数据
	if got := dataDir(exe); got != app {
		t.Errorf("装到解压版的文件夹里，应该继续用原来的数据：%s", got)
	}
}
