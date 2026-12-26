"""生成测试用的小说 TXT，内容全部随机拼句，可反复运行，结果固定。"""
import random, sys, pathlib
out = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else '.'); out.mkdir(parents=True, exist_ok=True)
R = random.Random(20261223)
who = ['林远', '苏晴', '老周', '阿九', '陈伯', '欧阳宁']
act = ['推开门', '点亮了灯', '抬头看了看天', '把信收好', '沿着河边慢慢走', '停下脚步', '倒了一杯茶', '翻到书的最后一页']
sce = ['屋里没有人', '雨下了一整夜', '远处传来钟声', '街上的灯一盏盏亮起来', '风从窗缝里钻进来', '桌上的茶已经凉了']
say = ['你终于来了', '这件事以后再说', '明天一早就出发', '别回头', '第三章里写过的地方，就是这里', '我等了很久……', '等等——你听']
def sent():
    k = R.random()
    if k < .35: return f'“{R.choice(say)}{R.choice("。！？")}”{R.choice(who)}说。'
    if k < .4: return f'{R.choice(who)}看了一眼 Windows {R.randint(7,11)} 的屏幕，上面写着“Hello, world!”。'
    return f'{R.choice(who)}{R.choice(act)}，{R.choice(sce)}。'
def para(): return '　　' + ''.join(sent() for _ in range(R.randint(1, 6)))
def body(chars):
    a, n = [], 0
    while n < chars: a.append(para()); n += len(a[-1])
    return a
CN = '零一二三四五六七八九'
def cn(n):
    if n < 10: return CN[n]
    if n < 100: return ('' if n < 20 else CN[n//10]) + '十' + (CN[n%10] if n%10 else '')
    return CN[n//100] + '百' + ('' if n%100 == 0 else ('零' + CN[n%100] if n%100 < 10 else CN[n%100//10] + '十' + (CN[n%10] if n%10 else '')))
def book(n, title, chars=2500):
    a = []
    for i in range(1, n+1): a += [title(i), ''] + body(chars) + ['']
    return a
def save(name, lines, enc='utf-8', eol='\r\n', head=b''):
    data = head + eol.join(lines).encode(enc); (out/name).write_bytes(data); print(f'{len(data):>9}  {name}'); return data
S2T = str.maketrans('门点灯头远处传来钟声书页写着过这里说话钻进里凉发别等听终于来后见没无屋烛盏风从缝树一诉陈阳宁苏远', '門點燈頭遠處傳來鐘聲書頁寫著過這裡說話鑽進裡涼發別等聽終於來後見沒無屋燭盞風從縫樹一訴陳陽寧蘇遠')
save('01 普通章节 GBK.txt', book(60, lambda i: f'第{i}章 {R.choice(sce)}'), 'gb18030')
save('02 普通章节 UTF-8.txt', book(60, lambda i: f'第{cn(i)}章 {R.choice(sce)}'), eol='\n')
def big5(lines): return [l.translate(S2T).encode('big5', 'ignore').decode('big5') for l in lines]
save('03 繁体 Big5 第几回.txt', big5(book(40, lambda i: f'第{cn(i)}回　{R.choice(sce)}')), 'big5')
save('04 UTF-16 带BOM.txt', book(30, lambda i: f'第{i}章'), 'utf-16-le', head=b'\xff\xfe')
save('05 UTF-16 没有BOM.txt', book(30, lambda i: f'第{i}章'), 'utf-16-le')
d = bytearray(save('06 有坏字节 GBK.txt', book(40, lambda i: f'第{i}章 {R.choice(sce)}'), 'gb18030'))
for i in range(3000, len(d), 20011): d[i] = 0xff
(out/'06 有坏字节 GBK.txt').write_bytes(d)
save('07 短章节.txt', book(150, lambda i: f'第{i}话', 400), 'gb18030')
save('08 没有章节.txt', body(150000), 'gb18030')
v = []
for j in range(1, 6): v += [f'第{cn(j)}卷 {R.choice(sce)}', ''] + book(12, lambda i: f'　　第{cn((j-1)*12+i)}章：{R.choice(sce)}')
save('09 分卷缩进标题.txt', v)
save('10 英文开头 GBK.txt', ['Downloaded from an example site. All rights reserved.'] * 1500 + book(30, lambda i: f'Chapter {i}'), 'gb18030')
save('11 很长 约1000万字节.txt', book(1300, lambda i: f'第{i}章 {R.choice(sce)}', 3800), 'gb18030')
save('12 标点和长英文.txt', ['第1章 标点', *['　　' + ''.join(R.choice(['……', '——', '！！！', '？！', '。”', '“‘', '《书》', '走', '来', '看', 'internationalization ', 'https://example.com/a/very/long/path ']) for _ in range(80)) for _ in range(60)], '第2章 结束', *body(3000)])
save('13 空文件.txt', [''])
save('14 只有回车换行.txt', book(5, lambda i: f'第{i}章'), eol='\r')

# ---- 第二版：硬换行的 TXT、EPUB、DOCX ----
import io, struct, zipfile, zlib

def fold(lines, columns): return [l[i:i+columns] for l in lines for i in range(0, max(len(l), 1), columns)]
save('15 每行硬换行 GBK.txt', fold(book(40, lambda i: f'第{i}章 {R.choice(sce)}'), 34), 'gb18030')

def png(w, h, seed):
    """渐变底色加几条横线，看得出有没有拉伸、裁切"""
    rows = b''.join(b'\0' + b''.join(bytes(((x*255//w), (y*255//h), 0 if y % 40 < 4 or x in (0, w-1) else seed*50 % 256)) for x in range(w)) for y in range(h))
    def chunk(t, d): return struct.pack('>I', len(d)) + t + d + struct.pack('>I', zlib.crc32(t + d))
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 2, 0, 0, 0)) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b'')

def epub(name, chapters, v3, toc=True, images=True):
    page = lambda b: f'<?xml version="1.0" encoding="utf-8"?>\n<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title/></head><body>\n{b}\n</body></html>'
    files, items, spine, nav = {}, [], [], []
    if images:
        files['OEBPS/Images/cover.png'] = png(600, 800, 1); files['OEBPS/Images/wide.png'] = png(900, 300, 2); files['OEBPS/Images/note.png'] = png(20, 20, 3)
        files['OEBPS/Text/cover.xhtml'] = page('<div><svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 600 800"><image width="600" height="800" xlink:href="../Images/cover.png"/></svg></div>')
        items.append(('cover', 'Text/cover.xhtml')); spine.append('cover')
    for i in range(1, chapters + 1):
        title = f'第{cn(i)}章 {R.choice(sce)}'
        ps = [p.strip('　') for p in body(1800)]
        html = [f'<h2 id="t{i}">{title}</h2>'] + [f'<p>{p}</p>' for p in ps]
        if images and i % 5 == 1: html.insert(4, '<div class="pic"><img src="../Images/wide.png" alt="插图"/></div>'); html.append('<p>这一段后面有个小图标<img src="../Images/note.png" alt="注"/>，不该断开；<ruby>炉<rt>lú</rt></ruby>火的注音不显示。</p>')
        files[f'OEBPS/Text/c{i}.xhtml'] = page('\n'.join(html)); items.append((f'c{i}', f'Text/c{i}.xhtml')); spine.append(f'c{i}'); nav.append((title, f'Text/c{i}.xhtml#t{i}'))
    extra = ''
    if toc and v3:
        files['OEBPS/nav.xhtml'] = page('<nav epub:type="toc"><ol>' + ''.join(f'<li><a href="{h}">{t}</a></li>' for t, h in nav) + '</ol></nav>')
        extra = '<item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>'
    elif toc:
        files['OEBPS/toc.ncx'] = '<?xml version="1.0"?><ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><navMap>' + ''.join(f'<navPoint id="n{k}" playOrder="{k}"><navLabel><text>{t}</text></navLabel><content src="{h}"/></navPoint>' for k, (t, h) in enumerate(nav, 1)) + '</navMap></ncx>'
        extra = '<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>'
    manifest = ''.join(f'<item id="{i}" href="{h}" media-type="application/xhtml+xml"/>' for i, h in items) + extra
    files['OEBPS/content.opf'] = f'<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="{"3.0" if v3 else "2.0"}"><metadata/><manifest>{manifest}</manifest><spine{"" if v3 or not toc else " toc=" + chr(34) + "ncx" + chr(34)}>{"".join(f"<itemref idref={chr(34)}{i}{chr(34)}/>" for i in spine)}</spine></package>'
    files['META-INF/container.xml'] = '<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>'
    with zipfile.ZipFile(out/name, 'w', zipfile.ZIP_DEFLATED) as z:
        z.writestr('mimetype', 'application/epub+zip', zipfile.ZIP_STORED)
        for k, d in files.items(): z.writestr(k, d)
    print(f'{(out/name).stat().st_size:>9}  {name}')
epub('16 电子书 EPUB2 有插图.epub', 40, False)
epub('17 电子书 EPUB3 有插图.epub', 40, True)
epub('18 电子书 没有目录.epub', 10, True, toc=False, images=False)
epub('19 电子书 很长.epub', 999, False)
(out/'20 坏掉的.epub').write_bytes((out/'16 电子书 EPUB2 有插图.epub').read_bytes()[:20000])

try: import docx
except ImportError: docx = None; print('没有装 python-docx，跳过 DOCX')
def word(name, chapters, styled, picture=True):
    d = docx.Document()
    for i in range(1, chapters + 1):
        title = f'第{cn(i)}章 {R.choice(sce)}'
        d.add_heading(title, 1) if styled else d.add_paragraph(title)
        for k, p in enumerate(body(1800)):
            d.add_paragraph(p)
            if picture and k == 3 and i % 5 == 1: d.add_picture(io.BytesIO(png(900, 300, 4)), width=docx.shared.Cm(14))
        if i % 10 == 0:
            t = d.add_table(2, 2)
            for r in range(2):
                for c in range(2): t.cell(r, c).text = f'表格{r}{c}'
    d.save(out/name); print(f'{(out/name).stat().st_size:>9}  {name}')
if docx:
    word('21 文档 标题样式.docx', 30, True)
    word('22 文档 没用样式.docx', 30, False)
    word('23 文档 很长.docx', 600, True, picture=False)
