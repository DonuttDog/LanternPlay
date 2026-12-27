//go:build !windows

package bootstart

import "remoteplayer/server/internal/texts"

func Enabled() bool  { return false }
func Set(bool) error { return texts.T("windows_only") }
