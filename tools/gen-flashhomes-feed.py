#!/usr/bin/env python3
"""从 flash.homes 的精选名单生成 FLASH 平台的 feed。

    python3 tools/gen-flashhomes-feed.py [--picks tools/flash-picks.json] [--out assets]

名单（picks）是人工挑的：每个合集一条主版本，必要时再一条双人版。
本脚本只做四件事，不改判断：

  1. 读藏品页（缓存 .cache/flash-homes/pages/）→ 标题 / 别名 / 作者 / 截图 / SHA-256 / 体积
  2. 下载 SWF（缓存 .cache/flash-homes/swf/）→ 算 crc32（App 装机时校验用）
  3. 写 FLASH.games / FLASH.i18n 两个分片（docs/feed.md §2/§4.3/§5）
  4. 键位来自 tools/flash-controls.json（人工核对过的覆盖表），没写的就不写

name（身份）用馆藏编号：稳定、唯一、跟本地文件名 `<编号>.swf` 一一对应。
"""
import argparse, gzip, html, json, os, re, sys, time, urllib.parse, zlib
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CACHE = os.path.join(ROOT, ".cache", "flash-homes")
UA = {"User-Agent": "gamebox-feed/1.0"}
NOW = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
SCHEMA = "gamebox.feed/v1"
FEED_ID = "gamebox-official"
PLATFORM = "FLASH"
SWF_URL = "https://0.swf.flash.homes/%s.swf"
PICKS = os.path.join(ROOT, "tools", "flash-picks.json")
CONTROLS = os.path.join(ROOT, "tools", "flash-controls.json")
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


def page(gid):
    p = os.path.join(CACHE, "pages", gid + ".html")
    if os.path.exists(p):
        return open(p, encoding="utf-8", errors="replace").read()
    s = urllib.request.urlopen(urllib.request.Request(
        "https://flash.homes/flash/" + gid, headers=UA), timeout=40).read().decode("utf-8", "replace")
    os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, "w", encoding="utf-8").write(s)
    return s


def swf(sha):
    p = os.path.join(CACHE, "swf", sha + ".swf")
    if not (os.path.exists(p) and os.path.getsize(p) > 1000):
        os.makedirs(os.path.dirname(p), exist_ok=True)
        d = urllib.request.urlopen(urllib.request.Request(SWF_URL % sha, headers=UA), timeout=300).read()
        open(p, "wb").write(d)
    return open(p, "rb").read()


def info(gid):
    s = page(gid)
    t = html.unescape(re.sub(r"\s+", " ", re.sub(r"<[^>]+>", "|", re.sub(r"<script.*?</script>", "", s, flags=re.S))))
    ld = {}
    m = re.search(r'<script type="application/ld\+json">(.*?)</script>', s, re.S)
    if m:
        try:
            ld = json.loads(m.group(1))
        except Exception:
            pass
    sha = None
    m = re.search(r"SHA-256\|\|?([0-9a-f]{64})", t)
    if m:
        sha = m.group(1)
    size = 0
    m = re.search(r"文件大小\|([0-9.]+)\s*(KB|MB)", t)
    if m:
        size = int(float(m.group(1)) * (1024 if m.group(2) == "KB" else 1048576))
    cover = ""
    img = ld.get("image")
    if isinstance(img, list) and img:
        cover = img[0].get("url", "") if isinstance(img[0], dict) else ""
    elif isinstance(img, dict):
        cover = img.get("url", "")
    author = ""
    a = ld.get("author")
    if isinstance(a, dict):
        author = a.get("name") or ""
    elif isinstance(a, list) and a and isinstance(a[0], dict):
        author = a[0].get("name") or ""
    return dict(gid=gid, title=(ld.get("name") or "").strip(), aliases=ld.get("alternateName") or [],
                desc=(ld.get("description") or ""), sha=sha, size=size, cover=cover, author=author)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--picks", default=PICKS, help="人工挑好的 JSON：{合集: {main, main_title, two, two_title}}")
    ap.add_argument("--out", default=os.path.join(ROOT, "assets"))
    ap.add_argument("--no-download", action="store_true", help="不下载 SWF（只要目录，先看效果）")
    a = ap.parse_args()
    picks = json.load(open(a.picks, encoding="utf-8"))

    overlay = {}
    if os.path.exists(CONTROLS):
        raw = json.load(open(CONTROLS, encoding="utf-8"))
        overlay = {k: v for k, v in raw.items() if not k.startswith("_")}

    games, zh, en = [], {}, {}
    for slug, pick in picks.items():
        for role in ("main", "two"):
            gid = pick.get(role)
            if not gid:
                continue
            i = info(gid)
            if not i["sha"]:
                print("  !! %s 没有 SHA-256，跳过" % gid)
                continue
            entry = {"platform": PLATFORM, "name": gid,
                     "files": [{"size": i["size"] or 0, "urls": [SWF_URL % i["sha"]]}],
                     "cover": i["cover"]}
            if not a.no_download:
                try:
                    d = swf(i["sha"])
                    entry["files"][0]["size"] = len(d)
                    entry["files"][0]["crc32"] = format(zlib.crc32(d) & 0xffffffff, "08x")
                except Exception as e:
                    print("  !! %s 下载失败：%s" % (gid, e))
            if gid in overlay:
                o = overlay[gid]
                if o.get("controls"):
                    entry["controls"] = o["controls"]
            title = i["title"] or pick.get(role + "_title") or gid
            zh[gid] = title
            en[gid] = (i["aliases"][0] if i["aliases"] else "")
            games.append(entry)
            print("  %-14s %-30s %6.2f MB" % (gid, title[:30], (entry["files"][0]["size"] or 0) / 1048576.0))

    validate_games(games)

    feeddir = os.path.join(a.out, "feed")
    os.makedirs(feeddir, exist_ok=True)
    # i18n：语言 → 身份 → {name}（docs/feed.md §5）
    by_lang = {"zh-Hans": {g: {"name": n} for g, n in zh.items()}}
    en_only = {g: {"name": n} for g, n in en.items() if n}
    if en_only:
        by_lang["en"] = en_only
    parts = [("i18n", {"i18n": by_lang}), ("games", {"games": games})]
    for kind, body in parts:
        doc = {"feed": {"schema": SCHEMA, "id": FEED_ID, "platform": PLATFORM,
                        "updatedAt": NOW, "kind": kind}, "feed_count": len(games)}
        doc.update(body)
        raw = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode()
        gz = gzip.compress(raw, 9)
        open(os.path.join(feeddir, "%s.%s.json.gz" % (PLATFORM, kind)), "wb").write(gz)
        print("  %s.%s.json.gz %d KB" % (PLATFORM, kind, len(gz) // 1024))

    mpath = os.path.join(a.out, "manifest.json.gz")
    man = json.loads(gzip.open(mpath, "rt", encoding="utf-8").read()) if os.path.exists(mpath) else {"feed": {}}
    feed = man.setdefault("feed", {})
    feed.setdefault("schema", SCHEMA)
    feed.setdefault("id", FEED_ID)
    feed.setdefault("name", "Game Box 官方目录")
    feed["updatedAt"] = NOW
    feed.setdefault("generator", "gen-flashhomes@1")
    feed.setdefault("filter", "none")
    feed["origins"] = {"rom": "https://games.flash.homes", "cover": "https://screenshots.flash.homes"}
    pls = [p for p in feed.get("platforms", []) if p.get("id") != PLATFORM]
    entry = {"id": PLATFORM, "count": len(games),
             "i18n": "feed/%s.i18n.json.gz" % PLATFORM,
             "games": "feed/%s.games.json.gz" % PLATFORM}
    pls.append(entry)
    feed["platforms"] = pls
    feed["count"] = sum(int(p.get("count") or 0) for p in pls)
    open(mpath, "wb").write(gzip.compress(
        json.dumps(man, ensure_ascii=False, separators=(",", ":")).encode(), 9))
    print("清单：%d 平台 / %d 条；带键位 %d 条" % (len(pls), feed["count"],
          sum(1 for g in games if g.get("controls"))))


if __name__ == "__main__":
    main()
