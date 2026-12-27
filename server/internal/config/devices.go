package config

import (
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"log"
	"strings"
	"time"

	"remoteplayer/server/internal/texts"
)

// Device 是一台已配对的手机。令牌只存 SHA-256，配置文件泄露也拿不到可用的令牌。
type Device struct {
	ID         string `json:"id"`
	Name       string `json:"name"`
	TokenHash  string `json:"tokenHash"`
	Created    int64  `json:"created"`
	LastSeen   int64  `json:"lastSeen,omitempty"`
	LastIP     string `json:"lastIP,omitempty"`
	LastRemote int64  `json:"lastRemote,omitempty"` // 最近一次从外网访问的时间
	// 权限
	Remote     bool `json:"remote"`     // 允许从外网（公网 IP）连接
	EditLyrics bool `json:"editLyrics"` // 允许修改电脑上的歌词文件
}

func hashToken(t string) string {
	h := sha256.Sum256([]byte(t))
	return hex.EncodeToString(h[:])
}

func randomHex(n int) string {
	b := make([]byte, n)
	if _, err := rand.Read(b); err != nil {
		panic(err)
	}
	return hex.EncodeToString(b)
}

// DeviceByToken 返回令牌对应设备的副本。比较用常数时间，避免计时侧信道。
func (c *Config) DeviceByToken(t string) (Device, bool) {
	if t == "" {
		return Device{}, false
	}
	h := []byte(hashToken(t))
	c.mu.Lock()
	defer c.mu.Unlock()
	for _, d := range c.Devices {
		if subtle.ConstantTimeCompare(h, []byte(d.TokenHash)) == 1 {
			return d, true
		}
	}
	return Device{}, false
}

// HasToken 判断令牌是否属于已配对设备。
func (c *Config) HasToken(t string) bool {
	_, ok := c.DeviceByToken(t)
	return ok
}

// AddDevice 新配对一台设备，返回令牌（只在此刻出现一次）。
func (c *Config) AddDevice(name string) (string, Device, error) {
	t := randomHex(24)
	if name == "" {
		name = texts.T("phone").In(texts.UI())
	}
	if r := []rune(name); len(r) > 40 {
		name = string(r[:40])
	}
	d := Device{ID: randomHex(6), Name: name, TokenHash: hashToken(t), Created: time.Now().Unix(), Remote: true, EditLyrics: true}
	c.mu.Lock()
	c.Devices = append(c.Devices, d)
	c.mu.Unlock()
	return t, d, c.Save()
}

// Devices 返回全部设备的副本。
func (c *Config) DeviceList() []Device {
	c.mu.Lock()
	defer c.mu.Unlock()
	return append([]Device(nil), c.Devices...)
}

// UpdateDevice 修改一台设备并保存；找不到返回 false，写盘失败返回错误（内存里已经改了）。
func (c *Config) UpdateDevice(id string, f func(*Device)) (bool, error) {
	c.mu.Lock()
	found := false
	for i := range c.Devices {
		if c.Devices[i].ID == id {
			f(&c.Devices[i])
			found = true
		}
	}
	c.mu.Unlock()
	if !found {
		return false, nil
	}
	return true, c.Save()
}

// RemoveDevice 吊销一台设备：它的令牌立即失效。写盘失败时返回错误——这时重启后它会回来，调用方要告诉用户。
func (c *Config) RemoveDevice(id string) (bool, error) {
	c.mu.Lock()
	out := c.Devices[:0]
	found := false
	for _, d := range c.Devices {
		if d.ID == id {
			found = true
			continue
		}
		out = append(out, d)
	}
	c.Devices = out
	c.mu.Unlock()
	if !found {
		return false, nil
	}
	return true, c.Save()
}

// Touch 记录设备最近一次访问；每台设备最多每 5 分钟写一次盘（换地址也不提前写：手机同时用两个地址时会来回变）。
func (c *Config) Touch(id, ip string, remote bool) {
	now := time.Now().Unix()
	save := false
	c.mu.Lock()
	for i := range c.Devices {
		d := &c.Devices[i]
		if d.ID != id {
			continue
		}
		if now-c.touched[id] >= 300 {
			if c.touched == nil {
				c.touched = map[string]int64{}
			}
			c.touched[id], save = now, true
		}
		d.LastSeen, d.LastIP = now, ip
		if remote {
			d.LastRemote = now
		}
	}
	c.mu.Unlock()
	if save {
		if err := c.Save(); err != nil {
			log.Printf("记录设备访问时间失败: %v", err)
		}
	}
}

// CleanDeviceName 规范化设备名：去掉首尾空白，最长 40 个字。网页管理页和播放器的接口都用它。
func CleanDeviceName(n string) string {
	n = strings.TrimSpace(n)
	if rs := []rune(n); len(rs) > 40 {
		n = string(rs[:40])
	}
	return n
}
