// Package elevate 以管理员身份运行一个系统程序：系统会弹出管理员确认，用户点「否」就什么都不做。
package elevate

import (
	"errors"
	"path/filepath"
	"runtime"
	"strconv"
	"syscall"
	"unsafe"

	"remoteplayer/server/internal/texts"

	"golang.org/x/sys/windows"
)

// ErrCancelled：用户在系统的管理员确认里点了「否」。
var ErrCancelled = texts.T("elevate_refused")

// shellExecuteInfo 对应 SHELLEXECUTEINFOW。
type shellExecuteInfo struct {
	size       uint32
	mask       uint32
	hwnd       uintptr
	verb       *uint16
	file       *uint16
	parameters *uint16
	directory  *uint16
	show       int32
	instApp    uintptr
	idList     uintptr
	class      *uint16
	keyClass   uintptr
	hotKey     uint32
	icon       uintptr
	process    windows.Handle
}

const (
	seeMaskNoCloseProcess = 0x00000040
	seeMaskNoAsync        = 0x00000100
	seeMaskFlagNoUI       = 0x00000400
	taskTimeout           = 30_000 // 毫秒；从用户点了确认算起
)

var shellExecuteEx = windows.NewLazySystemDLL("shell32.dll").NewProc("ShellExecuteExW")

// Run 以管理员身份运行一个程序，等它结束；退出码不是 0 算失败。
func Run(exe string, args ...string) error {
	runtime.LockOSThread() // 外壳函数要求所在线程初始化过 COM
	defer runtime.UnlockOSThread()
	if err := windows.CoInitializeEx(0, windows.COINIT_APARTMENTTHREADED|windows.COINIT_DISABLE_OLE1DDE); err == nil || err == syscall.Errno(windows.S_FALSE) {
		defer windows.CoUninitialize()
	}
	verb, _ := windows.UTF16PtrFromString("runas")
	file, err := windows.UTF16PtrFromString(exe)
	if err != nil {
		return err
	}
	params, err := windows.UTF16PtrFromString(windows.ComposeCommandLine(args))
	if err != nil {
		return err
	}
	info := shellExecuteInfo{mask: seeMaskNoCloseProcess | seeMaskNoAsync | seeMaskFlagNoUI, verb: verb, file: file, parameters: params, show: windows.SW_HIDE}
	info.size = uint32(unsafe.Sizeof(info))
	if ok, _, err := shellExecuteEx.Call(uintptr(unsafe.Pointer(&info))); ok == 0 {
		if errors.Is(err, windows.ERROR_CANCELLED) {
			return ErrCancelled
		}
		return err
	}
	defer windows.CloseHandle(info.process)
	if r, err := windows.WaitForSingleObject(info.process, taskTimeout); err != nil {
		return err
	} else if r != windows.WAIT_OBJECT_0 {
		return texts.T("elevate_timeout")
	}
	var code uint32
	if err := windows.GetExitCodeProcess(info.process, &code); err != nil {
		return err
	}
	if code != 0 {
		return texts.T("elevate_failed", "Program", filepath.Base(exe), "Code", strconv.Itoa(int(code)))
	}
	return nil
}
