package api

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"golang.org/x/text/encoding/simplifiedchinese"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/media"
	"remoteplayer/server/internal/remote"
)

func setup(t *testing.T) (*httptest.Server, *config.Config) {
	t.Helper()
	dir := t.TempDir()
	vroot, mroot := filepath.Join(dir, "视频"), filepath.Join(dir, "音乐")
	write := func(p string, b []byte) {
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		if err := os.WriteFile(p, b, 0o644); err != nil {
			t.Fatal(err)
		}
	}
	write(filepath.Join(vroot, "合集A", "b.mp4"), []byte("0123456789"))
	write(filepath.Join(vroot, "合集A", "a.mkv"), []byte("abc"))
	write(filepath.Join(vroot, "合集A", "a.srt"), []byte("1\n00:00:01,000 --> 00:00:02,000\nhi\n"))
	write(filepath.Join(vroot, "根.mp4"), []byte("x"))
	gbk, _ := simplifiedchinese.GBK.NewEncoder().Bytes([]byte("[00:01.00]中文歌词"))
	write(filepath.Join(mroot, "歌.mp3"), []byte("mp3"))
	write(filepath.Join(mroot, "歌.lrc"), gbk)
	write(filepath.Join(mroot, "专辑", "Cover.JPG"), []byte("jpgdata"))
	write(filepath.Join(mroot, "专辑", "x.mp3"), []byte("mp3"))

	cfgDir := filepath.Join(dir, "cfg")
	_ = os.MkdirAll(cfgDir, 0o755)
	os.WriteFile(filepath.Join(cfgDir, "config.json"), []byte(`{"videoRoot":`+q(vroot)+`,"musicRoot":`+q(mroot)+`,"pairCode":"123456"}`), 0o644)
	cfg, err := config.Load(cfgDir)
	if err != nil {
		t.Fatal(err)
	}
	s := &Server{Cfg: cfg, Libs: startLibs(t, cfg, filepath.Join(dir, "cache")), Transcoder: &media.Transcoder{}, Name: "test",
		Limiter: guard.NewLimiter(), Remote: remote.New(cfg), CertFP: "ab"}
	ts := httptest.NewServer(s.Handler(false))
	t.Cleanup(ts.Close)
	return ts, cfg
}

func q(s string) string { b, _ := json.Marshal(s); return string(b) }

func get(t *testing.T, ts *httptest.Server, path, token string, hdr map[string]string) *http.Response {
	t.Helper()
	req, _ := http.NewRequest("GET", ts.URL+path, nil)
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	for k, v := range hdr {
		req.Header.Set(k, v)
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { res.Body.Close() })
	return res
}

func pair(t *testing.T, ts *httptest.Server, code string) (int, string) {
	res, err := http.Post(ts.URL+"/api/pair", "application/json", strings.NewReader(`{"code":"`+code+`"}`))
	if err != nil {
		t.Fatal(err)
	}
	defer res.Body.Close()
	var out struct {
		Token     string `json:"token"`
		HTTPSPort int    `json:"httpsPort"`
	}
	_ = json.NewDecoder(res.Body).Decode(&out)
	if res.StatusCode == 200 && out.HTTPSPort == 0 {
		t.Fatal("配对结果里应该有 HTTPS 端口")
	}
	return res.StatusCode, out.Token
}

func TestPairingAndAuth(t *testing.T) {
	ts, _ := setup(t)
	if r := get(t, ts, "/api/list?v=2&root=video", "", nil); r.StatusCode != 401 {
		t.Fatalf("未配对应返回 401，得到 %d", r.StatusCode)
	}
	if code, _ := pair(t, ts, "000000"); code != 403 {
		t.Fatalf("错误配对码应 403，得到 %d", code)
	}
	code, tok := pair(t, ts, "123456")
	if code != 200 || tok == "" {
		t.Fatalf("正确配对码应成功，得到 %d", code)
	}
	if r := get(t, ts, "/api/list?v=2&root=video", tok, nil); r.StatusCode != 200 {
		t.Fatalf("配对后应 200，得到 %d", r.StatusCode)
	}
	if r := get(t, ts, "/api/list?v=2&root=video&token="+tok, "", nil); r.StatusCode != 200 {
		t.Fatal("query 中的 token 也应可用")
	}
}

func TestPairLockout(t *testing.T) {
	ts, _ := setup(t)
	for i := 0; i < 5; i++ {
		pair(t, ts, "999999")
	}
	if code, _ := pair(t, ts, "123456"); code != 429 {
		t.Fatalf("连续失败 5 次后应锁定 429，得到 %d", code)
	}
}

func TestListOnlyCurrentLevel(t *testing.T) {
	ts, _ := setup(t)
	_, tok := pair(t, ts, "123456")
	var out struct {
		Folders []folderDTO   `json:"folders"`
		Files   []*index.File `json:"items"`
	}
	r := get(t, ts, "/api/list?v=2&root=video&path="+url.QueryEscape("合集A")+"&sort=size&order=desc", tok, nil)
	_ = json.NewDecoder(r.Body).Decode(&out)
	if len(out.Files) != 2 || out.Files[0].Name != "b.mp4" {
		t.Fatalf("按大小倒序应 b.mp4 在前: %+v", out.Files)
	}
	if len(out.Files[1].Subs) != 1 {
		t.Fatalf("a.mkv 应带 1 个字幕: %+v", out.Files[1])
	}
	r = get(t, ts, "/api/list?v=2&root=video", tok, nil)
	_ = json.NewDecoder(r.Body).Decode(&out)
	if len(out.Files) != 1 || len(out.Folders) != 1 || out.Folders[0].Videos != 2 {
		t.Fatalf("根目录应 1 个文件、1 个含 2 文件的文件夹: %+v %+v", out.Files, out.Folders)
	}
}

func TestRangeAndLyricsAndSidecar(t *testing.T) {
	ts, _ := setup(t)
	_, tok := pair(t, ts, "123456")
	r := get(t, ts, "/api/stream?root=video&path="+url.QueryEscape("合集A/b.mp4"), tok, map[string]string{"Range": "bytes=2-5"})
	if r.StatusCode != 206 || r.Header.Get("Content-Range") != "bytes 2-5/10" {
		t.Fatalf("Range 请求应 206，得到 %d %s", r.StatusCode, r.Header.Get("Content-Range"))
	}
	r = get(t, ts, "/api/lyrics?root=music&path="+url.QueryEscape("歌.mp3"), tok, nil)
	b := make([]byte, 100)
	n, _ := r.Body.Read(b)
	if !strings.Contains(string(b[:n]), "中文歌词") {
		t.Fatalf("GBK 歌词应被转成 UTF-8: %q", b[:n])
	}
	if r := get(t, ts, "/api/file?root=video&path="+url.QueryEscape("合集A/a.srt"), tok, nil); r.StatusCode != 200 {
		t.Fatalf("字幕应可读取，得到 %d", r.StatusCode)
	}
	if r := get(t, ts, "/api/file?root=video&path="+url.QueryEscape("合集A/a.mkv"), tok, nil); r.StatusCode != 403 {
		t.Fatalf("/api/file 不应提供非字幕文件，得到 %d", r.StatusCode)
	}
	if r := get(t, ts, "/api/stream?root=video&path="+url.QueryEscape("../cfg/config.json"), tok, nil); r.StatusCode != 404 {
		t.Fatalf("越界路径应 404，得到 %d", r.StatusCode)
	}
}

// 压不了（这里没有 ffmpeg）时手机认得的格式给原图，不能让人看不了
func TestSmallImageFallsBackToOriginal(t *testing.T) {
	dir := t.TempDir()
	_ = os.MkdirAll(filepath.Join(dir, "图"), 0o755)
	_ = os.WriteFile(filepath.Join(dir, "图", "1.jpg"), []byte("jpgdata"), 0o644)
	_ = os.WriteFile(filepath.Join(dir, "config.json"), []byte(`{"videoRoot":`+q(filepath.Join(dir, "图"))+`,"pairCode":"123456"}`), 0o644)
	cfg, err := config.Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	s := &Server{Cfg: cfg, Libs: startLibs(t, cfg, filepath.Join(dir, "cache")), Transcoder: &media.Transcoder{}, Name: "test",
		Limiter: guard.NewLimiter(), Remote: remote.New(cfg), CertFP: "ab"}
	ts := httptest.NewServer(s.Handler(false))
	defer ts.Close()
	_, tok := pair(t, ts, "123456")
	u := "/api/image?root=video&path=1.jpg"
	r := get(t, ts, u+"&w=1080", tok, nil)
	b, _ := io.ReadAll(r.Body)
	if r.StatusCode != 200 || string(b) != "jpgdata" {
		t.Fatalf("应给原图，得到 %d %q", r.StatusCode, b)
	}
	if r := get(t, ts, u+"&w=1000", tok, nil); r.StatusCode != 400 {
		t.Fatalf("没有这一档宽度应 400，得到 %d", r.StatusCode)
	}
}

func TestSubtitleOffsetAndCoverAndStoryboard(t *testing.T) {
	ts, _ := setup(t)
	_, tok := pair(t, ts, "123456")
	r := get(t, ts, "/api/file?root=video&offset=-500&path="+url.QueryEscape("合集A/a.srt"), tok, nil)
	b, _ := io.ReadAll(r.Body)
	if !strings.Contains(string(b), "00:00:00,500 --> 00:00:01,500") {
		t.Fatalf("offset 后时间戳不对: %q", b)
	}
	if r := get(t, ts, "/api/file?root=video&offset=abc&path="+url.QueryEscape("合集A/a.srt"), tok, nil); r.StatusCode != 400 {
		t.Fatalf("非法 offset 应 400，得到 %d", r.StatusCode)
	}

	var out struct {
		Folders []folderDTO `json:"folders"`
	}
	r = get(t, ts, "/api/list?v=2&root=music", tok, nil)
	_ = json.NewDecoder(r.Body).Decode(&out)
	if len(out.Folders) != 1 || !out.Folders[0].HasCover {
		t.Fatalf("有 Cover.JPG 的文件夹应 hasCover: %+v", out.Folders)
	}
	r = get(t, ts, "/api/cover?root=music&folder="+url.QueryEscape("专辑"), tok, nil)
	b, _ = io.ReadAll(r.Body)
	if r.StatusCode != 200 || string(b) != "jpgdata" {
		t.Fatalf("文件夹封面应返回图片（无 ffmpeg 时原图）: %d %q", r.StatusCode, b)
	}
	if r := get(t, ts, "/api/cover?root=music&path="+url.QueryEscape("专辑/x.mp3"), tok, nil); r.StatusCode != 200 {
		t.Fatalf("歌曲封面应取同目录图片，得到 %d", r.StatusCode)
	}
	if r := get(t, ts, "/api/cover?root=music&path="+url.QueryEscape("歌.mp3"), tok, nil); r.StatusCode != 404 {
		t.Fatalf("没有封面应 404，得到 %d", r.StatusCode)
	}

	// 无 ffmpeg 时预览图不可用（404），图片序号非法 400
	if r := get(t, ts, "/api/storyboard?root=video&path="+url.QueryEscape("根.mp4"), tok, nil); r.StatusCode != 404 {
		t.Fatalf("无 ffmpeg 预览图应 404，得到 %d", r.StatusCode)
	}
	if r := get(t, ts, "/api/storyboard/img?root=video&i=x&path="+url.QueryEscape("根.mp4"), tok, nil); r.StatusCode != 400 {
		t.Fatalf("非法 i 应 400，得到 %d", r.StatusCode)
	}
}

// 只有子文件夹、没有媒体文件时，列表必须是 []：输出 null 会让播放器报错、整个文件夹打不开。
func TestListNeverNull(t *testing.T) {
	ts, cfg := setup(t)
	_, tok := pair(t, ts, "123456")
	// setup 里的「合集A」没有子文件夹；再删掉根目录的视频，让根目录只剩子文件夹
	_ = os.Remove(filepath.Join(cfg.LibraryList()[0].Path, "根.mp4"))
	deadline := time.Now().Add(15 * time.Second)
	for {
		b, _ := io.ReadAll(get(t, ts, "/api/list?v=2&root=video", tok, nil).Body)
		if strings.Contains(string(b), "null") {
			t.Fatalf("含有 null：%s", b)
		}
		if strings.Contains(string(b), `"items":[]`) {
			return
		}
		if time.Now().After(deadline) {
			t.Fatalf("文件列表没有变空：%s", b)
		}
		time.Sleep(200 * time.Millisecond)
	}
}

// 0.15 及以前的客户端把不认识的类型当视频：小说只列给说了 books=1 的；0.16 只会看 TXT
func TestBooksOnlyForNewClients(t *testing.T) {
	root, cache := t.TempDir(), t.TempDir()
	for name, body := range map[string]string{"故事.txt": "第一章", "故事.EPUB": "PK", "故事.docx": "PK", "故事.mp4": "x"} {
		if err := os.WriteFile(filepath.Join(root, name), []byte(body), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	cfgDir := filepath.Join(cache, "cfg")
	_ = os.MkdirAll(cfgDir, 0o755)
	_ = os.WriteFile(filepath.Join(cfgDir, "config.json"), []byte(`{"videoRoot":`+q(root)+`,"pairCode":"123456"}`), 0o644)
	cfg, err := config.Load(cfgDir)
	if err != nil {
		t.Fatal(err)
	}
	s := &Server{Cfg: cfg, Libs: startLibs(t, cfg, cache), Transcoder: &media.Transcoder{}, Name: "test",
		Limiter: guard.NewLimiter(), Remote: remote.New(cfg), CertFP: "ab"}
	ts := httptest.NewServer(s.Handler(false))
	t.Cleanup(ts.Close)
	_, tok := pair(t, ts, "123456")
	for _, api := range []string{"/api/list?v=2&root=video", "/api/search?v=2&root=video&q=" + url.QueryEscape("故事")} {
		for books, want := range map[string]int{"": 1, "&books=1": 2, "&books=1&ebooks=1": 4} {
			var out struct {
				Files []*index.File `json:"items"`
			}
			_ = json.NewDecoder(get(t, ts, api+books, tok, nil).Body).Decode(&out)
			if len(out.Files) != want {
				t.Errorf("%s%s 应有 %d 个文件: %+v", api, books, want, out.Files)
			}
		}
	}
	r := get(t, ts, "/api/stream?root=video&path="+url.QueryEscape("故事.txt"), tok, nil)
	if b, _ := io.ReadAll(r.Body); r.StatusCode != 200 || string(b) != "第一章" || r.Header.Get("Last-Modified") == "" {
		t.Errorf("取小说: %d %q %q", r.StatusCode, b, r.Header.Get("Last-Modified"))
	}
}
