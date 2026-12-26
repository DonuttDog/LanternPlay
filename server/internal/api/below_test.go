package api

import (
	"encoding/json"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strconv"
	"testing"

	"remoteplayer/server/internal/config"
)

// 连同子文件夹随机：数量、文件夹和打乱的一批都要连深层的，但不能带出只在电脑上可见的文件夹
func TestBelow(t *testing.T) {
	s, tok := secServer(t)
	conf, _ := s.Cfg.Library("video")
	write := func(rel string) {
		p := filepath.Join(conf.Path, filepath.FromSlash(rel))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte("x"), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	for _, f := range []string{"混/零散.mp4", "混/剧/第1季/第1集.mp4", "混/剧/第2季/第1集.mp4", "混/专辑/a.mp3", "混/剧/海报.jpg", "混/私/x.mp4", "混/私/y.mp3"} {
		write(f)
	}
	for i := range 3 {
		write("混/漫画/甲/" + strconv.Itoa(i) + ".jpg")
		write("混/专辑/" + strconv.Itoa(i) + "扫图.png") // 和歌放在一起的不算一本
		write("混/私/本/" + strconv.Itoa(i) + ".jpg")
	}
	if _, err := s.Cfg.UpdateLibrary("video", func(l *config.LibraryConf) { l.Private = []string{"混/私"} }); err != nil {
		t.Fatal(err)
	}
	s.Libs.Rescan()
	h := s.Handler(false)
	get := func(target, path string, v any) int {
		w := call(h, "GET", target+"&root=video&path="+url.QueryEscape(path), lanIP, tok)
		if v != nil {
			if err := json.Unmarshal(w.Body.Bytes(), v); err != nil {
				t.Fatal(err)
			}
		}
		return w.Code
	}
	var l struct{ Below belowDTO }
	get("/api/list?v=2", "混", &l)
	if l.Below != (belowDTO{Videos: 2, Songs: 1, Albums: 1}) {
		t.Errorf("子文件夹里的数量不对: %+v", l.Below)
	}
	folders := func(typ, path string) []string {
		var u struct{ Folders []underDTO }
		get("/api/under?type="+typ, path, &u)
		out := []string{}
		for _, f := range u.Folders {
			out = append(out, f.Path)
		}
		return out
	}
	if got := folders("video", "混"); !slices.Equal(got, []string{"混", "混/剧/第1季", "混/剧/第2季"}) {
		t.Errorf("有视频的文件夹不对: %v", got)
	}
	if got := folders("image", "混"); !slices.Equal(got, []string{"混/漫画/甲"}) {
		t.Errorf("有图片的文件夹不对: %v", got)
	}
	var sh struct {
		Total int
		Items []struct{ Path string }
	}
	get("/api/shuffle?type=video", "混", &sh)
	got := []string{}
	for _, x := range sh.Items {
		got = append(got, x.Path)
	}
	slices.Sort(got)
	if sh.Total != 3 || !slices.Equal(got, []string{"混/剧/第1季/第1集.mp4", "混/剧/第2季/第1集.mp4", "混/零散.mp4"}) {
		t.Errorf("打乱的一批不对: %d %v", sh.Total, got)
	}
	for _, p := range []string{"混/私", "混/./私", "没有"} {
		if c := get("/api/under?type=video", p, nil); c != http.StatusNotFound {
			t.Errorf("%s 应找不到: %d", p, c)
		}
		if c := get("/api/shuffle?type=audio", p, nil); c != http.StatusNotFound {
			t.Errorf("%s 应找不到: %d", p, c)
		}
	}
	if c := get("/api/under?type=book", "混", nil); c != http.StatusBadRequest {
		t.Errorf("不支持的类型应报错: %d", c)
	}

	// 电脑播放器看得到那个文件夹，但在上一层随机时也不带出来；进到里面才算
	lib, _, _ := s.Libs.Get("video")
	now, _ := s.Cfg.Library("video")
	pc := &client{local: true}
	up, _ := lib.Index.Folder("混")
	in, _ := lib.Index.Folder("混/私")
	if b := belowOf(up, pc, now); b != (belowDTO{Videos: 2, Songs: 1, Albums: 1}) {
		t.Errorf("电脑上不应带出只在电脑可见的: %+v", b)
	}
	if b := belowOf(in, pc, now); b != (belowDTO{Albums: 1}) {
		t.Errorf("在里面时应算: %+v", b)
	}
}

func TestShuffleLimit(t *testing.T) {
	s, tok := secServer(t)
	conf, _ := s.Cfg.Library("video")
	dir := filepath.Join(conf.Path, "多")
	_ = os.MkdirAll(dir, 0o755)
	for i := range shuffleMax + 5 {
		if err := os.WriteFile(filepath.Join(dir, strconv.Itoa(i)+".mp3"), nil, 0o644); err != nil {
			t.Fatal(err)
		}
	}
	s.Libs.Rescan()
	var sh struct {
		Total int
		Items []json.RawMessage
	}
	_ = json.Unmarshal(call(s.Handler(false), "GET", "/api/shuffle?type=audio&root=video&path="+url.QueryEscape("多"), lanIP, tok).Body.Bytes(), &sh)
	if sh.Total != shuffleMax+5 || len(sh.Items) != shuffleMax {
		t.Errorf("应只给前 %d 个: %d / %d", shuffleMax, len(sh.Items), sh.Total)
	}
}
