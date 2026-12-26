package guard

import (
	"net/netip"
	"testing"
	"time"
)

func TestClassify(t *testing.T) {
	cases := map[string]Origin{
		"127.0.0.1":            Local,
		"::1":                  Local,
		"192.168.0.150":        LAN,
		"10.1.2.3":             LAN,
		"172.20.0.5":           LAN,
		"169.254.7.50":         LAN,
		"fe80::1":              LAN,
		"fd7a:115c:a1e0::1":    Overlay,
		"fd00::1":              LAN,
		"100.101.102.103":      Overlay,
		"8.8.8.8":              Public,
		"2606:4700:4700::1111": Public,
		"::ffff:192.168.1.2":   LAN,
		"::ffff:1.2.3.4":       Public,
	}
	for s, want := range cases {
		if got := Classify(netip.MustParseAddr(s)); got != want {
			t.Errorf("%s: got %v want %v", s, got, want)
		}
	}
	if Classify(netip.Addr{}) != Public {
		t.Error("无效地址应按公网处理")
	}
}

func newTest() (*Limiter, *time.Time) {
	l := NewLimiter()
	now := time.Date(2026, 1, 1, 0, 0, 0, 0, time.UTC)
	l.now = func() time.Time { return now }
	return l, &now
}

func TestPerIPBan(t *testing.T) {
	l, now := newTest()
	ip := netip.MustParseAddr("1.2.3.4")
	for i := 0; i < 7; i++ {
		if l.Fail(ip, Public, "") {
			t.Fatal("还没到次数不应封禁")
		}
	}
	if b, _ := l.Blocked(ip, Public, false); b {
		t.Fatal("7 次失败不应封禁")
	}
	if !l.Fail(ip, Public, "") {
		t.Fatal("第 8 次失败应封禁")
	}
	if b, _ := l.Blocked(ip, Public, false); !b {
		t.Fatal("应处于封禁中")
	}
	if b, _ := l.Blocked(netip.MustParseAddr("1.2.3.5"), Public, false); b {
		t.Fatal("其他 IP 不受影响")
	}
	*now = now.Add(31 * time.Minute)
	if b, _ := l.Blocked(ip, Public, false); b {
		t.Fatal("30 分钟后应解封")
	}
}

func TestFailuresExpire(t *testing.T) {
	l, now := newTest()
	ip := netip.MustParseAddr("1.2.3.4")
	for i := 0; i < 7; i++ {
		l.Fail(ip, Public, "")
	}
	*now = now.Add(11 * time.Minute)
	if l.Fail(ip, Public, "") {
		t.Fatal("窗口外的旧失败不应计入")
	}
}

func TestIPv6SamePrefixCountsTogether(t *testing.T) {
	l, _ := newTest()
	for i := 0; i < 8; i++ {
		ip := netip.AddrFrom16([16]byte{0x26, 0x06, 0x47, 0x00, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, byte(i + 1)})
		l.Fail(ip, Public, "")
	}
	if b, _ := l.Blocked(netip.MustParseAddr("2606:4700:0:1::ff"), Public, false); !b {
		t.Fatal("同一 /64 内换地址应一起封禁")
	}
}

func TestGlobalCircuitBreaker(t *testing.T) {
	l, _ := newTest()
	for i := 0; i < 60; i++ {
		l.Fail(netip.AddrFrom4([4]byte{9, 9, byte(i / 7), byte(i)}), Public, "")
	}
	if b, _ := l.Blocked(netip.MustParseAddr("5.5.5.5"), Public, false); !b {
		t.Fatal("公网失败过多时应暂停全部公网访问")
	}
	if b, _ := l.Blocked(netip.MustParseAddr("192.168.0.2"), LAN, false); b {
		t.Fatal("全局熔断不影响局域网")
	}
}

// 本机不封：网页能让本机发错令牌，封了本机就等于谁都能把本机播放器挡住
func TestLocalNeverBanned(t *testing.T) {
	l, _ := newTest()
	ip := netip.MustParseAddr("127.0.0.1")
	for i := 0; i < 100; i++ {
		l.Fail(ip, Local, "")
	}
	if b, _ := l.Blocked(ip, Local, false); b {
		t.Fatal("本机不应被封")
	}
}

// 全局熔断期间，带有效令牌的请求照常放行；单个 IP 的封禁不受影响
func TestCircuitBreakerLetsValidTokenThrough(t *testing.T) {
	l, _ := newTest()
	for i := 0; i < 60; i++ {
		l.Fail(netip.AddrFrom4([4]byte{9, 9, byte(i / 7), byte(i)}), Public, "")
	}
	if b, _ := l.Blocked(netip.MustParseAddr("5.5.5.5"), Public, true); b {
		t.Fatal("熔断时有效令牌应放行")
	}
	bad := netip.MustParseAddr("7.7.7.7")
	for i := 0; i < 8; i++ {
		l.Fail(bad, Public, "")
	}
	if b, _ := l.Blocked(bad, Public, true); !b {
		t.Fatal("单个 IP 的封禁不因令牌有效而解除")
	}
}

// 手机被移除后会拿着旧令牌一次发出好几个请求：同一个令牌只算一次，不能把它封掉、连重新配对都不行
func TestSameTokenCountsOnce(t *testing.T) {
	l, now := newTest()
	ip := netip.MustParseAddr("192.168.1.5")
	for i := 0; i < 100; i++ {
		if l.Fail(ip, LAN, "旧令牌") {
			t.Fatal("反复用同一个旧令牌不应封禁")
		}
	}
	for i := 0; i < 6; i++ {
		if l.Fail(ip, LAN, string(rune('a'+i))) {
			t.Fatal("还没到次数")
		}
	}
	if !l.Fail(ip, LAN, "第八个") {
		t.Fatal("试了 8 个不同的令牌应封禁")
	}
	*now = now.Add(31 * time.Minute)
	for i := 0; i < 7; i++ {
		l.Fail(ip, LAN, "")
	}
	if !l.Fail(ip, LAN, "") {
		t.Fatal("输错配对码每次都算")
	}
}
