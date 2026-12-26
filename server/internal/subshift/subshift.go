// Package subshift 把 srt / vtt / ass(ssa) 字幕里的所有时间戳整体平移若干毫秒。
// 输入应已是 UTF-8 文本；换行符、样式、文字内容保持原样，平移后小于 0 的时间截断为 0。
package subshift

import (
	"bytes"
	"fmt"
	"regexp"
	"strconv"
	"strings"
)

// Shift 按格式（扩展名，如 ".srt"，大小写不限）平移时间戳；未知格式按内容猜测。
func Shift(data []byte, ext string, offsetMs int64) []byte {
	if offsetMs == 0 {
		return data
	}
	switch strings.ToLower(strings.TrimPrefix(ext, ".")) {
	case "ass", "ssa":
		return shiftASS(data, offsetMs)
	case "srt", "vtt":
		return shiftCues(data, offsetMs)
	}
	if bytes.Contains(data, []byte("[Events]")) {
		return shiftASS(data, offsetMs)
	}
	return shiftCues(data, offsetMs)
}

// srt: 00:01:02,345；vtt: 00:01:02.345 或 01:02.345（小时可省略）
var cueTS = regexp.MustCompile(`(?:(\d+):)?(\d{1,2}):(\d{2})([,.])(\d{1,3})`)

// shiftCues 处理 srt 与 vtt：只改含 "-->" 的时间行，不碰正文里的数字。
func shiftCues(data []byte, off int64) []byte {
	lines := bytes.Split(data, []byte("\n"))
	for i, ln := range lines {
		if !bytes.Contains(ln, []byte("-->")) {
			continue
		}
		lines[i] = cueTS.ReplaceAllFunc(ln, func(m []byte) []byte {
			g := cueTS.FindSubmatch(m)
			h := atoi(g[1])
			mi, s := atoi(g[2]), atoi(g[3])
			frac := string(g[5])
			ms := atoi([]byte((frac + "00")[:3])) // "5" 表示 500 毫秒
			t := clamp(((h*60+mi)*60+s)*1000 + ms + off)
			hh, mm, ss, mss := t/3600000, t/60000%60, t/1000%60, t%1000
			sep := string(g[4])
			if len(g[1]) == 0 && hh == 0 {
				return []byte(fmt.Sprintf("%02d:%02d%s%03d", mm, ss, sep, mss))
			}
			return []byte(fmt.Sprintf("%02d:%02d:%02d%s%03d", hh, mm, ss, sep, mss))
		})
	}
	return bytes.Join(lines, []byte("\n"))
}

// ass 时间格式 H:MM:SS.cc（百分之一秒）
var assTS = regexp.MustCompile(`^\s*(\d+):(\d{1,2}):(\d{1,2})[.:](\d{1,3})\s*$`)

func shiftASS(data []byte, off int64) []byte {
	lines := bytes.Split(data, []byte("\n"))
	inEvents := false
	nFields, startIdx, endIdx := 10, 1, 2 // 默认 Format: Layer, Start, End, ...
	for i, raw := range lines {
		ln := strings.TrimRight(string(raw), "\r")
		trim := strings.TrimSpace(ln)
		if strings.HasPrefix(trim, "[") {
			inEvents = strings.EqualFold(trim, "[Events]")
			continue
		}
		if !inEvents {
			continue
		}
		key, rest, ok := strings.Cut(ln, ":")
		if !ok {
			continue
		}
		switch strings.ToLower(strings.TrimSpace(key)) {
		case "format":
			fields := strings.Split(rest, ",")
			nFields = len(fields)
			for j, f := range fields {
				switch strings.ToLower(strings.TrimSpace(f)) {
				case "start":
					startIdx = j
				case "end":
					endIdx = j
				}
			}
		case "dialogue", "comment":
			parts := strings.SplitN(rest, ",", nFields) // 最后一个字段（Text）可含逗号
			changed := false
			for _, j := range []int{startIdx, endIdx} {
				if j >= len(parts) {
					continue
				}
				m := assTS.FindStringSubmatch(parts[j])
				if m == nil {
					continue
				}
				cs := atoi([]byte((m[4] + "00")[:3])) // 统一换算到毫秒
				t := ((atoi([]byte(m[1]))*60+atoi([]byte(m[2])))*60+atoi([]byte(m[3])))*1000 + cs
				t = clamp(t + off)
				t = (t + 5) / 10 * 10 // 四舍五入到百分之一秒
				lead := parts[j][:len(parts[j])-len(strings.TrimLeft(parts[j], " "))]
				parts[j] = fmt.Sprintf("%s%d:%02d:%02d.%02d", lead, t/3600000, t/60000%60, t/1000%60, t%1000/10)
				changed = true
			}
			if changed {
				out := key + ":" + strings.Join(parts, ",")
				if strings.HasSuffix(string(raw), "\r") {
					out += "\r"
				}
				lines[i] = []byte(out)
			}
		}
	}
	return bytes.Join(lines, []byte("\n"))
}

func atoi(b []byte) int64 {
	n, _ := strconv.ParseInt(string(b), 10, 64)
	return n
}

func clamp(t int64) int64 {
	if t < 0 {
		return 0
	}
	return t
}
