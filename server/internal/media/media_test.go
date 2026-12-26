package media

import (
	"bytes"
	"encoding/json"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"remoteplayer/server/internal/index"
)

func TestStoryboardParams(t *testing.T) {
	cases := []struct {
		dur           float64
		interval      float64
		count, images int
	}{
		{0, 0, 0, 0},
		{1, 2, 1, 1},
		{40, 2, 20, 1},
		{201, 2, 101, 2},
		{800, 2, 400, 4},
		{801, 3, 267, 3},
		{1500, 4, 375, 4},
		{4000, 10, 400, 4},
		{7200, 18, 400, 4}, // 超长视频间隔超过 10 秒以覆盖全片
	}
	for _, c := range cases {
		iv, n, img := StoryboardParams(c.dur)
		if iv != c.interval || n != c.count || img != c.images {
			t.Errorf("dur=%v 得到 (%v,%d,%d)，应为 (%v,%d,%d)", c.dur, iv, n, img, c.interval, c.count, c.images)
		}
		if c.dur > 0 && (iv < 2 || n > SBMaxFrames || float64(n)*iv+iv/2 < c.dur) {
			t.Errorf("dur=%v 参数不满足约束", c.dur)
		}
	}
}

func writeFile(t *testing.T, p string, b []byte) {
	t.Helper()
	if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(p, b, 0o644); err != nil {
		t.Fatal(err)
	}
}

func TestStoryboardCacheCleanedOnDelete(t *testing.T) {
	dir := t.TempDir()
	root := filepath.Join(dir, "v")
	writeFile(t, filepath.Join(root, "a.mp4"), []byte("a"))
	writeFile(t, filepath.Join(root, "b.mp4"), []byte("b"))
	lib := index.New("video", root)
	if err := lib.Scan(); err != nil {
		t.Fatal(err)
	}
	sb := NewStoryboards(lib, filepath.Join(dir, "sb"), "", "", 1)
	a, _ := lib.File("a.mp4")
	b, _ := lib.File("b.mp4")
	for _, f := range []*index.File{a, b} {
		writeFile(t, sb.jsonOf(f), []byte(`{"interval":2,"cols":10,"rows":10,"tileW":160,"tileH":90,"count":1,"images":1}`))
		writeFile(t, sb.ImagePath(f, 0), []byte("jpg"))
	}
	writeFile(t, filepath.Join(sb.dir, "deadbeef.0.jpg"), []byte("孤儿"))
	if info, err := sb.Get(a); err != nil || info.TileH != 90 {
		t.Fatalf("已生成应直接返回: %+v %v", info, err)
	}

	_ = os.Remove(filepath.Join(root, "a.mp4"))
	_ = lib.Scan()
	sb.Sync()
	for _, p := range []string{sb.jsonOf(a), sb.ImagePath(a, 0), filepath.Join(sb.dir, "deadbeef.0.jpg")} {
		if _, err := os.Stat(p); err == nil {
			t.Errorf("%s 应被清理", filepath.Base(p))
		}
	}
	if _, err := os.Stat(sb.ImagePath(b, 0)); err != nil {
		t.Error("仍存在的视频的缓存不应被删")
	}
}

func TestCoverCacheCleanedOnDelete(t *testing.T) {
	dir := t.TempDir()
	root := filepath.Join(dir, "m")
	writeFile(t, filepath.Join(root, "专辑", "1.mp3"), []byte("1"))
	writeFile(t, filepath.Join(root, "专辑", "2.mp3"), []byte("2"))
	lib := index.New("music", root)
	_ = lib.Scan()
	c := NewCovers(lib, filepath.Join(dir, "covers"), "")
	s1, _ := lib.File("专辑/1.mp3")
	s2, _ := lib.File("专辑/2.mp3")
	writeFile(t, c.jpgOf(s1), []byte("c1"))
	writeFile(t, c.noneOf(s2), nil)
	c.Sync()
	if !c.HasCover("专辑") || !c.HasCover("") {
		t.Fatal("有已缓存封面的文件夹（及其上级）应 hasCover")
	}
	_ = os.Remove(filepath.Join(root, "专辑", "1.mp3"))
	_ = lib.Scan()
	c.Sync()
	if _, err := os.Stat(c.jpgOf(s1)); err == nil {
		t.Error("删除歌曲后封面缓存应被清理")
	}
	if _, err := os.Stat(c.noneOf(s2)); err != nil {
		t.Error("仍存在歌曲的标记不应被删")
	}
	if c.HasCover("专辑") {
		t.Error("封面已清理，hasCover 应为 false")
	}
}

func TestCoverLookupOrder(t *testing.T) {
	dir := t.TempDir()
	root := filepath.Join(dir, "m")
	writeFile(t, filepath.Join(root, "A", "FRONT.png"), []byte("front"))
	writeFile(t, filepath.Join(root, "A", "Folder.jpeg"), []byte("folder"))
	writeFile(t, filepath.Join(root, "A", "s.mp3"), []byte("s"))
	writeFile(t, filepath.Join(root, "B", "s1.mp3"), []byte("s1"))
	writeFile(t, filepath.Join(root, "B", "s2.mp3"), []byte("s2"))
	writeFile(t, filepath.Join(root, "C", "sub", "cover.jpg"), []byte("sub"))
	writeFile(t, filepath.Join(root, "D", "s.mp3"), []byte("d"))
	lib := index.New("music", root)
	_ = lib.Scan()
	c := NewCovers(lib, filepath.Join(dir, "covers"), "")
	read := func(p string, err error) string {
		t.Helper()
		if err != nil {
			return "ERR:" + err.Error()
		}
		b, _ := os.ReadFile(p)
		return string(b)
	}

	// 1. 同目录图片优先于内嵌封面；folder 优先于 front
	s, _ := lib.File("A/s.mp3")
	writeFile(t, c.jpgOf(s), []byte("embedded"))
	if got := read(c.ForSong(s)); got != "folder" {
		t.Fatalf("A/s.mp3 应取 Folder.jpeg，得到 %q", got)
	}
	if got := read(c.ForFolder("A", nil)); got != "folder" {
		t.Fatalf("文件夹 A 应取 Folder.jpeg，得到 %q", got)
	}
	// 2. 没有图片时用内嵌封面；3. 文件夹取第一首有封面的歌
	s1, _ := lib.File("B/s1.mp3")
	s2, _ := lib.File("B/s2.mp3")
	writeFile(t, c.noneOf(s1), nil)
	writeFile(t, c.jpgOf(s2), []byte("emb2"))
	if got := read(c.ForSong(s2)); got != "emb2" {
		t.Fatalf("B/s2.mp3 应取内嵌封面，得到 %q", got)
	}
	if _, err := c.ForSong(s1); err != ErrNoCover {
		t.Fatalf("B/s1.mp3 没有封面应 ErrNoCover，得到 %v", err)
	}
	if got := read(c.ForFolder("B", nil)); got != "emb2" {
		t.Fatalf("文件夹 B 应取第一首有封面的歌，得到 %q", got)
	}
	// 子文件夹兜底
	if got := read(c.ForFolder("C", nil)); got != "sub" {
		t.Fatalf("文件夹 C 应取子文件夹封面，得到 %q", got)
	}
	if _, err := c.ForFolder("D", nil); err != ErrNoCover {
		t.Fatalf("D 没有封面（且无 ffmpeg）应 ErrNoCover，得到 %v", err)
	}
	c.Sync()
	if !c.HasCover("A") || !c.HasCover("B") || !c.HasCover("C") || c.HasCover("D") {
		t.Fatalf("hasCover 不对: %v", c.has)
	}
}

// 有 ffmpeg 时跑真实生成：内嵌封面提取缩放、预览图生成。
func findTestFFmpeg(t *testing.T) (string, string) {
	ff, fp := FindFFmpeg(os.Getenv("RP_FFMPEG"), "")
	if ff == "" {
		t.Skip("没有 ffmpeg")
	}
	return ff, fp
}

func TestRealFFmpeg(t *testing.T) {
	ff, fp := findTestFFmpeg(t)
	dir := t.TempDir()
	vroot, mroot := filepath.Join(dir, "v"), filepath.Join(dir, "m")
	_ = os.MkdirAll(vroot, 0o755)
	_ = os.MkdirAll(filepath.Join(mroot, "al"), 0o755)
	run := func(args ...string) {
		t.Helper()
		cmd := exec.Command(ff, append([]string{"-hide_banner", "-loglevel", "error", "-y"}, args...)...)
		if out, err := cmd.CombinedOutput(); err != nil {
			t.Fatalf("ffmpeg %v: %v %s", args, err, out)
		}
	}
	run("-f", "lavfi", "-i", "testsrc=size=640x360:rate=10:duration=25", "-pix_fmt", "yuv420p", filepath.Join(vroot, "t.mp4"))
	png := filepath.Join(dir, "art.png")
	run("-f", "lavfi", "-i", "color=c=red:s=1000x800", "-frames:v", "1", png)
	run("-f", "lavfi", "-i", "sine=duration=1", "-i", png, "-map", "0:a", "-map", "1:v", "-c:a", "libmp3lame",
		"-c:v", "mjpeg", "-disposition:v", "attached_pic", filepath.Join(mroot, "al", "s.mp3"))

	vl := index.New("video", vroot)
	_ = vl.Scan()
	sb := NewStoryboards(vl, filepath.Join(dir, "sb"), ff, fp, 1)
	f, _ := vl.File("t.mp4")
	if _, err := sb.Get(f); err != ErrPending {
		t.Fatalf("首次应排队: %v", err)
	}
	var info *StoryboardInfo
	for i := 0; i < 100; i++ {
		time.Sleep(200 * time.Millisecond)
		if x, err := sb.Get(f); err == nil {
			info = x
			break
		} else if err != ErrPending {
			t.Fatal(err)
		}
	}
	if info == nil {
		t.Fatal("预览图没有生成")
	}
	js, _ := json.Marshal(info)
	if info.Interval != 2 || info.Count != 13 || info.Images != 1 || info.TileW != 160 || info.TileH != 90 {
		t.Fatalf("预览图参数不对: %s", js)
	}
	if _, err := os.Stat(sb.ImagePath(f, 0)); err != nil {
		t.Fatal("缺少第 0 张图")
	}

	ml := index.New("music", mroot)
	_ = ml.Scan()
	c := NewCovers(ml, filepath.Join(dir, "covers"), ff)
	p, err := c.ForFolder("al", nil)
	if err != nil {
		t.Fatal(err)
	}
	if fp != "" {
		out, _ := exec.Command(fp, "-v", "error", "-show_entries", "stream=width,height", "-of", "csv=p=0", p).Output()
		if w := strings.SplitN(strings.TrimSpace(string(out)), ",", 2)[0]; w != "512" {
			t.Fatalf("内嵌封面应缩放到 512 宽: %q", out)
		}
	}
	if !c.HasCover("al") {
		t.Fatal("提取成功后 hasCover 应为 true")
	}
}

// 歌曲旁边同名的图片是它的封面，优先于文件夹封面，缓存也不会被当成过期的清掉。
func TestSameNameCover(t *testing.T) {
	dir := t.TempDir()
	root := filepath.Join(dir, "m")
	writeFile(t, filepath.Join(root, "歌.mp3"), []byte("s"))
	writeFile(t, filepath.Join(root, "歌.JPG"), []byte("own"))
	writeFile(t, filepath.Join(root, "cover.jpg"), []byte("folder"))
	lib := index.New("music", root)
	_ = lib.Scan()
	c := NewCovers(lib, filepath.Join(dir, "covers"), "")
	s, _ := lib.File("歌.mp3")
	p, err := c.ForSong(s)
	if b, _ := os.ReadFile(p); err != nil || string(b) != "own" {
		t.Fatalf("应取同名图片：%q %v", b, err)
	}
	writeFile(t, c.jpgOf(s.Cover), []byte("x"))
	c.Sync()
	if _, err := os.Stat(c.jpgOf(s.Cover)); err != nil {
		t.Error("同名封面的缓存不应被清理")
	}
}

func TestQualityArgs(t *testing.T) {
	if ParseQuality("saver") != QualitySaver || ParseQuality("low") != QualityLow || ParseQuality("") != QualityFull {
		t.Fatal("ParseQuality")
	}
	for _, nv := range []bool{true, false} {
		if a := strings.Join(videoArgs(QualityLow, nv), " "); !strings.Contains(a, "min(480,ih)") || !strings.Contains(a, "1200k") {
			t.Fatalf("low nvenc=%v: %s", nv, a)
		}
		if a := strings.Join(videoArgs(QualitySaver, nv), " "); !strings.Contains(a, "min(720,ih)") {
			t.Fatalf("saver nvenc=%v: %s", nv, a)
		}
		if a := strings.Join(videoArgs(QualityFull, nv), " "); strings.Contains(a, "scale") {
			t.Fatalf("full nvenc=%v: %s", nv, a)
		}
	}
}

// 转码要边编边发：开头几片很快就能放，不能等到下一个关键帧（十来秒）才有第一片
func TestTranscodeStartsSoon(t *testing.T) {
	ffmpeg, _ := FindFFmpeg("", t.TempDir())
	if ffmpeg == "" {
		t.Skip("没有 ffmpeg")
	}
	args := append([]string{"-v", "error", "-f", "lavfi", "-i", "testsrc2=s=320x180:r=24:d=8", "-c:v", "libx264", "-preset", "veryfast", "-g", "250"}, muxArgs...)
	out, err := exec.Command(ffmpeg, args...).Output()
	if err != nil {
		t.Fatal(err)
	}
	if n := bytes.Count(out, []byte("moof")); n < 12 {
		t.Fatalf("8 秒只有 %d 片", n)
	}
}
