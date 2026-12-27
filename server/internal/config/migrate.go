package config

import (
	"encoding/json"
	"os"
	"path/filepath"
	"time"

	"remoteplayer/server/internal/texts"
)

// currentFormat 是配置文件的格式版本。旧格式只在启动时转换一次，其余代码只认新格式。
//   - 没有版本号：0.7 及以前。媒体库带类型；更早的版本只有 videoRoot / musicRoot，令牌是明文。
//   - 2：0.8。媒体库不分类型。
const currentFormat = 2

type legacyConfig struct {
	VideoRoot string            `json:"videoRoot"`
	MusicRoot string            `json:"musicRoot"`
	Tokens    []string          `json:"tokens"`
	Libraries []json.RawMessage `json:"libraries"`
}

// migrate 转换旧配置。媒体库的 ID 保持不变（手机里的进度、收藏都按它记录）。转换前把原文件另存一份。
func (c *Config) migrate(raw []byte) error {
	var old legacyConfig
	if err := json.Unmarshal(raw, &old); err != nil {
		return texts.T("config_bad", "File", "config.json", "Err", err)
	}
	backup := filepath.Join(filepath.Dir(c.path), "config.before-0.8.json")
	if _, err := os.Stat(backup); os.IsNotExist(err) {
		if err := os.WriteFile(backup, raw, 0o600); err != nil {
			return texts.T("config_backup_failed", "Err", err)
		}
	}
	if len(old.Libraries) == 0 {
		if old.VideoRoot != "" {
			c.Libraries = append(c.Libraries, LibraryConf{ID: "video", Name: "视频", Path: old.VideoRoot, ShareAll: true, Remote: true}) // 不翻：0.8 以前只有中文版
		}
		if old.MusicRoot != "" {
			c.Libraries = append(c.Libraries, LibraryConf{ID: "music", Name: "音乐", Path: old.MusicRoot, ShareAll: true, Remote: true}) // 不翻：0.8 以前只有中文版
		}
	}
	for i, t := range old.Tokens {
		name := "已配对的手机" // 不翻：0.8 以前只有中文版
		if len(old.Tokens) > 1 {
			name += " " + string(rune('1'+i))
		}
		c.Devices = append(c.Devices, Device{ID: randomHex(6), Name: name, TokenHash: hashToken(t), Created: time.Now().Unix(), Remote: true, EditLyrics: true})
	}
	c.Migrated = true
	return nil
}
