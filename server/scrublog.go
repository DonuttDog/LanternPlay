package main

import (
	"os"
	"regexp"
	"strings"

	"remoteplayer/server/internal/config"
)

// 0.18 及以前的日志里有配对码，以及预览图、缩略图、转码写下的视频文件名（私密库的也在里面）。
// 现在的日志不再写这些；旧日志里的那几行在启动时删掉，其余的留着排查问题。
var (
	logTime    = regexp.MustCompile(`^\d{4}/\d\d/\d\d \d\d:\d\d:\d\d `)
	logPrivate = regexp.MustCompile(`配对码[：:]? ?\d{6}|\[(预览图|缩略图)\] [^#清缓]|\[(图片|转码)\] (转换失败|出错): |读取目录失败 |库文件夹 .+ 不可用，保留|\[媒体库\] 已添加「.*」 .`) // 不翻：日志总是中文
)

// scrubText 去掉含文件名和配对码的行，连同它们后面的续行（ffmpeg 的报错常有好几行）。
func scrubText(in string) string {
	var out strings.Builder
	drop := false
	for _, line := range strings.SplitAfter(in, "\n") {
		if logTime.MatchString(line) {
			drop = logPrivate.MatchString(line)
		}
		if !drop {
			out.WriteString(line)
		}
	}
	return out.String()
}

func scrubLog(path string) error {
	b, err := os.ReadFile(path)
	if err != nil {
		return nil
	}
	if s := scrubText(string(b)); len(s) != len(b) {
		return config.WriteFileSync(path, []byte(s))
	}
	return nil
}
