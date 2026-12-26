package media

import (
	"os"
	"path/filepath"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

// 超过上限时按「最久没用」删，整组删（描述 + 所有图片），正在生成的不删
func TestStoryboardTrim(t *testing.T) {
	dir := t.TempDir()
	s := &Storyboards{dir: dir, pending: map[string]bool{}}
	put := func(name string, size int, age time.Duration) {
		p := filepath.Join(dir, name)
		if err := os.WriteFile(p, make([]byte, size), 0o644); err != nil {
			t.Fatal(err)
		}
		ts := time.Now().Add(-age)
		_ = os.Chtimes(p, ts, ts)
	}
	// 每组 300 字节；old 最久没用，busy 更久但正在生成
	for _, g := range []struct {
		key string
		age time.Duration
	}{{"busy", 5 * time.Hour}, {"old", 4 * time.Hour}, {"mid", 3 * time.Hour}, {"new", time.Hour}} {
		put(g.key+".0.jpg", 100, g.age)
		put(g.key+".1.jpg", 100, g.age)
		put(g.key+".json", 100, g.age)
	}
	s.pending["busy"] = true
	if n := s.trim(1200); n != 0 {
		t.Fatalf("没超上限不应删: %d", n)
	}
	// 1200 → 上限 1000，删到 900 以下：busy 跳过，删 old；900 ≤ 900 即停
	if n := s.trim(1000); n != 1 {
		t.Fatalf("应删 1 组，实际 %d", n)
	}
	for _, name := range []string{"old.0.jpg", "old.1.jpg", "old.json"} {
		if _, err := os.Stat(filepath.Join(dir, name)); !os.IsNotExist(err) {
			t.Fatalf("%s 应被删掉", name)
		}
	}
	for _, name := range []string{"busy.json", "mid.json", "new.json"} {
		if _, err := os.Stat(filepath.Join(dir, name)); err != nil {
			t.Fatalf("%s 不应被删", name)
		}
	}
}

// 用过的预览图会刷新「最近使用」时间
func TestStoryboardTouch(t *testing.T) {
	dir := t.TempDir()
	s := &Storyboards{dir: dir, pending: map[string]bool{}}
	f := &index.File{Path: "a.mp4", Size: 1, ModTime: 1}
	p := s.jsonOf(f)
	_ = os.WriteFile(p, []byte(`{"count":1}`), 0o644)
	old := time.Now().Add(-48 * time.Hour)
	_ = os.Chtimes(p, old, old)
	if _, err := s.Get(f); err != nil {
		t.Fatal(err)
	}
	if st, _ := os.Stat(p); time.Since(st.ModTime()) > time.Minute {
		t.Fatal("取用后应刷新修改时间")
	}
}
