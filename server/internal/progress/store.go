// Package progress 保存各设备共享的播放进度（断点），让手机和电脑之间接着看。
package progress

import (
	"encoding/json"
	"log"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"

	"remoteplayer/server/internal/config"
)

// Entry 一条进度。PosMs 为 0 时看 Finished：true 是看完了，false 是进度被清掉了（只看了几秒、拖回开头）。
// 两种都参与同步，这样一台设备看完或清掉后另一台不会再提示继续播放；只有看完时另一台才打「看过」的勾。
// 0.13.0 及以前的客户端不发 finished，它们的 0 按「清掉了」处理。
type Entry struct {
	PosMs    int64 `json:"posMs"`
	DurMs    int64 `json:"durMs"`
	At       int64 `json:"at"` // 服务端时间（毫秒）
	Finished bool  `json:"finished,omitempty"`
}

const maxEntries = 3000

type Store struct {
	path  string
	wmu   sync.Mutex // 写盘互斥：定时保存和退出时的 Flush 可能同时来
	mu    sync.Mutex
	m     map[string]Entry
	timer *time.Timer
	now   func() time.Time
}

// Open 读取 dir/progress.json；读不出来时用备份 progress.json.bak，坏掉的那份另存为 progress.json.bad。
//
// 0.18 及以前放在 legacyDir（缓存文件夹），清缓存时会一起没掉：dir 里还没有时从那里读，搬过来。
// 旧文件留到下一次启动再删：新版起不来、换回旧版时还能用。
func Open(dir, legacyDir string) *Store {
	s := &Store{path: filepath.Join(dir, "progress.json"), m: map[string]Entry{}, now: time.Now}
	legacy := filepath.Join(legacyDir, "progress.json")
	m, err := read(s.path)
	if err == nil {
		s.m = m
		if legacy != s.path {
			_ = os.Remove(legacy)
		}
		return s
	}
	if !os.IsNotExist(err) {
		_ = os.Rename(s.path, s.path+".bad")
	}
	for _, p := range []string{s.path + ".bak", legacy} {
		if m, e := read(p); e == nil {
			s.m = m
			log.Printf("[进度] 从 %s 读回了 %d 条进度", filepath.Base(p), len(m))
			s.save()
			break
		}
	}
	return s
}

func read(p string) (map[string]Entry, error) {
	b, err := os.ReadFile(p)
	if err != nil {
		return nil, err
	}
	m := map[string]Entry{}
	if err := json.Unmarshal(b, &m); err != nil {
		return nil, err
	}
	if m == nil {
		m = map[string]Entry{}
	}
	return m, nil
}

func key(lib, path string) string { return lib + ":" + path }

// Get 返回记录和它距今的毫秒数。
func (s *Store) Get(lib, path string) (Entry, int64, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	e, ok := s.m[key(lib, path)]
	return e, s.now().UnixMilli() - e.At, ok
}

// Put 写入一条 ageMs 毫秒前产生的进度；比已有记录旧就忽略。返回是否采用。
func (s *Store) Put(lib, path string, posMs, durMs, ageMs int64, finished bool) bool {
	if ageMs < 0 {
		ageMs = 0
	}
	at := s.now().UnixMilli() - ageMs
	s.mu.Lock()
	defer s.mu.Unlock()
	k := key(lib, path)
	if old, ok := s.m[k]; ok && old.At > at {
		return false
	}
	s.m[k] = Entry{PosMs: max(posMs, 0), DurMs: max(durMs, 0), At: at, Finished: finished && posMs <= 0}
	if len(s.m) > maxEntries {
		s.trim()
	}
	s.scheduleSave()
	return true
}

// Forget 删除某个库的全部记录（库被移除时）。
func (s *Store) Forget(lib string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	p := lib + ":"
	for k := range s.m {
		if len(k) > len(p) && k[:len(p)] == p {
			delete(s.m, k)
		}
	}
	s.scheduleSave()
}

func (s *Store) trim() {
	type kv struct {
		k  string
		at int64
	}
	all := make([]kv, 0, len(s.m))
	for k, e := range s.m {
		all = append(all, kv{k, e.At})
	}
	sort.Slice(all, func(i, j int) bool { return all[i].at > all[j].at })
	for _, x := range all[maxEntries:] {
		delete(s.m, x.k)
	}
}

// 写盘合并到 2 秒一次
func (s *Store) scheduleSave() {
	if s.timer != nil {
		return
	}
	s.timer = time.AfterFunc(2*time.Second, func() {
		s.mu.Lock()
		s.timer = nil
		s.mu.Unlock()
		s.save()
	})
}

// Flush 立即写盘（退出前调用）。
func (s *Store) Flush() {
	s.mu.Lock()
	if s.timer != nil {
		s.timer.Stop()
		s.timer = nil
	}
	s.mu.Unlock()
	s.save()
}

// save 和 config.json 一样写：完整写好、刷盘再替换，并留一份内容相同的备份。
func (s *Store) save() {
	s.wmu.Lock()
	defer s.wmu.Unlock()
	s.mu.Lock()
	b, _ := json.Marshal(s.m)
	s.mu.Unlock()
	_ = os.MkdirAll(filepath.Dir(s.path), 0o755)
	if err := config.WriteFileSync(s.path, b); err != nil {
		log.Printf("[进度] 保存失败: %v", err)
		return
	}
	_ = config.WriteFileSync(s.path+".bak", b)
}
