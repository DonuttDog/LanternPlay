// Package tailnet 是内置的 Tailscale 组网节点（tsnet，用户态网络栈，不需要安装 Tailscale、不占 VPN）。
// 电脑端用它在组网上提供 HTTPS 接口；手机端（经 gomobile 打包，见 server/mobile/tsmobile）用它连回电脑。
package tailnet

import (
	"context"
	"errors"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"

	"tailscale.com/envknob"
	"tailscale.com/ipn"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/tsnet"
)

// 主机名前缀：手机按它在组网设备里认出电脑（证书指纹再确认是不是配对的那台）
const (
	PCPrefix    = "remoteplayer-pc-"
	PhonePrefix = "remoteplayer-phone-"
)

// Peer 组网里的一台设备。
type Peer struct {
	Name   string   `json:"name"`
	OS     string   `json:"os"`
	Online bool     `json:"online"`
	IPs    []string `json:"ips"`
	Direct bool     `json:"direct"`          // 正在直连（否则经 Tailscale 中转）
	Relay  string   `json:"relay,omitempty"` // 中转节点所在地区，如 sin、tor
	App    bool     `json:"app"`             // 是 RemotePlayer 内置的节点
	PC     bool     `json:"pc"`              // 是留灯电脑端
}

// Status 节点状态。State：off 关闭 / starting 启动中 / login 需要登录 / approve 等管理员批准 / running 已连接 / error 出错。
type Status struct {
	State   string   `json:"state"`
	AuthURL string   `json:"authUrl,omitempty"`
	Name    string   `json:"name,omitempty"` // 本机在组网里的名字
	IPs     []string `json:"ips,omitempty"`
	Tailnet string   `json:"tailnet,omitempty"` // 组网名（一般是登录邮箱）
	User    string   `json:"user,omitempty"`
	Expiry  int64    `json:"expiry,omitempty"` // 登录到期时间（Unix 秒），0 表示不过期
	Peers   []Peer   `json:"peers,omitempty"`
	Error   string   `json:"error,omitempty"`
	Health  []string `json:"health,omitempty"`
}

// Node 一个内置组网节点。零值不可用，用 New。
type Node struct {
	dir, hostname string

	mu  sync.Mutex
	srv *tsnet.Server
	err error
}

func New(dir, hostname string) *Node { return &Node{dir: dir, hostname: hostname} }

var unsafeChars = regexp.MustCompile(`[^a-z0-9-]+`)

// Hostname 生成组网里显示的名字，如 remoteplayer-pc-study。
func Hostname(prefix, name string) string {
	s := strings.Trim(unsafeChars.ReplaceAllString(strings.ToLower(name), "-"), "-")
	if s == "" {
		s = "device"
	}
	h := prefix + s
	if len(h) > 63 {
		h = strings.TrimRight(h[:63], "-")
	}
	return h
}

// Start 启动节点（已启动则什么也不做）。第一次没登录时，状态会变成 login 并给出登录链接。
func (n *Node) Start() error {
	n.mu.Lock()
	defer n.mu.Unlock()
	if n.srv != nil {
		return nil
	}
	envknob.SetNoLogsNoSupport() // 不把运行日志上传到 Tailscale
	if err := os.MkdirAll(n.dir, 0o700); err != nil {
		n.err = err
		return err
	}
	s := &tsnet.Server{Dir: n.dir, Hostname: n.hostname, Logf: func(string, ...any) {}, UserLogf: func(string, ...any) {}}
	if err := s.Start(); err != nil {
		n.err = err
		return err
	}
	n.srv, n.err = s, nil
	return nil
}

// Stop 关闭节点（登录状态保留在 dir 里，下次打开不用重新登录）。
func (n *Node) Stop() {
	n.mu.Lock()
	s := n.srv
	n.srv = nil
	n.mu.Unlock()
	if s != nil {
		_ = s.Close()
	}
}

func (n *Node) server() *tsnet.Server {
	n.mu.Lock()
	defer n.mu.Unlock()
	return n.srv
}

// Running 节点是否开着（不代表已登录）。
func (n *Node) Running() bool { return n.server() != nil }

// Status 当前状态与组网里的设备。
func (n *Node) Status(ctx context.Context) Status {
	s := n.server()
	if s == nil {
		st := Status{State: "off"}
		n.mu.Lock()
		if n.err != nil {
			st.State, st.Error = "error", n.err.Error()
		}
		n.mu.Unlock()
		return st
	}
	lc, err := s.LocalClient()
	if err != nil {
		return Status{State: "error", Error: err.Error()}
	}
	ctx, cancel := context.WithTimeout(ctx, 3*time.Second)
	defer cancel()
	ps, err := lc.Status(ctx)
	if err != nil {
		return Status{State: "starting"}
	}
	return convert(ps)
}

// ErrOff 是组网没打开时的错误。这个包手机也用，不带译文：要给人看的地方自己换成一句话
var ErrOff = errors.New("tailnet is off")

func convert(ps *ipnstate.Status) Status {
	st := Status{AuthURL: ps.AuthURL, Health: ps.Health}
	switch ps.BackendState {
	case "Running":
		st.State = "running"
	case "NeedsLogin":
		st.State = "login"
	case "NeedsMachineAuth":
		st.State = "approve"
	case "Stopped": // 退出登录后：节点开着但没在运行，要重新登录
		st.State = "login"
	default:
		st.State = "starting"
	}
	for _, ip := range ps.TailscaleIPs {
		st.IPs = append(st.IPs, ip.String())
	}
	if ps.Self != nil {
		st.Name = strings.TrimSuffix(ps.Self.DNSName, ".")
		if ps.Self.KeyExpiry != nil {
			st.Expiry = ps.Self.KeyExpiry.Unix()
		}
		if u, ok := ps.User[ps.Self.UserID]; ok {
			st.User = u.LoginName
		}
	}
	if ps.CurrentTailnet != nil {
		st.Tailnet = ps.CurrentTailnet.Name
	}
	if st.State != "running" {
		return st
	}
	for _, p := range ps.Peer {
		host := strings.ToLower(p.HostName)
		peer := Peer{Name: p.HostName, OS: p.OS, Online: p.Online, Direct: p.CurAddr != "", Relay: p.Relay,
			App: strings.HasPrefix(host, PCPrefix) || strings.HasPrefix(host, PhonePrefix), PC: strings.HasPrefix(host, PCPrefix)}
		if peer.Direct {
			peer.Relay = ""
		}
		for _, ip := range p.TailscaleIPs {
			peer.IPs = append(peer.IPs, ip.String())
		}
		st.Peers = append(st.Peers, peer)
	}
	sort.Slice(st.Peers, func(i, j int) bool {
		a, b := st.Peers[i], st.Peers[j]
		if a.App != b.App {
			return a.App
		}
		if a.Online != b.Online {
			return a.Online
		}
		return a.Name < b.Name
	})
	return st
}

// Login 重新开始登录，返回后在 Status().AuthURL 里取链接。
func (n *Node) Login(ctx context.Context) error {
	s := n.server()
	if s == nil {
		return ErrOff
	}
	lc, err := s.LocalClient()
	if err != nil {
		return err
	}
	// 退出登录或出错后节点可能处于停止状态：先让它重新运行，再要登录链接
	if _, err := lc.EditPrefs(ctx, &ipn.MaskedPrefs{Prefs: ipn.Prefs{WantRunning: true}, WantRunningSet: true}); err != nil {
		return err
	}
	return lc.StartLoginInteractive(ctx)
}

// Forget 在本机删掉登录状态（连不上 Tailscale、无法正常退出登录时用）。节点会被关闭，需要重新 Start。
func (n *Node) Forget() {
	n.Stop()
	_ = os.Remove(filepath.Join(n.dir, "tailscaled.state"))
	_ = os.RemoveAll(filepath.Join(n.dir, "profile-data"))
}

// Logout 退出登录：这台设备从组网里移除，下次要重新登录。
func (n *Node) Logout(ctx context.Context) error {
	s := n.server()
	if s == nil {
		return nil
	}
	lc, err := s.LocalClient()
	if err != nil {
		return err
	}
	return lc.Logout(ctx)
}

// Listen 在组网上监听（如 ":8698"）。节点要先 Start。
func (n *Node) Listen(addr string) (net.Listener, error) {
	s := n.server()
	if s == nil {
		return nil, ErrOff
	}
	return s.Listen("tcp", addr)
}

// Dial 经组网连接 addr（如 "100.101.102.103:8698"）。
func (n *Node) Dial(ctx context.Context, addr string) (net.Conn, error) {
	s := n.server()
	if s == nil {
		return nil, ErrOff
	}
	return s.Dial(ctx, "tcp", addr)
}

// IPs 本节点的组网地址（未连接时为空）。
func (n *Node) IPs() []string {
	s := n.server()
	if s == nil {
		return nil
	}
	v4, v6 := s.TailscaleIPs()
	var out []string
	if v4.IsValid() {
		out = append(out, v4.String())
	}
	if v6.IsValid() {
		out = append(out, v6.String())
	}
	return out
}
