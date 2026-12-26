package playerupdate

import (
	"os"
	"path/filepath"
	"testing"
	"time"
)

func fakePlayer(t *testing.T, dir, version, marker string) {
	t.Helper()
	if err := os.MkdirAll(filepath.Join(dir, "app"), 0o755); err != nil {
		t.Fatal(err)
	}
	cfg := "[Application]\napp.mainclass=x\n[JavaOptions]\njava-options=-Dfile.encoding=UTF-8\njava-options=-Drp.version=" + version + "\n"
	must(t, os.WriteFile(filepath.Join(dir, "app", "RemotePlayerDesktop.cfg"), []byte(cfg), 0o644))
	must(t, os.WriteFile(filepath.Join(dir, Exe), []byte(marker), 0o644))
}

func must(t *testing.T, err error) {
	t.Helper()
	if err != nil {
		t.Fatal(err)
	}
}

func exeOf(t *testing.T, dir string) string {
	b, err := os.ReadFile(filepath.Join(dir, Exe))
	must(t, err)
	return string(b)
}

func TestNothingStaged(t *testing.T) {
	base := t.TempDir()
	fakePlayer(t, filepath.Join(base, Current), "0.13.2", "old")
	if v, err := Apply(base); v != "" || err != nil {
		t.Fatalf("got %q %v", v, err)
	}
	// 复制到一半（还叫 .tmp、或者缺 exe）的不算
	must(t, os.MkdirAll(filepath.Join(base, Staged+".tmp"), 0o755))
	must(t, os.MkdirAll(filepath.Join(base, Staged, "app"), 0o755))
	if v := Pending(base); v != "" {
		t.Fatalf("pending %q", v)
	}
}

func TestSwap(t *testing.T) {
	base := t.TempDir()
	fakePlayer(t, filepath.Join(base, Current), "0.13.2", "old")
	fakePlayer(t, filepath.Join(base, Staged), "0.14.0", "new")
	must(t, os.MkdirAll(filepath.Join(base, Old, "junk"), 0o755)) // 上次没删掉的
	if v := Pending(base); v != "0.14.0" {
		t.Fatalf("pending %q", v)
	}
	v, err := Apply(base)
	if err != nil || v != "0.14.0" {
		t.Fatalf("got %q %v", v, err)
	}
	if exeOf(t, filepath.Join(base, Current)) != "new" || Version(filepath.Join(base, Current)) != "0.14.0" {
		t.Fatal("not swapped")
	}
	for _, d := range []string{Staged, Old} {
		if _, err := os.Stat(filepath.Join(base, d)); !os.IsNotExist(err) {
			t.Fatalf("%s left: %v", d, err)
		}
	}
	// 第一次装（还没有 desktop）也能换上
	base2 := t.TempDir()
	fakePlayer(t, filepath.Join(base2, Staged), "0.14.0", "new")
	if v, err := Apply(base2); v != "0.14.0" || err != nil || exeOf(t, filepath.Join(base2, Current)) != "new" {
		t.Fatalf("fresh: %q %v", v, err)
	}
}

func TestLockedByAnotherUpdater(t *testing.T) {
	base := t.TempDir()
	fakePlayer(t, filepath.Join(base, Current), "0.13.2", "old")
	fakePlayer(t, filepath.Join(base, Staged), "0.14.0", "new")
	lockFile := filepath.Join(base, Lock)
	must(t, os.WriteFile(lockFile, nil, 0o644))
	if v, err := Apply(base); err != ErrBusy || v != "" || exeOf(t, filepath.Join(base, Current)) != "old" {
		t.Fatalf("别人正在换时不该动：%q %v", v, err)
	}
	// 上次异常退出留下的旧锁不挡
	old := time.Now().Add(-10 * time.Minute)
	must(t, os.Chtimes(lockFile, old, old))
	if v, err := Apply(base); err != nil || v != "0.14.0" {
		t.Fatalf("旧锁应该忽略：%q %v", v, err)
	}
	if _, err := os.Stat(lockFile); !os.IsNotExist(err) {
		t.Fatal("锁没删")
	}
}

func TestBusyWhenFileLocked(t *testing.T) {
	base := t.TempDir()
	cur := filepath.Join(base, Current)
	fakePlayer(t, cur, "0.13.2", "old")
	fakePlayer(t, filepath.Join(base, Staged), "0.14.0", "new")
	// 模拟播放器开着：Windows 上打开着的文件所在的文件夹改不了名
	f, err := os.Open(filepath.Join(cur, "app", "RemotePlayerDesktop.cfg"))
	must(t, err)
	v, err := Apply(base)
	f.Close()
	if err != ErrBusy || v != "" {
		t.Skipf("这个系统上打开的文件不挡改名（%q %v）", v, err)
	}
	if exeOf(t, cur) != "old" || Pending(base) != "0.14.0" {
		t.Fatal("should be untouched")
	}
	if v, err := Apply(base); v != "0.14.0" || err != nil {
		t.Fatalf("after close: %q %v", v, err)
	}
}

// 用真的播放器验证「开着换不了、关了换得上」：RP_PLAYERUPDATE_BASE 指向放着 desktop 和 desktop.new 的文件夹，
// RP_PLAYERUPDATE_EXPECT=busy（播放器开着）或 swapped（已关）。平时跳过。
func TestRealPlayer(t *testing.T) {
	base, want := os.Getenv("RP_PLAYERUPDATE_BASE"), os.Getenv("RP_PLAYERUPDATE_EXPECT")
	if base == "" {
		t.Skip("RP_PLAYERUPDATE_BASE 没设")
	}
	v, err := Apply(base)
	t.Logf("Apply = %q, %v", v, err)
	switch want {
	case "busy":
		if err != ErrBusy || Pending(base) == "" {
			t.Fatalf("应该换不了：%q %v", v, err)
		}
	case "swapped":
		if err != nil || v == "" || Pending(base) != "" {
			t.Fatalf("应该换上了：%q %v", v, err)
		}
	}
}
