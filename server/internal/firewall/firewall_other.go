//go:build !windows

package firewall

import "errors"

func Allowed(string) bool { return false }
func Allow(string) error  { return errors.New("只支持 Windows") }
func Remove(string) error { return errors.New("只支持 Windows") }
