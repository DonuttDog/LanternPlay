// Package bootstart 管理「重启后不登录也能连」：一个开机时运行的计划任务，用当前用户的身份在后台启动服务。
//
// 用计划任务而不是 Windows 服务：任务能用用户自己的身份跑（S4U，不用存密码），配置、缓存、组网登录的文件都不用换主人；
// 服务默认用系统账户，换成用户账户又要存密码。S4U 的限制是登录前连不上要密码的网络共享盘。
package bootstart

import (
	"bytes"
	"encoding/xml"
	"fmt"
	"hash/fnv"
	"path/filepath"
	"strings"
	"unicode/utf16"

	"remoteplayer/server/internal/texts"
)

// Flag 是任务启动服务时带的参数。
const Flag = "-background"

// TaskName 带上程序位置的校验值：文件夹搬走后旧任务不会被当成还有用，测试用的服务也不会和正在用的混在一起。
func TaskName(exe string) string {
	h := fnv.New32a()
	_, _ = h.Write([]byte(strings.ToLower(exe)))
	return fmt.Sprintf("RemotePlayer-%08x", h.Sum32())
}

// taskXML 是任务的定义。几处不能用默认值：
//   - 笔记本用电池时也要启动、不能停；默认跑满 3 天会被结束；默认优先级低于普通程序，转码会慢。
//   - 所在的盘开机时可能晚一点才能用，启动失败就隔一分钟再试。
//   - SecurityDescriptor 让用户不用管理员权限也能看到任务在不在（改和删仍要管理员）。
func taskXML(exe, sid string) string {
	esc := func(s string) string {
		var b bytes.Buffer
		_ = xml.EscapeText(&b, []byte(s))
		return b.String()
	}
	return `<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
  <RegistrationInfo>
    <Description>` + esc(texts.Now("task_description")) + `</Description>
    <SecurityDescriptor>D:(A;;FA;;;BA)(A;;FA;;;SY)(A;;FRFX;;;` + esc(sid) + `)</SecurityDescriptor>
  </RegistrationInfo>
  <Triggers>
    <BootTrigger><Enabled>true</Enabled></BootTrigger>
  </Triggers>
  <Principals>
    <Principal id="Author">
      <UserId>` + esc(sid) + `</UserId>
      <LogonType>S4U</LogonType>
      <RunLevel>LeastPrivilege</RunLevel>
    </Principal>
  </Principals>
  <Settings>
    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>
    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>
    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
    <ExecutionTimeLimit>PT0S</ExecutionTimeLimit>
    <Priority>5</Priority>
    <RestartOnFailure><Interval>PT1M</Interval><Count>5</Count></RestartOnFailure>
  </Settings>
  <Actions Context="Author">
    <Exec>
      <Command>` + esc(exe) + `</Command>
      <Arguments>` + Flag + `</Arguments>
      <WorkingDirectory>` + esc(filepath.Dir(exe)) + `</WorkingDirectory>
    </Exec>
  </Actions>
</Task>
`
}

// utf16File 按 schtasks 要的编码（带 BOM 的 UTF-16）输出。
func utf16File(s string) []byte {
	out := []byte{0xFF, 0xFE}
	for _, u := range utf16.Encode([]rune(s)) {
		out = append(out, byte(u), byte(u>>8))
	}
	return out
}
