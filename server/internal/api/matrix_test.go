package api

import (
	"net/http"
	"os"
	"regexp"
	"strings"
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
)

// 路由 × 身份矩阵：每个接口、每种来路，门禁的结果都要符合预期。
// 路由清单从 api.go 里读出来，新加的接口会自动进矩阵，忘了套鉴权会在这里失败。

type route struct {
	method, path string
	guard        string // open / auth / local
}

func routesFromSource(t *testing.T) []route {
	t.Helper()
	src, err := os.ReadFile("api.go")
	if err != nil {
		t.Fatal(err)
	}
	re := regexp.MustCompile(`mux\.HandleFunc\("(\w+) (/api/[^"]+)", (s\.auth\(|s\.localOnly\()?`)
	var out []route
	for _, m := range re.FindAllStringSubmatch(string(src), -1) {
		g := "open"
		switch m[3] {
		case "s.auth(":
			g = "auth"
		case "s.localOnly(":
			g = "local"
		}
		out = append(out, route{m[1], strings.ReplaceAll(m[2], "{id}", "nope"), g})
	}
	if len(out) < 30 {
		t.Fatalf("只从 api.go 读到 %d 个路由，正则可能失效了", len(out))
	}
	return out
}

// 只有这两个接口不用配对：查看是不是 RemotePlayer、配对本身
var openRoutes = map[string]bool{"/api/info": true, "/api/pair": true}

const (
	msgNoPair    = "未配对或配对已失效"
	msgNoRemote  = "这台手机没有外网访问权限"
	msgLocalOnly = "只能在这台电脑上管理"
	msgHTTPS     = "外网请通过 HTTPS 连接"
	msgPublicOff = "电脑未开启外网访问"
)

var gateMsgs = []string{msgNoPair, msgNoRemote, msgLocalOnly, msgHTTPS, msgPublicOff}

func TestRouteIdentityMatrix(t *testing.T) {
	s, tok := secServer(t)
	s.LocalKey = "k"
	tokNoRemote, _, err := s.Cfg.AddDevice("只在家用")
	if err != nil {
		t.Fatal(err)
	}
	d, _ := s.Cfg.DeviceByToken(tokNoRemote)
	_, _ = s.Cfg.UpdateDevice(d.ID, func(x *config.Device) { x.Remote = false })
	tsHTTP, tsHTTPS := s.Handler(false), s.Handler(true)

	type who struct {
		name       string
		from       string
		token, key string
		https      bool
		publicOn   bool
		expect     func(r route) string // 期望的门禁拒绝信息；"" 表示应放行
	}
	pass := func(route) string { return "" }
	ids := []who{
		{"本机播放器", loop, "", "k", false, false, pass},
		{"本机但没带密钥", loop, "", "", false, false, func(r route) string {
			if r.guard == "open" {
				return ""
			}
			return msgNoPair
		}},
		{"本机带错密钥", loop, "", "wrong", false, false, func(r route) string {
			if r.guard == "open" {
				return ""
			}
			return msgNoPair
		}},
		{"局域网已配对", lanIP, tok, "", false, false, func(r route) string {
			if r.guard == "local" {
				return msgLocalOnly
			}
			return ""
		}},
		{"局域网带本机密钥", lanIP, "", "k", false, false, func(r route) string {
			if r.guard == "open" {
				return ""
			}
			return msgNoPair
		}},
		{"局域网未配对", lanIP, "", "", false, false, func(r route) string {
			if r.guard == "open" {
				return ""
			}
			return msgNoPair
		}},
		{"外网走明文端口", pubIP, tok, "", false, true, func(route) string { return msgHTTPS }},
		{"外网但电脑没开外网", pubIP, tok, "", true, false, func(route) string { return msgPublicOff }},
		{"外网已授权手机", pubIP, tok, "", true, true, func(r route) string {
			if r.guard == "local" {
				return msgLocalOnly
			}
			return ""
		}},
		{"外网没授权的手机", pubIP, tokNoRemote, "", true, true, func(r route) string {
			if r.guard == "open" {
				return ""
			}
			return msgNoRemote
		}},
		{"外网未配对", pubIP, "", "", true, true, func(r route) string {
			if r.guard == "open" {
				return ""
			}
			return msgNoPair
		}},
	}
	routes := routesFromSource(t)
	for _, r := range routes {
		if (r.guard == "open") != openRoutes[r.path] {
			t.Errorf("%s %s 的鉴权方式是 %s：除了 info/pair，所有接口都必须套 s.auth 或 s.localOnly", r.method, r.path, r.guard)
		}
		if strings.HasPrefix(r.path, "/api/admin/") && r.guard != "local" {
			t.Errorf("%s %s 是管理接口，必须用 s.localOnly（只有本机播放器能调）", r.method, r.path)
		}
	}
	for _, id := range ids {
		_ = s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = id.publicOn })
		h := tsHTTP
		if id.https {
			h = tsHTTPS
		}
		for _, r := range routes {
			if r.path == "/api/pair" {
				continue // 配对的来路限制见 TestPairOnlyFromLAN；这里调会累计错误次数
			}
			s.Limiter = guard.NewLimiter() // 每次都用新的限流器，免得失败次数累计成封禁
			target := r.path
			if r.method == "GET" {
				target += "?v=2"
			}
			w := req(h, r.method, target, id.from, id.token, id.key, "")
			body := w.Body.String()
			want := id.expect(r)
			if want != "" {
				if !strings.Contains(body, want) {
					t.Errorf("[%s] %s %s：应被拒绝（%s），实际 %d %s", id.name, r.method, r.path, want, w.Code, body)
				}
				continue
			}
			if w.Code == http.StatusUnauthorized || w.Code == http.StatusTooManyRequests {
				t.Errorf("[%s] %s %s：应放行，实际 %d %s", id.name, r.method, r.path, w.Code, body)
				continue
			}
			for _, m := range gateMsgs {
				if strings.Contains(body, m) {
					t.Errorf("[%s] %s %s：应放行，却被门禁拦下：%s", id.name, r.method, r.path, body)
				}
			}
		}
	}
}
