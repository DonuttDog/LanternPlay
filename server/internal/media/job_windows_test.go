//go:build windows

package media

import (
	"os/exec"
	"testing"
	"unsafe"

	"golang.org/x/sys/windows"
)

// 启动的子进程进了「关闭即结束」的作业对象（服务退出时会被一起结束）
func TestChildProcessJoinsJob(t *testing.T) {
	cmd := exec.Command("ping.exe", "-n", "20", "127.0.0.1")
	if err := StartTracked(cmd); err != nil {
		t.Skip("无法启动 ping：", err)
	}
	defer func() { _ = cmd.Process.Kill(); _ = cmd.Wait() }()
	// JOBOBJECT_BASIC_PROCESS_ID_LIST：两个 DWORD 计数，后面是进程 ID 数组
	var buf struct {
		Assigned, InList uint32
		IDs              [64]uintptr
	}
	if err := windows.QueryInformationJobObject(jobHandle(), windows.JobObjectBasicProcessIdList,
		uintptr(unsafe.Pointer(&buf)), uint32(unsafe.Sizeof(buf)), nil); err != nil {
		t.Fatal(err)
	}
	in := false
	for _, id := range buf.IDs[:buf.InList] {
		in = in || id == uintptr(cmd.Process.Pid)
	}
	if !in {
		t.Fatal("子进程没有进作业对象")
	}
}
