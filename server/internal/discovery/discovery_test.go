package discovery

import (
	"errors"
	"net"
	"testing"
)

type read struct {
	data string
	err  error
}

// fakeConn 依次给出 reads 里的结果，用完后像关掉的连接一样报错
type fakeConn struct {
	reads   []read
	replies int
}

func (f *fakeConn) ReadFromUDP(b []byte) (int, *net.UDPAddr, error) {
	if len(f.reads) == 0 {
		return 0, nil, net.ErrClosed
	}
	r := f.reads[0]
	f.reads = f.reads[1:]
	return copy(b, r.data), &net.UDPAddr{}, r.err
}

func (f *fakeConn) WriteToUDP(b []byte, _ *net.UDPAddr) (int, error) {
	f.replies++
	return len(b), nil
}

// 读一个包出错（Windows 上包太大时会这样）以后，还要接着回应手机
func TestServeSurvivesReadError(t *testing.T) {
	c := &fakeConn{reads: []read{{err: errors.New("message too long")}, {data: "别的程序的广播"}, {data: Probe + "\n"}}}
	serve(c, "PC", 8697)
	if c.replies != 1 {
		t.Fatalf("应回应 1 次，实际 %d 次", c.replies)
	}
}
