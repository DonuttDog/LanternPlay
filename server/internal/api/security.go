package api

import (
	"context"
	"crypto/subtle"
	"fmt"
	"log"
	"net"
	"net/http"
	"net/netip"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
)

// client 是一次请求的来源与身份，由 gate / auth 放进 context。
type client struct {
	ip     netip.Addr
	origin guard.Origin
	secure bool          // 是否经 HTTPS
	device config.Device // auth 通过后才有
	local  bool          // 本机桌面播放器（回环 + 本机密钥）
}

// LocalDevice 是本机桌面播放器的身份：不存配置，拥有全部权限。
var LocalDevice = config.Device{ID: "local", Name: "本机播放器", Remote: true, EditLyrics: true}

// isLocalClient：来自回环地址，且带着本次启动写入 local.key 的密钥。
func (s *Server) isLocalClient(c *client, r *http.Request) bool {
	k := r.Header.Get("X-RP-Local")
	return c.origin == guard.Local && s.LocalKey != "" && k != "" &&
		subtle.ConstantTimeCompare([]byte(k), []byte(s.LocalKey)) == 1
}

// TrustedHost 判断请求里的 Host 是不是真的在指这台电脑：IP 地址、localhost、电脑名、设置过的动态域名，
// 以及只在内网里有意义的名字（不带点的，或 .local、.lan 这类后缀）。
//
// 防的是 DNS 重绑定：恶意网页把自己的域名临时解析到 127.0.0.1，浏览器就让它读本机服务的回答，
// 这时 Host 还是它自己的域名。
func (s *Server) TrustedHost(host string) bool {
	h, _, err := net.SplitHostPort(host)
	if err != nil {
		h = host
	}
	h = strings.ToLower(strings.TrimSuffix(strings.Trim(h, "[]"), "."))
	if h == "" {
		return false
	}
	if _, err := netip.ParseAddr(h); err == nil {
		return true
	}
	if !strings.Contains(h, ".") || strings.EqualFold(h, s.Name) {
		return true
	}
	if d := s.Cfg.Remote().DDNSHost; d != "" && strings.EqualFold(h, d) {
		return true
	}
	return slices.ContainsFunc([]string{".local", ".lan", ".home", ".localdomain", ".home.arpa", ".internal", ".ts.net"},
		func(x string) bool { return strings.HasSuffix(h, x) })
}

type ctxKey struct{}

func clientOf(r *http.Request) *client {
	if c, ok := r.Context().Value(ctxKey{}).(*client); ok {
		return c
	}
	ip := guard.ClientIP(r)
	return &client{ip: ip, origin: guard.Classify(ip)}
}

// gate 是每个请求的第一道关：
//  1. 明文 HTTP 端口只服务本机、局域网、组网；公网必须走 HTTPS。
//  2. 被封禁的 IP（错误令牌过多）直接拒绝；公网全局熔断期间，带有效令牌的请求照常放行。
//  3. 公网请求需要电脑上开启“允许外网访问”。
func (s *Server) gate(secure bool, h http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		ip := guard.ClientIP(r)
		c := &client{ip: ip, origin: guard.Classify(ip), secure: secure}
		hd := w.Header()
		hd.Set("X-Content-Type-Options", "nosniff")
		hd.Set("X-Frame-Options", "DENY")
		hd.Set("Referrer-Policy", "no-referrer")
		if c.origin == guard.Public {
			if !secure {
				jsonErr(w, http.StatusForbidden, "外网请通过 HTTPS 连接")
				return
			}
			if !s.Cfg.Remote().AllowPublic {
				jsonErr(w, http.StatusForbidden, "电脑未开启外网访问")
				return
			}
		}
		if blocked, left := s.Limiter.Blocked(ip, c.origin, c.origin == guard.Public && s.Cfg.HasToken(tokenOf(r))); blocked {
			hd.Set("Retry-After", strconv.Itoa(int(left.Seconds())+1))
			jsonErr(w, http.StatusTooManyRequests, "尝试次数过多，已暂时拒绝")
			return
		}
		h.ServeHTTP(w, r.WithContext(context.WithValue(r.Context(), ctxKey{}, c)))
	})
}

// authFail 记录一次失败尝试；达到阈值时封禁并留下安全记录。token 见 [guard.Limiter.Fail]。
func (s *Server) authFail(c *client, what, token string) {
	if s.Limiter.Fail(c.ip, c.origin, token) {
		s.Event(fmt.Sprintf("%s %s 多次%s，已封禁 30 分钟", c.origin, c.ip, what))
	}
}

// auth 校验令牌并检查设备权限。
func (s *Server) auth(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		c := clientOf(r)
		if s.isLocalClient(c, r) {
			c.local, c.device = true, LocalDevice
			h(w, r)
			return
		}
		d, ok := s.Cfg.DeviceByToken(tokenOf(r))
		if !ok {
			s.authFail(c, "使用错误令牌", tokenOf(r))
			jsonErr(w, http.StatusUnauthorized, "未配对或配对已失效")
			return
		}
		if c.origin == guard.Public && !d.Remote {
			jsonErr(w, http.StatusForbidden, "这台手机没有外网访问权限（可在电脑的设备管理里开启）")
			return
		}
		s.Limiter.Success(c.ip)
		if c.origin == guard.Public && time.Now().Unix()-d.LastRemote > 600 {
			s.Event(fmt.Sprintf("「%s」从外网 %s 连接", d.Name, c.ip))
		}
		s.Cfg.Touch(d.ID, c.ip.String(), c.origin == guard.Public)
		c.device = d
		h(s.track(w, r), r)
	}
}

func tokenOf(r *http.Request) string {
	if h := r.Header.Get("Authorization"); strings.HasPrefix(h, "Bearer ") {
		return strings.TrimPrefix(h, "Bearer ")
	}
	return r.URL.Query().Get("token")
}

// ---------- 安全记录（管理页显示最近 50 条） ----------

type event struct {
	Time time.Time
	Text string
}

type eventLog struct {
	mu sync.Mutex
	ev []event
}

func (s *Server) Event(text string) {
	log.Printf("[安全] %s", text)
	s.events.mu.Lock()
	defer s.events.mu.Unlock()
	s.events.ev = append(s.events.ev, event{time.Now(), text})
	if len(s.events.ev) > 50 {
		s.events.ev = s.events.ev[len(s.events.ev)-50:]
	}
}

func (s *Server) recentEvents() []event {
	s.events.mu.Lock()
	defer s.events.mu.Unlock()
	out := make([]event, len(s.events.ev))
	for i, e := range s.events.ev {
		out[len(out)-1-i] = e
	}
	return out
}

// ---------- 转码并发上限（外网下防止被拖垮 CPU/GPU） ----------

const maxTranscodes = 4

func (s *Server) acquireTranscode() bool {
	s.tcMu.Lock()
	defer s.tcMu.Unlock()
	if s.tcActive >= maxTranscodes {
		return false
	}
	s.tcActive++
	return true
}

func (s *Server) releaseTranscode() {
	s.tcMu.Lock()
	s.tcActive--
	s.tcMu.Unlock()
}
