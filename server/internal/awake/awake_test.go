package awake

import (
	"errors"
	"slices"
	"testing"
	"time"
)

func TestKeeper(t *testing.T) {
	var k Keeper
	var got []bool
	var fail error
	tick, stop, done := make(chan time.Time), make(chan struct{}), make(chan struct{})
	go func() {
		defer close(done)
		k.run(tick, stop, func(on bool) error {
			if fail != nil {
				return fail
			}
			got = append(got, on)
			return nil
		})
	}()
	// 通道没有缓冲：下一次送进去时，上一次一定处理完了
	at := func(d time.Duration) { tick <- time.Now().Add(d) }
	expect := func(what string, want ...bool) {
		t.Helper()
		at(0)
		at(0)
		if !slices.Equal(got, want) {
			t.Fatalf("%s：请求 %v，应为 %v", what, got, want)
		}
	}

	expect("还没有人用过")
	k.Touch()
	at(0)
	at(Hold - time.Minute)
	expect("在用，只提一次", true)
	at(Hold + time.Second) // 最后一次用已经过去很久
	at(Hold + time.Second)
	at(Hold + time.Second)
	if !slices.Equal(got, []bool{true, false}) {
		t.Fatalf("没人用了应放开一次：%v", got)
	}
	expect("又有人用", true, false, true)

	close(stop) // 退出时还占着要放开
	<-done
	if !slices.Equal(got, []bool{true, false, true, false}) {
		t.Fatalf("退出时应放开：%v", got)
	}
}

// 系统没答应时下次要再试，不能当成已经占住了
func TestKeeperRetries(t *testing.T) {
	var k Keeper
	k.Touch()
	calls := 0
	tick, stop, done := make(chan time.Time), make(chan struct{}), make(chan struct{})
	go func() {
		defer close(done)
		k.run(tick, stop, func(bool) error {
			if calls++; calls == 1 {
				return errors.New("不行")
			}
			return nil
		})
	}()
	for range 4 {
		tick <- time.Now()
	}
	close(stop)
	<-done
	if calls != 3 { // 失败一次、成功一次、退出时放开一次
		t.Fatalf("请求了 %d 次", calls)
	}
}

func TestRequest(t *testing.T) {
	for _, on := range []bool{true, false} {
		if err := request(on); err != nil {
			t.Fatalf("request(%v): %v", on, err)
		}
	}
}
