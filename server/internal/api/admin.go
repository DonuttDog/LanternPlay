package api

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/hex"
	"html/template"
	"net"
	"net/http"
	"net/url"
	"slices"
	"strings"
	"time"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/texts"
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
			texts.FailUI(w, http.StatusForbidden, texts.T("admin_local_only"))
			return
		}
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; script-src 'unsafe-inline'; connect-src 'self'")
		w.Header().Set("Cache-Control", "no-store")
		if r.Method == http.MethodPost {
			if err := r.ParseForm(); err != nil || subtle.ConstantTimeCompare([]byte(r.PostForm.Get("csrf")), []byte(adminSecret)) != 1 {
				texts.FailUI(w, http.StatusForbidden, texts.T("page_expired"))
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
		http.Redirect(w, r, "/admin?msg="+url.QueryEscape(texts.In(formMsg(err), texts.UI())), http.StatusSeeOther)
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
			http.Redirect(w, r, "/admin?msg="+url.QueryEscape(texts.In(saveFailed(err), texts.UI()))+"#devices", http.StatusSeeOther)
			return
		}
		if ok {
			http.Redirect(w, r, "/admin?ok="+url.QueryEscape(texts.Now("form_device_removed", "Name", name, "Code", code))+"#devices", http.StatusSeeOther)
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
		http.Redirect(w, r, "/admin?msg="+url.QueryEscape(texts.In(saveFailed(err), texts.UI()))+"#devices", http.StatusSeeOther)
		return
	}
	http.Redirect(w, r, "/admin#devices", http.StatusSeeOther)
}

func ago(unix int64) string {
	if unix == 0 {
		return texts.Now("ago_never")
	}
	d := time.Since(time.Unix(unix, 0))
	switch {
	case d < time.Minute:
		return texts.Now("ago_now")
	case d < time.Hour:
		return texts.Now("ago_minutes", "N", int(d.Minutes()))
	case d < 48*time.Hour:
		return texts.Now("ago_hours", "N", int(d.Hours()))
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

var adminTpl = texts.NewPage(`<!doctype html><html lang="{{lang}}"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>{{t "app"}} · {{t "admin_title"}}</title>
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
<h1>{{t "admin_title"}} <span class="dim">{{.Name}} · v{{.Version}}</span></h1>
{{if .Msg}}<p class="flash bad">{{.Msg}}</p>{{end}}{{if .Ok}}<p class="flash good">{{.Ok}}</p>{{end}}
{{if not .Devices}}<section style="margin-bottom:14px"><b>{{t "admin_first"}}</b>
<p>{{h "admin_first_how" "Name" .Name "Code" (tag "b class=code" .Code)}}<br>
<span class="dim">{{t "admin_first_hint"}}</span></p></section>{{end}}

<h2 id="libs">{{t "admin_libraries"}}</h2>
<section>
{{range .Libs}}{{$lib := .}}
<div style="border-bottom:1px solid var(--line);padding:10px 0">
<div class="row"><b>{{.Name}}</b><span class="dim">{{counts .Folders .Videos .Songs .Images}}</span></div>
<div class="dim"><code>{{.Path}}</code></div>
{{if and (not .ShareAll) (not .ShareWith)}}<div class="warn" style="font-size:13px;margin-top:4px">⚠ {{t "admin_not_shared"}}</div>{{end}}
<form method="post" action="/admin/library" style="display:block;margin-top:8px">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="save">
<div class="row">{{t "name"}} <input type="text" name="name" value="{{.Name}}" style="width:180px"></div>
<div class="row" style="margin-top:6px">{{t "admin_share_with"}}
<label><input type="checkbox" name="shareAll" value="1" {{if .ShareAll}}checked{{end}}> {{t "admin_all_phones"}}</label>
{{range $.Devices}}<label><input type="checkbox" name="dev" value="{{.ID}}" {{if has $lib.ShareWith .ID}}checked{{end}}> {{.Name}}</label>{{end}}
</div>
<div class="row" style="margin-top:6px"><label><input type="checkbox" name="remote" value="1" {{if .Remote}}checked{{end}}> {{t "admin_lib_public"}}</label></div>
<div style="margin-top:6px">{{h "admin_lib_private" "Example" (tag "code" (t "admin_lib_private_example"))}}
<textarea name="private" rows="2" style="width:100%;box-sizing:border-box">{{lines .Private}}</textarea></div>
<button class="primary">{{t "save"}}</button></form>
<form method="post" action="/admin/library" style="display:block;margin:8px 0">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="move">
<div class="row">{{t "admin_moved"}}<input type="text" name="path" placeholder="{{t "admin_new_path"}}" style="width:280px"><label><input type="checkbox" name="force" value="1"> {{t "admin_force"}}</label><button>{{t "admin_change_place"}}</button></div>
<div class="dim">{{t "admin_move_keeps"}}</div></form>
<form method="post" action="/admin/library" onsubmit="return confirm('{{t "admin_lib_remove_ask"}}')">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="remove"><button class="danger">{{t "remove"}}</button></form>
</div>
{{else}}<p class="dim">{{t "admin_no_libraries"}}</p>{{end}}
<form method="post" action="/admin/library" style="display:block;margin-top:14px">
<input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="action" value="add">
<b>{{t "admin_add_folder"}}</b>
<div class="row" style="margin-top:6px"><input type="text" id="addPath" name="path" value="{{.Path}}" placeholder="{{t "admin_path_example"}}" style="width:320px">
<button type="button" id="pick">{{t "admin_browse"}}</button>
<input type="text" name="name" placeholder="{{t "admin_name_optional"}}" style="width:140px">
<button class="primary">{{t "add"}}</button></div>
<div class="dim">{{t "admin_add_hint"}}</div>
</form>
<script>
document.getElementById('pick').onclick=async function(){
  this.disabled=true;this.textContent={{t "admin_browsing"}};
  try{const r=await fetch('/admin/pick',{method:'POST',body:new URLSearchParams({csrf:'{{.CSRF}}'})});
    const p=await r.text();if(r.ok&&p)document.getElementById('addPath').value=p;}
  finally{this.disabled=false;this.textContent={{t "admin_browse"}};}
};
</script>
</section>

<h2>{{t "admin_public"}}</h2>
<section>
<div class="row">
{{if .R.AllowPublic}}<b class="ok">{{t "on"}}</b><span>{{t "admin_public_on"}}</span>
<form method="post" action="/admin/remote"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="public"><input type="hidden" name="on" value="0"><button>{{t "turn_off"}}</button></form>
{{else}}<b class="warn">{{t "off"}}</b><span>{{t "admin_public_off"}}</span>
<form method="post" action="/admin/remote" onsubmit="return confirm('{{t "admin_public_ask" "Port" .R.RemotePort}}')"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="public"><input type="hidden" name="on" value="1"><button class="primary">{{t "admin_public_turn_on"}}</button></form>
{{end}}
</div>
<table style="margin-top:12px">
<tr><th>{{t "admin_https_port"}}</th><td>{{h "admin_https_ports" "Https" (tag "code" .R.RemotePort) "Http" .R.Port}}</td></tr>
<tr><th>{{t "admin_fingerprint"}}</th><td><code>{{short .FP}}…</code> <span class="dim">{{t "admin_fingerprint_hint"}}</span></td></tr>
<tr><th>{{t "admin_ipv6"}}</th><td>{{range .S.IPv6}}<div><code>{{.}}</code></div>{{else}}<span class="warn">{{t "none"}}</span> <span class="dim">{{t "admin_ipv6_none"}}</span>{{end}}</td></tr>
<tr><th>{{t "admin_overlay"}}</th><td>{{range .S.Overlay}}<div><code>{{.}}</code></div>{{else}}<span class="dim">{{t "admin_overlay_none"}}</span>{{end}}</td></tr>
<tr><th>{{t "admin_ipv4"}}</th><td>{{if .S.IPv4}}<code>{{.S.IPv4}}</code> {{end}}<span class="dim">{{with .S.UPnP}}{{text .}}{{end}}</span>
 <form method="post" action="/admin/remote"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="upnp">
 {{if .R.NoUPnP}}<input type="hidden" name="on" value="1"><button>{{t "admin_upnp_on"}}</button>{{else}}<input type="hidden" name="on" value="0"><button>{{t "admin_upnp_off"}}</button>{{end}}</form></td></tr>
<tr><th>{{t "admin_ddns"}}</th><td><span class="dim">{{h "admin_ddns_how" "V6" (tag "code" "{ipv6}") "V4" (tag "code" "{ipv4}")}} {{with .S.DDNS}}{{t "admin_ddns_status" "Status" .}}{{end}}</span>
<form method="post" action="/admin/remote" style="display:block;margin-top:8px"><input type="hidden" name="csrf" value="{{.CSRF}}"><input type="hidden" name="action" value="ddns">
<input type="text" name="ddnsURL" value="{{.R.DDNSURL}}" placeholder="https://dynv6.com/api/update?hostname=xxx.dynv6.net&token=…&ipv6={ipv6}">
<div class="row" style="margin-top:6px"><input type="text" name="ddnsHost" value="{{.R.DDNSHost}}" placeholder="{{t "admin_ddns_host"}}" style="flex:1"><button>{{t "save"}}</button></div></form></td></tr>
</table>
<p class="dim">{{t "admin_public_check" "Port" .R.RemotePort}}</p>
</section>

<h2 id="tailnet">{{t "admin_tailnet"}}</h2>
<section>
<p class="dim">{{t "admin_tailnet_how"}}</p>
{{with .T}}{{if .Available}}
<table>
<tr><th>{{t "status"}}</th><td>{{if .Enabled}}{{with .Text}}{{text .}}{{end}}{{else}}{{t "tailnet_off"}}{{end}}</td></tr>
{{if .Enabled}}{{if .S.AuthURL}}<tr><th>{{t "sign_in"}}</th><td><a href="{{.S.AuthURL}}" target="_blank" rel="noopener">{{t "admin_tailnet_browser"}}</a> <span class="dim">{{t "admin_tailnet_refresh"}}</span></td></tr>{{end}}
{{if .S.IPs}}<tr><th>{{t "this_pc"}}</th><td><code>{{.S.Name}}</code> {{range .S.IPs}}<code>{{.}}</code> {{end}}</td></tr>{{end}}
{{range .S.Peers}}<tr><th>{{if .Online}}{{t "online"}}{{else}}{{t "offline"}}{{end}}</th><td>{{.Name}} <span class="dim">{{.OS}} {{if .Direct}}{{t "direct"}}{{else if .Relay}}{{t "relayed" "Relay" .Relay}}{{end}}</span></td></tr>{{end}}{{end}}
</table>
<form method="post" action="/admin/tailnet"><input type="hidden" name="csrf" value="{{$.CSRF}}">
{{if .Enabled}}<input type="hidden" name="action" value="off"><button>{{t "turn_off"}}</button>{{else}}<input type="hidden" name="action" value="on"><button class="primary">{{t "admin_tailnet_on"}}</button>{{end}}</form>
{{if and .Enabled (eq .S.State "login") (not .S.AuthURL)}}<form method="post" action="/admin/tailnet"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="action" value="login"><button>{{t "admin_tailnet_link"}}</button></form>{{end}}
{{if and .Enabled (eq .S.State "running")}}<form method="post" action="/admin/tailnet" onsubmit="return confirm('{{t "admin_tailnet_logout_ask"}}')"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="action" value="logout"><button class="danger">{{t "sign_out"}}</button></form>{{end}}
{{end}}{{end}}
</section>

<h2 id="devices">{{t "admin_phones"}}</h2>
<section>
<table>
<tr><th>{{t "name"}}</th><th>{{t "admin_last_seen"}}</th><th>{{t "admin_from_public"}}</th><th>{{t "admin_edit_lyrics"}}</th><th></th></tr>
{{range .Devices}}
<tr>
<td><form method="post" action="/admin/device" class="row"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="rename">
<input type="text" name="name" value="{{.Name}}" style="width:150px"><button>{{t "rename"}}</button></form>
<div class="dim">{{t "admin_paired_on" "Date" (date .Created)}}</div></td>
<td>{{ago .LastSeen}}<div class="dim">{{.LastIP}}</div>{{if .LastRemote}}<div class="dim">{{t "admin_last_public" "When" (ago .LastRemote)}}</div>{{end}}</td>
<td><form method="post" action="/admin/device"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="remote">
<input type="hidden" name="on" value="{{if .Remote}}0{{else}}1{{end}}"><label><input type="checkbox" {{if .Remote}}checked{{end}} onchange="this.form.submit()"> {{t "allow"}}</label></form></td>
<td><form method="post" action="/admin/device"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="lyrics">
<input type="hidden" name="on" value="{{if .EditLyrics}}0{{else}}1{{end}}"><label><input type="checkbox" {{if .EditLyrics}}checked{{end}} onchange="this.form.submit()"> {{t "allow"}}</label></form></td>
<td><form method="post" action="/admin/device" onsubmit="return confirm('{{t "admin_phone_remove_ask"}}')"><input type="hidden" name="csrf" value="{{$.CSRF}}"><input type="hidden" name="id" value="{{.ID}}"><input type="hidden" name="action" value="revoke"><button class="danger">{{t "remove"}}</button></form></td>
</tr>
{{else}}<tr><td colspan="5" class="dim">{{t "admin_no_phones"}}</td></tr>{{end}}
</table>
<p class="dim">{{h "admin_phones_hint" "Code" (tag "b" .Code)}}</p>
</section>

<h2>{{t "admin_events"}}</h2>
<section>
{{range .Events}}<div><span class="dim">{{clock .Time}}</span> {{text .Text}}</div>{{else}}<div class="dim">{{t "admin_no_events"}}</div>{{end}}
<p class="dim">{{t "admin_events_hint"}}</p>
</section>
</html>`, template.FuncMap{
	"ago":   ago,
	"short": func(fp string) string { return strings.ToUpper(fp[:min(16, len(fp))]) },
	"date":  func(u int64) string { return time.Unix(u, 0).Format("2006-01-02") },
	"has":   slices.Contains[[]string],
	"lines": func(xs []string) string { return strings.Join(xs, "\n") },
	"clock": func(t time.Time) string { return t.Format("01-02 15:04") },
})
