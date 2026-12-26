//go:build !windows

package bootstart

import "errors"

func Enabled() bool  { return false }
func Set(bool) error { return errors.New("只支持 Windows") }
