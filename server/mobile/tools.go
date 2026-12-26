//go:build tools

// 让 go.mod 保留 gomobile bind 需要的依赖（打包安卓组网库用）。
package mobile

import _ "golang.org/x/mobile/bind"
