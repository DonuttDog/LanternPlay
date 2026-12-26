package main

import (
	"net"
	"testing"
	"time"
)

// HTTPS 端口启动时被占着，空出来后要能接着用上
func TestListenWhenFree(t *testing.T) {
	busy, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	addr := busy.Addr().String()
	stop := make(chan struct{})
	got := make(chan net.Listener, 1)
	go func() { got <- listenWhenFree(addr, 10*time.Millisecond, stop) }()
	select {
	case <-got:
		t.Fatal("端口还占着，不该返回")
	case <-time.After(100 * time.Millisecond):
	}
	busy.Close()
	select {
	case l := <-got:
		if l == nil {
			t.Fatal("应拿到监听")
		}
		l.Close()
	case <-time.After(3 * time.Second):
		t.Fatal("端口空出来后没有接上")
	}
	close(stop)
	if l := listenWhenFree(addr, time.Hour, stop); l != nil {
		t.Fatal("退出时应放弃")
	}
}
