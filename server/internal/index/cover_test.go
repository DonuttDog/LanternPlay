package index

import (
	"os"
	"path/filepath"
	"testing"
)

// 扫描时记下文件夹封面：按名字、格式的优先级挑，不区分大小写；没有歌的文件夹也记
func TestFolderCoverRecordedAtScan(t *testing.T) {
	root := t.TempDir()
	mk := func(rel string) {
		p := filepath.Join(root, filepath.FromSlash(rel))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte("x"), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	mk("专辑/Folder.PNG")
	mk("专辑/COVER.webp")
	mk("专辑/cover.jpg")
	mk("专辑/01.mp3")
	mk("图集/front.jpeg")
	mk("图集/a.jpg")
	mk("没有/a.jpg")
	mk("没有/cover.gif") // 不是封面格式
	l := &Library{Name: "t", Root: root}
	if err := l.Scan(); err != nil {
		t.Fatal(err)
	}
	for folder, want := range map[string]string{"专辑": "专辑/cover.jpg", "图集": "图集/front.jpeg", "没有": "", "": ""} {
		fd, ok := l.Folder(folder)
		if !ok {
			t.Fatalf("找不到文件夹 %q", folder)
		}
		got := ""
		if fd.Cover != nil {
			got = fd.Cover.Path
			if fd.Cover.Size != 1 || fd.Cover.ModTime == 0 {
				t.Fatalf("封面缺大小或时间: %+v", fd.Cover)
			}
		}
		if got != want {
			t.Fatalf("%q 的封面应是 %q，实际 %q", folder, want, got)
		}
	}
}
