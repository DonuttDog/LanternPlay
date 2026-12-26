package media

import (
	"context"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

// 第一个请求滑走了，等着同一张图的另一个请求要接手生成，不能跟着失败
func TestFlightWaiterTakesOver(t *testing.T) {
	var g flight
	started, giveUp := make(chan struct{}), make(chan struct{})
	go func() {
		_ = g.do(context.Background(), "a", func() error { close(started); <-giveUp; return ErrGone })
	}()
	<-started
	got := make(chan error, 1)
	go func() { got <- g.do(context.Background(), "a", func() error { return nil }) }()
	time.Sleep(20 * time.Millisecond)
	close(giveUp)
	select {
	case err := <-got:
		if err != nil {
			t.Fatalf("应该重新生成：%v", err)
		}
	case <-time.After(time.Second):
		t.Fatal("一直没有接手")
	}
}

// 真的失败时，等着的也得到同样的错误，不重跑
func TestFlightSharesFailure(t *testing.T) {
	var g flight
	started, end, bad := make(chan struct{}), make(chan struct{}), errors.New("坏了")
	go func() { _ = g.do(context.Background(), "a", func() error { close(started); <-end; return bad }) }()
	<-started
	got := make(chan error, 1)
	go func() { got <- g.do(context.Background(), "a", func() error { t.Error("不该重跑"); return nil }) }()
	time.Sleep(20 * time.Millisecond)
	close(end)
	if err := <-got; !errors.Is(err, bad) {
		t.Fatal(err)
	}
}

// 排队时取消的缩略图请求让出位置，不留下失败标记，之后再要照样生成
func TestCanceledThumbLeavesQueue(t *testing.T) {
	ffmpeg, _ := FindFFmpeg("", t.TempDir())
	if ffmpeg == "" {
		t.Skip("没有 ffmpeg")
	}
	root, cache := t.TempDir(), t.TempDir()
	if out, err := exec.Command(ffmpeg, "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=640x360", "-frames:v", "1", filepath.Join(root, "a.png")).CombinedOutput(); err != nil {
		t.Fatalf("%v %s", err, out)
	}
	lib := index.New("图片", root)
	if err := lib.Scan(); err != nil {
		t.Fatal(err)
	}
	old := sched
	sched = newScheduler(1, 1)
	defer func() { sched = old }()
	hold, _ := sched.acquire(context.Background(), Foreground)
	m := NewImages(lib, cache, ffmpeg)
	f := lib.Files(index.Image)[0]
	ctx, cancel := context.WithCancel(context.Background())
	got := make(chan error, 1)
	go func() { _, err := m.Thumb(ctx, f); got <- err }()
	time.Sleep(20 * time.Millisecond)
	cancel()
	select {
	case err := <-got:
		if !errors.Is(err, ErrGone) {
			t.Fatal(err)
		}
	case <-time.After(time.Second):
		t.Fatal("取消后还在排队")
	}
	if left, _ := os.ReadDir(cache); len(left) > 0 {
		t.Fatalf("不该留下文件：%v", left[0].Name())
	}
	hold()
	if _, err := m.Thumb(context.Background(), f); err != nil {
		t.Fatal(err)
	}
}

func TestBacklogReplaces(t *testing.T) {
	b := newBacklog()
	done := make(chan struct{})
	x, y := &index.File{Name: "x"}, &index.File{Name: "y"}
	for range 5 { // 反复扫描不会越堆越多
		b.set([]*index.File{x, y})
	}
	if b.next(done) != x || b.next(done) != y || len(b.files) != 0 {
		t.Fatal("应该各取到一次")
	}
	close(done)
	if b.next(done) != nil {
		t.Fatal("关闭后应该返回 nil")
	}
}
