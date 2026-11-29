#!/usr/bin/env python3
"""Build the shipped search indexes for Game Box.

Two artifacts, both from keyless public sources, generated at build time so the
app never has to crawl or call an API to *find* a game:

  assets/index/<PLATFORM>.tsv.gz    "标准名<TAB>zip字节数"   每个可下载条目一行
                                    (都取自 archive.org 内层 zip 的成员列表)
  assets/i18n/titles.tsv.gz         "中文<TAB>英文<TAB>平台"  中文检索用

Usage:
  tools/gen-index.py [--platform FC,SFC,MD] [--skip-i18n] [--force]

Design notes
  * The member listing is the zip viewer page archive.org serves for a file
    inside an item; it is stable and keyless but slow (~2.3MB per platform),
    hence: generate once, ship the compact result.
  * The listing exposes name + modified time + size, but **no CRC**, and merging
    CRCs from libretro's No-Intro dat is wrong: that dat describes other dumps
    (verified: its "Mega Man X (USA)" crc 84256207 does not match the member's
    actual 1033eba4). The size column *is* authoritative for the exact member we
    download, so it is what we ship; the inner ROM's CRC is computed on the
    device after download and kept as the local identity.
  * Title pairs come from a single Wikidata SPARQL query per platform group.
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
UA = {"User-Agent": "gamebox-index-builder/1.0 (+local app)"}

# platform -> (archive.org item, inner zip member listing target)
SOURCES = {
    "FC": ("ef_no-intro_2024_backup",
           "Nintendo - Nintendo Entertainment System (Headered) (No-Intro 20240423-180230).zip"),
    "SFC": ("ef_no-intro_2024_backup",
            "Nintendo - Super Nintendo Entertainment System.zip"),
    "MD": ("ef_no-intro_2024_backup",
           "Sega - Mega Drive \u2013 Genesis (No-Intro 20240421-213646).zip"),
}



def fetch(url, timeout=180):
    req = urllib.request.Request(url, headers=UA)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.read()


def member_rows(item, inner_zip):
    """[(name, size)] — name and byte size of each member zip."""
    url = "https://archive.org/download/%s/%s/" % (item, urllib.parse.quote(inner_zip))
    html = fetch(url).decode("utf-8", "replace")
    pat = re.compile(r'<a href="//archive\.org/download/[^"]+/([^"/]+)">[^<]*</a>'
                     r'<td><td>[^<]*<td id="size">(\d+)</tr>')
    out = {}
    for name, size in pat.findall(html):
        out[urllib.parse.unquote(name)] = int(size)
    return sorted(out.items())




def write_gz(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    data = gzip.compress(text.encode("utf-8"), 9)
    with open(path, "wb") as f:
        f.write(data)
    return len(text.encode("utf-8")), len(data)


def main():
    args = sys.argv[1:]
    platforms = ["FC", "SFC", "MD"]
    if "--platform" in args:
        platforms = args[args.index("--platform") + 1].split(",")

    for p in platforms:
        item, inner = SOURCES[p]
        print("[%s] listing %s" % (p, inner[:52]))
        t0 = time.time()
        rows = member_rows(item, inner)
        print("  %d members (%.1fs)" % (len(rows), time.time() - t0))
        lines = []
        for name, size in rows:
            base = name[:-4] if name.lower().endswith(".zip") else name
            lines.append("%s\t%d" % (base, size))
        raw, gz = write_gz(os.path.join(ROOT, "assets/index/%s.tsv.gz" % p),
                           "\n".join(lines))
        print("  -> assets/index/%s.tsv.gz  %dKB raw / %dKB gz" % (p, raw // 1024, gz // 1024))

    # Multi-language title export was dropped on purpose: the chain now matches the
    # rest of the ecosystem and searches canonical names only.


if __name__ == "__main__":
    main()
