// Package discovery 让手机在局域网里自动找到电脑：
// 手机向 UDP 8687 广播 "REMOTEPLAYER_DISCOVER"，服务端回复自身信息（JSON），手机用回包的来源 IP 连接。
package discovery

import (
	"encoding/json"
	"errors"
	"log"
	"net"
	"strings"
	"time"
)

const (
	Port  = 8687
	Probe = "REMOTEPLAYER_DISCOVER"
)

// retryDelay 是读出错后等多久再读：万一是持续的错误，不至于空转
const retryDelay = 50 * time.Millisecond

func Serve(name string, httpPort int, stop <-chan struct{}) {
	conn, err := net.ListenUDP("udp4", &net.UDPAddr{Port: Port})
	if err != nil {
		log.Printf("[发现] 无法监听 UDP %d: %v（手机仍可手动输入地址）", Port, err)
		return
	}
	go func() { <-stop; conn.Close() }()
	serve(conn, name, httpPort)
}

// packetConn 是 *net.UDPConn 里用到的部分，测试里换成会出错的。
type packetConn interface {
	ReadFromUDP(b []byte) (int, *net.UDPAddr, error)
	WriteToUDP(b []byte, addr *net.UDPAddr) (int, error)
}

func serve(conn packetConn, name string, httpPort int) {
	buf := make([]byte, 512)
	for {
		n, addr, err := conn.ReadFromUDP(buf)
		if errors.Is(err, net.ErrClosed) {
			return
		}
		if err != nil {
			// 只是这一个包读不出来：Windows 上收到比 buf 大的包、或上次回复的对方已经关了端口，都会在这里报错。
			// 以前遇到就退出，之后手机再也找不到这台电脑
			time.Sleep(retryDelay)
			continue
		}
		if strings.TrimSpace(string(buf[:n])) == Probe {
			// 附上本机所有局域网地址：多网卡时回包来源 IP 可能是虚拟网卡，手机据此挑同网段的地址
			reply, _ := json.Marshal(map[string]any{"app": "RemotePlayer", "name": name, "port": httpPort, "addrs": LANAddrs()})
			_, _ = conn.WriteToUDP(reply, addr)
		}
	}
}

// LANAddrs 返回本机局域网 IPv4 地址，192.168.* 优先。
func LANAddrs() []string {
	var pri, other []string
	ifaces, _ := net.Interfaces()
	for _, ifc := range ifaces {
		if ifc.Flags&net.FlagUp == 0 || ifc.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, _ := ifc.Addrs()
		for _, a := range addrs {
			ipn, ok := a.(*net.IPNet)
			if !ok || ipn.IP.To4() == nil || !ipn.IP.IsPrivate() {
				continue
			}
			ip := ipn.IP.String()
			if strings.HasPrefix(ip, "192.168.") {
				pri = append(pri, ip)
			} else {
				other = append(other, ip)
			}
		}
	}
	return append(pri, other...)
}
