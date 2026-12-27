package api

import (
	"encoding/json"
	"slices"
	"testing"

	"remoteplayer/server/internal/config"
)

// 手机靠 removed 分清「移除了」和「没共享给它」：弄错了会清掉私密标记，本该私密的库就露出来了
func TestInfoTellsRemovedFromUnshared(t *testing.T) {
	s, tok := secServer(t)
	h := s.Handler(false)
	info := func(token string) (out struct {
		Roots   []struct{ ID string }
		Removed []string
	}) {
		t.Helper()
		w := req(h, "GET", "/api/info", lanIP, token, "", "")
		if err := json.Unmarshal(w.Body.Bytes(), &out); err != nil {
			t.Fatal(err)
		}
		return
	}
	add := func(name string) config.LibraryConf {
		l, err := s.addLibrary(name, t.TempDir(), true)
		if err != nil {
			t.Fatal(err)
		}
		return l
	}
	hiddenLib, gone := add("不共享"), add("移除")
	no := false
	if _, _, err := s.updateLibrary(hiddenLib.ID, libraryChange{ShareAll: &no}); err != nil {
		t.Fatal(err)
	}
	if _, err := s.removeLibrary(gone.ID); err != nil {
		t.Fatal(err)
	}
	got := info(tok)
	if !slices.Equal(got.Removed, []string{gone.ID}) {
		t.Fatalf("只有移除的那个能算移除: %v", got.Removed)
	}
	for _, r := range got.Roots {
		if r.ID == hiddenLib.ID || r.ID == gone.ID {
			t.Fatalf("不该列出 %s", r.ID)
		}
	}
	if x := info(""); x.Removed != nil {
		t.Fatalf("没配对的不给: %v", x.Removed)
	}
}
