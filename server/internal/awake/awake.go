// Package awake 在有人用的时候不让电脑自动睡眠，没人用了就放开。
// 只拦「闲置太久自动睡眠」：屏幕照常关，用户自己点睡眠、合上盖子也照常睡。
package awake

import (
	"log"
	"sync/atomic"
	"time"
)

// Hold 是最后一次传数据之后还等多久才放开。要够长：一首歌、一本书是一次取完的，听着看着的时候并没有新请求；
// 视频暂停一会儿也不该连不上。
const Hold = 30 * time.Minute

const checkEvery = 10 * time.Second

// Keeper 记着最近一次有人用是什么时候。零值可用，要另外起一个协程跑 Run。
type Keeper struct {
	last atomic.Int64 // Unix 纳秒，0 表示还没有人用过
}

// Touch 表示现在有人在用。每发一块数据都会调，所以只记个时间。
func (k *Keeper) Touch() { k.last.Store(time.Now().UnixNano()) }

func (k *Keeper) busy(now time.Time) bool {
	t := k.last.Load()
	return t != 0 && now.Sub(time.Unix(0, t)) < Hold
}

// Run 按有没有人在用，向系统提出或撤回「别睡」的请求，直到 stop 关闭。
func (k *Keeper) Run(stop <-chan struct{}) {
	tick := time.NewTicker(checkEvery)
	defer tick.Stop()
	k.run(tick.C, stop, request)
}

func (k *Keeper) run(tick <-chan time.Time, stop <-chan struct{}, request func(on bool) error) {
	held, failed := false, false
	for {
		select {
		case <-stop:
			if held {
				_ = request(false)
			}
			return
		case now := <-tick:
			want := k.busy(now)
			if want == held {
				continue
			}
			if err := request(want); err != nil {
				if !failed { // 同样的错只记一次，下次照样再试
					log.Printf("[电源] 没能让电脑在使用时保持唤醒: %v", err)
				}
				failed = true
				continue
			}
			held, failed = want, false
			if held {
				log.Printf("[电源] 手机在用，先不让电脑自动睡眠")
			} else {
				log.Printf("[电源] %d 分钟没有人用，电脑可以照常睡眠了", int(Hold.Minutes()))
			}
		}
	}
}
