package handover

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"testing"
	"time"
)

// 锁跟着进程走，所以真的另起一个进程来当后台服务
func TestMain(m *testing.M) {
	dir := os.Getenv("RP_HANDOVER_DIR")
	if dir == "" {
		os.Exit(m.Run())
	}
	asked, err := Hold(dir)
	if errors.Is(err, ErrRunning) {
		os.Exit(3)
	}
	if err != nil {
		os.Exit(4)
	}
	if os.Getenv("RP_HANDOVER_DEAF") == "" {
		<-asked
		time.Sleep(300 * time.Millisecond) // 收拾一会儿才退出
		_ = os.WriteFile(filepath.Join(dir, "done"), nil, 0o600)
		os.Exit(0)
	}
	select {}
}

func background(t *testing.T, dir string, env ...string) *exec.Cmd {
	t.Helper()
	c := exec.Command(os.Args[0])
	c.Env = append(append(os.Environ(), "RP_HANDOVER_DIR="+dir), env...)
	if err := c.Start(); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = c.Process.Kill(); _ = c.Wait() })
	return c
}

func waitHeld(t *testing.T, dir string) {
	t.Helper()
	for range 100 {
		if held(filepath.Join(dir, lockName)) {
			return
		}
		time.Sleep(50 * time.Millisecond)
	}
	t.Fatal("后台进程没有占住锁")
}

func TestTakeOver(t *testing.T) {
	dir := t.TempDir()
	if took, err := TakeOver(dir, time.Second); took || err != nil {
		t.Fatalf("没有后台服务时：%v %v", took, err)
	}
	_ = os.WriteFile(filepath.Join(dir, stopName), nil, 0o600) // 上次留下的，不能让新启动的后台服务马上退出
	background(t, dir)
	waitHeld(t, dir)
	time.Sleep(2 * pollEvery)
	if !held(filepath.Join(dir, lockName)) {
		t.Fatal("被上次留下的文件叫停了")
	}

	second := background(t, dir)
	if err := second.Wait(); second.ProcessState.ExitCode() != 3 {
		t.Fatalf("第二个后台服务应发现已经有一个了：%v", err)
	}

	if took, err := TakeOver(dir, 10*time.Second); !took || err != nil {
		t.Fatalf("应接手：%v %v", took, err)
	}
	if _, err := os.Stat(filepath.Join(dir, "done")); err != nil {
		t.Fatal("没等后台服务收拾完就接手了")
	}
	if _, err := os.Stat(filepath.Join(dir, stopName)); err == nil {
		t.Fatal("交接完应删掉 background.stop")
	}
}

// 后台服务被强行结束：锁自动放开，不会以为它还在
func TestTakeOverKilled(t *testing.T) {
	dir := t.TempDir()
	c := background(t, dir, "RP_HANDOVER_DEAF=1")
	waitHeld(t, dir)
	if took, err := TakeOver(dir, 300*time.Millisecond); took || err == nil {
		t.Fatalf("它不肯退出时应报错：%v %v", took, err)
	}
	_ = c.Process.Kill()
	_ = c.Wait()
	if took, err := TakeOver(dir, time.Second); took || err != nil {
		t.Fatalf("已经结束了：%v %v", took, err)
	}
}
