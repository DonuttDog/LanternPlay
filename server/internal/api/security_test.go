package api

import (
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"sync/atomic"
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/media"
	"remoteplayer/server/internal/remote"
)

const (
	pubIP = "203.0.113.9:5000" // 公网
	lanIP = "192.168.0.20:5000"
)

func secServer(t *testing.T) (*Server, string) {
	t.Helper()
	dir := t.TempDir()
	for _, d := range []string{"v", "m", "cfg"} {
		_ = os.MkdirAll(filepath.Join(dir, d), 0o755)
	}
	_ = os.WriteFile(filepath.Join(dir, "cfg", "config.json"),
		[]byte(`{"videoRoot":`+q(filepath.Join(dir, "v"))+`,"musicRoot":`+q(filepath.Join(dir, "m"))+`}`), 0o644)
	cfg, err := config.Load(filepath.Join(dir, "cfg"))
	if err != nil {
		t.Fatal(err)
	}
	s := &Server{Cfg: cfg, Libs: startLibs(t, cfg, filepath.Join(dir, "cache")), Transcoder: &media.Transcoder{}, Name: "PC", Version: "t",
		Limiter: guard.NewLimiter(), Remote: remote.New(cfg), CertFP: "fp"}
	tok, _, err := cfg.AddDevice("手机")
	if err != nil {
		t.Fatal(err)
	}
	return s, tok
}

func call(h http.Handler, method, target, from, token string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, target, nil)
	r.RemoteAddr = from
	if token != "" {
		r.Header.Set("Authorization", "Bearer "+token)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestPlainHTTPRejectsPublic(t *testing.T) {
	s, tok := secServer(t)
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = true })
	if w := call(s.Handler(false), "GET", "/api/list?v=2&root=video", pubIP, tok); w.Code != http.StatusForbidden {
		t.Fatalf("明文端口不应服务公网: %d", w.Code)
	}
	if w := call(s.Handler(false), "GET", "/api/list?v=2&root=video", lanIP, tok); w.Code != http.StatusOK {
		t.Fatalf("局域网应可用: %d %s", w.Code, w.Body)
	}
}

func TestPublicNeedsSwitchAndDevicePermission(t *testing.T) {
	s, tok := secServer(t)
	h := s.Handler(true)
	if w := call(h, "GET", "/api/list?v=2&root=video", pubIP, tok); w.Code != http.StatusForbidden {
		t.Fatalf("未开启外网访问时应拒绝: %d", w.Code)
	}
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = true })
	if w := call(h, "GET", "/api/list?v=2&root=video", pubIP, tok); w.Code != http.StatusOK {
		t.Fatalf("开启后已授权设备应可用: %d %s", w.Code, w.Body)
	}
	d, _ := s.Cfg.DeviceByToken(tok)
	s.Cfg.UpdateDevice(d.ID, func(x *config.Device) { x.Remote = false })
	if w := call(h, "GET", "/api/list?v=2&root=video", pubIP, tok); w.Code != http.StatusForbidden {
		t.Fatalf("没有外网权限的设备应被拒绝: %d", w.Code)
	}
	if w := call(h, "GET", "/api/list?v=2&root=video", lanIP, tok); w.Code != http.StatusOK {
		t.Fatalf("外网权限不影响局域网: %d", w.Code)
	}
}

func TestPairOnlyFromLAN(t *testing.T) {
	s, _ := secServer(t)
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = true })
	body := `{"code":"` + s.Cfg.Code() + `","name":"x"}`
	for _, tc := range []struct {
		from string
		want int
	}{{pubIP, http.StatusForbidden}, {"100.100.1.1:1", http.StatusForbidden}, {lanIP, http.StatusOK}} {
		r := httptest.NewRequest("POST", "http://192.168.0.2:8688/api/pair", strings.NewReader(body))
		r.RemoteAddr = tc.from
		w := httptest.NewRecorder()
		s.Handler(true).ServeHTTP(w, r)
		if w.Code != tc.want {
			t.Errorf("从 %s 配对：%d，期望 %d", tc.from, w.Code, tc.want)
		}
		if tc.want == http.StatusOK && !strings.Contains(w.Body.String(), `"fingerprint":"fp"`) {
			t.Error("配对结果应带证书指纹")
		}
	}
}

func TestBruteForceBan(t *testing.T) {
	s, tok := secServer(t)
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = true })
	h := s.Handler(true)
	for i := 0; i < 8; i++ {
		if w := call(h, "GET", "/api/list", pubIP, fmt.Sprint("wrong", i)); w.Code != http.StatusUnauthorized {
			t.Fatalf("第 %d 次应为 401: %d", i+1, w.Code)
		}
	}
	if w := call(h, "GET", "/api/list?v=2&root=video", pubIP, tok); w.Code != http.StatusTooManyRequests {
		t.Fatalf("封禁后即使令牌正确也应拒绝: %d", w.Code)
	}
	if w := call(h, "GET", "/api/list?v=2&root=video", "198.51.100.7:1", tok); w.Code != http.StatusOK {
		t.Fatalf("其他地址不受影响: %d", w.Code)
	}
}

func TestPublicInfoHidesDetails(t *testing.T) {
	s, _ := secServer(t)
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = true })
	w := call(s.Handler(true), "GET", "/api/info", pubIP, "")
	if w.Code != 200 || strings.Contains(w.Body.String(), "PC") || strings.Contains(w.Body.String(), "video") {
		t.Fatalf("未配对的外网请求不应看到电脑名和媒体库: %s", w.Body)
	}
}

func TestLyricEditPermission(t *testing.T) {
	s, tok := secServer(t)
	d, _ := s.Cfg.DeviceByToken(tok)
	s.Cfg.UpdateDevice(d.ID, func(x *config.Device) { x.EditLyrics = false })
	if w := call(s.Handler(false), "POST", "/api/lyrics/line", lanIP, tok); w.Code != http.StatusForbidden {
		t.Fatalf("没有改歌词权限应拒绝: %d", w.Code)
	}
}

func TestRevokedTokenFails(t *testing.T) {
	s, tok := secServer(t)
	d, _ := s.Cfg.DeviceByToken(tok)
	s.Cfg.RemoveDevice(d.ID)
	if w := call(s.Handler(false), "GET", "/api/list?v=2&root=video", lanIP, tok); w.Code != http.StatusUnauthorized {
		t.Fatalf("吊销后应 401: %d", w.Code)
	}
}

func TestAdminProtection(t *testing.T) {
	s, _ := secServer(t)
	h := s.AdminHandler()
	if w := call(h, "GET", "http://127.0.0.1:8686/admin", lanIP, ""); w.Code != http.StatusForbidden {
		t.Fatalf("局域网其他电脑不能打开管理页: %d", w.Code)
	}
	if w := call(h, "GET", "http://evil.example:8686/admin", "127.0.0.1:1", ""); w.Code != http.StatusForbidden {
		t.Fatalf("Host 不是本机时应拒绝（防 DNS 重绑定）: %d", w.Code)
	}
	if w := call(h, "GET", "http://127.0.0.1:8686/admin", "127.0.0.1:1", ""); w.Code != http.StatusOK {
		t.Fatalf("本机应能打开: %d", w.Code)
	}
	post := func(form url.Values) int {
		r := httptest.NewRequest("POST", "http://127.0.0.1:8686/admin/remote", strings.NewReader(form.Encode()))
		r.RemoteAddr = "127.0.0.1:1"
		r.Header.Set("Content-Type", "application/x-www-form-urlencoded")
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		return w.Code
	}
	if c := post(url.Values{"action": {"public"}, "on": {"1"}}); c != http.StatusForbidden || s.Cfg.Remote().AllowPublic {
		t.Fatalf("没有 CSRF 令牌的修改应被拒绝: %d", c)
	}
	if c := post(url.Values{"action": {"public"}, "on": {"1"}, "csrf": {adminSecret}}); c != http.StatusSeeOther || !s.Cfg.Remote().AllowPublic {
		t.Fatalf("带正确令牌应生效: %d", c)
	}
}

func callLocal(h http.Handler, target, from, key string) *httptest.ResponseRecorder {
	r := httptest.NewRequest("GET", target, nil)
	r.RemoteAddr = from
	if key != "" {
		r.Header.Set("X-RP-Local", key)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestLocalPlayerKey(t *testing.T) {
	s, tok := secServer(t)
	s.LocalKey = "k3y"
	vl, _, _ := s.Libs.Get("video")
	if err := os.WriteFile(filepath.Join(vl.Index.Root, "a.mp4"), []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := vl.Index.Scan(); err != nil {
		t.Fatal(err)
	}
	h := s.Handler(false)
	const loop = "127.0.0.1:5000"
	if w := callLocal(h, "/api/list?v=2&root=video", loop, "k3y"); w.Code != http.StatusOK {
		t.Fatalf("本机密钥应可访问: %d %s", w.Code, w.Body)
	}
	if w := callLocal(h, "/api/list?v=2&root=video", loop, "wrong"); w.Code != http.StatusUnauthorized {
		t.Fatalf("错误密钥应 401: %d", w.Code)
	}
	if w := callLocal(h, "/api/list?v=2&root=video", lanIP, "k3y"); w.Code != http.StatusUnauthorized {
		t.Fatalf("局域网带本机密钥也不算本机: %d", w.Code)
	}
	w := callLocal(h, "/api/local/path?root=video&path=a.mp4", loop, "k3y")
	if w.Code != http.StatusOK || !strings.Contains(w.Body.String(), "a.mp4") {
		t.Fatalf("本机应拿到绝对路径: %d %s", w.Code, w.Body)
	}
	if w := call(h, "GET", "/api/local/path?root=video&path=a.mp4", lanIP, tok); w.Code != http.StatusForbidden {
		t.Fatalf("手机不能拿绝对路径: %d", w.Code)
	}
	if w := callLocal(h, "/api/local/path?root=video&path=../x.mp4", loop, "k3y"); w.Code != http.StatusNotFound {
		t.Fatalf("越界路径应拒绝: %d", w.Code)
	}
	s.LocalKey = ""
	if w := callLocal(h, "/api/list?v=2&root=video", loop, ""); w.Code != http.StatusUnauthorized {
		t.Fatalf("未设置密钥时空密钥不能通过: %d", w.Code)
	}
}

// 被移除的手机拿着旧令牌发一串请求后，还能用新配对码重新配对
func TestRevokedPhoneCanPairAgain(t *testing.T) {
	s, tok := secServer(t)
	d, _ := s.Cfg.DeviceByToken(tok)
	_, code, _, err := s.revokeDevice(d.ID)
	if err != nil {
		t.Fatal(err)
	}
	h := s.Handler(false)
	for i := 0; i < 30; i++ {
		if w := call(h, "GET", "/api/list?v=2&root=video", lanIP, tok); w.Code != http.StatusUnauthorized {
			t.Fatalf("旧令牌应一直是 401: %d", w.Code)
		}
	}
	if w := pairWith(h, code); w.Code != http.StatusOK {
		t.Fatalf("应能重新配对: %d %s", w.Code, w.Body)
	}
}

func pairWith(h http.Handler, code string) *httptest.ResponseRecorder {
	r := httptest.NewRequest("POST", "http://192.168.0.2:8697/api/pair", strings.NewReader(`{"code":"`+code+`","name":"x"}`))
	r.RemoteAddr = lanIP
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

// slowBody 的第一次读要等 gate 关闭：让一批请求都先过了前面的检查，再同时交出配对码
type slowBody struct {
	io.Reader
	started *sync.WaitGroup
	gate    chan struct{}
	once    sync.Once
}

func (b *slowBody) Read(p []byte) (int, error) {
	b.once.Do(func() { b.started.Done(); <-b.gate })
	return b.Reader.Read(p)
}

// 同时发来的一大批配对请求，也只有 5 次机会
func TestPairLockHoldsForParallelRequests(t *testing.T) {
	s, _ := secServer(t)
	h := s.Handler(false)
	const n = 40
	var started, done sync.WaitGroup
	started.Add(n)
	gate := make(chan struct{})
	var tried atomic.Int32
	for i := 0; i < n; i++ {
		done.Add(1)
		go func() {
			defer done.Done()
			r := httptest.NewRequest("POST", "http://192.168.0.2:8697/api/pair", &slowBody{Reader: strings.NewReader(`{"code":"错的"}`), started: &started, gate: gate})
			r.RemoteAddr = fmt.Sprintf("192.168.0.%d:5000", 20+i) // 各用各的地址，免得先被按地址封掉
			w := httptest.NewRecorder()
			h.ServeHTTP(w, r)
			if w.Code == http.StatusForbidden {
				tried.Add(1)
			}
		}()
	}
	started.Wait()
	close(gate)
	done.Wait()
	if tried.Load() != 5 {
		t.Fatalf("只应核对 5 次，实际 %d 次", tried.Load())
	}
	if w := pairWith(h, s.Cfg.Code()); w.Code != http.StatusTooManyRequests {
		t.Fatalf("锁着时对的配对码也要等: %d", w.Code)
	}
}

// 移除手机时配置写不进去：也要换掉配对码，不然它马上能用旧码连回来
func TestRevokeRotatesCodeEvenIfSaveFails(t *testing.T) {
	s, tok := secServer(t)
	d, _ := s.Cfg.DeviceByToken(tok)
	old := s.Cfg.Code()
	// 临时文件的位置放一个文件夹，写配置就会失败
	if err := os.Mkdir(s.Cfg.Path()+".tmp", 0o755); err != nil {
		t.Fatal(err)
	}
	_, _, ok, err := s.revokeDevice(d.ID)
	if !ok || err == nil {
		t.Fatalf("应报告没存上: %v %v", ok, err)
	}
	if s.Cfg.Code() == old {
		t.Fatal("配对码应已更换")
	}
}
