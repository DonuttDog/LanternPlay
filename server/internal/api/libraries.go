package api

import (
	"encoding/json"
	"errors"
	"net/http"
	"net/url"
	"slices"
	"strings"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/library"
	"remoteplayer/server/internal/texts"
)

// canSee：本机播放器看得到所有库；其他设备要在共享名单里，外网访问还要求这个库允许外网。
func canSee(c *client, conf config.LibraryConf) bool {
	if c.local {
		return true
	}
	if !conf.SharedWith(c.device.ID) {
		return false
	}
	// 从公网来：库要允许外网，设备也要有外网权限（info 不经过 auth，也要在这里挡住）
	return c.origin != guard.Public || (conf.Remote && c.device.Remote)
}

// hidden：仅本机可见的子文件夹，对其他设备来说就像不存在。
func hidden(c *client, conf config.LibraryConf, rel string) bool {
	return !c.local && conf.IsPrivate(rel)
}

// libOf 按 ?root=（库 ID）找到库并检查权限。失败时已写好响应。
func (s *Server) libOf(w http.ResponseWriter, r *http.Request) (*library.Lib, config.LibraryConf, bool) {
	return s.libByID(w, r, r.URL.Query().Get("root"))
}

func (s *Server) libByID(w http.ResponseWriter, r *http.Request, id string) (*library.Lib, config.LibraryConf, bool) {
	l, conf, ok := s.Libs.Get(id)
	if !ok || !canSee(clientOf(r), conf) {
		jsonErr(w, r, http.StatusNotFound, texts.T("library_not_visible"))
		return nil, conf, false
	}
	return l, conf, true
}

// fileOf 取库中已索引的文件，并排除仅本机可见的部分。给出 types 时还要求是其中一种类型。
func (s *Server) fileOf(w http.ResponseWriter, r *http.Request, l *library.Lib, conf config.LibraryConf, rel string, types ...string) (*index.File, bool) {
	f, ok := l.Index.File(rel)
	if !ok || hidden(clientOf(r), conf, f.Path) {
		jsonErr(w, r, http.StatusNotFound, texts.T("file_missing"))
		return nil, false
	}
	if len(types) > 0 && !slices.Contains(types, f.Type) {
		jsonErr(w, r, http.StatusBadRequest, texts.T("wrong_file_type"))
		return nil, false
	}
	return f, true
}

type libraryDTO struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	index.Counts
}

// visibleCounts：对其他设备隐藏仅本机可见的部分后的数量。
func visibleCounts(c *client, l *library.Lib, conf config.LibraryConf) index.Counts {
	n := l.Index.Counts()
	if c.local {
		return n
	}
	return n.Sub(l.Index.CountWhere(conf.IsPrivate))
}

func (s *Server) visibleLibraries(c *client) []libraryDTO {
	out := []libraryDTO{}
	for _, conf := range s.Cfg.LibraryList() {
		l, _, ok := s.Libs.Get(conf.ID)
		if !ok || !canSee(c, conf) {
			continue
		}
		out = append(out, libraryDTO{ID: conf.ID, Name: conf.Name, Counts: visibleCounts(c, l, conf)})
	}
	return out
}

func (s *Server) libraries(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, s.visibleLibraries(clientOf(r)))
}

// ---------- 管理（只给本机播放器） ----------

func (s *Server) localOnly(h http.HandlerFunc) http.HandlerFunc {
	return s.auth(func(w http.ResponseWriter, r *http.Request) {
		if !clientOf(r).local {
			jsonErr(w, r, http.StatusForbidden, texts.T("local_only"))
			return
		}
		h(w, r)
	})
}

type adminLibraryDTO struct {
	config.LibraryConf
	index.Counts
}

type adminDeviceDTO struct {
	ID         string `json:"id"`
	Name       string `json:"name"`
	LastSeen   int64  `json:"lastSeen"`
	LastIP     string `json:"lastIp"`
	Remote     bool   `json:"remote"`
	EditLyrics bool   `json:"editLyrics"`
}

func (s *Server) adminState(w http.ResponseWriter, r *http.Request) {
	libs := []adminLibraryDTO{}
	for _, conf := range s.Cfg.LibraryList() {
		d := adminLibraryDTO{LibraryConf: conf}
		if l, _, ok := s.Libs.Get(conf.ID); ok {
			d.Counts = l.Index.Counts()
		}
		libs = append(libs, d)
	}
	devs := []adminDeviceDTO{}
	for _, d := range s.Cfg.DeviceList() {
		devs = append(devs, adminDeviceDTO{d.ID, d.Name, d.LastSeen, d.LastIP, d.Remote, d.EditLyrics})
	}
	rc := s.Cfg.Remote()
	writeJSON(w, map[string]any{
		"libraries": libs, "devices": devs,
		"pairCode": s.Cfg.Code(), "allowPublic": rc.AllowPublic,
	})
}

func (s *Server) adminAddLibrary(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Name     string `json:"name"`
		Path     string `json:"path"`
		ShareAll *bool  `json:"shareAll"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	share := req.ShareAll != nil && *req.ShareAll // 新库默认不共享，在管理里勾选设备
	c, err := s.addLibrary(req.Name, req.Path, share)
	if err != nil {
		adminFail(w, r, err)
		return
	}
	writeJSON(w, c)
}

func (s *Server) adminUpdateLibrary(w http.ResponseWriter, r *http.Request) {
	var req libraryChange
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	c, missing, err := s.updateLibrary(r.PathValue("id"), req)
	if err != nil {
		adminFail(w, r, err)
		return
	}
	writeJSON(w, adminLibraryResult{LibraryConf: c, Missing: missing})
}

// adminMoveLibrary 改库的位置；新位置里对不上原来的文件时返回 409，用户确认后带 force 再来一次。
func (s *Server) adminMoveLibrary(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Path  string `json:"path"`
		Force bool   `json:"force"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 16<<10)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	c, err := s.moveLibrary(r.PathValue("id"), req.Path, req.Force)
	if err != nil {
		adminFail(w, r, err)
		return
	}
	writeJSON(w, c)
}

// adminLibraryResult 是修改后的库，外加没找到的私密子文件夹（界面提醒「拼错了没藏住」）
type adminLibraryResult struct {
	config.LibraryConf
	Missing []string `json:"missingPrivate,omitempty"`
}

// cleanPaths 整理私密子文件夹列表：反斜杠、多余的斜杠和 ./ 统一，去掉空行、重复和越界的。
func cleanPaths(in []string) []string {
	out := []string{}
	for _, p := range in {
		p, err := index.CleanRel(strings.TrimSpace(p))
		if err == nil && p != "" && !slices.Contains(out, p) {
			out = append(out, p)
		}
	}
	return out
}

func (s *Server) adminRemoveLibrary(w http.ResponseWriter, r *http.Request) {
	if _, err := s.removeLibrary(r.PathValue("id")); err != nil {
		adminFail(w, r, err)
		return
	}
	writeJSON(w, map[string]bool{"ok": true})
}

func (s *Server) adminUpdateDevice(w http.ResponseWriter, r *http.Request) {
	var req deviceChange
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	ok, err := s.updateDevice(r.PathValue("id"), req)
	if err != nil {
		jsonErr(w, r, http.StatusInternalServerError, saveFailed(err))
		return
	}
	if !ok {
		jsonErr(w, r, http.StatusNotFound, texts.T("device_not_found"))
		return
	}
	writeJSON(w, map[string]bool{"ok": true})
}

func (s *Server) adminRemoveDevice(w http.ResponseWriter, r *http.Request) {
	_, code, ok, err := s.revokeDevice(r.PathValue("id"))
	if err != nil {
		jsonErr(w, r, http.StatusInternalServerError, saveFailed(err))
		return
	}
	if !ok {
		jsonErr(w, r, http.StatusNotFound, texts.T("device_not_found"))
		return
	}
	writeJSON(w, map[string]any{"ok": true, "pairCode": code})
}

// revokeDevice 移除一台手机：令牌立即失效、从各库共享名单去掉，并更换配对码（防止它拿旧码重新配对）。
// 写盘失败时返回错误：这次运行里它已经失效，但重启后会回来。
func (s *Server) revokeDevice(id string) (name, code string, ok bool, err error) {
	for _, d := range s.Cfg.DeviceList() {
		if d.ID == id {
			name = d.Name
		}
	}
	if ok, err = s.Cfg.RemoveDevice(id); !ok {
		return "", "", false, nil
	}
	for _, l := range s.Cfg.LibraryList() {
		if slices.Contains(l.ShareWith, id) {
			_, _ = s.Cfg.UpdateLibrary(l.ID, func(c *config.LibraryConf) {
				c.ShareWith = slices.DeleteFunc(c.ShareWith, func(x string) bool { return x == id })
			})
		}
	}
	code = s.Cfg.RotateCode()
	if err != nil { // 写盘失败也要做完上面两步：不然它马上就能用旧配对码连回来
		s.Event(texts.T("ev_device_remove_failed", "Name", name, "Err", err))
		return name, code, true, err
	}
	s.Event(texts.T("ev_device_removed", "Name", name))
	return name, code, true, nil
}

// saveFailed 是「改了但没存上」的提示：这次运行里已生效，重启后会丢。
func saveFailed(err error) error {
	return texts.T("save_failed", "Err", err)
}

// adminSetLanguage 改托盘和网页的语言，播放器启动时和改语言时调。
func (s *Server) adminSetLanguage(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Language string `json:"language"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1024)).Decode(&req); err != nil || !texts.Valid(req.Language) {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	texts.SetUI(req.Language)
	if err := s.Cfg.SetLanguage(req.Language); err != nil {
		adminFail(w, r, err)
		return
	}
	writeJSON(w, map[string]bool{"ok": true})
}

func (s *Server) adminSetPublic(w http.ResponseWriter, r *http.Request) {
	var req struct {
		On bool `json:"on"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1024)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	if err := s.SetPublic(req.On); err != nil {
		adminFail(w, r, err)
		return
	}
	writeJSON(w, map[string]bool{"ok": true})
}

// LibrarySummary：本机看全部库（含路径）；局域网的状态页只列出共享给所有设备的库，且不显示路径。
func (s *Server) LibrarySummary(local bool) []adminLibraryDTO {
	out := []adminLibraryDTO{}
	for _, conf := range s.Cfg.LibraryList() {
		if !local && !conf.ShareAll {
			continue
		}
		d := adminLibraryDTO{LibraryConf: conf}
		if l, _, ok := s.Libs.Get(conf.ID); ok {
			d.Counts = l.Index.Counts()
		}
		if !local {
			d.Path = ""
		}
		out = append(out, d)
	}
	return out
}

// adminLibraryForm 处理管理页（/admin）里的媒体库表单。
func (s *Server) adminLibraryForm(w http.ResponseWriter, r *http.Request) {
	f := r.PostForm
	id := f.Get("id")
	var msg, ok error
	switch f.Get("action") {
	case "add":
		path := strings.Trim(strings.TrimSpace(f.Get("path")), `"`)
		c, err := s.addLibrary(f.Get("name"), path, false)
		if err != nil && !config.IsSaveError(err) {
			http.Redirect(w, r, "/admin?msg="+url.QueryEscape(texts.In(err, texts.UI()))+"&path="+url.QueryEscape(path)+"#libs", http.StatusSeeOther)
			return
		}
		if err != nil {
			msg = formMsg(err)
		}
		ok = texts.T("form_lib_added", "Name", c.Name)
	case "save":
		name, shareAll, remote := f.Get("name"), f.Get("shareAll") == "1", f.Get("remote") == "1"
		dev, private := f["dev"], strings.Split(f.Get("private"), "\n")
		if dev == nil {
			dev = []string{}
		}
		conf, missing, err := s.updateLibrary(id, libraryChange{Name: &name, ShareAll: &shareAll, ShareWith: &dev, Remote: &remote, Private: &private})
		if err != nil && !config.IsSaveError(err) {
			msg = formMsg(err)
			break
		}
		ok = texts.T("form_lib_saved", "Name", conf.Name)
		if err != nil {
			msg = formMsg(err)
		} else if len(missing) > 0 {
			// 隐藏路径写错不会报错，却会让人以为已经藏好了
			msg = texts.T("form_lib_missing", "Names", texts.List(missing))
		}
	case "move":
		conf, err := s.moveLibrary(id, f.Get("path"), f.Get("force") == "1")
		var ns notSameError
		if errors.As(err, &ns) {
			msg = texts.T("form_lib_not_moved", "Why", err)
			break
		}
		if err != nil && !config.IsSaveError(err) {
			msg = formMsg(err)
			break
		}
		ok = texts.T("form_lib_moved", "Name", conf.Name)
		if err != nil {
			msg = formMsg(err)
		}
	case "remove":
		conf, err := s.removeLibrary(id)
		if err != nil && !config.IsSaveError(err) {
			msg = formMsg(err)
			break
		}
		ok = texts.T("form_lib_removed", "Name", conf.Name)
		if err != nil {
			msg = formMsg(err)
		}
	}
	q := url.Values{}
	if msg != nil {
		q.Set("msg", texts.In(msg, texts.UI()))
	}
	if ok != nil {
		q.Set("ok", texts.In(ok, texts.UI()))
	}
	target := "/admin"
	if len(q) > 0 {
		target += "?" + q.Encode()
	}
	http.Redirect(w, r, target+"#libs", http.StatusSeeOther)
}
