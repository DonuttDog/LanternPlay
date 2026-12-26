package api

import (
	"encoding/json"
	"net/url"
	"os"
	"path/filepath"
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/progress"
)

func TestProgressSync(t *testing.T) {
	s, tok := secServer(t)
	s.LocalKey = "k"
	s.Progress = progress.Open(t.TempDir(), t.TempDir())
	conf, _ := s.Cfg.Library("video")
	_ = os.MkdirAll(filepath.Join(conf.Path, "剧", "私"), 0o755)
	_ = os.WriteFile(filepath.Join(conf.Path, "剧", "01.mkv"), []byte("x"), 0o644)
	_ = os.WriteFile(filepath.Join(conf.Path, "剧", "私", "02.mkv"), []byte("x"), 0o644)
	l, _, _ := s.Libs.Get("video")
	if err := l.Index.Scan(); err != nil {
		t.Fatal(err)
	}
	h := s.Handler(false)
	get := func(from, token, key, path string) progressDTO {
		w := req(h, "GET", "/api/progress?root=video&path="+url.QueryEscape(path), from, token, key, "")
		var d progressDTO
		_ = json.Unmarshal(w.Body.Bytes(), &d)
		return d
	}

	// 手机上报，电脑取到
	if w := req(h, "POST", "/api/progress", lanIP, tok, "", `{"root":"video","path":"剧/01.mkv","posMs":60000,"durMs":1200000}`); w.Code != 200 {
		t.Fatalf("上报失败: %d %s", w.Code, w.Body)
	}
	if d := get(loop, "", "k", "剧/01.mkv"); !d.Found || d.PosMs != 60000 || d.AgeMs < 0 || d.AgeMs > 5000 {
		t.Fatalf("电脑应取到手机的进度: %+v", d)
	}
	// 更旧的记录（10 分钟前）不覆盖
	w := req(h, "POST", "/api/progress", loop, "", "k", `{"root":"video","path":"剧/01.mkv","posMs":5000,"durMs":1200000,"ageMs":600000}`)
	var res map[string]bool
	_ = json.Unmarshal(w.Body.Bytes(), &res)
	if res["accepted"] {
		t.Fatal("旧记录不应覆盖新记录")
	}
	// 看完（posMs=0）也同步
	_ = req(h, "POST", "/api/progress", loop, "", "k", `{"root":"video","path":"剧/01.mkv","posMs":0,"durMs":1200000}`)
	if d := get(lanIP, tok, "", "剧/01.mkv"); !d.Found || d.PosMs != 0 {
		t.Fatalf("看完应同步为 0: %+v", d)
	}
	// 未配对不能读写
	if w := req(h, "GET", "/api/progress?root=video&path=x", lanIP, "", "", ""); w.Code != 401 {
		t.Fatalf("未配对应 401: %d", w.Code)
	}
	// 仅本机可见的文件，手机读写都当作不存在
	_, _ = s.Cfg.UpdateLibrary("video", func(c *config.LibraryConf) { c.Private = []string{"剧/私"} })
	if w := req(h, "POST", "/api/progress", lanIP, tok, "", `{"root":"video","path":"剧/私/02.mkv","posMs":9000,"durMs":90000}`); w.Code != 404 {
		t.Fatalf("私有文件应 404: %d", w.Code)
	}
}
