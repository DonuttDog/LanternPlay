package api

import (
	"encoding/json"
	"net/http"

	"remoteplayer/server/internal/texts"
)

// 跨设备进度同步：手机和电脑播放器在保存断点时上报，打开视频时取回较新的一条。
// 比较新旧用「距今多久」而不是各设备自己的时钟，避免手机和电脑时间不一致。

type progressDTO struct {
	Found    bool  `json:"found"`
	PosMs    int64 `json:"posMs"`
	DurMs    int64 `json:"durMs"`
	AgeMs    int64 `json:"ageMs"`
	Finished bool  `json:"finished"`
}

func (s *Server) progressGet(w http.ResponseWriter, r *http.Request) {
	if s.Progress == nil {
		writeJSON(w, progressDTO{})
		return
	}
	l, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, l, conf, r.URL.Query().Get("path"))
	if !ok {
		return
	}
	// 用索引里的路径做键：同一个文件换种写法（./a.mp4）也是同一条记录
	e, age, found := s.Progress.Get(conf.ID, f.Path)
	if !found {
		writeJSON(w, progressDTO{})
		return
	}
	writeJSON(w, progressDTO{Found: true, PosMs: e.PosMs, DurMs: e.DurMs, AgeMs: age, Finished: e.Finished})
}

type progressPut struct {
	Root     string `json:"root"`
	Path     string `json:"path"`
	PosMs    int64  `json:"posMs"`
	DurMs    int64  `json:"durMs"`
	AgeMs    int64  `json:"ageMs"`
	Finished bool   `json:"finished"` // posMs=0 时：看完了（true）还是清掉了（false，旧客户端也是 false）
}

func (s *Server) progressPost(w http.ResponseWriter, r *http.Request) {
	var req progressPut
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 8<<10)).Decode(&req); err != nil || req.Path == "" {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	l, conf, ok := s.libByID(w, r, req.Root)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, l, conf, req.Path)
	if !ok {
		return
	}
	accepted := false
	if s.Progress != nil {
		accepted = s.Progress.Put(conf.ID, f.Path, req.PosMs, req.DurMs, req.AgeMs, req.Finished)
	}
	// 断网时看的，连上后补传进度，这时也算打开过了
	if l.Fresh != nil && (req.PosMs > 0 || req.Finished) {
		if root, ok := l.Index.Folder(""); ok {
			l.Fresh.Open(root, f.Path)
		}
	}
	writeJSON(w, map[string]bool{"accepted": accepted})
}
