package bootstart

import (
	"encoding/xml"
	"strings"
	"testing"
)

func TestTaskXML(t *testing.T) {
	s := taskXML(`F:\我的 & 文件\RemotePlayerServer.exe`, "S-1-5-21-1-2-3-1001")
	var v struct {
		Principals struct {
			Principal struct{ UserId, LogonType, RunLevel string }
		}
		Settings struct {
			DisallowStartIfOnBatteries, StopIfGoingOnBatteries bool
			ExecutionTimeLimit                                 string
		}
		Actions struct {
			Exec struct{ Command, Arguments string }
		}
	}
	// 声明里写的是 UTF-16（文件会按它存），解析字符串时去掉
	if err := xml.Unmarshal([]byte(s[strings.Index(s, "?>")+2:]), &v); err != nil {
		t.Fatal(err)
	}
	p := v.Principals.Principal
	if p.UserId != "S-1-5-21-1-2-3-1001" || p.LogonType != "S4U" || p.RunLevel != "LeastPrivilege" {
		t.Fatalf("身份不对：%+v", p)
	}
	if v.Settings.DisallowStartIfOnBatteries || v.Settings.StopIfGoingOnBatteries || v.Settings.ExecutionTimeLimit != "PT0S" {
		t.Fatalf("设置不对：%+v", v.Settings)
	}
	if e := v.Actions.Exec; e.Command != `F:\我的 & 文件\RemotePlayerServer.exe` || e.Arguments != Flag {
		t.Fatalf("启动的程序不对：%+v", e)
	}
	if b := utf16File("留a"); string(b) != "\xff\xfe\x59\x75a\x00" {
		t.Fatalf("编码不对：% x", b)
	}
}

func TestTaskName(t *testing.T) {
	a := TaskName(`D:\RemotePlayer\RemotePlayerServer.exe`)
	if a != TaskName(`d:\remoteplayer\remoteplayerserver.EXE`) {
		t.Fatal("Windows 的路径不分大小写")
	}
	if a == TaskName(`F:\别处\RemotePlayerServer.exe`) {
		t.Fatal("位置不同应是不同的任务")
	}
}
