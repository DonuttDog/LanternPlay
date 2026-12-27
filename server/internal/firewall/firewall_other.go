//go:build !windows

package firewall

import "remoteplayer/server/internal/texts"

func Allowed(string) bool { return false }
func Allow(string) error  { return texts.T("windows_only") }
func Remove(string) error { return texts.T("windows_only") }
