package index

import (
	"os"
	"path/filepath"
	"sort"
	"strings"
	"testing"
)

func TestNaturalLess(t *testing.T) {
	in := []string{"第10集", "第2集", "第1集", "a10", "A2", "a01", "b", "合集"}
	sort.Slice(in, func(i, j int) bool { return NaturalLess(in[i], in[j]) })
	want := []string{"a01", "A2", "a10", "b", "合集", "第1集", "第2集", "第10集"}
	for i := range want {
		if in[i] != want[i] {
			t.Fatalf("排序结果 %v，期望 %v", in, want)
		}
	}
}

func TestCleanRel(t *testing.T) {
	ok := map[string]string{"": "", "/": "", "a/b": "a/b", `a\b\`: "a/b", "a/./b": "a/b", "a/../b": "b"}
	for in, want := range ok {
		got, err := CleanRel(in)
		if err != nil || got != want {
			t.Errorf("CleanRel(%q) = %q, %v；期望 %q", in, got, err, want)
		}
	}
	// 越界路径被 Clean 吸收到根内，不会逃出根目录
	if got, _ := CleanRel("../../etc"); got != "etc" {
		t.Errorf("越界路径应收敛到根内，得到 %q", got)
	}
}

func touch(t *testing.T, p string) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(p, []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
}

func TestScanMusicLevelsAndLyrics(t *testing.T) {
	root := t.TempDir()
	touch(t, filepath.Join(root, "根目录歌.mp3"))
	touch(t, filepath.Join(root, "根目录歌.LRC"))
	touch(t, filepath.Join(root, "合集1", "第2首.flac"))
	touch(t, filepath.Join(root, "合集1", "第10首.flac"))
	touch(t, filepath.Join(root, "合集1", "封面.jpg"))
	touch(t, filepath.Join(root, "合集1", "子合集", "深层.wav"))
	touch(t, filepath.Join(root, ".隐藏", "不应出现.mp3"))

	l := New("music", root)
	if err := l.Scan(); err != nil {
		t.Fatal(err)
	}
	top, _ := l.Folder("")
	if len(top.Files) != 1 || top.Files[0].Lyrics != "根目录歌.LRC" {
		t.Fatalf("根目录文件/歌词不对: %+v", top.Files)
	}
	if len(top.Folders) != 1 || top.Folders[0].Name != "合集1" {
		t.Fatalf("应只有一个可见子文件夹: %+v", top.Folders)
	}
	c1, ok := l.Folder("合集1")
	if !ok || len(c1.Files) != 2 || c1.Files[0].Name != "第2首.flac" {
		t.Fatalf("合集1 本层应只有 2 首且自然排序: %+v", c1.Files)
	}
	if _, ok := l.File("合集1/子合集/深层.wav"); !ok {
		t.Fatal("深层文件应被索引")
	}
	_, files := l.Search("深层", "", 10, nil)
	if len(files) != 1 {
		t.Fatal("搜索应找到深层文件")
	}
	_, files = l.Search("深层", "合集1/子合集", 10, nil)
	if len(files) != 1 {
		t.Fatal("在子目录内搜索应找到")
	}
}

func TestScanVideoSubtitles(t *testing.T) {
	root := t.TempDir()
	touch(t, filepath.Join(root, "电影.mkv"))
	touch(t, filepath.Join(root, "电影.srt"))
	touch(t, filepath.Join(root, "电影.zh.ass"))
	touch(t, filepath.Join(root, "电影2.mp4"))
	l := New("video", root)
	_ = l.Scan()
	f, _ := l.File("电影.mkv")
	if len(f.Subs) != 2 {
		t.Fatalf("电影.mkv 应有 2 个字幕: %v", f.Subs)
	}
	f2, _ := l.File("电影2.mp4")
	if len(f2.Subs) != 0 {
		t.Fatalf("电影2.mp4 不应匹配到字幕: %v", f2.Subs)
	}
	for p, want := range map[string]bool{"电影.srt": true, "./电影.srt": true, "x/../电影.zh.ass": true, "电影.mkv": false, "电影.SRT": false, "孤儿.srt": false} {
		if _, ok := l.Sidecar(p); ok != want {
			t.Errorf("Sidecar(%q) = %v，应为 %v", p, ok, want)
		}
	}
}

// 库文件夹不在了：保留上次的内容，不能变成空库（否则缓存会被清光）；也不能自己建一个空文件夹
func TestMissingRootKeepsSnapshot(t *testing.T) {
	parent := t.TempDir()
	root := filepath.Join(parent, "库")
	touch(t, filepath.Join(root, "a.mp4"))
	l := New("t", root)
	if !l.Partial() {
		t.Fatal("还没扫描时应视为不完整")
	}
	if err := l.Scan(); err != nil || l.Partial() {
		t.Fatal("正常扫描后应完整", err)
	}
	moved := filepath.Join(parent, "库2")
	if err := os.Rename(root, moved); err != nil {
		t.Fatal(err)
	}
	changed := false
	l.OnChange = func() { changed = true }
	if err := l.Scan(); err == nil {
		t.Fatal("库文件夹不在时应报错")
	}
	if _, ok := l.File("a.mp4"); !ok || changed {
		t.Fatal("应保留上次的内容且不通知清理")
	}
	if _, err := os.Stat(root); err == nil {
		t.Fatal("不应自己建出空的库文件夹")
	}
}

// 跳过的文件夹不占名额：否则私密文件夹里匹配得多时，别的结果会被挤掉
func TestSearchSkipDoesNotUseUpLimit(t *testing.T) {
	root := t.TempDir()
	for _, p := range []string{"a私密/同名1.mp4", "a私密/同名2.mp4", "a私密/同名夹/x.mp4", "b/同名3.mp4", "b/同名夹/y.mp4"} {
		touch(t, filepath.Join(root, filepath.FromSlash(p)))
	}
	l := New("t", root)
	_ = l.Scan()
	skip := func(rel string) bool { return rel == "a私密" || strings.HasPrefix(rel, "a私密/") }
	folders, files := l.Search("同名", "", 1, skip)
	if len(files) != 1 || files[0].Path != "b/同名3.mp4" || len(folders) != 1 || folders[0].Path != "b/同名夹" {
		t.Fatalf("结果不对: %v %v", folders, files)
	}
	if folders, files := l.Search("同名", "a私密", 10, skip); len(folders)+len(files) != 0 {
		t.Fatal("不应能直接搜跳过的文件夹")
	}
}
