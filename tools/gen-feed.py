#!/usr/bin/env python3
"""生成内置 feed：正版目录 + 中文名。

    python3 tools/gen-feed.py [--full] [--out feeds/gamebox-feed.json.gz]

三个输入，各管一件事：

  1. No-Intro 扁平 zip 源（.cache/feed/catalog-*.json.gz，由 gen-catalog.py 采）
     → 下载地址、容器 crc32、字节数
  2. Retool 1G1R DAT（archive.org 的 1g1r-MattB258）
     → 只用它带的**内层 ROM crc**（dump 身份：解压后比对，换容器也认得出）
     不用它筛条目：多版本就都留着，让用户自己挑
  3. 中文名（主机：yingw/rom-name-cn 的 CSV；街机：MamePlus 的 mame_cn.lst）
     → 只进 i18n 段，缺了就退回 en，再缺退回 name
  4. 英文官方名（街机：MAME.dat 优先，FBNeo 的 dat 补）
     → 也进 i18n（en）。主机的 name 本身就是英文名，不用这一份
  5. libretro-thumbnails 的文件清单
     → 封面地址写进每条的 cover（boxart 优先，没有退标题画面，再没有退截图）

条目过滤只有一条：只要正版（去掉测试版/合卡/盗版）。--full 连这条也不做。
"""
import csv, gzip, html, io, json, os, re, sys, time, urllib.parse, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, ".cache", "feed")
UA = {"User-Agent": "gamebox-feed/2.0"}
NOW = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
SCHEMA = "gamebox.feed/v1"
FEED_ID = "gamebox-official"

# 1G1R 名单：archive.org item + 各平台的 dat 文件名
DAT_ITEM = "1g1r-MattB258"
DATS = {
    "FC":  "Nintendo - Nintendo Entertainment System (Headered) (20260301-211045) (Retool 2026-03-04 13-18-48) (1,396) [-aAbBcdDefkmMopPruv].dat",
    "SFC": "Nintendo - Super Nintendo Entertainment System (20260227-023459) (Retool 2026-03-04 13-18-44) (1,727) [-aAbBcdDefkmMopPruv].dat",
    "MD":  "Sega - Mega Drive - Genesis (20260221-141231) (Retool 2026-03-04 13-18-21) (952) [-aAbBcdDefkmMopPruv].dat",
}
# 街机：这个源本身就是 1G1R
ARCADE_ITEM = "fbneo-1g1r-non-merged-rom-set_202605"

# 中文名：社区项目，按 No-Intro 名 / MAME 驱动名做键
CN_BASE = "https://raw.githubusercontent.com/yingw/rom-name-cn/master/"
CN_CONSOLE = {
    "FC":  "Nintendo - Nintendo Entertainment System.csv",
    "SFC": "Nintendo - Super Nintendo Entertainment System.csv",
    "MD":  "Sega - Mega Drive - Genesis.csv",
}
CN_ARCADE = ["Arcade - CPS1.csv", "Arcade - CPS2.csv", "Arcade - CPS3.csv", "Arcade - NEOGEO.csv"]

# 街机的主力来源：MamePlus 项目里的 mame_cn.lst
#   GB18030、tab 分隔：驱动名 <TAB> 中文名 <TAB> 中文名 <TAB> 厂商
#   覆盖 92%（1939/2107），比 rom-name-cn 那四个板子全得多
MAME_CN = "https://raw.githubusercontent.com/Ced2911/mame-lx/master/makelang/text/mame_cn.lst"

# 英文官方名：两个 clrmamepro DAT，驱动名 -> 官方名。MAME 的名字更贴封面，优先
MAME_DAT = "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/mame/MAME.dat"
FBNEO_DAT = ("https://raw.githubusercontent.com/libretro/libretro-database/master/metadat/"
             "fbneo-member/FBNeo%20-%20Arcade%20Games.dat")

# 封面：libretro-thumbnails 的目录约定。档位顺序 = 海报优先级
COVER_REPOS = {
    "FC":     "Nintendo_-_Nintendo_Entertainment_System",
    "SFC":    "Nintendo_-_Super_Nintendo_Entertainment_System",
    "MD":     "Sega_-_Mega_Drive_-_Genesis",
    "ARCADE": "MAME",
}
COVER_DIRS = ("Named_Boxarts", "Named_Titles", "Named_Snaps")
COVER_MIRROR = "https://fastly.jsdelivr.net/gh/libretro-thumbnails/%s@master/%s"
GITHUB_TREE = "https://api.github.com/repos/libretro-thumbnails/%s/git/trees/master?recursive=1"


def fetch(url, path, tries=3, timeout=180):
    """下载并缓存；没有网络时用缓存。"""
    os.makedirs(os.path.dirname(path), exist_ok=True)
    if os.path.exists(path) and os.path.getsize(path) > 0:
        return open(path, "rb").read()
    last = None
    for i in range(tries):
        try:
            data = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=timeout).read()
            open(path, "wb").write(data)
            return data
        except Exception as e:
            last = e
            time.sleep(1.5 * (i + 1))
    raise SystemExit("下载失败 %s: %s" % (url, last))


def cache(name):
    return os.path.join(CACHE, name)


# ---------------------------------------------------------------- 输入 1：下载源

def console_from_catalog(platform, path):
    doc = json.loads(gzip.open(path, "rt", encoding="utf-8").read())
    out = []
    for e in doc["entries"]:
        arch = (e.get("archives") or [{}])[0]
        urls = arch.get("urls") or []
        if not urls:
            continue
        out.append({
            "platform": platform,
            "name": e["name"],
            "files": [{"crc32": arch.get("crc32", ""), "size": arch.get("size", 0), "urls": urls}],
        })
    return out


def arcade_from_source():
    """街机源本身就是 1G1R，直接读它的文件列表（分页，缓存在本地）。"""
    raw = open(cache("arcade-files.json"), "rb").read() if os.path.exists(cache("arcade-files.json")) else None
    if raw:
        files = json.loads(raw)
    else:
        files, start = [], 0
        while True:
            url = "https://archive.org/metadata/%s/files?start=%d&count=1000" % (ARCADE_ITEM, start)
            page = json.loads(urllib.request.urlopen(
                urllib.request.Request(url, headers=UA), timeout=180).read()).get("result") or []
            if not page:
                break
            files += page
            start += len(page)
            if len(page) < 1000:
                break
        open(cache("arcade-files.json"), "wb").write(json.dumps(files).encode())
    out = []
    for f in files:
        n = f.get("name") or ""
        if not n.lower().endswith(".zip"):
            continue
        out.append({
            "platform": "ARCADE",
            "name": n[:-4],
            "files": [{"crc32": (f.get("crc32") or ""), "size": int(f.get("size") or 0),
                       "urls": ["https://archive.org/download/%s/%s" % (ARCADE_ITEM, urllib.parse.quote(n))]}],
        })
    return out


# ---------------------------------------------------------------- 输入 2：1G1R 名单

def load_dat(platform):
    """返回 {名字: {rom, size, crc}}——名字和我们的源一样是 No-Intro 规范名。"""
    name = DATS[platform]
    path = cache("dat-%s.dat" % platform.lower())
    if not os.path.exists(path):
        url = "https://archive.org/download/%s/%s" % (DAT_ITEM, urllib.parse.quote(name))
        open(path, "wb").write(fetch(url, path))
    txt = open(path, encoding="utf-8", errors="replace").read()
    out = {}
    for block in txt.split("<game ")[1:]:
        m = re.match(r'name="([^"]+)"', block)
        if not m:
            continue
        gname = html.unescape(m.group(1))
        rom = re.search(r'<rom\s+([^/>]+)', block)
        info = {}
        if rom:
            attrs = dict(re.findall(r'(\w+)="([^"]*)"', rom.group(1)))
            info = {"file": html.unescape(attrs.get("name", "")),
                    "size": int(attrs.get("size") or 0),
                    "crc32": (attrs.get("crc") or "").lower()}
        out[gname] = info
    return out


# ---------------------------------------------------------------- 输入 3：中文名

def read_csv_names(fname, key_hint):
    path = cache(fname)
    if not os.path.exists(path):
        fetch(CN_BASE + urllib.parse.quote(fname), path)
    raw = open(path, "rb").read()
    for enc in ("utf-8-sig", "utf-8", "gb18030"):
        try:
            txt = raw.decode(enc)
            break
        except Exception:
            continue
    rows = list(csv.DictReader(io.StringIO(txt)))
    if not rows:
        return {}
    key = [h for h in rows[0] if key_hint.lower() in h.lower()][0]
    cn = [h for h in rows[0] if "CN" in h or "中文" in h][0]
    return {r[key].strip(): r[cn].strip() for r in rows if r.get(key) and r.get(cn)}


def read_mame_cn():
    """MamePlus 的 mame_cn.lst：驱动名 -> 中文名。"""
    path = cache("mame_cn.lst")
    if not os.path.exists(path):
        fetch(MAME_CN, path)
    raw = open(path, "rb").read()
    for enc in ("gb18030", "utf-8-sig", "utf-8"):
        try:
            txt = raw.decode(enc)
            break
        except Exception:
            continue
    out = {}
    for line in txt.splitlines():
        parts = line.split("\t")
        if len(parts) >= 2 and parts[0].strip() and parts[1].strip():
            out[parts[0].strip()] = parts[1].strip()
    return out


def chinese_names():
    names = {}
    for p, f in CN_CONSOLE.items():
        names[p] = read_csv_names(f, "Name EN")

    # 街机：三个来源，优先级从"名字好看/简短"到"覆盖广"
    arc = {}
    for f in CN_ARCADE:                       # CPS1/2/3 + NEOGEO（名字最规范）
        arc.update(read_csv_names(f, "MAME Name"))
    for k, v in read_mame_cn().items():        # MamePlus 大表（覆盖 92%）
        arc.setdefault(k, v)
    names["ARCADE"] = arc
    return names


# ---------------------------------------------------------------- 输入 4：英文官方名

def read_dat_names(fname):
    """clrmamepro DAT：rom 的 zip 名 = 驱动名，game 的 name = 官方名。"""
    path = cache(fname)
    if not os.path.exists(path):
        fetch(MAME_DAT if fname == "mame.dat" else FBNEO_DAT, path)
    txt = open(path, encoding="utf-8", errors="replace").read()
    out = {}
    for block in txt.split("game (")[1:]:
        nm = re.search(r'\n\s*name "([^"]*)"', block)
        rom = re.search(r"rom \( name (\S+?)\.zip", block)
        if nm and rom:
            out.setdefault(rom.group(1), nm.group(1))
    return out


def arcade_english_names():
    """MAME 优先（它和封面文件名对得最齐），MAME 没这个驱动才用 FBNeo 的。"""
    mame = read_dat_names("mame.dat")
    fbneo = read_dat_names("fbneo-arcade.dat")
    names = dict(fbneo)
    names.update(mame)
    return names


# ---------------------------------------------------------------- 输入 5：封面清单

def cover_index(platform):
    """{目录名: {小写名: 原名}}。GitHub 的 tree 接口一次给全，缓存在本地。"""
    repo = COVER_REPOS[platform]
    path = cache("thumbs-%s.json" % platform.lower())
    if not os.path.exists(path):
        fetch(GITHUB_TREE % repo, path)
    tree = json.load(open(path, encoding="utf-8")).get("tree") or []
    idx = {}
    for t in tree:
        p = t.get("path") or ""
        if "/" not in p or not p.endswith(".png"):
            continue
        d, name = p.split("/", 1)
        if d in COVER_DIRS:
            idx.setdefault(d, {})[name[:-4].lower()] = name[:-4]
    return idx


# libretro 的 png 文件名把非法字符换掉了：冒号、斜杠 → "_"（也有用 " - " 的）
TAIL_TAG = re.compile(r"\s*\((set \d+|bootleg|not encrypted)\)$", re.I)


def name_variants(name):
    out = [name]
    if ":" in name or "/" in name:
        out.append(name.replace(":", "_").replace("/", "_"))
        out.append(name.replace(":", " - ").replace("/", " - "))
    stripped = TAIL_TAG.sub("", name)
    if stripped != name:
        out.append(stripped)
    seen = []
    for v in out:
        if v not in seen:
            seen.append(v)
    return seen


def pick_cover(idx, name):
    """返回 "Named_Boxarts/xxx.png" 这种仓库内路径，没有就 None。"""
    if not name:
        return None
    for d in COVER_DIRS:
        table = idx.get(d)
        if not table:
            continue
        for v in name_variants(name):
            hit = table.get(v.lower())
            if hit:
                return d + "/" + hit + ".png"
    return None


# ---------------------------------------------------------------- 质量过滤

# 名字里带这些标签的，都不是"正式发行的那个版本"
JUNK_TAG = re.compile(r"\((beta|proto|demo|sample|test|program|kiosk|pirate|unl|aftermarket)\b[^)]*\)", re.I)
BAD_DUMP = re.compile(r"\[(b|h|o|t|p|f)\d?[^\]]*\]", re.I)
MULTI = re.compile(r"(\d+\s*[- ]?\s*in\s*[- ]?\s*1\b)|(\bin\s*1\b)", re.I)


BAD_FNAME = re.compile(r'[/\\:*?"<>|\x00-\x1f]')


def file_name(g):
    """与 FeedGame.fileName() 同构：name + urls[0] 末段扩展名。"""
    urls = (g.get("files") or [{}])[0].get("urls") or []
    ext = ".zip"
    if urls:
        u = urls[0].split("?", 1)[0].split("#", 1)[0]
        seg = urllib.parse.unquote(u.rsplit("/", 1)[-1])
        dot = seg.rfind(".")
        if 0 < dot < len(seg) - 1:
            ext = seg[dot:]
    return g["name"] + ext


def validate_games(games):
    """写盘前构建期断言（docs/feed.md §4.1）：(platform, name) 唯一 + fileName() 安全。"""
    seen = set()
    for g in games:
        plat = g.get("platform") or ""
        name = g.get("name") or ""
        key = (plat, name)
        if key in seen:
            raise AssertionError("重复身份 (platform, name): %r" % (key,))
        seen.add(key)
        if not name or name.strip() != name or name in (".", ".."):
            raise AssertionError("非法 name: %r" % (name,))
        fn = file_name(g)
        if BAD_FNAME.search(fn) or len(fn.encode("utf-8")) > 255:
            raise AssertionError("不安全的落盘文件名 fileName(): %r" % (fn,))


def is_official(name):
    """正式发行版：不是测试/试用/盗版，也不是"几十合一"合卡。"""
    return not (JUNK_TAG.search(name) or BAD_DUMP.search(name) or MULTI.search(name))


# ---------------------------------------------------------------- 组装

def main():
    argv = sys.argv[1:]
    full = "--full" in argv
    out = argv[argv.index("--out") + 1] if "--out" in argv else os.path.join(ROOT, "assets")

    games = []
    for p in ("FC", "SFC", "MD"):
        path = cache("catalog-%s.json.gz" % p)
        if os.path.exists(path):
            games += console_from_catalog(p, path)
    games += arcade_from_source()

    # 内层 ROM 的 crc：DAT 里有的就带上（没有就不带，不影响下载）
    dats = {p: load_dat(p) for p in DATS}          # 每个平台只解析一次
    for g in games:
        info = dats.get(g["platform"], {}).get(g["name"])
        if info and info.get("crc32"):
            g["rom"] = info

    # 过滤只有一条：只要正版。多版本就都留着，谁想玩哪个自己挑。
    official = [g for g in games if is_official(g["name"])]
    picked = games if full else official

    # ---- i18n：名字只在这里，条目里不带任何人类可读的名字
    cn = chinese_names()
    i18n = {"zh-Hans": {"names": {}}}
    for p in ("FC", "SFC", "MD", "ARCADE"):
        table = cn.get(p, {})
        sub = {g["name"]: table[g["name"]] for g in picked
               if g["platform"] == p and g["name"] in table}
        if sub:
            i18n["zh-Hans"]["names"][p] = sub

    # 街机的官方英文名（主机的 name 本身就是英文名，不用这一份）
    en = arcade_english_names()
    en_sub = {g["name"]: en[g["name"]] for g in picked
              if g["platform"] == "ARCADE" and g["name"] in en
              and en[g["name"]].lower() != g["name"].lower()}
    if en_sub:
        i18n["en"] = {"names": {"ARCADE": en_sub}}

    # ---- 封面：生成期算好地址，运行时照下，不猜
    for p in ("FC", "SFC", "MD", "ARCADE"):
        idx = cover_index(p)
        for g in picked:
            if g["platform"] != p:
                continue
            key = en.get(g["name"], g["name"]) if p == "ARCADE" else g["name"]
            rel = pick_cover(idx, key)
            if rel:
                # 文件名里有空格括号（"1942 (Revision B).png"），URL 里必须转义
                g["cover"] = COVER_MIRROR % (COVER_REPOS[p], urllib.parse.quote(rel))

    # ---- 写盘前断言：(platform, name) 唯一 + 落盘文件名安全
    validate_games(picked)

    # ---- 写盘：清单 + 每平台一份
    # 为什么拆：单文件 4.4 MB，想读 ARCADE 也得把前面全扫一遍（gzip 不能随机访问）。
    # 拆开之后切平台只解压/解析那一份（~1.1 MB），内存里也只留当前平台。
    outdir = out
    feeddir = os.path.join(outdir, "feed")
    os.makedirs(feeddir, exist_ok=True)
    platforms = []
    total_raw = total_gz = 0
    for p in ("FC", "SFC", "MD", "ARCADE"):
        sub = [g for g in picked if g["platform"] == p]
        by_lang = {}
        for lang, block in i18n.items():
            table = block["names"].get(p)
            if table:
                by_lang[lang] = {k: {"name": v} for k, v in table.items()}
        # i18n 和条目分开装：大厅只要 i18n（显示名），下载页才要条目（url/crc/封面）。
        # 捆在一起的话，冷启动为了十几个本地文件的中文名要把 2544 条游戏全解析一遍。
        parts = (("i18n", {"i18n": by_lang}), ("games", {"games": sub}))
        for kind, body in parts:
            doc = {"feed": {"schema": SCHEMA, "id": FEED_ID, "platform": p,
                            "updatedAt": NOW, "kind": kind},
                   "feed_count": len(sub)}
            doc.update(body)
            raw = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode()
            gz = gzip.compress(raw, 9)
            path = os.path.join(feeddir, "%s.%s.json.gz" % (p, kind))
            open(path, "wb").write(gz)
            if "--plain" in argv:
                open(os.path.join(feeddir, "%s.%s.json" % (p, kind)), "wb").write(raw)
            total_raw += len(raw)
            total_gz += len(gz)
        # 路径一律相对于「feed 根」：随包时根是 assets/，订阅时根是那个 URL。
        # 清单内容两种情况下完全一样 —— 换的只是根（docs/feed.md §12）。
        platforms.append({"id": p, "count": len(sub),
                          "i18n": "feed/%s.i18n.json.gz" % p,
                          "games": "feed/%s.games.json.gz" % p})

    manifest = {
        "feed": {
            "schema": SCHEMA,
            "id": FEED_ID,
            "name": "Game Box 官方目录",
            "updatedAt": NOW,
            "generator": "gen-feed@4",
            "filter": "none" if full else "official",
            "count": len(picked),
            "origins": {
                "rom": urllib.parse.urlsplit(next(g["files"][0]["urls"][0] for g in picked)).scheme
                       + "://" + urllib.parse.urlsplit(next(g["files"][0]["urls"][0] for g in picked)).netloc,
                "cover": next((urllib.parse.urlsplit(g["cover"]).scheme + "://"
                               + urllib.parse.urlsplit(g["cover"]).netloc
                               for g in picked if g.get("cover")), None),
            },
            "platforms": platforms,
        }
    }
    mraw = json.dumps(manifest, ensure_ascii=False, separators=(",", ":")).encode()
    mgz = gzip.compress(mraw, 9)
    open(os.path.join(outdir, "manifest.json.gz"), "wb").write(mgz)
    total_raw += len(mraw)
    total_gz += len(mgz)

    # ---- 报告 ----
    by = {}
    for g in picked:
        by[g["platform"]] = by.get(g["platform"], 0) + 1
    before = {}
    for g in games:
        before[g["platform"]] = before.get(g["platform"], 0) + 1
    print("平台      全量 → 正版")
    for p in ("FC", "SFC", "MD", "ARCADE"):
        print(f"  {p:7s} {before.get(p,0):5d} → {by.get(p,0):5d}")
    print(f"  {'合计':7s} {len(games):5d} → {len(picked):5d}")
    have = sum(len(v) for v in i18n["zh-Hans"]["names"].values())
    print(f"\n中文名 {have} / {len(picked)} = {100*have/max(1,len(picked)):.0f}%")
    for p in ("FC", "SFC", "MD", "ARCADE"):
        got = len(i18n["zh-Hans"]["names"].get(p, {}))
        tot = by.get(p, 0)
        print(f"  {p:7s} {got:5d} / {tot:5d}  ({100*got/max(1,tot):3.0f}%)")
    crit = sum(1 for g in picked if g["files"][0]["crc32"])
    roms = sum(1 for g in picked if g.get("rom"))
    covers = sum(1 for g in picked if g.get("cover"))
    en_n = sum(len(v) for v in i18n.get("en", {}).get("names", {}).values())
    print(f"\n容器 crc32 {crit}/{len(picked)}   内层 rom crc {roms}/{len(picked)}"
          f"   封面 {covers}/{len(picked)}   英文名 {en_n}")
    for p in ("FC", "SFC", "MD", "ARCADE"):
        sub = [g for g in picked if g["platform"] == p]
        c = sum(1 for g in sub if g.get("cover"))
        print(f"  {p:7s} 封面 {c:5d} / {len(sub):5d}  ({100*c/max(1,len(sub)):3.0f}%)")
    print(f"体积 raw {total_raw/1e6:.2f}MB  gz {total_gz/1024:.0f}KB  → {outdir}/manifest.json.gz + feed/")


DATS_DATA = {}

if __name__ == "__main__":
    main()
