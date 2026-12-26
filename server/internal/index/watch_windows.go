//go:build windows

package index

import (
	"path/filepath"
	"sync"
	"unsafe"

	"golang.org/x/sys/windows"
)

// dirWatch 用 ReadDirectoryChangesW 监控整棵目录树，只打开根目录。
// 以前每个子文件夹各开一个句柄：Windows 不让改名「里面有东西被打开着」的文件夹，用户就改不了上级文件夹的名字。
type dirWatch struct {
	stop   windows.Handle // 事件：通知读取循环退出
	once   sync.Once
	done   chan struct{}
	remote bool
}

func openTree(root string, changed func()) (treeWatch, error) {
	p, err := windows.UTF16PtrFromString(root)
	if err != nil {
		return nil, err
	}
	dir, err := windows.CreateFile(p, windows.FILE_LIST_DIRECTORY,
		windows.FILE_SHARE_READ|windows.FILE_SHARE_WRITE|windows.FILE_SHARE_DELETE, nil,
		windows.OPEN_EXISTING, windows.FILE_FLAG_BACKUP_SEMANTICS|windows.FILE_FLAG_OVERLAPPED, 0)
	if err != nil {
		return nil, err
	}
	ready, err := windows.CreateEvent(nil, 1, 0, nil)
	if err != nil {
		_ = windows.CloseHandle(dir)
		return nil, err
	}
	stop, err := windows.CreateEvent(nil, 1, 0, nil)
	if err != nil {
		_ = windows.CloseHandle(ready)
		_ = windows.CloseHandle(dir)
		return nil, err
	}
	w := &dirWatch{stop: stop, done: make(chan struct{}), remote: isRemote(root)}
	// 第一次读在返回之前发出去：之后的变化就不会漏
	r := &dirRead{dir: dir, ready: ready, buf: make([]uint32, 16<<10)} // 64 KB，网络盘最多只能这么大
	if err := r.start(); err != nil {
		r.close()
		_ = windows.CloseHandle(stop)
		return nil, err
	}
	go w.loop(r, changed)
	return w, nil
}

type dirRead struct {
	dir, ready windows.Handle
	buf        []uint32 // 系统要求按 4 字节对齐
	ov         windows.Overlapped
}

func (r *dirRead) start() error {
	_ = windows.ResetEvent(r.ready)
	r.ov = windows.Overlapped{HEvent: r.ready}
	const mask = windows.FILE_NOTIFY_CHANGE_FILE_NAME | windows.FILE_NOTIFY_CHANGE_DIR_NAME |
		windows.FILE_NOTIFY_CHANGE_SIZE | windows.FILE_NOTIFY_CHANGE_LAST_WRITE
	return windows.ReadDirectoryChanges(r.dir, (*byte)(unsafe.Pointer(&r.buf[0])), uint32(len(r.buf)*4), true, mask, nil, &r.ov, 0)
}

func (r *dirRead) close() {
	_ = windows.CloseHandle(r.dir)
	_ = windows.CloseHandle(r.ready)
}

func (w *dirWatch) loop(r *dirRead, changed func()) {
	defer close(w.done)
	defer r.close()
	for {
		ev, err := windows.WaitForMultipleObjects([]windows.Handle{w.stop, r.ready}, false, windows.INFINITE)
		if err != nil || ev == windows.WAIT_OBJECT_0 {
			// 要等系统真的放开缓冲区再返回，否则它还会往里写
			var n uint32
			_ = windows.CancelIoEx(r.dir, &r.ov)
			_ = windows.GetOverlappedResult(r.dir, &r.ov, &n, true)
			return
		}
		var n uint32
		if windows.GetOverlappedResult(r.dir, &r.ov, &n, false) != nil {
			changed() // 文件夹被删、盘拔了：让扫描去发现，之后重新打开
			return
		}
		// n 为 0：变化太多，缓冲区装不下，具体是什么丢了，整个重扫
		hit := n == 0 || relevant(unsafe.Slice((*byte)(unsafe.Pointer(&r.buf[0])), n))
		err = r.start()
		if hit || err != nil {
			changed()
		}
		if err != nil {
			return
		}
	}
}

// relevant 判断这批变化里有没有要重新扫描的。
func relevant(b []byte) bool {
	for len(b) >= 12 {
		info := (*windows.FileNotifyInformation)(unsafe.Pointer(&b[0]))
		size := 12 + int(info.FileNameLength)
		if size > len(b) {
			return true
		}
		if !skipRel(windows.UTF16ToString(unsafe.Slice(&info.FileName, info.FileNameLength/2))) {
			return true
		}
		if info.NextEntryOffset == 0 || int(info.NextEntryOffset) > len(b) {
			return false
		}
		b = b[info.NextEntryOffset:]
	}
	return false
}

func isRemote(root string) bool {
	vol := filepath.VolumeName(root)
	if len(vol) > 2 { // \\\\server\\share
		return true
	}
	p, err := windows.UTF16PtrFromString(vol + `\`)
	return err == nil && windows.GetDriveType(p) == windows.DRIVE_REMOTE
}

func (w *dirWatch) refresh([]string) {}

func (w *dirWatch) alive() bool {
	select {
	case <-w.done:
		return false
	default:
		return true
	}
}

func (w *dirWatch) reliable() bool { return !w.remote }

func (w *dirWatch) close() {
	w.once.Do(func() {
		_ = windows.SetEvent(w.stop)
		<-w.done
		_ = windows.CloseHandle(w.stop)
	})
}
