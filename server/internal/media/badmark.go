package media

import (
	"bytes"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
)

// 处理不了的视频和图片留一个 .bad 标记，之后不再反复调用 ffmpeg；文件改了（大小或修改时间变了）键就变了，会重新试。
// 0.21 及以前的标记叫 .fail，外接盘断开、文件被占用、ffmpeg 没能启动时也会误写，所以启动时全部删掉、重新确认一遍。
const (
	badExt    = ".bad"
	oldBadExt = ".fail"
)

// errBadMedia 表示 ffmpeg 正常跑完了，但文件里没有可用的画面。 // 不翻：只进日志
var errBadMedia = errors.New("文件里没有可用的画面") // 不翻：只进日志

// sourceBad 判断这次失败是不是文件本身的问题：ffmpeg 确实跑完了、不是磁盘写满，而且文件此刻读得出来。
// err 和 out 是 ffmpeg 的结果，src 是源文件。
func sourceBad(err error, out []byte, src string) bool {
	var exit *exec.ExitError
	if err != nil && !errors.Is(err, errBadMedia) && !errors.As(err, &exit) {
		return false
	}
	return !bytes.Contains(out, []byte("No space left on device")) && readable(src)
}

// dropMarks 删掉 dir 里以 ext 结尾的标记文件。
func dropMarks(dir, ext string) {
	es, _ := os.ReadDir(dir)
	for _, e := range es {
		if strings.HasSuffix(e.Name(), ext) {
			_ = os.Remove(filepath.Join(dir, e.Name()))
		}
	}
}
