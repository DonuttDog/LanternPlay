// Package fresh 记住每个库里有过哪些文件，算出「新加的」：服务第一次看到、还没打开过、不满 14 天的。
//
// 不用文件的创建时间或修改时间：在同一个盘里把以前下好的移进库，这两个时间都还是旧的。
// 第一次扫描一个库时，已经在里面的都算旧的。图片以文件夹为单位记（一本漫画几百张，逐张记没有用）。
package fresh

import (
	"encoding/json"
	"log"
	"os"
	"path"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/index"
)

const (
	// Window 过了这么久还没打开的，不再算新加的
	Window = 14 * 24 * time.Hour
	// 不见了的文件记这么久：改名、移动、暂时挪走再放回来，都不算新加的
	keepGone = 30 * 24 * time.Hour
)

// entry 是记住的一个文件，或一个直接放着图片的文件夹。
type entry struct {
	Size  int64 `json:"s"`           // 图片文件夹记第一张的大小和时间
	Mod   int64 `json:"m"`           //
	Added int64 `json:"a,omitempty"` // 第一次看到的时间（毫秒）；0 是开始记录时就在的
	Seen  bool  `json:"o,omitempty"` // 打开过了，或手动去掉了
	Gone  int64 `json:"g,omitempty"` // 什么时候不见的
}

type saved struct {
	Items map[string]entry `json:"items"`
	// Unread 是上次没读出来的文件夹：以后读出来了，里面的不能当成新加的
	Unread []string `json:"unread,omitempty"`
	// Rebased 表示库换了位置、还没在新位置扫描过：那一次扫到的都不算新加的
	Rebased bool `json:"rebased,omitempty"`
}

// Images 是一个直接放着图片的文件夹：第一张的路径和总张数。是漫画还是照片由客户端认。
type Images struct {
	Path  string `json:"path"`
	Count int    `json:"count"`
}

// Group 是一起显示成一张卡片的东西。
type Group struct {
	// Path 是所在的文件夹；只有一个文件时是文件自己
	Path   string `json:"path"`
	Name   string `json:"name"`
	Folder bool   `json:"folder"`
	Added  int64  `json:"added"` // 里面最新的一个
	// First 是第一个文件，拿它的画面当封面
	First  string   `json:"first"`
	Type   string   `json:"type"`
	Videos int      `json:"videos,omitempty"`
	Songs  int      `json:"songs,omitempty"`
	Books  int      `json:"books,omitempty"`
	Images []Images `json:"images,omitempty"`
	// Episodes 表示里面的视频是一集一集的剧，不是几部电影
	Episodes bool `json:"episodes,omitempty"`
}

// Tracker 管一个库。
type Tracker struct {
	path string
	now  func() time.Time

	mu    sync.Mutex
	known bool // 扫描过（文件里有记录）
	gone  bool // 库已经移除，不再写盘
	d     saved
	wmu   sync.Mutex // 写盘一个一个来
}

// Open 读 file；没有或读不出来时从头记，下一次扫描到的都算旧的。
func Open(file string) *Tracker {
	t := &Tracker{path: file, now: time.Now, d: saved{Items: map[string]entry{}}}
	b, err := os.ReadFile(file)
	if err != nil {
		return t
	}
	var d saved
	if json.Unmarshal(b, &d) != nil || d.Items == nil {
		log.Printf("[新加的] 记录读不出来，从现在起重新记")
		return t
	}
	t.d, t.known = d, !d.Rebased
	return t
}

// item 是扫描到的一个单位。
type item struct {
	path  string // 记录用的键：文件的路径；图片是「文件夹/」
	dir   *index.Folder
	file  *index.File // 图片是第一张
	count int
}

func imageKey(dir string) string { return dir + "/" }

// itemsIn 列出一个文件夹里直接放着、可能要显示的单位：和视频、歌放在一起的图片是海报、封面、截图，不算。
func itemsIn(f *index.Folder) []item {
	out := allIn(f)
	if slices.ContainsFunc(out, func(i item) bool { return i.file.Type == index.Video || i.file.Type == index.Audio }) {
		return slices.DeleteFunc(out, func(i item) bool { return i.file.Type == index.Image })
	}
	return out
}

// allIn 列出要记住的单位，图片一直算在内：不然旁边的视频删掉以后，早就在的图片会变成新加的。说明类的小文本不算。
func allIn(f *index.Folder) []item {
	var out []item
	var first *index.File
	images := 0
	for _, x := range f.Files {
		switch {
		case x.Type == index.Image:
			if first == nil {
				first = x
			}
			images++
		case x.Type == index.Book && index.IsNote(x.Name, x.Size):
		default:
			out = append(out, item{x.Path, f, x, 1})
		}
	}
	if first != nil {
		out = append(out, item{imageKey(f.Path), f, first, images})
	}
	return out
}

func walk(f *index.Folder, visit func(item)) {
	for _, i := range allIn(f) {
		visit(i)
	}
	for _, d := range f.Folders {
		walk(d, visit)
	}
}

func under(p, dir string) bool { return dir == "" || p == dir || strings.HasPrefix(p, dir+"/") }

func underAny(p string, dirs []string) bool {
	return slices.ContainsFunc(dirs, func(d string) bool { return under(p, d) })
}

type identity struct{ size, mod int64 }

// Scan 对照刚扫描完的内容更新记录。unread 是这次没读出来的文件夹：里面的不当成删掉了。
func (t *Tracker) Scan(root *index.Folder, unread []string) {
	t.mu.Lock()
	now := t.now().UnixMilli()
	found := map[string]item{}
	walk(root, func(i item) { found[i.path] = i })
	changed := !t.known || !slices.Equal(t.d.Unread, unread)

	// 不见了的先记下来，下面拿新出现的和它们比，认出改名和移动
	moved := map[identity][]string{}
	for p, e := range t.d.Items {
		if _, ok := found[p]; ok {
			continue
		}
		if e.Gone == 0 {
			if underAny(p, unread) {
				continue
			}
			e.Gone, changed = now, true
			t.d.Items[p] = e
		} else if now-e.Gone > keepGone.Milliseconds() {
			delete(t.d.Items, p)
			changed = true
			continue
		}
		k := identity{e.Size, e.Mod}
		moved[k] = append(moved[k], p)
	}
	for p, i := range found {
		e, ok := t.d.Items[p]
		k := identity{i.file.Size, i.file.ModTime}
		if !ok {
			if from := moved[k]; len(from) > 0 {
				e = t.d.Items[from[0]]
				delete(t.d.Items, from[0])
				moved[k] = from[1:]
			} else if t.known && !underAny(p, t.d.Unread) {
				e.Added = now
			}
		}
		next := entry{Size: k.size, Mod: k.mod, Added: e.Added, Seen: e.Seen}
		if !ok || next != e {
			t.d.Items[p] = next
			changed = true
		}
	}
	t.d.Unread, t.d.Rebased, t.known = slices.Clone(unread), false, true
	t.stamp(root)
	t.mu.Unlock()
	if changed {
		t.save()
	}
}

// stamp 把开始记录之后才看到的文件的「添加时间」换成看到它的时间：同一个盘里移进库的旧文件，创建时间还是老的。
// 全是新东西的文件夹也一样；其余的不动。返回里面有没有东西、是不是全是这样的、最晚的时间。
func (t *Tracker) stamp(f *index.Folder) (any, all bool, latest int64) {
	all = true
	see := func(added int64) {
		any = true
		all = all && added > 0
		latest = max(latest, added)
	}
	for _, i := range allIn(f) {
		at := t.d.Items[i.path].Added
		see(at)
		if at == 0 {
			continue
		}
		if i.file.Type != index.Image {
			i.file.Added = at
			continue
		}
		for _, x := range f.Files { // 图片整个文件夹一起记；之后又放进来的有自己的时间
			if x.Type == index.Image {
				x.Added = max(x.Added, at)
				latest = max(latest, x.Added)
			}
		}
	}
	for _, d := range f.Folders {
		if a, n, l := t.stamp(d); a {
			any, all, latest = true, all && n, max(latest, l)
		}
	}
	if any && all && f.Path != "" {
		f.Added = latest
	}
	return any, all, latest
}

func (t *Tracker) recent(e entry) bool {
	return e.Added > 0 && t.now().UnixMilli()-e.Added < Window.Milliseconds()
}

// Any 表示有没有新加的，不用翻整个库就能知道。
func (t *Tracker) Any() bool {
	t.mu.Lock()
	defer t.mu.Unlock()
	return t.any()
}

func (t *Tracker) any() bool {
	for _, e := range t.d.Items {
		if e.Gone == 0 && !e.Seen && t.recent(e) {
			return true
		}
	}
	return false
}

// cluster 是一组要一起显示的单位。whole 表示整个文件夹都是新加的，top 是最外面的那个。
type cluster struct {
	top   *index.Folder
	whole bool
	items []item
}

// clusters 把 dir 里还没打开过的新东西分组。调用前要拿着锁。
//   - 整个文件夹（连同子文件夹）都是新的：合成一组，取最外面的那个，库的根目录不算
//   - 放进老文件夹里的：歌合成一组，同一部剧的几集合成一组，其余各算各的
func (t *Tracker) clusters(dir *index.Folder, hide func(string) bool) []cluster {
	fresh := map[*index.Folder]bool{}
	// 空文件夹、只有看不见的东西的文件夹不影响上一级是不是全新的
	var check func(f *index.Folder) (any, all bool)
	check = func(f *index.Folder) (bool, bool) {
		any, all := false, true
		for _, i := range itemsIn(f) {
			any = true
			all = all && t.recent(t.d.Items[i.path])
		}
		for _, d := range f.Folders {
			if hide != nil && hide(d.Path) {
				continue
			}
			a, n := check(d)
			any = any || a
			all = all && (n || !a)
		}
		fresh[f] = any && all && f.Path != ""
		return any, all
	}
	check(dir)

	open := func(i item) bool {
		e := t.d.Items[i.path]
		return t.recent(e) && !e.Seen
	}
	var out []cluster
	var visit func(f *index.Folder, top *cluster)
	visit = func(f *index.Folder, top *cluster) {
		if hide != nil && f.Path != "" && hide(f.Path) {
			return
		}
		if top == nil && fresh[f] {
			c := cluster{top: f, whole: true}
			visit(f, &c)
			if len(c.items) > 0 {
				out = append(out, c)
			}
			return
		}
		var left []item
		for _, i := range itemsIn(f) {
			if open(i) {
				left = append(left, i)
			}
		}
		if top != nil {
			top.items = append(top.items, left...)
		} else {
			for _, unit := range units(left) {
				out = append(out, cluster{top: f, items: unit})
			}
		}
		for _, d := range f.Folders {
			visit(d, top)
		}
	}
	visit(dir, nil)
	return out
}

// units 把同一个文件夹里的东西分开：歌一组，同一部剧的几集一组，其余一个一组。
// 「剧.S01E07」和「剧.S01E08.标题」是同一部：名字第一处不同的地方，两边都是数字。那里是年份的不算，多半是两部电影。
func units(items []item) [][]item {
	var out [][]item
	songs := -1
	type seen struct {
		unit   int
		number string // 目前只见过的那个数字；见过两个不同的以后为空
	}
	series := map[string]seen{} // 数字前面的那一截名字 → 哪一组
	for _, i := range items {
		if i.file.Type == index.Audio && songs >= 0 {
			out[songs] = append(out[songs], i)
			continue
		}
		at := -1
		if i.file.Type == index.Video {
			nums := numbers(i.file.Name)
			for _, n := range nums {
				if s, ok := series[n.before]; ok && s.number != n.number {
					at = s.unit
					series[n.before] = seen{at, ""}
					break
				}
			}
			unit := at
			if unit < 0 {
				unit = len(out)
			}
			for _, n := range nums {
				if _, ok := series[n.before]; !ok {
					series[n.before] = seen{unit, n.number}
				}
			}
		}
		if at >= 0 {
			out[at] = append(out[at], i)
			continue
		}
		if i.file.Type == index.Audio {
			songs = len(out)
		}
		out = append(out, []item{i})
	}
	return out
}

func digit(c byte) bool { return c >= '0' && c <= '9' }

type number struct{ before, number string }

// numbers 列出名字里可能是第几集的数字，和它前面的那一截。
func numbers(name string) []number {
	var out []number
	before := ""
	for _, x := range tokens(name) {
		if digit(x[0]) && !(len(x) == 4 && (x[:2] == "19" || x[:2] == "20")) {
			out = append(out, number{before, x})
		}
		before += x
	}
	return out
}

// tokens 把名字（小写，不带扩展名）切成一段数字、一段别的。
func tokens(name string) []string {
	name = strings.ToLower(strings.TrimSuffix(name, path.Ext(name)))
	var out []string
	from := 0
	for i := 1; i <= len(name); i++ {
		if i == len(name) || digit(name[i]) != digit(name[i-1]) {
			out = append(out, name[from:i])
			from = i
		}
	}
	return out
}

func (t *Tracker) group(c cluster) Group {
	first := c.items[0]
	g := Group{Path: first.file.Path, Name: first.file.Name, First: first.file.Path}
	if c.whole || len(c.items) > 1 || first.file.Type == index.Image {
		g.Path, g.Name, g.Folder = c.top.Path, c.top.Name, true
	}
	picks := map[string]string{}
	for _, i := range c.items {
		g.Added = max(g.Added, t.d.Items[i.path].Added)
		if picks[i.file.Type] == "" {
			picks[i.file.Type] = i.file.Path
		}
		switch i.file.Type {
		case index.Video:
			g.Videos++
		case index.Audio:
			g.Songs++
		case index.Book:
			g.Books++
		case index.Image:
			g.Images = append(g.Images, Images{i.file.Path, i.count})
		}
	}
	g.Episodes = g.Videos > 0 && episodes(c.items)
	// 混着放的按最像主角的算
	for _, typ := range []string{index.Video, index.Audio, index.Image, index.Book} {
		if picks[typ] != "" {
			g.Type, g.First = typ, picks[typ]
			break
		}
	}
	return g
}

// episodes 判断里面的视频是不是都和同一个文件夹里别的视频凑成一部剧。
func episodes(items []item) bool {
	dirs := map[*index.Folder][]item{}
	for _, i := range items {
		if i.file.Type == index.Video {
			dirs[i.dir] = append(dirs[i.dir], i)
		}
	}
	for _, in := range dirs {
		for _, u := range units(in) {
			if len(u) < 2 {
				return false
			}
		}
	}
	return true
}

// Groups 列出 dir 里新加的，最新的在前。hide 是这个客户端看不到的子文件夹。
// 点进 dir 以后用 split：直接放在 dir 里的一集一集分开列，因为这时合成一张就又指回 dir 自己。
// dir 自己整个都是新加的时，里面没有哪个更新，返回空。
func (t *Tracker) Groups(dir *index.Folder, hide func(string) bool, split bool) []Group {
	t.mu.Lock()
	defer t.mu.Unlock()
	out := []Group{}
	if !t.any() {
		return out
	}
	for _, c := range t.clusters(dir, hide) {
		if c.top == dir && c.whole {
			if split {
				continue
			}
		} else if c.top == dir && split {
			for _, i := range c.items {
				if i.file.Type != index.Image { // 图片就在眼前，点它打开的还是这里
					out = append(out, t.group(cluster{top: dir, items: []item{i}}))
				}
			}
			continue
		}
		out = append(out, t.group(c))
	}
	slices.SortStableFunc(out, func(a, b Group) int {
		if a.Added == b.Added {
			return 0
		}
		if a.Added > b.Added {
			return -1
		}
		return 1
	})
	return out
}

// Open 记下打开过 p（一个文件）。跟着一起去掉的：
//   - 歌：同一个文件夹里的
//   - 整部剧都是新加的：这部剧，连同旁边几季。放进老文件夹的几集只去掉这一集，后面的还没看
//   - 其余只去掉它自己
func (t *Tracker) Open(root *index.Folder, p string) {
	t.mu.Lock()
	if !t.any() {
		t.mu.Unlock()
		return
	}
	var gone []item
	for _, c := range t.clusters(root, nil) {
		at := slices.IndexFunc(c.items, func(i item) bool {
			return i.file.Path == p || i.file.Type == index.Image && i.dir.Path == dirOf(p) && index.TypeOf(p) == index.Image
		})
		if at < 0 {
			continue
		}
		me := c.items[at]
		gone = []item{me}
		same := func(dir *index.Folder) [][]item {
			var in []item
			for _, i := range c.items {
				if i.dir == dir {
					in = append(in, i)
				}
			}
			return units(in)
		}
		has := func(u []item) bool { return slices.ContainsFunc(u, func(i item) bool { return i.path == me.path }) }
		for _, u := range same(me.dir) {
			if !has(u) || me.file.Type == index.Video && !c.whole {
				continue
			}
			gone = u
			if me.file.Type != index.Video || len(u) < 2 || me.dir == c.top {
				continue
			}
			season := dirOf(me.dir.Path)
			seen := map[*index.Folder]bool{me.dir: true}
			for _, i := range c.items {
				if seen[i.dir] || dirOf(i.dir.Path) != season {
					continue
				}
				seen[i.dir] = true
				for _, v := range same(i.dir) {
					if v[0].file.Type == index.Video && len(v) > 1 {
						gone = append(gone, v...)
					}
				}
			}
		}
		break
	}
	t.mark(gone)
	t.mu.Unlock()
	if len(gone) > 0 {
		t.save()
	}
}

// Clear 把 dir 里新加的都去掉。first 不为空时只去掉有它的那一组。
func (t *Tracker) Clear(dir *index.Folder, hide func(string) bool, first string) {
	t.mu.Lock()
	var gone []item
	if t.any() {
		for _, c := range t.clusters(dir, hide) {
			if first == "" || slices.ContainsFunc(c.items, func(i item) bool { return i.file.Path == first }) {
				gone = append(gone, c.items...)
			}
		}
	}
	t.mark(gone)
	t.mu.Unlock()
	if len(gone) > 0 {
		t.save()
	}
}

func (t *Tracker) mark(items []item) {
	for _, i := range items {
		e := t.d.Items[i.path]
		e.Seen = true
		t.d.Items[i.path] = e
	}
}

// Rebase 用在库换了位置之后：下一次扫描里多出来的不算新加的。
func (t *Tracker) Rebase() {
	t.mu.Lock()
	t.known, t.d.Rebased = false, true
	t.mu.Unlock()
	t.save()
}

// Remove 删掉记录（库被移除时）。
func (t *Tracker) Remove() {
	t.wmu.Lock()
	defer t.wmu.Unlock()
	t.gone = true
	_ = os.Remove(t.path)
}

func dirOf(p string) string {
	if d := path.Dir(p); d != "." {
		return d
	}
	return ""
}

func (t *Tracker) save() {
	t.wmu.Lock()
	defer t.wmu.Unlock()
	if t.gone {
		return
	}
	t.mu.Lock()
	b, err := json.Marshal(t.d)
	t.mu.Unlock()
	if err == nil {
		_ = os.MkdirAll(filepath.Dir(t.path), 0o755)
		err = config.WriteFileSync(t.path, b)
	}
	if err != nil {
		log.Printf("[新加的] 记录没存上: %v", err)
	}
}
