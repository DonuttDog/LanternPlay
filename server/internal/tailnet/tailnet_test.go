package tailnet

import (
	"strings"
	"testing"
)

func TestHostname(t *testing.T) {
	for in, want := range map[string]string{
		"DESKTOP":               PCPrefix + "desktop",
		"DESKTOP-AB12":          PCPrefix + "desktop-ab12",
		"王的电脑":                  PCPrefix + "device",
		"Pixel 9 Pro (XL)":      PCPrefix + "pixel-9-pro-xl",
		strings.Repeat("a", 80): (PCPrefix + strings.Repeat("a", 80))[:63],
	} {
		if got := Hostname(PCPrefix, in); got != want {
			t.Errorf("Hostname(%q) = %q, want %q", in, got, want)
		}
	}
}

func TestStatusOff(t *testing.T) {
	n := New(t.TempDir(), "x")
	if st := n.Status(t.Context()); st.State != "off" || n.Running() || n.IPs() != nil {
		t.Fatalf("没打开时应为 off: %+v", st)
	}
}
