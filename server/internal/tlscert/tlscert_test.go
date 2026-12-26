package tlscert

import (
	"crypto/tls"
	"net"
	"os"
	"path/filepath"
	"testing"
)

func TestCreateReloadAndHandshake(t *testing.T) {
	dir := t.TempDir()
	a, err := LoadOrCreate(dir, "PC")
	if err != nil {
		t.Fatal(err)
	}
	b, err := LoadOrCreate(dir, "PC")
	if err != nil {
		t.Fatal(err)
	}
	if a.Fingerprint != b.Fingerprint || len(a.Fingerprint) != 64 {
		t.Fatal("重新加载后指纹应不变")
	}
	ln, err := tls.Listen("tcp", "127.0.0.1:0", a.Config())
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	go func() {
		c, err := ln.Accept()
		if err == nil {
			_ = c.(*tls.Conn).Handshake()
			c.Close()
		}
	}()
	// 客户端按指纹校验（与手机端做法相同）
	conn, err := tls.Dial("tcp", ln.Addr().String(), &tls.Config{InsecureSkipVerify: true, VerifyConnection: func(cs tls.ConnectionState) error {
		if Fingerprint(cs.PeerCertificates[0].Raw) != a.Fingerprint {
			return net.ErrClosed
		}
		return nil
	}})
	if err != nil {
		t.Fatal(err)
	}
	conn.Close()
}

// 文件读不了（不是不存在）时不能生成新证书覆盖掉旧的：那样所有手机都要重新配对
func TestUnreadableCertIsNotReplaced(t *testing.T) {
	dir := t.TempDir()
	a, err := LoadOrCreate(dir, "PC")
	if err != nil {
		t.Fatal(err)
	}
	// 用一个同名文件夹模拟「存在但读不了」
	kp := filepath.Join(dir, "tls-key.pem")
	key, _ := os.ReadFile(kp)
	os.Remove(kp)
	os.Mkdir(kp, 0o755)
	if _, err := LoadOrCreate(dir, "PC"); err == nil {
		t.Fatal("读不了时应报错，而不是换证书")
	}
	os.Remove(kp)
	os.WriteFile(kp, key, 0o600)
	b, err := LoadOrCreate(dir, "PC")
	if err != nil || b.Fingerprint != a.Fingerprint {
		t.Fatal("恢复后应还是原来的证书")
	}
}

// 内容坏了才换新证书，旧文件留底
func TestCorruptCertIsReplacedAndKept(t *testing.T) {
	dir := t.TempDir()
	a, _ := LoadOrCreate(dir, "PC")
	os.WriteFile(filepath.Join(dir, "tls-cert.pem"), []byte("garbage"), 0o644)
	b, err := LoadOrCreate(dir, "PC")
	if err != nil || b.Fingerprint == a.Fingerprint {
		t.Fatal("证书坏了应换一张新的")
	}
	old, _ := filepath.Glob(filepath.Join(dir, "tls-cert.pem.*.old"))
	if len(old) != 1 {
		t.Fatal("坏掉的旧证书应改名留底")
	}
}
