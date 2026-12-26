//go:build !windows

package tray

import "log"

func AutoStartEnabled() bool         { return false }
func SetAutoStart(on bool) error     { return nil }
func Alert(title, msg string)        { log.Printf("%s: %s", title, msg) }
func Confirm(title, msg string) bool { return true }
func Info(title, msg string)         { log.Printf("%s: %s", title, msg) }
