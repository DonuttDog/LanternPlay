package remote

import (
	"context"
	"net/netip"
	"net/url"
	"slices"
	"testing"
)

func TestUsablePublicV6(t *testing.T) {
	ok := []string{"2606:4700:4700::1111", "240e:3b0::1"}
	bad := []string{"fe80::1", "fd7a:115c:a1e0::1", "::1", "2001:0:53aa:64c::1", "2002:c0a8::1", "2001:db8::1", "192.168.0.1", "8.8.8.8"}
	for _, s := range ok {
		if !IsUsablePublicV6(netip.MustParseAddr(s)) {
			t.Errorf("%s 应可用", s)
		}
	}
	for _, s := range bad {
		if IsUsablePublicV6(netip.MustParseAddr(s)) {
			t.Errorf("%s 不应可用", s)
		}
	}
}

func TestDDNSURL(t *testing.T) {
	if _, ok := DDNSRequestURL("http://dynv6.com/api/update?token=x&ipv6={ipv6}", nil, ""); ok {
		t.Fatal("http 地址应被拒绝（令牌会明文传输）")
	}
	u, ok := DDNSRequestURL("https://dynv6.com/api/update?hostname=a.dynv6.net&token=x&ipv6={ipv6}&ipv4={ipv4}", []string{"2607::1"}, "1.2.3.4")
	if !ok || u != "https://dynv6.com/api/update?hostname=a.dynv6.net&token=x&ipv6=2607%3A%3A1&ipv4=1.2.3.4" {
		t.Fatalf("替换结果不对: %s", u)
	}
}

func TestOverlay(t *testing.T) {
	for _, s := range []string{"100.101.102.103", "100.64.0.1", "fd7a:115c:a1e0::1"} {
		if !IsOverlay(netip.MustParseAddr(s)) {
			t.Errorf("%s 应该是组网地址", s)
		}
	}
	for _, s := range []string{"192.168.1.2", "100.128.0.1", "fd00::1", "8.8.8.8"} {
		if IsOverlay(netip.MustParseAddr(s)) {
			t.Errorf("%s 不是组网地址", s)
		}
	}
}

type fakeRouter struct{ added, deleted []string }

func (f *fakeRouter) AddPortMappingCtx(_ context.Context, _ string, _ uint16, _ string, _ uint16, client string, _ bool, _ string, _ uint32) error {
	f.added = append(f.added, client)
	return nil
}
func (f *fakeRouter) DeletePortMappingCtx(context.Context, string, uint16, string) error {
	f.deleted = append(f.deleted, "x")
	return nil
}
func (f *fakeRouter) GetExternalIPAddressCtx(context.Context) (string, error) { return "8.8.8.8", nil }

// 电脑的内网地址变了：映射要跟着改，不能一直指着旧地址
func TestRemapsWhenLocalAddressChanges(t *testing.T) {
	r := &fakeRouter{}
	ip := "192.168.1.10"
	defer func(a func(string) string, b func(context.Context) (router, *url.URL)) { localTo, discover = a, b }(localTo, discover)
	localTo = func(string) string { return ip }
	discover = func(context.Context) (router, *url.URL) { return r, &url.URL{Host: "192.168.1.1:5000"} }
	m := New(nil)
	m.ensureMapping(8688)
	m.ensureMapping(8688)
	ip = "192.168.1.22"
	m.ensureMapping(8688)
	if want := []string{"192.168.1.10", "192.168.1.10", "192.168.1.22"}; !slices.Equal(r.added, want) || len(r.deleted) != 1 {
		t.Fatalf("映射 %v，删除 %d 次", r.added, len(r.deleted))
	}
}
