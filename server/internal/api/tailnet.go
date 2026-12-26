package api

import (
	"context"
	"encoding/json"
	"net/http"
	"net/url"
	"time"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/tailnet"
)

// Tailnet 内置组网：Node 是节点，Up 打开它并在组网上提供 HTTPS 接口（由 main 提供）。
type Tailnet struct {
	Node *tailnet.Node
	Up   func() error
}

func (t *Tailnet) ips() []string {
	if t == nil {
		return []string{}
	}
	if ips := t.Node.IPs(); ips != nil {
		return ips
	}
	return []string{}
}

// tailnetState 内置组网的开关、状态和组网里的设备（只有本机能看）。
func (s *Server) tailnetState(w http.ResponseWriter, r *http.Request) {
	st := tailnet.Status{State: "off"}
	if s.Tailnet != nil {
		st = s.Tailnet.Node.Status(r.Context())
	}
	writeJSON(w, map[string]any{"enabled": s.Cfg.Remote().Tailnet, "available": s.Tailnet != nil, "status": st})
}

// tailnetAction：on 打开 / off 关闭 / login 重新登录 / logout 退出登录。
func (s *Server) tailnetAction(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Action string `json:"action"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1024)).Decode(&req); err != nil || s.Tailnet == nil {
		jsonErr(w, http.StatusBadRequest, "请求格式不对")
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 20*time.Second)
	defer cancel()
	var err error
	switch req.Action {
	case "on":
		if err = s.Cfg.SetRemote(func(c *config.Config) { c.Tailnet = true }); err == nil {
			err = s.Tailnet.Up()
		}
		s.Event("已打开内置组网")
	case "off":
		err = s.Cfg.SetRemote(func(c *config.Config) { c.Tailnet = false })
		s.Tailnet.Node.Stop()
		s.Event("已关闭内置组网")
	case "login":
		err = s.Tailnet.Node.Login(ctx)
	case "logout":
		err = s.logoutTailnet(ctx)
		s.Event("内置组网已退出登录")
	default:
		jsonErr(w, http.StatusBadRequest, "未知操作")
		return
	}
	if err != nil {
		jsonErr(w, http.StatusInternalServerError, err.Error())
		return
	}
	writeJSON(w, map[string]bool{"ok": true})
}

// logoutTailnet 退出登录；连不上 Tailscale 时在本机删掉登录状态再重新打开（会要求重新登录）。
func (s *Server) logoutTailnet(ctx context.Context) error {
	if err := s.Tailnet.Node.Logout(ctx); err == nil {
		return nil
	}
	s.Tailnet.Node.Forget()
	if s.Cfg.Remote().Tailnet {
		return s.Tailnet.Up()
	}
	return nil
}

type tailnetView struct {
	Available, Enabled bool
	S                  tailnet.Status
	Text               string
}

func (s *Server) tailnetView(r *http.Request) tailnetView {
	if s.Tailnet == nil {
		return tailnetView{}
	}
	st := s.Tailnet.Node.Status(r.Context())
	text := map[string]string{"off": "未打开", "starting": "正在连接…", "login": "需要登录", "approve": "等待组网管理员批准这台电脑",
		"running": "已连接 · " + st.User, "error": "出错：" + st.Error}[st.State]
	return tailnetView{Available: true, Enabled: s.Cfg.Remote().Tailnet, S: st, Text: text}
}

// adminTailnet 管理页上的组网按钮（表单）。
func (s *Server) adminTailnet(w http.ResponseWriter, r *http.Request) {
	if s.Tailnet == nil {
		http.Redirect(w, r, "/admin", http.StatusSeeOther)
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 20*time.Second)
	defer cancel()
	var err error
	switch r.PostForm.Get("action") {
	case "on":
		if err = s.Cfg.SetRemote(func(c *config.Config) { c.Tailnet = true }); err == nil {
			err = s.Tailnet.Up()
			time.Sleep(2 * time.Second) // 等登录链接出来
		}
	case "off":
		err = s.Cfg.SetRemote(func(c *config.Config) { c.Tailnet = false })
		s.Tailnet.Node.Stop()
	case "login":
		err = s.Tailnet.Node.Login(ctx)
		time.Sleep(2 * time.Second)
	case "logout":
		err = s.logoutTailnet(ctx)
	}
	if err != nil {
		http.Redirect(w, r, "/admin?msg="+url.QueryEscape(err.Error())+"#tailnet", http.StatusSeeOther)
		return
	}
	http.Redirect(w, r, "/admin#tailnet", http.StatusSeeOther)
}
