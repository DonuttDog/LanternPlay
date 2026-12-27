// Package guard 判断请求来自哪里，并限制错误令牌的反复尝试。
package guard

import (
	"crypto/sha256"
	"net"
	"net/http"
	"net/netip"
	"slices"
	"sync"
	"time"

	"remoteplayer/server/internal/texts"
)

// Origin 是请求来源的网络类别。
type Origin int

const (
	Local   Origin = iota // 本机
	LAN                   // 局域网（私有地址、链路本地、IPv6 ULA）
	Overlay               // 异地组网（Tailscale / NetBird / EasyTier 等常用 100.64.0.0/10）
	Public                // 公网
)

func (o Origin) String() string {
	return o.Text().String()
}

// Text 是给人看的名字
func (o Origin) Text() *texts.Text {
	return texts.T([...]string{"origin_local", "origin_lan", "origin_tailnet", "origin_public"}[o])
}

// Trusted 表示来自本机、局域网或组网：这些网络本身已有一层准入。
func (o Origin) Trusted() bool { return o != Public }

var (
	cgnat     = netip.MustParsePrefix("100.64.0.0/10")
	tailscale = netip.MustParsePrefix("fd7a:115c:a1e0::/48")
)

// IsOverlay 判断是不是组网地址：Tailscale 的 IPv4（100.64.0.0/10，NetBird 等也用这一段）和 IPv6。
// 「组网」的唯一判定，remote 包也用它。
func IsOverlay(ip netip.Addr) bool {
	ip = ip.Unmap()
	return cgnat.Contains(ip) || tailscale.Contains(ip)
}

// Classify 判断 IP 属于哪类网络。解析不了的按公网处理（更严格）。
func Classify(ip netip.Addr) Origin {
	ip = ip.Unmap()
	switch {
	case !ip.IsValid():
		return Public
	case ip.IsLoopback():
		return Local
	case IsOverlay(ip):
		// 要在 IsPrivate 之前判断：Tailscale 的 IPv6 也落在 ULA fc00::/7 里，但它不是家里的局域网（不能配对）
		return Overlay
	case ip.IsPrivate(), ip.IsLinkLocalUnicast():
		// IsPrivate 含 10/8、172.16/12、192.168/16 与 IPv6 ULA fc00::/7
		return LAN
	}
	return Public
}

// ClientIP 取连接的对端地址。不信任 X-Forwarded-For：本服务不在反向代理后面。
func ClientIP(r *http.Request) netip.Addr {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	ip, _ := netip.ParseAddr(host)
	return ip.Unmap()
}

// Limiter 记录每个 IP 的失败次数：窗口内失败过多就封禁一段时间。
// 另有全局熔断：短时间内来自公网的失败总数过多时，暂停所有公网访问。
type Limiter struct {
	PerIP     int           // 窗口内允许的失败次数
	Window    time.Duration // 统计窗口
	Ban       time.Duration // 单个 IP 封禁时长
	GlobalMax int           // 窗口内公网失败总数上限
	GlobalBan time.Duration // 全局熔断时长

	mu          sync.Mutex
	ips         map[netip.Addr]*entry
	globalFails []failure
	globalUntil time.Time
	now         func() time.Time
}

type failure struct {
	at   time.Time
	what [32]byte // 试的是什么（哈希）；全 0 表示不区分
}

type entry struct {
	fails []failure
	until time.Time
}

// NewLimiter 返回默认参数：10 分钟内错 8 次封 30 分钟；公网 10 分钟错 60 次全部暂停 15 分钟。
func NewLimiter() *Limiter {
	return &Limiter{PerIP: 8, Window: 10 * time.Minute, Ban: 30 * time.Minute, GlobalMax: 60, GlobalBan: 15 * time.Minute,
		ips: map[netip.Addr]*entry{}, now: time.Now}
}

// 按 IPv6 /64 计数：同一用户换个临时地址不能绕过封禁。
func key(ip netip.Addr) netip.Addr {
	if ip.Is6() && !ip.Is4In6() {
		p, _ := ip.Prefix(64)
		return p.Addr()
	}
	return ip
}

// Blocked 返回该 IP 当前是否被拒绝，以及还剩多久。
//
// 本机从不封禁：浏览器里的网页就能让本机发出带错令牌的请求，封了本机等于让任何网页都能把本机播放器挡在门外；
// 令牌有 192 位，本机试错也没有意义（配对码另有全局锁定）。
// authed（带着有效令牌）时不受全局熔断影响：熔断是为了挡住乱试的人，不能因为别人乱试把你自己的手机也挡在外面。
// 单个 IP 的封禁照旧生效。
func (l *Limiter) Blocked(ip netip.Addr, o Origin, authed bool) (bool, time.Duration) {
	if o == Local {
		return false, 0
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	now := l.now()
	if o == Public && !authed && now.Before(l.globalUntil) {
		return true, l.globalUntil.Sub(now)
	}
	if e := l.ips[key(ip)]; e != nil && now.Before(e.until) {
		return true, e.until.Sub(now)
	}
	return false, 0
}

// Fail 记录一次失败（错误令牌、错误配对码）。返回该 IP 是否因此被封禁。本机不计数（见 Blocked）。
//
// token 是试的令牌；同一 IP 在窗口内反复用同一个错误令牌只算一次：电脑上移除手机或换了配对码后，
// 手机还会拿着旧令牌一次发出好几个请求，不能因此把它封掉、连重新配对都不行。重复试同一个令牌也猜不出别的。
// 不是令牌的失败（配对码）传空串，每次都算。
func (l *Limiter) Fail(ip netip.Addr, o Origin, token string) bool {
	if o == Local {
		return false
	}
	l.mu.Lock()
	defer l.mu.Unlock()
	now := l.now()
	k := key(ip)
	e := l.ips[k]
	if e == nil {
		e = &entry{}
		l.ips[k] = e
	}
	x := failure{at: now}
	e.fails = prune(e.fails, now.Add(-l.Window))
	if token != "" {
		x.what = sha256.Sum256([]byte(token))
		if slices.ContainsFunc(e.fails, func(f failure) bool { return f.what == x.what }) {
			return false
		}
	}
	e.fails = append(e.fails, x)
	banned := false
	if len(e.fails) >= l.PerIP {
		e.until, e.fails, banned = now.Add(l.Ban), nil, true
	}
	if o == Public {
		l.globalFails = append(prune(l.globalFails, now.Add(-l.Window)), x)
		if len(l.globalFails) >= l.GlobalMax {
			l.globalUntil, l.globalFails = now.Add(l.GlobalBan), nil
		}
	}
	// 防止被大量不同 IP 撑爆内存
	if len(l.ips) > 10000 {
		for k, v := range l.ips {
			if now.After(v.until) && len(prune(v.fails, now.Add(-l.Window))) == 0 {
				delete(l.ips, k)
			}
		}
	}
	return banned
}

// Success 清除该 IP 的失败记录。
func (l *Limiter) Success(ip netip.Addr) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if e := l.ips[key(ip)]; e != nil && !l.now().Before(e.until) {
		delete(l.ips, key(ip))
	}
}

func prune(ts []failure, after time.Time) []failure {
	i := 0
	for i < len(ts) && ts[i].at.Before(after) {
		i++
	}
	return ts[i:]
}
