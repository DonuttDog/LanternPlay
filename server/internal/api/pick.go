package api

import (
	"context"
	"net/http"
	"os/exec"
	"runtime"
	"strings"
	"sync"
	"time"

	"remoteplayer/server/internal/texts"
)

var pickMu sync.Mutex

// adminPickFolder 在电脑上弹出系统的“选择文件夹”窗口，返回选中的路径（取消则为空）。
// 管理页只允许本机打开且带 CSRF，所以窗口一定弹在使用者自己面前。
func (s *Server) adminPickFolder(w http.ResponseWriter, r *http.Request) {
	if runtime.GOOS != "windows" {
		texts.Fail(w, r, http.StatusNotImplemented, texts.T("windows_only"))
		return
	}
	if !pickMu.TryLock() {
		texts.Fail(w, r, http.StatusConflict, texts.T("picker_open"))
		return
	}
	defer pickMu.Unlock()
	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Minute)
	defer cancel()
	// 用置顶的隐形窗口做父窗口，免得对话框藏在浏览器后面
	script := `[Console]::OutputEncoding=[Text.Encoding]::UTF8
Add-Type -AssemblyName System.Windows.Forms
$o=New-Object System.Windows.Forms.Form -Property @{TopMost=$true;ShowInTaskbar=$false;Opacity=0}
$o.Show();$o.Activate()
$d=New-Object System.Windows.Forms.FolderBrowserDialog -Property @{Description='` + strings.ReplaceAll(texts.Now("picker_title"), "'", "''") + `';ShowNewFolderButton=$false}
if($d.ShowDialog($o) -eq 'OK'){[Console]::Out.Write($d.SelectedPath)}
$o.Close()`
	cmd := exec.CommandContext(ctx, "powershell.exe", "-NoProfile", "-STA", "-NonInteractive", "-Command", script)
	hideWindow(cmd)
	out, err := cmd.Output()
	if err != nil {
		texts.Fail(w, r, http.StatusInternalServerError, texts.T("picker_failed"))
		return
	}
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	_, _ = w.Write([]byte(strings.TrimSpace(string(out))))
}
