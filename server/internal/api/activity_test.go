package api

import (
	"io"
	"net/http"
	"net/http/httptest"
	"net/netip"
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
)

func TestTrack(t *testing.T) {
	n := 0
	s := &Server{Active: func() { n++ }}
	req := func(path string) *http.Request { return httptest.NewRequest("GET", path, nil) }

	for _, p := range []string{"/api/remote", "/api/app/latest"} {
		_, _ = s.track(httptest.NewRecorder(), req(p)).Write([]byte("x"))
	}
	if n != 0 {
		t.Fatalf("App 自己查连接、查更新不算在用：%d", n)
	}

	rec := httptest.NewRecorder()
	w := s.track(rec, req("/api/stream"))
	if n != 1 {
		t.Fatalf("请求来了应算在用：%d", n)
	}
	for range 3 { // 长视频：每发一块都要续上
		_, _ = w.Write([]byte("x"))
	}
	if n != 4 || rec.Body.String() != "xxx" {
		t.Fatalf("n=%d body=%q", n, rec.Body)
	}
	w.(http.Flusher).Flush() // 转码流靠它及时推出去
	if !rec.Flushed {
		t.Fatal("Flush 没有传下去")
	}
}

// 只有配对过的手机算：没配对的请求、本机播放器都不该让电脑睡不着
func TestTrackOnlyPhones(t *testing.T) {
	cfg, err := config.Load(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	token, _, err := cfg.AddDevice("手机")
	if err != nil {
		t.Fatal(err)
	}
	n := 0
	s := &Server{Cfg: cfg, Limiter: guard.NewLimiter(), LocalKey: "key", Active: func() { n++ }}
	h := s.auth(func(w http.ResponseWriter, r *http.Request) { _, _ = io.WriteString(w, "x") })
	call := func(hdr, val string) int {
		r := httptest.NewRequest("GET", "/api/list", nil)
		r.RemoteAddr = netip.MustParseAddrPort("127.0.0.1:1234").String()
		r.Header.Set(hdr, val)
		n = 0
		h(httptest.NewRecorder(), r)
		return n
	}
	if call("Authorization", "Bearer 错的") != 0 || call("X-RP-Local", "key") != 0 {
		t.Fatal("没配对的、本机播放器不算")
	}
	if call("Authorization", "Bearer "+token) == 0 {
		t.Fatal("手机应算在用")
	}
}
