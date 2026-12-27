// Package index 扫描媒体根目录，在内存里维护“文件夹 → 子文件夹 + 媒体文件”的树。
// 每次扫描生成一棵新树并整体替换，读者拿到的快照不会再变化，所以读取无需加锁。
package index

import (
	"errors"
	"log"
	"os"
	"path"
	"path/filepath"
	"slices"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"remoteplayer/server/internal/texts"
)

var (
	VideoExts = set(".mp4", ".mkv", ".mov", ".avi", ".webm", ".wmv", ".flv", ".ts", ".m2ts", ".m4v", ".mpg", ".mpeg", ".3gp", ".rmvb", ".rm", ".vob")
	MusicExts = set(".mp3", ".flac", ".wav", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".ape", ".wma", ".alac", ".aiff", ".aif", ".dsf", ".wv")
	ImageExts = set(".jpg", ".jpeg", ".jfif", ".png", ".gif", ".webp", ".bmp", ".heic", ".heif", ".avif", ".tif", ".tiff")
	BookExts  = set(".txt", ".epub", ".docx")
	SubExts   = set(".srt", ".ass", ".ssa", ".vtt")
)

func set(xs ...string) map[string]bool {
	m := map[string]bool{}
	for _, x := range xs {
		m[x] = true
	}
	return m
}

// 文件类型。类型属于文件，不属于媒体库：一个文件夹里可以什么都有。
const (
	Video = "video"
	Audio = "audio"
	Image = "image"
	Book  = "book"
)

// TypeOf 按扩展名判断类型，不是媒体文件时返回空。
func TypeOf(name string) string {
	ext := strings.ToLower(filepath.Ext(name))
	switch {
	case VideoExts[ext]:
		return Video
	case MusicExts[ext]:
		return Audio
	case ImageExts[ext]:
		return Image
	case BookExts[ext]:
		return Book
	}
	return ""
}

var noteWords = []string{"说明", "必读", "须知", "更新日志", "解压密码", "下载地址", "网址", "免责声明", "使用方法", "安装方法", "readme", "read me", "changelog", "license"} // 不翻：文件名里会有的词

// IsNote 判断一个文本是不是说明、网址、解压密码之类的小文件：不到 3 KB 的，或名字像说明、又不到 50 KB 的。
// 只看 TXT，以后别的电子书格式不受影响。它们照样列给手机（手机折叠起来），只是不算进小说本数。与手机端 MediaExts.isNote 一致。
func IsNote(name string, size int64) bool {
	if strings.ToLower(filepath.Ext(name)) != ".txt" || size >= 50*1024 {
		return false
	}
	if size < 3*1024 {
		return true
	}
	stem := strings.ToLower(strings.TrimSuffix(name, filepath.Ext(name)))
	return slices.ContainsFunc(noteWords, func(w string) bool { return strings.Contains(stem, w) })
}

type File struct {
	Name    string   `json:"name"`
	Type    string   `json:"type"`
	Path    string   `json:"path"` // 相对根目录，用 / 分隔
	Size    int64    `json:"size"`
	ModTime int64    `json:"mtime"`           // Unix 毫秒
	Added   int64    `json:"added,omitempty"` // 放进电脑的时间（addedOf），Unix 毫秒；0 表示不知道
	Lyrics  string   `json:"lyrics,omitempty"`
	Subs    []string `json:"subs,omitempty"`
	Cover   *File    `json:"-"` // 歌曲旁边同名的图片
}

type Folder struct {
	Name    string    `json:"name"`
	Path    string    `json:"path"`
	ModTime int64     `json:"mtime"`
	Added   int64     `json:"added,omitempty"` // 同 File.Added
	Folders []*Folder `json:"-"`
	Files   []*File   `json:"-"`
	Cover   *File     `json:"-"` // 文件夹封面图片（cover.jpg 等），扫描时顺便记下，取封面时不用再读目录
}

// Counts 是一个文件夹或媒体库里各类内容的数量。
type Counts struct {
	Folders int `json:"folders"`
	Videos  int `json:"videos"`
	Songs   int `json:"songs"`
	Images  int `json:"images"`
	Books   int `json:"books,omitempty"`
	Notes   int `json:"notes,omitempty"` // 说明类的小文本（IsNote），不算小说
}

func (c *Counts) add(files []*File) {
	for _, f := range files {
		switch f.Type {
		case Video:
			c.Videos++
		case Audio:
			c.Songs++
		case Image:
			c.Images++
		case Book:
			if IsNote(f.Name, f.Size) {
				c.Notes++
			} else {
				c.Books++
			}
		}
	}
}

// Sub 减去另一份数量（不会小于 0）。
func (c Counts) Sub(o Counts) Counts {
	return Counts{max(c.Folders-o.Folders, 0), max(c.Videos-o.Videos, 0), max(c.Songs-o.Songs, 0), max(c.Images-o.Images, 0), max(c.Books-o.Books, 0), max(c.Notes-o.Notes, 0)}
}

// Counts 返回本层的数量（不含子文件夹里的）。
func (f *Folder) Counts() Counts {
	c := Counts{Folders: len(f.Folders)}
	c.add(f.Files)
	return c
}

type snapshot struct {
	root     *Folder
	folders  map[string]*Folder
	files    map[string]*File
	sidecars map[string]bool // 挂在某个媒体文件上的字幕、歌词（相对路径）
	// partial 表示有子文件夹这次没读出来（权限、占用、网络盘断开）：它们在快照里是空的，
	// 不能据此判断里面的文件已被删除、去清理缓存
	partial bool
	unread  []string // 没读出来的是哪几个
}

func newSnapshot() *snapshot {
	return &snapshot{folders: map[string]*Folder{}, files: map[string]*File{}, sidecars: map[string]bool{}}
}

type Library struct {
	Name string // 写日志用
	Root string

	snap     atomic.Pointer[snapshot]
	scanMu   sync.Mutex
	OnChange func() // 每次重新扫描完成后调用
	// OnScan 在新的内容换上去之前调用，unread 是这次没读出来的文件夹
	OnScan func(root *Folder, unread []string)
}

func New(name, root string) *Library {
	l := &Library{Name: name, Root: root}
	s := newSnapshot()
	s.root = &Folder{Name: "", Path: ""}
	s.folders[""] = s.root
	s.partial = true // 还没扫描过
	l.snap.Store(s)
	return l
}

// Partial 表示当前快照不完整（还没扫描成功过，或有子文件夹没读出来），这时不要清理缓存。
func (l *Library) Partial() bool { return l.snap.Load().partial }

// Scan 完整扫描一次根目录。
//
// 库文件夹不在（改名、移走、外接盘没插、网络盘断开）或读不出来时返回错误，保留上一次的快照，
// 也不通知缓存清理：否则会得到一个空库，把这个库的缩略图、预览图、封面全删掉。
func (l *Library) Scan() error {
	l.scanMu.Lock()
	defer l.scanMu.Unlock()
	start := time.Now()
	s := newSnapshot()
	st, err := os.Stat(l.Root)
	if err == nil && !st.IsDir() {
		err = texts.T("not_a_folder")
	}
	if err == nil {
		_, err = os.ReadDir(l.Root)
	}
	if err != nil {
		log.Printf("[%s] 库文件夹不可用，保留上次的内容: %v", l.Name, reason(err))
		return err
	}
	s.root = l.scanDir(l.Root, "", filepath.Base(l.Root), st, s)
	if l.OnScan != nil {
		l.OnScan(s.root, s.unread)
	}
	l.snap.Store(s)
	note := ""
	if s.partial {
		note = "（有文件夹没读出来，这次不清理缓存）" // 不翻：只进日志
	}
	log.Printf("[%s] 扫描完成：%d 个文件夹，%d 个文件，用时 %v%s", l.Name, len(s.folders), len(s.files), time.Since(start).Round(time.Millisecond), note)
	if l.OnChange != nil {
		go l.OnChange()
	}
	return nil
}

// reason 去掉错误里的路径：日志里不写文件和文件夹的名字。
func reason(err error) error {
	var pe *os.PathError
	if errors.As(err, &pe) {
		return pe.Err
	}
	return err
}

func skipName(name string) bool {
	if strings.HasPrefix(name, ".") || strings.HasPrefix(name, "$") {
		return true
	}
	switch strings.ToLower(name) {
	case "system volume information", "@eadir", "#recycle", "thumbs.db", "desktop.ini":
		return true
	}
	return false
}

func (l *Library) scanDir(abs, rel, name string, info os.FileInfo, s *snapshot) *Folder {
	f := &Folder{Name: name, Path: rel, ModTime: info.ModTime().UnixMilli(), Added: addedOf(info)}
	s.folders[rel] = f
	entries, err := os.ReadDir(abs)
	if err != nil {
		log.Printf("[%s] 有文件夹读不出来: %v", l.Name, reason(err))
		s.partial = true
		s.unread = append(s.unread, rel)
		return f
	}
	f.Cover = folderCoverOf(entries, rel)
	// 先收集同目录的歌词、字幕（按小写文件名索引）
	lrc := map[string]string{}
	subs := map[string][]string{} // 视频的 stem → 它的字幕，规则同 SubtitleFor
	covers := map[string]*File{}
	songs := map[string]bool{} // 本层歌曲的名字（小写，不带扩展名）
	for _, e := range entries {
		if e.IsDir() {
			continue
		}
		if TypeOf(e.Name()) == Audio && !skipName(e.Name()) {
			songs[stem(e.Name())] = true
		}
		ext := strings.ToLower(filepath.Ext(e.Name()))
		if ext == ".lrc" {
			lrc[stem(e.Name())] = e.Name()
		} else if SubExts[ext] {
			// 「电影.zh.srt」是「电影.zh」的，也是「电影」的。逐个视频去比每个字幕，几千集的文件夹要好几秒
			for s := stem(e.Name()); ; {
				subs[s] = append(subs[s], e.Name())
				i := strings.LastIndexByte(s, '.')
				if i < 0 {
					break
				}
				s = s[:i]
			}
		}
	}
	for _, e := range entries {
		n := e.Name()
		if skipName(n) {
			continue
		}
		// 不跟随符号链接、目录联接等重解析点：保证库里的文件都真的在库文件夹之内
		if e.Type()&(os.ModeSymlink|os.ModeIrregular) != 0 {
			continue
		}
		childRel := n
		if rel != "" {
			childRel = rel + "/" + n
		}
		info, err := e.Info()
		if err != nil {
			continue
		}
		if e.IsDir() {
			f.Folders = append(f.Folders, l.scanDir(filepath.Join(abs, n), childRel, n, info, s))
			continue
		}
		typ := TypeOf(n)
		if typ == "" {
			continue
		}
		file := &File{Name: n, Type: typ, Path: childRel, Size: info.Size(), ModTime: info.ModTime().UnixMilli(), Added: addedOf(info)}
		base := stem(n)
		if typ == Image && IsSongCover(n, songs) {
			covers[base] = file
			continue
		}
		switch typ {
		case Audio:
			if x, ok := lrc[base]; ok {
				file.Lyrics = join(rel, x)
				s.sidecars[file.Lyrics] = true
			}
		case Video:
			for _, sn := range subs[base] {
				file.Subs = append(file.Subs, join(rel, sn))
				s.sidecars[join(rel, sn)] = true
			}
		}
		f.Files = append(f.Files, file)
		s.files[childRel] = file
	}
	for _, x := range f.Files {
		if x.Type == Audio {
			x.Cover = covers[stem(x.Name)]
		}
	}
	sort.Slice(f.Folders, func(i, j int) bool { return NaturalLess(f.Folders[i].Name, f.Folders[j].Name) })
	sort.Slice(f.Files, func(i, j int) bool { return NaturalLess(f.Files[i].Name, f.Files[j].Name) })
	return f
}

// FolderCoverNames、CoverExts：文件夹封面图片的名字和格式，越靠前越优先（文件名不区分大小写）。
var (
	FolderCoverNames = []string{"cover", "folder", "front", "封面", "album", "albumart", "albumartsmall"} // 不翻：文件名
	CoverExts        = []string{".jpg", ".jpeg", ".png", ".webp"}
)

// PickFolderCover 从文件名里挑出文件夹封面图片；没有时返回空。
func PickFolderCover(names []string) string {
	best, bestRank := "", -1
	for _, n := range names {
		lower := strings.ToLower(n)
		ext := filepath.Ext(lower)
		ni := slices.Index(FolderCoverNames, strings.TrimSuffix(lower, ext))
		xi := slices.Index(CoverExts, ext)
		if ni < 0 || xi < 0 {
			continue
		}
		if r := ni*len(CoverExts) + xi; bestRank < 0 || r < bestRank {
			best, bestRank = n, r
		}
	}
	return best
}

// folderCoverOf 从一个文件夹的目录项里挑出封面图片。
func folderCoverOf(entries []os.DirEntry, rel string) *File {
	var names []string
	byName := map[string]os.DirEntry{}
	for _, e := range entries {
		if e.IsDir() || e.Type()&(os.ModeSymlink|os.ModeIrregular) != 0 {
			continue
		}
		names = append(names, e.Name())
		byName[e.Name()] = e
	}
	best := byName[PickFolderCover(names)]
	if best == nil {
		return nil
	}
	info, err := best.Info()
	if err != nil {
		return nil
	}
	return &File{Name: best.Name(), Type: Image, Path: join(rel, best.Name()), Size: info.Size(), ModTime: info.ModTime().UnixMilli()}
}

// stem 是小写、不带扩展名的文件名。
func stem(name string) string {
	return strings.ToLower(strings.TrimSuffix(name, filepath.Ext(name)))
}

var coverStems = set("cover", "folder", "front", "back", "album", "albumart", "albumartsmall", "封面") // 不翻：文件名

// isCoverName 判断有歌曲的文件夹里，一张图片是不是专辑封面（固定名字，或与某首歌同名）。它们不当成图片列出来。
func isCoverName(base string, songs map[string]bool) bool {
	return coverStems[base] || songs[base] || strings.HasPrefix(base, "albumart_")
}

// IsSongCover 判断图片 name 是不是歌曲封面；songs 是同一文件夹里歌曲的 stem（小写、不带扩展名）。没有歌的文件夹里图片都是普通图片。
func IsSongCover(name string, songs map[string]bool) bool {
	return len(songs) > 0 && isCoverName(stem(name), songs)
}

// SubtitleFor 判断字幕 sub 是不是视频 video 的：同名，或「同名.语言」（电影.zh.srt），不区分大小写。
// 不能只看开头：「电影2.srt」不属于「电影.mkv」。
func SubtitleFor(video, sub string) bool {
	base, sb := stem(video), stem(sub)
	return sb == base || strings.HasPrefix(sb, base+".")
}

// SkipName 判断文件或文件夹是不是要跳过（隐藏、系统、回收站、群晖缩略图）。
func SkipName(name string) bool { return skipName(name) }

func join(dir, name string) string {
	if dir == "" {
		return name
	}
	return dir + "/" + name
}

// CleanRel 规范化客户端传来的相对路径，拒绝越出根目录。
func CleanRel(p string) (string, error) {
	p = strings.ReplaceAll(p, "\\", "/")
	p = strings.Trim(path.Clean("/"+p), "/")
	if p == "." {
		p = ""
	}
	for _, part := range strings.Split(p, "/") {
		if part == ".." {
			return "", texts.T("bad_path")
		}
	}
	return p, nil
}

// Abs 把相对路径转换为磁盘绝对路径。
func (l *Library) Abs(rel string) (string, error) {
	rel, err := CleanRel(rel)
	if err != nil {
		return "", err
	}
	return filepath.Join(l.Root, filepath.FromSlash(rel)), nil
}

func (l *Library) Folder(rel string) (*Folder, bool) {
	rel, err := CleanRel(rel)
	if err != nil {
		return nil, false
	}
	f, ok := l.snap.Load().folders[rel]
	return f, ok
}

func (l *Library) File(rel string) (*File, bool) {
	rel, err := CleanRel(rel)
	if err != nil {
		return nil, false
	}
	f, ok := l.snap.Load().files[rel]
	return f, ok
}

// Sidecar 判断 rel 是否是某个已索引媒体文件的歌词/字幕，是则返回规范化后的路径。
// 只认索引里登记过的路径（大小写也要一致）：库里随便一个 .srt/.lrc、或换个写法的路径都不行。
func (l *Library) Sidecar(rel string) (string, bool) {
	rel, err := CleanRel(rel)
	if err != nil || !l.snap.Load().sidecars[rel] {
		return "", false
	}
	return rel, true
}

// Sample 从库里均匀挑出最多 n 个文件的相对路径。
func (l *Library) Sample(n int) []string {
	files := l.snap.Load().files
	all := make([]string, 0, len(files))
	for p := range files {
		all = append(all, p)
	}
	sort.Strings(all)
	if len(all) <= n {
		return all
	}
	out := make([]string, 0, n)
	for i := range n {
		out = append(out, all[i*len(all)/n])
	}
	return out
}

// Files 返回全部某类文件（无序）。
func (l *Library) Files(typ string) []*File {
	out := []*File{}
	for _, f := range l.snap.Load().files {
		if f.Type == typ {
			out = append(out, f)
		}
	}
	return out
}

// Counts 返回整个库的数量（文件夹数不含库的根目录）。
func (l *Library) Counts() Counts {
	c := l.CountUnder("")
	c.Folders = max(c.Folders-1, 0)
	return c
}

// Search 在 under 目录（含子目录）下按名称搜索文件夹和文件，各最多 limit 个（文件按类型分别计数）。
// skip 为 true 的文件夹整个跳过（对手机隐藏的私密文件夹），不占名额；为 nil 时都找。
func (l *Library) Search(q, under string, limit int, skip func(rel string) bool) ([]*Folder, []*File) {
	q = strings.ToLower(strings.TrimSpace(q))
	start, ok := l.Folder(under)
	if q == "" || !ok || (skip != nil && skip(start.Path)) {
		return nil, nil
	}
	var folders []*Folder
	var files []*File
	n := map[string]int{}
	var walk func(f *Folder)
	walk = func(f *Folder) {
		for _, x := range f.Files {
			if n[x.Type] < limit && strings.Contains(strings.ToLower(x.Name), q) {
				files = append(files, x)
				n[x.Type]++
			}
		}
		for _, d := range f.Folders {
			if skip != nil && skip(d.Path) {
				continue
			}
			if len(folders) < limit && strings.Contains(strings.ToLower(d.Name), q) {
				folders = append(folders, d)
			}
			walk(d)
		}
	}
	walk(start)
	return folders, files
}

// CountWhere 返回所有满足 match 的文件夹（含其子文件夹）里的数量。嵌套的只算一次。
func (l *Library) CountWhere(match func(rel string) bool) Counts {
	var c Counts
	var add func(*Folder)
	add = func(d *Folder) {
		c.Folders++
		c.add(d.Files)
		for _, x := range d.Folders {
			add(x)
		}
	}
	var find func(*Folder)
	find = func(d *Folder) {
		for _, x := range d.Folders {
			if match(x.Path) {
				add(x)
			} else {
				find(x)
			}
		}
	}
	find(l.snap.Load().root)
	return c
}

// CountUnder 返回 rel 文件夹（含自身和所有子文件夹）里的数量；不存在则全为 0。
func (l *Library) CountUnder(rel string) Counts {
	var c Counts
	f, ok := l.Folder(rel)
	if !ok {
		return c
	}
	var walk func(*Folder)
	walk = func(d *Folder) {
		c.Folders++
		c.add(d.Files)
		for _, x := range d.Folders {
			walk(x)
		}
	}
	walk(f)
	return c
}
