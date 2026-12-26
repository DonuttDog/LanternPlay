package media

import (
	"context"
	"os"
	"os/exec"
	"path/filepath"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

// 手机在外面看图：大图压到屏幕宽；压了没用、会动、会变样的给原图
func TestViewImage(t *testing.T) {
	ff, _ := findTestFFmpeg(t)
	dir := t.TempDir()
	root := filepath.Join(dir, "v")
	_ = os.MkdirAll(root, 0o755)
	gen := func(name, size, q string) {
		if out, err := exec.Command(ff, "-v", "error", "-f", "lavfi", "-i", "testsrc2=s="+size+",noise=alls=20", "-frames:v", "1", "-q:v", q, filepath.Join(root, name)).CombinedOutput(); err != nil {
			t.Fatalf("%v %s", err, out)
		}
	}
	gen("大.jpg", "2000x3000", "2")
	gen("省不了.jpg", "1000x1500", "10")
	gen("动.gif", "1600x1200", "2")
	gen("大.png", "2000x3000", "2")
	// 给大图加上「要转 90 度」的标记
	b, _ := os.ReadFile(filepath.Join(root, "大.jpg"))
	exif := "\xff\xe1\x00\x22Exif\x00\x00MM\x00\x2a\x00\x00\x00\x08\x00\x01\x01\x12\x00\x03\x00\x00\x00\x01\x00\x06\x00\x00\x00\x00\x00\x00"
	writeFile(t, filepath.Join(root, "要转.jpg"), append([]byte("\xff\xd8"+exif), b[2:]...))

	lib := index.New("photo", root)
	_ = lib.Scan()
	m := NewImages(lib, filepath.Join(dir, "images"), ff)
	view := func(name string) string {
		f, ok := lib.File(name)
		if !ok {
			t.Fatal("没扫到", name)
		}
		for range 2 { // 第二次走缓存，结果要一样
			p, err := m.View(context.Background(), f, 1080, false)
			if err != nil {
				t.Fatal(name, err)
			}
			if p == "" {
				continue
			}
			st, err := os.Stat(p)
			if err != nil || st.Size()*10 > f.Size*7 {
				t.Errorf("%s 压完没小多少: %v", name, err)
			}
			return p
		}
		return ""
	}
	small := view("大.jpg")
	if small == "" || view("大.png") == "" {
		t.Error("大图应当压小")
	}
	for _, n := range []string{"省不了.jpg", "动.gif", "要转.jpg"} {
		if view(n) != "" {
			t.Errorf("%s 应当给原图", n)
		}
	}

	// 放久了的压小图会清掉，刚做的留着
	old := time.Now().Add(-viewKeep - time.Hour)
	_ = os.Chtimes(small, old, old)
	m.Sync()
	if _, err := os.Stat(small); err == nil {
		t.Error("放久了的应当删掉")
	}
	f, _ := lib.File("大.png")
	if _, err := os.Stat(filepath.Join(dir, "images", Key(f)+".view1080.jpg")); err != nil {
		t.Error("刚做的不该删", err)
	}
}
