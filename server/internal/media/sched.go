package media

import (
	"bytes"
	"context"
	"errors"
	"os/exec"
	"runtime"
	"sync/atomic"
	"time"
)

// 所有 ffmpeg / ffprobe 都经这里启动：
//   - 总并发上限：同时最多 slots 个（转码除外：它是边转边播，不能排队，只登记到作业对象）；
//   - 前台优先：有人在等的（手机正在看的缩略图、图片、封面）先跑；后台预生成最多占 bgSlots 个，
//     有前台任务排队时不再新开后台任务；
//   - 退出不留孤儿：Windows 上每个子进程放进一个「句柄关闭即结束」的作业对象（见 job_windows.go），
//     服务进程退出时（包括被强制结束）系统会把还在跑的 ffmpeg 一起结束。

// Prio 是任务的优先级。
type Prio int

const (
	Foreground Prio = iota // 有人在等结果
	Background             // 预先生成，可以慢慢来
)

func prio(bg bool) Prio {
	if bg {
		return Background
	}
	return Foreground
}

// ErrTimeout 表示 ffmpeg 跑超时被结束（不是文件本身有问题，下次可以再试）。
var ErrTimeout = errors.New("ffmpeg 超时") // 不翻：只进日志

type scheduler struct {
	all     chan struct{}
	bg      chan struct{}
	waiting atomic.Int32 // 正在排队的前台任务数
	running atomic.Int32 // 正在跑的（测试用）
}

func newScheduler(slots, bgSlots int) *scheduler {
	if slots < 1 {
		slots = 1
	}
	if bgSlots < 1 {
		bgSlots = 1
	}
	if bgSlots > slots {
		bgSlots = slots
	}
	return &scheduler{all: make(chan struct{}, slots), bg: make(chan struct{}, bgSlots)}
}

func defaultSlots() int {
	n := runtime.NumCPU() / 2
	return min(max(n, 2), 6)
}

var sched = newScheduler(defaultSlots(), max(defaultSlots()/2, 1))

// acquire 排队拿一个名额；ctx 取消（库被移除）时放弃排队。返回的函数用来归还名额。
func (s *scheduler) acquire(ctx context.Context, p Prio) (func(), error) {
	if p == Foreground {
		s.waiting.Add(1)
		defer s.waiting.Add(-1)
		select {
		case s.all <- struct{}{}:
			s.running.Add(1)
			return func() { s.running.Add(-1); <-s.all }, nil
		case <-ctx.Done():
			return nil, ctx.Err()
		}
	}
	select {
	case s.bg <- struct{}{}:
	case <-ctx.Done():
		return nil, ctx.Err()
	}
	for {
		if s.waiting.Load() == 0 {
			select {
			case s.all <- struct{}{}:
				s.running.Add(1)
				return func() { s.running.Add(-1); <-s.all; <-s.bg }, nil
			default:
			}
		}
		select {
		case <-time.After(50 * time.Millisecond):
		case <-ctx.Done():
			<-s.bg
			return nil, ctx.Err()
		}
	}
}

// runFF 排队后运行 bin args...，返回合并的输出（stdout+stderr）。timeout 从真正开始跑时算起，排队不计。
func runFF(ctx context.Context, p Prio, timeout time.Duration, bin string, args ...string) ([]byte, error) {
	return sched.run(ctx, p, timeout, false, bin, args...)
}

// probeOut 同 runFF，但只返回 stdout（ffprobe 的结果）。
func probeOut(ctx context.Context, p Prio, timeout time.Duration, bin string, args ...string) ([]byte, error) {
	return sched.run(ctx, p, timeout, true, bin, args...)
}

// runFor 同 runFF，但只在有人要的时候才跑：排队时 req 取消（列表里滑走了）就让出位置，返回 ErrGone。
// 已经开始跑的跑完，结果留在缓存里。
func runFor(req, ctx context.Context, p Prio, timeout time.Duration, bin string, args ...string) ([]byte, error) {
	release, err := sched.acquireFor(req, ctx, p)
	if err != nil {
		return nil, err
	}
	defer release()
	return sched.exec(ctx, p, timeout, false, bin, args...)
}

func (s *scheduler) acquireFor(req, ctx context.Context, p Prio) (func(), error) {
	wait, cancel := context.WithCancel(ctx)
	defer cancel()
	stop := context.AfterFunc(req, cancel)
	defer stop()
	release, err := s.acquire(wait, p)
	if err != nil {
		if ctx.Err() == nil {
			return nil, ErrGone
		}
		return nil, err
	}
	if req.Err() != nil { // 名额和取消同时到
		release()
		return nil, ErrGone
	}
	return release, nil
}

func (s *scheduler) run(ctx context.Context, p Prio, timeout time.Duration, stdoutOnly bool, bin string, args ...string) ([]byte, error) {
	release, err := s.acquire(ctx, p)
	if err != nil {
		return nil, err
	}
	defer release()
	return s.exec(ctx, p, timeout, stdoutOnly, bin, args...)
}

// exec 已经拿到名额，直接跑。
func (s *scheduler) exec(ctx context.Context, p Prio, timeout time.Duration, stdoutOnly bool, bin string, args ...string) ([]byte, error) {
	rctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	cmd := exec.CommandContext(rctx, bin, args...)
	if p == Background {
		background(cmd)
	} else {
		foreground(cmd)
	}
	var out bytes.Buffer
	cmd.Stdout = &out
	if !stdoutOnly {
		cmd.Stderr = &out
	}
	if err := cmd.Start(); err != nil {
		return nil, err
	}
	track(cmd)
	err := cmd.Wait()
	if errors.Is(rctx.Err(), context.DeadlineExceeded) {
		return out.Bytes(), ErrTimeout
	}
	if err == nil && ctx.Err() != nil {
		err = ctx.Err()
	}
	return out.Bytes(), err
}

// StartTracked 启动一个不排队的子进程（转码），并登记到作业对象，服务退出时一起结束。
func StartTracked(cmd *exec.Cmd) error {
	if err := cmd.Start(); err != nil {
		return err
	}
	track(cmd)
	return nil
}
