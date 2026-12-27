package api

import (
	"encoding/json"
	"net/http/httptest"
	"regexp"
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/texts"
)

var han = regexp.MustCompile(`\p{Han}+`)

// 报错按请求的语言回，另带不随语言变的代号；没说明语言的（旧手机）回中文
func TestErrorLanguage(t *testing.T) {
	s, tok := secServer(t)
	h := s.Handler(false)
	for accept, wantHan := range map[string]bool{"": true, "zh-CN": true, "en-US": false, "fr": false} {
		r := httptest.NewRequest("GET", "/api/list?v=2&root=nope", nil)
		r.RemoteAddr = "192.168.0.20:5000"
		r.Header.Set("Authorization", "Bearer "+tok)
		if accept != "" {
			r.Header.Set("Accept-Language", accept)
		}
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		var got map[string]string
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil {
			t.Fatal(err)
		}
		if got["code"] != "library_not_visible" || got["error"] == "" || han.MatchString(got["error"]) != wantHan {
			t.Errorf("%q 得到 %v", accept, got)
		}
	}
}

// 管理页换成英文后，除了用户自己起的名字，不剩中文
func TestAdminPageEnglish(t *testing.T) {
	s, _ := secServer(t)
	s.Event(texts.T("ev_public_on"))
	for _, d := range s.Cfg.DeviceList() {
		_, _ = s.Cfg.UpdateDevice(d.ID, func(d *config.Device) { d.Name = "Phone" })
	}
	page := func() string {
		r := httptest.NewRequest("GET", "http://127.0.0.1:8686/admin", nil)
		r.RemoteAddr = "127.0.0.1:1"
		w := httptest.NewRecorder()
		s.AdminHandler().ServeHTTP(w, r)
		if w.Code != 200 {
			t.Fatal(w.Code, w.Body)
		}
		return w.Body.String()
	}
	if !han.MatchString(page()) {
		t.Error("默认应该是中文")
	}
	texts.SetUI("en")
	defer texts.SetUI("")
	for _, w := range han.FindAllString(page(), -1) {
		if w != "视频" && w != "音乐" {
			t.Errorf("英文页面里有中文：%s", w)
		}
	}
}
