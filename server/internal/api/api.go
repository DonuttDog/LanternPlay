// Package api 提供手机端使用的 HTTP 接口。
package api

import (
	"compress/gzip"
	"encoding/json"
	"errors"
	"io"
	"mime"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/library"
	"remoteplayer/server/internal/media"
	"remoteplayer/server/internal/progress"
	"remoteplayer/server/internal/remote"
	"remoteplayer/server/internal/subshift"
	"remoteplayer/server/internal/textenc"
	"remoteplayer/server/internal/texts"
)

// APIVersion 是接口版本。2（0.8 起）：文件自带类型，库不分类型。
const APIVersion = 2

type Server struct {
	Cfg        *config.Config
	Libs       *library.Registry
	Transcoder *media.Transcoder
	Name       string
	Version    string
	AppDir     string // 存放 RemotePlayer-x.y.z.apk 的目录，供手机自更新
	Limiter    *guard.Limiter
	Remote     *remote.Manager
	CertFP     string          // HTTPS 证书指纹，手机配对后固定信任它
	LocalKey   string          // 本机桌面播放器的密钥（每次启动随机，写入 local.key）
	Progress   *progress.Store // 跨设备播放进度；nil 时不同步
	Tailnet    *Tailnet        // 内置组网；nil 时没有这个功能
	Active     func()          // 手机在看、在听或在下载时一直调，用来不让电脑睡着；可以为 nil

	failMu    sync.Mutex
	fails     int
	lockUntil time.Time
	events    eventLog
	tcMu      sync.Mutex
	tcActive  int
	apkSum    apkSum
}

// Handler 返回 API 处理器。secure 表示挂在 HTTPS 端口上（只有它对公网开放）。
func (s *Server) Handler(secure bool) http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/info", s.info)
	mux.HandleFunc("POST /api/pair", s.pair)
	mux.HandleFunc("GET /api/list", s.auth(s.list))
	mux.HandleFunc("GET /api/search", s.auth(s.search))
	mux.HandleFunc("GET /api/under", s.auth(s.under))
	mux.HandleFunc("GET /api/shuffle", s.auth(s.shuffled))
	mux.HandleFunc("GET /api/stream", s.auth(s.stream))
	mux.HandleFunc("GET /api/file", s.auth(s.sidecar))
	mux.HandleFunc("GET /api/lyrics", s.auth(s.lyrics))
	mux.HandleFunc("POST /api/lyrics/line", s.auth(s.lyricEditLine))
	mux.HandleFunc("GET /api/thumb", s.auth(s.thumb))
	mux.HandleFunc("GET /api/image", s.auth(s.image))
	mux.HandleFunc("GET /api/storyboard", s.auth(s.storyboard))
	mux.HandleFunc("GET /api/storyboard/img", s.auth(s.storyboardImg))
	mux.HandleFunc("GET /api/cover", s.auth(s.cover))
	mux.HandleFunc("GET /api/probe", s.auth(s.probe))
	mux.HandleFunc("GET /api/transcode", s.auth(s.transcode))
	mux.HandleFunc("GET /api/app/latest", s.auth(s.appLatest))
	mux.HandleFunc("GET /api/app/apk", s.auth(s.appDownload))
	mux.HandleFunc("GET /api/app/patch", s.auth(s.appPatch))
	mux.HandleFunc("GET /api/remote", s.auth(s.remoteInfo))
	mux.HandleFunc("GET /api/local/path", s.auth(s.localPath))
	mux.HandleFunc("GET /api/libraries", s.auth(s.libraries))
	mux.HandleFunc("GET /api/fresh", s.auth(s.freshAll))
	mux.HandleFunc("GET /api/fresh/in", s.auth(s.freshIn))
	mux.HandleFunc("POST /api/fresh/seen", s.auth(s.freshSeen))
	mux.HandleFunc("GET /api/progress", s.auth(s.progressGet))
	mux.HandleFunc("POST /api/progress", s.auth(s.progressPost))
	// 媒体库、设备管理：只有本机播放器能调用
	mux.HandleFunc("GET /api/admin/state", s.localOnly(s.adminState))
	mux.HandleFunc("POST /api/admin/libraries", s.localOnly(s.adminAddLibrary))
	mux.HandleFunc("POST /api/admin/libraries/{id}", s.localOnly(s.adminUpdateLibrary))
	mux.HandleFunc("POST /api/admin/libraries/{id}/path", s.localOnly(s.adminMoveLibrary))
	mux.HandleFunc("DELETE /api/admin/libraries/{id}", s.localOnly(s.adminRemoveLibrary))
	mux.HandleFunc("POST /api/admin/devices/{id}", s.localOnly(s.adminUpdateDevice))
	mux.HandleFunc("DELETE /api/admin/devices/{id}", s.localOnly(s.adminRemoveDevice))
	mux.HandleFunc("POST /api/admin/public", s.localOnly(s.adminSetPublic))
	mux.HandleFunc("POST /api/admin/language", s.localOnly(s.adminSetLanguage))
	mux.HandleFunc("GET /api/admin/tailnet", s.localOnly(s.tailnetState))
	mux.HandleFunc("POST /api/admin/tailnet", s.localOnly(s.tailnetAction))
	return withLog(s.gate(secure, mux))
}

// ---------- 鉴权与配对 ----------

func (s *Server) info(w http.ResponseWriter, r *http.Request) {
	c := clientOf(r)
	paired := false
	if s.isLocalClient(c, r) {
		paired, c.local, c.device = true, true, LocalDevice
	} else if t := tokenOf(r); t != "" {
		var d config.Device
		if d, paired = s.Cfg.DeviceByToken(t); !paired {
			s.authFail(c, "ev_blocked_token", t)
		} else {
			c.device = d
		}
	}
	if !paired && (c.origin == guard.Public || !s.TrustedHost(r.Host)) {
		// 未配对的外网请求、用陌生域名来的请求（可能是恶意网页）只告诉对方“这是留灯”，不透露电脑名和媒体库规模
		writeJSON(w, map[string]any{"app": "RemotePlayer", "api": APIVersion, "paired": false})
		return
	}
	out := map[string]any{
		"app": "RemotePlayer", "name": s.Name, "version": s.Version, "api": APIVersion,
		"paired":      paired,
		"transcoding": s.Transcoder.FFmpeg != "",
	}
	if paired {
		out["roots"] = s.visibleLibraries(c)
		// 只是没共享给它的库不在 roots 里，也不在这里：手机靠这个分清「移除了」和「暂时看不到」
		out["removed"] = s.Cfg.RemovedLibraries()
		// 0.7 的手机读 libraries：给它看一条提示，它仍能从这台电脑下载新版
		out["libraries"] = []map[string]string{{"id": "update-needed", "name": "请更新手机上的 App", "kind": "video"}} // 不翻：0.7 的手机只有中文
	}
	writeJSON(w, out)
}

type codeResult int

const (
	codeOK codeResult = iota
	codeWrong
	codeLocked
)

// checkCode 核对配对码；连错 5 次锁 1 分钟。查锁、核对、计数在同一把锁里做完，
// 同时发来的一大批请求也只有 5 次机会。
func (s *Server) checkCode(code string) codeResult {
	s.failMu.Lock()
	defer s.failMu.Unlock()
	if time.Now().Before(s.lockUntil) {
		return codeLocked
	}
	if code == s.Cfg.Code() {
		s.fails = 0
		return codeOK
	}
	if s.fails++; s.fails >= 5 {
		s.fails = 0
		s.lockUntil = time.Now().Add(time.Minute)
	}
	return codeWrong
}

func (s *Server) pair(w http.ResponseWriter, r *http.Request) {
	c := clientOf(r)
	if c.origin != guard.Local && c.origin != guard.LAN {
		jsonErr(w, r, http.StatusForbidden, texts.T("pair_lan_only"))
		return
	}
	// 网页不能配对：App 不会带 Origin，浏览器发 POST 一定会带。不算输错次数，免得随便一个网页就能让配对锁住
	if r.Header.Get("Origin") != "" || !s.TrustedHost(r.Host) {
		jsonErr(w, r, http.StatusForbidden, texts.T("pair_use_ip"))
		return
	}
	var req struct {
		Code string `json:"code"`
		Name string `json:"name"`
	}
	_ = json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&req)
	switch s.checkCode(strings.TrimSpace(req.Code)) {
	case codeLocked:
		jsonErr(w, r, http.StatusTooManyRequests, texts.T("pair_locked"))
		return
	case codeWrong:
		s.authFail(c, "ev_blocked_code", "")
		jsonErr(w, r, http.StatusForbidden, texts.T("pair_wrong_code"))
		return
	}
	t, d, err := s.Cfg.AddDevice(strings.TrimSpace(req.Name))
	if err != nil {
		jsonErr(w, r, 500, err)
		return
	}
	s.Event(texts.T("ev_paired", "Name", d.Name, "IP", c.ip))
	// httpsPort：手机在局域网里先用 HTTPS 核对证书再发令牌，得知道端口（改过端口的电脑，刚配对时还没法从 /api/remote/info 拿到）
	writeJSON(w, map[string]any{"token": t, "name": s.Name, "fingerprint": s.CertFP, "httpsPort": s.Cfg.Remote().RemotePort})
}

// ---------- 浏览 ----------

type folderDTO struct {
	Name    string `json:"name"`
	Path    string `json:"path"`
	ModTime int64  `json:"mtime"`
	Added   int64  `json:"added,omitempty"` // 放进电脑的时间，见 index.File.Added
	index.Counts
	HasCover bool   `json:"hasCover"`
	Preview  string `json:"preview,omitempty"` // 没有封面时，拿这个视频或图片的缩略图当文件夹的图
}

// previewOf 是文件夹里排在最前的视频或图片；自己没有就往子文件夹里找，只看前几个、最多三层，
// 不为一张小图把整个库翻一遍。对这个客户端隐藏的私密子文件夹不找。
func previewOf(f *index.Folder, c *client, conf config.LibraryConf, depth int) string {
	for _, x := range f.Files {
		if x.Type == index.Video || x.Type == index.Image {
			return x.Path
		}
	}
	if depth == 0 {
		return ""
	}
	for i, sub := range f.Folders {
		if i == 4 {
			break
		}
		if hidden(c, conf, sub.Path) {
			continue
		}
		if p := previewOf(sub, c, conf, depth-1); p != "" {
			return p
		}
	}
	return ""
}

// toFolderDTO 的数量不算对这个客户端隐藏的私密子文件夹。
func toFolderDTO(l *library.Lib, f *index.Folder, c *client, conf config.LibraryConf) folderDTO {
	n := f.Counts()
	for _, sub := range f.Folders {
		if hidden(c, conf, sub.Path) {
			n.Folders--
		}
	}
	d := folderDTO{Name: f.Name, Path: f.Path, ModTime: f.ModTime, Added: f.Added, Counts: n, HasCover: l.Covers.HasCover(f.Path)}
	if !d.HasCover {
		d.Preview = previewOf(f, c, conf, 2)
	}
	return d
}

// outdated 拦下用旧接口的客户端（0.7 及以前），并告诉用户要更新。
func outdated(w http.ResponseWriter, r *http.Request) bool {
	if r.URL.Query().Get("v") == strconv.Itoa(APIVersion) {
		return false
	}
	jsonErr(w, r, http.StatusUpgradeRequired, texts.T("phone_app_outdated"))
	return true
}

func (s *Server) list(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	if outdated(w, r) {
		return
	}
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	c := clientOf(r)
	f, ok := lib.Index.Folder(q.Get("path"))
	if !ok || hidden(c, conf, f.Path) {
		jsonErr(w, r, http.StatusNotFound, texts.T("folder_missing"))
		return
	}
	folders := make([]folderDTO, 0, len(f.Folders))
	for _, d := range f.Folders {
		if !hidden(c, conf, d.Path) {
			folders = append(folders, toFolderDTO(lib, d, c, conf))
		}
	}
	items := listed(r, f.Files)
	sortItems(folders, items, q.Get("sort"), q.Get("order") == "desc")
	parent := ""
	if i := strings.LastIndex(f.Path, "/"); i >= 0 {
		parent = f.Path[:i]
	}
	writeList(w, r, map[string]any{
		"root": conf.ID, "path": f.Path, "name": listName(conf, f), "parent": parent, "folders": folders, "items": items,
		"below": belowOf(f, c, conf),
	})
}

// listed 去掉这个客户端不认识的文件。0.15 及以前的手机和电脑播放器会把小说当成视频，所以只列给说了 books=1 的。
// 0.16 的手机把小说都当成 TXT，EPUB 和 DOCX 再要多说一个 ebooks=1。
// 返回的不会是 nil：会输出成 null，播放器读不了。
func listed(r *http.Request, files []*index.File) []*index.File {
	q := r.URL.Query()
	books, ebooks := q.Get("books") == "1", q.Get("ebooks") == "1"
	out := make([]*index.File, 0, len(files))
	for _, f := range files {
		if f.Type != index.Book || books && (ebooks || strings.EqualFold(filepath.Ext(f.Name), ".txt")) {
			out = append(out, f)
		}
	}
	return out
}

func sortItems(folders []folderDTO, files []*index.File, by string, desc bool) {
	lessF := func(a, b folderDTO) bool { return index.NaturalLess(a.Name, b.Name) }
	less := func(a, b *index.File) bool { return index.NaturalLess(a.Name, b.Name) }
	switch by {
	case "mtime":
		lessF = func(a, b folderDTO) bool { return a.ModTime < b.ModTime }
		less = func(a, b *index.File) bool { return a.ModTime < b.ModTime }
	case "size":
		less = func(a, b *index.File) bool { return a.Size < b.Size }
	}
	sort.SliceStable(folders, func(i, j int) bool {
		if desc {
			return lessF(folders[j], folders[i])
		}
		return lessF(folders[i], folders[j])
	})
	sort.SliceStable(files, func(i, j int) bool {
		if desc {
			return less(files[j], files[i])
		}
		return less(files[i], files[j])
	})
}

func (s *Server) search(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	if outdated(w, r) {
		return
	}
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	c := clientOf(r)
	folders, files := lib.Index.Search(q.Get("q"), q.Get("path"), 300, func(rel string) bool { return hidden(c, conf, rel) })
	fd := []folderDTO{}
	for _, d := range folders {
		fd = append(fd, toFolderDTO(lib, d, c, conf))
	}
	items := append([]*index.File{}, listed(r, files)...)
	writeList(w, r, map[string]any{"root": conf.ID, "folders": fd, "items": items})
}

// ---------- 文件 ----------

var contentTypes = map[string]string{
	".mkv": "video/x-matroska", ".mp4": "video/mp4", ".m4v": "video/mp4", ".mov": "video/quicktime",
	".webm": "video/webm", ".avi": "video/x-msvideo", ".wmv": "video/x-ms-wmv", ".flv": "video/x-flv",
	".ts": "video/mp2t", ".m2ts": "video/mp2t", ".mpg": "video/mpeg", ".mpeg": "video/mpeg", ".3gp": "video/3gpp",
	".mp3": "audio/mpeg", ".flac": "audio/flac", ".wav": "audio/wav", ".m4a": "audio/mp4", ".aac": "audio/aac",
	".ogg": "audio/ogg", ".oga": "audio/ogg", ".opus": "audio/ogg", ".ape": "audio/x-ape", ".wma": "audio/x-ms-wma",
	".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".jfif": "image/jpeg", ".png": "image/png", ".gif": "image/gif", ".webp": "image/webp",
	".bmp": "image/bmp", ".heic": "image/heic", ".heif": "image/heif", ".avif": "image/avif", ".tif": "image/tiff", ".tiff": "image/tiff",
	// 编码由手机自己认，这里不能写 charset
	".txt":  "text/plain",
	".epub": "application/epub+zip", ".docx": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
	".srt": "application/x-subrip", ".vtt": "text/vtt", ".ass": "text/x-ssa", ".ssa": "text/x-ssa",
}

func serveFile(w http.ResponseWriter, r *http.Request, abs string) {
	fh, err := os.Open(abs)
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, texts.T("file_missing"))
		return
	}
	defer fh.Close()
	st, err := fh.Stat()
	if err != nil || st.IsDir() {
		jsonErr(w, r, http.StatusNotFound, texts.T("file_missing"))
		return
	}
	ext := strings.ToLower(filepath.Ext(abs))
	ct := contentTypes[ext]
	if ct == "" {
		ct = mime.TypeByExtension(ext)
	}
	if ct != "" {
		w.Header().Set("Content-Type", ct)
	}
	http.ServeContent(w, r, "", st.ModTime(), fh)
}

func (s *Server) stream(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"))
	if !ok {
		return
	}
	abs, _ := lib.Index.Abs(f.Path)
	serveFile(w, r, abs)
}

// localPath 只给本机桌面播放器：返回已索引文件的绝对路径，让它直接交给 mpv 播放。
func (s *Server) localPath(w http.ResponseWriter, r *http.Request) {
	if !clientOf(r).local {
		jsonErr(w, r, http.StatusForbidden, texts.T("player_only"))
		return
	}
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"))
	if !ok {
		return
	}
	abs, err := lib.Index.Abs(f.Path)
	if err != nil {
		jsonErr(w, r, http.StatusForbidden, err)
		return
	}
	writeJSON(w, map[string]string{"path": abs})
}

// sidecar 提供字幕等附属文件；文本统一转为 UTF-8。字幕可带 offset（毫秒）整体平移时间戳。
func (s *Server) sidecar(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	rel, ok := lib.Index.Sidecar(r.URL.Query().Get("path"))
	if !ok || hidden(clientOf(r), conf, rel) {
		jsonErr(w, r, http.StatusForbidden, texts.T("file_not_allowed"))
		return
	}
	abs, err := lib.Index.Abs(rel)
	if err != nil {
		jsonErr(w, r, http.StatusBadRequest, err)
		return
	}
	b, err := os.ReadFile(abs)
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, texts.T("file_missing"))
		return
	}
	ext := strings.ToLower(filepath.Ext(abs))
	text := textenc.ToUTF8(b)
	if o := r.URL.Query().Get("offset"); o != "" && index.SubExts[ext] {
		off, err := strconv.ParseInt(o, 10, 64)
		if err != nil {
			jsonErr(w, r, http.StatusBadRequest, texts.T("bad_offset"))
			return
		}
		text = subshift.Shift(text, ext, off)
	}
	ct := contentTypes[ext]
	if ct == "" {
		ct = "text/plain"
	}
	w.Header().Set("Content-Type", ct+"; charset=utf-8")
	_, _ = w.Write(text)
}

func (s *Server) lyrics(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := lib.Index.File(r.URL.Query().Get("path"))
	if !ok || f.Lyrics == "" || hidden(clientOf(r), conf, f.Path) {
		jsonErr(w, r, http.StatusNotFound, texts.T("no_lyrics"))
		return
	}
	abs, _ := lib.Index.Abs(f.Lyrics)
	b, err := os.ReadFile(abs)
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, texts.T("no_lyrics"))
		return
	}
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	_, _ = w.Write(textenc.ToUTF8(b))
}

// thumb 返回视频或图片的缩略图。
func (s *Server) thumb(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"), index.Video, index.Image)
	if !ok {
		return
	}
	get := func(f *index.File) (string, error) { return lib.Thumbs.Get(r.Context(), f) }
	if f.Type == index.Image {
		get = func(f *index.File) (string, error) { return lib.Images.Thumb(r.Context(), f) }
	} else if at, err := strconv.Atoi(r.URL.Query().Get("at")); err == nil && at >= 0 { // 首页的大图：看到的那一刻
		get = func(f *index.File) (string, error) { return lib.Thumbs.Still(f, at) }
	}
	p, err := get(f)
	if errors.Is(err, media.ErrGone) { // 手机已经滑走，没有人在等回答
		return
	}
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, err)
		return
	}
	w.Header().Set("Cache-Control", "private, max-age=604800")
	http.ServeFile(w, r, p)
}

// directImage 是各版本安卓都能直接显示的图片格式（和手机 App 里 MediaRepo 的 NATIVE_IMAGE 一致）
var directImage = map[string]bool{".jpg": true, ".jpeg": true, ".jfif": true, ".png": true, ".gif": true, ".webp": true, ".bmp": true}

// image 把图片转成各设备都能显示的 JPEG（最长边 4096），给不能直接解码的格式用；带 w 时给压小的。
func (s *Server) image(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"), index.Image)
	if !ok {
		return
	}
	// w：手机不在家时先要一张压小的，够铺满屏幕；放大时再来取原图
	if q := r.URL.Query().Get("w"); q != "" {
		width, _ := strconv.Atoi(q)
		if !slices.Contains(media.ViewWidths, width) {
			jsonErr(w, r, http.StatusBadRequest, texts.T("bad_width"))
			return
		}
		direct := directImage[strings.ToLower(filepath.Ext(f.Path))]
		p, err := lib.Images.View(r.Context(), f, width, !direct)
		if errors.Is(err, media.ErrGone) {
			return
		}
		if err == nil && p != "" {
			w.Header().Set("Cache-Control", "private, max-age=604800")
			http.ServeFile(w, r, p)
			return
		}
		// 压不了，或者压了省不了多少：手机本来就认得的给原图，其余照旧转成 JPEG
		if direct {
			abs, _ := lib.Index.Abs(f.Path)
			serveFile(w, r, abs)
			return
		}
	}
	p, err := lib.Images.Full(r.Context(), f)
	if errors.Is(err, media.ErrGone) {
		return
	}
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, err)
		return
	}
	w.Header().Set("Cache-Control", "private, max-age=604800")
	http.ServeFile(w, r, p)
}

// storyboard 返回进度预览图描述；还没生成则排队并返回 202，手机稍后再请求。
func (s *Server) storyboard(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"), index.Video)
	if !ok {
		return
	}
	info, err := lib.Boards.Get(f)
	switch {
	case err == media.ErrPending:
		w.Header().Set("Content-Type", "application/json; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Retry-After", "3")
		w.WriteHeader(http.StatusAccepted)
		_ = json.NewEncoder(w).Encode(map[string]string{"status": "pending"})
	case err != nil:
		jsonErr(w, r, http.StatusNotFound, err)
	default:
		writeJSON(w, info)
	}
}

func (s *Server) storyboardImg(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, q.Get("path"), index.Video)
	if !ok {
		return
	}
	i, err := strconv.Atoi(q.Get("i"))
	if err != nil || i < 0 || i >= media.SBMaxFrames {
		jsonErr(w, r, http.StatusBadRequest, texts.T("bad_index"))
		return
	}
	p := lib.Boards.ImagePath(f, i)
	if _, err := os.Stat(p); err != nil {
		jsonErr(w, r, http.StatusNotFound, texts.T("no_preview"))
		return
	}
	w.Header().Set("Cache-Control", "private, max-age=604800")
	w.Header().Set("Content-Type", "image/jpeg")
	http.ServeFile(w, r, p)
}

// cover 返回音乐文件（path=）或音乐文件夹（folder=）的封面。
func (s *Server) cover(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	var p string
	var err error
	if q.Has("folder") {
		c := clientOf(r)
		folder, cerr := index.CleanRel(q.Get("folder"))
		if cerr != nil || hidden(c, conf, folder) {
			jsonErr(w, r, http.StatusNotFound, texts.T("folder_missing"))
			return
		}
		// 父文件夹的封面也不能取自私密子文件夹
		p, err = lib.Covers.ForFolder(folder, func(rel string) bool { return hidden(c, conf, rel) })
	} else {
		f, ok := s.fileOf(w, r, lib, conf, q.Get("path"), index.Audio)
		if !ok {
			return
		}
		p, err = lib.Covers.ForSong(f)
	}
	if err != nil {
		jsonErr(w, r, http.StatusNotFound, err)
		return
	}
	w.Header().Set("Cache-Control", "private, max-age=86400")
	http.ServeFile(w, r, p)
}

func (s *Server) probe(w http.ResponseWriter, r *http.Request) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"))
	if !ok {
		return
	}
	abs, _ := lib.Index.Abs(f.Path)
	d, err := s.Transcoder.Duration(abs)
	if err != nil {
		jsonErr(w, r, 500, err)
		return
	}
	writeJSON(w, map[string]any{"duration": d})
}

func (s *Server) transcode(w http.ResponseWriter, r *http.Request) {
	if s.Transcoder.FFmpeg == "" {
		jsonErr(w, r, http.StatusServiceUnavailable, texts.T("no_ffmpeg_convert"))
		return
	}
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return
	}
	f, ok := s.fileOf(w, r, lib, conf, r.URL.Query().Get("path"))
	if !ok {
		return
	}
	abs, _ := lib.Index.Abs(f.Path)
	start, _ := strconv.ParseFloat(r.URL.Query().Get("start"), 64)
	if !s.acquireTranscode() {
		jsonErr(w, r, http.StatusServiceUnavailable, texts.T("too_many_converting"))
		return
	}
	defer s.releaseTranscode()
	s.Transcoder.Stream(w, r, abs, start, f.Type == index.Audio, media.ParseQuality(r.URL.Query().Get("q")))
}

// listName：库的根文件夹显示库名，其余显示文件夹名。
func listName(conf config.LibraryConf, f *index.Folder) string {
	if f.Path == "" {
		return conf.Name
	}
	return f.Name
}

// ---------- 工具 ----------

func writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	_ = json.NewEncoder(w).Encode(v)
}

const gzipFrom = 16 << 10

var gzips = sync.Pool{New: func() any { z, _ := gzip.NewWriterLevel(io.Discard, gzip.BestSpeed); return z }}

// writeList 同 writeJSON，但长的列表压缩后再发给手机：一万个文件的文件夹有 1 MB 多，在外面要传好一会儿，压缩后不到十分之一。
// 本机播放器不经过网络，不压缩。
func writeList(w http.ResponseWriter, r *http.Request, v any) {
	b, err := json.Marshal(v)
	if err != nil {
		jsonErr(w, r, http.StatusInternalServerError, err)
		return
	}
	h := w.Header()
	h.Set("Content-Type", "application/json; charset=utf-8")
	h.Set("Cache-Control", "no-store")
	h.Add("Vary", "Accept-Encoding")
	if len(b) < gzipFrom || clientOf(r).local || !strings.Contains(r.Header.Get("Accept-Encoding"), "gzip") {
		_, _ = w.Write(b)
		return
	}
	h.Set("Content-Encoding", "gzip")
	z := gzips.Get().(*gzip.Writer)
	defer gzips.Put(z)
	z.Reset(w)
	_, _ = z.Write(b)
	_ = z.Close()
	z.Reset(io.Discard) // 放回去之前松开这次的连接
}

// jsonErr 回一个错误：error 是对方那种语言的文字；code 是代号，不随语言变，给程序判断用（外来的错误没有）。
// 0.28 以前的手机只看 error，而且只认带汉字的，见 [texts.Of]。
func jsonErr(w http.ResponseWriter, r *http.Request, status int, msg any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	out := map[string]string{"error": texts.In(msg, texts.Of(r))}
	if c := texts.Code(msg); c != "" {
		out["code"] = c
	}
	_ = json.NewEncoder(w).Encode(out)
}

// nonNil：空列表编码成 []，不是 null（旧版手机遇到 null 会整条解析失败）
func nonNil(s []string) []string {
	if s == nil {
		return []string{}
	}
	return s
}

// remoteInfo 告诉已配对的手机：外网怎么连到这台电脑、证书指纹、它自己的权限。
func (s *Server) remoteInfo(w http.ResponseWriter, r *http.Request) {
	c := clientOf(r)
	rc := s.Cfg.Remote()
	st := s.Remote.State()
	writeJSON(w, map[string]any{
		"httpsPort":   rc.RemotePort,
		"fingerprint": s.CertFP,
		"allowPublic": rc.AllowPublic,
		"ipv6":        nonNil(st.IPv6),
		"overlay":     nonNil(st.Overlay),
		"ipv4":        st.IPv4,
		"ddnsHost":    rc.DDNSHost,
		"tailnet":     s.Tailnet.ips(),
		"origin":      c.origin.String(),
		"device":      map[string]any{"name": c.device.Name, "remote": c.device.Remote, "editLyrics": c.device.EditLyrics},
	})
}
