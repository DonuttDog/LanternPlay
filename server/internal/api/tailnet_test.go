package api

import (
	"strings"
	"testing"
)

// 没有 IPv6、组网地址时也要给空列表：旧版手机遇到 null 会整条解析失败
func TestRemoteInfoNoNulls(t *testing.T) {
	s, tok := secServer(t)
	w := call(s.Handler(false), "GET", "/api/remote", lanIP, tok)
	if w.Code != 200 {
		t.Fatalf("状态码 %d", w.Code)
	}
	if body := w.Body.String(); strings.Contains(body, "null") {
		t.Fatalf("不应出现 null: %s", body)
	}
}

// 本机管理接口：没有内置组网时也能读状态；手机不能调用
func TestTailnetAdminLocalOnly(t *testing.T) {
	s, tok := secServer(t)
	s.LocalKey = "k"
	h := s.Handler(false)
	if w := req(h, "GET", "/api/admin/tailnet", lanIP, tok, "", ""); w.Code != 403 {
		t.Fatalf("手机不应能读组网状态: %d", w.Code)
	}
	w := req(h, "GET", "/api/admin/tailnet", loop, "", "k", "")
	if w.Code != 200 || !strings.Contains(w.Body.String(), `"available":false`) {
		t.Fatalf("本机读取失败: %d %s", w.Code, w.Body)
	}
	if w := req(h, "POST", "/api/admin/tailnet", lanIP, tok, "", `{"action":"on"}`); w.Code != 403 {
		t.Fatalf("手机不应能打开组网: %d", w.Code)
	}
}
