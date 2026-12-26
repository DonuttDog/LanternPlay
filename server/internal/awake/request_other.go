//go:build !windows

package awake

func request(bool) error { return nil }
