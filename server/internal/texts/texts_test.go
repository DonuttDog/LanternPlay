package texts

import (
	"encoding/json"
	"errors"
	"fmt"
	"go/ast"
	"go/parser"
	"go/token"
	"io/fs"
	"net/http/httptest"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"testing"
	"unicode"
)

var (
	placeholder = regexp.MustCompile(`{{\.(\w+)}}`)
	inPage      = regexp.MustCompile(`{{(?:t|h) "(\w+)"((?: "\w+" (?:\((?:[^()]|\([^)]*\))*\)|[^ "}]+))*)`)
	pageArg     = regexp.MustCompile(` "(\w+)" (?:\((?:[^()]|\([^)]*\))*\)|[^ "}]+)`)
	nested      = regexp.MustCompile(`\(tag "[^"]+" \(t "(\w+)"\)\)`)
	idInCode    = regexp.MustCompile(`^[a-z]+(_[a-z0-9]+)*$`)
)

func hasChinese(s string) bool {
	return strings.ContainsFunc(s, func(r rune) bool { return unicode.Is(unicode.Han, r) })
}

// load 读一个译文文件：代号 → 各种单复数写法
func load(t *testing.T, lang string) map[string]map[string]string {
	t.Helper()
	b, err := files.ReadFile("locales/" + lang + ".json")
	if err != nil {
		t.Fatal(err)
	}
	var raw map[string]any
	if err := json.Unmarshal(b, &raw); err != nil {
		t.Fatal(err)
	}
	out := map[string]map[string]string{}
	for id, v := range raw {
		out[id] = map[string]string{}
		if s, ok := v.(string); ok {
			out[id]["other"] = s
			continue
		}
		for form, s := range v.(map[string]any) {
			out[id][form] = s.(string)
		}
	}
	return out
}

func args(s string) []string {
	var out []string
	for _, m := range placeholder.FindAllStringSubmatch(s, -1) {
		out = append(out, m[1])
	}
	slices.Sort(out)
	return slices.Compact(out)
}

// 每种语言的代号齐全，参数和英文一致，英文里没有汉字，译文里没有 HTML
func TestLocales(t *testing.T) {
	en := load(t, English)
	for _, lang := range Languages() {
		all := load(t, lang)
		for id := range all {
			if en[id] == nil {
				t.Errorf("%s 多了 %s", lang, id)
			}
		}
		for id, forms := range en {
			if all[id] == nil {
				t.Errorf("%s 缺少 %s", lang, id)
			}
			for form, s := range all[id] {
				if s == "" || strings.Contains(s, "<") {
					t.Errorf("%s %s 是空的，或者带了 HTML：%s", lang, id, s)
				}
				if !slices.Equal(args(s), args(forms["other"])) {
					t.Errorf("%s %s(%s) 的参数和英文不一样：%s", lang, id, form, s)
				}
				if lang == English && hasChinese(s) {
					t.Errorf("英文 %s 里有汉字：%s", id, s)
				}
			}
		}
	}
}

// 代码里用到的代号都有译文、参数都给了；译文都有人用；代码里不写死中文。
// 日志（log.）和测试不查；确实不该翻的，在那一行末尾写「// 不翻：原因」。
func TestCode(t *testing.T) {
	en := load(t, English)
	used := map[string]bool{}
	check := func(where, id string, given []string) {
		used[id] = true
		if en[id] == nil {
			t.Errorf("%s 用了没有的代号 %s", where, id)
			return
		}
		slices.Sort(given)
		if want := args(en[id]["other"]); !slices.Equal(want, given) {
			t.Errorf("%s 的 %s 参数不对：要 %v，给了 %v", where, id, want, given)
		}
	}
	root := filepath.Join("..", "..")
	err := filepath.WalkDir(root, func(p string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() || !strings.HasSuffix(p, ".go") || strings.HasSuffix(p, "_test.go") {
			return err
		}
		src, err := os.ReadFile(p)
		if err != nil {
			return err
		}
		lines := strings.Split(string(src), "\n")
		set := token.NewFileSet()
		f, err := parser.ParseFile(set, p, src, 0)
		if err != nil {
			return err
		}
		at := func(n ast.Node) string { x := set.Position(n.Pos()); return fmt.Sprintf("%s:%d", p, x.Line) }
		ast.Inspect(f, func(n ast.Node) bool {
			switch x := n.(type) {
			case *ast.CallExpr:
				name := ""
				if sel, ok := x.Fun.(*ast.SelectorExpr); ok {
					if pkg, ok := sel.X.(*ast.Ident); ok {
						name = pkg.Name + "." + sel.Sel.Name
					}
				} else if id, ok := x.Fun.(*ast.Ident); ok && filepath.Base(filepath.Dir(p)) == "texts" {
					name = "texts." + id.Name
				}
				if strings.HasPrefix(name, "log.") {
					return false
				}
				if (name == "texts.T" || name == "texts.Now") && len(x.Args) > 0 {
					if id := text(x.Args[0]); id != "" {
						var given []string
						for i := 1; i < len(x.Args); i += 2 {
							given = append(given, text(x.Args[i]))
						}
						check(at(x), id, given)
					}
				}
			case *ast.BasicLit:
				if x.Kind != token.STRING {
					return true
				}
				s := text(x)
				for _, m := range inPage.FindAllStringSubmatch(s, -1) {
					var given []string
					for _, a := range pageArg.FindAllStringSubmatch(m[2], -1) {
						given = append(given, a[1])
					}
					check(at(x)+"（网页）", m[1], given)
				}
				for _, m := range nested.FindAllStringSubmatch(s, -1) { // 套在 (tag …) 里的
					check(at(x)+"（网页）", m[1], nil)
				}
				if idInCode.MatchString(s) && en[s] != nil {
					used[s] = true // 先选代号、后面才取文字的
				}
				end := set.Position(x.End()).Line
				if hasChinese(s) && !strings.Contains(lines[end-1], "// 不翻：") {
					t.Errorf("%s 写死了中文，搬进 locales，或在行末注明「// 不翻：原因」：%.60s", at(x), s)
				}
			}
			return true
		})
		return nil
	})
	if err != nil {
		t.Fatal(err)
	}
	for id := range en {
		if !used[id] {
			t.Errorf("没有地方用 %s，删掉它", id)
		}
	}
}

func text(e ast.Expr) string {
	if l, ok := e.(*ast.BasicLit); ok && l.Kind == token.STRING {
		s, _ := strconv.Unquote(l.Value)
		return s
	}
	return ""
}

func TestIn(t *testing.T) {
	if got := T("count_videos", "N", 1).In("en"); got != "1 video" {
		t.Error(got)
	}
	if got := T("count_videos", "N", 2).In("en"); got != "2 videos" {
		t.Error(got)
	}
	if got := T("count_videos", "N", 1).In("zh"); got != "1 个视频" {
		t.Error(got)
	}
	// 话里套话、被错误包着，都用同一种语言；打印出来总是中文
	missing := T("folder_missing")
	outer := T("save_failed", "Err", fmt.Errorf("x: %w", missing))
	if got := outer.In("en"); hasChinese(got) || !strings.Contains(got, "The folder doesn't exist") {
		t.Error(got)
	}
	if !hasChinese(outer.Error()) || !errors.Is(outer, missing) || Code(fmt.Errorf("x: %w", outer)) != "save_failed" {
		t.Error("错误用法不对")
	}
	if got := In(List{"a", "b"}, "en"); got != "a, b" {
		t.Error(got)
	}
}

func TestOf(t *testing.T) {
	for accept, want := range map[string]string{
		"": "zh", "zh-CN": "zh", "zh-Hant-TW": "zh", "en-US,en;q=0.9": "en", "fr": "en", "fr,zh;q=0.5": "zh", "乱写": "en",
	} {
		r := httptest.NewRequest("GET", "/", nil)
		if accept != "" {
			r.Header.Set("Accept-Language", accept)
		}
		if got := Of(r); got != want {
			t.Errorf("%q 得到 %s，应为 %s", accept, got, want)
		}
	}
}

func TestPage(t *testing.T) {
	defer SetUI("")
	p := NewPage(`<p title="{{t "relayed" "Relay" .}}">{{h "admin_phones_hint" "Code" (tag "b" .)}}</p>{{h "ev_lib_added" "Name" .}}`, nil)
	SetUI("en")
	var b strings.Builder
	if err := p.Execute(&b, `<i>"`); err != nil {
		t.Fatal(err)
	}
	if got := b.String(); strings.Contains(got, "<i>") || !strings.Contains(got, "<b>&lt;i&gt;") || !strings.Contains(got, "Current pairing code") {
		t.Error(got)
	}
}
