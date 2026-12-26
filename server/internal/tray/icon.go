// Package tray 实现托盘图标与菜单。
package tray

import (
	"bytes"
	"encoding/binary"
	"image"
	"image/color"
	"image/png"
	"math"
)

// IconICO 用代码画「亮着灯的窗」：夜色圆角方块上一扇拱窗，窗里一盏台灯的影子。封装为 ICO（内嵌 PNG）。
func IconICO() []byte {
	const n, sub = 64, 4 // 每个像素取 sub×sub 个点，边缘才平滑
	img := image.NewNRGBA(image.Rect(0, 0, n, n))
	for y := range n {
		for x := range n {
			var r, g, b, a int
			for i := range sub * sub {
				c := windowAt(float64(x)+(float64(i%sub)+0.5)/sub, float64(y)+(float64(i/sub)+0.5)/sub)
				if c.A > 0 {
					r, g, b, a = r+int(c.R), g+int(c.G), b+int(c.B), a+1
				}
			}
			if a > 0 {
				img.SetNRGBA(x, y, color.NRGBA{uint8(r / a), uint8(g / a), uint8(b / a), uint8(a * 255 / (sub * sub))})
			}
		}
	}
	var pngBuf bytes.Buffer
	_ = png.Encode(&pngBuf, img)
	var b bytes.Buffer
	_ = binary.Write(&b, binary.LittleEndian, []uint16{0, 1, 1})
	b.Write([]byte{n, n, 0, 0})
	_ = binary.Write(&b, binary.LittleEndian, []uint16{1, 32})
	_ = binary.Write(&b, binary.LittleEndian, []uint32{uint32(pngBuf.Len()), 22})
	b.Write(pngBuf.Bytes())
	return b.Bytes()
}

// windowAt 给出 64×64 画布上一点的颜色，图标外面是透明。
func windowAt(x, y float64) color.NRGBA {
	const r = 14.0
	dx := math.Max(math.Max(r-x, x-(64-r)), 0)
	dy := math.Max(math.Max(r-y, y-(64-r)), 0)
	if dx*dx+dy*dy > r*r {
		return color.NRGBA{}
	}
	night, lit := color.NRGBA{0x1a, 0x22, 0x33, 255}, color.NRGBA{0xff, 0xc0, 0x4d, 255}
	// 窗 12..52 × 5..59，上面是半圆
	if x < 12 || x > 52 || y < 5 || y > 59 || (y < 25 && math.Hypot(x-32, y-25) > 20) {
		return night
	}
	// 台灯：灯罩、灯柱、底座
	d := math.Abs(x - 32)
	if (y > 23 && y < 39 && d < 7+(y-23)*0.4) || (y >= 39 && y < 55 && d < 1.8) || (y >= 54 && d < 8.5) {
		return night
	}
	return lit
}
