// Package tlscert 生成并保存本机的自签 HTTPS 证书。
// 手机在局域网配对时记下证书指纹，之后只信任这张证书（证书固定），所以不需要 CA 或域名。
package tlscert

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/hex"
	"encoding/pem"
	"log"
	"math/big"
	"os"
	"path/filepath"
	"time"

	"remoteplayer/server/internal/texts"
)

// Cert 是加载好的证书及其指纹。
type Cert struct {
	TLS         tls.Certificate
	Fingerprint string // 证书 DER 的 SHA-256，小写十六进制
}

// LoadOrCreate 从 dir 读取 tls-cert.pem / tls-key.pem。
//
// 证书一换，所有手机的证书固定都会失败、只能回家重新配对，所以只在这几种情况下才生成新证书：
// 两个文件都不存在（全新安装）、证书快过期、文件内容确实坏了（旧文件改名留底）。
// 文件暂时读不了（被杀毒或备份软件占用、权限问题）时重试几次，仍不行就报错，绝不覆盖。
func LoadOrCreate(dir, name string) (*Cert, error) {
	cp, kp := filepath.Join(dir, "tls-cert.pem"), filepath.Join(dir, "tls-key.pem")
	_, ce := os.Stat(cp)
	_, ke := os.Stat(kp)
	if !(os.IsNotExist(ce) && os.IsNotExist(ke)) {
		var certPEM, keyPEM []byte
		var err error
		for i := 0; i < 5; i++ {
			if certPEM, err = os.ReadFile(cp); err == nil {
				if keyPEM, err = os.ReadFile(kp); err == nil {
					break
				}
			}
			if os.IsNotExist(err) { // 只剩一个文件：这张证书已经没法用了，按损坏处理
				break
			}
			time.Sleep(time.Duration(i+1) * 200 * time.Millisecond)
		}
		if err != nil && !os.IsNotExist(err) {
			return nil, texts.T("cert_unreadable", "Err", err)
		}
		var c tls.Certificate
		if err == nil {
			c, err = tls.X509KeyPair(certPEM, keyPEM)
		}
		var leaf *x509.Certificate
		if err == nil {
			leaf, err = x509.ParseCertificate(c.Certificate[0])
		}
		switch {
		case err == nil && time.Now().Before(leaf.NotAfter.Add(-30*24*time.Hour)):
			c.Leaf = leaf
			return &Cert{TLS: c, Fingerprint: Fingerprint(c.Certificate[0])}, nil
		case err == nil:
			log.Printf("HTTPS 证书快过期了，换一张新的；手机需要重新配对")
		default:
			log.Printf("HTTPS 证书文件已损坏（%v），换一张新的；手机需要重新配对", err)
		}
		stamp := time.Now().Format("20060102-150405")
		_ = os.Rename(cp, cp+"."+stamp+".old")
		_ = os.Rename(kp, kp+"."+stamp+".old")
	}
	certPEM, keyPEM, err := generate(name)
	if err != nil {
		return nil, err
	}
	if err := writeSync(kp, keyPEM, 0o600); err != nil {
		return nil, err
	}
	if err := writeSync(cp, certPEM, 0o644); err != nil {
		return nil, err
	}
	c, err := tls.X509KeyPair(certPEM, keyPEM)
	if err != nil {
		return nil, err
	}
	return &Cert{TLS: c, Fingerprint: Fingerprint(c.Certificate[0])}, nil
}

func Fingerprint(der []byte) string {
	h := sha256.Sum256(der)
	return hex.EncodeToString(h[:])
}

func generate(name string) (certPEM, keyPEM []byte, err error) {
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		return nil, nil, err
	}
	serial, err := rand.Int(rand.Reader, new(big.Int).Lsh(big.NewInt(1), 127))
	if err != nil {
		return nil, nil, err
	}
	if name == "" {
		name = "RemotePlayer"
	}
	tpl := &x509.Certificate{
		SerialNumber:          serial,
		Subject:               pkix.Name{CommonName: "RemotePlayer " + name},
		NotBefore:             time.Now().Add(-time.Hour),
		NotAfter:              time.Now().AddDate(10, 0, 0),
		KeyUsage:              x509.KeyUsageDigitalSignature,
		ExtKeyUsage:           []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth},
		BasicConstraintsValid: true,
	}
	der, err := x509.CreateCertificate(rand.Reader, tpl, tpl, &key.PublicKey, key)
	if err != nil {
		return nil, nil, err
	}
	kb, err := x509.MarshalECPrivateKey(key)
	if err != nil {
		return nil, nil, err
	}
	return pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der}), pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: kb}), nil
}

// Config 返回服务端 TLS 配置：最低 TLS 1.2，只用前向安全的 AEAD 套件。
func (c *Cert) Config() *tls.Config {
	return &tls.Config{
		Certificates: []tls.Certificate{c.TLS},
		MinVersion:   tls.VersionTLS12,
		CipherSuites: []uint16{
			tls.TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256,
			tls.TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384,
			tls.TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305,
		},
	}
}

// writeSync 写临时文件、刷盘再替换，断电时不会留下半个文件。
func writeSync(p string, b []byte, mode os.FileMode) error {
	tmp := p + ".tmp"
	f, err := os.OpenFile(tmp, os.O_WRONLY|os.O_CREATE|os.O_TRUNC, mode)
	if err != nil {
		return err
	}
	_, err = f.Write(b)
	if err == nil {
		err = f.Sync()
	}
	if cerr := f.Close(); err == nil {
		err = cerr
	}
	if err != nil {
		return err
	}
	return os.Rename(tmp, p)
}
