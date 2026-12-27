package procs

import (
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
	"unsafe"

	"remoteplayer/server/internal/texts"

	"golang.org/x/sys/windows"
)

// Running 列出从 exe 这个文件启动的程序，不算自己。读不到路径的同名程序也列出来，由调用方决定算不算。
func Running(exe string) []Proc {
	want, err := filepath.Abs(exe)
	if err != nil {
		return nil
	}
	snap, err := windows.CreateToolhelp32Snapshot(windows.TH32CS_SNAPPROCESS, 0)
	if err != nil {
		return nil
	}
	defer windows.CloseHandle(snap)
	var out []Proc
	var e windows.ProcessEntry32
	e.Size = uint32(unsafe.Sizeof(e))
	for err = windows.Process32First(snap, &e); err == nil; err = windows.Process32Next(snap, &e) {
		if e.ProcessID == uint32(os.Getpid()) || !strings.EqualFold(windows.UTF16ToString(e.ExeFile[:]), filepath.Base(want)) {
			continue
		}
		if p := imagePath(e.ProcessID); p == "" || strings.EqualFold(p, want) {
			out = append(out, Proc{e.ProcessID, p})
		}
	}
	return out
}

// Stop 关掉从 exe 启动的程序，等它们退出。有窗口的先请它自己关（来得及存东西），grace 过了还在就直接结束。
// 读不到路径的不动：可能是别的用户的，也可能是别处的另一份。
func Stop(exe string, grace time.Duration) error {
	var errs []error
	for _, p := range Running(exe) {
		if p.Path == "" {
			continue
		}
		h, err := windows.OpenProcess(windows.PROCESS_TERMINATE|windows.SYNCHRONIZE, false, p.PID)
		if err != nil {
			if !errors.Is(err, windows.ERROR_INVALID_PARAMETER) { // 刚好已经退出了
				errs = append(errs, err)
			}
			continue
		}
		errs = append(errs, stop(h, p.PID, grace))
		windows.CloseHandle(h)
	}
	return errors.Join(errs...)
}

func stop(h windows.Handle, pid uint32, grace time.Duration) error {
	if grace > 0 {
		dir, err := windows.GetSystemDirectory()
		if err != nil {
			dir = `C:\Windows\System32`
		}
		c := exec.Command(filepath.Join(dir, "taskkill.exe"), "/PID", strconv.Itoa(int(pid))) // 不带 /F 就是请窗口关闭
		c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: windows.CREATE_NO_WINDOW}
		if c.Run() == nil && exited(h, grace) {
			return nil
		}
	}
	if err := windows.TerminateProcess(h, 1); err != nil && !exited(h, 0) {
		return err
	}
	if !exited(h, 10*time.Second) {
		return texts.T("program_stuck")
	}
	return nil
}

func exited(h windows.Handle, wait time.Duration) bool {
	r, err := windows.WaitForSingleObject(h, uint32(wait.Milliseconds()))
	return err == nil && r == windows.WAIT_OBJECT_0
}

func imagePath(pid uint32) string {
	h, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
	if err != nil {
		return ""
	}
	defer windows.CloseHandle(h)
	buf := make([]uint16, windows.MAX_LONG_PATH)
	n := uint32(len(buf))
	if err := windows.QueryFullProcessImageName(h, 0, &buf[0], &n); err != nil {
		return ""
	}
	return windows.UTF16ToString(buf[:n])
}
