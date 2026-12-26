package textenc

import (
	"encoding/hex"
	"encoding/json"
	"os"
	"testing"

	"golang.org/x/text/encoding/simplifiedchinese"
)

func TestToUTF8(t *testing.T) {
	s := "[00:01.00]你好，世界"
	gbk, _ := simplifiedchinese.GBK.NewEncoder().Bytes([]byte(s))
	cases := map[string][]byte{
		"utf8":    []byte(s),
		"utf8bom": append([]byte{0xEF, 0xBB, 0xBF}, []byte(s)...),
		"gbk":     gbk,
		"utf16le": {0xFF, 0xFE, '[', 0, '0', 0},
	}
	for name, in := range cases {
		got := string(ToUTF8(in))
		want := s
		if name == "utf16le" {
			want = "[0"
		}
		if got != want {
			t.Errorf("%s: 得到 %q，期望 %q", name, got, want)
		}
	}
}

// 与 Kotlin core 的 TextDecode 共用 testdata/rules.json 里的样例
func TestSharedDecodeRules(t *testing.T) {
	b, err := os.ReadFile("../../../testdata/rules.json")
	if err != nil {
		t.Fatal(err)
	}
	var r struct {
		Decode []struct{ Name, Hex, Text string }
	}
	if err := json.Unmarshal(b, &r); err != nil || len(r.Decode) == 0 {
		t.Fatalf("读不出样例: %v", err)
	}
	for _, c := range r.Decode {
		in, err := hex.DecodeString(c.Hex)
		if err != nil {
			t.Fatal(err)
		}
		if got := string(ToUTF8(in)); got != c.Text {
			t.Errorf("%s: 得到 %q，期望 %q", c.Name, got, c.Text)
		}
	}
}
