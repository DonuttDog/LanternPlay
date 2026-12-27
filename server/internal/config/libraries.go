package config

import (
	"log"
	"os"
	"path"
	"path/filepath"
	"slices"
	"strings"

	"remoteplayer/server/internal/texts"
)

// LibraryConf 是一个媒体库：电脑上的一个文件夹，里面的视频、音乐、图片都会列出来。
type LibraryConf struct {
	ID   string `json:"id"`
	Name string `json:"name"` // 显示名
	Path string `json:"path"` // 绝对路径
	// Private 是只在本机可见的子文件夹（相对路径，/ 分隔）：手机等其他设备看不到、也打不开。
	Private []string `json:"private,omitempty"`
	// ShareAll 为 true 时所有已配对设备可见；否则只有 ShareWith 里的设备可见。
	ShareAll  bool     `json:"shareAll"`
	ShareWith []string `json:"shareWith,omitempty"`
	// Remote 为 false 时，即使设备有外网权限，从外网也看不到这个库。
	Remote bool `json:"remote"`
}

// SharedWith 判断某台设备能否看到这个库（本机播放器不经过这里，总是可见）。
func (l LibraryConf) SharedWith(deviceID string) bool {
	return l.ShareAll || slices.Contains(l.ShareWith, deviceID)
}

// IsPrivate 判断相对路径 rel 是否位于仅本机可见的子文件夹里（含该文件夹本身）。
//
// 路径先规范化（\ 换成 /，去掉 ./ 和 ..），比较时不区分大小写（Windows 的文件名不区分大小写，
// 「private」和「Private」是同一个文件夹）。客户端传来的路径五花八门，所有判断都必须经过这里。
func (l LibraryConf) IsPrivate(rel string) bool {
	rel = foldRel(rel)
	for _, p := range l.Private {
		p = foldRel(p)
		if p != "" && (rel == p || strings.HasPrefix(rel, p+"/")) {
			return true
		}
	}
	return false
}

// foldRel 把相对路径规范成用来比较的形式：/ 分隔、没有 . 和 ..、首尾没有 /、小写。
// 越出根目录的 ..（如 ../x）在 path.Clean 后会留下 ..，原样保留：这种路径本来就会被 CleanRel 拒绝。
func foldRel(p string) string {
	p = strings.ReplaceAll(p, "\\", "/")
	p = strings.Trim(path.Clean("/"+p), "/")
	if p == "." {
		return ""
	}
	return strings.ToLower(p)
}

func (c *Config) clone(l LibraryConf) LibraryConf {
	l.Private = slices.Clone(l.Private)
	l.ShareWith = slices.Clone(l.ShareWith)
	return l
}

// LibraryList 返回所有库的副本。
func (c *Config) LibraryList() []LibraryConf {
	c.mu.Lock()
	defer c.mu.Unlock()
	out := make([]LibraryConf, len(c.Libraries))
	for i, l := range c.Libraries {
		out[i] = c.clone(l)
	}
	return out
}

func (c *Config) Library(id string) (LibraryConf, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	for _, l := range c.Libraries {
		if l.ID == id {
			return c.clone(l), true
		}
	}
	return LibraryConf{}, false
}

// ValidateLibraryPath 检查要添加的文件夹：必须是存在的绝对路径目录，且不能是磁盘根目录。
func ValidateLibraryPath(p string) (string, error) {
	if p == "" || !filepath.IsAbs(p) {
		return "", texts.T("bad_path_full")
	}
	p = filepath.Clean(p)
	if filepath.Dir(p) == p {
		return "", texts.T("no_whole_drive")
	}
	st, err := os.Stat(p)
	if err != nil || !st.IsDir() {
		return "", texts.T("folder_missing")
	}
	return p, nil
}

// AddLibrary 添加媒体库；默认共享给所有设备、允许外网（与原来的两个库一致），之后可在管理里调整。
func (c *Config) AddLibrary(name, path string, shareAll bool) (LibraryConf, error) {
	p, err := ValidateLibraryPath(path)
	if err != nil {
		return LibraryConf{}, err
	}
	name = strings.TrimSpace(name)
	if name == "" {
		name = filepath.Base(p)
	}
	c.mu.Lock()
	for _, l := range c.Libraries {
		if strings.EqualFold(filepath.Clean(l.Path), p) {
			c.mu.Unlock()
			return LibraryConf{}, texts.T("lib_added_already", "Name", l.Name)
		}
	}
	l := LibraryConf{ID: newLibraryID + randomHex(6), Name: name, Path: p, ShareAll: shareAll, Remote: true}
	c.Libraries = append(c.Libraries, l)
	c.mu.Unlock()
	return c.clone(l), c.Save()
}

// UpdateLibrary 修改媒体库（不允许改 ID、路径）。
func (c *Config) UpdateLibrary(id string, f func(*LibraryConf)) (LibraryConf, error) {
	c.mu.Lock()
	var out LibraryConf
	found := false
	for i := range c.Libraries {
		if c.Libraries[i].ID == id {
			l := c.clone(c.Libraries[i])
			f(&l)
			l.ID, l.Path = c.Libraries[i].ID, c.Libraries[i].Path
			l.Name = strings.TrimSpace(l.Name)
			if l.Name == "" {
				l.Name = c.Libraries[i].Name
			}
			c.Libraries[i] = l
			out, found = c.clone(l), true
			break
		}
	}
	c.mu.Unlock()
	if !found {
		return LibraryConf{}, ErrLibraryNotFound
	}
	return out, c.Save()
}

// SetLibraryPath 改媒体库的位置（换了硬盘、移动了文件夹）。ID 不变，所以共享、私密设置和各设备上的进度、收藏都还在。
func (c *Config) SetLibraryPath(id, path string) (LibraryConf, error) {
	p, err := ValidateLibraryPath(path)
	if err != nil {
		return LibraryConf{}, err
	}
	c.mu.Lock()
	at := slices.IndexFunc(c.Libraries, func(l LibraryConf) bool { return l.ID == id })
	if at < 0 {
		c.mu.Unlock()
		return LibraryConf{}, ErrLibraryNotFound
	}
	for i, l := range c.Libraries {
		if i != at && strings.EqualFold(filepath.Clean(l.Path), p) {
			c.mu.Unlock()
			return LibraryConf{}, texts.T("lib_is_already", "Name", l.Name)
		}
	}
	c.Libraries[at].Path = p
	out := c.clone(c.Libraries[at])
	c.mu.Unlock()
	return out, c.Save()
}

// ErrLibraryNotFound：没有这个 ID 的媒体库。
var ErrLibraryNotFound = texts.T("library_not_found")

// RemoveLibrary 只是不再管理这个文件夹，不会删除任何文件。
func (c *Config) RemoveLibrary(id string) error {
	c.mu.Lock()
	n := len(c.Libraries)
	c.Libraries = slices.DeleteFunc(c.Libraries, func(l LibraryConf) bool { return l.ID == id })
	removed := len(c.Libraries) != n
	c.mu.Unlock()
	if !removed {
		return ErrLibraryNotFound
	}
	// 移除已经写进配置，才算数：没写进去的话，重启后这个库又会回来，手机却已经把它的私密标记清掉了
	if err := c.Save(); err != nil {
		return err
	}
	if !strings.HasPrefix(id, newLibraryID) {
		return nil
	}
	c.mu.Lock()
	c.Removed = append(c.Removed, id)
	c.mu.Unlock()
	if err := c.Save(); err != nil {
		log.Printf("[媒体库] 没记下移除过哪个库，手机要手动清理: %v", err)
	}
	return nil
}

// newLibraryID 是随机生成的库 ID 的开头。0.7 及以前的两个库在每台电脑上都叫 video 和 music，
// 移除后不记：手机上的 video 可能是另一台电脑的。
const newLibraryID = "lib-"

// RemovedLibraries 返回确实移除了、不会再回来的库的 ID，手机据此清掉它留下的私密标记和记录。
// 用旧的配置恢复过的，库还在就不算。
func (c *Config) RemovedLibraries() []string {
	c.mu.Lock()
	defer c.mu.Unlock()
	out := []string{}
	for _, id := range c.Removed {
		if !slices.ContainsFunc(c.Libraries, func(l LibraryConf) bool { return l.ID == id }) {
			out = append(out, id)
		}
	}
	return out
}
