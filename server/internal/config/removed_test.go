package config

import (
	"os"
	"path/filepath"
	"slices"
	"testing"
)

func newLib(t *testing.T, c *Config, name string) LibraryConf {
	t.Helper()
	p := filepath.Join(t.TempDir(), name)
	if err := os.MkdirAll(p, 0o755); err != nil {
		t.Fatal(err)
	}
	l, err := c.AddLibrary(name, p, true)
	if err != nil {
		t.Fatal(err)
	}
	return l
}

// 移除过的库重启后还记得；没移除的、用旧配置恢复回来的不算
func TestRemovedLibraries(t *testing.T) {
	dir := t.TempDir()
	c, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	keep, gone := newLib(t, c, "留着"), newLib(t, c, "移除")
	if got := c.RemovedLibraries(); got == nil || len(got) != 0 {
		t.Fatalf("还没移除过: %v", got)
	}
	if err := c.RemoveLibrary(gone.ID); err != nil {
		t.Fatal(err)
	}
	c, err = Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	if got := c.RemovedLibraries(); !slices.Equal(got, []string{gone.ID}) {
		t.Fatalf("应只有移除的那个: %v", got)
	}
	c.Libraries = append(c.Libraries, gone)
	if got := c.RemovedLibraries(); len(got) != 0 {
		t.Fatalf("库又回来了就不算移除: %v", got)
	}
	if _, ok := c.Library(keep.ID); !ok {
		t.Fatal("别的库不受影响")
	}
}

// 移除没写进配置时，重启后库会回来，不能告诉手机已经移除
func TestRemovedOnlyAfterSaved(t *testing.T) {
	c, err := Load(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	l := newLib(t, c, "库")
	good := c.path
	c.path = filepath.Join(good, "写不进去", "config.json")
	if err := c.RemoveLibrary(l.ID); !IsSaveError(err) {
		t.Fatalf("应报没存上: %v", err)
	}
	if got := c.RemovedLibraries(); len(got) != 0 {
		t.Fatalf("没存上不能算移除: %v", got)
	}
	c.path = good
}

// 0.7 及以前的库在每台电脑上都叫 video 和 music，不能记
func TestRemovedSkipsSharedNames(t *testing.T) {
	c, err := Load(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	c.Libraries = append(c.Libraries, LibraryConf{ID: "video", Name: "视频", Path: t.TempDir()})
	if err := c.RemoveLibrary("video"); err != nil {
		t.Fatal(err)
	}
	if got := c.RemovedLibraries(); len(got) != 0 {
		t.Fatalf("video 不应记下: %v", got)
	}
}
