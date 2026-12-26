#!/usr/bin/env python3
"""生成一个大测试媒体库，量速度和内存用（约 6.5 万个文件，占磁盘不到 100 MB：内容相同的文件用硬链接）。

用法：python make_library.py <一个新的空文件夹>      需要 Pillow 和 ffmpeg
不要指向真的媒体库。用完把整个文件夹删掉。
"""
import os, random, subprocess, sys

from PIL import Image, ImageDraw, ImageFilter

random.seed(1)


def main(root):
    if os.path.exists(root) and os.listdir(root):
        sys.exit("要给一个新的或空的文件夹")
    src = os.path.join(root, ".素材")  # 点开头：服务扫描时会跳过
    os.makedirs(src)
    pages = [page(src, i) for i in range(24)]
    videos = [video(src, i) for i in range(4)]
    songs = [song(src, i) for i in range(4)]
    n = 0

    def put(folder, name, what):
        nonlocal n
        os.makedirs(folder, exist_ok=True)
        dst = os.path.join(folder, name)
        if isinstance(what, bytes):
            with open(dst, "wb") as f:
                f.write(what)
        else:
            try:
                os.link(what, dst)
            except OSError:  # 一个文件的硬链接数有上限（NTFS 是 1023）：再抄一份接着链
                copy = os.path.join(src, f"{n}{os.path.splitext(what)[1]}")
                with open(what, "rb") as a, open(copy, "wb") as b:
                    b.write(a.read())
                for pool in (pages, videos, songs):
                    if what in pool:
                        pool[pool.index(what)] = copy
                os.link(copy, dst)
        n += 1

    # 很多小文件夹：3000 本单话漫画，每本 10 张
    for i in range(3000):
        d = os.path.join(root, "漫画", f"作者{i % 100:02}", f"[社团{i % 37}] 第{i}本 很长的标题带上各种说明文字和标签 (汉化) [DL版]")
        for k in range(10):
            put(d, f"{k + 1}.jpg", pages[(i + k) % 24])
    # 一个文件夹里一万两千张图
    for i in range(12000):
        put(os.path.join(root, "图片", "全在一起"), f"IMG_{i}.jpg", pages[i % 24])
    # 很多集的视频：一个文件夹 2000 集，每集两种语言的字幕；另有 200 部短剧各 12 集
    sub = "1\n00:00:01,000 --> 00:00:02,000\n字幕\n".encode()
    for i in range(1, 2001):
        d = os.path.join(root, "剧集", "超长连续剧")
        put(d, f"超长连续剧 第{i}集.mp4", videos[i % 4])
        put(d, f"超长连续剧 第{i}集.zh.srt", sub)
        put(d, f"超长连续剧 第{i}集.en.srt", sub)
    for s in range(200):
        for e in range(1, 13):
            put(os.path.join(root, "剧集", f"短剧 {s}"), f"S01E{e:02}.mp4", videos[e % 4])
    # 音乐：500 张专辑各 10 首，带歌词；一半有封面图片
    for a in range(500):
        d = os.path.join(root, "音乐", f"歌手{a % 80}", f"专辑{a}")
        for t in range(1, 11):
            put(d, f"{t:02} 歌曲{a}-{t}.mp3", songs[t % 4])
            put(d, f"{t:02} 歌曲{a}-{t}.lrc", f"[00:01.00]第{t}首\n".encode())
        if a % 2:
            put(d, "cover.jpg", pages[a % 24])
    # 接近上限的长文件名（Windows 255 个字符、Linux 255 字节）
    for i in range(500):
        put(os.path.join(root, "长文件名"), f"{i} " + "很长的名字" * 15 + ".jpg", pages[i % 24])
    # 小说：2000 本小的，几本很大的
    for i in range(2000):
        put(os.path.join(root, "小说", f"分类{i % 20}"), f"小说{i}.txt", novel(3, i))
    for mb in (5, 20, 50):
        put(os.path.join(root, "小说", "很长"), f"{mb}MB.txt", novel(mb * 1024 * 1024 // 6000, mb))
    print(f"{n} 个文件，在 {root}")


def page(src, i):
    """一张像漫画扫描页的 1600×2300 JPEG，几百 KB"""
    p = os.path.join(src, f"page{i}.jpg")
    small = Image.effect_noise((200, 288), 60).filter(ImageFilter.GaussianBlur(3)).resize((1600, 2300), Image.BICUBIC)
    grain = Image.effect_noise((1600, 2300), 14)
    im = Image.merge("RGB", (Image.blend(small, grain, 0.3),) * 3)
    d = ImageDraw.Draw(im)
    for _ in range(60):
        x, y = random.randrange(1500), random.randrange(2200)
        d.rectangle((x, y, x + random.randrange(400), y + random.randrange(300)), outline=(0, 0, 0), width=5,
                    fill=tuple(random.randrange(256) for _ in range(3)) if random.random() < 0.5 else None)
    im.save(p, quality=88)
    return p


def video(src, i):
    p = os.path.join(src, f"v{i}.mp4")
    subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", f"testsrc2=s=1280x720:r=24:d=3,hue=h={i * 80}",
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "30", "-pix_fmt", "yuv420p", p], check=True)
    return p


def song(src, i):
    p = os.path.join(src, f"s{i}.mp3")
    subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i", f"sine=f={300 + i * 100}:d=2", "-b:a", "64k", p], check=True)
    return p


CHARS = "的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里"


def novel(chapters, seed):
    r = random.Random(seed)
    para = ["　　" + "".join(r.choices(CHARS, k=r.randrange(20, 90))) + "。\n" for _ in range(300)]
    return "".join(f"第{c + 1}章 标题{c + 1}\n" + "".join(r.choices(para, k=34)) for c in range(chapters)).encode()


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    main(os.path.abspath(sys.argv[1]))
