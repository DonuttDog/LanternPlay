package api

import (
	"compress/gzip"
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"remoteplayer/server/internal/index"
)

func TestLongListsAreCompressedForPhones(t *testing.T) {
	long := map[string]any{"items": []string{strings.Repeat("很长的名字<&>", 5000)}}
	send := func(v any, accept string, local bool) *httptest.ResponseRecorder {
		r := httptest.NewRequest("GET", "/api/list", nil)
		r.Header.Set("Accept-Encoding", accept)
		r = r.WithContext(context.WithValue(r.Context(), ctxKey{}, &client{local: local}))
		w := httptest.NewRecorder()
		writeList(w, r, v)
		return w
	}
	plain := httptest.NewRecorder()
	writeJSON(plain, long)
	want := strings.TrimSpace(plain.Body.String())

	for range 3 { // 压缩器是重复用的
		w := send(long, "gzip", false)
		if w.Header().Get("Content-Encoding") != "gzip" || w.Body.Len() > len(want)/10 {
			t.Fatalf("没有压缩：%d 字节", w.Body.Len())
		}
		z, err := gzip.NewReader(w.Body)
		if err != nil {
			t.Fatal(err)
		}
		if got, err := io.ReadAll(z); err != nil || string(got) != want {
			t.Fatalf("解开后不一样：%v", err)
		}
	}
	for name, w := range map[string]*httptest.ResponseRecorder{
		"客户端不支持": send(long, "", false), "本机播放器": send(long, "gzip", true),
	} {
		if w.Header().Get("Content-Encoding") != "" || w.Body.String() != want {
			t.Errorf("%s：不该压缩", name)
		}
	}
	if w := send(map[string]any{"items": []*index.File{}}, "gzip", false); w.Header().Get("Content-Encoding") != "" || w.Code != http.StatusOK {
		t.Error("短的不用压缩")
	}
}
