package config

import (
	"os"
	"path/filepath"
	"testing"
)

func TestFreshInstallOnlyUsesExistingFolders(t *testing.T) {
	parent := t.TempDir()
	dir := filepath.Join(parent, "Release")
	if err := os.MkdirAll(filepath.Join(parent, "音乐"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(dir, 0o755); err != nil {
		t.Fatal(err)
	}
	c, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	if l := c.LibraryList(); len(l) != 1 || l[0].Name != "音乐" {
		t.Fatalf("只有「音乐」文件夹存在，应当只有一个库：%+v", l)
	}
	// 用户删光媒体库后重启，不能又冒出来
	if err := c.RemoveLibrary(c.LibraryList()[0].ID); err != nil {
		t.Fatal(err)
	}
	c2, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	if n := len(c2.LibraryList()); n != 0 {
		t.Fatalf("重启后多出了 %d 个库", n)
	}
}

// 自动加进来的库和手动添加的一样：默认不共享、不开外网（里面可能有私人文件夹）
func TestFreshInstallSharesNothing(t *testing.T) {
	parent := t.TempDir()
	dir := filepath.Join(parent, "Release")
	os.MkdirAll(filepath.Join(parent, "视频"), 0o755)
	os.MkdirAll(dir, 0o755)
	c, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	l := c.LibraryList()
	if len(l) != 1 || l[0].ShareAll || l[0].Remote {
		t.Fatalf("新库不应默认共享：%+v", l)
	}
}

// config.json 丢了或坏了：用备份恢复，而不是按全新安装重建（那会丢掉共享和私密设置）
func TestLostConfigRestoresFromBackup(t *testing.T) {
	parent := t.TempDir()
	dir := filepath.Join(parent, "Release")
	lib := filepath.Join(parent, "库")
	os.MkdirAll(lib, 0o755)
	os.MkdirAll(dir, 0o755)
	c, err := Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	conf, err := c.AddLibrary("库", lib, false)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := c.UpdateLibrary(conf.ID, func(l *LibraryConf) { l.Private = []string{"私人"} }); err != nil {
		t.Fatal(err)
	}
	p := filepath.Join(dir, "config.json")
	for _, broken := range []func(){
		func() { os.Remove(p) },
		func() { os.WriteFile(p, []byte(`{"port": 86`), 0o600) },
	} {
		broken()
		c2, err := Load(dir)
		if err != nil {
			t.Fatal(err)
		}
		l, ok := c2.Library(conf.ID)
		if !ok || len(l.Private) != 1 || l.Private[0] != "私人" {
			t.Fatalf("备份里的库和私密设置没恢复出来: %+v", l)
		}
		// 备份和最后一次保存的内容一样：库和私密设置都在，没有按全新安装多出默认库
		if n := len(c2.LibraryList()); n != 1 {
			t.Fatalf("应只有原来那个库，实际 %d 个", n)
		}
		// 恢复后写回了 config.json
		if _, err := os.Stat(p); err != nil {
			t.Fatal("恢复后应写回 config.json")
		}
	}
	// 两个都坏了：报错，不能悄悄重建
	os.WriteFile(p, []byte("x"), 0o600)
	os.WriteFile(p+".bak", []byte("x"), 0o600)
	if _, err := Load(dir); err == nil {
		t.Fatal("配置和备份都坏了时应报错")
	}
}
