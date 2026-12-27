package media

import (
	"bytes"
	"errors"
	"log"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/texts"
)

// 专辑封面：同目录 cover/folder/front 图片 → 歌曲内嵌封面 → 文件夹里第一首有封面的歌。
// 统一缩放到最长边 512 存为 jpg。缓存文件名同缩略图：图片或歌曲的“路径+大小+修改时间”哈希，
// 确认歌曲没有内嵌封面时写一个 .nocover 标记，避免反复调用 ffmpeg。
// （0.18 及以前的标记叫 .none，服务退出、提取超时时也会误写，所以启动时全部删掉、重新确认一遍。）

const coverMax = 512

var ErrNoCover = texts.T("no_cover")

type Covers struct {
	lib    *index.Library
	dir    string
	ffmpeg string

	mu       sync.Mutex
	has      map[string]bool // 文件夹相对路径 → 是否能给出封面（自身或子文件夹）
	inflight map[string]chan struct{}
	retryAt  map[string]time.Time // 没弄清有没有封面的（超时、读不出来）：过一阵再试
	queue    *backlog
	stopper
}

func NewCovers(lib *index.Library, dir, ffmpeg string) *Covers {
	c := &Covers{lib: lib, dir: dir, ffmpeg: ffmpeg, has: map[string]bool{}, inflight: map[string]chan struct{}{}, retryAt: map[string]time.Time{}, queue: newBacklog(), stopper: newStopper()}
	_ = os.MkdirAll(dir, 0o755)
	dropMarks(dir, ".none")
	go c.worker()
	return c
}

// HasCover 便宜地判断文件夹是否有封面：有封面图片文件，或其中（含子文件夹）某首歌的封面已缓存。
func (c *Covers) HasCover(folder string) bool {
	if c == nil {
		return false
	}
	folder, err := index.CleanRel(folder)
	if err != nil {
		return false
	}
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.has[folder]
}

func (c *Covers) markHas(folder string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	for {
		c.has[folder] = true
		if folder == "" {
			return
		}
		folder = parentRel(folder)
	}
}

func parentRel(rel string) string {
	if i := strings.LastIndex(rel, "/"); i >= 0 {
		return rel[:i]
	}
	return ""
}

// coverImage 是扫描时记下的文件夹封面图片（见 index.FolderCoverNames），不再读目录。
func (c *Covers) coverImage(folder string) (*index.File, bool) {
	fd, ok := c.lib.Folder(folder)
	if !ok || fd.Cover == nil {
		return nil, false
	}
	return fd.Cover, true
}

// ForSong 返回歌曲封面的本地文件路径：同名图片 → 文件夹封面 → 内嵌封面。
func (c *Covers) ForSong(f *index.File) (string, error) {
	if f.Cover != nil {
		return c.fromImage(f.Cover)
	}
	if img, ok := c.coverImage(parentRel(f.Path)); ok {
		return c.fromImage(img)
	}
	return c.embedded(f)
}

// ForFolder 返回文件夹封面：封面图片 → 文件夹里的歌（按名称顺序）→ 子文件夹（最多 3 层）。
// skip 为 true 的子文件夹不往里找（对手机隐藏的私密文件夹）。
func (c *Covers) ForFolder(folder string, skip func(rel string) bool) (string, error) {
	fd, ok := c.lib.Folder(folder)
	if !ok {
		return "", ErrNoCover
	}
	return c.folderCover(fd, 3, skip)
}

func (c *Covers) folderCover(fd *index.Folder, depth int, skip func(rel string) bool) (string, error) {
	if img, ok := c.coverImage(fd.Path); ok {
		return c.fromImage(img)
	}
	for _, f := range fd.Files {
		if f.Type != index.Audio {
			continue
		}
		if p, err := c.ForSong(f); err == nil {
			return p, nil
		}
	}
	if depth > 0 {
		for _, sub := range fd.Folders {
			if skip != nil && skip(sub.Path) {
				continue
			}
			if p, err := c.folderCover(sub, depth-1, skip); err == nil {
				return p, nil
			}
		}
	}
	return "", ErrNoCover
}

func (c *Covers) jpgOf(f *index.File) string  { return filepath.Join(c.dir, Key(f)+".jpg") }
func (c *Covers) noneOf(f *index.File) string { return filepath.Join(c.dir, Key(f)+".nocover") }

// fromImage 把封面图片缩放后缓存；没有 ffmpeg 或缩放失败时直接用原图。
func (c *Covers) fromImage(img *index.File) (string, error) {
	out := c.jpgOf(img)
	if _, err := os.Stat(out); err == nil {
		return out, nil
	}
	src, err := c.lib.Abs(img.Path)
	if err != nil {
		return "", err
	}
	if c.ffmpeg == "" {
		return src, nil
	}
	if c.extract(Key(img), src, out, false) == coverOK {
		return out, nil
	}
	return src, nil
}

// embedded 取歌曲内嵌封面（已缓存或现场提取）。
func (c *Covers) embedded(f *index.File) (string, error) {
	out := c.jpgOf(f)
	if _, err := os.Stat(out); err == nil {
		return out, nil
	}
	if _, err := os.Stat(c.noneOf(f)); err == nil || c.ffmpeg == "" {
		return "", ErrNoCover
	}
	src, err := c.lib.Abs(f.Path)
	if err != nil {
		return "", err
	}
	if c.extractSong(f, src, false) {
		return out, nil
	}
	return "", ErrNoCover
}

// extractSong 提取内嵌封面；只有 ffmpeg 正常跑完、确实没有封面时才记下来。
// 服务退出、超时、文件暂时读不出来都不算（以前会记成没有，从此再也不显示）。
func (c *Covers) extractSong(f *index.File, src string, bg bool) bool {
	k := Key(f)
	c.mu.Lock()
	wait := time.Now().Before(c.retryAt[k])
	c.mu.Unlock()
	if wait {
		return false
	}
	switch c.extract(k, src, c.jpgOf(f), bg) {
	case coverOK:
		c.markHas(parentRel(f.Path))
		return true
	case coverNone:
		_ = os.WriteFile(c.noneOf(f), nil, 0o644)
	case coverUnknown:
		c.mu.Lock()
		c.retryAt[k] = time.Now().Add(time.Hour)
		c.mu.Unlock()
	}
	return false
}

// extract 的结果
type coverResult int

const (
	coverOK      coverResult = iota
	coverNone                // 确认没有
	coverUnknown             // 没弄清
	coverShared              // 别的请求正在提取，它会记结果；这次没拿到
)

// extract 用 ffmpeg 取第一路视频流（图片本身或内嵌封面），缩到最长边 512 存为 jpg。
// 同一键的并发请求只跑一次。
func (c *Covers) extract(key, src, out string, bg bool) coverResult {
	c.mu.Lock()
	if ch, ok := c.inflight[key]; ok {
		c.mu.Unlock()
		<-ch
		if _, err := os.Stat(out); err == nil {
			return coverOK
		}
		return coverShared
	}
	ch := make(chan struct{})
	c.inflight[key] = ch
	c.mu.Unlock()
	defer func() {
		c.mu.Lock()
		delete(c.inflight, key)
		c.mu.Unlock()
		close(ch)
	}()

	tmp := out + ".tmp.jpg"
	outb, err := runFF(c.ctx, prio(bg), 30*time.Second, c.ffmpeg, "-hide_banner", "-loglevel", "error", "-i", src,
		"-map", "0:v:0", "-an", "-sn", "-frames:v", "1",
		"-vf", "scale='min(512,iw)':'min(512,ih)':force_original_aspect_ratio=decrease",
		"-q:v", "3", "-y", tmp)
	if st, err := os.Stat(tmp); err == nil && st.Size() > 0 {
		if os.Rename(tmp, out) == nil {
			return coverOK
		}
		return coverUnknown
	}
	_ = os.Remove(tmp)
	if c.ctx.Err() != nil || errors.Is(err, ErrTimeout) {
		return coverUnknown
	}
	if bytes.Contains(outb, []byte("matches no streams")) {
		return coverNone
	}
	// 其他错误（文件坏了）也算没有，但要先确认文件此刻读得出来：外接盘断开、被别的程序占用时不能记
	if sourceBad(err, outb, src) {
		return coverNone
	}
	return coverUnknown
}

func readable(p string) bool {
	f, err := os.Open(p)
	if err != nil {
		return false
	}
	defer f.Close()
	_, err = f.Read(make([]byte, 1))
	return err == nil
}

func (c *Covers) worker() {
	for {
		f := c.queue.next(c.done)
		if f == nil {
			return
		}
		if _, err := os.Stat(c.jpgOf(f)); err == nil {
			continue
		}
		if _, err := os.Stat(c.noneOf(f)); err == nil {
			continue
		}
		src, err := c.lib.Abs(f.Path)
		if err != nil {
			continue
		}
		c.extractSong(f, src, true)
	}
}

// Sync 在每次扫描后调用：删除不再对应任何歌曲/封面图片的缓存，重算各文件夹的 hasCover，
// 并把还没检查过内嵌封面的歌曲（所在文件夹没有封面图片时）加入后台队列。
func (c *Covers) Sync() {
	if c.closed() {
		return
	}
	root, ok := c.lib.Folder("")
	if !ok {
		return
	}
	want := map[string]bool{}
	has := map[string]bool{}
	cached := cachedNames(c.dir)
	var todo []*index.File
	var walk func(fd *index.Folder) bool
	walk = func(fd *index.Folder) bool {
		found := false
		hasImg := fd.Cover != nil
		if hasImg {
			want[Key(fd.Cover)] = true
			found = true
		}
		for _, f := range fd.Files {
			if f.Type != index.Audio {
				continue
			}
			want[Key(f)] = true
			if f.Cover != nil {
				want[Key(f.Cover)] = true
				found = true
				continue
			}
			if cached[Key(f)+".jpg"] {
				found = true
			} else if !hasImg && !cached[Key(f)+".nocover"] {
				todo = append(todo, f)
			}
		}
		for _, sub := range fd.Folders {
			if walk(sub) {
				found = true
			}
		}
		if found {
			has[fd.Path] = true
		}
		return found
	}
	walk(root)
	c.mu.Lock()
	c.has = has
	c.mu.Unlock()
	if n := cleanCache(c.lib, c.dir, want); n > 0 {
		log.Printf("[封面] 清理了 %d 个过期缓存", n)
	}
	if c.ffmpeg == "" {
		return
	}
	c.queue.set(todo)
}
