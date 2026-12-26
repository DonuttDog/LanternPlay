package media

import (
	"context"
	"os"
	"os/exec"
	"path/filepath"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

func badFixture(t *testing.T) (dir string, lib *index.Library, ff, fp string) {
	ff, fp = findTestFFmpeg(t)
	dir = t.TempDir()
	root := filepath.Join(dir, "v")
	_ = os.MkdirAll(root, 0o755)
	for _, args := range [][]string{
		{"-f", "lavfi", "-i", "testsrc=duration=3:size=64x64:rate=5", filepath.Join(root, "好.mp4")},
		{"-f", "lavfi", "-i", "color=c=red:s=64x64", "-frames:v", "1", filepath.Join(root, "好.png")},
	} {
		if out, err := exec.Command(ff, append([]string{"-loglevel", "error", "-y"}, args...)...).CombinedOutput(); err != nil {
			t.Fatalf("%v %s", err, out)
		}
	}
	writeFile(t, filepath.Join(root, "坏.mp4"), []byte("不是视频"))
	writeFile(t, filepath.Join(root, "坏.png"), []byte("不是图片"))
	lib = index.New("video", root)
	_ = lib.Scan()
	return
}

// 等后台把预览图做完（成功或放弃）
func board(t *testing.T, s *Storyboards, f *index.File) error {
	t.Helper()
	for range 200 {
		if _, err := s.Get(f); err != ErrPending {
			return err
		}
		time.Sleep(25 * time.Millisecond)
	}
	t.Fatal("预览图一直没做完")
	return nil
}

// 盘断开、ffmpeg 没能启动时做不出图不算文件坏了：恢复后要能重新做；文件真的坏了才记下来
func TestBadMarkOnlyWhenSourceIsBad(t *testing.T) {
	dir, lib, ff, fp := badFixture(t)
	file := func(n string) *index.File { f, _ := lib.File(n); return f }
	run := func(ffmpeg, name string) (errs [3]error) {
		th := NewThumbs(lib, filepath.Join(dir, "thumbs"), ffmpeg, 1)
		defer th.Close()
		im := NewImages(lib, filepath.Join(dir, "images"), ffmpeg)
		sb := NewStoryboards(lib, filepath.Join(dir, "boards"), ffmpeg, fp, 1)
		defer sb.Close()
		_, errs[0] = th.Get(context.Background(), file(name+".mp4"))
		_, errs[1] = im.Thumb(context.Background(), file(name+".png"))
		errs[2] = board(t, sb, file(name+".mp4"))
		return
	}
	allMarks := func() string {
		return marks(filepath.Join(dir, "thumbs")) + marks(filepath.Join(dir, "images")) + marks(filepath.Join(dir, "boards"))
	}

	root := filepath.Join(dir, "v")
	if err := os.Rename(root, root+"断开"); err != nil {
		t.Fatal(err)
	}
	run(ff, "好")
	if err := os.Rename(root+"断开", root); err != nil {
		t.Fatal(err)
	}
	run(filepath.Join(dir, "没有这个.exe"), "好")
	if m := allMarks(); m != "" {
		t.Fatalf("不是文件的问题，不该记下来: %s", m)
	}
	for i, err := range run(ff, "好") {
		if err != nil {
			t.Fatalf("恢复后应能做出来（第 %d 项）: %v", i, err)
		}
	}

	run(ff, "坏")
	for _, p := range []string{"thumbs/" + Key(file("坏.mp4")) + ".bad", "images/" + Key(file("坏.png")) + ".jpg.bad", "boards/" + Key(file("坏.mp4")) + ".bad"} {
		if _, err := os.Stat(filepath.Join(dir, filepath.FromSlash(p))); err != nil {
			t.Errorf("文件真的坏了，应记下来，免得反复试: %s", p)
		}
	}
}

// 0.21 及以前误写的 .fail 在启动时清掉
func TestOldFailMarksAreDropped(t *testing.T) {
	dir, lib, ff, _ := badFixture(t)
	td := filepath.Join(dir, "thumbs")
	f, _ := lib.File("好.mp4")
	writeFile(t, filepath.Join(td, Key(f)+".fail"), nil)
	th := NewThumbs(lib, td, ff, 1)
	defer th.Close()
	if _, err := th.Get(context.Background(), f); err != nil {
		t.Fatal("旧标记清掉后应重新做", err)
	}
}
