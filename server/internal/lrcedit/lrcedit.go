// Package lrcedit 修改 LRC 歌词中某个时间点的歌词文字（只改文字，不动时间轴）。
//
// 时间点的算法与手机端 Lrc.kt 的解析完全一致：时间 = 标签时间 - [offset:]，小于 0 取 0；
// 同一时间点的多行（原文 + 翻译）按文件顺序用换行合并，空行不参与合并。
// 写回时保持原文件的编码（UTF-8/带 BOM/UTF-16/GBK）和换行符。
package lrcedit

import (
	"bytes"
	"errors"
	"regexp"
	"strconv"
	"strings"
	"unicode/utf8"

	"golang.org/x/text/encoding"
	"golang.org/x/text/encoding/simplifiedchinese"
	"golang.org/x/text/encoding/unicode"
)

var (
	timeTag   = regexp.MustCompile(`\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]`)
	offsetTag = regexp.MustCompile(`(?i)\[offset:\s*([+-]?\d+)\s*]`)

	ErrNotFound   = errors.New("在这个时间点没有找到这句歌词，歌词文件可能已在电脑上被改过，请刷新后重试")
	ErrLineCount  = errors.New("这个时间点有多行歌词（如原文和翻译），修改后行数需要保持一致")
	ErrEmpty      = errors.New("歌词不能为空")
	ErrNoTimeline = errors.New("这份歌词没有时间轴，暂不支持修改")
	ErrEncoding   = errors.New("认不准这份歌词的文字编码，改了会弄坏其他行。请先在电脑上把它另存为 UTF-8")
)

// Edit 把 timeMs 处、当前文字为 oldText 的歌词改成 newText，返回新的文件字节。
func Edit(orig []byte, timeMs int64, oldText, newText string) ([]byte, error) {
	enc, text := decode(orig)
	// 解码后还原不回原样的（日文 Shift-JIS、繁体 Big5 等被当成 GBK 读），写回去会把没改的行也毁掉
	if back, err := encode(enc, text); err != nil || !bytes.Equal(back, orig) {
		return nil, ErrEncoding
	}
	newText = strings.ReplaceAll(newText, "\r", "")
	if strings.TrimSpace(newText) == "" {
		return nil, ErrEmpty
	}
	crlf := strings.Contains(text, "\r\n")
	lines := strings.Split(strings.ReplaceAll(text, "\r\n", "\n"), "\n")

	var offset int64
	for _, l := range lines {
		if m := offsetTag.FindStringSubmatch(l); m != nil {
			offset, _ = strconv.ParseInt(m[1], 10, 64)
			break
		}
	}

	type hit struct {
		idx    int
		prefix string // 行首到最后一个时间标签结束（含缩进）
		body   string
	}
	var hits []hit
	synced := false
	for i, raw := range lines {
		l := strings.TrimSpace(raw)
		tags := timeTag.FindAllStringSubmatchIndex(l, -1)
		if len(tags) == 0 {
			continue
		}
		synced = true
		end := tags[len(tags)-1][1]
		body := strings.TrimSpace(l[end:])
		if body == "" {
			continue
		}
		for _, t := range tags {
			if tagMs(l, t)-offset == timeMs || (timeMs == 0 && tagMs(l, t)-offset < 0) {
				lead := raw[:len(raw)-len(strings.TrimLeft(raw, " \t"))]
				hits = append(hits, hit{i, lead + l[:end], body})
				break
			}
		}
	}
	if !synced {
		return nil, ErrNoTimeline
	}
	old := make([]string, len(hits))
	for i, h := range hits {
		old[i] = h.body
	}
	if len(hits) == 0 || strings.Join(old, "\n") != strings.TrimSpace(strings.ReplaceAll(oldText, "\r", "")) {
		return nil, ErrNotFound
	}
	parts := strings.Split(strings.TrimSpace(newText), "\n")
	if len(parts) != len(hits) {
		return nil, ErrLineCount
	}
	for i, h := range hits {
		p := strings.TrimSpace(parts[i])
		if p == "" {
			return nil, ErrEmpty
		}
		lines[h.idx] = h.prefix + p
	}
	out := strings.Join(lines, "\n")
	if crlf {
		out = strings.ReplaceAll(out, "\n", "\r\n")
	}
	return encode(enc, out)
}

func tagMs(l string, t []int) int64 {
	min, _ := strconv.ParseInt(l[t[2]:t[3]], 10, 64)
	sec, _ := strconv.ParseInt(l[t[4]:t[5]], 10, 64)
	var ms int64
	if t[6] >= 0 {
		frac := l[t[6]:t[7]]
		v, _ := strconv.ParseInt(frac, 10, 64)
		switch len(frac) {
		case 1:
			ms = v * 100
		case 2:
			ms = v * 10
		default:
			ms = v
		}
	}
	return min*60_000 + sec*1000 + ms
}

type kind int

const (
	kUTF8 kind = iota
	kUTF8BOM
	kUTF16LE
	kUTF16BE
	kGB
)

func decode(b []byte) (kind, string) {
	var e encoding.Encoding
	k := kUTF8
	switch {
	case bytes.HasPrefix(b, []byte{0xEF, 0xBB, 0xBF}):
		return kUTF8BOM, string(b[3:])
	case bytes.HasPrefix(b, []byte{0xFF, 0xFE}):
		k, e = kUTF16LE, unicode.UTF16(unicode.LittleEndian, unicode.UseBOM)
	case bytes.HasPrefix(b, []byte{0xFE, 0xFF}):
		k, e = kUTF16BE, unicode.UTF16(unicode.BigEndian, unicode.UseBOM)
	case utf8.Valid(b):
		return kUTF8, string(b)
	default:
		k, e = kGB, simplifiedchinese.GB18030
	}
	out, err := e.NewDecoder().Bytes(b)
	if err != nil {
		return kUTF8, string(b)
	}
	return k, string(out)
}

func encode(k kind, s string) ([]byte, error) {
	switch k {
	case kUTF8BOM:
		return append([]byte{0xEF, 0xBB, 0xBF}, s...), nil
	case kUTF16LE:
		return unicode.UTF16(unicode.LittleEndian, unicode.UseBOM).NewEncoder().Bytes([]byte(s))
	case kUTF16BE:
		return unicode.UTF16(unicode.BigEndian, unicode.UseBOM).NewEncoder().Bytes([]byte(s))
	case kGB:
		return simplifiedchinese.GB18030.NewEncoder().Bytes([]byte(s))
	}
	return []byte(s), nil
}
