package media

import (
	"path/filepath"
	"strings"

	"remoteplayer/server/internal/index"
)

// 日志里不写文件名：私密库的也会走到这里，而日志谁都能打开看。只留编号（缓存文件名的前几位），
// 需要排查时在缓存文件夹里对得上。

func logID(f *index.File) string { return "#" + Key(f)[:8] }

// logText 是 ffmpeg 的输出或错误，去掉里面的文件路径，太长的截断。
func logText(s, src string) string {
	for _, p := range []string{src, filepath.ToSlash(src), filepath.Base(src)} {
		if p != "" && p != "." {
			s = strings.ReplaceAll(s, p, "<文件>") // 不翻：只进日志
		}
	}
	s = strings.TrimSpace(s)
	if r := []rune(s); len(r) > 500 {
		s = string(r[:500]) + "…"
	}
	return s
}
