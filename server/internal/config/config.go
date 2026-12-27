// Package config 读写服务端配置 config.json（放在 exe 同目录，不进仓库）。
package config

import (
	"crypto/rand"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"math/big"
	"os"
	"path/filepath"
	"sync"

	"remoteplayer/server/internal/texts"
)

type Config struct {
	Format    int    `json:"format"` // 配置格式版本，见 migrate.go
	Port      int    `json:"port"`
	PairCode  string `json:"pairCode"`
	FFmpeg    string `json:"ffmpeg"`   // 留空则自动查找
	CacheDir  string `json:"cacheDir"` // 缩略图等缓存
	ThumbJobs int    `json:"thumbJobs"`
	Language  string `json:"language,omitempty"` // 托盘和网页的语言，见 texts.SetUI；0.28 以前的没有，当作中文

	Libraries []LibraryConf `json:"libraries"`
	Devices   []Device      `json:"devices"`
	// Removed 是移除过的媒体库的 ID，见 RemovedLibraries；0.29 及以前移除的没有记
	Removed []string `json:"removed,omitempty"`
	// 远程访问
	RemotePort  int    `json:"remotePort"`  // HTTPS 端口（局域网外、组网、公网都走它）
	AllowPublic bool   `json:"allowPublic"` // 允许公网 IP 直连（默认关）
	NoUPnP      bool   `json:"noUPnP"`      // 不在路由器上自动映射 IPv4 端口
	DDNSURL     string `json:"ddnsURL"`     // 可选：地址变化时请求的动态域名更新地址，{ipv6} {ipv4} 会被替换
	DDNSHost    string `json:"ddnsHost"`    // 可选：动态域名，手机会把它当作一个候选地址
	Tailnet     bool   `json:"tailnet"`     // 打开内置组网（Tailscale），登录状态存在 tailnet 文件夹

	// Migrated 表示这次启动刚把旧格式的配置转换过来。
	Migrated bool `json:"-"`
	// restored 表示 config.json 读不出来，这次用的是备份
	restored bool

	// touched 是各设备的访问时间上次写盘的时刻（设备 id → 秒），见 Touch
	touched map[string]int64

	mu   sync.Mutex
	path string
}

// Load 读取 dir/config.json；读不出来时用上次保存时留的备份 config.json.bak；两个都没有才按全新安装创建。
func Load(dir string) (*Config, error) {
	p := filepath.Join(dir, "config.json")
	c := &Config{path: p}
	b, err := readConfig(p, c)
	if err != nil {
		// 配置丢了或坏了：不能当成全新安装（会丢掉共享和私密设置），先试备份
		bak, berr := readConfig(p+".bak", c)
		if berr != nil {
			if os.IsNotExist(err) && os.IsNotExist(berr) {
				b = nil // 全新安装
			} else if os.IsNotExist(err) {
				return nil, texts.T("config_gone", "Err", berr)
			} else {
				return nil, texts.T("config_unreadable", "Err", err, "BackupErr", berr)
			}
		} else {
			log.Printf("config.json 读不出来（%v），已改用备份 config.json.bak", err)
			b, err = bak, nil
			c.restored = true
		}
	}
	fresh := os.IsNotExist(err)
	if !fresh && c.Format < currentFormat {
		if err := c.migrate(b); err != nil {
			return nil, err
		}
	}
	changed := c.fillDefaults(dir, fresh) || c.Format != currentFormat || c.restored
	c.Format = currentFormat
	if changed || fresh {
		if err := c.Save(); err != nil {
			return nil, err
		}
	}
	return c, nil
}

func (c *Config) fillDefaults(dir string, fresh bool) bool {
	changed := false
	parent := filepath.Dir(dir)
	// 全新安装：旁边正好有「视频」「音乐」（或 Videos、Music）文件夹就直接加进来，但和手动添加的库一样默认不共享、不开外网，
	// 由用户在播放器里决定共享给谁（里面可能有私人文件夹）
	if fresh {
		c.Language = texts.Auto
		for _, name := range []string{"视频", "音乐", "Videos", "Music"} { // 不翻：文件夹就叫这个名字
			if p := filepath.Join(parent, name); isDir(p) {
				c.Libraries = append(c.Libraries, LibraryConf{ID: newLibraryID + randomHex(6), Name: name, Path: p})
			}
		}
	}
	if c.Port == 0 {
		c.Port, changed = 8686, true
	}
	if c.PairCode == "" {
		c.PairCode, changed = RandomCode(), true
	}
	if c.CacheDir == "" {
		c.CacheDir, changed = filepath.Join(dir, "cache"), true
	}
	if c.RemotePort == 0 {
		c.RemotePort, changed = 8688, true
	}
	if c.ThumbJobs == 0 {
		c.ThumbJobs, changed = 2, true
	}
	return changed
}

func isDir(p string) bool { st, err := os.Stat(p); return err == nil && st.IsDir() }

// readConfig 读取并解析一个配置文件，返回原始内容（迁移旧格式时要用）。
func readConfig(p string, c *Config) ([]byte, error) {
	b, err := os.ReadFile(p)
	if err != nil {
		return nil, err
	}
	if err := json.Unmarshal(b, c); err != nil {
		return nil, texts.T("config_bad", "File", filepath.Base(p), "Err", err)
	}
	return b, nil
}

// Save 写入 config.json：先完整写到临时文件并刷到磁盘再替换（断电也不会只剩半个文件），
// 再同样写一份 config.json.bak。备份存的是新内容而不是上一版：否则吊销的设备还留在备份里，
// 哪天从备份恢复，它的令牌又能用了。
func (c *Config) Save() error {
	c.mu.Lock()
	defer c.mu.Unlock()
	b, err := json.MarshalIndent(c, "", "  ")
	if err != nil {
		return err
	}
	if err := WriteFileSync(c.path, b); err != nil {
		return &SaveError{err}
	}
	if err := WriteFileSync(c.path+".bak", b); err != nil {
		log.Printf("写配置备份失败: %v", err)
	}
	return nil
}

// Path 是 config.json 的位置。
func (c *Config) Path() string { return c.path }

// SaveError 表示改动已经生效（这次运行里），但没写进 config.json：重启后会丢。
// 调用方用 errors.As 区分它和「没改成」的错误。
type SaveError struct{ Err error }

func (e *SaveError) Error() string { return e.Err.Error() }
func (e *SaveError) Unwrap() error { return e.Err }

// IsSaveError 判断是不是「改了但没存上」。
func IsSaveError(err error) bool {
	var se *SaveError
	return errors.As(err, &se)
}

// WriteFileSync 原子地写文件：写临时文件、刷盘、替换（Windows 上 os.Rename 会覆盖已有文件）。
func WriteFileSync(p string, b []byte) error {
	tmp := p + ".tmp"
	f, err := os.OpenFile(tmp, os.O_WRONLY|os.O_CREATE|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	if _, err := f.Write(b); err != nil {
		f.Close()
		return err
	}
	if err := f.Sync(); err != nil {
		f.Close()
		return err
	}
	if err := f.Close(); err != nil {
		return err
	}
	return os.Rename(tmp, p)
}

// ResetPairing 换一个配对码并吊销所有已配对设备。
func (c *Config) ResetPairing() error {
	c.mu.Lock()
	c.PairCode = RandomCode()
	c.Devices = nil
	c.mu.Unlock()
	return c.Save()
}

// RotateCode 只换配对码，已配对的设备不受影响（吊销设备后用，防止它拿旧码重新配对）。
func (c *Config) RotateCode() string {
	c.mu.Lock()
	c.PairCode = RandomCode()
	code := c.PairCode
	c.mu.Unlock()
	if err := c.Save(); err != nil {
		log.Printf("保存新配对码失败: %v", err)
	}
	return code
}

// Remote 是远程访问设置的快照（这些字段运行时会被管理页修改，读取要加锁）。
type Remote struct {
	Port, RemotePort int
	AllowPublic      bool
	NoUPnP           bool
	DDNSURL          string
	DDNSHost         string
	Tailnet          bool
}

// Remote 在锁内读取远程访问设置。
func (c *Config) Remote() Remote {
	c.mu.Lock()
	defer c.mu.Unlock()
	return Remote{Port: c.Port, RemotePort: c.RemotePort, AllowPublic: c.AllowPublic, NoUPnP: c.NoUPnP, DDNSURL: c.DDNSURL, DDNSHost: c.DDNSHost, Tailnet: c.Tailnet}
}

// SetRemote 修改远程访问设置并保存。
func (c *Config) SetRemote(f func(c *Config)) error {
	c.mu.Lock()
	f(c)
	c.mu.Unlock()
	return c.Save()
}

// SetLanguage 记下界面语言（见 texts.SetUI）。
func (c *Config) SetLanguage(l string) error {
	c.mu.Lock()
	same := c.Language == l
	c.Language = l
	c.mu.Unlock()
	if same {
		return nil
	}
	return c.Save()
}

func (c *Config) Code() string {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.PairCode
}

// RandomCode 返回 6 位数字配对码。
func RandomCode() string {
	n, _ := rand.Int(rand.Reader, big.NewInt(1000000))
	return fmt.Sprintf("%06d", n.Int64())
}
