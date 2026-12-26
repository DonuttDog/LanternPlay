package subshift

import "testing"

func TestSRT(t *testing.T) {
	in := "1\r\n00:00:01,000 --> 00:00:02,500\r\n第 12:34:56,789 行\r\n\r\n2\r\n00:59:59,900 --> 01:00:00,100\r\nhi\r\n"
	got := string(Shift([]byte(in), ".SRT", 1500))
	want := "1\r\n00:00:02,500 --> 00:00:04,000\r\n第 12:34:56,789 行\r\n\r\n2\r\n01:00:01,400 --> 01:00:01,600\r\nhi\r\n"
	if got != want {
		t.Fatalf("got\n%q\nwant\n%q", got, want)
	}
}

func TestSRTNegativeClamps(t *testing.T) {
	in := "1\n00:00:01,000 --> 00:00:03,000\nhi\n"
	got := string(Shift([]byte(in), "srt", -2000))
	want := "1\n00:00:00,000 --> 00:00:01,000\nhi\n"
	if got != want {
		t.Fatalf("got %q want %q", got, want)
	}
}

func TestVTT(t *testing.T) {
	in := "WEBVTT\n\n00:01.000 --> 00:02.000 align:start position:10%\nhi\n\n01:00:00.000 --> 01:00:01.000\nbye\n"
	got := string(Shift([]byte(in), "vtt", -1500))
	want := "WEBVTT\n\n00:00.000 --> 00:00.500 align:start position:10%\nhi\n\n00:59:58.500 --> 00:59:59.500\nbye\n"
	if got != want {
		t.Fatalf("got\n%q\nwant\n%q", got, want)
	}
	// 无小时的时间超过 1 小时要补出小时
	got = string(Shift([]byte("WEBVTT\n\n59:59.500 --> 59:59.900\nx\n"), "vtt", 1000))
	if got != "WEBVTT\n\n01:00:00.500 --> 01:00:00.900\nx\n" {
		t.Fatalf("got %q", got)
	}
}

func TestASS(t *testing.T) {
	in := "[Script Info]\r\nTitle: 0:00:01.00\r\n\r\n[Events]\r\n" +
		"Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\r\n" +
		"Dialogue: 0,0:00:01.00,0:00:02.50,Default,,0,0,0,,你好, 世界 0:00:09.00\r\n" +
		"Comment: 0,0:00:00.50,0:00:01.00,Default,,0,0,0,,c\r\n"
	got := string(Shift([]byte(in), ".ass", -750))
	want := "[Script Info]\r\nTitle: 0:00:01.00\r\n\r\n[Events]\r\n" +
		"Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\r\n" +
		"Dialogue: 0,0:00:00.25,0:00:01.75,Default,,0,0,0,,你好, 世界 0:00:09.00\r\n" +
		"Comment: 0,0:00:00.00,0:00:00.25,Default,,0,0,0,,c\r\n"
	if got != want {
		t.Fatalf("got\n%q\nwant\n%q", got, want)
	}
}

func TestSSAFormatOrder(t *testing.T) {
	// 字段顺序不同（SSA 的 Marked 字段），按 Format 找 Start/End
	in := "[Events]\nFormat: Marked, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
		"Dialogue: Marked=0,1:02:03.45,1:02:04.00,Default,,0000,0000,0000,,x\n"
	got := string(Shift([]byte(in), "ssa", 3600000))
	want := "[Events]\nFormat: Marked, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text\n" +
		"Dialogue: Marked=0,2:02:03.45,2:02:04.00,Default,,0000,0000,0000,,x\n"
	if got != want {
		t.Fatalf("got\n%q\nwant\n%q", got, want)
	}
}

func TestZeroOffsetUnchanged(t *testing.T) {
	in := []byte("1\n00:00:01,000 --> 00:00:02,000\nx\n")
	if string(Shift(in, "srt", 0)) != string(in) {
		t.Fatal("changed")
	}
}
