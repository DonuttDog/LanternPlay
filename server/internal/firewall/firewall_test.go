package firewall

import (
	"slices"
	"testing"
)

func TestRuleOnlyForThisProgramOnPrivateNetworks(t *testing.T) {
	a, b := `C:\留灯 A\RemotePlayerServer.exe`, `D:\B\RemotePlayerServer.exe`
	args := addArgs(a)
	for _, want := range []string{"profile=private", "dir=in", "program=" + a} {
		if !slices.Contains(args, want) {
			t.Errorf("少了 %q：%q", want, args)
		}
	}
	if ruleName(a) == ruleName(b) {
		t.Error("两个文件夹里的留灯不该共用一条规则")
	}
	name := "name=" + ruleName(a)
	if !slices.Contains(args, name) || !slices.Contains(removeArgs(a), name) || !slices.Contains(showArgs(a), name) {
		t.Error("加、删、查的要是同一条")
	}
}
