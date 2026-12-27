package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"

	"remoteplayer/server/internal/config"
)

func postForm(h http.Handler, path string, form url.Values) *httptest.ResponseRecorder {
	form.Set("csrf", adminSecret)
	r := httptest.NewRequest("POST", "http://127.0.0.1:8686"+path, strings.NewReader(form.Encode()))
	r.RemoteAddr = "127.0.0.1:1"
	r.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func eventTexts(s *Server) string {
	var b strings.Builder
	for _, e := range s.recentEvents() {
		b.WriteString(e.Text.String() + "\n")
	}
	return b.String()
}

// 网页管理页和电脑播放器的设置走同一套逻辑：同样的输入，得到同样的配置和安全记录
func TestAdminPathsAgree(t *testing.T) {
	s, _ := secServer(t)
	s.LocalKey = "k"
	api, web := s.Handler(false), s.AdminHandler()
	for _, lib := range []string{"video", "music"} {
		c, _ := s.Cfg.Library(lib)
		_ = os.MkdirAll(filepath.Join(c.Path, "a", "b"), 0o755)
	}
	devA, _, _ := s.Cfg.AddDevice("甲")
	devB, _, _ := s.Cfg.AddDevice("乙")
	da, _ := s.Cfg.DeviceByToken(devA)
	db, _ := s.Cfg.DeviceByToken(devB)
	long := strings.Repeat("长", 60)

	// 媒体库：JSON 改 video，表单改 music
	body, _ := json.Marshal(map[string]any{
		"name": "  新名字  ", "shareAll": false, "remote": false,
		"shareWith": []string{db.ID, da.ID, da.ID},
		"private":   []string{`a\b`, "a/b/", "", "../外面", "不存在"},
	})
	w := req(api, "POST", "/api/admin/libraries/video", loop, "", "k", string(body))
	if w.Code != 200 {
		t.Fatalf("JSON 修改失败: %d %s", w.Code, w.Body)
	}
	var res adminLibraryResult
	_ = json.Unmarshal(w.Body.Bytes(), &res)
	if !slices.Equal(res.Missing, []string{"外面", "不存在"}) { // ../ 被收回库内，成了库里的「外面」
		t.Fatalf("JSON 也要提醒找不到的私密子文件夹: %+v", res.Missing)
	}
	w = postForm(web, "/admin/library", url.Values{"action": {"save"}, "id": {"music"},
		"name": {"  新名字  "}, "dev": {db.ID, da.ID, da.ID},
		"private": {"a\\b\r\na/b/\n\n../外面\n不存在"}})
	if w.Code != http.StatusSeeOther || !strings.Contains(w.Header().Get("Location"), url.QueryEscape("不存在")) {
		t.Fatalf("表单修改失败或没提醒: %d %s", w.Code, w.Header().Get("Location"))
	}
	v, _ := s.Cfg.Library("video")
	m, _ := s.Cfg.Library("music")
	for _, c := range []config.LibraryConf{v, m} {
		if c.Name != "新名字" || c.ShareAll || c.Remote || !slices.Equal(c.Private, []string{"a/b", "外面", "不存在"}) ||
			!slices.Equal(c.ShareWith, slices.Sorted(slices.Values([]string{da.ID, db.ID}))) {
			t.Fatalf("两条路径结果不一致: %+v", c)
		}
	}
	ev := eventTexts(s)
	if strings.Count(ev, "的共享范围") != 2 || strings.Count(ev, "只在电脑可见的子文件夹") != 2 {
		t.Fatalf("两条路径都要写安全记录:\n%s", ev)
	}

	// 手机：JSON 改甲，表单改乙
	body, _ = json.Marshal(map[string]any{"name": long, "remote": false})
	if w := req(api, "POST", "/api/admin/devices/"+da.ID, loop, "", "k", string(body)); w.Code != 200 {
		t.Fatalf("JSON 改手机失败: %d %s", w.Code, w.Body)
	}
	postForm(web, "/admin/device", url.Values{"action": {"rename"}, "id": {db.ID}, "name": {long}})
	postForm(web, "/admin/device", url.Values{"action": {"remote"}, "id": {db.ID}, "on": {"0"}})
	for _, d := range s.Cfg.DeviceList() {
		if d.ID == da.ID || d.ID == db.ID {
			if len([]rune(d.Name)) != 40 || d.Remote {
				t.Fatalf("两条路径对名字和外网权限的处理应一致: %q remote=%v", d.Name, d.Remote)
			}
		}
	}
	if n := strings.Count(eventTexts(s), "从外网连接"); n != 2 {
		t.Fatalf("关掉外网权限两条路径都要记录，实际 %d 条", n)
	}
	// 空名字不改名
	postForm(web, "/admin/device", url.Values{"action": {"rename"}, "id": {db.ID}, "name": {"   "}})
	body, _ = json.Marshal(map[string]any{"name": "  "})
	req(api, "POST", "/api/admin/devices/"+da.ID, loop, "", "k", string(body))
	for _, d := range s.Cfg.DeviceList() {
		if (d.ID == da.ID || d.ID == db.ID) && d.Name == "" {
			t.Fatal("空名字不应覆盖原名")
		}
	}

	// 移除库：两条路径都写记录、都清掉播放进度
	if w := req(api, "DELETE", "/api/admin/libraries/video", loop, "", "k", ""); w.Code != 200 {
		t.Fatalf("JSON 移除失败: %d %s", w.Code, w.Body)
	}
	postForm(web, "/admin/library", url.Values{"action": {"remove"}, "id": {"music"}})
	if len(s.Cfg.LibraryList()) != 0 || strings.Count(eventTexts(s), "移除了媒体库") != 2 {
		t.Fatalf("两条路径都应移除并记录: %d\n%s", len(s.Cfg.LibraryList()), eventTexts(s))
	}
	if w := req(api, "DELETE", "/api/admin/libraries/video", loop, "", "k", ""); w.Code != http.StatusNotFound {
		t.Fatalf("移除不存在的库应 404: %d", w.Code)
	}
}

// 配置写不进去时：改动照样生效，但两边都明确告诉用户「重启后会丢」
func TestAdminSaveFailureIsReported(t *testing.T) {
	s, _ := secServer(t)
	s.LocalKey = "k"
	api := s.Handler(false)
	// 把 config.json 换成同名文件夹，写配置必然失败
	p := filepath.Join(filepath.Dir(s.Cfg.Path()), "config.json")
	_ = os.Remove(p)
	if err := os.MkdirAll(filepath.Join(p, "x"), 0o755); err != nil {
		t.Fatal(err)
	}
	w := req(api, "POST", "/api/admin/libraries/video", loop, "", "k", `{"name":"改了"}`)
	if w.Code != http.StatusInternalServerError || !strings.Contains(w.Body.String(), "重启后这项修改会丢失") {
		t.Fatalf("写盘失败应明确提示: %d %s", w.Code, w.Body)
	}
	if c, _ := s.Cfg.Library("video"); c.Name != "改了" {
		t.Fatal("这次运行里改动应已生效")
	}
	w = postForm(s.AdminHandler(), "/admin/remote", url.Values{"action": {"public"}, "on": {"1"}})
	if !strings.Contains(w.Header().Get("Location"), url.QueryEscape("重启后这项修改会丢失")) || !s.Cfg.Remote().AllowPublic {
		t.Fatalf("管理页也要提示: %s", w.Header().Get("Location"))
	}
}
