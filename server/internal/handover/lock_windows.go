package handover

import (
	"errors"

	"golang.org/x/sys/windows"
)

// open 以不共享的方式打开，别人就打不开了；句柄关掉时文件自动删除。
func open(p string, disposition uint32) (windows.Handle, error) {
	name, err := windows.UTF16PtrFromString(p)
	if err != nil {
		return 0, err
	}
	return windows.CreateFile(name, windows.GENERIC_READ|windows.DELETE, 0, nil, disposition,
		windows.FILE_ATTRIBUTE_NORMAL|windows.FILE_FLAG_DELETE_ON_CLOSE, 0)
}

func acquire(p string) error {
	_, err := open(p, windows.OPEN_ALWAYS) // 句柄不关：进程退出时系统会关
	if errors.Is(err, windows.ERROR_SHARING_VIOLATION) {
		return ErrRunning
	}
	return err
}

func held(p string) bool {
	h, err := open(p, windows.OPEN_EXISTING)
	if err == nil {
		_ = windows.CloseHandle(h)
		return false
	}
	return errors.Is(err, windows.ERROR_SHARING_VIOLATION)
}
