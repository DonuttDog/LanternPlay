// Package texts 放电脑服务给人看的文字：报错、托盘、管理网页、安全记录。译文在 locales 里，一种语言一个文件。
//
// 代码里只写代号：texts.T("library_not_found")。它先不变成文字，等知道给谁看时再变：
//   - 手机和播放器的请求：按请求里的 Accept-Language（[Of]）；
//   - 托盘和网页：按这台电脑的界面语言（[UI]）；
//   - 日志：直接打印，总是中文。
//
// 怎么加文字、怎么加语言见 docs/翻译.md。
package texts

import (
	"embed"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"path"
	"strings"
	"sync/atomic"

	"github.com/nicksnyder/go-i18n/v2/i18n"
	"golang.org/x/text/language"
)

// Chinese 是日志用的语言，也是没说明语言的请求用的：0.28 以前的手机不说明，而且只认带汉字的报错。
const Chinese = "zh"

// English 是找不到对应语言时用的
const English = "en"

//go:embed locales/*.json
var files embed.FS

var (
	localizers = map[string]*i18n.Localizer{}
	names      []string // 有哪些语言，English 在最前（匹配不上时用第一个）
	matcher    language.Matcher
	ui         atomic.Value
)

func init() {
	b := i18n.NewBundle(language.English)
	b.RegisterUnmarshalFunc("json", json.Unmarshal)
	all, _ := files.ReadDir("locales")
	names = []string{English}
	for _, f := range all {
		if _, err := b.LoadMessageFileFS(files, path.Join("locales", f.Name())); err != nil {
			panic(err) // 文件编在程序里，测试会先发现
		}
		if n := strings.TrimSuffix(f.Name(), ".json"); n != English {
			names = append(names, n)
		}
	}
	tags := make([]language.Tag, len(names))
	for i, n := range names {
		tags[i] = language.MustParse(n)
		localizers[n] = i18n.NewLocalizer(b, n)
	}
	matcher = language.NewMatcher(tags)
	ui.Store(Chinese)
}

// Languages 是有译文的语言。
func Languages() []string { return names }

// Match 从一串语言（Accept-Language 的写法）里挑出有译文的，都没有时用英文。
func Match(accept string) string {
	_, i := language.MatchStrings(matcher, accept)
	return names[i]
}

// Of 是这个请求要的语言；没说明时用中文，见 [Chinese]。
func Of(r *http.Request) string {
	if a := r.Header.Get("Accept-Language"); a != "" {
		return Match(a)
	}
	return Chinese
}

// UI 是托盘和网页的语言。
func UI() string { return ui.Load().(string) }

// Auto 是「跟随系统」。
const Auto = "auto"

// Valid 是不是能选的语言。
func Valid(lang string) bool {
	t, err := language.Parse(lang)
	if lang == Auto || err != nil {
		return lang == Auto
	}
	_, _, c := matcher.Match(t)
	return c != language.No
}

// SetUI 改托盘和网页的语言：[Auto]，或者 zh-CN、en 这样的写法。空的当作中文（0.28 以前的配置里没有这一项）。
func SetUI(lang string) {
	switch lang {
	case "":
		lang = Chinese
	case Auto:
		lang = system()
	}
	ui.Store(Match(lang))
}

// Text 是一句还没定语言的话。它也是 error，可以直接返回、包装、用 errors.Is 比较。
type Text struct {
	ID   string
	args map[string]any
}

// T 建一句话。args 是「名字, 值」交替，对应译文里的 {{.名字}}；名字叫 N 的是数量，用来挑单复数。
// 值可以是另一句 [Text] 或包着它的错误，会用同一种语言。
func T(id string, args ...any) *Text {
	t := &Text{ID: id}
	if len(args) > 0 {
		t.args = make(map[string]any, len(args)/2)
		for i := 0; i+1 < len(args); i += 2 {
			t.args[args[i].(string)] = args[i+1]
		}
	}
	return t
}

// In 换成某种语言的文字。
func (t *Text) In(lang string) string {
	l, ok := localizers[lang]
	if !ok {
		l = localizers[English]
	}
	data := make(map[string]any, len(t.args))
	for k, v := range t.args {
		if s, ok := v.(string); ok {
			data[k] = s
		} else if n, ok := v.(int); ok {
			data[k] = n
		} else {
			data[k] = In(v, lang)
		}
	}
	c := &i18n.LocalizeConfig{MessageID: t.ID, TemplateData: data}
	if n, ok := t.args["N"].(int); ok {
		c.PluralCount = n
	}
	s, err := l.Localize(c)
	if s == "" && err != nil {
		return t.ID
	}
	return s
}

// Error 和 String 给日志用，总是中文。
func (t *Text) Error() string  { return t.In(Chinese) }
func (t *Text) String() string { return t.In(Chinese) }

// Unwrap 让 errors.Is 能找到原因（名字叫 Err 的那个值）。
func (t *Text) Unwrap() error { err, _ := t.args["Err"].(error); return err }

// Now 直接写成托盘和网页的语言。
func Now(id string, args ...any) string { return T(id, args...).In(UI()) }

// List 是一串名字，按语言用顿号或逗号隔开。
type List []string

// In 把任何值写成某种语言：[Text]（包括被错误包着的）用译文，其余照原样。
func In(v any, lang string) string {
	switch x := v.(type) {
	case nil:
		return ""
	case string:
		return x
	case List:
		return strings.Join(x, T("list_separator").In(lang))
	case error:
		var t *Text
		if errors.As(x, &t) {
			return t.In(lang)
		}
		return x.Error()
	}
	return fmt.Sprint(v)
}

// Code 是一个错误的代号，没有时为空。
func Code(v any) string {
	var t *Text
	if err, ok := v.(error); ok && errors.As(err, &t) {
		return t.ID
	}
	return ""
}

// Fail 用纯文字回一个错误（图片、安装包这类不返回 JSON 的地址，和网页）。
func Fail(w http.ResponseWriter, r *http.Request, status int, msg any) {
	http.Error(w, In(msg, Of(r)), status)
}

// FailUI 和 [Fail] 一样，用网页的语言：管理页跟设置里选的语言走，不管浏览器是什么语言。
func FailUI(w http.ResponseWriter, status int, msg any) {
	http.Error(w, In(msg, UI()), status)
}
