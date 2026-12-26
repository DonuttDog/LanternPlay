package fresh

import (
	"fmt"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

type lib struct {
	t   *testing.T
	dir string
	idx *index.Library
	tr  *Tracker
	at  time.Time
	n   int
}

func newLib(t *testing.T, files ...string) *lib {
	l := &lib{t: t, dir: t.TempDir(), at: time.Date(2126, 5, 1, 0, 0, 0, 0, time.UTC)}
	l.reopen(filepath.Join(t.TempDir(), "fresh", "a.json"))
	l.put(files...)
	l.scan()
	return l
}

func (l *lib) reopen(file string) {
	l.tr = Open(file)
	l.tr.now = func() time.Time { return l.at }
	l.idx = index.New("a", l.dir)
	l.idx.OnScan = l.tr.Scan
}

// put 写几个文件，每个的大小都不同
func (l *lib) put(files ...string) {
	l.t.Helper()
	for _, f := range files {
		l.n++
		p := filepath.Join(l.dir, filepath.FromSlash(f))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte(strings.Repeat("x", 4000+l.n)), 0o644); err != nil {
			l.t.Fatal(err)
		}
	}
}

func (l *lib) scan() {
	l.t.Helper()
	if err := l.idx.Scan(); err != nil {
		l.t.Fatal(err)
	}
}

func (l *lib) root() *index.Folder { f, _ := l.idx.Folder(""); return f }

func (l *lib) groups(dir string, split bool) []Group {
	f, ok := l.idx.Folder(dir)
	if !ok {
		l.t.Fatalf("没有文件夹 %q", dir)
	}
	return l.tr.Groups(f, nil, split)
}

func (l *lib) want(what, dir string, split bool, want ...string) {
	l.t.Helper()
	got := []string{}
	for _, g := range l.groups(dir, split) {
		got = append(got, g.Path)
	}
	slices.Sort(got)
	slices.Sort(want)
	if !slices.Equal(got, want) {
		l.t.Errorf("%s：得到 %q，应该是 %q", what, got, want)
	}
}

func TestOldOnesAreNotFresh(t *testing.T) {
	l := newLib(t, "剧/01.mkv", "歌/a.mp3")
	l.want("第一次扫描", "", false)
	l.scan()
	l.want("没有变化", "", false)
}

func TestGrouping(t *testing.T) {
	l := newLib(t, "剧/剧.S01E01.mkv", "电影/旧.mkv", "歌/a.mp3", "漫画/甲/001.jpg")
	l.put("剧/剧.S01E02.开头.mkv", "剧/剧.S01E03.结尾.mkv", "电影/漂流.mkv", "电影/石像.mkv", "歌/b.mp3", "歌/c.mp3",
		"专辑/1.flac", "专辑/2.flac", "专辑/cover.jpg", "漫画/乙/001.jpg", "漫画/乙/002.jpg", "漫画/甲/002.jpg",
		"新剧/S1/01.mkv", "新剧/S2/01.mkv", "书.txt")
	l.scan()
	l.want("首页", "", false, "剧", "电影/漂流.mkv", "电影/石像.mkv", "歌", "专辑", "漫画/乙", "新剧", "书.txt")
	for _, g := range l.groups("", false) {
		switch g.Path {
		case "剧":
			if g.Videos != 2 || !g.Folder || g.First != "剧/剧.S01E02.开头.mkv" {
				t.Errorf("剧：%+v", g)
			}
		case "专辑":
			if g.Songs != 2 || len(g.Images) != 0 || g.Type != index.Audio {
				t.Errorf("专辑封面不算图片：%+v", g)
			}
		case "漫画/乙":
			if len(g.Images) != 1 || g.Images[0].Count != 2 || g.Type != index.Image {
				t.Errorf("漫画：%+v", g)
			}
		case "电影/漂流.mkv":
			if g.Folder || g.Name != "漂流.mkv" {
				t.Errorf("单个文件：%+v", g)
			}
		}
	}
	l.want("点进老剧，一集一集分开", "剧", true, "剧/剧.S01E02.开头.mkv", "剧/剧.S01E03.结尾.mkv")
	l.want("点进整个都是新的文件夹，没有哪个更新", "新剧", true)
	l.want("新文件夹里面的一层也是", "新剧/S1", true)
}

func TestOpenRemoves(t *testing.T) {
	l := newLib(t, "剧/01.mkv", "歌/a.mp3", "漫画/甲/1.jpg")
	l.put("剧/02.mkv", "剧/03.mkv", "歌/b.mp3", "歌/c.mp3", "新剧/S1/01.mkv", "新剧/S1/02.mkv", "新剧/S2/01.mkv", "新剧/S2/02.mkv",
		"合集/漂流.mkv", "合集/石像.mkv", "漫画/乙/1.jpg", "漫画/乙/2.jpg", "漫画/丙/1.jpg")
	l.scan()
	l.tr.Open(l.root(), "剧/01.mkv")
	l.tr.Open(l.root(), "剧/02.mkv")
	l.want("老剧只去掉这一集", "", false, "剧/03.mkv", "歌", "新剧", "合集", "漫画/乙", "漫画/丙")
	l.tr.Open(l.root(), "新剧/S1/01.mkv")
	l.want("新剧几季一起去掉", "", false, "剧/03.mkv", "歌", "合集", "漫画/乙", "漫画/丙")
	l.tr.Open(l.root(), "合集/漂流.mkv")
	if g := l.groups("合集", false); len(g) != 1 || g[0].Videos != 1 {
		t.Errorf("一个文件夹里的几部电影，看了一部还剩一部：%+v", g)
	}
	l.tr.Open(l.root(), "歌/b.mp3")
	l.tr.Open(l.root(), "漫画/乙/2.jpg")
	l.want("歌一起去掉，漫画只去掉这一本", "", false, "剧/03.mkv", "合集", "漫画/丙")
	l.tr.Clear(l.root(), nil, "")
	l.want("全部看过", "", false)
	l.reopen(l.tr.path)
	l.scan()
	l.want("重启后也不再出现", "", false)
}

func TestMovesAndReturnsAreNotFresh(t *testing.T) {
	l := newLib(t, "剧/01.mkv", "剧/02.mkv", "漫画/甲/1.jpg")
	mv := func(a, b string) {
		t.Helper()
		_ = os.MkdirAll(filepath.Dir(filepath.Join(l.dir, b)), 0o755)
		if err := os.Rename(filepath.Join(l.dir, a), filepath.Join(l.dir, b)); err != nil {
			t.Fatal(err)
		}
	}
	mv("剧", "改名的剧")
	mv("漫画/甲", "漫画/整理/甲")
	l.scan()
	l.want("改名、移动", "", false)
	out := filepath.Join(t.TempDir(), "x")
	if err := os.Rename(filepath.Join(l.dir, "改名的剧"), out); err != nil {
		t.Fatal(err)
	}
	l.scan()
	l.at = l.at.Add(48 * time.Hour)
	if err := os.Rename(out, filepath.Join(l.dir, "改名的剧")); err != nil {
		t.Fatal(err)
	}
	l.scan()
	l.want("挪走再放回来", "", false)
	// 复制一份：原来的还在，是新加的
	b, _ := os.ReadFile(filepath.Join(l.dir, "改名的剧", "01.mkv"))
	_ = os.WriteFile(filepath.Join(l.dir, "副本.mkv"), b, 0o644)
	l.scan()
	l.want("复制", "", false, "副本.mkv")
}

// 以前下好的文件移进库：创建和修改时间都是旧的，也要算新加的
func TestOldFileMovedIn(t *testing.T) {
	l := newLib(t, "a.mkv")
	l.put("旧.mkv")
	old := l.at.Add(-1000 * time.Hour)
	_ = os.Chtimes(filepath.Join(l.dir, "旧.mkv"), old, old)
	l.scan()
	l.want("移进来的旧文件", "", false, "旧.mkv")
	// 按「添加时间」排序用的也是发现的那一刻
	added := func(p string) int64 { f, _ := l.idx.File(p); return f.Added }
	before := added("a.mkv")
	if got := added("旧.mkv"); got != l.at.UnixMilli() {
		t.Errorf("时间是发现的那一刻：%d", got)
	}
	l.put("新剧/01.mkv", "旧剧/01.mkv")
	l.scan()
	l.at = l.at.Add(time.Hour)
	l.put("旧剧/02.mkv", "新漫画/1.jpg", "新漫画/2.jpg")
	l.scan()
	if added("a.mkv") != before {
		t.Error("一开始就在的不动")
	}
	if a, b := added("新漫画/1.jpg"), added("新漫画/2.jpg"); a != l.at.UnixMilli() || b != a {
		t.Errorf("图片整个文件夹一起记：%d %d", a, b)
	}
	for p, want := range map[string]int64{"新剧": l.at.Add(-time.Hour).UnixMilli(), "旧剧": l.at.UnixMilli(), "新漫画": l.at.UnixMilli()} {
		if f, _ := l.idx.Folder(p); f.Added != want {
			t.Errorf("%s 的时间：%d，应为 %d", p, f.Added, want)
		}
	}
}

func TestExpires(t *testing.T) {
	l := newLib(t, "a.mkv")
	l.put("b.mkv")
	l.scan()
	l.at = l.at.Add(Window - time.Hour)
	l.want("还没到期", "", false, "b.mkv")
	l.at = l.at.Add(2 * time.Hour)
	l.want("到期", "", false)
}

func TestUnreadFolderIsNotFreshLater(t *testing.T) {
	l := newLib(t, "a.mkv", "锁着/b.mkv")
	f := l.root()
	// 第一次没读出来
	l.tr = Open(filepath.Join(t.TempDir(), "x.json"))
	l.tr.now = func() time.Time { return l.at }
	empty := *f
	empty.Folders = []*index.Folder{{Name: "锁着", Path: "锁着"}}
	l.tr.Scan(&empty, []string{"锁着"})
	l.tr.Scan(f, nil)
	l.want("读出来了", "", false)
	// 后来又读不出来，再恢复
	l.tr.Scan(&empty, []string{"锁着"})
	l.at = l.at.Add(keepGone * 2)
	l.tr.Scan(&empty, []string{"锁着"})
	l.tr.Scan(f, nil)
	l.want("又恢复了", "", false)
}

func TestHiddenFolders(t *testing.T) {
	l := newLib(t, "a.mkv")
	l.put("藏/b.mkv", "新/甲.mkv", "新/藏/乙.mkv")
	l.scan()
	hide := func(p string) bool { return p == "藏" || p == "新/藏" }
	g := l.tr.Groups(l.root(), hide, false)
	if len(g) != 1 || g[0].Path != "新" || g[0].Videos != 1 {
		t.Errorf("藏起来的不能出现，也不能算进数量：%+v", g)
	}
	l.tr.Clear(l.root(), hide, "")
	l.want("看不到的那些没有被一起去掉", "", false, "藏", "新")
}

func TestRebase(t *testing.T) {
	l := newLib(t, "a.mkv")
	l.put("b.mkv")
	l.tr.Rebase()
	l.scan()
	l.want("换了位置后多出来的", "", false)
	l.put("c.mkv")
	l.scan()
	l.want("之后加的照常", "", false, "c.mkv")
}

func TestSameSeries(t *testing.T) {
	for _, c := range []struct {
		a, b string
		want bool
	}{
		{"剧.S01E07.mkv", "剧.S01E08.标题.mkv", true}, {"第9集.mp4", "第10集.mkv", true}, {"01.mkv", "02.mkv", true},
		{"漂流.mkv", "石像.mkv", false}, {"甲 (2019).mkv", "乙 (2019).mkv", false}, {"甲.mkv", "甲.mp4", false},
		{"1917.mkv", "2012.mkv", false}, {"甲 2019.mkv", "甲 2021.mkv", false}, {"剧 1 甲.mkv", "剧 1 乙.mkv", false}, {"剧.2020.S01E01.mkv", "剧.2020.S01E02.mkv", true},
	} {
		file := func(n string) item { return item{file: &index.File{Name: n, Type: index.Video}} }
		if got := len(units([]item{file(c.a), file(c.b)})) == 1; got != c.want {
			t.Errorf("%s 和 %s 应该是 %v", c.a, c.b, c.want)
		}
	}
}

// 旁边的视频删掉以后，早就在的图片不能变成新加的
func TestPicturesLeftBehind(t *testing.T) {
	l := newLib(t, "a.mkv", "相册/01.jpg", "相册/02.jpg", "相册/片.mp4")
	_ = os.Remove(filepath.Join(l.dir, "相册", "片.mp4"))
	l.scan()
	l.want("只剩图片", "", false)
}

// 后来放进老文件夹的图片有自己的时间，不能被压回文件夹的旧时间
func TestStampKeepsNewer(t *testing.T) {
	a, b := &index.File{Path: "p/1.jpg", Type: index.Image, Added: 5}, &index.File{Path: "p/2.jpg", Type: index.Image, Added: 99}
	r := &index.Folder{Path: "p", Files: []*index.File{a, b}}
	tr := Open(filepath.Join(t.TempDir(), "a.json"))
	tr.d.Items = map[string]entry{"p/": {Added: 10}}
	tr.stamp(r)
	if a.Added != 10 || b.Added != 99 {
		t.Errorf("时间不对：%d %d", a.Added, b.Added)
	}
}

// 换了位置还没扫描完就重启：新位置多出来的仍不算新加的
func TestRebaseSurvivesRestart(t *testing.T) {
	l := newLib(t, "a.mkv")
	l.tr.Rebase()
	l.put("b.mkv")
	l.reopen(l.tr.path)
	l.scan()
	l.want("重启后", "", false)
	l.put("c.mkv")
	l.scan()
	l.want("之后的照常", "", false, "c.mkv")
}

// 一次放进来几千个名字不同的视频，也要很快
func TestManyVideos(t *testing.T) {
	r := &index.Folder{}
	tr := Open(filepath.Join(t.TempDir(), "a.json"))
	tr.Scan(r, nil)
	for i := range 5000 {
		n := fmt.Sprintf("%c%c片.mkv", rune(0x4e00+i%100), rune(0x5000+i/100))
		r.Files = append(r.Files, &index.File{Name: n, Path: n, Type: index.Video, Size: int64(i + 1)})
	}
	tr.Scan(r, nil)
	at := time.Now()
	if n := len(tr.Groups(r, nil, false)); n != 5000 {
		t.Errorf("各算各的，应是 5000 组：%d", n)
	}
	if d := time.Since(at); d > time.Second {
		t.Errorf("太慢：%v", d)
	}
}
