package api

import (
	"encoding/json"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"testing"

	"remoteplayer/server/internal/config"
)

// 私密子文件夹不能靠换一种路径写法绕过：./、..、反斜杠、大小写
func TestPrivatePathBypasses(t *testing.T) {
	s, tok := secServer(t)
	conf, _ := s.Cfg.Library("video")
	root := conf.Path
	write := func(rel, body string) {
		p := filepath.Join(root, filepath.FromSlash(rel))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte(body), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	write("公开/a.mp4", "x")
	write("公开/a.srt", "1\n00:00:01,000 --> 00:00:02,000\n公开\n")
	write("Secret/b.mp4", "x")
	write("Secret/b.srt", "1\n00:00:01,000 --> 00:00:02,000\n私密\n")
	write("Secret/c.png", "x")
	write("孤儿.srt", "1\n00:00:01,000 --> 00:00:02,000\n没有对应视频\n")
	// 配置里写的是小写，磁盘上是大写开头：Windows 上是同一个文件夹
	if _, err := s.Cfg.UpdateLibrary("video", func(l *config.LibraryConf) { l.Private = []string{"secret"} }); err != nil {
		t.Fatal(err)
	}
	s.Libs.Rescan()
	h := s.Handler(false)
	file := func(p string) int {
		return call(h, "GET", "/api/file?root=video&path="+url.QueryEscape(p), lanIP, tok).Code
	}
	if c := file("公开/a.srt"); c != http.StatusOK {
		t.Fatalf("公开字幕应能读: %d", c)
	}
	for _, p := range []string{"Secret/b.srt", "./Secret/b.srt", "x/../Secret/b.srt", "secret/b.srt", "SECRET/b.srt", `Secret\b.srt`, "孤儿.srt"} {
		if c := file(p); c == http.StatusOK {
			t.Errorf("不应读到 %s", p)
		}
	}
	for _, f := range []string{"Secret", "./Secret", "secret", "x/../Secret"} {
		if w := call(h, "GET", "/api/list?v=2&root=video&path="+url.QueryEscape(f), lanIP, tok); w.Code == http.StatusOK {
			t.Errorf("不应列出私密文件夹 %s", f)
		}
		if w := call(h, "GET", "/api/cover?root=video&folder="+url.QueryEscape(f), lanIP, tok); w.Code == http.StatusOK {
			t.Errorf("不应取到私密文件夹 %s 的封面", f)
		}
	}
	// 库根目录的列表里不出现私密文件夹，数量也不算它
	w := call(h, "GET", "/api/list?v=2&root=video", lanIP, tok)
	var res struct {
		Folders []struct{ Path string } `json:"folders"`
	}
	_ = json.Unmarshal(w.Body.Bytes(), &res)
	for _, f := range res.Folders {
		if f.Path == "Secret" {
			t.Fatal("根目录列表里出现了私密文件夹")
		}
	}
	w = call(h, "GET", "/api/info", lanIP, tok)
	var info struct {
		Libraries []struct {
			ID     string `json:"id"`
			Videos int    `json:"videos"`
			Images int    `json:"images"`
		} `json:"roots"`
	}
	_ = json.Unmarshal(w.Body.Bytes(), &info)
	found := false
	for _, l := range info.Libraries {
		if l.ID == "video" {
			found = true
			if l.Videos != 1 || l.Images != 0 {
				t.Fatalf("库的数量不应算上私密文件夹: %+v", l)
			}
		}
	}
	if !found {
		t.Fatalf("info 里没有 video 库: %s", w.Body)
	}

	// 文件夹的预览图不能从里面的私密子文件夹拿
	write("外层/Secret2/b.mp4", "x")
	write("外层/别的/z.mp4", "x")
	if _, err := s.Cfg.UpdateLibrary("video", func(l *config.LibraryConf) { l.Private = []string{"secret", "外层/secret2"} }); err != nil {
		t.Fatal(err)
	}
	s.Libs.Rescan()
	var dirs struct{ Folders []folderDTO }
	_ = json.Unmarshal(call(h, "GET", "/api/list?v=2&root=video", lanIP, tok).Body.Bytes(), &dirs)
	got := map[string]string{}
	for _, f := range dirs.Folders {
		got[f.Path] = f.Preview
	}
	if got["公开"] != "公开/a.mp4" || got["外层"] != "外层/别的/z.mp4" {
		t.Errorf("预览图不对: %v", got)
	}
}
