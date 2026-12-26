//go:build !windows

package procs

import "time"

func Running(string) []Proc            { return nil }
func Stop(string, time.Duration) error { return nil }
