package playerupdate

import (
	"path/filepath"

	"remoteplayer/server/internal/procs"
)

// running 判断有没有从 dir 里启动的播放器进程（打包出来的 exe 是只读的，不能用「能不能打开来写」判断）。
// 读不到路径时按开着算，宁可晚点换。
func running(dir string) bool { return len(procs.Running(filepath.Join(dir, Exe))) > 0 }
