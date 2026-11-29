#!/usr/bin/env python3
"""采集：从 archive.org item 读文件列表 → 生成期用的 .cache/feed/catalog-<平台>.json.gz

这是整条链里**唯一**知道 archive.org item 布局的地方（哪个 item、分页怎么翻、
crc32 从哪来）。产出是中间物，不是 App 读的东西：gen-feed.py 拿它和 DAT、
中文名表拼成 assets/gamebox-feed.json.gz。规范见 docs/feed.md。

  tools/gen-catalog.py --platform FC,SFC,MD [--out .cache/feed]

每个源 item 走 metadata API（分页）读，那是唯一给每个文件 crc32 的地方。
游戏打在**一个大 zip 里面**的 item 不合格：metadata 只哈希那个容器。

输出条目字段（gen-feed.py 只用到这几样）：
  name     容器内文件名，去掉扩展名 = 规范名
  files[0] {crc32, size, urls[]}
"""

import gzip
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
UA = {"User-Agent": "gamebox-catalog-builder/1.0 (+local app)"}

# platform -> (title, extensions, [source item ids, best first])
PLATFORMS = {
    "FC": ("Nintendo Entertainment System", [".nes", ".unf"], [
        "ef_nintendo_entertainment_-system_-no-intro_2024-04-23",
        "No-Intro_NES",
    ]),
    "SFC": ("Super Nintendo Entertainment System", [".sfc", ".smc"], [
        "no-intro_snes",
    ]),
    "MD": ("Sega Mega Drive / Genesis", [".md", ".gen", ".bin", ".smd"], [
        "no-intro_md",
    ]),
}

REGIONS = ("World", "USA", "Europe", "Japan", "Asia", "Brazil", "Korea", "China",
           "Taiwan", "Australia", "Canada", "France", "Germany", "Italy", "Spain",
           "Sweden", "Netherlands", "Russia", "Hong Kong", "India")

# order matters: first match wins
QUALITY = [
    ("pirate", ("(pirate)",)),
    ("hack", ("(hack)", "[h", "[b", "[o", "[t")),
    ("beta", ("(beta)",)),
    ("proto", ("(proto)",)),
    ("demo", ("(demo)",)),
    ("unlicensed", ("(unl)",)),
    ("aftermarket", ("(aftermarket)",)),
]


def fetch(url, timeout=60, tries=4):
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers=UA)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except Exception as e:      # archive.org pages occasionally stall
            last = e
            time.sleep(1.5 * (i + 1))
    raise last


def item_files(item_id, page=500):
    """[(name, size, crc32, mtime)] for every file in the item, paged."""
    out, start = [], 0
    while True:
        url = "https://archive.org/metadata/%s/files?start=%d&count=%d" % (item_id, start, page)
        chunk = json.loads(fetch(url)).get("result") or []
        if not chunk:
            break
        for f in chunk:
            name = f.get("name") or ""
            if not name:
                continue
            out.append((name, int(f.get("size") or 0), (f.get("crc32") or "").lower(),
                        int(f.get("mtime") or 0)))
        start += len(chunk)
        if len(chunk) < page:
            break
    return out


def parse_name(name):
    """-> (title, region, quality) from a No-Intro style file name."""
    base = name.rsplit("/", 1)[-1]
    base = re.sub(r"\.(zip|7z|rar)$", "", base, flags=re.I)
    low = base.lower()
    quality = "official"
    for q, tags in QUALITY:
        if any(t in low for t in tags):
            quality = q
            break
    region = None
    for m in re.finditer(r"\(([^()]*)\)", base):
        for part in m.group(1).split(","):
            p = part.strip()
            for r in REGIONS:
                if p == r:
                    region = p if region is None else region
    title = re.split(r"\s*\(", base)[0].strip()
    return title, region, quality


def build(platform, out_dir):
    title, exts, items = PLATFORMS[platform]
    merged = {}     # name -> entry
    sources = []
    for item_id in items:
        t0 = time.time()
        files = item_files(item_id)
        kept = 0
        for name, size, crc, mtime in files:
            low = name.lower()
            if not low.endswith(".zip"):
                continue
            # skip metadata/artefacts
            if any(low.endswith(x) for x in (".xml", ".sqlite", ".torrent")) or low.endswith(".jpg"):
                continue
            base = re.sub(r"\.zip$", "", name)
            key = re.sub(r".*/", "", base)          # dedupe across subfolders by basename
            t, region, quality = parse_name(name)
            e = merged.get(key)
            if e is None:
                e = {"name": key, "title": t, "region": region, "quality": quality,
                     "dump": None, "archives": []}
                merged[key] = e
            elif e["region"] is None and region is not None:
                e["region"] = region
            # the document carries the instruction itself: an absolute URL the app
            # can GET without knowing anything about the source's layout
            url = ("https://archive.org/download/%s/%s"
                   % (urllib.parse.quote(item_id), urllib.parse.quote(name)))
            # same name + same crc32 = same bytes: fold into one archive, add mirror
            arch = None
            for a in e["archives"]:
                if a["crc32"] == crc:
                    arch = a
                    break
            if arch is None:
                arch = {"crc32": crc, "size": size, "urls": [],
                        "via": "archive.org:" + item_id}
                e["archives"].append(arch)
            if url not in arch["urls"]:
                arch["urls"].append(url)
            kept += 1
        sources.append({"item": item_id, "kind": "archive.org-item",
                        "files": kept, "fetchedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ",
                                                                  time.gmtime())})
        print("  [%s] %d files -> %d kept (%.1fs)" % (item_id, len(files), kept, time.time() - t0))

    entries = sorted(merged.values(), key=lambda e: e["name"].lower())
    for e in entries:
        # best dump first: the largest archive record is usually the canonical one
        e["archives"].sort(key=lambda a: -a["size"])
    doc = {
        "schemaVersion": 1,
        "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "generator": "tools/gen-catalog.py@1",
        "platform": {"id": platform, "title": title, "ext": exts},
        "sources": sources,
        "entries": entries,
    }
    os.makedirs(out_dir, exist_ok=True)
    raw = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode()
    path = os.path.join(out_dir, platform + ".json.gz")
    with open(path, "wb") as f:
        f.write(gzip.compress(raw, 9))
    q = {}
    for e in entries:
        q[e["quality"]] = q.get(e["quality"], 0) + 1
    print("  -> %s  %d entries, raw %dKB, gz %dKB  %s"
          % (path, len(entries), len(raw) // 1024,
             os.path.getsize(path) // 1024, q))


def main():
    args = sys.argv[1:]
    platforms = ["FC", "SFC", "MD"]
    out = os.path.join(ROOT, ".cache/feed")
    if "--platform" in args:
        platforms = args[args.index("--platform") + 1].split(",")
    if "--out" in args:
        out = args[args.index("--out") + 1]
    for p in platforms:
        print("[%s]" % p)
        build(p, out)


if __name__ == "__main__":
    main()
