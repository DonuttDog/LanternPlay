package texts

import (
	"fmt"
	"html/template"
	"io"
	"strings"
)

// Page 是一个网页模板，每种语言解析一份。模板里可以用：
//
//	{{t "代号" "名字" 值}}        一句话
//	{{h "代号" "名字" (tag …)}}   一句话，里面的值可以带标签（其余的值照样转义）
//	{{tag "code" 值}}            <code>值</code>
//	{{text .X}}                  已经是 [Text] 的值
//	{{counts 文件夹 视频 歌 图片}}  「3 个文件夹 · 12 个视频」
//	{{lang}}                     语言标签
type Page map[string]*template.Template

// NewPage 解析模板；funcs 是这一页自己的函数。
func NewPage(html string, funcs template.FuncMap) Page {
	p := Page{}
	for _, lang := range names {
		p[lang] = template.Must(template.New("page").Funcs(pageFuncs(lang)).Funcs(funcs).Parse(html))
	}
	return p
}

// Execute 按界面语言写出网页。
func (p Page) Execute(w io.Writer, data any) error { return p[UI()].Execute(w, data) }

func pageFuncs(lang string) template.FuncMap {
	return template.FuncMap{
		"lang": func() string { return lang },
		"t":    func(id string, args ...any) string { return T(id, args...).In(lang) },
		"text": func(t *Text) string { return t.In(lang) },
		"h": func(id string, args ...any) template.HTML {
			for i := 1; i < len(args); i += 2 {
				if _, ok := args[i].(template.HTML); !ok {
					args[i] = template.HTMLEscapeString(fmt.Sprint(args[i]))
				}
			}
			return template.HTML(T(id, args...).In(lang)) // 译文里没有 <，测试会查
		},
		"tag": func(tag string, v any) template.HTML {
			name, _, _ := strings.Cut(tag, " ")
			return template.HTML("<" + tag + ">" + template.HTMLEscapeString(fmt.Sprint(v)) + "</" + name + ">")
		},
		"counts": func(folders, videos, songs, images int) string {
			out := []string{T("count_folders", "N", folders).In(lang)}
			for _, x := range []struct {
				id string
				n  int
			}{{"count_videos", videos}, {"count_songs", songs}, {"count_images", images}} {
				if x.n > 0 {
					out = append(out, T(x.id, "N", x.n).In(lang))
				}
			}
			return strings.Join(out, " · ")
		},
	}
}
