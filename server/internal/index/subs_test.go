package index

import (
	"math/rand"
	"os"
	"path/filepath"
	"slices"
	"testing"
)

// 扫描时按名字查字幕，结果要和逐个用 SubtitleFor 比的一样
func TestScanSubsMatchRule(t *testing.T) {
	root := t.TempDir()
	r := rand.New(rand.NewSource(1))
	parts := []string{"电影", "电影2", "Movie", "movie", "S01E01", "zh", "EN", "1"}
	name := func() string {
		s := parts[r.Intn(len(parts))]
		for range r.Intn(3) {
			s += "." + parts[r.Intn(len(parts))]
		}
		return s
	}
	for i := range 300 {
		ext := []string{".mkv", ".mp4", ".srt", ".ass"}[i%4]
		if err := os.WriteFile(filepath.Join(root, name()+ext), nil, 0o644); err != nil {
			t.Fatal(err)
		}
	}
	l := New("t", root)
	if err := l.Scan(); err != nil {
		t.Fatal(err)
	}
	entries, _ := os.ReadDir(root)
	hits := 0
	for _, f := range l.Files(Video) {
		var want []string
		for _, e := range entries {
			if SubExts[filepath.Ext(e.Name())] && SubtitleFor(f.Name, e.Name()) {
				want = append(want, e.Name())
			}
		}
		if !slices.Equal(f.Subs, want) {
			t.Errorf("%s：得到 %v，应该是 %v", f.Name, f.Subs, want)
		}
		hits += len(want)
	}
	if hits < 50 {
		t.Fatalf("样例太少：%d", hits)
	}
}
