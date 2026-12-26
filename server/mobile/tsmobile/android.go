//go:build android || linux

package tsmobile

import _ "tailscale.com/feature/androidbin" // 安卓上读网卡、DNS、系统证书的兼容处理
