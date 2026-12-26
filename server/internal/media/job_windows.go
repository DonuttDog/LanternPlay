//go:build windows

package media

import (
	"log"
	"os/exec"
	"sync"
	"unsafe"

	"golang.org/x/sys/windows"
)

// 作业对象：设了 KILL_ON_JOB_CLOSE，句柄只在本进程里，进程一退出（哪怕被任务管理器结束）
// 系统关掉句柄时就会结束里面所有的 ffmpeg。不把服务自己放进去，免得它启动的电脑播放器也被连带结束。
var (
	jobOnce sync.Once
	job     windows.Handle
)

func jobHandle() windows.Handle {
	jobOnce.Do(func() {
		h, err := windows.CreateJobObject(nil, nil)
		if err != nil {
			log.Printf("[ffmpeg] 创建作业对象失败（退出时可能留下 ffmpeg）: %v", err)
			return
		}
		var info windows.JOBOBJECT_EXTENDED_LIMIT_INFORMATION
		info.BasicLimitInformation.LimitFlags = windows.JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
		if _, err := windows.SetInformationJobObject(h, windows.JobObjectExtendedLimitInformation,
			uintptr(unsafe.Pointer(&info)), uint32(unsafe.Sizeof(info))); err != nil {
			log.Printf("[ffmpeg] 设置作业对象失败: %v", err)
			_ = windows.CloseHandle(h)
			return
		}
		job = h
	})
	return job
}

func track(cmd *exec.Cmd) {
	j := jobHandle()
	if j == 0 || cmd.Process == nil {
		return
	}
	p, err := windows.OpenProcess(windows.PROCESS_SET_QUOTA|windows.PROCESS_TERMINATE, false, uint32(cmd.Process.Pid))
	if err != nil {
		return // 已经跑完了
	}
	defer windows.CloseHandle(p)
	_ = windows.AssignProcessToJobObject(j, p)
}
