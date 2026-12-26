// Package tsmobile 是给安卓 App 用的内置组网（gomobile bind 打包成 aar）。
// App 不用安装 Tailscale、不占 VPN：组网只在 App 进程里，经本机转发端口把 HTTPS 请求送到电脑。
package tsmobile

import (
	"context"
	"encoding/json"
	"io"
	"net"
	"os"
	"path/filepath"
	"sync"
	"time"

	"remoteplayer/server/internal/tailnet"
)

var (
	mu    sync.Mutex
	node  *tailnet.Node
	fwds  = map[string]net.Listener{}
	idleT = 2 * time.Minute
)

// Start 打开组网。dir 存登录状态（App 私有目录），name 是手机型号，用来生成组网里显示的名字。
func Start(dir, name string) error {
	// 安卓 App 进程没有 HOME、TMPDIR：给 Tailscale 内部需要的缓存、临时目录指到 App 私有目录
	for k, sub := range map[string]string{"HOME": "", "TMPDIR": "tmp", "XDG_CACHE_HOME": "cache", "XDG_CONFIG_HOME": "config"} {
		d := filepath.Join(dir, sub)
		_ = os.MkdirAll(d, 0o700)
		_ = os.Setenv(k, d)
	}
	mu.Lock()
	if node == nil {
		node = tailnet.New(dir, tailnet.Hostname(tailnet.PhonePrefix, name))
	}
	n := node
	mu.Unlock()
	return n.Start()
}

// Stop 关闭组网和所有转发（登录状态保留）。
func Stop() {
	mu.Lock()
	n := node
	for k, l := range fwds {
		_ = l.Close()
		delete(fwds, k)
	}
	mu.Unlock()
	if n != nil {
		n.Stop()
	}
}

func current() *tailnet.Node {
	mu.Lock()
	defer mu.Unlock()
	return node
}

// Status 返回 JSON（字段见 tailnet.Status）。
func Status() string {
	n := current()
	st := tailnet.Status{State: "off"}
	if n != nil {
		st = n.Status(context.Background())
	}
	b, _ := json.Marshal(st)
	return string(b)
}

// Login 重新开始登录，之后在 Status 的 authUrl 里取链接。
func Login() error {
	n := current()
	if n == nil {
		return nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	return n.Login(ctx)
}

// Logout 退出登录，这部手机从组网里移除。
func Logout() error {
	n := current()
	if n == nil {
		return nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	if err := n.Logout(ctx); err == nil {
		return nil
	}
	// 连不上 Tailscale 时：在本机删掉登录状态，重新开始（会要求重新登录）
	n.Forget()
	return n.Start()
}

// Forward 返回一个本机端口（127.0.0.1），连上它就等于经组网连到 target（如 "100.64.1.2:8698"）。
// 同一个 target 复用同一个端口。
func Forward(target string) (int, error) {
	mu.Lock()
	defer mu.Unlock()
	if l, ok := fwds[target]; ok {
		return l.Addr().(*net.TCPAddr).Port, nil
	}
	l, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	fwds[target] = l
	go serve(l, target)
	return l.Addr().(*net.TCPAddr).Port, nil
}

func serve(l net.Listener, target string) {
	for {
		c, err := l.Accept()
		if err != nil {
			return
		}
		go pipe(c, target)
	}
}

func pipe(c net.Conn, target string) {
	defer c.Close()
	n := current()
	if n == nil {
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	u, err := n.Dial(ctx, target)
	cancel()
	if err != nil {
		return
	}
	defer u.Close()
	done := make(chan struct{}, 2)
	go func() { _, _ = io.Copy(u, c); closeWrite(u); done <- struct{}{} }()
	go func() { _, _ = io.Copy(c, u); closeWrite(c); done <- struct{}{} }()
	<-done
	<-done
}

func closeWrite(c net.Conn) {
	if cw, ok := c.(interface{ CloseWrite() error }); ok {
		_ = cw.CloseWrite()
	} else {
		_ = c.SetReadDeadline(time.Now().Add(idleT))
	}
}

// SetControlURL 只给调试版用：改连本地测试用的控制服务器。要在 Start 之前调用。
func SetControlURL(u string) { _ = os.Setenv("TS_CONTROL_URL", u) }
