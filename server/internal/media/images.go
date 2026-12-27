package media

import (
	"bufio"
	"context"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"log"
	"os"
	"path/filepath"
	"strings"
	"time"

	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/texts"
)

// Images 生成并缓存图片的缩略图，以及给各设备看的转码版本（HEIC、AVIF、TIFF 等不是哪里都能直接显示）。
// 图片可能成千上万张，所以只在有人看到时才生成，不在后台预先生成。
type Images struct {
	lib    *index.Library
	dir    string
	ffmpeg string

	flight flight
}

func NewImages(lib *index.Library, dir, ffmpeg string) *Images {
	_ = os.MkdirAll(dir, 0o755)
	dropMarks(dir, oldBadExt)
	return &Images{lib: lib, dir: dir, ffmpeg: ffmpeg}
}

// Thumb 返回缩略图（最长边 480）。还在排队时 req 取消就不生成了，返回 ErrGone。
func (m *Images) Thumb(req context.Context, f *index.File) (string, error) {
	return m.get(req, f, ".jpg", "scale='min(480,iw)':'min(480,ih)':force_original_aspect_ratio=decrease:force_divisible_by=2", "5")
}

// Full 返回转码后的整图。可能透明的格式会垫白底。
func (m *Images) Full(req context.Context, f *index.File) (string, error) {
	return m.get(req, f, ".full.jpg", "scale='min(4096,iw)':'min(4096,ih)':force_original_aspect_ratio=decrease", "2")
}

// ViewWidths 是给手机在外面看图用的宽度（像素）。只有这几档，免得每种手机各存一份。
var ViewWidths = []int{1080, 1440, 2048}

// viewKeep 压小的图在电脑上留多久：手机上自己有缓存，这里只为断线重取。留着不删的话，看几千页漫画就是好几百 MB。
const viewKeep = 3 * 24 * time.Hour

// View 返回压小的图：宽不超过 w（ViewWidths 之一），高按比例。压了省不了多少、会动、或者压了会变样的返回空字符串，直接给原图；
// must：手机不认得原图，多大都要转。
func (m *Images) View(req context.Context, f *index.File, w int, must bool) (string, error) {
	if ext := strings.ToLower(filepath.Ext(f.Path)); ext == ".gif" || ext == ".webp" { // 可能会动
		return "", nil
	}
	keep := filepath.Join(m.dir, fmt.Sprintf("%s.view%d.orig", Key(f), w))
	if _, err := os.Stat(keep); err == nil {
		return "", nil
	}
	src, err := m.lib.Abs(f.Path)
	if err != nil {
		return "", err
	}
	if !plainJPEG(src) {
		_ = os.WriteFile(keep, nil, 0o644)
		return "", nil
	}
	p, err := m.get(req, f, fmt.Sprintf(".view%d.jpg", w), fmt.Sprintf("scale='min(%d,iw)':-2:flags=lanczos,format=yuvj420p", w), "6")
	if err != nil {
		return "", err
	}
	if st, err := os.Stat(p); err == nil && !must && st.Size()*10 > f.Size*7 {
		_ = os.WriteFile(keep, nil, 0o644)
		_ = os.Remove(p)
		return "", nil
	}
	return p, nil
}

// plainJPEG 报告这张图压小后样子会不会变：带旋转标记的照片，各版本 ffmpeg 转不转不一样；CMYK 的颜色会不对。
// 不是 JPEG 的都算不会变。
func plainJPEG(path string) bool {
	fh, err := os.Open(path)
	if err != nil {
		return true
	}
	defer fh.Close()
	r := bufio.NewReader(fh)
	var b [4]byte
	if _, err := io.ReadFull(r, b[:2]); err != nil || b[0] != 0xFF || b[1] != 0xD8 {
		return true
	}
	for {
		if _, err := io.ReadFull(r, b[:]); err != nil || b[0] != 0xFF {
			return true
		}
		n := int(b[2])<<8 | int(b[3]) - 2
		if b[1] == 0xDA || n < 0 { // 图像数据开始了
			return true
		}
		switch t := b[1]; {
		case t == 0xE1:
			d := make([]byte, n)
			if _, err := io.ReadFull(r, d); err != nil {
				return true
			}
			if o := exifOrientation(d); o > 1 {
				return false
			}
			continue
		case t >= 0xC0 && t <= 0xCF && t != 0xC4 && t != 0xC8 && t != 0xCC:
			d := make([]byte, n)
			if _, err := io.ReadFull(r, d); err != nil || n < 6 {
				return true
			}
			return d[5] != 4
		}
		if _, err := r.Discard(n); err != nil {
			return true
		}
	}
}

// exifOrientation 从 APP1 段里读旋转标记，没有返回 0。
func exifOrientation(d []byte) int {
	if len(d) < 14 || string(d[:6]) != "Exif\x00\x00" {
		return 0
	}
	d = d[6:]
	var o binary.ByteOrder = binary.LittleEndian
	if string(d[:2]) == "MM" {
		o = binary.BigEndian
	}
	at := int64(o.Uint32(d[4:]))
	if at+2 > int64(len(d)) {
		return 0
	}
	n := int(o.Uint16(d[at:]))
	for i := range n {
		e := at + 2 + int64(i)*12
		if e+12 > int64(len(d)) {
			return 0
		}
		if o.Uint16(d[e:]) == 0x0112 {
			return int(o.Uint16(d[e+8:]))
		}
	}
	return 0
}

func (m *Images) get(req context.Context, f *index.File, suffix, vf, quality string) (string, error) {
	out := filepath.Join(m.dir, Key(f)+suffix)
	if _, err := os.Stat(out); err == nil {
		return out, nil
	}
	bad := out + badExt
	if _, err := os.Stat(bad); err == nil {
		return "", texts.T("image_unreadable")
	}
	if m.ffmpeg == "" {
		return "", texts.T("no_ffmpeg")
	}
	err := m.flight.do(req, out, func() error {
		if _, err := os.Stat(out); err == nil { // 刚好有别的请求生成完
			return nil
		}
		return m.generate(req, f, out, bad, vf, quality)
	})
	if err != nil {
		return "", err
	}
	return out, nil
}

func (m *Images) generate(req context.Context, f *index.File, out, bad, vf, quality string) error {
	src, err := m.lib.Abs(f.Path)
	if err != nil {
		return err
	}
	tmp := out + ".tmp.jpg"
	outb, err := runFor(req, context.Background(), Foreground, 40*time.Second, m.ffmpeg, "-hide_banner", "-loglevel", "error", "-i", src,
		"-vf", vf, "-frames:v", "1", "-q:v", quality, "-y", tmp)
	if errors.Is(err, ErrGone) {
		return err
	}
	if st, e := os.Stat(tmp); e == nil && st.Size() > 0 {
		return os.Rename(tmp, out)
	}
	_ = os.Remove(tmp)
	if sourceBad(err, outb, src) { // 超时、盘断开之类的不记，下次再试
		_ = os.WriteFile(bad, nil, 0o644)
	}
	log.Printf("[图片] %s 转换失败: %v %s", logID(f), err, logText(string(outb), src))
	return texts.T("image_unreadable")
}

// Sync 在每次扫描后调用：删除不再对应任何图片的缓存，和放久了的压小的图。
func (m *Images) Sync() {
	want := map[string]bool{}
	for _, f := range m.lib.Files(index.Image) {
		want[Key(f)] = true
	}
	cleanCache(m.lib, m.dir, want)
	old, _ := filepath.Glob(filepath.Join(m.dir, "*.view*.jpg"))
	for _, p := range old {
		if st, err := os.Stat(p); err == nil && time.Since(st.ModTime()) > viewKeep {
			_ = os.Remove(p)
		}
	}
}
