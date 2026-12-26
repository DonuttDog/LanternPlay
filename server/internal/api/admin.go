package api

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/hex"
	"fmt"
	"html/template"
	"net"
	"net/http"
	"net/url"
	"slices"
	"strings"
	"time"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
)

// 管理页：只在电脑本机打开（托盘 →「设备与远程访问」）。
// 防护：只接受环回地址；校验 Host 防 DNS 重绑定；所有修改都要带本次启动随机生成的 CSRF 令牌。

var adminSecret = func() string {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}()

func (s *Server) AdminHandler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /admin", s.adminPage)
	mux.HandleFunc("POST /admin/remote", s.adminRemote)
	mux.HandleFunc("POST /admin/device", s.adminDevice)
	mux.HandleFunc("POST /admin/library", s.adminLibraryForm)
	mux.HandleFunc("POST /admin/pick", s.adminPickFolder)
	mux.HandleFunc("POST /admin/tailnet", s.adminTailnet)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if guard.Classify(guard.ClientIP(r)) != guard.Local || !localHost(r.Host) {
			http.Error(w, "管理页只能在电脑本机打开", http.StatusForbidden)
			return
		}
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; script-src 'unsafe-inline'; connect-src 'self'")
		w.Header().Set("Cache-Control", "no-store")
		if r.Method == http.MethodPost {
			if err := r.ParseForm(); err != nil || subtle.ConstantTimeCompare([]byte(r.PostForm.Get("csrf")), []byte(adminSecret)) != 1 {
				http.Error(w, "页面已过期，请刷新后重试", http.StatusForbidden)
				return
			}
		}
		mux.ServeHTTP(w, r)
	})
}

func localHost(host string) bool {
	h, _, err := net.SplitHostPort(host)
	if err != nil {
		h = host
	}
	return h == "127.0.0.1" || h == "localhost" || h == "::1" || h == "[::1]"
}

func (s *Server) adminRemote(w http.ResponseWriter, r *http.Request) {
	f := r.PostForm
	var err error
	if f.Get("action") == "public" {
		err = s.SetPublic(f.Get("on") == "1")
	} else {
		err = s.Cfg.SetRemote(func(c *config.Config) {
			switch f.Get("action") {
			case "upnp":
				c.NoUPnP = f.Get("on") != "1"
			case "ddns":
				c.DDNSURL = strings.TrimSpace(f.Get("ddnsURL"))
				c.DDNSHost = strings.TrimSpace(f.Get("ddnsHost"))
			}
		})
		s.Remote.Kick()
	}
	if err != nil {
		http.Redirect(w, r, "/admin?msg="+url.QueryEscape(formMsg(err)), http.StatusSeeOther)
		return
	}
	http.Redirect(w, r, "/admin", http.StatusSeeOther)
}

func (s *Server) adminDevice(w http.ResponseWriter, r *http.Request) {
	f := r.PostForm
	id := f.Get("id")
	var err error
	switch f.Get("action") {
	case "revoke":
		name, code, ok, err := s.revokeDevice(id)
		if err != nil {
			http.Redirect(w, r, "/admin?msg="+url.QueryEscape(saveFailed(err))+"#devices", http.StatusSeeOther)
			return
		}
		if ok {
			http.Redirect(w, r, "/admin?ok="+url.QueryEscape(fmt.Sprintf("已移除「%s」。配对码已换成 %s，旧配对码作废；其他手机不受影响。", name, code))+"#devices", http.StatusSeeOther)
			return
		}
	case "remote":
		on := f.Get("on") == "1"
		_, err = s.updateDevice(id, deviceChange{Remote: &on})
	case "lyrics":
		on := f.Get("on") == "1"
		_, err = s.updateDevice(id, deviceChange{EditLyrics: &on})
	case "rename":
		name := f.Get("name")
		_, err = s.updateDevice(id, deviceChange{Name: &name})
	}
	if err != nil {
		http.Redirect(w, r, "/admin?msg="+url.QueryEscape(saveFailed(err))+"#devices", http.StatusSeeOther)
		return
	}
	http.Redirect(w, r, "/admin#devices", http.StatusSeeOther)
}

func ago(unix int64) string {
	if unix == 0 {
		return "从未"
	}
	d := time.Since(time.Unix(unix, 0))
	switch {
	case d < time.Minute:
		return "刚刚"
	case d < time.Hour:
		return fmt.Sprintf("%d 分钟前", int(d.Minutes()))
	case d < 48*time.Hour:
		return fmt.Sprintf("%d 小时前", int(d.Hours()))
	}
	return time.Unix(unix, 0).Format("2006-01-02")
}

func (s *Server) adminPage(w http.ResponseWriter, r *http.Request) {
	rc := s.Cfg.Remote()
	st := s.Remote.State()
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_ = adminTpl.Execute(w, map[string]any{
		"CSRF": adminSecret, "Libs": s.LibrarySummary(true), "Msg": r.URL.Query().Get("msg"), "Ok": r.URL.Query().Get("ok"), "Code": s.Cfg.Code(), "Path": r.URL.Query().Get("path"), "R": rc, "S": st, "FP": s.CertFP, "Devices": s.Cfg.DeviceList(), "Events": s.recentEvents(), "T": s.tailnetView(r),
		"Name": s.Name, "Version": s.Version,
	})
}

var adminTpl = template.Must(template.New("a").Funcs(template.FuncMap{
	"ago":   ago,
	"short": func(fp string) string { return strings.ToUpper(fp[:min(16, len(fp))]) },
	"date":  func(u int64) string { return time.Unix(u, 0).Format("2006-01-02") },
	"has":   slices.Contains[[]string],
	"lines": func(xs []string) string { return strings.Join(xs, "\n") },
	"clock": func(t time.Time) string { return t.Format("01-02 15:04") },
}).Parse(`<!doctype html><html lang="zh"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>留灯 · 媒体库与设备</title>
<style>
:root{color-scheme:light dark;--bg:#fafafa;--card:#fff;--fg:#18191b;--dim:#5e6166;--line:#e5e6e8;--btn:#f0f0f1;--accent:#835400;--on:#fff;--ok:#0a6b33;--warn:#9a4f00;--bad:#b3261e;--badbg:#fde7e7;--okbg:#e5f6ec;--warnbg:#fff1e0}
@media(prefers-color-scheme:dark){:root{--bg:#111214;--card:#1b1c1f;--fg:#edeef0;--dim:#a3a6ab;--line:#33353a;--btn:#27292d;--accent:#ffc04d;--on:#2b1c00;--ok:#7fd6a0;--warn:#f0b56a;--bad:#ffb4ab;--badbg:#43211e;--okbg:#17321f;--warnbg:#3a2814}}
body{font-family:system-ui,"Microsoft YaHei",sans-serif;max-width:860px;margin:32px auto;padding:0 16px;color:var(--fg);background:var(--bg)}
h1{font-size:22px}h2{font-size:17px;margin:28px 0 10px}section{background:var(--card);border-radius:12px;padding:16px 20px}
table{border-collapse:collapse;width:100%}td,th{text-align:left;padding:8px 10px 8px 0;vertical-align:top;font-size:14px}th{color:var(--dim);font-weight:600}
.ok{color:var(--ok)}.warn{color:var(--warn)}.dim{color:var(--dim);font-size:13px}code{background:var(--btn);padding:1px 6px;border-radius:8px}
button{border:0;border-radius:8px;padding:6px 12px;cursor:pointer;color:var(--fg);background:var(--btn)}button.primary{background:var(--accent);color:var(--on)}button.danger{background:var(--badbg);color:var(--bad)}
input[type=text]{padding:6px 8px;border:1px solid var(--line);border-radius:8px;width:100%;box-sizing:border-box;color:var(--fg);background:var(--bg)}
form{display:inline}.flash{padding:10px 14px;border-radius:12px}.flash.bad{background:var(--warnbg);color:var(--warn)}.flash.good{background:var(--okbg);color:var(--ok)}.code{font-size:20px;letter-spacing:3px;color:var(--accent)}
input[type=checkbox]{width:16px;height:16px;vertical-align:-3px;accent-color:var(--accent)}.row{display:flex;gap:10px;align-items:center;flex-wrap:wrap}
</style>
<h1>媒体库与设备 <span class="dim">{{.Name}} · v{{.Version}}</span></h1>
{{if .Msg}}<p class="flash bad">{{.Msg}}</p>{{end}}{{if .Ok}}<p class="flash good">{{.Ok}}</p>{{end}}
{{if not .Devices}}<section style="margin-bottom:14px"><b>第一步：让手机连上这台电脑</b>
<p>手机和电脑连同一个 Wi-Fi，打开留灯 App，它会自动找到「{{.Name}}」，输入配对码 <b class="code">{{.Code}}</b> 即可。<br>
<span class="dim">找不到时，在 App 里手动输入地址（托盘图标菜单里有）。配对后回到这里勾选要共享给它的媒体库。</span></p></section>{{end}}

<h2 id="libs">媒体库</h2>
<section>
{{range .Libs}}{{$lib := .}}
<div style="border-bottom:1px solid var(--line);padding:10px 0">
<div class="row"><b>{{.Name}}</b><span class="dim">{{.Folders}} 个文件夹{{if .Videos}} · {{.Videos}} 个视频{{end}}{{if .Songs}} · {{.Songs}} 首歌{{end}}{{if .Images}} · {{.Images}} 张图片{{end}}</span></div>
<div class="dim"><code>{{.Path}}</code></div>
{{if and (not .ShareAll) (not .ShareWith)}}<div class="warn" style="font-size:13px;margin-top:4px">⚠ 还没有共享给任何手机，手机上看不到这个库。勾选下面的手机后点「保存」。</div>{{end}}
<form method="post" action="/admin/library" style="display:block;margin-top:8px">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="save">
<div class="row">名称 <input type="text" name="name" value="{{.Name}}" style="width:180px"></div>
<div class="row" style="margin-top:6px">共享给：
<label><input type="checkbox" name="shareAll" value="1" {{if .ShareAll}}checked{{end}}> 所有已配对的手机</label>
{{range $.Devices}}<label><input type="checkbox" name="dev" value="{{.ID}}" {{if has $lib.ShareWith .ID}}checked{{end}}> {{.Name}}</label>{{end}}
</div>
<div class="row" style="margin-top:6px"><label><input type="checkbox" name="remote" value="1" {{if .Remote}}checked{{end}}> 允许在外网访问这个库</label></div>
<div style="margin-top:6px">隐藏的子文件夹：手机和外网都看不到，只有这台电脑的播放器能看（每行一个，相对库的路径，例如 <code>私人/旅行</code>）：
<textarea name="private" rows="2" style="width:100%;box-sizing:border-box">{{lines .Private}}</textarea></div>
<button class="primary">保存</button></form>
<form method="post" action="/admin/library" style="display:block;margin:8px 0">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="move">
<div class="row">换了硬盘或移动了文件夹：<input type="text" name="path" placeholder="新的完整路径" style="width:280px"><label><input type="checkbox" name="force" value="1"> 仍然更改</label><button>更改位置</button></div>
<div class="dim">共享设置、播放进度和收藏都会保留。</div></form>
<form method="post" action="/admin/library" onsubmit="return confirm('不再把这个文件夹作为媒体库：不会删除任何文件，但会清除这个库的共享设置和播放进度。确定？')">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="remove"><button class="danger">移除</button></form>
</div>
{{else}}<p class="dim">还没有媒体库</p>{{end}}
<form method="post" action="/admin/library" style="display:block;margin-top:14px">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="action" value="add">
<b>添加文件夹</b>
<div class="row" style="margin-top:6px"><input type="text" id="addPath" name="path" value="{{.Path}}" placeholder="完整路径，例如 D:\动画" style="width:320px">
<button type="button" id="pick">浏览…</button>
<input type="text" name="name" placeholder="名称（可留空）" style="width:140px">
<button class="primary">添加</button></div>
<div class="dim">新库默认不共享给手机，添加后在上面勾选。电脑播放器能看到所有库。</div>
</form>
<script>
document.getElementById('pick').onclick=async function(){
  this.disabled=true;this.textContent='请在弹出的窗口里选择…';
  try{const r=await fetch('/admin/pick',{method:'POST',body:new URLSearchParams({csrf:'{{.CSRF}}'})});
    const p=await r.text();if(r.ok&&p)document.getElementById('addPath').value=p;}
  finally{this.disabled=false;this.textContent='浏览…';}
};
</script>
</section>

<h2>外网访问</h2>
<section>
<div class="row">
{{if .R.AllowPublic}}<b class="ok">已开启</b><span>：已授权的手机可以在外面通过 HTTPS 连回这台电脑。</span>
<form method="post" action="/admin/remote"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="public"><input type="hidden" name="on" value="0"><button>关闭</button></form>
{{else}}<b class="warn">已关闭</b><span>：只能在家里局域网或异地组网（Tailscale 等）中使用。</span>
<form method="post" action="/admin/remote" onsubmit="return confirm('开启后，这台电脑会在公网上开放 HTTPS 端口 {{.R.RemotePort}}（并尝试用 UPnP 在路由器上自动映射）。\n\n只有已配对、并在下方被允许「外网访问」的手机能连进来；其他人只能尝试连接，错误过多会被自动封禁。\n\n确定开启？')"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="public"><input type="hidden" name="on" value="1"><button class="primary">开启外网访问</button></form>
{{end}}
</div>
<table style="margin-top:12px">
<tr><th>HTTPS 端口</th><td><code>{{.R.RemotePort}}</code>（局域网明文端口 {{.R.Port}} 不对外网开放）</td></tr>
<tr><th>证书指纹</th><td><code>{{short .FP}}…</code> <span class="dim">手机配对时已记住，冒充的电脑无法通过校验</span></td></tr>
<tr><th>公网 IPv6</th><td>{{range .S.IPv6}}<div><code>{{.}}</code></div>{{else}}<span class="warn">没有</span> <span class="dim">（宽带未分配 IPv6 时只能用 IPv4 映射或组网）</span>{{end}}</td></tr>
<tr><th>组网地址</th><td>{{range .S.Overlay}}<div><code>{{.}}</code></div>{{else}}<span class="dim">没有（另外装的 Tailscale 等组网软件的地址会显示在这里；内置组网见下方）</span>{{end}}</td></tr>
<tr><th>IPv4（UPnP）</th><td>{{if .S.IPv4}}<code>{{.S.IPv4}}</code> {{end}}<span class="dim">{{.S.UPnP}}</span>
 <form method="post" action="/admin/remote"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="upnp">
 {{if .R.NoUPnP}}<input type="hidden" name="on" value="1"><button>开启自动映射</button>{{else}}<input type="hidden" name="on" value="0"><button>关闭自动映射</button>{{end}}</form></td></tr>
<tr><th>动态域名</th><td><span class="dim">可选。家里 IP 变化后手机仍能找到电脑。支持 dynv6、DuckDNS 等：填更新地址，用 <code>{ipv6}</code> <code>{ipv4}</code> 代表当前地址。状态：{{.S.DDNS}}</span>
<form method="post" action="/admin/remote" style="display:block;margin-top:8px"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="ddns">
<input type="text" name="ddnsURL" value="{{.R.DDNSURL}}" placeholder="https://dynv6.com/api/update?hostname=xxx.dynv6.net&token=…&ipv6={ipv6}">
<div class="row" style="margin-top:6px"><input type="text" name="ddnsHost" value="{{.R.DDNSHost}}" placeholder="域名，例如 xxx.dynv6.net" style="flex:1"><button>保存</button></div></form></td></tr>
</table>
<p class="dim">检查是否能用：手机关掉 Wi-Fi、用流量打开 App，首页显示「远程」即成功。连不上时，多半是路由器或光猫的 IPv6 防火墙拦截了进来的连接，可在路由器里放行 TCP {{.R.RemotePort}}；更简单的办法是用下面的「内置组网」。</p>
</section>

<h2 id="tailnet">在外面也能连（内置组网）</h2>
<section>
<p class="dim">电脑和手机登录同一个免费的 Tailscale 账号后，在任何网络下都能连回这台电脑：不用设置路由器，不用开外网访问，也不用另外安装 Tailscale。详细教程在电脑播放器的「媒体库与手机」里。</p>
{{with .T}}{{if .Available}}
<table>
<tr><th>状态</th><td>{{if .Enabled}}{{.Text}}{{else}}未打开{{end}}</td></tr>
{{if .Enabled}}{{if .S.AuthURL}}<tr><th>登录</th><td><a href="{{.S.AuthURL}}" target="_blank" rel="noopener">在浏览器里登录 Tailscale</a> <span class="dim">登录完成后刷新本页</span></td></tr>{{end}}
{{if .S.IPs}}<tr><th>这台电脑</th><td><code>{{.S.Name}}</code> {{range .S.IPs}}<code>{{.}}</code> {{end}}</td></tr>{{end}}
{{range .S.Peers}}<tr><th>{{if .Online}}在线{{else}}离线{{end}}</th><td>{{.Name}} <span class="dim">{{.OS}} {{if .Direct}}直连{{else if .Relay}}中转 {{.Relay}}{{end}}</span></td></tr>{{end}}{{end}}
</table>
<form method="post" action="/admin/tailnet"><input type="hidden" name="csrf" value="{{$.CSRF}}">
{{if .Enabled}}<input type="hidden" name="action" value="off"><button>关闭</button>{{else}}<input type="hidden" name="action" value="on"><button class="primary">打开内置组网</button>{{end}}</form>
{{if and .Enabled (eq .S.State "login") (not .S.AuthURL)}}<form method="post" action="/admin/tailnet"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="action" value="login"><button>获取登录链接</button></form>{{end}}
{{if and .Enabled (eq .S.State "running")}}<form method="post" action="/admin/tailnet" onsubmit="return confirm('这台电脑会从组网里移除，手机在外面就连不上它了。确定退出登录？')"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="action" value="logout"><button class="danger">退出登录</button></form>{{end}}
{{end}}{{end}}
</section>

<h2 id="devices">已配对的手机</h2>
<section>
<table>
<tr><th>名称</th><th>最近访问</th><th>外网访问</th><th>修改歌词</th><th></th></tr>
{{range .Devices}}
<tr>
<td><form method="post" action="/admin/device" class="row"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="rename">
<input type="text" name="name" value="{{.Name}}" style="width:150px"><button>改名</button></form>
<div class="dim">配对于 {{date .Created}}</div></td>
<td>{{ago .LastSeen}}<div class="dim">{{.LastIP}}</div>{{if .LastRemote}}<div class="dim">外网：{{ago .LastRemote}}</div>{{end}}</td>
<td><form method="post" action="/admin/device"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="remote">
<input type="hidden" name="on" value="{{if .Remote}}0{{else}}1{{end}}"><label><input type="checkbox" {{if .Remote}}checked{{end}} onchange="this.form.submit()"> 允许</label></form></td>
<td><form method="post" action="/admin/device"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="lyrics">
<input type="hidden" name="on" value="{{if .EditLyrics}}0{{else}}1{{end}}"><label><input type="checkbox" {{if .EditLyrics}}checked{{end}} onchange="this.form.submit()"> 允许</label></form></td>
<td><form method="post" action="/admin/device" onsubmit="return confirm('移除后这台手机立即无法访问，配对码也会同时更换（防止它用旧码重新配对）。其他手机不受影响。确定？')"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="revoke"><button class="danger">移除</button></form></td>
</tr>
{{else}}<tr><td colspan="5" class="dim">还没有配对的手机</td></tr>{{end}}
</table>
<p class="dim">勾选即生效。手机丢失时点「移除」，它立即无法再访问。当前配对码：<b>{{.Code}}</b></p>
</section>

<h2>安全记录</h2>
<section>
{{range .Events}}<div><span class="dim">{{clock .Time}}</span> {{.Text}}</div>{{else}}<div class="dim">暂无</div>{{end}}
<p class="dim">同一地址 10 分钟内错 8 次令牌或配对码会被封 30 分钟；外网错误过多时会暂停全部外网访问 15 分钟。</p>
</section>
</html>`))
