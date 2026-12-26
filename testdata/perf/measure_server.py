#!/usr/bin/env python3
"""用 make_library.py 生成的库量电脑服务的速度和内存。

用法：python measure_server.py <服务程序> <测试库> [端口，默认 8697]
自己起一个服务（临时文件夹里的配置，HTTPS 用端口 +1），量完就停掉，不碰别的服务。内存只在 Linux 上量得到。
"""
import concurrent.futures as cf, http.client, json, os, shutil, statistics, subprocess, sys, tempfile, time, urllib.parse, urllib.request


def main(exe, lib, port=8697):
    tmp = tempfile.mkdtemp(prefix="rp-perf-")
    home = os.path.join(tmp, "home")
    os.makedirs(home)
    env = dict(os.environ, XDG_CACHE_HOME=home, LOCALAPPDATA=home)
    libs = [{"id": f"lib-{i}", "name": n, "path": os.path.join(lib, n), "shareAll": True, "remote": True} for i, n in enumerate(sorted(os.listdir(lib))) if not n.startswith(".")]
    ids = {l["name"]: l["id"] for l in libs}
    json.dump({"format": 3, "port": port, "remotePort": port + 1, "pairCode": "000000", "cacheDir": os.path.join(tmp, "cache"), "libraries": libs, "thumbJobs": 2, "noUPnP": True},
              open(os.path.join(tmp, "config.json"), "w"))
    t0 = time.time()
    p = subprocess.Popen([exe, "-dir", tmp, "-notray", "-player"], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    base = f"http://127.0.0.1:{port}"
    head = {}

    def get(api, gzip=False, **q):
        u = base + api + "?" + urllib.parse.urlencode(q)
        with urllib.request.urlopen(urllib.request.Request(u, headers=dict(head, **({"Accept-Encoding": "gzip"} if gzip else {}))), timeout=120) as r:
            return r.read()

    def mem():
        try:
            s = open(f"/proc/{p.pid}/status").read()
            return int(s.split("VmRSS:")[1].split()[0]) // 1024
        except OSError:
            return -1

    def show(name, value):
        print(f"{name:<34}{value}", flush=True)

    def timed(name, n, f):
        ts, size = [], 0
        for _ in range(n):
            t = time.time()
            size = len(f())
            ts.append((time.time() - t) * 1000)
        show(name, f"{statistics.median(ts):8.1f} ms   {size / 1024:8.0f} KB")

    try:
        while True:
            try:
                key = json.load(open(os.path.join(home, "RemotePlayer", "local.key")))["key"]
                head["X-RP-Local"] = key
                info = json.loads(get("/api/info"))
                break
            except OSError:
                if p.poll() is not None or time.time() - t0 > 300:
                    sys.exit("服务没起来，看 " + os.path.join(tmp, "server.log"))
                time.sleep(0.02)
        show("启动到能连上", f"{(time.time() - t0) * 1000:8.0f} ms")
        want = len(libs)
        while not all(r["folders"] + r["videos"] + r["images"] + r.get("songs", 0) + r.get("books", 0) for r in json.loads(get("/api/info"))["roots"]):
            time.sleep(0.02)
        show(f"启动到 {want} 个库都扫完", f"{(time.time() - t0) * 1000:8.0f} ms")
        show("刚扫完的内存", f"{mem():8} MB")
        v = {"v": 2, "books": 1, "ebooks": 1}
        big = dict(root=ids["图片"], path="全在一起", **v)
        timed("首页 info", 20, lambda: get("/api/info"))
        timed("列 1.2 万张图的文件夹，按名称", 5, lambda: get("/api/list", sort="name", **big))
        # 手机走配对的令牌（本机播放器不压缩）
        req = urllib.request.Request(base + "/api/pair", json.dumps({"code": "000000", "name": "量速度"}).encode(), {"Content-Type": "application/json"})
        phone = {"Authorization": "Bearer " + json.load(urllib.request.urlopen(req))["token"]}
        head, local = phone, head
        timed("  同上，手机要的（gzip）", 5, lambda: get("/api/list", True, sort="name", **big))
        head = local
        timed("  按时间", 5, lambda: get("/api/list", sort="mtime", **big))
        timed("列 2000 集的文件夹", 5, lambda: get("/api/list", root=ids["剧集"], path="超长连续剧", **v))
        timed("列小文件夹", 20, lambda: get("/api/list", root=ids["漫画"], path="作者01", **v))
        timed("搜索：全部库，常见字", 5, lambda: b"".join(get("/api/search", root=i, q="第", **v) for i in ids.values()))
        timed("搜索：全部库，找不到", 5, lambda: b"".join(get("/api/search", root=i, q="没有这个词", **v) for i in ids.values()))
        timed("看漫画：取一张原图", 50, lambda: get("/api/stream", root=ids["图片"], path="全在一起/IMG_5.jpg"))

        def thumb(i):
            t = time.time()
            get("/api/thumb", root=ids["图片"], path=f"全在一起/IMG_{i}.jpg")
            return time.time() - t

        for name in ("第一次（要生成）", "第二次（有缓存）"):
            with cf.ThreadPoolExecutor(5) as ex:  # 手机同时最多要 5 张
                t = time.time()
                each = sorted(ex.map(thumb, range(200)))
                show("图片缩略图 200 张，" + name, f"{(time.time() - t) * 1000:8.0f} ms   每张中位 {each[100] * 1000:.0f} ms，最慢 {each[-1] * 1000:.0f} ms")

        def glimpse(i):  # 快速滑过：手机发出请求，图还没来就滑走了，于是取消
            c = http.client.HTTPConnection("127.0.0.1", port, timeout=0.03)
            try:
                c.request("GET", "/api/thumb?" + urllib.parse.urlencode(dict(root=ids["图片"], path=f"全在一起/IMG_{i}.jpg")), headers=head)
                c.getresponse()
            except OSError:
                pass
            c.close()

        with cf.ThreadPoolExecutor(5) as ex:
            list(ex.map(glimpse, range(1000, 1400)))
            t = time.time()
            list(ex.map(thumb, range(2000, 2020)))
            show("快速滑过 400 张后，停下来的 20 张", f"{(time.time() - t) * 1000:8.0f} ms")
        show("缩略图之后的内存", f"{mem():8} MB")

        touch = os.path.join(lib, "剧集", "perf-新文件.mp4")
        cpu = lambda: sum(int(x) for x in open(f"/proc/{p.pid}/stat").read().rsplit(")", 1)[1].split()[11:13]) * 10
        if os.path.exists("/proc"):
            log = os.path.join(tmp, "server.log")
            for k in range(30):  # 边下载边看：文件夹一直在变，服务反复重扫
                before = open(log, encoding="utf-8").read().count("扫描完成")
                with open(touch, "a") as f:
                    f.write("x")
                end = time.time() + 20
                while open(log, encoding="utf-8").read().count("扫描完成") == before and time.time() < end:
                    time.sleep(0.05)
            os.remove(touch)
            show("30 次变化、重扫之后的内存", f"{mem():8} MB")
            show("  服务自己用的 CPU 总计", f"{cpu():8} ms")
        print("\n日志里的扫描用时：")
        for line in open(os.path.join(tmp, "server.log"), encoding="utf-8").read().splitlines():
            if "扫描完成" in line:
                print("  " + line[20:])
                want -= 1
                if want == 0:
                    break
    finally:
        p.terminate()
        p.wait()
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2]), *map(int, sys.argv[3:]))
