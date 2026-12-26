//go:build !windows

package index

import (
	"sync/atomic"

	"github.com/fsnotify/fsnotify"
)

type notifyWatch struct {
	w      *fsnotify.Watcher
	root   string
	dead   atomic.Bool
	missed atomic.Bool
}

func openTree(root string, changed func()) (treeWatch, error) {
	w, err := fsnotify.NewWatcher()
	if err != nil {
		return nil, err
	}
	if err := w.Add(root); err != nil {
		w.Close()
		return nil, err
	}
	n := &notifyWatch{w: w, root: root}
	go func() {
		for {
			select {
			case ev, ok := <-w.Events:
				if !ok {
					return
				}
				if ev.Op == fsnotify.Chmod {
					continue
				}
				if ev.Name == root && ev.Has(fsnotify.Remove|fsnotify.Rename) {
					n.dead.Store(true)
				}
				changed()
			case _, ok := <-w.Errors:
				if !ok {
					return
				}
				changed() // 来不及处理、丢了通知：重新扫一遍
			}
		}
	}()
	return n, nil
}

func (n *notifyWatch) refresh(folders []string) {
	missed := false
	for _, f := range folders {
		if n.w.Add(f) != nil {
			missed = true
		}
	}
	n.missed.Store(missed)
}

func (n *notifyWatch) alive() bool    { return !n.dead.Load() }
func (n *notifyWatch) reliable() bool { return !n.missed.Load() }
func (n *notifyWatch) close()         { _ = n.w.Close() }
