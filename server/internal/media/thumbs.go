package media

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"errors"
	"fmt"
	"log"
	"os"
	"path/filepath"
	"strconv"
	"sync"
	"time"

	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/texts"
)

// Thumbs 生成并缓存视频缩略图。缓存文件名由“相对路径+大小+修改时间”哈希得到，
// 视频被删除、改名或修改后，旧缓存会在下次清理时删掉，缓存不会无限增长。
type Thumbs struct {
	lib    *index.Library
	dir    string
	ffmpeg string
	jobs   int

	still  sync.Mutex
	flight flight
	queue  *backlog
	stopper
}

func NewThumbs(lib *index.Library, dir, ffmpeg string, jobs int) *Thumbs {
	if jobs < 1 {
		jobs = 1
	}
	t := &Thumbs{lib: lib, dir: dir, ffmpeg: ffmpeg, jobs: jobs, queue: newBacklog(), stopper: newStopper()}
	_ = os.MkdirAll(dir, 0o755)
	dropMarks(dir, oldBadExt)
	for i := 0; i < jobs; i++ {
		go t.worker()
	}
	return t
}

func Key(f *index.File) string {
	h := sha1.Sum([]byte(fmt.Sprintf("%s|%d|%d", f.Path, f.Size, f.ModTime)))
	return hex.EncodeToString(h[:10])
}

func (t *Thumbs) pathOf(f *index.File) string { return filepath.Join(t.dir, Key(f)+".jpg") }
func (t *Thumbs) badOf(f *index.File) string  { return filepath.Join(t.dir, Key(f)+badExt) }

// Get 返回缩略图路径，没有则立即生成。还在排队时 req 取消就不生成了，返回 ErrGone。
func (t *Thumbs) Get(req context.Context, f *index.File) (string, error) {
	p := t.pathOf(f)
	if _, err := os.Stat(p); err == nil {
		return p, nil
	}
	if _, err := os.Stat(t.badOf(f)); err == nil {
		return "", texts.T("thumb_impossible")
	}
	if t.ffmpeg == "" {
		return "", texts.T("no_ffmpeg")
	}
	if err := t.generate(req, f, false); err != nil {
		return "", err
	}
	return p, nil
}

// Still 返回视频第 sec 秒的一帧大图（宽 1280 以内），给首页「继续」用。每个视频只留最近要过的一张。
// 截不出来时报错，客户端先放着小图，下次再要；拿小图顶替的话，会被当成大图缓存好几天。
func (t *Thumbs) Still(f *index.File, sec int) (string, error) {
	prefix := filepath.Join(t.dir, Key(f)+".at")
	out := fmt.Sprintf("%s%d.jpg", prefix, sec)
	if _, err := os.Stat(out); err == nil {
		return out, nil
	}
	if t.ffmpeg == "" {
		return "", texts.T("no_ffmpeg")
	}
	src, err := t.lib.Abs(f.Path)
	if err != nil {
		return "", err
	}
	t.still.Lock() // 一次截一张：首页只要一张，不和播放抢
	defer t.still.Unlock()
	if _, err := os.Stat(out); err == nil {
		return out, nil
	}
	tmp := prefix + ".tmp.jpg"
	_, _ = runFF(t.ctx, Foreground, 15*time.Second, t.ffmpeg, "-hide_banner", "-loglevel", "error", "-ss", strconv.Itoa(sec), "-i", src,
		"-vf", "scale='min(1280,iw)':-2", "-frames:v", "1", "-q:v", "4", "-y", tmp)
	if st, e := os.Stat(tmp); e != nil || st.Size() == 0 {
		_ = os.Remove(tmp)
		return "", texts.T("thumb_no_frame")
	}
	old, _ := filepath.Glob(prefix + "[0-9]*.jpg")
	if err := os.Rename(tmp, out); err != nil {
		return "", err
	}
	for _, p := range old {
		if p != out {
			_ = os.Remove(p)
		}
	}
	return out, nil
}

// generate 生成一张缩略图；同一文件并发请求只跑一次 ffmpeg。
func (t *Thumbs) generate(req context.Context, f *index.File, bg bool) error {
	return t.flight.do(req, Key(f), func() error {
		if _, err := os.Stat(t.pathOf(f)); err == nil { // 刚好有别的请求生成完
			return nil
		}
		return t.render(req, f, bg)
	})
}

func (t *Thumbs) render(req context.Context, f *index.File, bg bool) error {
	src, err := t.lib.Abs(f.Path)
	if err != nil {
		return err
	}
	out := t.pathOf(f)
	tmp := out + ".tmp.jpg"
	// 先尝试第 15 秒附近挑一帧代表性画面；视频太短则从头取
	var lastErr error
	var lastOut []byte
	for _, ss := range []string{"15", "0"} {
		outb, err := runFor(req, t.ctx, prio(bg), 40*time.Second, t.ffmpeg, "-hide_banner", "-loglevel", "error", "-ss", ss, "-i", src,
			"-vf", "thumbnail=24,scale=360:-2", "-frames:v", "1", "-q:v", "5", "-y", tmp)
		if errors.Is(err, ErrGone) {
			_ = os.Remove(tmp)
			return err
		}
		if st, e := os.Stat(tmp); e == nil && st.Size() > 0 {
			return os.Rename(tmp, out)
		}
		if t.ctx.Err() != nil { // 库被移除了
			_ = os.Remove(tmp)
			return t.ctx.Err()
		}
		lastErr, lastOut = err, outb
		if err != nil && ss == "0" {
			log.Printf("[缩略图] %s 失败: %v %s", logID(f), err, logText(string(outb), src))
		}
	}
	_ = os.Remove(tmp)
	if sourceBad(lastErr, lastOut, src) { // 超时、盘断开之类的不记，下次再试
		_ = os.WriteFile(t.badOf(f), nil, 0o644)
	}
	return texts.T("thumb_failed")
}

func (t *Thumbs) worker() {
	for {
		f := t.queue.next(t.done)
		if f == nil {
			return
		}
		if _, err := os.Stat(t.pathOf(f)); err == nil {
			continue
		}
		if _, err := os.Stat(t.badOf(f)); err == nil {
			continue
		}
		_ = t.generate(t.ctx, f, true)
	}
}

// Sync 在每次扫描后调用：删除不再对应任何视频的缓存，并把缺失的缩略图加入后台队列。
func (t *Thumbs) Sync() {
	if t.closed() {
		return
	}
	files := t.lib.Files(index.Video)
	want := make(map[string]bool, len(files))
	for _, f := range files {
		want[Key(f)] = true
	}
	if removed := cleanCache(t.lib, t.dir, want); removed > 0 {
		log.Printf("[缩略图] 清理了 %d 个过期缓存", removed)
	}
	if t.ffmpeg == "" {
		return
	}
	have := cachedNames(t.dir)
	var todo []*index.File
	for _, f := range files {
		if k := Key(f); !have[k+".jpg"] && !have[k+badExt] {
			todo = append(todo, f)
		}
	}
	t.queue.set(todo)
}
