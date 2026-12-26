package lrcedit

import (
	"bytes"
	"testing"

	"golang.org/x/text/encoding/japanese"
	"golang.org/x/text/encoding/simplifiedchinese"
)

func TestEditSimple(t *testing.T) {
	in := "[ti:歌]\r\n[00:01.00]第一句\r\n[00:02.50]第二局\r\n"
	out, err := Edit([]byte(in), 2500, "第二局", "第二句")
	if err != nil {
		t.Fatal(err)
	}
	want := "[ti:歌]\r\n[00:01.00]第一句\r\n[00:02.50]第二句\r\n"
	if string(out) != want {
		t.Fatalf("得到 %q", out)
	}
}

func TestEditMultiTagAndOffset(t *testing.T) {
	in := "[offset:500]\n[00:01.00][00:05.00]副歌\n[00:03.00]中间"
	// offset 500：标签 5.00 实际时间 4500
	out, err := Edit([]byte(in), 4500, "副歌", "副歌改")
	if err != nil {
		t.Fatal(err)
	}
	if string(out) != "[offset:500]\n[00:01.00][00:05.00]副歌改\n[00:03.00]中间" {
		t.Fatalf("得到 %q", out)
	}
}

func TestEditTranslationPair(t *testing.T) {
	in := "[00:01.00]Hello\n[00:01.00]你号\n[00:02.00]Bye"
	if _, err := Edit([]byte(in), 1000, "Hello\n你号", "你好"); err != ErrLineCount {
		t.Fatalf("应提示行数不一致，得到 %v", err)
	}
	out, err := Edit([]byte(in), 1000, "Hello\n你号", "Hello\n你好")
	if err != nil {
		t.Fatal(err)
	}
	if string(out) != "[00:01.00]Hello\n[00:01.00]你好\n[00:02.00]Bye" {
		t.Fatalf("得到 %q", out)
	}
}

func TestEditKeepsGBK(t *testing.T) {
	src := "[00:01.00]旧的歌词\n"
	gbk, _ := simplifiedchinese.GBK.NewEncoder().Bytes([]byte(src))
	out, err := Edit(gbk, 1000, "旧的歌词", "新的歌词")
	if err != nil {
		t.Fatal(err)
	}
	want, _ := simplifiedchinese.GBK.NewEncoder().Bytes([]byte("[00:01.00]新的歌词\n"))
	if !bytes.Equal(out, want) {
		t.Fatalf("编码没有保持为 GBK：%x", out)
	}
}

func TestEditMismatch(t *testing.T) {
	in := "[00:01.00]第一句"
	if _, err := Edit([]byte(in), 1000, "别的", "x"); err != ErrNotFound {
		t.Fatalf("得到 %v", err)
	}
	if _, err := Edit([]byte(in), 1000, "第一句", "  "); err != ErrEmpty {
		t.Fatalf("得到 %v", err)
	}
	if _, err := Edit([]byte("纯文本歌词"), 0, "纯文本歌词", "x"); err != ErrNoTimeline {
		t.Fatalf("得到 %v", err)
	}
}

// 日文 Shift-JIS、繁体 Big5 的歌词会被当成 GBK 读：改一行写回去会毁掉其他行，要拒绝
func TestEditRefusesUnknownEncoding(t *testing.T) {
	src := "[00:01.00]abc\n[00:02.00]"
	sjis, _ := japanese.ShiftJIS.NewEncoder().Bytes([]byte(src + "さくら、ｱｲｳ舞い散る中に忘れた記憶"))
	if out, err := Edit(sjis, 1000, "abc", "abd"); err != ErrEncoding {
		t.Fatalf("应拒绝，得到 %x %v", out, err)
	}
	odd := append([]byte{0xFF, 0xFE}, 'a')
	if _, err := Edit(odd, 1000, "abc", "abd"); err != ErrEncoding {
		t.Fatalf("残缺的 UTF-16 应拒绝，得到 %v", err)
	}
}
