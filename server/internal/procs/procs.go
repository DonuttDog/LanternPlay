// Package procs 找出和关掉从某个文件夹里启动的程序。只认那个文件夹里的：同名的另一份（比如别处的解压版）不算。
package procs

// Proc 是一个正在运行的程序。Path 读不到（权限不够）时为空。
type Proc struct {
	PID  uint32
	Path string
}
