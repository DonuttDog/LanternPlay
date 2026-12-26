package api

import (
	"net/http"
	"strings"
)

// activityWriter 每发出一块数据就报一次「有人在用」。不能只在请求开始时报：一个视频的请求能持续几个小时；
// 也不能「请求没结束就算在用」：手机暂停着放一晚上，连接一直开着，电脑就一晚上睡不了。
type activityWriter struct {
	http.ResponseWriter
	touch func()
}

func (w *activityWriter) Write(b []byte) (int, error) {
	n, err := w.ResponseWriter.Write(b)
	if n > 0 {
		w.touch()
	}
	return n, err
}

// Flush 让转码流能及时推给客户端。
func (w *activityWriter) Flush() {
	if f, ok := w.ResponseWriter.(http.Flusher); ok {
		f.Flush()
	}
}

func (w *activityWriter) Unwrap() http.ResponseWriter { return w.ResponseWriter }

// track 把手机的这次请求算成有人在用。App 自己查连接、查更新的不算：手机开着 App 放一边时也会来。
// 本机播放器不经过这里：它放视频、放歌时系统自己就不会睡。
func (s *Server) track(w http.ResponseWriter, r *http.Request) http.ResponseWriter {
	if s.Active == nil || r.URL.Path == "/api/remote" || strings.HasPrefix(r.URL.Path, "/api/app/latest") {
		return w
	}
	s.Active()
	return &activityWriter{ResponseWriter: w, touch: s.Active}
}
