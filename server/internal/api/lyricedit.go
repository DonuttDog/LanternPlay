package api

import (
	"encoding/json"
	"errors"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/lrcedit"
	"remoteplayer/server/internal/texts"
)

var lyricEditMu sync.Mutex

type lyricEditReq struct {
	Root    string `json:"root"`    // 媒体库 ID
	Path    string `json:"path"`    // 歌曲相对路径
	TimeMs  int64  `json:"timeMs"`  // 手机端解析出的时间点（已扣除 [offset:]）
	OldText string `json:"oldText"` // 手机上看到的原文，用于确认没改错地方
	NewText string `json:"newText"`
}

// lyricEditLine 修改某首歌 .lrc 中一个时间点的歌词文字（手机端需在设置里开启才会调用）。
// 写入前把原文件备份到 cache/lyrics-backup，写入用“临时文件 + 改名”避免写坏。
func (s *Server) lyricEditLine(w http.ResponseWriter, r *http.Request) {
	if c := clientOf(r); !c.device.EditLyrics {
		jsonErr(w, r, http.StatusForbidden, texts.T("device_no_lyrics"))
		return
	}
	var req lyricEditReq
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&req); err != nil {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_request"))
		return
	}
	lib, conf, ok := s.libByID(w, r, req.Root)
	if !ok {
		return
	}
	f, ok := lib.Index.File(req.Path)
	if !ok || f.Lyrics == "" || !strings.EqualFold(filepath.Ext(f.Lyrics), ".lrc") || hidden(clientOf(r), conf, f.Path) {
		jsonErr(w, r, http.StatusNotFound, texts.T("song_no_lrc"))
		return
	}
	abs, err := lib.Index.Abs(f.Lyrics)
	if err != nil {
		jsonErr(w, r, http.StatusBadRequest, err)
		return
	}

	lyricEditMu.Lock()
	defer lyricEditMu.Unlock()
	orig, err := os.ReadFile(abs)
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, texts.T("lyrics_unreadable"))
		return
	}
	out, err := lrcedit.Edit(orig, req.TimeMs, req.OldText, req.NewText)
	if err != nil {
		code := http.StatusBadRequest
		if errors.Is(err, lrcedit.ErrNotFound) {
			code = http.StatusConflict
		}
		jsonErr(w, r, code, err)
		return
	}
	if err := backupLyric(s.Cfg.CacheDir, conf.ID+"/"+f.Lyrics, orig); err != nil {
		jsonErr(w, r, http.StatusInternalServerError, texts.T("lyrics_backup_failed", "Err", err))
		return
	}
	if err := writeAtomic(abs, out); err != nil {
		jsonErr(w, r, http.StatusInternalServerError, texts.T("lyrics_write_failed", "Err", err))
		return
	}
	writeJSON(w, map[string]any{"ok": true})
}

func backupLyric(cacheDir, rel string, b []byte) error {
	dir := filepath.Join(cacheDir, "lyrics-backup")
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	name := strings.NewReplacer("/", "_", "\\", "_").Replace(rel)
	name = strings.TrimSuffix(name, filepath.Ext(name)) + "." + time.Now().Format("20060102-150405") + filepath.Ext(rel)
	return os.WriteFile(filepath.Join(dir, name), b, 0o644)
}

func writeAtomic(path string, b []byte) error {
	tmp, err := os.CreateTemp(filepath.Dir(path), ".lrcedit-*")
	if err != nil {
		return err
	}
	name := tmp.Name()
	if _, err := tmp.Write(b); err != nil {
		tmp.Close()
		os.Remove(name)
		return err
	}
	if err := tmp.Close(); err != nil {
		os.Remove(name)
		return err
	}
	if err := os.Rename(name, path); err != nil {
		os.Remove(name)
		return err
	}
	return nil
}
