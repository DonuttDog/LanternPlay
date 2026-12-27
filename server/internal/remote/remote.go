// Package remote 负责让手机在外网也能找到这台电脑：
//   - 列出本机的公网 IPv6 地址（家用宽带大多有，手机流量也大多有 IPv6，可直接连）；
//   - 开启“允许外网访问”后，用 UPnP 在路由器上映射 IPv4 端口，并读取外网 IPv4；
//   - 可选：地址变化时请求动态域名（DDNS）更新地址。
package remote

import (
	"context"
	"log"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/huin/goupnp/dcps/internetgateway2"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/texts"
)

// State 是当前的外网可达信息，供管理页和手机读取。
type State struct {
	IPv6    []string    `json:"ipv6"`    // 本机公网 IPv6
	Overlay []string    `json:"overlay"` // 组网地址（Tailscale 等），不用开外网访问也能连
	IPv4    string      `json:"ipv4"`    // 路由器外网 IPv4（UPnP 读到的；运营商 NAT 时为空）
	UPnP    *texts.Text `json:"-"`       // UPnP 映射状态
	DDNS    *texts.Text `json:"-"`       // 动态域名更新状态
	Updated time.Time   `json:"updated"` // 上次检查时间
}

type Manager struct {
	Cfg *config.Config

	mu       sync.Mutex
	st       State
	kick     chan struct{}
	mapped   *mapping
	lastDDNS string // 上次成功提交给 DDNS 的地址组合
}

func New(cfg *config.Config) *Manager {
	return &Manager{Cfg: cfg, kick: make(chan struct{}, 1)}
}

func (m *Manager) State() State {
	m.mu.Lock()
	defer m.mu.Unlock()
	st := m.st
	st.IPv6 = slices.Clone(st.IPv6)
	st.Overlay = slices.Clone(st.Overlay)
	return st
}

// Kick 让后台立即重新检查（设置改变后调用）。
func (m *Manager) Kick() {
	select {
	case m.kick <- struct{}{}:
	default:
	}
}

// Run 每 5 分钟检查一次地址、续租 UPnP 映射、按需更新 DDNS，直到 stop 关闭。
func (m *Manager) Run(stop <-chan struct{}) {
	t := time.NewTicker(5 * time.Minute)
	defer t.Stop()
	for {
		m.refresh()
		select {
		case <-stop:
			m.unmap()
			return
		case <-t.C:
		case <-m.kick:
		}
	}
}

func (m *Manager) refresh() {
	rc := m.Cfg.Remote()
	v6 := PublicIPv6()
	upnp, v4 := texts.T("upnp_public_off"), ""
	if rc.AllowPublic && !rc.NoUPnP {
		upnp, v4 = m.ensureMapping(rc.RemotePort)
	} else {
		m.unmap()
		if rc.AllowPublic {
			upnp = texts.T("upnp_off")
		}
	}
	ddns := texts.T("ddns_none")
	if rc.DDNSURL != "" {
		ddns = m.updateDDNS(rc.DDNSURL, v6, v4)
	}
	m.mu.Lock()
	m.st = State{IPv6: v6, Overlay: OverlayIPs(), IPv4: v4, UPnP: upnp, DDNS: ddns, Updated: time.Now()}
	m.mu.Unlock()
}

// PublicIPv6 返回已启用网卡上的公网 IPv6（排除 ULA、链路本地、Teredo、6to4）。
func PublicIPv6() []string { return localAddrs(IsUsablePublicV6) }

// OverlayIPs 返回组网网卡上的地址：Tailscale（以及 NetBird 等同样使用 100.64.0.0/10 的组网）。
// 手机装了同一个组网后，在任何网络下都能用这些地址连回来，不需要路由器映射。
func OverlayIPs() []string { return localAddrs(IsOverlay) }

// IsOverlay 判断是不是组网地址（判定统一在 guard 里）
func IsOverlay(ip netip.Addr) bool { return guard.IsOverlay(ip) }

func localAddrs(keep func(netip.Addr) bool) []string {
	var out []string
	ifaces, _ := net.Interfaces()
	for _, ifc := range ifaces {
		if ifc.Flags&net.FlagUp == 0 || ifc.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, _ := ifc.Addrs()
		for _, a := range addrs {
			ipn, ok := a.(*net.IPNet)
			if !ok {
				continue
			}
			ip, ok := netip.AddrFromSlice(ipn.IP)
			if !ok || !keep(ip) {
				continue
			}
			out = append(out, ip.String())
		}
	}
	slices.Sort(out)
	return slices.Compact(out)
}

var (
	teredo = netip.MustParsePrefix("2001::/32")
	sixTo4 = netip.MustParsePrefix("2002::/16")
	doc    = netip.MustParsePrefix("2001:db8::/32")
)

// IsUsablePublicV6 判断一个地址能否作为外网直连地址。
func IsUsablePublicV6(ip netip.Addr) bool {
	ip = ip.Unmap()
	return ip.Is6() && ip.IsGlobalUnicast() && guard.Classify(ip) == guard.Public &&
		!teredo.Contains(ip) && !sixTo4.Contains(ip) && !doc.Contains(ip)
}

// ---------- UPnP ----------

type router interface {
	AddPortMappingCtx(ctx context.Context, remoteHost string, extPort uint16, proto string, intPort uint16, intClient string, enabled bool, desc string, lease uint32) error
	DeletePortMappingCtx(ctx context.Context, remoteHost string, extPort uint16, proto string) error
	GetExternalIPAddressCtx(ctx context.Context) (string, error)
}

type mapping struct {
	r     router
	port  uint16
	local string
	host  string // 路由器的地址，用来看本机连向它的地址变了没有
}

func findRouter(ctx context.Context) (router, *url.URL) {
	if cs, _, err := internetgateway2.NewWANIPConnection2ClientsCtx(ctx); err == nil && len(cs) > 0 {
		return cs[0], cs[0].Location
	}
	if cs, _, err := internetgateway2.NewWANIPConnection1ClientsCtx(ctx); err == nil && len(cs) > 0 {
		return cs[0], cs[0].Location
	}
	if cs, _, err := internetgateway2.NewWANPPPConnection1ClientsCtx(ctx); err == nil && len(cs) > 0 {
		return cs[0], cs[0].Location
	}
	return nil, nil
}

// localIPToward 返回连向 host 时本机使用的 IPv4 地址。
func localIPToward(host string) string {
	c, err := net.Dial("udp4", net.JoinHostPort(host, "1900"))
	if err != nil {
		return ""
	}
	defer c.Close()
	return c.LocalAddr().(*net.UDPAddr).IP.String()
}

// 测试里换掉
var (
	localTo  = localIPToward
	discover = findRouter
)

func (m *Manager) ensureMapping(port int) (status *texts.Text, extIP string) {
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	mp := m.mapped
	// 本机换了内网地址（Wi-Fi 换成网线、重新分配）或换了网络：映射还指着旧地址，要删掉重来
	if mp == nil || mp.port != uint16(port) || localTo(mp.host) != mp.local {
		m.unmap()
		r, loc := discover(ctx)
		if r == nil {
			return texts.T("upnp_none"), ""
		}
		local := ""
		if loc != nil {
			local = localTo(loc.Hostname())
		}
		if local == "" {
			return texts.T("upnp_no_local"), ""
		}
		mp = &mapping{r: r, port: uint16(port), local: local, host: loc.Hostname()}
	}
	// 租期 1 小时，每 5 分钟续一次；程序退出时删除
	if err := mp.r.AddPortMappingCtx(ctx, "", mp.port, "TCP", mp.port, mp.local, true, "RemotePlayer", 3600); err != nil {
		m.mapped = nil
		return texts.T("upnp_refused", "Err", shortErr(err)), ""
	}
	m.mapped = mp
	ip, err := mp.r.GetExternalIPAddressCtx(ctx)
	if err != nil {
		return texts.T("upnp_no_ip"), ""
	}
	if a, err := netip.ParseAddr(ip); err != nil || guard.Classify(a) != guard.Public {
		// 路由器外网口拿到的是私有地址或 100.64/10：运营商 NAT，IPv4 无法从外网直连
		return texts.T("upnp_cgnat"), ""
	}
	return texts.T("upnp_ok", "Port", strconv.Itoa(port)), ip
}

func (m *Manager) unmap() {
	mp := m.mapped
	if mp == nil {
		return
	}
	m.mapped = nil
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if err := mp.r.DeletePortMappingCtx(ctx, "", mp.port, "TCP"); err != nil {
		log.Printf("[远程] 删除 UPnP 映射失败: %v", err)
	}
}

// ---------- DDNS ----------

// DDNSRequestURL 把模板里的 {ipv6} {ipv4} 换成当前地址；只允许 https，避免令牌明文传输。
func DDNSRequestURL(tpl string, v6 []string, v4 string) (string, bool) {
	if !strings.HasPrefix(strings.ToLower(tpl), "https://") {
		return "", false
	}
	first := ""
	if len(v6) > 0 {
		first = v6[0]
	}
	r := strings.NewReplacer("{ipv6}", url.QueryEscape(first), "{ipv4}", url.QueryEscape(v4))
	return r.Replace(tpl), true
}

func (m *Manager) updateDDNS(tpl string, v6 []string, v4 string) *texts.Text {
	u, ok := DDNSRequestURL(tpl, v6, v4)
	if !ok {
		return texts.T("ddns_https")
	}
	if u == m.lastDDNS {
		return texts.T("ddns_same")
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
	if err != nil {
		return texts.T("ddns_bad")
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		return texts.T("ddns_net")
	}
	resp.Body.Close()
	if resp.StatusCode/100 != 2 {
		return texts.T("ddns_http", "Code", strconv.Itoa(resp.StatusCode))
	}
	m.lastDDNS = u
	log.Printf("[远程] 动态域名已更新")
	return texts.T("ddns_ok", "Time", time.Now().Format("15:04"))
}

func shortErr(err error) string {
	s := err.Error()
	if r := []rune(s); len(r) > 60 {
		s = string(r[:60]) + "…"
	}
	return s
}
