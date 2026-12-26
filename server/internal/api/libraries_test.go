package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"testing"

	"remoteplayer/server/internal/config"
)

func req(h http.Handler, method, target, from, token, key, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, target, strings.NewReader(body))
	r.RemoteAddr = from
	if token != "" {
		r.Header.Set("Authorization", "Bearer "+token)
	}
	if key != "" {
		r.Header.Set("X-RP-Local", key)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

const loop = "127.0.0.1:5000"

func TestMigrationKeepsIDs(t *testing.T) {
	s, _ := secServer(t)
	libs := s.Cfg.LibraryList()
	if len(libs) != 2 || libs[0].ID != "video" || libs[1].ID != "music" || !libs[0].ShareAll || !libs[0].Remote {
		t.Fatalf("迁移结果不对: %+v", libs)
	}
}

func TestLibrarySharing(t *testing.T) {
	s, tok := secServer(t)
	s.LocalKey = "k"
	h := s.Handler(false)
	dir := t.TempDir()
	_ = os.MkdirAll(filepath.Join(dir, "动画", "秘密"), 0o755)
	_ = os.WriteFile(filepath.Join(dir, "动画", "a.mp4"), []byte("x"), 0o644)
	_ = os.WriteFile(filepath.Join(dir, "动画", "秘密", "b.mp4"), []byte("y"), 0o644)

	// 手机不能添加库
	body := `{"name":"动画","path":` + q(dir) + `,"shareAll":false}`
	if w := req(h, "POST", "/api/admin/libraries", lanIP, tok, "", body); w.Code != http.StatusForbidden {
		t.Fatalf("手机不应能管理库: %d", w.Code)
	}
	w := req(h, "POST", "/api/admin/libraries", loop, "", "k", body)
	if w.Code != 200 {
		t.Fatalf("本机添加库失败: %d %s", w.Code, w.Body)
	}
	var lib config.LibraryConf
	_ = json.Unmarshal(w.Body.Bytes(), &lib)
	l, _, _ := s.Libs.Get(lib.ID)
	if err := l.Index.Scan(); err != nil {
		t.Fatal(err)
	}
	list := "/api/list?v=2&root=" + lib.ID + "&path=" + url.QueryEscape("动画")
	// 未共享：手机看不到
	if w := req(h, "GET", list, lanIP, tok, "", ""); w.Code != http.StatusNotFound {
		t.Fatalf("未共享的库手机应 404: %d", w.Code)
	}
	if w := req(h, "GET", "/api/libraries", lanIP, tok, "", ""); strings.Contains(w.Body.String(), lib.ID) {
		t.Fatalf("库列表不应包含未共享的库: %s", w.Body)
	}
	if w := req(h, "GET", list, loop, "", "k", ""); w.Code != 200 {
		t.Fatalf("本机总能看到: %d", w.Code)
	}
	// 共享给这台手机，并把「秘密」设为仅本机
	devID := s.Cfg.DeviceList()[0].ID
	upd := `{"shareWith":["` + devID + `"],"private":["动画/秘密"],"remote":false}`
	if w := req(h, "POST", "/api/admin/libraries/"+lib.ID, loop, "", "k", upd); w.Code != 200 {
		t.Fatalf("更新库失败: %d %s", w.Code, w.Body)
	}
	w = req(h, "GET", list, lanIP, tok, "", "")
	if w.Code != 200 || strings.Contains(w.Body.String(), "秘密") || !strings.Contains(w.Body.String(), "a.mp4") {
		t.Fatalf("共享后应可见且隐藏私密文件夹: %d %s", w.Code, w.Body)
	}
	secret := "/api/stream?root=" + lib.ID + "&path=" + url.QueryEscape("动画/秘密/b.mp4")
	if w := req(h, "GET", secret, lanIP, tok, "", ""); w.Code != http.StatusNotFound {
		t.Fatalf("私密文件手机应 404: %d", w.Code)
	}
	if w := req(h, "GET", "/api/search?v=2&root="+lib.ID+"&q=b", lanIP, tok, "", ""); strings.Contains(w.Body.String(), "b.mp4") {
		t.Fatalf("搜索不应找到私密文件: %s", w.Body)
	}
	if w := req(h, "GET", secret, loop, "", "k", ""); w.Code != 200 {
		t.Fatalf("本机可以播放私密文件: %d", w.Code)
	}
	// 库列表里的数量扣除私密部分
	w = req(h, "GET", "/api/libraries", lanIP, tok, "", "")
	var libs []libraryDTO
	_ = json.Unmarshal(w.Body.Bytes(), &libs)
	for _, x := range libs {
		if x.ID == lib.ID && x.Videos != 1 {
			t.Fatalf("可见文件数应为 1: %+v", x)
		}
	}
	// 视频没有歌曲封面
	if w := req(h, "GET", "/api/cover?root="+lib.ID+"&path="+url.QueryEscape("动画/a.mp4"), lanIP, tok, "", ""); w.Code != http.StatusBadRequest {
		t.Fatalf("类型不符应 400: %d", w.Code)
	}
	// 不存在的库
	if w := req(h, "GET", "/api/list?v=2&root=nope", lanIP, tok, "", ""); w.Code != http.StatusNotFound {
		t.Fatalf("不存在的库应 404: %d", w.Code)
	}
	// 移除
	if w := req(h, "DELETE", "/api/admin/libraries/"+lib.ID, lanIP, tok, "", ""); w.Code != http.StatusForbidden {
		t.Fatalf("手机不能移除库: %d", w.Code)
	}
	if w := req(h, "DELETE", "/api/admin/libraries/"+lib.ID, loop, "", "k", ""); w.Code != 200 {
		t.Fatalf("移除失败: %d", w.Code)
	}
	if _, err := os.Stat(filepath.Join(dir, "动画", "a.mp4")); err != nil {
		t.Fatal("移除库不能删除文件")
	}
	if w := req(h, "GET", list, loop, "", "k", ""); w.Code != http.StatusNotFound {
		t.Fatalf("移除后应 404: %d", w.Code)
	}
}

func TestRemoteFlagHidesFromPublic(t *testing.T) {
	s, tok := secServer(t)
	_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = true })
	for _, d := range s.Cfg.DeviceList() {
		s.Cfg.UpdateDevice(d.ID, func(x *config.Device) { x.Remote = true })
	}
	h := s.Handler(true)
	if w := req(h, "GET", "/api/list?v=2&root=video", pubIP, tok, "", ""); w.Code != 200 {
		t.Fatalf("允许外网的库应可访问: %d %s", w.Code, w.Body)
	}
	_, _ = s.Cfg.UpdateLibrary("video", func(l *config.LibraryConf) { l.Remote = false })
	if w := req(h, "GET", "/api/list?v=2&root=video", pubIP, tok, "", ""); w.Code != http.StatusNotFound {
		t.Fatalf("禁止外网的库从外网应 404: %d", w.Code)
	}
	if w := req(s.Handler(false), "GET", "/api/list?v=2&root=video", lanIP, tok, "", ""); w.Code != 200 {
		t.Fatalf("局域网仍可访问: %d", w.Code)
	}
}

func TestAddLibraryValidation(t *testing.T) {
	s, _ := secServer(t)
	s.LocalKey = "k"
	h := s.Handler(false)
	for _, body := range []string{
		`{"path":"relative"}`,
		`{"path":"C:\\"}`,
		`{"path":` + q(filepath.Join(t.TempDir(), "missing")) + `}`,
	} {
		if w := req(h, "POST", "/api/admin/libraries", loop, "", "k", body); w.Code != http.StatusBadRequest {
			t.Fatalf("%s 应被拒绝: %d", body, w.Code)
		}
	}
}

// 库里的目录联接（junction）指向库外时不能被索引，否则可以借它读到库外的文件。
func TestJunctionNotFollowed(t *testing.T) {
	if runtime.GOOS != "windows" {
		t.Skip("windows only")
	}
	s, tok := secServer(t)
	outside := t.TempDir()
	_ = os.WriteFile(filepath.Join(outside, "leak.mp4"), []byte("x"), 0o644)
	vl, _, _ := s.Libs.Get("video")
	if out, err := exec.Command("cmd", "/c", "mklink", "/J", filepath.Join(vl.Index.Root, "j"), outside).CombinedOutput(); err != nil {
		t.Skipf("无法创建 junction: %v %s", err, out)
	}
	_ = vl.Index.Scan()
	if _, ok := vl.Index.File("j/leak.mp4"); ok {
		t.Fatal("junction 内的文件不应被索引")
	}
	if w := req(s.Handler(false), "GET", "/api/stream?root=video&path=j/leak.mp4", lanIP, tok, "", ""); w.Code != http.StatusNotFound {
		t.Fatalf("应 404: %d", w.Code)
	}
}

func TestAdminPageRendersLibraries(t *testing.T) {
	s, _ := secServer(t)
	r := httptest.NewRequest("GET", "/admin", nil)
	r.RemoteAddr = loop
	r.Host = "127.0.0.1:8686"
	w := httptest.NewRecorder()
	s.AdminHandler().ServeHTTP(w, r)
	if w.Code != 200 || !strings.Contains(w.Body.String(), "添加文件夹") || !strings.Contains(w.Body.String(), `name="path"`) {
		t.Fatalf("管理页渲染失败: %d %s", w.Code, w.Body.String()[:min(500, w.Body.Len())])
	}
	if strings.Contains(w.Body.String(), "ZgotmplZ") {
		t.Fatal("模板输出被转义")
	}
}

// 一个文件夹里什么都有：按类型标出来；仅本机可见的文件夹里的东西对手机不存在；旧手机得到更新提示。
func TestMixedLibrary(t *testing.T) {
	s, tok := secServer(t)
	s.LocalKey = "k"
	h := s.Handler(false)
	dir := t.TempDir()
	_ = os.MkdirAll(filepath.Join(dir, "秘密"), 0o755)
	for _, n := range []string{"a.mp4", "b.mp3", "B.JPG", "cover.jpg", "图10.jpg", "图2.PNG", "秘密/s.jpg"} {
		_ = os.WriteFile(filepath.Join(dir, filepath.FromSlash(n)), []byte("x"), 0o644)
	}
	w := req(h, "POST", "/api/admin/libraries", loop, "", "k", `{"name":"混合","path":`+q(dir)+`,"shareAll":true}`)
	var lib config.LibraryConf
	if _ = json.Unmarshal(w.Body.Bytes(), &lib); w.Code != 200 {
		t.Fatalf("添加失败: %s", w.Body)
	}
	req(h, "POST", "/api/admin/libraries/"+lib.ID, loop, "", "k", `{"private":["秘密"]}`)
	l, _, _ := s.Libs.Get(lib.ID)
	if err := l.Index.Scan(); err != nil {
		t.Fatal(err)
	}
	var list struct{ Items []struct{ Name, Type string } }
	_ = json.Unmarshal(req(h, "GET", "/api/list?v=2&root="+lib.ID, lanIP, tok, "", "").Body.Bytes(), &list)
	got := ""
	for _, x := range list.Items {
		got += x.Name + ":" + x.Type + " "
	}
	if got != "a.mp4:video b.mp3:audio 图2.PNG:image 图10.jpg:image " {
		t.Fatalf("混合列表不对（封面图不应列出）: %s", got)
	}
	for _, api := range []string{"stream", "thumb", "image"} {
		if w := req(h, "GET", "/api/"+api+"?root="+lib.ID+"&path="+url.QueryEscape("秘密/s.jpg"), lanIP, tok, "", ""); w.Code != http.StatusNotFound {
			t.Fatalf("手机不应能通过 %s 取到隐藏的图片: %d", api, w.Code)
		}
	}
	if w := req(h, "GET", "/api/search?v=2&root="+lib.ID+"&q=s.jpg", lanIP, tok, "", ""); strings.Contains(w.Body.String(), "s.jpg") {
		t.Fatalf("搜索不应出现隐藏的图片: %s", w.Body)
	}
	if w := req(h, "GET", "/api/libraries", lanIP, tok, "", ""); !strings.Contains(w.Body.String(), `"videos":1,"songs":1,"images":2`) {
		t.Fatalf("数量应排除隐藏的和封面: %s", w.Body)
	}
	if w := req(h, "GET", "/api/stream?root="+lib.ID+"&path="+url.QueryEscape("图10.jpg"), lanIP, tok, "", ""); w.Code != 200 || w.Header().Get("Content-Type") != "image/jpeg" {
		t.Fatalf("取图失败: %d %v", w.Code, w.Header())
	}
	if w := req(h, "GET", "/api/list?root="+lib.ID, lanIP, tok, "", ""); w.Code != http.StatusUpgradeRequired || !strings.Contains(w.Body.String(), "更新") {
		t.Fatalf("旧手机应得到更新提示: %d %s", w.Code, w.Body)
	}
}
