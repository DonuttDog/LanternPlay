package api

import (
	"errors"
	"fmt"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"strings"

	"remoteplayer/server/internal/config"
)

// 管理操作。托盘的网页管理页（/admin 表单）和电脑播放器的设置（/api/admin JSON）都调这里，
// 两边行为一致：名字和路径怎么清理、哪些改动写进安全记录、写盘失败怎么算。
// 返回的错误若是 config.SaveError，表示改动已经生效、只是没存进配置（重启后会丢），界面要用 saveFailed 提示。

// libraryChange 是对媒体库的修改；nil 的字段不改。
type libraryChange struct {
	Name      *string   `json:"name"`
	Private   *[]string `json:"private"`
	ShareAll  *bool     `json:"shareAll"`
	ShareWith *[]string `json:"shareWith"`
	Remote    *bool     `json:"remote"`
}

// deviceChange 是对已配对手机的修改；nil 的字段不改。
type deviceChange struct {
	Name       *string `json:"name"`
	Remote     *bool   `json:"remote"`
	EditLyrics *bool   `json:"editLyrics"`
}

func (s *Server) addLibrary(name, path string, shareAll bool) (config.LibraryConf, error) {
	path = strings.Trim(strings.TrimSpace(path), `"`) // 从资源管理器「复制路径」会带引号
	c, err := s.Libs.Add(name, path, shareAll)
	if err == nil || config.IsSaveError(err) {
		s.Event("添加了媒体库「" + c.Name + "」")
	}
	return c, err
}

// updateLibrary 修改库的设置。missing 是写了、但在库里找不到的私密子文件夹（拼错了就没藏住，要提醒用户）。
func (s *Server) updateLibrary(id string, ch libraryChange) (conf config.LibraryConf, missing []string, err error) {
	before, _ := s.Cfg.Library(id)
	conf, err = s.Cfg.UpdateLibrary(id, func(l *config.LibraryConf) {
		if ch.Name != nil {
			l.Name = *ch.Name // 去空格、空名字保持原名由 config 负责
		}
		if ch.Private != nil {
			l.Private = cleanPaths(*ch.Private)
		}
		if ch.ShareAll != nil {
			l.ShareAll = *ch.ShareAll
		}
		if ch.ShareWith != nil {
			l.ShareWith = slices.Compact(slices.Sorted(slices.Values(*ch.ShareWith)))
		}
		if ch.Remote != nil {
			l.Remote = *ch.Remote
		}
	})
	if err != nil && !config.IsSaveError(err) {
		return conf, nil, err
	}
	// 谁能看到什么变了，记进安全记录
	if before.ShareAll != conf.ShareAll || before.Remote != conf.Remote || !slices.Equal(before.ShareWith, conf.ShareWith) {
		s.Event("修改了媒体库「" + conf.Name + "」的共享范围")
	}
	if !slices.Equal(before.Private, conf.Private) {
		s.Event("修改了媒体库「" + conf.Name + "」只在电脑可见的子文件夹")
	}
	for _, p := range conf.Private {
		if _, e := os.Stat(filepath.Join(conf.Path, filepath.FromSlash(p))); e != nil {
			missing = append(missing, p)
		}
	}
	return conf, missing, err
}

// notSameError：新位置里找不到多少原来的文件，要用户确认一次。
type notSameError struct{ found, total int }

func (e notSameError) Error() string {
	if e.found == 0 {
		return "新位置里没有找到这个库原来的文件，可能选错了文件夹。"
	}
	return fmt.Sprintf("抽查了 %d 个原来的文件，新位置里只有 %d 个，可能选错了文件夹，或者还没复制完。", e.total, e.found)
}

// moveLibrary 改库的位置。force 为 false 时先核对里面是不是原来的文件，对不上返回 notSameError。
func (s *Server) moveLibrary(id, path string, force bool) (config.LibraryConf, error) {
	path, err := config.ValidateLibraryPath(strings.Trim(strings.TrimSpace(path), `"`))
	if err != nil {
		return config.LibraryConf{}, err
	}
	if _, ok := s.Cfg.Library(id); !ok {
		return config.LibraryConf{}, config.ErrLibraryNotFound
	}
	if !force {
		if found, total := s.Libs.Compare(id, path); total > 0 && found*2 < total {
			return config.LibraryConf{}, notSameError{found, total}
		}
	}
	c, err := s.Libs.Relocate(id, path)
	if err == nil || config.IsSaveError(err) {
		s.Event("更改了媒体库「" + c.Name + "」的位置")
	}
	return c, err
}

func (s *Server) removeLibrary(id string) (config.LibraryConf, error) {
	conf, ok := s.Cfg.Library(id)
	if !ok {
		return conf, config.ErrLibraryNotFound
	}
	err := s.Libs.Remove(id)
	if err != nil && !config.IsSaveError(err) {
		return conf, err
	}
	if s.Progress != nil {
		s.Progress.Forget(id)
	}
	s.Event("移除了媒体库「" + conf.Name + "」（文件未删除）")
	return conf, err
}

// updateDevice 修改一台手机；ok=false 表示没有这台手机。
func (s *Server) updateDevice(id string, ch deviceChange) (ok bool, err error) {
	var before config.Device
	for _, d := range s.Cfg.DeviceList() {
		if d.ID == id {
			before = d
		}
	}
	name := ""
	if ch.Name != nil {
		name = config.CleanDeviceName(*ch.Name)
	}
	ok, err = s.Cfg.UpdateDevice(id, func(d *config.Device) {
		if name != "" {
			d.Name = name
		}
		if ch.Remote != nil {
			d.Remote = *ch.Remote
		}
		if ch.EditLyrics != nil {
			d.EditLyrics = *ch.EditLyrics
		}
	})
	if ok && ch.Remote != nil && *ch.Remote != before.Remote {
		if *ch.Remote {
			s.Event("允许「" + before.Name + "」从外网连接")
		} else {
			s.Event("禁止「" + before.Name + "」从外网连接")
		}
	}
	return ok, err
}

// SetPublic 开关「允许外网访问」（托盘菜单、管理页、播放器设置共用）。
func (s *Server) SetPublic(on bool) error {
	err := s.Cfg.SetRemote(func(c *config.Config) { c.AllowPublic = on })
	if err != nil && !config.IsSaveError(err) {
		return err
	}
	if on {
		s.Event("已开启外网访问")
	} else {
		s.Event("已关闭外网访问")
	}
	s.Remote.Kick()
	return err
}

// adminFail 把管理操作的错误写成 JSON：没存上 500、找不到 404、其他（输入不对）400。
func adminFail(w http.ResponseWriter, err error) {
	var ns notSameError
	switch {
	case errors.As(err, &ns):
		jsonErr(w, http.StatusConflict, err.Error())
	case config.IsSaveError(err):
		jsonErr(w, http.StatusInternalServerError, saveFailed(err))
	case errors.Is(err, config.ErrLibraryNotFound):
		jsonErr(w, http.StatusNotFound, err.Error())
	default:
		jsonErr(w, http.StatusBadRequest, err.Error())
	}
}

// formMsg 是管理页上显示的错误。
func formMsg(err error) string {
	if config.IsSaveError(err) {
		return saveFailed(err)
	}
	return err.Error()
}
