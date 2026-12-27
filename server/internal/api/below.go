package api

import (
	"math/rand/v2"
	"net/http"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/index"
	"remoteplayer/server/internal/texts"
)

// 连同子文件夹随机：列表里说明子文件夹里有没有东西可放（below），点了再来取有哪些文件夹（under）或打乱好的一批（shuffle）。
// 怎么认系列、挑哪一个由客户端决定（core 的 RandomPick），本机库和离线时用的是同一套。

const (
	// albumMin：文件夹里至少这么多张图才算一本漫画、一组图；零散一两张多半是海报、封面
	albumMin = 3
	// shuffleMax：打乱时最多给这么多个，再多队列又大又放不完
	shuffleMax = 1000
)

// belowDTO 是子文件夹里（不含这一层）一共有多少。
type belowDTO struct {
	Videos int `json:"videos"`
	Songs  int `json:"songs"`
	Albums int `json:"albums"` // 图片文件夹的个数，不是张数
}

// walkBelow 走一遍 f 和它的子文件夹。只在电脑上可见的子文件夹不进去，在电脑上也一样：
// 随机不该把它们翻出来。人已经在这种文件夹里时才算。
func walkBelow(f *index.Folder, c *client, conf config.LibraryConf, visit func(*index.Folder)) {
	inside := conf.IsPrivate(f.Path)
	var walk func(*index.Folder)
	walk = func(d *index.Folder) {
		visit(d)
		for _, x := range d.Folders {
			if hidden(c, conf, x.Path) || !inside && conf.IsPrivate(x.Path) {
				continue
			}
			walk(x)
		}
	}
	walk(f)
}

func isAlbum(n index.Counts) bool { return n.Images >= albumMin && n.Videos == 0 && n.Songs == 0 }

func belowOf(f *index.Folder, c *client, conf config.LibraryConf) belowDTO {
	var b belowDTO
	walkBelow(f, c, conf, func(d *index.Folder) {
		if d == f {
			return
		}
		n := d.Counts()
		b.Videos += n.Videos
		b.Songs += n.Songs
		if isAlbum(n) {
			b.Albums++
		}
	})
	return b
}

// belowArgs 取 under、shuffle 共用的参数。失败时已写好响应。
func (s *Server) belowArgs(w http.ResponseWriter, r *http.Request) (f *index.Folder, conf config.LibraryConf, typ string, ok bool) {
	lib, conf, ok := s.libOf(w, r)
	if !ok {
		return nil, conf, "", false
	}
	f, ok = lib.Index.Folder(r.URL.Query().Get("path"))
	if !ok || hidden(clientOf(r), conf, f.Path) {
		jsonErr(w, r, http.StatusNotFound, texts.T("folder_missing"))
		return nil, conf, "", false
	}
	typ = r.URL.Query().Get("type")
	if typ != index.Video && typ != index.Audio && typ != index.Image {
		jsonErr(w, r, http.StatusBadRequest, texts.T("unsupported_type"))
		return nil, conf, "", false
	}
	return f, conf, typ, true
}

type underDTO struct {
	Path  string   `json:"path"`
	Count int      `json:"count"`
	Names []string `json:"names,omitempty"` // 只有视频给：要靠名字认是不是连续剧
}

// under 列出这个文件夹和它的子文件夹里，直接放着某类文件的那些。
func (s *Server) under(w http.ResponseWriter, r *http.Request) {
	f, conf, typ, ok := s.belowArgs(w, r)
	if !ok {
		return
	}
	out := []underDTO{}
	walkBelow(f, clientOf(r), conf, func(d *index.Folder) {
		if typ == index.Image && !isAlbum(d.Counts()) {
			return
		}
		u := underDTO{Path: d.Path}
		for _, x := range d.Files {
			if x.Type != typ {
				continue
			}
			u.Count++
			if typ == index.Video {
				u.Names = append(u.Names, x.Name)
			}
		}
		if u.Count > 0 {
			out = append(out, u)
		}
	})
	writeList(w, r, map[string]any{"folders": out})
}

// shuffled 把这个文件夹和子文件夹里的某类文件打乱，给出前 shuffleMax 个。
func (s *Server) shuffled(w http.ResponseWriter, r *http.Request) {
	f, conf, typ, ok := s.belowArgs(w, r)
	if !ok {
		return
	}
	all := []*index.File{}
	walkBelow(f, clientOf(r), conf, func(d *index.Folder) {
		for _, x := range d.Files {
			if x.Type == typ {
				all = append(all, x)
			}
		}
	})
	rand.Shuffle(len(all), func(i, j int) { all[i], all[j] = all[j], all[i] })
	writeList(w, r, map[string]any{"total": len(all), "items": all[:min(len(all), shuffleMax)]})
}
