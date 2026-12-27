// 留灯电脑端服务：把电脑上的媒体文件夹按目录结构提供给手机 App 和电脑播放器。
package main

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/api"
	"remoteplayer/server/internal/awake"
	"remoteplayer/server/internal/bootstart"
	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/discovery"
	"remoteplayer/server/internal/guard"
	"remoteplayer/server/internal/handover"
	"remoteplayer/server/internal/library"
	"remoteplayer/server/internal/media"
	"remoteplayer/server/internal/playerupdate"
	"remoteplayer/server/internal/progress"
	"remoteplayer/server/internal/remote"
	"remoteplayer/server/internal/tailnet"
	"remoteplayer/server/internal/texts"
	"remoteplayer/server/internal/tlscert"
	"remoteplayer/server/internal/tray"
)

// version 由发布脚本 release.ps1 在编译时写入（-ldflags "-X main.version=x.y.z"，取自仓库根目录的 VERSION）
var version = "dev"

func main() {
	dirFlag := flag.String("dir", "", "配置与缓存目录（默认：安装版在 %LOCALAPPDATA%\\RemotePlayer\\server，解压版在 exe 所在目录）")                       // 不翻：命令行说明
	setupFlag := flag.String("setup", "", "安装程序用：做完一件事就退出，见 setup.go（running、stop、autostart-on、autostart-off、firewall-on、remove）") // 不翻：命令行说明
	noTray := flag.Bool("notray", false, "不显示托盘图标（调试用）")                                                                           // 不翻：命令行说明
	fromPlayer := flag.Bool("player", false, "由电脑播放器启动（不再打开播放器或网页）")                                                               // 不翻：命令行说明
	flag.BoolVar(&background, strings.TrimPrefix(bootstart.Flag, "-"), false, "开机后还没登录时在后台运行（由计划任务启动）：没有托盘图标，不弹窗，登录后让位")           // 不翻：命令行说明
	flag.Parse()

	exe, _ := os.Executable()
	if *setupFlag != "" {
		os.Exit(runSetup(exe, *dirFlag, *setupFlag))
	}
	dir := dataDir(exe)
	if *dirFlag != "" {
		dir, _ = filepath.Abs(*dirFlag)
	}
	_ = os.MkdirAll(dir, 0o755)
	logPath := filepath.Join(dir, "server.log")
	if st, e := os.Stat(logPath); e == nil && st.Size() > 2<<20 { // 超过 2MB 就转存一份，保留上次出错的现场
		_ = os.Rename(logPath, filepath.Join(dir, "server.old.log"))
	}
	for _, p := range []string{logPath, filepath.Join(dir, "server.old.log")} { // 0.18 及以前会把文件名和配对码写进日志
		_ = scrubLog(p)
	}
	logFile, err := os.OpenFile(logPath, os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o644)
	if err == nil {
		// 无窗口模式下 Stdout 不可用，写它会让 MultiWriter 直接中断，所以只在可用时加入
		if _, e := os.Stdout.Stat(); e == nil {
			log.SetOutput(io.MultiWriter(logFile, os.Stdout))
		} else {
			log.SetOutput(logFile)
		}
	}

	var asked <-chan struct{} // 登录后启动的服务要来接手；不是后台运行时一直是 nil
	if background {
		if asked, err = handover.Hold(dir); err != nil {
			fail("fail_background", err)
		}
		go func() {
			<-asked
			log.Printf("已经登录，交给托盘里的留灯")
			time.AfterFunc(8*time.Second, func() { os.Exit(0) }) // 还在扫描、或收拾得太久时也要让出来
		}()
		log.Printf("电脑开机，还没登录，在后台启动")
	} else {
		takeOver(dir)
	}

	_, statErr := os.Stat(filepath.Join(dir, "config.json"))
	firstRun := os.IsNotExist(statErr)
	texts.SetUI(texts.Auto) // 配置读出来之前要弹窗的话，按系统的语言
	cfg, err := config.Load(dir)
	if err != nil {
		fail("fail_config", err)
	}
	texts.SetUI(cfg.Language)

	ln, err := net.Listen("tcp", ":"+strconv.Itoa(cfg.Port))
	if err != nil && !background && takeOver(dir) { // 刚才还没有、这会儿后台那个正好启动了
		ln, err = net.Listen("tcp", ":"+strconv.Itoa(cfg.Port))
	}
	if err != nil {
		if background { // 已经登录、托盘里的先启动了，或者端口被别的程序占着：不算失败，免得计划任务过一会儿又来启动
			log.Printf("没有在后台启动: %v", err)
			os.Exit(0)
		}
		if alreadyRunning(cfg.Port) { // 再次双击启动：直接打开播放器（没有播放器时打开设置页）
			if !*fromPlayer && startPlayer(exe) != nil {
				log.Printf("已经在运行，打开设置页")
				_ = exec.Command("explorer.exe", fmt.Sprintf("http://127.0.0.1:%d/admin", cfg.Port)).Start()
			}
			os.Exit(0)
		}
		fail("fail_start", texts.T("port_busy", "Port", strconv.Itoa(cfg.Port), "File", filepath.Join(dir, "config.json"), "Err", err))
	}

	host, _ := os.Hostname()
	cert, err := tlscert.LoadOrCreate(dir, host)
	if err != nil {
		fail("fail_cert", err)
	}
	rc := cfg.Remote()
	tlsLn, err := net.Listen("tcp", ":"+strconv.Itoa(rc.RemotePort))
	if err != nil { // 只影响外网/组网访问，局域网照常可用
		log.Printf("HTTPS 端口 %d 打不开，稍后再试: %v", rc.RemotePort, err)
		tlsLn = nil
	}

	ffmpeg, ffprobe := media.FindFFmpeg(cfg.FFmpeg, dir, filepath.Dir(exe))
	log.Printf("留灯 %s 启动；%d 个媒体库，ffmpeg=%q", version, len(cfg.LibraryList()), ffmpeg)

	if cfg.Migrated {
		library.MoveLegacyCache(cfg.CacheDir)
	}
	libs := &library.Registry{Cfg: cfg, CacheDir: cfg.CacheDir, DataDir: dir, FFmpeg: ffmpeg, FFprobe: ffprobe, Jobs: cfg.ThumbJobs}
	libs.Start()

	localKey, err := writeLocalKey(cfg.Port)
	if err != nil {
		log.Printf("本机播放器密钥写入失败（桌面播放器将无法连接）: %v", err)
	}
	remoteMgr := remote.New(cfg)
	var keeper awake.Keeper
	srv := &api.Server{Cfg: cfg, Libs: libs,
		Transcoder: &media.Transcoder{FFmpeg: ffmpeg, FFprobe: ffprobe}, Name: host, Version: version, AppDir: filepath.Dir(exe),
		Limiter: guard.NewLimiter(), Remote: remoteMgr, CertFP: cert.Fingerprint, LocalKey: localKey,
		Progress: progress.Open(dir, cfg.CacheDir), Active: keeper.Touch}
	// 明文端口：局域网与组网（公网请求会被拒绝），外加本机状态页与管理页
	mux := http.NewServeMux()
	mux.Handle("/api/", srv.Handler(false))
	mux.Handle("/admin", srv.AdminHandler())
	mux.Handle("/admin/", srv.AdminHandler())
	mux.HandleFunc("GET /{$}", lanOnly(statusPage(cfg, srv)))
	httpSrv := &http.Server{Handler: mux, ReadHeaderTimeout: 10 * time.Second, IdleTimeout: 2 * time.Minute, MaxHeaderBytes: 32 << 10}
	// HTTPS 端口：外网、组网都走它，只有 /api/
	tlsMux := http.NewServeMux()
	tlsMux.Handle("/api/", srv.Handler(true))
	tlsSrv := &http.Server{Handler: tlsMux, TLSConfig: cert.Config(), ReadHeaderTimeout: 10 * time.Second, IdleTimeout: 2 * time.Minute,
		MaxHeaderBytes: 32 << 10, ErrorLog: log.New(io.Discard, "", 0)} // 公网扫描器的握手失败太多，不写日志

	// 内置组网（Tailscale）：在组网上提供同一个 HTTPS 接口，来源地址是组网地址，按「组网」对待
	tn := tailnet.New(filepath.Join(dir, "tailnet"), tailnet.Hostname(tailnet.PCPrefix, host))
	var tnMu sync.Mutex
	srv.Tailnet = &api.Tailnet{Node: tn, Up: func() error {
		tnMu.Lock()
		defer tnMu.Unlock()
		if tn.Running() {
			return nil
		}
		if err := tn.Start(); err != nil {
			log.Printf("内置组网启动失败: %v", err)
			return err
		}
		l, err := tn.Listen(":" + strconv.Itoa(rc.RemotePort))
		if err != nil {
			tn.Stop()
			return err
		}
		go func() { _ = tlsSrv.ServeTLS(l, "", "") }()
		log.Printf("内置组网已打开，HTTPS 端口 %d", rc.RemotePort)
		return nil
	}}
	if rc.Tailnet {
		go func() { _ = srv.Tailnet.Up() }()
	}

	stop := make(chan struct{})
	go discovery.Serve(host, cfg.Port, stop)
	go remoteMgr.Run(stop)
	go keeper.Run(stop)
	go func() {
		if err := httpSrv.Serve(ln); err != nil && err != http.ErrServerClosed {
			log.Printf("HTTP 服务异常: %v", err)
		}
	}()
	if tlsLn == nil {
		srv.Event(texts.T("ev_https_busy", "Port", strconv.Itoa(rc.RemotePort)))
	}
	go func() {
		if tlsLn == nil {
			if tlsLn = listenWhenFree(":"+strconv.Itoa(rc.RemotePort), 15*time.Second, stop); tlsLn == nil {
				return
			}
			srv.Event(texts.T("ev_https_ok", "Port", strconv.Itoa(rc.RemotePort)))
		}
		if err := tlsSrv.ServeTLS(tlsLn, "", ""); err != nil && err != http.ErrServerClosed {
			log.Printf("HTTPS 服务异常: %v", err)
		}
	}()
	log.Printf("HTTPS 端口 %d，证书指纹 %s…，外网访问：%v", rc.RemotePort, cert.Fingerprint[:16], rc.AllowPublic)
	go srv.Transcoder.HasNVENC()
	go watchPlayerUpdate(exe)

	addr := func() string {
		ips := discovery.LANAddrs()
		if len(ips) == 0 {
			return fmt.Sprintf("http://127.0.0.1:%d", cfg.Port)
		}
		return fmt.Sprintf("http://%s:%d", ips[0], cfg.Port)
	}
	log.Printf("手机访问地址 %s", addr())

	shutdown := func() {
		close(stop)
		libs.Stop()
		srv.Progress.Flush()
		ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
		defer cancel()
		_ = httpSrv.Shutdown(ctx)
		_ = tlsSrv.Shutdown(ctx)
		tn.Stop()
		time.Sleep(300 * time.Millisecond) // 留时间删除 UPnP 映射
	}
	if background {
		<-asked
		shutdown()
		return
	}
	if *noTray {
		select {}
	}
	// 第一次运行：打开播放器，在里面加媒体库、看配对码；没有播放器时打开设置页
	if firstRun && !*fromPlayer && startPlayer(exe) != nil {
		_ = exec.Command("explorer.exe", fmt.Sprintf("http://127.0.0.1:%d/admin", cfg.Port)).Start()
	}
	tray.Run(tray.Options{
		StatusURL: fmt.Sprintf("http://127.0.0.1:%d/", cfg.Port),
		AdminURL:  fmt.Sprintf("http://127.0.0.1:%d/admin", cfg.Port),
		Public:    func() bool { return cfg.Remote().AllowPublic },
		SetPublic: func(on bool) { _ = srv.SetPublic(on) },
		LibsURL:   fmt.Sprintf("http://127.0.0.1:%d/admin#libs", cfg.Port),
		Addr:      addr, Code: cfg.Code,
		Rescan:    libs.Rescan,
		ResetPair: func() { _ = cfg.ResetPairing(); log.Printf("已移除所有手机并更换配对码") },
		OnQuit:    shutdown,
		BootStart: bootstart.Enabled, SetBootStart: bootstart.Set,
		OpenPlayer: func() {
			if err := startPlayer(exe); err != nil {
				tray.Alert(texts.Now("app"), texts.Now("no_player", "Path", playerPath(exe)))
			}
		},
		// 媒体库、手机、配对码都在播放器的设置里看：那里会藏起锁着的私密库（网页会列出所有库的名字）
		OpenSettings: func(page string) bool { return startPlayer(exe, "--settings", page) == nil },
	})
}

func playerPath(exe string) string {
	return filepath.Join(filepath.Dir(exe), "desktop", "RemotePlayerDesktop.exe")
}

// startPlayer 打开电脑播放器（已经开着就让它显示到最前，并把 args 交给它）。有放在旁边的新版本时先换上。
func startPlayer(exe string, args ...string) error {
	updatePlayer(exe)
	return exec.Command(playerPath(exe), args...).Start()
}

var (
	playerUpdateMu      sync.Mutex // 托盘「打开播放器」和每分钟的检查可能同时来
	lastPlayerUpdateErr string
)

// updatePlayer 把放在 desktop.new 的新版播放器换上；播放器开着时什么都不做，等下次。
func updatePlayer(exe string) {
	playerUpdateMu.Lock()
	defer playerUpdateMu.Unlock()
	v, err := playerupdate.Apply(filepath.Dir(exe))
	if v != "" {
		log.Printf("电脑播放器已更新到 %s", v)
	}
	if err != nil && !errors.Is(err, playerupdate.ErrBusy) && err.Error() != lastPlayerUpdateErr {
		log.Printf("更新电脑播放器失败（下次再试）：%v", err) // 同样的错只记一次
	}
	if err != nil {
		lastPlayerUpdateErr = err.Error()
	} else {
		lastPlayerUpdateErr = ""
	}
}

// watchPlayerUpdate 每分钟看一次：部署放好新版播放器后，播放器一关就换上。
func watchPlayerUpdate(exe string) {
	for {
		updatePlayer(exe)
		time.Sleep(time.Minute)
	}
}

// writeLocalKey 生成本次启动的本机密钥，写到 %LOCALAPPDATA%\RemotePlayer\local.key（只有当前用户能读）。
// 内容是 {"port":8686,"key":"..."}；桌面播放器读它来证明自己运行在这台电脑、这个用户下。
func writeLocalKey(port int) (string, error) {
	b := make([]byte, 32)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	key := hex.EncodeToString(b)
	dir, err := os.UserCacheDir() // Windows 上就是 %LOCALAPPDATA%
	if err != nil {
		return key, err
	}
	dir = filepath.Join(dir, "RemotePlayer")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return key, err
	}
	body := fmt.Sprintf(`{"port":%d,"key":"%s"}`, port, key)
	return key, os.WriteFile(filepath.Join(dir, "local.key"), []byte(body), 0o600)
}

// listenWhenFree 每隔 every 试一次监听 addr，直到成功；stop 关闭时返回 nil。
// 电脑刚开机、服务刚重启时端口可能还被占着一会儿，不能就此一直不提供 HTTPS：手机在局域网里也要先经它核对证书。
func listenWhenFree(addr string, every time.Duration, stop <-chan struct{}) net.Listener {
	for {
		select {
		case <-stop:
			return nil
		case <-time.After(every):
		}
		if l, err := net.Listen("tcp", addr); err == nil {
			return l
		}
	}
}

// alreadyRunning 判断端口上是不是另一个留灯：状态页里藏着 RemotePlayer 这个标识（改名前的版本也有）。
func alreadyRunning(port int) bool {
	c := http.Client{Timeout: 2 * time.Second}
	resp, err := c.Get(fmt.Sprintf("http://127.0.0.1:%d/", port))
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	b, _ := io.ReadAll(io.LimitReader(resp.Body, 4096))
	return strings.Contains(string(b), "RemotePlayer")
}

// background 表示是开机后还没登录时在后台跑的那个。
var background bool

// takeOver 让开机时在后台跑的服务退出，由现在这个接手。它没在跑时什么都不做。
func takeOver(dir string) bool {
	took, err := handover.TakeOver(dir, 15*time.Second)
	if err != nil {
		log.Printf("接手后台服务失败: %v", err)
	} else if took {
		log.Printf("已从后台服务接手")
	}
	return took
}

// fail 弹窗说明为什么启动不了，然后退出。title 是 texts 里的代号
func fail(title string, err error) {
	log.Printf("%s: %v", texts.T(title), err)
	if background { // 没有人登录，弹出来的窗口看不到，也没人能关
		os.Exit(1)
	}
	tray.Alert(texts.Now("app")+" - "+texts.Now(title), texts.In(err, texts.UI()))
	os.Exit(1)
}

var statusTpl = texts.NewPage(`<!doctype html><html lang="{{lang}}"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><meta name="application-name" content="RemotePlayer"><title>{{t "app"}}</title>
<style>:root{color-scheme:light dark;--bg:#fafafa;--fg:#18191b;--dim:#5e6166;--accent:#835400}
@media(prefers-color-scheme:dark){:root{--bg:#111214;--fg:#edeef0;--dim:#a3a6ab;--accent:#ffc04d}}
body{font-family:system-ui,"Microsoft YaHei",sans-serif;max-width:560px;margin:40px auto;padding:0 16px;color:var(--fg);background:var(--bg)}
.code{font-size:44px;letter-spacing:8px;font-weight:700;color:var(--accent)}td{padding:4px 12px 4px 0}small{color:var(--dim)}</style>
<h2>{{t "status_running"}}</h2>
{{if .Local}}<p>{{t "pairing_code"}}</p><div class="code">{{.Code}}</div>{{else}}<p>{{t "status_code_hidden"}}</p>{{end}}
<table><tr><td>{{t "status_address"}}</td><td>{{range .Addrs}}<div>http://{{.}}:{{$.Port}}</div>{{end}}</td></tr>
{{range .Libs}}<tr><td>{{.Name}}</td><td>{{if $.Local}}{{.Path}}<br>{{end}}<small>{{counts .Folders .Videos .Songs .Images}}</small></td></tr>{{end}}</table>
<p><small>{{t "status_hint"}}</small></p></html>`, nil)

func statusPage(cfg *config.Config, srv *api.Server) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !srv.TrustedHost(r.Host) { // 防 DNS 重绑定：恶意网页不能借自己的域名读到配对码
			texts.Fail(w, r, http.StatusForbidden, texts.T("open_by_ip"))
			return
		}
		w.Header().Set("X-Frame-Options", "DENY")
		w.Header().Set("Cache-Control", "no-store")
		host, _, _ := net.SplitHostPort(r.RemoteAddr)
		ip := net.ParseIP(host)
		local := ip != nil && ip.IsLoopback()
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		_ = statusTpl.Execute(w, map[string]any{
			"Local": local, "Code": cfg.Code(), "Addrs": discovery.LANAddrs(), "Port": cfg.Port,
			"Libs": srv.LibrarySummary(local),
		})
	}
}

// lanOnly 拒绝来自公网的请求（状态页会显示本机地址等信息）。
func lanOnly(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if !guard.Classify(guard.ClientIP(r)).Trusted() {
			http.Error(w, "Forbidden", http.StatusForbidden)
			return
		}
		h(w, r)
	}
}
