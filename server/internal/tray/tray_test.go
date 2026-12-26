package tray

import "testing"

func TestOpenSettings(t *testing.T) {
	var opened []string
	openURL := func(u string) { opened = append(opened, u) }

	// 有播放器：在播放器里打开，不开网页
	var asked string
	o := Options{OpenSettings: func(page string) bool { asked = page; return true }}
	openSettings(o, "libraries", "http://x/admin#libs", openURL)
	if asked != "libraries" || len(opened) != 0 {
		t.Fatalf("有播放器时：asked=%q opened=%v", asked, opened)
	}

	// 没有播放器：改开网页
	o.OpenSettings = func(string) bool { return false }
	openSettings(o, "devices", "http://x/admin", openURL)
	if len(opened) != 1 || opened[0] != "http://x/admin" {
		t.Fatalf("没有播放器时应开网页：%v", opened)
	}

	// 没设回调（旧调用方）：照旧开网页
	openSettings(Options{}, "devices", "http://x/", openURL)
	if len(opened) != 2 || opened[1] != "http://x/" {
		t.Fatalf("没设回调时应开网页：%v", opened)
	}
}
