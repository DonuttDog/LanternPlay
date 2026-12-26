package api

import (
	"encoding/json"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/fresh"
	"remoteplayer/server/internal/progress"
)

type freshReply struct {
	Libs  map[string][]fresh.Group `json:"libs"`
	Items []fresh.Group            `json:"items"`
}

func TestFresh(t *testing.T) {
	s, tok := secServer(t)
	s.Progress = progress.Open(t.TempDir(), t.TempDir())
	conf, _ := s.Cfg.Library("video")
	l, _, _ := s.Libs.Get("video")
	put := func(files ...string) {
		t.Helper()
		for _, rel := range files {
			p := filepath.Join(conf.Path, filepath.FromSlash(rel))
			_ = os.MkdirAll(filepath.Dir(p), 0o755)
			if err := os.WriteFile(p, []byte(rel), 0o644); err != nil {
				t.Fatal(err)
			}
		}
		if err := l.Index.Scan(); err != nil {
			t.Fatal(err)
		}
	}
	h := s.Handler(false)
	get := func(target string) freshReply {
		t.Helper()
		w := req(h, "GET", target, lanIP, tok, "", "")
		var r freshReply
		if w.Code != 200 || json.Unmarshal(w.Body.Bytes(), &r) != nil {
			t.Fatalf("%s: %d %s", target, w.Code, w.Body)
		}
		return r
	}
	paths := func(g []fresh.Group) []string {
		out := []string{}
		for _, x := range g {
			out = append(out, x.Path)
		}
		slices.Sort(out)
		return out
	}
	want := func(what string, got, want []string) {
		t.Helper()
		if !slices.Equal(got, want) {
			t.Errorf("%s：是 %q，应为 %q", what, got, want)
		}
	}
	post := func(body string, code int) {
		t.Helper()
		if w := req(h, "POST", "/api/fresh/seen", lanIP, tok, "", body); w.Code != code {
			t.Errorf("%s: %d %s", body, w.Code, w.Body)
		}
	}

	l.Fresh.Rebase() // 服务启动时库还是空的；这两集当作原来就有的
	put("剧/第1集.mkv", "剧/第2集.mkv")
	if r := get("/api/fresh"); r.Libs == nil || len(r.Libs) != 0 {
		t.Errorf("原来就有的不算新加的: %+v", r)
	}
	put("剧/第3集.mkv", "剧/第4集.mkv", "电影.mp4", "藏着/片.mp4")
	want("全部", paths(get("/api/fresh").Libs["video"]), []string{"剧", "电影.mp4", "藏着"})
	if r := get("/api/fresh?roots=music"); len(r.Libs) != 0 {
		t.Errorf("没要的库不该给: %+v", r)
	}
	in := "/api/fresh/in?root=video&path=" + url.QueryEscape("剧")
	want("文件夹里", paths(get(in).Items), []string{"剧/第3集.mkv", "剧/第4集.mkv"})

	// 仅本机可见的，手机上看不到，也清不掉
	if _, err := s.Cfg.UpdateLibrary("video", func(c *config.LibraryConf) { c.Private = []string{"藏着"} }); err != nil {
		t.Fatal(err)
	}
	want("藏起来以后", paths(get("/api/fresh").Libs["video"]), []string{"剧", "电影.mp4"})
	if w := req(h, "GET", "/api/fresh/in?root=video&path="+url.QueryEscape("藏着"), lanIP, tok, "", ""); w.Code != 404 {
		t.Errorf("看不到的文件夹应是 404: %d", w.Code)
	}
	post(`{"root":"video","path":"藏着/片.mp4"}`, 404)

	// 打开过、同步过进度的都不再列
	post(`{"root":"video","path":"剧/第3集.mkv"}`, 200)
	put("剧/花絮/片段.mp4")
	post(`{"root":"video","path":"剧","all":true,"first":"剧/花絮/片段.mp4"}`, 200)
	want("看了一集", paths(get(in).Items), []string{"剧/第4集.mkv"})
	if w := req(h, "POST", "/api/progress", lanIP, tok, "", `{"root":"video","path":"剧/第4集.mkv","posMs":9000,"durMs":90000}`); w.Code != 200 {
		t.Fatal(w.Code)
	}
	want("补传了进度", paths(get(in).Items), []string{})
	post(`{"root":"video","path":"","all":true}`, 200)
	if r := get("/api/fresh"); len(r.Libs) != 0 {
		t.Errorf("全部看过以后: %+v", r)
	}
	if g := l.Fresh; !g.Any() {
		t.Error("手机上清空，不该连它看不到的也清掉")
	}

	post(`{"root":"没有","path":"电影.mp4"}`, 404)
	post(`{"root":"video","path":"没有.mp4"}`, 404)
	post(`{"root":"video","path":"没有","all":true}`, 404)
	post(`{`, 400)
	if w := req(h, "GET", "/api/fresh", lanIP, "", "", ""); w.Code != 401 {
		t.Errorf("没配对的不能看: %d", w.Code)
	}
}
