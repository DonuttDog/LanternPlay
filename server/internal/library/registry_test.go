package library

import (
	"os"
	"path/filepath"
	"testing"

	"remoteplayer/server/internal/config"
)

// 旧缓存搬到各库自己的目录后仍能用；已有新目录时不覆盖。
func TestMoveLegacyCache(t *testing.T) {
	dir := t.TempDir()
	put := func(p string) {
		p = filepath.Join(dir, filepath.FromSlash(p))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		_ = os.WriteFile(p, []byte("x"), 0o644)
	}
	put("thumbs/a.jpg")
	put("storyboards/a.json")
	put("covers/b.jpg")
	put("progress.json")
	MoveLegacyCache(dir)
	MoveLegacyCache(dir)
	for _, p := range []string{"libs/video/thumbs/a.jpg", "libs/video/storyboards/a.json", "libs/music/covers/b.jpg", "progress.json"} {
		if _, err := os.Stat(filepath.Join(dir, filepath.FromSlash(p))); err != nil {
			t.Errorf("缺少 %s", p)
		}
	}
}

// 移除库：缓存文件夹删掉；启动时把已不在配置里的库留下的缓存也清掉
func TestRemoveLibraryDropsCache(t *testing.T) {
	base := t.TempDir()
	cfgDir := filepath.Join(base, "cfg")
	lib := filepath.Join(base, "库")
	_ = os.MkdirAll(cfgDir, 0o755)
	_ = os.MkdirAll(lib, 0o755)
	cfg, err := config.Load(cfgDir)
	if err != nil {
		t.Fatal(err)
	}
	cache := filepath.Join(base, "cache")
	orphan := filepath.Join(cache, "libs", "lib-gone", "thumbs")
	_ = os.MkdirAll(orphan, 0o755)
	r := &Registry{Cfg: cfg, CacheDir: cache, Jobs: 1}
	r.Start()
	defer r.Stop()
	if _, err := os.Stat(orphan); !os.IsNotExist(err) {
		t.Fatal("启动时应清掉已移除的库留下的缓存")
	}
	c, err := r.Add("库", lib, false)
	if err != nil {
		t.Fatal(err)
	}
	dir := filepath.Join(cache, "libs", c.ID)
	if _, err := os.Stat(dir); err != nil {
		t.Fatal("新库应有缓存文件夹")
	}
	if err := r.Remove(c.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(dir); !os.IsNotExist(err) {
		t.Fatal("移除库后缓存文件夹应删掉")
	}
}
