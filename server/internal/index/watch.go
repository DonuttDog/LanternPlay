package index

import (
	"log"
	"strings"
	"time"
)

// treeWatch 监控一个文件夹和它的所有子文件夹。Windows 用系统自带的「连子文件夹一起监控」，只占着根目录一个句柄；
// 其他系统逐个文件夹监控。
type treeWatch interface {
	// refresh 在每次扫描后调用，加上新出现的文件夹
	refresh(folders []string)
	// alive 为 false 时监控已经失效（文件夹没了、盘拔了），要重新打开
	alive() bool
	// reliable 为 false 时可能收不到通知（网络盘、有文件夹没监控上），要定时扫
	reliable() bool
	close()
}

// 兜底扫描：监控正常时很久才扫一次，免得机械硬盘一直休眠不了；监控靠不住时才频繁扫。
var (
	debounce  = 1500 * time.Millisecond
	maxWait   = time.Minute
	pollEvery = 10 * time.Minute
	fullEvery = 6 * time.Hour
)

// Watch 监控根目录下所有文件夹，变化停下 1.5 秒后重新扫描，直到 stop 关闭。
// 一直有文件在写入（长时间下载、录像）时变化停不下来，最多等 maxWait 就扫一次。
func (l *Library) Watch(stop <-chan struct{}) {
	events := make(chan struct{}, 1)
	changed := func() {
		select {
		case events <- struct{}{}:
		default:
		}
	}
	var w treeWatch
	open := func() {
		if w != nil {
			w.close()
			w = nil
		}
		x, err := openTree(l.Root, changed)
		if err != nil {
			log.Printf("[%s] 无法监控文件变化，改成每 %v 扫一次: %v", l.Name, pollEvery, reason(err))
			return
		}
		w = x
		w.refresh(l.folderPaths())
	}
	defer func() {
		if w != nil {
			w.close()
		}
	}()
	open()
	var last time.Time // 留空：第一次到点一定扫一遍，补上「扫描完到开始监控」之间漏掉的变化
	lost := l.Partial()
	scan := func() {
		last = time.Now()
		err := l.Scan()
		if err == nil && (lost || w == nil || !w.alive()) {
			// 文件夹刚回来（盘插上了）或监控断了：旧的监控可能还挂在原来的位置上，重新打开；中间漏掉的变化再扫一次补上
			open()
			err = l.Scan()
		} else if w != nil {
			w.refresh(l.folderPaths())
		}
		lost = err != nil
	}
	var fire <-chan time.Time
	var first time.Time // 还没扫描的第一个变化是什么时候来的
	tick := time.NewTicker(pollEvery)
	defer tick.Stop()
	for {
		select {
		case <-stop:
			return
		case <-events:
			if fire == nil {
				first = time.Now()
			}
			fire = time.After(max(0, min(debounce, maxWait-time.Since(first))))
		case <-fire:
			fire = nil
			scan()
		case <-tick.C:
			if lost || l.Partial() || w == nil || !w.alive() || !w.reliable() || time.Since(last) >= fullEvery {
				scan()
			}
		}
	}
}

func (l *Library) folderPaths() []string {
	s := l.snap.Load()
	out := make([]string, 0, len(s.folders))
	for rel := range s.folders {
		if abs, err := l.Abs(rel); err == nil {
			out = append(out, abs)
		}
	}
	return out
}

// skipRel 判断变化是不是发生在扫描时跳过的文件夹里（隐藏文件夹、回收站）：那里的变化不用重新扫描。
func skipRel(rel string) bool {
	for _, part := range strings.FieldsFunc(rel, func(r rune) bool { return r == '/' || r == '\\' }) {
		if skipName(part) {
			return true
		}
	}
	return false
}
