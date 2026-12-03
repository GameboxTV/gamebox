#!/usr/bin/env python3
"""查 getString / str 的参数和 strings.xml 的占位符对不上。

对不上会在运行时抛 IllegalFormatConversionException / MissingFormatArgumentException，
编译期发现不了 —— 这里补一道。
"""
import glob
import re
import sys
import xml.etree.ElementTree as ET

DEFS = {}
for f in ["res/values/strings.xml", "res/values-zh-rCN/strings.xml"]:
    for s in ET.parse(f).getroot().findall("string"):
        DEFS.setdefault(s.get("name"), s.text or "")


def split_args(text):
    depth2, cur, parts = 0, "", []
    for ch in text:
        if ch in "([{":
            depth2 += 1
        elif ch in ")]}":
            depth2 -= 1
        if ch == "," and depth2 == 0:
            parts.append(cur)
            cur = ""
        else:
            cur += ch
    if cur.strip():
        parts.append(cur)
    return [x.strip() for x in parts]


bad = []
for path in sorted(glob.glob("src/**/*.java", recursive=True)):
    src = open(path, encoding="utf-8").read()
    for m in re.finditer(r"\.string\.(\w+)", src):
        name = m.group(1)
        call = None
        for c in re.finditer(r"\b(getString|str)\(", src[: m.start()]):
            call = c
        if call is None:
            continue
        start = call.start()
        i = call.end()
        depth, args = 1, ""
        while i < len(src) and depth:
            ch = src[i]
            if ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
            if depth:
                args += ch
            i += 1
        real = split_args(args)[1:]  # 第一个是 R.string.NAME
        fmt = DEFS.get(name)
        if fmt is None:
            bad.append((path, name, "no such string"))
            continue
        decl = sorted({int(x) for x in re.findall(r"%(\d+)\$", fmt)})
        types = {int(k): t for k, t in re.findall(r"%(\d+)\$([sd])", fmt)}
        if len(decl) != len(real):
            bad.append((path, name, "%d placeholders, %d args" % (len(decl), len(real))))
            continue
        for idx, t in types.items():
            if t == "d" and real[idx - 1].startswith('"'):
                bad.append((path, name, "%%%d$d got a string literal" % idx))

if bad:
    for p, n, why in bad:
        print("%s: %s: %s" % (p, n, why))
    sys.exit(1)
print("OK: %d 条字符串，占位符与参数一致" % len(DEFS))
