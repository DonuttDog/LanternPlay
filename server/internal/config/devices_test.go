package config

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestMigrateAndLookup(t *testing.T) {
	dir := t.TempDir()
	old := `{"videoRoot":"v","musicRoot":"m","port":8686,"pairCode":"123456","tokens":["abc","def"]}`
	if err := os.WriteFile(filepath.Join(dir, "config.json"), []byte(old), 0o600); err != nil {
		t.Fatal(err)
	}
	c, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	if len(c.Devices) != 2 || !c.Migrated {
		t.Fatalf("迁移结果不对: %+v", c.Devices)
	}
	if !c.HasToken("abc") || !c.HasToken("def") || c.HasToken("abd") || c.HasToken("") {
		t.Fatal("旧令牌迁移后应仍可用，其他令牌不可用")
	}
	b, _ := os.ReadFile(filepath.Join(dir, "config.json"))
	if strings.Contains(string(b), `"abc"`) {
		t.Fatal("配置文件里不应再有明文令牌")
	}
	if c.RemotePort != 8688 || c.AllowPublic {
		t.Fatal("远程默认值不对：端口 8688、公网默认关闭")
	}
}

func TestAddRevokeDevice(t *testing.T) {
	c, err := Load(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	tok, d, err := c.AddDevice("Pixel 9")
	if err != nil || !d.Remote || !d.EditLyrics {
		t.Fatalf("新设备默认权限不对: %+v %v", d, err)
	}
	got, ok := c.DeviceByToken(tok)
	if !ok || got.ID != d.ID || got.Name != "Pixel 9" {
		t.Fatal("按令牌找不到设备")
	}
	c.UpdateDevice(d.ID, func(x *Device) { x.Remote = false })
	if got, _ := c.DeviceByToken(tok); got.Remote {
		t.Fatal("权限修改未生效")
	}
	if ok, err := c.RemoveDevice(d.ID); !ok || err != nil || c.HasToken(tok) {
		t.Fatal("吊销后令牌应失效")
	}
	// 重新加载后状态一致
	var saved Config
	b, _ := os.ReadFile(c.path)
	_ = json.Unmarshal(b, &saved)
	if len(saved.Devices) != 0 {
		t.Fatal("吊销未保存")
	}
}

func TestRotateCodeKeepsDevices(t *testing.T) {
	c, err := Load(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	tok, _, _ := c.AddDevice("A")
	old := c.Code()
	for i := 0; i < 5 && c.Code() == old; i++ { // 极小概率随机到同一个码
		c.RotateCode()
	}
	if c.Code() == old {
		t.Fatal("配对码没有变化")
	}
	if _, ok := c.DeviceByToken(tok); !ok {
		t.Fatal("换配对码不应影响已配对设备")
	}
}

// 0.7 的配置：库去掉类型，其余原样保留；只转换一次，并留下备份。
func TestMigrateFrom07(t *testing.T) {
	dir := t.TempDir()
	old := `{"port":8686,"pairCode":"123456","libraries":[
	 {"id":"video","name":"视频","kind":"video","path":"v","shareAll":true,"shareWith":["d1"],"private":["x/y"],"remote":true},
	 {"id":"lib-1","name":"歌","kind":"music","path":"m","shareAll":false,"remote":false}],
	 "devices":[{"id":"d1","name":"手机","tokenHash":"h","remote":true,"editLyrics":true}]}`
	p := filepath.Join(dir, "config.json")
	_ = os.WriteFile(p, []byte(old), 0o600)
	c, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	l := c.LibraryList()
	if !c.Migrated || len(l) != 2 || l[0].ID != "video" || !l[0].ShareAll || l[0].Private[0] != "x/y" || l[0].ShareWith[0] != "d1" || l[1].ID != "lib-1" || l[1].Remote || len(c.DeviceList()) != 1 {
		t.Fatalf("转换结果不对: %+v", l)
	}
	if b, _ := os.ReadFile(filepath.Join(dir, "config.before-0.8.json")); string(b) != old {
		t.Fatal("应留下原样的备份")
	}
	if b, _ := os.ReadFile(p); strings.Contains(string(b), `"kind"`) || !strings.Contains(string(b), `"format": 2`) {
		t.Fatalf("新配置不对: %s", b)
	}
	if c, err = Load(dir); err != nil || c.Migrated || len(c.LibraryList()) != 2 {
		t.Fatal("第二次启动不应再转换")
	}
}

// 手机同时用两个地址（局域网和组网）时来回变，不能每个请求都写一次盘
func TestTouchWritesRarely(t *testing.T) {
	c, err := Load(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	_, d, _ := c.AddDevice("A")
	c.Touch(d.ID, "192.168.1.2", false)
	if err := os.Remove(c.path); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 10; i++ {
		c.Touch(d.ID, "100.64.0.2", false)
		c.Touch(d.ID, "192.168.1.2", false)
	}
	if _, err := os.Stat(c.path); err == nil {
		t.Fatal("刚写过，换地址不应再写盘")
	}
	if got := c.DeviceList()[0]; got.LastIP != "192.168.1.2" {
		t.Fatalf("内存里的地址要是最新的: %s", got.LastIP)
	}
}
