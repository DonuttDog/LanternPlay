package progress

import (
	"os"
	"testing"
	"time"
)

func newStore(t *testing.T) (*Store, *time.Time) {
	now := time.UnixMilli(1_000_000_000)
	s := Open(t.TempDir(), t.TempDir())
	s.now = func() time.Time { return now }
	return s, &now
}

// 比已有记录旧的不采用（比较的是「距今多久」，不看各设备的时钟）
func TestPutKeepsNewer(t *testing.T) {
	s, now := newStore(t)
	if !s.Put("lib", "a.mp4", 60_000, 600_000, 0, false) {
		t.Fatal("第一条应采用")
	}
	*now = now.Add(time.Minute)
	if s.Put("lib", "a.mp4", 30_000, 600_000, 120_000, false) {
		t.Fatal("两分钟前产生的旧进度不应覆盖一分钟前的")
	}
	e, age, ok := s.Get("lib", "a.mp4")
	if !ok || e.PosMs != 60_000 || age != 60_000 {
		t.Fatalf("记录不对: %+v age=%d", e, age)
	}
}

// posMs=0 分「看完」和「清掉」：只有带 finished 的才算看完
func TestFinishedFlag(t *testing.T) {
	s, _ := newStore(t)
	s.Put("lib", "a.mp4", 0, 600_000, 0, true)
	s.Put("lib", "b.mp4", 0, 600_000, 0, false)
	s.Put("lib", "c.mp4", 300_000, 600_000, 0, true) // 有位置时 finished 无意义
	for p, want := range map[string]bool{"a.mp4": true, "b.mp4": false, "c.mp4": false} {
		if e, _, _ := s.Get("lib", p); e.Finished != want {
			t.Errorf("%s finished=%v，应为 %v", p, e.Finished, want)
		}
	}
}

// 写盘后重新打开还在；移除库时它的记录一起删
func TestFlushReloadAndForget(t *testing.T) {
	dir := t.TempDir()
	s := Open(dir, dir)
	s.Put("lib", "a.mp4", 60_000, 600_000, 0, false)
	s.Put("other", "b.mp4", 0, 600_000, 0, true)
	s.Flush()
	s2 := Open(dir, dir)
	if e, _, ok := s2.Get("other", "b.mp4"); !ok || !e.Finished {
		t.Fatal("重新打开后记录应还在")
	}
	s2.Forget("lib")
	if _, _, ok := s2.Get("lib", "a.mp4"); ok {
		t.Fatal("移除库后记录应删掉")
	}
	if _, _, ok := s2.Get("other", "b.mp4"); !ok {
		t.Fatal("别的库不受影响")
	}
}

// 文件写坏了：用备份，坏的留一份，不能变成空的再被覆盖
func TestBrokenFileUsesBackup(t *testing.T) {
	dir := t.TempDir()
	s := Open(dir, dir)
	s.Put("lib", "a.mp4", 60_000, 600_000, 0, false)
	s.Flush()
	b, _ := os.ReadFile(s.path)
	if err := os.WriteFile(s.path, b[:len(b)-5], 0o644); err != nil {
		t.Fatal(err)
	}
	s2 := Open(dir, dir)
	if _, _, ok := s2.Get("lib", "a.mp4"); !ok {
		t.Fatal("应从备份读回")
	}
	if _, err := os.Stat(s.path + ".bad"); err != nil {
		t.Fatal("坏掉的文件应留一份")
	}
	if m, err := read(s.path); err != nil || len(m) != 1 {
		t.Fatal("正式文件应已修好", err)
	}
}

// 以前放在缓存文件夹里的搬过来；旧文件下一次启动才删
func TestMovesOutOfCache(t *testing.T) {
	dir, cache := t.TempDir(), t.TempDir()
	old := Open(cache, cache)
	old.Put("lib", "a.mp4", 60_000, 600_000, 0, false)
	old.Flush()
	if _, _, ok := Open(dir, cache).Get("lib", "a.mp4"); !ok {
		t.Fatal("应搬过来")
	}
	if _, err := os.Stat(old.path); err != nil {
		t.Fatal("第一次启动还要留着旧文件")
	}
	if _, _, ok := Open(dir, cache).Get("lib", "a.mp4"); !ok {
		t.Fatal("搬过来后应一直在")
	}
	if _, err := os.Stat(old.path); err == nil {
		t.Fatal("第二次启动应删掉旧文件")
	}
}
