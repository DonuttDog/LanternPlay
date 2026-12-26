package media

import (
	"os"
	"os/exec"
	"path/filepath"
	"testing"

	"remoteplayer/server/internal/index"
)

func TestStillKeepsOnlyLatest(t *testing.T) {
	ffmpeg, _ := FindFFmpeg("", t.TempDir())
	if ffmpeg == "" {
		t.Skip("没有 ffmpeg")
	}
	root, cache := t.TempDir(), t.TempDir()
	if out, err := exec.Command(ffmpeg, "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=320x180:d=4:r=5", filepath.Join(root, "a.mp4")).CombinedOutput(); err != nil {
		t.Fatalf("%v %s", err, out)
	}
	lib := index.New("video", root)
	if err := lib.Scan(); err != nil {
		t.Fatal(err)
	}
	th := NewThumbs(lib, cache, ffmpeg, 1)
	defer th.Close()
	f := lib.Files(index.Video)[0]
	first, err := th.Still(f, 1)
	if err != nil {
		t.Fatal(err)
	}
	second, err := th.Still(f, 2)
	if err != nil || second == first {
		t.Fatalf("%v %s", err, second)
	}
	if _, err := os.Stat(first); err == nil {
		t.Error("旧的那张应该删掉")
	}
	// 超出片长截不出来：报错，不拿小图顶替（会被当成大图缓存好几天）
	if p, err := th.Still(f, 999); err == nil {
		t.Errorf("不该有图：%s", p)
	}
	if _, err := os.Stat(second); err != nil {
		t.Error("截不出来时，上一张要留着")
	}
}
