package api

import (
	"testing"

	"remoteplayer/server/internal/config"
	"remoteplayer/server/internal/library"
)

func startLibs(t *testing.T, cfg *config.Config, cache string) *library.Registry {
	t.Helper()
	r := &library.Registry{Cfg: cfg, CacheDir: cache, DataDir: t.TempDir(), Jobs: 1}
	r.Start()
	t.Cleanup(r.Stop)
	return r
}
