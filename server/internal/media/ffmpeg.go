// Package media 封装对 ffmpeg/ffprobe 的调用：缩略图、时长探测、转码。
package media

import (
	"os"
	"os/exec"
	"path/filepath"
)

// FindFFmpeg 依次查找：配置路径 → dirs 里每个文件夹的 ffmpeg\ 和它自己（数据文件夹、程序文件夹）→ PATH。
// 返回 ffmpeg 与 ffprobe 的路径（找不到为空）。
func FindFFmpeg(configured string, dirs ...string) (ffmpeg, ffprobe string) {
	try := func(p string) bool {
		if p == "" {
			return false
		}
		if st, err := os.Stat(p); err == nil && !st.IsDir() {
			ffmpeg = p
			probe := filepath.Join(filepath.Dir(p), "ffprobe.exe")
			if _, err := os.Stat(probe); err == nil {
				ffprobe = probe
			}
			return true
		}
		return false
	}
	if try(configured) {
		return
	}
	for _, dir := range dirs {
		if try(filepath.Join(dir, "ffmpeg", "ffmpeg.exe")) || try(filepath.Join(dir, "ffmpeg.exe")) {
			return
		}
	}
	if p, err := exec.LookPath("ffmpeg"); err == nil {
		ffmpeg = p
		if q, err := exec.LookPath("ffprobe"); err == nil {
			ffprobe = q
		}
	}
	return
}
