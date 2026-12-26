package media

import (
	"context"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

func coverFixture(t *testing.T) (dir string, lib *index.Library, ff string) {
	ff, _ = findTestFFmpeg(t)
	dir = t.TempDir()
	root := filepath.Join(dir, "m")
	_ = os.MkdirAll(root, 0o755)
	png := filepath.Join(dir, "art.png")
	for _, args := range [][]string{
		{"-f", "lavfi", "-i", "color=c=red:s=200x200", "-frames:v", "1", png},
		{"-f", "lavfi", "-i", "sine=duration=1", "-i", png, "-map", "0:a", "-map", "1:v", "-c:a", "libmp3lame", "-c:v", "mjpeg", "-disposition:v", "attached_pic", filepath.Join(root, "有.mp3")},
		{"-f", "lavfi", "-i", "sine=duration=1", "-c:a", "libmp3lame", filepath.Join(root, "没有.mp3")},
	} {
		if out, err := exec.Command(ff, append([]string{"-loglevel", "error", "-y"}, args...)...).CombinedOutput(); err != nil {
			t.Fatalf("%v %s", err, out)
		}
	}
	writeFile(t, filepath.Join(root, "坏.mp3"), []byte("不是音频"))
	lib = index.New("music", root)
	_ = lib.Scan()
	return
}

func marks(dir string) string {
	es, _ := os.ReadDir(dir)
	var out []string
	for _, e := range es {
		if !strings.HasSuffix(e.Name(), ".jpg") {
			out = append(out, e.Name())
		}
	}
	return strings.Join(out, " ")
}

// 只有确认没有封面时才记；服务退出时被打断的不记
func TestNoCoverOnlyWhenSure(t *testing.T) {
	dir, lib, ff := coverFixture(t)
	cd := filepath.Join(dir, "covers")
	song := func(n string) *index.File { f, _ := lib.File(n); return f }

	for range 20 { // 退出时队列里还有歌：以前约一半的机会误记一首
		c := NewCovers(lib, cd, ff)
		c.queue.set([]*index.File{song("有.mp3")})
		c.Close()
		if _, err := c.ForSong(song("有.mp3")); err == nil {
			_ = os.Remove(c.jpgOf(song("有.mp3")))
		}
	}
	time.Sleep(200 * time.Millisecond)
	if m := marks(cd); m != "" {
		t.Fatalf("被打断的不该留下标记: %s", m)
	}

	c := NewCovers(lib, cd, ff)
	defer c.Close()
	if _, err := c.ForSong(song("有.mp3")); err != nil {
		t.Fatal("重启后应能取到封面", err)
	}
	for _, n := range []string{"没有.mp3", "坏.mp3"} {
		if _, err := c.ForSong(song(n)); err != ErrNoCover {
			t.Fatalf("%s: %v", n, err)
		}
		if _, err := os.Stat(c.noneOf(song(n))); err != nil {
			t.Errorf("%s 确认没有封面，应记下来", n)
		}
	}
}

// 旧版误写的 .none 在启动时清掉
func TestOldMarksAreDropped(t *testing.T) {
	dir, lib, ff := coverFixture(t)
	cd := filepath.Join(dir, "covers")
	f, _ := lib.File("有.mp3")
	writeFile(t, filepath.Join(cd, Key(f)+".none"), nil)
	c := NewCovers(lib, cd, ff)
	defer c.Close()
	if _, err := c.ForSong(f); err != nil {
		t.Fatal("旧标记清掉后应重新提取", err)
	}
}

// 文件暂时读不出来（盘拔了）：不记，而且一小时内不反复试
func TestUnreadableIsNotNoCover(t *testing.T) {
	dir, lib, ff := coverFixture(t)
	c := NewCovers(lib, filepath.Join(dir, "covers"), ff)
	defer c.Close()
	f, _ := lib.File("有.mp3")
	src, _ := lib.Abs(f.Path)
	_ = os.Rename(src, src+".x")
	_, _ = c.ForSong(f)
	if _, err := os.Stat(c.noneOf(f)); err == nil {
		t.Fatal("读不出来不等于没有封面")
	}
	if time.Until(c.retryAt[Key(f)]) < 50*time.Minute {
		t.Fatal("应过一阵再试")
	}
}

// 日志里不能出现文件名
func TestLogTextHidesPath(t *testing.T) {
	ff, _ := findTestFFmpeg(t)
	src := filepath.Join(t.TempDir(), "私人视频.mp4")
	writeFile(t, src, []byte("x"))
	out, _ := runFF(context.Background(), Foreground, 10*time.Second, ff, "-hide_banner", "-loglevel", "error", "-i", src, "-f", "null", "-")
	if got := logText(string(out), src); strings.Contains(got, "私人视频") || !strings.Contains(got, "<文件>") {
		t.Fatal(got)
	}
}
