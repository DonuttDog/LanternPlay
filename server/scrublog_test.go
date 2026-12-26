package main

import "testing"

func TestScrubText(t *testing.T) {
	keep := "2026/12/24 01:00:00 RemotePlayer 0.18.0 启动；2 个媒体库\n"
	keep2 := "2026/12/24 01:00:03 [预览图] #0a1b2c3d：13 帧，间隔 2 秒，用时 1s\n2026/12/24 01:00:03 [预览图] 清理了 3 个过期缓存\n2026/12/24 01:00:04 [图片] #0a1b2c3d 转换失败: exit status 1\n"
	in := keep +
		"2026/12/24 01:00:01 手机访问地址 http://192.168.1.2:8686 ，配对码 012345\n" +
		"2026/12/24 01:00:01 已更换配对码：012345\n" +
		"2026/12/24 01:00:02 [预览图] 私人/某视频.mp4：13 帧，间隔 2 秒，用时 1s\n" +
		"2026/12/24 01:00:02 [缩略图] 私人/某视频.mp4 失败: exit status 1 第一行\n第二行 D:\\私人\\某视频.mp4\n" +
		"2026/12/24 01:00:02 [转码] 出错: exit status 1 D:\\私人\\某视频.mp4\n" +
		keep2
	if got := scrubText(in); got != keep+keep2 {
		t.Fatalf("剩下的不对:\n%s", got)
	}
	if got := scrubText(keep + keep2); got != keep+keep2 {
		t.Fatal("新日志不该再被删行")
	}
}
