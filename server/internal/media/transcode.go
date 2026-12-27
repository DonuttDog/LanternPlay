package media

import (
	"context"
	"io"
	"log"
	"net/http"
	"os/exec"
	"strconv"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/texts"
)

// Transcoder 把手机放不了的文件实时转成 H.264 + AAC 的分片 MP4 流。
// 优先用 NVIDIA NVENC 硬件编码，不可用时退回 libx264。
type Transcoder struct {
	FFmpeg  string
	FFprobe string

	once  sync.Once
	nvenc bool
}

func (t *Transcoder) HasNVENC() bool {
	t.once.Do(func() {
		if t.FFmpeg == "" {
			return
		}
		_, err := runFF(context.Background(), Foreground, 15*time.Second, t.FFmpeg, "-hide_banner", "-loglevel", "error",
			"-f", "lavfi", "-i", "color=c=black:s=256x256:d=0.2", "-c:v", "h264_nvenc", "-f", "null", "-")
		t.nvenc = err == nil
		log.Printf("[转码] NVENC 硬件编码可用: %v", t.nvenc)
	})
	return t.nvenc
}

// Duration 用 ffprobe 读取时长（秒）。
func (t *Transcoder) Duration(src string) (float64, error) {
	if t.FFprobe == "" {
		return 0, nil
	}
	out, err := probeOut(context.Background(), Foreground, 20*time.Second, t.FFprobe, "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", src)
	if err != nil {
		return 0, err
	}
	return strconv.ParseFloat(strings.TrimSpace(string(out)), 64)
}

// 转码画质：QualityFull 保持原分辨率；QualitySaver 720p 约 2.5 Mbps；QualityLow 480p 约 1 Mbps。
// 后两种用于外网（家里上传带宽有限、在外面网速慢）。
const (
	QualityFull = iota
	QualitySaver
	QualityLow
)

// ParseQuality 把请求里的 q 参数换成画质档位
func ParseQuality(q string) int {
	switch q {
	case "saver":
		return QualitySaver
	case "low":
		return QualityLow
	}
	return QualityFull
}

// videoArgs 视频编码参数（不含输入输出）
func videoArgs(quality int, nvenc bool) []string {
	var scale, rate, maxrate, buf string
	switch quality {
	case QualitySaver:
		scale, rate, maxrate, buf = "scale=-2:'min(720,ih)'", "2200k", "2800k", "5600k"
	case QualityLow:
		scale, rate, maxrate, buf = "scale=-2:'min(480,ih)'", "900k", "1200k", "2400k"
	default:
		if nvenc {
			return []string{"-c:v", "h264_nvenc", "-preset", "p4", "-rc", "vbr", "-cq", "23", "-b:v", "0"}
		}
		return []string{"-c:v", "libx264", "-preset", "veryfast", "-crf", "23"}
	}
	if nvenc {
		return []string{"-vf", scale, "-c:v", "h264_nvenc", "-preset", "p4", "-rc", "vbr", "-b:v", rate, "-maxrate", maxrate, "-bufsize", buf}
	}
	crf := "25"
	if quality == QualityLow {
		crf = "27"
	}
	return []string{"-vf", scale, "-c:v", "libx264", "-preset", "veryfast", "-crf", crf, "-maxrate", maxrate, "-bufsize", buf}
}

// muxArgs 输出参数。不只在关键帧处分片：编码器十来秒才放一个关键帧，等它的话开头、拖进度都要先编完十秒才有东西发出去。
// 每半秒一片，编出来就能发；画质和码率不变。
var muxArgs = []string{"-movflags", "frag_keyframe+empty_moov+default_base_moof", "-frag_duration", "500000", "-f", "mp4", "pipe:1"}

// Stream 从 start 秒开始转码并写入 w；客户端断开时 ffmpeg 随之结束。quality 见 QualityFull 等。
func (t *Transcoder) Stream(w http.ResponseWriter, r *http.Request, src string, start float64, audioOnly bool, quality int) {
	args := []string{"-hide_banner", "-loglevel", "error"}
	if start > 0 {
		args = append(args, "-ss", strconv.FormatFloat(start, 'f', 3, 64))
	}
	args = append(args, "-i", src, "-sn", "-dn")
	if audioOnly {
		args = append(args, "-vn", "-map", "0:a:0", "-c:a", "aac", "-b:a", "256k")
	} else {
		args = append(args, "-map", "0:v:0", "-map", "0:a:0?")
		args = append(args, videoArgs(quality, t.HasNVENC())...)
		ab := map[int]string{QualityFull: "192k", QualitySaver: "128k", QualityLow: "96k"}[quality]
		args = append(args, "-pix_fmt", "yuv420p", "-c:a", "aac", "-ac", "2", "-b:a", ab)
	}
	args = append(args, muxArgs...)

	cmd := exec.CommandContext(r.Context(), t.FFmpeg, args...)
	foreground(cmd)
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		log.Printf("转码启动失败: %v", err)
		texts.Fail(w, r, 500, texts.T("ffmpeg_not_started"))
		return
	}
	var stderr strings.Builder
	cmd.Stderr = &stderr
	if err := StartTracked(cmd); err != nil {
		log.Printf("转码启动失败: %v", err)
		texts.Fail(w, r, 500, texts.T("ffmpeg_not_started"))
		return
	}
	if audioOnly {
		w.Header().Set("Content-Type", "audio/mp4")
	} else {
		w.Header().Set("Content-Type", "video/mp4")
	}
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(http.StatusOK)
	_, _ = io.Copy(w, stdout)
	if err := cmd.Wait(); err != nil && r.Context().Err() == nil {
		log.Printf("[转码] 没转完: %v %s", err, logText(stderr.String(), src))
	}
}
