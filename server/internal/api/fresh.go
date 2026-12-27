package api

import (
	"encoding/json"
	"net/http"
	"slices"
	"strings"

	"remoteplayer/server/internal/fresh"
	"remoteplayer/server/internal/texts"
)

// 「新加的」：首页的媒体库卡片写新加了几个，点进去最上面一排是哪些。
// 打开过没有记在电脑上，手机上看过了电脑上也跟着消失。

// freshAll 一次给出几个库的（?roots=a,b，不写是全部看得到的）。没有新加的库不列。
// 客户端只要不是私密库的那几个。
func (s *Server) freshAll(w http.ResponseWriter, r *http.Request) {
	c := clientOf(r)
	var only []string
	if r.URL.Query().Has("roots") {
		only = strings.Split(r.URL.Query().Get("roots"), ",")
	}
	out := map[string][]fresh.Group{}
	for _, conf := range s.Cfg.LibraryList() {
		l, _, ok := s.Libs.Get(conf.ID)
		if !ok || l.Fresh == nil || !canSee(c, conf) || only != nil && !slices.Contains(only, conf.ID) {
			continue
		}
		if root, ok := l.Index.Folder(""); ok {
			if g := l.Fresh.Groups(root, func(rel string) bool { return hidden(c, conf, rel) }, false); len(g) > 0 {
				out[conf.ID] = g
			}
		}
	}
	writeJSON(w, map[string]any{"libs": out})
}

// freshIn 给出一个文件夹（?root=&path=）里的，直接放在这一层的几集分开列。
func (s *Server) freshIn(w http.ResponseWriter, r *http.Request) {
	l, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	c := clientOf(r)
	hide := func(rel string) bool { return hidden(c, conf, rel) }
	f, ok := l.Index.Folder(r.URL.Query().Get("path"))
	if !ok || hide(f.Path) {
		jsonErr(w, r, http.StatusNotFound, texts.T("folder_missing"))
		return
	}
	items := []fresh.Group{}
	if l.Fresh != nil {
		items = l.Fresh.Groups(f, hide, true)
	}
	writeJSON(w, map[string]any{"items": items})
}

// freshSeen 记下打开过一个文件；all 为 true 时把 path 这个文件夹里新加的都去掉，
// 同时给了 first（一张卡片的第一个文件）就只去掉那一张。
func (s *Server) freshSeen(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Root  string `json:"root"`
		Path  string `json:"path"`
		All   bool   `json:"all"`
		First string `json:"first"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 8<<10)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	l, conf, ok := s.libByID(w, r, req.Root)
	if !ok {
		return
	}
	c := clientOf(r)
	hide := func(rel string) bool { return hidden(c, conf, rel) }
	if req.All {
		f, ok := l.Index.Folder(req.Path)
		if !ok || hide(f.Path) {
			jsonErr(w, r, http.StatusNotFound, texts.T("folder_missing"))
			return
		}
		if l.Fresh != nil {
			l.Fresh.Clear(f, hide, req.First)
		}
	} else {
		f, ok := s.fileOf(w, r, l, conf, req.Path)
		if !ok {
			return
		}
		if root, ok := l.Index.Folder(""); ok && l.Fresh != nil {
			l.Fresh.Open(root, f.Path)
		}
	}
	writeJSON(w, map[string]bool{"ok": true})
}
