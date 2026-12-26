package index

import (
	"os"
	"path/filepath"
	"runtime"
	"testing"
	"time"
)

func waitFor(t *testing.T, what string, ok func() bool) {
	t.Helper()
	for range 200 {
		if ok() {
			return
		}
		time.Sleep(25 * time.Millisecond)
	}
	t.Fatal("没等到：" + what)
}

func fastWatch(t *testing.T, poll time.Duration) {
	d, p, f := debounce, pollEvery, fullEvery
	debounce, pollEvery, fullEvery = 50*time.Millisecond, poll, time.Hour
	t.Cleanup(func() { debounce, pollEvery, fullEvery = d, p, f })
}

func watching(t *testing.T, l *Library) {
	stop, done := make(chan struct{}), make(chan struct{})
	go func() { l.Watch(stop); close(done) }()
	t.Cleanup(func() { close(stop); <-done })
	time.Sleep(150 * time.Millisecond)
}

func has(l *Library, p string) func() bool {
	return func() bool { _, ok := l.File(p); return ok }
}

// 新文件、新文件夹里的文件都能及时看到
func TestWatchSeesChanges(t *testing.T) {
	fastWatch(t, time.Hour)
	root := t.TempDir()
	touch(t, filepath.Join(root, "a", "b", "1.mp4"))
	l := New("t", root)
	_ = l.Scan()
	watching(t, l)
	touch(t, filepath.Join(root, "a", "b", "2.mp4"))
	waitFor(t, "深层文件夹里的新文件", has(l, "a/b/2.mp4"))
	_ = os.MkdirAll(filepath.Join(root, "新"), 0o755)
	time.Sleep(200 * time.Millisecond)
	touch(t, filepath.Join(root, "新", "3.mp4"))
	waitFor(t, "新文件夹里的文件", has(l, "新/3.mp4"))
	_ = os.Remove(filepath.Join(root, "a", "b", "1.mp4"))
	waitFor(t, "删除", func() bool { return !has(l, "a/b/1.mp4")() })
}

// 库文件夹没了又回来（外接盘拔了再插）：之后的变化照样看得到
func TestWatchRecovers(t *testing.T) {
	fastWatch(t, 100*time.Millisecond)
	parent := t.TempDir()
	root := filepath.Join(parent, "库")
	touch(t, filepath.Join(root, "s", "1.mp4"))
	l := New("t", root)
	_ = l.Scan()
	watching(t, l)
	if err := os.Rename(root, root+"x"); err != nil {
		t.Fatal(err)
	}
	time.Sleep(300 * time.Millisecond)
	touch(t, filepath.Join(root+"x", "s", "2.mp4"))
	if err := os.Rename(root+"x", root); err != nil {
		t.Fatal(err)
	}
	waitFor(t, "回来后的内容", has(l, "s/2.mp4"))
	time.Sleep(300 * time.Millisecond)
	touch(t, filepath.Join(root, "s", "3.mp4"))
	waitFor(t, "回来后的新文件", has(l, "s/3.mp4"))
}

// Windows 上监控着的时候，库里的上级文件夹要能改名
func TestWatchDoesNotLockFolders(t *testing.T) {
	if runtime.GOOS != "windows" {
		t.Skip("只有 Windows 会锁住文件夹")
	}
	fastWatch(t, time.Hour)
	root := t.TempDir()
	touch(t, filepath.Join(root, "a", "b", "c", "1.mp4"))
	l := New("t", root)
	_ = l.Scan()
	watching(t, l)
	if err := os.Rename(filepath.Join(root, "a"), filepath.Join(root, "改名")); err != nil {
		t.Fatal(err)
	}
	waitFor(t, "改名后的内容", has(l, "改名/b/c/1.mp4"))
}

func TestSkipRel(t *testing.T) {
	for p, want := range map[string]bool{`a\b.mp4`: false, `$RECYCLE.BIN\x`: true, `a\.git\x`: true, "a/@eaDir/x": true, "": false} {
		if skipRel(p) != want {
			t.Errorf("%q", p)
		}
	}
}

// 一直有文件在写入（长时间下载）时，变化停不下来，也要隔一阵扫一次
func TestWatchScansDuringConstantWrites(t *testing.T) {
	fastWatch(t, time.Hour)
	m := maxWait
	debounce, maxWait = 300*time.Millisecond, 600*time.Millisecond
	t.Cleanup(func() { maxWait = m })
	root := t.TempDir()
	touch(t, filepath.Join(root, "1.mp4"))
	l := New("t", root)
	_ = l.Scan()
	watching(t, l)
	touch(t, filepath.Join(root, "2.mp4"))
	f, err := os.Create(filepath.Join(root, "正在下载.mp4"))
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	waitFor(t, "写入期间的新文件", func() bool {
		_, _ = f.Write([]byte("x"))
		return has(l, "2.mp4")()
	})
}
