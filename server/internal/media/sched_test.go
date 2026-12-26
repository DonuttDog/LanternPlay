package media

import (
	"context"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

// 同时跑的不超过总名额；后台任务不超过后台名额
func TestSchedulerLimits(t *testing.T) {
	s := newScheduler(3, 1)
	var cur, peak, bgCur, bgPeak atomic.Int32
	var wg sync.WaitGroup
	for i := 0; i < 12; i++ {
		p := prio(i%2 == 0)
		wg.Add(1)
		go func() {
			defer wg.Done()
			rel, err := s.acquire(context.Background(), p)
			if err != nil {
				t.Error(err)
				return
			}
			n := cur.Add(1)
			for o := peak.Load(); n > o && !peak.CompareAndSwap(o, n); o = peak.Load() {
			}
			if p == Background {
				b := bgCur.Add(1)
				for o := bgPeak.Load(); b > o && !bgPeak.CompareAndSwap(o, b); o = bgPeak.Load() {
				}
			}
			time.Sleep(20 * time.Millisecond)
			if p == Background {
				bgCur.Add(-1)
			}
			cur.Add(-1)
			rel()
		}()
	}
	wg.Wait()
	if peak.Load() > 3 || bgPeak.Load() > 1 {
		t.Fatalf("超过上限：同时 %d 个，其中后台 %d 个", peak.Load(), bgPeak.Load())
	}
}

// 有前台任务在等时，空出来的名额先给前台
func TestForegroundFirst(t *testing.T) {
	s := newScheduler(1, 1)
	hold, _ := s.acquire(context.Background(), Foreground) // 占住唯一的名额
	order := make(chan Prio, 2)
	go func() {
		rel, _ := s.acquire(context.Background(), Background)
		order <- Background
		rel()
	}()
	time.Sleep(30 * time.Millisecond) // 后台先来排队
	go func() {
		rel, _ := s.acquire(context.Background(), Foreground)
		order <- Foreground
		time.Sleep(10 * time.Millisecond)
		rel()
	}()
	time.Sleep(30 * time.Millisecond)
	hold()
	if first := <-order; first != Foreground {
		t.Fatal("后来的前台任务应先拿到名额")
	}
	<-order
}

// 库被移除（ctx 取消）时，排队中的任务放弃，不占名额
func TestQueuedJobGivesUpOnCancel(t *testing.T) {
	s := newScheduler(1, 1)
	hold, _ := s.acquire(context.Background(), Foreground)
	ctx, cancel := context.WithCancel(context.Background())
	errc := make(chan error, 2)
	go func() { _, err := s.acquire(ctx, Background); errc <- err }()
	go func() { _, err := s.acquire(ctx, Foreground); errc <- err }()
	time.Sleep(30 * time.Millisecond)
	cancel()
	for i := 0; i < 2; i++ {
		select {
		case err := <-errc:
			if err == nil {
				t.Fatal("取消后不应拿到名额")
			}
		case <-time.After(time.Second):
			t.Fatal("取消后没有放弃排队")
		}
	}
	hold()
	// 名额都还回来了：前台、后台都能马上拿到
	r1, err := s.acquire(context.Background(), Background)
	if err != nil {
		t.Fatal(err)
	}
	r1()
}
