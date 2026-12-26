#!/bin/sh
# 生成一个空壳 app/libs/tsmobile.aar，只用来编译和跑单元测试（自动检查用的就是它）：不用装 Go、NDK 和 gomobile。
# 要能用的内置组网，运行 build-tailnet.ps1。改了 server/mobile/tsmobile 导出的函数，下面要跟着改。
set -eu
out="$(cd "$(dirname "$0")" && pwd)/app/libs/tsmobile.aar"
if [ -e "$out" ]; then echo "已经有 $out，不覆盖"; exit 0; fi
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
pkg="$tmp/src/app/remoteplayer/go/tsmobile"
mkdir -p "$pkg" "$tmp/classes" "$(dirname "$out")"
cat > "$pkg/Tsmobile.java" <<'JAVA'
package app.remoteplayer.go.tsmobile;

public class Tsmobile {
    public static void start(String dir, String host) throws Exception { throw new Exception("这个 App 编译时没有带内置组网"); }
    public static void stop() {}
    public static String status() { return "{}"; }
    public static void login() throws Exception { throw new Exception("这个 App 编译时没有带内置组网"); }
    public static void logout() throws Exception {}
    public static long forward(String target) throws Exception { throw new Exception("这个 App 编译时没有带内置组网"); }
    public static void setControlURL(String url) {}
}
JAVA
javac -encoding UTF-8 --release 11 -d "$tmp/classes" "$pkg/Tsmobile.java"
jar cf "$tmp/classes.jar" -C "$tmp/classes" .
echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="app.remoteplayer.go"/>' > "$tmp/AndroidManifest.xml"
(cd "$tmp" && jar cfM out.aar AndroidManifest.xml classes.jar) && mv "$tmp/out.aar" "$out"
echo "已生成空壳 $out"
