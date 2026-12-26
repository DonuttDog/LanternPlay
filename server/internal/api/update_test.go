package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestCompareVersions(t *testing.T) {
	cases := []struct {
		a, b string
		want int
	}{{"0.1.0", "0.1.0", 0}, {"0.10.0", "0.9.9", 1}, {"0.2", "0.2.1", -1}, {"1.0.0", "0.99.99", 1}}
	for _, c := range cases {
		if got := CompareVersions(c.a, c.b); got != c.want {
			t.Errorf("CompareVersions(%s,%s)=%d want %d", c.a, c.b, got, c.want)
		}
	}
}

func TestLatestAPK(t *testing.T) {
	dir := t.TempDir()
	for _, n := range []string{"RemotePlayer-0.9.0.apk", "RemotePlayer-0.10.0.apk", "RemotePlayer-x.apk", "other.apk"} {
		_ = os.WriteFile(filepath.Join(dir, n), []byte("x"), 0o644)
	}
	a := latestAPK(dir)
	if a == nil || a.Version != "0.10.0" {
		t.Fatalf("latest = %+v", a)
	}
	if latestAPK(filepath.Join(dir, "none")) != nil {
		t.Fatal("missing dir should give nil")
	}
}

func TestAppPatch(t *testing.T) {
	dir := t.TempDir()
	put := func(name, text string) {
		t.Helper()
		if err := os.WriteFile(filepath.Join(dir, name), []byte(text), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	put("RemotePlayer-0.16.0.apk", "old")
	put("RemotePlayer-0.17.0.apk", "abc")
	put("RemotePlayer-0.17.0-from-0.16.0.patch", "patch!")
	put("RemotePlayer-0.16.0-from-0.15.2.patch", "以前的，不该给")
	s := &Server{AppDir: dir}
	get := func(h http.HandlerFunc, query string) *httptest.ResponseRecorder {
		w := httptest.NewRecorder()
		h(w, httptest.NewRequest("GET", "/x"+query, nil))
		return w
	}
	latest := func(query string) apkInfo {
		t.Helper()
		var a apkInfo
		if err := json.Unmarshal(get(s.appLatest, query).Body.Bytes(), &a); err != nil {
			t.Fatal(err)
		}
		return a
	}

	const sum = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" // "abc"
	if a := latest("?from=0.16.0"); a.Version != "0.17.0" || a.Size != 3 || a.SHA256 != sum || a.PatchSize != 6 {
		t.Errorf("有差异包：%+v", a)
	}
	if a := latest("?from=0.15.2"); a.SHA256 != sum || a.PatchSize != 0 {
		t.Errorf("没有这个版本的差异包：%+v", a)
	}
	if body := get(s.appLatest, "").Body.String(); strings.Contains(body, "sha256") || strings.Contains(body, "patchSize") {
		t.Errorf("旧手机看到的不该变：%s", body)
	}
	// 安装包换了内容，SHA-256 要跟着变
	put("RemotePlayer-0.17.0.apk", "abcd")
	if a := latest("?from=0.16.0"); a.SHA256 == sum || a.SHA256 == "" {
		t.Errorf("换了安装包还是旧的 SHA-256：%+v", a)
	}

	if w := get(s.appPatch, "?from=0.16.0"); w.Code != 200 || w.Body.String() != "patch!" {
		t.Errorf("下载差异包：%d %q", w.Code, w.Body)
	}
	if w := get(s.appPatch, "?from=0.15.2"); w.Code != http.StatusNotFound {
		t.Errorf("没有的差异包：%d", w.Code)
	}
	for _, bad := range []string{"", "?from=", "?from=..%2F..%2Fx", "?from=0.16.0%5C..", "?from=x"} {
		if w := get(s.appPatch, bad); w.Code != http.StatusBadRequest {
			t.Errorf("from 不是版本号 %q：%d", bad, w.Code)
		}
	}
}
