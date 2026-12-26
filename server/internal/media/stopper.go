package media

import (
	"context"
	"sync"
)

// stopper 让后台 worker 能停下来：移除媒体库时调用 Close，排队中的任务全部丢弃，正在跑的 ffmpeg 也会被结束。
type stopper struct {
	once   sync.Once
	done   chan struct{}
	ctx    context.Context // Close 时取消：用于 ffmpeg 排队和运行
	cancel context.CancelFunc
}

func newStopper() stopper {
	ctx, cancel := context.WithCancel(context.Background())
	return stopper{done: make(chan struct{}), ctx: ctx, cancel: cancel}
}

// Close 停止后台生成。
func (s *stopper) Close() { s.once.Do(func() { close(s.done); s.cancel() }) }

func (s *stopper) closed() bool {
	select {
	case <-s.done:
		return true
	default:
		return false
	}
}
