package index

import (
	"encoding/json"
	"maps"
	"os"
	"slices"
	"sort"
	"testing"
)

// 三端共用的规则样例（仓库根目录 testdata/rules.json），Kotlin 那边由 core 的 RulesTest 读同一份。
type rulesFile struct {
	Exts      map[string][]string `json:"exts"`
	TypeOf    [][2]string         `json:"typeOf"`
	Skip      struct{ Yes, No []string }
	Notes     struct{ Yes, No [][2]any }
	Subtitles []struct {
		Video string   `json:"video"`
		Subs  []string `json:"subs"`
		Want  []string `json:"want"`
	} `json:"subtitles"`
	SongCovers struct {
		Songs   []string `json:"songs"`
		Yes     []string `json:"yes"`
		No      []string `json:"no"`
		NoSongs []string `json:"noSongs"`
	} `json:"songCovers"`
	FolderCover []struct {
		Files []string `json:"files"`
		Want  string   `json:"want"`
	} `json:"folderCover"`
	NaturalOrder [][]string `json:"naturalOrder"`
}

func loadRules(t *testing.T) rulesFile {
	t.Helper()
	b, err := os.ReadFile("../../../testdata/rules.json")
	if err != nil {
		t.Fatal(err)
	}
	var r rulesFile
	if err := json.Unmarshal(b, &r); err != nil {
		t.Fatal(err)
	}
	return r
}

func sortedKeys(m map[string]bool) []string { return slices.Sorted(maps.Keys(m)) }

func TestSharedRules(t *testing.T) {
	r := loadRules(t)
	for name, set := range map[string]map[string]bool{"video": VideoExts, "audio": MusicExts, "image": ImageExts, "book": BookExts, "subtitle": SubExts} {
		want := slices.Clone(r.Exts[name])
		sort.Strings(want)
		if got := sortedKeys(set); !slices.Equal(got, want) {
			t.Errorf("%s 扩展名和 rules.json 不一致：\n  服务端 %v\n  规则   %v", name, got, want)
		}
	}
	for _, c := range r.TypeOf {
		if got := TypeOf(c[0]); got != c[1] {
			t.Errorf("TypeOf(%q) = %q，应为 %q", c[0], got, c[1])
		}
	}
	for _, c := range r.Notes.Yes {
		if !IsNote(c[0].(string), int64(c[1].(float64))) {
			t.Errorf("%v 应算说明", c)
		}
	}
	for _, c := range r.Notes.No {
		if IsNote(c[0].(string), int64(c[1].(float64))) {
			t.Errorf("%v 应算小说", c)
		}
	}
	for _, n := range r.Skip.Yes {
		if !SkipName(n) {
			t.Errorf("%q 应跳过", n)
		}
	}
	for _, n := range r.Skip.No {
		if SkipName(n) {
			t.Errorf("%q 不应跳过", n)
		}
	}
	for _, c := range r.Subtitles {
		var got []string
		for _, s := range c.Subs {
			if SubtitleFor(c.Video, s) {
				got = append(got, s)
			}
		}
		if !slices.Equal(got, c.Want) {
			t.Errorf("%s 的字幕应为 %v，实际 %v", c.Video, c.Want, got)
		}
	}
	songs := map[string]bool{}
	for _, s := range r.SongCovers.Songs {
		songs[s] = true
	}
	for _, n := range r.SongCovers.Yes {
		if !IsSongCover(n, songs) {
			t.Errorf("%q 应算歌曲封面", n)
		}
	}
	for _, n := range r.SongCovers.No {
		if IsSongCover(n, songs) {
			t.Errorf("%q 不应算歌曲封面", n)
		}
	}
	for _, n := range r.SongCovers.NoSongs {
		if IsSongCover(n, nil) {
			t.Errorf("没有歌的文件夹里 %q 是普通图片", n)
		}
	}
	for _, c := range r.FolderCover {
		if got := PickFolderCover(c.Files); got != c.Want {
			t.Errorf("%v 的文件夹封面应为 %q，实际 %q", c.Files, c.Want, got)
		}
	}
	for _, want := range r.NaturalOrder {
		got := slices.Clone(want)
		slices.Reverse(got)
		sort.SliceStable(got, func(i, j int) bool { return NaturalLess(got[i], got[j]) })
		if !slices.Equal(got, want) {
			t.Errorf("自然排序应为 %v，实际 %v", want, got)
		}
	}
}
