package media

import (
	"context"
	"errors"
	"os"
	"sync"

	"remoteplayer/server/internal/index"
)

// ErrGone 表示要图的请求已经取消（列表里滑走了），排队时就放弃了，没有生成。不是文件的问题，不能记成失败。
var ErrGone = errors.New("请求已取消") // 不翻：只进日志

// flight 让同一个键同时只跑一次，后来的等前面的结果。
type flight struct {
	mu sync.Mutex
	m  map[string]*call
}

type call struct {
	done chan struct{}
	err  error
}

// do 跑 f，或者等正在跑的那次。req 取消时不再等，返回 ErrGone；正在跑的那次因为它自己的请求取消而放弃时，由等着的接手重跑。
func (g *flight) do(req context.Context, key string, f func() error) error {
	for {
		g.mu.Lock()
		c := g.m[key]
		if c == nil {
			if g.m == nil {
				g.m = map[string]*call{}
			}
			c = &call{done: make(chan struct{})}
			g.m[key] = c
			g.mu.Unlock()
			defer func() {
				g.mu.Lock()
				delete(g.m, key)
				g.mu.Unlock()
				close(c.done)
			}()
			c.err = f()
			return c.err
		}
		g.mu.Unlock()
		select {
		case <-c.done:
			if !errors.Is(c.err, ErrGone) {
				return c.err
			}
		case <-req.Done():
			return ErrGone
		}
	}
}

// backlog 是后台要生成的文件。每次扫描后用 set 整份换掉，所以不会重复堆积，也不会再去处理已经删掉的文件。
type backlog struct {
	mu    sync.Mutex
	files []*index.File
	wake  chan struct{}
}

func newBacklog() *backlog { return &backlog{wake: make(chan struct{}, 1)} }

func (b *backlog) set(files []*index.File) {
	b.mu.Lock()
	b.files = files
	b.mu.Unlock()
	b.poke()
}

func (b *backlog) poke() {
	select {
	case b.wake <- struct{}{}:
	default:
	}
}

// next 取下一个，没有就等；done 关闭时返回 nil。
func (b *backlog) next(done <-chan struct{}) *index.File {
	for {
		select {
		case <-done:
			return nil
		default:
		}
		b.mu.Lock()
		if len(b.files) > 0 {
			f := b.files[0]
			b.files[0] = nil
			b.files = b.files[1:]
			b.mu.Unlock()
			b.poke() // 可能还有别的 worker 在等
			return f
		}
		b.files = nil
		b.mu.Unlock()
		select {
		case <-done:
			return nil
		case <-b.wake:
		}
	}
}

// cachedNames 是缓存目录里已有的文件名：读一次目录，代替每个文件一次 Stat。
func cachedNames(dir string) map[string]bool {
	entries, _ := os.ReadDir(dir)
	out := make(map[string]bool, len(entries))
	for _, e := range entries {
		out[e.Name()] = true
	}
	return out
}
