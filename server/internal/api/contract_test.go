package api

import (
	"bytes"
	"encoding/json"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"remoteplayer/server/internal/progress"
)

// 接口样例：用固定的文件和时间请求一遍主要接口，把返回存进仓库根目录 testdata/api/。
// 客户端（core 的 ApiContractTest）用同一套模型解析这些文件，字段改名、类型变了两边都会失败。
// 改了接口后，用 RP_WRITE_SAMPLES=1 go test ./internal/api -run TestAPISamples 重新生成，再让客户端测试通过。
func TestAPISamples(t *testing.T) {
	s, tok := secServer(t)
	s.Progress = progress.Open(t.TempDir(), t.TempDir())
	conf, _ := s.Cfg.Library("video")
	fixed := time.Date(2026, 1, 2, 3, 4, 5, 0, time.UTC)
	files := map[string]string{
		"动画/第2集.mkv": "v2", "动画/第2集.zh.srt": "s", "动画/第2集.srt": "s", "动画/第10集.mkv": "v10",
		"动画/歌.mp3": "a", "动画/歌.lrc": "l", "动画/cover.jpg": "c", "动画/图.png": "p", "动画/花絮/片段.mp4": "x",
	}
	for rel, body := range files {
		p := filepath.Join(conf.Path, filepath.FromSlash(rel))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte(body), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	for _, d := range []string{"动画/花絮/片段.mp4", "动画/花絮", "动画"} {
		_ = os.Chtimes(filepath.Join(conf.Path, filepath.FromSlash(d)), fixed, fixed)
	}
	for rel := range files {
		_ = os.Chtimes(filepath.Join(conf.Path, filepath.FromSlash(rel)), fixed, fixed)
	}
	l, _, _ := s.Libs.Get("video")
	l.Fresh.Rebase() // 服务启动时库还是空的；上面这些当作原来就有的
	if err := l.Index.Scan(); err != nil {
		t.Fatal(err)
	}
	h := s.Handler(false)
	if w := req(h, "POST", "/api/progress", lanIP, tok, "", `{"root":"video","path":"动画/第2集.mkv","posMs":0,"durMs":1440000,"finished":true}`); w.Code != 200 {
		t.Fatalf("上报进度失败: %d %s", w.Code, w.Body)
	}
	// 扫描过以后才放进来的，才是新加的
	added := map[string]string{
		"动画/第11集.mkv": "v11", "动画/第12集.mkv": "v12", "新漫画/001.jpg": "c1", "新漫画/002.jpg": "c22", "新专辑/甲.mp3": "s1", "新专辑/乙.mp3": "s22", "新书.txt": strings.Repeat("字", 2000),
	}
	for rel, body := range added {
		p := filepath.Join(conf.Path, filepath.FromSlash(rel))
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, []byte(body), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	samples := map[string]string{
		"info.json":      "/api/info",
		"libraries.json": "/api/libraries",
		"list.json":      "/api/list?v=2&root=video&path=" + url.QueryEscape("动画"),
		"search.json":    "/api/search?v=2&root=video&q=" + url.QueryEscape("第"),
		"under.json":     "/api/under?root=video&type=video&path=" + url.QueryEscape("动画"),
		"shuffle.json":   "/api/shuffle?root=video&type=video&path=" + url.QueryEscape("动画/花絮"),
		"progress.json":  "/api/progress?root=video&path=" + url.QueryEscape("动画/第2集.mkv"),
	}
	dir := filepath.Join("..", "..", "..", "testdata", "api")
	write := os.Getenv("RP_WRITE_SAMPLES") == "1"
	check := func(name, target string) {
		w := req(h, "GET", target, lanIP, tok, "", "")
		if w.Code != 200 {
			t.Fatalf("%s: %d %s", target, w.Code, w.Body)
		}
		var v any
		if err := json.Unmarshal(w.Body.Bytes(), &v); err != nil {
			t.Fatal(err)
		}
		if m, ok := v.(map[string]any); ok {
			if _, ok := m["ageMs"]; ok {
				m["ageMs"] = 0 // 随时间变化，样例里固定为 0
			}
			if _, ok := m["version"]; ok {
				m["version"] = "0.0.0"
			}
		}
		dropAdded(v)
		got, _ := json.MarshalIndent(v, "", "  ")
		got = append(got, '\n')
		p := filepath.Join(dir, name)
		if write {
			_ = os.MkdirAll(dir, 0o755)
			if err := os.WriteFile(p, got, 0o644); err != nil {
				t.Fatal(err)
			}
			return
		}
		want, err := os.ReadFile(p)
		if err != nil {
			t.Fatalf("没有样例 %s：用 RP_WRITE_SAMPLES=1 生成", p)
		}
		if !bytes.Equal(bytes.ReplaceAll(want, []byte("\r\n"), []byte("\n")), got) {
			t.Errorf("%s 的返回和样例 %s 不一致。接口有意改动时用 RP_WRITE_SAMPLES=1 重新生成，并让客户端的 ApiContractTest 通过。\n实际：\n%s", target, name, got)
		}
	}
	for name, target := range samples {
		check(name, target)
	}
	if err := l.Index.Scan(); err != nil {
		t.Fatal(err)
	}
	check("fresh.json", "/api/fresh")
	check("fresh-in.json", "/api/fresh/in?root=video&path="+url.QueryEscape("动画"))
}

// dropAdded 去掉文件的添加时间：只有 Windows 上有，而且每次运行都不一样。
func dropAdded(v any) {
	switch x := v.(type) {
	case map[string]any:
		delete(x, "added")
		for _, y := range x {
			dropAdded(y)
		}
	case []any:
		for _, y := range x {
			dropAdded(y)
		}
	}
}
