// Package library 管理运行中的媒体库：每个库一份索引、文件监控，以及缩略图 / 预览图 / 封面缓存。
package library

import (
	"log"
	"os"
	"path/filepath"
	"sync"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/fresh"
	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/media"
)

type Lib struct {
	ID     string
	Index  *index.Library
	Thumbs *media.Thumbs      // 视频缩略图
	Boards *media.Storyboards // 视频进度预览图
	Covers *media.Covers      // 歌曲和文件夹封面
	Images *media.Images      // 图片缩略图与转换
	Fresh  *fresh.Tracker     // 哪些是新加的；没有 DataDir 时为 nil
	stop   chan struct{}
}

// close 停止文件监控和后台生成（排队的任务全部丢弃）。
func (l *Lib) close() {
	close(l.stop)
	l.Thumbs.Close()
	l.Boards.Close()
	l.Covers.Close()
}

type Registry struct {
	Cfg      *config.Config
	CacheDir string
	DataDir  string // 不能随缓存一起清掉的记录放这里；空的就不记
	FFmpeg   string
	FFprobe  string
	Jobs     int

	newsMu sync.Mutex // 只管 news
	mu     sync.RWMutex
	libs   map[string]*Lib
	news   map[string]*fresh.Tracker // 换位置时库会重建，记录还是同一份
}

func (r *Registry) freshFile(id string) string {
	return filepath.Join(r.DataDir, "fresh", id+".json")
}

// tracker 返回这个库的「新加的」记录；调用前不要拿着 r.mu。
func (r *Registry) tracker(id string) *fresh.Tracker {
	if r.DataDir == "" {
		return nil
	}
	r.newsMu.Lock()
	defer r.newsMu.Unlock()
	if r.news == nil {
		r.news = map[string]*fresh.Tracker{}
	}
	if r.news[id] == nil {
		r.news[id] = fresh.Open(r.freshFile(id))
	}
	return r.news[id]
}

func (r *Registry) start(c config.LibraryConf) *Lib {
	idx := index.New(c.Name, c.Path)
	dir := filepath.Join(r.CacheDir, "libs", c.ID)
	l := &Lib{
		ID: c.ID, Index: idx, stop: make(chan struct{}),
		Thumbs: media.NewThumbs(idx, filepath.Join(dir, "thumbs"), r.FFmpeg, r.Jobs),
		Boards: media.NewStoryboards(idx, filepath.Join(dir, "storyboards"), r.FFmpeg, r.FFprobe, r.Jobs),
		Covers: media.NewCovers(idx, filepath.Join(dir, "covers"), r.FFmpeg),
		Images: media.NewImages(idx, filepath.Join(dir, "images"), r.FFmpeg),
	}
	if l.Fresh = r.tracker(c.ID); l.Fresh != nil {
		idx.OnScan = func(root *index.Folder, unread []string) {
			select {
			case <-l.stop: // 换了位置：旧位置的内容别记进去
			default:
				l.Fresh.Scan(root, unread)
			}
		}
	}
	var syncing sync.Mutex // 连着扫了几次时一个一个来：最后跑的那次看到的一定是最新的内容
	idx.OnChange = func() {
		syncing.Lock()
		defer syncing.Unlock()
		select {
		case <-l.stop: // 已经移除或换了位置：别按旧的内容去清理缓存
			return
		default:
		}
		l.Thumbs.Sync()
		l.Boards.Sync()
		l.Covers.Sync()
		l.Images.Sync()
	}
	return l
}

// MoveLegacyCache 把 0.7 及以前 video / music 两个库直接放在缓存根目录下的缓存，搬到各库自己的目录。
// 只在配置刚从旧格式转换过来时调用一次。
func MoveLegacyCache(cacheDir string) {
	for id, dirs := range map[string][]string{"video": {"thumbs", "storyboards", "images"}, "music": {"covers"}} {
		for _, d := range dirs {
			from, to := filepath.Join(cacheDir, d), filepath.Join(cacheDir, "libs", id, d)
			if _, err := os.Stat(from); err != nil {
				continue
			}
			if _, err := os.Stat(to); err == nil {
				continue
			}
			_ = os.MkdirAll(filepath.Dir(to), 0o755)
			if err := os.Rename(from, to); err != nil {
				log.Printf("[缓存] 搬移 %s 失败，会重新生成: %v", d, err)
			}
		}
	}
}

// Start 加载配置里的全部库：首次扫描同步完成（启动时就能用），然后开始监控。
func (r *Registry) Start() {
	r.mu.Lock()
	r.libs = map[string]*Lib{}
	r.mu.Unlock()
	r.removeOrphanCaches()
	for _, c := range r.Cfg.LibraryList() {
		l := r.start(c)
		if err := l.Index.Scan(); err != nil {
			log.Printf("[%s] 扫描失败", c.Name)
		}
		r.mu.Lock()
		r.libs[c.ID] = l
		r.mu.Unlock()
		go l.Index.Watch(l.stop)
	}
}

// Get 返回运行中的库与它当前的配置。
func (r *Registry) Get(id string) (*Lib, config.LibraryConf, bool) {
	conf, ok := r.Cfg.Library(id)
	if !ok {
		return nil, conf, false
	}
	r.mu.RLock()
	l, ok := r.libs[id]
	r.mu.RUnlock()
	return l, conf, ok
}

// Add 新建库并在后台扫描。
func (r *Registry) Add(name, path string, shareAll bool) (config.LibraryConf, error) {
	c, err := r.Cfg.AddLibrary(name, path, shareAll)
	if err != nil && !config.IsSaveError(err) { // 没写进配置也已经加上了：照样开始扫描，界面提示重启后会丢
		return c, err
	}
	l := r.start(c)
	r.mu.Lock()
	r.libs[c.ID] = l
	r.mu.Unlock()
	go func() {
		if err := l.Index.Scan(); err != nil {
			log.Printf("[%s] 扫描失败", c.Name)
		}
		l.Index.Watch(l.stop)
	}()
	log.Printf("[媒体库] 已添加「%s」", c.Name)
	return c, err
}

// Relocate 把库换到新的位置，在后台扫描。缓存按相对路径和文件大小、时间命名，原样搬过去的文件不用重新生成。
func (r *Registry) Relocate(id, path string) (config.LibraryConf, error) {
	c, err := r.Cfg.SetLibraryPath(id, path)
	if err != nil && !config.IsSaveError(err) {
		return c, err
	}
	r.mu.Lock()
	if old, ok := r.libs[id]; ok {
		old.close()
	}
	if t := r.tracker(id); t != nil {
		t.Rebase()
	}
	l := r.start(c)
	r.libs[id] = l
	r.mu.Unlock()
	go func() {
		if err := l.Index.Scan(); err != nil {
			log.Printf("[%s] 扫描失败", c.Name)
		}
		l.Index.Watch(l.stop)
	}()
	log.Printf("[媒体库] 「%s」换了位置", c.Name)
	return c, err
}

// Compare 看新位置里有没有这个库原来的文件：抽查最多 200 个，返回抽查了几个、找到几个。
// 库现在是空的（盘已经拔了，服务又重启过）时没法比，total 为 0。
func (r *Registry) Compare(id, path string) (found, total int) {
	r.mu.RLock()
	l := r.libs[id]
	r.mu.RUnlock()
	if l == nil {
		return 0, 0
	}
	for _, rel := range l.Index.Sample(200) {
		total++
		if st, err := os.Stat(filepath.Join(path, filepath.FromSlash(rel))); err == nil && !st.IsDir() {
			found++
		}
	}
	return found, total
}

// Remove 停止管理这个库（不删除任何文件）。
func (r *Registry) Remove(id string) error {
	err := r.Cfg.RemoveLibrary(id)
	if err != nil && !config.IsSaveError(err) {
		return err
	}
	r.mu.Lock()
	if l, ok := r.libs[id]; ok {
		l.close()
		delete(r.libs, id)
	}
	r.mu.Unlock()
	if t := r.tracker(id); t != nil {
		t.Remove()
		r.newsMu.Lock()
		delete(r.news, id)
		r.newsMu.Unlock()
	}
	// 缓存也删掉。正在跑的 ffmpeg 可能还占着文件，删不干净的留到下次启动时清理（removeOrphanCaches）
	if err := os.RemoveAll(filepath.Join(r.CacheDir, "libs", id)); err != nil {
		log.Printf("[媒体库] 缓存没删干净，下次启动再清理: %v", err)
	}
	log.Printf("[媒体库] 已移除 %s", id)
	return err
}

// removeOrphanCaches 删除已经不在配置里的库留下的缓存文件夹。
func (r *Registry) removeOrphanCaches() {
	keep := map[string]bool{}
	for _, c := range r.Cfg.LibraryList() {
		keep[c.ID] = true
	}
	dir := filepath.Join(r.CacheDir, "libs")
	entries, _ := os.ReadDir(dir)
	for _, e := range entries {
		if e.IsDir() && !keep[e.Name()] {
			if err := os.RemoveAll(filepath.Join(dir, e.Name())); err == nil {
				log.Printf("[缓存] 删除了已移除的库留下的缓存 %s", e.Name())
			}
		}
	}
}

// Rescan 重新扫描所有库。
func (r *Registry) Rescan() {
	r.mu.RLock()
	libs := make([]*Lib, 0, len(r.libs))
	for _, l := range r.libs {
		libs = append(libs, l)
	}
	r.mu.RUnlock()
	for _, l := range libs {
		_ = l.Index.Scan()
	}
}

// Stop 停止所有文件监控。
func (r *Registry) Stop() {
	r.mu.Lock()
	defer r.mu.Unlock()
	for _, l := range r.libs {
		l.close()
	}
	r.libs = map[string]*Lib{}
}
