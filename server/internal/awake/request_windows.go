package awake

import (
	"unsafe"

	"remoteplayer/server/internal/texts"

	"golang.org/x/sys/windows"
)

var (
	kernel32           = windows.NewLazySystemDLL("kernel32.dll")
	powerCreateRequest = kernel32.NewProc("PowerCreateRequest")
	powerSetRequest    = kernel32.NewProc("PowerSetRequest")
	powerClearRequest  = kernel32.NewProc("PowerClearRequest")
)

const (
	contextVersion      = 0
	contextSimpleString = 1
	systemRequired      = 1 // PowerRequestSystemRequired：不自动睡眠，屏幕照常关
)

// reasonContext 对应 REASON_CONTEXT；后面的两个字段是联合体里用不到的部分，只占位置。
type reasonContext struct {
	version uint32
	flags   uint32
	reason  *uint16
	_       [2]uintptr
}

// handle 是这个进程的电源请求，建一次一直用；进程退出（包括被结束）时系统会自动撤掉。只在 Run 的协程里用。
var handle windows.Handle

// request 提出或撤回请求。用电源请求而不是 SetThreadExecutionState：后者跟着线程走，Go 的协程会换线程。
// 管理员运行 powercfg /requests 能看到是谁、为什么不让睡。
func request(on bool) error {
	if handle == 0 {
		reason, err := windows.UTF16PtrFromString(texts.T("awake_reason").In(texts.UI()))
		if err != nil {
			return err
		}
		c := reasonContext{version: contextVersion, flags: contextSimpleString, reason: reason}
		h, _, err := powerCreateRequest.Call(uintptr(unsafe.Pointer(&c)))
		if windows.Handle(h) == windows.InvalidHandle || h == 0 {
			return err
		}
		handle = windows.Handle(h)
	}
	p := powerSetRequest
	if !on {
		p = powerClearRequest
	}
	if ok, _, err := p.Call(uintptr(handle), systemRequired); ok == 0 {
		return err
	}
	return nil
}
