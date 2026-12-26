package api

import (
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"remoteplayer/server/internal/config"
)

func pairFrom(h http.Handler, host, origin, code string) int {
	r := httptest.NewRequest("POST", "http://"+host+"/api/pair", strings.NewReader(`{"code":"`+code+`","name":"x"}`))
	r.RemoteAddr = "127.0.0.1:1"
	if origin != "" {
		r.Header.Set("Origin", origin)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w.Code
}

// 恶意网页（DNS 重绑定、跨站提交）不能配对，也不能让配对锁住
func TestWebPagesCannotPair(t *testing.T) {
	s, tok := secServer(t)
	h := s.Handler(false)
	for range 10 {
		if c := pairFrom(h, "evil.example.com:8686", "", s.Cfg.Code()); c != http.StatusForbidden {
			t.Fatalf("陌生域名应拒绝: %d", c)
		}
		if c := pairFrom(h, "127.0.0.1:8686", "http://evil.example.com", "000000"); c != http.StatusForbidden {
			t.Fatalf("网页提交应拒绝: %d", c)
		}
	}
	if c := pairFrom(h, "192.168.1.5:8686", "", s.Cfg.Code()); c != http.StatusOK {
		t.Fatalf("App 应照常能配对: %d", c)
	}
	if w := call(h, "GET", "http://evil.example.com/api/info", "127.0.0.1:1", ""); strings.Contains(w.Body.String(), `"name"`) {
		t.Fatal("陌生域名不该看到电脑名")
	}
	// 已配对的手机用自己的域名连（反向代理、没在电脑上登记的动态域名）不受影响
	if w := call(h, "GET", "http://my.home.example.com/api/info", "192.168.1.8:1", tok); !strings.Contains(w.Body.String(), `"paired":true`) {
		t.Fatal(w.Body.String())
	}
}

func TestTrustedHost(t *testing.T) {
	s, _ := secServer(t)
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.DDNSHost = "me.dynv6.net" })
	for h, want := range map[string]bool{
		"127.0.0.1:8686": true, "192.168.1.2": true, "[::1]:8686": true, "[fd7a::1]": true, "localhost:8686": true, "PC:8686": true,
		"pc.local": true, "pc.lan:8686": true, "me.dynv6.net": true, "pc.tail1234.ts.net": true,
		"evil.com": false, "127.0.0.1.evil.com:8686": false, "pc.evil.com": false, "": false,
	} {
		if s.TrustedHost(h) != want {
			t.Errorf("%q 应为 %v", h, want)
		}
	}
}

// 换位置后 ID、私密设置都在；选错文件夹要先确认
func TestMoveLibrary(t *testing.T) {
	s, _ := secServer(t)
	conf, _ := s.Cfg.Library("video")
	for _, n := range []string{"a.mp4", "b.mp4", "私人/c.mp4"} {
		p := filepath.Join(conf.Path, n)
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		_ = os.WriteFile(p, []byte(n), 0o644)
	}
	s.Libs.Rescan()
	if _, _, err := s.updateLibrary("video", libraryChange{Private: &[]string{"私人"}}); err != nil {
		t.Fatal(err)
	}
	wrong := t.TempDir()
	if _, err := s.moveLibrary("video", wrong, false); err == nil || !strings.Contains(err.Error(), "选错") {
		t.Fatal("空文件夹应先确认", err)
	}
	if c, _ := s.Cfg.Library("video"); c.Path != conf.Path {
		t.Fatal("没确认前不能改")
	}
	moved := filepath.Join(t.TempDir(), "新盘")
	if err := os.Rename(conf.Path, moved); err != nil {
		t.Fatal(err)
	}
	c, err := s.moveLibrary("video", moved, false)
	if err != nil || c.ID != "video" || c.Path != moved || !c.IsPrivate("私人/c.mp4") {
		t.Fatalf("%+v %v", c, err)
	}
	waitScan(t, s, "video", "a.mp4")
	other, _ := s.Cfg.Library("music")
	if _, err := s.moveLibrary("video", other.Path, true); err == nil {
		t.Fatal("不能和别的库重复")
	}
	if _, err := s.moveLibrary("没有", moved, true); err == nil {
		t.Fatal("没有这个库")
	}
}

func waitScan(t *testing.T, s *Server, id, file string) {
	t.Helper()
	for range 100 {
		if l, _, ok := s.Libs.Get(id); ok {
			if _, ok := l.Index.File(file); ok {
				return
			}
		}
		time.Sleep(20 * time.Millisecond)
	}
	t.Fatal("没扫到 " + file)
}
