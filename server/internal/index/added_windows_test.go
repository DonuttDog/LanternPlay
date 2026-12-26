//go:build windows

package index

import (
	"os"
	"path/filepath"
	"testing"
	"time"
)

// 复制进来的旧文件：修改时间是以前的，添加时间是现在。
func TestAddedIsCreationTime(t *testing.T) {
	dir := t.TempDir()
	_ = os.Mkdir(filepath.Join(dir, "剧"), 0o755)
	p := filepath.Join(dir, "剧", "1.mkv")
	if err := os.WriteFile(p, []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
	old := time.Now().AddDate(-3, 0, 0)
	_ = os.Chtimes(p, old, old)
	l := New("t", dir)
	if err := l.Scan(); err != nil {
		t.Fatal(err)
	}
	f, _ := l.File("剧/1.mkv")
	d, _ := l.Folder("剧")
	for _, at := range []int64{f.Added, d.Added} {
		if age := time.Since(time.UnixMilli(at)); age < -time.Minute || age > time.Hour {
			t.Errorf("添加时间应是刚才，得到 %v 之前", age)
		}
	}
	if f.ModTime != old.UnixMilli() {
		t.Error("修改时间变了")
	}
}
