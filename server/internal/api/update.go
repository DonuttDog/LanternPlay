package api

import (
	"crypto/sha256"
	"encoding/hex"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/texts"
)

// 手机 App 自更新：服务端在 AppDir（exe 所在目录）里找 RemotePlayer-x.y.z.apk，取版本号最大的一个提供下载。
// 由电脑转交，手机不用能访问 GitHub，在局域网和组网里都能更新。
// 同目录里的 RemotePlayer-<新>-from-<旧>.patch 是增量更新的差异包（release.ps1 生成）：手机带上自己的版本号来问，
// 有对应的就只下差异包，自己合成后按 SHA-256 核对；没有就下整包。

var apkName = regexp.MustCompile(`^RemotePlayer-(\d+(?:\.\d+)*)\.apk$`)

type apkInfo struct {
	Version string `json:"version"`
	Name    string `json:"name"`
	Size    int64  `json:"size"`
	// 下面两项只给报了 from 的手机
	SHA256    string `json:"sha256,omitempty"`
	PatchSize int64  `json:"patchSize,omitempty"`
	path      string
	mod       time.Time
}

// CompareVersions 按数字逐段比较 "0.10.0" 与 "0.9.2"，返回 -1/0/1。
func CompareVersions(a, b string) int {
	pa, pb := strings.Split(a, "."), strings.Split(b, ".")
	for i := 0; i < len(pa) || i < len(pb); i++ {
		var x, y int
		if i < len(pa) {
			x, _ = strconv.Atoi(pa[i])
		}
		if i < len(pb) {
			y, _ = strconv.Atoi(pb[i])
		}
		if x != y {
			if x < y {
				return -1
			}
			return 1
		}
	}
	return 0
}

func latestAPK(dir string) *apkInfo {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return nil
	}
	var best *apkInfo
	for _, e := range entries {
		m := apkName.FindStringSubmatch(e.Name())
		if m == nil || e.IsDir() {
			continue
		}
		fi, err := e.Info()
		if err != nil {
			continue
		}
		if best == nil || CompareVersions(m[1], best.Version) > 0 {
			best = &apkInfo{Version: m[1], Name: e.Name(), Size: fi.Size(), path: filepath.Join(dir, e.Name()), mod: fi.ModTime()}
		}
	}
	return best
}

func (s *Server) appLatest(w http.ResponseWriter, r *http.Request) {
	a := latestAPK(s.AppDir)
	if a == nil {
		writeJSON(w, map[string]any{"version": ""})
		return
	}
	if from := r.URL.Query().Get("from"); from != "" {
		if sum, err := s.apkSum.of(a); err == nil { // 算不出就不给差异包，手机照旧下整包
			a.SHA256 = sum
			if p := patchPath(s.AppDir, a, from); p != "" {
				if fi, err := os.Stat(p); err == nil && fi.Mode().IsRegular() {
					a.PatchSize = fi.Size()
				}
			}
		}
	}
	writeJSON(w, a)
}

var versionText = regexp.MustCompile(`^\d+(?:\.\d+)*$`)

// patchPath 是从 from 升到 a 的差异包该在的位置；from 不是版本号时返回空（它来自请求，不能直接拼进路径）。
func patchPath(dir string, a *apkInfo, from string) string {
	if !versionText.MatchString(from) {
		return ""
	}
	return filepath.Join(dir, "RemotePlayer-"+a.Version+"-from-"+from+".patch")
}

func (s *Server) appPatch(w http.ResponseWriter, r *http.Request) {
	a := latestAPK(s.AppDir)
	if a == nil {
		texts.Fail(w, r, http.StatusNotFound, texts.T("no_package"))
		return
	}
	p := patchPath(s.AppDir, a, r.URL.Query().Get("from"))
	if p == "" {
		texts.Fail(w, r, http.StatusBadRequest, texts.T("bad_version"))
		return
	}
	f, err := os.Open(p)
	if err != nil {
		texts.Fail(w, r, http.StatusNotFound, texts.T("no_patch"))
		return
	}
	defer f.Close()
	fi, err := f.Stat()
	if err != nil {
		texts.Fail(w, r, http.StatusInternalServerError, err)
		return
	}
	w.Header().Set("Content-Type", "application/octet-stream")
	http.ServeContent(w, r, filepath.Base(p), fi.ModTime(), f)
}

// apkSum 记住算过的安装包 SHA-256，文件没变就不重算。
type apkSum struct {
	mu   sync.Mutex
	path string
	size int64
	mod  time.Time
	sum  string
}

func (c *apkSum) of(a *apkInfo) (string, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.sum != "" && c.path == a.path && c.size == a.Size && c.mod.Equal(a.mod) {
		return c.sum, nil
	}
	f, err := os.Open(a.path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	c.path, c.size, c.mod, c.sum = a.path, a.Size, a.mod, hex.EncodeToString(h.Sum(nil))
	return c.sum, nil
}

func (s *Server) appDownload(w http.ResponseWriter, r *http.Request) {
	a := latestAPK(s.AppDir)
	if a == nil {
		texts.Fail(w, r, http.StatusNotFound, texts.T("no_package"))
		return
	}
	f, err := os.Open(a.path)
	if err != nil {
		texts.Fail(w, r, http.StatusInternalServerError, err)
		return
	}
	defer f.Close()
	fi, _ := f.Stat()
	w.Header().Set("Content-Type", "application/vnd.android.package-archive")
	w.Header().Set("Content-Disposition", `attachment; filename="`+a.Name+`"`)
	http.ServeContent(w, r, a.Name, fi.ModTime(), f)
}
