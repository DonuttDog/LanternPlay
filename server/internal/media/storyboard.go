package media

import (
	"context"
	"encoding/json"
	"fmt"
	"image"
	_ "image/jpeg"
	"log"
	"math"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/texts"
)

// 进度预览图（storyboard）：每隔 Interval 秒取一帧，缩成 160 宽，拼成 10×10 的雪碧图。
const (
	SBCols      = 10
	SBRows      = 10
	SBTileW     = 160
	SBMaxFrames = 400
	sbMinStep   = 2
)

// StoryboardInfo 是 /api/storyboard 返回给手机的描述。第 k 帧（时间约 k*Interval 秒）
// 在第 k/100 张图里，位于第 (k%100)/Cols 行、第 k%Cols 列。
type StoryboardInfo struct {
	Interval float64 `json:"interval"`
	Cols     int     `json:"cols"`
	Rows     int     `json:"rows"`
	TileW    int     `json:"tileW"`
	TileH    int     `json:"tileH"`
	Count    int     `json:"count"`
	Images   int     `json:"images"`
}

// StoryboardParams 由时长（秒）算出抽帧间隔、帧数、图片张数。
// 间隔取 2–10 秒并保证不超过 400 帧；超长视频（>4000 秒）为覆盖全片，间隔会超过 10 秒。
func StoryboardParams(dur float64) (interval float64, count, images int) {
	if dur <= 0 {
		return 0, 0, 0
	}
	// 时长 ≤ 800 秒用 2 秒；再长则按 400 帧均分（整秒），到 4000 秒时恰为 10 秒
	step := math.Max(math.Ceil(dur/SBMaxFrames), sbMinStep)
	// 第 k 帧取自 k*step 秒；ffmpeg 的 fps 滤镜在片尾半个间隔内不会再出帧，帧数按保守值算，
	// 宁少一格（手机取到最后一格）也不要指向一格黑图
	count = int(math.Floor((dur-step/2)/step)) + 1
	if count > SBMaxFrames {
		count = SBMaxFrames
	}
	if count < 1 {
		count = 1
	}
	per := SBCols * SBRows
	return step, count, (count + per - 1) / per
}

type Storyboards struct {
	lib     *index.Library
	dir     string
	ffmpeg  string
	ffprobe string

	mu      sync.Mutex
	pending map[string]bool
	retryAt map[string]time.Time // 这次没做成、又不是文件坏了的（盘断开、超时）：过一阵再试
	queue   chan *index.File
	stopper
}

// NewStoryboards 创建预览图生成器；jobs 为后台并发数（沿用 ThumbJobs）。
func NewStoryboards(lib *index.Library, dir, ffmpeg, ffprobe string, jobs int) *Storyboards {
	if jobs < 1 {
		jobs = 1
	}
	s := &Storyboards{lib: lib, dir: dir, ffmpeg: ffmpeg, ffprobe: ffprobe, pending: map[string]bool{}, retryAt: map[string]time.Time{}, queue: make(chan *index.File, 1000), stopper: newStopper()}
	_ = os.MkdirAll(dir, 0o755)
	dropMarks(dir, oldBadExt)
	for i := 0; i < jobs; i++ {
		go s.worker()
	}
	return s
}

func (s *Storyboards) jsonOf(f *index.File) string { return filepath.Join(s.dir, Key(f)+".json") }
func (s *Storyboards) badOf(f *index.File) string  { return filepath.Join(s.dir, Key(f)+badExt) }

// ImagePath 返回第 i 张雪碧图的缓存路径。
func (s *Storyboards) ImagePath(f *index.File, i int) string {
	return filepath.Join(s.dir, fmt.Sprintf("%s.%d.jpg", Key(f), i))
}

// boardRetry 是没做成的预览图隔多久可以再试
const boardRetry = 5 * time.Minute

// ErrPending 表示已排队生成，稍后再来取。
var ErrPending = texts.T("preview_pending")

// Get 返回已生成的描述；没有则加入后台队列并返回 ErrPending。
func (s *Storyboards) Get(f *index.File) (*StoryboardInfo, error) {
	if info, err := s.load(f); err == nil {
		s.touch(f)
		return info, nil
	}
	if _, err := os.Stat(s.badOf(f)); err == nil {
		return nil, texts.T("preview_impossible")
	}
	if s.ffmpeg == "" {
		return nil, texts.T("no_ffmpeg")
	}
	key := Key(f)
	s.mu.Lock()
	defer s.mu.Unlock()
	if at, ok := s.retryAt[key]; ok { // 客户端每几秒来问一次，不能每次都重新做
		if time.Now().Before(at) {
			return nil, texts.T("preview_later")
		}
		delete(s.retryAt, key)
	}
	if !s.pending[key] {
		select {
		case s.queue <- f:
			s.pending[key] = true
		default:
			return nil, texts.T("preview_queue_full")
		}
	}
	return nil, ErrPending
}

func (s *Storyboards) load(f *index.File) (*StoryboardInfo, error) {
	b, err := os.ReadFile(s.jsonOf(f))
	if err != nil {
		return nil, err
	}
	var info StoryboardInfo
	if err := json.Unmarshal(b, &info); err != nil {
		return nil, err
	}
	return &info, nil
}

func (s *Storyboards) worker() {
	for {
		var f *index.File
		select {
		case <-s.done:
			return
		case f = <-s.queue:
		}
		generated := false
		if _, err := s.load(f); err != nil {
			if err := s.generate(f); err != nil {
				src, _ := s.lib.Abs(f.Path)
				log.Printf("[预览图] %s 失败: %s", logID(f), logText(err.Error(), src))
				if s.ctx.Err() == nil && sourceBad(err, []byte(err.Error()), src) { // 超时、盘断开、库被移除都不算
					_ = os.WriteFile(s.badOf(f), nil, 0o644)
				} else {
					s.mu.Lock()
					s.retryAt[Key(f)] = time.Now().Add(boardRetry)
					s.mu.Unlock()
				}
			} else {
				generated = true
			}
		}
		s.mu.Lock()
		delete(s.pending, Key(f))
		s.mu.Unlock()
		if generated {
			s.trim(StoryboardCap)
		}
	}
}

// StoryboardCap 是每个库的进度条预览图缓存上限。超出时删掉最久没用过的视频的预览图，下次拖进度条时再生成。
var StoryboardCap int64 = 2 << 30

// touch 记下「刚用过」：把描述文件的修改时间改成现在（一小时内用过就不再改，免得每次都写盘）。
func (s *Storyboards) touch(f *index.File) {
	p := s.jsonOf(f)
	if st, err := os.Stat(p); err == nil && time.Since(st.ModTime()) > time.Hour {
		now := time.Now()
		_ = os.Chtimes(p, now, now)
	}
}

// trim 让缓存不超过 limit：按视频分组（文件名第一个 '.' 之前是视频的键），最久没用过的先删，删到 limit 的九成。
// 正在生成的视频不删。返回删掉的视频数。
func (s *Storyboards) trim(limit int64) int {
	type group struct {
		size  int64
		used  time.Time
		names []string
	}
	entries, err := os.ReadDir(s.dir)
	if err != nil {
		return 0
	}
	groups := map[string]*group{}
	var total int64
	for _, e := range entries {
		info, err := e.Info()
		if err != nil || e.IsDir() {
			continue
		}
		key := strings.SplitN(e.Name(), ".", 2)[0]
		g := groups[key]
		if g == nil {
			g = &group{}
			groups[key] = g
		}
		g.size += info.Size()
		total += info.Size()
		g.names = append(g.names, e.Name())
		if info.ModTime().After(g.used) {
			g.used = info.ModTime()
		}
	}
	if total <= limit {
		return 0
	}
	keys := make([]string, 0, len(groups))
	for k := range groups {
		keys = append(keys, k)
	}
	sort.Slice(keys, func(i, j int) bool { return groups[keys[i]].used.Before(groups[keys[j]].used) })
	target := limit / 10 * 9
	removed := 0
	for _, k := range keys {
		if total <= target {
			break
		}
		s.mu.Lock()
		busy := s.pending[k]
		s.mu.Unlock()
		if busy {
			continue
		}
		g := groups[k]
		// 先删描述文件：删到一半出错时，剩下的图片会被当成「没有预览图」重新生成，不会读到缺图
		sort.Slice(g.names, func(i, j int) bool { return strings.HasSuffix(g.names[i], ".json") })
		for _, n := range g.names {
			_ = os.Remove(filepath.Join(s.dir, n))
		}
		total -= g.size
		removed++
	}
	if removed > 0 {
		log.Printf("[预览图] 缓存超过上限，删掉了 %d 个最久没用的视频的预览图", removed)
	}
	return removed
}

func (s *Storyboards) generate(f *index.File) error {
	src, err := s.lib.Abs(f.Path)
	if err != nil {
		return err
	}
	start := time.Now()
	dur, err := probeDuration(s.ctx, s.ffmpeg, s.ffprobe, src)
	if err != nil {
		return err
	}
	interval, count, images := StoryboardParams(dur)
	if count == 0 {
		return fmt.Errorf("无法读取时长: %w", errBadMedia) // 不翻：只进日志
	}
	key := Key(f)
	part := filepath.Join(s.dir, key+".part.%d.jpg")
	args := []string{"-hide_banner", "-loglevel", "error"}
	if dur > 600 {
		args = append(args, "-skip_frame", "nokey") // 长视频只解关键帧，快很多，时间误差在一个 GOP 内
	}
	args = append(args, "-i", src, "-an", "-sn", "-dn",
		"-vf", fmt.Sprintf("fps=1/%g,scale=%d:-2,setsar=1,tile=%dx%d", interval, SBTileW, SBCols, SBRows),
		"-frames:v", strconv.Itoa(images), "-q:v", "5", "-start_number", "0", "-y", part)
	out, err := runFF(s.ctx, Background, 15*time.Minute, s.ffmpeg, args...)
	removeParts := func() {
		for i := 0; i <= images; i++ {
			_ = os.Remove(fmt.Sprintf(part, i))
		}
	}
	if err != nil {
		removeParts()
		return fmt.Errorf("%w %s", err, strings.TrimSpace(string(out)))
	}
	// 以实际产出的图片数为准，并从第一张图读出格子高度
	got := 0
	for got < images {
		if st, e := os.Stat(fmt.Sprintf(part, got)); e != nil || st.Size() == 0 {
			break
		}
		got++
	}
	if got == 0 {
		removeParts()
		return fmt.Errorf("ffmpeg 没有输出图片: %w", errBadMedia) // 不翻：只进日志
	}
	fh, err := os.Open(fmt.Sprintf(part, 0))
	if err != nil {
		removeParts()
		return err
	}
	cfg, _, err := image.DecodeConfig(fh)
	fh.Close()
	if err != nil {
		removeParts()
		return fmt.Errorf("%w: %v", errBadMedia, err)
	}
	if per := SBCols * SBRows; count > got*per {
		count = got * per
	}
	info := StoryboardInfo{Interval: interval, Cols: SBCols, Rows: SBRows, TileW: cfg.Width / SBCols,
		TileH: cfg.Height / SBRows, Count: count, Images: got}
	for i := 0; i < got; i++ {
		if err := os.Rename(fmt.Sprintf(part, i), s.ImagePath(f, i)); err != nil {
			removeParts()
			return err
		}
	}
	removeParts()
	b, _ := json.Marshal(info)
	tmp := s.jsonOf(f) + ".tmp"
	if err := os.WriteFile(tmp, b, 0o644); err != nil {
		return err
	}
	log.Printf("[预览图] %s：%d 帧，间隔 %g 秒，用时 %v", logID(f), count, interval, time.Since(start).Round(time.Millisecond))
	return os.Rename(tmp, s.jsonOf(f))
}

// Sync 在每次扫描后调用：删除不再对应任何视频的预览图缓存。预览图按需生成，不预先排队。
func (s *Storyboards) Sync() {
	files := s.lib.Files(index.Video)
	want := make(map[string]bool, len(files))
	for _, f := range files {
		want[Key(f)] = true
	}
	if n := cleanCache(s.lib, s.dir, want); n > 0 {
		log.Printf("[预览图] 清理了 %d 个过期缓存", n)
	}
	s.trim(StoryboardCap)
}

// cleanCache 删除 dir 下文件名前缀（第一个 '.' 之前）不在 want 里的文件，返回删除数。
// 正在生成的任务若其视频已被删除，生成结果会在下次清理时删掉。
// 索引不完整（有文件夹没读出来）时不清理：那些文件只是暂时看不到，不是被删了。
func cleanCache(lib *index.Library, dir string, want map[string]bool) int {
	if lib.Partial() {
		return 0
	}
	removed := 0
	entries, _ := os.ReadDir(dir)
	for _, e := range entries {
		name := e.Name()
		key := strings.SplitN(name, ".", 2)[0]
		if !want[key] {
			if os.Remove(filepath.Join(dir, name)) == nil {
				removed++
			}
		}
	}
	return removed
}

var durationRE = regexp.MustCompile(`Duration:\s*(\d+):(\d{2}):(\d{2}(?:\.\d+)?)`)

// probeDuration 读取时长（秒）：优先 ffprobe，没有则解析 ffmpeg -i 的输出。
func probeDuration(ctx context.Context, ffmpeg, ffprobe, src string) (float64, error) {
	if ffprobe != "" {
		if out, err := probeOut(ctx, Background, 30*time.Second, ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", src); err == nil {
			if d, err := strconv.ParseFloat(strings.TrimSpace(string(out)), 64); err == nil && d > 0 {
				return d, nil
			}
		}
	}
	out, ferr := runFF(ctx, Background, 30*time.Second, ffmpeg, "-hide_banner", "-i", src) // 没有输出文件，ffmpeg 必然返回错误，先看输出
	m := durationRE.FindSubmatch(out)
	if m == nil {
		if ferr == nil {
			ferr = errBadMedia
		}
		return 0, fmt.Errorf("无法读取时长: %w", ferr) // 不翻：只进日志
	}
	h, _ := strconv.ParseFloat(string(m[1]), 64)
	mi, _ := strconv.ParseFloat(string(m[2]), 64)
	sec, _ := strconv.ParseFloat(string(m[3]), 64)
	return h*3600 + mi*60 + sec, nil
}
